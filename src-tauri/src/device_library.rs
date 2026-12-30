//! "On device": the songs in the folders the listener chose, read from the files themselves.
//!
//! Folders are walked for audio files; each file's tags, length, sound quality and cover are
//! read once and remembered (by size and time changed), so the next scan only reads what is new.
//! Nothing in the folders is ever written to. The page plays a file through the asset protocol,
//! which is opened only for the folders that hold songs.

use std::collections::{BTreeMap, HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::UNIX_EPOCH;

use lofty::config::{ParseOptions, ParsingMode};
use lofty::file::{AudioFile, TaggedFile, TaggedFileExt};
use lofty::picture::{MimeType, PictureType};
use lofty::probe::Probe;
use lofty::tag::{Accessor, ItemKey};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use tauri::{AppHandle, Emitter, Manager, State};

/// File types the app's player can open (which ones really play is up to the system's web view).
const AUDIO: &[&str] = &["mp3", "flac", "m4a", "m4b", "aac", "ogg", "oga", "opus", "wav", "wave", "aif", "aiff"];
/// Music files no web view plays: counted, so the page can say why they are missing.
const UNPLAYABLE: &[&str] = &["wma", "ape", "wv", "dsf", "dff", "mpc", "tak", "tta"];
const IMAGES: &[&str] = &["jpg", "jpeg", "png", "webp"];
/// Picture names that mean "the cover of everything in this folder", best first.
const FOLDER_COVERS: &[&str] = &["cover", "folder", "front", "album", "albumart", "artwork"];
/// Folders that never hold the listener's music, skipped when a big folder is chosen.
const SKIPPED_DIRS: &[&str] =
    &["node_modules", "appdata", "$recycle.bin", "system volume information", "windows", "program files", "program files (x86)"];
/// Folders the system shows as one file (app bundles, photo libraries, song projects).
const PACKAGES: &[&str] = &[
    "app", "bundle", "framework", "photoslibrary", "musiclibrary", "tvlibrary", "imovielibrary", "band", "logicx",
    "als", "fcpbundle", "aplibrary", "xcodeproj",
];
const MAX_DEPTH: usize = 24;
const MAX_SONGS: usize = 50_000;
/// In a whole-computer scan, shorter files with no artist are sounds, not songs.
const SHORT_SOUND_MS: u64 = 60_000;
const MAX_LYRICS_BYTES: u64 = 2_000_000;
const INDEX_VERSION: u32 = 1;
const PROGRESS_EVENT: &str = "device-library-progress";

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DeviceSong {
    /// "device:" and a hash of the path: the same file keeps its id from scan to scan.
    pub id: String,
    pub path: String,
    /// The folder the file is in.
    pub folder: String,
    pub title: String,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub album_artist: Option<String>,
    pub track: Option<u32>,
    pub disc: Option<u32>,
    pub year: Option<u32>,
    pub duration_ms: Option<u64>,
    pub sample_rate: Option<u32>,
    pub bit_depth: Option<u8>,
    /// The file's ending in capitals: "FLAC".
    pub format: String,
    pub bytes: u64,
    /// When the file came to this computer (seconds since 1970).
    pub added: u64,
    /// A picture file: saved beside the song, or taken out of its tags.
    pub cover: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DeviceFolder {
    pub path: String,
    pub name: String,
    /// It can be read now (false: a disk that isn't connected, a deleted folder, no permission).
    pub available: bool,
    /// The listener's whole home folder.
    pub whole_computer: bool,
}

#[derive(Debug, Clone, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DeviceView {
    pub folders: Vec<DeviceFolder>,
    pub songs: Vec<DeviceSong>,
    /// Music files in formats the player can't open.
    pub unplayable: usize,
    /// More songs than the app lists.
    pub cut_short: bool,
}

#[derive(Debug, Clone, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DeviceLyrics {
    /// Lyrics this app saved beside the song, as it saved them.
    pub saved: Option<String>,
    /// The words from a .lrc file or the song's own tags (timed or plain).
    pub text: Option<String>,
}

#[derive(Debug, Clone, Copy, Serialize)]
struct Progress {
    done: usize,
    total: usize,
}

/// The chosen folders; `None` until the listener changes them (then: the Music folder).
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
struct FolderChoice {
    folders: Option<Vec<PathBuf>>,
}

/// One file as last read.
#[derive(Debug, Clone, Serialize, Deserialize)]
struct Known {
    modified: u64,
    /// The cover taken out of its tags, a file in the covers folder.
    embedded: Option<String>,
    song: DeviceSong,
}

#[derive(Debug, Default, Serialize, Deserialize)]
struct Index {
    version: u32,
    files: BTreeMap<String, Known>,
}

#[derive(Default)]
struct Inner {
    index: Option<Index>,
    /// Folders the player may already read.
    allowed: HashSet<PathBuf>,
}

