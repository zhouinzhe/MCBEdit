pub mod coding;
pub mod compression;
pub mod error;
pub mod log;
pub mod manifest;
pub mod table;

use std::collections::{BTreeMap, HashMap};
use std::fs::{self, File};
use std::io::Write;
use std::path::{Path, PathBuf};

use crate::coding::{build_internal_key, compare_internal_keys, ValueType};
use crate::compression::CompressionType;
use crate::error::{LevelDbError, Result};
use crate::log::{read_log_records_tolerant, LogWriter, WriteBatch, WriteOp};
use crate::manifest::{FileMeta, VersionEdit, VersionSet};
use crate::table::{TableBuilder, TableReadCache, TableReader};

/// Pure-Rust Mojang LevelDB engine supporting None (0), Snappy (1), Zlib (2), and ZlibRaw (4).
///
/// Uses a bounded open-file pool (`<= 48` FDs with Unix `pread`) plus a 512-block decompressed
/// SSTable block cache so concurrent Android map tile rendering never hits `EMFILE` and avoids
/// re-decompressing the same SSTable data block across adjacent SubChunk keys.
pub struct LevelDb {
    dir: PathBuf,
    version_set: VersionSet,
    tables: HashMap<u64, TableReader>,
    read_cache: TableReadCache,
    /// Replayed active WAL entries: user_key -> (sequence, Some(value) | None for deletion)
    wal_entries: BTreeMap<Vec<u8>, (u64, Option<Vec<u8>>)>,
    /// Highest sequence seen across MANIFEST and active WAL files
    max_sequence: u64,
    /// Compression used when writing new SSTables (ZlibRaw = 4 matches Mojang MCBE default)
    write_compression: CompressionType,
}

impl LevelDb {
    /// Opens an existing LevelDB directory (typically `<world>/db`).
    pub fn open(dir: impl AsRef<Path>) -> Result<Self> {
        let dir = dir.as_ref().to_path_buf();
        let current_path = dir.join("CURRENT");
        if !current_path.exists() {
            return Err(LevelDbError::InvalidManifest(format!(
                "missing CURRENT file in {:?}",
                dir
            )));
        }

        let current_name = fs::read_to_string(&current_path)?.trim().to_string();
        if current_name.is_empty() {
            return Err(LevelDbError::InvalidManifest("empty CURRENT file".into()));
        }

        let manifest_path = dir.join(&current_name);
        let manifest_bytes = fs::read(&manifest_path).map_err(|e| {
            LevelDbError::InvalidManifest(format!("cannot read {:?}: {e}", manifest_path))
        })?;
        let version_set = VersionSet::from_manifest_bytes(&manifest_bytes)?;

        // Open all live SSTable index blocks (file handles are closed immediately after reading footer+index)
        let mut tables = HashMap::new();
        for list in version_set.levels.values() {
            for meta in list {
                let table_path = Self::resolve_table_path(&dir, meta.file_number)?;
                let reader = TableReader::open(meta.file_number, &table_path)?;
                tables.insert(meta.file_number, reader);
            }
        }

        // Replay live WAL (.log) files in ascending file number order
        let mut wal_files = Vec::new();
        for entry in fs::read_dir(&dir)? {
            let entry = entry?;
            let fname = entry.file_name();
            let fname_str = fname.to_string_lossy();
            if let Some(stem) = fname_str.strip_suffix(".log") {
                if let Ok(num) = stem.parse::<u64>() {
                    if num >= version_set.log_number
                        || (version_set.prev_log_number != 0 && num == version_set.prev_log_number)
                    {
                        wal_files.push((num, entry.path()));
                    }
                }
            }
        }
        wal_files.sort_by_key(|(num, _)| *num);

        let mut wal_entries: BTreeMap<Vec<u8>, (u64, Option<Vec<u8>>)> = BTreeMap::new();
        let mut max_sequence = version_set.last_sequence;

        for (_num, log_path) in wal_files {
            let raw = fs::read(&log_path)?;
            if raw.is_empty() {
                continue;
            }
            // Preserve all valid WAL records before any truncated/recycled tail
            let records = read_log_records_tolerant(&raw);
            for rec in records {
                let Ok((start_seq, ops)) = WriteBatch::decode(&rec) else {
                    continue;
                };
                for (i, op) in ops.into_iter().enumerate() {
                    let seq = start_seq + i as u64;
                    if seq > max_sequence {
                        max_sequence = seq;
                    }
                    match op {
                        WriteOp::Put { key, value } => {
                            let should_replace = wal_entries
                                .get(&key)
                                .map(|(s, _)| seq >= *s)
                                .unwrap_or(true);
                            if should_replace {
                                wal_entries.insert(key, (seq, Some(value)));
                            }
                        }
                        WriteOp::Delete { key } => {
                            let should_replace = wal_entries
                                .get(&key)
                                .map(|(s, _)| seq >= *s)
                                .unwrap_or(true);
                            if should_replace {
                                wal_entries.insert(key, (seq, None));
                            }
                        }
                    }
                }
            }
        }

        Ok(Self {
            dir,
            version_set,
            tables,
            read_cache: TableReadCache::new(48, 512),
            wal_entries,
            max_sequence,
            write_compression: CompressionType::ZlibRaw,
        })
    }

