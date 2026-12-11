//! Search: songs for matching and the remote, and the full results page (songs, videos,
//! artists, albums and playlists).

use serde::Serialize;

use crate::models::{ArtistRef, SearchResult};
use crate::ytmusic::parse::{clean_ytmusic_title_and_artist, parse_artist_refs_from_runs, parse_ytmusic_artist_from_runs, upscale_thumbnail_url};
use crate::ytmusic::{web_remix_context, with_ytm_headers, HTTP_CLIENT};

#[tauri::command]
pub(crate) async fn search_tracks(query: String) -> Result<Vec<SearchResult>, String> {
    Ok(search_songs(&query).await?.into_iter().map(|hit| hit.result).collect())
}

/// One search result plus its length as YouTube Music shows it ("3:45"), when listed.
pub(crate) struct SongHit {
    pub result: SearchResult,
    pub duration: Option<String>,
}

/// "3:45" or "1:02:03", the duration run in a result's subtitle.
fn duration_run(runs: Option<&Vec<serde_json::Value>>) -> Option<String> {
    runs?.iter().rev().filter_map(|r| r.get("text").and_then(|t| t.as_str())).find(|t| {
        let parts: Vec<&str> = t.split(':').collect();
        parts.len() >= 2 && parts.iter().all(|p| !p.is_empty() && p.chars().all(|c| c.is_ascii_digit()))
    }).map(str::to_string)
}