/// The library as last read, kept for the app's lifetime.
#[derive(Default)]
pub struct DeviceLibrary {
    inner: Mutex<Inner>,
    /// One scan at a time.
    scanning: Arc<Mutex<()>>,
}

fn locked<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    // A panic elsewhere leaves plain data behind: still usable.
    mutex.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

fn text(path: &Path) -> String {
    path.to_string_lossy().into_owned()
}

fn extension(path: &Path) -> String {
    path.extension().map(|e| e.to_string_lossy().to_lowercase()).unwrap_or_default()
}

fn stem(path: &Path) -> String {
    path.file_stem().map(|s| s.to_string_lossy().into_owned()).unwrap_or_default()
}

fn hash(bytes: &[u8]) -> String {
    Sha256::digest(bytes).iter().take(12).map(|byte| format!("{byte:02x}")).collect()
}

fn song_id(path: &str) -> String {
    format!("device:{}", hash(path.as_bytes()))
}

// ---------- The chosen folders ----------

fn choice_path(app: &AppHandle) -> Option<PathBuf> {
    app.path().app_config_dir().ok().map(|dir| dir.join("device-folders.json"))
}

fn chosen_folders(app: &AppHandle) -> Vec<PathBuf> {
    let saved = choice_path(app)
        .and_then(|path| std::fs::read_to_string(path).ok())
        .and_then(|text| serde_json::from_str::<FolderChoice>(&text).ok())
        .and_then(|choice| choice.folders);
    saved.unwrap_or_else(|| app.path().audio_dir().ok().filter(|dir| dir.is_dir()).into_iter().collect())
}

fn save_folders(app: &AppHandle, folders: Vec<PathBuf>) -> Result<(), String> {
    let path = choice_path(app).ok_or("Couldn't find the app's settings folder")?;
    let json = serde_json::to_vec_pretty(&FolderChoice { folders: Some(folders) }).map_err(|e| e.to_string())?;
    crate::fsutil::write_atomic(&path, &json, false).map_err(|e| e.to_string())
}

/// `folders` with `picked` added, each folder once.
fn with_folders(mut folders: Vec<PathBuf>, picked: Vec<PathBuf>) -> Vec<PathBuf> {
    for dir in picked {
        if dir.is_absolute() && !folders.contains(&dir) {
            folders.push(dir);
        }
    }
    folders
}

fn describe(folders: &[PathBuf], home: Option<&Path>) -> Vec<DeviceFolder> {
    folders
        .iter()
        .map(|dir| DeviceFolder {
            path: text(dir),
            name: dir.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_else(|| text(dir)),
            available: std::fs::read_dir(dir).is_ok(),
            whole_computer: home == Some(dir.as_path()),
        })
        .collect()
}

// ---------- Finding the files ----------

/// A music file on disk and what lies beside it.
#[derive(Debug, Clone)]
struct Found {
    path: PathBuf,
    bytes: u64,
    modified: u64,
    added: u64,
    /// A picture with the song's own name.
    own_cover: Option<PathBuf>,
    /// The folder's cover.
    folder_cover: Option<PathBuf>,
    /// Found by scanning the whole home folder, where short sounds are left out.
    wide: bool,
}

#[derive(Debug, Default)]
struct Walk {
    files: Vec<Found>,
    seen: HashSet<PathBuf>,
    unplayable: usize,
    cut_short: bool,
}

fn seconds(time: std::io::Result<std::time::SystemTime>) -> Option<u64> {
    time.ok()?.duration_since(UNIX_EPOCH).ok().map(|d| d.as_secs())
}

fn is_skipped_dir(path: &Path) -> bool {
    let name = path.file_name().map(|n| n.to_string_lossy().to_lowercase()).unwrap_or_default();
    name.starts_with('.') || SKIPPED_DIRS.contains(&name.as_str()) || PACKAGES.contains(&extension(path).as_str())
}

/// The best "cover of this folder" among its pictures; a lone picture counts as one.
fn folder_cover(images: &[PathBuf]) -> Option<PathBuf> {
    FOLDER_COVERS
        .iter()
        .find_map(|name| images.iter().find(|image| stem(image).eq_ignore_ascii_case(name)))
        .cloned()
}

