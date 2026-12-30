use std::cmp::Ordering;

use crate::error::{LevelDbError, Result};

/// CRC32C (Castagnoli) lookup table generated at compile time.
const CRC32C_TABLE: [u32; 256] = {
    let mut table = [0u32; 256];
    let poly: u32 = 0x82F6_3B78;
    let mut i = 0;
    while i < 256 {
        let mut crc = i as u32;
        let mut j = 0;
        while j < 8 {
            if (crc & 1) != 0 {
                crc = (crc >> 1) ^ poly;
            } else {
                crc >>= 1;
            }
            j += 1;
        }
        table[i] = crc;
        i += 1;
    }
    table
};

pub fn crc32c_extend(init: u32, data: &[u8]) -> u32 {
    let mut crc = !init;
    for &b in data {
        let idx = ((crc ^ (b as u32)) & 0xFF) as usize;
        crc = (crc >> 8) ^ CRC32C_TABLE[idx];
    }
    !crc
}

pub fn crc32c(data: &[u8]) -> u32 {
    crc32c_extend(0, data)
}

/// LevelDB CRC masking constant.
const MASK_DELTA: u32 = 0xa282_ead8;

pub fn mask_crc(crc: u32) -> u32 {
    ((crc >> 15) | (crc << 17)).wrapping_add(MASK_DELTA)
}

pub fn unmask_crc(masked: u32) -> u32 {
    let rot = masked.wrapping_sub(MASK_DELTA);
    (rot >> 17) | (rot << 15)
}

pub fn encode_varint32(mut v: u32, out: &mut Vec<u8>) {
    while v >= 0x80 {
        out.push(((v & 0x7F) as u8) | 0x80);
        v >>= 7;
    }
    out.push(v as u8);
}

pub fn encode_varint64(mut v: u64, out: &mut Vec<u8>) {
    while v >= 0x80 {
        out.push(((v & 0x7F) as u8) | 0x80);
        v >>= 7;
    }
    out.push(v as u8);
}

pub fn decode_varint32(data: &[u8]) -> Result<(u32, usize)> {
    let mut result: u32 = 0;
    let mut shift: u32 = 0;
    for (i, &b) in data.iter().enumerate().take(5) {
        result |= ((b & 0x7F) as u32) << shift;
        if (b & 0x80) == 0 {
            return Ok((result, i + 1));
        }
        shift += 7;
    }
    Err(LevelDbError::Corruption("truncated or invalid varint32".into()))
}

pub fn decode_varint64(data: &[u8]) -> Result<(u64, usize)> {
    let mut result: u64 = 0;
    let mut shift: u32 = 0;
    for (i, &b) in data.iter().enumerate().take(10) {
        result |= ((b & 0x7F) as u64) << shift;
        if (b & 0x80) == 0 {
            return Ok((result, i + 1));
        }
        shift += 7;
    }
    Err(LevelDbError::Corruption("truncated or invalid varint64".into()))
}

pub fn encode_length_prefixed(slice: &[u8], out: &mut Vec<u8>) {
    encode_varint32(slice.len() as u32, out);
    out.extend_from_slice(slice);
}

pub fn decode_length_prefixed(data: &[u8]) -> Result<(&[u8], usize)> {
    let (len, n) = decode_varint32(data)?;
    let end = n
        .checked_add(len as usize)
        .ok_or_else(|| LevelDbError::Corruption("length prefix overflow".into()))?;
    if end > data.len() {
        return Err(LevelDbError::Corruption(
            "length-prefixed slice exceeds input".into(),
        ));
    }
    Ok((&data[n..end], end))
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum ValueType {
    Deletion = 0,
    Value = 1,
}

impl ValueType {
    pub fn from_u8(v: u8) -> Result<Self> {
        match v {
            0 => Ok(Self::Deletion),
            1 => Ok(Self::Value),
            _ => Err(LevelDbError::Corruption(format!("invalid value type {v}"))),
        }
    }
}

pub const MAX_SEQUENCE_NUMBER: u64 = (1u64 << 56) - 1;

pub fn pack_sequence_and_type(seq: u64, vt: ValueType) -> u64 {
    (seq << 8) | (vt as u64)
}

pub fn build_internal_key(user_key: &[u8], seq: u64, vt: ValueType) -> Vec<u8> {
    let mut buf = Vec::with_capacity(user_key.len() + 8);
    buf.extend_from_slice(user_key);
    buf.extend_from_slice(&pack_sequence_and_type(seq, vt).to_le_bytes());
    buf
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ParsedInternalKey<'a> {
    pub user_key: &'a [u8],
    pub sequence: u64,
    pub value_type: ValueType,
}

pub fn parse_internal_key(ikey: &[u8]) -> Result<ParsedInternalKey<'_>> {
    if ikey.len() < 8 {
        return Err(LevelDbError::Corruption(
            "internal key shorter than 8 bytes".into(),
        ));
    }
    let split = ikey.len() - 8;
    let tag = u64::from_le_bytes(ikey[split..].try_into().unwrap());
    let vt = ValueType::from_u8((tag & 0xFF) as u8)?;
    let sequence = tag >> 8;
    Ok(ParsedInternalKey {
        user_key: &ikey[..split],
        sequence,
        value_type: vt,
    })
}

pub fn extract_user_key(ikey: &[u8]) -> Result<&[u8]> {
    if ikey.len() < 8 {
        return Err(LevelDbError::Corruption(
            "internal key shorter than 8 bytes".into(),
        ));
    }
    Ok(&ikey[..ikey.len() - 8])
}

/// LevelDB InternalKeyComparator: user_key ASC, tag (seq<<8 | type) DESC.
pub fn compare_internal_keys(a: &[u8], b: &[u8]) -> Ordering {
    if a.len() < 8 || b.len() < 8 {
        return a.cmp(b);
    }
    let (au, at) = a.split_at(a.len() - 8);
    let (bu, bt) = b.split_at(b.len() - 8);
    match au.cmp(bu) {
        Ordering::Equal => {
            let a_tag = u64::from_le_bytes(at.try_into().unwrap());
            let b_tag = u64::from_le_bytes(bt.try_into().unwrap());
            b_tag.cmp(&a_tag)
        }
        other => other,
    }
}
