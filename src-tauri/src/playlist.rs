//! Playlist / album detail pages.

use crate::models::{ArtistRef, PlaylistDetails, PlaylistPage, PlaylistTrack};
use crate::session::SessionState;
use crate::ytmusic::parse::{clean_ytmusic_title_and_artist, parse_artist_refs_from_runs, parse_ytmusic_artist_from_runs, upscale_thumbnail_url};
use crate::ytmusic::{attach_youtube_auth, web_remix_context, with_ytm_headers, HTTP_CLIENT};
use tauri::State;

#[tauri::command]
pub(crate) async fn get_playlist_details(
    state: State<'_, SessionState>,
    playlist_id: String,
) -> Result<PlaylistDetails, String> {
    let maybe_cookies = state.cookies.lock().unwrap().clone();
    fetch_playlist_details(&maybe_cookies, &playlist_id).await
}

/// Fetches a playlist or album page. Shared by the command above and the mood mixes.
pub(crate) async fn fetch_playlist_details(
    maybe_cookies: &Option<String>,
    playlist_id: &str,
) -> Result<PlaylistDetails, String> {
    let clean_id = playlist_id.trim();
    if clean_id.is_empty() {
        return Err("Playlist ID cannot be empty".to_string());
    }

    let client = &*HTTP_CLIENT;

    let browse_id = if clean_id.starts_with("VL") || clean_id.starts_with("MPRE") {
        clean_id.to_string()
    } else {
        format!("VL{}", clean_id)
    };

    let body = serde_json::json!({
        "context": web_remix_context(),
        "browseId": browse_id
    });

    let mut request = with_ytm_headers(client.post("https://music.youtube.com/youtubei/v1/browse"));

    request = attach_youtube_auth(request, maybe_cookies);

    let res = request
        .json(&body)
        .send()
        .await
        .map_err(|e| format!("Failed to fetch playlist details: {}", e))?;

    let json: serde_json::Value = res
        .json()
        .await
        .map_err(|e| format!("Failed to parse playlist JSON: {}", e))?;

    // 1. Extract Header Metadata
    let header_opt = json.pointer("/header/musicDetailHeaderRenderer")
        .or_else(|| json.pointer("/header/musicResponsiveHeaderRenderer"))
        .or_else(|| json.pointer("/contents/twoColumnBrowseResultsRenderer/tabs/0/tabRenderer/content/sectionListRenderer/contents/0/musicResponsiveHeaderRenderer"));

    let title = header_opt
        .and_then(|h| h.pointer("/title/runs/0/text"))
        .and_then(|v| v.as_str())
        .unwrap_or("Playlist");

    let mut author_parts = Vec::new();
    if let Some(runs) = header_opt.and_then(|h| h.pointer("/subtitle/runs")).and_then(|v| v.as_array()) {
        for run in runs {
            if let Some(txt) = run.get("text").and_then(|v| v.as_str()) {
                author_parts.push(txt);
            }
        }
    }
    let author = if !author_parts.is_empty() {
        author_parts.join("")
    } else {
        "YouTube Music".to_string()
    };

    let mut track_count_parts = Vec::new();
    if let Some(runs) = header_opt.and_then(|h| h.pointer("/secondSubtitle/runs")).and_then(|v| v.as_array()) {
        for run in runs {
            if let Some(txt) = run.get("text").and_then(|v| v.as_str()) {
                track_count_parts.push(txt);
            }
        }
    }
    let track_count = if !track_count_parts.is_empty() {
        track_count_parts.join("")
    } else {
        "".to_string()
    };

    let description = header_opt
        .and_then(|h| {
            h.pointer("/description/runs")
                .or_else(|| h.pointer("/description/musicDescriptionShelfRenderer/description/runs"))
        })
        .and_then(|v| v.as_array())
        .map(|runs| runs.iter().filter_map(|r| r.get("text").and_then(|t| t.as_str())).collect::<String>())
        .unwrap_or_default();

    let HeaderFacts { kind, artist, artists, year } = header_facts(header_opt);
    let HeaderActions { saved, save_id, radio_id } = header_actions(header_opt, clean_id);

    let thumb = header_opt
        .and_then(|h| {
            h.pointer("/thumbnail/croppedSquareThumbnailRenderer/thumbnail/thumbnails")
                .or_else(|| h.pointer("/thumbnail/musicThumbnailRenderer/thumbnail/thumbnails"))
        })
        .and_then(|v| v.as_array())
        .and_then(|arr| arr.last().or_else(|| arr.first()))
        .and_then(|t| t.get("url"))
        .and_then(|u| u.as_str())
        .unwrap_or("");

    // 2. Extract Tracks
    let mut tracks = Vec::new();

    let section_list_contents = json.pointer("/contents/twoColumnBrowseResultsRenderer/secondaryContents/sectionListRenderer/contents")
        .or_else(|| json.pointer("/contents/twoColumnBrowseResultsRenderer/tabs/0/tabRenderer/content/sectionListRenderer/contents"))
        .or_else(|| json.pointer("/contents/singleColumnBrowseResultsRenderer/tabs/0/tabRenderer/content/sectionListRenderer/contents"))
        .and_then(|v| v.as_array());

    let mut shelf_opt: Option<&serde_json::Value> = None;
    if let Some(sections) = section_list_contents {
        for section in sections {
            if let Some(shelf) = section.get("musicPlaylistShelfRenderer").or_else(|| section.get("musicShelfRenderer")) {
                if shelf.get("contents").and_then(|c| c.as_array()).is_some_and(|items| !items.is_empty()) {
                    shelf_opt = Some(shelf);
                    break;
                }
            }
        }
    }

    let mut continuation = None;
    if let Some(shelf) = shelf_opt {
        let items = shelf.get("contents").and_then(|c| c.as_array()).map(Vec::as_slice).unwrap_or_default();
        tracks.extend(
            items
                .iter()
                .filter_map(|item| parse_track_with_fallback(item, thumb, artist.as_deref(), &artists)),
        );
        continuation = continuation_token(items, shelf);
    }

    Ok(PlaylistDetails {
        id: clean_id.to_string(),
        title: title.to_string(),
        description,
        author,
        kind,
        artist,
        artists,
        year,
        thumbnail_url: upscale_thumbnail_url(thumb),
        track_count,
        tracks,
        continuation,
        saved,
        save_id,
        radio_id,
    })
}

