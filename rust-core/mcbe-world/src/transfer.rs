use std::collections::{BTreeMap, HashMap, HashSet};
use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

use flate2::read::ZlibDecoder;
use flate2::write::ZlibEncoder;
use flate2::Compression;
use mcbe_nbt::{
    read_le_root, read_le_root_with_len, read_le_stream, write_le_root, write_le_stream,
    NbtCompound, NbtList, NbtTag,
};
use serde::{Deserialize, Serialize};

use crate::chunk::DecodedSubChunk;
use crate::error::{Result, WorldError};
use crate::keys::{
    actor_key, chunk_key, chunk_tag, digp_key, key_belongs_to_chunk, subchunk_key, Dimension,
};
use crate::session::WorldSession;

const CLIP_MAGIC: &[u8; 8] = b"MCBCLIP1";
const MAX_CLIP_CHUNKS: usize = 256; // up to 16x16 chunks per clip
const BLOCK_STATE_VERSION: i32 = 18_163_713; // Bedrock 1.21+ standard block state version

static UID_COUNTER: AtomicU64 = AtomicU64::new(1);

/// Inclusive local block crop box relative to clip origin `(0..width_blocks, dim_min_y..=dim_max_y, 0..depth_blocks)`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct CropBox {
    pub min_x: i32,
    pub max_x: i32,
    pub min_y: i32,
    pub max_y: i32,
    pub min_z: i32,
    pub max_z: i32,
}

impl CropBox {
    pub fn clamped(self, width_blocks: i32, depth_blocks: i32, dim_min_y: i32, dim_max_y: i32) -> Self {
        let max_bx = (width_blocks - 1).max(0);
        let max_bz = (depth_blocks - 1).max(0);
        let x0 = self.min_x.clamp(0, max_bx);
        let x1 = self.max_x.clamp(x0, max_bx);
        let y0 = self.min_y.clamp(dim_min_y, dim_max_y);
        let y1 = self.max_y.clamp(y0, dim_max_y);
        let z0 = self.min_z.clamp(0, max_bz);
        let z1 = self.max_z.clamp(z0, max_bz);
        Self {
            min_x: x0,
            max_x: x1,
            min_y: y0,
            max_y: y1,
            min_z: z0,
            max_z: z1,
        }
    }

    pub fn contains(&self, x: i32, y: i32, z: i32) -> bool {
        x >= self.min_x
            && x <= self.max_x
            && y >= self.min_y
            && y <= self.max_y
            && z >= self.min_z
            && z <= self.max_z
    }
}

/// JSON metadata summary for a saved `.mcbclip` chunk/building bundle.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ClipMetaDto {
    pub clip_id: String,
    pub name: String,
    pub source_world_name: String,
    pub source_world_dir: String,
    pub source_dim: i32,
    pub origin_cx: i32,
    pub origin_cz: i32,
    pub width_chunks: i32,
    pub depth_chunks: i32,
    pub min_y: i32,
    pub max_y: i32,
    pub dim_min_y: i32,
    pub dim_max_y: i32,
    pub crop: CropBox,
    pub chunk_count: usize,
    pub block_entity_count: usize,
    pub actor_count: usize,
    pub created_at_ms: i64,
    #[serde(default)]
    pub file_path: String,
}

impl ClipMetaDto {
    pub fn width_blocks(&self) -> i32 {
        (self.width_chunks * 16).max(16)
    }

    pub fn depth_blocks(&self) -> i32 {
        (self.depth_chunks * 16).max(16)
    }
}

#[derive(Debug, Clone)]
pub struct CapturedChunk {
    pub dx: i32,
    pub dz: i32,
    pub version: Option<Vec<u8>>,
    pub finalized: Option<Vec<u8>>,
    pub data3d: Option<Vec<u8>>,
    pub data2d: Option<Vec<u8>>,
    pub subchunks: Vec<(i8, Vec<u8>)>,
    pub block_entity_raw: Option<Vec<u8>>,
    pub legacy_entity_raw: Option<Vec<u8>>,
    pub actors: Vec<([u8; 8], Vec<u8>)>,
}

#[derive(Debug, Clone)]
pub struct ChunkClipBundle {
    pub meta: ClipMetaDto,
    pub chunks: Vec<CapturedChunk>,
}

/// Options controlling how a `.mcbclip` bundle is pasted into a target world session.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PasteOptions {
    pub dst_cx: i32,
    pub dst_cz: i32,
    pub dst_dim: i32,
    #[serde(default)]
    pub y_offset: i32,
    #[serde(default)]
    pub block_offset_x: i32,
    #[serde(default)]
    pub block_offset_z: i32,
    #[serde(default)]
    pub crop: Option<CropBox>,
    #[serde(default)]
    pub ignore_air: bool,
    #[serde(default)]
    pub copy_biomes: bool,
    #[serde(default = "default_true")]
    pub include_entities: bool,
    #[serde(default = "default_true")]
    pub include_block_entities: bool,
    #[serde(default)]
    pub cut_source: bool,
}