    /// Creates a brand-new empty Mojang-compatible LevelDB directory.
    pub fn create_empty(dir: impl AsRef<Path>) -> Result<Self> {
        let dir = dir.as_ref().to_path_buf();
        fs::create_dir_all(&dir)?;

        let log_num = 1u64;
        let manifest_num = 2u64;
        let next_file_num = 3u64;

        let log_path = dir.join(format!("{log_num:06}.log"));
        File::create(&log_path)?.sync_all()?;

        let edit = VersionEdit {
            comparator: Some("leveldb.BytewiseComparator".into()),
            log_number: Some(log_num),
            prev_log_number: Some(0),
            next_file_number: Some(next_file_num),
            last_sequence: Some(0),
            ..Default::default()
        };

        let mut log_writer = LogWriter::new();
        log_writer.add_record(&edit.encode());
        let manifest_name = format!("MANIFEST-{manifest_num:06}");
        let mut mf = File::create(dir.join(&manifest_name))?;
        mf.write_all(&log_writer.into_bytes())?;
        mf.sync_all()?;

        Self::write_current_atomic(&dir, &manifest_name)?;
        Self::open(dir)
    }

    pub fn set_write_compression(&mut self, comp: CompressionType) {
        self.write_compression = comp;
    }

    pub fn dir(&self) -> &Path {
        &self.dir
    }

    /// Looks up the latest live value for `key` across active WAL and all SSTable levels.
    pub fn get(&self, key: &[u8]) -> Result<Option<Vec<u8>>> {
        // 1. WAL (highest precedence)
        if let Some((_, val_opt)) = self.wal_entries.get(key) {
            return Ok(val_opt.clone());
        }

        // 2. Level 0 (overlapping key ranges; pick highest sequence number across matching L0 tables)
        let mut best_l0: Option<(u64, ValueType, Vec<u8>)> = None;
        if let Some(l0_files) = self.version_set.levels.get(&0) {
            for meta in l0_files {
                if key < meta.smallest_user_key()? || key > meta.largest_user_key()? {
                    continue;
                }
                if let Some(reader) = self.tables.get(&meta.file_number) {
                    if let Some((seq, vt, val)) = reader.get(key, &self.read_cache)? {
                        let is_newer = best_l0.as_ref().map(|(s, _, _)| seq > *s).unwrap_or(true);
                        if is_newer {
                            best_l0 = Some((seq, vt, val));
                        }
                    }
                }
            }
        }
        if let Some((_, vt, val)) = best_l0 {
            return match vt {
                ValueType::Value => Ok(Some(val)),
                ValueType::Deletion => Ok(None),
            };
        }

        // 3. Levels >= 1 (sorted by InternalKey, non-overlapping except rare equal-user-key boundaries)
        for (&lvl, files) in &self.version_set.levels {
            if lvl == 0 {
                continue;
            }
            let pos = files.partition_point(|m| {
                m.largest_user_key().map(|lk| lk < key).unwrap_or(false)
            });
            let mut idx = pos;
            while idx < files.len() {
                let meta = &files[idx];
                if key < meta.smallest_user_key()? {
                    break;
                }
                if key <= meta.largest_user_key()? {
                    if let Some(reader) = self.tables.get(&meta.file_number) {
                        if let Some((_, vt, val)) = reader.get(key, &self.read_cache)? {
                            return match vt {
                                ValueType::Value => Ok(Some(val)),
                                ValueType::Deletion => Ok(None),
                            };
                        }
                    }
                }
                idx += 1;
            }
        }

        Ok(None)
    }

