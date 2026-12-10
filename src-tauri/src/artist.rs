//! Artist page browsing and parsing.

use crate::models::{ArtistPage, ArtistSection, PlaylistTrack, RadioRef};
use crate::session::SessionState;
use crate::ytmusic::parse::{parse_feed_item, upscale_thumbnail_url};
use crate::ytmusic::{attach_youtube_auth, web_remix_context, with_ytm_headers, HTTP_CLIENT};
use tauri::State;

/// Validates that an artist browse ID starts with "UC", contains only [A-Za-z0-9_-], and is at most 64 chars.
pub(crate) fn validate_artist_browse_id(id: &str) -> Result<(), String> {
    if !id.starts_with("UC") {
        return Err(format!("Invalid artist browse ID '{}': must start with 'UC'", id));
    }
    if id.len() > 64 {
        return Err(format!("Invalid artist browse ID: length {} exceeds 64 characters", id.len()));
    }
    if !id.chars().all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '-') {
        return Err(format!("Invalid artist browse ID '{}': contains invalid characters", id));
    }
    Ok(())
}

#[tauri::command]
pub(crate) async fn get_artist(
    state: State<'_, SessionState>,
    browse_id: String,
) -> Result<ArtistPage, String> {
    let clean_id = browse_id.trim();
    validate_artist_browse_id(clean_id)?;

    let client = &*HTTP_CLIENT;
    let maybe_cookies = state
        .cookies
        .lock()
        .map_err(|e| format!("Failed to acquire cookie lock: {}", e))?
        .clone();

    let body = serde_json::json!({
        "context": web_remix_context(),
        "browseId": clean_id
    });

    let mut request = with_ytm_headers(client.post("https://music.youtube.com/youtubei/v1/browse"));
    request = attach_youtube_auth(request, &maybe_cookies);

    let res = request
        .json(&body)
        .send()
        .await
        .map_err(|e| format!("Failed to fetch artist details: {}", e))?;
    if !res.status().is_success() {
        return Err(format!("Artist page request failed: HTTP {}", res.status()));
    }

    let json: serde_json::Value = res
        .json()
        .await
        .map_err(|e| format!("Failed to parse artist JSON: {}", e))?;

    let mut page = parse_artist_page(clean_id, &json);
    // A channel that isn't an artist (or no longer exists) parses to nothing: say so, so the
    // app shows its error screen rather than a blank page.
    if page.name.is_empty() && page.songs.is_empty() && page.albums.is_empty() && page.singles.is_empty() {
        return Err("This isn't an artist page.".to_string());
    }

    // The artist page lists its top songs with play counts, not lengths. The playlist
    // behind that list has them, so read it; the page still opens if that is slow or fails.
    if page.songs.iter().any(|song| song.duration.is_empty()) {
        if let Some(playlist_id) = page.songs_playlist_id.clone() {
            let lookup = crate::playlist::fetch_playlist_details(&maybe_cookies, &playlist_id);
            if let Ok(Ok(playlist)) = tokio::time::timeout(DURATION_LOOKUP_TIMEOUT, lookup).await {
                fill_durations(&mut page.songs, &playlist.tracks);
            }
        }
    }
    Ok(page)
}

/// How long the artist page waits for its songs' lengths before opening without them.
const DURATION_LOOKUP_TIMEOUT: std::time::Duration = std::time::Duration::from_secs(4);

/// Gives each song without a length the one its twin in `source` has.
fn fill_durations(songs: &mut [PlaylistTrack], source: &[PlaylistTrack]) {
    for song in songs.iter_mut().filter(|song| song.duration.is_empty()) {
        if let Some(found) = source.iter().find(|t| t.video_id == song.video_id && !t.duration.is_empty()) {
            song.duration = found.duration.clone();
        }
    }
}