/// What the header's buttons say can be done with the page.
#[derive(Debug, Default, PartialEq)]
struct HeaderActions {
    saved: Option<bool>,
    save_id: Option<String>,
    radio_id: Option<String>,
}

/// Every value stored under `key` anywhere inside `value`, in document order.
fn find_all<'a>(value: &'a serde_json::Value, key: &str, out: &mut Vec<&'a serde_json::Value>) {
    match value {
        serde_json::Value::Object(map) => {
            for (k, v) in map {
                if k == key {
                    out.push(v);
                }
                find_all(v, key, out);
            }
        }
        serde_json::Value::Array(items) => items.iter().for_each(|v| find_all(v, key, out)),
        _ => {}
    }
}

/// Reads Save to library and Start radio from a playlist or album header. The Save button
/// is a bookmark toggle; a playlist the user owns has none, so it can't be "saved".
fn header_actions(header: Option<&serde_json::Value>, page_id: &str) -> HeaderActions {
    let Some(header) = header else {
        return HeaderActions::default();
    };

    let mut playlist_ids: Vec<&str> = Vec::new();
    let mut endpoints = Vec::new();
    find_all(header, "watchPlaylistEndpoint", &mut endpoints);
    for endpoint in endpoints {
        if let Some(id) = endpoint.get("playlistId").and_then(|v| v.as_str()) {
            playlist_ids.push(id);
        }
    }
    let radio_id = playlist_ids.iter().find(|id| id.starts_with("RDAMPL")).map(|id| id.to_string());

    let bookmark = header
        .get("buttons")
        .and_then(|v| v.as_array())
        .into_iter()
        .flatten()
        .filter_map(|button| button.get("toggleButtonRenderer"))
        .find(|toggle| {
            matches!(
                toggle.pointer("/defaultIcon/iconType").and_then(|v| v.as_str()),
                Some("BOOKMARK_BORDER" | "LIBRARY_ADD")
            )
        });
    let Some(bookmark) = bookmark else {
        return HeaderActions { saved: None, save_id: None, radio_id };
    };

    // Signed in, the button itself names what it saves. Signed out it only asks to sign in,
    // so fall back to the album's playlist id, or the playlist's own.
    let mut like_endpoints = Vec::new();
    find_all(bookmark, "likeEndpoint", &mut like_endpoints);
    let save_id = like_endpoints
        .iter()
        .find_map(|endpoint| endpoint.pointer("/target/playlistId").and_then(|v| v.as_str()))
        .map(str::to_string)
        .or_else(|| {
            if page_id.starts_with("MPRE") {
                playlist_ids.iter().find(|id| id.starts_with("OLAK")).map(|id| id.to_string())
            } else {
                Some(page_id.strip_prefix("VL").unwrap_or(page_id).to_string())
            }
        });
    let saved = save_id
        .as_ref()
        .map(|_| bookmark.get("isToggled").and_then(|v| v.as_bool()).unwrap_or(false));
    HeaderActions { saved, save_id, radio_id }
}