    /// Scans all live key/value pairs matching `prefix`, resolving shadowing and deletions.
    pub fn scan_prefix(&self, prefix: &[u8]) -> Result<BTreeMap<Vec<u8>, Vec<u8>>> {
        let mut merged: BTreeMap<Vec<u8>, (u64, Option<Vec<u8>>)> = BTreeMap::new();

        for list in self.version_set.levels.values() {
            for meta in list {
                if !prefix.is_empty() {
                    let largest = meta.largest_user_key()?;
                    if largest < prefix {
                        continue;
                    }
                    let smallest = meta.smallest_user_key()?;
                    if smallest > prefix && !smallest.starts_with(prefix) {
                        continue;
                    }
                }
                if let Some(reader) = self.tables.get(&meta.file_number) {
                    reader.scan_prefix(prefix, &self.read_cache, |ukey, seq, vt, val| {
                        let update = merged
                            .get(ukey)
                            .map(|(old_seq, _)| seq > *old_seq)
                            .unwrap_or(true);
                        if update {
                            let v = match vt {
                                ValueType::Value => Some(val.to_vec()),
                                ValueType::Deletion => None,
                            };
                            merged.insert(ukey.to_vec(), (seq, v));
                        }
                        Ok(())
                    })?;
                }
            }
        }

        for (k, (seq, val_opt)) in &self.wal_entries {
            if !prefix.is_empty() && !k.starts_with(prefix) {
                continue;
            }
            let update = merged
                .get(k)
                .map(|(old_seq, _)| *seq >= *old_seq)
                .unwrap_or(true);
            if update {
                merged.insert(k.clone(), (*seq, val_opt.clone()));
            }
        }

        let mut live = BTreeMap::new();
        for (k, (_, v_opt)) in merged {
            if let Some(v) = v_opt {
                live.insert(k, v);
            }
        }
        Ok(live)
    }

    /// Scans ONLY live keys matching `predicate` without retaining values in memory.
    pub fn list_keys_matching<F>(&self, mut predicate: F) -> Result<Vec<Vec<u8>>>
    where
        F: FnMut(&[u8]) -> bool,
    {
        let mut seen: BTreeMap<Vec<u8>, (u64, bool)> = BTreeMap::new();

        for list in self.version_set.levels.values() {
            for meta in list {
                if let Some(reader) = self.tables.get(&meta.file_number) {
                    reader.scan_prefix(&[], &self.read_cache, |ukey, seq, vt, _val| {
                        if !predicate(ukey) {
                            return Ok(());
                        }
                        let update = seen
                            .get(ukey)
                            .map(|(old_seq, _)| seq > *old_seq)
                            .unwrap_or(true);
                        if update {
                            seen.insert(ukey.to_vec(), (seq, vt == ValueType::Value));
                        }
                        Ok(())
                    })?;
                }
            }
        }

        for (k, (seq, val_opt)) in &self.wal_entries {
            if !predicate(k) {
                continue;
            }
            let update = seen
                .get(k)
                .map(|(old_seq, _)| *seq >= *old_seq)
                .unwrap_or(true);
            if update {
                seen.insert(k.clone(), (*seq, val_opt.is_some()));
            }
        }

        Ok(seen
            .into_iter()
            .filter_map(|(k, (_, live))| if live { Some(k) } else { None })
            .collect())
    }