pub(crate) fn parse_artist_page(browse_id: &str, json: &serde_json::Value) -> ArtistPage {
    // 1. Extract header metadata
    let header = json
        .pointer("/header/musicImmersiveHeaderRenderer")
        .or_else(|| json.pointer("/header/musicVisualHeaderRenderer"))
        .or_else(|| json.pointer("/contents/musicImmersiveHeaderRenderer"))
        .or_else(|| json.pointer("/contents/musicVisualHeaderRenderer"))
        .or_else(|| json.get("musicImmersiveHeaderRenderer"))
        .or_else(|| json.get("musicVisualHeaderRenderer"));

    let name = header
        .and_then(|h| h.pointer("/title/runs/0/text"))
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();

    let description = header
        .and_then(|h| {
            h.pointer("/description/runs")
                .or_else(|| h.pointer("/description/musicDescriptionShelfRenderer/description/runs"))
        })
        .and_then(|v| v.as_array())
        .map(|runs| {
            runs.iter()
                .filter_map(|r| r.get("text").and_then(|t| t.as_str()))
                .collect::<String>()
        })
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());

    let raw_thumb = header
        .and_then(|h| {
            h.pointer("/thumbnail/musicThumbnailRenderer/thumbnail/thumbnails")
                .or_else(|| h.pointer("/thumbnail/croppedSquareThumbnailRenderer/thumbnail/thumbnails"))
                .or_else(|| h.pointer("/thumbnail/thumbnails"))
        })
        .and_then(|v| v.as_array())
        .and_then(|arr| arr.last())
        .and_then(|t| t.get("url"))
        .and_then(|u| u.as_str())
        .unwrap_or("");

    let thumbnail_url = if !raw_thumb.is_empty() {
        upscale_thumbnail_url(raw_thumb)
    } else {
        String::new()
    };

    let raw_subscribers = header
        .and_then(|h| {
            // The long form ("1.2M subscribers") reads better than the bare count ("1.2M").
            h.pointer("/subscriptionButton/subscribeButtonRenderer/longSubscriberCountText/runs/0/text")
                .or_else(|| h.pointer("/subscriptionButton/subscribeButtonRenderer/subscriberCountText/runs/0/text"))
                .or_else(|| h.pointer("/subscriptionButton/subscribeButtonRenderer/subscriberCountText/simpleText"))
        })
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty());

    let subscribers = raw_subscribers.map(|s| {
        if !s.to_lowercase().contains("subscriber") {
            format!("{} subscribers", s)
        } else {
            s.to_string()
        }
    });

    let subscribe_button = header.and_then(|h| h.pointer("/subscriptionButton/subscribeButtonRenderer"));
    let channel_id = subscribe_button
        .and_then(|b| b.get("channelId"))
        .and_then(|v| v.as_str())
        .filter(|id| !id.is_empty())
        .map(str::to_string);
    let subscribed = channel_id
        .as_ref()
        .and_then(|_| subscribe_button.and_then(|b| b.get("subscribed")).and_then(|v| v.as_bool()));

    let radio = header
        .and_then(|h| h.pointer("/startRadioButton/buttonRenderer/navigationEndpoint/watchEndpoint"))
        .and_then(|watch| {
            Some(RadioRef {
                video_id: watch.get("videoId")?.as_str()?.to_string(),
                playlist_id: watch.get("playlistId")?.as_str()?.to_string(),
            })
        });

    // 2. Extract sections (songs shelf, albums carousel, singles carousel)
    let mut songs = Vec::new();
    let mut songs_playlist_id = None;
    let mut albums = Vec::new();
    let mut singles = Vec::new();
    let mut more_shelves: Vec<ArtistSection> = Vec::new();

    let section_list = json
        .pointer("/contents/singleColumnBrowseResultsRenderer/tabs/0/tabRenderer/content/sectionListRenderer/contents")
        .or_else(|| json.pointer("/contents/twoColumnBrowseResultsRenderer/tabs/0/tabRenderer/content/sectionListRenderer/contents"))
        .or_else(|| json.pointer("/contents/sectionListRenderer/contents"))
        .and_then(|v| v.as_array());

    if let Some(sections) = section_list {
        let mut all_sections = Vec::new();
        for section in sections {
            if let Some(inner) = section.pointer("/itemSectionRenderer/contents").and_then(|v| v.as_array()) {
                all_sections.extend(inner.iter());
            } else {
                all_sections.push(section);
            }
        }

        for section in all_sections {
            if let Some(shelf) = section.get("musicShelfRenderer") {
                if songs_playlist_id.is_none() {
                    let shelf_browse_id = shelf
                        .pointer("/title/runs/0/navigationEndpoint/browseEndpoint/browseId")
                        .or_else(|| shelf.pointer("/bottomEndpoint/browseEndpoint/browseId"))
                        .and_then(|v| v.as_str());
                    if let Some(bid) = shelf_browse_id {
                        let clean = bid.strip_prefix("VL").unwrap_or(bid);
                        if !clean.is_empty() {
                            songs_playlist_id = Some(clean.to_string());
                        }
                    }
                }

                if let Some(items) = shelf.get("contents").and_then(|c| c.as_array()) {
                    for item in items {
                        if let Some(track) = crate::playlist::parse_track(item, &thumbnail_url) {
                            songs.push(track);
                        }
                    }
                }
            } else if let Some(carousel) = section.get("musicCarouselShelfRenderer") {
                let header_title = carousel
                    .pointer("/header/musicCarouselShelfBasicHeaderRenderer/title/runs/0/text")
                    .or_else(|| carousel.pointer("/header/musicCarouselShelfBasicHeaderRenderer/title/runs"))
                    .and_then(|v| {
                        if let Some(s) = v.as_str() {
                            Some(s.to_string())
                        } else if let Some(arr) = v.as_array() {
                            let combined: String = arr.iter().filter_map(|r| r.get("text").and_then(|t| t.as_str())).collect();
                            Some(combined)
                        } else {
                            None
                        }
                    })
                    .unwrap_or_default();
                let shelf_title = header_title.trim().to_string();
                let header_title = header_title.to_lowercase();

                let is_albums = header_title.contains("album");
                // "EP" as a whole word: a bare substring check would also catch unrelated shelf titles.
                let is_singles = header_title.contains("single")
                    || header_title.split(|c: char| !c.is_alphanumeric()).any(|w| w == "ep" || w == "eps");

                if is_albums || is_singles {
                    if let Some(carousel_items) = carousel.get("contents").and_then(|v| v.as_array()) {
                        for item in carousel_items {
                            if let Some(mut search_result) = parse_feed_item(item) {
                                if search_result.item_type.is_none() {
                                    search_result.item_type = Some("album".to_string());
                                }
                                if search_result.playlist_id.is_none() {
                                    if let Some(bid) = item
                                        .pointer("/musicTwoRowItemRenderer/navigationEndpoint/browseEndpoint/browseId")
                                        .and_then(|v| v.as_str())
                                    {
                                        search_result.playlist_id = Some(bid.to_string());
                                    }
                                }
                                if is_albums {
                                    albums.push(search_result);
                                } else {
                                    singles.push(search_result);
                                }
                            }
                        }
                    }
                } else if !shelf_title.is_empty() {
                    // Every other shelf (videos, featured on, similar artists…) is kept as it is.
                    let items: Vec<_> = carousel
                        .get("contents")
                        .and_then(|v| v.as_array())
                        .into_iter()
                        .flatten()
                        .filter_map(parse_feed_item)
                        .map(|mut item| {
                            // A similar artist arrives as a page with a channel id: mark it as one.
                            if item.video_id.is_empty() && item.playlist_id.as_deref().is_some_and(|id| id.starts_with("UC")) {
                                item.item_type = Some("artist".to_string());
                            }
                            item
                        })
                        .collect();
                    if !items.is_empty() {
                        more_shelves.push(ArtistSection { title: shelf_title, items });
                    }
                }
            }
        }
    }

    ArtistPage {
        id: browse_id.to_string(),
        name,
        description,
        thumbnail_url,
        subscribers,
        songs,
        songs_playlist_id,
        albums,
        singles,
        subscribed,
        channel_id,
        radio,
        sections: more_shelves,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn reads_subscribe_and_radio_from_the_header() {
        let page = json!({ "header": { "musicImmersiveHeaderRenderer": {
            "title": { "runs": [{ "text": "Daft Punk" }] },
            "subscriptionButton": { "subscribeButtonRenderer": {
                "subscribed": true,
                "channelId": "UC_channel",
                "subscriberCountText": { "runs": [{ "text": "7.23M" }] },
            } },
            "startRadioButton": { "buttonRenderer": { "navigationEndpoint": { "watchEndpoint": {
                "videoId": "gdfEIQ7QdLw",
                "playlistId": "RDEMni3jl65KF37F9JYsJM8DGg",
            } } } },
        } } });
        let artist = parse_artist_page("UCbrowse", &page);
        assert_eq!(artist.subscribed, Some(true));
        assert_eq!(artist.channel_id.as_deref(), Some("UC_channel"));
        assert_eq!(
            artist.radio,
            Some(RadioRef { video_id: "gdfEIQ7QdLw".to_string(), playlist_id: "RDEMni3jl65KF37F9JYsJM8DGg".to_string() })
        );
    }

    #[test]
    fn a_header_without_those_buttons_offers_neither() {
        let page = json!({ "header": { "musicImmersiveHeaderRenderer": { "title": { "runs": [{ "text": "Someone" }] } } } });
        let artist = parse_artist_page("UCbrowse", &page);
        assert_eq!(artist.subscribed, None);
        assert_eq!(artist.channel_id, None);
        assert_eq!(artist.radio, None);
    }

    #[test]
    fn songs_without_a_length_take_it_from_the_songs_playlist() {
        let row = |id: &str, time: Option<&str>| {
            let mut item = json!({ "musicResponsiveListItemRenderer": {
                "playlistItemData": { "videoId": id },
                "flexColumns": [
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": id }] } } },
                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artist" }] } } }
                ]
            }});
            if let Some(time) = time {
                item["musicResponsiveListItemRenderer"]["fixedColumns"] = json!([
                    { "musicResponsiveListItemFixedColumnRenderer": { "text": { "runs": [{ "text": time }] } } }
                ]);
            }
            crate::playlist::parse_track(&item, "").unwrap()
        };
        let mut songs = vec![row("a", None), row("b", Some("3:00")), row("c", None)];
        fill_durations(&mut songs, &[row("b", Some("9:99")), row("a", Some("5:38"))]);
        let times: Vec<&str> = songs.iter().map(|s| s.duration.as_str()).collect();
        assert_eq!(times, ["5:38", "3:00", ""]);
    }

    #[test]
    fn other_shelves_are_kept_in_page_order() {
        let card = |title: &str, endpoint: serde_json::Value| {
            json!({ "musicTwoRowItemRenderer": {
                "title": { "runs": [{ "text": title }] },
                "subtitle": { "runs": [{ "text": "Sub" }] },
                "navigationEndpoint": endpoint,
            } })
        };
        let shelf = |title: &str, items: Vec<serde_json::Value>| {
            json!({ "musicCarouselShelfRenderer": {
                "header": { "musicCarouselShelfBasicHeaderRenderer": { "title": { "runs": [{ "text": title }] } } },
                "contents": items,
            } })
        };
        let artist_page = |id: &str| json!({ "browseEndpoint": { "browseId": id, "browseEndpointContextSupportedConfigs": {
            "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" } } } });
        let page = json!({
            "header": { "musicImmersiveHeaderRenderer": { "title": { "runs": [{ "text": "Daft Punk" }] } } },
            "contents": { "singleColumnBrowseResultsRenderer": { "tabs": [{ "tabRenderer": { "content": { "sectionListRenderer": { "contents": [
                shelf("Albums", vec![card("Discovery", json!({ "browseEndpoint": { "browseId": "MPREb_album" } }))]),
                shelf("Videos", vec![card("Around the World", json!({ "watchEndpoint": { "videoId": "vid1" } }))]),
                shelf("Fans might also like", vec![card("Justice", artist_page("UCjustice"))]),
                shelf("Empty shelf", vec![]),
            ] } } } }] } },
        });
        let artist = parse_artist_page("UCbrowse", &page);
        assert_eq!(artist.albums.len(), 1);
        let titles: Vec<&str> = artist.sections.iter().map(|s| s.title.as_str()).collect();
        assert_eq!(titles, ["Videos", "Fans might also like"]);
        assert_eq!(artist.sections[0].items[0].video_id, "vid1");
        let similar = &artist.sections[1].items[0];
        assert_eq!(similar.item_type.as_deref(), Some("artist"));
        assert_eq!(similar.playlist_id.as_deref(), Some("UCjustice"));
    }

    #[test]
    fn validates_browse_id() {
        assert!(validate_artist_browse_id("VLxyz").is_err());
        assert!(validate_artist_browse_id("UC../evil").is_err());
        assert!(validate_artist_browse_id("UC1234567890abcdef_ABC-XYZ").is_ok());
        assert!(validate_artist_browse_id("").is_err());
        assert!(validate_artist_browse_id("UC").is_ok());
        let too_long = format!("UC{}", "a".repeat(63));
        assert!(validate_artist_browse_id(&too_long).is_err());
    }

    #[test]
    fn parses_artist_page_data() {
        let sample = json!({
            "header": {
                "musicImmersiveHeaderRenderer": {
                    "title": {
                        "runs": [{ "text": "Test Artist" }]
                    },
                    "description": {
                        "runs": [{ "text": "An indie artist biography." }]
                    },
                    "thumbnail": {
                        "musicThumbnailRenderer": {
                            "thumbnail": {
                                "thumbnails": [
                                    { "url": "https://lh3.googleusercontent.com/small" },
                                    { "url": "https://lh3.googleusercontent.com/large=w544-h544-l90-rj" }
                                ]
                            }
                        }
                    },
                    "subscriptionButton": {
                        "subscribeButtonRenderer": {
                            "subscriberCountText": {
                                "runs": [{ "text": "1.2M subscribers" }]
                            }
                        }
                    }
                }
            },
            "contents": {
                "singleColumnBrowseResultsRenderer": {
                    "tabs": [
                        {
                            "tabRenderer": {
                                "content": {
                                    "sectionListRenderer": {
                                        "contents": [
                                            {
                                                "musicShelfRenderer": {
                                                    "title": {
                                                        "runs": [
                                                            {
                                                                "text": "Top songs",
                                                                "navigationEndpoint": {
                                                                    "browseEndpoint": {
                                                                        "browseId": "VLPL_songs_123"
                                                                    }
                                                                }
                                                            }
                                                        ]
                                                    },
                                                    "contents": [
                                                        {
                                                            "musicResponsiveListItemRenderer": {
                                                                "playlistItemData": {
                                                                    "videoId": "song_vid_1"
                                                                },
                                                                "flexColumns": [
                                                                    {
                                                                        "musicResponsiveListItemFlexColumnRenderer": {
                                                                            "text": {
                                                                                "runs": [{ "text": "Song Title" }]
                                                                            }
                                                                        }
                                                                    },
                                                                    {
                                                                        "musicResponsiveListItemFlexColumnRenderer": {
                                                                            "text": {
                                                                                "runs": [
                                                                                    {
                                                                                        "text": "Test Artist",
                                                                                        "navigationEndpoint": {
                                                                                            "browseEndpoint": {
                                                                                                "browseId": "UCxxxx",
                                                                                                "browseEndpointContextSupportedConfigs": {
                                                                                                    "browseEndpointContextMusicConfig": {
                                                                                                        "pageType": "MUSIC_PAGE_TYPE_ARTIST"
                                                                                                    }
                                                                                                }
                                                                                            }
                                                                                        }
                                                                                    }
                                                                                ]
                                                                            }
                                                                        }
                                                                    }
                                                                ],
                                                                "fixedColumns": [
                                                                    {
                                                                        "musicResponsiveListItemFixedColumnRenderer": {
                                                                            "text": {
                                                                                "runs": [{ "text": "3:45" }]
                                                                            }
                                                                        }
                                                                    }
                                                                ],
                                                                "thumbnail": {
                                                                    "musicThumbnailRenderer": {
                                                                        "thumbnail": {
                                                                            "thumbnails": [
                                                                                { "url": "https://lh3.googleusercontent.com/track=w120-h120-l90-rj" }
                                                                            ]
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    ]
                                                }
                                            },
                                            {
                                                "musicCarouselShelfRenderer": {
                                                    "header": {
                                                        "musicCarouselShelfBasicHeaderRenderer": {
                                                            "title": {
                                                                "runs": [{ "text": "Albums" }]
                                                            }
                                                        }
                                                    },
                                                    "contents": [
                                                        {
                                                            "musicTwoRowItemRenderer": {
                                                                "title": {
                                                                    "runs": [{ "text": "Debut Album" }]
                                                                },
                                                                "subtitle": {
                                                                    "runs": [{ "text": "2023 • Album" }]
                                                                },
                                                                "navigationEndpoint": {
                                                                    "browseEndpoint": {
                                                                        "browseId": "MPREb_debut_album",
                                                                        "browseEndpointContextSupportedConfigs": {
                                                                            "browseEndpointContextMusicConfig": {
                                                                                "pageType": "MUSIC_PAGE_TYPE_ALBUM"
                                                                            }
                                                                        }
                                                                    }
                                                                },
                                                                "thumbnailRenderer": {
                                                                    "musicThumbnailRenderer": {
                                                                        "thumbnail": {
                                                                            "thumbnails": [
                                                                                { "url": "https://lh3.googleusercontent.com/album=w544-h544-l90-rj" }
                                                                            ]
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    ]
                                                }
                                            }
                                        ]
                                    }
                                }
                            }
                        }
                    ]
                }
            }
        });

        let page = parse_artist_page("UCxxxx", &sample);

        // Asserting name, subscribers, one album
        assert_eq!(page.name, "Test Artist");
        assert_eq!(page.subscribers.as_deref(), Some("1.2M subscribers"));
        assert_eq!(page.albums.len(), 1);
        assert_eq!(page.albums[0].title, "Debut Album");
        assert_eq!(page.albums[0].playlist_id.as_deref(), Some("MPREb_debut_album"));

        // Additional assertions on songs and metadata
        assert_eq!(page.songs.len(), 1);
        assert_eq!(page.songs[0].title, "Song Title");
        assert_eq!(page.songs[0].video_id, "song_vid_1");
        assert_eq!(page.songs_playlist_id.as_deref(), Some("PL_songs_123"));
        assert_eq!(page.description.as_deref(), Some("An indie artist biography."));
    }

    #[test]
    fn appends_subscribers_when_numeric_only() {
        let sample = json!({
            "header": {
                "musicVisualHeaderRenderer": {
                    "title": { "runs": [{ "text": "Band" }] },
                    "subscriptionButton": {
                        "subscribeButtonRenderer": {
                            "subscriberCountText": {
                                "runs": [{ "text": "450" }]
                            }
                        }
                    }
                }
            }
        });
        let page = parse_artist_page("UC123", &sample);
        assert_eq!(page.subscribers.as_deref(), Some("450 subscribers"));
    }
}
