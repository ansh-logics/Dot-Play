//! Autoplay recommendations from the seed song's YouTube Music radio, and the album a
//! song is on (read from the same `next` page).

use crate::lyrics::matching::{clean_query_artist, clean_query_title};
use crate::models::SearchResult;
use crate::session::SessionState;
use crate::ytmusic::parse::{parse_artist_refs_from_runs, upscale_thumbnail_url};
use crate::ytmusic::{attach_youtube_auth, web_remix_context, with_ytm_headers, HTTP_CLIENT};
use serde::Deserialize;
use tauri::State;

/// A song someone already heard, sent by the frontend so autoplay can skip other versions of it.
#[derive(Debug, Deserialize)]
pub struct ExcludedTrack {
    title: String,
    artist: String,
}

/// Identity of a song across its uploads: "Song (Official Video)" by "Artist - Topic" and
/// "Song" by "Artist feat. X" are the same song for autoplay purposes.
pub(crate) fn song_key(title: &str, artist: &str) -> String {
    let title = clean_query_title(title);
    // Drop any remaining bracketed suffix: (feat. …), [Remastered], (Live)…
    let title = title.split(['(', '[']).next().unwrap_or(&title);
    let (_, primary) = clean_query_artist(artist);
    let squash = |s: &str| s.chars().filter(|c| c.is_alphanumeric()).flat_map(char::to_lowercase).collect::<String>();
    format!("{}|{}", squash(title), squash(&primary))
}

const RADIO_PANEL: &str = "/contents/singleColumnMusicWatchNextResultsRenderer/tabbedRenderer/watchNextTabbedResultsRenderer/tabs/0/tabRenderer/content/musicQueueRenderer/content/playlistPanelRenderer";

async fn post_watch_next(
    client: &reqwest::Client,
    cookies: &Option<String>,
    body: &serde_json::Value,
) -> Option<serde_json::Value> {
    let request = with_ytm_headers(client.post("https://music.youtube.com/youtubei/v1/next"));
    let request = attach_youtube_auth(request, cookies);
    request.json(body).send().await.ok()?.json::<serde_json::Value>().await.ok()
}

fn parse_radio_item(item: &serde_json::Value) -> Option<SearchResult> {
    let r = item.get("playlistPanelVideoRenderer")?;
    let vid = r.get("videoId").and_then(|v| v.as_str()).filter(|v| !v.is_empty())?;
    let title = r.pointer("/title/runs/0/text").and_then(|v| v.as_str()).unwrap_or("Unknown Title");
    let byline_runs = r
        .pointer("/longBylineText/runs")
        .or_else(|| r.pointer("/shortBylineText/runs"))
        .and_then(|v| v.as_array());
    let artist = byline_runs
        .map(|runs| runs.iter().filter_map(|run| run.get("text").and_then(|t| t.as_str())).collect::<String>())
        .filter(|a| !a.is_empty())
        .unwrap_or_else(|| "Artist".to_string());
    let artists = byline_runs
        .map(|runs| parse_artist_refs_from_runs(runs))
        .unwrap_or_default();
    let thumb = r
        .pointer("/thumbnail/thumbnails")
        .and_then(|arr| arr.as_array())
        .and_then(|arr| arr.last().or_else(|| arr.first()))
        .and_then(|t| t.get("url"))
        .and_then(|u| u.as_str())
        .unwrap_or("");
    let thumbnail_url = if thumb.is_empty() {
        format!("https://i.ytimg.com/vi/{}/hqdefault.jpg", vid)
    } else {
        upscale_thumbnail_url(thumb)
    };
    Some(SearchResult {
        video_id: vid.to_string(),
        title: title.to_string(),
        artist,
        artists,
        thumbnail_url,
        playlist_id: None,
        item_type: Some("song".to_string()),
        queue_source: None,
    })
}

/// The first page of a song's YouTube Music radio (about 50 songs), in the radio's order.
pub(crate) async fn fetch_radio(cookies: &Option<String>, video_id: &str) -> Vec<SearchResult> {
    let body = serde_json::json!({
        "context": web_remix_context(),
        "videoId": video_id,
        "playlistId": format!("RDAMVM{}", video_id),
        "isAudioOnly": true
    });
    let Some(json) = post_watch_next(&HTTP_CLIENT, cookies, &body).await else {
        return Vec::new();
    };
    json.pointer(RADIO_PANEL)
        .and_then(|panel| panel.get("contents"))
        .and_then(|v| v.as_array())
        .map(|items| items.iter().filter_map(parse_radio_item).collect())
        .unwrap_or_default()
}

