//! TIDAL hi-res / lossless download provider.
//!
//! Resolves Tidal track IDs to playable audio URLs using the same relay
//! endpoints as the Levyra Tidal provider (catalog tokens, stream manifests,
//! media proxy and Loudl lossless segments). All failures are mapped to the
//! shared [`DownloadError`] enum so the registry can fall back to the next
//! provider (for example the optional yt-dlp fallback) when Tidal is unavailable.

use crate::downloads::fmp4_flac;
use crate::downloads::providers::common::{self, map_reqwest_error, normalize_text};
use crate::downloads::traits::{BoxFuture, DownloadProvider};
use crate::downloads::types::{
    AssetFormat, AssetSegment, DownloadError, QualityTier, ResolvedAsset, TrackRef,
};
use reqwest::Url;
use serde::Deserialize;
use std::collections::HashMap;
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

const ID: &str = "tidal";
const NAME: &str = "TIDAL";

// Relay endpoints mirrored from the Levyra Tidal provider.
const CATALOG_TOKEN_URL: &str = "https://auth.odskyler.workers.dev/token";
const CATALOG_BASE: &str = "https://api.tidal.com/v1";
const STREAM_TOKEN_URL: &str = "https://hifi.odskyler.com/token";
const STREAM_BASE: &str = "https://hifi.odskyler.com";
const PROXY_HEALTH_URL: &str = "https://proxy.odskyler.workers.dev/health";
const LOUDL_BASE: &str = "https://loudl.top";

const COUNTRY_CODE: &str = "US";
const SEARCH_LIMIT: u32 = 25;
const TOKEN_MARGIN_MS: i64 = 30_000;
const PROXY_TTL_MS: i64 = 10 * 60 * 1000;
const REQUEST_TIMEOUT_SEC: u64 = 15;
const MAX_MANIFEST_JSON_BYTES: usize = 64 * 1024;
const MAX_MPD_BYTES: usize = 131_072;
const MAX_INIT_BYTES: usize = 4 * 1024 * 1024;
const MAX_DASH_SEGMENTS: usize = 10_000;
const NUMBER_TOKEN: &str = "$Number$";

const SUPPORTED: &[QualityTier] = &[QualityTier::HiResLossless, QualityTier::Lossless];

#[derive(Deserialize)]
struct TokenResponse {
    access_token: String,
    expires_in: i64,
}

#[derive(Deserialize)]
struct ManifestResponse {
    data: ManifestData,
}

#[derive(Deserialize)]
struct ManifestData {
    attributes: ManifestAttributes,
}

#[derive(Deserialize)]
struct ManifestAttributes {
    #[serde(rename = "trackPresentation")]
    track_presentation: String,
    uri: String,
}

#[derive(Deserialize)]
struct ProxyHealth {
    active: Vec<ProxyEntry>,
}

#[derive(Deserialize)]
struct ProxyEntry {
    status: i32,
    url: String,
}

#[derive(Deserialize)]
struct LoudlGrant {
    id: String,
    transport: LoudlTransport,
    source: LoudlSource,
}

#[derive(Deserialize)]
struct LoudlTransport {
    #[serde(rename = "type")]
    r#type: String,
    tokens: Vec<String>,
    #[serde(rename = "cacheKeys")]
    cache_keys: Vec<String>,
}

#[derive(Deserialize)]
struct LoudlSource {
    container: String,
    #[serde(rename = "approxBytes")]
    approx_bytes: Option<u64>,
    #[serde(rename = "expiresAt")]
    #[allow(dead_code)]
    expires_at: Option<i64>,
}

/// One Tidal catalog search result that is streamable.
#[derive(Clone, Debug, PartialEq, Eq)]
struct TidalCandidate {
    id: String,
    title: String,
    artists: Vec<String>,
    duration_seconds: i64,
    hires: bool,
    popularity: i64,
}

/// A Tidal track ID matched to a dot-music track.
#[derive(Clone, Debug, PartialEq, Eq)]
struct ResolvedTrack {
    id: String,
    /// Whether the matching catalog entry advertises a hi-res version.
    /// Direct numeric IDs are optimistic here and verified from the manifest.
    hires: bool,
}

/// One FLAC representation parsed from a Tidal DASH manifest.
#[derive(Clone, Debug, PartialEq, Eq)]
struct DashFlac {
    timescale: u64,
    initialization: Url,
    media_template: String,
    start_number: u64,
    segment_count: usize,
    duration_ticks: u64,
    sample_rate: u32,
    bit_depth: u16,
    channels: u16,
    bandwidth: u64,
}

impl DashFlac {
    fn estimated_bytes(&self) -> Option<u64> {
        if self.timescale == 0 || self.duration_ticks == 0 || self.bandwidth == 0 {
            return None;
        }
        // bandwidth is bits/second; ticks / timescale is duration in seconds.
        let bits = (self.bandwidth as u128)
            .saturating_mul(self.duration_ticks as u128)
            .checked_div(self.timescale as u128)?;
        u64::try_from(bits / 8).ok()
    }
}

/// Cached bearer tokens with expiry.
struct TokenState {
    catalog: Option<(String, i64)>,
    stream: Option<(String, i64)>,
}

/// Cached media proxy with expiry.
struct ProxyState {
    url: Option<(String, i64)>,
}

pub struct TidalProvider {
    client: reqwest::Client,
    tokens: Mutex<TokenState>,
    proxy: Mutex<ProxyState>,
    /// Maps a dot-music track identity to its matched Tidal track.
    matches: Mutex<HashMap<String, ResolvedTrack>>,
}

impl TidalProvider {
    pub fn new() -> Result<Self, DownloadError> {
        let client = reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(REQUEST_TIMEOUT_SEC))
            .build()
            .map_err(|e| DownloadError::Network(format!("Failed to build HTTP client: {e}")))?;

