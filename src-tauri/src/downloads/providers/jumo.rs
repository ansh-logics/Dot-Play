//! Jumo (Qobuz catalog) lossless download provider.
//!
//! The Jumo relay returns catalog search results that already carry signed
//! `fetchUrls` per format, so no album paging is needed. For each candidate we
//! fetch the format descriptor, download and parse the custom init segment,
//! validate its FLAC STREAMINFO against the requested quality tier, and then
//! hand the encrypted media segments to the transfer layer.

use crate::downloads::jumo_container;
use crate::downloads::jumo_crypto::{
    self, API_ORIGIN, BROWSER_USER_AGENT, FETCH_PATH, SEARCH_PATH,
};
use crate::downloads::providers::common::{
    self, error_from_status, map_reqwest_error, read_body_limited,
};
use crate::downloads::traits::{BoxFuture, DownloadProvider};
use crate::downloads::types::{
    AssetFormat, AssetSegment, DownloadError, QualityTier, ResolvedAsset, TrackRef,
};
use reqwest::StatusCode;
use reqwest::Url;
use serde_json::Value;
use std::collections::HashMap;
use std::sync::Mutex;
use std::time::{Duration, Instant};

const ID: &str = "jumo";
const NAME: &str = "Jumo (Qobuz)";
const REQUEST_TIMEOUT_SEC: u64 = 15;
const REGION_TIMEOUT: Duration = Duration::from_secs(4);
const REGION_TTL: Duration = Duration::from_secs(600);
const REGION_RETRY_TTL: Duration = Duration::from_secs(60);
const MATCH_TTL: Duration = Duration::from_secs(300);
const SEARCH_LIMIT: &str = "10";
const SEARCH_ATTEMPTS: usize = 2;
const MANIFEST_ATTEMPTS: usize = 2;
const INIT_MAX_BYTES: usize = 8 * 1024 * 1024;
const MAX_SEGMENTS: usize = 100_000;
const CD_FORMAT: &str = "6";
const HIRES_FORMATS: &[&str] = &["27", "7"];
const LOSSLESS_FORMATS: &[&str] = &[CD_FORMAT, "27", "7"];
const LOSSLESS_FORMAT_IDS: &[&str] = &["6", "27", "7"];
const SEGMENT_TOKEN: &str = "$SEGMENT$";
const SUPPORTED: &[QualityTier] = &[QualityTier::Lossless, QualityTier::HiResLossless];

#[derive(Clone, Debug)]
struct JumoBootstrap {
    region: String,
    catalog: Option<String>,
    fetched_at: Instant,
}

#[derive(Clone, Debug)]
struct JumoMatch {
    fetch_urls: HashMap<String, String>,
}

struct JumoCandidate {
    match_info: JumoMatch,
    media: common::MediaCandidate,
}

#[derive(Clone, Debug)]
struct JumoManifest {
    effective_format: String,
    content_key: Vec<u8>,
    url_template: String,
    segment_count: usize,
}

pub struct JumoProvider {
    http: reqwest::Client,
    jumo: jumo_crypto::JumoClient,
    bootstrap: Mutex<Option<JumoBootstrap>>,
    matches: Mutex<HashMap<String, (JumoMatch, Instant)>>,
}

impl JumoProvider {
    pub fn new() -> Result<Self, DownloadError> {
        let http = reqwest::Client::builder()
            .timeout(Duration::from_secs(REQUEST_TIMEOUT_SEC))
            .build()
            .map_err(|e| DownloadError::Network(format!("Failed to build HTTP client: {e}")))?;
        let jumo = jumo_crypto::JumoClient::new(http.clone());
        Ok(Self {
            http,
            jumo,
            bootstrap: Mutex::new(None),
            matches: Mutex::new(HashMap::new()),
        })
    }

