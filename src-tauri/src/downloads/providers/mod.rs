//! Compiled-in offline download providers.
//!
//! To add a new authorized source (for example a self-hosted Subsonic/Navidrome
//! server or a public-domain catalog), add a sibling file implementing
//! `DownloadProvider` and include it in [`builtin_providers`].

pub mod arcod;
pub(crate) mod common;
pub mod direct_url;
pub mod jumo;
pub mod kuwo;
pub mod tidal;
pub mod yt_dlp;

use crate::downloads::traits::DownloadProvider;
use std::sync::Arc;

pub fn builtin_providers() -> Vec<Arc<dyn DownloadProvider>> {
    let mut providers: Vec<Arc<dyn DownloadProvider>> = Vec::new();
    if let Ok(tidal) = tidal::TidalProvider::new() {
        providers.push(Arc::new(tidal));
    }
    if let Ok(jumo) = jumo::JumoProvider::new() {
        providers.push(Arc::new(jumo));
    }
    if let Ok(arcod) = arcod::ArcodProvider::new() {
        providers.push(Arc::new(arcod));
    }
    if let Ok(kuwo) = kuwo::KuwoProvider::new() {
        providers.push(Arc::new(kuwo));
    }
    providers.push(Arc::new(direct_url::DirectUrlProvider));
    providers.push(Arc::new(yt_dlp::YtDlpProvider::new()));
    providers
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::downloads::transfer::download_to_disk;
    use crate::downloads::types::{DownloadError, QualityTier, TrackRef};
    use crate::downloads::verify::verify_audio_file;
    use std::time::Instant;

    #[tokio::test]
    #[ignore = "hits the live download providers"]
    async fn live_smoke_downloads_from_each_builtin_provider() {
        let track = TrackRef {
            id: "live-cd".into(),
            title: "Naam Honey Singh".into(),
            artist: "Yo Yo Honey Singh".into(),
            album: None,
            duration_ms: Some(217_000),
            isrc: None,
            direct_url: None,
        };
        let client = reqwest::Client::new();
        for provider in builtin_providers() {
            let id = provider.id();
            if matches!(id, "direct_url" | "yt_dlp") {
                continue;
            }
            let started = Instant::now();
            let result = provider.resolve_asset(&track, QualityTier::Lossless).await;
            match result {
                Ok(asset) => {
                    let resolved_at = started.elapsed();
                    let dest = std::env::temp_dir()
                        .join(format!("dot_music_live_{id}.{}", asset.ext));
                    let _ = std::fs::remove_file(&dest);
                    let (_tx, mut rx) = tokio::sync::watch::channel(false);
                    match download_to_disk(&client, &asset, &dest, &mut rx, |_, _| {}).await {
                        Ok(bytes) => {
                            let verification = verify_audio_file(&dest, QualityTier::Lossless);
                            eprintln!(
                                "live {id}: resolved in {:.2}s, downloaded {bytes} bytes in {:.2}s, {}Hz/{}bit valid={} meets={}",
                                resolved_at.as_secs_f64(),
                                started.elapsed().as_secs_f64() - resolved_at.as_secs_f64(),
                                asset.sample_rate.unwrap_or(0),
                                asset.bit_depth.unwrap_or(0),
                                verification.valid,
                                verification.meets_target_quality
                            );
                            let _ = std::fs::remove_file(&dest);
                            assert!(
                                verification.valid && verification.meets_target_quality,
                                "{id} verification failed: {:?}",
                                verification.reason
                            );
                        }
                        Err(err) => {
                            let _ = std::fs::remove_file(&dest);
                            panic!("{id} download failed: {err:?}");
                        }
                    }
                }
                Err(err) => panic!("{id} resolve failed in {:.2}s: {err:?}", started.elapsed().as_secs_f64()),
            }
        }
    }

    #[tokio::test]
    #[ignore = "hits the live download providers"]
    async fn live_smoke_rejects_a_matching_title_from_another_artist() {
        let track = TrackRef {
            id: "live-wrong-artist".into(),
            title: "Naam Honey Singh".into(),
            artist: "Adele".into(),
            album: None,
            duration_ms: Some(217_000),
            isrc: None,
            direct_url: None,
        };
        for provider in builtin_providers() {
            let id = provider.id();
            if matches!(id, "direct_url" | "yt_dlp") {
                continue;
            }
            let result = provider.resolve_asset(&track, QualityTier::Lossless).await;
            match &result {
                Err(DownloadError::NotFound) | Err(DownloadError::QualityUnavailable) => {}
                other => panic!("live {id}: wrong artist should be rejected, got {other:?}"),
            }
        }
    }
}