fn default_true() -> bool {
    true
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PasteReportDto {
    pub mode: String,
    pub chunks_written: usize,
    pub subchunks_written: usize,
    pub block_entities_copied: usize,
    pub actors_copied: usize,
    pub source_chunks_cleared: usize,
}

// ============================================================================
// Lossless Raw SubChunk v9 Decoder / Encoder (preserves full NBT states + Layer 1)
// ============================================================================

#[derive(Debug, Clone)]
pub struct RawBlockLayer {
    pub palette: Vec<NbtCompound>,
    /// 4096 palette indices in Bedrock XZY order: `(x << 8) | (z << 4) | y`.
    pub indices: Vec<u16>,
}

impl RawBlockLayer {
    pub fn empty_air() -> Self {
        Self {
            palette: vec![make_air_compound()],
            indices: vec![0u16; 4096],
        }
    }

    #[inline]
    pub fn get_compound(&self, x: usize, y: usize, z: usize) -> &NbtCompound {
        let idx = (x << 8) | (z << 4) | y;
        let pi = *self.indices.get(idx).unwrap_or(&0) as usize;
        self.palette.get(pi).unwrap_or(&self.palette[0])
    }

    pub fn is_all_air(&self) -> bool {
        self.palette.iter().all(is_air_compound)
    }
}

#[derive(Debug, Clone)]
pub struct RawSubChunk {
    pub subchunk_y: i8,
    pub layers: Vec<RawBlockLayer>,
}

impl RawSubChunk {
    pub fn empty_air(subchunk_y: i8) -> Self {
        Self {
            subchunk_y,
            layers: vec![RawBlockLayer::empty_air()],
        }
    }
}

pub fn make_air_compound() -> NbtCompound {
    let mut c = NbtCompound::new();
    c.insert("name", NbtTag::String("minecraft:air".into()));
    c.insert("states", NbtTag::Compound(NbtCompound::new()));
    c.insert("version", NbtTag::Int(BLOCK_STATE_VERSION));
    c
}

pub fn is_air_compound(comp: &NbtCompound) -> bool {
    let name = comp.get_str("name").unwrap_or("minecraft:air");
    let short = name.strip_prefix("minecraft:").unwrap_or(name);
    matches!(short, "air" | "cave_air" | "void_air" | "structure_void")
}

/// Decodes a Bedrock SubChunk binary blob (v1/v8/v9, plus legacy v0..v7 fallback)
/// while preserving EVERY block's full `NbtCompound` (`name`, `states`, `version`)
/// and waterlogging Layer 1 losslessly.
pub fn decode_raw_subchunk(data: &[u8], key_subchunk_y: i8) -> Result<RawSubChunk> {
    if data.is_empty() {
        return Err(WorldError::ChunkDecode("empty subchunk data".into()));
    }
    let version = data[0];
    match version {
        8 | 9 => {
            if data.len() < 2 {
                return Err(WorldError::ChunkDecode("truncated v8/v9 subchunk header".into()));
            }
            let num_storages = data[1] as usize;
            let (subchunk_y, mut pos) = if version == 9 {
                if data.len() < 3 {
                    return Err(WorldError::ChunkDecode("truncated v9 subchunk y".into()));
                }
                (data[2] as i8, 3usize)
            } else {
                (key_subchunk_y, 2usize)
            };
            let mut layers = Vec::with_capacity(num_storages.min(4));
            for layer_idx in 0..num_storages {
                if pos >= data.len() {
                    break;
                }
                match decode_raw_paletted_storage(&data[pos..]) {
                    Ok((layer, consumed)) => {
                        pos += consumed;
                        layers.push(layer);
                    }
                    Err(e) => {
                        if layer_idx == 0 {
                            return Err(e);
                        }
                        break;
                    }
                }
            }
            if layers.is_empty() {
                layers.push(RawBlockLayer::empty_air());
            }
            Ok(RawSubChunk { subchunk_y, layers })
        }
        1 => {
            let (layer, _) = decode_raw_paletted_storage(&data[1..])?;
            Ok(RawSubChunk {
                subchunk_y: key_subchunk_y,
                layers: vec![layer],
            })
        }
        0 | 2..=7 => {
            // Promote legacy numeric blocks via existing DecodedSubChunk
            let dec = DecodedSubChunk::decode(data, key_subchunk_y)?;
            let layers = dec
                .layers
                .into_iter()
                .map(|l| {
                    let palette = l
                        .palette
                        .into_iter()
                        .map(|bs| {
                            let mut c = NbtCompound::new();
                            c.insert("name", NbtTag::String(bs.name));
                            c.insert("states", NbtTag::Compound(NbtCompound::new()));
                            c.insert("version", NbtTag::Int(BLOCK_STATE_VERSION));
                            c
                        })
                        .collect();
                    RawBlockLayer {
                        palette,
                        indices: l.indices,
                    }
                })
                .collect();
            Ok(RawSubChunk {
                subchunk_y: key_subchunk_y,
                layers,
            })
        }
        other => Err(WorldError::ChunkDecode(format!(
            "unsupported subchunk version {other}"
        ))),
    }
}

fn decode_raw_paletted_storage(data: &[u8]) -> Result<(RawBlockLayer, usize)> {
    if data.is_empty() {
        return Err(WorldError::ChunkDecode("empty paletted storage".into()));
    }
    let header = data[0];
    if header == 0xFF || header == 0xFE {
        return Ok((RawBlockLayer::empty_air(), 1));
    }
    let is_runtime = (header & 1) != 0;
    let bits_per_block = (header >> 1) as usize;
    if is_runtime {
        return Err(WorldError::ChunkDecode(
            "unexpected runtime-encoded subchunk storage on disk".into(),
        ));
    }
    let mut pos = 1usize;

    if bits_per_block == 0 {
        if pos >= data.len() {
            return Ok((RawBlockLayer::empty_air(), pos));
        }
        if data[pos] != 0x0A && pos + 4 <= data.len() {
            let count = i32::from_le_bytes(data[pos..pos + 4].try_into().unwrap());
            pos += 4;
            if count <= 0 {
                return Ok((RawBlockLayer::empty_air(), pos));
            }
        }
        let (_name, comp, consumed) = read_le_root_with_len(&data[pos..])?;
        pos += consumed;
        return Ok((
            RawBlockLayer {
                palette: vec![comp],
                indices: vec![0u16; 4096],
            },
            pos,
        ));
    }

    if bits_per_block > 16 {
        return Err(WorldError::ChunkDecode(format!(
            "invalid bits_per_block={bits_per_block}"
        )));
    }

    let blocks_per_word = 32 / bits_per_block;
    let word_count = (4096 + blocks_per_word - 1) / blocks_per_word;
    let word_bytes = word_count * 4;
    if pos + word_bytes + 4 > data.len() {
        return Err(WorldError::ChunkDecode("truncated raw subchunk words".into()));
    }

    let words_slice = &data[pos..pos + word_bytes];
    pos += word_bytes;

    let palette_len = i32::from_le_bytes(data[pos..pos + 4].try_into().unwrap());
    pos += 4;
    if palette_len == 0 {
        return Ok((RawBlockLayer::empty_air(), pos));
    }
    if palette_len < 0 || palette_len > 65536 {
        return Err(WorldError::ChunkDecode(format!(
            "invalid palette length {palette_len}"
        )));
    }

    let mut palette = Vec::with_capacity(palette_len as usize);
    for _ in 0..palette_len {
        let (_name, comp, consumed) = read_le_root_with_len(&data[pos..])?;
        pos += consumed;
        palette.push(comp);
    }

    let mask = (1u32 << bits_per_block) - 1;
    let mut indices = vec![0u16; 4096];
    let mut block_i = 0usize;
    for w in 0..word_count {
        let word = u32::from_le_bytes(words_slice[w * 4..w * 4 + 4].try_into().unwrap());
        for b in 0..blocks_per_word {
            if block_i >= 4096 {
                break;
            }
            let p_idx = ((word >> (b * bits_per_block)) & mask) as u16;
            indices[block_i] = p_idx.min((palette.len().saturating_sub(1)) as u16);
            block_i += 1;
        }
    }

    Ok((RawBlockLayer { palette, indices }, pos))
}

/// Encodes a `RawSubChunk` into canonical Bedrock SubChunk v9 binary format,
/// compacting & deduplicating each storage layer's palette losslessly.
pub fn encode_raw_subchunk_v9(sc: &RawSubChunk) -> Vec<u8> {
    // Drop trailing all-air secondary layers (keep at least layer 0)
    let mut active_layers = sc.layers.len().max(1);
    while active_layers > 1 && sc.layers[active_layers - 1].is_all_air() {
        active_layers -= 1;
    }

    let mut out = Vec::with_capacity(2048);
    out.push(9u8); // SubChunk format v9
    out.push(active_layers as u8);
    out.push(sc.subchunk_y as u8);

    for layer in &sc.layers[..active_layers] {
        encode_paletted_storage(&mut out, layer);
    }
    out
}

fn encode_paletted_storage(out: &mut Vec<u8>, layer: &RawBlockLayer) {
    // Compact & deduplicate palette entries using exact serialized NBT bytes as key
    let mut unique_bytes: Vec<Vec<u8>> = Vec::new();
    let mut byte_to_new: HashMap<Vec<u8>, u16> = HashMap::new();
    let mut old_to_new: Vec<Option<u16>> = vec![None; layer.palette.len()];
    let mut remapped = vec![0u16; 4096];

    for (i, &old_idx) in layer.indices.iter().take(4096).enumerate() {
        let oi = (old_idx as usize).min(layer.palette.len().saturating_sub(1));
        let new_idx = if let Some(cached) = old_to_new[oi] {
            cached
        } else {
            let encoded = write_le_root("", &layer.palette[oi]);
            let ni = if let Some(&existing) = byte_to_new.get(&encoded) {
                existing
            } else {
                let next = unique_bytes.len() as u16;
                byte_to_new.insert(encoded.clone(), next);
                unique_bytes.push(encoded);
                next
            };
            old_to_new[oi] = Some(ni);
            ni
        };
        remapped[i] = new_idx;
    }

    if unique_bytes.is_empty() {
        unique_bytes.push(write_le_root("", &make_air_compound()));
    }

    if unique_bytes.len() == 1 {
        // Uniform 0-bit paletted storage (matches Mojang Bedrock v9 format)
        out.push(0x00);
        out.extend_from_slice(&unique_bytes[0]);
        return;
    }

    let bpb: usize = [1usize, 2, 3, 4, 5, 6, 8, 16]
        .into_iter()
        .find(|&b| (1usize << b) >= unique_bytes.len())
        .unwrap_or(16);

    out.push((bpb << 1) as u8);

    let blocks_per_word = 32 / bpb;
    let word_count = (4096 + blocks_per_word - 1) / blocks_per_word;
    let mut block_i = 0usize;
    for _ in 0..word_count {
        let mut word = 0u32;
        for b in 0..blocks_per_word {
            if block_i >= 4096 {
                break;
            }
            word |= (remapped[block_i] as u32) << (b * bpb);
            block_i += 1;
        }
        out.extend_from_slice(&word.to_le_bytes());
    }

    out.extend_from_slice(&(unique_bytes.len() as i32).to_le_bytes());
    for entry_bytes in &unique_bytes {
        out.extend_from_slice(entry_bytes);
    }
}

/// Shifts a raw SubChunk blob's `subchunk_y` header (v9 byte 2) without re-encoding blocks.
fn shift_raw_subchunk_y_header(raw: &[u8], new_sy: i8) -> Vec<u8> {
    let mut out = raw.to_vec();
    if out.len() >= 3 && out[0] == 9 {
        out[2] = new_sy as u8;
    }
    out
}

// ============================================================================
// Portable `.mcbclip` Bundle Serialization (zlib-compressed binary)
// ============================================================================

fn write_opt_bytes(w: &mut impl Write, opt: &Option<Vec<u8>>) -> std::io::Result<()> {
    match opt {
        None => w.write_all(&u32::MAX.to_le_bytes()),
        Some(b) => {
            w.write_all(&(b.len() as u32).to_le_bytes())?;
            w.write_all(b)
        }
    }
}

fn read_u32_le(r: &mut impl Read) -> std::io::Result<u32> {
    let mut buf = [0u8; 4];
    r.read_exact(&mut buf)?;
    Ok(u32::from_le_bytes(buf))
}

fn read_i32_le(r: &mut impl Read) -> std::io::Result<i32> {
    let mut buf = [0u8; 4];
    r.read_exact(&mut buf)?;
    Ok(i32::from_le_bytes(buf))
}

fn read_opt_bytes(r: &mut impl Read) -> std::io::Result<Option<Vec<u8>>> {
    let len = read_u32_le(r)?;
    if len == u32::MAX {
        return Ok(None);
    }
    let mut buf = vec![0u8; len as usize];
    r.read_exact(&mut buf)?;
    Ok(Some(buf))
}

pub fn save_clip_bundle(bundle: &ChunkClipBundle, path: impl AsRef<Path>) -> Result<()> {
    let path = path.as_ref();
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent)?;
    }
    let tmp_path = path.with_extension("mcbclip.tmp");
    {
        let mut f = File::create(&tmp_path)?;
        f.write_all(CLIP_MAGIC)?;
        let mut enc = ZlibEncoder::new(f, Compression::fast());

        let meta_json = serde_json::to_vec(&bundle.meta)
            .map_err(|e| WorldError::InvalidOperation(format!("serialize clip meta: {e}")))?;
        enc.write_all(&(meta_json.len() as u32).to_le_bytes())?;
        enc.write_all(&meta_json)?;

        enc.write_all(&(bundle.chunks.len() as u32).to_le_bytes())?;
        for c in &bundle.chunks {
            enc.write_all(&c.dx.to_le_bytes())?;
            enc.write_all(&c.dz.to_le_bytes())?;
            write_opt_bytes(&mut enc, &c.version)?;
            write_opt_bytes(&mut enc, &c.finalized)?;
            write_opt_bytes(&mut enc, &c.data3d)?;
            write_opt_bytes(&mut enc, &c.data2d)?;
            write_opt_bytes(&mut enc, &c.block_entity_raw)?;
            write_opt_bytes(&mut enc, &c.legacy_entity_raw)?;

            enc.write_all(&(c.subchunks.len() as u32).to_le_bytes())?;
            for (sy, bytes) in &c.subchunks {
                enc.write_all(&[*sy as u8])?;
                enc.write_all(&(bytes.len() as u32).to_le_bytes())?;
                enc.write_all(bytes)?;
            }

            enc.write_all(&(c.actors.len() as u32).to_le_bytes())?;
            for (uid, bytes) in &c.actors {
                enc.write_all(uid)?;
                enc.write_all(&(bytes.len() as u32).to_le_bytes())?;
                enc.write_all(bytes)?;
            }
        }
        let inner = enc.finish()?;
        inner.sync_all()?;
    }
    fs::rename(&tmp_path, path)?;
    Ok(())
}

