use crate::coding::{
    crc32c_extend, decode_length_prefixed, encode_length_prefixed, mask_crc, ValueType,
};
use crate::error::{LevelDbError, Result};

pub const LOG_BLOCK_SIZE: usize = 32768;
pub const LOG_HEADER_SIZE: usize = 7;

const RECORD_FULL: u8 = 1;
const RECORD_FIRST: u8 = 2;
const RECORD_MIDDLE: u8 = 3;
const RECORD_LAST: u8 = 4;

/// Reads all logical records from a LevelDB WAL or MANIFEST log stream.
pub fn read_log_records(data: &[u8]) -> Result<Vec<Vec<u8>>> {
    read_log_records_impl(data, false)
}

/// Tolerant WAL log reader: returns all valid records decoded before any truncated/recycled tail
/// instead of discarding the entire `.log` file (common after Android app kills/suspends).
pub fn read_log_records_tolerant(data: &[u8]) -> Vec<Vec<u8>> {
    read_log_records_impl(data, true).unwrap_or_default()
}

fn read_log_records_impl(data: &[u8], tolerant: bool) -> Result<Vec<Vec<u8>>> {
    let mut records = Vec::new();
    let mut current: Option<Vec<u8>> = None;
    let mut block_start = 0usize;

    while block_start < data.len() {
        let block_end = (block_start + LOG_BLOCK_SIZE).min(data.len());
        let block = &data[block_start..block_end];
        let mut pos = 0usize;

        while pos + LOG_HEADER_SIZE <= block.len() {
            let expected_crc = u32::from_le_bytes(block[pos..pos + 4].try_into().unwrap());
            let length = u16::from_le_bytes(block[pos + 4..pos + 6].try_into().unwrap()) as usize;
            let rec_type = block[pos + 6];

            // Zeroed / kZeroType preallocated padding inside a block
            if rec_type == 0 {
                break;
            }

            let payload_start = pos + LOG_HEADER_SIZE;
            let payload_end = payload_start + length;
            if payload_end > block.len() {
                // Truncated tail record (possible after ungraceful shutdown)
                return Ok(records);
            }

            let payload = &block[payload_start..payload_end];
            let actual_crc = mask_crc(crc32c_extend(crc32c_extend(0, &[rec_type]), payload));
            if actual_crc != expected_crc {
                if tolerant {
                    // Stop reading corrupt tail but preserve all earlier valid WAL records!
                    return Ok(records);
                }
                return Err(LevelDbError::Corruption(format!(
                    "WAL/MANIFEST record CRC mismatch at offset {}",
                    block_start + pos
                )));
            }

            match rec_type {
                RECORD_FULL => {
                    current = None;
                    records.push(payload.to_vec());
                }
                RECORD_FIRST => {
                    current = Some(payload.to_vec());
                }
                RECORD_MIDDLE => {
                    if let Some(buf) = current.as_mut() {
                        buf.extend_from_slice(payload);
                    }
                }
                RECORD_LAST => {
                    if let Some(mut buf) = current.take() {
                        buf.extend_from_slice(payload);
                        records.push(buf);
                    }
                }
                _ => {
                    if tolerant {
                        return Ok(records);
                    }
                    return Err(LevelDbError::Corruption(format!(
                        "unknown WAL record type {rec_type}"
                    )));
                }
            }

            pos = payload_end;
        }

        block_start += LOG_BLOCK_SIZE;
    }

    Ok(records)
}

/// Writes logical records into LevelDB WAL / MANIFEST 32KB-framed binary format.
pub struct LogWriter {
    buf: Vec<u8>,
    block_offset: usize,
}

impl LogWriter {
    pub fn new() -> Self {
        Self {
            buf: Vec::new(),
            block_offset: 0,
        }
    }