/// The top hit and the song rows for a query, at most 10.
pub(crate) async fn search_songs(query: &str) -> Result<Vec<SongHit>, String> {
    let clean_query = query.trim();
    if clean_query.is_empty() {
        return Ok(Vec::new());
    }

    let client = &*HTTP_CLIENT;
    let body = serde_json::json!({
        "context": web_remix_context(),
        "query": clean_query
    });

    let res = with_ytm_headers(client.post("https://music.youtube.com/youtubei/v1/search"))
        .json(&body)
        .send()
        .await
        .map_err(|e| format!("Network error: {}", e))?;

    let json: serde_json::Value = res
        .json()
        .await
        .map_err(|e| format!("Failed to parse response: {}", e))?;

    let mut results = Vec::new();

    // 1. Check top hit (musicCardShelfRenderer)
    if let Some(card) = json.pointer(
        "/contents/tabbedSearchResultsRenderer/tabs/0/tabRenderer/content/sectionListRenderer/contents/0/musicCardShelfRenderer",
    ) {
        let video_id = card
            .pointer("/title/runs/0/navigationEndpoint/watchEndpoint/videoId")
            .and_then(|v| v.as_str());
        let title = card.pointer("/title/runs/0/text").and_then(|v| v.as_str());
        let raw_thumb = card
            .pointer("/thumbnailRenderer/musicThumbnailRenderer/thumbnail/thumbnails")
            .or_else(|| card.pointer("/thumbnail/musicThumbnailRenderer/thumbnail/thumbnails"))
            .or_else(|| card.pointer("/thumbnail/thumbnails"))
            .and_then(|v| v.as_array())
            .and_then(|arr| arr.last().or_else(|| arr.first()))
            .and_then(|t| t.get("url"))
            .and_then(|u| u.as_str())
            .unwrap_or("");
        let thumb = upscale_thumbnail_url(raw_thumb);

        let subtitle_runs = card.pointer("/subtitle/runs").and_then(|v| v.as_array());
        let raw_artist = subtitle_runs
            .map(|runs| parse_ytmusic_artist_from_runs(runs))
            .unwrap_or_else(|| "YouTube Music".to_string());

        if let (Some(id), Some(t)) = (video_id, title) {
            let (clean_t, clean_a) = clean_ytmusic_title_and_artist(t, &raw_artist);
            let artists = subtitle_runs
                .map(|runs| parse_artist_refs_from_runs(runs))
                .unwrap_or_default();
            results.push(SongHit {
                result: SearchResult {
                    video_id: id.to_string(),
                    title: clean_t,
                    artist: clean_a,
                    artists,
                    thumbnail_url: thumb.to_string(),
                    playlist_id: None,
                    item_type: Some("song".to_string()),
                    queue_source: None,
                },
                duration: duration_run(subtitle_runs),
            });
        }
    }

    // 2. Check song list items (musicResponsiveListItemRenderer)
    if let Some(sections) = json.pointer(
        "/contents/tabbedSearchResultsRenderer/tabs/0/tabRenderer/content/sectionListRenderer/contents",
    ).and_then(|v| v.as_array()) {
        for section in sections {
            let items_opt = section
                .pointer("/itemSectionRenderer/contents")
                .or_else(|| section.pointer("/musicShelfRenderer/contents"))
                .and_then(|v| v.as_array());

            if let Some(items) = items_opt {
                for item in items {
                    if let Some(item_renderer) = item.get("musicResponsiveListItemRenderer") {
                        let video_id = item_renderer
                            .pointer("/overlay/musicItemThumbnailOverlayRenderer/content/musicPlayButtonRenderer/playNavigationEndpoint/watchEndpoint/videoId")
                            .or_else(|| item_renderer.pointer("/playlistItemData/videoId"))
                            .or_else(|| item_renderer.pointer("/flexColumns/0/musicResponsiveListItemFlexColumnRenderer/text/runs/0/navigationEndpoint/watchEndpoint/videoId"))
                            .and_then(|v| v.as_str());

                        let title = item_renderer
                            .pointer("/flexColumns/0/musicResponsiveListItemFlexColumnRenderer/text/runs/0/text")
                            .and_then(|v| v.as_str());

                        let subtitle_runs = item_renderer
                            .pointer("/flexColumns/1/musicResponsiveListItemFlexColumnRenderer/text/runs")
                            .and_then(|v| v.as_array());
                        let raw_artist = subtitle_runs
                            .map(|runs| parse_ytmusic_artist_from_runs(runs))
                            .unwrap_or_else(|| "Unknown Artist".to_string());

                        let raw_thumb = item_renderer
                            .pointer("/thumbnailRenderer/musicThumbnailRenderer/thumbnail/thumbnails")
                            .or_else(|| item_renderer.pointer("/thumbnail/musicThumbnailRenderer/thumbnail/thumbnails"))
                            .or_else(|| item_renderer.pointer("/thumbnail/thumbnails"))
                            .and_then(|v| v.as_array())
                            .and_then(|arr| arr.last().or_else(|| arr.first()))
                            .and_then(|t| t.get("url"))
                            .and_then(|u| u.as_str())
                            .unwrap_or("");
                        let thumb = upscale_thumbnail_url(raw_thumb);

                        if let (Some(id), Some(t)) = (video_id, title) {
                            let (clean_t, clean_a) = clean_ytmusic_title_and_artist(t, &raw_artist);
                            let artists = subtitle_runs
                                .map(|runs| parse_artist_refs_from_runs(runs))
                                .unwrap_or_default();
                            if !results.iter().any(|r| r.result.video_id == id) {
                                results.push(SongHit {
                                    result: SearchResult {
                                        video_id: id.to_string(),
                                        title: clean_t,
                                        artist: clean_a,
                                        artists,
                                        thumbnail_url: thumb.to_string(),
                                        playlist_id: None,
                                        item_type: Some("song".to_string()),
                                        queue_source: None,
                                    },
                                    duration: duration_run(subtitle_runs),
                                });
                            }
                        }

                        if results.len() >= 10 {
                            break;
                        }
                    }
                }
            }
            if results.len() >= 10 {
                break;
            }
        }
    }

    Ok(results)
}

/// Everything a search returns, grouped the way the results page shows it.
#[derive(Debug, Default, Serialize)]
pub struct SearchResults {
    /// YouTube Music's top result, when it names one.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub top: Option<SearchResult>,
    pub songs: Vec<SearchResult>,
    pub videos: Vec<SearchResult>,
    pub artists: Vec<SearchResult>,
    pub albums: Vec<SearchResult>,
    pub playlists: Vec<SearchResult>,
    /// A one-kind list that has more: pass it to `search_more` for the next page.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub continuation: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq)]
enum Kind {
    Song,
    Video,
    Artist,
    Album,
    Playlist,
}

/// The `params` value that narrows a search to one kind of result, as the website sends it.
fn filter_params(filter: &str) -> Option<&'static str> {
    match filter {
        "song" => Some("EgWKAQIIAWoMEA4QChADEAQQCRAF"),
        "video" => Some("EgWKAQIQAWoMEA4QChADEAQQCRAF"),
        "album" => Some("EgWKAQIYAWoMEA4QChADEAQQCRAF"),
        "artist" => Some("EgWKAQIgAWoMEA4QChADEAQQCRAF"),
        "playlist" => Some("EgWKAQIoAWoMEA4QChADEAQQCRAF"),
        _ => None,
    }
}