/// Fast header-only read of a `.mcbclip` file's metadata without decompressing chunk payloads.
pub fn read_clip_meta(path: impl AsRef<Path>) -> Result<ClipMetaDto> {
    let path = path.as_ref();
    let mut f = File::open(path)?;
    let mut magic = [0u8; 8];
    f.read_exact(&mut magic)?;
    if &magic != CLIP_MAGIC {
        return Err(WorldError::InvalidOperation("invalid .mcbclip magic header".into()));
    }
    let mut dec = ZlibDecoder::new(f);
    let meta_len = read_u32_le(&mut dec)? as usize;
    if meta_len > 4 * 1024 * 1024 {
        return Err(WorldError::InvalidOperation("clip metadata exceeds 4MB limit".into()));
    }
    let mut meta_bytes = vec![0u8; meta_len];
    dec.read_exact(&mut meta_bytes)?;
    let mut meta: ClipMetaDto = serde_json::from_slice(&meta_bytes)
        .map_err(|e| WorldError::InvalidOperation(format!("corrupt clip meta: {e}")))?;
    meta.file_path = path.to_string_lossy().into_owned();
    Ok(meta)
}

pub fn load_clip_bundle(path: impl AsRef<Path>) -> Result<ChunkClipBundle> {
    let path = path.as_ref();
    let mut f = File::open(path)?;
    let mut magic = [0u8; 8];
    f.read_exact(&mut magic)?;
    if &magic != CLIP_MAGIC {
        return Err(WorldError::InvalidOperation("invalid .mcbclip magic header".into()));
    }
    let mut dec = ZlibDecoder::new(f);
    let meta_len = read_u32_le(&mut dec)? as usize;
    let mut meta_bytes = vec![0u8; meta_len];
    dec.read_exact(&mut meta_bytes)?;
    let mut meta: ClipMetaDto = serde_json::from_slice(&meta_bytes)
        .map_err(|e| WorldError::InvalidOperation(format!("corrupt clip meta: {e}")))?;
    meta.file_path = path.to_string_lossy().into_owned();

    let chunk_count = read_u32_le(&mut dec)? as usize;
    if chunk_count > MAX_CLIP_CHUNKS * 4 {
        return Err(WorldError::InvalidOperation("too many chunks in clip".into()));
    }
    let mut chunks = Vec::with_capacity(chunk_count);
    for _ in 0..chunk_count {
        let dx = read_i32_le(&mut dec)?;
        let dz = read_i32_le(&mut dec)?;
        let version = read_opt_bytes(&mut dec)?;
        let finalized = read_opt_bytes(&mut dec)?;
        let data3d = read_opt_bytes(&mut dec)?;
        let data2d = read_opt_bytes(&mut dec)?;
        let block_entity_raw = read_opt_bytes(&mut dec)?;
        let legacy_entity_raw = read_opt_bytes(&mut dec)?;

        let sc_count = read_u32_le(&mut dec)? as usize;
        let mut subchunks = Vec::with_capacity(sc_count);
        for _ in 0..sc_count {
            let mut sy_b = [0u8; 1];
            dec.read_exact(&mut sy_b)?;
            let sy = sy_b[0] as i8;
            let len = read_u32_le(&mut dec)? as usize;
            let mut bytes = vec![0u8; len];
            dec.read_exact(&mut bytes)?;
            subchunks.push((sy, bytes));
        }

        let act_count = read_u32_le(&mut dec)? as usize;
        let mut actors = Vec::with_capacity(act_count);
        for _ in 0..act_count {
            let mut uid = [0u8; 8];
            dec.read_exact(&mut uid)?;
            let len = read_u32_le(&mut dec)? as usize;
            let mut bytes = vec![0u8; len];
            dec.read_exact(&mut bytes)?;
            actors.push((uid, bytes));
        }

        chunks.push(CapturedChunk {
            dx,
            dz,
            version,
            finalized,
            data3d,
            data2d,
            subchunks,
            block_entity_raw,
            legacy_entity_raw,
            actors,
        });
    }

    Ok(ChunkClipBundle { meta, chunks })
}

/// Updates only the saved default `CropBox` and/or name inside an existing `.mcbclip` file.
pub fn update_clip_crop(
    path: impl AsRef<Path>,
    crop: CropBox,
    new_name: Option<String>,
) -> Result<ClipMetaDto> {
    let mut bundle = load_clip_bundle(&path)?;
    bundle.meta.crop = crop.clamped(
        bundle.meta.width_blocks(),
        bundle.meta.depth_blocks(),
        bundle.meta.dim_min_y,
        bundle.meta.dim_max_y,
    );
    if let Some(n) = new_name {
        if !n.trim().is_empty() {
            bundle.meta.name = n.trim().to_string();
        }
    }
    save_clip_bundle(&bundle, &path)?;
    Ok(bundle.meta)
}

// ============================================================================
// Capture Chunks from Live WorldSession -> `.mcbclip`
// ============================================================================

#[allow(clippy::too_many_arguments)]
pub fn capture_chunks_to_clip(
    session: &WorldSession,
    min_cx: i32,
    max_cx: i32,
    min_cz: i32,
    max_cz: i32,
    dim: Dimension,
    clip_id: String,
    name: String,
    out_path: impl AsRef<Path>,
    crop_override: Option<CropBox>,
) -> Result<ClipMetaDto> {
    let x0 = min_cx.min(max_cx);
    let x1 = min_cx.max(max_cx);
    let z0 = min_cz.min(max_cz);
    let z1 = min_cz.max(max_cz);
    let width_chunks = x1 - x0 + 1;
    let depth_chunks = z1 - z0 + 1;
    let total_chunks = (width_chunks as usize) * (depth_chunks as usize);
    if total_chunks == 0 || total_chunks > MAX_CLIP_CHUNKS {
        return Err(WorldError::InvalidOperation(format!(
            "单次框选区块数需在 1..={MAX_CLIP_CHUNKS} 之间（当前 {width_chunks}×{depth_chunks} = {total_chunks}）"
        )));
    }

    let min_sc = dim.min_subchunk_y();
    let max_sc = dim.max_subchunk_y().saturating_add(1);
    let dim_min_y = dim.min_y();
    let dim_max_y = dim.max_y();

    let mut chunks = Vec::with_capacity(total_chunks);
    let mut total_be = 0usize;
    let mut total_actors = 0usize;
    let mut occupied_min_y = i32::MAX;
    let mut occupied_max_y = i32::MIN;

    for cz in z0..=z1 {
        for cx in x0..=x1 {
            let version = session.get_effective(&chunk_key(cx, cz, dim, chunk_tag::VERSION))?;
            let finalized = session.get_effective(&chunk_key(cx, cz, dim, chunk_tag::FINALIZED_STATE))?;
            let data3d = session.get_effective(&chunk_key(cx, cz, dim, chunk_tag::DATA_3D))?;
            let data2d = session.get_effective(&chunk_key(cx, cz, dim, chunk_tag::DATA_2D))?;
            let block_entity_raw =
                session.get_effective(&chunk_key(cx, cz, dim, chunk_tag::BLOCK_ENTITY))?;
            let legacy_entity_raw =
                session.get_effective(&chunk_key(cx, cz, dim, chunk_tag::ENTITY_LEGACY))?;

            if let Some(ref raw_be) = block_entity_raw {
                if let Ok(list) = read_le_stream(raw_be) {
                    total_be += list.len();
                }
            }

            let mut subchunks = Vec::new();
            for sy in min_sc..=max_sc {
                if let Some(raw) = session.get_effective(&subchunk_key(cx, cz, dim, sy))? {
                    // Tight non-air Y bounds detection for smart default 3D crop framing
                    if let Ok(dec) = DecodedSubChunk::decode(&raw, sy) {
                        if let Some(l0) = dec.layers.first() {
                            if !l0.is_all_air() {
                                let base_y = (sy as i32) * 16;
                                for ly in 0..16usize {
                                    let mut has_solid = false;
                                    'scan: for lx in 0..16usize {
                                        for lz in 0..16usize {
                                            if let Some(b) = l0.block_at(lx, ly, lz) {
                                                if !b.is_air {
                                                    has_solid = true;
                                                    break 'scan;
                                                }
                                            }
                                        }
                                    }
                                    if has_solid {
                                        let wy = base_y + ly as i32;
                                        occupied_min_y = occupied_min_y.min(wy);
                                        occupied_max_y = occupied_max_y.max(wy);
                                    }
                                }
                            }
                        }
                    }
                    subchunks.push((sy, raw));
                }
            }

            let mut actors = Vec::new();
            if let Some(digest) = session.get_effective(&digp_key(cx, cz, dim))? {
                for id_slice in digest.chunks_exact(8) {
                    let uid: [u8; 8] = id_slice.try_into().unwrap();
                    if let Some(raw_actor) = session.get_effective(&actor_key(&uid))? {
                        actors.push((uid, raw_actor));
                        total_actors += 1;
                    }
                }
            }

            if version.is_some() || !subchunks.is_empty() || data3d.is_some() || data2d.is_some() {
                chunks.push(CapturedChunk {
                    dx: cx - x0,
                    dz: cz - z0,
                    version,
                    finalized,
                    data3d,
                    data2d,
                    subchunks,
                    block_entity_raw,
                    legacy_entity_raw,
                    actors,
                });
            }
        }
    }

    if chunks.is_empty() {
        return Err(WorldError::InvalidOperation(
            "所选区域内没有已生成的区块数据，请框选包含地形或建筑的已探索区块。".into(),
        ));
    }

    if occupied_min_y > occupied_max_y {
        occupied_min_y = dim_min_y;
        occupied_max_y = (dim_min_y + 64).min(dim_max_y);
    }

    let width_blocks = width_chunks * 16;
    let depth_blocks = depth_chunks * 16;
    let default_crop = crop_override
        .unwrap_or(CropBox {
            min_x: 0,
            max_x: width_blocks - 1,
            min_y: occupied_min_y.clamp(dim_min_y, dim_max_y),
            max_y: occupied_max_y.clamp(dim_min_y, dim_max_y),
            min_z: 0,
            max_z: depth_blocks - 1,
        })
        .clamped(width_blocks, depth_blocks, dim_min_y, dim_max_y);

    let now_ms = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0);
    let summary = session.summary()?;
    let out_path_ref = out_path.as_ref();

    let meta = ClipMetaDto {
        clip_id,
        name: name.trim().to_string(),
        source_world_name: summary.level_name,
        source_world_dir: summary.world_dir,
        source_dim: dim as i32,
        origin_cx: x0,
        origin_cz: z0,
        width_chunks,
        depth_chunks,
        min_y: occupied_min_y.clamp(dim_min_y, dim_max_y),
        max_y: occupied_max_y.clamp(dim_min_y, dim_max_y),
        dim_min_y,
        dim_max_y,
        crop: default_crop,
        chunk_count: chunks.len(),
        block_entity_count: total_be,
        actor_count: total_actors,
        created_at_ms: now_ms,
        file_path: out_path_ref.to_string_lossy().into_owned(),
    };

    let bundle = ChunkClipBundle {
        meta: meta.clone(),
        chunks,
    };
    save_clip_bundle(&bundle, out_path_ref)?;
    Ok(meta)
}