        Ok(Self {
            client,
            tokens: Mutex::new(TokenState {
                catalog: None,
                stream: None,
            }),
            proxy: Mutex::new(ProxyState { url: None }),
            matches: Mutex::new(HashMap::new()),
        })
    }

    fn now_ms() -> i64 {
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0)
    }

    /// Returns a cached bearer token, refreshing if expired or missing.
    async fn token(&self, kind: &str) -> Result<String, DownloadError> {
        let token_url = match kind {
            "catalog" => CATALOG_TOKEN_URL,
            "stream" => STREAM_TOKEN_URL,
            _ => return Err(DownloadError::InvalidInput("unknown token kind".into())),
        };

        {
            let guard = self
                .tokens
                .lock()
                .map_err(|_| DownloadError::Network("token cache lock poisoned".into()))?;
            let now = Self::now_ms();
            let entry = match kind {
                "catalog" => &guard.catalog,
                "stream" => &guard.stream,
                _ => unreachable!(),
            };
            if let Some((value, expires_at)) = entry {
                if now + TOKEN_MARGIN_MS < *expires_at {
                    return Ok(value.clone());
                }
            }
        }

        let res = self
            .client
            .get(token_url)
            .send()
            .await
            .map_err(|e| {
                if e.is_timeout() {
                    DownloadError::Timeout
                } else {
                    DownloadError::Network(e.to_string())
                }
            })?;

        if !res.status().is_success() {
            return Err(DownloadError::from_status(res.status()));
        }

        let json: TokenResponse = res
            .json()
            .await
            .map_err(|e| DownloadError::Network(format!("Failed to parse token response: {e}")))?;

        let access_token = json.access_token.clone();
        let expires_at = Self::now_ms() + (json.expires_in * 1000) - TOKEN_MARGIN_MS;

        let mut guard = self
            .tokens
            .lock()
            .map_err(|_| DownloadError::Network("token cache lock poisoned".into()))?;
        let entry = match kind {
            "catalog" => &mut guard.catalog,
            "stream" => &mut guard.stream,
            _ => unreachable!(),
        };
        *entry = Some((access_token, expires_at));
        Ok(json.access_token)
    }

    /// Returns a healthy media proxy URL, refreshing from the health endpoint if needed.
    async fn proxy_url(&self) -> Result<String, DownloadError> {
        {
            let guard = self
                .proxy
                .lock()
                .map_err(|_| DownloadError::Network("proxy cache lock poisoned".into()))?;
            let now = Self::now_ms();
            if let Some((url, expires_at)) = &guard.url {
                if now < *expires_at {
                    return Ok(url.clone());
                }
            }
        }

        let res = self
            .client
            .get(PROXY_HEALTH_URL)
            .send()
            .await
            .map_err(|e| {
                if e.is_timeout() {
                    DownloadError::Timeout
                } else {
                    DownloadError::Network(e.to_string())
                }
            })?;

        if !res.status().is_success() {
            return Err(DownloadError::Network(format!(
                "Tidal proxy health returned {}",
                res.status()
            )));
        }

        let json: ProxyHealth = res
            .json()
            .await
            .map_err(|e| DownloadError::Network(format!("Failed to parse proxy health: {e}")))?;

        let selected = json
            .active
            .into_iter()
            .filter(|e| e.status == 200)
            .find_map(|e| Url::parse(&e.url).ok())
            .filter(|u| {
                u.scheme() == "https"
                    && u.port().is_none()
                    && u.username().is_empty()
                    && u.password().map_or(true, |p| p.is_empty())
                    && u.host_str().map_or(false, |h| h.ends_with(".odskyler.com"))
            })
            .ok_or_else(|| {
                DownloadError::Network("No healthy Tidal media proxy available".into())
            })?;

        let proxy_url = selected.to_string();
        let expires_at = Self::now_ms() + PROXY_TTL_MS;

        let mut guard = self
            .proxy
            .lock()
            .map_err(|_| DownloadError::Network("proxy cache lock poisoned".into()))?;
        guard.url = Some((proxy_url.clone(), expires_at));
        Ok(proxy_url)
    }

    /// Resolves a dot-music track to a numeric Tidal track ID.
    ///
    /// A numeric `track.id` is used directly. Otherwise the track title and
    /// artist are searched against the Tidal catalog (with a short-lived
    /// in-memory cache) and the best matching streamable candidate is picked.
    async fn resolve_track_id(
        &self,
        track: &TrackRef,
        target: QualityTier,
    ) -> Result<ResolvedTrack, DownloadError> {
        let direct_id = track.id.trim();
        if is_tidal_track_id(direct_id) {
            return Ok(ResolvedTrack {
                id: direct_id.to_string(),
                hires: target == QualityTier::HiResLossless,
            });
        }

        let title = track.title.trim();
        let artist = track.artist.trim();
        if title.is_empty() {
            return Err(DownloadError::InvalidInput("Track title is empty".into()));
        }

        // The resolved catalog entry (including its hi-res flag) is valid for
        // every requested tier, so a hi-res miss followed by the CD fallback
        // does not repeat the catalog search.
        let cache_key = format!(
            "{}|{}|{}",
            normalize_text(title),
            normalize_text(artist),
            track.duration_ms.unwrap_or(0)
        );
        let cached_hit = match self.matches.lock() {
            Ok(mut guard) => match guard.get(&cache_key) {
                Some(hit) if target != QualityTier::HiResLossless || hit.hires => {
                    Some(hit.clone())
                }
                Some(_) => {
                    // A CD lookup may have cached a CD-only edition; a hi-res
                    // request must search again for a hi-res edition.
                    guard.remove(&cache_key);
                    None
                }
                None => None,
            },
            Err(_) => None,
        };
        if let Some(hit) = cached_hit {
            return Ok(hit);
        }

        let queries = common::search_queries(title, artist);
        if queries.is_empty() {
            return Err(DownloadError::NotFound);
        }

        let mut best: Option<(i64, TidalCandidate)> = None;
        for query in queries {
            for candidate in self.search_candidates(&query).await? {
                let Some(score) =
                    score_candidate(title, artist, track.duration_ms, target, &candidate)
                else {
                    continue;
                };
                let better = match &best {
                    None => true,
                    Some((best_score, best_candidate)) => {
                        score > *best_score
                            || (score == *best_score && candidate.hires && !best_candidate.hires)
                    }
                };
                if better {
                    best = Some((score, candidate));
                }
            }
            if best.is_some() {
                break;
            }
        }

        let Some((_, picked)) = best else {
            return Err(DownloadError::NotFound);
        };

        let resolved = ResolvedTrack {
            id: picked.id,
            hires: picked.hires,
        };
        if let Ok(mut guard) = self.matches.lock() {
            guard.insert(cache_key, resolved.clone());
        }
        Ok(resolved)
    }

    /// Searches the Tidal catalog for tracks matching `query`.
    async fn search_candidates(&self, query: &str) -> Result<Vec<TidalCandidate>, DownloadError> {
        let token = self.token("catalog").await?;
        let limit = SEARCH_LIMIT.to_string();
        let url = Url::parse_with_params(
            &format!("{CATALOG_BASE}/search/tracks"),
            &[
                ("countryCode", COUNTRY_CODE),
                ("query", query),
                ("limit", limit.as_str()),
                ("offset", "0"),
            ],
        )
        .map_err(|e| DownloadError::InvalidInput(format!("Failed to build Tidal search URL: {e}")))?;

        let res = self
            .client
            .get(url)
            .bearer_auth(token)
            .send()
            .await
            .map_err(|e| {
                if e.is_timeout() {
                    DownloadError::Timeout
                } else {
                    DownloadError::Network(e.to_string())
                }
            })?;

        if !res.status().is_success() {
            return Err(DownloadError::from_status(res.status()));
        }

        let json: serde_json::Value = res
            .json()
            .await
            .map_err(|e| DownloadError::Network(format!("Failed to parse Tidal search: {e}")))?;

        Ok(parse_candidates(&json))
    }

    /// Resolves a Tidal track through the Loudl lossless segment relay.
    ///
    /// Loudl returns one FLAC stream split into signed fMP4 segments: segment 0
    /// carries the `dfLa` FLAC header and segments 1..N carry the audio frames.
    /// Loudl only serves CD-quality lossless, so this path is used for the
    /// `Lossless` tier; hi-res tracks go through the DASH manifest instead.
    async fn resolve_loudl(&self, track_id: &str) -> Result<ResolvedAsset, DownloadError> {
        let download_url = Url::parse_with_params(
            &format!("{}/api/download", LOUDL_BASE),
            &[
                ("quality", "LOSSLESS"),
                ("url", &format!("https://tidal.com/track/{track_id}")),
            ],
        )
        .map_err(|e| DownloadError::InvalidInput(format!("Failed to build Loudl URL: {e}")))?;

        let res = self
            .client
            .get(download_url)
            .send()
            .await
            .map_err(map_reqwest_error)?;

        if !res.status().is_success() {
            return Err(DownloadError::from_status(res.status()));
        }

        let grant: LoudlGrant = res
            .json()
            .await
            .map_err(|e| DownloadError::Network(format!("Failed to parse Loudl grant: {e}")))?;

        if grant.transport.r#type != "segments"
            || grant.source.container != "flac"
            || grant.transport.tokens.len() < 2
            || grant.transport.tokens.len() > 10_001
            || grant.transport.tokens.len() != grant.transport.cache_keys.len()
            || !is_valid_loudl_value(&grant.id)
            || !grant
                .transport
                .tokens
                .iter()
                .all(|token| is_valid_loudl_token(token))
            || !grant
                .transport
                .cache_keys
                .iter()
                .all(|key| is_valid_loudl_value(key))
        {
            return Err(DownloadError::QualityUnavailable);
        }

        let mut segments = Vec::with_capacity(grant.transport.tokens.len());
        for (index, (token, cache_key)) in grant
            .transport
            .tokens
            .iter()
            .zip(grant.transport.cache_keys.iter())
            .enumerate()
        {
            let segment_url = Url::parse_with_params(
                &format!("{}/api/download/{}/segment/{}", LOUDL_BASE, grant.id, index),
                &[("v", cache_key.as_str())],
            )
            .map_err(|e| DownloadError::InvalidInput(format!("Failed to build segment URL: {e}")))?;
            segments.push(AssetSegment {
                url: segment_url.to_string(),
                headers: vec![("Authorization".into(), format!("Bearer {token}"))],
            });
        }

        let mut segments = segments.into_iter();
        let init = segments.next().ok_or(DownloadError::QualityUnavailable)?;
        let media: Vec<AssetSegment> = segments.collect();
        if media.is_empty() {
            return Err(DownloadError::QualityUnavailable);
        }

        Ok(ResolvedAsset {
            url: init.url.clone(),
            headers: Vec::new(),
            quality: QualityTier::Lossless,
            sample_rate: None,
            bit_depth: None,
            ext: "flac".into(),
            expected_bytes: grant.source.approx_bytes,
            format: AssetFormat::FragmentedFlac { init, media },
        })
    }

    /// Resolves a Tidal track through the DASH manifest endpoint.
    ///
    /// Fetches the MPD, picks the best FLAC representation, probes the init
    /// segment to confirm the real bit depth / sample rate, and returns the
    /// signed fMP4 segments (through the media proxy when it is healthy).
    async fn resolve_manifest(
        &self,
        track_id: &str,
        hires: bool,
        target: QualityTier,
    ) -> Result<ResolvedAsset, DownloadError> {
        let token = self.token("stream").await?;
        let quality_str = if hires {
            "HI_RES_LOSSLESS"
        } else {
            "LOSSLESS"
        };

        let manifest_url = Url::parse_with_params(
            &format!("{}/manifests", STREAM_BASE),
            &[("id", track_id), ("quality", quality_str)],
        )
        .map_err(|e| DownloadError::InvalidInput(format!("Failed to build manifest URL: {e}")))?;

        let res = self
            .client
            .get(manifest_url)
            .bearer_auth(token)
            .send()
            .await
            .map_err(map_reqwest_error)?;

        if !res.status().is_success() {
            return Err(DownloadError::from_status(res.status()));
        }

        let body = read_body_limited(res, MAX_MANIFEST_JSON_BYTES).await?;
        let json: ManifestResponse = serde_json::from_slice(&body)
            .map_err(|e| DownloadError::Network(format!("Failed to parse manifest response: {e}")))?;

        if json.data.attributes.track_presentation != "FULL" {
            return Err(DownloadError::NotFound);
        }

        let manifest_uri = Url::parse(&json.data.attributes.uri)
            .map_err(|e| DownloadError::Network(format!("Invalid manifest URI: {e}")))?;
        if !is_allowed_tidal_url(&manifest_uri) {
            return Err(DownloadError::Network(
                "Tidal manifest URI points to an unexpected host".into(),
            ));
        }

        let mpd_bytes = self
            .fetch_bytes(manifest_uri.as_str(), &[], MAX_MPD_BYTES)
            .await?;
        let mpd = std::str::from_utf8(&mpd_bytes)
            .map_err(|_| DownloadError::Network("Tidal manifest is not valid UTF-8".into()))?;
        let dash = parse_mpd_flac(mpd, target)?.ok_or(DownloadError::QualityUnavailable)?;

        let proxy = self.proxy_url().await.ok();
        let init_url = wrap_with_proxy(proxy.as_deref(), &dash.initialization)?;
        let mut media = Vec::with_capacity(dash.segment_count);
        for index in 0..dash.segment_count {
            let number = dash.start_number + index as u64;
            let expanded = dash
                .media_template
                .replace(NUMBER_TOKEN, &number.to_string());
            let raw = Url::parse(&expanded)
                .map_err(|e| DownloadError::Network(format!("Invalid media segment URL: {e}")))?;
            if !is_allowed_tidal_url(&raw) {
                return Err(DownloadError::Network(
                    "Tidal media segment points to an unexpected host".into(),
                ));
            }
            let final_url = wrap_with_proxy(proxy.as_deref(), &raw)?;
            media.push(AssetSegment {
                url: final_url.to_string(),
                headers: Vec::new(),
            });
        }

        let init = AssetSegment {
            url: init_url.to_string(),
            headers: Vec::new(),
        };

        // Probe the init segment so the advertised tier and metadata reflect
        // the real STREAMINFO before the job starts downloading.
        let init_bytes = self
            .fetch_bytes(init.url.as_str(), &init.headers, MAX_INIT_BYTES)
            .await?;
        let info = fmp4_flac::stream_info_from_init(&init_bytes).map_err(|_| {
            DownloadError::Network("Tidal init segment is not valid fMP4 FLAC".into())
        })?;
        let detected_tier = info.quality_tier();
        if detected_tier < target {
            return Err(DownloadError::QualityUnavailable);
        }

        Ok(ResolvedAsset {
            url: init.url.clone(),
            headers: Vec::new(),
            quality: detected_tier,
            sample_rate: Some(info.sample_rate),
            bit_depth: Some(info.bit_depth),
            ext: "flac".into(),
            expected_bytes: dash.estimated_bytes(),
            format: AssetFormat::FragmentedFlac { init, media },
        })
    }

    /// Fetches a small remote resource with a hard byte cap.
    async fn fetch_bytes(
        &self,
        url: &str,
        headers: &[(String, String)],
        max_bytes: usize,
    ) -> Result<Vec<u8>, DownloadError> {
        let mut request = self.client.get(url);
        for (name, value) in headers {
            request = request.header(name.as_str(), value.as_str());
        }
        let response = request.send().await.map_err(map_reqwest_error)?;
        if !response.status().is_success() {
            return Err(DownloadError::from_status(response.status()));
        }
        read_body_limited(response, max_bytes).await
    }
}

