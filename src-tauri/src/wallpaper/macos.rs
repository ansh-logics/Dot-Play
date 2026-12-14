//! macOS side: lock/unlock notifications, setting the desktop picture per display, restoring.
//!
//! Every event goes to one worker thread, so they're handled strictly in order (a quick lock
//! then unlock always ends with the user's wallpaper). AppKit calls hop to the main thread.
//! Showing and restoring follow `decide`: not knowing what's on screen never counts as the user
//! changing it, and a poster is never backed up as the user's wallpaper.

use super::decide::{plan_restore, plan_show, Current, RestorePlan, ShowPlan};
use super::files::{self, DeliveryGate, ScreenPoster};
use super::state::{Action, Event, Machine, Posters, Settings};
use super::store::Store;
use super::ScreenInfo;
use block2::RcBlock;
use objc2::MainThreadMarker;
use objc2_app_kit::{NSScreen, NSWorkspace};
use objc2_foundation::NSNotificationCenter;
use objc2_foundation::{
    NSDictionary, NSDistributedNotificationCenter, NSNotification, NSNumber, NSOperationQueue, NSString, NSURL,
};
use serde::{Deserialize, Serialize};
use std::io;
use std::path::{Path, PathBuf};
use std::ptr::NonNull;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, Sender};
use std::sync::{Mutex, TryLockError};
use std::time::Duration;
use tauri::{AppHandle, Manager};

const FALLBACK_FILE: &str = "fallback.json";
/// How long macOS's wallpaper helper gets to settle before a restore is checked.
const SETTLE: Duration = Duration::from_millis(1500);

/// Set once the app is quitting: the worker stops acting, the exit path restores.
static QUITTING: AtomicBool = AtomicBool::new(false);
/// One restore at a time (the worker, the Settings button and quitting can each start one).
static RESTORING: Mutex<()> = Mutex::new(());

/// The worker's inbox and the newest poster delivery, kept in Tauri's state.
struct Inbox {
    sender: Mutex<Sender<Event>>,
    deliveries: DeliveryGate,
}

/// Where things live; shared by the worker, the Settings button and the exit path.
#[derive(Clone)]
struct Places {
    backup_dir: PathBuf,
    poster_dir: PathBuf,
}

impl Places {
    fn of(app: &AppHandle) -> Option<Self> {
        let backup_dir = app.path().app_data_dir().ok()?.join("wallpaper-backup");
        let poster_dir = app.path().app_cache_dir().ok()?.join("wallpaper");
        Some(Places { backup_dir, poster_dir })
    }

    fn store(&self) -> Option<Store> {
        Store::for_user(self.backup_dir.clone())
    }
}

/// Fallback B: the picture each display showed before, for when the settings files can't be
/// restored, or only some displays still show a poster.
#[derive(Serialize, Deserialize)]
struct SavedPicture {
    screen_id: String,
    path: PathBuf,
}

/// How a restore ended, for the Settings button.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub enum RestoreResult {
    /// The user's wallpaper is back.
    Restored,
    /// No poster was showing.
    NothingToRestore,
    /// Couldn't finish now; it's tried again later and at the next launch.
    NotYet,
}

pub fn init(app: &AppHandle) {
    let Some(places) = Places::of(app) else {
        log::warn!("wallpaper: no data folder; the song poster is off");
        return;
    };
    let (sender, receiver) = mpsc::channel::<Event>();
    let mut machine = Machine::new(Settings { lock_screen: true, desktop: false });
    let worker_app = app.clone();
    let spawned = std::thread::Builder::new().name("dot-music-wallpaper".into()).spawn(move || {
        for event in receiver {
            let new_song = matches!(event, Event::Posters { loaded: true, .. });
            let actions = machine.handle(event);
            if new_song && actions.is_empty() && !QUITTING.load(Ordering::SeqCst) {
                // Nothing to show yet: back up the user's wallpaper now, so locking only swaps.
                prepare_ahead(&worker_app, &places);
            }
            for action in actions {
                if QUITTING.load(Ordering::SeqCst) {
                    return;
                }
                match action {
                    Action::ShowPosters(posters) => show(&worker_app, &places, posters),
                    Action::Reapply(posters) => reapply(&worker_app, &places, posters),
                    Action::Restore => {
                        restore(&worker_app, &places);
                    }
                }
            }
        }
    });
    if let Err(error) = spawned {
        log::warn!("wallpaper: couldn't start: {error}");
        return;
    }
    // Always check at launch: undoes a poster left by a crash, with or without its marker.
    let _ = sender.send(Event::Launch { marker: true });
    observe(app, sender.clone());
    app.manage(Inbox { sender: Mutex::new(sender), deliveries: DeliveryGate::default() });
}

