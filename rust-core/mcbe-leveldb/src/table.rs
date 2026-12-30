use std::cmp::Ordering;
use std::fs::File;
use std::io::{Read, Seek, SeekFrom, Write};
use std::num::NonZeroUsize;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

#[cfg(unix)]
use std::os::unix::fs::FileExt;

use lru::LruCache;

use crate::coding::{
    build_internal_key, compare_internal_keys, crc32c_extend, decode_varint32, decode_varint64,
    encode_varint32, encode_varint64, mask_crc, parse_internal_key, ValueType,
    MAX_SEQUENCE_NUMBER,
};
use crate::compression::{compress_block, decompress_block, CompressionType};
use crate::error::{LevelDbError, Result};

const TABLE_MAGIC_NUMBER: u64 = 0xdb47_7524_8b80_fb57;
const FOOTER_ENCODED_LENGTH: usize = 48;
const BLOCK_TRAILER_SIZE: usize = 5;
const TARGET_BLOCK_SIZE: usize = 4096;
const DATA_RESTART_INTERVAL: usize = 16;

/// Bounded thread-safe file descriptor pool + decompressed SSTable data block LRU cache.
///
/// Prevents Android EMFILE ("too many open files") under parallel Rayon tile rendering and
/// eliminates redundant ZlibRaw decompression when reading adjacent SubChunk keys in the same block.
pub struct TableReadCache {
    files: Mutex<LruCache<u64, Arc<File>>>,
    blocks: Mutex<LruCache<(u64, u64), Arc<Vec<u8>>>>,
}

impl TableReadCache {
    pub fn new(max_open_files: usize, max_cached_blocks: usize) -> Self {
        Self {
            files: Mutex::new(LruCache::new(NonZeroUsize::new(max_open_files.max(8)).unwrap())),
            blocks: Mutex::new(LruCache::new(
                NonZeroUsize::new(max_cached_blocks.max(32)).unwrap(),
            )),
        }
    }

    pub fn get_or_open(&self, file_number: u64, path: &Path) -> Result<Arc<File>> {
        if let Ok(mut guard) = self.files.lock() {
            if let Some(f) = guard.get(&file_number) {
                return Ok(Arc::clone(f));
            }
        }
        let opened = Arc::new(File::open(path)?);
        if let Ok(mut guard) = self.files.lock() {
            guard.put(file_number, Arc::clone(&opened));
        }
        Ok(opened)
    }

    pub fn get_block(&self, file_number: u64, offset: u64) -> Option<Arc<Vec<u8>>> {
        self.blocks
            .lock()
            .ok()
            .and_then(|mut g| g.get(&(file_number, offset)).cloned())
    }

    pub fn put_block(&self, file_number: u64, offset: u64, data: Arc<Vec<u8>>) {
        if let Ok(mut g) = self.blocks.lock() {
            g.put((file_number, offset), data);
        }
    }
}

#[derive(Debug, Clone, Copy)]
pub struct BlockHandle {
    pub offset: u64,
    pub size: u64,
}

impl BlockHandle {
    fn encode(&self, out: &mut Vec<u8>) {
        encode_varint64(self.offset, out);
        encode_varint64(self.size, out);
    }

    fn decode(data: &[u8]) -> Result<(Self, usize)> {
        let (offset, n1) = decode_varint64(data)?;
        let (size, n2) = decode_varint64(&data[n1..])?;
        Ok((Self { offset, size }, n1 + n2))
    }
}

/// Decodes all (key, value) entries from an uncompressed LevelDB block.
fn decode_block_entries(block: &[u8]) -> Result<Vec<(Vec<u8>, Vec<u8>)>> {
    if block.len() < 4 {
        return Err(LevelDbError::Corruption("block shorter than 4 bytes".into()));
    }
    let num_restarts = u32::from_le_bytes(block[block.len() - 4..].try_into().unwrap()) as usize;
    let footer_bytes = 4usize
        .checked_add(num_restarts.saturating_mul(4))
        .ok_or_else(|| LevelDbError::Corruption("restart array overflow".into()))?;
    if footer_bytes > block.len() {
        return Err(LevelDbError::Corruption(
            "restart array exceeds block size".into(),
        ));
    }
    let limit = block.len() - footer_bytes;

    let mut entries = Vec::new();
    let mut prev_key = Vec::new();
    let mut pos = 0usize;

    while pos < limit {
        let (shared, n1) = decode_varint32(&block[pos..limit])?;
        pos += n1;
        let (non_shared, n2) = decode_varint32(&block[pos..limit])?;
        pos += n2;
        let (val_len, n3) = decode_varint32(&block[pos..limit])?;
        pos += n3;

        let shared = shared as usize;
        let non_shared = non_shared as usize;
        let val_len = val_len as usize;

        if shared > prev_key.len() || pos + non_shared + val_len > limit {
            return Err(LevelDbError::Corruption(
                "corrupted prefix-compressed entry in SSTable block".into(),
            ));
        }

        let mut key = Vec::with_capacity(shared + non_shared);
        key.extend_from_slice(&prev_key[..shared]);
        key.extend_from_slice(&block[pos..pos + non_shared]);
        pos += non_shared;

        let value = block[pos..pos + val_len].to_vec();
        pos += val_len;

        prev_key = key.clone();
        entries.push((key, value));
    }

    Ok(entries)
}

