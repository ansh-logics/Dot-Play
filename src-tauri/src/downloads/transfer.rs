//! Streaming chunked downloader that writes directly to a `.part` temp file.
//!
//! Uses a fixed 64 KB buffered writer and `reqwest::Response::chunk()`, so RAM
//! stays flat even when saving large 24-bit / 192 kHz FLAC files.

use crate::downloads::fmp4_flac;
use crate::downloads::jumo_container;
use crate::downloads::types::{AssetFormat, AssetSegment, DownloadError, ResolvedAsset};
use futures_util::StreamExt;
use reqwest::StatusCode;
use std::fs::{self, File};
use std::io::{BufWriter, Seek, Write};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};
use tokio::sync::watch;

const BUF_WRITER_CAPACITY: usize = 64 * 1024;
const PROGRESS_THROTTLE: Duration = Duration::from_millis(120);
const MAX_INIT_SEGMENT_BYTES: usize = 4 * 1024 * 1024;
const MAX_MEDIA_SEGMENT_BYTES: usize = 64 * 1024 * 1024;
const MAX_JUMO_SEGMENT_BYTES: usize = 32 * 1024 * 1024;
/// Number of media segments kept in flight at once. Segments are still parsed
/// and written strictly in order, so concurrency only hides network latency.
const SEGMENT_PREFETCH: usize = 4;
const SEGMENT_RETRY_DELAY: Duration = Duration::from_millis(250);
/// Machine-readable yt-dlp progress line: received bytes, declared total and
/// estimated total (`NA` when unknown). Parsed instead of the human-facing
/// progress bar so units, colors or wording changes can never hide progress.
const YT_DLP_PROGRESS_TEMPLATE: &str =
    "download:dotmusic-progress:%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s";

/// Returns a deterministic `.part` path next to `destination`.
pub fn part_path(destination: &Path) -> PathBuf {
    let mut os = destination.as_os_str().to_owned();
    os.push(".part");
    PathBuf::from(os)
}

/// Sanitizes a track title/artist fragment for safe filenames across OSes.
pub fn safe_filename_component(input: &str) -> String {
    let cleaned: String = input
        .chars()
        .map(|c| match c {
            '/' | '\\' | ':' | '*' | '?' | '"' | '<' | '>' | '|' => '_',
            c if c.is_control() => '_',
            c => c,
        })
        .collect();
    let trimmed = cleaned.trim().trim_matches('.');
    if trimmed.is_empty() {
        "track".to_string()
    } else {
        trimmed.chars().take(80).collect()
    }
}

/// Downloads `asset` directly to `destination` via a temp `.part` file, returning total bytes written.
pub async fn download_to_disk(
    client: &reqwest::Client,
    asset: &ResolvedAsset,
    destination: &Path,
    cancel: &mut watch::Receiver<bool>,
    mut on_progress: impl FnMut(u64, Option<u64>),
) -> Result<u64, DownloadError> {
    if *cancel.borrow() {
        return Err(DownloadError::Cancelled);
    }
    if let Some(parent) = destination.parent() {
        fs::create_dir_all(parent).map_err(|e| DownloadError::Io(e.to_string()))?;
    }

    match &asset.format {
        AssetFormat::Direct => {
            download_direct(client, asset, destination, cancel, &mut on_progress).await
        }
        AssetFormat::FragmentedFlac { init, media } => {
            download_fragmented_flac(
                client,
                init,
                media,
                asset.expected_bytes,
                destination,
                cancel,
                &mut on_progress,
            )
            .await
        }
        AssetFormat::JumoFlac {
            header,
            content_key,
            table,
            media,
        } => {
            download_jumo_flac(
                client,
                header,
                content_key,
                table,
                media,
                asset.expected_bytes,
                destination,
                cancel,
                &mut on_progress,
            )
            .await
        }
        AssetFormat::YtDlp { binary, video_id } => {
            download_via_yt_dlp(binary, video_id, destination, cancel, &mut on_progress).await
        }
    }
}

/// Validates that a download URL is safe to fetch.
fn validate_remote_url(raw: &str) -> Result<reqwest::Url, DownloadError> {
    let parsed = reqwest::Url::parse(raw)
        .map_err(|e| DownloadError::InvalidInput(format!("Invalid download URL: {e}")))?;
    if !parsed.username().is_empty() || parsed.password().is_some() {
        return Err(DownloadError::Network(
            "Download URL must not embed credentials".into(),
        ));
    }
    #[cfg(not(test))]
    {
        if parsed.scheme() != "https" {
            return Err(DownloadError::Network(
                "Download URL must use HTTPS".into(),
            ));
        }
        let Some(host) = parsed.host_str().map(str::to_ascii_lowercase) else {
            return Err(DownloadError::Network("Download URL is missing a host".into()));
        };
        if host == "localhost" || host.ends_with(".local") || host.ends_with(".internal") {
            return Err(DownloadError::Network(
                "Download URL points to a local host".into(),
            ));
        }
        if let Ok(ip) = host.parse::<std::net::IpAddr>() {
            let blocked = match ip {
                std::net::IpAddr::V4(v4) => {
                    v4.is_private()
                        || v4.is_loopback()
                        || v4.is_link_local()
                        || v4.is_unspecified()
                }
                std::net::IpAddr::V6(v6) => v6.is_loopback() || v6.is_unspecified(),
            };
            if blocked {
                return Err(DownloadError::Network(
                    "Download URL points to a private or loopback IP".into(),
                ));
            }
        }
    }
    #[cfg(test)]
    if !matches!(parsed.scheme(), "http" | "https") {
        return Err(DownloadError::Network(
            "Download URL must use HTTP or HTTPS".into(),
        ));
    }
    Ok(parsed)
}

