//! Genre tags for a song, used to pick its visual mood (fonts, colours, motion).
//! iTunes Search API genre (free, no key), then Last.fm tags when the build has a Last.fm key,
//! else MusicBrainz artist tags (free, no key).

use std::collections::{HashMap, HashSet};
use std::sync::{LazyLock, Mutex};
use std::time::Duration;

#[derive(Clone, serde::Serialize)]
pub(crate) struct SongGenre {
    pub(crate) tags: Vec<String>,
    pub(crate) source: String,
}

/// Shared client for genre tag lookups.
static GENRE_CLIENT: LazyLock<Result<reqwest::Client, String>> = LazyLock::new(|| {
    reqwest::Client::builder()
        .user_agent(concat!(
            "DotMusic/",
            env!("CARGO_PKG_VERSION"),
            " (https://github.com/dot-music)"
        ))
        .timeout(Duration::from_secs(6))
        .build()
        .map_err(|e| e.to_string())
});

static CACHE: LazyLock<Mutex<HashMap<String, SongGenre>>> =
    LazyLock::new(|| Mutex::new(HashMap::new()));

const LASTFM_KEY: Option<&str> = option_env!("DOT_LASTFM_API_KEY");

fn lastfm_key() -> Option<&'static str> {
    LASTFM_KEY.map(str::trim).filter(|k| !k.is_empty())
}

/// Extracts tags from a JSON value at the given pointer, filtering by minimum count
/// and returning tags sorted by count descending (stable).
pub(crate) fn tags_from(value: &serde_json::Value, pointer: &str, min_count: f64) -> Vec<String> {
    let Some(target) = value.pointer(pointer) else {
        return Vec::new();
    };

    let items: &[serde_json::Value] = match target {
        serde_json::Value::Array(arr) => arr.as_slice(),
        obj @ serde_json::Value::Object(_) => std::slice::from_ref(obj),
        _ => return Vec::new(),
    };

    let mut entries: Vec<(String, f64)> = Vec::new();
    for item in items {
        let Some(name) = item.get("name").and_then(|n| n.as_str()) else {
            continue;
        };
        let count = match item.get("count") {
            Some(serde_json::Value::Number(n)) => n.as_f64(),
            Some(serde_json::Value::String(s)) => s.trim().parse::<f64>().ok(),
            _ => None,
        };
        if let Some(c) = count {
            if c >= min_count {
                entries.push((name.to_string(), c));
            }
        }
    }

    entries.sort_by(|a, b| b.1.total_cmp(&a.1));
    entries.into_iter().map(|(name, _)| name).collect()
}

/// Lowercases and trims every tag, dropping empties and duplicates (keeping the first occurrence),
/// keeping at most 10 tags.
fn clean_tags(tags: Vec<String>) -> Vec<String> {
    let mut seen = HashSet::new();
    let mut cleaned = Vec::new();
    for tag in tags {
        let t = tag.trim().to_lowercase();
        if !t.is_empty() && seen.insert(t.clone()) {
            cleaned.push(t);
            if cleaned.len() == 10 {
                break;
            }
        }
    }
    cleaned
}

fn remove_brackets(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut paren_depth = 0;
    let mut bracket_depth = 0;
    for c in s.chars() {
        match c {
            '(' => paren_depth += 1,
            ')' => {
                if paren_depth > 0 {
                    paren_depth -= 1;
                }
            }
            '[' => bracket_depth += 1,
            ']' => {
                if bracket_depth > 0 {
                    bracket_depth -= 1;
                }
            }
            _ => {
                if paren_depth == 0 && bracket_depth == 0 {
                    out.push(c);
                }
            }
        }
    }
    out
}

fn find_marker(s: &str, marker: &str) -> Option<usize> {
    let mut start = 0;
    while let Some(idx) = s[start..].find(marker) {
        let abs_idx = start + idx;
        if abs_idx == 0 || s[..abs_idx].chars().last().map_or(true, |c| !c.is_alphanumeric()) {
            return Some(abs_idx);
        }
        start = abs_idx + marker.len();
    }
    None
}

