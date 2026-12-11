//! Mood mixes: one playable list built from YouTube Music's mood playlists (or, for
//! "For you", from song radios), ordered by how many lists agree on a song and by the
//! listener's taste.

use crate::lyrics::matching::clean_query_artist;
use crate::models::{HomeSection, PlaylistTrack, SearchResult};
use crate::playlist::fetch_playlist_details;
use crate::recommendations::{fetch_radio, song_key};
use crate::session::SessionState;
use crate::ytmusic::parse::parse_shelves;
use crate::ytmusic::{attach_youtube_auth, web_remix_context, with_ytm_headers, HTTP_CLIENT};
use futures_util::future::join_all;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use tauri::State;

/// Songs in a mix.
const MIX_SIZE: usize = 50;
/// At most this many songs by one main artist in a mix.
const MAX_PER_ARTIST: usize = 3;
/// How many of a mood's playlists are read to build its mix.
const PLAYLISTS_PER_MIX: usize = 6;
/// How many of the mood's playlists are sent back for the "more playlists" shelf.
const MAX_SOURCES: usize = 24;
/// Reciprocal rank fusion constant (Cormack, Clarke and Büttcher 2009).
const RRF_K: f64 = 60.0;
/// The most a taste match adds: as much as one more list putting the song first.
const TASTE_MAX: f64 = 1.0 / 61.0;
/// A liked song counts as half a full taste match on top of its artist's weight.
const LIKED_BONUS: f64 = 0.5;
/// Songs the listener heard recently keep this share of their score.
const AVOID_FACTOR: f64 = 0.5;
/// Daily shuffle: each score moves by up to this share, up or down.
const JITTER: f64 = 0.05;

/// (id the frontend sends, YouTube Music's name, the mood page's params as of 2026-12-08).
const MOODS: [(&str, &str, &str); 7] = [
    ("workout", "Workout", "ggMPOg1uX09LWkhnTjRGRUJh"),
    ("chill", "Chill", "ggMPOg1uX1JOQWZFeDByc2Jm"),
    ("focus", "Focus", "ggMPOg1uX0NvNGNhWThMYWRh"),
    ("party", "Party", "ggMPOg1uX0pmQ0s2V0JRclZs"),
    ("romance", "Romance", "ggMPOg1uX0FzQ2FhZWtUY211"),
    ("sad", "Sad", "ggMPOg1uX0JLQ0gySWZKZVY1"),
    ("sleep", "Sleep", "ggMPOg1uX1MxaFQ3Z0JMZkN4"),
];

const SHELVES: &str =
    "/contents/singleColumnBrowseResultsRenderer/tabs/0/tabRenderer/content/sectionListRenderer/contents";

/// How much the listener plays one artist, 0..1.
#[derive(Debug, Deserialize, Default)]
pub struct ArtistWeight {
    name: String,
    weight: f64,
}

/// What the frontend knows about the listener's taste, from the listening history.
#[derive(Debug, Deserialize, Default)]
pub struct TasteProfile {
    #[serde(default)]
    artists: Vec<ArtistWeight>,
    #[serde(default, rename = "likedIds")]
    liked_ids: Vec<String>,
    /// Songs to push down: heard in the last day (moods) or heard at all ("For you").
    #[serde(default, rename = "avoidIds")]
    avoid_ids: Vec<String>,
}

#[derive(Debug, Serialize)]
pub struct MoodMix {
    tracks: Vec<PlaylistTrack>,
    /// The mood's own playlists on YouTube Music, for a shelf under the mix.
    sources: Vec<SearchResult>,
}

/// A stable hash of `text`, different for each `seed`.
fn hash64(seed: u64, text: &str) -> u64 {
    let mut h = 0xcbf2_9ce4_8422_2325_u64 ^ seed;
    for b in text.bytes() {
        h ^= u64::from(b);
        h = h.wrapping_mul(0x0000_0100_0000_01b3);
    }
    h ^= h >> 30;
    h = h.wrapping_mul(0xbf58_476d_1ce4_e5b9);
    h ^= h >> 27;
    h = h.wrapping_mul(0x94d0_49bb_1331_11eb);
    h ^ (h >> 31)
}

/// A number in 0..1 that is always the same for the same seed and text.
fn unit(seed: u64, text: &str) -> f64 {
    (hash64(seed, text) >> 11) as f64 / (1u64 << 53) as f64
}

