//! Windows: the system media panel (the flyout above the volume slider, and the lock
//! screen) and the keyboard's media keys. The frontend stays the single owner of playback,
//! exactly as on the Mac: buttons here only become `media-control` events.
//!
//! The web view's own media-key handling is switched off (see `WEBVIEW2_ARGS`), so this is
//! the app's one entry in the panel.

use crate::media_controls::{emit_action, MediaControlAction, NowPlayingInfo};
use souvlaki::{MediaControlEvent, MediaControls, MediaMetadata, MediaPlayback, MediaPosition, PlatformConfig};
use std::cell::RefCell;
use std::time::Duration;
use tauri::{AppHandle, Manager};

/// What the panel last showed. Windows reloads the cover whenever the details are set, so
/// they are only sent again when one of them changes.
#[derive(PartialEq)]
struct Shown {
    title: String,
    artist: String,
    album: Option<String>,
    artwork_url: Option<String>,
    duration_secs: u64,
}

struct Panel {
    controls: MediaControls,
    shown: Option<Shown>,
}

thread_local! {
    // The panel belongs to the main window's thread.
    static PANEL: RefCell<Option<Panel>> = const { RefCell::new(None) };
}

fn action_for(event: MediaControlEvent) -> Option<MediaControlAction> {
    match event {
        MediaControlEvent::Play => Some(MediaControlAction::Play),
        MediaControlEvent::Pause | MediaControlEvent::Stop => Some(MediaControlAction::Pause),
        MediaControlEvent::Toggle => Some(MediaControlAction::Toggle),
        MediaControlEvent::Next => Some(MediaControlAction::Next),
        MediaControlEvent::Previous => Some(MediaControlAction::Previous),
        MediaControlEvent::SetPosition(MediaPosition(position)) => {
            Some(MediaControlAction::Seek { position: position.as_secs_f64() })
        }
        _ => None,
    }
}

/// Hooks the main window up to the media panel. Must run on the main thread (during setup).
/// Without it the app still plays; only the panel and the media keys are missing.
pub fn register(app: &AppHandle) {
    let Some(window) = app.get_webview_window("main") else { return };
    let hwnd = match window.hwnd() {
        Ok(hwnd) => hwnd,
        Err(e) => {
            log::warn!("media panel: no window handle: {e}");
            return;
        }
    };
    let config = PlatformConfig {
        display_name: "DOT Music",
        dbus_name: "dot_music",
        hwnd: Some(hwnd.0 as *mut std::ffi::c_void),
    };
    let mut controls = match MediaControls::new(config) {
        Ok(controls) => controls,
        Err(e) => {
            log::warn!("media panel unavailable: {e}");
            return;
        }
    };
    let events_app = app.clone();
    let attached = controls.attach(move |event| {
        if let Some(action) = action_for(event) {
            emit_action(&events_app, action);
        }
    });
    if let Err(e) = attached {
        log::warn!("media keys unavailable: {e}");
        return;
    }
    PANEL.with_borrow_mut(|panel| *panel = Some(Panel { controls, shown: None }));
}

/// Shows `info` in the media panel, or stops showing a song when `None`. Main thread only.
pub fn publish(info: Option<NowPlayingInfo>) {
    PANEL.with_borrow_mut(|panel| {
        let Some(panel) = panel.as_mut() else { return };
        let Some(info) = info else {
            panel.shown = None;
            let _ = panel.controls.set_playback(MediaPlayback::Stopped);
            return;
        };
        let shown = Shown {
            title: info.title,
            artist: info.artist,
            album: info.album,
            artwork_url: info.artwork_url,
            duration_secs: if info.duration.is_finite() && info.duration > 0.0 { info.duration as u64 } else { 0 },
        };
        if panel.shown.as_ref() != Some(&shown) {
            let sent = panel.controls.set_metadata(MediaMetadata {
                title: Some(&shown.title),
                artist: Some(&shown.artist),
                album: shown.album.as_deref(),
                cover_url: shown.artwork_url.as_deref(),
                duration: (shown.duration_secs > 0).then(|| Duration::from_secs(shown.duration_secs)),
            });
            if let Err(e) = sent {
                log::warn!("media panel: song details not shown: {e}");
            }
            panel.shown = Some(shown);
        }
        let progress = (info.position.is_finite() && info.position >= 0.0)
            .then(|| MediaPosition(Duration::from_secs_f64(info.position)));
        let playback = if info.is_playing {
            MediaPlayback::Playing { progress }
        } else {
            MediaPlayback::Paused { progress }
        };
        let _ = panel.controls.set_playback(playback);
    });
}
