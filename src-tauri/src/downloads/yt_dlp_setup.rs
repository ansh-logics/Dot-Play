//! On-demand `yt-dlp` installer and status helper.
//!
//! Downloads the official `yt-dlp` release binary into `<app_data_dir>/bin/`
//! and verifies its SHA-256 checksum against the release `SHA2-256SUMS` file.

use crate::downloads::providers::yt_dlp;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::fs::{self, File};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::time::Duration;
use tauri::{AppHandle, Manager};

const RELEASE_BASE: &str = "https://github.com/yt-dlp/yt-dlp/releases/latest/download";
const MAX_CHECKSUMS_BYTES: usize = 256 * 1024;
const MAX_BINARY_BYTES: usize = 64 * 1024 * 1024;
const REQUEST_TIMEOUT: Duration = Duration::from_secs(120);

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct YtDlpStatus {
    pub installed: bool,
    pub path: Option<String>,
    pub managed: bool,
}

fn binary_filename() -> &'static str {
    #[cfg(target_os = "windows")]
    {
        "yt-dlp.exe"
    }
    #[cfg(not(target_os = "windows"))]
    {
        "yt-dlp"
    }
}

fn release_asset_name() -> Result<&'static str, String> {
    #[cfg(target_os = "macos")]
    {
        Ok("yt-dlp_macos")
    }
    #[cfg(target_os = "windows")]
    {
        Ok("yt-dlp.exe")
    }
    #[cfg(all(target_os = "linux", target_arch = "aarch64"))]
    {
        Ok("yt-dlp_linux_aarch64")
    }
    #[cfg(all(target_os = "linux", target_arch = "x86_64"))]
    {
        Ok("yt-dlp_linux")
    }
    #[cfg(not(any(
        target_os = "macos",
        target_os = "windows",
        all(target_os = "linux", target_arch = "aarch64"),
        all(target_os = "linux", target_arch = "x86_64")
    )))]
    {
        Err("Automatic yt-dlp install is not supported on this platform".to_string())
    }
}

pub(crate) fn managed_binary_path(app: &AppHandle) -> Result<PathBuf, String> {
    let app_dir = app
        .path()
        .app_data_dir()
        .map_err(|e| format!("Couldn't locate app data folder: {e}"))?;
    Ok(app_dir.join("bin").join(binary_filename()))
}

/// Registers an already-downloaded managed `yt-dlp` binary if present on disk.
pub(crate) fn ensure_registered(app: &AppHandle) {
    if let Ok(path) = managed_binary_path(app) {
        if path.is_file() {
            yt_dlp::set_managed_binary(Some(path));
        }
    }
}

pub(crate) fn current_status(app: &AppHandle) -> YtDlpStatus {
    ensure_registered(app);
    match yt_dlp::resolve_installed_binary() {
        Some((path, managed)) => YtDlpStatus {
            installed: true,
            path: Some(path.to_string_lossy().into_owned()),
            managed,
        },
        None => YtDlpStatus {
            installed: false,
            path: None,
            managed: false,
        },
    }
}

pub(crate) async fn install_yt_dlp(app: &AppHandle) -> Result<YtDlpStatus, String> {
    let asset = release_asset_name()?;
    let dest = managed_binary_path(app)?;
    if let Some(parent) = dest.parent() {
        fs::create_dir_all(parent).map_err(|e| format!("Couldn't create bin folder: {e}"))?;
    }

    let client = reqwest::Client::builder()
        .timeout(REQUEST_TIMEOUT)
        .build()
        .map_err(|e| format!("Couldn't build HTTP client: {e}"))?;

    let sums_url = format!("{RELEASE_BASE}/SHA2-256SUMS");
    let sums_bytes = fetch_limited(&client, &sums_url, MAX_CHECKSUMS_BYTES).await?;
    let sums_text = String::from_utf8_lossy(&sums_bytes);
    let expected_hash = parse_sha256_for_asset(&sums_text, asset)
        .ok_or_else(|| format!("Couldn't find SHA-256 checksum for {asset}"))?;

    let bin_url = format!("{RELEASE_BASE}/{asset}");
    let bin_bytes = fetch_limited(&client, &bin_url, MAX_BINARY_BYTES).await?;
    let actual_hash = sha256_hex(&bin_bytes);
    if !actual_hash.eq_ignore_ascii_case(&expected_hash) {
        return Err("Downloaded yt-dlp failed SHA-256 verification".to_string());
    }

    let tmp = dest.with_extension("part");
    write_executable_file(&tmp, &bin_bytes)?;
    if let Err(err) = fs::rename(&tmp, &dest) {
        let _ = fs::remove_file(&tmp);
        return Err(format!("Couldn't save yt-dlp: {err}"));
    }

    yt_dlp::set_managed_binary(Some(dest));
    Ok(current_status(app))
}

