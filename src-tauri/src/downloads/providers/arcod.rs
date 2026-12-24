//! Arcod (Qobuz catalog) lossless download provider.
//!
//! Mirrors the Levyra Arcod provider: search the public Arcod catalog with
//! `source=qobuz`, score the returned tracks against the requested title and
//! artist, then ask Arcod for a signed FLAC stream URL and probe its STREAMINFO.

use crate::downloads::fmp4_flac::FlacStreamInfo;
use crate::downloads::providers::common::{
    self, error_from_status, map_reqwest_error, read_body_limited,
};
use crate::downloads::traits::{BoxFuture, DownloadProvider};
use crate::downloads::types::{
    AssetFormat, DownloadError, QualityTier, ResolvedAsset, TrackRef,
};
use reqwest::Url;
use std::collections::HashMap;
use std::sync::Mutex;

const ID: &str = "arcod";
const NAME: &str = "Arcod (Qobuz)";
const BASE_URL: &str = "https://arcod.xyz";
const SEARCH_LIMIT_BYTES: usize = 2 * 1024 * 1024;
const STREAM_LIMIT_BYTES: usize = 64 * 1024;
const REQUEST_TIMEOUT_SEC: u64 = 15;
const SUPPORTED: &[QualityTier] = &[QualityTier::Lossless];

struct ArcodCandidate {
    id: String,
    media: common::MediaCandidate,
}

pub struct ArcodProvider {
    client: reqwest::Client,
    matches: Mutex<HashMap<String, String>>,
}

impl ArcodProvider {
    pub fn new() -> Result<Self, DownloadError> {
        let client = reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(REQUEST_TIMEOUT_SEC))
            .build()
            .map_err(|e| DownloadError::Network(format!("Failed to build HTTP client: {e}")))?;
        Ok(Self {
            client,
            matches: Mutex::new(HashMap::new()),
        })
    }

    async fn resolve_arcod_id(&self, track: &TrackRef) -> Result<String, DownloadError> {
        let title = track.title.trim();
        if title.is_empty() {
            return Err(DownloadError::InvalidInput("Track title is empty".into()));
        }
        let cache_key = common::match_cache_key(track);
        if let Ok(guard) = self.matches.lock() {
            if let Some(id) = guard.get(&cache_key) {
                return Ok(id.clone());
            }
        }

        let artist = track.artist.trim();
        let queries = common::search_queries(title, artist);
        if queries.is_empty() {
            return Err(DownloadError::NotFound);
        }

        let mut best: Option<(i64, ArcodCandidate)> = None;
        for query in queries {
            let candidates = self.search_candidates(&query).await?;
            for candidate in candidates {
                let Some(score) = common::score_media_candidate(
                    title,
                    artist,
                    track.duration_ms,
                    QualityTier::Lossless,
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
        if let Ok(mut guard) = self.matches.lock() {
            guard.insert(cache_key, picked.id.clone());
        }
        Ok(picked.id)
    }

    async fn search_candidates(&self, query: &str) -> Result<Vec<ArcodCandidate>, DownloadError> {
        let url = Url::parse_with_params(
            &format!("{BASE_URL}/api/get-music"),
            &[("q", query), ("offset", "0"), ("source", "qobuz")],
        )
        .map_err(|e| DownloadError::InvalidInput(format!("Failed to build Arcod search URL: {e}")))?;
        let response = self
            .client
            .get(url)
            .header(reqwest::header::ACCEPT, "application/json")
            .send()
            .await
            .map_err(map_reqwest_error)?;
        if !response.status().is_success() {
            return Err(error_from_status(response.status(), "Arcod"));
        }
        let body = read_body_limited(response, SEARCH_LIMIT_BYTES, "Arcod").await?;
        let json: serde_json::Value = serde_json::from_slice(&body)
            .map_err(|e| DownloadError::Network(format!("Failed to parse Arcod search: {e}")))?;
        Ok(parse_search(&json))
    }

    async fn resolve_stream(&self, id: &str) -> Result<String, DownloadError> {
        let url = format!("{BASE_URL}/api/player/stream/{id}?quality=6");
        let response = self
            .client
            .get(&url)
            .header(reqwest::header::ACCEPT, "application/json")
            .send()
            .await
            .map_err(map_reqwest_error)?;
        if !response.status().is_success() {
            return Err(error_from_status(response.status(), "Arcod"));
        }
        let body = read_body_limited(response, STREAM_LIMIT_BYTES, "Arcod").await?;
        let json: serde_json::Value = serde_json::from_slice(&body)
            .map_err(|e| DownloadError::Network(format!("Failed to parse Arcod stream: {e}")))?;
        let stream_url = json
            .get("url")
            .and_then(|v| v.as_str())
            .map(str::trim)
            .ok_or_else(|| DownloadError::Network("Arcod returned no stream URL".into()))?;
        if !is_allowed_stream_url(stream_url) {
            return Err(DownloadError::Network(
                "Arcod returned an unexpected stream URL".into(),
            ));
        }
        Ok(stream_url.to_string())
    }
}

impl Default for ArcodProvider {
    fn default() -> Self {
        Self::new().expect("reqwest client should build")
    }
}

impl DownloadProvider for ArcodProvider {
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
            if target != QualityTier::Lossless {
                return Err(DownloadError::QualityUnavailable);
            }
            let id = self.resolve_arcod_id(track).await?;
            let stream_url = self.resolve_stream(&id).await?;
            let probe = common::probe_flac(&self.client, &stream_url, &[], "Arcod").await?;
            let FlacStreamInfo {
                sample_rate,
                bit_depth,
                ..
            } = probe.info;
            let tier = probe.info.quality_tier();
            if tier < QualityTier::Lossless {
                return Err(DownloadError::QualityUnavailable);
            }
            Ok(ResolvedAsset {
                url: stream_url,
                headers: Vec::new(),
                quality: tier,
                sample_rate: Some(sample_rate),
                bit_depth: Some(bit_depth),
                ext: "flac".into(),
                expected_bytes: probe.total_bytes,
                format: AssetFormat::Direct,
            })
        })
    }
}