impl DownloadProvider for TidalProvider {
    fn id(&self) -> &'static str {
        ID
    }

    fn display_name(&self) -> &'static str {
        NAME
    }

    fn supported_qualities(&self) -> &'static [QualityTier] {
        SUPPORTED
    }

    fn resolve_asset<'a>(
        &'a self,
        track: &'a TrackRef,
        target: QualityTier,
    ) -> BoxFuture<'a, Result<ResolvedAsset, DownloadError>> {
        Box::pin(async move {
            let resolved = self.resolve_track_id(track, target).await?;

            match target {
                QualityTier::HiResLossless => {
                    // Loudl only serves CD lossless, so hi-res must come from
                    // the stream manifest. Catalog entries without a hi-res
                    // tag are rejected before spending a manifest lookup.
                    if !resolved.hires {
                        return Err(DownloadError::QualityUnavailable);
                    }
                    self.resolve_manifest(&resolved.id, true, QualityTier::HiResLossless)
                        .await
                }
                QualityTier::Lossless => {
                    // Prefer Loudl CD lossless segments when available.
                    match self.resolve_loudl(&resolved.id).await {
                        Ok(asset) => return Ok(asset),
                        Err(err) if !err.should_fallback() => return Err(err),
                        Err(_) => {} // fall through to DASH manifest
                    }
                    self.resolve_manifest(&resolved.id, false, QualityTier::Lossless)
                        .await
                }
                QualityTier::Standard => Err(DownloadError::QualityUnavailable),
            }
        })
    }
}

