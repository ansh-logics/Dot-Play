//! Ordered registry and fallback resolver for compiled-in download providers.

use crate::downloads::traits::DownloadProvider;
use crate::downloads::types::{DownloadError, ProviderInfo, QualityTier, ResolvedAsset, TrackRef};
use std::sync::{Arc, RwLock};
use std::time::Duration;
use tokio::sync::watch;

const DEFAULT_RESOLVE_TIMEOUT: Duration = Duration::from_secs(12);
/// How long a provider may take before the next provider in the same quality
/// tier is started in parallel. A fast failure starts the next provider
/// immediately; a hang no longer blocks the whole fallback chain.
const DEFAULT_HEDGE_DELAY: Duration = Duration::from_millis(1_500);

pub struct ProviderRegistry {
    providers: Vec<Arc<dyn DownloadProvider>>,
    priority_order: RwLock<Vec<String>>,
    resolve_timeout: Duration,
    hedge_delay: Duration,
}

impl ProviderRegistry {
    pub fn new(providers: Vec<Arc<dyn DownloadProvider>>) -> Self {
        let priority_order = providers.iter().map(|p| p.id().to_string()).collect();
        Self {
            providers,
            priority_order: RwLock::new(priority_order),
            resolve_timeout: DEFAULT_RESOLVE_TIMEOUT,
            hedge_delay: DEFAULT_HEDGE_DELAY,
        }
    }

    #[allow(dead_code)]
    #[cfg(test)]
    pub fn with_timeout(mut self, timeout: Duration) -> Self {
        self.resolve_timeout = timeout;
        self
    }

    #[allow(dead_code)]
    #[cfg(test)]
    pub fn with_hedge_delay(mut self, delay: Duration) -> Self {
        self.hedge_delay = delay;
        self
    }

    pub fn list(&self) -> Vec<ProviderInfo> {
        self.ordered_providers()
            .into_iter()
            .map(|p| ProviderInfo {
                id: p.id().to_string(),
                display_name: p.display_name().to_string(),
                supported_qualities: p.supported_qualities().to_vec(),
            })
            .collect()
    }

    /// Replaces the priority order, keeping only valid compiled-in IDs and appending
    /// any omitted providers so nothing silently disappears.
    pub fn set_priority_order(&self, requested: Vec<String>) -> Vec<String> {
        let mut next = Vec::with_capacity(self.providers.len());
        for id in requested {
            let trimmed = id.trim();
            if self.providers.iter().any(|p| p.id() == trimmed)
                && !next.iter().any(|existing: &String| existing == trimmed)
            {
                next.push(trimmed.to_string());
            }
        }
        for provider in &self.providers {
            if !next.iter().any(|existing| existing == provider.id()) {
                next.push(provider.id().to_string());
            }
        }
        if let Ok(mut guard) = self.priority_order.write() {
            *guard = next.clone();
        }
        next
    }

    fn ordered_providers(&self) -> Vec<Arc<dyn DownloadProvider>> {
        let order = self
            .priority_order
            .read()
            .map(|g| g.clone())
            .unwrap_or_default();
        let mut ordered = Vec::with_capacity(self.providers.len());
        for id in &order {
            if let Some(provider) = self.providers.iter().find(|p| p.id() == id.as_str()) {
                ordered.push(Arc::clone(provider));
            }
        }
        for provider in &self.providers {
            if !ordered.iter().any(|p| p.id() == provider.id()) {
                ordered.push(Arc::clone(provider));
            }
        }
        ordered
    }

    /// Tries enabled providers in priority order for `target` quality.
    /// If `allow_quality_fallback` is true, retries lower tiers when higher ones fail.
    #[allow(dead_code)]
    pub async fn resolve(
        &self,
        track: &TrackRef,
        target: QualityTier,
        allow_quality_fallback: bool,
        cancel: &mut watch::Receiver<bool>,
    ) -> Result<(String, ResolvedAsset), DownloadError> {
        self.resolve_with_provider(track, target, allow_quality_fallback, None, cancel)
            .await
    }

    /// Tries either a specific `preferred_provider` (when `Some`) or all enabled
    /// providers in priority order for `target` quality.
    pub async fn resolve_with_provider(
        &self,
        track: &TrackRef,
        target: QualityTier,
        allow_quality_fallback: bool,
        preferred_provider: Option<&str>,
        cancel: &mut watch::Receiver<bool>,
    ) -> Result<(String, ResolvedAsset), DownloadError> {
        self.resolve_filtered(
            track,
            target,
            allow_quality_fallback,
            preferred_provider,
            &[],
            cancel,
        )
        .await
    }

