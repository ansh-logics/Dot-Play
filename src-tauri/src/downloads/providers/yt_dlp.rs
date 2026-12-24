//! Optional yt-dlp fallback provider.
//!
//! yt-dlp is not bundled: when installed on the user's PATH (or pointed to by
//! `DOT_MUSIC_YTDLP`) it resolves a YouTube watch URL to an audio-only stream
//! URL for `Standard` quality. Its absence is a fallback-friendly `NotFound`,
//! so the registry keeps trying the other providers and reports their errors.

use crate::downloads::traits::{BoxFuture, DownloadProvider};
use crate::downloads::types::{AssetFormat, DownloadError, QualityTier, ResolvedAsset, TrackRef};
use reqwest::Url;
use std::path::PathBuf;
use std::process::Stdio;
use std::sync::RwLock;
use std::time::Duration;
use tokio::process::Command;

const ID: &str = "yt_dlp";
const NAME: &str = "yt-dlp (YouTube)";
const SUPPORTED: &[QualityTier] = &[QualityTier::Standard];
const FORMAT_SELECTOR: &str = "bestaudio[ext=m4a]/bestaudio/best";
const RESOLVE_TIMEOUT: Duration = Duration::from_secs(20);
const BINARY_ENV: &str = "DOT_MUSIC_YTDLP";
const MAX_STDERR_CHARS: usize = 300;

static MANAGED_BINARY: RwLock<Option<PathBuf>> = RwLock::new(None);

pub(crate) fn set_managed_binary(path: Option<PathBuf>) {
    if let Ok(mut guard) = MANAGED_BINARY.write() {
        *guard = path;
    }
}

pub(crate) fn resolve_installed_binary() -> Option<(PathBuf, bool)> {
    if let Ok(env_bin) = std::env::var(BINARY_ENV) {
        let trimmed = env_bin.trim();
        if !trimmed.is_empty() {
            let p = PathBuf::from(trimmed);
            if p.is_file() {
                return Some((p, false));
            }
        }
    }
    if let Ok(guard) = MANAGED_BINARY.read() {
        if let Some(p) = guard.as_ref() {
            if p.is_file() {
                return Some((p.clone(), true));
            }
        }
    }
    for candidate in ["/opt/homebrew/bin/yt-dlp", "/usr/local/bin/yt-dlp", "/usr/bin/yt-dlp"] {
        let p = PathBuf::from(candidate);
        if p.is_file() {
            return Some((p, false));
        }
    }
    if let Ok(home) = std::env::var("HOME") {
        let local_bin = PathBuf::from(home).join(".local/bin/yt-dlp");
        if local_bin.is_file() {
            return Some((local_bin, false));
        }
    }
    if let Some(path_var) = std::env::var_os("PATH") {
        let exe_name = if cfg!(target_os = "windows") { "yt-dlp.exe" } else { "yt-dlp" };
        for dir in std::env::split_paths(&path_var) {
            let p = dir.join(exe_name);
            if p.is_file() {
                return Some((p, false));
            }
        }
    }
    None
}

pub struct YtDlpProvider {
    override_binary: Option<String>,
}

impl YtDlpProvider {
    pub fn new() -> Self {
        Self {
            override_binary: None,
        }
    }

    #[cfg(test)]
    fn with_binary(binary: impl Into<String>) -> Self {
        Self {
            override_binary: Some(binary.into()),
        }
    }

    fn effective_binary(&self) -> String {
        if let Some(bin) = &self.override_binary {
            return bin.clone();
        }
        resolve_installed_binary()
            .map(|(path, _)| path.to_string_lossy().into_owned())
            .unwrap_or_else(discover_yt_dlp_binary)
    }