pub fn send(app: &AppHandle, event: Event) {
    if let Some(inbox) = app.try_state::<Inbox>() {
        let _ = inbox.sender.lock().unwrap_or_else(|error| error.into_inner()).send(event);
    }
}

pub fn set_posters(app: &AppHandle, seq: u64, loaded: bool, playing: bool, posters: &[ScreenPoster]) -> io::Result<()> {
    let Some(inbox) = app.try_state::<Inbox>() else { return Ok(()) };
    if !inbox.deliveries.accept(seq) {
        // An older song's posters arriving after a newer one's.
        return Ok(());
    }
    let paths = if loaded {
        let dir = app.path().app_cache_dir().map_err(io::Error::other)?.join("wallpaper");
        files::screen_posters(&dir, posters)?
    } else {
        Vec::new()
    };
    send(app, Event::Posters { loaded, playing, paths });
    Ok(())
}

/// "Put my wallpaper back": restores now, whatever the rules think is showing, and reports how it
/// went. The switches stay as they are.
pub fn restore_now(app: &AppHandle) -> RestoreResult {
    let Some(places) = Places::of(app) else { return RestoreResult::NothingToRestore };
    let result = restore(app, &places);
    // Tell the rules nothing is showing, so the next song shows its poster again.
    send(app, Event::Launch { marker: false });
    result
}

/// The app is quitting. Runs on the main thread: restores directly (AppKit calls need no hop),
/// and only when a poster may be showing. Never waits for the worker.
pub fn on_exit(app: &AppHandle) {
    if QUITTING.swap(true, Ordering::SeqCst) {
        return;
    }
    let Some(places) = Places::of(app) else { return };
    if !places.store().is_some_and(|store| store.marker_present()) {
        return;
    }
    restore(app, &places);
}

pub fn screens(app: &AppHandle) -> Vec<ScreenInfo> {
    on_main(app, |mtm| {
        NSScreen::screens(mtm)
            .iter()
            .filter_map(|screen| {
                let id = screen_id(&screen)?;
                let frame = screen.frame();
                let scale = screen.backingScaleFactor();
                Some(ScreenInfo {
                    id,
                    pixel_width: (frame.size.width * scale).round() as u32,
                    pixel_height: (frame.size.height * scale).round() as u32,
                })
            })
            .collect()
    })
    .unwrap_or_default()
}

fn show(app: &AppHandle, places: &Places, posters: Posters) {
    let Some(store) = places.store() else { return };
    let current = current(app);
    let elsewhere = poster_elsewhere(&store, places);
    let plan = plan_show(&current, store.marker_present(), store.has_backup(), elsewhere, &places.poster_dir);
    let prepared = match plan {
        ShowPlan::Skip => {
            log::warn!("wallpaper: couldn't tell what's on screen (or no backup to undo with); no poster");
            return;
        }
        ShowPlan::Show => Ok(()),
        ShowPlan::MarkThenShow => store.mark_showing(),
        // A backup prepared ahead and still byte for byte current only needs marking.
        ShowPlan::BackUpThenShow if store.backup_matches_system() && has_fallback(&store) => store.mark_showing(),
        ShowPlan::BackUpThenShow => back_up(&store, &current),
        ShowPlan::BackUpAgainThenShow => store.forget().and_then(|()| back_up(&store, &current)),
    };
    if let Err(error) = prepared {
        log::warn!("wallpaper: couldn't back up the wallpaper, so no poster: {error}");
        return;
    }
    if let Some(Err(error)) = on_main(app, move |mtm| set_pictures(mtm, &posters, false)) {
        log::warn!("wallpaper: couldn't show the poster: {error}");
    }
}

/// Saves the user's wallpaper settings, plus each display's picture for fallback B.
fn back_up(store: &Store, current: &Current) -> io::Result<()> {
    save_fallback(store, current)?;
    store.backup()
}

/// Puts the posters on the Space just switched to. Only the picture is set: the backup and the
/// marker already cover every Space.
fn reapply(app: &AppHandle, places: &Places, posters: Posters) {
    let Some(store) = places.store() else { return };
    if !store.marker_present() {
        return;
    }
    if let Some(Err(error)) = on_main(app, move |mtm| set_pictures(mtm, &posters, false)) {
        log::warn!("wallpaper: couldn't show the poster on this Space: {error}");
    }
}

