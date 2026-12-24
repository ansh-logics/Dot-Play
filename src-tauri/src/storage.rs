//! Free space on the disk that holds the downloads folder, for the Downloads page.

use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};
use tauri::{AppHandle, Manager};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DiskSpace {
    /// Bytes this user can still write.
    pub available_bytes: u64,
    /// The disk's whole size.
    pub total_bytes: u64,
}

/// The app's own downloads folder: Music, else Downloads, else app data, then "dot-music".
pub(crate) fn default_downloads_folder(app: &AppHandle) -> Option<PathBuf> {
    let paths = app.path();
    paths
        .audio_dir()
        .or_else(|_| paths.download_dir())
        .or_else(|_| paths.app_data_dir())
        .ok()
        .map(|base| base.join("dot-music"))
}

/// The listener's folder choice: the one new downloads go to, and every earlier choice (songs
/// saved there still play and can still be deleted).
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
struct FolderSetting {
    current: Option<PathBuf>,
    #[serde(default)]
    previous: Vec<PathBuf>,
}

const FOLDER_SETTING_FILE: &str = "download_folder.json";

fn folder_setting_path(app: &AppHandle) -> Option<PathBuf> {
    app.path().app_config_dir().ok().map(|dir| dir.join(FOLDER_SETTING_FILE))
}

fn read_folder_setting(app: &AppHandle) -> FolderSetting {
    folder_setting_path(app)
        .and_then(|path| std::fs::read_to_string(path).ok())
        .and_then(|text| serde_json::from_str(&text).ok())
        .unwrap_or_default()
}

fn write_folder_setting(app: &AppHandle, setting: &FolderSetting) -> Result<(), String> {
    let path = folder_setting_path(app).ok_or("Couldn't find the app's settings folder")?;
    if let Some(dir) = path.parent() {
        std::fs::create_dir_all(dir).map_err(|e| e.to_string())?;
    }
    let text = serde_json::to_string_pretty(setting).map_err(|e| e.to_string())?;
    std::fs::write(path, text).map_err(|e| e.to_string())
}

/// The folder the listener chose for new downloads, while it still exists.
fn custom_downloads_folder(app: &AppHandle) -> Option<PathBuf> {
    read_folder_setting(app).current.filter(|dir| dir.is_absolute() && dir.is_dir())
}

/// Where new downloads are saved: the chosen folder, else the app's own one.
pub(crate) fn downloads_folder(app: &AppHandle) -> Option<PathBuf> {
    custom_downloads_folder(app).or_else(|| default_downloads_folder(app))
}

/// Every folder downloads may be in: the current choice, earlier choices and the app's own.
pub(crate) fn download_roots(app: &AppHandle) -> Vec<PathBuf> {
    let setting = read_folder_setting(app);
    let mut roots: Vec<PathBuf> = Vec::new();
    for dir in setting.current.into_iter().chain(setting.previous).chain(default_downloads_folder(app)) {
        if dir.is_absolute() && !roots.contains(&dir) {
            roots.push(dir);
        }
    }
    roots
}

