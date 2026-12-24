//! Shared helpers for catalog-backed download providers.
//!
//! Provider modules keep their own HTTP/catalog quirks, while text matching,
//! bounded response reading and FLAC stream probing live here so every source
//! scores candidates and validates streams the same way.

use crate::downloads::fmp4_flac::{self, FlacStreamInfo};
use crate::downloads::types::DownloadError;
use crate::downloads::types::QualityTier;
use reqwest::StatusCode;

const MAX_DURATION_DELTA_SECONDS: i64 = 5;
const VERSION_MARKERS: &[&str] = &[
    "remix",
    "live",
    "acoustic",
    "instrumental",
    "karaoke",
    "sped up",
    "slowed",
    "reverb",
    "lofi",
    "lo fi",
    "cover",
    "mashup",
    "nightcore",
    "radio edit",
    "edit",
    "extended",
    "demo",
    "reprise",
    "acapella",
    "a cappella",
    "unplugged",
];
const PROBE_RANGE_BYTES: usize = 64 * 1024;

/// Normalized candidate metadata used for matching catalog search results.
#[derive(Clone, Debug)]
pub(crate) struct MediaCandidate {
    pub title: String,
    pub artists: Vec<String>,
    pub duration_seconds: i64,
    pub hires: bool,
    pub popularity: i64,
}

/// Result of probing the first bytes of a remote FLAC stream.
#[derive(Clone, Copy, Debug)]
pub(crate) struct FlacProbe {
    pub info: FlacStreamInfo,
    pub total_bytes: Option<u64>,
}

/// Decoded FLAC STREAMINFO values from a native header.
pub(crate) fn stream_info_from_native_header(header: &[u8]) -> Result<FlacStreamInfo, DownloadError> {
    if header.len() < 42 || &header[..4] != b"fLaC" {
        return Err(DownloadError::Network(
            "Provider returned a non-FLAC stream".to_string(),
        ));
    }
    fmp4_flac::stream_info_from_header(&header[..42])
}

pub(crate) fn map_reqwest_error(err: reqwest::Error) -> DownloadError {
    if err.is_timeout() {
        DownloadError::Timeout
    } else {
        DownloadError::Network(err.to_string())
    }
}

/// Maps HTTP status codes into [`DownloadError`] values with provider context.
pub(crate) fn error_from_status(status: StatusCode, provider: &str) -> DownloadError {
    match status.as_u16() {
        400 | 404 | 410 => DownloadError::NotFound,
        code @ (401 | 403) => {
            DownloadError::Network(format!("{provider} relay unavailable (HTTP {code})"))
        }
        429 => DownloadError::RateLimited {
            retry_after_secs: None,
        },
        408 | 504 => DownloadError::Timeout,
        code if (500..=599).contains(&code) => {
            DownloadError::Network(format!("{provider} server error {code}"))
        }
        code => DownloadError::Network(format!("Unexpected {provider} HTTP status {code}")),
    }
}

/// Reads a response body with a hard byte cap.
pub(crate) async fn read_body_limited(
    mut response: reqwest::Response,
    max_bytes: usize,
    provider: &str,
) -> Result<Vec<u8>, DownloadError> {
    if response
        .content_length()
        .is_some_and(|len| len > max_bytes as u64)
    {
        return Err(DownloadError::Network(format!(
            "{provider} response exceeded the {max_bytes}-byte limit"
        )));
    }
    let mut body = Vec::new();
    while let Some(chunk) = response.chunk().await.map_err(map_reqwest_error)? {
        if body.len().saturating_add(chunk.len()) > max_bytes {
            return Err(DownloadError::Network(format!(
                "{provider} response exceeded the {max_bytes}-byte limit"
            )));
        }
        body.extend_from_slice(&chunk);
    }
    Ok(body)
}