/// Streams a direct HTTP file into the destination via a `.part` file.
///
/// Uses resumable `Range` requests: if the connection drops or a CDN resets a
/// long transfer, the next attempt continues from the last written byte
/// instead of starting over. Servers that ignore `Range` (reply `200`) still
/// work and simply stream from the beginning. Transient network failures are
/// retried a bounded number of times with a short backoff.
async fn download_direct(
    client: &reqwest::Client,
    asset: &ResolvedAsset,
    destination: &Path,
    cancel: &mut watch::Receiver<bool>,
    on_progress: &mut impl FnMut(u64, Option<u64>),
) -> Result<u64, DownloadError> {
    let url = validate_remote_url(&asset.url)?;
    let tmp = part_path(destination);
    let file = File::create(&tmp).map_err(|e| DownloadError::Io(e.to_string()))?;
    let mut writer = BufWriter::with_capacity(BUF_WRITER_CAPACITY, file);
    let mut written: u64 = 0;
    let mut total_bytes = asset.expected_bytes;
    let mut last_emit = Instant::now();
    let mut consecutive_failures = 0usize;
    let mut total_retries = 0usize;
    on_progress(0, total_bytes);

    let outcome: Result<(), DownloadError> = async {
        'download: loop {
            if *cancel.borrow() {
                return Err(DownloadError::Cancelled);
            }

            let mut request = client
                .get(url.clone())
                .header(reqwest::header::RANGE, format!("bytes={written}-"))
                .header(reqwest::header::ACCEPT_ENCODING, "identity");
            for (name, value) in &asset.headers {
                request = request.header(name.as_str(), value.as_str());
            }

            let mut request_cancel = cancel.clone();
            let send = tokio::select! {
                biased;
                changed = request_cancel.changed() => {
                    if changed.is_err() || *request_cancel.borrow() {
                        return Err(DownloadError::Cancelled);
                    }
                    continue 'download;
                }
                res = request.send() => res,
            };
            let mut response = match send {
                Ok(response) => response,
                Err(err) => {
                    let mapped = map_request_error(err);
                    if matches!(mapped, DownloadError::Network(_) | DownloadError::Timeout)
                        && direct_retry_pause(
                            cancel,
                            &mut consecutive_failures,
                            &mut total_retries,
                        )
                        .await?
                    {
                        continue 'download;
                    }
                    return Err(mapped);
                }
            };

            let status = response.status();
            if status == StatusCode::RANGE_NOT_SATISFIABLE && written > 0 {
                if let Some(total) = content_range_total(&response) {
                    if total == written {
                        break 'download;
                    }
                }
            }
            if !status.is_success() {
                return Err(map_status(status, &response));
            }

            let response_total = content_range_total(&response).or_else(|| {
                if status == StatusCode::OK {
                    response.content_length()
                } else {
                    None
                }
            });
            if let Some(total) = response_total {
                total_bytes = Some(total);
            }

            match status {
                StatusCode::PARTIAL_CONTENT => {
                    let start = content_range_start(&response).unwrap_or(0);
                    if start != written {
                        if direct_reset_writer(&mut writer).is_err() {
                            return Err(DownloadError::Io("Failed to reset partial file".into()));
                        }
                        written = 0;
                        if direct_retry_pause(
                            cancel,
                            &mut consecutive_failures,
                            &mut total_retries,
                        )
                        .await?
                        {
                            continue 'download;
                        }
                        return Err(DownloadError::Network(format!(
                            "Server resumed at byte {start} instead of {written}"
                        )));
                    }
                }
                StatusCode::OK => {
                    // The server ignored `Range`; any partial data must be
                    // discarded so the full body from byte zero is written.
                    if written > 0 {
                        if direct_reset_writer(&mut writer).is_err() {
                            return Err(DownloadError::Io("Failed to reset partial file".into()));
                        }
                        written = 0;
                    }
                }
                other => {
                    return Err(DownloadError::Network(format!(
                        "Unexpected download HTTP status {other}"
                    )));
                }
            }

            loop {
                let next = {
                    let mut chunk_cancel = cancel.clone();
                    tokio::select! {
                        biased;
                        changed = chunk_cancel.changed() => {
                            if changed.is_err() || *chunk_cancel.borrow() {
                                return Err(DownloadError::Cancelled);
                            }
                            continue;
                        }
                        chunk = response.chunk() => chunk,
                    }
                };

                match next {
                    Ok(Some(bytes)) => {
                        if let Err(err) = writer.write_all(&bytes) {
                            return Err(DownloadError::Io(err.to_string()));
                        }
                        written += bytes.len() as u64;
                        consecutive_failures = 0;
                        if last_emit.elapsed() >= PROGRESS_THROTTLE {
                            on_progress(written, total_bytes);
                            last_emit = Instant::now();
                        }
                    }
                    Ok(None) => {
                        if total_bytes.is_some_and(|total| written < total) {
                            if direct_retry_pause(
                                cancel,
                                &mut consecutive_failures,
                                &mut total_retries,
                            )
                            .await?
                            {
                                continue 'download;
                            }
                            return Err(DownloadError::Network(
                                "Download ended before all bytes were received".into(),
                            ));
                        }
                        break 'download;
                    }
                    Err(err) => {
                        let mapped = map_request_error(err);
                        if matches!(mapped, DownloadError::Network(_) | DownloadError::Timeout)
                            && direct_retry_pause(
                                cancel,
                                &mut consecutive_failures,
                                &mut total_retries,
                            )
                            .await?
                        {
                            continue 'download;
                        }
                        return Err(mapped);
                    }
                }
            }
        }
        Ok(())
    }
    .await;

    if let Err(err) = outcome {
        drop(writer);
        let _ = fs::remove_file(&tmp);
        return Err(err);
    }

    if let Err(err) = writer.flush().and_then(|()| writer.get_ref().sync_all()) {
        drop(writer);
        let _ = fs::remove_file(&tmp);
        return Err(DownloadError::Io(err.to_string()));
    }
    drop(writer);

    fs::rename(&tmp, destination).map_err(|e| {
        let _ = fs::remove_file(&tmp);
        DownloadError::Io(e.to_string())
    })?;

    on_progress(written, total_bytes.or(Some(written)));
    Ok(written)
}