/// Tidal track IDs are short numeric strings.
fn is_tidal_track_id(id: &str) -> bool {
    !id.is_empty() && id.len() <= 24 && id.bytes().all(|b| b.is_ascii_digit())
}

/// Extracts streamable candidates from a Tidal `search/tracks` response.
fn parse_candidates(json: &serde_json::Value) -> Vec<TidalCandidate> {
    let Some(items) = json.get("items").and_then(|v| v.as_array()) else {
        return Vec::new();
    };
    items
        .iter()
        .filter_map(|item| {
            if !item.get("allowStreaming").and_then(|v| v.as_bool()).unwrap_or(true)
                || !item.get("streamReady").and_then(|v| v.as_bool()).unwrap_or(true)
            {
                return None;
            }
            let id = match item.get("id") {
                Some(serde_json::Value::String(s)) if !s.is_empty() => s.clone(),
                Some(serde_json::Value::Number(n)) => n.to_string(),
                _ => return None,
            };
            let title = item.get("title").and_then(|v| v.as_str())?.trim();
            if title.is_empty() {
                return None;
            }
            let artists: Vec<String> = item
                .get("artists")
                .and_then(|v| v.as_array())
                .map(|arr| {
                    arr.iter()
                        .filter_map(|a| a.get("name").and_then(|v| v.as_str()))
                        .map(str::trim)
                        .filter(|s| !s.is_empty())
                        .map(str::to_string)
                        .collect()
                })
                .unwrap_or_default();
            if artists.is_empty() {
                return None;
            }
            let duration_seconds = item.get("duration").and_then(|v| v.as_i64()).unwrap_or(0);
            let hires = item
                .pointer("/mediaMetadata/tags")
                .and_then(|v| v.as_array())
                .map(|tags| {
                    tags.iter()
                        .any(|t| t.as_str() == Some("HIRES_LOSSLESS"))
                })
                .unwrap_or(false);
            let popularity = item.get("popularity").and_then(|v| v.as_i64()).unwrap_or(0);
            Some(TidalCandidate {
                id,
                title: title.to_string(),
                artists,
                duration_seconds,
                hires,
                popularity,
            })
        })
        .collect()
}