/// Fetches the first bytes of a remote FLAC file and validates its header.
///
/// The probe asks for a small byte range and stops reading once enough bytes
/// arrive, so servers that ignore `Range` do not stream the whole file.
pub(crate) async fn probe_flac(
    client: &reqwest::Client,
    url: &str,
    headers: &[(String, String)],
    provider: &str,
) -> Result<FlacProbe, DownloadError> {
    let mut request = client
        .get(url)
        .header(reqwest::header::RANGE, format!("bytes=0-{}", PROBE_RANGE_BYTES - 1))
        .header(reqwest::header::ACCEPT_ENCODING, "identity");
    for (name, value) in headers {
        request = request.header(name.as_str(), value.as_str());
    }
    let mut response = request.send().await.map_err(map_reqwest_error)?;
    if !response.status().is_success() {
        return Err(error_from_status(response.status(), provider));
    }

    let total_bytes = response
        .headers()
        .get(reqwest::header::CONTENT_RANGE)
        .and_then(|value| value.to_str().ok())
        .and_then(|value| value.rsplit('/').next())
        .and_then(|value| value.trim().parse::<u64>().ok())
        .or_else(|| {
            if response.status() == StatusCode::OK {
                response.content_length()
            } else {
                None
            }
        });

    let mut head = Vec::with_capacity(PROBE_RANGE_BYTES.min(128 * 1024));
    while head.len() < 42 || head.len() < PROBE_RANGE_BYTES {
        let Some(chunk) = response.chunk().await.map_err(map_reqwest_error)? else {
            break;
        };
        head.extend_from_slice(&chunk);
        if head.len() >= PROBE_RANGE_BYTES {
            break;
        }
    }
    if head.len() < 42 || &head[..4] != b"fLaC" {
        return Err(DownloadError::Network(format!(
            "{provider} returned a non-FLAC stream"
        )));
    }
    let info = stream_info_from_native_header(&head)?;
    Ok(FlacProbe { info, total_bytes })
}

/// Lowercases and strips punctuation, keeping only alphanumeric tokens.
pub(crate) fn normalize_text(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut pending_space = false;
    for ch in input.chars().flat_map(|c| c.to_lowercase()) {
        if ch.is_alphanumeric() {
            if pending_space && !out.is_empty() {
                out.push(' ');
            }
            out.push(ch);
            pending_space = false;
        } else {
            pending_space = true;
        }
    }
    out
}

/// Byte offset where the version / source suffix of a title starts.
fn title_suffix_start(lower: &str) -> usize {
    let mut start = lower.len();
    for marker in ['(', '['] {
        if let Some(pos) = lower.find(marker) {
            start = start.min(pos);
        }
    }
    for marker in [" - ", " feat", " ft", " with "] {
        if let Some(pos) = lower.find(marker) {
            start = start.min(pos);
        }
    }
    start
}

/// Title without bracketed or dash-separated version / source suffixes.
pub(crate) fn title_core(title: &str) -> String {
    let lower = title.to_lowercase();
    let start = title_suffix_start(&lower);
    normalize_text(&lower[..start])
}

/// The bracketed / dash-separated suffix of a title, normalized.
pub(crate) fn version_text(title: &str) -> String {
    let lower = title.to_lowercase();
    let start = title_suffix_start(&lower);
    normalize_text(&lower[start..])
}

/// Splits an artist credit into normalized individual names, dropping featured
/// artist credits.
pub(crate) fn artist_names(credit: &str) -> Vec<String> {
    let mut names = Vec::new();
    let mut current = String::new();
    let mut skip_featured = false;
    for raw in credit.split_whitespace() {
        let lower = raw.to_lowercase();
        let bare: String = lower.chars().filter(|c| c.is_alphanumeric()).collect();
        if bare == "feat" || bare == "ft" || lower.starts_with("feat.") || lower.starts_with("ft.") {
            if let Some(name) = flush_artist(&mut current) {
                names.push(name);
            }
            skip_featured = true;
            continue;
        }
        if skip_featured {
            continue;
        }
        if raw.len() == 1 && matches!(raw, "," | "&" | "/" | ";" | "·" | "×" | "x" | "X") {
            if let Some(name) = flush_artist(&mut current) {
                names.push(name);
            }
            continue;
        }
        let separator = raw.ends_with([',', ';', '&', '/']);
        let trimmed = raw.trim_end_matches([',', ';', '&', '/']);
        if !current.is_empty() {
            current.push(' ');
        }
        current.push_str(trimmed);
        if separator {
            if let Some(name) = flush_artist(&mut current) {
                names.push(name);
            }
        }
    }
    if let Some(name) = flush_artist(&mut current) {
        names.push(name);
    }
    names
}

fn flush_artist(current: &mut String) -> Option<String> {
    let mut name = normalize_text(current);
    current.clear();
    if let Some(stripped) = name.strip_suffix(" topic") {
        name = stripped.trim_end().to_string();
    }
    if name.is_empty() {
        None
    } else {
        Some(name)
    }
}

