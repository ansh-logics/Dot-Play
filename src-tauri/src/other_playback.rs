//! Pauses dot(.)music when another app starts playing (Settings → Playback → "Pause when
//! another app plays").
//!
//! Each system has its own way to see other apps' playback, polled once a second while the
//! setting is on:
//! - macOS: Core Audio's list of processes sending sound to an output. Our own sound comes out
//!   of WebKit's helper processes, so each process is traced back to the app responsible for it
//!   and ours is skipped. Only apps count, not system services (Siri, say).
//! - Windows: the system's list of media sessions (the one behind the volume overlay).
//! - Linux: MPRIS, the media interface players and browsers publish on the session bus.
//!
//! Only playback that *starts* counts, and only once it has gone on for a couple of seconds:
//! a notification sound never pauses the music, and something already playing when dot(.)music
//! starts doesn't stop it straight away. The pause goes through the same path as a media key.

use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;
use tauri::{AppHandle, Manager};

static ENABLED: AtomicBool = AtomicBool::new(false);
static STARTED: AtomicBool = AtomicBool::new(false);

/// Polls in a row another app has to be playing before it counts (about two seconds).
const SUSTAINED_POLLS: u32 = 3;
const POLL: Duration = Duration::from_secs(1);

/// Turns the watcher on or off, as the setting says. The frontend sends it at start-up and on
/// every change.
#[tauri::command]
pub(crate) fn set_pause_for_other_audio(app: AppHandle, enabled: bool) {
    ENABLED.store(enabled, Ordering::Relaxed);
    if enabled && !STARTED.swap(true, Ordering::Relaxed) {
        start(app);
    }
}

fn start(app: AppHandle) {
    let spawned = std::thread::Builder::new().name("dot-music-other-playback".into()).spawn(move || {
        let mut watcher = platform::Watcher::new();
        let mut tracker = Tracker::default();
        loop {
            std::thread::sleep(POLL);
            if !ENABLED.load(Ordering::Relaxed) {
                tracker = Tracker::default();
                continue;
            }
            // The system can't tell us (the lookup isn't available): nothing to react to.
            let Some(playing) = watcher.other_sources() else { continue };
            if tracker.update(&playing) && we_are_playing(&app) {
                log::info!("another app started playing; pausing");
                crate::media_controls::emit_action(&app, crate::media_controls::MediaControlAction::Pause);
            }
        }
    });
    if let Err(error) = spawned {
        log::warn!("couldn't start the other-playback watcher: {error}");
        STARTED.store(false, Ordering::Relaxed);
    }
}

fn we_are_playing(app: &AppHandle) -> bool {
    app.state::<crate::media_controls::LastNowPlaying>()
        .0
        .lock()
        .map(|last| last.as_ref().is_some_and(|snapshot| snapshot.info.is_playing))
        .unwrap_or(false)
}

/// How long each other source has been playing, in polls. A source counts the poll it reaches
/// `SUSTAINED_POLLS`, so it fires once per stretch of playback.
#[derive(Default)]
struct Tracker {
    polls: HashMap<String, u32>,
}

impl Tracker {
    /// Takes the sources playing now; true when one of them has just played long enough.
    fn update(&mut self, playing: &[String]) -> bool {
        self.polls.retain(|source, _| playing.contains(source));
        let mut fired = false;
        for source in playing {
            let polls = self.polls.entry(source.clone()).or_insert(0);
            *polls = polls.saturating_add(1);
            if *polls == SUSTAINED_POLLS {
                fired = true;
            }
        }
        fired
    }
}

#[cfg(target_os = "macos")]
mod platform {
    use std::ffi::{c_char, c_void};

    #[repr(C)]
    struct PropertyAddress {
        selector: u32,
        scope: u32,
        element: u32,
    }

