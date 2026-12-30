use std::collections::{BTreeMap, HashSet};

use crate::coding::{
    decode_length_prefixed, decode_varint32, decode_varint64, encode_length_prefixed,
    encode_varint32, encode_varint64, extract_user_key,
};
use crate::error::{LevelDbError, Result};
use crate::log::read_log_records;

const TAG_COMPARATOR: u32 = 1;
const TAG_LOG_NUMBER: u32 = 2;
const TAG_NEXT_FILE_NUMBER: u32 = 3;
const TAG_LAST_SEQUENCE: u32 = 4;
const TAG_COMPACT_POINTER: u32 = 5;
const TAG_DELETED_FILE: u32 = 6;
const TAG_NEW_FILE: u32 = 7;
const TAG_PREV_LOG_NUMBER: u32 = 9;

#[derive(Debug, Clone)]
pub struct FileMeta {
    pub level: u32,
    pub file_number: u64,
    pub file_size: u64,
    pub smallest_ikey: Vec<u8>,
    pub largest_ikey: Vec<u8>,
}

impl FileMeta {
    pub fn smallest_user_key(&self) -> Result<&[u8]> {
        extract_user_key(&self.smallest_ikey)
    }

    pub fn largest_user_key(&self) -> Result<&[u8]> {
        extract_user_key(&self.largest_ikey)
    }
}

#[derive(Debug, Clone, Default)]
pub struct VersionEdit {
    pub comparator: Option<String>,
    pub log_number: Option<u64>,
    pub prev_log_number: Option<u64>,
    pub next_file_number: Option<u64>,
    pub last_sequence: Option<u64>,
    pub compact_pointers: Vec<(u32, Vec<u8>)>,
    pub deleted_files: Vec<(u32, u64)>,
    pub new_files: Vec<FileMeta>,
}

impl VersionEdit {
    pub fn decode(data: &[u8]) -> Result<Self> {
        let mut edit = Self::default();
        let mut pos = 0usize;

        while pos < data.len() {
            let (tag, n) = decode_varint32(&data[pos..])?;
            pos += n;
            match tag {
                TAG_COMPARATOR => {
                    let (s, m) = decode_length_prefixed(&data[pos..])?;
                    pos += m;
                    edit.comparator = Some(String::from_utf8_lossy(s).into_owned());
                }
                TAG_LOG_NUMBER => {
                    let (v, m) = decode_varint64(&data[pos..])?;
                    pos += m;
                    edit.log_number = Some(v);
                }
                TAG_PREV_LOG_NUMBER => {
                    let (v, m) = decode_varint64(&data[pos..])?;
                    pos += m;
                    edit.prev_log_number = Some(v);
                }
                TAG_NEXT_FILE_NUMBER => {
                    let (v, m) = decode_varint64(&data[pos..])?;
                    pos += m;
                    edit.next_file_number = Some(v);
                }
                TAG_LAST_SEQUENCE => {
                    let (v, m) = decode_varint64(&data[pos..])?;
                    pos += m;
                    edit.last_sequence = Some(v);
                }
                TAG_COMPACT_POINTER => {
                    let (level, m1) = decode_varint32(&data[pos..])?;
                    pos += m1;
                    let (key, m2) = decode_length_prefixed(&data[pos..])?;
                    pos += m2;
                    edit.compact_pointers.push((level, key.to_vec()));
                }
                TAG_DELETED_FILE => {
                    let (level, m1) = decode_varint32(&data[pos..])?;
                    pos += m1;
                    let (fnum, m2) = decode_varint64(&data[pos..])?;
                    pos += m2;
                    edit.deleted_files.push((level, fnum));
                }
                TAG_NEW_FILE => {
                    let (level, m1) = decode_varint32(&data[pos..])?;
                    pos += m1;
                    let (fnum, m2) = decode_varint64(&data[pos..])?;
                    pos += m2;
                    let (fsize, m3) = decode_varint64(&data[pos..])?;
                    pos += m3;
                    let (smallest, m4) = decode_length_prefixed(&data[pos..])?;
                    pos += m4;
                    let (largest, m5) = decode_length_prefixed(&data[pos..])?;
                    pos += m5;
                    edit.new_files.push(FileMeta {
                        level,
                        file_number: fnum,
                        file_size: fsize,
                        smallest_ikey: smallest.to_vec(),
                        largest_ikey: largest.to_vec(),
                    });
                }
                other => {
                    return Err(LevelDbError::InvalidManifest(format!(
                        "unknown VersionEdit tag {other}"
                    )));
                }
            }
        }

        Ok(edit)
    }

    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::new();
        if let Some(ref cmp) = self.comparator {
            encode_varint32(TAG_COMPARATOR, &mut out);
            encode_length_prefixed(cmp.as_bytes(), &mut out);
        }
        if let Some(v) = self.log_number {
            encode_varint32(TAG_LOG_NUMBER, &mut out);
            encode_varint64(v, &mut out);
        }
        if let Some(v) = self.prev_log_number {
            encode_varint32(TAG_PREV_LOG_NUMBER, &mut out);
            encode_varint64(v, &mut out);
        }
        if let Some(v) = self.next_file_number {
            encode_varint32(TAG_NEXT_FILE_NUMBER, &mut out);
            encode_varint64(v, &mut out);
        }
        if let Some(v) = self.last_sequence {
            encode_varint32(TAG_LAST_SEQUENCE, &mut out);
            encode_varint64(v, &mut out);
        }
        for (level, key) in &self.compact_pointers {
            encode_varint32(TAG_COMPACT_POINTER, &mut out);
            encode_varint32(*level, &mut out);
            encode_length_prefixed(key, &mut out);
        }
        for (level, fnum) in &self.deleted_files {
            encode_varint32(TAG_DELETED_FILE, &mut out);
            encode_varint32(*level, &mut out);
            encode_varint64(*fnum, &mut out);
        }
        for f in &self.new_files {
            encode_varint32(TAG_NEW_FILE, &mut out);
            encode_varint32(f.level, &mut out);
            encode_varint64(f.file_number, &mut out);
            encode_varint64(f.file_size, &mut out);
            encode_length_prefixed(&f.smallest_ikey, &mut out);
            encode_length_prefixed(&f.largest_ikey, &mut out);
        }
        out
    }
}