    /// Atomically commits a WriteBatch to disk without modifying existing SSTables.
    pub fn commit(&mut self, batch: &WriteBatch) -> Result<()> {
        if batch.is_empty() {
            return Ok(());
        }

        let mut combined: BTreeMap<Vec<u8>, (u64, Option<Vec<u8>>)> = self.wal_entries.clone();
        let mut seq = self.max_sequence;

        for op in &batch.ops {
            seq += 1;
            match op {
                WriteOp::Put { key, value } => {
                    combined.insert(key.clone(), (seq, Some(value.clone())));
                }
                WriteOp::Delete { key } => {
                    combined.insert(key.clone(), (seq, None));
                }
            }
        }

        let mut sorted_entries: Vec<(Vec<u8>, Vec<u8>)> = Vec::with_capacity(combined.len());
        for (user_key, (entry_seq, val_opt)) in combined {
            match val_opt {
                Some(v) => {
                    let ikey = build_internal_key(&user_key, entry_seq, ValueType::Value);
                    sorted_entries.push((ikey, v));
                }
                None => {
                    let ikey = build_internal_key(&user_key, entry_seq, ValueType::Deletion);
                    sorted_entries.push((ikey, Vec::new()));
                }
            }
        }
        sorted_entries.sort_by(|(a, _), (b, _)| compare_internal_keys(a, b));

        let smallest_ikey = sorted_entries.first().unwrap().0.clone();
        let largest_ikey = sorted_entries.last().unwrap().0.clone();

        let mut next_num = self.version_set.next_file_number.max(2);
        let ldb_num = next_num;
        next_num += 1;
        let new_log_num = next_num;
        next_num += 1;
        let new_manifest_num = next_num;
        next_num += 1;

        let ldb_path = self.dir.join(format!("{ldb_num:06}.ldb"));
        let ldb_size =
            TableBuilder::write_table(&ldb_path, &sorted_entries, self.write_compression)?;
        let new_reader = TableReader::open(ldb_num, &ldb_path)?;

        let new_log_path = self.dir.join(format!("{new_log_num:06}.log"));
        File::create(&new_log_path)?.sync_all()?;

        let mut next_vs = self.version_set.clone();
        next_vs.log_number = new_log_num;
        next_vs.prev_log_number = 0;
        next_vs.next_file_number = next_num;
        next_vs.last_sequence = seq;
        let l0 = next_vs.levels.entry(0).or_default();
        l0.insert(
            0,
            FileMeta {
                level: 0,
                file_number: ldb_num,
                file_size: ldb_size,
                smallest_ikey,
                largest_ikey,
            },
        );

        let manifest_name = format!("MANIFEST-{new_manifest_num:06}");
        let manifest_path = self.dir.join(&manifest_name);
        let mut log_writer = LogWriter::new();
        log_writer.add_record(&next_vs.to_snapshot_edit().encode());
        let mut mf = File::create(&manifest_path)?;
        mf.write_all(&log_writer.into_bytes())?;
        mf.sync_all()?;

        Self::write_current_atomic(&self.dir, &manifest_name)?;

        if let Ok(read_dir) = fs::read_dir(&self.dir) {
            for entry in read_dir.flatten() {
                let fname = entry.file_name();
                let s = fname.to_string_lossy();
                if let Some(stem) = s.strip_suffix(".log") {
                    if let Ok(num) = stem.parse::<u64>() {
                        if num < new_log_num {
                            let _ = fs::remove_file(entry.path());
                        }
                    }
                }
            }
        }

        self.version_set = next_vs;
        self.tables.insert(ldb_num, new_reader);
        self.wal_entries.clear();
        self.max_sequence = seq;

        Ok(())
    }