    async fn resolve_video(&self, track: &TrackRef) -> Result<ResolvedAsset, DownloadError> {
        let video_id = track.id.trim();
        if video_id.is_empty()
            || video_id.starts_with('-')
            || video_id
                .chars()
                .any(|ch| ch.is_whitespace() || ch.is_control())
        {
            return Err(DownloadError::InvalidInput(
                "Invalid YouTube video ID".to_string(),
            ));
        }

        let watch_url = Url::parse_with_params(
            "https://www.youtube.com/watch",
            &[("v", video_id)],
        )
        .map_err(|err| DownloadError::InvalidInput(format!("Failed to build YouTube URL: {err}")))?;

        let binary = self.effective_binary();
        let mut command = Command::new(&binary);
        command
            .arg("--ignore-config")
            .arg("--no-playlist")
            .arg("--no-warnings")
            .arg("--no-progress")
            .arg("--skip-download")
            .arg("-f")
            .arg(FORMAT_SELECTOR)
            .arg("--print")
            .arg("%(ext)s")
            .arg("--print")
            .arg("%(url)s")
            .arg("--print")
            .arg("%(http_headers)j")
            .arg("--")
            .arg(watch_url.as_str())
            .stdin(Stdio::null())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .kill_on_drop(true);

        let output = match tokio::time::timeout(RESOLVE_TIMEOUT, command.output()).await {
            Err(_) => return Err(DownloadError::Timeout),
            Ok(Err(err)) if err.kind() == std::io::ErrorKind::NotFound => {
                log::warn!("yt-dlp binary `{}` was not found; skipping fallback", binary);
                return Err(DownloadError::NotFound);
            }
            Ok(Err(err)) => {
                return Err(DownloadError::Network(format!(
                    "Could not run yt-dlp: {err}"
                )));
            }
            Ok(Ok(output)) => output,
        };

        if !output.status.success() {
            let stderr = String::from_utf8_lossy(&output.stderr);
            return Err(classify_yt_dlp_failure(&stderr, output.status.code()));
        }

        let stdout = String::from_utf8_lossy(&output.stdout);
        let mut asset = parse_yt_dlp_output(&stdout)?;
        asset.format = AssetFormat::YtDlp {
            binary,
            video_id: video_id.to_string(),
        };
        Ok(asset)
    }
}

impl Default for YtDlpProvider {
    fn default() -> Self {
        Self::new()
    }
}

impl DownloadProvider for YtDlpProvider {
    fn id(&self) -> &'static str {
        ID
    }

    fn display_name(&self) -> &'static str {
        NAME
    }

    fn supported_qualities(&self) -> &'static [QualityTier] {
        SUPPORTED
    }

    fn resolve_asset<'a>(
        &'a self,
        track: &'a TrackRef,
        target: QualityTier,
    ) -> BoxFuture<'a, Result<ResolvedAsset, DownloadError>> {
        Box::pin(async move {
            if target != QualityTier::Standard {
                return Err(DownloadError::QualityUnavailable);
            }
            self.resolve_video(track).await
        })
    }
}

/// Parses the two `--print` lines (`ext` then stream URL) from yt-dlp.
fn parse_yt_dlp_output(stdout: &str) -> Result<ResolvedAsset, DownloadError> {
    let mut lines = stdout.lines().map(str::trim).filter(|line| !line.is_empty());
    let raw_ext = lines
        .next()
        .ok_or_else(|| DownloadError::Network("yt-dlp returned no format".to_string()))?;
    let raw_url = lines
        .next()
        .ok_or_else(|| DownloadError::Network("yt-dlp returned no stream URL".to_string()))?;
    let headers = lines
        .next()
        .and_then(parse_yt_dlp_headers)
        .unwrap_or_default();

    let url = Url::parse(raw_url)
        .map_err(|err| DownloadError::Network(format!("yt-dlp returned an invalid URL: {err}")))?;
    if url.scheme() != "https"
        || !url.username().is_empty()
        || url.password().is_some()
        || !is_public_remote_host(url.host_str())
    {
        return Err(DownloadError::Network(
            "yt-dlp returned an unsupported stream URL".to_string(),
        ));
    }

    let ext = sanitize_extension(raw_ext);

    Ok(ResolvedAsset {
        url: url.to_string(),
        headers,
        quality: QualityTier::Standard,
        sample_rate: None,
        bit_depth: None,
        ext,
        expected_bytes: None,
        format: AssetFormat::Direct,
    })
}