    /// Resolves while skipping providers whose download already failed for this
    /// job, so a broken provider can fall through to the next one instead of
    /// failing the download outright.
    pub async fn resolve_excluding(
        &self,
        track: &TrackRef,
        target: QualityTier,
        allow_quality_fallback: bool,
        excluded_provider_ids: &[String],
        cancel: &mut watch::Receiver<bool>,
    ) -> Result<(String, ResolvedAsset), DownloadError> {
        self.resolve_filtered(
            track,
            target,
            allow_quality_fallback,
            None,
            excluded_provider_ids,
            cancel,
        )
        .await
    }

    async fn resolve_filtered(
        &self,
        track: &TrackRef,
        target: QualityTier,
        allow_quality_fallback: bool,
        preferred_provider: Option<&str>,
        excluded_provider_ids: &[String],
        cancel: &mut watch::Receiver<bool>,
    ) -> Result<(String, ResolvedAsset), DownloadError> {
        let tiers: &[QualityTier] = if allow_quality_fallback {
            match target {
                QualityTier::HiResLossless => &[
                    QualityTier::HiResLossless,
                    QualityTier::Lossless,
                    QualityTier::Standard,
                ],
                QualityTier::Lossless => &[QualityTier::Lossless, QualityTier::Standard],
                QualityTier::Standard => &[QualityTier::Standard],
            }
        } else {
            match target {
                QualityTier::HiResLossless => &[QualityTier::HiResLossless],
                QualityTier::Lossless => &[QualityTier::Lossless],
                QualityTier::Standard => &[QualityTier::Standard],
            }
        };

        let pinned = preferred_provider.map(str::trim).filter(|s| !s.is_empty());
        let not_excluded = |provider: &Arc<dyn DownloadProvider>| {
            !excluded_provider_ids
                .iter()
                .any(|excluded| excluded == provider.id())
        };
        let ordered: Vec<Arc<dyn DownloadProvider>> = match pinned {
            Some(wanted_id) => self
                .ordered_providers()
                .into_iter()
                .filter(|p| p.id() == wanted_id && not_excluded(p))
                .collect(),
            None => self
                .ordered_providers()
                .into_iter()
                .filter(not_excluded)
                .collect(),
        };
        if ordered.is_empty() {
            return Err(DownloadError::NotFound);
        }
        let mut last_error = DownloadError::NotFound;

        for tier in tiers {
            let eligible: Vec<Arc<dyn DownloadProvider>> = ordered
                .iter()
                .filter(|p| p.supported_qualities().contains(tier))
                .cloned()
                .collect();
            if eligible.is_empty() {
                continue;
            }

            // A pinned provider is always tried alone and in order.
            let hedge_enabled = pinned.is_none();
            let (tx, mut rx) =
                tokio::sync::mpsc::unbounded_channel::<(usize, String, Result<ResolvedAsset, DownloadError>)>();
            let mut handles: Vec<tokio::task::JoinHandle<()>> = Vec::new();
            let mut next_to_launch = 0usize;
            let mut active = 0usize;
            let mut hedge_deadline: Option<tokio::time::Instant> = None;
            let mut tier_error: Option<DownloadError> = None;

            loop {
                if *cancel.borrow() {
                    abort_tasks(&handles);
                    return Err(DownloadError::Cancelled);
                }

                let should_launch = next_to_launch < eligible.len()
                    && (active == 0
                        || (hedge_enabled
                            && hedge_deadline.is_some_and(|deadline| {
                                tokio::time::Instant::now() >= deadline
                            })));
                if should_launch {
                    let provider = Arc::clone(&eligible[next_to_launch]);
                    let provider_id = provider.id().to_string();
                    let index = next_to_launch;
                    let track_owned = track.clone();
                    let timeout = self.resolve_timeout;
                    let task_tx = tx.clone();
                    let target_tier = *tier;
                    handles.push(tokio::spawn(async move {
                        let fut = provider.resolve_asset(&track_owned, target_tier);
                        let outcome = match tokio::time::timeout(timeout, fut).await {
                            Ok(result) => result,
                            Err(_) => Err(DownloadError::Timeout),
                        };
                        let _ = task_tx.send((index, provider_id, outcome));
                    }));
                    active += 1;
                    next_to_launch += 1;
                    hedge_deadline = if hedge_enabled && next_to_launch < eligible.len() {
                        Some(tokio::time::Instant::now() + self.hedge_delay)
                    } else {
                        None
                    };
                    continue;
                }

                if active == 0 && next_to_launch >= eligible.len() {
                    break;
                }

                let received = match hedge_deadline {
                    Some(deadline) => tokio::select! {
                        biased;
                        changed = cancel.changed() => {
                            if changed.is_err() || *cancel.borrow() {
                                abort_tasks(&handles);
                                return Err(DownloadError::Cancelled);
                            }
                            continue;
                        }
                        _ = tokio::time::sleep_until(deadline) => continue,
                        message = rx.recv() => message,
                    },
                    None => tokio::select! {
                        biased;
                        changed = cancel.changed() => {
                            if changed.is_err() || *cancel.borrow() {
                                abort_tasks(&handles);
                                return Err(DownloadError::Cancelled);
                            }
                            continue;
                        }
                        message = rx.recv() => message,
                    },
                };

                let Some((_index, provider_id, outcome)) = received else {
                    break;
                };
                active = active.saturating_sub(1);
                match outcome {
                    Ok(asset) => {
                        abort_tasks(&handles);
                        return Ok((provider_id, asset));
                    }
                    Err(err) => {
                        if !err.should_fallback() {
                            abort_tasks(&handles);
                            return Err(err);
                        }
                        // Prefer a concrete failure (network/quality/timeout)
                        // over a later provider's plain "not found" so the UI
                        // shows why the download really failed.
                        if tier_error.as_ref().is_none_or(|existing| {
                            *existing == DownloadError::NotFound || err != DownloadError::NotFound
                        }) {
                            tier_error = Some(err);
                        }
                        // An early failure lets the next provider start now
                        // instead of waiting for its hedge delay.
                        if hedge_enabled && next_to_launch < eligible.len() {
                            hedge_deadline = Some(tokio::time::Instant::now());
                        }
                    }
                }
            }

            abort_tasks(&handles);
            if let Some(err) = tier_error {
                if last_error == DownloadError::NotFound || err != DownloadError::NotFound {
                    last_error = err;
                }
            }
        }

        Err(last_error)
    }
}

