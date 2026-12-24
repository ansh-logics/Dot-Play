//! Bounded offline download queue designed for low-spec systems.
//!
//! Defaults to 2 concurrent download workers so resolving one slow source does
//! not stall the next song. No background task stays alive while the queue is
//! empty: workers spawn on enqueue and exit once drained.

use crate::downloads::registry::ProviderRegistry;
use crate::downloads::store::OfflineStore;
use crate::downloads::tags::write_audio_tags;
use crate::downloads::transfer::{download_to_disk, safe_filename_component};
use crate::downloads::types::{
    DownloadError, DownloadJob, DownloadStatus, DownloadedTrack, EnqueueRequest, QueueSnapshot,
};
use crate::downloads::verify::verify_audio_file;
use std::collections::{HashMap, VecDeque};
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use tokio::sync::watch;

const DEFAULT_MAX_CONCURRENCY: usize = 2;
const MAX_CONCURRENCY_CAP: usize = 4;

pub type EventSink = Arc<dyn Fn(&DownloadJob) + Send + Sync>;

struct Inner {
    max_concurrency: usize,
    active_workers: usize,
    pending: VecDeque<EnqueueRequest>,
    jobs: HashMap<String, DownloadJob>,
    order: Vec<String>,
    cancels: HashMap<String, watch::Sender<bool>>,
}

pub struct DownloadQueue {
    inner: Mutex<Inner>,
    registry: Arc<ProviderRegistry>,
    store: Arc<OfflineStore>,
    client: reqwest::Client,
    on_update: EventSink,
}

impl DownloadQueue {
    pub fn new(
        registry: Arc<ProviderRegistry>,
        store: Arc<OfflineStore>,
        on_update: EventSink,
    ) -> Arc<Self> {
        // No whole-request timeout: large hi-res FLAC files can take longer
        // than a few minutes on slow connections. Stalled sockets are still
        // caught by the connect and per-read timeouts.
        let client = reqwest::Client::builder()
            .connect_timeout(Duration::from_secs(10))
            .read_timeout(Duration::from_secs(60))
            .pool_idle_timeout(Duration::from_secs(90))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());