// ============================================================================
// Dual-Path Paste Engine (Fast Scheme A Raw-Byte + Freely-Cropped Lossless Block)
// ============================================================================

pub fn paste_clip_into_session(
    session: &mut WorldSession,
    clip: &ChunkClipBundle,
    opts: &PasteOptions,
) -> Result<PasteReportDto> {
    let dst_dim = Dimension::from_i32(opts.dst_dim).unwrap_or(Dimension::Overworld);
    let width_blocks = clip.meta.width_blocks();
    let depth_blocks = clip.meta.depth_blocks();
    let crop = opts
        .crop
        .unwrap_or(clip.meta.crop)
        .clamped(width_blocks, depth_blocks, clip.meta.dim_min_y, clip.meta.dim_max_y);

    // Check if the fast zero-reencode Scheme A raw-byte path qualifies:
    // Full X/Z chunk bounds, chunk-aligned block offset, subchunk-aligned Y bounds & Y offset, and overwrite-air mode.
    let is_full_xz = crop.min_x == 0
        && crop.max_x == width_blocks - 1
        && crop.min_z == 0
        && crop.max_z == depth_blocks - 1
        && opts.block_offset_x == 0
        && opts.block_offset_z == 0;
    let is_subchunk_aligned_y = opts.y_offset.rem_euclid(16) == 0
        && crop.min_y.rem_euclid(16) == 0
        && (crop.max_y + 1).rem_euclid(16) == 0;
    let use_fast_raw_path = is_full_xz && is_subchunk_aligned_y && !opts.ignore_air;

    // Single atomic undo snapshot for the entire transfer (including optional cut_source!)
    session.push_undo_snapshot();

    // Determine whether we can safely prune source chunks in-place when cut_source is enabled
    let is_same_world = session.world_dir().to_string_lossy() == clip.meta.source_world_dir;
    let src_dim = Dimension::from_i32(clip.meta.source_dim).unwrap_or(Dimension::Overworld);

    let mut report = if use_fast_raw_path {
        paste_fast_raw_chunks(session, clip, dst_dim, crop, opts)?
    } else {
        paste_cropped_blocks_lossless(session, clip, dst_dim, crop, opts)?
    };

    if opts.cut_source && is_same_world {
        report.source_chunks_cleared = clear_source_after_cut(
            session,
            clip,
            src_dim,
            dst_dim,
            crop,
            opts,
            use_fast_raw_path,
        )?;
    }

    Ok(report)
}

/// Fast Scheme A path: copies raw SubChunk binary payloads with zero palette re-encoding,
/// while fixing all 5 Bedrock invariants (BlockEntities + double-chest pairing, fresh Actor UIDs
/// + coordinates, Data3D biome strategy, FinalizedState=2, and PendingTicks cleanup).
fn paste_fast_raw_chunks(
    session: &mut WorldSession,
    clip: &ChunkClipBundle,
    dst_dim: Dimension,
    crop: CropBox,
    opts: &PasteOptions,
) -> Result<PasteReportDto> {
    let min_src_sy = (crop.min_y >> 4) as i8;
    let max_src_sy = (crop.max_y >> 4) as i8;
    let full_height_overwrite =
        crop.min_y <= clip.meta.dim_min_y && crop.max_y >= clip.meta.dim_max_y && opts.y_offset == 0;
    let sy_shift = (opts.y_offset >> 4) as i8;
    let dst_min_sy = dst_dim.min_subchunk_y();
    let dst_max_sy = dst_dim.max_subchunk_y().saturating_add(1);

    let src_origin_bx = clip.meta.origin_cx * 16;
    let src_origin_bz = clip.meta.origin_cz * 16;
    let dst_origin_bx = opts.dst_cx * 16;
    let dst_origin_bz = opts.dst_cz * 16;
    let delta_bx = dst_origin_bx - src_origin_bx;
    let delta_by = opts.y_offset;
    let delta_bz = dst_origin_bz - src_origin_bz;

    let src_world_min_x = src_origin_bx + crop.min_x;
    let src_world_max_x = src_origin_bx + crop.max_x;
    let src_world_min_z = src_origin_bz + crop.min_z;
    let src_world_max_z = src_origin_bz + crop.max_z;
    let src_world_min_y = crop.min_y;
    let src_world_max_y = crop.max_y;

    // Pre-build globally unique ID remap table for all copied actors across the entire batch
    let uid_remap = build_batch_actor_uid_remap(session, clip, opts.include_entities);

    let mut chunks_written = 0usize;
    let mut subchunks_written = 0usize;
    let mut block_entities_copied = 0usize;
    let mut actors_copied = 0usize;

    for c in &clip.chunks {
        let dcx = opts.dst_cx + c.dx;
        let dcz = opts.dst_cz + c.dz;

        // 1. Clean destination chunk keys appropriately before writing
        if full_height_overwrite {
            purge_destination_chunk_keys(session, dcx, dcz, dst_dim, !opts.copy_biomes)?;
        } else {
            // Partial Y-slice replacement: clear PendingTicks/RandomTicks & only subchunks inside target Y band
            session.set_pending_kv(chunk_key(dcx, dcz, dst_dim, chunk_tag::PENDING_TICKS), None);
            session.set_pending_kv(chunk_key(dcx, dcz, dst_dim, chunk_tag::RANDOM_TICKS), None);
            for src_sy in min_src_sy..=max_src_sy {
                let dst_sy = src_sy.saturating_add(sy_shift);
                if dst_sy >= dst_min_sy && dst_sy <= dst_max_sy {
                    session.set_pending_kv(subchunk_key(dcx, dcz, dst_dim, dst_sy), None);
                }
            }
        }

        // 2. Write Version (0x2C) & FinalizedState (0x36 = 2) so MC never overwrites pasted chunks
        let ver_bytes = c.version.clone().unwrap_or_else(|| vec![41u8]);
        session.set_pending_kv(chunk_key(dcx, dcz, dst_dim, chunk_tag::VERSION), Some(ver_bytes));
        let fin_bytes = c
            .finalized
            .clone()
            .unwrap_or_else(|| 2i32.to_le_bytes().to_vec());
        session.set_pending_kv(
            chunk_key(dcx, dcz, dst_dim, chunk_tag::FINALIZED_STATE),
            Some(fin_bytes),
        );

        // 3. Copy raw SubChunk payloads in selected Y range (zero palette re-encoding!)
        for (src_sy, raw_bytes) in &c.subchunks {
            if *src_sy < min_src_sy || *src_sy > max_src_sy {
                continue;
            }
            let dst_sy = src_sy.saturating_add(sy_shift);
            if dst_sy < dst_min_sy || dst_sy > dst_max_sy {
                continue;
            }
            let payload = if dst_sy == *src_sy {
                raw_bytes.clone()
            } else {
                shift_raw_subchunk_y_header(raw_bytes, dst_sy)
            };
            session.set_pending_kv(subchunk_key(dcx, dcz, dst_dim, dst_sy), Some(payload));
            subchunks_written += 1;
        }

        // 4. Data3D biome & heightmap handling
        apply_chunk_data3d(
            session,
            dcx,
            dcz,
            dst_dim,
            c.data3d.as_deref(),
            opts.copy_biomes,
            delta_by,
        )?;

        // 5. BlockEntities (0x31): remap x/y/z & large-chest pairx/pairz
        if opts.include_block_entities {
            let mut merged_be: Vec<(String, NbtCompound)> = if full_height_overwrite {
                Vec::new()
            } else {
                load_existing_block_entities_outside_y(
                    session,
                    dcx,
                    dcz,
                    dst_dim,
                    src_world_min_y + delta_by,
                    src_world_max_y + delta_by,
                )?
            };
            if let Some(ref raw_be) = c.block_entity_raw {
                if let Ok(list) = read_le_stream(raw_be) {
                    for (rname, mut comp) in list {
                        let by = comp.get_int("y").unwrap_or(0);
                        if by < src_world_min_y || by > src_world_max_y {
                            continue;
                        }
                        remap_block_entity_compound(
                            &mut comp,
                            delta_bx,
                            delta_by,
                            delta_bz,
                            (src_world_min_x, src_world_max_x),
                            (src_world_min_z, src_world_max_z),
                        );
                        merged_be.push((rname, comp));
                        block_entities_copied += 1;
                    }
                }
            }
            let be_key = chunk_key(dcx, dcz, dst_dim, chunk_tag::BLOCK_ENTITY);
            if merged_be.is_empty() {
                session.set_pending_kv(be_key, None);
            } else {
                session.set_pending_kv(be_key, Some(write_le_stream(&merged_be)));
            }
        } else if full_height_overwrite {
            session.set_pending_kv(chunk_key(dcx, dcz, dst_dim, chunk_tag::BLOCK_ENTITY), None);
        }

        // 6. Modern Actors (digp + actorprefix) with fresh UniqueIDs & remapped Pos/refs
        if opts.include_entities && !c.actors.is_empty() {
            let dk = digp_key(dcx, dcz, dst_dim);
            let mut digest: Vec<u8> = if full_height_overwrite {
                Vec::new()
            } else {
                session.get_effective(&dk)?.unwrap_or_default()
            };
            for (old_uid, raw_actor) in &c.actors {
                let Ok((rname, mut comp)) = read_le_root(raw_actor) else {
                    continue;
                };
                if let Some((_, ay, _)) = read_actor_pos(&comp) {
                    let iyi = ay.floor() as i32;
                    if iyi < src_world_min_y || iyi > src_world_max_y {
                        continue;
                    }
                }
                let Some(&new_uid) = uid_remap.get(old_uid) else {
                    continue;
                };
                remap_actor_compound(
                    &mut comp,
                    new_uid,
                    delta_bx,
                    delta_by,
                    delta_bz,
                    dst_dim,
                    &uid_remap,
                );
                session.set_pending_kv(actor_key(&new_uid), Some(write_le_root(&rname, &comp)));
                digest.extend_from_slice(&new_uid);
                actors_copied += 1;
            }
            if !digest.is_empty() {
                session.set_pending_kv(dk, Some(digest));
            }
        }

        session.mark_chunk_indexed(dst_dim, dcx, dcz);
        chunks_written += 1;
    }

    Ok(PasteReportDto {
        mode: if full_height_overwrite {
            "整区块原字节极速替换 (Scheme A)".into()
        } else {
            "子区块层原字节无损迁移 (Scheme A)".into()
        },
        chunks_written,
        subchunks_written,
        block_entities_copied,
        actors_copied,
        source_chunks_cleared: 0,
    })
}