/// Search for everything, or with `filter` ("song", "video", "album", "artist" or
/// "playlist") for a longer list of that one kind.
#[tauri::command]
pub(crate) async fn search_all(query: String, filter: Option<String>) -> Result<SearchResults, String> {
    let clean_query = query.trim();
    if clean_query.is_empty() {
        return Ok(SearchResults::default());
    }

    let mut body = serde_json::json!({
        "context": web_remix_context(),
        "query": clean_query
    });
    if let Some(params) = filter.as_deref().and_then(filter_params) {
        body["params"] = serde_json::Value::String(params.to_string());
    }

    let res = with_ytm_headers(HTTP_CLIENT.post("https://music.youtube.com/youtubei/v1/search"))
        .json(&body)
        .send()
        .await
        .map_err(|e| format!("Network error: {}", e))?;

    let json: serde_json::Value = res
        .json()
        .await
        .map_err(|e| format!("Failed to parse response: {}", e))?;

    Ok(parse_search_results(&json))
}

/// The next page (about 20 more) of a one-kind search, from the `continuation` the
/// previous page came with.
#[tauri::command]
pub(crate) async fn search_more(continuation: String) -> Result<SearchResults, String> {
    let token = continuation.trim();
    if token.is_empty() {
        return Ok(SearchResults::default());
    }
    let request = HTTP_CLIENT
        .post("https://music.youtube.com/youtubei/v1/search")
        .query(&[("ctoken", token), ("continuation", token), ("type", "next")]);
    let json: serde_json::Value = with_ytm_headers(request)
        .json(&serde_json::json!({ "context": web_remix_context() }))
        .send()
        .await
        .map_err(|e| format!("Network error: {}", e))?
        .json()
        .await
        .map_err(|e| format!("Failed to parse response: {}", e))?;

    Ok(parse_search_continuation(&json))
}

/// What YouTube Music suggests for a half-typed search ("daft p" → "daft punk", …).
#[tauri::command]
pub(crate) async fn search_suggestions(query: String) -> Result<Vec<String>, String> {
    let input = query.trim();
    if input.is_empty() {
        return Ok(Vec::new());
    }
    let json: serde_json::Value =
        with_ytm_headers(HTTP_CLIENT.post("https://music.youtube.com/youtubei/v1/music/get_search_suggestions"))
            .json(&serde_json::json!({ "context": web_remix_context(), "input": input }))
            .send()
            .await
            .map_err(|e| format!("Network error: {}", e))?
            .json()
            .await
            .map_err(|e| format!("Failed to parse response: {}", e))?;

    Ok(parse_suggestions(&json))
}

/// The suggested searches in a `get_search_suggestions` response, in order, without repeats.
/// The response also suggests songs and artists directly; only the searches are used.
fn parse_suggestions(json: &serde_json::Value) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    let sections = json.get("contents").and_then(|v| v.as_array());
    for section in sections.into_iter().flatten() {
        let items = section
            .pointer("/searchSuggestionsSectionRenderer/contents")
            .and_then(|v| v.as_array());
        for item in items.into_iter().flatten() {
            let Some(query) = item
                .pointer("/searchSuggestionRenderer/navigationEndpoint/searchEndpoint/query")
                .and_then(|v| v.as_str())
            else {
                continue;
            };
            let query = query.trim();
            if !query.is_empty() && !out.iter().any(|seen| seen == query) {
                out.push(query.to_string());
            }
        }
    }
    out
}

/// The token for a shelf's next page, when it has one.
fn next_continuation(shelf: &serde_json::Value) -> Option<String> {
    shelf
        .pointer("/continuations/0/nextContinuationData/continuation")
        .and_then(|v| v.as_str())
        .filter(|token| !token.is_empty())
        .map(str::to_string)
}

/// A subtitle's text, split at its " • " separators, without a leading type word.
/// "Album • Daft Punk • 2013" → ["Daft Punk", "2013"].
fn subtitle_parts(runs: Option<&Vec<serde_json::Value>>) -> Vec<String> {
    const TYPE_WORDS: [&str; 7] = ["Song", "Video", "Artist", "Album", "Single", "EP", "Playlist"];
    let text: String = runs
        .map(|runs| runs.iter().filter_map(|r| r.get("text").and_then(|t| t.as_str())).collect())
        .unwrap_or_default();
    let mut parts: Vec<String> = text
        .split(['•', '·'])
        .map(|p| p.trim().to_string())
        .filter(|p| !p.is_empty())
        .collect();
    if parts.first().is_some_and(|first| TYPE_WORDS.iter().any(|w| first.eq_ignore_ascii_case(w))) {
        parts.remove(0);
    }
    parts
}

