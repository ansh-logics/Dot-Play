//! Data shapes shared by several commands and sent to the frontend as JSON.

use serde::{Deserialize, Serialize};

#[derive(Debug, Serialize, Deserialize, Clone, PartialEq)]
pub struct ArtistRef {
    pub name: String,
    #[serde(rename = "browseId")]
    pub browse_id: String,
}

#[derive(Debug, Serialize, Deserialize, Clone)]
pub struct SearchResult {
    #[serde(rename = "videoId")]
    pub video_id: String,
    pub title: String,
    pub artist: String,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub artists: Vec<ArtistRef>,
    #[serde(rename = "thumbnailUrl")]
    pub thumbnail_url: String,
    #[serde(rename = "playlistId", skip_serializing_if = "Option::is_none")]
    pub playlist_id: Option<String>,
    #[serde(rename = "itemType", skip_serializing_if = "Option::is_none")]
    pub item_type: Option<String>,
    /// "user" for songs the listener queued themselves (Add to Queue / Play Next), which
    /// survive playing a different song directly. Set by the frontend; kept when saving the queue.
    #[serde(rename = "queueSource", default, skip_serializing_if = "Option::is_none")]
    pub queue_source: Option<String>,
}

#[derive(Debug, Serialize, Deserialize, Clone)]
pub struct PlaylistTrack {
    #[serde(rename = "videoId")]
    pub video_id: String,
    pub title: String,
    pub artist: String,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub artists: Vec<ArtistRef>,
    pub duration: String,
    #[serde(rename = "thumbnailUrl")]
    pub thumbnail_url: String,
    /// This row's own id within its playlist (a song can be in a playlist twice). Moving a
    /// song needs it; rows outside a playlist page have none.
    #[serde(default, rename = "setVideoId", skip_serializing_if = "Option::is_none")]
    pub set_video_id: Option<String>,
}

#[derive(Debug, Serialize, Deserialize, Clone)]
pub struct PlaylistDetails {
    pub id: String,
    pub title: String,
    pub description: String,
    pub author: String,
    /// "Album", "Single", "EP", "Playlist"… when the header says.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub kind: Option<String>,
    /// The album's artist or the playlist's owner.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub artist: Option<String>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub artists: Vec<ArtistRef>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub year: Option<String>,
    #[serde(rename = "thumbnailUrl")]
    pub thumbnail_url: String,
    #[serde(rename = "trackCount")]
    pub track_count: String,
    pub tracks: Vec<PlaylistTrack>,
    /// Set when the playlist has more songs than the first page (about 100).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub continuation: Option<String>,
    /// Whether it is saved in the signed-in user's library. None when the page offers no
    /// Save button (the user's own playlist) or nothing to save it by.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub saved: Option<bool>,
    /// The id Save to library acts on. An album's is its "OLAK…" playlist id, not its page id.
    #[serde(default, rename = "saveId", skip_serializing_if = "Option::is_none")]
    pub save_id: Option<String>,
    /// The radio built from this album or playlist ("RDAMPL…").
    #[serde(default, rename = "radioId", skip_serializing_if = "Option::is_none")]
    pub radio_id: Option<String>,
}

/// One more page of a playlist's songs.
#[derive(Debug, Serialize, Deserialize)]
pub struct PlaylistPage {
    pub tracks: Vec<PlaylistTrack>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub continuation: Option<String>,
}

#[derive(Debug, Serialize, Deserialize)]
pub struct HomeSection {
    pub title: String,
    pub items: Vec<SearchResult>,
}

#[derive(Debug, Serialize, Deserialize)]
pub struct HomeFeedResponse {
    pub sections: Vec<HomeSection>,
    #[serde(rename = "continuationToken", skip_serializing_if = "Option::is_none")]
    pub continuation_token: Option<String>,
}

#[derive(Debug, Serialize, Deserialize, Clone)]
pub struct ArtistPage {
    pub id: String,
    pub name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub description: Option<String>,
    #[serde(rename = "thumbnailUrl")]
    pub thumbnail_url: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub subscribers: Option<String>,
    pub songs: Vec<PlaylistTrack>,
    #[serde(rename = "songsPlaylistId", skip_serializing_if = "Option::is_none")]
    pub songs_playlist_id: Option<String>,
    pub albums: Vec<SearchResult>,
    pub singles: Vec<SearchResult>,
    /// Whether the signed-in user is subscribed. None when the page has no Subscribe button.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub subscribed: Option<bool>,
    /// The channel Subscribe acts on. It is not always the page's own id.
    #[serde(default, rename = "channelId", skip_serializing_if = "Option::is_none")]
    pub channel_id: Option<String>,
    /// The artist's radio, when the page has one.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub radio: Option<RadioRef>,
    /// The page's other shelves, in its order: videos, live performances, featured on,
    /// the artist's playlists, similar artists.
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub sections: Vec<ArtistSection>,
}

/// One more shelf of an artist page, under the title YouTube Music gives it.
#[derive(Debug, Serialize, Deserialize, Clone)]
pub struct ArtistSection {
    pub title: String,
    pub items: Vec<SearchResult>,
}

/// A radio to start: the song it opens with and the mix playlist behind it.
#[derive(Debug, Serialize, Deserialize, Clone, PartialEq)]
pub struct RadioRef {
    #[serde(rename = "videoId")]
    pub video_id: String,
    #[serde(rename = "playlistId")]
    pub playlist_id: String,
}