fn walk(dir: &Path, depth: usize, wide: bool, out: &mut Walk) {
    if depth > MAX_DEPTH || out.cut_short {
        return;
    }
    let Ok(entries) = std::fs::read_dir(dir) else { return };
    let (mut songs, mut images, mut dirs) = (Vec::new(), Vec::new(), Vec::new());
    for entry in entries.flatten() {
        let path = entry.path();
        if entry.file_name().to_string_lossy().starts_with('.') {
            continue;
        }
        let Ok(kind) = entry.file_type() else { continue };
        if kind.is_dir() {
            // Links to folders are not followed (kind is the link's own), so there are no loops.
            // The home folder's own Library holds the system's files, not music.
            let system = wide && depth == 0 && entry.file_name() == "Library";
            if !system && !is_skipped_dir(&path) {
                dirs.push(path);
            }
            continue;
        }
        let ending = extension(&path);
        if AUDIO.contains(&ending.as_str()) {
            songs.push(path);
        } else if IMAGES.contains(&ending.as_str()) {
            images.push(path);
        } else if UNPLAYABLE.contains(&ending.as_str()) {
            out.unplayable += 1;
        }
    }
    songs.sort();
    images.sort();
    dirs.sort();
    let shared = folder_cover(&images);
    for path in songs {
        let Ok(meta) = std::fs::metadata(&path) else { continue };
        if !meta.is_file() || meta.len() == 0 || !out.seen.insert(path.clone()) {
            continue;
        }
        if out.files.len() >= MAX_SONGS {
            out.cut_short = true;
            return;
        }
        let modified = seconds(meta.modified()).unwrap_or(0);
        let name = stem(&path);
        out.files.push(Found {
            own_cover: images.iter().find(|image| stem(image) == name).cloned(),
            folder_cover: shared.clone(),
            bytes: meta.len(),
            modified,
            added: seconds(meta.created()).unwrap_or(modified),
            path,
            wide,
        });
    }
    for sub in dirs {
        walk(&sub, depth + 1, wide, out);
    }
}

fn find_files(folders: &[PathBuf], home: Option<&Path>) -> Walk {
    let mut out = Walk::default();
    // The whole home folder last: a folder chosen by itself keeps even its short files.
    let (wide, exact): (Vec<_>, Vec<_>) = folders.iter().partition(|dir| home == Some(dir.as_path()));
    for dir in exact {
        walk(dir, 0, false, &mut out);
    }
    for dir in wide {
        walk(dir, 0, true, &mut out);
    }
    out
}

// ---------- Reading a file ----------

/// Title and artist from a file's name: "03 - Artist - Title", "03. Title" or "Title".
fn from_name(name: &str) -> (String, Option<String>) {
    let mut rest = name.trim();
    let digits = rest.chars().take_while(char::is_ascii_digit).count();
    if (1..=3).contains(&digits) {
        let after = rest[digits..].trim_start();
        let cut = after.trim_start_matches(['.', '-', '_', ')']).trim_start();
        // "7 rings" and "99 Problems" keep their number: only "03." and "03 -" are track numbers.
        if cut.len() < after.len() && !cut.is_empty() {
            rest = cut;
        }
    }
    match rest.split_once(" - ") {
        Some((artist, title)) if !artist.trim().is_empty() && !title.trim().is_empty() => {
            (title.trim().to_string(), Some(artist.trim().to_string()))
        }
        _ => (rest.replace('_', " ").trim().to_string(), None),
    }
}

fn open(path: &Path) -> Option<TaggedFile> {
    // A damaged file must not stop the scan, whatever the reader does with it.
    std::panic::catch_unwind(|| {
        let options = ParseOptions::new().parsing_mode(ParsingMode::Relaxed);
        Probe::open(path).ok()?.options(options).guess_file_type().ok()?.read().ok()
    })
    .ok()
    .flatten()
}

fn clean(value: &str) -> Option<String> {
    let value = value.trim_matches(|c: char| c.is_whitespace() || c == '\0');
    (!value.is_empty()).then(|| value.to_string())
}

/// The first tag in the file that has a value.
fn first<T>(file: &TaggedFile, read: impl Fn(&lofty::tag::Tag) -> Option<T>) -> Option<T> {
    file.primary_tag().and_then(&read).or_else(|| file.tags().iter().find_map(read))
}

/// Writes the cover in the tags to the covers folder, once per picture; its path.
fn keep_cover(file: &TaggedFile, covers: &Path) -> Option<String> {
    let picture = first(file, |tag| {
        let pictures = tag.pictures();
        pictures.iter().find(|p| p.pic_type() == PictureType::CoverFront).or_else(|| pictures.first()).cloned()
    })?;
    let data = picture.data();
    if data.is_empty() {
        return None;
    }
    let ending = match picture.mime_type() {
        Some(MimeType::Png) => "png",
        _ if data.starts_with(b"\x89PNG") => "png",
        _ if data.starts_with(b"RIFF") => "webp",
        _ => "jpg",
    };
    let path = covers.join(format!("{}.{ending}", hash(data)));
    if !path.is_file() {
        crate::fsutil::write_atomic(&path, data, false).ok()?;
    }
    Some(text(&path))
}