    const SYSTEM_OBJECT: u32 = 1;
    const SCOPE_GLOBAL: u32 = u32::from_be_bytes(*b"glob");
    const ELEMENT_MAIN: u32 = 0;
    const PROCESS_OBJECT_LIST: u32 = u32::from_be_bytes(*b"prs#");
    const PROCESS_PID: u32 = u32::from_be_bytes(*b"ppid");
    const PROCESS_IS_RUNNING_OUTPUT: u32 = u32::from_be_bytes(*b"piro");
    const RTLD_DEFAULT: *mut c_void = -2isize as *mut c_void;

    #[link(name = "CoreAudio", kind = "framework")]
    unsafe extern "C" {
        fn AudioObjectGetPropertyDataSize(object: u32, address: *const PropertyAddress, qualifier_size: u32, qualifier: *const c_void, size: *mut u32) -> i32;
        fn AudioObjectGetPropertyData(object: u32, address: *const PropertyAddress, qualifier_size: u32, qualifier: *const c_void, size: *mut u32, data: *mut c_void) -> i32;
    }
    unsafe extern "C" {
        fn proc_pidpath(pid: i32, buffer: *mut c_void, size: u32) -> i32;
        fn dlsym(handle: *mut c_void, symbol: *const c_char) -> *mut c_void;
    }

    type Responsible = unsafe extern "C" fn(i32) -> i32;

    pub struct Watcher {
        /// The system's "which app is this helper process for" lookup. Not a public API: when a
        /// macOS version doesn't have it, the watcher reports nothing rather than guess.
        responsible: Option<Responsible>,
        own: i32,
    }

    impl Watcher {
        pub fn new() -> Self {
            let symbol = unsafe { dlsym(RTLD_DEFAULT, c"responsibility_get_pid_responsible_for_pid".as_ptr()) };
            let responsible = (!symbol.is_null()).then(|| unsafe { std::mem::transmute::<*mut c_void, Responsible>(symbol) });
            Watcher { responsible, own: std::process::id() as i32 }
        }

        /// The apps (by path) other than this one sending sound to an output now.
        pub fn other_sources(&mut self) -> Option<Vec<String>> {
            let responsible = self.responsible?;
            let mut sources = Vec::new();
            for object in process_objects()? {
                if property_u32(object, PROCESS_IS_RUNNING_OUTPUT) != Some(1) {
                    continue;
                }
                let Some(pid) = property_u32(object, PROCESS_PID).map(|pid| pid as i32) else { continue };
                let owner = unsafe { responsible(pid) };
                let owner = if owner > 0 { owner } else { pid };
                if owner == self.own || pid == self.own {
                    continue;
                }
                // Apps only: system services (Siri's listener, say) also output sound.
                if let Some(path) = path_of(owner).filter(|path| super::is_user_app(path)) {
                    if !sources.contains(&path) {
                        sources.push(path);
                    }
                }
            }
            Some(sources)
        }
    }

    fn address(selector: u32) -> PropertyAddress {
        PropertyAddress { selector, scope: SCOPE_GLOBAL, element: ELEMENT_MAIN }
    }

    fn process_objects() -> Option<Vec<u32>> {
        let address = address(PROCESS_OBJECT_LIST);
        let mut size = 0u32;
        if unsafe { AudioObjectGetPropertyDataSize(SYSTEM_OBJECT, &address, 0, std::ptr::null(), &mut size) } != 0 {
            return None;
        }
        let mut objects = vec![0u32; size as usize / std::mem::size_of::<u32>()];
        if unsafe { AudioObjectGetPropertyData(SYSTEM_OBJECT, &address, 0, std::ptr::null(), &mut size, objects.as_mut_ptr().cast()) } != 0 {
            return None;
        }
        objects.truncate(size as usize / std::mem::size_of::<u32>());
        Some(objects)
    }

    fn property_u32(object: u32, selector: u32) -> Option<u32> {
        let address = address(selector);
        let mut value = 0u32;
        let mut size = std::mem::size_of::<u32>() as u32;
        let status = unsafe { AudioObjectGetPropertyData(object, &address, 0, std::ptr::null(), &mut size, (&mut value as *mut u32).cast()) };
        (status == 0).then_some(value)
    }