pub(crate) fn remove_yt_dlp(app: &AppHandle) -> Result<YtDlpStatus, String> {
    if let Ok(dest) = managed_binary_path(app) {
        if dest.is_file() {
            fs::remove_file(&dest).map_err(|e| format!("Couldn't remove yt-dlp: {e}"))?;
        }
    }
    yt_dlp::set_managed_binary(None);
    Ok(current_status(app))
}

async fn fetch_limited(
    client: &reqwest::Client,
    url: &str,
    max_bytes: usize,
) -> Result<Vec<u8>, String> {
    let mut response = client
        .get(url)
        .header(reqwest::header::USER_AGENT, "dot-music")
        .send()
        .await
        .map_err(|e| format!("Download failed: {e}"))?;
    if !response.status().is_success() {
        return Err(format!("Download failed with HTTP {}", response.status()));
    }
    if response
        .content_length()
        .is_some_and(|len| len > max_bytes as u64)
    {
        return Err("Download exceeded size limit".to_string());
    }
    let mut body = Vec::new();
    while let Some(chunk) = response
        .chunk()
        .await
        .map_err(|e| format!("Download interrupted: {e}"))?
    {
        if body.len().saturating_add(chunk.len()) > max_bytes {
            return Err("Download exceeded size limit".to_string());
        }
        body.extend_from_slice(&chunk);
    }
    Ok(body)
}

fn write_executable_file(path: &Path, bytes: &[u8]) -> Result<(), String> {
    let mut file = File::create(path).map_err(|e| format!("Couldn't create yt-dlp file: {e}"))?;
    file.write_all(bytes)
        .and_then(|()| file.sync_all())
        .map_err(|e| format!("Couldn't write yt-dlp file: {e}"))?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let mut perms = fs::metadata(path)
            .map_err(|e| format!("Couldn't read permissions: {e}"))?
            .permissions();
        perms.set_mode(0o755);
        fs::set_permissions(path, perms)
            .map_err(|e| format!("Couldn't mark yt-dlp executable: {e}"))?;
    }
    Ok(())
}

fn parse_sha256_for_asset(text: &str, asset: &str) -> Option<String> {
    for line in text.lines() {
        let mut parts = line.split_whitespace();
        let hash = parts.next()?;
        let name = parts.next()?.trim_start_matches('*');
        if name == asset && hash.len() == 64 && hash.bytes().all(|b| b.is_ascii_hexdigit()) {
            return Some(hash.to_ascii_lowercase());
        }
    }
    None
}

fn sha256_hex(bytes: &[u8]) -> String {
    let digest = Sha256::digest(bytes);
    let mut out = String::with_capacity(64);
    for byte in digest {
        use std::fmt::Write;
        let _ = write!(out, "{byte:02x}");
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_sha256_sums_and_computes_hex() {
        let sums = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa  yt-dlp_linux\n\
                    bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb *yt-dlp_macos\n";
        assert_eq!(
            parse_sha256_for_asset(sums, "yt-dlp_macos").as_deref(),
            Some("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
        );
        assert_eq!(parse_sha256_for_asset(sums, "missing"), None);
        assert_eq!(
            sha256_hex(b"abc"),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        );
    }
}
