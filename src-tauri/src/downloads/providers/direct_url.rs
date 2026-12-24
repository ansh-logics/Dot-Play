//! Direct HTTP(S) download provider for caller-supplied, authorized audio URLs.

use crate::downloads::traits::{BoxFuture, DownloadProvider};
use crate::downloads::types::{AssetFormat, DownloadError, QualityTier, ResolvedAsset, TrackRef};

const SUPPORTED: &[QualityTier] = &[
    QualityTier::HiResLossless,
    QualityTier::Lossless,
    QualityTier::Standard,
];

pub struct DirectUrlProvider;

impl DownloadProvider for DirectUrlProvider {
    fn id(&self) -> &'static str {
        "direct_url"
    }

    fn display_name(&self) -> &'static str {
        "Direct URL"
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
            let Some(raw) = track.direct_url.as_deref().map(str::trim).filter(|s| !s.is_empty())
            else {
                return Err(DownloadError::NotFound);
            };
            let parsed = reqwest::Url::parse(raw)
                .map_err(|err| DownloadError::InvalidInput(format!("Invalid URL: {err}")))?;
            if !matches!(parsed.scheme(), "http" | "https") {
                return Err(DownloadError::InvalidInput(
                    "Only http:// and https:// URLs are supported".to_string(),
                ));
            }
            let ext = infer_extension(parsed.path()).unwrap_or("flac").to_string();
            Ok(ResolvedAsset {
                url: parsed.to_string(),
                headers: Vec::new(),
                quality: target,
                sample_rate: None,
                bit_depth: None,
                ext,
                expected_bytes: None,
                format: AssetFormat::Direct,
            })
        })
    }
}

fn infer_extension(path: &str) -> Option<&'static str> {
    let lower = path.to_ascii_lowercase();
    if lower.ends_with(".flac") {
        Some("flac")
    } else if lower.ends_with(".wav") {
        Some("wav")
    } else if lower.ends_with(".m4a") {
        Some("m4a")
    } else if lower.ends_with(".mp3") {
        Some("mp3")
    } else if lower.ends_with(".ogg") || lower.ends_with(".opus") {
        Some("ogg")
    } else {
        None
    }
}
