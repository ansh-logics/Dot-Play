//! The listener's choices in a file, and the port the app's own page is served from.
//!
//! The page keeps its settings in the web view's storage, which belongs to the page's address,
//! port included. So the port stays the same from start to start; when it is taken (another
//! program, or the old copy still closing after an update) the file brings the settings over.

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;
use std::io::ErrorKind;
use std::net::{Ipv4Addr, Ipv6Addr, TcpListener};
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use tauri::{AppHandle, Manager};

/// Below the ports systems hand out by themselves, so they are nearly always free.
const APP_PORTS: [u16; 3] = [28473, 28474, 28475];

#[derive(Debug, Serialize, Deserialize, PartialEq)]
pub struct Settings {
    /// When they were saved, in milliseconds.
    stamp: f64,
    values: BTreeMap<String, String>,
}

/// Whether nothing else answers on `localhost:port`, by either of its addresses. (portpicker asks
/// for every address at once, which macOS allows although one of them is taken.)
fn is_free(port: u16) -> bool {
    // A computer without IPv6 has nothing to be taken there.
    let taken_v6 = matches!(TcpListener::bind((Ipv6Addr::LOCALHOST, port)), Err(e) if e.kind() == ErrorKind::AddrInUse);
    TcpListener::bind((Ipv4Addr::LOCALHOST, port)).is_ok() && !taken_v6
}

/// The first free port of `ports`, or any free one.
fn first_free(ports: &[u16]) -> Option<u16> {
    ports.iter().copied().find(|port| is_free(*port)).or_else(portpicker::pick_unused_port)
}

pub(crate) fn app_port() -> Option<u16> {
    first_free(&APP_PORTS)
}

fn file(app: &AppHandle) -> Result<PathBuf, String> {
    app.path().app_data_dir().map(|dir| dir.join("settings.json")).map_err(|e| e.to_string())
}

fn read(path: &Path) -> Result<Option<Settings>, String> {
    match std::fs::read(path) {
        // A damaged file is replaced by the next save.
        Ok(data) => Ok(serde_json::from_slice(&data).ok()),
        Err(e) if e.kind() == ErrorKind::NotFound => Ok(None),
        Err(e) => Err(format!("Couldn't read the settings: {e}")),
    }
}

fn write(path: &Path, settings: &Settings) -> Result<(), String> {
    let data = serde_json::to_vec(settings).map_err(|e| e.to_string())?;
    crate::fsutil::write_atomic(path, &data, true).map_err(|e| format!("Couldn't save the settings: {e}"))
}

#[tauri::command]
pub(crate) async fn load_settings(app: AppHandle) -> Result<Option<Settings>, String> {
    read(&file(&app)?)
}

#[tauri::command]
pub(crate) async fn save_settings(app: AppHandle, settings: Settings) -> Result<(), String> {
    static SAVE_LOCK: Mutex<()> = Mutex::new(());
    let _guard = SAVE_LOCK.lock().unwrap_or_else(|e| e.into_inner());
    write(&file(&app)?, &settings)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn settings_come_back_as_saved() {
        let dir = std::env::temp_dir().join(format!("dot-settings-{}", std::process::id()));
        let path = dir.join("settings.json");
        assert_eq!(read(&path), Ok(None));
        let settings = Settings { stamp: 1_798_000_000_123.0, values: [("dot_app_skin".into(), "glass".into())].into() };
        write(&path, &settings).unwrap();
        assert_eq!(read(&path), Ok(Some(settings)));
        std::fs::write(&path, "{broken").unwrap();
        assert_eq!(read(&path), Ok(None));
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn the_port_only_changes_when_it_is_taken() {
        let port = portpicker::pick_unused_port().unwrap();
        assert_eq!(first_free(&[port]), Some(port));
        let _taken = std::net::TcpListener::bind(("127.0.0.1", port)).unwrap();
        let other = first_free(&[port]).unwrap();
        assert_ne!(other, port);
    }
}