/// The song in a file; None for a short sound found in a whole-computer scan.
fn read_song(found: &Found, covers: &Path) -> Option<Known> {
    let path = text(&found.path);
    let file = open(&found.path);
    let (name_title, name_artist) = from_name(&stem(&found.path));
    let string = |key: ItemKey| {
        file.as_ref().and_then(|file| {
            first(file, |tag| {
                let values: Vec<String> = tag.get_strings(&key).filter_map(clean).collect();
                (!values.is_empty()).then(|| values.join(", "))
            })
        })
    };
    let title = string(ItemKey::TrackTitle);
    let tagged_artist = string(ItemKey::TrackArtist);
    // The name's artist only counts when the tags say nothing at all about the song.
    let artist = tagged_artist.or_else(|| if title.is_none() { name_artist.clone() } else { None });
    let title = title.unwrap_or(name_title);
    let properties = file.as_ref().map(|file| file.properties());
    let duration_ms = properties.map(|p| p.duration().as_millis() as u64).filter(|ms| *ms > 0);
    if found.wide && artist.is_none() && duration_ms.is_none_or(|ms| ms < SHORT_SOUND_MS) {
        return None;
    }
    let number = |read: fn(&lofty::tag::Tag) -> Option<u32>| {
        file.as_ref().and_then(|file| first(file, read)).filter(|n| *n > 0)
    };
    Some(Known {
        modified: found.modified,
        embedded: file.as_ref().and_then(|file| keep_cover(file, covers)),
        song: DeviceSong {
            id: song_id(&path),
            folder: found.path.parent().map(text).unwrap_or_default(),
            title: if title.is_empty() { stem(&found.path) } else { title },
            artist,
            album: string(ItemKey::AlbumTitle),
            album_artist: string(ItemKey::AlbumArtist),
            track: number(|tag| tag.track()),
            disc: number(|tag| tag.disk()),
            year: number(|tag| tag.year()),
            duration_ms,
            sample_rate: properties.and_then(|p| p.sample_rate()).filter(|rate| *rate > 0),
            bit_depth: properties.and_then(|p| p.bit_depth()).filter(|bits| *bits > 0),
            format: extension(&found.path).to_uppercase(),
            bytes: found.bytes,
            added: found.added,
            cover: None,
            path,
        },
    })
}

/// Reads every file not already known, a few at a time. `None` entries are short sounds.
fn read_all(files: &[Found], known: &BTreeMap<String, Known>, covers: &Path, progress: &(dyn Fn(usize, usize) + Sync)) -> Vec<Known> {
    let total = files.len();
    let (next, done) = (AtomicUsize::new(0), AtomicUsize::new(0));
    let results: Mutex<HashMap<usize, Known>> = Mutex::new(HashMap::with_capacity(total));
    let workers = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(2).clamp(1, 4);
    std::thread::scope(|scope| {
        for _ in 0..workers {
            scope.spawn(|| {
                loop {
                    let i = next.fetch_add(1, Ordering::Relaxed);
                    let Some(found) = files.get(i) else { break };
                    let same = known.get(&text(&found.path)).filter(|old| {
                        old.modified == found.modified
                            && old.song.bytes == found.bytes
                            && old.embedded.as_ref().is_none_or(|cover| Path::new(cover).is_file())
                    });
                    let song = same.cloned().or_else(|| read_song(found, covers));
                    if let Some(mut song) = song {
                        // Pictures beside the song can come and go without the song changing.
                        song.song.cover = found
                            .own_cover
                            .as_deref()
                            .map(text)
                            .or_else(|| song.embedded.clone())
                            .or_else(|| found.folder_cover.as_deref().map(text));
                        song.song.added = found.added;
                        locked(&results).insert(i, song);
                    }
                    let finished = done.fetch_add(1, Ordering::Relaxed) + 1;
                    if finished == total || finished % 25 == 0 {
                        progress(finished, total);
                    }
                }
            });
        }
    });
    let mut results = results.into_inner().unwrap_or_else(|poisoned| poisoned.into_inner());
    (0..total).filter_map(|i| results.remove(&i)).collect()
}

// ---------- The index on disk ----------

fn cache_dir(app: &AppHandle) -> Result<PathBuf, String> {
    app.path().app_cache_dir().map(|dir| dir.join("device-library")).map_err(|e| e.to_string())
}

fn read_index(dir: &Path) -> Index {
    std::fs::read(dir.join("index.json"))
        .ok()
        .and_then(|bytes| serde_json::from_slice::<Index>(&bytes).ok())
        .filter(|index| index.version == INDEX_VERSION)
        .unwrap_or_default()
}

fn write_index(dir: &Path, index: &Index) {
    let saved = serde_json::to_vec(index)
        .map_err(|e| e.to_string())
        .and_then(|json| crate::fsutil::write_atomic(&dir.join("index.json"), &json, false).map_err(|e| e.to_string()));
    if let Err(error) = saved {
        log::warn!("Couldn't save the On device list: {error}");
    }
}