/// Streaming entry iterator over a single uncompressed LevelDB block without cloning values needlessly.
fn for_each_block_entry<F>(block: &[u8], mut f: F) -> Result<()>
where
    F: FnMut(&[u8], &[u8]) -> Result<bool>,
{
    if block.len() < 4 {
        return Err(LevelDbError::Corruption("block shorter than 4 bytes".into()));
    }
    let num_restarts = u32::from_le_bytes(block[block.len() - 4..].try_into().unwrap()) as usize;
    let footer_bytes = 4usize
        .checked_add(num_restarts.saturating_mul(4))
        .ok_or_else(|| LevelDbError::Corruption("restart array overflow".into()))?;
    if footer_bytes > block.len() {
        return Err(LevelDbError::Corruption(
            "restart array exceeds block size".into(),
        ));
    }
    let limit = block.len() - footer_bytes;

    let mut key_buf = Vec::new();
    let mut pos = 0usize;

    while pos < limit {
        let (shared, n1) = decode_varint32(&block[pos..limit])?;
        pos += n1;
        let (non_shared, n2) = decode_varint32(&block[pos..limit])?;
        pos += n2;
        let (val_len, n3) = decode_varint32(&block[pos..limit])?;
        pos += n3;

        let shared = shared as usize;
        let non_shared = non_shared as usize;
        let val_len = val_len as usize;

        if shared > key_buf.len() || pos + non_shared + val_len > limit {
            return Err(LevelDbError::Corruption(
                "corrupted prefix-compressed entry in SSTable block".into(),
            ));
        }

        key_buf.truncate(shared);
        key_buf.extend_from_slice(&block[pos..pos + non_shared]);
        pos += non_shared;

        let value = &block[pos..pos + val_len];
        pos += val_len;

        if !f(&key_buf, value)? {
            break;
        }
    }

    Ok(())
}

/// Read-only SSTable reader keeping only the compact Index Block in RAM and sharing a bounded
/// thread-safe FilePool + BlockCache for lock-free pread(2) lookups.
pub struct TableReader {
    file_number: u64,
    path: PathBuf,
    index: Vec<(Vec<u8>, BlockHandle)>,
}

impl TableReader {
    pub fn open(file_number: u64, path: impl AsRef<Path>) -> Result<Self> {
        let path = path.as_ref().to_path_buf();
        let mut file = File::open(&path)?;
        let file_len = file.metadata()?.len();
        if file_len < FOOTER_ENCODED_LENGTH as u64 {
            return Err(LevelDbError::Corruption(format!(
                "SSTable {:?} too small ({file_len} bytes)",
                path
            )));
        }

        let mut footer = [0u8; FOOTER_ENCODED_LENGTH];
        file.seek(SeekFrom::End(-(FOOTER_ENCODED_LENGTH as i64)))?;
        file.read_exact(&mut footer)?;

        let magic = u64::from_le_bytes(footer[40..48].try_into().unwrap());
        if magic != TABLE_MAGIC_NUMBER {
            return Err(LevelDbError::Corruption(format!(
                "SSTable {:?} bad magic: {magic:#x}",
                path
            )));
        }

        let (_meta_handle, n1) = BlockHandle::decode(&footer[..40])?;
        let (index_handle, _) = BlockHandle::decode(&footer[n1..40])?;

        let index_bytes = Self::read_block_sync(&mut file, index_handle)?;
        let raw_entries = decode_block_entries(&index_bytes)?;

        let mut index = Vec::with_capacity(raw_entries.len());
        for (k, v) in raw_entries {
            let (handle, _) = BlockHandle::decode(&v)?;
            index.push((k, handle));
        }

        Ok(Self {
            file_number,
            path,
            index,
        })
    }

    fn read_block_sync(file: &mut File, handle: BlockHandle) -> Result<Vec<u8>> {
        let total = (handle.size as usize)
            .checked_add(BLOCK_TRAILER_SIZE)
            .ok_or_else(|| LevelDbError::Corruption("block handle size overflow".into()))?;
        let mut raw = vec![0u8; total];
        file.seek(SeekFrom::Start(handle.offset))?;
        file.read_exact(&mut raw)?;
        Self::verify_and_decompress(handle, &raw)
    }

