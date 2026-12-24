//! Fragmented MP4 (DASH) FLAC container helpers.
//!
//! TIDAL's lossless relays (Loudl and the stream manifest) deliver FLAC inside
//! fragmented MP4: an init segment with the `dfLa` STREAMINFO box, followed by
//! media segments whose `mdat` boxes hold raw FLAC frames. The offline
//! transfer layer uses these helpers to rebuild a standard native `.flac`
//! file without pulling in a full DASH/FFmpeg stack.

use crate::downloads::types::{DownloadError, QualityTier};
use std::io::Write;

/// STREAMINFO block header (4 bytes) plus the 34-byte STREAMINFO body.
const STREAMINFO_BLOCK_BYTES: usize = 38;

/// Parsed STREAMINFO values from a Tidal FLAC init segment.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct FlacStreamInfo {
    pub sample_rate: u32,
    pub channels: u16,
    pub bit_depth: u16,
    pub total_samples: Option<u64>,
}

impl FlacStreamInfo {
    pub fn quality_tier(&self) -> QualityTier {
        QualityTier::from_pcm_spec(self.sample_rate, self.bit_depth)
    }
}

#[derive(Clone, Copy)]
struct Mp4Box {
    kind: [u8; 4],
    body: usize,
    end: usize,
}

fn malformed(message: &str) -> DownloadError {
    DownloadError::Verification(format!("Malformed FLAC segment: {message}"))
}

fn read_u32(data: &[u8], offset: usize) -> u32 {
    u32::from_be_bytes([
        data[offset],
        data[offset + 1],
        data[offset + 2],
        data[offset + 3],
    ])
}

fn read_u64(data: &[u8], offset: usize) -> u64 {
    u64::from_be_bytes([
        data[offset],
        data[offset + 1],
        data[offset + 2],
        data[offset + 3],
        data[offset + 4],
        data[offset + 5],
        data[offset + 6],
        data[offset + 7],
    ])
}

/// Iterates the ISO-BMFF boxes in `data[start..end]`, validating that every
/// box fits inside its parent.
fn iter_boxes(data: &[u8], start: usize, end: usize) -> Result<Vec<Mp4Box>, DownloadError> {
    if start > end || end > data.len() {
        return Err(malformed("box range is out of bounds"));
    }
    let mut boxes = Vec::new();
    let mut pos = start;
    while pos < end {
        if end - pos < 8 {
            return Err(malformed("truncated box header"));
        }
        let size32 = read_u32(data, pos);
        let kind = [data[pos + 4], data[pos + 5], data[pos + 6], data[pos + 7]];
        let (header_len, size64) = match size32 {
            0 => (8usize, (end - pos) as u64),
            1 => {
                if end - pos < 16 {
                    return Err(malformed("truncated large box header"));
                }
                (16usize, read_u64(data, pos + 8))
            }
            n => (8usize, u64::from(n)),
        };
        if size64 < header_len as u64 {
            return Err(malformed("box size is smaller than its header"));
        }
        let size = usize::try_from(size64).map_err(|_| malformed("box size overflows"))?;
        let box_end = pos
            .checked_add(size)
            .filter(|&candidate| candidate <= end)
            .ok_or_else(|| malformed("box extends past its parent"))?;
        boxes.push(Mp4Box {
            kind,
            body: pos + header_len,
            end: box_end,
        });
        pos = box_end;
    }
    Ok(boxes)
}

fn find_box_path(
    data: &[u8],
    start: usize,
    end: usize,
    path: &[&[u8; 4]],
) -> Result<Option<Mp4Box>, DownloadError> {
    let Some((first, rest)) = path.split_first() else {
        return Ok(None);
    };
    for mp4_box in iter_boxes(data, start, end)? {
        if &mp4_box.kind != *first {
            continue;
        }
        if rest.is_empty() {
            return Ok(Some(mp4_box));
        }
        // `stsd` has a full-box header plus an entry count, and `fLaC` sample
        // entries carry the fixed audio sample entry fields before children.
        let skip = match &mp4_box.kind {
            b"stsd" => 8,
            b"fLaC" => 28,
            _ => 0,
        };
        let child_start = mp4_box
            .body
            .checked_add(skip)
            .filter(|&candidate| candidate <= mp4_box.end)
            .ok_or_else(|| malformed("sample entry is too small"))?;
        if let Some(found) = find_box_path(data, child_start, mp4_box.end, rest)? {
            return Ok(Some(found));
        }
    }
    Ok(None)
}

