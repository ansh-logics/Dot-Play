//! The poster images the page draws (JPEG), kept in the app's cache folder.
//!
//! Each poster is stored under a key the page derives from the song, the player style, the app
//! colours and the screen size, so a poster drawn once is never drawn or sent again: the page
//! asks which keys are missing, uploads only those, and then names the posters to show. The most
//! recently used `KEEP_CACHED` are kept. Deliveries can arrive out of order (commands run on a
//! thread pool), so each carries a sequence number and an older one is dropped.
#![cfg_attr(not(target_os = "macos"), allow(dead_code))]

use base64::Engine;
use serde::Deserialize;
use std::fs;
use std::io;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::SystemTime;

use super::state::Posters;

/// About 8 MB of posters: a few dozen songs on two displays.
pub const KEEP_CACHED: usize = 40;
const PREFIX: &str = "poster-";
const SUFFIX: &str = ".jpg";

/// A drawn poster to keep, as the page uploads it.
#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct StoredPoster {
    pub key: String,
    pub image_base64: String,
}

/// Which stored poster a display shows.
#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ScreenPoster {
    pub screen_id: String,
    pub key: String,
}

/// Lets only deliveries newer than the last accepted one through.
#[derive(Default)]
pub struct DeliveryGate(AtomicU64);

impl DeliveryGate {
    pub fn accept(&self, seq: u64) -> bool {
        self.0.fetch_max(seq, Ordering::SeqCst) < seq
    }
}

/// The file for `key`, if the key is plain lowercase hex (16 to 64 characters).
pub fn poster_path(dir: &Path, key: &str) -> Option<PathBuf> {
    let plain = (16..=64).contains(&key.len()) && key.bytes().all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b));
    plain.then(|| dir.join(format!("{PREFIX}{key}{SUFFIX}")))
}

/// The keys with no stored poster (a key that can't name a file counts as missing).
pub fn missing_posters(dir: &Path, keys: &[String]) -> Vec<String> {
    keys.iter().filter(|key| !poster_path(dir, key).is_some_and(|path| path.exists())).cloned().collect()
}

/// Stores uploaded posters (each written whole, then renamed into place) and trims the cache.
pub fn store_posters(dir: &Path, posters: &[StoredPoster]) -> io::Result<()> {
    fs::create_dir_all(dir)?;
    for poster in posters {
        let path = poster_path(dir, &poster.key)
            .ok_or_else(|| io::Error::new(io::ErrorKind::InvalidInput, "unexpected poster key"))?;
        let bytes = base64::engine::general_purpose::STANDARD
            .decode(&poster.image_base64)
            .map_err(|error| io::Error::new(io::ErrorKind::InvalidData, error))?;
        let partial = path.with_extension("part");
        fs::write(&partial, bytes)?;
        fs::rename(&partial, &path)?;
    }
    prune_cache(dir)
}

/// Marks posters as just used, so the cache keeps them.
pub fn touch_posters(dir: &Path, keys: &[String]) {
    for path in keys.iter().filter_map(|key| poster_path(dir, key)) {
        if let Ok(file) = fs::File::options().write(true).open(&path) {
            let _ = file.set_modified(SystemTime::now());
        }
    }
}

/// The stored posters for each display, marked as used. Fails if one is missing.
pub fn screen_posters(dir: &Path, posters: &[ScreenPoster]) -> io::Result<Posters> {
    let mut shown = Vec::with_capacity(posters.len());
    for poster in posters {
        let path = poster_path(dir, &poster.key)
            .filter(|path| path.exists())
            .ok_or_else(|| io::Error::new(io::ErrorKind::NotFound, "that poster isn't stored"))?;
        shown.push((poster.screen_id.clone(), path));
    }
    touch_posters(dir, &posters.iter().map(|poster| poster.key.clone()).collect::<Vec<_>>());
    Ok(shown)
}

/// Keeps the `KEEP_CACHED` most recently used posters.
pub fn prune_cache(dir: &Path) -> io::Result<()> {
    let mut posters: Vec<(SystemTime, String)> = fs::read_dir(dir)?
        .filter_map(|entry| {
            let entry = entry.ok()?;
            let name = entry.file_name().into_string().ok()?;
            if !(name.starts_with(PREFIX) && name.ends_with(SUFFIX)) {
                return None;
            }
            Some((entry.metadata().ok()?.modified().ok()?, name))
        })
        .collect();
    posters.sort();
    let surplus = posters.len().saturating_sub(KEEP_CACHED);
    for (_, name) in &posters[..surplus] {
        fs::remove_file(dir.join(name))?;
    }
    Ok(())
}