/// Reads the first byte offset from a `Content-Range: bytes start-end/total` header.
fn content_range_start(response: &reqwest::Response) -> Option<u64> {
    let value = response
        .headers()
        .get(reqwest::header::CONTENT_RANGE)?
        .to_str()
        .ok()?;
    let rest = value.trim().strip_prefix("bytes ")?;
    let (range, _) = rest.split_once('/')?;
    let (start, _) = range.split_once('-')?;
    start.trim().parse::<u64>().ok()
}

/// Reads the total length from a `Content-Range` header (`bytes a-b/total` or
/// `bytes */total`).
fn content_range_total(response: &reqwest::Response) -> Option<u64> {
    let value = response
        .headers()
        .get(reqwest::header::CONTENT_RANGE)?
        .to_str()
        .ok()?;
    let total = value.rsplit('/').next()?.trim();
    if total == "*" {
        None
    } else {
        total.parse::<u64>().ok()
    }
}

fn direct_reset_writer(writer: &mut BufWriter<File>) -> std::io::Result<()> {
    writer.seek(std::io::SeekFrom::Start(0))?;
    writer.get_ref().set_len(0)
}

/// Bounded retry pause for direct downloads. Returns `Ok(true)` when a retry
/// is allowed, `Ok(false)` when the retry budget is exhausted, and
/// `Err(Cancelled)` when cancelled while waiting.
async fn direct_retry_pause(
    cancel: &mut watch::Receiver<bool>,
    consecutive_failures: &mut usize,
    total_retries: &mut usize,
) -> Result<bool, DownloadError> {
    const DIRECT_MAX_CONSECUTIVE_RETRIES: usize = 4;
    const DIRECT_MAX_TOTAL_RETRIES: usize = 12;

    if *consecutive_failures >= DIRECT_MAX_CONSECUTIVE_RETRIES
        || *total_retries >= DIRECT_MAX_TOTAL_RETRIES
    {
        return Ok(false);
    }
    *consecutive_failures += 1;
    *total_retries += 1;
    let delay = Duration::from_millis(250 * *consecutive_failures as u64);
    let mut wait_cancel = cancel.clone();
    let cancelled = tokio::select! {
        biased;
        changed = wait_cancel.changed() => changed.is_err() || *wait_cancel.borrow(),
        _ = tokio::time::sleep(delay) => *cancel.borrow(),
    };
    if cancelled {
        return Err(DownloadError::Cancelled);
    }
    Ok(true)
}