/// Songs for autoplay: the seed's YouTube Music radio, minus everything the listener has
/// heard or has queued (by video ID and by song identity, so other uploads of the same song
/// don't sneak back in). Reads the whole radio panel, not just its top, and follows the
/// radio's continuation once when too few fresh songs are left.
#[tauri::command]
pub(crate) async fn get_related_recommendations(
    state: State<'_, SessionState>,
    video_id: String,
    limit: Option<usize>,
    exclude_ids: Option<Vec<String>>,
    exclude_tracks: Option<Vec<ExcludedTrack>>,
) -> Result<Vec<SearchResult>, String> {
    let clean_id = video_id.trim();
    if clean_id.is_empty() {
        return Ok(Vec::new());
    }
    let limit = limit.unwrap_or(10).clamp(1, 20);

    let mut seen_ids: std::collections::HashSet<String> =
        exclude_ids.unwrap_or_default().into_iter().collect();
    seen_ids.insert(clean_id.to_string());
    let mut seen_keys: std::collections::HashSet<String> = exclude_tracks
        .unwrap_or_default()
        .iter()
        .map(|t| song_key(&t.title, &t.artist))
        .collect();

    let client = &*HTTP_CLIENT;
    let cookies = state.cookies.lock().unwrap().clone();
    let context = web_remix_context();

    let mut picks: Vec<SearchResult> = Vec::with_capacity(limit);
    let mut take = |items: &[serde_json::Value], picks: &mut Vec<SearchResult>| {
        for track in items.iter().filter_map(parse_radio_item) {
            if picks.len() == limit {
                break;
            }
            let key = song_key(&track.title, &track.artist);
            if seen_ids.contains(&track.video_id) || seen_keys.contains(&key) {
                continue;
            }
            seen_ids.insert(track.video_id.clone());
            seen_keys.insert(key);
            picks.push(track);
        }
    };

    let body = serde_json::json!({
        "context": context,
        "videoId": clean_id,
        "playlistId": format!("RDAMVM{}", clean_id),
        "isAudioOnly": true
    });
    let Some(json) = post_watch_next(client, &cookies, &body).await else {
        return Ok(Vec::new());
    };
    let Some(panel) = json.pointer(RADIO_PANEL) else {
        return Ok(Vec::new());
    };
    if let Some(items) = panel.get("contents").and_then(|v| v.as_array()) {
        take(items, &mut picks);
    }

    // The top of a radio is mostly what was just played; go one page deeper if needed.
    const MIN_FRESH: usize = 3;
    let continuation = panel
        .pointer("/continuations/0/nextRadioContinuationData/continuation")
        .and_then(|v| v.as_str());
    if picks.len() < MIN_FRESH.min(limit) {
        if let Some(token) = continuation {
            let body = serde_json::json!({ "context": context, "continuation": token });
            if let Some(more) = post_watch_next(client, &cookies, &body).await {
                if let Some(items) = more
                    .pointer("/continuationContents/playlistPanelContinuation/contents")
                    .and_then(|v| v.as_array())
                {
                    take(items, &mut picks);
                }
            }
        }
    }

    Ok(picks)
}

/// The album `video_id` is on, from the byline of its own row on its `next` page
/// ("Daft Punk • Random Access Memories • 2013"). A music video has no album run.
fn album_id_in_next(json: &serde_json::Value, video_id: &str) -> Option<String> {
    json.pointer(RADIO_PANEL)?
        .get("contents")?
        .as_array()?
        .iter()
        .filter_map(|item| item.get("playlistPanelVideoRenderer"))
        .find(|row| row.get("videoId").and_then(|v| v.as_str()) == Some(video_id))?
        .pointer("/longBylineText/runs")?
        .as_array()?
        .iter()
        .find_map(|run| {
            let browse = run.pointer("/navigationEndpoint/browseEndpoint")?;
            let page_type = browse
                .pointer("/browseEndpointContextSupportedConfigs/browseEndpointContextMusicConfig/pageType")?
                .as_str()?;
            if page_type != "MUSIC_PAGE_TYPE_ALBUM" {
                return None;
            }
            browse.get("browseId")?.as_str().map(str::to_string)
        })
}

/// The browse id of the album a song is on, to open as a page. None when the song has no
/// album (a music video, a user upload).
#[tauri::command]
pub(crate) async fn get_song_album(
    state: State<'_, SessionState>,
    video_id: String,
) -> Result<Option<String>, String> {
    let clean_id = video_id.trim();
    if clean_id.is_empty() {
        return Ok(None);
    }
    let cookies = state.cookies.lock().unwrap().clone();
    let body = serde_json::json!({ "context": web_remix_context(), "videoId": clean_id });
    let json = post_watch_next(&HTTP_CLIENT, &cookies, &body)
        .await
        .ok_or("Couldn't look up this song's album")?;
    Ok(album_id_in_next(&json, clean_id))
}

/// The songs of a radio (an album's, a playlist's or an artist's mix), in its order.
/// `video_id` is the song the radio opens with, when the page names one.
#[tauri::command]
pub(crate) async fn get_radio(
    state: State<'_, SessionState>,
    playlist_id: String,
    video_id: Option<String>,
) -> Result<Vec<SearchResult>, String> {
    let playlist_id = playlist_id.trim();
    if !playlist_id.starts_with("RD") {
        return Err("Not a radio".to_string());
    }
    let cookies = state.cookies.lock().unwrap().clone();
    let mut body = serde_json::json!({
        "context": web_remix_context(),
        "playlistId": playlist_id,
        "isAudioOnly": true
    });
    if let Some(video_id) = video_id.as_deref().map(str::trim).filter(|id| !id.is_empty()) {
        body["videoId"] = serde_json::Value::String(video_id.to_string());
    }
    let json = post_watch_next(&HTTP_CLIENT, &cookies, &body)
        .await
        .ok_or("Couldn't load the radio")?;
    Ok(json
        .pointer(RADIO_PANEL)
        .and_then(|panel| panel.get("contents"))
        .and_then(|v| v.as_array())
        .map(|items| items.iter().filter_map(parse_radio_item).collect())
        .unwrap_or_default())
}

