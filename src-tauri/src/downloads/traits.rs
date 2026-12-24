//! Compiled-in download provider trait.
//!
//! Each authorized audio source implements [`DownloadProvider`] in its own
//! module under `downloads/providers/` and is registered in `providers/mod.rs`.

use crate::downloads::types::{DownloadError, QualityTier, ResolvedAsset, TrackRef};
use std::future::Future;
use std::pin::Pin;

pub type BoxFuture<'a, T> = Pin<Box<dyn Future<Output = T> + Send + 'a>>;

/// Resolves an offline downloadable audio asset for a [`TrackRef`].
///
/// Implementations must never be wired into the live-streaming playback path.
pub trait DownloadProvider: Send + Sync {
    /// Stable lowercase identifier persisted in user priority order.
    fn id(&self) -> &'static str;

    /// Human-readable label displayed in download settings.
    fn display_name(&self) -> &'static str;

    /// Quality tiers this provider can supply.
    fn supported_qualities(&self) -> &'static [QualityTier];

    /// Resolves a downloadable URL + headers for `track` at `target` quality.
    fn resolve_asset<'a>(
        &'a self,
        track: &'a TrackRef,
        target: QualityTier,
    ) -> BoxFuture<'a, Result<ResolvedAsset, DownloadError>>;
}