/// Whether macOS's saved settings name one of our posters on any Space, found by the end of the
/// poster folder's address (`<app id>/wallpaper/poster-`).
fn poster_elsewhere(store: &Store, places: &Places) -> bool {
    let mut parts = places.poster_dir.iter().rev().take(2).collect::<Vec<_>>();
    parts.reverse();
    let tail = parts.iter().map(|part| part.to_string_lossy()).collect::<Vec<_>>().join("/");
    store.system_mentions(format!("{tail}/poster-").as_bytes())
}

/// Backs up ahead of a lock, while the user's own wallpaper shows and no poster is marked. Skipped
/// when the saved copy is already current.
fn prepare_ahead(app: &AppHandle, places: &Places) {
    let Some(store) = places.store() else { return };
    if store.marker_present() || (store.backup_matches_system() && has_fallback(&store)) {
        return;
    }
    let current = current(app);
    let elsewhere = poster_elsewhere(&store, places);
    if !matches!(plan_show(&current, false, false, elsewhere, &places.poster_dir), ShowPlan::BackUpThenShow) {
        return;
    }
    if let Err(error) = save_fallback(&store, &current).and_then(|()| store.prepare()) {
        log::warn!("wallpaper: couldn't prepare the backup ahead: {error}");
    }
}

fn save_fallback(store: &Store, current: &Current) -> io::Result<()> {
    let Current::Known(list) = current else { return Err(io::Error::other("unknown pictures")) };
    let saved: Vec<SavedPicture> =
        list.iter().map(|(screen_id, path)| SavedPicture { screen_id: screen_id.clone(), path: path.clone() }).collect();
    std::fs::create_dir_all(&store.backup_dir)?;
    std::fs::write(store.backup_dir.join(FALLBACK_FILE), serde_json::to_vec(&saved).map_err(io::Error::other)?)
}

fn has_fallback(store: &Store) -> bool {
    store.backup_dir.join(FALLBACK_FILE).exists()
}

fn restore(app: &AppHandle, places: &Places) -> RestoreResult {
    // The exit path runs on the main thread: never block it on a restore that is waiting for
    // the main thread itself. A busy restore there is left to the next launch.
    let _guard = if MainThreadMarker::new().is_some() {
        match RESTORING.try_lock() {
            Ok(guard) => guard,
            Err(TryLockError::Poisoned(error)) => error.into_inner(),
            Err(TryLockError::WouldBlock) => return RestoreResult::NotYet,
        }
    } else {
        RESTORING.lock().unwrap_or_else(|error| error.into_inner())
    };
    let Some(store) = places.store() else { return RestoreResult::NothingToRestore };
    let restored = match plan_restore(&current(app), &places.poster_dir) {
        RestorePlan::KeepTrying => return RestoreResult::NotYet,
        RestorePlan::UserChanged => {
            let had_marker = store.marker_present();
            let _ = store.forget();
            return if had_marker { RestoreResult::Restored } else { RestoreResult::NothingToRestore };
        }
        RestorePlan::RestoreAll => {
            if store.has_backup() {
                if let Err(error) = store.restore(&restart_wallpaper_agent) {
                    log::warn!("wallpaper: exact restore failed: {error}");
                }
                std::thread::sleep(SETTLE);
            }
            // Anything still showing a poster (no backup, or macOS kept it) gets its old picture.
            match plan_restore(&current(app), &places.poster_dir) {
                RestorePlan::RestoreAll => set_saved_pictures(app, &store, None),
                RestorePlan::RestoreScreens(ids) => set_saved_pictures(app, &store, Some(&ids)),
                _ => true,
            }
        }
        RestorePlan::RestoreScreens(ids) => set_saved_pictures(app, &store, Some(&ids)),
    };
    // Done only when no display shows a poster any more; otherwise keep the marker and retry.
    let done = restored && matches!(plan_restore(&current(app), &places.poster_dir), RestorePlan::UserChanged);
    if done {
        let _ = store.forget();
        RestoreResult::Restored
    } else {
        if store.has_backup() {
            let _ = store.mark_showing();
        }
        RestoreResult::NotYet
    }
}

/// Fallback B: sets the saved pictures back, on `only` these displays or all. True when it set
/// at least one picture.
fn set_saved_pictures(app: &AppHandle, store: &Store, only: Option<&[String]>) -> bool {
    let saved: Vec<SavedPicture> = std::fs::read(store.backup_dir.join(FALLBACK_FILE))
        .ok()
        .and_then(|bytes| serde_json::from_slice(&bytes).ok())
        .unwrap_or_default();
    let pictures: Posters = saved
        .into_iter()
        .filter(|picture| only.is_none_or(|ids| ids.contains(&picture.screen_id)))
        .map(|picture| (picture.screen_id, picture.path))
        .collect();
    if pictures.is_empty() {
        log::warn!("wallpaper: no saved pictures to set back");
        return false;
    }
    matches!(on_main(app, move |mtm| set_pictures(mtm, &pictures, true)), Some(Ok(())))
}