fn largest_thumbnail(value: &serde_json::Value) -> String {
    let raw = value
        .pointer("/thumbnail/musicThumbnailRenderer/thumbnail/thumbnails")
        .or_else(|| value.pointer("/thumbnailRenderer/musicThumbnailRenderer/thumbnail/thumbnails"))
        .or_else(|| value.pointer("/thumbnail/thumbnails"))
        .and_then(|v| v.as_array())
        .and_then(|arr| arr.last())
        .and_then(|t| t.get("url"))
        .and_then(|u| u.as_str())
        .unwrap_or("");
    upscale_thumbnail_url(raw)
}

/// One result from its parts. `browse` is what opening it leads to (an artist, album or
/// playlist page); `watch` is what playing it starts. Podcasts, episodes and profiles
/// give None: the app has no page for them.
fn search_entry(
    title: &str,
    subtitle_runs: Option<&Vec<serde_json::Value>>,
    browse: Option<&serde_json::Value>,
    watch: Option<&serde_json::Value>,
    thumbnail_url: String,
) -> Option<(Kind, SearchResult)> {
    if let Some(browse) = browse {
        let browse_id = browse.get("browseId").and_then(|v| v.as_str())?;
        let page_type = browse
            .pointer("/browseEndpointContextSupportedConfigs/browseEndpointContextMusicConfig/pageType")
            .and_then(|v| v.as_str())?;
        let parts = subtitle_parts(subtitle_runs);
        let (kind, item_type, playlist_id, artist, artists) = match page_type {
            "MUSIC_PAGE_TYPE_ARTIST" => (
                Kind::Artist,
                "artist",
                browse_id.to_string(),
                parts.join(" • "),
                vec![ArtistRef { name: title.to_string(), browse_id: browse_id.to_string() }],
            ),
            "MUSIC_PAGE_TYPE_ALBUM" => (
                Kind::Album,
                "album",
                browse_id.to_string(),
                parts.first().cloned().unwrap_or_default(),
                subtitle_runs.map(|runs| parse_artist_refs_from_runs(runs)).unwrap_or_default(),
            ),
            "MUSIC_PAGE_TYPE_PLAYLIST" => (
                Kind::Playlist,
                "playlist",
                browse_id.strip_prefix("VL").unwrap_or(browse_id).to_string(),
                parts.first().cloned().unwrap_or_default(),
                Vec::new(),
            ),
            _ => return None,
        };
        return Some((
            kind,
            SearchResult {
                video_id: String::new(),
                title: title.to_string(),
                artist,
                artists,
                thumbnail_url,
                playlist_id: Some(playlist_id),
                item_type: Some(item_type.to_string()),
                queue_source: None,
            },
        ));
    }

    let watch = watch?;
    let video_id = watch.get("videoId").and_then(|v| v.as_str())?;
    let video_type = watch
        .pointer("/watchEndpointMusicSupportedConfigs/watchEndpointMusicConfig/musicVideoType")
        .and_then(|v| v.as_str())
        .unwrap_or("MUSIC_VIDEO_TYPE_ATV");
    let kind = match video_type {
        "MUSIC_VIDEO_TYPE_PODCAST_EPISODE" => return None,
        "MUSIC_VIDEO_TYPE_ATV" => Kind::Song,
        _ => Kind::Video,
    };
    let raw_artist = subtitle_runs
        .map(|runs| parse_ytmusic_artist_from_runs(runs))
        .unwrap_or_else(|| "Unknown Artist".to_string());
    let (title, artist) = clean_ytmusic_title_and_artist(title, &raw_artist);
    Some((
        kind,
        SearchResult {
            video_id: video_id.to_string(),
            title,
            artist,
            artists: subtitle_runs.map(|runs| parse_artist_refs_from_runs(runs)).unwrap_or_default(),
            thumbnail_url,
            playlist_id: None,
            // A video plays like a song everywhere else in the app.
            item_type: Some("song".to_string()),
            queue_source: None,
        },
    ))
}

