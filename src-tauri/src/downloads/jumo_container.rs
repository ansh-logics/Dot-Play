//! Jumo container parsing and segment decryption helpers.
//!
//! Mirrors the Levyra Jumo container format: the init segment's custom `uuid`
//! box carries a segment byte-length table and a native 42-byte FLAC header;
//! every media segment's custom `uuid` box lists frames (size, flags, IV) that
//! decrypt with AES-CTR into raw FLAC frames stored before the `mdat` end.

use crate::downloads::fmp4_flac;
use crate::downloads::types::DownloadError;
use aes::cipher::{KeyIvInit, StreamCipher};
use std::io::Write;

type Aes128Ctr = ctr::Ctr128BE<aes::Aes128>;
type Aes256Ctr = ctr::Ctr128BE<aes::Aes256>;

const INIT_USER_TYPE: [u8; 16] = [
    0xc7, 0xc7, 0x5d, 0xf0, 0xfd, 0xd9, 0x51, 0xe9, 0x8f, 0xc2, 0x29, 0x71, 0xe4, 0xac, 0xf8,
    0xd2,
];
const SEGMENT_USER_TYPE: [u8; 16] = [
    0x3b, 0x42, 0x12, 0x92, 0x56, 0xf3, 0x5f, 0x75, 0x92, 0x36, 0x63, 0xb6, 0x9a, 0x1f, 0x52,
    0xb2,
];
const FLAC_MARKER: &[u8; 4] = b"fLaC";
const FLAC_HEADER_BYTES: usize = 42;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct JumoTableEntry {
    pub byte_length: u64,
    pub sample_count: u64,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct JumoInitInfo {
    pub kind: String,
    pub header: Vec<u8>,
    pub table: Vec<JumoTableEntry>,
    pub sample_rate: u32,
    pub bit_depth: u16,
    pub total_samples: u64,
    pub channels: u16,
}

impl JumoInitInfo {
    pub fn total_audio_bytes(&self) -> u64 {
        let table_bytes: u64 = self.table.iter().map(|entry| entry.byte_length).sum();
        table_bytes + if self.kind == "flac" { self.header.len() as u64 } else { 0 }
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct JumoFrameInfo {
    pub size: u64,
    pub flags: u16,
    pub iv: Vec<u8>,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct JumoSegmentLayout {
    pub data_start: usize,
    pub mdat_end: usize,
    pub frames: Vec<JumoFrameInfo>,
}

#[derive(Clone, Copy, Debug)]
struct JumoBox {
    kind: [u8; 4],
    start: usize,
    end: usize,
}

fn malformed(message: &str) -> DownloadError {
    DownloadError::Verification(format!("Malformed Jumo segment: {message}"))
}

fn read_u16(data: &[u8], offset: usize) -> u16 {
    u16::from_be_bytes([data[offset], data[offset + 1]])
}

fn read_u32(data: &[u8], offset: usize) -> u32 {
    u32::from_be_bytes([
        data[offset],
        data[offset + 1],
        data[offset + 2],
        data[offset + 3],
    ])
}

fn find_boxes(data: &[u8]) -> Vec<JumoBox> {
    let mut boxes = Vec::new();
    let mut position = 0usize;
    while position + 8 <= data.len() {
        let mut size = u64::from(read_u32(data, position));
        if size == 1 {
            size = (data.len() - position) as u64;
        }
        if size < 8 || position as u64 + size > data.len() as u64 {
            break;
        }
        let kind = [
            data[position + 4],
            data[position + 5],
            data[position + 6],
            data[position + 7],
        ];
        let end = position + size as usize;
        boxes.push(JumoBox {
            kind,
            start: position,
            end,
        });
        position = end;
    }
    boxes
}

fn find_uuid_box(data: &[u8], user_type: &[u8; 16]) -> Option<JumoBox> {
    find_boxes(data).into_iter().find(|b| {
        &b.kind == b"uuid"
            && b.start + 24 <= b.end
            && &data[b.start + 8..b.start + 24] == user_type
    })
}

fn find_box_end(data: &[u8], kind: &[u8; 4]) -> Option<usize> {
    find_boxes(data)
        .into_iter()
        .find(|b| &b.kind == kind)
        .map(|b| b.end)
}

fn parse_table(data: &[u8], payload_start: usize, payload_end: usize, key_length: usize) -> Vec<JumoTableEntry> {
    let mut table = Vec::new();
    let Some(mut position) = payload_start
        .checked_add(28)
        .and_then(|v| v.checked_add(key_length))
    else {
        return table;
    };
    if position + 1 > payload_end {
        return table;
    }
    let skip = data[position] as usize;
    position = position.saturating_add(1).saturating_add(skip);
    if position + 2 > payload_end {
        return table;
    }
    let count = read_u16(data, position) as usize;
    position += 2;
    for _ in 0..count {
        if position + 8 > payload_end {
            break;
        }
        table.push(JumoTableEntry {
            byte_length: u64::from(read_u32(data, position)),
            sample_count: u64::from(read_u32(data, position + 4)),
        });
        position += 8;
    }
    table
}

fn index_of_pattern(data: &[u8], start: usize, end: usize, pattern: &[u8]) -> Option<usize> {
    let limit = end.min(data.len()).checked_sub(pattern.len())?;
    (start..=limit).find(|&i| &data[i..i + pattern.len()] == pattern)
}

/// Parses the init segment UUID payload. Returns a `kind` of `flac` when a
/// complete native FLAC header is present, otherwise `mp4`.
pub fn parse_init(init: &[u8]) -> Result<JumoInitInfo, DownloadError> {
    let uuid_box = find_uuid_box(init, &INIT_USER_TYPE)
        .ok_or_else(|| malformed("Jumo init segment has no init uuid box"))?;
    let payload_start = uuid_box.start + 24;
    let payload_end = uuid_box.end;
    if payload_end < payload_start || payload_end - payload_start < 28 {
        return Err(malformed("Jumo init uuid payload too short"));
    }
    if payload_start + 28 > init.len() {
        return Err(malformed("Jumo init uuid payload is truncated"));
    }
    let key_length = read_u16(init, payload_start + 26) as usize;
    let region_end = payload_end.min(payload_start + 28 + key_length);
    let table = parse_table(init, payload_start, payload_end, key_length);

    if let Some(flac_index) = index_of_pattern(init, payload_start, region_end, FLAC_MARKER) {
        if flac_index + FLAC_HEADER_BYTES <= region_end {
            let mut header = init[flac_index..flac_index + FLAC_HEADER_BYTES].to_vec();
            header[4] |= 0x80;
            let info = fmp4_flac::stream_info_from_header(&header)
                .map_err(|_| malformed("Jumo init FLAC header is invalid"))?;
            return Ok(JumoInitInfo {
                kind: "flac".into(),
                header,
                table,
                sample_rate: info.sample_rate,
                bit_depth: info.bit_depth,
                total_samples: info.total_samples.unwrap_or(0),
                channels: info.channels,
            });
        }
    }

    Ok(JumoInitInfo {
        kind: "mp4".into(),
        header: init.to_vec(),
        table,
        sample_rate: 44_100,
        bit_depth: 16,
        total_samples: 0,
        channels: 2,
    })
}

/// Parses the segment UUID payload into a concrete frame layout.
pub fn parse_segment(segment: &[u8]) -> Result<JumoSegmentLayout, DownloadError> {
    let uuid_box = find_uuid_box(segment, &SEGMENT_USER_TYPE)
        .ok_or_else(|| malformed("Jumo media segment has no segment uuid box"))?;
    let mdat_end = find_box_end(segment, b"mdat").unwrap_or(segment.len());
    let payload_start = uuid_box.start + 24;
    if payload_start + 12 > segment.len() {
        return Err(malformed("Jumo segment uuid header truncated"));
    }
    let data_offset = u64::from(read_u32(segment, payload_start + 4));
    let uuid_to_mdat = mdat_end.saturating_sub(uuid_box.start) as u64;
    if mdat_end < uuid_box.start || data_offset > uuid_to_mdat {
        return Err(malformed("Jumo segment data offset out of range"));
    }
    let entry_size = segment[payload_start + 8] as usize;
    let frame_count = ((segment[payload_start + 9] as usize) << 16)
        | ((segment[payload_start + 10] as usize) << 8)
        | (segment[payload_start + 11] as usize);
    let stride = 8usize.saturating_add(entry_size);

    let mut frames = Vec::with_capacity(frame_count.min(1_000_000));
    let mut entry = payload_start + 12;
    for _ in 0..frame_count {
        if entry.checked_add(stride).is_none_or(|end| end > segment.len()) {
            return Err(malformed("Jumo segment uuid entries truncated"));
        }
        let size = u64::from(read_u32(segment, entry));
        let flags = read_u16(segment, entry + 6);
        let iv_length = entry_size.min(16);
        let iv = segment[entry + 8..entry + 8 + iv_length].to_vec();
        frames.push(JumoFrameInfo { size, flags, iv });
        entry += stride;
    }

    let data_start = uuid_box.start + data_offset as usize;
    if data_start > mdat_end {
        return Err(malformed("Jumo segment data start is past mdat"));
    }
    Ok(JumoSegmentLayout {
        data_start,
        mdat_end,
        frames,
    })
}

/// Writes the decrypted `mdat` payload for one segment, returning bytes written.
pub fn write_decrypted_segment(
    segment: &[u8],
    content_key: &[u8],
    layout: &JumoSegmentLayout,
    writer: &mut impl Write,
) -> Result<u64, DownloadError> {
    if content_key.len() != 16 && content_key.len() != 32 {
        return Err(malformed("Jumo content key must be 16 or 32 bytes"));
    }
    let mut written = 0u64;
    let mut position = layout.data_start;
    for frame in &layout.frames {
        let frame_size = usize::try_from(frame.size)
            .map_err(|_| malformed("Jumo frame size overflows"))?;
        let frame_end = position
            .checked_add(frame_size)
            .filter(|&end| end <= segment.len())
            .ok_or_else(|| malformed("Jumo frame overruns segment"))?;
        if frame.flags == 0 {
            writer
                .write_all(&segment[position..frame_end])
                .map_err(|err| DownloadError::Io(err.to_string()))?;
        } else {
            let mut decrypted = segment[position..frame_end].to_vec();
            let mut iv = [0u8; 16];
            let copy_len = frame.iv.len().min(8);
            iv[..copy_len].copy_from_slice(&frame.iv[..copy_len]);
            match content_key.len() {
                16 => {
                    let mut cipher = Aes128Ctr::new_from_slices(content_key, &iv)
                        .map_err(|_| malformed("invalid Jumo AES-128 key or IV"))?;
                    cipher.apply_keystream(&mut decrypted);
                }
                32 => {
                    let mut cipher = Aes256Ctr::new_from_slices(content_key, &iv)
                        .map_err(|_| malformed("invalid Jumo AES-256 key or IV"))?;
                    cipher.apply_keystream(&mut decrypted);
                }
                _ => unreachable!(),
            }
            writer
                .write_all(&decrypted)
                .map_err(|err| DownloadError::Io(err.to_string()))?;
        }
        written += frame_size as u64;
        position = frame_end;
    }
    if position < layout.mdat_end {
        writer
            .write_all(&segment[position..layout.mdat_end])
            .map_err(|err| DownloadError::Io(err.to_string()))?;
        written += (layout.mdat_end - position) as u64;
    }
    Ok(written)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn box_bytes(kind: &[u8; 4], payload: &[u8]) -> Vec<u8> {
        let mut out = Vec::with_capacity(8 + payload.len());
        out.extend_from_slice(&(8 + payload.len() as u32).to_be_bytes());
        out.extend_from_slice(kind);
        out.extend_from_slice(payload);
        out
    }

    fn streaminfo_metadata(sample_rate: u32, channels: u16, bit_depth: u16, total: u64) -> Vec<u8> {
        let mut meta = vec![0x00, 0x00, 0x00, 34];
        meta.extend_from_slice(&[0u8; 10]);
        let packed = (u64::from(sample_rate) << 44)
            | (u64::from(channels - 1) << 41)
            | (u64::from(bit_depth - 1) << 36)
            | total;
        meta.extend_from_slice(&packed.to_be_bytes());
        meta.extend_from_slice(&[0u8; 16]);
        meta
    }

    fn build_init(header: &[u8], table: &[(u32, u32)], key: &[u8]) -> Vec<u8> {
        // The first 28 bytes end with a region length that covers the key
        // blob and its embedded FLAC header; the segment table follows it.
        let mut payload = vec![0u8; 26];
        payload.extend_from_slice(&((key.len() + header.len()) as u16).to_be_bytes());
        payload.extend_from_slice(key);
        payload.extend_from_slice(header);
        payload.push(0); // skip byte
        payload.extend_from_slice(&(table.len() as u16).to_be_bytes());
        for (len, samples) in table {
            payload.extend_from_slice(&len.to_be_bytes());
            payload.extend_from_slice(&samples.to_be_bytes());
        }
        let mut uuid_payload = Vec::new();
        uuid_payload.extend_from_slice(&INIT_USER_TYPE);
        uuid_payload.extend_from_slice(&payload);
        box_bytes(b"uuid", &uuid_payload)
    }

    fn build_segment(data: &[u8], frames: &[(u32, u16, [u8; 8])], include_mdat: bool) -> Vec<u8> {
        // Payload layout after the 24-byte uuid box header:
        // 4 reserved bytes, dataOffset, entrySize, 3-byte frame count, entries.
        let entry_size = 8usize;
        let stride = 8 + entry_size;
        let header_bytes = 24 + 4 + 4 + 1 + 3;
        let mdat_header = if include_mdat { 8u32 } else { 0 };
        let data_offset = header_bytes as u32 + (frames.len() * stride) as u32 + mdat_header;
        let mut payload = vec![0u8; 4];
        payload.extend_from_slice(&data_offset.to_be_bytes());
        payload.push(entry_size as u8);
        payload.push(((frames.len() >> 16) & 0xFF) as u8);
        payload.push(((frames.len() >> 8) & 0xFF) as u8);
        payload.push((frames.len() & 0xFF) as u8);
        for (size, flags, iv) in frames {
            payload.extend_from_slice(&size.to_be_bytes());
            payload.extend_from_slice(&[0u8; 2]);
            payload.extend_from_slice(&flags.to_be_bytes());
            payload.extend_from_slice(iv);
        }
        let mut uuid_payload = Vec::new();
        uuid_payload.extend_from_slice(&SEGMENT_USER_TYPE);
        uuid_payload.extend_from_slice(&payload);
        let uuid = box_bytes(b"uuid", &uuid_payload);
        if include_mdat {
            let mut out = uuid;
            out.extend_from_slice(&box_bytes(b"mdat", data));
            out
        } else {
            let mut out = uuid;
            out.extend_from_slice(data);
            out
        }
    }

    #[test]
    fn parses_init_header_and_segment_table() {
        let mut header = Vec::from(*FLAC_MARKER);
        header.extend_from_slice(&streaminfo_metadata(96_000, 2, 24, 960_000));
        assert_eq!(header.len(), 42);
        let init = build_init(&header, &[(1000, 4800), (2000, 9600)], b"0123456789abcdef");
        let parsed = parse_init(&init).unwrap();
        assert_eq!(parsed.kind, "flac");
        assert_eq!(parsed.sample_rate, 96_000);
        assert_eq!(parsed.bit_depth, 24);
        assert_eq!(parsed.channels, 2);
        assert_eq!(parsed.table.len(), 2);
        assert_eq!(parsed.table[0].byte_length, 1000);
        assert_eq!(parsed.total_audio_bytes(), 42 + 3000);
        assert_eq!(parsed.header[4], 0x80);
    }

    #[test]
    fn decrypts_plain_and_aes_ctr_frames() {
        let key = [7u8; 16];
        let iv8 = [1u8, 2, 3, 4, 5, 6, 7, 8];
        let plain = b"first-frame-data".to_vec();
        let secret = b"second-encrypted-frame-data".to_vec();
        let mut encrypted = secret.clone();
        let mut iv16 = [0u8; 16];
        iv16[..8].copy_from_slice(&iv8);
        let mut cipher = Aes128Ctr::new_from_slices(&key, &iv16).unwrap();
        cipher.apply_keystream(&mut encrypted);

        let mut data = Vec::new();
        data.extend_from_slice(&plain);
        data.extend_from_slice(&encrypted);
        let frames = vec![
            (plain.len() as u32, 0u16, [0u8; 8]),
            (encrypted.len() as u32, 1u16, iv8),
        ];
        let segment = build_segment(&data, &frames, true);
        let layout = parse_segment(&segment).unwrap();
        assert_eq!(layout.frames.len(), 2);
        assert_eq!(layout.mdat_end - layout.data_start, data.len());

        let mut out = Vec::new();
        let written = write_decrypted_segment(&segment, &key, &layout, &mut out).unwrap();
        assert_eq!(written as usize, data.len());
        let mut expected = plain;
        expected.extend_from_slice(&secret);
        assert_eq!(out, expected);
    }

    #[test]
    fn rejects_segments_without_uuid_or_out_of_range_frames() {
        assert!(matches!(parse_segment(b"\0\0\0\x08mdat"), Err(DownloadError::Verification(_))));
        let segment = build_segment(b"abc", &[(99, 0, [0u8; 8])], true);
        let layout = parse_segment(&segment).unwrap();
        let mut out = Vec::new();
        assert!(matches!(
            write_decrypted_segment(&segment, &[7u8; 16], &layout, &mut out),
            Err(DownloadError::Verification(_))
        ));
    }
}