/// One key per main artist: "Artist - Topic" and "Artist & Guest" are the same artist.
fn artist_key(artist: &str) -> String {
    let (_, primary) = clean_query_artist(artist);
    primary.chars().filter(|c| c.is_alphanumeric()).flat_map(char::to_lowercase).collect()
}

struct Entry {
    track: PlaylistTrack,
    key: String,
    artist: String,
    score: f64,
}

/// Turns several ranked lists into one mix of at most `limit` songs.
///
/// 1. Agreement: each list a song is in adds 1 / (60 + its position there), so a song many
///    lists rank high beats a song one list ranks first. Other uploads of a song count as it.
/// 2. Taste: a song by an artist the listener plays, or a liked song, gains up to TASTE_MAX.
/// 3. Freshness: songs in `avoid_ids` keep half their score; every score then moves by up
///    to 5% using `seed`, so a new seed (a new day) gives a different order.
/// 4. At most MAX_PER_ARTIST songs per main artist, best first, with an artist's songs
///    kept apart (two other songs between them when possible, otherwise one).
pub(crate) fn score_mix(lists: &[Vec<PlaylistTrack>], taste: &TasteProfile, seed: u64, limit: usize) -> Vec<PlaylistTrack> {
    let mut index: HashMap<String, usize> = HashMap::new();
    let mut entries: Vec<Entry> = Vec::new();
    for list in lists {
        let mut seen: HashSet<String> = HashSet::new();
        let mut position = 0.0;
        for track in list {
            if track.video_id.is_empty() {
                continue;
            }
            let key = song_key(&track.title, &track.artist);
            if !seen.insert(key.clone()) {
                continue;
            }
            position += 1.0;
            let gain = 1.0 / (RRF_K + position);
            match index.get(&key) {
                Some(&i) => entries[i].score += gain,
                None => {
                    index.insert(key.clone(), entries.len());
                    entries.push(Entry { track: track.clone(), artist: artist_key(&track.artist), key, score: gain });
                }
            }
        }
    }

    // Two spellings of one artist ("X" and "X - Topic") keep the larger weight.
    let mut weights: HashMap<String, f64> = HashMap::new();
    for artist in &taste.artists {
        let key = artist_key(&artist.name);
        if key.is_empty() || !artist.weight.is_finite() {
            continue;
        }
        let weight = weights.entry(key).or_insert(0.0);
        *weight = weight.max(artist.weight.clamp(0.0, 1.0));
    }
    let liked: HashSet<&str> = taste.liked_ids.iter().map(String::as_str).collect();
    let avoid: HashSet<&str> = taste.avoid_ids.iter().map(String::as_str).collect();
    for entry in &mut entries {
        let mut match_strength = weights.get(&entry.artist).copied().unwrap_or(0.0);
        if liked.contains(entry.track.video_id.as_str()) {
            match_strength += LIKED_BONUS;
        }
        entry.score += match_strength.min(1.0) * TASTE_MAX;
        if avoid.contains(entry.track.video_id.as_str()) {
            entry.score *= AVOID_FACTOR;
        }
        entry.score *= 1.0 + JITTER * (2.0 * unit(seed, &entry.key) - 1.0);
    }
    entries.sort_by(|a, b| b.score.total_cmp(&a.score).then_with(|| a.key.cmp(&b.key)));

    let mut per_artist: HashMap<String, usize> = HashMap::new();
    let mut picked: Vec<Entry> = Vec::new();
    for entry in entries {
        if picked.len() == limit {
            break;
        }
        let count = per_artist.entry(entry.artist.clone()).or_insert(0);
        if *count >= MAX_PER_ARTIST {
            continue;
        }
        *count += 1;
        picked.push(entry);
    }

    let mut ordered: Vec<Entry> = Vec::with_capacity(picked.len());
    while !picked.is_empty() {
        let last = ordered.last().map(|e| e.artist.clone());
        let before = ordered.len().checked_sub(2).map(|i| ordered[i].artist.clone());
        let next = picked
            .iter()
            .position(|e| Some(&e.artist) != last.as_ref() && Some(&e.artist) != before.as_ref())
            .or_else(|| picked.iter().position(|e| Some(&e.artist) != last.as_ref()))
            .unwrap_or(0);
        ordered.push(picked.remove(next));
    }
    ordered.into_iter().map(|e| e.track).collect()
}