/// Scores a Tidal candidate against the requested track. Returns `None` when
/// the candidate is not a credible match.
fn score_candidate(
    query_title: &str,
    query_artist: &str,
    duration_ms: Option<u64>,
    target: QualityTier,
    candidate: &TidalCandidate,
) -> Option<i64> {
    common::score_media_candidate(
        query_title,
        query_artist,
        duration_ms,
        target,
        &common::MediaCandidate {
            title: candidate.title.clone(),
            artists: candidate.artists.clone(),
            duration_seconds: candidate.duration_seconds,
            hires: candidate.hires,
            popularity: candidate.popularity,
        },
    )
}

async fn read_body_limited(
    response: reqwest::Response,
    max_bytes: usize,
) -> Result<Vec<u8>, DownloadError> {
    common::read_body_limited(response, max_bytes, "Tidal").await
}

/// Loudl grant IDs and cache keys use the relay's safe identifier charset.
fn is_valid_loudl_value(value: &str) -> bool {
    !value.is_empty()
        && value.len() <= 128
        && value
            .bytes()
            .all(|byte| byte.is_ascii_alphanumeric() || matches!(byte, b':' | b'_' | b'-'))
}

fn is_valid_loudl_token(token: &str) -> bool {
    !token.is_empty()
        && token.len() <= 8192
        && token.bytes().all(|byte| {
            byte.is_ascii_alphanumeric()
                || matches!(byte, b'.' | b'_' | b'~' | b'+' | b'/' | b'=' | b'-')
        })
}

/// Only Tidal-owned HTTPS hosts are accepted for manifest and media URLs.
fn is_allowed_tidal_url(url: &Url) -> bool {
    if url.scheme() != "https"
        || !url.username().is_empty()
        || !url.password().map_or(true, |p| p.is_empty())
        || !matches!(url.port(), None | Some(443))
    {
        return false;
    }
    let Some(host) = url.host_str() else {
        return false;
    };
    let host = host.to_ascii_lowercase();
    host == "tidal.com"
        || host.ends_with(".tidal.com")
        || host == "tidalhifi.com"
        || host.ends_with(".tidalhifi.com")
}

fn wrap_with_proxy(proxy: Option<&str>, target: &Url) -> Result<Url, DownloadError> {
    match proxy {
        Some(base) => Url::parse_with_params(
            &format!("{}/proxy/segment", base.trim_end_matches('/')),
            &[("url", target.as_str())],
        )
        .map_err(|e| DownloadError::Network(format!("Failed to build Tidal proxy URL: {e}"))),
        None => Ok(target.clone()),
    }
}

fn manifest_error(message: &str) -> DownloadError {
    DownloadError::Network(format!("Invalid Tidal DASH manifest: {message}"))
}

/// Decodes the small set of XML entities Tidal uses in MPD attributes.
fn decode_xml_entities(value: &str) -> String {
    if !value.contains('&') {
        return value.to_string();
    }
    let mut out = String::with_capacity(value.len());
    let mut rest = value;
    while let Some(pos) = rest.find('&') {
        out.push_str(&rest[..pos]);
        let after = &rest[pos..];
        let decoded = after.find(';').and_then(|end| {
            let entity = &after[1..end];
            let ch = match entity {
                "amp" => Some('&'),
                "quot" => Some('"'),
                "apos" => Some('\''),
                "lt" => Some('<'),
                "gt" => Some('>'),
                _ => entity
                    .strip_prefix("#x")
                    .or_else(|| entity.strip_prefix("#X"))
                    .and_then(|hex| u32::from_str_radix(hex, 16).ok())
                    .or_else(|| entity.strip_prefix('#').and_then(|dec| dec.parse::<u32>().ok()))
                    .and_then(char::from_u32),
            };
            ch.map(|ch| (ch, end))
        });
        if let Some((ch, end)) = decoded {
            out.push(ch);
            rest = &after[end + 1..];
        } else {
            out.push('&');
            rest = &after[1..];
        }
    }
    out.push_str(rest);
    out
}

/// Reads an attribute from an XML opening tag, requiring whitespace before
/// the attribute name and `=` right after it.
fn xml_attr(tag: &str, name: &str) -> Option<String> {
    let bytes = tag.as_bytes();
    let mut offset = 0usize;
    while let Some(rel) = tag[offset..].find(name) {
        let pos = offset + rel;
        offset = pos + name.len();
        let before_ok = pos == 0 || bytes[pos - 1].is_ascii_whitespace();
        let after = pos + name.len();
        if !before_ok || bytes.get(after) != Some(&b'=') {
            continue;
        }
        let mut cursor = after + 1;
        while cursor < bytes.len() && bytes[cursor].is_ascii_whitespace() {
            cursor += 1;
        }
        let quote = *bytes.get(cursor)?;
        if quote != b'"' && quote != b'\'' {
            return None;
        }
        cursor += 1;
        let start = cursor;
        while cursor < bytes.len() && bytes[cursor] != quote {
            cursor += 1;
        }
        if cursor >= bytes.len() {
            return None;
        }
        return Some(decode_xml_entities(&tag[start..cursor]));
    }
    None
}