    /// Returns the cached region code and catalog header token. The region
    /// endpoint is best-effort: on failure we use `US` like the reference
    /// client, but retry the bootstrap sooner than a full cache TTL.
    async fn bootstrap(&self) -> JumoBootstrap {
        if let Ok(guard) = self.bootstrap.lock() {
            if let Some(cached) = guard.as_ref() {
                let ttl = if cached.catalog.is_some() {
                    REGION_TTL
                } else {
                    REGION_RETRY_TTL
                };
                if cached.fetched_at.elapsed() < ttl {
                    return cached.clone();
                }
            }
        }

        let fetched = tokio::time::timeout(REGION_TIMEOUT, self.jumo.fetch_region(1)).await;
        let next = match fetched {
            Ok(Ok(response)) if response.status == StatusCode::OK => JumoBootstrap {
                region: parse_region(&response.body).unwrap_or_else(|| "US".to_string()),
                catalog: response.catalog,
                fetched_at: Instant::now(),
            },
            _ => JumoBootstrap {
                region: "US".to_string(),
                catalog: None,
                fetched_at: Instant::now(),
            },
        };
        if let Ok(mut guard) = self.bootstrap.lock() {
            *guard = Some(next.clone());
        }
        next
    }

    async fn search_candidates(
        &self,
        query: &str,
        bootstrap: &JumoBootstrap,
    ) -> Result<Vec<JumoCandidate>, DownloadError> {
        let url = Url::parse_with_params(
            &format!("{API_ORIGIN}{SEARCH_PATH}"),
            &[
                ("query", query),
                ("offset", "0"),
                ("limit", SEARCH_LIMIT),
                ("region", bootstrap.region.as_str()),
                ("view", "ui"),
            ],
        )
        .map_err(|e| DownloadError::InvalidInput(format!("Failed to build Jumo search URL: {e}")))?;

        let mut headers = vec![("x-jumo-accept-encoding", "gzip")];
        if let Some(catalog) = bootstrap.catalog.as_deref() {
            headers.push(("x-jumo-catalog", catalog));
        }
        let response = self
            .jumo
            .api_get(url.as_str(), &headers, SEARCH_ATTEMPTS)
            .await?;
        if response.status != StatusCode::OK {
            return Err(error_from_status(response.status, "Jumo"));
        }
        parse_search(&response.body)
            .ok_or_else(|| DownloadError::Network("Jumo returned malformed search results".into()))
    }