    fn read_block_cached(&self, cache: &TableReadCache, handle: BlockHandle) -> Result<Arc<Vec<u8>>> {
        if let Some(hit) = cache.get_block(self.file_number, handle.offset) {
            return Ok(hit);
        }

        let total = (handle.size as usize)
            .checked_add(BLOCK_TRAILER_SIZE)
            .ok_or_else(|| LevelDbError::Corruption("block handle size overflow".into()))?;
        let mut raw = vec![0u8; total];

        let file = cache.get_or_open(self.file_number, &self.path)?;
        #[cfg(unix)]
        {
            file.read_exact_at(&mut raw, handle.offset)?;
        }
        #[cfg(not(unix))]
        {
            let mut f = File::open(&self.path)?;
            f.seek(SeekFrom::Start(handle.offset))?;
            f.read_exact(&mut raw)?;
        }

        let decompressed = Arc::new(Self::verify_and_decompress(handle, &raw)?);
        cache.put_block(self.file_number, handle.offset, Arc::clone(&decompressed));
        Ok(decompressed)
    }

    fn verify_and_decompress(handle: BlockHandle, raw: &[u8]) -> Result<Vec<u8>> {
        let size = handle.size as usize;
        let data = &raw[..size];
        let comp_byte = raw[size];
        let expected_crc = u32::from_le_bytes(raw[size + 1..size + BLOCK_TRAILER_SIZE].try_into().unwrap());

        let actual_crc = mask_crc(crc32c_extend(crc32c_extend(0, data), &[comp_byte]));
        if actual_crc != expected_crc {
            return Err(LevelDbError::Corruption(format!(
                "SSTable block CRC mismatch at offset {}",
                handle.offset
            )));
        }

        let comp = CompressionType::from_u8(comp_byte)?;
        decompress_block(comp, data)
    }

    /// Looks up the newest version of `user_key` within this SSTable using pread + BlockCache.
    pub fn get(
        &self,
        user_key: &[u8],
        cache: &TableReadCache,
    ) -> Result<Option<(u64, ValueType, Vec<u8>)>> {
        if self.index.is_empty() {
            return Ok(None);
        }

        let lookup_ikey = build_internal_key(user_key, MAX_SEQUENCE_NUMBER, ValueType::Value);
        let idx = self.index.partition_point(|(sep_key, _)| {
            compare_internal_keys(sep_key, &lookup_ikey) == Ordering::Less
        });

        if idx >= self.index.len() {
            return Ok(None);
        }

        for block_i in idx..=(idx + 1).min(self.index.len() - 1) {
            let block_data = self.read_block_cached(cache, self.index[block_i].1)?;
            let mut found = None;
            let mut passed = false;

            for_each_block_entry(&block_data, |ikey, val| {
                let parsed = parse_internal_key(ikey)?;
                match parsed.user_key.cmp(user_key) {
                    Ordering::Less => Ok(true),
                    Ordering::Equal => {
                        found = Some((parsed.sequence, parsed.value_type, val.to_vec()));
                        Ok(false)
                    }
                    Ordering::Greater => {
                        passed = true;
                        Ok(false)
                    }
                }
            })?;

            if found.is_some() {
                return Ok(found);
            }
            if passed {
                break;
            }
        }

        Ok(None)
    }

    /// Streams all internal entries in this SSTable matching `prefix`.
    pub fn scan_prefix<F>(&self, prefix: &[u8], cache: &TableReadCache, mut callback: F) -> Result<()>
    where
        F: FnMut(&[u8], u64, ValueType, &[u8]) -> Result<()>,
    {
        if self.index.is_empty() {
            return Ok(());
        }

        let start_block = if prefix.is_empty() {
            0
        } else {
            let lookup_ikey = build_internal_key(prefix, MAX_SEQUENCE_NUMBER, ValueType::Value);
            self.index.partition_point(|(sep_key, _)| {
                compare_internal_keys(sep_key, &lookup_ikey) == Ordering::Less
            })
        };

        for &(_, handle) in &self.index[start_block..] {
            let block_data = self.read_block_cached(cache, handle)?;
            let mut past_prefix = false;

            for_each_block_entry(&block_data, |ikey, val| {
                let parsed = parse_internal_key(ikey)?;
                if !prefix.is_empty() {
                    if parsed.user_key < prefix {
                        return Ok(true);
                    }
                    if !parsed.user_key.starts_with(prefix) {
                        past_prefix = true;
                        return Ok(false);
                    }
                }
                callback(parsed.user_key, parsed.sequence, parsed.value_type, val)?;
                Ok(true)
            })?;

            if past_prefix {
                break;
            }
        }

        Ok(())
    }
}

struct BlockBuilder {
    buf: Vec<u8>,
    restarts: Vec<u32>,
    counter: usize,
    last_key: Vec<u8>,
    restart_interval: usize,
}

