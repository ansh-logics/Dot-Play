//! Kuwo FLAC lossless download provider.
//!
//! Mirrors the Levyra Kuwo provider: search the `flac.music.hi.cn` relay with
//! form posts, score results against the requested track, then exchange the
//! candidate's `time | sign | bitrate` signature for a direct FLAC URL and
//! probe its STREAMINFO before handing it to the transfer layer.

use crate::downloads::fmp4_flac::FlacStreamInfo;
use crate::downloads::providers::common::{self, error_from_status, map_reqwest_error, read_body_limited};
use crate::downloads::traits::{BoxFuture, DownloadProvider};
use crate::downloads::types::{AssetFormat, DownloadError, QualityTier, ResolvedAsset, TrackRef};
use reqwest::Url;
use serde_json::Value;
use std::collections::HashMap;
use std::sync::Mutex;

const ID: &str = "kuwo";
const NAME: &str = "Kuwo FLAC";
const ENDPOINT: &str = "https://flac.music.hi.cn/ajax.php";
const PAGE_SIZE: u32 = 20;
const SEARCH_ATTEMPTS: usize = 4;
const MAX_INFO_BYTES: usize = 2 * 1024 * 1024;
const REQUEST_TIMEOUT_SEC: u64 = 15;
const SUPPORTED: &[QualityTier] = &[QualityTier::Lossless];
const HEADERS: &[(&str, &str)] = &[
    ("Accept", "application/json"),
    ("Origin", "https://flac.music.hi.cn"),
    ("Referer", "https://flac.music.hi.cn/"),
];

#[derive(Clone, Debug)]
struct KuwoSignature {
    time: String,
    sign: String,
    bitrate: String,
}

#[derive(Clone, Debug)]
struct KuwoMatch {
    id: String,
    signature: KuwoSignature,
}

struct KuwoCandidate {
    id: String,
    signature: KuwoSignature,
    media: common::MediaCandidate,
}

pub struct KuwoProvider {
    client: reqwest::Client,
    matches: Mutex<HashMap<String, KuwoMatch>>,
}

impl KuwoProvider {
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

    async fn api(&self, query: &[(&str, &str)], body: Vec<(&str, String)>) -> Result<Value, DownloadError> {
        let url = Url::parse_with_params(ENDPOINT, query)
            .map_err(|e| DownloadError::InvalidInput(format!("Failed to build Kuwo URL: {e}")))?;
        let mut request = self.client.post(url).form(&body);
        for (name, value) in HEADERS {
            request = request.header(*name, *value);
        }
        let response = request.send().await.map_err(map_reqwest_error)?;
        if !response.status().is_success() {
            return Err(error_from_status(response.status(), "Kuwo"));
        }
        let bytes = read_body_limited(response, MAX_INFO_BYTES, "Kuwo").await?;
        serde_json::from_slice(&bytes)
            .map_err(|e| DownloadError::Network(format!("Failed to parse Kuwo response: {e}")))
    }

