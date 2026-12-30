use std::io::{Read, Write};

use flate2::read::{DeflateDecoder, ZlibDecoder};
use flate2::write::{DeflateEncoder, ZlibEncoder};
use flate2::Compression;

use crate::error::{LevelDbError, Result};

/// Mojang leveldb-mcpe block compression IDs.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum CompressionType {
    None = 0,
    Snappy = 1,
    Zlib = 2,
    ZlibRaw = 4,
}

impl CompressionType {
    pub fn from_u8(v: u8) -> Result<Self> {
        match v {
            0 => Ok(Self::None),
            1 => Ok(Self::Snappy),
            2 => Ok(Self::Zlib),
            4 => Ok(Self::ZlibRaw),
            other => Err(LevelDbError::UnsupportedCompression(other)),
        }
    }
}

pub fn decompress_block(kind: CompressionType, data: &[u8]) -> Result<Vec<u8>> {
    match kind {
        CompressionType::None => Ok(data.to_vec()),
        CompressionType::Snappy => snap::raw::Decoder::new()
            .decompress_vec(data)
            .map_err(|e| LevelDbError::Corruption(format!("snappy decompress error: {e}"))),
        CompressionType::Zlib => {
            let mut dec = ZlibDecoder::new(data);
            let mut out = Vec::new();
            dec.read_to_end(&mut out)
                .map_err(|e| LevelDbError::Corruption(format!("zlib decompress error: {e}")))?;
            Ok(out)
        }
        CompressionType::ZlibRaw => {
            let mut dec = DeflateDecoder::new(data);
            let mut out = Vec::new();
            dec.read_to_end(&mut out)
                .map_err(|e| LevelDbError::Corruption(format!("raw deflate decompress error: {e}")))?;
            Ok(out)
        }
    }
}

pub fn compress_block(kind: CompressionType, data: &[u8]) -> Result<(CompressionType, Vec<u8>)> {
    match kind {
        CompressionType::None => Ok((CompressionType::None, data.to_vec())),
        CompressionType::Snappy => {
            let compressed = snap::raw::Encoder::new()
                .compress_vec(data)
                .map_err(|e| LevelDbError::Corruption(format!("snappy compress error: {e}")))?;
            if compressed.len() < data.len() - (data.len() / 8) {
                Ok((CompressionType::Snappy, compressed))
            } else {
                Ok((CompressionType::None, data.to_vec()))
            }
        }
        CompressionType::Zlib => {
            let mut enc = ZlibEncoder::new(Vec::new(), Compression::default());
            enc.write_all(data)?;
            let compressed = enc.finish()?;
            if compressed.len() < data.len() {
                Ok((CompressionType::Zlib, compressed))
            } else {
                Ok((CompressionType::None, data.to_vec()))
            }
        }
        CompressionType::ZlibRaw => {
            let mut enc = DeflateEncoder::new(Vec::new(), Compression::default());
            enc.write_all(data)?;
            let compressed = enc.finish()?;
            if compressed.len() < data.len() {
                Ok((CompressionType::ZlibRaw, compressed))
            } else {
                Ok((CompressionType::None, data.to_vec()))
            }
        }
    }
}