/// Which playlists a mix is built from: up to four from the mood's first shelf (YouTube
/// Music leads with the ones for the listener's region), then the first of each later
/// shelf, then whatever is left, until there are `count`.
pub(crate) fn pick_playlists(sections: &[HomeSection], count: usize) -> Vec<String> {
    let shelves: Vec<Vec<&str>> = sections
        .iter()
        .map(|s| s.items.iter().filter_map(|i| i.playlist_id.as_deref()).filter(|id| !id.starts_with("UC")).collect::<Vec<&str>>())
        .filter(|ids| !ids.is_empty())
        .collect();
    let mut out: Vec<String> = Vec::new();
    let mut push = |id: &str| {
        if out.len() < count && !out.iter().any(|have| have == id) {
            out.push(id.to_string());
        }
    };
    if let Some(first) = shelves.first() {
        first.iter().take(4).for_each(|id| push(*id));
    }
    for shelf in shelves.iter().skip(1) {
        if let Some(id) = shelf.first() {
            push(*id);
        }
    }
    for shelf in &shelves {
        shelf.iter().for_each(|id| push(*id));
    }
    out
}

async fn browse(cookies: &Option<String>, body: &serde_json::Value) -> Result<serde_json::Value, String> {
    let request = with_ytm_headers(HTTP_CLIENT.post("https://music.youtube.com/youtubei/v1/browse"));
    let response = attach_youtube_auth(request, cookies)
        .json(body)
        .send()
        .await
        .map_err(|e| format!("request failed: {}", e))?;
    let status = response.status();
    if !status.is_success() {
        return Err(format!("HTTP {}", status));
    }
    response.json().await.map_err(|e| format!("unreadable answer: {}", e))
}

/// Mood pages and their playlists are public, so a request that fails signed in (an
/// expired session, an account YouTube Music answers differently) is tried once more
/// signed out. The mix is personal through the taste profile, not through the account.
async fn browse_public(cookies: &Option<String>, body: &serde_json::Value, what: &str) -> Result<serde_json::Value, String> {
    match browse(cookies, body).await {
        Ok(json) => Ok(json),
        Err(error) if cookies.is_some() => {
            eprintln!("[DOT Music] {} failed signed in ({}); trying signed out", what, error);
            browse(&None, body).await
        }
        Err(error) => Err(error),
    }
}

/// The shelves of playlists on one mood's page.
async fn mood_sections(cookies: &Option<String>, params: &str) -> Result<Vec<HomeSection>, String> {
    let body = serde_json::json!({
        "context": web_remix_context(),
        "browseId": "FEmusic_moods_and_genres_category",
        "params": params
    });
    let shelves_of = |json: &serde_json::Value| {
        json.pointer(SHELVES).and_then(|v| v.as_array()).map(|shelves| parse_shelves(shelves)).unwrap_or_default()
    };
    let mut sections = shelves_of(&browse_public(cookies, &body, "mood page").await?);
    if sections.is_empty() && cookies.is_some() {
        eprintln!("[DOT Music] mood page had no playlists signed in; trying signed out");
        sections = shelves_of(&browse(&None, &body).await?);
    }
    if sections.is_empty() {
        return Err("the mood page had no playlists".to_string());
    }
    Ok(sections)
}

/// A playlist's first page of songs, signed in first and signed out if that gives nothing.
async fn playlist_tracks(cookies: &Option<String>, playlist_id: &str) -> Result<Vec<PlaylistTrack>, String> {
    let first = fetch_playlist_details(cookies, playlist_id).await.map(|p| p.tracks);
    if first.as_ref().is_ok_and(|tracks| !tracks.is_empty()) {
        return first;
    }
    if cookies.is_none() {
        return first.and_then(|_| Err("no songs".to_string()));
    }
    let second = fetch_playlist_details(&None, playlist_id).await.map(|p| p.tracks)?;
    if second.is_empty() {
        Err("no songs".to_string())
    } else {
        Ok(second)
    }
}

/// Finds a mood's page params by its name in the moods list's JSON.
pub(crate) fn params_for_title(moods_json: &serde_json::Value, title: &str) -> Option<String> {
    for section in moods_json.pointer(SHELVES)?.as_array()? {
        let Some(items) = section.pointer("/gridRenderer/items").and_then(|v| v.as_array()) else {
            continue;
        };
        for item in items {
            let Some(button) = item.get("musicNavigationButtonRenderer") else {
                continue;
            };
            let name = button.pointer("/buttonText/runs/0/text").and_then(|v| v.as_str()).unwrap_or("");
            if name.eq_ignore_ascii_case(title) {
                return button
                    .pointer("/clickCommand/browseEndpoint/params")
                    .and_then(|v| v.as_str())
                    .map(str::to_string);
            }
        }
    }
    None
}

