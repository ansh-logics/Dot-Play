//! Isolated offline high-resolution download subsystem.
//!
//! Strictly separated from live playback (`ytmusic/`, `playback.rs`, `player_server.rs`)
//! so low-spec machines stay lightweight when streaming while supporting verified
//! offline lossless / Hi-Res downloads via compiled-in [`traits::DownloadProvider`]s.

pub mod fmp4_flac;
pub mod jumo_container;
pub mod jumo_crypto;
pub mod providers;
pub mod queue;
pub mod registry;
pub mod store;
pub mod tags;
pub mod traits;
pub mod transfer;
pub mod types;
pub mod verify;
pub mod yt_dlp_setup;

use queue::DownloadQueue;
use registry::ProviderRegistry;
use std::path::PathBuf;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, OnceLock};
use store::OfflineStore;
use tauri::{AppHandle, Emitter, Manager, State};
use types::{
    DownloadJob, DownloadedTrack, EnqueueRequest, ProviderInfo, QualityTier, QueueSnapshot,
    TrackRef, VerificationResult,
};

const PROGRESS_EVENT: &str = "downloads://progress";

static NEXT_JOB_ID: AtomicU64 = AtomicU64::new(1);

/// Managed Tauri state for offline downloads. Zero background work runs until enqueue.
pub struct DownloadState {
    registry: Arc<ProviderRegistry>,
    store: OnceLock<Arc<OfflineStore>>,
    queue: OnceLock<Arc<DownloadQueue>>,
    default_dir: OnceLock<PathBuf>,
}

impl Default for DownloadState {
    fn default() -> Self {
        Self {
            registry: Arc::new(ProviderRegistry::new(providers::builtin_providers())),
            store: OnceLock::new(),
            queue: OnceLock::new(),
            default_dir: OnceLock::new(),
        }
    }
}

impl DownloadState {
    fn ensure_store(&self, app: &AppHandle) -> Result<Arc<OfflineStore>, String> {
        if let Some(store) = self.store.get() {
            return Ok(Arc::clone(store));
        }
        let app_dir = app
            .path()
            .app_data_dir()
            .map_err(|e| format!("Couldn't locate app data folder: {e}"))?;
        let index_path = app_dir.join("downloads").join("index.json");
        let store = Arc::new(OfflineStore::new(index_path));
        let _ = self.store.set(Arc::clone(&store));
        Ok(self.store.get().map(Arc::clone).unwrap_or(store))
    }

    fn ensure_queue(&self, app: &AppHandle) -> Result<Arc<DownloadQueue>, String> {
        yt_dlp_setup::ensure_registered(app);
        if let Some(queue) = self.queue.get() {
            return Ok(Arc::clone(queue));
        }
        let store = self.ensure_store(app)?;
        let handle = app.clone();
        let sink = Arc::new(move |job: &DownloadJob| {
            let _ = handle.emit(PROGRESS_EVENT, job);
        });
        let queue = DownloadQueue::new(Arc::clone(&self.registry), store, sink);
        let _ = self.queue.set(Arc::clone(&queue));
        Ok(self.queue.get().map(Arc::clone).unwrap_or(queue))
    }

    fn default_output_dir(&self, app: &AppHandle) -> Result<PathBuf, String> {
        if let Some(dir) = self.default_dir.get() {
            return Ok(dir.clone());
        }
        let base = app
            .path()
            .audio_dir()
            .or_else(|_| app.path().download_dir())
            .or_else(|_| app.path().app_data_dir())
            .map_err(|e| format!("Couldn't resolve downloads folder: {e}"))?;
        let dir = base.join("dot-music");
        let _ = self.default_dir.set(dir.clone());
        Ok(dir)
    }
}

/// Lists all compiled-in offline download providers in current priority order.
#[tauri::command]
pub(crate) fn downloads_list_providers(state: State<'_, DownloadState>) -> Vec<ProviderInfo> {
    state.registry.list()
}

/// Updates the download provider priority order (keeps only compiled-in IDs).
#[tauri::command]
pub(crate) fn downloads_set_provider_order(
    state: State<'_, DownloadState>,
    order: Vec<String>,
) -> Vec<String> {
    state.registry.set_priority_order(order)
}

/// Sets how many downloads run at once (clamped to 1..=4 by the queue).
#[tauri::command]
pub(crate) fn downloads_set_max_concurrency(
    app: AppHandle,
    state: State<'_, DownloadState>,
    max_concurrency: usize,
) -> Result<usize, String> {
    let queue = state.ensure_queue(&app)?;
    Ok(queue.set_max_concurrency(max_concurrency))
}