async fn download_via_yt_dlp(
    binary: &str,
    video_id: &str,
    destination: &Path,
    cancel: &mut watch::Receiver<bool>,
    on_progress: &mut impl FnMut(u64, Option<u64>),
) -> Result<u64, DownloadError> {
    use tokio::io::{AsyncBufReadExt, AsyncReadExt, BufReader};
    use tokio::process::Command;

    let watch_url = reqwest::Url::parse_with_params(
        "https://www.youtube.com/watch",
        &[("v", video_id)],
    )
    .map_err(|e| DownloadError::InvalidInput(format!("Invalid YouTube video ID: {e}")))?;

    let ext = destination
        .extension()
        .and_then(|e| e.to_str())
        .filter(|e| !e.is_empty())
        .unwrap_or("m4a");
    let stem = destination
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("track");
    let tmp = destination.with_file_name(format!(".dotmusic-tmp-{stem}.{ext}"));
    let _ = fs::remove_file(&tmp);
    on_progress(0, None);

    let mut command = Command::new(binary);
    command
        .arg("--ignore-config")
        .arg("--no-playlist")
        .arg("--no-warnings")
        .arg("--no-part")
        .arg("--no-mtime")
        .arg("--newline")
        .arg("--progress")
        .arg("--color")
        .arg("no_color")
        .arg("--progress-template")
        .arg(YT_DLP_PROGRESS_TEMPLATE)
        .arg("-f")
        .arg("bestaudio[ext=m4a]/bestaudio/best")
        .arg("-o")
        .arg(&tmp)
        .arg("--")
        .arg(watch_url.as_str())
        .stdin(std::process::Stdio::null())
        .stdout(std::process::Stdio::piped())
        .stderr(std::process::Stdio::piped())
        .kill_on_drop(true);

    let mut child = command.spawn().map_err(|e| {
        if e.kind() == std::io::ErrorKind::NotFound {
            DownloadError::NotFound
        } else {
            DownloadError::Network(format!("Could not run yt-dlp: {e}"))
        }
    })?;

    let stdout = child.stdout.take();
    let stderr = child.stderr.take();
    let stderr_task = tokio::spawn(async move {
        let mut buf = String::new();
        if let Some(mut err) = stderr {
            let _ = err.read_to_string(&mut buf).await;
        }
        buf
    });

    if let Some(out) = stdout {
        let mut lines = BufReader::new(out).lines();
        let mut last_emit = Instant::now();
        loop {
            let next = tokio::select! {
                biased;
                changed = cancel.changed() => {
                    if changed.is_err() || *cancel.borrow() {
                        let _ = child.kill().await;
                        let _ = fs::remove_file(&tmp);
                        return Err(DownloadError::Cancelled);
                    }
                    continue;
                }
                line = lines.next_line() => line,
            };
            match next {
                Ok(Some(line)) => {
                    if let Some((received, total)) = parse_yt_dlp_progress(&line) {
                        let reached_end = total.is_some_and(|size| size > 0 && received >= size);
                        if received == 0 || reached_end || last_emit.elapsed() >= PROGRESS_THROTTLE {
                            on_progress(received, total);
                            last_emit = Instant::now();
                        }
                    }
                }
                Ok(None) => break,
                Err(_) => break,
            }
        }
    }

    let status = tokio::select! {
        biased;
        changed = cancel.changed() => {
            if changed.is_err() || *cancel.borrow() {
                let _ = child.kill().await;
                let _ = fs::remove_file(&tmp);
                return Err(DownloadError::Cancelled);
            }
            child.wait().await.map_err(|e| DownloadError::Network(format!("yt-dlp wait failed: {e}")))?
        }
        res = child.wait() => res.map_err(|e| DownloadError::Network(format!("yt-dlp wait failed: {e}")))?,
    };

    let stderr_text = stderr_task.await.unwrap_or_default();
    if !status.success() {
        let _ = fs::remove_file(&tmp);
        let detail = stderr_text
            .lines()
            .rev()
            .map(str::trim)
            .find(|l| !l.is_empty())
            .unwrap_or("yt-dlp download failed");
        return Err(DownloadError::Network(format!("yt-dlp failed: {detail}")));
    }

    let written = fs::metadata(&tmp)
        .map_err(|e| DownloadError::Io(e.to_string()))?
        .len();
    fs::rename(&tmp, destination).map_err(|e| {
        let _ = fs::remove_file(&tmp);
        DownloadError::Io(e.to_string())
    })?;
    on_progress(written, Some(written));
    Ok(written)
}

fn parse_yt_dlp_progress(line: &str) -> Option<(u64, Option<u64>)> {
    const MARKER: &str = "dotmusic-progress:";
    if let Some((_, payload)) = line.split_once(MARKER) {
        let mut parts = payload.trim().split('|');
        let received = parts.next()?.trim().parse::<u64>().ok()?;
        let declared = parts.next().and_then(|v| v.trim().parse::<u64>().ok());
        let estimated = parts.next().and_then(|v| v.trim().parse::<u64>().ok());
        let total = declared
            .filter(|size| *size > 0)
            .or_else(|| estimated.filter(|size| *size > 0));
        return Some((received, total));
    }

    // Fallback for custom/older yt-dlp builds:
    // "[download]  15.2% of    3.29MiB at    1.13MiB/s ETA 00:02"
    let rest = line.trim().strip_prefix("[download]")?.trim();
    let pct_str = rest.split('%').next()?.trim();
    let pct: f64 = pct_str.parse().ok()?;
    let after_of = rest.split(" of ").nth(1)?.trim();
    // Estimated sizes are printed as "~   3.29MiB" (a separate token).
    let size_token = after_of
        .split_whitespace()
        .find(|token| !token.is_empty() && *token != "~")?;
    let total = parse_human_bytes(size_token)?;
    let received = ((total as f64) * (pct.clamp(0.0, 100.0) / 100.0)) as u64;
    Some((received, Some(total)))
}

fn parse_human_bytes(token: &str) -> Option<u64> {
    let idx = token
        .find(|c: char| !c.is_ascii_digit() && c != '.')
        .unwrap_or(token.len());
    let num: f64 = token[..idx].parse().ok()?;
    let unit = token[idx..].trim();
    let mult = match unit {
        "" | "B" => 1.0,
        "KiB" | "KB" | "kB" => 1024.0,
        "MiB" | "MB" => 1024.0 * 1024.0,
        "GiB" | "GB" => 1024.0 * 1024.0 * 1024.0,
        _ => return None,
    };
    Some((num * mult) as u64)
}