    async fn resolve_match(&self, track: &TrackRef) -> Result<KuwoMatch, DownloadError> {
        let title = track.title.trim();
        if title.is_empty() {
            return Err(DownloadError::InvalidInput("Track title is empty".into()));
        }
        let cache_key = common::match_cache_key(track);
        if let Ok(guard) = self.matches.lock() {
            if let Some(hit) = guard.get(&cache_key) {
                return Ok(hit.clone());
            }
        }

        let artist = track.artist.trim();
        let queries = common::search_queries(title, artist);
        if queries.is_empty() {
            return Err(DownloadError::NotFound);
        }

        let mut best: Option<(i64, KuwoCandidate)> = None;
        for query in queries {
            let mut candidates = Vec::new();
            for attempt in 0..SEARCH_ATTEMPTS {
                let json = self
                    .api(
                        &[("act", "search")],
                        vec![
                            ("platform", "kuwo".to_string()),
                            ("keyword", query.clone()),
                            ("page", "1".to_string()),
                            ("size", PAGE_SIZE.to_string()),
                        ],
                    )
                    .await?;
                candidates = parse_search(&json);
                if !candidates.is_empty() {
                    break;
                }
                // The relay intermittently answers a valid query with an
                // empty list or `code: -1`; retry with a growing pause before
                // treating the song as missing.
                let code = json.get("code").and_then(Value::as_i64).unwrap_or(-1);
                if attempt + 1 < SEARCH_ATTEMPTS && matches!(code, 0 | -1) {
                    let pause = 200 * (attempt as u64 + 1);
                    tokio::time::sleep(std::time::Duration::from_millis(pause)).await;
                    continue;
                }
                break;
            }
            if candidates.is_empty() {
                continue;
            }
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
        let resolved = KuwoMatch {
            id: picked.id,
            signature: picked.signature,
        };
        if let Ok(mut guard) = self.matches.lock() {
            guard.insert(cache_key, resolved.clone());
        }
        Ok(resolved)
    }

    async fn resolve_stream_url(&self, matched: &KuwoMatch) -> Result<String, DownloadError> {
        let json = self
            .api(
                &[("act", "getUrl")],
                vec![
                    ("platform", "kuwo".to_string()),
                    ("songid", matched.id.clone()),
                    ("format", "flac".to_string()),
                    ("bitrate", matched.signature.bitrate.clone()),
                    ("time", matched.signature.time.clone()),
                    ("sign", matched.signature.sign.clone()),
                ],
            )
            .await?;
        parse_stream_url(&json, &matched.id).ok_or(DownloadError::QualityUnavailable)
    }
}

impl Default for KuwoProvider {
    fn default() -> Self {
        Self::new().expect("reqwest client should build")
    }
}

impl DownloadProvider for KuwoProvider {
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
            let mut matched = self.resolve_match(track).await?;
            let stream_url = match self.resolve_stream_url(&matched).await {
                Ok(url) => url,
                Err(DownloadError::QualityUnavailable) => {
                    // A search signature can expire or be rejected; drop the
                    // cached match and fetch a fresh one once.
                    if let Ok(mut guard) = self.matches.lock() {
                        guard.remove(&common::match_cache_key(track));
                    }
                    matched = self.resolve_match(track).await?;
                    self.resolve_stream_url(&matched).await?
                }
                Err(err) => return Err(err),
            };
            let probe = common::probe_flac(&self.client, &stream_url, &[], "Kuwo").await?;
            if probe.info.quality_tier() < QualityTier::Lossless {
                return Err(DownloadError::QualityUnavailable);
            }
            let FlacStreamInfo {
                sample_rate,
                bit_depth,
                ..
            } = probe.info;
            Ok(ResolvedAsset {
                url: stream_url,
                headers: Vec::new(),
                quality: probe.info.quality_tier(),
                sample_rate: Some(sample_rate),
                bit_depth: Some(bit_depth),
                ext: "flac".into(),
                expected_bytes: probe.total_bytes,
                format: AssetFormat::Direct,
            })
        })
    }
}

fn json_text(value: &Value, key: &str) -> String {
    match value.get(key) {
        Some(Value::String(s)) => s.trim().to_string(),
        Some(Value::Number(n)) => n.to_string(),
        _ => String::new(),
    }
}

fn json_i64(value: &Value, key: &str) -> Option<i64> {
    match value.get(key) {
        Some(Value::Number(n)) => n.as_i64(),
        Some(Value::String(s)) => s.trim().parse::<i64>().ok(),
        _ => None,
    }
}

fn parse_search(json: &Value) -> Vec<KuwoCandidate> {
    if json.get("code").and_then(|v| v.as_i64()) != Some(0) {
        return Vec::new();
    }
    let Some(rows) = json.pointer("/data/list").and_then(|v| v.as_array()) else {
        return Vec::new();
    };
    rows.iter().filter_map(parse_candidate).collect()
}