/// Lets the player read the chosen folders (the app's own folders are allowed in tauri.conf).
pub(crate) fn allow_chosen_folders(app: &AppHandle) {
    let setting = read_folder_setting(app);
    for dir in setting.current.iter().chain(setting.previous.iter()) {
        if dir.is_absolute() && dir.is_dir() {
            let _ = app.asset_protocol_scope().allow_directory(dir, true);
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DownloadFolder {
    pub path: String,
    /// The listener picked it (false: the app's own folder).
    pub is_custom: bool,
}

fn folder_info(app: &AppHandle) -> Option<DownloadFolder> {
    let custom = custom_downloads_folder(app);
    let is_custom = custom.is_some();
    let path = custom.or_else(|| default_downloads_folder(app))?;
    Some(DownloadFolder { path: path.to_string_lossy().into_owned(), is_custom })
}

/// Whether the app can write in `dir` (tries a small file and removes it).
fn can_write(dir: &Path) -> bool {
    let probe = dir.join(".dot-music-write-check");
    let ok = std::fs::write(&probe, b"ok").is_ok();
    let _ = std::fs::remove_file(&probe);
    ok
}

/// The setting after choosing `dir`: it becomes current and the old current is kept as earlier.
fn with_choice(mut setting: FolderSetting, dir: PathBuf) -> FolderSetting {
    if let Some(old) = setting.current.take() {
        if old != dir && !setting.previous.contains(&old) {
            setting.previous.push(old);
        }
    }
    setting.previous.retain(|p| p != &dir);
    setting.current = Some(dir);
    setting
}

/// Where new downloads are saved now.
#[tauri::command]
pub(crate) fn storage_download_folder(app: AppHandle) -> Option<DownloadFolder> {
    folder_info(&app)
}

/// Opens the system folder picker; the folder picked becomes where new downloads are saved.
/// None when the picker was closed without choosing.
#[tauri::command]
pub(crate) async fn storage_choose_download_folder(app: AppHandle) -> Result<Option<DownloadFolder>, String> {
    use tauri_plugin_dialog::DialogExt;

    let (tx, rx) = tokio::sync::oneshot::channel();
    let mut dialog = app.dialog().file().set_title("Choose where downloads are saved");
    if let Some(start) = downloads_folder(&app).filter(|d| d.is_dir()) {
        dialog = dialog.set_directory(start);
    }
    dialog.pick_folder(move |picked| {
        let _ = tx.send(picked);
    });
    let Some(picked) = rx.await.map_err(|_| "The folder picker closed unexpectedly".to_string())? else {
        return Ok(None);
    };
    let dir = picked.into_path().map_err(|_| "That location isn't a folder on this computer".to_string())?;
    if !dir.is_absolute() || !dir.is_dir() {
        return Err("That folder doesn't exist".into());
    }
    if !can_write(&dir) {
        return Err("Dot Music can't save files in that folder".into());
    }
    write_folder_setting(&app, &with_choice(read_folder_setting(&app), dir.clone()))?;
    let _ = app.asset_protocol_scope().allow_directory(&dir, true);
    Ok(folder_info(&app))
}

/// New downloads go back to the app's own folder (songs in the chosen one stay and still play).
#[tauri::command]
pub(crate) fn storage_reset_download_folder(app: AppHandle) -> Result<Option<DownloadFolder>, String> {
    let mut setting = read_folder_setting(&app);
    if let Some(old) = setting.current.take() {
        if !setting.previous.contains(&old) {
            setting.previous.push(old);
        }
    }
    write_folder_setting(&app, &setting)?;
    Ok(folder_info(&app))
}

/// The nearest folder that exists: the downloads folder isn't made until the first download.
fn existing_ancestor(path: &Path) -> Option<&Path> {
    path.ancestors().find(|p| p.exists())
}

#[cfg(unix)]
fn disk_space(path: &Path) -> Option<DiskSpace> {
    use std::ffi::CString;
    use std::os::unix::ffi::OsStrExt;

    let c_path = CString::new(path.as_os_str().as_bytes()).ok()?;
    // SAFETY: statvfs fills a plain C struct; we pass a valid NUL-terminated path and check the result.
    let mut stats: libc::statvfs = unsafe { std::mem::zeroed() };
    if unsafe { libc::statvfs(c_path.as_ptr(), &mut stats) } != 0 {
        return None;
    }
    let block = if stats.f_frsize > 0 { stats.f_frsize as u64 } else { stats.f_bsize as u64 };
    Some(DiskSpace {
        available_bytes: (stats.f_bavail as u64).saturating_mul(block),
        total_bytes: (stats.f_blocks as u64).saturating_mul(block),
    })
}

#[cfg(windows)]
fn disk_space(path: &Path) -> Option<DiskSpace> {
    use std::os::windows::ffi::OsStrExt;
    use windows::core::PCWSTR;
    use windows::Win32::Storage::FileSystem::GetDiskFreeSpaceExW;

    let wide: Vec<u16> = path.as_os_str().encode_wide().chain(std::iter::once(0)).collect();
    let mut available = 0u64;
    let mut total = 0u64;
    // SAFETY: `wide` is NUL-terminated and outlives the call; the out pointers are valid u64s.
    unsafe {
        GetDiskFreeSpaceExW(
            PCWSTR(wide.as_ptr()),
            Some(&mut available as *mut u64),
            Some(&mut total as *mut u64),
            None,
        )
    }
    .ok()?;
    Some(DiskSpace { available_bytes: available, total_bytes: total })
}

#[cfg(not(any(unix, windows)))]
fn disk_space(_path: &Path) -> Option<DiskSpace> {
    None
}

/// Free and total space on the disk downloads are saved to; None when the system won't say.
#[tauri::command]
pub(crate) fn storage_downloads_space(app: AppHandle) -> Option<DiskSpace> {
    let folder = downloads_folder(&app)?;
    disk_space(existing_ancestor(&folder)?)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_new_choice_keeps_the_old_folder_as_earlier() {
        let a = PathBuf::from("/music/a");
        let b = PathBuf::from("/music/b");
        let first = with_choice(FolderSetting::default(), a.clone());
        assert_eq!(first, FolderSetting { current: Some(a.clone()), previous: vec![] });
        let second = with_choice(first, b.clone());
        assert_eq!(second, FolderSetting { current: Some(b.clone()), previous: vec![a.clone()] });
        let back = with_choice(second, a.clone());
        assert_eq!(back, FolderSetting { current: Some(a), previous: vec![b] });
    }

    #[test]
    fn can_write_in_the_temp_folder() {
        assert!(can_write(&std::env::temp_dir()));
        assert!(!can_write(Path::new("/definitely/not/a/real/folder")));
    }

    #[test]
    fn finds_the_nearest_existing_folder() {
        let tmp = std::env::temp_dir();
        let missing = tmp.join("dot-music-storage-test-missing").join("deeper");
        assert_eq!(existing_ancestor(&missing), Some(tmp.as_path()));
    }

    #[test]
    fn reads_space_for_a_real_folder() {
        let space = disk_space(&std::env::temp_dir()).expect("the temp folder's disk has a size");
        assert!(space.total_bytes > 0);
        assert!(space.available_bytes <= space.total_bytes);
    }
}