fn parse_search(json: &serde_json::Value) -> Vec<ArcodCandidate> {
    if !json.get("success").and_then(|v| v.as_bool()).unwrap_or(false) {
        return Vec::new();
    }
    let Some(items) = json.pointer("/data/tracks/items").and_then(|v| v.as_array()) else {
        return Vec::new();
    };
    items
        .iter()
        .filter_map(|row| {
            let item = row.get("item").unwrap_or(row);
            let id = match item.get("id") {
                Some(serde_json::Value::String(s)) => s.trim().to_string(),
                Some(serde_json::Value::Number(n)) => n.to_string(),
                _ => return None,
            };
            if !is_numeric_id(&id) {
                return None;
            }
            let title = item.get("title").and_then(|v| v.as_str())?.trim();
            if title.is_empty() {
                return None;
            }
            let version = item
                .get("version")
                .and_then(|v| v.as_str())
                .map(str::trim)
                .unwrap_or("");
            let display_title = if version.is_empty()
                || title.to_lowercase().contains(&version.to_lowercase())
            {
                title.to_string()
            } else {
                format!("{title} ({version})")
            };
            let performer = item
                .get("performer")
                .and_then(|v| v.get("name"))
                .and_then(|v| v.as_str())
                .map(str::trim)
                .filter(|s| !s.is_empty())?;
            let duration_seconds = item.get("duration").and_then(|v| v.as_i64())?;
            if !(1..=86_400).contains(&duration_seconds) {
                return None;
            }
            let artists = split_featuring_credit(performer);
            if artists.is_empty() {
                return None;
            }
            let hires = item
                .get("maximum_bit_depth")
                .or_else(|| item.get("maximumBitDepth"))
                .and_then(|v| v.as_i64())
                .is_some_and(|depth| depth > 16);
            Some(ArcodCandidate {
                id,
                media: common::MediaCandidate {
                    title: display_title,
                    artists,
                    duration_seconds,
                    hires,
                    popularity: 0,
                },
            })
        })
        .collect()
}