/// Lossless freely-cropped block-level transfer path:
/// Supports arbitrary X/Y/Z crop bounds, fine X/Z block offsets, arbitrary Y shift,
/// and `ignore_air` (so buildings blend seamlessly into destination terrain without cliffs!).
fn paste_cropped_blocks_lossless(
    session: &mut WorldSession,
    clip: &ChunkClipBundle,
    dst_dim: Dimension,
    crop: CropBox,
    opts: &PasteOptions,
) -> Result<PasteReportDto> {
    let dst_min_y = dst_dim.min_y();
    let dst_max_y = dst_dim.max_y();

    // Anchor destination: local (crop.min_x, crop.min_y, crop.min_z) lands at:
    //   dst_bx = dst_cx * 16 + block_offset_x + (lx - crop.min_x)  [or keep relative offset inside clip]
    // Keep relative position intuitive: clip local (crop.min_x, crop.min_z) aligns to (dst_cx*16 + block_offset_x, dst_cz*16 + block_offset_z)
    let dst_anchor_bx = opts.dst_cx * 16 + opts.block_offset_x;
    let dst_anchor_bz = opts.dst_cz * 16 + opts.block_offset_z;

    let src_origin_bx = clip.meta.origin_cx * 16;
    let src_origin_bz = clip.meta.origin_cz * 16;
    let delta_bx = dst_anchor_bx - (src_origin_bx + crop.min_x);
    let delta_by = opts.y_offset;
    let delta_bz = dst_anchor_bz - (src_origin_bz + crop.min_z);

    // Cache decoded destination RawSubChunks keyed by (dst_cx, dst_cz, dst_sy)
    let mut dst_subchunks: BTreeMap<(i32, i32, i8), RawSubChunk> = BTreeMap::new();
    let mut touched_chunks: HashSet<(i32, i32)> = HashSet::new();
    let mut overwritten_blocks: HashSet<(i32, i32, i32)> = HashSet::new();

    for c in &clip.chunks {
        let chunk_lx0 = c.dx * 16;
        let chunk_lz0 = c.dz * 16;
        // Skip chunks completely outside X/Z crop bounds
        if chunk_lx0 + 15 < crop.min_x
            || chunk_lx0 > crop.max_x
            || chunk_lz0 + 15 < crop.min_z
            || chunk_lz0 > crop.max_z
        {
            continue;
        }

        let lx_start = (crop.min_x - chunk_lx0).max(0) as usize;
        let lx_end = (crop.max_x - chunk_lx0).min(15) as usize;
        let lz_start = (crop.min_z - chunk_lz0).max(0) as usize;
        let lz_end = (crop.max_z - chunk_lz0).min(15) as usize;

        for (src_sy, raw_bytes) in &c.subchunks {
            let sc_y0 = (*src_sy as i32) * 16;
            if sc_y0 + 15 < crop.min_y || sc_y0 > crop.max_y {
                continue;
            }
            let Ok(src_sc) = decode_raw_subchunk(raw_bytes, *src_sy) else {
                continue;
            };
            let ly_start = (crop.min_y - sc_y0).max(0) as usize;
            let ly_end = (crop.max_y - sc_y0).min(15) as usize;

            let src_l0 = &src_sc.layers[0];
            let src_l1 = src_sc.layers.get(1);

            // Fast-skip all-air subchunks when ignore_air is enabled
            if opts.ignore_air && src_l0.is_all_air() && src_l1.map(|l| l.is_all_air()).unwrap_or(true) {
                continue;
            }

            for lx in lx_start..=lx_end {
                let clip_x = chunk_lx0 + lx as i32;
                let dst_bx = dst_anchor_bx + (clip_x - crop.min_x);
                let dcx = dst_bx.div_euclid(16);
                let dlx = dst_bx.rem_euclid(16) as usize;

                for lz in lz_start..=lz_end {
                    let clip_z = chunk_lz0 + lz as i32;
                    let dst_bz = dst_anchor_bz + (clip_z - crop.min_z);
                    let dcz = dst_bz.div_euclid(16);
                    let dlz = dst_bz.rem_euclid(16) as usize;

                    for ly in ly_start..=ly_end {
                        let src_by = sc_y0 + ly as i32;
                        let dst_by = src_by + delta_by;
                        if dst_by < dst_min_y || dst_by > dst_max_y {
                            continue;
                        }
                        let src_comp = src_l0.get_compound(lx, ly, lz);
                        if opts.ignore_air && is_air_compound(src_comp) {
                            continue;
                        }

                        let dst_sy = dst_by.div_euclid(16) as i8;
                        let dly = dst_by.rem_euclid(16) as usize;
                        touched_chunks.insert((dcx, dcz));
                        overwritten_blocks.insert((dst_bx, dst_by, dst_bz));

                        let dst_sc = dst_subchunks
                            .entry((dcx, dcz, dst_sy))
                            .or_insert_with(|| {
                                session
                                    .get_effective(&subchunk_key(dcx, dcz, dst_dim, dst_sy))
                                    .ok()
                                    .flatten()
                                    .and_then(|b| decode_raw_subchunk(&b, dst_sy).ok())
                                    .unwrap_or_else(|| RawSubChunk::empty_air(dst_sy))
                            });

                        set_block_in_layer(&mut dst_sc.layers[0], dlx, dly, dlz, src_comp.clone());

                        // Preserve Layer 1 waterlogging if present in source or clear stale waterlog in dest
                        if let Some(sl1) = src_l1 {
                            let wl = sl1.get_compound(lx, ly, lz);
                            if !is_air_compound(wl) {
                                if dst_sc.layers.len() < 2 {
                                    dst_sc.layers.push(RawBlockLayer::empty_air());
                                }
                                set_block_in_layer(&mut dst_sc.layers[1], dlx, dly, dlz, wl.clone());
                            } else if dst_sc.layers.len() >= 2 {
                                set_block_in_layer(
                                    &mut dst_sc.layers[1],
                                    dlx,
                                    dly,
                                    dlz,
                                    make_air_compound(),
                                );
                            }
                        } else if dst_sc.layers.len() >= 2 {
                            set_block_in_layer(
                                &mut dst_sc.layers[1],
                                dlx,
                                dly,
                                dlz,
                                make_air_compound(),
                            );
                        }
                    }
                }
            }
        }
    }

    // Encode and write every modified destination SubChunk v9
    let subchunks_written = dst_subchunks.len();
    for ((dcx, dcz, dsy), sc) in &dst_subchunks {
        let encoded = encode_raw_subchunk_v9(sc);
        session.set_pending_kv(subchunk_key(*dcx, *dcz, dst_dim, *dsy), Some(encoded));
    }

    // Ensure Version, FinalizedState=2, and valid Data3D exist on every touched chunk
    for &(dcx, dcz) in &touched_chunks {
        let ver_k = chunk_key(dcx, dcz, dst_dim, chunk_tag::VERSION);
        if session.get_effective(&ver_k)?.is_none() {
            session.set_pending_kv(ver_k, Some(vec![41u8]));
        }
        session.set_pending_kv(
            chunk_key(dcx, dcz, dst_dim, chunk_tag::FINALIZED_STATE),
            Some(2i32.to_le_bytes().to_vec()),
        );
        // Update Data3D heightmap (and synthesize cubiomes biomes if chunk was unexplored)
        ensure_and_refresh_data3d_heightmap(session, dcx, dcz, dst_dim)?;
        session.mark_chunk_indexed(dst_dim, dcx, dcz);
    }

    // Remap BlockEntities strictly inside the crop box and group by destination chunk
    let src_world_min_x = src_origin_bx + crop.min_x;
    let src_world_max_x = src_origin_bx + crop.max_x;
    let src_world_min_z = src_origin_bz + crop.min_z;
    let src_world_max_z = src_origin_bz + crop.max_z;
    let mut block_entities_copied = 0usize;

    if opts.include_block_entities {
        let mut be_by_dst_chunk: BTreeMap<(i32, i32), Vec<(String, NbtCompound)>> = BTreeMap::new();
        for c in &clip.chunks {
            let Some(ref raw_be) = c.block_entity_raw else {
                continue;
            };
            let Ok(list) = read_le_stream(raw_be) else {
                continue;
            };
            for (rname, mut comp) in list {
                let bx = comp.get_int("x").unwrap_or(0);
                let by = comp.get_int("y").unwrap_or(0);
                let bz = comp.get_int("z").unwrap_or(0);
                let lx = bx - src_origin_bx;
                let lz = bz - src_origin_bz;
                if !crop.contains(lx, by, lz) {
                    continue;
                }
                let nby = by + delta_by;
                if nby < dst_min_y || nby > dst_max_y {
                    continue;
                }
                remap_block_entity_compound(
                    &mut comp,
                    delta_bx,
                    delta_by,
                    delta_bz,
                    (src_world_min_x, src_world_max_x),
                    (src_world_min_z, src_world_max_z),
                );
                let nbx = bx + delta_bx;
                let nbz = bz + delta_bz;
                let dcx = nbx.div_euclid(16);
                let dcz = nbz.div_euclid(16);
                be_by_dst_chunk.entry((dcx, dcz)).or_default().push((rname, comp));
                block_entities_copied += 1;
            }
        }

        // Merge with existing destination block entities not at overwritten block positions
        let mut all_be_chunks = touched_chunks.clone();
        all_be_chunks.extend(be_by_dst_chunk.keys().copied());
        for (dcx, dcz) in all_be_chunks {
            let key = chunk_key(dcx, dcz, dst_dim, chunk_tag::BLOCK_ENTITY);
            let mut merged: Vec<(String, NbtCompound)> = Vec::new();
            if let Some(existing_raw) = session.get_effective(&key)? {
                if let Ok(existing_list) = read_le_stream(&existing_raw) {
                    for (rn, comp) in existing_list {
                        let ex = comp.get_int("x").unwrap_or(0);
                        let ey = comp.get_int("y").unwrap_or(0);
                        let ez = comp.get_int("z").unwrap_or(0);
                        if !overwritten_blocks.contains(&(ex, ey, ez)) {
                            merged.push((rn, comp));
                        }
                    }
                }
            }
            if let Some(added) = be_by_dst_chunk.remove(&(dcx, dcz)) {
                merged.extend(added);
            }
            if merged.is_empty() {
                session.set_pending_kv(key, None);
            } else {
                session.set_pending_kv(key, Some(write_le_stream(&merged)));
            }
        }
    }

    // Remap Actors strictly inside the crop box
    let mut actors_copied = 0usize;
    if opts.include_entities {
        let uid_remap = build_batch_actor_uid_remap(session, clip, true);
        let mut new_digests: BTreeMap<(i32, i32), Vec<[u8; 8]>> = BTreeMap::new();
        for c in &clip.chunks {
            for (old_uid, raw_actor) in &c.actors {
                let Ok((rname, mut comp)) = read_le_root(raw_actor) else {
                    continue;
                };
                let Some((ax, ay, az)) = read_actor_pos(&comp) else {
                    continue;
                };
                let lx = ax.floor() as i32 - src_origin_bx;
                let ly = ay.floor() as i32;
                let lz = az.floor() as i32 - src_origin_bz;
                if !crop.contains(lx, ly, lz) {
                    continue;
                }
                let Some(&new_uid) = uid_remap.get(old_uid) else {
                    continue;
                };
                remap_actor_compound(
                    &mut comp,
                    new_uid,
                    delta_bx,
                    delta_by,
                    delta_bz,
                    dst_dim,
                    &uid_remap,
                );
                let nax = (ax + delta_bx as f32).floor() as i32;
                let naz = (az + delta_bz as f32).floor() as i32;
                let dcx = nax.div_euclid(16);
                let dcz = naz.div_euclid(16);
                session.set_pending_kv(actor_key(&new_uid), Some(write_le_root(&rname, &comp)));
                new_digests.entry((dcx, dcz)).or_default().push(new_uid);
                actors_copied += 1;
            }
        }
        for ((dcx, dcz), uids) in new_digests {
            let dk = digp_key(dcx, dcz, dst_dim);
            let mut digest = session.get_effective(&dk)?.unwrap_or_default();
            for uid in uids {
                digest.extend_from_slice(&uid);
            }
            session.set_pending_kv(dk, Some(digest));
        }
    }

    Ok(PasteReportDto {
        mode: "自由裁剪方块级无损迁移".into(),
        chunks_written: touched_chunks.len(),
        subchunks_written,
        block_entities_copied,
        actors_copied,
        source_chunks_cleared: 0,
    })
}