const FLAC_SAMPLE_PATH: [&[u8; 4]; 8] = [
    b"moov", b"trak", b"mdia", b"minf", b"stbl", b"stsd", b"fLaC", b"dfLa",
];

/// Extracts the native FLAC header (`fLaC` + STREAMINFO metadata block) from
/// an MP4 init segment carrying Tidal's `dfLa` box.
pub fn header_from_init(init: &[u8]) -> Result<Vec<u8>, DownloadError> {
    let dfla = find_box_path(init, 0, init.len(), &FLAC_SAMPLE_PATH)?
        .ok_or_else(|| malformed("FLAC configuration (dfLa) is missing"))?;
    let payload = &init[dfla.body..dfla.end];
    if payload.len() < 4 + STREAMINFO_BLOCK_BYTES {
        return Err(malformed("FLAC configuration is too small"));
    }
    let metadata = &payload[4..];
    if metadata[0] & 0x7F != 0 {
        return Err(malformed("FLAC STREAMINFO metadata block is missing"));
    }
    let block_len =
        ((metadata[1] as usize) << 16) | ((metadata[2] as usize) << 8) | metadata[3] as usize;
    if block_len != 34 {
        return Err(malformed("FLAC STREAMINFO block has an unexpected length"));
    }

    let mut header = Vec::with_capacity(4 + metadata.len());
    header.extend_from_slice(b"fLaC");
    header.extend_from_slice(metadata);
    Ok(header)
}

/// Reads STREAMINFO fields from a native FLAC header produced by
/// [`header_from_init`].
pub fn stream_info_from_header(header: &[u8]) -> Result<FlacStreamInfo, DownloadError> {
    if header.len() < 4 + STREAMINFO_BLOCK_BYTES || &header[..4] != b"fLaC" {
        return Err(malformed("native FLAC header is truncated"));
    }
    let metadata = &header[4..];
    if metadata[0] & 0x7F != 0 {
        return Err(malformed("FLAC STREAMINFO metadata block is missing"));
    }
    let streaminfo = &metadata[4..4 + 34];
    let raw = u64::from_be_bytes(streaminfo[10..18].try_into().expect("8 bytes"));
    let sample_rate = ((raw >> 44) & 0xF_FFFF) as u32;
    let channels = (((raw >> 41) & 0x07) as u16) + 1;
    let bit_depth = (((raw >> 36) & 0x1F) as u16) + 1;
    let total_samples = raw & 0xF_FFFF_FFFF;
    if sample_rate == 0 || bit_depth == 0 {
        return Err(malformed("FLAC STREAMINFO has no sample rate or bit depth"));
    }
    Ok(FlacStreamInfo {
        sample_rate,
        channels,
        bit_depth,
        total_samples: (total_samples > 0).then_some(total_samples),
    })
}

/// Convenience wrapper: parse STREAMINFO directly from an init segment.
pub fn stream_info_from_init(init: &[u8]) -> Result<FlacStreamInfo, DownloadError> {
    let header = header_from_init(init)?;
    stream_info_from_header(&header)
}

fn is_frame_sync(data: &[u8]) -> bool {
    data.len() >= 2 && data[0] == 0xFF && (data[1] & 0xFE) == 0xF8
}