fn is_numeric_id(value: &str) -> bool {
    !value.is_empty() && value.len() <= 24 && value.bytes().all(|b| b.is_ascii_digit())
}

fn split_featuring_credit(credit: &str) -> Vec<String> {
    let lower = credit.to_lowercase();
    for marker in [" featuring ", " feat. ", " feat ", " ft. ", " ft "] {
        if let Some(pos) = lower.find(marker) {
            let primary = credit[..pos].trim();
            let featured = credit[pos + marker.len()..].trim();
            let mut out = Vec::new();
            if !primary.is_empty() {
                out.push(primary.to_string());
            }
            if !featured.is_empty() {
                out.push(featured.to_string());
            }
            if !out.is_empty() {
                return out;
            }
        }
    }
    vec![credit.trim().to_string()]
}

/// Only Arcod's documented stream endpoints are accepted.
fn is_allowed_stream_url(raw: &str) -> bool {
    let Ok(url) = Url::parse(raw) else {
        return false;
    };
    if url.scheme() != "https"
        || !url.username().is_empty()
        || !url.password().map_or(true, |p| p.is_empty())
        || !matches!(url.port(), None | Some(443))
        || url.fragment().is_some()
        || url.query().is_none_or(str::is_empty)
    {
        return false;
    }
    match url.host_str() {
        Some("api.arcod.xyz") => url.path() == "/v2/stream/play",
        Some("relay.arcod.xyz") => url.path() == "/stream",
        _ => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn sample_search() -> serde_json::Value {
        json!({
            "success": true,
            "data": {
                "tracks": {
                    "items": [
                        {
                            "item": {
                                "id": 359049248u64,
                                "title": "Naam Honey Singh",
                                "version": "",
                                "duration": 217,
                                "performer": { "name": "Yo Yo Honey Singh" }
                            }
                        },
                        {
                            "item": {
                                "id": 42u64,
                                "title": "Naam Honey Singh",
                                "version": "Remix",
                                "duration": 217,
                                "performer": { "name": "Yo Yo Honey Singh" }
                            }
                        },
                        {
                            "item": {
                                "id": 43u64,
                                "title": "Naam Honey Singh",
                                "duration": 217,
                                "performer": { "name": "Someone Else" }
                            }
                        }
                    ]
                }
            }
        })
    }

    #[test]
    fn parses_search_rows_and_scores_matches() {
        let candidates = parse_search(&sample_search());
        assert_eq!(candidates.len(), 3);
        assert_eq!(candidates[1].media.title, "Naam Honey Singh (Remix)");

        let picked = candidates
            .iter()
            .filter_map(|c| {
                common::score_media_candidate(
                    "Naam Honey Singh",
                    "Yo Yo Honey Singh",
                    None,
                    QualityTier::Lossless,
                    &c.media,
                )
                .map(|score| (score, c))
            })
            .max_by_key(|(score, _)| *score)
            .unwrap();
        assert_eq!(picked.1.id, "359049248");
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
    fn validates_stream_destinations() {
        assert!(is_allowed_stream_url("https://relay.arcod.xyz/stream?t=abc"));
        assert!(is_allowed_stream_url("https://api.arcod.xyz/v2/stream/play?t=abc"));
        assert!(!is_allowed_stream_url("https://relay.arcod.xyz/stream"));
        assert!(!is_allowed_stream_url("https://api.arcod.xyz/other?t=abc"));
        assert!(!is_allowed_stream_url("https://relay.arcod.xyz/stream?t=abc#frag"));
        assert!(!is_allowed_stream_url("https://user:pass@relay.arcod.xyz/stream?t=abc"));
        assert!(!is_allowed_stream_url("http://relay.arcod.xyz/stream?t=abc"));
        assert!(!is_allowed_stream_url("https://relay.arcod.xyz.evil.example/stream?t=abc"));
    }
}