fn set_block_in_layer(layer: &mut RawBlockLayer, x: usize, y: usize, z: usize, comp: NbtCompound) {
    let idx = (x << 8) | (z << 4) | y;
    let pal_idx = if let Some(pos) = layer.palette.iter().position(|p| p == &comp) {
        pos as u16
    } else {
        let next = layer.palette.len() as u16;
        layer.palette.push(comp);
        next
    };
    layer.indices[idx] = pal_idx;
}

// ============================================================================
// Bedrock Invariant Helpers (BlockEntity pairing, Actor UIDs, Data3D, Cut)
// ============================================================================

fn purge_destination_chunk_keys(
    session: &mut WorldSession,
    cx: i32,
    cz: i32,
    dim: Dimension,
    keep_data3d: bool,
) -> Result<()> {
    let existing_keys = session
        .db()
        .list_keys_matching(|k| key_belongs_to_chunk(k, cx, cz, dim))?;
    let data3d_k = chunk_key(cx, cz, dim, chunk_tag::DATA_3D);
    for k in existing_keys {
        if keep_data3d && k == data3d_k {
            continue;
        }
        session.set_pending_kv(k, None);
    }
    // Also clean old actors referenced by destination chunk's digp
    let dk = digp_key(cx, cz, dim);
    if let Some(old_digest) = session.get_effective(&dk)? {
        for id_slice in old_digest.chunks_exact(8) {
            let uid: [u8; 8] = id_slice.try_into().unwrap();
            session.set_pending_kv(actor_key(&uid), None);
        }
        session.set_pending_kv(dk, None);
    }
    Ok(())
}

fn load_existing_block_entities_outside_y(
    session: &WorldSession,
    cx: i32,
    cz: i32,
    dim: Dimension,
    exclude_min_y: i32,
    exclude_max_y: i32,
) -> Result<Vec<(String, NbtCompound)>> {
    let key = chunk_key(cx, cz, dim, chunk_tag::BLOCK_ENTITY);
    let Some(raw) = session.get_effective(&key)? else {
        return Ok(Vec::new());
    };
    let Ok(list) = read_le_stream(&raw) else {
        return Ok(Vec::new());
    };
    Ok(list
        .into_iter()
        .filter(|(_, c)| {
            let y = c.get_int("y").unwrap_or(0);
            y < exclude_min_y || y > exclude_max_y
        })
        .collect())
}

fn remap_block_entity_compound(
    comp: &mut NbtCompound,
    delta_x: i32,
    delta_y: i32,
    delta_z: i32,
    src_x_bounds: (i32, i32),
    src_z_bounds: (i32, i32),
) {
    if let Some(x) = comp.get_int("x") {
        comp.insert("x", NbtTag::Int(x + delta_x));
    }
    if let Some(y) = comp.get_int("y") {
        comp.insert("y", NbtTag::Int(y + delta_y));
    }
    if let Some(z) = comp.get_int("z") {
        comp.insert("z", NbtTag::Int(z + delta_z));
    }
    // Critical Bedrock pitfall: Double chests store absolute `pairx` & `pairz`!
    // If partner chest is ALSO inside the transferred crop, shift both; otherwise cleanly unpair.
    if let (Some(px), Some(pz)) = (comp.get_int("pairx"), comp.get_int("pairz")) {
        if px >= src_x_bounds.0
            && px <= src_x_bounds.1
            && pz >= src_z_bounds.0
            && pz <= src_z_bounds.1
        {
            comp.insert("pairx", NbtTag::Int(px + delta_x));
            comp.insert("pairz", NbtTag::Int(pz + delta_z));
        } else {
            comp.remove("pairx");
            comp.remove("pairz");
            comp.remove("pairlead");
        }
    }
}

fn generate_fresh_actor_uid(session: &WorldSession, reserved: &HashSet<[u8; 8]>) -> [u8; 8] {
    let base_ns = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos() as u64)
        .unwrap_or(0x5EED_BEEF);
    loop {
        let seq = UID_COUNTER.fetch_add(1, Ordering::Relaxed);
        let mut x = base_ns ^ seq.wrapping_mul(0x9E37_79B9_7F4A_7C15);
        x ^= x >> 30;
        x = x.wrapping_mul(0xBF58_476D_1CE4_E5B9);
        x ^= x >> 27;
        x = x.wrapping_mul(0x94D0_49BB_1331_11EB);
        x ^= x >> 31;
        // Bedrock UniqueID is signed i64 (avoid 0 and -1 sentinels)
        let signed = (x as i64) | 1;
        if signed == 0 || signed == -1 {
            continue;
        }
        let bytes = signed.to_le_bytes();
        if !reserved.contains(&bytes)
            && session
                .get_effective(&actor_key(&bytes))
                .ok()
                .flatten()
                .is_none()
        {
            return bytes;
        }
    }
}

fn build_batch_actor_uid_remap(
    session: &WorldSession,
    clip: &ChunkClipBundle,
    include_entities: bool,
) -> HashMap<[u8; 8], [u8; 8]> {
    let mut map = HashMap::new();
    if !include_entities {
        return map;
    }
    let mut reserved = HashSet::new();
    for c in &clip.chunks {
        for (old_uid, _) in &c.actors {
            let new_uid = generate_fresh_actor_uid(session, &reserved);
            reserved.insert(new_uid);
            map.insert(*old_uid, new_uid);
        }
    }
    map
}

fn read_actor_pos(comp: &NbtCompound) -> Option<(f32, f32, f32)> {
    let list = comp.get_list("Pos")?;
    if list.items.len() < 3 {
        return None;
    }
    let f = |i: usize| match list.items.get(i) {
        Some(NbtTag::Float(v)) => Some(*v),
        Some(NbtTag::Double(v)) => Some(*v as f32),
        _ => None,
    };
    Some((f(0)?, f(1)?, f(2)?))
}