/// Returns the opening tag of the first `<tag ...>` element in `text`.
fn find_open_tag<'a>(text: &'a str, tag: &str) -> Option<&'a str> {
    let pattern = format!("<{tag}");
    let mut offset = 0usize;
    while let Some(rel) = text[offset..].find(&pattern) {
        let start = offset + rel;
        let after_name = &text[start + pattern.len()..];
        let boundary = after_name
            .chars()
            .next()
            .is_some_and(|ch| ch.is_whitespace() || ch == '>' || ch == '/');
        if boundary {
            let end = text[start..].find('>')?;
            return Some(&text[start..=start + end]);
        }
        offset = start + pattern.len();
    }
    None
}

/// Extracts every complete `<Representation ...>...</Representation>` block.
fn representation_blocks(mpd: &str) -> Vec<&str> {
    const OPEN: &str = "<Representation";
    const CLOSE: &str = "</Representation>";
    let mut blocks = Vec::new();
    let mut offset = 0usize;
    while let Some(rel) = mpd[offset..].find(OPEN) {
        let start = offset + rel;
        let after_name = &mpd[start + OPEN.len()..];
        let boundary = after_name
            .chars()
            .next()
            .is_some_and(|ch| ch.is_whitespace() || ch == '>' || ch == '/');
        if !boundary {
            offset = start + 1;
            continue;
        }
        let Some(open_rel) = mpd[start..].find('>') else {
            break;
        };
        let open_end = start + open_rel;
        let content_start = open_end + 1;
        if mpd[start..=open_end].trim_end().ends_with("/>") {
            offset = content_start;
            continue;
        }
        let Some(close_rel) = mpd[content_start..].find(CLOSE) else {
            break;
        };
        let close_end = content_start + close_rel + CLOSE.len();
        blocks.push(&mpd[start..close_end]);
        offset = close_end;
    }
    blocks
}

/// Counts segments and total duration ticks from a `SegmentTimeline`.
fn parse_segment_timeline(block: &str) -> Result<(usize, u64), DownloadError> {
    let Some(timeline_start) = block.find("<SegmentTimeline") else {
        return Err(manifest_error("FLAC representation has no SegmentTimeline"));
    };
    let timeline = &block[timeline_start..];
    let Some(open_end) = timeline.find('>') else {
        return Err(manifest_error("truncated SegmentTimeline"));
    };
    let Some(close_rel) = timeline[open_end + 1..].find("</SegmentTimeline>") else {
        return Err(manifest_error("truncated SegmentTimeline"));
    };
    let content = &timeline[open_end + 1..open_end + 1 + close_rel];

    let mut segment_count = 0usize;
    let mut duration_ticks = 0u64;
    let mut offset = 0usize;
    while let Some(rel) = content[offset..].find("<S") {
        let start = offset + rel;
        let after = &content[start + 2..];
        let boundary = after
            .chars()
            .next()
            .is_some_and(|ch| ch.is_whitespace() || ch == '>');
        if !boundary {
            offset = start + 2;
            continue;
        }
        let Some(open_end) = after.find('>') else {
            return Err(manifest_error("truncated S element"));
        };
        let tag = &after[..=open_end];
        if xml_attr(tag, "t").is_some() {
            return Err(manifest_error("explicit segment start times are not supported"));
        }
        let d: u64 = xml_attr(tag, "d")
            .and_then(|value| value.parse().ok())
            .filter(|&value| value > 0)
            .ok_or_else(|| manifest_error("segment timeline has an invalid duration"))?;
        let r: u64 = match xml_attr(tag, "r") {
            Some(value) => value
                .parse()
                .map_err(|_| manifest_error("segment timeline has an invalid repeat"))?,
            None => 0,
        };
        if r > MAX_DASH_SEGMENTS as u64 {
            return Err(manifest_error("too many FLAC segments"));
        }
        let count = r + 1;
        segment_count = segment_count
            .checked_add(count as usize)
            .filter(|&total| total <= MAX_DASH_SEGMENTS)
            .ok_or_else(|| manifest_error("too many FLAC segments"))?;
        let block_ticks = d
            .checked_mul(count)
            .ok_or_else(|| manifest_error("segment duration overflow"))?;
        duration_ticks = duration_ticks
            .checked_add(block_ticks)
            .ok_or_else(|| manifest_error("segment duration overflow"))?;
        offset = start + 2 + open_end + 1;
    }

    if segment_count == 0 {
        return Err(manifest_error("segment timeline is empty"));
    }
    Ok((segment_count, duration_ticks))
}

