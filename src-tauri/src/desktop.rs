//! Desktop manners: the window remembers where it was, a song can announce itself, the app
//! can open at login, and playback keys can work while another app is in front.

use crate::media_controls::{emit_action, MediaControlAction};
use tauri::plugin::TauriPlugin;
use tauri::{AppHandle, Runtime, Wry};
use tauri_plugin_autostart::{MacosLauncher, ManagerExt};
use tauri_plugin_global_shortcut::{Code, GlobalShortcutExt, Modifiers, Shortcut, ShortcutState};
use tauri_plugin_notification::NotificationExt;
use tauri_plugin_window_state::StateFlags;

/// The label Tauri gives the app's one main window.
const MAIN_WINDOW: &str = "main";

/// Remembers the main window's size and position between launches. Only those: whether it
/// was hidden or full screen is not restored, so the app always opens as a visible window.
/// The sign-in, menu-bar and immersive windows place themselves and are left alone.
pub(crate) fn window_state_plugin<R: Runtime>() -> TauriPlugin<R> {
    tauri_plugin_window_state::Builder::default()
        .with_state_flags(StateFlags::SIZE | StateFlags::POSITION | StateFlags::MAXIMIZED)
        .with_filter(|label| label == MAIN_WINDOW)
        .build()
}

/// Opens the app at login when the listener asks for it (a Launch Agent on the Mac).
pub(crate) fn autostart_plugin<R: Runtime>() -> TauriPlugin<R> {
    tauri_plugin_autostart::init(MacosLauncher::LaunchAgent, None)
}

#[tauri::command]
pub(crate) fn get_launch_at_login(app: AppHandle) -> bool {
    app.autolaunch().is_enabled().unwrap_or(false)
}

#[tauri::command]
pub(crate) fn set_launch_at_login(app: AppHandle, enabled: bool) -> Result<(), String> {
    let launcher = app.autolaunch();
    if launcher.is_enabled().unwrap_or(false) == enabled {
        return Ok(());
    }
    let changed = if enabled { launcher.enable() } else { launcher.disable() };
    changed.map_err(|e| format!("Couldn't change opening at login: {e}"))
}

/// The keys that work system-wide, each held with Control and Option (Alt). The letters
/// match the app's own N and P.
const GLOBAL_KEYS: [Code; 3] = [Code::Space, Code::KeyN, Code::KeyP];

fn global_shortcut(key: Code) -> Shortcut {
    Shortcut::new(Some(Modifiers::CONTROL | Modifiers::ALT), key)
}

fn global_key_action(key: Code) -> Option<MediaControlAction> {
    match key {
        Code::Space => Some(MediaControlAction::Toggle),
        Code::KeyN => Some(MediaControlAction::Next),
        Code::KeyP => Some(MediaControlAction::Previous),
        _ => None,
    }
}

/// System-wide keys drive playback through the same path as the keyboard's media keys.
/// Nothing is registered until the listener turns them on.
pub(crate) fn global_shortcut_plugin() -> TauriPlugin<Wry> {
    tauri_plugin_global_shortcut::Builder::new()
        .with_handler(|app, shortcut, event| {
            if event.state() != ShortcutState::Pressed {
                return;
            }
            if let Some(action) = global_key_action(shortcut.key) {
                emit_action(app, action);
            }
        })
        .build()
}

/// Takes or gives back the system-wide keys. If another app already holds one of them,
/// none are kept and the listener is told.
#[tauri::command]
pub(crate) fn set_global_shortcuts(app: AppHandle, enabled: bool) -> Result<(), String> {
    let keys = app.global_shortcut();
    let _ = keys.unregister_all();
    if !enabled {
        return Ok(());
    }
    for key in GLOBAL_KEYS {
        if let Err(e) = keys.register(global_shortcut(key)) {
            log::warn!("global shortcut {key:?} not registered: {e}");
            let _ = keys.unregister_all();
            return Err("Another app is already using one of these shortcuts.".to_string());
        }
    }
    Ok(())
}

/// The longest title or artist a notification shows.
const MAX_NOTIFICATION_TEXT: usize = 120;

/// One line of a notification: trimmed, and cut short with an ellipsis when very long.
fn notification_line(text: &str) -> String {
    let text = text.trim();
    if text.chars().count() <= MAX_NOTIFICATION_TEXT {
        return text.to_string();
    }
    let cut: String = text.chars().take(MAX_NOTIFICATION_TEXT - 1).collect();
    format!("{}…", cut.trim_end())
}

/// Shows a system notification for the song that just started. The app asks for this only
/// when the listener turned notifications on and the window is not in front.
#[tauri::command]
pub(crate) fn notify_song(app: AppHandle, title: String, artist: String) -> Result<(), String> {
    let title = notification_line(&title);
    if title.is_empty() {
        return Err("No song to announce".to_string());
    }
    let mut notification = app.notification().builder().title(title);
    let artist = notification_line(&artist);
    if !artist.is_empty() {
        notification = notification.body(artist);
    }
    notification.show().map_err(|e| format!("Couldn't show the notification: {e}"))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn every_global_key_does_something_different() {
        let actions: Vec<String> = GLOBAL_KEYS
            .iter()
            .map(|key| format!("{:?}", global_key_action(*key).expect("a global key with no action")))
            .collect();
        let mut unique = actions.clone();
        unique.sort();
        unique.dedup();
        assert_eq!(unique.len(), GLOBAL_KEYS.len());
        assert!(global_key_action(Code::KeyQ).is_none());
    }

    #[test]
    fn short_lines_are_only_trimmed() {
        assert_eq!(notification_line("  One More Time "), "One More Time");
        assert_eq!(notification_line("   "), "");
    }

    #[test]
    fn long_lines_are_cut_with_an_ellipsis() {
        let line = notification_line(&"é".repeat(300));
        assert_eq!(line.chars().count(), MAX_NOTIFICATION_TEXT);
        assert!(line.ends_with('…'));
    }
}