fn remap_actor_compound(
    comp: &mut NbtCompound,
    new_uid: [u8; 8],
    delta_x: i32,
    delta_y: i32,
    delta_z: i32,
    dst_dim: Dimension,
    uid_remap: &HashMap<[u8; 8], [u8; 8]>,
) {
    let new_uid_i64 = i64::from_le_bytes(new_uid);
    comp.insert("UniqueID", NbtTag::Long(new_uid_i64));
    comp.insert("DimensionId", NbtTag::Int(dst_dim as i32));

    if let Some((px, py, pz)) = read_actor_pos(comp) {
        comp.insert(
            "Pos",
            NbtTag::List(NbtList::of_floats(vec![
                px + delta_x as f32,
                py + delta_y as f32,
                pz + delta_z as f32,
            ])),
        );
    }

    // Shift hanging / anchor coordinates (Paintings, Villagers, Bees, Guardians, etc.)
    for (kx, ky, kz) in [
        ("TileX", "TileY", "TileZ"),
        ("BoundX", "BoundY", "BoundZ"),
    ] {
        if let Some(x) = comp.get_int(kx) {
            comp.insert(kx, NbtTag::Int(x + delta_x));
        }
        if let Some(y) = comp.get_int(ky) {
            comp.insert(ky, NbtTag::Int(y + delta_y));
        }
        if let Some(z) = comp.get_int(kz) {
            comp.insert(kz, NbtTag::Int(z + delta_z));
        }
    }

    for vec_key in ["HomePos", "HivePos"] {
        if let Some(list) = comp.get_list(vec_key) {
            if list.items.len() == 3 {
                if let (Some(NbtTag::Int(x)), Some(NbtTag::Int(y)), Some(NbtTag::Int(z))) =
                    (list.items.first(), list.items.get(1), list.items.get(2))
                {
                    comp.insert(
                        vec_key,
                        NbtTag::List(NbtList::of_ints(vec![
                            x + delta_x,
                            y + delta_y,
                            z + delta_z,
                        ])),
                    );
                }
            }
        }
    }

    // Remap LeasherID only when the leasher entity was also copied in this same batch
    if let Some(leasher_id) = comp.get_long("LeasherID") {
        let key_bytes = leasher_id.to_le_bytes();
        if let Some(&mapped) = uid_remap.get(&key_bytes) {
            comp.insert("LeasherID", NbtTag::Long(i64::from_le_bytes(mapped)));
        } else if leasher_id != -1 {
            comp.insert("LeasherID", NbtTag::Long(-1));
        }
    }

    // Remap LinksTag passengers/riders if present
    if let Some(NbtTag::List(links)) = comp.get_mut("LinksTag") {
        for item in &mut links.items {
            if let NbtTag::Compound(lc) = item {
                if let Some(eid) = lc.get_long("entityID") {
                    if let Some(&mapped) = uid_remap.get(&eid.to_le_bytes()) {
                        lc.insert("entityID", NbtTag::Long(i64::from_le_bytes(mapped)));
                    }
                }
            }
        }
    }
}

fn apply_chunk_data3d(
    session: &mut WorldSession,
    cx: i32,
    cz: i32,
    dim: Dimension,
    src_data3d: Option<&[u8]>,
    copy_biomes: bool,
    delta_by: i32,
) -> Result<()> {
    let key = chunk_key(cx, cz, dim, chunk_tag::DATA_3D);
    if copy_biomes {
        if let Some(src) = src_data3d {
            if src.len() >= 512 {
                let mut cloned = src.to_vec();
                if delta_by != 0 {
                    for i in 0..256 {
                        let raw = u16::from_le_bytes([cloned[i * 2], cloned[i * 2 + 1]]) as i32;
                        let shifted = (raw + delta_by).clamp(0, 384) as u16;
                        let b = shifted.to_le_bytes();
                        cloned[i * 2] = b[0];
                        cloned[i * 2 + 1] = b[1];
                    }
                }
                session.set_pending_kv(key, Some(cloned));
                return Ok(());
            }
        }
    }
    // Preserve destination biome palette (or synthesize via cubiomes if unexplored) & refresh heightmap
    ensure_and_refresh_data3d_heightmap(session, cx, cz, dim)
}

fn ensure_and_refresh_data3d_heightmap(
    session: &mut WorldSession,
    cx: i32,
    cz: i32,
    dim: Dimension,
) -> Result<()> {
    let key = chunk_key(cx, cz, dim, chunk_tag::DATA_3D);
    let min_y = dim.min_y();
    let min_sc = dim.min_subchunk_y();
    let max_sc = dim.max_subchunk_y().saturating_add(1);

    // Recompute exact 16x16 top-block heightmap from effective SubChunks
    let mut top_y = [min_y; 256];
    let mut resolved = [false; 256];
    let mut rem = 256usize;
    for sy in (min_sc..=max_sc).rev() {
        if rem == 0 {
            break;
        }
        let Some(raw) = session.get_effective(&subchunk_key(cx, cz, dim, sy))? else {
            continue;
        };
        let Ok(dec) = DecodedSubChunk::decode(&raw, sy) else {
            continue;
        };
        let Some(l0) = dec.layers.first() else {
            continue;
        };
        if l0.is_all_air() {
            continue;
        }
        let base_y = (sy as i32) * 16;
        for lz in 0..16usize {
            for lx in 0..16usize {
                let col = lz * 16 + lx;
                if resolved[col] {
                    continue;
                }
                for ly in (0..16usize).rev() {
                    if let Some(bs) = l0.block_at(lx, ly, lz) {
                        if !bs.is_air {
                            top_y[col] = base_y + ly as i32;
                            resolved[col] = true;
                            rem -= 1;
                            break;
                        }
                    }
                }
            }
        }
    }

    let mut data3d = if let Some(existing) = session.get_effective(&key)? {
        if existing.len() >= 512 {
            existing
        } else {
            synthesize_cubiomes_data3d(session, cx, cz, dim)
        }
    } else {
        synthesize_cubiomes_data3d(session, cx, cz, dim)
    };

    for i in 0..256 {
        let rel = (top_y[i] - min_y).clamp(0, 384) as u16;
        let b = rel.to_le_bytes();
        data3d[i * 2] = b[0];
        data3d[i * 2 + 1] = b[1];
    }

    session.set_pending_kv(key, Some(data3d));
    Ok(())
}

/// Builds a valid Bedrock Data3D blob for a previously-unexplored chunk using our built-in
/// offline `cubiomes` biome generator so grass/foliage colors blend seamlessly with surroundings!
fn synthesize_cubiomes_data3d(
    session: &WorldSession,
    cx: i32,
    cz: i32,
    dim: Dimension,
) -> Vec<u8> {
    let biome_id = crate::seed_finder::cached_biome_generator(session.world_seed(), dim)
        .map(|bg| {
            let bx = cx * 16 + 8;
            let bz = cz * 16 + 8;
            if dim == Dimension::Overworld {
                bg.surface_biome_at_block(bx, bz).0
            } else {
                bg.biome_at_block(bx, 64, bz)
            }
        })
        .unwrap_or(match dim {
            Dimension::Overworld => 1,
            Dimension::Nether => 8,
            Dimension::TheEnd => 9,
        });

    let section_count = match dim {
        Dimension::Overworld => 24usize,
        Dimension::Nether => 8usize,
        Dimension::TheEnd => 16usize,
    };
    let mut data3d = Vec::with_capacity(512 + 5 + section_count);
    data3d.resize(512, 0u8);
    // First section: uniform 0-bit biome palette (header 0x00 + i32 LE biome_id)
    data3d.push(0x00);
    data3d.extend_from_slice(&biome_id.to_le_bytes());
    // Remaining sections inherit previous section (0xFF)
    for _ in 1..section_count {
        data3d.push(0xFF);
    }
    data3d
}