#[derive(Debug, Clone)]
pub struct VersionSet {
    pub comparator: String,
    pub log_number: u64,
    pub prev_log_number: u64,
    pub next_file_number: u64,
    pub last_sequence: u64,
    pub levels: BTreeMap<u32, Vec<FileMeta>>,
}

impl VersionSet {
    pub fn from_manifest_bytes(data: &[u8]) -> Result<Self> {
        let records = read_log_records(data)?;
        let mut comparator = "leveldb.BytewiseComparator".to_string();
        let mut log_number = 0u64;
        let mut prev_log_number = 0u64;
        let mut next_file_number = 2u64;
        let mut last_sequence = 0u64;

        // Track live files per level via (level, file_number)
        let mut deleted_at: HashSet<(u32, u64)> = HashSet::new();
        let mut files: BTreeMap<(u32, u64), FileMeta> = BTreeMap::new();

        for rec in records {
            let edit = VersionEdit::decode(&rec)?;
            if let Some(c) = edit.comparator {
                comparator = c;
            }
            if let Some(v) = edit.log_number {
                log_number = v;
            }
            if let Some(v) = edit.prev_log_number {
                prev_log_number = v;
            }
            if let Some(v) = edit.next_file_number {
                next_file_number = v;
            }
            if let Some(v) = edit.last_sequence {
                last_sequence = v;
            }
            for (lvl, fnum) in edit.deleted_files {
                files.remove(&(lvl, fnum));
                deleted_at.insert((lvl, fnum));
            }
            for f in edit.new_files {
                deleted_at.remove(&(f.level, f.file_number));
                files.insert((f.level, f.file_number), f);
            }
        }

        let mut levels: BTreeMap<u32, Vec<FileMeta>> = BTreeMap::new();
        for ((lvl, _), meta) in files {
            levels.entry(lvl).or_default().push(meta);
        }

        // Level 0 sorted by descending file_number (newest first);
        // Levels >= 1 sorted by ascending smallest_user_key (non-overlapping).
        for (&lvl, list) in levels.iter_mut() {
            if lvl == 0 {
                list.sort_by(|a, b| b.file_number.cmp(&a.file_number));
            } else {
                list.sort_by(|a, b| {
                    let au = a.smallest_user_key().unwrap_or(&[]);
                    let bu = b.smallest_user_key().unwrap_or(&[]);
                    au.cmp(bu)
                });
            }
        }

        Ok(Self {
            comparator,
            log_number,
            prev_log_number,
            next_file_number,
            last_sequence,
            levels,
        })
    }

    /// Exports the full live state as a single self-contained VersionEdit snapshot.
    pub fn to_snapshot_edit(&self) -> VersionEdit {
        let mut edit = VersionEdit {
            comparator: Some(self.comparator.clone()),
            log_number: Some(self.log_number),
            prev_log_number: Some(self.prev_log_number),
            next_file_number: Some(self.next_file_number),
            last_sequence: Some(self.last_sequence),
            ..Default::default()
        };
        for list in self.levels.values() {
            for meta in list {
                edit.new_files.push(meta.clone());
            }
        }
        edit
    }
}