/// A song by its video id, as a playable result: what a pasted link needs to start playing.
/// None when YouTube Music has no such song.
#[tauri::command]
pub(crate) async fn get_song(state: State<'_, SessionState>, video_id: String) -> Result<Option<SearchResult>, String> {
    let clean_id = video_id.trim();
    if clean_id.is_empty() {
        return Ok(None);
    }
    let cookies = state.cookies.lock().unwrap().clone();
    let body = serde_json::json!({ "context": web_remix_context(), "videoId": clean_id });
    let json = post_watch_next(&HTTP_CLIENT, &cookies, &body)
        .await
        .ok_or("Couldn't look up this song")?;
    Ok(song_in_next(&json, clean_id))
}

/// The row for `video_id` on its own `next` page.
fn song_in_next(json: &serde_json::Value, video_id: &str) -> Option<SearchResult> {
    json.pointer(RADIO_PANEL)?
        .get("contents")?
        .as_array()?
        .iter()
        .filter_map(parse_radio_item)
        .find(|song| song.video_id == video_id)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn browse_run(text: &str, id: &str, page_type: &str) -> serde_json::Value {
        json!({ "text": text, "navigationEndpoint": { "browseEndpoint": {
            "browseId": id,
            "browseEndpointContextSupportedConfigs": {
                "browseEndpointContextMusicConfig": { "pageType": page_type }
            }
        } } })
    }

    fn next_page(rows: Vec<serde_json::Value>) -> serde_json::Value {
        json!({ "contents": { "singleColumnMusicWatchNextResultsRenderer": { "tabbedRenderer": {
            "watchNextTabbedResultsRenderer": { "tabs": [{ "tabRenderer": { "content": {
                "musicQueueRenderer": { "content": { "playlistPanelRenderer": { "contents": rows } } }
            } } }] }
        } } } })
    }

    fn row(video_id: &str, byline: serde_json::Value) -> serde_json::Value {
        json!({ "playlistPanelVideoRenderer": { "videoId": video_id, "longBylineText": { "runs": byline } } })
    }

    #[test]
    fn finds_the_album_in_the_songs_own_row() {
        let page = next_page(vec![
            json!({ "automixPreviewVideoRenderer": {} }),
            row("other", json!([browse_run("Other Album", "MPREb_other", "MUSIC_PAGE_TYPE_ALBUM")])),
            row("song1", json!([
                browse_run("Daft Punk", "UCdaft", "MUSIC_PAGE_TYPE_ARTIST"),
                { "text": " • " },
                browse_run("Random Access Memories", "MPREb_ram", "MUSIC_PAGE_TYPE_ALBUM"),
                { "text": " • " },
                { "text": "2013" },
            ])),
        ]);
        assert_eq!(album_id_in_next(&page, "song1").as_deref(), Some("MPREb_ram"));
    }

    #[test]
    fn finds_the_song_itself_on_its_page() {
        let mut song = row("song1", json!([browse_run("Daft Punk", "UCdaft", "MUSIC_PAGE_TYPE_ARTIST")]));
        song["playlistPanelVideoRenderer"]["title"] = json!({ "runs": [{ "text": "Instant Crush" }] });
        let page = next_page(vec![json!({ "automixPreviewVideoRenderer": {} }), song]);
        let found = song_in_next(&page, "song1").expect("the song's own row");
        assert_eq!(found.title, "Instant Crush");
        assert_eq!(found.artist, "Daft Punk");
        assert_eq!(found.artists[0].browse_id, "UCdaft");
        assert!(song_in_next(&page, "other").is_none());
        assert!(song_in_next(&json!({}), "song1").is_none());
    }

    #[test]
    fn a_music_video_has_no_album() {
        let page = next_page(vec![row("video1", json!([
            browse_run("Daft Punk", "UCdaft", "MUSIC_PAGE_TYPE_ARTIST"),
            { "text": " • " },
            { "text": "143M views" },
        ]))]);
        assert_eq!(album_id_in_next(&page, "video1"), None);
    }

    #[test]
    fn a_missing_row_or_an_unexpected_page_gives_none() {
        let page = next_page(vec![row("other", json!([browse_run("An Album", "MPREb_x", "MUSIC_PAGE_TYPE_ALBUM")]))]);
        assert_eq!(album_id_in_next(&page, "song1"), None);
        assert_eq!(album_id_in_next(&json!({ "contents": {} }), "song1"), None);
    }
}