/// A row of the results list (`musicResponsiveListItemRenderer`).
fn search_row(row: &serde_json::Value) -> Option<(Kind, SearchResult)> {
    let title_run = row.pointer("/flexColumns/0/musicResponsiveListItemFlexColumnRenderer/text/runs/0")?;
    let title = title_run.get("text").and_then(|v| v.as_str())?;
    let subtitle_runs = row
        .pointer("/flexColumns/1/musicResponsiveListItemFlexColumnRenderer/text/runs")
        .and_then(|v| v.as_array());
    let browse = row.pointer("/navigationEndpoint/browseEndpoint");
    let watch = row
        .pointer("/overlay/musicItemThumbnailOverlayRenderer/content/musicPlayButtonRenderer/playNavigationEndpoint/watchEndpoint")
        .or_else(|| title_run.pointer("/navigationEndpoint/watchEndpoint"));
    search_entry(title, subtitle_runs, browse, watch, largest_thumbnail(row))
}

/// The "Top result" card (`musicCardShelfRenderer`).
fn search_card(card: &serde_json::Value) -> Option<(Kind, SearchResult)> {
    let title_run = card.pointer("/title/runs/0")?;
    let title = title_run.get("text").and_then(|v| v.as_str())?;
    let subtitle_runs = card.pointer("/subtitle/runs").and_then(|v| v.as_array());
    let browse = title_run.pointer("/navigationEndpoint/browseEndpoint");
    let watch = title_run.pointer("/navigationEndpoint/watchEndpoint");
    search_entry(title, subtitle_runs, browse, watch, largest_thumbnail(card))
}

/// Sorts a search response into the page's groups. The unfiltered response is one mixed
/// list; a filtered one is a single shelf. Both hold the same kind of rows.
fn parse_search_results(json: &serde_json::Value) -> SearchResults {
    let mut out = SearchResults::default();
    let Some(sections) = json
        .pointer("/contents/tabbedSearchResultsRenderer/tabs/0/tabRenderer/content/sectionListRenderer/contents")
        .and_then(|v| v.as_array())
    else {
        return out;
    };

    let mut rows: Vec<&serde_json::Value> = Vec::new();
    // Rows before this index sit inside the top result's card.
    let mut card_rows = 0;
    let mut top_artist: Option<ArtistRef> = None;
    for section in sections {
        if let Some(card) = section.get("musicCardShelfRenderer") {
            if let Some((kind, result)) = search_card(card) {
                if kind == Kind::Artist {
                    top_artist = result.artists.first().cloned();
                }
                out.top = Some(result);
            }
            // The card lists a few songs of its own under the top result.
            if let Some(items) = card.get("contents").and_then(|v| v.as_array()) {
                rows.extend(items.iter().filter_map(|i| i.get("musicResponsiveListItemRenderer")));
                card_rows = rows.len();
            }
            continue;
        }
        // A one-kind search is a single shelf, which says whether it has more.
        if let Some(shelf) = section.get("musicShelfRenderer") {
            if out.continuation.is_none() {
                out.continuation = next_continuation(shelf);
            }
        }
        let items = section
            .pointer("/itemSectionRenderer/contents")
            .or_else(|| section.pointer("/musicShelfRenderer/contents"))
            .and_then(|v| v.as_array());
        if let Some(items) = items {
            rows.extend(items.iter().filter_map(|i| i.get("musicResponsiveListItemRenderer")));
        }
    }

    sort_rows(rows, card_rows, top_artist.as_ref(), &mut out);
    out
}

/// A `search_more` response: one more page of the same shelf.
fn parse_search_continuation(json: &serde_json::Value) -> SearchResults {
    let mut out = SearchResults::default();
    let Some(shelf) = json.pointer("/continuationContents/musicShelfContinuation") else {
        return out;
    };
    out.continuation = next_continuation(shelf);
    let rows: Vec<&serde_json::Value> = shelf
        .get("contents")
        .and_then(|v| v.as_array())
        .map(|items| items.iter().filter_map(|i| i.get("musicResponsiveListItemRenderer")).collect())
        .unwrap_or_default();
    sort_rows(rows, 0, None, &mut out);
    out
}