/// Downloads fragmented MP4 FLAC segments and rebuilds a native `.flac` file.
///
/// The init segment contributes the `fLaC` + STREAMINFO header and every media
/// segment contributes the raw FLAC frames from its `mdat` box. Up to
/// [`SEGMENT_PREFETCH`] segments are fetched in parallel and written in order,
/// keeping memory bounded while hiding network latency.
async fn download_fragmented_flac(
    client: &reqwest::Client,
    init: &AssetSegment,
    media: &[AssetSegment],
    expected_bytes: Option<u64>,
    destination: &Path,
    cancel: &mut watch::Receiver<bool>,
    on_progress: &mut impl FnMut(u64, Option<u64>),
) -> Result<u64, DownloadError> {
    if media.is_empty() {
        return Err(DownloadError::Verification(
            "FLAC stream has no audio segments".into(),
        ));
    }

    let tmp = part_path(destination);
    let file = File::create(&tmp).map_err(|e| DownloadError::Io(e.to_string()))?;
    let mut writer = BufWriter::with_capacity(BUF_WRITER_CAPACITY, file);
    let mut written: u64 = 0;
    on_progress(0, expected_bytes);

    let result: Result<(), DownloadError> = async {
        let init_bytes =
            fetch_segment_with_retry(client, init, MAX_INIT_SEGMENT_BYTES, cancel).await?;
        let header = fmp4_flac::header_from_init(&init_bytes)?;
        writer
            .write_all(&header)
            .map_err(|e| DownloadError::Io(e.to_string()))?;
        written += header.len() as u64;
        on_progress(written, expected_bytes);

        let cancel_snapshot = cancel.clone();
        let mut stream = futures_util::stream::iter(media.iter().cloned().map(move |segment| {
            let client = client.clone();
            let cancel = cancel_snapshot.clone();
            async move {
                fetch_segment_with_retry(&client, &segment, MAX_MEDIA_SEGMENT_BYTES, &cancel).await
            }
        }))
        .buffered(SEGMENT_PREFETCH);
        while let Some(result) = stream.next().await {
            let bytes = result?;
            written += fmp4_flac::write_segment_frames(&bytes, &mut writer)?;
            on_progress(written, expected_bytes);
        }

        writer
            .flush()
            .and_then(|()| writer.get_ref().sync_all())
            .map_err(|e| DownloadError::Io(e.to_string()))?;
        Ok(())
    }
    .await;

    drop(writer);
    if let Err(err) = result {
        let _ = fs::remove_file(&tmp);
        return Err(err);
    }

    fs::rename(&tmp, destination).map_err(|e| {
        let _ = fs::remove_file(&tmp);
        DownloadError::Io(e.to_string())
    })?;

    on_progress(written, expected_bytes.or(Some(written)));
    Ok(written)
}

/// Downloads Jumo encrypted FLAC segments, decrypting each frame and rebuilding
/// a native `.flac` file.
#[allow(clippy::too_many_arguments)]
async fn download_jumo_flac(
    client: &reqwest::Client,
    header: &[u8],
    content_key: &[u8],
    table: &[u64],
    media: &[AssetSegment],
    expected_bytes: Option<u64>,
    destination: &Path,
    cancel: &mut watch::Receiver<bool>,
    on_progress: &mut impl FnMut(u64, Option<u64>),
) -> Result<u64, DownloadError> {
    if media.is_empty() {
        return Err(DownloadError::Verification(
            "Jumo stream has no audio segments".into(),
        ));
    }
    if media.len() != table.len() {
        return Err(DownloadError::Verification(format!(
            "Jumo manifest lists {} segments but init table has {}",
            media.len(),
            table.len()
        )));
    }

    let tmp = part_path(destination);
    let file = File::create(&tmp).map_err(|e| DownloadError::Io(e.to_string()))?;
    let mut writer = BufWriter::with_capacity(BUF_WRITER_CAPACITY, file);
    let mut written: u64 = 0;
    on_progress(0, expected_bytes);

    let result: Result<(), DownloadError> = async {
        writer
            .write_all(header)
            .map_err(|e| DownloadError::Io(e.to_string()))?;
        written += header.len() as u64;
        on_progress(written, expected_bytes);

        let cancel_snapshot = cancel.clone();
        let mut stream = futures_util::stream::iter(media.iter().cloned().map(move |segment| {
            let client = client.clone();
            let cancel = cancel_snapshot.clone();
            async move {
                fetch_segment_with_retry(&client, &segment, MAX_JUMO_SEGMENT_BYTES, &cancel).await
            }
        }))
        .buffered(SEGMENT_PREFETCH);
        let mut index = 0usize;
        while let Some(result) = stream.next().await {
            let bytes = result?;
            let layout = jumo_container::parse_segment(&bytes)?;
            let mdat_bytes = layout.mdat_end.saturating_sub(layout.data_start) as u64;
            if mdat_bytes != table[index] {
                return Err(DownloadError::Verification(format!(
                    "Jumo segment {} truncated: {mdat_bytes} vs {} bytes",
                    index + 1,
                    table[index]
                )));
            }
            written += jumo_container::write_decrypted_segment(
                &bytes,
                content_key,
                &layout,
                &mut writer,
            )?;
            on_progress(written, expected_bytes);
            index += 1;
        }

        writer
            .flush()
            .and_then(|()| writer.get_ref().sync_all())
            .map_err(|e| DownloadError::Io(e.to_string()))?;
        Ok(())
    }
    .await;

    drop(writer);
    if let Err(err) = result {
        let _ = fs::remove_file(&tmp);
        return Err(err);
    }

    fs::rename(&tmp, destination).map_err(|e| {
        let _ = fs::remove_file(&tmp);
        DownloadError::Io(e.to_string())
    })?;

    on_progress(written, expected_bytes.or(Some(written)));
    Ok(written)
}

