//! Low-memory audio container verification for offline downloads.
//!
//! Reads only the container header (a few dozen bytes to a small bounded scan
//! for WAV chunks), never loading the audio payload into RAM. This keeps
//! verification instantaneous and safe on low-spec systems.

use crate::downloads::types::{AudioHeaderInfo, QualityTier, VerificationResult};
use std::fs::File;
use std::io::{Read, Seek, SeekFrom};
use std::path::Path;

const MAX_WAV_HEADER_SCAN_BYTES: u64 = 1024 * 1024;
const MAX_MP4_HEADER_SCAN_BYTES: u64 = 4 * 1024 * 1024;

/// Verifies a downloaded file's header against the requested `target` tier.
pub fn verify_audio_file(path: &Path, target: QualityTier) -> VerificationResult {
    let mut file = match File::open(path) {
        Ok(file) => file,
        Err(err) => {
            return VerificationResult {
                valid: false,
                meets_target_quality: false,
                header: None,
                reason: Some(format!("Could not open file: {err}")),
            };
        }
    };

    let mut magic = [0u8; 12];
    let n = match file.read(&mut magic) {
        Ok(n) => n,
        Err(err) => {
            return VerificationResult {
                valid: false,
                meets_target_quality: false,
                header: None,
                reason: Some(format!("Could not read header: {err}")),
            };
        }
    };

    let header = if n >= 4 && &magic[..4] == b"fLaC" {
        parse_flac_header(&mut file)
    } else if n >= 12 && &magic[..4] == b"RIFF" && &magic[8..12] == b"WAVE" {
        parse_wav_header(&mut file)
    } else if n >= 8 && &magic[4..8] == b"ftyp" {
        parse_m4a_header(&mut file)
    } else {
        return VerificationResult {
            valid: false,
            meets_target_quality: false,
            header: None,
            reason: Some(
                "Unsupported or unrecognized audio header (expected FLAC, WAV or M4A)".into(),
            ),
        };
    };

    match header {
        Ok(info) => {
            let meets_target_quality = info.detected_tier >= target;
            let reason = if meets_target_quality {
                None
            } else {
                Some(format!(
                    "Detected {:?} ({} Hz / {}-bit), below requested {:?}",
                    info.detected_tier, info.sample_rate, info.bit_depth, target
                ))
            };
            VerificationResult {
                valid: true,
                meets_target_quality,
                header: Some(info),
                reason,
            }
        }
        Err(msg) => VerificationResult {
            valid: false,
            meets_target_quality: false,
            header: None,
            reason: Some(msg),
        },
    }
}

fn parse_flac_header(file: &mut File) -> Result<AudioHeaderInfo, String> {
    file.seek(SeekFrom::Start(4))
        .map_err(|e| format!("Failed seeking FLAC streaminfo: {e}"))?;
    let mut buf = [0u8; 38];
    file.read_exact(&mut buf)
        .map_err(|e| format!("Truncated FLAC STREAMINFO block: {e}"))?;

    let block_type = buf[0] & 0x7F;
    let block_len = ((buf[1] as usize) << 16) | ((buf[2] as usize) << 8) | (buf[3] as usize);
    if block_type != 0 || block_len != 34 {
        return Err("First FLAC metadata block is not a valid 34-byte STREAMINFO".into());
    }

    // STREAMINFO bytes 10..18 (offset +4 for block header => buf[14..22]):
    // 20 bits sample rate, 3 bits (channels - 1), 5 bits (bits per sample - 1), 36 bits total samples.
    let raw = u64::from_be_bytes(buf[14..22].try_into().expect("8 bytes"));
    let sample_rate = ((raw >> 44) & 0xF_FFFF) as u32;
    let channels = (((raw >> 41) & 0x07) as u16) + 1;
    let bit_depth = (((raw >> 36) & 0x1F) as u16) + 1;
    let total_samples = raw & 0xF_FFFF_FFFF;

    if sample_rate == 0 || bit_depth == 0 {
        return Err("FLAC STREAMINFO reported zero sample rate or bit depth".into());
    }

    Ok(AudioHeaderInfo {
        container: "flac".into(),
        sample_rate,
        bit_depth,
        channels,
        total_samples: (total_samples > 0).then_some(total_samples),
        detected_tier: QualityTier::from_pcm_spec(sample_rate, bit_depth),
    })
}