/// A mood's mix. `day` is the listener's local date ("2026-12-09"): the mix is the same
/// all day and reshuffled the next.
#[tauri::command]
pub(crate) async fn get_mood_mix(
    state: State<'_, SessionState>,
    mood: String,
    day: String,
    taste: Option<TasteProfile>,
) -> Result<MoodMix, String> {
    let Some(&(id, title, params)) = MOODS.iter().find(|m| m.0 == mood) else {
        return Err(format!("Unknown mood '{}'", mood));
    };
    let cookies = state.cookies.lock().unwrap().clone();

    let sections = match mood_sections(&cookies, params).await {
        Ok(sections) => sections,
        Err(first) => {
            // The saved params may have stopped working: look the mood up by name in the live list.
            eprintln!("[DOT Music] {} mood page: {}; looking it up in the moods list", title, first);
            let list = serde_json::json!({ "context": web_remix_context(), "browseId": "FEmusic_moods_and_genres" });
            let live = browse_public(&cookies, &list, "moods list")
                .await
                .ok()
                .and_then(|json| params_for_title(&json, title))
                .filter(|live| live != params);
            let retried = match live {
                Some(live) => mood_sections(&cookies, &live).await,
                None => Err(first),
            };
            match retried {
                Ok(sections) => sections,
                Err(error) => {
                    eprintln!("[DOT Music] {} mix failed: {}", title, error);
                    return Err(format!("Could not load this mood from YouTube Music ({}).", error));
                }
            }
        }
    };

    let ids = pick_playlists(&sections, PLAYLISTS_PER_MIX);
    if ids.is_empty() {
        eprintln!("[DOT Music] {} mix failed: {} shelves but no playlists in them", title, sections.len());
        return Err("Could not load this mood from YouTube Music (no playlists).".to_string());
    }
    let fetched = join_all(ids.iter().map(|playlist_id| playlist_tracks(&cookies, playlist_id))).await;
    let mut lists: Vec<Vec<PlaylistTrack>> = Vec::new();
    let mut last_error = String::new();
    for (playlist_id, result) in ids.iter().zip(fetched) {
        match result {
            Ok(tracks) => lists.push(tracks),
            Err(error) => {
                eprintln!("[DOT Music] {} mix: playlist {} skipped: {}", title, playlist_id, error);
                last_error = error;
            }
        }
    }
    if lists.is_empty() {
        eprintln!("[DOT Music] {} mix failed: none of its {} playlists loaded", title, ids.len());
        return Err(format!("Could not load this mood's playlists ({}).", last_error));
    }

    let seed = hash64(0, &format!("{}|{}", id, day));
    let tracks = score_mix(&lists, &taste.unwrap_or_default(), seed, MIX_SIZE);

    let mut seen: HashSet<String> = HashSet::new();
    let sources: Vec<SearchResult> = sections
        .into_iter()
        .flat_map(|s| s.items)
        .filter(|item| item.playlist_id.as_ref().is_some_and(|pid| !pid.starts_with("UC") && seen.insert(pid.clone())))
        .take(MAX_SOURCES)
        .collect();

    Ok(MoodMix { tracks, sources })
}

fn is_video_id(id: &str) -> bool {
    !id.is_empty() && id.len() <= 20 && id.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
}