/// The next page of a playlist, from the token the previous page returned.
#[tauri::command]
pub(crate) async fn get_playlist_continuation(
    state: State<'_, SessionState>,
    continuation: String,
) -> Result<PlaylistPage, String> {
    let token = continuation.trim();
    if token.is_empty() {
        return Err("Continuation token cannot be empty".to_string());
    }
    let maybe_cookies = state.cookies.lock().unwrap().clone();
    // YouTube Music has used two continuation styles; the query parameters serve the older
    // shelf style and the body field the newer item style, so one request covers both.
    let mut url = reqwest::Url::parse("https://music.youtube.com/youtubei/v1/browse").map_err(|e| e.to_string())?;
    url.query_pairs_mut()
        .append_pair("ctoken", token)
        .append_pair("continuation", token)
        .append_pair("type", "next");
    let body = serde_json::json!({ "context": web_remix_context(), "continuation": token });
    let request = attach_youtube_auth(with_ytm_headers(HTTP_CLIENT.post(url)), &maybe_cookies);
    let json: serde_json::Value = request
        .json(&body)
        .send()
        .await
        .map_err(|e| format!("Failed to fetch more songs: {}", e))?
        .json()
        .await
        .map_err(|e| format!("Failed to parse more songs: {}", e))?;
    Ok(parse_continuation_page(&json))
}

fn parse_continuation_page(json: &serde_json::Value) -> PlaylistPage {
    if let Some(shelf) = json
        .pointer("/continuationContents/musicPlaylistShelfContinuation")
        .or_else(|| json.pointer("/continuationContents/musicShelfContinuation"))
    {
        let items = shelf.get("contents").and_then(|c| c.as_array()).map(Vec::as_slice).unwrap_or_default();
        return PlaylistPage {
            tracks: items.iter().filter_map(|item| parse_track(item, "")).collect(),
            continuation: continuation_token(items, shelf),
        };
    }
    let items = json
        .pointer("/onResponseReceivedActions/0/appendContinuationItemsAction/continuationItems")
        .and_then(|v| v.as_array())
        .map(Vec::as_slice)
        .unwrap_or_default();
    PlaylistPage {
        tracks: items.iter().filter_map(|item| parse_track(item, "")).collect(),
        continuation: continuation_token(items, &serde_json::Value::Null),
    }
}