/// Enqueues an offline download job (default concurrency = 2).
#[tauri::command]
pub(crate) async fn downloads_enqueue(
    app: AppHandle,
    state: State<'_, DownloadState>,
    mut track: TrackRef,
    quality: QualityTier,
    save_dir: Option<String>,
    allow_quality_fallback: Option<bool>,
    provider_id: Option<String>,
) -> Result<DownloadJob, String> {
    if is_placeholder_artist(&track.artist) {
        if let Some(resolved) = resolve_youtube_artist(&track.id).await {
            track.artist = resolved;
        }
    }
    let queue = state.ensure_queue(&app)?;
    let output_dir = match save_dir.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
        Some(custom) => PathBuf::from(custom),
        None => state.default_output_dir(&app)?,
    };
    let job_id = format!("dl-{}", NEXT_JOB_ID.fetch_add(1, Ordering::Relaxed));
    Ok(queue.enqueue(EnqueueRequest {
        job_id,
        track,
        target_quality: quality,
        output_dir,
        allow_quality_fallback: allow_quality_fallback.unwrap_or(false),
        provider_id: provider_id
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty()),
    }))
}

fn is_placeholder_artist(artist: &str) -> bool {
    matches!(
        artist.trim().to_ascii_lowercase().as_str(),
        "" | "artist" | "unknown" | "unknown artist"
    )
}

async fn resolve_youtube_artist(video_id: &str) -> Option<String> {
    let id = video_id.trim();
    if id.len() != 11
        || !id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-')
    {
        return None;
    }
    let url = reqwest::Url::parse_with_params(
        "https://www.youtube.com/oembed",
        &[
            ("url", format!("https://www.youtube.com/watch?v={id}").as_str()),
            ("format", "json"),
        ],
    )
    .ok()?;
    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(5))
        .build()
        .ok()?;
    let resp = client.get(url).send().await.ok()?;
    if !resp.status().is_success() {
        return None;
    }
    let json: serde_json::Value = resp.json().await.ok()?;
    let raw = json.get("author_name")?.as_str()?.trim();
    let cleaned = raw.strip_suffix(" - Topic").unwrap_or(raw).trim();
    if cleaned.is_empty() || is_placeholder_artist(cleaned) {
        None
    } else {
        Some(cleaned.to_string())
    }
}

/// Cancels a queued or active download job.
#[tauri::command]
pub(crate) fn downloads_cancel(
    app: AppHandle,
    state: State<'_, DownloadState>,
    job_id: String,
) -> Result<bool, String> {
    let queue = state.ensure_queue(&app)?;
    Ok(queue.cancel(&job_id))
}

/// Returns a snapshot of the current download queue.
#[tauri::command]
pub(crate) fn downloads_get_queue(
    app: AppHandle,
    state: State<'_, DownloadState>,
) -> Result<QueueSnapshot, String> {
    let queue = state.ensure_queue(&app)?;
    Ok(queue.snapshot())
}

/// Lists all verified offline tracks recorded in the local index.
#[tauri::command]
pub(crate) fn downloads_list_offline(
    app: AppHandle,
    state: State<'_, DownloadState>,
) -> Result<Vec<DownloadedTrack>, String> {
    let store = state.ensure_store(&app)?;
    store.list().map_err(|e| e.to_string())
}

/// Removes an entry from the offline index (and optionally deletes the audio file).
#[tauri::command]
pub(crate) fn downloads_remove_offline(
    app: AppHandle,
    state: State<'_, DownloadState>,
    track_id: String,
    delete_file: Option<bool>,
) -> Result<Option<DownloadedTrack>, String> {
    let store = state.ensure_store(&app)?;
    store
        .remove(&track_id, delete_file.unwrap_or(false))
        .map_err(|e| e.to_string())
}

/// Runs bounded-memory FLAC/WAV header verification on a local file path.
#[tauri::command]
pub(crate) fn downloads_verify_file(
    file_path: String,
    target_quality: QualityTier,
) -> VerificationResult {
    verify::verify_audio_file(std::path::Path::new(&file_path), target_quality)
}

/// Reports whether `yt-dlp` is available (app-managed or on system PATH).
#[tauri::command]
pub(crate) fn downloads_yt_dlp_status(app: AppHandle) -> yt_dlp_setup::YtDlpStatus {
    yt_dlp_setup::current_status(&app)
}

/// Downloads and verifies the official `yt-dlp` binary into app data.
#[tauri::command]
pub(crate) async fn downloads_install_yt_dlp(
    app: AppHandle,
) -> Result<yt_dlp_setup::YtDlpStatus, String> {
    yt_dlp_setup::install_yt_dlp(&app).await
}

/// Removes the app-managed `yt-dlp` binary from app data.
#[tauri::command]
pub(crate) fn downloads_remove_yt_dlp(app: AppHandle) -> Result<yt_dlp_setup::YtDlpStatus, String> {
    yt_dlp_setup::remove_yt_dlp(&app)
}