/// Fetches one segment, retrying once after a short pause on transient
/// network or timeout failures. Rate limits and verification errors fail fast.
async fn fetch_segment_with_retry(
    client: &reqwest::Client,
    segment: &AssetSegment,
    max_bytes: usize,
    cancel: &watch::Receiver<bool>,
) -> Result<Vec<u8>, DownloadError> {
    let mut attempt = 0;
    loop {
        match fetch_segment_once(client, segment, max_bytes, cancel).await {
            Err(err)
                if attempt == 0
                    && matches!(err, DownloadError::Timeout | DownloadError::Network(_)) =>
            {
                attempt += 1;
                let mut wait_cancel = cancel.clone();
                let cancelled = tokio::select! {
                    biased;
                    changed = wait_cancel.changed() => changed.is_err() || *wait_cancel.borrow(),
                    _ = tokio::time::sleep(SEGMENT_RETRY_DELAY) => *cancel.borrow(),
                };
                if cancelled {
                    return Err(DownloadError::Cancelled);
                }
            }
            other => return other,
        }
    }
}

/// Fetches one signed segment with a hard byte cap and cancellation support.
async fn fetch_segment_once(
    client: &reqwest::Client,
    segment: &AssetSegment,
    max_bytes: usize,
    cancel: &watch::Receiver<bool>,
) -> Result<Vec<u8>, DownloadError> {
    if *cancel.borrow() {
        return Err(DownloadError::Cancelled);
    }
    let mut cancel = cancel.clone();

    let url = validate_remote_url(&segment.url)?;
    let mut request = client.get(url);
    for (name, value) in &segment.headers {
        request = request.header(name.as_str(), value.as_str());
    }

    let mut response = tokio::select! {
        biased;
        changed = cancel.changed() => {
            let _ = changed;
            return Err(DownloadError::Cancelled);
        }
        res = request.send() => res.map_err(map_request_error)?,
    };

    if !response.status().is_success() {
        return Err(map_status(response.status(), &response));
    }

    let declared = response.content_length();
    if declared.is_some_and(|len| len > max_bytes as u64) {
        return Err(DownloadError::Verification(format!(
            "FLAC segment exceeds the {max_bytes}-byte limit"
        )));
    }

    let initial_capacity = declared
        .unwrap_or(0)
        .min(1024 * 1024)
        .try_into()
        .unwrap_or(0);
    let mut body = Vec::with_capacity(initial_capacity);

    loop {
        let next = tokio::select! {
            biased;
            changed = cancel.changed() => {
                let _ = changed;
                if *cancel.borrow() {
                    return Err(DownloadError::Cancelled);
                }
                continue;
            }
            chunk = response.chunk() => chunk,
        };

        match next {
            Ok(Some(bytes)) => {
                if body.len().saturating_add(bytes.len()) > max_bytes {
                    return Err(DownloadError::Verification(format!(
                        "FLAC segment exceeds the {max_bytes}-byte limit"
                    )));
                }
                body.extend_from_slice(&bytes);
            }
            Ok(None) => break,
            Err(err) => return Err(map_request_error(err)),
        }
    }

    Ok(body)
}

fn map_request_error(err: reqwest::Error) -> DownloadError {
    if err.is_timeout() {
        DownloadError::Timeout
    } else {
        DownloadError::Network(err.to_string())
    }
}