    async fn resolve_match(
        &self,
        track: &TrackRef,
        target: QualityTier,
        bootstrap: &JumoBootstrap,
    ) -> Result<JumoMatch, DownloadError> {
        let title = track.title.trim();
        if title.is_empty() {
            return Err(DownloadError::InvalidInput("Track title is empty".into()));
        }
        let artist = track.artist.trim();
        let queries = common::search_queries(title, artist);
        if queries.is_empty() {
            return Err(DownloadError::NotFound);
        }

        let cache_key = common::match_cache_key(track);
        if let Ok(mut guard) = self.matches.lock() {
            if let Some((hit, fetched_at)) = guard.get(&cache_key) {
                if fetched_at.elapsed() < MATCH_TTL {
                    return Ok(hit.clone());
                }
                guard.remove(&cache_key);
            }
        }

        let mut best: Option<(i64, JumoCandidate)> = None;
        for query in queries {
            let candidates = self.search_candidates(&query, bootstrap).await?;
            for candidate in candidates {
                if !has_lossless_format(&candidate.match_info.fetch_urls) {
                    continue;
                }
                let Some(score) = common::score_media_candidate(
                    title,
                    artist,
                    track.duration_ms,
                    target,
                    &candidate.media,
                ) else {
                    continue;
                };
                let better = best
                    .as_ref()
                    .is_none_or(|(best_score, _)| score > *best_score);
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
        let matched = picked.match_info;
        if let Ok(mut guard) = self.matches.lock() {
            guard.insert(cache_key, (matched.clone(), Instant::now()));
        }
        Ok(matched)
    }

    async fn fetch_manifest(
        &self,
        fetch_url: &str,
        requested_format: &str,
    ) -> Result<Option<JumoManifest>, DownloadError> {
        let response = self.jumo.api_get(fetch_url, &[], MANIFEST_ATTEMPTS).await?;
        match response.status.as_u16() {
            200 => {}
            400 | 404 | 410 => return Ok(None),
            429 => {
                return Err(DownloadError::RateLimited {
                    retry_after_secs: None,
                });
            }
            401 | 403 => return Err(DownloadError::AuthRequired),
            code if (500..=599).contains(&code) => {
                return Err(DownloadError::Network(format!(
                    "Jumo server error {code}"
                )));
            }
            code => {
                return Err(DownloadError::Network(format!(
                    "Unexpected Jumo manifest HTTP status {code}"
                )));
            }
        }
        Ok(parse_manifest(&response.body, requested_format))
    }

    async fn fetch_init(&self, url: &str) -> Result<Vec<u8>, DownloadError> {
        let parsed = parse_allowed_media_url(url)?;
        let response = self
            .http
            .get(parsed)
            .header(reqwest::header::USER_AGENT, BROWSER_USER_AGENT)
            .header(reqwest::header::ACCEPT_ENCODING, "identity")
            .send()
            .await
            .map_err(map_reqwest_error)?;
        if !response.status().is_success() {
            return Err(error_from_status(response.status(), "Jumo"));
        }
        read_body_limited(response, INIT_MAX_BYTES, "Jumo").await
    }

    async fn resolve_format(
        &self,
        manifest: &JumoManifest,
        target: QualityTier,
    ) -> Result<Option<ResolvedAsset>, DownloadError> {
        let effective_format = manifest.effective_format.as_str();
        if effective_format == "5" {
            return Ok(None);
        }
        if target == QualityTier::HiResLossless && effective_format == CD_FORMAT {
            // Requesting a hi-res descriptor can still return the CD stream
            // for tracks without a hi-res version; don't download its init.
            return Ok(None);
        }

        let init_url = manifest.url_template.replace(SEGMENT_TOKEN, "0");
        let init_bytes = self.fetch_init(&init_url).await?;
        let init = jumo_container::parse_init(&init_bytes)?;
        if init.kind != "flac" {
            return Err(DownloadError::QualityUnavailable);
        }
        if init.table.is_empty() || init.table.len() != manifest.segment_count {
            return Err(DownloadError::Verification(format!(
                "Jumo init table has {} segments but manifest lists {}",
                init.table.len(),
                manifest.segment_count
            )));
        }
        let detected = QualityTier::from_pcm_spec(init.sample_rate, init.bit_depth);
        if detected < target {
            return Ok(None);
        }

        let mut media = Vec::with_capacity(manifest.segment_count);
        for index in 1..=manifest.segment_count {
            let segment_url = manifest.url_template.replace(SEGMENT_TOKEN, &index.to_string());
            let parsed = parse_allowed_media_url(&segment_url)?;
            media.push(AssetSegment {
                url: parsed.to_string(),
                headers: vec![(
                    reqwest::header::USER_AGENT.as_str().to_string(),
                    BROWSER_USER_AGENT.to_string(),
                )],
            });
        }
        let table: Vec<u64> = init.table.iter().map(|entry| entry.byte_length).collect();
        if table.iter().any(|length| *length == 0) {
            return Err(DownloadError::Verification(
                "Jumo init segment table contains an empty segment".into(),
            ));
        }
        let expected_bytes = Some(init.total_audio_bytes());
        Ok(Some(ResolvedAsset {
            url: init_url,
            headers: vec![(
                reqwest::header::USER_AGENT.as_str().to_string(),
                BROWSER_USER_AGENT.to_string(),
            )],
            quality: detected,
            sample_rate: Some(init.sample_rate),
            bit_depth: Some(init.bit_depth),
            ext: "flac".into(),
            expected_bytes,
            format: AssetFormat::JumoFlac {
                header: init.header,
                content_key: manifest.content_key.clone(),
                table,
                media,
            },
        }))
    }
}

impl Default for JumoProvider {
    fn default() -> Self {
        Self::new().expect("reqwest client should build")
    }
}

impl DownloadProvider for JumoProvider {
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
            if !SUPPORTED.contains(&target) {
                return Err(DownloadError::QualityUnavailable);
            }
            let bootstrap = self.bootstrap().await;
            let matched = self.resolve_match(track, target, &bootstrap).await?;
            let formats: &[&str] = if target == QualityTier::HiResLossless {
                HIRES_FORMATS
            } else {
                LOSSLESS_FORMATS
            };

            let mut last_error: Option<DownloadError> = None;
            let mut only_cd_found = false;
            for format in formats {
                let Some(fetch_url) = matched.fetch_urls.get(*format) else {
                    continue;
                };
                let manifest = match self.fetch_manifest(fetch_url, format).await {
                    Ok(Some(manifest)) => manifest,
                    Ok(None) => continue,
                    Err(err) if err.should_fallback() => {
                        last_error = Some(err);
                        continue;
                    }
                    Err(err) => return Err(err),
                };
                if manifest.effective_format == CD_FORMAT && target == QualityTier::HiResLossless {
                    only_cd_found = true;
                    continue;
                }
                match self.resolve_format(&manifest, target).await {
                    Ok(Some(asset)) => return Ok(asset),
                    Ok(None) => {
                        if manifest.effective_format == CD_FORMAT
                            && target == QualityTier::HiResLossless
                        {
                            only_cd_found = true;
                        }
                    }
                    Err(err) if err.should_fallback() => {
                        last_error = Some(err);
                    }
                    Err(err) => return Err(err),
                }
            }

            if let Some(err) = last_error {
                return Err(err);
            }
            if only_cd_found {
                return Err(DownloadError::QualityUnavailable);
            }
            if matched
                .fetch_urls
                .keys()
                .any(|key| LOSSLESS_FORMAT_IDS.contains(&key.as_str()))
            {
                Err(DownloadError::QualityUnavailable)
            } else {
                Err(DownloadError::NotFound)
            }
        })
    }
}