fn clear_source_after_cut(
    session: &mut WorldSession,
    clip: &ChunkClipBundle,
    src_dim: Dimension,
    dst_dim: Dimension,
    crop: CropBox,
    opts: &PasteOptions,
    was_fast_raw: bool,
) -> Result<usize> {
    let full_height_cut =
        was_fast_raw && crop.min_y <= clip.meta.dim_min_y && crop.max_y >= clip.meta.dim_max_y;
    let mut cleared = 0usize;

    // Avoid wiping chunks that overlap with destination chunks we just wrote!
    let mut dst_chunk_set: HashSet<(i32, i32)> = HashSet::new();
    if src_dim == dst_dim {
        for c in &clip.chunks {
            dst_chunk_set.insert((opts.dst_cx + c.dx, opts.dst_cz + c.dz));
        }
    }

    if full_height_cut {
        for c in &clip.chunks {
            let scx = clip.meta.origin_cx + c.dx;
            let scz = clip.meta.origin_cz + c.dz;
            if src_dim == dst_dim && dst_chunk_set.contains(&(scx, scz)) {
                continue;
            }
            purge_destination_chunk_keys(session, scx, scz, src_dim, false)?;
            session.set_pending_kv(chunk_key(scx, scz, src_dim, chunk_tag::VERSION), None);
            session.set_pending_kv(subchunk_key(scx, scz, src_dim, 0), None);
            session.unmark_chunk_indexed(src_dim, scx, scz);
            cleared += 1;
        }
        return Ok(cleared);
    }

    // Cropped cut: fill non-overlapping cropped source region with air cleanly
    let dst_anchor_bx = opts.dst_cx * 16 + opts.block_offset_x;
    let dst_anchor_bz = opts.dst_cz * 16 + opts.block_offset_z;
    let dst_box_min_x = dst_anchor_bx;
    let dst_box_max_x = dst_anchor_bx + (crop.max_x - crop.min_x);
    let dst_box_min_y = crop.min_y + opts.y_offset;
    let dst_box_max_y = crop.max_y + opts.y_offset;
    let dst_box_min_z = dst_anchor_bz;
    let dst_box_max_z = dst_anchor_bz + (crop.max_z - crop.min_z);

    let src_origin_bx = clip.meta.origin_cx * 16;
    let src_origin_bz = clip.meta.origin_cz * 16;

    for c in &clip.chunks {
        let scx = clip.meta.origin_cx + c.dx;
        let scz = clip.meta.origin_cz + c.dz;
        let chunk_lx0 = c.dx * 16;
        let chunk_lz0 = c.dz * 16;
        if chunk_lx0 + 15 < crop.min_x
            || chunk_lx0 > crop.max_x
            || chunk_lz0 + 15 < crop.min_z
            || chunk_lz0 > crop.max_z
        {
            continue;
        }
        let lx_start = (crop.min_x - chunk_lx0).max(0) as usize;
        let lx_end = (crop.max_x - chunk_lx0).min(15) as usize;
        let lz_start = (crop.min_z - chunk_lz0).max(0) as usize;
        let lz_end = (crop.max_z - chunk_lz0).min(15) as usize;

        let mut modified_chunk = false;
        for (sy, _) in &c.subchunks {
            let sc_y0 = (*sy as i32) * 16;
            if sc_y0 + 15 < crop.min_y || sc_y0 > crop.max_y {
                continue;
            }
            let Some(raw) = session.get_effective(&subchunk_key(scx, scz, src_dim, *sy))? else {
                continue;
            };
            let Ok(mut sc) = decode_raw_subchunk(&raw, *sy) else {
                continue;
            };
            let ly_start = (crop.min_y - sc_y0).max(0) as usize;
            let ly_end = (crop.max_y - sc_y0).min(15) as usize;

            let mut touched_sc = false;
            for lx in lx_start..=lx_end {
                let wbx = scx * 16 + lx as i32;
                for lz in lz_start..=lz_end {
                    let wbz = scz * 16 + lz as i32;
                    for ly in ly_start..=ly_end {
                        let wby = sc_y0 + ly as i32;
                        if src_dim == dst_dim
                            && wbx >= dst_box_min_x
                            && wbx <= dst_box_max_x
                            && wby >= dst_box_min_y
                            && wby <= dst_box_max_y
                            && wbz >= dst_box_min_z
                            && wbz <= dst_box_max_z
                        {
                            continue;
                        }
                        set_block_in_layer(&mut sc.layers[0], lx, ly, lz, make_air_compound());
                        if sc.layers.len() >= 2 {
                            set_block_in_layer(&mut sc.layers[1], lx, ly, lz, make_air_compound());
                        }
                        touched_sc = true;
                    }
                }
            }
            if touched_sc {
                session.set_pending_kv(
                    subchunk_key(scx, scz, src_dim, *sy),
                    Some(encode_raw_subchunk_v9(&sc)),
                );
                modified_chunk = true;
            }
        }
        if modified_chunk {
            // Remove source BlockEntities inside the non-overlapping cut box
            let be_k = chunk_key(scx, scz, src_dim, chunk_tag::BLOCK_ENTITY);
            if let Some(raw_be) = session.get_effective(&be_k)? {
                if let Ok(list) = read_le_stream(&raw_be) {
                    let kept: Vec<(String, NbtCompound)> = list
                        .into_iter()
                        .filter(|(_, comp)| {
                            let bx = comp.get_int("x").unwrap_or(0);
                            let by = comp.get_int("y").unwrap_or(0);
                            let bz = comp.get_int("z").unwrap_or(0);
                            let in_crop = crop.contains(bx - src_origin_bx, by, bz - src_origin_bz);
                            let in_dst = src_dim == dst_dim
                                && bx >= dst_box_min_x
                                && bx <= dst_box_max_x
                                && by >= dst_box_min_y
                                && by <= dst_box_max_y
                                && bz >= dst_box_min_z
                                && bz <= dst_box_max_z;
                            !in_crop || in_dst
                        })
                        .collect();
                    if kept.is_empty() {
                        session.set_pending_kv(be_k, None);
                    } else {
                        session.set_pending_kv(be_k, Some(write_le_stream(&kept)));
                    }
                }
            }
            ensure_and_refresh_data3d_heightmap(session, scx, scz, src_dim)?;
            cleared += 1;
        }
    }

    Ok(cleared)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::chunk::ChunkSurfaceSummary;

    #[test]
    fn lossless_subchunk_v9_roundtrips_block_states_and_waterlog() {
        let mut sc = RawSubChunk::empty_air(4);
        sc.layers.push(RawBlockLayer::empty_air());

        let mut stairs = NbtCompound::new();
        stairs.insert("name", NbtTag::String("minecraft:oak_stairs".into()));
        let mut states = NbtCompound::new();
        states.insert("upside_down_bit", NbtTag::Byte(1));
        states.insert("weirdo_direction", NbtTag::Int(3));
        stairs.insert("states", NbtTag::Compound(states));
        stairs.insert("version", NbtTag::Int(BLOCK_STATE_VERSION));

        let mut water = NbtCompound::new();
        water.insert("name", NbtTag::String("minecraft:water".into()));
        water.insert("states", NbtTag::Compound(NbtCompound::new()));
        water.insert("version", NbtTag::Int(BLOCK_STATE_VERSION));

        set_block_in_layer(&mut sc.layers[0], 5, 7, 9, stairs.clone());
        set_block_in_layer(&mut sc.layers[1], 5, 7, 9, water.clone());

        let encoded = encode_raw_subchunk_v9(&sc);
        let decoded = decode_raw_subchunk(&encoded, 4).unwrap();
        assert_eq!(decoded.subchunk_y, 4);
        assert_eq!(decoded.layers.len(), 2);
        assert_eq!(decoded.layers[0].get_compound(5, 7, 9), &stairs);
        assert_eq!(decoded.layers[1].get_compound(5, 7, 9), &water);
        assert!(is_air_compound(decoded.layers[0].get_compound(0, 0, 0)));
    }

    #[test]
    fn capture_and_paste_both_raw_and_cropped_remap_chests_and_actors() {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let dir = std::env::temp_dir().join(format!("mcbe_transfer_test_{nanos}"));
        let clip_path = dir.join("test.mcbclip");

        WorldSession::create_demo_world(&dir).unwrap();
        let mut session = WorldSession::open(&dir).unwrap();

        // Capture chunks (0..=1, 0..=1) which contain Villager at (10,80,12) and Chest at (20,80,20)
        let meta = capture_chunks_to_clip(
            &session,
            0,
            1,
            0,
            1,
            Dimension::Overworld,
            "clip_test".into(),
            "Demo Clip".into(),
            &clip_path,
            None,
        )
        .unwrap();
        assert_eq!(meta.chunk_count, 4);
        assert_eq!(meta.block_entity_count, 1);
        assert_eq!(meta.actor_count, 1);

        let bundle = load_clip_bundle(&clip_path).unwrap();

        // 1. Fast Scheme A paste into unexplored chunks (20..=21, 20..=21)
        let raw_report = paste_clip_into_session(
            &mut session,
            &bundle,
            &PasteOptions {
                dst_cx: 20,
                dst_cz: 20,
                dst_dim: 0,
                y_offset: 0,
                block_offset_x: 0,
                block_offset_z: 0,
                crop: Some(CropBox {
                    min_x: 0,
                    max_x: 31,
                    min_y: -64,
                    max_y: 319,
                    min_z: 0,
                    max_z: 31,
                }),
                ignore_air: false,
                copy_biomes: false,
                include_entities: true,
                include_block_entities: true,
                cut_source: false,
            },
        )
        .unwrap();
        assert_eq!(raw_report.chunks_written, 4);
        assert_eq!(raw_report.block_entities_copied, 1);
        assert_eq!(raw_report.actors_copied, 1);

        // Verify Chest remapped from (20,80,20) -> (340,80,340) in chunk (21,21)
        let be_raw = session
            .get_effective(&chunk_key(21, 21, Dimension::Overworld, chunk_tag::BLOCK_ENTITY))
            .unwrap()
            .expect("remapped block entity must exist");
        let be_list = read_le_stream(&be_raw).unwrap();
        assert_eq!(be_list[0].1.get_int("x"), Some(20 + 20 * 16));
        assert_eq!(be_list[0].1.get_int("z"), Some(20 + 20 * 16));

        // Verify Villager got a brand-new UniqueID (not 1001) and remapped Pos
        let digp = session
            .get_effective(&digp_key(20, 20, Dimension::Overworld))
            .unwrap()
            .expect("remapped digp must exist");
        assert_eq!(digp.len(), 8);
        let new_uid: [u8; 8] = digp[..8].try_into().unwrap();
        assert_ne!(i64::from_le_bytes(new_uid), 1001);
        let actor_raw = session
            .get_effective(&actor_key(&new_uid))
            .unwrap()
            .expect("new actorprefix must exist");
        let (_, actor_nbt) = read_le_root(&actor_raw).unwrap();
        let pos = read_actor_pos(&actor_nbt).unwrap();
        assert!((pos.0 - (10.5 + 320.0)).abs() < 0.01);

        // 2. Freely-cropped block paste with Y shift (+12) and ignore_air into chunk (30, 30)
        let crop_report = paste_clip_into_session(
            &mut session,
            &bundle,
            &PasteOptions {
                dst_cx: 30,
                dst_cz: 30,
                dst_dim: 0,
                y_offset: 12,
                block_offset_x: 3,
                block_offset_z: 4,
                crop: Some(CropBox {
                    min_x: 16,
                    max_x: 24,
                    min_y: 64,
                    max_y: 80,
                    min_z: 16,
                    max_z: 24,
                }),
                ignore_air: true,
                copy_biomes: false,
                include_entities: false,
                include_block_entities: true,
                cut_source: false,
            },
        )
        .unwrap();
        assert!(crop_report.chunks_written >= 1);
        assert_eq!(crop_report.block_entities_copied, 1);

        session.save().unwrap();
        let reopened = WorldSession::open(&dir).unwrap();
        let pasted_summary = ChunkSurfaceSummary::decode_from_db(
            reopened.db(),
            20,
            20,
            Dimension::Overworld,
        )
        .unwrap();
        assert!(pasted_summary.is_some());

        let _ = fs::remove_dir_all(&dir);
    }
}