    fn resolve_table_path(dir: &Path, file_number: u64) -> Result<PathBuf> {
        let ldb = dir.join(format!("{file_number:06}.ldb"));
        if ldb.exists() {
            return Ok(ldb);
        }
        let sst = dir.join(format!("{file_number:06}.sst"));
        if sst.exists() {
            return Ok(sst);
        }
        Err(LevelDbError::InvalidManifest(format!(
            "missing table file {file_number:06}.ldb/.sst in {:?}",
            dir
        )))
    }

    fn write_current_atomic(dir: &Path, manifest_name: &str) -> Result<()> {
        let tmp = dir.join("CURRENT.tmp");
        let target = dir.join("CURRENT");
        {
            let mut f = File::create(&tmp)?;
            f.write_all(manifest_name.as_bytes())?;
            f.write_all(b"\n")?;
            f.sync_all()?;
        }
        fs::rename(&tmp, &target)?;
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn temp_dir(label: &str) -> PathBuf {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let dir = std::env::temp_dir().join(format!("mcbe_ldb_{label}_{nanos}"));
        let _ = fs::remove_dir_all(&dir);
        dir
    }

    #[test]
    fn roundtrip_zlib_raw_and_tombstones() {
        let dir = temp_dir("roundtrip");
        let mut db = LevelDb::create_empty(&dir).unwrap();

        let mut b1 = WriteBatch::new();
        b1.put(b"~local_player", b"player_v1_payload".repeat(20));
        b1.put(b"actorprefix\x01\x00\x00\x00\x00\x00\x00\x00", b"villager_nbt");
        b1.put(b"delete_me", b"ephemeral");
        db.commit(&b1).unwrap();

        db.set_write_compression(CompressionType::Zlib);
        let mut b2 = WriteBatch::new();
        b2.put(b"~local_player", b"player_v2_updated".repeat(15));
        b2.delete(b"delete_me");
        db.commit(&b2).unwrap();

        let reopened = LevelDb::open(&dir).unwrap();
        assert_eq!(
            reopened.get(b"~local_player").unwrap().unwrap(),
            b"player_v2_updated".repeat(15)
        );
        assert!(reopened.get(b"delete_me").unwrap().is_none());
        assert_eq!(
            reopened
                .get(b"actorprefix\x01\x00\x00\x00\x00\x00\x00\x00")
                .unwrap()
                .unwrap(),
            b"villager_nbt"
        );

        let actors = reopened.scan_prefix(b"actorprefix").unwrap();
        assert_eq!(actors.len(), 1);

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn wal_shadow_is_flushed_on_commit() {
        let dir = temp_dir("wal_shadow");
        let db = LevelDb::create_empty(&dir).unwrap();
        let log_num = db.version_set.log_number;
        drop(db);

        let mut wb = WriteBatch::new();
        wb.put(b"~local_player", b"from_wal");
        wb.put(b"kept_from_wal", b"still_here");
        let mut lw = LogWriter::new();
        lw.add_record(&wb.encode(1));
        fs::write(dir.join(format!("{log_num:06}.log")), lw.into_bytes()).unwrap();

        let mut db = LevelDb::open(&dir).unwrap();
        assert_eq!(db.get(b"~local_player").unwrap().unwrap(), b"from_wal");

        let mut edit = WriteBatch::new();
        edit.put(b"~local_player", b"edited_value");
        db.commit(&edit).unwrap();

        let reopened = LevelDb::open(&dir).unwrap();
        assert_eq!(
            reopened.get(b"~local_player").unwrap().unwrap(),
            b"edited_value"
        );
        assert_eq!(
            reopened.get(b"kept_from_wal").unwrap().unwrap(),
            b"still_here"
        );

        let _ = fs::remove_dir_all(&dir);
    }
}