/// The token for the next page: a trailing `continuationItemRenderer` (newer responses) or
/// the shelf's `nextContinuationData` (older ones).
fn continuation_token(items: &[serde_json::Value], shelf: &serde_json::Value) -> Option<String> {
    items
        .last()
        .and_then(|item| item.pointer("/continuationItemRenderer/continuationEndpoint/continuationCommand/token"))
        .or_else(|| shelf.pointer("/continuations/0/nextContinuationData/continuation"))
        .and_then(|v| v.as_str())
        .filter(|t| !t.is_empty())
        .map(str::to_string)
}

pub(crate) fn parse_track(item: &serde_json::Value, fallback_thumb: &str) -> Option<PlaylistTrack> {
    parse_track_with_fallback(item, fallback_thumb, None, &[])
}

pub(crate) fn parse_track_with_fallback(
    item: &serde_json::Value,
    fallback_thumb: &str,
    fallback_artist: Option<&str>,
    fallback_artists: &[ArtistRef],
) -> Option<PlaylistTrack> {
    let r = item.get("musicResponsiveListItemRenderer")?;
    let video_id = r
        .pointer("/playlistItemData/videoId")
        .or_else(|| r.pointer("/overlay/musicItemThumbnailOverlayRenderer/content/musicPlayButtonRenderer/playNavigationEndpoint/watchEndpoint/videoId"))
        .or_else(|| r.pointer("/flexColumns/0/musicResponsiveListItemFlexColumnRenderer/text/runs/0/navigationEndpoint/watchEndpoint/videoId"))
        .and_then(|v| v.as_str())?;
    let track_title = r
        .pointer("/flexColumns/0/musicResponsiveListItemFlexColumnRenderer/text/runs/0/text")
        .and_then(|v| v.as_str())?;
    let artist_runs = r
        .pointer("/flexColumns/1/musicResponsiveListItemFlexColumnRenderer/text/runs")
        .and_then(|v| v.as_array());
    let parsed_artist = artist_runs
        .map(|runs| parse_ytmusic_artist_from_runs(runs))
        .map(|a| a.trim().to_string())
        .filter(|a| !a.is_empty());
    let raw_artist = parsed_artist.unwrap_or_else(|| {
        fallback_artist
            .map(str::trim)
            .filter(|a| !a.is_empty())
            .unwrap_or("Artist")
            .to_string()
    });
    let duration = r
        .pointer("/fixedColumns/0/musicResponsiveListItemFixedColumnRenderer/text/runs/0/text")
        .and_then(|v| v.as_str())
        .unwrap_or("");
    let track_thumb = r
        .pointer("/thumbnail/musicThumbnailRenderer/thumbnail/thumbnails")
        .and_then(|v| v.as_array())
        .and_then(|arr| arr.last().or_else(|| arr.first()))
        .and_then(|t| t.get("url"))
        .and_then(|u| u.as_str())
        .unwrap_or(fallback_thumb);
    let (title, artist) = clean_ytmusic_title_and_artist(track_title, &raw_artist);
    let parsed_artists = artist_runs
        .map(|runs| parse_artist_refs_from_runs(runs))
        .unwrap_or_default();
    let artists = if parsed_artists.is_empty() && !fallback_artists.is_empty() {
        fallback_artists.to_vec()
    } else {
        parsed_artists
    };
    Some(PlaylistTrack {
        video_id: video_id.to_string(),
        title,
        artist,
        artists,
        duration: duration.to_string(),
        thumbnail_url: upscale_thumbnail_url(track_thumb),
        set_video_id: r
            .pointer("/playlistItemData/playlistSetVideoId")
            .and_then(|v| v.as_str())
            .filter(|id| !id.is_empty())
            .map(str::to_string),
    })
}

/// The header's subtitle split into its parts. YouTube Music sends one line such as
/// "Album • Artist • 2023" (older header) or "Album • 2023" plus the artist on its own
/// strapline (newer header).
struct HeaderFacts {
    /// "Album", "Single", "EP", "Playlist"…
    kind: Option<String>,
    artist: Option<String>,
    artists: Vec<ArtistRef>,
    year: Option<String>,
}

const HEADER_KINDS: &[&str] = &["Album", "Single", "EP", "Playlist", "Podcast", "Audiobook"];