/// Deletes covers no song uses any more.
fn drop_unused_covers(covers: &Path, index: &Index) {
    let used: HashSet<&str> = index.files.values().filter_map(|known| known.embedded.as_deref()).collect();
    for entry in std::fs::read_dir(covers).into_iter().flatten().flatten() {
        let path = entry.path();
        if IMAGES.contains(&extension(&path).as_str()) && !used.contains(text(&path).as_str()) {
            let _ = std::fs::remove_file(path);
        }
    }
}

/// Scans `folders` into a new index. Songs on a disk that isn't connected stay known, so they
/// are back at once when it is.
fn scan_into(
    old: &BTreeMap<String, Known>,
    folders: &[PathBuf],
    home: Option<&Path>,
    covers: &Path,
    progress: &(dyn Fn(usize, usize) + Sync),
) -> (Index, usize, bool) {
    let found = find_files(folders, home);
    let songs = read_all(&found.files, old, covers, progress);
    let away: Vec<&PathBuf> = folders.iter().filter(|dir| std::fs::read_dir(dir).is_err()).collect();
    let mut files: BTreeMap<String, Known> = old
        .iter()
        .filter(|(path, _)| away.iter().any(|dir| Path::new(path).starts_with(dir)))
        .map(|(path, known)| (path.clone(), known.clone()))
        .collect();
    files.extend(songs.into_iter().map(|known| (known.song.path.clone(), known)));
    (Index { version: INDEX_VERSION, files }, found.unplayable, found.cut_short)
}

/// The known songs that are in one of `folders` that can be read now.
fn songs_in(index: &Index, folders: &[DeviceFolder]) -> Vec<DeviceSong> {
    let roots: Vec<&Path> = folders.iter().filter(|f| f.available).map(|f| Path::new(&f.path)).collect();
    index
        .files
        .values()
        .filter(|known| roots.iter().any(|root| Path::new(&known.song.path).starts_with(root)))
        .map(|known| known.song.clone())
        .collect()
}

/// Lets the player read the folders these songs are in (each by itself, not what is below it).
fn allow_songs(app: &AppHandle, inner: &mut Inner, songs: &[DeviceSong], covers: &Path) {
    let scope = app.asset_protocol_scope();
    let dirs = songs.iter().map(|song| PathBuf::from(&song.folder)).chain([covers.to_path_buf()]);
    for dir in dirs {
        if !inner.allowed.contains(&dir) && scope.allow_directory(&dir, false).is_ok() {
            inner.allowed.insert(dir);
        }
    }
}

/// At launch: the song from last time may be one of these, and its cover is shown at once.
pub fn open_at_launch(app: &AppHandle) {
    if let Ok(dir) = cache_dir(app) {
        let _ = app.asset_protocol_scope().allow_directory(dir.join("covers"), false);
    }
    let app = app.clone();
    std::thread::spawn(move || {
        let _ = view(&app, 0, false);
    });
}

fn view(app: &AppHandle, unplayable: usize, cut_short: bool) -> Result<DeviceView, String> {
    let dir = cache_dir(app)?;
    let folders = describe(&chosen_folders(app), app.path().home_dir().ok().as_deref());
    let library = app.state::<DeviceLibrary>();
    let mut inner = locked(&library.inner);
    let songs = songs_in(inner.index.get_or_insert_with(|| read_index(&dir)), &folders);
    allow_songs(app, &mut inner, &songs, &dir.join("covers"));
    Ok(DeviceView { folders, songs, unplayable, cut_short })
}

fn scan(app: &AppHandle) -> Result<DeviceView, String> {
    let library = app.state::<DeviceLibrary>();
    let gate = library.scanning.clone();
    let _one_at_a_time = locked(&gate);
    let dir = cache_dir(app)?;
    let covers = dir.join("covers");
    let old = {
        let mut inner = locked(&library.inner);
        inner.index.get_or_insert_with(|| read_index(&dir)).files.clone()
    };
    let progress = |done: usize, total: usize| {
        let _ = app.emit(PROGRESS_EVENT, Progress { done, total });
    };
    let home = app.path().home_dir().ok();
    let (index, unplayable, cut_short) = scan_into(&old, &chosen_folders(app), home.as_deref(), &covers, &progress);
    write_index(&dir, &index);
    drop_unused_covers(&covers, &index);
    locked(&library.inner).index = Some(index);
    view(app, unplayable, cut_short)
}

async fn off_main<T: Send + 'static>(work: impl FnOnce() -> Result<T, String> + Send + 'static) -> Result<T, String> {
    tauri::async_runtime::spawn_blocking(work).await.map_err(|e| e.to_string())?
}

// ---------- Lyrics ----------