fn parse_candidate(row: &Value) -> Option<KuwoCandidate> {
    let id = json_text(row, "id");
    if !is_numeric_id(&id) {
        return None;
    }
    let title = common::decode_html_entities(&json_text(row, "name")).trim().to_string();
    if title.is_empty() {
        return None;
    }
    let raw_artist = json_text(row, "artist");
    let artists: Vec<String> = split_artist_credit(&raw_artist)
        .into_iter()
        .map(|part| common::decode_html_entities(&part).trim().to_string())
        .filter(|s| !s.is_empty())
        .collect();
    if artists.is_empty() {
        return None;
    }
    let duration_seconds = json_i64(row, "duration")?;
    if !(1..=86_400).contains(&duration_seconds) {
        return None;
    }
    let time = json_text(row, "time");
    let sign = json_text(row, "sign");
    if time.parse::<u64>().is_err() || !is_signature_hex(&sign) {
        return None;
    }
    let bitrate = flac_bitrate(row)?;
    let album = common::decode_html_entities(&json_text(row, "album_name"));
    let display_title = album_version_title(&title, &album);
    Some(KuwoCandidate {
        id,
        signature: KuwoSignature {
            time,
            sign,
            bitrate: bitrate.to_string(),
        },
        media: common::MediaCandidate {
            title: display_title,
            artists,
            duration_seconds,
            hires: false,
            popularity: 0,
        },
    })
}

/// Splits a Kuwo artist credit on `&` or `、` without cutting through HTML
/// entities such as `&amp;`; entity decoding runs afterwards per artist.
fn split_artist_credit(credit: &str) -> Vec<String> {
    const ENTITIES: &[&str] = &["amp;", "quot;", "#39;", "apos;", "nbsp;", "lt;", "gt;"];
    let mut parts = Vec::new();
    let mut current = String::new();
    let mut chars = credit.chars().peekable();
    while let Some(ch) = chars.next() {
        if ch == '、' {
            parts.push(std::mem::take(&mut current));
            continue;
        }
        if ch == '&' {
            let rest: String = chars.clone().take(5).collect();
            let is_entity = ENTITIES.iter().any(|entity| rest.starts_with(entity));
            if !is_entity {
                parts.push(std::mem::take(&mut current));
                continue;
            }
        }
        current.push(ch);
    }
    parts.push(current);
    parts
}

fn flac_bitrate(row: &Value) -> Option<i64> {
    let minfo = match row.get("minfo") {
        Some(Value::Array(items)) => items.clone(),
        Some(Value::String(raw)) => serde_json::from_str::<Vec<Value>>(raw).ok()?,
        _ => return None,
    };
    minfo
        .iter()
        .filter(|entry| {
            entry
                .get("format")
                .and_then(|v| v.as_str())
                .is_some_and(|format| format.eq_ignore_ascii_case("flac"))
        })
        .filter_map(|entry| json_i64(entry, "bitrate"))
        .filter(|rate| (700..=20_000).contains(rate))
        .max()
}

fn album_version_title(title: &str, album: &str) -> String {
    let lower_title = title.to_lowercase();
    let lower_album = album.to_lowercase();
    if !lower_title.is_empty() && lower_album.starts_with(&lower_title) {
        let suffix = album[title.len()..].trim();
        if suffix.starts_with('(') || suffix.starts_with('[') {
            if !lower_title.contains(&suffix.to_lowercase()) {
                return format!("{title} {suffix}");
            }
        }
    }
    title.to_string()
}

fn parse_stream_url(json: &Value, song_id: &str) -> Option<String> {
    if json.get("code").and_then(|v| v.as_i64()) != Some(0) {
        return None;
    }
    let data = json.get("data")?;
    let format = data.get("format").and_then(|v| v.as_str())?;
    if !format.eq_ignore_ascii_case("flac") {
        return None;
    }
    let returned_id = json_text(data, "songid");
    if returned_id != song_id {
        return None;
    }
    let url = json_text(data, "url");
    is_allowed_kuwo_url(&url).then_some(url)
}