/// "For you": the radios of the listener's most played songs, mixed the same way.
#[tauri::command]
pub(crate) async fn get_for_you_mix(
    state: State<'_, SessionState>,
    seeds: Vec<String>,
    day: String,
    taste: Option<TasteProfile>,
) -> Result<MoodMix, String> {
    let seeds: Vec<&str> = seeds.iter().map(|s| s.trim()).filter(|s| is_video_id(s)).take(5).collect();
    if seeds.is_empty() {
        return Err("Play a few songs first.".to_string());
    }
    let cookies = state.cookies.lock().unwrap().clone();
    let radios = join_all(seeds.iter().map(|video_id| fetch_radio(&cookies, video_id))).await;
    // A radio starts with its own seed, and seeds turn up in each other's radios. They are
    // the listener's most played songs, so they are left out (other uploads of them too).
    let seed_keys: HashSet<String> = radios
        .iter()
        .flatten()
        .filter(|t| seeds.contains(&t.video_id.as_str()))
        .map(|t| song_key(&t.title, &t.artist))
        .collect();
    let lists: Vec<Vec<PlaylistTrack>> = radios
        .into_iter()
        .map(|radio| {
            radio
                .into_iter()
                .filter(|t| !seeds.contains(&t.video_id.as_str()) && !seed_keys.contains(&song_key(&t.title, &t.artist)))
                .map(|t| PlaylistTrack {
                    video_id: t.video_id,
                    title: t.title,
                    artist: t.artist,
                    artists: t.artists,
                    duration: String::new(),
                    thumbnail_url: t.thumbnail_url,
                    set_video_id: None,
                })
                .collect::<Vec<PlaylistTrack>>()
        })
        .filter(|list| !list.is_empty())
        .collect();
    if lists.is_empty() {
        eprintln!("[DOT Music] For you mix failed: no radio loaded for {} seeds", seeds.len());
        return Err("Could not load recommendations from YouTube Music.".to_string());
    }
    let seed = hash64(0, &format!("for-you|{}", day));
    let tracks = score_mix(&lists, &taste.unwrap_or_default(), seed, MIX_SIZE);
    Ok(MoodMix { tracks, sources: Vec::new() })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn track(id: &str, artist: &str) -> PlaylistTrack {
        PlaylistTrack {
            video_id: id.to_string(),
            title: format!("Song {}", id),
            artist: artist.to_string(),
            artists: Vec::new(),
            duration: "3:00".to_string(),
            thumbnail_url: String::new(),
            set_video_id: None,
        }
    }

    fn ids(tracks: &[PlaylistTrack]) -> Vec<&str> {
        tracks.iter().map(|t| t.video_id.as_str()).collect()
    }

    fn taste(artists: &[(&str, f64)], liked: &[&str], avoid: &[&str]) -> TasteProfile {
        TasteProfile {
            artists: artists.iter().map(|(name, weight)| ArtistWeight { name: name.to_string(), weight: *weight }).collect(),
            liked_ids: liked.iter().map(|s| s.to_string()).collect(),
            avoid_ids: avoid.iter().map(|s| s.to_string()).collect(),
        }
    }

    /// `n` songs, each by its own artist, with ids "<prefix>1", "<prefix>2"…
    fn filler(prefix: &str, n: usize) -> Vec<PlaylistTrack> {
        (1..=n).map(|i| track(&format!("{}{}", prefix, i), &format!("Artist {}{}", prefix, i))).collect()
    }

    #[test]
    fn agreement_beats_one_top_spot() {
        let mut a = filler("a", 4);
        a.push(track("shared", "Shared Artist"));
        let mut b = filler("b", 4);
        b.push(track("shared", "Shared Artist"));
        let mix = score_mix(&[a, b], &TasteProfile::default(), 7, 50);
        assert_eq!(mix[0].video_id, "shared");
        assert_eq!(mix.len(), 9);
    }

    #[test]
    fn taste_moves_a_played_artist_up() {
        let list = vec![track("x1", "First"), track("x2", "Second"), track("x3", "Loved")];
        let plain = score_mix(&[list.clone()], &TasteProfile::default(), 7, 50);
        assert_ne!(plain[0].video_id, "x3");
        let mix = score_mix(&[list], &taste(&[("Loved - Topic", 1.0)], &[], &[]), 7, 50);
        assert_eq!(mix[0].video_id, "x3");
    }

    #[test]
    fn liked_song_moves_up_and_avoided_song_moves_down() {
        let list = vec![track("x1", "First"), track("x2", "Second"), track("x3", "Third")];
        let liked = score_mix(&[list.clone()], &taste(&[], &["x3"], &[]), 7, 50);
        assert_eq!(liked[0].video_id, "x3");
        let avoided = score_mix(&[list], &taste(&[], &[], &["x1"]), 7, 50);
        assert_eq!(avoided[2].video_id, "x1");
    }

    #[test]
    fn two_spellings_of_an_artist_keep_the_larger_weight() {
        let list = vec![track("x1", "First"), track("x2", "Second"), track("x3", "Loved")];
        let mix = score_mix(&[list], &taste(&[("Loved", 1.0), ("Loved - Topic", 0.01)], &[], &[]), 7, 50);
        assert_eq!(mix[0].video_id, "x3");
    }

    #[test]
    fn at_most_three_songs_per_artist() {
        let mut list: Vec<PlaylistTrack> = (1..=10).map(|i| track(&format!("s{}", i), "Same Artist")).collect();
        list.extend(filler("o", 5));
        let mix = score_mix(&[list], &TasteProfile::default(), 7, 50);
        assert_eq!(mix.iter().filter(|t| t.artist == "Same Artist").count(), 3);
        assert_eq!(mix.len(), 8);
    }

    #[test]
    fn an_artists_songs_are_kept_apart() {
        let mut list = Vec::new();
        for artist in ["A", "B", "C"] {
            for i in 1..=3 {
                list.push(track(&format!("{}{}", artist, i), artist));
            }
        }
        list.extend(filler("z", 3));
        let mix = score_mix(&[list], &TasteProfile::default(), 7, 50);
        assert_eq!(mix.len(), 12);
        for pair in mix.windows(2) {
            assert_ne!(pair[0].artist, pair[1].artist);
        }
    }

    #[test]
    fn same_seed_gives_the_same_mix() {
        let lists = vec![filler("a", 30), filler("b", 30)];
        let one = score_mix(&lists, &TasteProfile::default(), 42, 50);
        let two = score_mix(&lists, &TasteProfile::default(), 42, 50);
        assert_eq!(ids(&one), ids(&two));
        assert_eq!(one.len(), 50);
    }

    #[test]
    fn another_upload_of_a_song_counts_as_the_same_song() {
        let mut a = track("v1", "Artist - Topic");
        a.title = "Tum Hi Ho (Official Video)".to_string();
        let mut b = track("v2", "Artist");
        b.title = "Tum Hi Ho".to_string();
        let mix = score_mix(&[vec![a], vec![b]], &TasteProfile::default(), 7, 50);
        assert_eq!(ids(&mix), vec!["v1"]);
    }

    #[test]
    fn empty_input_gives_an_empty_mix() {
        assert!(score_mix(&[], &TasteProfile::default(), 7, 50).is_empty());
        let no_ids = vec![track("", "Artist")];
        assert!(score_mix(&[no_ids], &TasteProfile::default(), 7, 50).is_empty());
    }

    fn shelf(title: &str, playlist_ids: &[&str]) -> HomeSection {
        HomeSection {
            title: title.to_string(),
            items: playlist_ids
                .iter()
                .map(|id| SearchResult {
                    video_id: String::new(),
                    title: id.to_string(),
                    artist: String::new(),
                    artists: Vec::new(),
                    thumbnail_url: String::new(),
                    playlist_id: Some(id.to_string()),
                    item_type: Some("playlist".to_string()),
                    queue_source: None,
                })
                .collect(),
        }
    }

    #[test]
    fn picks_four_from_the_first_shelf_then_one_from_each_later_shelf() {
        let sections = vec![
            shelf("Essentials", &["VLa1", "VLa2", "VLa3", "VLa4", "VLa5"]),
            shelf("In the gym", &["VLb1", "VLb2"]),
            shelf("Cardio", &["VLc1", "VLa1"]),
            shelf("Running", &["VLd1"]),
        ];
        assert_eq!(pick_playlists(&sections, 6), vec!["VLa1", "VLa2", "VLa3", "VLa4", "VLb1", "VLc1"]);
    }

    #[test]
    fn fills_up_from_what_is_left_and_skips_artist_channels() {
        let sections = vec![shelf("Only", &["VLa1", "UCartist", "VLa2", "VLa3", "VLa4", "VLa5", "VLa6", "VLa7"])];
        assert_eq!(pick_playlists(&sections, 6), vec!["VLa1", "VLa2", "VLa3", "VLa4", "VLa5", "VLa6"]);
        assert!(pick_playlists(&[], 6).is_empty());
    }

    #[test]
    fn finds_a_mood_by_name_in_the_moods_list() {
        let json = serde_json::json!({
            "contents": { "singleColumnBrowseResultsRenderer": { "tabs": [ { "tabRenderer": { "content": { "sectionListRenderer": { "contents": [
                { "gridRenderer": { "items": [
                    { "musicNavigationButtonRenderer": {
                        "buttonText": { "runs": [ { "text": "Chill" } ] },
                        "clickCommand": { "browseEndpoint": { "browseId": "FEmusic_moods_and_genres_category", "params": "chillParams" } }
                    } },
                    { "musicNavigationButtonRenderer": {
                        "buttonText": { "runs": [ { "text": "Workout" } ] },
                        "clickCommand": { "browseEndpoint": { "browseId": "FEmusic_moods_and_genres_category", "params": "workoutParams" } }
                    } }
                ] } }
            ] } } } } ] } }
        });
        assert_eq!(params_for_title(&json, "workout"), Some("workoutParams".to_string()));
        assert_eq!(params_for_title(&json, "Sleep"), None);
    }
}
