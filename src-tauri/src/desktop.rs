//! Desktop manners: the window remembers where it was, and a song can announce itself.

use tauri::plugin::TauriPlugin;
use tauri::{AppHandle, Runtime};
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