impl BlockBuilder {
    fn new(restart_interval: usize) -> Self {
        Self {
            buf: Vec::new(),
            restarts: vec![0],
            counter: 0,
            last_key: Vec::new(),
            restart_interval: restart_interval.max(1),
        }
    }

    fn is_empty(&self) -> bool {
        self.buf.is_empty()
    }

    fn current_size_estimate(&self) -> usize {
        self.buf.len() + self.restarts.len() * 4 + 4
    }

    fn add(&mut self, key: &[u8], value: &[u8]) {
        let mut shared = 0usize;
        if self.counter < self.restart_interval {
            let min_len = self.last_key.len().min(key.len());
            while shared < min_len && self.last_key[shared] == key[shared] {
                shared += 1;
            }
        } else {
            self.restarts.push(self.buf.len() as u32);
            self.counter = 0;
        }
        let non_shared = key.len() - shared;

        encode_varint32(shared as u32, &mut self.buf);
        encode_varint32(non_shared as u32, &mut self.buf);
        encode_varint32(value.len() as u32, &mut self.buf);
        self.buf.extend_from_slice(&key[shared..]);
        self.buf.extend_from_slice(value);

        self.last_key.clear();
        self.last_key.extend_from_slice(key);
        self.counter += 1;
    }

    fn finish(mut self) -> Vec<u8> {
        for r in &self.restarts {
            self.buf.extend_from_slice(&r.to_le_bytes());
        }
        self.buf
            .extend_from_slice(&(self.restarts.len() as u32).to_le_bytes());
        self.buf
    }
}

/// Builds a Mojang-compatible SSTable (.ldb) from entries pre-sorted by InternalKeyComparator.
pub struct TableBuilder;

impl TableBuilder {
    pub fn write_table(
        path: impl AsRef<Path>,
        sorted_entries: &[(Vec<u8>, Vec<u8>)],
        compression: CompressionType,
    ) -> Result<u64> {
        let mut file = File::create(path)?;
        let mut offset = 0u64;
        let mut data_block = BlockBuilder::new(DATA_RESTART_INTERVAL);
        let mut index_block = BlockBuilder::new(1);
        let mut last_key = Vec::new();

        for (ikey, val) in sorted_entries {
            data_block.add(ikey, val);
            last_key.clear();
            last_key.extend_from_slice(ikey);

            if data_block.current_size_estimate() >= TARGET_BLOCK_SIZE {
                let block_bytes = std::mem::replace(
                    &mut data_block,
                    BlockBuilder::new(DATA_RESTART_INTERVAL),
                )
                .finish();
                let handle = Self::write_block(&mut file, &mut offset, &block_bytes, compression)?;
                let mut enc_handle = Vec::new();
                handle.encode(&mut enc_handle);
                index_block.add(&last_key, &enc_handle);
            }
        }

        if !data_block.is_empty() {
            let block_bytes = data_block.finish();
            let handle = Self::write_block(&mut file, &mut offset, &block_bytes, compression)?;
            let mut enc_handle = Vec::new();
            handle.encode(&mut enc_handle);
            index_block.add(&last_key, &enc_handle);
        }

        // Empty MetaIndex block
        let meta_bytes = BlockBuilder::new(1).finish();
        let meta_handle =
            Self::write_block(&mut file, &mut offset, &meta_bytes, CompressionType::None)?;

        // Index block
        let index_bytes = index_block.finish();
        let index_handle =
            Self::write_block(&mut file, &mut offset, &index_bytes, CompressionType::None)?;

        // 48-byte Footer
        let mut footer = Vec::with_capacity(FOOTER_ENCODED_LENGTH);
        meta_handle.encode(&mut footer);
        index_handle.encode(&mut footer);
        footer.resize(40, 0);
        footer.extend_from_slice(&TABLE_MAGIC_NUMBER.to_le_bytes());

        file.write_all(&footer)?;
        file.sync_all()?;
        offset += footer.len() as u64;
        Ok(offset)
    }

    fn write_block(
        file: &mut File,
        offset: &mut u64,
        raw_block: &[u8],
        preferred_compression: CompressionType,
    ) -> Result<BlockHandle> {
        let (actual_comp, payload) = compress_block(preferred_compression, raw_block)?;
        let handle = BlockHandle {
            offset: *offset,
            size: payload.len() as u64,
        };
        let comp_byte = actual_comp as u8;
        let crc = mask_crc(crc32c_extend(crc32c_extend(0, &payload), &[comp_byte]));

        file.write_all(&payload)?;
        file.write_all(&[comp_byte])?;
        file.write_all(&crc.to_le_bytes())?;
        *offset += payload.len() as u64 + BLOCK_TRAILER_SIZE as u64;
        Ok(handle)
    }
}
