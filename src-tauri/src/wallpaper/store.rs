//! Backs up and restores macOS's own wallpaper settings, so a song poster can be shown and the
//! user's wallpaper, moving aerials included, comes back exactly.
//!
//! The settings live in `Index.plist` and `Index_v2.plist` in macOS's wallpaper store. Setting
//! the old picture back through `NSWorkspace` would turn an aerial into a still picture (macOS
//! reports aerials as `DefaultDesktop.heic`), so the files themselves are copied. A marker file
//! says a poster is showing, so a crash can be undone at the next launch and a second backup can
//! never save a poster over the user's real wallpaper.
#![cfg_attr(not(target_os = "macos"), allow(dead_code))]

use std::fs;
use std::io;
use std::path::PathBuf;

const STORE_FILES: [&str; 2] = ["Index.plist", "Index_v2.plist"];
const MARKER: &str = "poster-showing";

pub struct Store {
    /// macOS's wallpaper store.
    pub system_dir: PathBuf,
    /// The app's copy of it.
    pub backup_dir: PathBuf,
}

#[derive(Debug, PartialEq, Eq)]
pub enum RestoreOutcome {
    /// The saved settings were copied back.
    Exact,
    /// There was no backup to restore.
    NothingBackedUp,
}

impl Store {
    /// The store of the user running the app, backed up into `backup_dir`.
    pub fn for_user(backup_dir: PathBuf) -> Option<Self> {
        let home = std::env::var_os("HOME")?;
        let system_dir =
            PathBuf::from(home).join("Library/Application Support/com.apple.wallpaper/Store");
        Some(Store { system_dir, backup_dir })
    }

    /// Whether a poster may be showing (a backup was taken and not yet restored or forgotten).
    pub fn marker_present(&self) -> bool {
        self.backup_dir.join(MARKER).exists()
    }

    /// Saves the user's wallpaper settings and marks a poster as showing. Refuses while a
    /// poster is already marked, so the saved copy is always the user's own wallpaper.
    pub fn backup(&self) -> io::Result<()> {
        self.prepare()?;
        fs::write(self.backup_dir.join(MARKER), b"")
    }

    /// Saves the user's wallpaper settings ahead of time, without marking a poster as showing, so
    /// the moment of locking only has to swap the picture. Refuses while a poster is marked.
    pub fn prepare(&self) -> io::Result<()> {
        if self.marker_present() {
            return Err(io::Error::new(io::ErrorKind::AlreadyExists, "a poster is already showing"));
        }
        fs::create_dir_all(&self.backup_dir)?;
        let mut copied = 0;
        for name in STORE_FILES {
            let from = self.system_dir.join(name);
            let to = self.backup_dir.join(name);
            if from.exists() {
                fs::copy(&from, &to)?;
                copied += 1;
            } else {
                remove_if_present(&to)?;
            }
        }
        if copied == 0 {
            return Err(io::Error::new(io::ErrorKind::NotFound, "macOS's wallpaper settings weren't found"));
        }
        Ok(())
    }

    /// Whether the saved settings are byte for byte what macOS has now (the user hasn't changed
    /// their wallpaper since the backup was taken).
    pub fn backup_matches_system(&self) -> bool {
        self.has_backup()
            && STORE_FILES.iter().all(|name| {
                match (fs::read(self.system_dir.join(name)), fs::read(self.backup_dir.join(name))) {
                    (Ok(system), Ok(saved)) => system == saved,
                    (Err(a), Err(b)) => a.kind() == io::ErrorKind::NotFound && b.kind() == io::ErrorKind::NotFound,
                    _ => false,
                }
            })
    }

    /// Whether macOS's saved settings contain `needle` (an address of one of our posters), on any
    /// Space or display.
    pub fn system_mentions(&self, needle: &[u8]) -> bool {
        !needle.is_empty()
            && STORE_FILES.iter().any(|name| {
                fs::read(self.system_dir.join(name))
                    .map(|bytes| bytes.windows(needle.len()).any(|window| window == needle))
                    .unwrap_or(false)
            })
    }