fn parse_region(body: &str) -> Option<String> {
    let json: Value = serde_json::from_str(body).ok()?;
    let raw = json.get("default")?.as_str()?.trim();
    if raw.len() == 2 && raw.bytes().all(|b| b.is_ascii_alphabetic()) {
        Some(raw.to_ascii_uppercase())
    } else {
        None
    }
}

fn value_id(value: &Value) -> Option<String> {
    let id = match value {
        Value::String(s) => s.trim().to_string(),
        Value::Number(n) => n.to_string(),
        _ => return None,
    };
    if !id.is_empty() && id.len() <= 48 && id.bytes().all(|b| b.is_ascii_alphanumeric()) {
        Some(id)
    } else {
        None
    }
}

fn value_i64(value: &Value) -> Option<i64> {
    match value {
        Value::Number(n) => n.as_i64().or_else(|| n.as_f64().map(|f| f as i64)),
        Value::String(s) => s.trim().parse::<i64>().ok(),
        _ => None,
    }
}

fn parse_search(body: &str) -> Option<Vec<JumoCandidate>> {
    let json: Value = serde_json::from_str(body).ok()?;
    let items = json.pointer("/tracks/items")?.as_array()?;
    Some(items.iter().filter_map(parse_search_item).collect())
}

fn parse_search_item(item: &Value) -> Option<JumoCandidate> {
    let track_id = value_id(item.get("id")?)?;
    let title = item.get("title")?.as_str()?.trim();
    if title.is_empty() {
        return None;
    }
    let album_id = item
        .pointer("/album/id")
        .and_then(value_id)
        .unwrap_or_default();
    let version = item
        .get("version")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .unwrap_or("");
    let display_title = if version.is_empty() || title.to_lowercase().contains(&version.to_lowercase()) {
        title.to_string()
    } else {
        format!("{title} ({version})")
    };

    let performer = item
        .pointer("/performer/name")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty());
    let album_artist = item
        .pointer("/album/artist/name")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty());
    let first_artist = item
        .get("artists")
        .and_then(|v| v.as_array())
        .and_then(|artists| artists.first())
        .and_then(|artist| artist.get("name"))
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty());
    let raw_artist = performer.or(album_artist).or(first_artist)?;
    let artists = jumo_artists(item, raw_artist);

    let duration_seconds = item
        .get("duration")
        .and_then(value_i64)
        .filter(|seconds| (1..=86_400).contains(seconds))
        .unwrap_or(0);
    let hires = item
        .get("hires")
        .and_then(|v| v.as_bool())
        .unwrap_or(false)
        || item
            .get("maximum_bit_depth")
            .and_then(value_i64)
            .is_some_and(|depth| depth > 16);

    let fetch_obj = item.get("fetchUrls")?.as_object()?;
    let mut fetch_urls = HashMap::new();
    for (format, value) in fetch_obj {
        let Some(raw) = value.as_str().map(str::trim).filter(|s| !s.is_empty()) else {
            continue;
        };
        if is_allowed_fetch_url(raw) {
            fetch_urls.insert(format.trim().to_string(), raw.to_string());
        }
    }
    if fetch_urls.is_empty() {
        return None;
    }

    let _ = (track_id, album_id);
    Some(JumoCandidate {
        match_info: JumoMatch { fetch_urls },
        media: common::MediaCandidate {
            title: display_title,
            artists,
            duration_seconds,
            hires,
            popularity: 0,
        },
    })
}

