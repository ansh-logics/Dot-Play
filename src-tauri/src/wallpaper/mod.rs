//! The song poster on the lock screen and the desktop (macOS).
//! Design: docs/superpowers/specs/2026-12-14-lock-screen-wallpaper-design.md
//!
//! The page draws one poster per display and sends it here; `state` decides when it shows,
//! `store` backs up and restores the user's wallpaper, and `macos` does the rest. Other systems
//! get the same commands as no-ops for now.

pub mod decide;
pub mod files;
pub mod state;
pub mod store;

#[cfg(target_os = "macos")]
mod macos;

use files::{ScreenPoster, StoredPoster};
use serde::Serialize;
use tauri::{AppHandle, Manager};

/// One display, in pixels, so the page can draw a poster that fits it exactly.
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ScreenInfo {
    pub id: String,
    pub pixel_width: u32,
    pub pixel_height: u32,
}

/// The displays to draw posters for.
#[tauri::command]
pub async fn wallpaper_screens(app: AppHandle) -> Vec<ScreenInfo> {
    #[cfg(target_os = "macos")]
    return macos::screens(&app);
    #[cfg(not(target_os = "macos"))]
    {
        let _ = app;
        Vec::new()
    }
}

/// The two switches in Settings → Appearance → Wallpaper.
#[tauri::command]
pub fn set_wallpaper_settings(app: AppHandle, lock_screen: bool, desktop: bool) {
    #[cfg(target_os = "macos")]
    macos::send(&app, state::Event::Settings(state::Settings { lock_screen, desktop }));
    #[cfg(not(target_os = "macos"))]
    let _ = (app, lock_screen, desktop);
}

fn poster_dir(app: &AppHandle) -> Result<std::path::PathBuf, String> {
    app.path().app_cache_dir().map(|dir| dir.join("wallpaper")).map_err(|error| error.to_string())
}

/// Which of these poster keys aren't stored yet (the page draws and uploads only those).
#[tauri::command]
pub async fn wallpaper_missing_posters(app: AppHandle, keys: Vec<String>) -> Result<Vec<String>, String> {
    Ok(files::missing_posters(&poster_dir(&app)?, &keys))
}

/// Stores drawn posters under their keys, for this song and for every later time it plays.
#[tauri::command]
pub async fn wallpaper_store_posters(app: AppHandle, posters: Vec<StoredPoster>) -> Result<(), String> {
    files::store_posters(&poster_dir(&app)?, &posters).map_err(|error| error.to_string())
}

/// Whether a cover may be fetched for a poster: HTTPS from YouTube's and Google's image servers.
fn artwork_host_allowed(url: &str) -> bool {
    let Ok(url) = reqwest::Url::parse(url) else { return false };
    let Some(host) = url.host_str() else { return false };
    url.scheme() == "https"
        && (host == "i.ytimg.com"
            || host.ends_with(".googleusercontent.com")
            || host.ends_with(".ggpht.com")
            || host == "i9.ytimg.com")
}

/// A poster's cover, fetched here rather than in the page: WebKit refuses to let a canvas read
/// an image it already cached without CORS (the Now Playing screen shows the same cover), which
/// left posters without their cover.
#[tauri::command]
pub async fn wallpaper_artwork(url: String) -> Result<tauri::ipc::Response, String> {
    if !artwork_host_allowed(&url) {
        return Err("unexpected artwork address".into());
    }
    let response = reqwest::get(&url).await.map_err(|error| error.to_string())?;
    if !response.status().is_success() {
        return Err(format!("artwork answered {}", response.status()));
    }
    let bytes = response.bytes().await.map_err(|error| error.to_string())?;
    Ok(tauri::ipc::Response::new(bytes.to_vec()))
}

/// The current song's posters (by key, already stored), or `loaded: false` when no song is
/// loaded. `seq` grows with each delivery; an older one arriving late is dropped.
#[tauri::command]
pub async fn set_wallpaper_posters(
    app: AppHandle,
    seq: u64,
    loaded: bool,
    playing: bool,
    posters: Vec<ScreenPoster>,
) -> Result<(), String> {
    #[cfg(target_os = "macos")]
    return macos::set_posters(&app, seq, loaded, playing, &posters).map_err(|error| error.to_string());
    #[cfg(not(target_os = "macos"))]
    {
        let _ = (app, seq, loaded, playing, posters);
        Ok(())
    }
}

/// "Put my wallpaper back" in Settings: `restored`, `nothingToRestore` or `notYet`.
#[tauri::command]
pub async fn restore_wallpaper(app: AppHandle) -> String {
    #[cfg(target_os = "macos")]
    {
        let result = tauri::async_runtime::spawn_blocking(move || macos::restore_now(&app)).await;
        let result = result.unwrap_or(macos::RestoreResult::NotYet);
        return serde_json::to_value(result).ok().and_then(|value| value.as_str().map(String::from)).unwrap_or_default();
    }
    #[cfg(not(target_os = "macos"))]
    {
        let _ = app;
        "nothingToRestore".to_string()
    }
}

/// Starts listening for lock and unlock, and undoes a poster left showing by a crash.
pub fn init(app: &AppHandle) {
    #[cfg(target_os = "macos")]
    macos::init(app);
    #[cfg(not(target_os = "macos"))]
    let _ = app;
}

/// The app is quitting: put the user's wallpaper back if a poster is showing.
pub fn on_exit(app: &AppHandle) {
    #[cfg(target_os = "macos")]
    macos::on_exit(app);
    #[cfg(not(target_os = "macos"))]
    let _ = app;
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn covers_are_fetched_only_from_youtube_and_google_image_servers() {
        assert!(artwork_host_allowed("https://i.ytimg.com/vi/abc/maxresdefault.jpg"));
        assert!(artwork_host_allowed("https://lh3.googleusercontent.com/abc=w2400-h2400-l90-rj"));
        assert!(artwork_host_allowed("https://yt3.ggpht.com/xyz=s88"));
        assert!(!artwork_host_allowed("http://i.ytimg.com/vi/abc/hq.jpg"));
        assert!(!artwork_host_allowed("https://evil.com/i.ytimg.com/x.jpg"));
        assert!(!artwork_host_allowed("https://i.ytimg.com.evil.com/x.jpg"));
        assert!(!artwork_host_allowed("file:///etc/passwd"));
        assert!(!artwork_host_allowed("https://127.0.0.1/x.jpg"));
    }
}
