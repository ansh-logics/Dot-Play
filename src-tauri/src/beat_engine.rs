//! Live beat sync. swift/BeatTap.swift taps our own playback (macOS 14.2+) and reports four
//! band levels per 512-sample hop; this runs the bass through the beat tracker and emits a
//! "beat-frame" event to every window on every 2nd hop (about 47 a second at 48 kHz).
//! Only band levels cross into Rust: the audio itself stays in Swift.

use crate::beat::{BeatState, Kick};
use serde::Serialize;
use std::sync::{Mutex, MutexGuard, PoisonError};

/// Samples per analysis hop in BeatTap.swift.
#[cfg_attr(not(target_os = "macos"), allow(dead_code))]
const HOP: f64 = 512.0;
/// A hit's start sits about this long after its onset hop's window centre.
#[cfg_attr(not(target_os = "macos"), allow(dead_code))]
const KICK_LEAD: f64 = 0.010;

/// One "beat-frame" event.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct BeatFrame {
    bpm: Option<f64>,
    confidence: f64,
    beat_index: u64,
    /// A bass hit in either hop since the last frame.
    onset: bool,
    bass: f32,
    mid: f32,
    high: f32,
    /// Seconds from now until the next beat is heard (None without a tempo).
    next_beat_in: Option<f64>,
    /// Seconds since the newest analysed audio was captured.
    now_age: f64,
    /// Wall-clock ms when the frame was sent, so the window can take off the time in transit.
    sent_at_ms: f64,
    /// Seconds from now until the reported real hit is heard; often a little negative.
    /// None when no hit was reported since the last frame.
    kick_in: Option<f64>,
    /// 0.25..1 for a hit, 0 without one.
    kick_strength: f32,
    /// The kick is a strong bass hit: only these move the camera.
    kick_strong: bool,
}

/// Builds a frame from the newest hop's state. `onset_since` says whether the earlier hop since
/// the last frame had a hit, `kick` is the newest hit reported since then. `now` and `hop_time`
/// are on the Swift clock (dot_beat_now); the output latency is added so the beat and the hit
/// line up with when they come out of the speakers.
#[cfg_attr(not(target_os = "macos"), allow(dead_code))]
fn frame_from(
    state: &BeatState,
    onset_since: bool,
    kick: Option<Kick>,
    bands: (f32, f32, f32),
    hop_time: f64,
    now: f64,
    output_latency: f64,
) -> BeatFrame {
    BeatFrame {
        bpm: state.bpm,
        confidence: state.confidence,
        beat_index: state.beat_index,
        onset: onset_since || state.onset,
        bass: bands.0,
        mid: bands.1,
        high: bands.2,
        next_beat_in: state.next_beat.map(|next| next - now + output_latency),
        now_age: now - hop_time,
        sent_at_ms: 0.0,
        kick_in: kick.map(|k| k.time + KICK_LEAD - now + output_latency),
        kick_strength: kick.map_or(0.0, |k| k.strength),
        kick_strong: kick.is_some_and(|k| k.strong),
    }
}

/// How many callers want the tap (Settings' readout, each Immersive window). It runs while
/// this is above zero.
#[derive(Debug, Default)]
struct Users(u32);

impl Users {
    /// One more user; true for the first, when the tap should start.
    fn add(&mut self) -> bool {
        self.0 += 1;
        self.0 == 1
    }

    /// One fewer (never below zero); true for the last, when the tap should stop.
    fn remove(&mut self) -> bool {
        if self.0 == 0 {
            return false;
        }
        self.0 -= 1;
        self.0 == 0
    }
}

static USERS: Mutex<Users> = Mutex::new(Users(0));

/// Held while the tap starts or stops, so the count and the tap always agree.
fn users() -> MutexGuard<'static, Users> {
    USERS.lock().unwrap_or_else(PoisonError::into_inner)
}

#[derive(Serialize)]
pub(crate) struct BeatSyncStatus {
    running: bool,
    supported: bool,
}

#[cfg(target_os = "macos")]
mod bridge {
    use super::{frame_from, HOP};
    use crate::beat::{AutoGain, BeatTracker, Kick};
    use std::ffi::c_void;
    use std::sync::{Mutex, MutexGuard, PoisonError};
    use tauri::{AppHandle, Emitter};

    type HopCallback = extern "C" fn(*mut c_void, f64, f32, f32, f32, f32, f64, f64);

    unsafe extern "C" {
        fn dot_beat_tap_start(ctx: *mut c_void, cb: HopCallback) -> i32;
        fn dot_beat_tap_stop();
        fn dot_beat_tap_supported() -> bool;
        fn dot_beat_now() -> f64;
    }

    struct Engine {
        app: AppHandle,
        tracker: BeatTracker,
        /// Bass, mid, high and punch levelled to roughly 0..1, whatever the volume or mastering.
        gains: [AutoGain; 4],
        sample_rate: f64,
        hops: u64,
        onset_since: bool,
        /// The newest hit reported since the last frame.
        pending_kick: Option<Kick>,
    }