fn abort_tasks(handles: &[tokio::task::JoinHandle<()>]) {
    for handle in handles {
        handle.abort();
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::downloads::traits::BoxFuture;
    use crate::downloads::types::AssetFormat;

    struct StubProvider {
        id: &'static str,
        qualities: &'static [QualityTier],
        result: Result<ResolvedAsset, DownloadError>,
    }

    impl DownloadProvider for StubProvider {
        fn id(&self) -> &'static str {
            self.id
        }
        fn display_name(&self) -> &'static str {
            self.id
        }
        fn supported_qualities(&self) -> &'static [QualityTier] {
            self.qualities
        }
        fn resolve_asset<'a>(
            &'a self,
            _track: &'a TrackRef,
            _target: QualityTier,
        ) -> BoxFuture<'a, Result<ResolvedAsset, DownloadError>> {
            let result = self.result.clone();
            Box::pin(async move { result })
        }
    }

    fn sample_track() -> TrackRef {
        TrackRef {
            id: "t1".into(),
            title: "Song".into(),
            artist: "Artist".into(),
            album: None,
            duration_ms: Some(180_000),
            isrc: None,
            direct_url: None,
        }
    }

    fn sample_asset(url: &str, quality: QualityTier) -> ResolvedAsset {
        ResolvedAsset {
            url: url.into(),
            headers: Vec::new(),
            quality,
            sample_rate: Some(96_000),
            bit_depth: Some(24),
            ext: "flac".into(),
            expected_bytes: Some(1024),
            format: AssetFormat::Direct,
        }
    }

    #[tokio::test]
    async fn falls_back_in_priority_order() {
        let first = Arc::new(StubProvider {
            id: "first",
            qualities: &[QualityTier::HiResLossless],
            result: Err(DownloadError::QualityUnavailable),
        });
        let second = Arc::new(StubProvider {
            id: "second",
            qualities: &[QualityTier::HiResLossless],
            result: Ok(sample_asset("https://example.com/a.flac", QualityTier::HiResLossless)),
        });
        let registry = ProviderRegistry::new(vec![first, second]);
        let (_tx, mut rx) = watch::channel(false);

        let (provider_id, asset) = registry
            .resolve(&sample_track(), QualityTier::HiResLossless, false, &mut rx)
            .await
            .expect("second provider should succeed");

        assert_eq!(provider_id, "second");
        assert_eq!(asset.url, "https://example.com/a.flac");
    }

    #[tokio::test]
    async fn respects_reordered_priority_and_stops_on_non_fallback_error() {
        let a = Arc::new(StubProvider {
            id: "a",
            qualities: &[QualityTier::Lossless],
            result: Ok(sample_asset("https://example.com/a.flac", QualityTier::Lossless)),
        });
        let b = Arc::new(StubProvider {
            id: "b",
            qualities: &[QualityTier::Lossless],
            result: Err(DownloadError::Cancelled),
        });
        let registry = ProviderRegistry::new(vec![a, b]);
        let order = registry.set_priority_order(vec!["b".into(), "unknown".into()]);
        assert_eq!(order, vec!["b", "a"]);

        let (_tx, mut rx) = watch::channel(false);
        let err = registry
            .resolve(&sample_track(), QualityTier::Lossless, true, &mut rx)
            .await
            .unwrap_err();
        assert_eq!(err, DownloadError::Cancelled);
    }

    #[tokio::test]
    async fn keeps_the_most_informative_failure_when_later_providers_are_not_found() {
        let failing = Arc::new(StubProvider {
            id: "tidal",
            qualities: &[QualityTier::Lossless],
            result: Err(DownloadError::Network("relay returned 500".into())),
        });
        let missing = Arc::new(StubProvider {
            id: "direct_url",
            qualities: &[QualityTier::Lossless],
            result: Err(DownloadError::NotFound),
        });
        let registry = ProviderRegistry::new(vec![failing, missing]);
        let (_tx, mut rx) = watch::channel(false);
        let err = registry
            .resolve(&sample_track(), QualityTier::Lossless, false, &mut rx)
            .await
            .unwrap_err();
        assert_eq!(err, DownloadError::Network("relay returned 500".into()));
    }

    #[tokio::test]
    async fn quality_fallback_retries_lower_tier_when_enabled() {
        let lossless_only = Arc::new(StubProvider {
            id: "lossless_only",
            qualities: &[QualityTier::Lossless],
            result: Ok(sample_asset("https://example.com/cd.flac", QualityTier::Lossless)),
        });
        let registry = ProviderRegistry::new(vec![lossless_only]);
        let (_tx, mut rx) = watch::channel(false);

        let strict = registry
            .resolve(&sample_track(), QualityTier::HiResLossless, false, &mut rx)
            .await;
        assert_eq!(strict.unwrap_err(), DownloadError::NotFound);

        let (provider_id, asset) = registry
            .resolve(&sample_track(), QualityTier::HiResLossless, true, &mut rx)
            .await
            .expect("should fall back to lossless");
        assert_eq!(provider_id, "lossless_only");
        assert_eq!(asset.quality, QualityTier::Lossless);
    }

    #[tokio::test]
    async fn resolve_with_provider_pins_selected_provider() {
        let first = Arc::new(StubProvider {
            id: "first",
            qualities: &[QualityTier::Lossless],
            result: Ok(sample_asset("https://example.com/first.flac", QualityTier::Lossless)),
        });
        let second = Arc::new(StubProvider {
            id: "second",
            qualities: &[QualityTier::HiResLossless],
            result: Ok(sample_asset("https://example.com/second.flac", QualityTier::HiResLossless)),
        });
        let registry = ProviderRegistry::new(vec![first, second]);
        let (_tx, mut rx) = watch::channel(false);
        let (provider_id, asset) = registry
            .resolve_with_provider(
                &sample_track(),
                QualityTier::HiResLossless,
                true,
                Some("second"),
                &mut rx,
            )
            .await
            .unwrap();
        assert_eq!(provider_id, "second");
        assert_eq!(asset.quality, QualityTier::HiResLossless);
    }

    #[tokio::test]
    async fn resolve_excluding_skips_providers_whose_download_failed() {
        let first = Arc::new(StubProvider {
            id: "first",
            qualities: &[QualityTier::Lossless],
            result: Ok(sample_asset("https://example.com/first.flac", QualityTier::Lossless)),
        });
        let second = Arc::new(StubProvider {
            id: "second",
            qualities: &[QualityTier::Lossless],
            result: Ok(sample_asset("https://example.com/second.flac", QualityTier::Lossless)),
        });
        let registry = ProviderRegistry::new(vec![first, second]);
        let (_tx, mut rx) = watch::channel(false);

        let (provider_id, asset) = registry
            .resolve_excluding(
                &sample_track(),
                QualityTier::Lossless,
                false,
                &["first".to_string()],
                &mut rx,
            )
            .await
            .unwrap();
        assert_eq!(provider_id, "second");
        assert_eq!(asset.url, "https://example.com/second.flac");

        let err = registry
            .resolve_excluding(
                &sample_track(),
                QualityTier::Lossless,
                false,
                &["first".to_string(), "second".to_string()],
                &mut rx,
            )
            .await
            .unwrap_err();
        assert_eq!(err, DownloadError::NotFound);
    }

    struct DelayedProvider {
        id: &'static str,
        delay: Duration,
        result: Result<ResolvedAsset, DownloadError>,
    }

    impl DownloadProvider for DelayedProvider {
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
            let delay = self.delay;
            let result = self.result.clone();
            Box::pin(async move {
                tokio::time::sleep(delay).await;
                result
            })
        }
    }

    #[tokio::test]
    async fn hedges_a_slow_provider_with_the_next_one() {
        let slow = Arc::new(DelayedProvider {
            id: "slow",
            delay: Duration::from_secs(5),
            result: Ok(sample_asset("https://example.com/slow.flac", QualityTier::Lossless)),
        });
        let fast = Arc::new(DelayedProvider {
            id: "fast",
            delay: Duration::from_millis(10),
            result: Ok(sample_asset("https://example.com/fast.flac", QualityTier::Lossless)),
        });
        let registry = ProviderRegistry::new(vec![slow, fast]).with_hedge_delay(Duration::from_millis(30));
        let (_tx, mut rx) = watch::channel(false);
        let started = std::time::Instant::now();
        let (provider_id, asset) = registry
            .resolve(&sample_track(), QualityTier::Lossless, false, &mut rx)
            .await
            .unwrap();
        assert_eq!(provider_id, "fast");
        assert_eq!(asset.url, "https://example.com/fast.flac");
        assert!(started.elapsed() < Duration::from_millis(500));
    }

    #[tokio::test]
    async fn faster_higher_priority_provider_still_wins_before_the_hedge() {
        let fast = Arc::new(DelayedProvider {
            id: "first",
            delay: Duration::from_millis(5),
            result: Ok(sample_asset("https://example.com/first.flac", QualityTier::Lossless)),
        });
        let slow = Arc::new(DelayedProvider {
            id: "second",
            delay: Duration::from_secs(5),
            result: Ok(sample_asset("https://example.com/second.flac", QualityTier::Lossless)),
        });
        let registry = ProviderRegistry::new(vec![fast, slow]).with_hedge_delay(Duration::from_millis(500));
        let (_tx, mut rx) = watch::channel(false);
        let (provider_id, _) = registry
            .resolve(&sample_track(), QualityTier::Lossless, false, &mut rx)
            .await
            .unwrap();
        assert_eq!(provider_id, "first");
    }

    #[tokio::test]
    async fn immediate_failure_starts_the_next_provider_without_waiting_for_the_hedge() {
        let failing = Arc::new(DelayedProvider {
            id: "failing",
            delay: Duration::from_millis(5),
            result: Err(DownloadError::Network("relay down".into())),
        });
        let backup = Arc::new(DelayedProvider {
            id: "backup",
            delay: Duration::from_millis(5),
            result: Ok(sample_asset("https://example.com/backup.flac", QualityTier::Lossless)),
        });
        let registry = ProviderRegistry::new(vec![failing, backup])
            .with_hedge_delay(Duration::from_secs(10));
        let (_tx, mut rx) = watch::channel(false);
        let started = std::time::Instant::now();
        let (provider_id, _) = registry
            .resolve(&sample_track(), QualityTier::Lossless, false, &mut rx)
            .await
            .unwrap();
        assert_eq!(provider_id, "backup");
        assert!(started.elapsed() < Duration::from_millis(500));
    }

    #[tokio::test]
    async fn pinned_provider_is_not_hedged_with_other_providers() {
        let pinned_slow = Arc::new(DelayedProvider {
            id: "pinned",
            delay: Duration::from_millis(80),
            result: Ok(sample_asset("https://example.com/pinned.flac", QualityTier::Lossless)),
        });
        let other = Arc::new(DelayedProvider {
            id: "other",
            delay: Duration::from_millis(1),
            result: Ok(sample_asset("https://example.com/other.flac", QualityTier::Lossless)),
        });
        let registry = ProviderRegistry::new(vec![pinned_slow, other]).with_hedge_delay(Duration::from_millis(1));
        let (_tx, mut rx) = watch::channel(false);
        let (provider_id, _) = registry
            .resolve_with_provider(
                &sample_track(),
                QualityTier::Lossless,
                false,
                Some("pinned"),
                &mut rx,
            )
            .await
            .unwrap();
        assert_eq!(provider_id, "pinned");
    }
}