fn discover_yt_dlp_binary() -> String {
    let candidates = [
        "/opt/homebrew/bin/yt-dlp",
        "/usr/local/bin/yt-dlp",
        "/usr/bin/yt-dlp",
    ];
    for path in candidates {
        if std::path::Path::new(path).is_file() {
            return path.to_string();
        }
    }
    if let Ok(home) = std::env::var("HOME") {
        let local_bin = std::path::Path::new(&home).join(".local/bin/yt-dlp");
        if local_bin.is_file() {
            return local_bin.to_string_lossy().into_owned();
        }
    }
    "yt-dlp".to_string()
}

fn is_public_remote_host(host: Option<&str>) -> bool {
    let Some(host) = host.map(str::trim).filter(|h| !h.is_empty()) else {
        return false;
    };
    let lower = host.to_ascii_lowercase();
    if lower == "localhost"
        || lower.ends_with(".local")
        || lower.ends_with(".internal")
        || lower == "::1"
    {
        return false;
    }
    if let Ok(ip) = lower.parse::<std::net::IpAddr>() {
        return match ip {
            std::net::IpAddr::V4(v4) => {
                !v4.is_private()
                    && !v4.is_loopback()
                    && !v4.is_link_local()
                    && !v4.is_unspecified()
            }
            std::net::IpAddr::V6(v6) => !v6.is_loopback() && !v6.is_unspecified(),
        };
    }
    true
}

fn parse_yt_dlp_headers(raw: &str) -> Option<Vec<(String, String)>> {
    let map: serde_json::Map<String, serde_json::Value> = serde_json::from_str(raw).ok()?;
    let mut out = Vec::new();
    for (k, v) in map {
        let Some(val) = v.as_str() else { continue };
        let key = k.trim();
        let val = val.trim();
        if !key.is_empty()
            && !val.is_empty()
            && !key.chars().any(|c| c.is_control())
            && !val.chars().any(|c| c.is_control())
        {
            out.push((key.to_string(), val.to_string()));
        }
    }
    Some(out)
}

fn sanitize_extension(raw: &str) -> String {
    let ext: String = raw
        .trim()
        .trim_start_matches('.')
        .chars()
        .filter(|ch| ch.is_ascii_alphanumeric())
        .map(|ch| ch.to_ascii_lowercase())
        .take(8)
        .collect();
    if ext.is_empty() {
        "m4a".to_string()
    } else {
        ext
    }
}