/// Whether the requested and candidate titles agree on version markers
/// (remix, live, acoustic, ...). Markers in parentheses or after a dash are
/// visible in [`version_text`]; markers in the main title are visible in the
/// normalized whole title, so a song literally named "Live Forever" is not
/// mistaken for a live recording.
pub(crate) fn versions_match(query_title: &str, candidate_title: &str) -> bool {
    let query_all = format!(" {} ", normalize_text(query_title));
    let query_version = format!(" {} ", version_text(query_title));
    let candidate_all = format!(" {} ", normalize_text(candidate_title));
    let candidate_version = format!(" {} ", version_text(candidate_title));
    VERSION_MARKERS.iter().all(|marker| {
        let token = format!(" {marker} ");
        let in_query = query_version.contains(&token) || query_all.contains(&token);
        let in_candidate = candidate_version.contains(&token) || candidate_all.contains(&token);
        in_query == in_candidate
    })
}

fn strip_leading_the(name: &str) -> &str {
    name.strip_prefix("the ").unwrap_or(name)
}

pub(crate) fn artists_match(query_artists: &[String], candidate_artists: &[String]) -> bool {
    query_artists.iter().any(|query| {
        let q = strip_leading_the(query);
        candidate_artists.iter().any(|candidate| {
            let c = strip_leading_the(candidate);
            !q.is_empty() && c == q
        })
    })
}

/// Strips a leading `"Artist - "` prefix from `query_title` when that prefix
/// matches the requested artist (common in YouTube video titles).
pub(crate) fn effective_query_title<'a>(query_title: &'a str, wanted_artists: &[String]) -> &'a str {
    if wanted_artists.is_empty() {
        return query_title;
    }
    if let Some((prefix, rest)) = query_title.split_once(" - ") {
        let prefix_norm = normalize_text(prefix);
        if !prefix_norm.is_empty()
            && !rest.trim().is_empty()
            && artists_match(wanted_artists, &[prefix_norm])
        {
            return rest.trim();
        }
    }
    query_title
}

pub(crate) fn is_placeholder_artist(name: &str) -> bool {
    matches!(
        normalize_text(name).as_str(),
        "" | "artist" | "unknown" | "unknown artist" | "various artists"
    )
}

fn strip_topic_suffix(credit: &str) -> &str {
    let trimmed = credit.trim();
    let lower = trimmed.to_ascii_lowercase();
    const SUFFIX: &str = " - topic";
    if lower.ends_with(SUFFIX) && trimmed.len() > SUFFIX.len() {
        trimmed[..trimmed.len() - SUFFIX.len()].trim_end()
    } else {
        trimmed
    }
}

/// Cleans an artist credit for searching: drops a `" - Topic"` suffix and,
/// when the credit repeats the title as `"Artist - Title"`, keeps the artist.
fn clean_artist_credit<'a>(artist: &'a str, title: &str) -> &'a str {
    let trimmed = artist.trim();
    if let Some((prefix, rest)) = trimmed.split_once(" - ") {
        let rest_norm = normalize_text(rest);
        let title_norm = normalize_text(title);
        if !prefix.trim().is_empty()
            && !rest_norm.is_empty()
            && (rest_norm == title_norm || rest_norm == title_core(title))
        {
            return prefix.trim();
        }
    }
    strip_topic_suffix(trimmed)
}

/// Builds the single catalog search query for a track: artist and title
/// together. Returns `None` when the track lacks a usable artist or title, so
/// providers never fall back to title-only searches that could match a
/// different artist's song.
pub(crate) fn search_query(title: &str, artist: &str) -> Option<String> {
    let title = title.trim();
    let artist = artist.trim();
    if title.is_empty() || is_placeholder_artist(artist) {
        return None;
    }
    let clean_artist = clean_artist_credit(artist, title);
    if clean_artist.is_empty() {
        return None;
    }
    let wanted = artist_names(clean_artist);
    if wanted.is_empty() {
        return None;
    }
    let effective_title = effective_query_title(title, &wanted).trim();
    if effective_title.is_empty() {
        return None;
    }
    Some(format!("{clean_artist} {effective_title}"))
}

/// Catalog search queries for a track, most specific first. Every query keeps
/// the artist so a search can never drift to another artist's song. The
/// normalized core title is only added when the display title carries a
/// suffix (brackets, dash, featured credit) that catalog search may not index.
pub(crate) fn search_queries(title: &str, artist: &str) -> Vec<String> {
    let Some(primary) = search_query(title, artist) else {
        return Vec::new();
    };
    let mut queries = vec![primary];
    let artist_trimmed = artist.trim();
    let artist_clean = clean_artist_credit(artist_trimmed, title.trim());
    let wanted = artist_names(artist_clean);
    let effective_title = effective_query_title(title.trim(), &wanted);
    let core = title_core(effective_title);
    if !core.is_empty() && core != normalize_text(effective_title) {
        let core_query = format!("{artist_clean} {core}");
        if !queries.contains(&core_query) {
            queries.push(core_query);
        }
    }
    queries
}

