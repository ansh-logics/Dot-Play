//! Shared data types for the offline high-resolution download subsystem.
//!
//! These types are intentionally independent from live-streaming models so
//! high-resolution offline downloads never add weight or coupling to playback.

use serde::{Deserialize, Serialize};
use std::path::PathBuf;

/// Requested or detected audio quality tier for offline downloads.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum QualityTier {
    /// Lossy fallback (only used if the user explicitly asks for or permits it).
    Standard,
    /// CD-quality lossless (16-bit / 44.1 kHz or 48 kHz).
    Lossless,
    /// High-resolution lossless (>16-bit or >48 kHz, e.g. 24-bit / 96 kHz).
    HiResLossless,
}

impl QualityTier {
    /// Classifies an audio header into a quality tier when bit depth and sample rate are known.
    pub fn from_pcm_spec(sample_rate: u32, bit_depth: u16) -> Self {
        if bit_depth > 16 || sample_rate > 48_000 {
            Self::HiResLossless
        } else if bit_depth >= 16 && sample_rate >= 44_100 {
            Self::Lossless
        } else {
            Self::Standard
        }
    }
}

/// Canonical track identity handed to compiled-in download providers.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TrackRef {
    pub id: String,
    pub title: String,
    pub artist: String,
    #[serde(default)]
    pub album: Option<String>,
    #[serde(default)]
    pub duration_ms: Option<u64>,
    #[serde(default)]
    pub isrc: Option<String>,
    /// Optional caller-supplied direct HTTP(S) URL for authorized audio files.
    #[serde(default)]
    pub direct_url: Option<String>,
}

/// One signed HTTP request part of a multi-segment asset.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct AssetSegment {
    pub url: String,
    pub headers: Vec<(String, String)>,
}

/// How the transfer layer turns a resolved asset into bytes on disk.
#[derive(Clone, Debug, PartialEq, Eq, Default)]
pub enum AssetFormat {
    /// The response body at [`ResolvedAsset::url`] is the final file.
    #[default]
    Direct,
    /// Fragmented MP4 FLAC (DASH): the init segment carries the `dfLa`
    /// STREAMINFO header and each media segment carries FLAC frames in its
    /// `mdat` box.
    FragmentedFlac {
        init: AssetSegment,
        media: Vec<AssetSegment>,
    },
    /// Jumo encrypted FLAC stream: each media segment is a custom MP4 whose
    /// UUID box describes encrypted frames. The transfer layer decrypts the
    /// frames with AES-CTR and writes a native `.flac` starting with
    /// `header`. `table` holds the expected clear payload size per segment.
    JumoFlac {
        header: Vec<u8>,
        content_key: Vec<u8>,
        table: Vec<u64>,
        media: Vec<AssetSegment>,
    },
    /// Delegated directly to `yt-dlp` so YouTube CDN chunking/headers are
    /// handled natively without `googlevideo.com` 403 rejections.
    YtDlp {
        binary: String,
        video_id: String,
    },
}

/// Downloadable source descriptor returned by a [`crate::downloads::traits::DownloadProvider`].
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ResolvedAsset {
    pub url: String,
    pub headers: Vec<(String, String)>,
    pub quality: QualityTier,
    pub sample_rate: Option<u32>,
    pub bit_depth: Option<u16>,
    /// Lowercase container extension without a leading dot (e.g. "flac", "wav", "m4a").
    pub ext: String,
    pub expected_bytes: Option<u64>,
    /// Delivery format; defaults to a single direct HTTP response body.
    pub format: AssetFormat,
}

/// Structured error returned by providers and the transfer pipeline.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", content = "message", rename_all = "snake_case")]
pub enum DownloadError {
    NotFound,
    QualityUnavailable,
    RateLimited { retry_after_secs: Option<u64> },
    AuthRequired,
    Timeout,
    Network(String),
    Io(String),
    Verification(String),
    InvalidInput(String),
    Cancelled,
}

impl DownloadError {
    /// Whether the registry should move on to the next priority provider.
    pub fn should_fallback(&self) -> bool {
        matches!(
            self,
            Self::NotFound
                | Self::QualityUnavailable
                | Self::RateLimited { .. }
                | Self::AuthRequired
                | Self::Timeout
                | Self::Network(_)
        )
    }
}

impl std::fmt::Display for DownloadError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::NotFound => write!(f, "Track not found on provider"),
            Self::QualityUnavailable => write!(f, "Requested quality tier is not available"),
            Self::RateLimited { retry_after_secs: Some(s) } => {
                write!(f, "Provider rate limited (retry after {s}s)")
            }
            Self::RateLimited { retry_after_secs: None } => write!(f, "Provider rate limited"),
            Self::AuthRequired => write!(f, "Provider authentication required"),
            Self::Timeout => write!(f, "Download provider timed out"),
            Self::Network(msg) => write!(f, "Network error: {msg}"),
            Self::Io(msg) => write!(f, "File error: {msg}"),
            Self::Verification(msg) => write!(f, "Verification failed: {msg}"),
            Self::InvalidInput(msg) => write!(f, "Invalid request: {msg}"),
            Self::Cancelled => write!(f, "Download cancelled"),
        }
    }
}

/// Public summary of a compiled-in download provider for the UI/settings screen.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ProviderInfo {
    pub id: String,
    pub display_name: String,
    pub supported_qualities: Vec<QualityTier>,
}

/// Parsed audio container header metadata (read using bounded header I/O).
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AudioHeaderInfo {
    pub container: String,
    pub sample_rate: u32,
    pub bit_depth: u16,
    pub channels: u16,
    pub total_samples: Option<u64>,
    pub detected_tier: QualityTier,
}

/// Result of verifying a downloaded file's header against the requested quality tier.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct VerificationResult {
    pub valid: bool,
    pub meets_target_quality: bool,
    pub header: Option<AudioHeaderInfo>,
    pub reason: Option<String>,
}

/// Lifecycle state of an offline download job.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "state", rename_all = "snake_case")]
pub enum DownloadStatus {
    Queued,
    Resolving,
    Downloading {
        bytes_received: u64,
        total_bytes: Option<u64>,
    },
    Verifying,
    Completed {
        file_path: String,
        verification: VerificationResult,
    },
    Failed {
        error: DownloadError,
    },
    Cancelled,
}

/// Snapshot of a single download job exposed to the frontend.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DownloadJob {
    pub job_id: String,
    pub track: TrackRef,
    pub target_quality: QualityTier,
    pub provider_id: Option<String>,
    pub status: DownloadStatus,
}

/// Record stored in the lightweight offline library index.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DownloadedTrack {
    pub track_id: String,
    pub title: String,
    pub artist: String,
    pub album: Option<String>,
    pub duration_ms: Option<u64>,
    pub provider_id: String,
    pub file_path: String,
    pub quality: QualityTier,
    pub sample_rate: Option<u32>,
    pub bit_depth: Option<u16>,
    pub file_bytes: u64,
    pub verified: bool,
    pub downloaded_at_unix: u64,
}

/// Full queue snapshot returned to the UI.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct QueueSnapshot {
    pub max_concurrency: usize,
    pub jobs: Vec<DownloadJob>,
}

/// Internal request passed from the queue into the transfer layer.
pub struct EnqueueRequest {
    pub job_id: String,
    pub track: TrackRef,
    pub target_quality: QualityTier,
    pub output_dir: PathBuf,
    pub allow_quality_fallback: bool,
    pub provider_id: Option<String>,
}