/// Picks the best FLAC representation from a Tidal DASH manifest.
///
/// Returns `Ok(None)` when the manifest has no FLAC stream that can satisfy
/// `target` (for example a CD-only track requested at hi-res).
fn parse_mpd_flac(mpd: &str, target: QualityTier) -> Result<Option<DashFlac>, DownloadError> {
    let lower = mpd.to_ascii_lowercase();
    if lower.contains("<!doctype") || lower.contains("<!entity") {
        return Err(manifest_error("DTD declarations are not allowed"));
    }

    let mut candidates = Vec::new();
    for block in representation_blocks(mpd) {
        let Some(open_end) = block.find('>') else {
            continue;
        };
        let open_tag = &block[..=open_end];
        if xml_attr(open_tag, "codecs").as_deref() != Some("flac") {
            continue;
        }
        let bandwidth: u64 = xml_attr(open_tag, "bandwidth")
            .and_then(|value| value.parse().ok())
            .filter(|&value| value > 0)
            .ok_or_else(|| manifest_error("FLAC representation has invalid bandwidth"))?;
        let sample_rate: u32 = xml_attr(open_tag, "audioSamplingRate")
            .and_then(|value| value.parse().ok())
            .filter(|value| (8_000..=384_000).contains(value))
            .ok_or_else(|| manifest_error("FLAC representation has invalid sample rate"))?;
        let id = xml_attr(open_tag, "id").unwrap_or_default();
        let id_parts: Vec<&str> = id.split(',').map(str::trim).collect();
        let bit_depth = id_parts
            .get(2)
            .and_then(|value| value.parse::<u16>().ok())
            .filter(|value| (8..=32).contains(value))
            .unwrap_or(0);

        let template = find_open_tag(block, "SegmentTemplate")
            .ok_or_else(|| manifest_error("FLAC representation is missing SegmentTemplate"))?;
        let timescale: u64 = xml_attr(template, "timescale")
            .and_then(|value| value.parse().ok())
            .filter(|&value| (1..=1_000_000).contains(&value))
            .ok_or_else(|| manifest_error("SegmentTemplate has invalid timescale"))?;
        let initialization = xml_attr(template, "initialization")
            .and_then(|value| Url::parse(&value).ok())
            .ok_or_else(|| manifest_error("SegmentTemplate has invalid initialization URL"))?;
        if !is_allowed_tidal_url(&initialization) {
            return Err(manifest_error(
                "initialization URL points to an unexpected host",
            ));
        }
        let media_template = xml_attr(template, "media")
            .ok_or_else(|| manifest_error("SegmentTemplate has no media template"))?;
        if !media_template.contains(NUMBER_TOKEN) {
            return Err(manifest_error("media template is missing $Number$"));
        }
        let start_number: u64 = match xml_attr(template, "startNumber") {
            Some(value) => value
                .parse()
                .map_err(|_| manifest_error("SegmentTemplate has invalid startNumber"))?,
            None => 1,
        };
        if start_number > 1_000_000 {
            return Err(manifest_error("SegmentTemplate has invalid startNumber"));
        }
        let preview = Url::parse(&media_template.replace(NUMBER_TOKEN, &start_number.to_string()))
            .map_err(|_| manifest_error("media template is not a valid URL"))?;
        if !is_allowed_tidal_url(&preview) {
            return Err(manifest_error(
                "media template points to an unexpected host",
            ));
        }

        let (segment_count, duration_ticks) = parse_segment_timeline(block)?;
        let channels = find_open_tag(block, "AudioChannelConfiguration")
            .and_then(|tag| xml_attr(tag, "value"))
            .and_then(|value| value.parse::<u16>().ok())
            .unwrap_or(2);
        if !(1..=8).contains(&channels) {
            return Err(manifest_error("invalid channel count"));
        }

        candidates.push(DashFlac {
            timescale,
            initialization,
            media_template,
            start_number,
            segment_count,
            duration_ticks,
            sample_rate,
            bit_depth,
            channels,
            bandwidth,
        });
    }

    let selected = candidates
        .into_iter()
        .filter(|candidate| {
            target != QualityTier::HiResLossless
                || candidate.bit_depth > 16
                || candidate.sample_rate > 48_000
        })
        .max_by_key(|candidate| (candidate.bit_depth, candidate.sample_rate, candidate.bandwidth));
    Ok(selected)
}

/// Classifies HTTP status codes into [`DownloadError`] values.
trait StatusExt {
    fn from_status(status: reqwest::StatusCode) -> DownloadError;
}