    fn path_of(pid: i32) -> Option<String> {
        let mut buffer = [0u8; 4096];
        let length = unsafe { proc_pidpath(pid, buffer.as_mut_ptr().cast(), buffer.len() as u32) };
        (length > 0).then(|| String::from_utf8_lossy(&buffer[..length as usize]).into_owned())
    }
}

#[cfg(windows)]
mod platform {
    use windows::Media::Control::{
        GlobalSystemMediaTransportControlsSessionManager as SessionManager,
        GlobalSystemMediaTransportControlsSessionPlaybackStatus as PlaybackStatus,
    };
    use windows::Win32::System::WinRT::{RoInitialize, RO_INIT_MULTITHREADED};

    pub struct Watcher {
        manager: Option<SessionManager>,
    }

    impl Watcher {
        pub fn new() -> Self {
            // This thread talks to Windows Runtime objects; an "already initialised" answer is fine.
            let _ = unsafe { RoInitialize(RO_INIT_MULTITHREADED) };
            Watcher { manager: None }
        }

        /// The apps (by their media-session id) other than this one playing now.
        pub fn other_sources(&mut self) -> Option<Vec<String>> {
            if self.manager.is_none() {
                self.manager = SessionManager::RequestAsync().ok()?.join().ok();
            }
            let sessions = self.manager.as_ref()?.GetSessions().ok()?;
            let mut sources = Vec::new();
            for index in 0..sessions.Size().ok()? {
                let Ok(session) = sessions.GetAt(index) else { continue };
                let Ok(id) = session.SourceAppUserModelId().map(|id| id.to_string()) else { continue };
                if super::is_our_session(&id) {
                    continue;
                }
                let playing = session
                    .GetPlaybackInfo()
                    .and_then(|info| info.PlaybackStatus())
                    .is_ok_and(|status| status == PlaybackStatus::Playing);
                if playing && !sources.contains(&id) {
                    sources.push(id);
                }
            }
            Some(sources)
        }
    }
}

/// Whether a Windows media session is this app's own: the one it publishes for media keys, or
/// its web view's.
#[cfg_attr(not(any(windows, test)), allow(dead_code))]
fn is_our_session(id: &str) -> bool {
    let id = id.to_ascii_lowercase();
    ["dot-music", "dot_music", "dotmusic", "com.anshbhatt", "msedgewebview2"].iter().any(|ours| id.contains(ours))
}

#[cfg(target_os = "linux")]
mod platform {
    use zbus::blocking::{fdo::DBusProxy, Connection, Proxy};

    pub struct Watcher {
        connection: Option<Connection>,
        own: u32,
    }

    impl Watcher {
        pub fn new() -> Self {
            Watcher { connection: None, own: std::process::id() }
        }

        /// The MPRIS players other than this app's playing now.
        pub fn other_sources(&mut self) -> Option<Vec<String>> {
            if self.connection.is_none() {
                self.connection = Connection::session().ok();
            }
            let connection = self.connection.as_ref()?;
            let bus = DBusProxy::new(connection).ok()?;
            let mut sources = Vec::new();
            for name in bus.list_names().ok()? {
                if !name.as_str().starts_with("org.mpris.MediaPlayer2.") {
                    continue;
                }
                if bus.get_connection_unix_process_id(name.inner().clone()).is_ok_and(|pid| is_ours(pid, self.own)) {
                    continue;
                }
                let Ok(player) = Proxy::new(connection, name.as_str(), "/org/mpris/MediaPlayer2", "org.mpris.MediaPlayer2.Player") else { continue };
                if player.get_property::<String>("PlaybackStatus").is_ok_and(|status| status == "Playing") {
                    sources.push(name.as_str().to_string());
                }
            }
            Some(sources)
        }
    }

    /// Whether `pid` is this app or one of its helpers (WebKitGTK's web processes are children).
    fn is_ours(pid: u32, own: u32) -> bool {
        let mut current = pid;
        for _ in 0..6 {
            if current == own {
                return true;
            }
            match parent_of(current) {
                Some(parent) if parent > 1 => current = parent,
                _ => return false,
            }
        }
        false
    }