    pub fn add_record(&mut self, mut payload: &[u8]) {
        let mut begin = true;
        loop {
            let leftover = LOG_BLOCK_SIZE - self.block_offset;
            if leftover < LOG_HEADER_SIZE {
                if leftover > 0 {
                    self.buf.resize(self.buf.len() + leftover, 0);
                }
                self.block_offset = 0;
            }

            let avail = LOG_BLOCK_SIZE - self.block_offset - LOG_HEADER_SIZE;
            let frag_len = payload.len().min(avail);
            let end = frag_len == payload.len();

            let rec_type = match (begin, end) {
                (true, true) => RECORD_FULL,
                (true, false) => RECORD_FIRST,
                (false, false) => RECORD_MIDDLE,
                (false, true) => RECORD_LAST,
            };

            let fragment = &payload[..frag_len];
            let crc = mask_crc(crc32c_extend(crc32c_extend(0, &[rec_type]), fragment));
            self.buf.extend_from_slice(&crc.to_le_bytes());
            self.buf.extend_from_slice(&(frag_len as u16).to_le_bytes());
            self.buf.push(rec_type);
            self.buf.extend_from_slice(fragment);

            self.block_offset += LOG_HEADER_SIZE + frag_len;
            payload = &payload[frag_len..];
            begin = false;

            if payload.is_empty() {
                break;
            }
        }
    }

    pub fn into_bytes(self) -> Vec<u8> {
        self.buf
    }
}

impl Default for LogWriter {
    fn default() -> Self {
        Self::new()
    }
}

#[derive(Debug, Clone)]
pub enum WriteOp {
    Put { key: Vec<u8>, value: Vec<u8> },
    Delete { key: Vec<u8> },
}

#[derive(Debug, Clone, Default)]
pub struct WriteBatch {
    pub ops: Vec<WriteOp>,
}

impl WriteBatch {
    pub fn new() -> Self {
        Self { ops: Vec::new() }
    }

    pub fn put(&mut self, key: impl Into<Vec<u8>>, value: impl Into<Vec<u8>>) {
        self.ops.push(WriteOp::Put {
            key: key.into(),
            value: value.into(),
        });
    }

    pub fn delete(&mut self, key: impl Into<Vec<u8>>) {
        self.ops.push(WriteOp::Delete { key: key.into() });
    }

    pub fn is_empty(&self) -> bool {
        self.ops.is_empty()
    }

    pub fn len(&self) -> usize {
        self.ops.len()
    }

    /// Encodes a WriteBatch using the standard LevelDB WAL binary format.
    pub fn encode(&self, start_sequence: u64) -> Vec<u8> {
        let mut out = Vec::new();
        out.extend_from_slice(&start_sequence.to_le_bytes());
        out.extend_from_slice(&(self.ops.len() as u32).to_le_bytes());
        for op in &self.ops {
            match op {
                WriteOp::Put { key, value } => {
                    out.push(ValueType::Value as u8);
                    encode_length_prefixed(key, &mut out);
                    encode_length_prefixed(value, &mut out);
                }
                WriteOp::Delete { key } => {
                    out.push(ValueType::Deletion as u8);
                    encode_length_prefixed(key, &mut out);
                }
            }
        }
        out
    }

    /// Decodes a LevelDB WAL WriteBatch record into (start_sequence, ops).
    pub fn decode(record: &[u8]) -> Result<(u64, Vec<WriteOp>)> {
        if record.len() < 12 {
            return Err(LevelDbError::Corruption(
                "WriteBatch record shorter than 12 bytes".into(),
            ));
        }
        let start_seq = u64::from_le_bytes(record[0..8].try_into().unwrap());
        let expected_count = u32::from_le_bytes(record[8..12].try_into().unwrap()) as usize;
        let mut pos = 12usize;
        let mut ops = Vec::with_capacity(expected_count.min(4096));

        while pos < record.len() {
            let tag = ValueType::from_u8(record[pos])?;
            pos += 1;
            let (key, n) = decode_length_prefixed(&record[pos..])?;
            pos += n;
            match tag {
                ValueType::Value => {
                    let (val, m) = decode_length_prefixed(&record[pos..])?;
                    pos += m;
                    ops.push(WriteOp::Put {
                        key: key.to_vec(),
                        value: val.to_vec(),
                    });
                }
                ValueType::Deletion => {
                    ops.push(WriteOp::Delete { key: key.to_vec() });
                }
            }
        }

        if ops.len() != expected_count {
            return Err(LevelDbError::Corruption(format!(
                "WriteBatch count mismatch: expected {expected_count}, decoded {}",
                ops.len()
            )));
        }

        Ok((start_seq, ops))
    }
}