fn read_small(path: &Path) -> Option<String> {
    let meta = std::fs::metadata(path).ok()?;
    if !meta.is_file() || meta.len() > MAX_LYRICS_BYTES {
        return None;
    }
    let bytes = std::fs::read(path).ok()?;
    clean(String::from_utf8_lossy(&bytes).trim_start_matches('\u{feff}'))
}

fn lyrics_for(path: &Path) -> DeviceLyrics {
    let saved = read_small(&path.with_extension("lyrics.json"));
    let beside = read_small(&path.with_extension("lrc")).or_else(|| read_small(&path.with_extension("LRC")));
    let text = beside.or_else(|| {
        let file = open(path)?;
        first(&file, |tag| tag.get_string(&ItemKey::Lyrics).and_then(clean))
    });
    DeviceLyrics { saved, text }
}

// ---------- Commands ----------

/// The songs as last scanned, at once (no reading of the folders).
#[tauri::command]
pub async fn device_library_load(app: AppHandle) -> Result<DeviceView, String> {
    off_main(move || view(&app, 0, false)).await
}

/// Looks through the chosen folders for new, changed and deleted songs.
#[tauri::command]
pub async fn device_library_scan(app: AppHandle) -> Result<DeviceView, String> {
    off_main(move || scan(&app)).await
}

/// Opens the system's folder picker (several can be picked); whether a folder was added.
#[tauri::command]
pub async fn device_library_add_folders(app: AppHandle) -> Result<bool, String> {
    use tauri_plugin_dialog::DialogExt;

    let (tx, rx) = tokio::sync::oneshot::channel();
    app.dialog().file().set_title("Choose folders with music").pick_folders(move |picked| {
        let _ = tx.send(picked);
    });
    let Some(picked) = rx.await.map_err(|_| "The folder picker closed unexpectedly".to_string())? else {
        return Ok(false);
    };
    let picked: Vec<PathBuf> = picked.into_iter().filter_map(|p| p.into_path().ok()).filter(|p| p.is_dir()).collect();
    let before = chosen_folders(&app);
    let after = with_folders(before.clone(), picked);
    if after == before {
        return Ok(false);
    }
    save_folders(&app, after)?;
    Ok(true)
}

/// Adds the listener's whole home folder: every song on this computer.
#[tauri::command]
pub async fn device_library_add_computer(app: AppHandle) -> Result<bool, String> {
    let home = app.path().home_dir().map_err(|e| e.to_string())?;
    let before = chosen_folders(&app);
    let after = with_folders(before.clone(), vec![home]);
    if after == before {
        return Ok(false);
    }
    save_folders(&app, after)?;
    Ok(true)
}

/// Stops listing a folder. The folder and its files are left alone.
#[tauri::command]
pub async fn device_library_remove_folder(app: AppHandle, path: String) -> Result<DeviceView, String> {
    let left = chosen_folders(&app).into_iter().filter(|dir| text(dir) != path).collect();
    save_folders(&app, left)?;
    off_main(move || view(&app, 0, false)).await
}