/// Sorts result rows into `out`'s groups, skipping repeats. The first `card_rows` rows sit
/// inside the top result's card.
fn sort_rows(rows: Vec<&serde_json::Value>, card_rows: usize, top_artist: Option<&ArtistRef>, out: &mut SearchResults) {
    let mut seen: Vec<String> = Vec::new();
    for (index, row) in rows.into_iter().enumerate() {
        let Some((kind, mut result)) = search_row(row) else { continue };
        // An artist's card names no artist on its songs ("Song • 5:38"): they are the artist's own.
        if index < card_rows && result.artists.is_empty() {
            if let Some(artist) = top_artist {
                result.artist = artist.name.clone();
                result.artists = vec![artist.clone()];
            }
        }
        let key = if result.video_id.is_empty() {
            result.playlist_id.clone().unwrap_or_default()
        } else {
            result.video_id.clone()
        };
        if key.is_empty() || seen.contains(&key) {
            continue;
        }
        seen.push(key);
        match kind {
            Kind::Song => out.songs.push(result),
            Kind::Video => out.videos.push(result),
            Kind::Artist => out.artists.push(result),
            Kind::Album => out.albums.push(result),
            Kind::Playlist => out.playlists.push(result),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn text_column(runs: serde_json::Value) -> serde_json::Value {
        json!({ "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": runs } } })
    }

    fn browse_endpoint(id: &str, page_type: &str) -> serde_json::Value {
        json!({
            "browseEndpoint": {
                "browseId": id,
                "browseEndpointContextSupportedConfigs": {
                    "browseEndpointContextMusicConfig": { "pageType": page_type }
                }
            }
        })
    }

    fn watch_endpoint(id: &str, video_type: &str) -> serde_json::Value {
        json!({
            "watchEndpoint": {
                "videoId": id,
                "watchEndpointMusicSupportedConfigs": {
                    "watchEndpointMusicConfig": { "musicVideoType": video_type }
                }
            }
        })
    }

    /// A row that opens a page (artist, album, playlist, profile, podcast).
    fn page_row(title: &str, subtitle: &str, id: &str, page_type: &str) -> serde_json::Value {
        json!({ "itemSectionRenderer": { "contents": [{ "musicResponsiveListItemRenderer": {
            "flexColumns": [
                text_column(json!([{ "text": title }])),
                text_column(json!([{ "text": subtitle }])),
            ],
            "navigationEndpoint": browse_endpoint(id, page_type),
            "thumbnail": { "musicThumbnailRenderer": { "thumbnail": { "thumbnails": [
                { "url": "https://lh3.googleusercontent.com/small=w60-h60" },
                { "url": "https://lh3.googleusercontent.com/big=w120-h120" },
            ] } } },
        } }] } })
    }

    /// A row that plays (song, video, episode).
    fn play_row(title: &str, subtitle: serde_json::Value, id: &str, video_type: &str) -> serde_json::Value {
        json!({ "musicResponsiveListItemRenderer": {
            "flexColumns": [
                text_column(json!([{ "text": title, "navigationEndpoint": watch_endpoint(id, video_type) }])),
                text_column(subtitle),
            ],
            "overlay": { "musicItemThumbnailOverlayRenderer": { "content": { "musicPlayButtonRenderer": {
                "playNavigationEndpoint": watch_endpoint(id, video_type)
            } } } },
        } })
    }

    fn artist_run(name: &str, id: &str) -> serde_json::Value {
        json!({ "text": name, "navigationEndpoint": browse_endpoint(id, "MUSIC_PAGE_TYPE_ARTIST") })
    }

    fn response(sections: Vec<serde_json::Value>) -> serde_json::Value {
        json!({ "contents": { "tabbedSearchResultsRenderer": { "tabs": [{ "tabRenderer": { "content": {
            "sectionListRenderer": { "contents": sections }
        } } }] } } })
    }

    fn mixed_response() -> serde_json::Value {
        let song_subtitle = json!([
            { "text": "Song" }, { "text": " • " }, artist_run("Daft Punk", "UCdaft"),
        ]);
        let video_subtitle = json!([
            { "text": "Video" }, { "text": " • " }, artist_run("Daft Punk", "UCdaft"),
            { "text": " • " }, { "text": "143M views" },
        ]);
        response(vec![
            json!({ "musicCardShelfRenderer": {
                "title": { "runs": [{ "text": "Daft Punk",
                    "navigationEndpoint": browse_endpoint("UCdaft", "MUSIC_PAGE_TYPE_ARTIST") }] },
                "subtitle": { "runs": [{ "text": "Artist" }, { "text": " • " }, { "text": "68.7M monthly audience" }] },
                "contents": [
                    { "messageRenderer": {} },
                    play_row("Instant Crush", json!([{ "text": "Song" }, { "text": " • " }, { "text": "5:38" }]), "song1", "MUSIC_VIDEO_TYPE_ATV"),
                ],
            } }),
            page_row("The Weeknd", "Artist • 256M monthly audience", "UCweeknd", "MUSIC_PAGE_TYPE_ARTIST"),
            page_row("Discovery", "Album • Daft Punk • 2001", "MPREb_disc", "MUSIC_PAGE_TYPE_ALBUM"),
            page_row("Burnin'", "Single • Daft Punk • 2006", "MPREb_burn", "MUSIC_PAGE_TYPE_ALBUM"),
            json!({ "itemSectionRenderer": { "contents": [
                play_row("Fresh", song_subtitle.clone(), "song2", "MUSIC_VIDEO_TYPE_ATV"),
            ] } }),
            json!({ "itemSectionRenderer": { "contents": [
                play_row("Instant Crush", song_subtitle, "song1", "MUSIC_VIDEO_TYPE_ATV"),
            ] } }),
            json!({ "itemSectionRenderer": { "contents": [
                play_row("Around the World", video_subtitle, "video1", "MUSIC_VIDEO_TYPE_OMV"),
            ] } }),
            page_row("Best Of Daft Punk", "Playlist • misterepicpants • 5.9M views", "VLPLbest", "MUSIC_PAGE_TYPE_PLAYLIST"),
            json!({ "itemSectionRenderer": { "contents": [
                play_row("A podcast episode", json!([{ "text": "Episode" }]), "ep1", "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"),
            ] } }),
            page_row("daft punk fan", "Profile • @someone", "UCfan", "MUSIC_PAGE_TYPE_USER_CHANNEL"),
            page_row("A podcast", "Podcast • Someone", "MPSPPLpod", "MUSIC_PAGE_TYPE_PODCAST_SHOW_DETAIL_PAGE"),
        ])
    }

    #[test]
    fn sorts_a_mixed_response_into_groups() {
        let results = parse_search_results(&mixed_response());

        let ids = |items: &[SearchResult]| -> Vec<String> {
            items.iter().map(|i| if i.video_id.is_empty() { i.playlist_id.clone().unwrap() } else { i.video_id.clone() }).collect()
        };
        // The card's own song comes first and its repeat further down is dropped.
        assert_eq!(ids(&results.songs), ["song1", "song2"]);
        assert_eq!(ids(&results.videos), ["video1"]);
        assert_eq!(ids(&results.artists), ["UCweeknd"]);
        assert_eq!(ids(&results.albums), ["MPREb_disc", "MPREb_burn"]);
        // The "VL" browse prefix is dropped: the playlist page takes the bare id.
        assert_eq!(ids(&results.playlists), ["PLbest"]);
    }

    #[test]
    fn the_top_result_can_be_an_artist() {
        let top = parse_search_results(&mixed_response()).top.expect("a top result");
        assert_eq!(top.title, "Daft Punk");
        assert_eq!(top.item_type.as_deref(), Some("artist"));
        assert_eq!(top.playlist_id.as_deref(), Some("UCdaft"));
        assert_eq!(top.video_id, "");
        assert_eq!(top.artist, "68.7M monthly audience");
        assert_eq!(top.artists, vec![ArtistRef { name: "Daft Punk".into(), browse_id: "UCdaft".into() }]);
    }

    #[test]
    fn rows_carry_their_type_artist_and_cover() {
        let results = parse_search_results(&mixed_response());

        let album = &results.albums[0];
        assert_eq!(album.item_type.as_deref(), Some("album"));
        assert_eq!(album.title, "Discovery");
        assert_eq!(album.artist, "Daft Punk");
        assert!(album.thumbnail_url.contains("big="), "the largest cover is used: {}", album.thumbnail_url);

        assert_eq!(results.albums[1].artist, "Daft Punk", "a single reads like an album");
        assert_eq!(results.playlists[0].item_type.as_deref(), Some("playlist"));
        assert_eq!(results.playlists[0].artist, "misterepicpants");
        assert_eq!(results.artists[0].item_type.as_deref(), Some("artist"));
        assert_eq!(results.artists[0].artist, "256M monthly audience");

        // The artist card's own song names no artist: it takes the card's.
        assert_eq!(results.songs[0].artist, "Daft Punk");
        assert_eq!(results.songs[0].artists, vec![ArtistRef { name: "Daft Punk".into(), browse_id: "UCdaft".into() }]);

        let song = &results.songs[1];
        assert_eq!(song.item_type.as_deref(), Some("song"));
        assert_eq!(song.artist, "Daft Punk");
        assert_eq!(song.artists, vec![ArtistRef { name: "Daft Punk".into(), browse_id: "UCdaft".into() }]);
        // A video plays like a song, so it is typed as one.
        assert_eq!(results.videos[0].item_type.as_deref(), Some("song"));
        assert_eq!(results.videos[0].artist, "Daft Punk");
    }

    #[test]
    fn a_filtered_response_is_one_shelf() {
        // Filtered rows have no leading type word: "Daft Punk • Random Access Memories • 5:38".
        let subtitle = json!([
            artist_run("Daft Punk", "UCdaft"), { "text": " • " },
            { "text": "Random Access Memories" }, { "text": " • " }, { "text": "5:38" },
        ]);
        let json = response(vec![json!({ "musicShelfRenderer": { "contents": [
            play_row("Instant Crush", subtitle.clone(), "song1", "MUSIC_VIDEO_TYPE_ATV"),
            play_row("Get Lucky", subtitle, "song2", "MUSIC_VIDEO_TYPE_ATV"),
        ] } })]);
        let results = parse_search_results(&json);
        assert!(results.top.is_none());
        assert_eq!(results.songs.len(), 2);
        assert_eq!(results.songs[0].artist, "Daft Punk");
        assert_eq!(results.continuation, None);
    }

    #[test]
    fn a_shelf_with_more_carries_its_continuation() {
        let subtitle = json!([artist_run("Daft Punk", "UCdaft"), { "text": " • " }, { "text": "5:38" }]);
        let json = response(vec![json!({ "musicShelfRenderer": {
            "contents": [play_row("Instant Crush", subtitle, "song1", "MUSIC_VIDEO_TYPE_ATV")],
            "continuations": [{ "nextContinuationData": { "continuation": "TOKEN1" } }],
        } })]);
        assert_eq!(parse_search_results(&json).continuation.as_deref(), Some("TOKEN1"));
    }

    #[test]
    fn a_continuation_page_is_more_of_the_same_shelf() {
        let subtitle = json!([artist_run("Daft Punk", "UCdaft"), { "text": " • " }, { "text": "3:40" }]);
        let page = |continuations: serde_json::Value| {
            json!({ "continuationContents": { "musicShelfContinuation": {
                "contents": [
                    play_row("Around the World", subtitle.clone(), "song3", "MUSIC_VIDEO_TYPE_ATV"),
                    play_row("Da Funk", subtitle.clone(), "song4", "MUSIC_VIDEO_TYPE_ATV"),
                ],
                "continuations": continuations,
            } } })
        };
        let more = parse_search_continuation(&page(json!([{ "nextContinuationData": { "continuation": "TOKEN2" } }])));
        assert_eq!(more.songs.len(), 2);
        assert_eq!(more.songs[1].video_id, "song4");
        assert_eq!(more.continuation.as_deref(), Some("TOKEN2"));

        // The last page has no token, and an unexpected reply is simply empty.
        assert_eq!(parse_search_continuation(&page(json!([]))).continuation, None);
        assert!(parse_search_continuation(&json!({})).songs.is_empty());
    }

    #[test]
    fn suggestions_are_the_suggested_searches_in_order() {
        let suggestion = |query: &str| {
            json!({ "searchSuggestionRenderer": {
                "suggestion": { "runs": [{ "text": query }] },
                "navigationEndpoint": { "searchEndpoint": { "query": query } },
            } })
        };
        let json = json!({ "contents": [
            { "searchSuggestionsSectionRenderer": { "contents": [
                suggestion("daft punk"), suggestion("daft punk get lucky"), suggestion("daft punk"),
            ] } },
            // The second section suggests songs and artists themselves; those are skipped.
            { "searchSuggestionsSectionRenderer": { "contents": [
                { "musicResponsiveListItemRenderer": {} },
            ] } },
        ] });
        assert_eq!(parse_suggestions(&json), ["daft punk", "daft punk get lucky"]);
        assert!(parse_suggestions(&json!({})).is_empty());
    }

    #[test]
    fn an_empty_or_unexpected_response_gives_no_results() {
        let results = parse_search_results(&json!({ "contents": {} }));
        assert!(results.top.is_none());
        assert!(results.songs.is_empty() && results.videos.is_empty() && results.artists.is_empty());
        assert!(results.albums.is_empty() && results.playlists.is_empty());
    }

    #[test]
    fn only_known_filters_narrow_a_search() {
        for filter in ["song", "video", "album", "artist", "playlist"] {
            assert!(filter_params(filter).is_some(), "{filter}");
        }
        assert!(filter_params("all").is_none());
        assert!(filter_params("podcast").is_none());
    }
}