/// What each display shows now, or unknown when the main thread didn't answer.
fn current(app: &AppHandle) -> Current {
    match on_main(app, current_pictures) {
        Some(list) => Current::Known(list),
        None => Current::Unknown,
    }
}

/// Runs `work` on the main thread and waits for its answer (`None` if it never came).
fn on_main<T: Send + 'static>(app: &AppHandle, work: impl FnOnce(MainThreadMarker) -> T + Send + 'static) -> Option<T> {
    if let Some(mtm) = MainThreadMarker::new() {
        return Some(work(mtm));
    }
    let (sender, receiver) = mpsc::channel();
    app.run_on_main_thread(move || {
        if let Some(mtm) = MainThreadMarker::new() {
            let _ = sender.send(work(mtm));
        }
    })
    .ok()?;
    receiver.recv_timeout(Duration::from_secs(10)).ok()
}

fn screen_id(screen: &NSScreen) -> Option<String> {
    let description = screen.deviceDescription();
    let number = description.objectForKey(&NSString::from_str("NSScreenNumber"))?;
    let number = number.downcast::<NSNumber>().ok()?;
    Some(number.unsignedIntValue().to_string())
}

fn current_pictures(mtm: MainThreadMarker) -> Vec<(String, PathBuf)> {
    let workspace = NSWorkspace::sharedWorkspace();
    NSScreen::screens(mtm)
        .iter()
        .filter_map(|screen| {
            let url = workspace.desktopImageURLForScreen(&screen)?;
            Some((screen_id(&screen)?, PathBuf::from(url.path()?.to_string())))
        })
        .collect()
}

/// Sets each display's picture. With `only_listed`, displays without an entry are left alone;
/// otherwise they get the first picture.
fn set_pictures(mtm: MainThreadMarker, pictures: &Posters, only_listed: bool) -> Result<(), String> {
    let Some((_, first)) = pictures.first() else { return Ok(()) };
    let workspace = NSWorkspace::sharedWorkspace();
    let options = NSDictionary::new();
    let mut failures = Vec::new();
    for screen in NSScreen::screens(mtm).iter() {
        let id = screen_id(&screen);
        let listed = pictures.iter().find(|(screen_id, _)| Some(screen_id) == id.as_ref()).map(|(_, path)| path);
        let path: &Path = match listed {
            Some(path) => path,
            None if only_listed => continue,
            None => first,
        };
        let url = NSURL::fileURLWithPath(&NSString::from_str(&path.to_string_lossy()));
        if let Err(error) = unsafe { workspace.setDesktopImageURL_forScreen_options_error(&url, &screen, &options) } {
            failures.push(error.localizedDescription().to_string());
        }
    }
    if failures.is_empty() { Ok(()) } else { Err(failures.join("; ")) }
}

fn restart_wallpaper_agent() {
    let _ = std::process::Command::new("/usr/bin/killall").arg("WallpaperAgent").status();
}

/// Lock, unlock and the screen saver arrive as distributed notifications; sleep and wake come
/// from the workspace. All on the main queue.
fn observe(app: &AppHandle, sender: Sender<Event>) {
    let _ = app.run_on_main_thread(move || {
        let distributed = NSDistributedNotificationCenter::defaultCenter();
        for (name, event) in [
            ("com.apple.screenIsLocked", Event::Locked),
            ("com.apple.screenIsUnlocked", Event::Unlocked),
            ("com.apple.screensaver.didstart", Event::Sleep),
            ("com.apple.screensaver.didstop", Event::Wake),
        ] {
            listen(&distributed, name, event, sender.clone());
        }
        let workspace = NSWorkspace::sharedWorkspace().notificationCenter();
        for (name, event) in [
            ("NSWorkspaceWillSleepNotification", Event::Sleep),
            ("NSWorkspaceDidWakeNotification", Event::Wake),
            ("NSWorkspaceActiveSpaceDidChangeNotification", Event::SpaceChanged),
        ] {
            listen(&workspace, name, event, sender.clone());
        }
    });
}

fn listen(center: &NSNotificationCenter, name: &str, event: Event, sender: Sender<Event>) {
    let block = RcBlock::new(move |_: NonNull<NSNotification>| {
        let _ = sender.send(event.clone());
    });
    let token = unsafe {
        center.addObserverForName_object_queue_usingBlock(
            Some(&NSString::from_str(name)),
            None,
            Some(&NSOperationQueue::mainQueue()),
            &block,
        )
    };
    // The observers live as long as the app.
    std::mem::forget(token);
}