/// Main artists for a Jumo track. The `performers` credit lists every
/// contributor as `Name, Role, Role - ...`; only `MainArtist` entries are
/// kept so a query for a featured artist still matches, while producers and
/// composers do not count as the song's artist.
fn jumo_artists(item: &Value, primary: &str) -> Vec<String> {
    let mut artists = vec![primary.to_string()];
    let Some(credit) = item.get("performers").and_then(|v| v.as_str()) else {
        return artists;
    };
    for entry in credit.split(" - ") {
        let mut fields = entry.split(',').map(str::trim);
        let Some(name) = fields.next().filter(|name| !name.is_empty()) else {
            continue;
        };
        let is_main = fields.any(|role| role.eq_ignore_ascii_case("MainArtist"));
        if is_main && !artists.iter().any(|existing| existing.eq_ignore_ascii_case(name)) {
            artists.push(name.to_string());
        }
    }
    artists
}

fn has_lossless_format(fetch_urls: &HashMap<String, String>) -> bool {
    LOSSLESS_FORMAT_IDS
        .iter()
        .any(|format| fetch_urls.contains_key(*format))
}

fn parse_manifest(body: &str, requested_format: &str) -> Option<JumoManifest> {
    let json: Value = serde_json::from_str(body).ok()?;
    let qb = json.get("qb")?;
    if qb.get("preview").and_then(|v| v.as_bool()).unwrap_or(false) {
        return None;
    }
    let url_template = qb.get("url_template")?.as_str()?.trim();
    if !url_template.contains(SEGMENT_TOKEN) {
        return None;
    }
    let init_preview = url_template.replace(SEGMENT_TOKEN, "0");
    if !is_allowed_media_url(&init_preview) {
        return None;
    }
    let segment_count = qb
        .get("n_segments")
        .and_then(value_i64)
        .and_then(|value| usize::try_from(value).ok())?;
    if segment_count == 0 || segment_count > MAX_SEGMENTS {
        return None;
    }
    let content_key_raw = qb.get("content_key")?.as_str()?.trim();
    let content_key = decode_hex_key(content_key_raw)?;
    let effective_format = qb
        .get("effective_format")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or(requested_format);
    if !matches!(effective_format, "5" | "6" | "7" | "27") {
        return None;
    }
    Some(JumoManifest {
        effective_format: effective_format.to_string(),
        content_key,
        url_template: url_template.to_string(),
        segment_count,
    })
}