fn map_status(status: StatusCode, response: &reqwest::Response) -> DownloadError {
    match status {
        StatusCode::NOT_FOUND | StatusCode::GONE => DownloadError::NotFound,
        StatusCode::UNAUTHORIZED | StatusCode::FORBIDDEN => DownloadError::Network(format!(
            "Download rejected by server (HTTP {})",
            status.as_u16()
        )),
        StatusCode::TOO_MANY_REQUESTS => {
            let retry_after_secs = response
                .headers()
                .get(reqwest::header::RETRY_AFTER)
                .and_then(|v| v.to_str().ok())
                .and_then(|s| s.trim().parse::<u64>().ok());
            DownloadError::RateLimited { retry_after_secs }
        }
        other => DownloadError::Network(format!("HTTP {other}")),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::downloads::types::QualityTier;
    use crate::downloads::verify::verify_audio_file;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::TcpListener;

    fn test_box(kind: &[u8; 4], payload: &[u8]) -> Vec<u8> {
        let mut out = Vec::with_capacity(8 + payload.len());
        out.extend_from_slice(&(8 + payload.len() as u32).to_be_bytes());
        out.extend_from_slice(kind);
        out.extend_from_slice(payload);
        out
    }

    fn test_flac_init() -> Vec<u8> {
        let mut metadata = vec![0x80, 0x00, 0x00, 34];
        metadata.extend_from_slice(&[0u8; 10]);
        let packed = (48_000u64 << 44) | (1u64 << 41) | (23u64 << 36) | 48_000u64;
        metadata.extend_from_slice(&packed.to_be_bytes());
        metadata.extend_from_slice(&[0u8; 16]);

        let mut dfla_payload = vec![0u8; 4];
        dfla_payload.extend_from_slice(&metadata);
        let dfla = test_box(b"dfLa", &dfla_payload);
        let mut flac_payload = vec![0u8; 28];
        flac_payload.extend_from_slice(&dfla);
        let flac = test_box(b"fLaC", &flac_payload);
        let mut stsd_payload = vec![0u8; 8];
        stsd_payload.extend_from_slice(&flac);
        let stbl = test_box(b"stbl", &test_box(b"stsd", &stsd_payload));
        let minf = test_box(b"minf", &stbl);
        let mdia = test_box(b"mdia", &minf);
        let trak = test_box(b"trak", &mdia);
        let moov = test_box(b"moov", &trak);
        let mut init = test_box(b"ftyp", &[0u8; 16]);
        init.extend_from_slice(&moov);
        init
    }

    fn test_media_segment(frames: &[u8]) -> Vec<u8> {
        let mut segment = test_box(b"moof", &[0u8; 24]);
        segment.extend_from_slice(&test_box(b"mdat", frames));
        segment
    }

    #[test]
    fn sanitizes_unsafe_filename_chars() {
        assert_eq!(safe_filename_component("AC/DC: Back*In?Black"), "AC_DC_ Back_In_Black");
        assert_eq!(safe_filename_component("   ...  "), "track");
    }

    #[tokio::test]
    async fn streams_chunks_to_disk_and_renames_atomically() {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let payload = vec![b'A'; 128 * 1024];
        let body = payload.clone();

        let server = tokio::spawn(async move {
            let (mut socket, _) = listener.accept().await.unwrap();
            let mut req_buf = [0u8; 512];
            let _ = socket.read(&mut req_buf).await;
            let header = format!(
                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                body.len()
            );
            socket.write_all(header.as_bytes()).await.unwrap();
            for chunk in body.chunks(16 * 1024) {
                socket.write_all(chunk).await.unwrap();
            }
        });

        let dest = std::env::temp_dir().join(format!("dot_music_transfer_{}.flac", std::process::id()));
        let asset = ResolvedAsset {
            url: format!("http://{addr}/song.flac"),
            headers: Vec::new(),
            quality: QualityTier::Lossless,
            sample_rate: None,
            bit_depth: None,
            ext: "flac".into(),
            expected_bytes: None,
            format: crate::downloads::types::AssetFormat::Direct,
        };
        let client = reqwest::Client::new();
        let (_tx, mut rx) = watch::channel(false);
        let mut last_seen = 0u64;

        let written = download_to_disk(&client, &asset, &dest, &mut rx, |bytes, _| {
            last_seen = bytes;
        })
        .await
        .expect("transfer should succeed");

        server.await.unwrap();
        assert_eq!(written, payload.len() as u64);
        assert_eq!(last_seen, payload.len() as u64);
        assert!(dest.exists());
        assert!(!part_path(&dest).exists());
        let saved = fs::read(&dest).unwrap();
        let _ = fs::remove_file(&dest);
        assert_eq!(saved, payload);
    }

    #[tokio::test]
    async fn resumes_a_direct_download_from_the_last_written_byte() {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let payload: Vec<u8> = (0..10_000usize).map(|i| (i % 251) as u8).collect();
        let payload_len = payload.len();
        let first = payload[..5_000].to_vec();
        let second = payload[5_000..].to_vec();

        let server = tokio::spawn(async move {
            let mut ranges = Vec::new();
            for body in [first, second] {
                let (mut socket, _) = listener.accept().await.unwrap();
                let mut req_buf = [0u8; 1024];
                let read = socket.read(&mut req_buf).await.unwrap();
                let request = String::from_utf8_lossy(&req_buf[..read]).to_string();
                let range = request
                    .lines()
                    .find_map(|line| line.strip_prefix("range:").or_else(|| line.strip_prefix("Range:")))
                    .map(str::trim)
                    .unwrap_or("")
                    .to_string();
                ranges.push(range.clone());
                let start: usize = range
                    .strip_prefix("bytes=")
                    .and_then(|r| r.strip_suffix('-'))
                    .and_then(|r| r.parse().ok())
                    .unwrap_or(0);
                let end = start + body.len() - 1;
                let header = format!(
                    "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {}-{}/{}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    start,
                    end,
                    payload_len,
                    body.len()
                );
                socket.write_all(header.as_bytes()).await.unwrap();
                socket.write_all(&body).await.unwrap();
            }
            ranges
        });

        let dest = std::env::temp_dir().join(format!(
            "dot_music_resume_{}.flac",
            std::process::id()
        ));
        let _ = fs::remove_file(&dest);
        let asset = ResolvedAsset {
            url: format!("http://{addr}/song.flac"),
            headers: Vec::new(),
            quality: QualityTier::Lossless,
            sample_rate: None,
            bit_depth: None,
            ext: "flac".into(),
            expected_bytes: Some(payload_len as u64),
            format: crate::downloads::types::AssetFormat::Direct,
        };
        let client = reqwest::Client::new();
        let (_tx, mut rx) = watch::channel(false);

        let written = download_to_disk(&client, &asset, &dest, &mut rx, |_, _| {})
            .await
            .expect("resumed transfer should succeed");

        let ranges = server.await.unwrap();
        let saved = fs::read(&dest).unwrap();
        let _ = fs::remove_file(&dest);
        assert_eq!(written, payload_len as u64);
        assert_eq!(saved, payload);
        assert_eq!(ranges, vec!["bytes=0-".to_string(), "bytes=5000-".to_string()]);
        assert!(!part_path(&dest).exists());
    }

    #[tokio::test]
    async fn rebuilds_native_flac_from_fragmented_segments() {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();

        let init = test_flac_init();
        let frames_one = vec![0xFF, 0xF8, 0x11, 0x22, 0x33, 0x44, 0x55];
        let frames_two = vec![0xFF, 0xF8, 0x66, 0x77, 0x88];
        let segment_one = test_media_segment(&frames_one);
        let segment_two = test_media_segment(&frames_two);

        let server = tokio::spawn(async move {
            for _ in 0..3 {
                let (mut socket, _) = listener.accept().await.unwrap();
                let mut req_buf = [0u8; 1024];
                let read = socket.read(&mut req_buf).await.unwrap();
                let request = String::from_utf8_lossy(&req_buf[..read]);
                let path = request
                    .lines()
                    .next()
                    .and_then(|line| line.split_whitespace().nth(1))
                    .unwrap_or("");
                let body: &[u8] = match path {
                    "/init" => &init,
                    "/1" => &segment_one,
                    "/2" => &segment_two,
                    other => panic!("unexpected request path {other}"),
                };
                let header = format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: audio/mp4\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    body.len()
                );
                socket.write_all(header.as_bytes()).await.unwrap();
                socket.write_all(body).await.unwrap();
            }
        });

        let base = format!("http://{addr}");
        let asset = ResolvedAsset {
            url: format!("{base}/init"),
            headers: Vec::new(),
            quality: QualityTier::HiResLossless,
            sample_rate: Some(48_000),
            bit_depth: Some(24),
            ext: "flac".into(),
            expected_bytes: None,
            format: AssetFormat::FragmentedFlac {
                init: AssetSegment {
                    url: format!("{base}/init"),
                    headers: Vec::new(),
                },
                media: vec![
                    AssetSegment {
                        url: format!("{base}/1"),
                        headers: vec![("Authorization".into(), "Bearer a".into())],
                    },
                    AssetSegment {
                        url: format!("{base}/2"),
                        headers: Vec::new(),
                    },
                ],
            },
        };
        let dest = std::env::temp_dir().join(format!(
            "dot_music_segmented_{}.flac",
            std::process::id()
        ));
        let client = reqwest::Client::new();
        let (_tx, mut rx) = watch::channel(false);
        let mut last_seen = 0u64;

        let written = download_to_disk(&client, &asset, &dest, &mut rx, |bytes, _| {
            last_seen = bytes;
        })
        .await
        .expect("segmented transfer should succeed");

        server.await.unwrap();
        let expected_len = 42 + frames_one.len() + frames_two.len();
        assert_eq!(written, expected_len as u64);
        assert_eq!(last_seen, expected_len as u64);
        assert!(!part_path(&dest).exists());

        let saved = fs::read(&dest).unwrap();
        let verification = {
            let result = verify_audio_file(&dest, QualityTier::HiResLossless);
            let _ = fs::remove_file(&dest);
            result
        };
        assert_eq!(&saved[..4], b"fLaC");
        let mut expected_frames = frames_one;
        expected_frames.extend_from_slice(&frames_two);
        assert_eq!(&saved[42..], &expected_frames[..]);
        assert!(verification.valid);
        assert!(verification.meets_target_quality);
        let header = verification.header.unwrap();
        assert_eq!(header.sample_rate, 48_000);
        assert_eq!(header.bit_depth, 24);
        assert_eq!(header.channels, 2);
    }

    #[tokio::test]
    async fn cancelled_download_leaves_no_partial_file() {
        let dest = std::env::temp_dir().join(format!("dot_music_cancel_{}.flac", std::process::id()));
        let asset = ResolvedAsset {
            url: "http://127.0.0.1:9/unused.flac".into(),
            headers: Vec::new(),
            quality: QualityTier::Lossless,
            sample_rate: None,
            bit_depth: None,
            ext: "flac".into(),
            expected_bytes: None,
            format: crate::downloads::types::AssetFormat::Direct,
        };
        let client = reqwest::Client::new();
        let (_tx, mut rx) = watch::channel(true);

        let err = download_to_disk(&client, &asset, &dest, &mut rx, |_, _| {})
            .await
            .unwrap_err();
        assert_eq!(err, DownloadError::Cancelled);
        assert!(!dest.exists());
        assert!(!part_path(&dest).exists());
    }

    #[test]
    fn parses_yt_dlp_progress_template_and_human_fallback() {
        assert_eq!(
            parse_yt_dlp_progress("dotmusic-progress:1024|309288|NA"),
            Some((1024, Some(309288)))
        );
        assert_eq!(
            parse_yt_dlp_progress("dotmusic-progress:1024|NA|309288"),
            Some((1024, Some(309288)))
        );
        assert_eq!(
            parse_yt_dlp_progress("dotmusic-progress:1024|NA|NA"),
            Some((1024, None))
        );
        assert_eq!(
            parse_yt_dlp_progress("dotmusic-progress:1024|0|309288"),
            Some((1024, Some(309288)))
        );
        assert_eq!(parse_yt_dlp_progress("dotmusic-progress:garbled"), None);

        assert_eq!(
            parse_yt_dlp_progress("[download] 100% of  302.04KiB in 00:00:00 at 3.01MiB/s"),
            Some((309_288, Some(309_288)))
        );
        let (received, total) =
            parse_yt_dlp_progress("[download]  15.2% of ~   3.29MiB at    1.13MiB/s ETA 00:02")
                .expect("estimated size progress should parse");
        assert_eq!(total, Some((3.29_f64 * 1024.0 * 1024.0) as u64));
        assert!(received > 0);
        assert_eq!(
            parse_yt_dlp_progress("[download] Destination: /tmp/song.m4a"),
            None
        );
    }
}