    fn parent_of(pid: u32) -> Option<u32> {
        let stat = std::fs::read_to_string(format!("/proc/{pid}/stat")).ok()?;
        // "pid (name) state ppid …": the name can hold spaces, so read after its last ')'.
        stat.rsplit_once(')')?.1.split_whitespace().nth(1)?.parse().ok()
    }
}

#[cfg(not(any(target_os = "macos", windows, target_os = "linux")))]
mod platform {
    pub struct Watcher;
    impl Watcher {
        pub fn new() -> Self {
            Watcher
        }
        pub fn other_sources(&mut self) -> Option<Vec<String>> {
            None
        }
    }
}

/// Whether a process path is an app someone plays media in. macOS's own helpers live in
/// /System/Library (the wallpaper helper, which restarts whenever the song poster is put back, and
/// the login window) or /usr, and never count; Music, Safari and FaceTime live in
/// /System/Applications and do.
#[cfg_attr(not(any(target_os = "macos", test)), allow(dead_code))]
fn is_user_app(path: &str) -> bool {
    path.contains(".app/Contents/MacOS/")
        && !path.starts_with("/System/Library/")
        && !path.starts_with("/usr/")
        && !path.starts_with("/Library/Apple/")
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sources(names: &[&str]) -> Vec<String> {
        names.iter().map(|name| name.to_string()).collect()
    }

    #[test]
    fn only_playback_that_goes_on_counts_and_only_once() {
        let mut tracker = Tracker::default();
        // A notification sound: one or two polls, then gone.
        assert!(!tracker.update(&sources(&["NotificationCenter"])));
        assert!(!tracker.update(&sources(&["NotificationCenter"])));
        assert!(!tracker.update(&[]));
        // A browser video: the third poll in a row counts, once.
        assert!(!tracker.update(&sources(&["Safari"])));
        assert!(!tracker.update(&sources(&["Safari"])));
        assert!(tracker.update(&sources(&["Safari"])));
        assert!(!tracker.update(&sources(&["Safari"])));
        // It stops, then starts again: that counts again.
        assert!(!tracker.update(&[]));
        assert!(!tracker.update(&sources(&["Safari"])));
        assert!(!tracker.update(&sources(&["Safari"])));
        assert!(tracker.update(&sources(&["Safari"])));
    }

    #[test]
    fn a_second_app_starting_counts_while_the_first_plays_on() {
        let mut tracker = Tracker::default();
        for _ in 0..5 {
            tracker.update(&sources(&["Spotify"]));
        }
        assert!(!tracker.update(&sources(&["Spotify", "Chrome"])));
        assert!(!tracker.update(&sources(&["Spotify", "Chrome"])));
        assert!(tracker.update(&sources(&["Spotify", "Chrome"])));
    }

    #[test]
    fn macos_system_helpers_never_count_as_another_app() {
        assert!(!is_user_app("/System/Library/CoreServices/WallpaperAgent.app/Contents/MacOS/WallpaperAgent"));
        assert!(!is_user_app("/System/Library/CoreServices/loginwindow.app/Contents/MacOS/loginwindow"));
        assert!(!is_user_app("/usr/libexec/coreaudiod"));
        assert!(is_user_app("/System/Applications/Music.app/Contents/MacOS/Music"));
        assert!(is_user_app("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"));
        assert!(is_user_app(
            "/System/Volumes/Preboot/Cryptexes/App/System/Applications/Safari.app/Contents/MacOS/Safari"
        ));
    }

    #[test]
    fn our_own_windows_sessions_are_recognised() {
        assert!(is_our_session("dot-music.exe"));
        assert!(is_our_session("com.anshbhatt.dotmusic"));
        assert!(is_our_session("MSEdgeWebView2.exe"));
        assert!(!is_our_session("Spotify.exe"));
        assert!(!is_our_session("308046B0AF4A39CB"));
        assert!(!is_our_session("Microsoft.ZuneMusic_8wekyb3d8bbwe!Microsoft.ZuneMusic"));
    }
}
