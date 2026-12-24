//! A downloaded song's cover and lyrics, saved next to its audio file:
//! `<name>.jpg|png|webp` (the cover), `<name>.lrc` (lyrics any player can read) and
//! `<name>.lyrics.json` (the app's own lyrics, with word timing). Only files inside the
//! downloads folder are ever written, read or removed.

use crate::storage::download_roots;
use serde::Serialize;
use std::path::{Path, PathBuf};
use std::sync::LazyLock;
use std::time::Duration;
use tauri::AppHandle;

/// Biggest cover we keep; real covers are well under this.
const MAX_COVER_BYTES: usize = 12 * 1024 * 1024;
/// Biggest lyrics text we write.
const MAX_LYRICS_BYTES: usize = 2 * 1024 * 1024;
const COVER_EXTENSIONS: [&str; 3] = ["jpg", "png", "webp"];

static COVER_CLIENT: LazyLock<Result<reqwest::Client, String>> = LazyLock::new(|| {
    reqwest::Client::builder()
        .timeout(Duration::from_secs(20))
        .redirect(reqwest::redirect::Policy::limited(4))
        .build()
        .map_err(|e| e.to_string())
});

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SavedExtras {
    /// Where the cover was saved; None when there was none to save or it couldn't be fetched.
    pub cover_path: Option<String>,
    /// Whether lyrics were written.
    pub lyrics_saved: bool,
}

/// `audio_path` as a real file inside one of the download folders, or an error.
fn audio_in_roots(roots: &[PathBuf], audio_path: &str) -> Result<PathBuf, String> {
    let mut last = Err("Couldn't find the downloads folder".to_string());
    for root in roots {
        last = audio_inside(root, audio_path);
        if last.is_ok() {
            return last;
        }
    }
    last
}

/// `audio_path` as a real file inside `folder`, or an error (nothing outside it is touched).
fn audio_inside(folder: &Path, audio_path: &str) -> Result<PathBuf, String> {
    let folder = folder
        .canonicalize()
        .map_err(|_| "The downloads folder doesn't exist yet".to_string())?;
    let audio = Path::new(audio_path)
        .canonicalize()
        .map_err(|_| "That downloaded file doesn't exist".to_string())?;
    if !audio.starts_with(&folder) || !audio.is_file() {
        return Err("Only files in the downloads folder can have saved covers and lyrics".into());
    }
    Ok(audio)
}

/// The same name as the audio file, with `suffix` in place of its extension.
fn sibling(audio: &Path, suffix: &str) -> PathBuf {
    let stem = audio.file_stem().map(|s| s.to_string_lossy().into_owned()).unwrap_or_default();
    audio.with_file_name(format!("{stem}{suffix}"))
}

/// The cover file's extension for an image type; None for anything that isn't a cover image.
fn cover_extension(content_type: &str) -> Option<&'static str> {
    let kind = content_type.split(';').next().unwrap_or("").trim().to_ascii_lowercase();
    match kind.as_str() {
        "image/jpeg" | "image/jpg" => Some("jpg"),
        "image/png" => Some("png"),
        "image/webp" => Some("webp"),
        _ => None,
    }
}

/// Removes every saved cover next to `audio` (a new one may have another extension).
fn remove_covers(audio: &Path) {
    for ext in COVER_EXTENSIONS {
        let _ = std::fs::remove_file(sibling(audio, &format!(".{ext}")));
    }
}

/// Writes `bytes` through a temporary file, so a crash never leaves half a file.
fn write_atomic(path: &Path, bytes: &[u8]) -> Result<(), String> {
    let tmp = path.with_extension("part-extra");
    std::fs::write(&tmp, bytes).map_err(|e| e.to_string())?;
    std::fs::rename(&tmp, path).map_err(|e| {
        let _ = std::fs::remove_file(&tmp);
        e.to_string()
    })
}