/// Scores a candidate against the requested track. Returns `None` when the
/// candidate is not a credible match.
pub(crate) fn score_media_candidate(
    query_title: &str,
    query_artist: &str,
    duration_ms: Option<u64>,
    target: QualityTier,
    candidate: &MediaCandidate,
) -> Option<i64> {
    if is_placeholder_artist(query_artist) {
        return None;
    }
    let wanted_artists = artist_names(clean_artist_credit(query_artist, query_title));
    if wanted_artists.is_empty() {
        return None;
    }
    let effective_title = effective_query_title(query_title, &wanted_artists);
    let query_core = title_core(effective_title);
    let candidate_core = title_core(&candidate.title);
    if query_core.is_empty() || candidate_core.is_empty() {
        return None;
    }
    if !versions_match(effective_title, &candidate.title) {
        return None;
    }
    if query_core != candidate_core {
        return None;
    }
    let mut score = 100i64;

    let offered: Vec<String> = candidate
        .artists
        .iter()
        .flat_map(|name| artist_names(name))
        .collect();
    if !artists_match(&wanted_artists, &offered) {
        return None;
    }
    let exact = wanted_artists
        .iter()
        .any(|wanted_name| offered.iter().any(|offered_name| offered_name == wanted_name));
    score += if exact { 50 } else { 20 };

    if let Some(ms) = duration_ms {
        if candidate.duration_seconds > 0 {
            let requested_seconds = (ms / 1000) as i64;
            let delta = (requested_seconds - candidate.duration_seconds).abs();
            if delta > MAX_DURATION_DELTA_SECONDS {
                return None;
            }
            score += if delta <= 2 { 20 } else { 20 - delta };
        }
    }

    if target == QualityTier::HiResLossless && candidate.hires {
        score += 15;
    }
    score += candidate.popularity.clamp(0, 100) / 20;
    Some(score)
}

/// Builds the cache key shared by provider track-match caches.
pub(crate) fn match_cache_key(track: &crate::downloads::types::TrackRef) -> String {
    format!(
        "{}|{}|{}|{}",
        normalize_text(track.title.trim()),
        normalize_text(track.artist.trim()),
        track.duration_ms.unwrap_or(0),
        track.isrc.as_deref().unwrap_or("")
    )
}