    /// Copies the saved settings back. `restart` restarts macOS's wallpaper helper; it runs
    /// before the copy (so the helper can't write over it) and after (so it reads the copy).
    pub fn restore(&self, restart: &dyn Fn()) -> io::Result<RestoreOutcome> {
        let saved: Vec<&str> =
            STORE_FILES.into_iter().filter(|name| self.backup_dir.join(name).exists()).collect();
        if saved.is_empty() {
            remove_if_present(&self.backup_dir.join(MARKER))?;
            return Ok(RestoreOutcome::NothingBackedUp);
        }
        restart();
        for name in saved {
            fs::copy(self.backup_dir.join(name), self.system_dir.join(name))?;
        }
        restart();
        remove_if_present(&self.backup_dir.join(MARKER))?;
        Ok(RestoreOutcome::Exact)
    }

    /// Clears the marker without restoring. The backup files stay: they are always the user's
    /// own wallpaper (a backup is only taken while no poster shows), so a poster stuck later can
    /// still be undone with them.
    pub fn forget(&self) -> io::Result<()> {
        remove_if_present(&self.backup_dir.join(MARKER))
    }

    /// Whether a backup of the user's wallpaper exists.
    pub fn has_backup(&self) -> bool {
        STORE_FILES.iter().any(|name| self.backup_dir.join(name).exists())
    }

    /// Marks a poster as showing with the existing backup (after the marker was lost).
    pub fn mark_showing(&self) -> io::Result<()> {
        fs::create_dir_all(&self.backup_dir)?;
        fs::write(self.backup_dir.join(MARKER), b"")
    }
}

