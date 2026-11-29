//! Spike: an in-app probe that asks whether dot-music can hear its own playback through a
//! Core Audio process tap (macOS 14.2+) and find beats in it. The work is in
//! swift/AudioTapProbe.swift; this returns its JSON report. Audio stays in memory on the Mac.

use serde_json::Value;

#[cfg(target_os = "macos")]
mod bridge {
    use serde_json::Value;
    use std::ffi::{c_char, CStr};

    unsafe extern "C" {
        fn dot_audio_tap_probe(seconds: i32) -> *mut c_char;
        fn dot_alternates_free(pointer: *mut c_char);
    }

    pub fn probe(seconds: u32) -> Result<Value, String> {
        // SAFETY: the Swift side returns a strdup'd NUL-terminated string (or null) and expects
        // it back in dot_alternates_free, which is free().
        let text = unsafe {
            let out = dot_audio_tap_probe(seconds as i32);
            if out.is_null() {
                return Err("the audio probe returned nothing".into());
            }
            let text = CStr::from_ptr(out).to_string_lossy().into_owned();
            dot_alternates_free(out);
            text
        };
        serde_json::from_str(&text).map_err(|err| format!("the audio probe report is not JSON: {err}"))
    }
}

/// Taps our own audio for `seconds` (clamped to 3–30) and reports what it heard.
#[tauri::command]
pub(crate) async fn audio_tap_probe(seconds: u32) -> Result<Value, String> {
    let seconds = seconds.clamp(3, 30);
    #[cfg(target_os = "macos")]
    {
        tauri::async_runtime::spawn_blocking(move || bridge::probe(seconds))
            .await
            .map_err(|err| format!("the audio probe stopped unexpectedly: {err}"))?
    }
    #[cfg(not(target_os = "macos"))]
    {
        let _ = seconds;
        Err("The beat sync probe needs macOS 14.2 or later.".into())
    }
}