    /// Some while the tap runs.
    static ENGINE: Mutex<Option<Engine>> = Mutex::new(None);

    fn gains(hop: f64) -> [AutoGain; 4] {
        [AutoGain::new(hop), AutoGain::new(hop), AutoGain::new(hop), AutoGain::new(hop)]
    }

    fn engine() -> MutexGuard<'static, Option<Engine>> {
        ENGINE.lock().unwrap_or_else(PoisonError::into_inner)
    }

    /// Called by Swift once per hop, on its analysis queue.
    extern "C" fn on_hop(
        _ctx: *mut c_void,
        hop_time: f64,
        bass: f32,
        mid: f32,
        high: f32,
        punch: f32,
        latency: f64,
        sample_rate: f64,
    ) {
        let mut guard = engine();
        let Some(engine) = guard.as_mut() else { return };
        if sample_rate != engine.sample_rate && sample_rate > 0.0 {
            // A new output rate (after a re-target) changes the hop length.
            engine.tracker = BeatTracker::new(HOP / sample_rate);
            engine.gains = gains(HOP / sample_rate);
            engine.sample_rate = sample_rate;
            engine.pending_kick = None;
        }
        let [g_bass, g_mid, g_high, g_punch] = &mut engine.gains;
        let (bass, mid, high) = (g_bass.level(bass), g_mid.level(mid), g_high.level(high));
        let punch = g_punch.level(punch);
        let state = engine.tracker.push(hop_time, bass, punch, (g_bass.peak(), g_punch.peak()));
        if state.kick.is_some() {
            engine.pending_kick = state.kick;
        }
        engine.hops += 1;
        if engine.hops % 2 != 0 {
            engine.onset_since = state.onset;
            return;
        }
        // SAFETY: reads a clock; no arguments.
        let now = unsafe { dot_beat_now() };
        let mut frame = frame_from(&state, engine.onset_since, engine.pending_kick.take(), (bass, mid, high), hop_time, now, latency);
        frame.sent_at_ms = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map_or(0.0, |d| d.as_secs_f64() * 1000.0);
        let app = engine.app.clone();
        drop(guard);
        let _ = app.emit("beat-frame", frame);
    }

    pub fn start(app: AppHandle) -> Result<(), String> {
        {
            let mut guard = engine();
            if guard.is_some() {
                return Err(message(-5));
            }
            let sample_rate = 48_000.0;
            *guard = Some(Engine {
                app,
                tracker: BeatTracker::new(HOP / sample_rate),
                gains: gains(HOP / sample_rate),
                sample_rate,
                hops: 0,
                onset_since: false,
                pending_kick: None,
            });
        }
        // SAFETY: on_hop matches the Swift callback type and lives forever; ctx is unused.
        let code = unsafe { dot_beat_tap_start(std::ptr::null_mut(), on_hop) };
        if code != 0 {
            *engine() = None;
            return Err(message(code));
        }
        Ok(())
    }

    pub fn stop() {
        // Not under the lock: Swift waits for an in-flight on_hop, which takes it.
        // SAFETY: idempotent teardown; no callback runs after it returns.
        unsafe { dot_beat_tap_stop() };
        *engine() = None;
    }

    pub fn running() -> bool {
        engine().is_some()
    }

    pub fn supported() -> bool {
        // SAFETY: an availability check; no arguments.
        unsafe { dot_beat_tap_supported() }
    }

    fn message(code: i32) -> String {
        match code {
            -1 => "Beat sync needs macOS 14.2 or later.",
            -2 => "No dot-music audio found. Play a song first.",
            -3 => "Couldn't tap dot-music's audio. Check System Audio Recording permission in System Settings.",
            -4 => "Couldn't start the audio capture device.",
            -5 => "Beat sync is already running.",
            _ => "Beat sync failed to start.",
        }
        .into()
    }
}

/// Stops the tap whoever is using it; used when the app exits.
pub(crate) fn stop() {
    let mut users = users();
    *users = Users::default();
    #[cfg(target_os = "macos")]
    bridge::stop();
}

/// Starts tapping our own playback and emitting "beat-frame" events. Each call needs a
/// matching beat_sync_stop; the tap starts with the first caller and is shared after that.
#[tauri::command]
pub(crate) async fn beat_sync_start(app: tauri::AppHandle) -> Result<(), String> {
    #[cfg(target_os = "macos")]
    {
        tauri::async_runtime::spawn_blocking(move || {
            let mut users = users();
            if users.add() {
                if let Err(err) = bridge::start(app) {
                    // A failed start isn't a user: the caller won't call stop for it.
                    users.remove();
                    return Err(err);
                }
            }
            Ok(())
        })
        .await
            .map_err(|err| format!("beat sync stopped unexpectedly: {err}"))?
    }
    #[cfg(not(target_os = "macos"))]
    {
        let _ = app;
        Err("Beat sync needs macOS 14.2 or later.".into())
    }
}