/// Whether `path` is one of our poster files (so the user hasn't picked a wallpaper of their own).
pub fn is_our_poster(dir: &Path, path: &Path) -> bool {
    let named_like_ours = path
        .file_name()
        .and_then(|name| name.to_str())
        .is_some_and(|name| name.starts_with(PREFIX) && name.ends_with(SUFFIX));
    named_like_ours && path.parent() == Some(dir)
}

#[cfg(test)]
mod tests {
    use super::*;
    use base64::Engine;
    use std::time::UNIX_EPOCH;

    fn fresh_dir(name: &str) -> PathBuf {
        let nanos = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        std::env::temp_dir().join(format!("dot-posters-{name}-{}-{nanos}", std::process::id()))
    }

    fn stored(key: &str, text: &str) -> StoredPoster {
        StoredPoster {
            key: key.to_string(),
            image_base64: base64::engine::general_purpose::STANDARD.encode(text),
        }
    }

    #[test]
    fn a_stored_poster_is_found_again_by_its_key() {
        let dir = fresh_dir("store");
        let key = "0123456789abcdef0123456789abcdef";
        assert_eq!(missing_posters(&dir, &[key.to_string()]), vec![key.to_string()]);

        store_posters(&dir, &[stored(key, "jpeg")]).unwrap();

        assert!(missing_posters(&dir, &[key.to_string()]).is_empty());
        assert_eq!(fs::read_to_string(poster_path(&dir, key).unwrap()).unwrap(), "jpeg");
    }

    #[test]
    fn only_plain_hex_keys_name_a_file() {
        let dir = fresh_dir("keys");
        assert!(poster_path(&dir, "../../etc/passwd").is_none());
        assert!(poster_path(&dir, "ABCDEF0123456789").is_none());
        assert!(poster_path(&dir, "abc").is_none());
        assert!(store_posters(&dir, &[stored("not hex!", "x")]).is_err());
        assert!(missing_posters(&dir, &["zz".to_string()]).contains(&"zz".to_string()));
    }

    #[test]
    fn the_cache_keeps_the_most_recently_used_posters() {
        let dir = fresh_dir("lru");
        let keys: Vec<String> = (0..(KEEP_CACHED + 3)).map(|i| format!("{i:032x}")).collect();
        for key in &keys[..KEEP_CACHED] {
            store_posters(&dir, &[stored(key, "x")]).unwrap();
        }
        // Using the oldest poster keeps it when three more arrive.
        touch_posters(&dir, &[keys[0].clone()]);
        for key in &keys[KEEP_CACHED..] {
            store_posters(&dir, &[stored(key, "x")]).unwrap();
        }

        let left = fs::read_dir(&dir).unwrap().count();
        assert_eq!(left, KEEP_CACHED);
        assert!(missing_posters(&dir, &[keys[0].clone()]).is_empty());
        assert!(!missing_posters(&dir, &[keys[1].clone()]).is_empty());
    }

    #[test]
    fn showing_needs_every_poster_stored() {
        let dir = fresh_dir("show");
        let key = "00000000000000000000000000000001";
        store_posters(&dir, &[stored(key, "x")]).unwrap();
        let ok = screen_posters(&dir, &[ScreenPoster { screen_id: "1".into(), key: key.into() }]).unwrap();
        assert_eq!(ok, vec![("1".to_string(), poster_path(&dir, key).unwrap())]);
        let missing = ScreenPoster { screen_id: "2".into(), key: "00000000000000000000000000000002".into() };
        assert!(screen_posters(&dir, &[missing]).is_err());
    }

    #[test]
    fn an_older_delivery_never_replaces_a_newer_one() {
        let gate = DeliveryGate::default();
        assert!(gate.accept(20));
        assert!(!gate.accept(10));
        assert!(!gate.accept(20));
        assert!(gate.accept(21));
    }

    #[test]
    fn recognises_our_own_posters() {
        let dir = fresh_dir("ours");
        let key = "00000000000000000000000000000005";
        store_posters(&dir, &[stored(key, "a")]).unwrap();
        assert!(is_our_poster(&dir, &poster_path(&dir, key).unwrap()));
        assert!(!is_our_poster(&dir, Path::new("/System/Library/CoreServices/DefaultDesktop.heic")));
        assert!(!is_our_poster(&dir, &dir.join("../poster-00000000000000000000000000000005.jpg")));
    }
}