/// The lyrics that came with a song, by its id (a page can't ask for any other file).
#[tauri::command]
pub async fn device_library_lyrics(app: AppHandle, library: State<'_, DeviceLibrary>, id: String) -> Result<DeviceLyrics, String> {
    let dir = cache_dir(&app)?;
    let path = {
        let mut inner = locked(&library.inner);
        let index = inner.index.get_or_insert_with(|| read_index(&dir));
        index.files.values().find(|known| known.song.id == id).map(|known| PathBuf::from(&known.song.path))
    };
    match path {
        Some(path) => off_main(move || Ok(lyrics_for(&path))).await,
        None => Ok(DeviceLyrics::default()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use lofty::config::WriteOptions;
    use lofty::picture::Picture;
    use lofty::tag::{Tag, TagExt, TagType};

    struct Temp(PathBuf);
    impl Temp {
        fn new(name: &str) -> Self {
            let dir = std::env::temp_dir().join(format!("dot-device-{name}-{}", std::process::id()));
            let _ = std::fs::remove_dir_all(&dir);
            std::fs::create_dir_all(&dir).unwrap();
            Temp(dir)
        }
        fn file(&self, path: &str, bytes: &[u8]) -> PathBuf {
            let path = self.0.join(path);
            std::fs::create_dir_all(path.parent().unwrap()).unwrap();
            std::fs::write(&path, bytes).unwrap();
            path
        }
    }
    impl Drop for Temp {
        fn drop(&mut self) {
            let _ = std::fs::remove_dir_all(&self.0);
        }
    }

    /// Silence: 24-bit / 96 kHz stereo.
    fn wav(ms: u32) -> Vec<u8> {
        let (rate, block) = (96_000u32, 6u32);
        let data = rate / 1000 * ms * block;
        let mut out = Vec::new();
        out.extend(b"RIFF");
        out.extend((36 + data).to_le_bytes());
        out.extend(b"WAVEfmt ");
        out.extend(16u32.to_le_bytes());
        out.extend(1u16.to_le_bytes());
        out.extend(2u16.to_le_bytes());
        out.extend(rate.to_le_bytes());
        out.extend((rate * block).to_le_bytes());
        out.extend((block as u16).to_le_bytes());
        out.extend(24u16.to_le_bytes());
        out.extend(b"data");
        out.extend(data.to_le_bytes());
        out.resize(out.len() + data as usize, 0);
        out
    }

    fn tag(path: &Path, title: &str, cover: &[u8]) {
        let mut tag = Tag::new(TagType::Id3v2);
        tag.set_title(title.into());
        tag.set_artist("Asha".into());
        tag.set_album("Rivers".into());
        tag.set_track(3);
        tag.insert_text(ItemKey::AlbumArtist, "Asha & Friends".into());
        tag.insert_text(ItemKey::Lyrics, "[00:01.00]One line".into());
        tag.push_picture(Picture::new_unchecked(PictureType::CoverFront, Some(MimeType::Jpeg), None, cover.to_vec()));
        tag.save_to_path(path, WriteOptions::default()).unwrap();
    }

    fn scan_dirs(old: &Index, dirs: &[PathBuf], covers: &Path) -> Index {
        scan_into(&old.files, dirs, None, covers, &|_, _| {}).0
    }

    fn titles(index: &Index) -> Vec<&str> {
        index.files.values().map(|known| known.song.title.as_str()).collect()
    }

    #[test]
    fn names_give_a_title_and_an_artist() {
        let read = |name: &str| from_name(name);
        assert_eq!(read("03 - Asha - River"), ("River".into(), Some("Asha".into())));
        assert_eq!(read("03. River"), ("River".into(), None));
        assert_eq!(read("Asha - River"), ("River".into(), Some("Asha".into())));
        assert_eq!(read("99 Problems"), ("99 Problems".into(), None));
        assert_eq!(read("1999"), ("1999".into(), None));
        assert_eq!(read("my_song"), ("my song".into(), None));
    }

    #[test]
    fn reads_tags_quality_cover_and_lyrics() {
        let music = Temp::new("tags");
        let covers = Temp::new("tags-covers");
        let path = music.file("Asha/Rivers/a.wav", &wav(200));
        tag(&path, "First", b"picture one");
        let index = scan_dirs(&Index::default(), &[music.0.clone()], &covers.0);
        let song = &index.files.values().next().unwrap().song;
        assert_eq!((song.title.as_str(), song.artist.as_deref(), song.album.as_deref()), ("First", Some("Asha"), Some("Rivers")));
        assert_eq!(song.album_artist.as_deref(), Some("Asha & Friends"));
        assert_eq!((song.track, song.sample_rate, song.bit_depth), (Some(3), Some(96_000), Some(24)));
        assert_eq!((song.format.as_str(), song.duration_ms), ("WAV", Some(200)));
        assert!(song.id.starts_with("device:"));
        assert_eq!(std::fs::read(song.cover.as_ref().unwrap()).unwrap(), b"picture one");
        assert_eq!(lyrics_for(&path).text.as_deref(), Some("[00:01.00]One line"));
        // A .lrc beside the song wins over the tags.
        music.file("Asha/Rivers/a.lrc", b"[00:02.00]Beside");
        assert_eq!(lyrics_for(&path).text.as_deref(), Some("[00:02.00]Beside"));
    }

    #[test]
    fn skips_what_is_not_music_and_counts_what_cannot_play() {
        let music = Temp::new("skip");
        let covers = Temp::new("skip-covers");
        for path in ["ok.wav", ".hidden.wav", "._ok.wav", ".cache/a.wav", "node_modules/a.wav", "Photos.photoslibrary/a.wav"] {
            music.file(path, &wav(20));
        }
        music.file("empty.mp3", b"");
        music.file("old.wma", b"x");
        music.file("notes.txt", b"x");
        let (index, unplayable, cut) = scan_into(&BTreeMap::new(), &[music.0.clone()], None, &covers.0, &|_, _| {});
        assert_eq!(titles(&index), ["ok"]);
        assert_eq!((unplayable, cut), (1, false));
    }

    #[test]
    fn a_damaged_file_is_listed_by_its_name() {
        let music = Temp::new("damaged");
        let covers = Temp::new("damaged-covers");
        music.file("Asha - Broken.flac", b"not really a flac file");
        let index = scan_dirs(&Index::default(), &[music.0.clone()], &covers.0);
        let song = &index.files.values().next().unwrap().song;
        assert_eq!((song.title.as_str(), song.artist.as_deref(), song.sample_rate), ("Broken", Some("Asha"), None));
    }

    #[test]
    fn folders_inside_each_other_list_a_song_once() {
        let music = Temp::new("nested");
        let covers = Temp::new("nested-covers");
        music.file("in/a.wav", &wav(20));
        let index = scan_dirs(&Index::default(), &[music.0.clone(), music.0.join("in")], &covers.0);
        assert_eq!(titles(&index), ["a"]);
    }

    #[test]
    fn covers_beside_the_song_come_first_then_its_own_then_the_folders() {
        let music = Temp::new("covers");
        let covers = Temp::new("covers-covers");
        music.file("Cover.JPG", b"folder");
        music.file("a.wav", &wav(20));
        tag(&music.file("b.wav", &wav(20)), "b", b"inside");
        music.file("c.wav", &wav(20));
        music.file("c.png", b"own");
        let index = scan_dirs(&Index::default(), &[music.0.clone()], &covers.0);
        let read: Vec<Vec<u8>> =
            index.files.values().map(|known| std::fs::read(known.song.cover.as_ref().unwrap()).unwrap()).collect();
        assert_eq!(read, [b"folder".to_vec(), b"inside".to_vec(), b"own".to_vec()]);
    }

    #[test]
    fn a_second_scan_reads_only_changes_and_drops_deleted_songs() {
        let music = Temp::new("again");
        let covers = Temp::new("again-covers");
        let a = music.file("a.wav", &wav(20));
        tag(&a, "Old name", b"one");
        let b = music.file("b.wav", &wav(20));
        let mut index = scan_dirs(&Index::default(), &[music.0.clone()], &covers.0);
        // What is known is trusted while the file is the same.
        index.files.get_mut(&text(&a)).unwrap().song.title = "Remembered".into();
        std::fs::remove_file(b).unwrap();
        let index = scan_dirs(&index, &[music.0.clone()], &covers.0);
        assert_eq!(titles(&index), ["Remembered"]);
        tag(&a, "A much longer new name for the song", b"two");
        let index = scan_dirs(&index, &[music.0.clone()], &covers.0);
        assert_eq!(titles(&index), ["A much longer new name for the song"]);
        drop_unused_covers(&covers.0, &index);
        assert_eq!(std::fs::read_dir(&covers.0).unwrap().count(), 1);
    }

    #[test]
    fn songs_on_a_disk_that_is_away_are_kept_but_not_listed() {
        let music = Temp::new("away");
        let covers = Temp::new("away-covers");
        let disk = music.0.join("disk");
        music.file("disk/a.wav", &wav(20));
        let index = scan_dirs(&Index::default(), &[disk.clone()], &covers.0);
        std::fs::rename(&disk, music.0.join("gone")).unwrap();
        let index = scan_dirs(&index, &[disk.clone()], &covers.0);
        assert_eq!(index.files.len(), 1);
        assert!(songs_in(&index, &describe(&[disk.clone()], None)).is_empty());
        std::fs::rename(music.0.join("gone"), &disk).unwrap();
        assert_eq!(songs_in(&index, &describe(&[disk], None)).len(), 1);
    }

    #[test]
    fn a_whole_computer_scan_leaves_short_sounds_out() {
        let home = Temp::new("home");
        let covers = Temp::new("home-covers");
        home.file("Games/click.wav", &wav(20));
        tag(&home.file("Library/system.wav", &wav(20)), "System", b"x");
        tag(&home.file("Desktop/song.wav", &wav(20)), "Song", b"x");
        let (index, ..) = scan_into(&BTreeMap::new(), &[home.0.clone()], Some(&home.0), &covers.0, &|_, _| {});
        assert_eq!(titles(&index), ["Song"]);
    }

    #[test]
    fn a_folder_is_added_once() {
        let a = std::env::temp_dir().join("a");
        assert_eq!(with_folders(vec![a.clone()], vec![a.clone(), PathBuf::from("relative")]), [a]);
    }

    /// Prints what a real folder gives: DOT_DEVICE_DIR=~/Music cargo test real_folder -- --ignored --nocapture
    #[test]
    #[ignore = "needs a folder of your own"]
    fn real_folder() {
        let dir = PathBuf::from(std::env::var("DOT_DEVICE_DIR").unwrap());
        let covers = Temp::new("real-covers");
        let start = std::time::Instant::now();
        let index = scan_dirs(&Index::default(), &[dir.clone()], &covers.0);
        let first = start.elapsed();
        let index = scan_dirs(&index, &[dir], &covers.0);
        println!("{} songs, first {first:?}, both {:?}", index.files.len(), start.elapsed());
        for known in index.files.values().take(12) {
            let s = &known.song;
            println!("{} | {:?} | {:?} | {:?} {:?} {:?} | cover {}", s.title, s.artist, s.album, s.duration_ms, s.sample_rate, s.bit_depth, s.cover.is_some());
        }
    }
}