/// Lets go of the tap; it stops when the last caller lets go.
#[tauri::command]
pub(crate) async fn beat_sync_stop() -> Result<(), String> {
    tauri::async_runtime::spawn_blocking(|| {
        let mut users = users();
        if users.remove() {
            #[cfg(target_os = "macos")]
            bridge::stop();
        }
    })
    .await
        .map_err(|err| format!("beat sync stopped unexpectedly: {err}"))
}

#[tauri::command]
pub(crate) fn beat_sync_status() -> BeatSyncStatus {
    #[cfg(target_os = "macos")]
    {
        BeatSyncStatus { running: bridge::running(), supported: bridge::supported() }
    }
    #[cfg(not(target_os = "macos"))]
    {
        BeatSyncStatus { running: false, supported: false }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn state(next_beat: Option<f64>, onset: bool) -> BeatState {
        BeatState { bpm: next_beat.map(|_| 120.0), confidence: 0.8, next_beat, beat_index: 7, onset, kick: None }
    }

    #[test]
    fn next_beat_in_counts_from_now_and_adds_the_output_latency() {
        let frame = frame_from(&state(Some(10.5), false), false, None, (0.1, 0.2, 0.3), 10.0, 10.1, 0.02);
        let next = frame.next_beat_in.unwrap();
        assert!((next - 0.42).abs() < 1e-9, "{next}");
        assert!((frame.now_age - 0.1).abs() < 1e-9);
        assert_eq!((frame.bass, frame.mid, frame.high), (0.1, 0.2, 0.3));
        assert_eq!(frame.beat_index, 7);
    }

    #[test]
    fn no_prediction_means_no_next_beat() {
        let frame = frame_from(&state(None, false), false, None, (0.0, 0.0, 0.0), 1.0, 1.0, 0.02);
        assert_eq!(frame.next_beat_in, None);
        assert_eq!(frame.bpm, None);
    }

    #[test]
    fn an_onset_in_either_hop_is_kept() {
        // The earlier hop had the hit...
        let frame = frame_from(&state(None, false), true, None, (0.0, 0.0, 0.0), 1.0, 1.0, 0.0);
        assert!(frame.onset);
        // ...or the frame's own hop did.
        let frame = frame_from(&state(None, true), false, None, (0.0, 0.0, 0.0), 1.0, 1.0, 0.0);
        assert!(frame.onset);
        let frame = frame_from(&state(None, false), false, None, (0.0, 0.0, 0.0), 1.0, 1.0, 0.0);
        assert!(!frame.onset);
    }

    #[test]
    fn the_tap_starts_for_the_first_user_and_stops_after_the_last() {
        let mut users = Users::default();
        assert!(users.add(), "0 -> 1 starts");
        assert!(!users.add(), "1 -> 2 is already running");
        assert!(!users.remove(), "2 -> 1 keeps running");
        assert!(users.remove(), "1 -> 0 stops");
        // Never below zero: an extra stop does nothing, and the next start is a first again.
        assert!(!users.remove());
        assert!(users.add());
    }

    #[test]
    fn frames_serialise_in_camel_case() {
        // No kick: its keys are still there (kickIn as null).
        let json = serde_json::to_value(frame_from(&state(Some(2.0), true), true, None, (0.0, 0.0, 0.0), 1.0, 1.0, 0.0)).unwrap();
        for key in
            ["bpm", "confidence", "beatIndex", "onset", "bass", "mid", "high", "nextBeatIn", "nowAge", "sentAtMs", "kickIn", "kickStrength", "kickStrong"]
        {
            assert!(json.get(key).is_some(), "missing {key}");
        }
        assert!(json["kickIn"].is_null());
        assert_eq!(json["kickStrong"], false);
    }

    #[test]
    fn kick_in_counts_from_now_and_adds_the_output_latency() {
        let kick = Kick { time: 10.0, strength: 0.7, bass: true, strong: false };
        let frame = frame_from(&state(None, false), false, Some(kick), (0.0, 0.0, 0.0), 10.0, 10.03, 0.05);
        // 10.0 + 10 ms lead - 10.03 + 0.05
        let kick_in = frame.kick_in.unwrap();
        assert!((kick_in - 0.03).abs() < 1e-9, "{kick_in}");
        assert_eq!(frame.kick_strength, 0.7);
        assert!(!frame.kick_strong);
        // Kicks don't need a tempo.
        assert_eq!(frame.bpm, None);
    }

    #[test]
    fn kick_in_uses_the_kicks_own_time_not_the_frames_hop() {
        let kick = Kick { time: 9.989, strength: 1.0, bass: true, strong: true };
        let frame = frame_from(&state(None, false), false, Some(kick), (0.0, 0.0, 0.0), 10.0, 10.0, 0.0);
        let kick_in = frame.kick_in.unwrap();
        assert!((kick_in - -0.001).abs() < 1e-9, "{kick_in}");
        assert!(frame.kick_strong);
    }

    #[test]
    fn no_kick_means_no_kick_in_and_zero_strength() {
        let frame = frame_from(&state(Some(2.0), true), true, None, (0.0, 0.0, 0.0), 1.0, 1.0, 0.0);
        assert_eq!(frame.kick_in, None);
        assert_eq!(frame.kick_strength, 0.0);
    }
}