fn remove_if_present(path: &PathBuf) -> io::Result<()> {
    match fs::remove_file(path) {
        Err(error) if error.kind() != io::ErrorKind::NotFound => Err(error),
        _ => Ok(()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::Cell;
    use std::path::PathBuf;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn fresh(name: &str) -> Store {
        let nanos = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        let root = std::env::temp_dir().join(format!("dot-wallpaper-{name}-{}-{nanos}", std::process::id()));
        let store = Store { system_dir: root.join("system"), backup_dir: root.join("backup") };
        fs::create_dir_all(&store.system_dir).unwrap();
        store
    }

    fn write(dir: &PathBuf, name: &str, text: &str) {
        fs::write(dir.join(name), text).unwrap();
    }

    fn read(dir: &PathBuf, name: &str) -> String {
        fs::read_to_string(dir.join(name)).unwrap()
    }

    #[test]
    fn backup_then_restore_round_trips() {
        let store = fresh("round-trip");
        write(&store.system_dir, "Index.plist", "aerial");
        write(&store.system_dir, "Index_v2.plist", "aerial-v2");
        store.backup().unwrap();
        assert!(store.marker_present());
        write(&store.system_dir, "Index.plist", "poster");
        write(&store.system_dir, "Index_v2.plist", "poster-v2");

        let restarts = Cell::new(0);
        let outcome = store.restore(&|| restarts.set(restarts.get() + 1)).unwrap();

        assert_eq!(outcome, RestoreOutcome::Exact);
        assert_eq!(read(&store.system_dir, "Index.plist"), "aerial");
        assert_eq!(read(&store.system_dir, "Index_v2.plist"), "aerial-v2");
        assert!(!store.marker_present());
        assert_eq!(restarts.get(), 2);
    }

    #[test]
    fn backup_refuses_when_marker_present() {
        let store = fresh("marker");
        write(&store.system_dir, "Index.plist", "aerial");
        store.backup().unwrap();
        write(&store.system_dir, "Index.plist", "poster");

        let error = store.backup().unwrap_err();

        assert_eq!(error.kind(), io::ErrorKind::AlreadyExists);
        assert_eq!(read(&store.backup_dir, "Index.plist"), "aerial");
    }

    #[test]
    fn restore_without_backup_reports_nothing() {
        let store = fresh("nothing");
        write(&store.system_dir, "Index.plist", "aerial");

        let restarts = Cell::new(0);
        let outcome = store.restore(&|| restarts.set(restarts.get() + 1)).unwrap();

        assert_eq!(outcome, RestoreOutcome::NothingBackedUp);
        assert_eq!(read(&store.system_dir, "Index.plist"), "aerial");
        assert_eq!(restarts.get(), 0);
    }

    #[test]
    fn forget_removes_the_marker_but_keeps_the_backup() {
        let store = fresh("forget");
        write(&store.system_dir, "Index.plist", "aerial");
        store.backup().unwrap();

        store.forget().unwrap();

        assert!(!store.marker_present());
        assert!(store.has_backup());
        assert_eq!(read(&store.backup_dir, "Index.plist"), "aerial");
    }

    #[test]
    fn marking_reuses_the_backup_without_copying_anything() {
        let store = fresh("mark");
        write(&store.system_dir, "Index.plist", "aerial");
        store.backup().unwrap();
        store.forget().unwrap();
        write(&store.system_dir, "Index.plist", "poster");

        store.mark_showing().unwrap();

        assert!(store.marker_present());
        assert_eq!(read(&store.backup_dir, "Index.plist"), "aerial");
    }

    #[test]
    fn a_backup_prepared_ahead_is_current_until_the_wallpaper_changes() {
        let store = fresh("prepare");
        write(&store.system_dir, "Index.plist", "aerial");
        write(&store.system_dir, "Index_v2.plist", "aerial-v2");

        store.prepare().unwrap();

        assert!(!store.marker_present());
        assert!(store.backup_matches_system());
        write(&store.system_dir, "Index.plist", "another aerial");
        assert!(!store.backup_matches_system());
    }

    #[test]
    fn preparing_never_touches_a_backup_in_use() {
        let store = fresh("prepare-in-use");
        write(&store.system_dir, "Index.plist", "aerial");
        store.backup().unwrap();
        write(&store.system_dir, "Index.plist", "poster");

        assert_eq!(store.prepare().unwrap_err().kind(), io::ErrorKind::AlreadyExists);
        assert_eq!(read(&store.backup_dir, "Index.plist"), "aerial");
    }

    #[test]
    fn a_file_missing_on_one_side_means_the_backup_is_not_current() {
        let store = fresh("prepare-missing");
        write(&store.system_dir, "Index.plist", "aerial");
        store.prepare().unwrap();
        write(&store.system_dir, "Index_v2.plist", "new");
        assert!(!store.backup_matches_system());
    }

    #[test]
    fn a_fresh_store_has_no_backup() {
        assert!(!fresh("none").has_backup());
    }

    #[test]
    fn backup_without_store_files_fails_and_leaves_no_marker() {
        let store = fresh("empty");

        let error = store.backup().unwrap_err();

        assert_eq!(error.kind(), io::ErrorKind::NotFound);
        assert!(!store.marker_present());
    }

    #[test]
    fn a_file_gone_from_the_system_is_dropped_from_a_new_backup() {
        let store = fresh("stale");
        write(&store.system_dir, "Index.plist", "aerial");
        write(&store.system_dir, "Index_v2.plist", "aerial-v2");
        store.backup().unwrap();
        store.forget().unwrap();
        fs::write(store.backup_dir.join("Index_v2.plist"), "stale").unwrap();
        fs::remove_file(store.system_dir.join("Index_v2.plist")).unwrap();

        store.backup().unwrap();

        assert!(!store.backup_dir.join("Index_v2.plist").exists());
    }

    #[test]
    fn finds_a_poster_address_in_the_system_settings() {
        let store = fresh("mentions");
        write(&store.system_dir, "Index.plist", "bplist..file:///cache/wallpaper/poster-abc.jpg..");
        assert!(store.system_mentions(b"wallpaper/poster-"));
        assert!(!store.system_mentions(b"other/poster-"));
        assert!(!store.system_mentions(b""));
    }
}
