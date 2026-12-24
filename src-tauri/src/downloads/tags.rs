//! Embeds basic audio metadata tags (`title`, `artist`, `album`) into
//! downloaded `.flac`, `.m4a`, `.mp3`, and `.ogg`/`.opus` files.

use crate::downloads::types::TrackRef;
use lofty::config::WriteOptions;
use lofty::file::TaggedFileExt;
use lofty::tag::{Accessor, Tag, TagExt};
use std::path::Path;

/// Writes `track` metadata into the audio file at `path`.
///
/// Runs on a blocking thread because `lofty` performs synchronous file I/O.
pub async fn write_audio_tags(path: &Path, track: &TrackRef) -> Result<(), String> {
    let path = path.to_path_buf();
    let track = track.clone();
    tokio::task::spawn_blocking(move || write_audio_tags_sync(&path, &track))
        .await
        .map_err(|e| format!("Tagging task failed: {e}"))?
}

fn write_audio_tags_sync(path: &Path, track: &TrackRef) -> Result<(), String> {
    let tagged = lofty::probe::Probe::open(path)
        .map_err(|e| format!("Failed to open audio file for tagging: {e}"))?
        .read()
        .map_err(|e| format!("Failed to read audio tags: {e}"))?;

    let tag_type = tagged.primary_tag_type();
    let mut tag = tagged
        .primary_tag()
        .cloned()
        .unwrap_or_else(|| Tag::new(tag_type));

    let title = track.title.trim();
    if !title.is_empty() {
        tag.set_title(title.to_string());
    }
    let artist = track.artist.trim();
    if !artist.is_empty() {
        tag.set_artist(artist.to_string());
    }
    if let Some(album) = track.album.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
        tag.set_album(album.to_string());
    }

    tag.save_to_path(path, WriteOptions::default())
        .map_err(|e| format!("Failed to write audio tags: {e}"))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;

    #[test]
    fn write_audio_tags_writes_metadata_to_audio_file() {
        // Minimal valid 44-byte PCM WAV (44.1kHz, 16-bit, stereo, 0 samples)
        let mut wav = Vec::with_capacity(44);
        wav.extend_from_slice(b"RIFF");
        wav.extend_from_slice(&40u32.to_le_bytes());
        wav.extend_from_slice(b"WAVE");
        wav.extend_from_slice(b"fmt ");
        wav.extend_from_slice(&16u32.to_le_bytes());
        wav.extend_from_slice(&1u16.to_le_bytes()); // PCM
        wav.extend_from_slice(&2u16.to_le_bytes()); // channels
        wav.extend_from_slice(&44100u32.to_le_bytes());
        wav.extend_from_slice(&(44100u32 * 4).to_le_bytes());
        wav.extend_from_slice(&4u16.to_le_bytes());
        wav.extend_from_slice(&16u16.to_le_bytes());
        wav.extend_from_slice(b"data");
        wav.extend_from_slice(&4u32.to_le_bytes());
        wav.extend_from_slice(&[0u8; 4]);
        let path = std::env::temp_dir().join(format!("dot_music_tag_{}.wav", std::process::id()));
        fs::write(&path, &wav).unwrap();

        let track = TrackRef {
            id: "vid1".into(),
            title: "The Flow (Outro)".into(),
            artist: "Shubh".into(),
            album: Some("Still Rollin".into()),
            duration_ms: None,
            isrc: None,
            direct_url: None,
        };
        write_audio_tags_sync(&path, &track).unwrap();

        let read_back = lofty::probe::Probe::open(&path).unwrap().read().unwrap();
        let tag = read_back.primary_tag().or_else(|| read_back.first_tag()).unwrap();
        assert_eq!(tag.title().as_deref(), Some("The Flow (Outro)"));
        assert_eq!(tag.artist().as_deref(), Some("Shubh"));
        assert_eq!(tag.album().as_deref(), Some("Still Rollin"));
        let _ = fs::remove_file(&path);
    }
}