fn runs_text(runs: Option<&serde_json::Value>) -> Option<String> {
    let text: String = runs?
        .as_array()?
        .iter()
        .filter_map(|r| r.get("text").and_then(|t| t.as_str()))
        .collect();
    let text = text.trim().to_string();
    (!text.is_empty()).then_some(text)
}

fn header_facts(header: Option<&serde_json::Value>) -> HeaderFacts {
    let Some(header) = header else {
        return HeaderFacts { kind: None, artist: None, artists: Vec::new(), year: None };
    };
    let subtitle_runs = header.pointer("/subtitle/runs").and_then(|v| v.as_array());
    let subtitle = runs_text(header.pointer("/subtitle/runs")).unwrap_or_default();
    let mut kind = None;
    let mut year = None;
    let mut rest = Vec::new();
    for part in subtitle.split('•').map(str::trim).filter(|p| !p.is_empty()) {
        if kind.is_none() && HEADER_KINDS.contains(&part) {
            kind = Some(part.to_string());
        } else if year.is_none() && part.len() == 4 && part.chars().all(|c| c.is_ascii_digit()) {
            year = Some(part.to_string());
        } else {
            rest.push(part);
        }
    }
    let strapline_runs = header.pointer("/straplineTextOne/runs").and_then(|v| v.as_array());
    let (artist, mut artists) = if let Some(runs) = strapline_runs.filter(|r| !r.is_empty()) {
        (runs_text(header.pointer("/straplineTextOne/runs")), parse_artist_refs_from_runs(runs))
    } else {
        let a = (!rest.is_empty()).then(|| rest.join(" • "));
        let refs = subtitle_runs.map(|r| parse_artist_refs_from_runs(r)).unwrap_or_default();
        (a, refs)
    };
    if artists.is_empty() {
        if let Some(runs) = subtitle_runs {
            artists = parse_artist_refs_from_runs(runs);
        }
    }
    HeaderFacts { kind, artist, artists, year }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn row(id: &str) -> serde_json::Value {
        json!({ "musicResponsiveListItemRenderer": {
            "playlistItemData": { "videoId": id },
            "flexColumns": [
                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": format!("Song {id}") }] } } },
                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artist" }] } } }
            ]
        }})
    }

    fn watch_playlist(id: &str) -> serde_json::Value {
        json!({ "menuNavigationItemRenderer": { "navigationEndpoint": { "watchPlaylistEndpoint": { "playlistId": id } } } })
    }

    fn bookmark(toggled: bool, extra: serde_json::Value) -> serde_json::Value {
        let mut button = json!({ "isToggled": toggled, "defaultIcon": { "iconType": "BOOKMARK_BORDER" } });
        if let (Some(target), Some(more)) = (button.as_object_mut(), extra.as_object()) {
            target.extend(more.clone());
        }
        json!({ "toggleButtonRenderer": button })
    }

    #[test]
    fn an_album_is_saved_by_its_playlist_id_and_has_a_radio() {
        let header = json!({ "buttons": [
            bookmark(false, json!({})),
            { "musicPlayButtonRenderer": { "playNavigationEndpoint": { "watchPlaylistEndpoint": { "playlistId": "OLAK5uy_album" } } } },
            { "menuRenderer": { "items": [watch_playlist("OLAK5uy_album"), watch_playlist("RDAMPLOLAK5uy_album")] } },
        ] });
        assert_eq!(
            header_actions(Some(&header), "MPREb_album"),
            HeaderActions {
                saved: Some(false),
                save_id: Some("OLAK5uy_album".to_string()),
                radio_id: Some("RDAMPLOLAK5uy_album".to_string()),
            }
        );
    }

    #[test]
    fn a_playlist_is_saved_by_its_own_id() {
        let header = json!({ "buttons": [
            bookmark(true, json!({})),
            { "menuRenderer": { "items": [watch_playlist("RDCLAK5uy_list"), watch_playlist("RDAMPLRDCLAK5uy_list")] } },
        ] });
        let actions = header_actions(Some(&header), "VLRDCLAK5uy_list");
        assert_eq!(actions.saved, Some(true));
        assert_eq!(actions.save_id.as_deref(), Some("RDCLAK5uy_list"));
        assert_eq!(actions.radio_id.as_deref(), Some("RDAMPLRDCLAK5uy_list"));
    }

    #[test]
    fn a_signed_in_save_button_names_what_it_saves() {
        let header = json!({ "buttons": [bookmark(false, json!({
            "defaultServiceEndpoint": { "likeEndpoint": { "status": "LIKE", "target": { "playlistId": "OLAK5uy_named" } } },
        }))] });
        assert_eq!(header_actions(Some(&header), "MPREb_album").save_id.as_deref(), Some("OLAK5uy_named"));
    }

    #[test]
    fn a_page_without_a_save_button_cannot_be_saved() {
        // The user's own playlist: an edit button, no bookmark.
        let own = json!({ "buttons": [
            { "toggleButtonRenderer": { "isToggled": false, "defaultIcon": { "iconType": "EDIT" } } },
            { "menuRenderer": { "items": [watch_playlist("RDAMPLPLmine")] } },
        ] });
        let actions = header_actions(Some(&own), "VLPLmine");
        assert_eq!(actions.saved, None);
        assert_eq!(actions.save_id, None);
        assert_eq!(actions.radio_id.as_deref(), Some("RDAMPLPLmine"));
        assert_eq!(header_actions(None, "VLPLmine"), HeaderActions::default());
    }

    #[test]
    fn a_playlist_row_carries_its_own_id() {
        let mut item = row("a");
        assert_eq!(parse_track(&item, "").unwrap().set_video_id, None);
        item["musicResponsiveListItemRenderer"]["playlistItemData"]["playlistSetVideoId"] = json!("56B44F6D10557CC6");
        assert_eq!(parse_track(&item, "").unwrap().set_video_id.as_deref(), Some("56B44F6D10557CC6"));
    }

    #[test]
    fn newer_continuations_are_followed() {
        let page = json!({ "onResponseReceivedActions": [{ "appendContinuationItemsAction": { "continuationItems": [
            row("a"), row("b"),
            { "continuationItemRenderer": { "continuationEndpoint": { "continuationCommand": { "token": "NEXT" } } } }
        ] } }] });
        let parsed = parse_continuation_page(&page);
        assert_eq!(parsed.tracks.len(), 2);
        assert_eq!(parsed.continuation.as_deref(), Some("NEXT"));
    }

    #[test]
    fn older_continuations_are_followed_and_the_last_page_ends() {
        let page = json!({ "continuationContents": { "musicPlaylistShelfContinuation": {
            "contents": [row("c")],
            "continuations": [{ "nextContinuationData": { "continuation": "OLD" } }]
        } } });
        let parsed = parse_continuation_page(&page);
        assert_eq!(parsed.tracks[0].video_id, "c");
        assert_eq!(parsed.continuation.as_deref(), Some("OLD"));

        let last = json!({ "continuationContents": { "musicPlaylistShelfContinuation": { "contents": [row("d")] } } });
        assert_eq!(parse_continuation_page(&last).continuation, None);
    }

    #[test]
    fn album_tracks_inherit_album_artist_when_artist_column_is_omitted() {
        let item = json!({
            "musicResponsiveListItemRenderer": {
                "playlistItemData": { "videoId": "vid1" },
                "flexColumns": [
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "The Flow (Outro)" }] } } }
                ]
            }
        });
        let fallback_refs = vec![ArtistRef { name: "Shubh".into(), browse_id: "UC1".into() }];
        let track = parse_track_with_fallback(&item, "", Some("Shubh"), &fallback_refs).unwrap();
        assert_eq!(track.title, "The Flow (Outro)");
        assert_eq!(track.artist, "Shubh");
        assert_eq!(track.artists, fallback_refs);
    }
}