fn is_numeric_id(value: &str) -> bool {
    !value.is_empty() && value.len() <= 24 && value.bytes().all(|b| b.is_ascii_digit())
}

fn is_signature_hex(value: &str) -> bool {
    value.len() == 32 && value.bytes().all(|b| b.is_ascii_hexdigit())
}

fn is_allowed_kuwo_url(raw: &str) -> bool {
    let Ok(url) = Url::parse(raw) else {
        return false;
    };
    if url.scheme() != "https"
        || !url.username().is_empty()
        || !url.password().map_or(true, |p| p.is_empty())
        || !matches!(url.port(), None | Some(443))
    {
        return false;
    }
    let Some(host) = url.host_str().map(str::to_ascii_lowercase) else {
        return false;
    };
    host == "kuwo.cn"
        || host.ends_with(".kuwo.cn")
        || host == "akamaized.net"
        || host.ends_with(".akamaized.net")
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn parses_search_rows_and_signatures() {
        let search = json!({
            "code": 0,
            "data": {
                "list": [
                    {
                        "id": "502112851",
                        "name": "Naam Honey Singh",
                        "artist": "Yo Yo Honey Singh",
                        "album_name": "51 Glorious Days",
                        "duration": "217",
                        "time": 1797933901u64,
                        "sign": "12051affb35a34b858329e4c464d474f",
                        "minfo": [
                            { "format": "flac", "bitrate": "2000" },
                            { "format": "mp3", "bitrate": "320" }
                        ]
                    },
                    {
                        "id": "bad",
                        "name": "Ignored",
                        "artist": "Someone",
                        "duration": "10",
                        "time": "1",
                        "sign": "nothex",
                        "minfo": []
                    }
                ]
            }
        });
        let candidates = parse_search(&search);
        assert_eq!(candidates.len(), 1);
        assert_eq!(candidates[0].id, "502112851");
        assert_eq!(candidates[0].signature.bitrate, "2000");
        assert_eq!(candidates[0].signature.time, "1797933901");
        assert_eq!(candidates[0].signature.sign, "12051affb35a34b858329e4c464d474f");
    }

    #[test]
    fn parses_stream_url_and_validates_host() {
        let ok = json!({
            "code": 0,
            "data": {
                "url": "https://other-er.kuwo.cn/abc/resource/track.flac",
                "format": "flac",
                "songid": 502112851u64
            }
        });
        assert_eq!(
            parse_stream_url(&ok, "502112851").as_deref(),
            Some("https://other-er.kuwo.cn/abc/resource/track.flac")
        );
        assert!(parse_stream_url(&ok, "1").is_none());

        let wrong_format = json!({
            "code": 0,
            "data": { "url": "https://other-er.kuwo.cn/a.flac", "format": "mp3", "songid": "1" }
        });
        assert!(parse_stream_url(&wrong_format, "1").is_none());

        let evil = json!({
            "code": 0,
            "data": { "url": "https://kuwo.cn.evil.example/a.flac", "format": "flac", "songid": "1" }
        });
        assert!(parse_stream_url(&evil, "1").is_none());
    }

    #[test]
    fn decodes_entities_and_album_versions() {
        let row = json!({
            "id": "1",
            "name": "Rock &amp; Roll",
            "artist": "A &amp; B、C",
            "album_name": "Rock &amp; Roll (Deluxe)",
            "duration": "120",
            "time": "123",
            "sign": "0123456789abcdef0123456789abcdef",
            "minfo": [{ "format": "FLAC", "bitrate": "1000" }]
        });
        let candidate = parse_candidate(&row).unwrap();
        assert_eq!(candidate.media.title, "Rock & Roll (Deluxe)");
        assert_eq!(candidate.media.artists, ["A & B", "C"]);
    }
}