        Arc::new(Self {
            inner: Mutex::new(Inner {
                max_concurrency: DEFAULT_MAX_CONCURRENCY,
                active_workers: 0,
                pending: VecDeque::new(),
                jobs: HashMap::new(),
                order: Vec::new(),
                cancels: HashMap::new(),
            }),
            registry,
            store,
            client,
            on_update,
        })
    }

    /// Sets how many jobs run at once and starts extra workers right away when
    /// jobs are already waiting and capacity was raised.
    pub fn set_max_concurrency(self: &Arc<Self>, value: usize) -> usize {
        let clamped = value.clamp(1, MAX_CONCURRENCY_CAP);
        let spawn_workers = {
            let Ok(mut guard) = self.inner.lock() else {
                return clamped;
            };
            guard.max_concurrency = clamped;
            let mut spawn = 0usize;
            while guard.active_workers < guard.max_concurrency && !guard.pending.is_empty() {
                guard.active_workers += 1;
                spawn += 1;
            }
            spawn
        };
        for _ in 0..spawn_workers {
            let queue = Arc::clone(self);
            tokio::spawn(async move {
                queue.worker_loop().await;
            });
        }
        clamped
    }

    pub fn snapshot(&self) -> QueueSnapshot {
        let Ok(guard) = self.inner.lock() else {
            return QueueSnapshot {
                max_concurrency: DEFAULT_MAX_CONCURRENCY,
                jobs: Vec::new(),
            };
        };
        let jobs = guard
            .order
            .iter()
            .filter_map(|id| guard.jobs.get(id).cloned())
            .collect();
        QueueSnapshot {
            max_concurrency: guard.max_concurrency,
            jobs,
        }
    }

    pub fn enqueue(self: &Arc<Self>, request: EnqueueRequest) -> DownloadJob {
        let job = DownloadJob {
            job_id: request.job_id.clone(),
            track: request.track.clone(),
            target_quality: request.target_quality,
            provider_id: request.provider_id.clone(),
            status: DownloadStatus::Queued,
        };
        let (tx, _rx) = watch::channel(false);

        let should_spawn = {
            let mut guard = self.inner.lock().expect("download queue lock");
            guard.order.push(job.job_id.clone());
            guard.jobs.insert(job.job_id.clone(), job.clone());
            guard.cancels.insert(job.job_id.clone(), tx);
            guard.pending.push_back(request);
            if guard.active_workers < guard.max_concurrency {
                guard.active_workers += 1;
                true
            } else {
                false
            }
        };

        (self.on_update)(&job);

        if should_spawn {
            let queue = Arc::clone(self);
            tokio::spawn(async move {
                queue.worker_loop().await;
            });
        }

        job
    }

    pub fn cancel(&self, job_id: &str) -> bool {
        let cancelled_job = {
            let mut guard = match self.inner.lock() {
                Ok(g) => g,
                Err(_) => return false,
            };
            let Some(tx) = guard.cancels.get(job_id) else {
                return false;
            };
            let _ = tx.send(true);
            if let Some(pos) = guard.pending.iter().position(|r| r.job_id == job_id) {
                guard.pending.remove(pos);
                guard.cancels.remove(job_id);
                if let Some(job) = guard.jobs.get_mut(job_id) {
                    job.status = DownloadStatus::Cancelled;
                    Some(job.clone())
                } else {
                    None
                }
            } else {
                None
            }
        };

        if let Some(job) = cancelled_job {
            (self.on_update)(&job);
        }
        true
    }

    async fn worker_loop(self: Arc<Self>) {
        loop {
            let next = {
                let mut guard = match self.inner.lock() {
                    Ok(g) => g,
                    Err(_) => return,
                };
                match guard.pending.pop_front() {
                    Some(req) => {
                        let cancel_rx = guard.cancels.get(&req.job_id).map(|tx| tx.subscribe());
                        Some((req, cancel_rx))
                    }
                    None => {
                        guard.active_workers = guard.active_workers.saturating_sub(1);
                        None
                    }
                }
            };

            let (request, mut cancel_rx) = match next {
                None => return,
                Some((_req, None)) => continue,
                Some((req, Some(rx))) => (req, rx),
            };

            self.run_job(request, &mut cancel_rx).await;
        }
    }

    async fn run_job(&self, request: EnqueueRequest, cancel_rx: &mut watch::Receiver<bool>) {
        let job_id = request.job_id.clone();
        self.update_status(&job_id, None, DownloadStatus::Resolving);

        let mut excluded_providers: Vec<String> = Vec::new();
        let mut last_download_error: Option<DownloadError> = None;

        let (provider_id, asset, destination, bytes) = loop {
            let resolution = if excluded_providers.is_empty() {
                self.registry
                    .resolve_with_provider(
                        &request.track,
                        request.target_quality,
                        request.allow_quality_fallback,
                        request.provider_id.as_deref(),
                        cancel_rx,
                    )
                    .await
            } else {
                self.registry
                    .resolve_excluding(
                        &request.track,
                        request.target_quality,
                        request.allow_quality_fallback,
                        &excluded_providers,
                        cancel_rx,
                    )
                    .await
            };

            let (provider_id, asset) = match resolution {
                Ok(resolved) => resolved,
                Err(DownloadError::Cancelled) => {
                    self.finish_status(&job_id, None, DownloadStatus::Cancelled);
                    return;
                }
                Err(error) => {
                    let error = match last_download_error.take() {
                        Some(previous) if matches!(error, DownloadError::NotFound) => previous,
                        _ => error,
                    };
                    self.finish_status(&job_id, None, DownloadStatus::Failed { error });
                    return;
                }
            };

            let file_name = format!(
                "{} - {}.{}",
                safe_filename_component(&request.track.artist),
                safe_filename_component(&request.track.title),
                asset.ext
            );
            let destination = request.output_dir.join(file_name);

            match download_to_disk(
                &self.client,
                &asset,
                &destination,
                cancel_rx,
                |received, total| {
                    self.update_status(
                        &job_id,
                        Some(provider_id.clone()),
                        DownloadStatus::Downloading {
                            bytes_received: received,
                            total_bytes: total,
                        },
                    );
                },
            )
            .await
            {
                Ok(bytes) => break (provider_id, asset, destination, bytes),
                Err(DownloadError::Cancelled) => {
                    self.finish_status(&job_id, Some(provider_id), DownloadStatus::Cancelled);
                    return;
                }
                Err(error) => {
                    // A pinned provider is final, and so is a local or
                    // verification failure. Transient transfer failures fall
                    // through to the next provider that can serve the track.
                    let can_retry = request.provider_id.is_none()
                        && error.should_fallback()
                        && !excluded_providers.iter().any(|id| id == &provider_id);
                    if can_retry {
                        log::warn!(
                            "Download from provider {provider_id} failed ({error}); trying another provider"
                        );
                        excluded_providers.push(provider_id);
                        last_download_error = Some(error);
                        self.update_status(&job_id, None, DownloadStatus::Resolving);
                        continue;
                    }
                    self.finish_status(&job_id, Some(provider_id), DownloadStatus::Failed { error });
                    return;
                }
            }
        };

        self.update_status(&job_id, Some(provider_id.clone()), DownloadStatus::Verifying);
        let verification = verify_audio_file(&destination, request.target_quality);
        if verification.valid {
            if let Err(err) = write_audio_tags(&destination, &request.track).await {
                log::warn!("Failed to embed audio metadata tags: {err}");
            }
        }
        let file_path = destination.to_string_lossy().into_owned();

        let (quality, sample_rate, bit_depth) = match &verification.header {
            Some(header) => (
                header.detected_tier,
                Some(header.sample_rate),
                Some(header.bit_depth),
            ),
            None => (asset.quality, asset.sample_rate, asset.bit_depth),
        };

        let downloaded_at_unix = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_secs())
            .unwrap_or(0);

        let entry = DownloadedTrack {
            track_id: request.track.id.clone(),
            title: request.track.title.clone(),
            artist: request.track.artist.clone(),
            album: request.track.album.clone(),
            duration_ms: request.track.duration_ms,
            provider_id: provider_id.clone(),
            file_path: file_path.clone(),
            quality,
            sample_rate,
            bit_depth,
            file_bytes: bytes,
            verified: verification.valid && verification.meets_target_quality,
            downloaded_at_unix,
        };
        if let Err(err) = self.store.upsert(entry) {
            log::warn!("Failed to record offline download index entry: {err}");
        }

        self.finish_status(
            &job_id,
            Some(provider_id),
            DownloadStatus::Completed {
                file_path,
                verification,
            },
        );
    }

    fn update_status(&self, job_id: &str, provider_id: Option<String>, status: DownloadStatus) {
        let updated = {
            let Ok(mut guard) = self.inner.lock() else {
                return;
            };
            let Some(job) = guard.jobs.get_mut(job_id) else {
                return;
            };
            if provider_id.is_some() {
                job.provider_id = provider_id;
            }
            job.status = status;
            job.clone()
        };
        (self.on_update)(&updated);
    }

    fn finish_status(&self, job_id: &str, provider_id: Option<String>, status: DownloadStatus) {
        let updated = {
            let Ok(mut guard) = self.inner.lock() else {
                return;
            };
            guard.cancels.remove(job_id);
            let Some(job) = guard.jobs.get_mut(job_id) else {
                return;
            };
            if provider_id.is_some() {
                job.provider_id = provider_id;
            }
            job.status = status;
            job.clone()
        };
        (self.on_update)(&updated);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::downloads::registry::ProviderRegistry;
    use crate::downloads::store::OfflineStore;
    use crate::downloads::traits::{BoxFuture, DownloadProvider};
    use crate::downloads::types::{AssetFormat, QualityTier, ResolvedAsset, TrackRef};
    use std::fs;
    use std::time::Instant;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::TcpListener;

    struct UrlProvider {
        id: &'static str,
        url: String,
    }

    impl DownloadProvider for UrlProvider {
        fn id(&self) -> &'static str {
            self.id
        }

        fn display_name(&self) -> &'static str {
            self.id
        }

        fn supported_qualities(&self) -> &'static [QualityTier] {
            &[QualityTier::Lossless]
        }

        fn resolve_asset<'a>(
            &'a self,
            _track: &'a TrackRef,
            _target: QualityTier,
        ) -> BoxFuture<'a, Result<ResolvedAsset, DownloadError>> {
            let url = self.url.clone();
            Box::pin(async move {
                Ok(ResolvedAsset {
                    url,
                    headers: Vec::new(),
                    quality: QualityTier::Lossless,
                    sample_rate: Some(44_100),
                    bit_depth: Some(16),
                    ext: "flac".into(),
                    expected_bytes: None,
                    format: AssetFormat::Direct,
                })
            })
        }
    }

    #[tokio::test]
    async fn retries_the_download_on_the_next_provider_after_a_transfer_failure() {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let server = tokio::spawn(async move {
            let mut paths = Vec::new();
            for _ in 0..2 {
                let (mut socket, _) = listener.accept().await.unwrap();
                let mut buf = [0u8; 1024];
                let n = socket.read(&mut buf).await.unwrap();
                let request = String::from_utf8_lossy(&buf[..n]).to_string();
                let path = request
                    .lines()
                    .next()
                    .and_then(|line| line.split_whitespace().nth(1))
                    .unwrap_or("")
                    .to_string();
                paths.push(path.clone());
                let response = if path == "/first" {
                    "HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".to_string()
                } else {
                    let body = "second provider bytes";
                    format!(
                        "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                        body.len(),
                        body
                    )
                };
                socket.write_all(response.as_bytes()).await.unwrap();
            }
            paths
        });

        let first = Arc::new(UrlProvider {
            id: "first",
            url: format!("http://{addr}/first"),
        });
        let second = Arc::new(UrlProvider {
            id: "second",
            url: format!("http://{addr}/second"),
        });
        let registry = Arc::new(ProviderRegistry::new(vec![first, second]));

        let work_dir = std::env::temp_dir().join(format!(
            "dot_music_queue_{}_{}",
            std::process::id(),
            SystemTime::now()
                .duration_since(UNIX_EPOCH)
                .map(|d| d.as_nanos())
                .unwrap_or(0)
        ));
        fs::create_dir_all(&work_dir).unwrap();
        let store = Arc::new(OfflineStore::new(work_dir.join("index.json")));
        let queue = DownloadQueue::new(registry, store, Arc::new(|_job| {}));
        queue.enqueue(EnqueueRequest {
            job_id: "job-1".into(),
            track: TrackRef {
                id: "track-1".into(),
                title: "Song".into(),
                artist: "Artist".into(),
                album: None,
                duration_ms: None,
                isrc: None,
                direct_url: None,
            },
            target_quality: QualityTier::Lossless,
            output_dir: work_dir.clone(),
            allow_quality_fallback: false,
            provider_id: None,
        });

        let deadline = Instant::now() + Duration::from_secs(5);
        let finished = loop {
            let snapshot = queue.snapshot();
            if let Some(job) = snapshot.jobs.iter().find(|job| job.job_id == "job-1") {
                match &job.status {
                    DownloadStatus::Completed { .. } => break job.clone(),
                    DownloadStatus::Failed { error } => panic!("job failed: {error:?}"),
                    DownloadStatus::Cancelled => panic!("job was cancelled"),
                    _ => {}
                }
            }
            if Instant::now() > deadline {
                panic!("timed out waiting for the job to finish");
            }
            tokio::time::sleep(Duration::from_millis(10)).await;
        };

        let paths = server.await.unwrap();
        let _ = fs::remove_dir_all(&work_dir);
        assert_eq!(finished.provider_id.as_deref(), Some("second"));
        assert_eq!(paths, vec!["/first".to_string(), "/second".to_string()]);
    }

    #[tokio::test]
    async fn set_max_concurrency_clamps_to_the_supported_range() {
        let registry = Arc::new(ProviderRegistry::new(Vec::new()));
        let store = Arc::new(OfflineStore::new(
            std::env::temp_dir().join(format!("dot_music_queue_clamp_{}.json", std::process::id())),
        ));
        let queue = DownloadQueue::new(registry, store, Arc::new(|_job| {}));
        assert_eq!(queue.set_max_concurrency(0), 1);
        assert_eq!(queue.set_max_concurrency(99), MAX_CONCURRENCY_CAP);
        assert_eq!(queue.snapshot().max_concurrency, MAX_CONCURRENCY_CAP);
    }
}