fn norm(s: &str) -> String {
    let lower = s.to_lowercase();
    let without_brackets = remove_brackets(&lower);
    let mut cut = without_brackets.len();
    for marker in &["feat.", "ft."] {
        if let Some(idx) = find_marker(&without_brackets, marker) {
            cut = cut.min(idx);
        }
    }
    let without_feat = &without_brackets[..cut];
    let filtered: String = without_feat
        .chars()
        .map(|c| if c.is_alphanumeric() { c } else { ' ' })
        .collect();
    filtered.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn first_artist(artist: &str) -> String {
    let lower = artist.to_lowercase();
    let mut cut = lower.len();
    for delim in &[",", "&", " x ", " and "] {
        if let Some(idx) = lower.find(delim) {
            cut = cut.min(idx);
        }
    }
    norm(&lower[..cut])
}

pub(crate) fn itunes_pick(
    results: &[serde_json::Value],
    artist: &str,
    title: &str,
    duration: Option<f64>,
) -> Option<String> {
    let norm_title = norm(title);
    let artist_first = first_artist(artist);

    for result in results {
        let Some(genre) = result
            .get("primaryGenreName")
            .and_then(|g| g.as_str())
            .map(str::trim)
            .filter(|g| !g.is_empty())
        else {
            continue;
        };

        let track_name = result.get("trackName").and_then(|t| t.as_str()).unwrap_or("");
        let norm_track = norm(track_name);
        let title_ok = !norm_title.is_empty()
            && !norm_track.is_empty()
            && (norm_track == norm_title
                || (norm_track.chars().count().min(norm_title.chars().count()) >= 4
                    && (norm_track.contains(&norm_title) || norm_title.contains(&norm_track))));
        if !title_ok {
            continue;
        }

        let artist_name = result.get("artistName").and_then(|a| a.as_str()).unwrap_or("");
        let norm_artist = norm(artist_name);
        let artist_ok = !artist_first.is_empty()
            && !norm_artist.is_empty()
            && (norm_artist.contains(&artist_first) || artist_first.contains(&norm_artist));
        if !artist_ok {
            continue;
        }

        let track_time_sec = result.get("trackTimeMillis").and_then(|v| {
            if let Some(n) = v.as_f64() {
                Some(n / 1000.0)
            } else if let Some(s) = v.as_str() {
                s.trim().parse::<f64>().ok().map(|n| n / 1000.0)
            } else {
                None
            }
        });
        let duration_ok = match (track_time_sec, duration) {
            (Some(t), Some(d)) => (t - d).abs() <= 8.0,
            _ => true,
        };
        if !duration_ok {
            continue;
        }

        return Some(genre.to_string());
    }

    None
}

async fn query_itunes(
    client: &reqwest::Client,
    term: &str,
    country: Option<&str>,
) -> Option<Vec<serde_json::Value>> {
    let mut params = vec![
        ("term", term),
        ("media", "music"),
        ("entity", "song"),
        ("limit", "10"),
    ];
    if let Some(c) = country {
        params.push(("country", c));
    }

    let res = client
        .get("https://itunes.apple.com/search")
        .query(&params)
        .send()
        .await
        .ok()?;

    if !res.status().is_success() {
        return None;
    }

    let val = res.json::<serde_json::Value>().await.ok()?;
    val.get("results").and_then(|r| r.as_array()).cloned()
}

async fn fetch_itunes_genre(
    client: &reqwest::Client,
    artist: &str,
    title: &str,
    duration: Option<f64>,
) -> Option<String> {
    let term = format!("{artist} {title}").trim().to_string();
    if term.is_empty() {
        return None;
    }

    if let Some(results) = query_itunes(client, &term, None).await {
        if let Some(genre) = itunes_pick(&results, artist, title, duration) {
            return Some(genre);
        }
    }

    if let Some(results) = query_itunes(client, &term, Some("IN")).await {
        if let Some(genre) = itunes_pick(&results, artist, title, duration) {
            return Some(genre);
        }
    }

    None
}

async fn fetch_lastfm_tags(client: &reqwest::Client, params: &[(&str, &str)]) -> Vec<String> {
    let Ok(res) = client
        .get("https://ws.audioscrobbler.com/2.0/")
        .query(params)
        .send()
        .await
    else {
        return Vec::new();
    };

    if !res.status().is_success() {
        return Vec::new();
    }

    let Ok(val) = res.json::<serde_json::Value>().await else {
        return Vec::new();
    };

    clean_tags(tags_from(&val, "/toptags/tag", 5.0))
}

async fn fetch_musicbrainz_tags(client: &reqwest::Client, artist: &str) -> Vec<String> {
    let clean_artist = artist.replace('"', "");
    let query = format!("artist:\"{clean_artist}\"");
    let Ok(res) = client
        .get("https://musicbrainz.org/ws/2/artist/")
        .query(&[
            ("query", query.as_str()),
            ("fmt", "json"),
            ("limit", "1"),
        ])
        .send()
        .await
    else {
        return Vec::new();
    };

    if !res.status().is_success() {
        return Vec::new();
    }

    let Ok(val) = res.json::<serde_json::Value>().await else {
        return Vec::new();
    };

    clean_tags(tags_from(&val, "/artists/0/tags", 1.0))
}

#[tauri::command]
pub(crate) async fn song_tags(
    artist: String,
    title: String,
    duration: Option<f64>,
) -> SongGenre {
    // 1. Empty artist -> return empty.
    if artist.trim().is_empty() {
        return SongGenre {
            tags: Vec::new(),
            source: String::new(),
        };
    }

    // 2. Cache hit -> return a clone.
    let cache_key = format!(
        "{}\n{}",
        artist.trim().to_lowercase(),
        title.trim().to_lowercase()
    );

    {
        let cache = CACHE.lock().unwrap_or_else(|e| e.into_inner());
        if let Some(cached) = cache.get(&cache_key) {
            return cached.clone();
        }
    }

    let client: &reqwest::Client = match &*GENRE_CLIENT {
        Ok(c) => c,
        Err(_) => {
            let res = SongGenre {
                tags: Vec::new(),
                source: String::new(),
            };
            let mut cache = CACHE.lock().unwrap_or_else(|e| e.into_inner());
            cache.insert(cache_key, res.clone());
            return res;
        }
    };

    let mut tags = Vec::new();
    let mut source = String::new();

    // 3. iTunes genre lookup:
    if let Some(genre) = fetch_itunes_genre(client, artist.trim(), title.trim(), duration).await {
        let itunes_tags = clean_tags(vec![genre]);
        if !itunes_tags.is_empty() {
            tags = itunes_tags;
            source = "itunes".to_string();
        }
    }

    // 4. If a Last.fm key exists:
    if tags.is_empty() {
        if let Some(key) = lastfm_key() {
            let clean_artist = artist.trim();
            let clean_title = title.trim();

            if !clean_title.is_empty() {
                tags = fetch_lastfm_tags(
                    client,
                    &[
                        ("method", "track.gettoptags"),
                        ("artist", clean_artist),
                        ("track", clean_title),
                        ("autocorrect", "1"),
                        ("api_key", key),
                        ("format", "json"),
                    ],
                )
                .await;
            }

            // If that gives no tags: same with method=artist.gettoptags (no track param).
            if tags.is_empty() {
                tags = fetch_lastfm_tags(
                    client,
                    &[
                        ("method", "artist.gettoptags"),
                        ("artist", clean_artist),
                        ("autocorrect", "1"),
                        ("api_key", key),
                        ("format", "json"),
                    ],
                )
                .await;
            }

            if !tags.is_empty() {
                source = "lastfm".to_string();
            }
        }
    }

    // 5. If still no tags (or no key): MusicBrainz artist search:
    if tags.is_empty() {
        tags = fetch_musicbrainz_tags(client, artist.trim()).await;
        if !tags.is_empty() {
            source = "musicbrainz".to_string();
        }
    }

    let result = SongGenre { tags, source };

    // 6. Store in the cache (also cache an empty result, so a song isn't looked up again this session) and return.
    {
        let mut cache = CACHE.lock().unwrap_or_else(|e| e.into_inner());
        cache.insert(cache_key, result.clone());
    }

    result
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_tags_from_lastfm_shape() {
        let json = serde_json::json!({
            "toptags": {
                "tag": [
                    { "name": "rock", "count": 100 },
                    { "name": "alternative", "count": "50" },
                    { "name": "obscure", "count": 2 }
                ]
            }
        });
        let tags = tags_from(&json, "/toptags/tag", 5.0);
        assert_eq!(tags, vec!["rock", "alternative"]);
    }

    #[test]
    fn test_tags_from_musicbrainz_shape() {
        let json = serde_json::json!({
            "artists": [
                {
                    "id": "123",
                    "name": "Radiohead",
                    "tags": [
                        { "name": "rock", "count": 2 },
                        { "name": "electronic", "count": 10 },
                        { "name": "alternative", "count": 5 }
                    ]
                }
            ]
        });
        let tags = tags_from(&json, "/artists/0/tags", 1.0);
        assert_eq!(tags, vec!["electronic", "alternative", "rock"]);
    }

    #[test]
    fn test_tags_from_missing_pointer() {
        let json = serde_json::json!({
            "other": "value"
        });
        let tags = tags_from(&json, "/toptags/tag", 5.0);
        assert!(tags.is_empty());
    }

    #[test]
    fn test_clean_tags() {
        let raw = vec![
            "  Rock  ".to_string(),
            "POP".to_string(),
            "rock".to_string(),
            "".to_string(),
            "   ".to_string(),
            "indie".to_string(),
        ];
        let cleaned = clean_tags(raw);
        assert_eq!(cleaned, vec!["rock", "pop", "indie"]);
    }

    #[test]
    fn test_itunes_pick_different_song_same_artist() {
        let results = serde_json::json!([
            {
                "trackName": "Another Song",
                "artistName": "Radiohead",
                "primaryGenreName": "Electronic",
                "trackTimeMillis": 240000
            },
            {
                "trackName": "Karma Police",
                "artistName": "Radiohead",
                "primaryGenreName": "Alternative",
                "trackTimeMillis": 261000
            }
        ]);
        let items = results.as_array().unwrap();
        let picked = itunes_pick(items, "Radiohead", "Karma Police", Some(261.0));
        assert_eq!(picked.as_deref(), Some("Alternative"));
    }

    #[test]
    fn test_itunes_pick_rejects_wrong_duration() {
        let results = serde_json::json!([
            {
                "trackName": "Karma Police",
                "artistName": "Radiohead",
                "primaryGenreName": "Alternative",
                "trackTimeMillis": 240000
            }
        ]);
        let items = results.as_array().unwrap();
        let picked = itunes_pick(items, "Radiohead", "Karma Police", Some(270.0));
        assert_eq!(picked, None);
    }

    #[test]
    fn test_itunes_pick_feat_in_title() {
        let results = serde_json::json!([
            {
                "trackName": "God's Plan (feat. Someone)",
                "artistName": "Drake",
                "primaryGenreName": "Hip-Hop/Rap",
                "trackTimeMillis": 198000
            }
        ]);
        let items = results.as_array().unwrap();
        let picked = itunes_pick(items, "Drake", "God's Plan", Some(198.0));
        assert_eq!(picked.as_deref(), Some("Hip-Hop/Rap"));

        let results2 = serde_json::json!([
            {
                "trackName": "God's Plan",
                "artistName": "Drake",
                "primaryGenreName": "Hip-Hop/Rap",
                "trackTimeMillis": 198000
            }
        ]);
        let items2 = results2.as_array().unwrap();
        let picked2 = itunes_pick(items2, "Drake", "God's Plan (feat. Someone)", Some(198.0));
        assert_eq!(picked2.as_deref(), Some("Hip-Hop/Rap"));
    }

    #[test]
    fn test_itunes_pick_devanagari_titles() {
        let results = serde_json::json!([
            {
                "trackName": "तुम ही हो",
                "artistName": "Arijit Singh",
                "primaryGenreName": "Bollywood",
                "trackTimeMillis": 262000
            }
        ]);
        let items = results.as_array().unwrap();
        let picked = itunes_pick(items, "Arijit Singh", "तुम ही हो", Some(262.0));
        assert_eq!(picked.as_deref(), Some("Bollywood"));
    }

    #[test]
    fn test_itunes_pick_empty_list() {
        let picked = itunes_pick(&[], "Artist", "Title", Some(180.0));
        assert_eq!(picked, None);
    }
}