/// Decodes the HTML entities found in provider catalog titles.
pub(crate) fn decode_html_entities(value: &str) -> String {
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
                "apos" | "#39" => Some('\''),
                "nbsp" => Some(' '),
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

#[cfg(test)]
mod tests {
    use super::*;

    fn candidate(title: &str, artists: &[&str]) -> MediaCandidate {
        MediaCandidate {
            title: title.to_string(),
            artists: artists.iter().map(|s| (*s).to_string()).collect(),
            duration_seconds: 200,
            hires: false,
            popularity: 50,
        }
    }

    #[test]
    fn rejects_partial_word_title_and_artist_false_positives() {
        // Short title should not match unrelated words or longer unrelated titles
        assert!(score_media_candidate(
            "One",
            "U2",
            None,
            QualityTier::Lossless,
            &candidate("Someone", &["U2"]),
        )
        .is_none());
        assert!(score_media_candidate(
            "Love",
            "Kendrick Lamar",
            None,
            QualityTier::Lossless,
            &candidate("I Love You", &["Kendrick Lamar"]),
        )
        .is_none());

        // Artist substring should not match different artist names
        assert!(score_media_candidate(
            "Imagine",
            "John",
            None,
            QualityTier::Lossless,
            &candidate("Imagine", &["Johnny Cash"]),
        )
        .is_none());
        assert!(score_media_candidate(
            "Breathin",
            "Aria",
            None,
            QualityTier::Lossless,
            &candidate("Breathin", &["Ariana Grande"]),
        )
        .is_none());
        assert!(score_media_candidate(
            "OG",
            "Shubh",
            None,
            QualityTier::Lossless,
            &candidate("OG", &["OG Shubh"]),
        )
        .is_none());
        assert!(score_media_candidate(
            "Passionfruit",
            "Drake",
            None,
            QualityTier::Lossless,
            &candidate("Passionfruit", &["Drake Bell"]),
        )
        .is_none());
        assert!(score_media_candidate(
            "Ice",
            "Shubh",
            None,
            QualityTier::Lossless,
            &candidate("Ice T", &["Shubh"]),
        )
        .is_none());
        assert!(score_media_candidate(
            "The Flow",
            "Artist",
            None,
            QualityTier::Lossless,
            &candidate("The Flow", &["Artist"]),
        )
        .is_none());
    }

    #[test]
    fn matches_topic_artists_and_artist_prefixed_titles() {
        assert!(score_media_candidate(
            "Chandelier",
            "Sia - Topic",
            None,
            QualityTier::Lossless,
            &candidate("Chandelier", &["Sia"]),
        )
        .is_some());

        assert!(score_media_candidate(
            "Yo Yo Honey Singh - Naam Honey Singh",
            "Yo Yo Honey Singh",
            None,
            QualityTier::Lossless,
            &candidate("Naam Honey Singh", &["Yo Yo Honey Singh"]),
        )
        .is_some());
    }

    #[test]
    fn requires_both_artist_and_song_title_to_match() {
        let misspelled = candidate("Naam Honey Singh", &["Honey Singh"]);
        assert!(score_media_candidate(
            "Naam Honey Singh",
            "Yo Yo Honey Singh",
            None,
            QualityTier::Lossless,
            &misspelled,
        )
        .is_none());

        let missing_artist = candidate("Naam Honey Singh", &[]);
        assert!(score_media_candidate(
            "Naam Honey Singh",
            "Yo Yo Honey Singh",
            None,
            QualityTier::Lossless,
            &missing_artist,
        )
        .is_none());

        // A different song by the right artist must not match.
        let different_song = candidate("Honey", &["Yo Yo Honey Singh"]);
        assert!(score_media_candidate(
            "Naam Honey Singh",
            "Yo Yo Honey Singh",
            None,
            QualityTier::Lossless,
            &different_song,
        )
        .is_none());

        // Placeholder artist metadata is never matched by guessing.
        assert!(score_media_candidate(
            "Naam Honey Singh",
            "Unknown Artist",
            None,
            QualityTier::Lossless,
            &candidate("Naam Honey Singh", &["Yo Yo Honey Singh"]),
        )
        .is_none());
    }

    #[test]
    fn requested_and_candidate_versions_must_agree() {
        assert!(score_media_candidate(
            "song (remix)",
            "Daft Punk",
            None,
            QualityTier::Lossless,
            &candidate("Song (Remix)", &["Daft Punk"]),
        )
        .is_some());
        assert!(score_media_candidate(
            "song (remix)",
            "Daft Punk",
            None,
            QualityTier::Lossless,
            &candidate("Song", &["Daft Punk"]),
        )
        .is_none());
        assert!(score_media_candidate(
            "song",
            "Daft Punk",
            None,
            QualityTier::Lossless,
            &candidate("Song (Live)", &["Daft Punk"]),
        )
        .is_none());
        // A title that merely contains a marker word is not a version suffix.
        assert!(score_media_candidate(
            "Live Forever",
            "Oasis",
            None,
            QualityTier::Lossless,
            &candidate("Live Forever", &["Oasis"]),
        )
        .is_some());
    }

    #[test]
    fn search_query_never_drops_the_artist() {
        assert_eq!(
            search_query("Naam Honey Singh", "Yo Yo Honey Singh"),
            Some("Yo Yo Honey Singh Naam Honey Singh".into())
        );
        assert_eq!(
            search_query("Chandelier", "Sia - Topic"),
            Some("Sia Chandelier".into())
        );
        assert_eq!(
            search_query("Naam Honey Singh", "Yo Yo Honey Singh - Naam Honey Singh"),
            Some("Yo Yo Honey Singh Naam Honey Singh".into())
        );
        assert!(search_query("Naam Honey Singh", "").is_none());
        assert!(search_query("Naam Honey Singh", "Unknown Artist").is_none());
        assert!(search_query("", "Artist").is_none());
    }

    #[test]
    fn search_queries_keep_artist_and_add_core_title_only_when_needed() {
        assert_eq!(
            search_queries("Naam Honey Singh", "Yo Yo Honey Singh"),
            vec!["Yo Yo Honey Singh Naam Honey Singh".to_string()]
        );
        assert_eq!(
            search_queries("Tum Hi Ho (From \"Aashiqui 2\")", "Arijit Singh"),
            vec![
                "Arijit Singh Tum Hi Ho (From \"Aashiqui 2\")".to_string(),
                "Arijit Singh tum hi ho".to_string(),
            ]
        );
        assert!(search_queries("Naam Honey Singh", "Unknown Artist").is_empty());
    }
}