fn parse_wav_header(file: &mut File) -> Result<AudioHeaderInfo, String> {
    file.seek(SeekFrom::Start(12))
        .map_err(|e| format!("Failed seeking WAV chunks: {e}"))?;

    let mut pos: u64 = 12;
    let mut fmt: Option<(u16, u32, u16)> = None;
    let mut data_bytes: Option<u64> = None;

    while pos < MAX_WAV_HEADER_SCAN_BYTES {
        let mut chunk_header = [0u8; 8];
        if file.read_exact(&mut chunk_header).is_err() {
            break;
        }
        let id = &chunk_header[0..4];
        let size = u32::from_le_bytes(chunk_header[4..8].try_into().expect("4 bytes")) as u64;
        pos += 8;

        if id == b"fmt " && size >= 16 {
            let mut body = [0u8; 16];
            file.read_exact(&mut body)
                .map_err(|e| format!("Truncated WAV fmt chunk: {e}"))?;
            let channels = u16::from_le_bytes(body[2..4].try_into().expect("2 bytes"));
            let sample_rate = u32::from_le_bytes(body[4..8].try_into().expect("4 bytes"));
            let bit_depth = u16::from_le_bytes(body[14..16].try_into().expect("2 bytes"));
            fmt = Some((channels, sample_rate, bit_depth));
            let remaining = size.saturating_sub(16);
            let padded = remaining + (size % 2);
            file.seek(SeekFrom::Current(padded as i64))
                .map_err(|e| format!("Failed skipping WAV fmt tail: {e}"))?;
            pos += size + (size % 2);
        } else if id == b"data" {
            data_bytes = Some(size);
            break;
        } else {
            let padded = size + (size % 2);
            file.seek(SeekFrom::Current(padded as i64))
                .map_err(|e| format!("Failed skipping WAV chunk: {e}"))?;
            pos += padded;
        }
    }

    let (channels, sample_rate, bit_depth) =
        fmt.ok_or_else(|| "WAV file is missing a valid fmt chunk".to_string())?;
    if channels == 0 || sample_rate == 0 || bit_depth == 0 {
        return Err("WAV fmt chunk reported zero channels, sample rate, or bit depth".into());
    }

    let bytes_per_frame = (channels as u64) * ((bit_depth as u64).div_ceil(8));
    let total_samples = data_bytes
        .filter(|_| bytes_per_frame > 0)
        .map(|bytes| bytes / bytes_per_frame);

    Ok(AudioHeaderInfo {
        container: "wav".into(),
        sample_rate,
        bit_depth,
        channels,
        total_samples,
        detected_tier: QualityTier::from_pcm_spec(sample_rate, bit_depth),
    })
}

struct Mp4ScanBox {
    kind: [u8; 4],
    body: usize,
    end: usize,
}

fn scan_mp4_boxes(data: &[u8], start: usize, end: usize) -> Result<Vec<Mp4ScanBox>, String> {
    if start > end || end > data.len() {
        return Err("MP4 box range is out of bounds".into());
    }
    let mut boxes = Vec::new();
    let mut pos = start;
    while pos < end {
        if end - pos < 8 {
            return Err("Truncated MP4 box header".into());
        }
        let size32 = u32::from_be_bytes(data[pos..pos + 4].try_into().expect("4 bytes"));
        let kind = data[pos + 4..pos + 8].try_into().expect("4 bytes");
        let (header_len, size64) = match size32 {
            0 => (8usize, (end - pos) as u64),
            1 => {
                if end - pos < 16 {
                    return Err("Truncated large MP4 box header".into());
                }
                let size = u64::from_be_bytes(data[pos + 8..pos + 16].try_into().expect("8 bytes"));
                (16usize, size)
            }
            other => (8usize, u64::from(other)),
        };
        if size64 < header_len as u64 {
            return Err("MP4 box size is smaller than its header".into());
        }
        let size = usize::try_from(size64).map_err(|_| "MP4 box size overflows")?;
        let box_end = pos
            .checked_add(size)
            .filter(|&candidate| candidate <= end)
            .ok_or("MP4 box extends past its parent")?;
        boxes.push(Mp4ScanBox {
            kind,
            body: pos + header_len,
            end: box_end,
        });
        pos = box_end;
    }
    Ok(boxes)
}

fn find_mp4_audio_entry(data: &[u8], start: usize, end: usize) -> Result<Option<Mp4ScanBox>, String> {
    for scan_box in scan_mp4_boxes(data, start, end)? {
        if &scan_box.kind == b"stsd" {
            let entries_start = scan_box
                .body
                .checked_add(8)
                .filter(|&pos| pos <= scan_box.end)
                .ok_or("MP4 stsd box is truncated")?;
            for entry in scan_mp4_boxes(data, entries_start, scan_box.end)? {
                if &entry.kind == b"mp4a" {
                    return Ok(Some(entry));
                }
            }
        } else if matches!(
            &scan_box.kind,
            b"moov" | b"trak" | b"mdia" | b"minf" | b"stbl"
        ) {
            if let Some(found) = find_mp4_audio_entry(data, scan_box.body, scan_box.end)? {
                return Ok(Some(found));
            }
        }
    }
    Ok(None)
}