impl StatusExt for DownloadError {
    fn from_status(status: reqwest::StatusCode) -> DownloadError {
        common::error_from_status(status, "Tidal")
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn sample_search() -> serde_json::Value {
        json!({
            "items": [
                {
                    "id": 462695320u64,
                    "title": "Naam Honey Singh",
                    "duration": 217,
                    "allowStreaming": true,
                    "streamReady": true,
                    "popularity": 13,
                    "artists": [{ "name": "Yo Yo Honey Singh" }],
                    "mediaMetadata": { "tags": ["LOSSLESS"] }
                },
                {
                    "id": 79633457u64,
                    "title": "Honey",
                    "duration": 199,
                    "allowStreaming": true,
                    "streamReady": true,
                    "popularity": 79,
                    "artists": [{ "name": "Yo Yo Honey Singh" }],
                    "mediaMetadata": { "tags": ["HIRES_LOSSLESS"] }
                },
                {
                    "id": 42u64,
                    "title": "Naam Honey Singh (Remix)",
                    "duration": 217,
                    "allowStreaming": true,
                    "streamReady": true,
                    "artists": [{ "name": "Yo Yo Honey Singh" }]
                },
                {
                    "id": 43u64,
                    "title": "Naam Honey Singh",
                    "duration": 217,
                    "allowStreaming": false,
                    "streamReady": true,
                    "artists": [{ "name": "Yo Yo Honey Singh" }]
                }
            ]
        })
    }

    #[test]
    fn parses_only_streamable_candidates() {
        let candidates = parse_candidates(&sample_search());
        let ids: Vec<&str> = candidates.iter().map(|c| c.id.as_str()).collect();
        assert_eq!(ids, ["462695320", "79633457", "42"]);
        assert!(!candidates[0].hires);
        assert!(candidates[1].hires);
    }

    #[test]
    fn matches_title_artist_and_rejects_wrong_artist() {
        let candidates = parse_candidates(&sample_search());
        let best = candidates
            .iter()
            .filter_map(|c| {
                score_candidate(
                    "Naam Honey Singh",
                    "Yo Yo Honey Singh",
                    None,
                    QualityTier::HiResLossless,
                    c,
                )
                .map(|s| (s, c))
            })
            .max_by_key(|(s, _)| *s)
            .unwrap();
        assert_eq!(best.1.id, "462695320");

        for candidate in &candidates {
            assert!(score_candidate(
                "Naam Honey Singh",
                "Someone Else",
                None,
                QualityTier::HiResLossless,
                candidate
            )
            .is_none());
        }
    }

    #[test]
    fn rejects_unrequested_remixes_and_enforces_duration() {
        let candidates = parse_candidates(&sample_search());
        let remix = candidates.iter().find(|c| c.id == "42").unwrap();
        assert!(score_candidate(
            "Naam Honey Singh",
            "Yo Yo Honey Singh",
            None,
            QualityTier::Lossless,
            remix
        )
        .is_none());

        let original = candidates.iter().find(|c| c.id == "462695320").unwrap();
        assert!(score_candidate(
            "Naam Honey Singh",
            "Yo Yo Honey Singh",
            Some(217_000),
            QualityTier::Lossless,
            original
        )
        .is_some());
        assert!(score_candidate(
            "Naam Honey Singh",
            "Yo Yo Honey Singh",
            Some(180_000),
            QualityTier::Lossless,
            original
        )
        .is_none());
    }

    #[test]
    fn artist_credits_split_and_normalize() {
        assert_eq!(common::artist_names("Yo Yo Honey Singh"), ["yo yo honey singh"]);
        assert_eq!(
            common::artist_names("Arijit Singh & Shreya Ghoshal"),
            ["arijit singh", "shreya ghoshal"]
        );
        assert_eq!(
            common::artist_names("Daft Punk feat. Pharrell Williams"),
            ["daft punk"]
        );
        assert!(is_tidal_track_id("462695320"));
        assert!(!is_tidal_track_id("dQw4w9WgXcQ"));
    }

    fn sample_mpd(include_hires: bool) -> String {
        let hires = if include_hires {
            r#"<Representation id="FLAC_HIRES,48000,24" codecs="flac" bandwidth="1838214" audioSamplingRate="48000"><AudioChannelConfiguration schemeIdUri="urn:mpeg:dash:23003:3:audio_channel_configuration:2011" value="2"/><SegmentTemplate timescale="48000" initialization="https://sp-ad-fa.audio.tidal.com/hires/init.mp4?token=abc&amp;info=1" media="https://sp-ad-fa.audio.tidal.com/hires/$Number$.mp4?token=abc&amp;info=1" startNumber="1"><SegmentTimeline><S d="188416" r="1"/><S d="136704"/></SegmentTimeline></SegmentTemplate></Representation>"#
        } else {
            ""
        };
        format!(
            r#"<?xml version="1.0" encoding="UTF-8"?><MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static"><Period id="0"><AdaptationSet id="0" contentType="audio" mimeType="audio/mp4"><Representation id="FLAC,44100,16" codecs="flac" bandwidth="1014022" audioSamplingRate="44100"><AudioChannelConfiguration schemeIdUri="urn:mpeg:dash:23003:3:audio_channel_configuration:2011" value="2"/><SegmentTemplate timescale="44100" initialization="https://sp-ad-fa.audio.tidal.com/cd/init.mp4?token=abc&amp;info=1" media="https://sp-ad-fa.audio.tidal.com/cd/$Number$.mp4?token=abc&amp;info=1" startNumber="1"><SegmentTimeline><S d="176128" r="1"/><S d="150685"/></SegmentTimeline></SegmentTemplate></Representation>{hires}</AdaptationSet></Period></MPD>"#
        )
    }

    #[test]
    fn parses_mpd_and_picks_best_flac_representation() {
        let lossless = parse_mpd_flac(&sample_mpd(true), QualityTier::Lossless)
            .unwrap()
            .unwrap();
        assert_eq!(lossless.sample_rate, 48_000);
        assert_eq!(lossless.bit_depth, 24);
        assert_eq!(lossless.segment_count, 3);
        assert_eq!(lossless.start_number, 1);
        assert_eq!(lossless.duration_ticks, 188_416 * 2 + 136_704);
        assert_eq!(lossless.initialization.as_str(),
            "https://sp-ad-fa.audio.tidal.com/hires/init.mp4?token=abc&info=1");
        assert_eq!(lossless.media_template,
            "https://sp-ad-fa.audio.tidal.com/hires/$Number$.mp4?token=abc&info=1");
        assert!(lossless.estimated_bytes().unwrap() > 0);

        let hires = parse_mpd_flac(&sample_mpd(true), QualityTier::HiResLossless)
            .unwrap()
            .unwrap();
        assert_eq!(hires.bit_depth, 24);
        assert_eq!(hires.sample_rate, 48_000);

        let cd_only = parse_mpd_flac(&sample_mpd(false), QualityTier::Lossless)
            .unwrap()
            .unwrap();
        assert_eq!(cd_only.bit_depth, 16);
        assert_eq!(cd_only.sample_rate, 44_100);
        assert!(parse_mpd_flac(&sample_mpd(false), QualityTier::HiResLossless)
            .unwrap()
            .is_none());
    }

    #[test]
    fn rejects_untrusted_or_declared_manifest_content() {
        let evil = sample_mpd(false).replace(
            "https://sp-ad-fa.audio.tidal.com/cd/$Number$.mp4",
            "https://evil.example/cd/$Number$.mp4",
        );
        assert!(matches!(
            parse_mpd_flac(&evil, QualityTier::Lossless),
            Err(DownloadError::Network(_))
        ));

        let dtd = format!("<!DOCTYPE MPD>{}", sample_mpd(false));
        assert!(matches!(
            parse_mpd_flac(&dtd, QualityTier::Lossless),
            Err(DownloadError::Network(_))
        ));

        let bad_template = sample_mpd(false).replace("$Number$", "fixed");
        assert!(matches!(
            parse_mpd_flac(&bad_template, QualityTier::Lossless),
            Err(DownloadError::Network(_))
        ));
    }

    #[test]
    fn validates_loudl_tokens_and_tidal_urls() {
        assert!(is_valid_loudl_value("tidal:462695320"));
        assert!(!is_valid_loudl_value("tidal/../evil"));
        assert!(is_valid_loudl_token("abc_DEF-123.~+/="));
        assert!(!is_valid_loudl_token("bad token\n"));
        assert!(is_allowed_tidal_url(
            &Url::parse("https://sp-ad-fa.audio.tidal.com/a.mp4").unwrap()
        ));
        assert!(!is_allowed_tidal_url(
            &Url::parse("https://tidal.com.evil.example/a.mp4").unwrap()
        ));
        assert!(!is_allowed_tidal_url(
            &Url::parse("http://sp-ad-fa.audio.tidal.com/a.mp4").unwrap()
        ));
    }
}