/// Writes the raw FLAC frames from every top-level `mdat` box of a media
/// segment into `writer`, returning the number of audio bytes written.
pub fn write_segment_frames(
    segment: &[u8],
    writer: &mut impl Write,
) -> Result<u64, DownloadError> {
    let mut written = 0u64;
    for mp4_box in iter_boxes(segment, 0, segment.len())? {
        if &mp4_box.kind != b"mdat" {
            continue;
        }
        let payload = &segment[mp4_box.body..mp4_box.end];
        if !is_frame_sync(payload) {
            return Err(malformed("segment mdat does not start with a FLAC frame"));
        }
        writer
            .write_all(payload)
            .map_err(|err| DownloadError::Io(err.to_string()))?;
        written += payload.len() as u64;
    }
    if written == 0 {
        return Err(malformed("segment contains no audio data"));
    }
    Ok(written)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn mp4_box(kind: &[u8; 4], payload: &[u8]) -> Vec<u8> {
        let mut out = Vec::with_capacity(8 + payload.len());
        out.extend_from_slice(&(8 + payload.len() as u32).to_be_bytes());
        out.extend_from_slice(kind);
        out.extend_from_slice(payload);
        out
    }

    fn concat(parts: &[Vec<u8>]) -> Vec<u8> {
        parts.iter().flatten().copied().collect()
    }

    fn streaminfo_block(sample_rate: u32, channels: u16, bit_depth: u16, total: u64) -> Vec<u8> {
        let mut metadata = vec![0x80, 0x00, 0x00, 34];
        metadata.extend_from_slice(&[0u8; 10]);
        let packed = (u64::from(sample_rate & 0xF_FFFF) << 44)
            | (u64::from((channels - 1) & 0x07) << 41)
            | (u64::from((bit_depth - 1) & 0x1F) << 36)
            | (total & 0xF_FFFF_FFFF);
        metadata.extend_from_slice(&packed.to_be_bytes());
        metadata.extend_from_slice(&[0u8; 16]);
        assert_eq!(metadata.len(), 38);
        metadata
    }

    fn build_init(metadata: &[u8]) -> Vec<u8> {
        let mut dfla_payload = vec![0u8; 4];
        dfla_payload.extend_from_slice(metadata);
        let dfla = mp4_box(b"dfLa", &dfla_payload);

        let mut flac_payload = vec![0u8; 28];
        flac_payload.extend_from_slice(&dfla);
        let flac = mp4_box(b"fLaC", &flac_payload);

        let mut stsd_payload = vec![0u8; 8];
        stsd_payload.extend_from_slice(&flac);
        let stsd = mp4_box(b"stsd", &stsd_payload);

        let stbl = mp4_box(b"stbl", &stsd);
        let minf = mp4_box(b"minf", &stbl);
        let mdia = mp4_box(b"mdia", &minf);
        let trak = mp4_box(b"trak", &mdia);
        let moov = mp4_box(b"moov", &trak);
        concat(&[mp4_box(b"ftyp", &[0u8; 16]), moov])
    }

    fn media_segment(frames: &[u8]) -> Vec<u8> {
        let moof = mp4_box(b"moof", &[0u8; 24]);
        let mdat = mp4_box(b"mdat", frames);
        concat(&[moof, mdat])
    }

    #[test]
    fn extracts_native_flac_header_and_stream_info_from_init() {
        let metadata = streaminfo_block(48_000, 2, 24, 960_000);
        let init = build_init(&metadata);
        let header = header_from_init(&init).unwrap();
        assert_eq!(&header[..4], b"fLaC");
        assert_eq!(&header[4..], &metadata[..]);

        let info = stream_info_from_init(&init).unwrap();
        assert_eq!(info.sample_rate, 48_000);
        assert_eq!(info.channels, 2);
        assert_eq!(info.bit_depth, 24);
        assert_eq!(info.total_samples, Some(960_000));
        assert_eq!(info.quality_tier(), QualityTier::HiResLossless);
    }

    #[test]
    fn writes_only_mdat_payloads_from_media_segments() {
        let frames = [0xFF, 0xF8, 0x01, 0x02, 0x03, 0x04];
        let segment = media_segment(&frames);
        let mut out = Vec::new();
        let written = write_segment_frames(&segment, &mut out).unwrap();
        assert_eq!(written, frames.len() as u64);
        assert_eq!(out, frames);
    }

    #[test]
    fn rejects_segments_without_flac_sync_or_audio() {
        let bad_sync = media_segment(&[0x00, 0x01, 0x02]);
        let mut out = Vec::new();
        assert!(matches!(
            write_segment_frames(&bad_sync, &mut out),
            Err(DownloadError::Verification(_))
        ));

        let no_mdat = mp4_box(b"moof", &[0u8; 16]);
        assert!(matches!(
            write_segment_frames(&no_mdat, &mut out),
            Err(DownloadError::Verification(_))
        ));
    }

    #[test]
    fn rejects_malformed_or_missing_init_boxes() {
        assert!(matches!(
            header_from_init(b"not an mp4"),
            Err(DownloadError::Verification(_))
        ));
        let truncated = [0u8, 0, 0, 100, b'm', b'o', b'o', b'v'];
        assert!(matches!(
            header_from_init(&truncated),
            Err(DownloadError::Verification(_))
        ));
        let wrong_block = streaminfo_block(44_100, 2, 16, 44_100);
        let mut bad_metadata = wrong_block;
        bad_metadata[0] &= 0x7F;
        bad_metadata[0] |= 0x01;
        assert!(matches!(
            header_from_init(&build_init(&bad_metadata)),
            Err(DownloadError::Verification(_))
        ));
    }
}