/// Parses the audio sample entry of an MP4/M4A file. AAC is lossy, so it is
/// always classified as [`QualityTier::Standard`] regardless of its nominal
/// decoded sample size.
fn parse_m4a_header(file: &mut File) -> Result<AudioHeaderInfo, String> {
    file.seek(SeekFrom::Start(0))
        .map_err(|e| format!("Failed seeking M4A header: {e}"))?;
    let mut data = Vec::new();
    let mut limited = (&mut *file).take(MAX_MP4_HEADER_SCAN_BYTES);
    limited
        .read_to_end(&mut data)
        .map_err(|e| format!("Could not read M4A header: {e}"))?;

    let entry = find_mp4_audio_entry(&data, 0, data.len())?
        .ok_or("M4A file has no AAC (mp4a) audio track in its header")?;
    if entry.end - entry.body < 28 {
        return Err("M4A audio sample entry is truncated".into());
    }
    let body = entry.body;
    let channels = u16::from_be_bytes(data[body + 16..body + 18].try_into().expect("2 bytes"));
    let sample_size = u16::from_be_bytes(data[body + 18..body + 20].try_into().expect("2 bytes"));
    let sample_rate_fixed =
        u32::from_be_bytes(data[body + 24..body + 28].try_into().expect("4 bytes"));
    let sample_rate = sample_rate_fixed >> 16;

    if channels == 0 || sample_rate == 0 || !(8_000..=384_000).contains(&sample_rate) {
        return Err("M4A audio sample entry has invalid channels or sample rate".into());
    }
    let bit_depth = if (1..=32).contains(&sample_size) {
        sample_size
    } else {
        16
    };

    Ok(AudioHeaderInfo {
        container: "m4a".into(),
        sample_rate,
        bit_depth,
        channels,
        total_samples: None,
        detected_tier: QualityTier::Standard,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    fn build_flac(sample_rate: u32, channels: u16, bit_depth: u16, total_samples: u64) -> Vec<u8> {
        let mut bytes = Vec::from(&b"fLaC"[..]);
        // last-metadata-block flag (0x80) | STREAMINFO (0x00), length 34.
        bytes.extend_from_slice(&[0x80, 0x00, 0x00, 34]);
        // 10 bytes min/max block/frame sizes.
        bytes.extend_from_slice(&[0u8; 10]);
        let packed = ((sample_rate as u64 & 0xF_FFFF) << 44)
            | (((channels.saturating_sub(1)) as u64 & 0x07) << 41)
            | (((bit_depth.saturating_sub(1)) as u64 & 0x1F) << 36)
            | (total_samples & 0xF_FFFF_FFFF);
        bytes.extend_from_slice(&packed.to_be_bytes());
        // 16 bytes MD5 signature.
        bytes.extend_from_slice(&[0u8; 16]);
        bytes
    }

    fn build_wav(sample_rate: u32, channels: u16, bit_depth: u16, data_len: u32) -> Vec<u8> {
        let mut bytes = Vec::new();
        bytes.extend_from_slice(b"RIFF");
        bytes.extend_from_slice(&(36 + data_len).to_le_bytes());
        bytes.extend_from_slice(b"WAVE");
        bytes.extend_from_slice(b"fmt ");
        bytes.extend_from_slice(&16u32.to_le_bytes());
        bytes.extend_from_slice(&1u16.to_le_bytes()); // PCM
        bytes.extend_from_slice(&channels.to_le_bytes());
        bytes.extend_from_slice(&sample_rate.to_le_bytes());
        let byte_rate = sample_rate * channels as u32 * (bit_depth as u32 / 8);
        bytes.extend_from_slice(&byte_rate.to_le_bytes());
        let block_align = channels * (bit_depth / 8);
        bytes.extend_from_slice(&block_align.to_le_bytes());
        bytes.extend_from_slice(&bit_depth.to_le_bytes());
        bytes.extend_from_slice(b"data");
        bytes.extend_from_slice(&data_len.to_le_bytes());
        bytes.resize(bytes.len() + data_len as usize, 0);
        bytes
    }

    fn mp4_box(kind: &[u8; 4], payload: &[u8]) -> Vec<u8> {
        let mut out = Vec::with_capacity(8 + payload.len());
        out.extend_from_slice(&(8 + payload.len() as u32).to_be_bytes());
        out.extend_from_slice(kind);
        out.extend_from_slice(payload);
        out
    }

    fn build_m4a(sample_rate: u32, channels: u16, sample_size: u16) -> Vec<u8> {
        let mut entry_body = vec![0u8; 28];
        entry_body[16..18].copy_from_slice(&channels.to_be_bytes());
        entry_body[18..20].copy_from_slice(&sample_size.to_be_bytes());
        entry_body[24..28].copy_from_slice(&(sample_rate << 16).to_be_bytes());
        let entry = mp4_box(b"mp4a", &entry_body);

        let mut stsd_payload = vec![0u8; 8];
        stsd_payload.extend_from_slice(&entry);
        let stbl = mp4_box(b"stbl", &mp4_box(b"stsd", &stsd_payload));
        let minf = mp4_box(b"minf", &stbl);
        let mdia = mp4_box(b"mdia", &minf);
        let trak = mp4_box(b"trak", &mdia);
        let moov = mp4_box(b"moov", &trak);

        let mut bytes = mp4_box(b"ftyp", b"M4A \0\0\0\0M4A mp42isom");
        bytes.extend_from_slice(&moov);
        bytes
    }

    fn temp_file(name: &str, data: &[u8]) -> std::path::PathBuf {
        let path = std::env::temp_dir().join(format!("dot_music_verify_{name}_{}", std::process::id()));
        let mut f = File::create(&path).unwrap();
        f.write_all(data).unwrap();
        path
    }

    #[test]
    fn detects_hires_flac() {
        let path = temp_file("hires.flac", &build_flac(96_000, 2, 24, 96_000 * 10));
        let res = verify_audio_file(&path, QualityTier::HiResLossless);
        let _ = std::fs::remove_file(&path);

        assert!(res.valid);
        assert!(res.meets_target_quality);
        let h = res.header.unwrap();
        assert_eq!(h.container, "flac");
        assert_eq!(h.sample_rate, 96_000);
        assert_eq!(h.bit_depth, 24);
        assert_eq!(h.channels, 2);
        assert_eq!(h.total_samples, Some(960_000));
        assert_eq!(h.detected_tier, QualityTier::HiResLossless);
    }

    #[test]
    fn flags_cd_flac_below_hires_target() {
        let path = temp_file("cd.flac", &build_flac(44_100, 2, 16, 44_100));
        let res = verify_audio_file(&path, QualityTier::HiResLossless);
        let _ = std::fs::remove_file(&path);

        assert!(res.valid);
        assert!(!res.meets_target_quality);
        assert_eq!(res.header.unwrap().detected_tier, QualityTier::Lossless);
    }

    #[test]
    fn detects_hires_wav() {
        let path = temp_file("hires.wav", &build_wav(88_200, 2, 24, 600));
        let res = verify_audio_file(&path, QualityTier::HiResLossless);
        let _ = std::fs::remove_file(&path);

        assert!(res.valid);
        assert!(res.meets_target_quality);
        let h = res.header.unwrap();
        assert_eq!(h.container, "wav");
        assert_eq!(h.sample_rate, 88_200);
        assert_eq!(h.bit_depth, 24);
        assert_eq!(h.total_samples, Some(100));
    }

    #[test]
    fn detects_m4a_as_standard_and_never_as_lossless() {
        let path = temp_file("audio.m4a", &build_m4a(44_100, 2, 16));
        let standard = verify_audio_file(&path, QualityTier::Standard);
        let lossless = verify_audio_file(&path, QualityTier::Lossless);

        assert!(standard.valid);
        assert!(standard.meets_target_quality);
        assert!(lossless.valid);
        assert!(!lossless.meets_target_quality);
        let h = standard.header.unwrap();
        assert_eq!(h.container, "m4a");
        assert_eq!(h.sample_rate, 44_100);
        assert_eq!(h.channels, 2);
        assert_eq!(h.detected_tier, QualityTier::Standard);

        let bad = temp_file("bad.m4a", b"\0\0\0\x10ftypnot an audio track");
        let bad_result = verify_audio_file(&bad, QualityTier::Standard);
        let _ = std::fs::remove_file(&path);
        let _ = std::fs::remove_file(&bad);
        assert!(!bad_result.valid);
    }

    #[test]
    fn rejects_invalid_bytes() {
        let path = temp_file("bad.flac", b"not audio data at all");
        let res = verify_audio_file(&path, QualityTier::Lossless);
        let _ = std::fs::remove_file(&path);

        assert!(!res.valid);
        assert!(!res.meets_target_quality);
    }
}