async fn fetch_cover(url: &str) -> Result<(Vec<u8>, &'static str), String> {
    if !url.starts_with("https://") {
        return Err("Covers are only fetched over https".into());
    }
    let client = COVER_CLIENT.as_ref().map_err(Clone::clone)?;
    let mut response = client.get(url).send().await.map_err(|e| e.to_string())?;
    if !response.status().is_success() {
        return Err(format!("Cover request failed ({})", response.status()));
    }
    let content_type = response
        .headers()
        .get(reqwest::header::CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .unwrap_or("");
    let ext = cover_extension(content_type).ok_or("The cover isn't a JPEG, PNG or WebP image")?;
    if response.content_length().is_some_and(|len| len as usize > MAX_COVER_BYTES) {
        return Err("The cover is too large".into());
    }
    let mut bytes = Vec::new();
    while let Some(chunk) = response.chunk().await.map_err(|e| e.to_string())? {
        if bytes.len() + chunk.len() > MAX_COVER_BYTES {
            return Err("The cover is too large".into());
        }
        bytes.extend_from_slice(&chunk);
    }
    Ok((bytes, ext))
}

/// Saves a downloaded song's cover (fetched from `cover_url`) and lyrics next to its file.
/// Each part is optional and saved on its own: a cover that fails still lets lyrics save.
#[tauri::command]
pub(crate) async fn offline_extras_save(
    app: AppHandle,
    audio_path: String,
    cover_url: Option<String>,
    lyrics_json: Option<String>,
    lrc: Option<String>,
) -> Result<SavedExtras, String> {
    let audio = audio_in_roots(&download_roots(&app), &audio_path)?;
    let mut saved = SavedExtras::default();

    if let Some(url) = cover_url.filter(|u| !u.trim().is_empty()) {
        if let Ok((bytes, ext)) = fetch_cover(url.trim()).await {
            remove_covers(&audio);
            let path = sibling(&audio, &format!(".{ext}"));
            if write_atomic(&path, &bytes).is_ok() {
                saved.cover_path = Some(path.to_string_lossy().into_owned());
            }
        }
    }

    if let Some(json) = lyrics_json.filter(|j| !j.is_empty() && j.len() <= MAX_LYRICS_BYTES) {
        if serde_json::from_str::<serde_json::Value>(&json).is_ok()
            && write_atomic(&sibling(&audio, ".lyrics.json"), json.as_bytes()).is_ok()
        {
            saved.lyrics_saved = true;
        }
    }
    if let Some(text) = lrc.filter(|t| !t.trim().is_empty() && t.len() <= MAX_LYRICS_BYTES) {
        let _ = write_atomic(&sibling(&audio, ".lrc"), text.as_bytes());
    }
    Ok(saved)
}

/// The app's saved lyrics for a downloaded song (the `.lyrics.json` text), if there are any.
#[tauri::command]
pub(crate) fn offline_extras_read_lyrics(app: AppHandle, audio_path: String) -> Option<String> {
    let audio = audio_in_roots(&download_roots(&app), &audio_path).ok()?;
    let path = sibling(&audio, ".lyrics.json");
    let meta = std::fs::metadata(&path).ok()?;
    if meta.len() as usize > MAX_LYRICS_BYTES {
        return None;
    }
    std::fs::read_to_string(path).ok()
}

/// The saved cover next to a downloaded song, if there is one.
#[tauri::command]
pub(crate) fn offline_extras_cover(app: AppHandle, audio_path: String) -> Option<String> {
    let audio = audio_in_roots(&download_roots(&app), &audio_path).ok()?;
    COVER_EXTENSIONS
        .iter()
        .map(|ext| sibling(&audio, &format!(".{ext}")))
        .find(|p| p.is_file())
        .map(|p| p.to_string_lossy().into_owned())
}

/// Removes a song's saved cover and lyrics. Works after the audio itself was deleted, so the
/// path is checked by its folder rather than by the file.
#[tauri::command]
pub(crate) fn offline_extras_remove(app: AppHandle, audio_path: String) -> Result<(), String> {
    let roots: Vec<PathBuf> = download_roots(&app).iter().filter_map(|r| r.canonicalize().ok()).collect();
    let audio = Path::new(&audio_path);
    let parent = audio
        .parent()
        .and_then(|p| p.canonicalize().ok())
        .ok_or("That file's folder doesn't exist")?;
    if !roots.iter().any(|root| parent.starts_with(root)) || audio.file_name().is_none() {
        return Err("Only files in the downloads folder can be removed".into());
    }
    let audio = parent.join(audio.file_name().unwrap_or_default());
    remove_covers(&audio);
    let _ = std::fs::remove_file(sibling(&audio, ".lrc"));
    let _ = std::fs::remove_file(sibling(&audio, ".lyrics.json"));
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_dir(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("dot-extras-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn names_files_after_the_song() {
        let audio = Path::new("/m/dot-music/Artist - Song.flac");
        assert_eq!(sibling(audio, ".lrc"), Path::new("/m/dot-music/Artist - Song.lrc"));
        assert_eq!(sibling(audio, ".lyrics.json"), Path::new("/m/dot-music/Artist - Song.lyrics.json"));
    }

    #[test]
    fn keeps_only_cover_images() {
        assert_eq!(cover_extension("image/jpeg"), Some("jpg"));
        assert_eq!(cover_extension("image/webp; charset=binary"), Some("webp"));
        assert_eq!(cover_extension("text/html"), None);
        assert_eq!(cover_extension("image/svg+xml"), None);
    }

    #[test]
    fn refuses_files_outside_the_downloads_folder() {
        let root = temp_dir("outside");
        let folder = root.join("dot-music");
        std::fs::create_dir_all(&folder).unwrap();
        let inside = folder.join("a.flac");
        let outside = root.join("b.flac");
        std::fs::write(&inside, b"x").unwrap();
        std::fs::write(&outside, b"x").unwrap();
        assert!(audio_inside(&folder, inside.to_str().unwrap()).is_ok());
        assert!(audio_inside(&folder, outside.to_str().unwrap()).is_err());
        let sneaky = folder.join("..").join("b.flac");
        assert!(audio_inside(&folder, sneaky.to_str().unwrap()).is_err());
        let _ = std::fs::remove_dir_all(&root);
    }

    #[test]
    fn writes_whole_files_and_removes_every_cover() {
        let dir = temp_dir("write");
        let audio = dir.join("song.flac");
        write_atomic(&sibling(&audio, ".png"), b"png").unwrap();
        write_atomic(&sibling(&audio, ".jpg"), b"jpg").unwrap();
        assert_eq!(std::fs::read(sibling(&audio, ".jpg")).unwrap(), b"jpg");
        assert!(!dir.join("song.part-extra").exists());
        remove_covers(&audio);
        assert!(!sibling(&audio, ".png").exists() && !sibling(&audio, ".jpg").exists());
        let _ = std::fs::remove_dir_all(&dir);
    }
}