fn decode_hex_key(raw: &str) -> Option<Vec<u8>> {
    if raw.len() != 32 && raw.len() != 64 {
        return None;
    }
    let mut out = Vec::with_capacity(raw.len() / 2);
    let bytes = raw.as_bytes();
    for pair in bytes.chunks_exact(2) {
        let hi = (pair[0] as char).to_digit(16)?;
        let lo = (pair[1] as char).to_digit(16)?;
        out.push(((hi << 4) | lo) as u8);
    }
    Some(out)
}

fn is_allowed_fetch_url(raw: &str) -> bool {
    let Ok(url) = Url::parse(raw) else {
        return false;
    };
    let api_host = Url::parse(API_ORIGIN)
        .ok()
        .and_then(|api| api.host_str().map(str::to_string));
    url.scheme() == "https"
        && url.username().is_empty()
        && url.password().map_or(true, |p| p.is_empty())
        && matches!(url.port(), None | Some(443))
        && url.fragment().is_none()
        && url.host_str() == api_host.as_deref()
        && url.path() == FETCH_PATH
        && url.query().is_some_and(|query| !query.is_empty())
}

fn is_allowed_media_url(raw: &str) -> bool {
    let Ok(url) = Url::parse(raw) else {
        return false;
    };
    if url.scheme() != "https"
        || !url.username().is_empty()
        || !url.password().map_or(true, |p| p.is_empty())
        || !matches!(url.port(), None | Some(443))
        || url.fragment().is_some()
    {
        return false;
    }
    let Some(host) = url.host_str().map(str::to_ascii_lowercase) else {
        return false;
    };
    host == "qobuz.com"
        || host.ends_with(".qobuz.com")
        || host == "akamaized.net"
        || host.ends_with(".akamaized.net")
}