/// Maps yt-dlp's stderr to the shared error enum so the registry can fall back
/// or report a useful message.
fn classify_yt_dlp_failure(stderr: &str, exit_code: Option<i32>) -> DownloadError {
    let lower = stderr.to_ascii_lowercase();
    if lower.contains("http error 429") || lower.contains("too many requests") {
        return DownloadError::RateLimited {
            retry_after_secs: None,
        };
    }
    if lower.contains("requested format is not available")
        || lower.contains("no video formats found")
    {
        return DownloadError::QualityUnavailable;
    }
    if lower.contains("video unavailable")
        || lower.contains("private video")
        || lower.contains("this video is not available")
        || lower.contains("has been removed")
    {
        return DownloadError::NotFound;
    }

    let detail = stderr
        .lines()
        .rev()
        .map(str::trim)
        .find(|line| !line.is_empty())
        .map(|line| line.chars().take(MAX_STDERR_CHARS).collect::<String>());
    match detail {
        Some(detail) => DownloadError::Network(format!("yt-dlp failed: {detail}")),
        None => DownloadError::Network(format!(
            "yt-dlp failed (exit {})",
            exit_code
                .map(|code| code.to_string())
                .unwrap_or_else(|| "signal".to_string())
        )),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_track() -> TrackRef {
        TrackRef {
            id: "dQw4w9WgXcQ".into(),
            title: "Song".into(),
            artist: "Artist".into(),
            album: None,
            duration_ms: None,
            isrc: None,
            direct_url: None,
        }
    }

    #[test]
    fn parses_printed_extension_and_stream_url() {
        let asset = parse_yt_dlp_output(
            "m4a\nhttps://rr1---sn.googlevideo.com/videoplayback?expire=1&sig=abc\n",
        )
        .unwrap();
        assert_eq!(asset.ext, "m4a");
        assert_eq!(asset.quality, QualityTier::Standard);
        assert_eq!(
            asset.url,
            "https://rr1---sn.googlevideo.com/videoplayback?expire=1&sig=abc"
        );
        assert_eq!(asset.format, AssetFormat::Direct);
    }

    #[test]
    fn sanitizes_extensions_and_rejects_malformed_output() {
        assert_eq!(sanitize_extension(" .WEBM "), "webm");
        assert_eq!(sanitize_extension("../m4a"), "m4a");
        assert_eq!(sanitize_extension(""), "m4a");
        assert!(matches!(
            parse_yt_dlp_output("only-one-line"),
            Err(DownloadError::Network(_))
        ));
        assert!(matches!(
            parse_yt_dlp_output("m4a\nfile:///etc/passwd"),
            Err(DownloadError::Network(_))
        ));
        assert!(matches!(
            parse_yt_dlp_output("m4a\nhttps://user:pass@example.com/a"),
            Err(DownloadError::Network(_))
        ));
    }

    #[test]
    fn classifies_common_yt_dlp_failures() {
        assert!(matches!(
            classify_yt_dlp_failure("ERROR: HTTP Error 429: Too Many Requests", Some(1)),
            DownloadError::RateLimited { .. }
        ));
        assert_eq!(
            classify_yt_dlp_failure("ERROR: Requested format is not available", Some(1)),
            DownloadError::QualityUnavailable
        );
        assert_eq!(
            classify_yt_dlp_failure("ERROR: Video unavailable", Some(1)),
            DownloadError::NotFound
        );
        assert!(matches!(
            classify_yt_dlp_failure("ERROR: Sign in to confirm you're not a bot", Some(1)),
            DownloadError::Network(_)
        ));
    }

    #[test]
    fn rejects_invalid_video_ids_and_non_standard_targets() {
        let provider = YtDlpProvider::with_binary("yt-dlp");
        let rt = tokio::runtime::Builder::new_current_thread()
            .enable_all()
            .build()
            .unwrap();
        let mut bad = sample_track();
        bad.id = "--help".into();
        assert!(matches!(
            rt.block_on(provider.resolve_asset(&bad, QualityTier::Standard)),
            Err(DownloadError::InvalidInput(_))
        ));
        assert_eq!(
            rt.block_on(provider.resolve_asset(&sample_track(), QualityTier::Lossless)),
            Err(DownloadError::QualityUnavailable)
        );
    }

    #[cfg(unix)]
    #[test]
    fn runs_the_configured_binary_and_parses_its_stdout() {
        use std::os::unix::fs::PermissionsExt;

        let dir = std::env::temp_dir().join(format!(
            "dot_music_ytdlp_{}",
            std::process::id()
        ));
        std::fs::create_dir_all(&dir).unwrap();
        let script = dir.join("fake-yt-dlp");
        std::fs::write(
            &script,
            "#!/bin/sh\nprintf 'webm\\nhttps://example.com/audio.webm\\n'\n",
        )
        .unwrap();
        let mut perms = std::fs::metadata(&script).unwrap().permissions();
        perms.set_mode(0o755);
        std::fs::set_permissions(&script, perms).unwrap();

        let provider = YtDlpProvider::with_binary(script.to_string_lossy());
        let rt = tokio::runtime::Builder::new_current_thread()
            .enable_all()
            .build()
            .unwrap();
        let asset = rt
            .block_on(provider.resolve_asset(&sample_track(), QualityTier::Standard))
            .unwrap();
        let _ = std::fs::remove_dir_all(&dir);

        assert_eq!(asset.url, "https://example.com/audio.webm");
        assert_eq!(asset.ext, "webm");
    }
}