fn parse_allowed_media_url(raw: &str) -> Result<Url, DownloadError> {
    if !is_allowed_media_url(raw) {
        return Err(DownloadError::Network(
            "Jumo manifest points to an unexpected media host".into(),
        ));
    }
    Url::parse(raw).map_err(|e| DownloadError::Network(format!("Invalid Jumo media URL: {e}")))
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn sample_search() -> String {
        json!({
            "tracks": {
                "items": [
                    {
                        "id": 359049248u64,
                        "title": "Naam Honey Singh",
                        "version": null,
                        "duration": 217,
                        "maximum_bit_depth": 16,
                        "hires": false,
                        "performer": { "name": "Yo Yo Honey Singh" },
                        "album": { "id": "fri0wznpu2ljc", "artist": { "name": "Yo Yo Honey Singh" } },
                        "fetchUrls": {
                            "5": "https://jumo-catalog-api.proxy121a.workers.dev/yfakkozfpldtvzufthhq?p=mp3",
                            "6": "https://jumo-catalog-api.proxy121a.workers.dev/yfakkozfpldtvzufthhq?p=cd",
                            "27": "https://jumo-catalog-api.proxy121a.workers.dev/yfakkozfpldtvzufthhq?p=hires"
                        }
                    },
                    {
                        "id": 42u64,
                        "title": "Naam Honey Singh",
                        "version": "Remix",
                        "duration": 217,
                        "performer": { "name": "Yo Yo Honey Singh" },
                        "album": { "id": "other" },
                        "fetchUrls": {
                            "6": "https://jumo-catalog-api.proxy121a.workers.dev/yfakkozfpldtvzufthhq?p=remix"
                        }
                    },
                    {
                        "id": 43u64,
                        "title": "Naam Honey Singh",
                        "duration": 217,
                        "performer": { "name": "Someone Else" },
                        "album": { "id": "other" },
                        "fetchUrls": {
                            "6": "https://jumo-catalog-api.proxy121a.workers.dev/yfakkozfpldtvzufthhq?p=wrong"
                        }
                    },
                    {
                        "id": 44u64,
                        "title": "Naam Honey Singh",
                        "duration": 217,
                        "performer": { "name": "Yo Yo Honey Singh" },
                        "album": { "id": "other" },
                        "fetchUrls": {
                            "6": "https://evil.example/yfakkozfpldtvzufthhq?p=wrong"
                        }
                    }
                ]
            }
        })
        .to_string()
    }

    #[test]
    fn parses_region_default() {
        assert_eq!(
            parse_region(r#"{"regions":[{"code":"US","available":true}],"default":"US"}"#),
            Some("US".to_string())
        );
        assert_eq!(parse_region(r#"{"default":"gb"}"#), Some("GB".to_string()));
        assert_eq!(parse_region(r#"{"default":""}"#), None);
        assert_eq!(parse_region("not json"), None);
    }

    #[test]
    fn parses_search_fetch_urls_and_rejects_untrusted_hosts() {
        let candidates = parse_search(&sample_search()).unwrap();
        assert_eq!(candidates.len(), 3);
        assert!(candidates[0].match_info.fetch_urls.contains_key("27"));
        assert!(candidates[0].media.hires == false);
        assert_eq!(candidates[1].media.title, "Naam Honey Singh (Remix)");
    }

    #[test]
    fn selects_artist_and_song_together() {
        let candidates = parse_search(&sample_search()).unwrap();
        let picked = candidates
            .iter()
            .filter_map(|c| {
                common::score_media_candidate(
                    "Naam Honey Singh",
                    "Yo Yo Honey Singh",
                    Some(217_000),
                    QualityTier::HiResLossless,
                    &c.media,
                )
                .map(|score| (score, c))
            })
            .max_by_key(|(score, _)| *score)
            .unwrap();
        assert_eq!(
            picked.1.match_info.fetch_urls.get("6").map(String::as_str),
            Some("https://jumo-catalog-api.proxy121a.workers.dev/yfakkozfpldtvzufthhq?p=cd")
        );
        assert!(common::score_media_candidate(
            "Naam Honey Singh",
            "Someone Else",
            None,
            QualityTier::Lossless,
            &candidates[0].media
        )
        .is_none());
        assert!(common::score_media_candidate(
            "Naam Honey Singh",
            "Yo Yo Honey Singh",
            None,
            QualityTier::Lossless,
            &candidates[2].media
        )
        .is_none());
    }

    #[test]
    fn parses_manifest_and_validates_key_and_template() {
        let body = json!({
            "qb": {
                "url_template": "https://streaming-qobuz-sec.akamaized.net/file?uid=1&s=$SEGMENT$&hmac=abc",
                "n_segments": 22,
                "content_key": "0ce1ad050e3225418ab1d5641411ab30",
                "effective_format": "6",
                "segmentProxyUrl": "https://jumo-catalog-api.proxy121a.workers.dev/ypmwdubbkuvdhjjf?p=x"
            }
        })
        .to_string();
        let manifest = parse_manifest(&body, "27").unwrap();
        assert_eq!(manifest.effective_format, "6");
        assert_eq!(manifest.segment_count, 22);
        assert_eq!(manifest.content_key.len(), 16);
        assert!(is_allowed_media_url(&manifest.url_template.replace(SEGMENT_TOKEN, "0")));

        let preview = body.replace("\"effective_format\":\"6\"", "\"effective_format\":\"6\",\"preview\":true");
        assert!(parse_manifest(&preview, "6").is_none());

        let evil = body.replace(
            "streaming-qobuz-sec.akamaized.net",
            "streaming-qobuz-sec.akamaized.net.evil.example",
        );
        assert!(parse_manifest(&evil, "6").is_none());

        let bad_key = body.replace("0ce1ad050e3225418ab1d5641411ab30", "not-a-hex-key");
        assert!(parse_manifest(&bad_key, "6").is_none());

        let no_token = body.replace("s=$SEGMENT$", "s=0");
        assert!(parse_manifest(&no_token, "6").is_none());
    }

    #[test]
    fn keeps_all_main_artists_but_not_producers() {
        let item = json!({
            "performers": "Jasmine Sandlas, MainArtist, ComposerLyricist - Yo Yo Honey Singh, Producer, MainArtist, ComposerLyricist - JackBars, ComposerLyricist"
        });
        let artists = jumo_artists(&item, "Jasmine Sandlas");
        assert_eq!(
            artists,
            vec!["Jasmine Sandlas".to_string(), "Yo Yo Honey Singh".to_string()]
        );
        assert!(!artists.iter().any(|name| name == "JackBars"));
    }

    #[tokio::test]
    #[ignore = "hits the live Jumo (Qobuz) relay"]
    async fn live_smoke_resolves_downloads_and_verifies() {
        use crate::downloads::transfer::download_to_disk;
        use crate::downloads::verify::verify_audio_file;

        let provider = JumoProvider::new().unwrap();
        let client = reqwest::Client::new();

        let cd_track = TrackRef {
            id: "live-cd".into(),
            title: "Naam Honey Singh".into(),
            artist: "Yo Yo Honey Singh".into(),
            album: None,
            duration_ms: Some(217_000),
            isrc: None,
            direct_url: None,
        };
        let cd_asset = provider
            .resolve_asset(&cd_track, QualityTier::Lossless)
            .await
            .expect("CD track should resolve");
        assert_eq!(cd_asset.quality, QualityTier::Lossless);
        assert!(matches!(cd_asset.format, AssetFormat::JumoFlac { .. }));

        let hires_track = TrackRef {
            id: "live-hires".into(),
            title: "Get Lucky".into(),
            artist: "Daft Punk".into(),
            album: None,
            duration_ms: Some(247_000),
            isrc: None,
            direct_url: None,
        };
        let hires_asset = provider
            .resolve_asset(&hires_track, QualityTier::HiResLossless)
            .await
            .expect("hi-res track should resolve");
        assert_eq!(hires_asset.quality, QualityTier::HiResLossless);

        for (label, asset, target) in [
            ("cd", cd_asset, QualityTier::Lossless),
            ("hires", hires_asset, QualityTier::HiResLossless),
        ] {
            let dest = std::env::temp_dir().join(format!("dot_music_jumo_live_{label}.flac"));
            let _ = std::fs::remove_file(&dest);
            let (_tx, mut rx) = tokio::sync::watch::channel(false);
            let bytes = download_to_disk(&client, &asset, &dest, &mut rx, |_, _| {})
                .await
                .expect("Jumo download should succeed");
            let verification = verify_audio_file(&dest, target);
            eprintln!(
                "jumo live {label}: {bytes} bytes, {} Hz / {} bit, valid={} meets={} reason={:?}",
                asset.sample_rate.unwrap_or(0),
                asset.bit_depth.unwrap_or(0),
                verification.valid,
                verification.meets_target_quality,
                verification.reason
            );
            assert!(verification.valid, "verification failed: {:?}", verification.reason);
            assert!(verification.meets_target_quality);
            let _ = std::fs::remove_file(&dest);
        }

        // A CD-only track must not pretend to be hi-res.
        let no_hires = provider
            .resolve_asset(&cd_track, QualityTier::HiResLossless)
            .await;
        assert!(matches!(no_hires, Err(DownloadError::QualityUnavailable)));
    }
}
