use mcbe_leveldb::LevelDb;
use mcbe_nbt::{read_le_root_with_len, NbtCompound};

use crate::error::{Result, WorldError};
use crate::keys::{chunk_key, chunk_tag, subchunk_key, Dimension};

/// Compact representation of a decoded palette block state.
#[derive(Debug, Clone)]
pub struct BlockState {
    pub name: String,
    pub is_air: bool,
    pub is_water: bool,
    pub is_lava: bool,
    pub is_transparent: bool,
    pub is_foliage: bool,
    /// Non-solid small surface clutter (grass tufts, flowers, ferns, leaf litter, torches, vines, rails, etc.)
    /// skipped in top-down surface projection so plains/forests don't appear speckled/fragmented.
    pub is_clutter: bool,
    pub is_snow_layer: bool,
}

impl BlockState {
    pub fn from_nbt(comp: &NbtCompound) -> Self {
        let name = comp
            .get_str("name")
            .unwrap_or("minecraft:air")
            .to_string();
        Self::from_name(name)
    }

    pub fn from_name(name: String) -> Self {
        let short = name.strip_prefix("minecraft:").unwrap_or(&name);
        let is_air = matches!(
            short,
            "air" | "cave_air" | "void_air" | "structure_void" | "barrier"
        ) || short.starts_with("light_block");
        let is_water = matches!(
            short,
            "water"
                | "flowing_water"
                | "bubble_column"
                | "kelp"
                | "seagrass"
                | "tall_seagrass"
                | "sea_pickle"
                | "coral"
                | "coral_fan"
                | "coral_fan_dead"
                | "coral_fan_hang"
                | "coral_fan_hang2"
                | "coral_fan_hang3"
        ) || ((short.ends_with("_coral") || short.ends_with("_coral_fan"))
            && !short.ends_with("_coral_block"));
        let is_lava = matches!(short, "lava" | "flowing_lava");
        let is_snow_layer = short == "snow_layer";
        let is_clutter = matches!(
            short,
            "short_grass"
                | "tall_grass"
                | "tallgrass"
                | "fern"
                | "large_fern"
                | "double_plant"
                | "deadbush"
                | "dead_bush"
                | "bush"
                | "firefly_bush"
                | "short_dry_grass"
                | "tall_dry_grass"
                | "wildflowers"
                | "pink_petals"
                | "leaf_litter"
                | "cactus_flower"
                | "sweet_berry_bush"
                | "bamboo_sapling"
                | "hanging_roots"
                | "pale_hanging_moss"
                | "glow_lichen"
                | "vine"
                | "twisting_vines"
                | "weeping_vines"
                | "cave_vines"
                | "cave_vines_body_with_berries"
                | "cave_vines_head_with_berries"
                | "spore_blossom"
                | "small_dripleaf_block"
                | "crimson_roots"
                | "warped_roots"
                | "nether_sprouts"
                | "crimson_fungus"
                | "warped_fungus"
                | "brown_mushroom"
                | "red_mushroom"
                | "yellow_flower"
                | "red_flower"
                | "dandelion"
                | "poppy"
                | "blue_orchid"
                | "allium"
                | "azure_bluet"
                | "red_tulip"
                | "orange_tulip"
                | "white_tulip"
                | "pink_tulip"
                | "oxeye_daisy"
                | "cornflower"
                | "lily_of_the_valley"
                | "wither_rose"
                | "torchflower"
                | "pitcher_plant"
                | "sunflower"
                | "lilac"
                | "rose_bush"
                | "peony"
                | "open_eyeblossom"
                | "closed_eyeblossom"
                | "sapling"
                | "torch"
                | "wall_torch"
                | "soul_torch"
                | "redstone_torch"
                | "unlit_redstone_torch"
                | "copper_torch"
                | "redstone_wire"
                | "rail"
                | "lever"
                | "tripwire"
                | "tripwire_hook"
                | "string"
                | "web"
                | "cobweb"
                | "ladder"
                | "flower_pot"
                | "candle"
                | "standing_banner"
                | "wall_banner"
                | "heavy_weighted_pressure_plate"
                | "light_weighted_pressure_plate"
                | "reeds"
                | "sugar_cane"
        ) || short.ends_with("_sapling")
            || short.ends_with("_rail")
            || short.ends_with("_button")
            || short.ends_with("_sign")
            || short.ends_with("_banner")
            || short.ends_with("_candle")
            || short.ends_with("_pressure_plate")
            || short.ends_with("_tulip");
        let is_transparent = is_air
            || is_water
            || is_clutter
            || is_snow_layer
            || short.contains("glass")
            || short.ends_with("_leaves")
            || short == "leaves"
            || short == "leaves2";
        let is_foliage = short == "grass_block"
            || short == "grass"
            || short == "short_grass"
            || short == "tallgrass"
            || short == "fern"
            || short.ends_with("_leaves")
            || short == "leaves"
            || short == "leaves2"
            || short == "vine";
        Self {
            name,
            is_air,
            is_water,
            is_lava,
            is_transparent,
            is_foliage,
            is_clutter,
            is_snow_layer,
        }
    }
}

/// Decoded single block layer (16x16x16) inside a SubChunk.
#[derive(Debug, Clone)]
pub struct BlockLayer {
    pub palette: Vec<BlockState>,
    /// 4096 indices in Bedrock XZY order: `idx = (x << 8) | (z << 4) | y`.
    pub indices: Vec<u16>,
}

impl BlockLayer {
    pub fn empty_air() -> Self {
        Self {
            palette: vec![BlockState::from_name("minecraft:air".into())],
            indices: vec![0u16; 4096],
        }
    }

    #[inline]
    pub fn block_at(&self, x: usize, y: usize, z: usize) -> Option<&BlockState> {
        let idx = (x << 8) | (z << 4) | y;
        let p = *self.indices.get(idx)? as usize;
        self.palette.get(p)
    }

    pub fn is_all_air(&self) -> bool {
        self.palette.iter().all(|b| b.is_air)
    }

    pub fn is_all_skip(&self) -> bool {
        self.palette.iter().all(|b| b.is_air || b.is_clutter)
    }
}

#[derive(Debug, Clone)]
pub struct DecodedSubChunk {
    pub subchunk_y: i8,
    pub layers: Vec<BlockLayer>,
}

impl DecodedSubChunk {
    /// Decodes a Bedrock SubChunk binary blob (versions 0–9).
    pub fn decode(data: &[u8], key_subchunk_y: i8) -> Result<Self> {
        if data.is_empty() {
            return Err(WorldError::ChunkDecode("empty subchunk data".into()));
        }
        let version = data[0];
        match version {
            8 | 9 => Self::decode_v8_v9(data, version, key_subchunk_y),
            1 => {
                let (layer, _) = decode_paletted_storage(&data[1..])?;
                Ok(Self {
                    subchunk_y: key_subchunk_y,
                    layers: vec![layer],
                })
            }
            0 | 2..=7 => Self::decode_legacy_v0_v7(data, key_subchunk_y),
            other => Err(WorldError::ChunkDecode(format!(
                "unsupported subchunk version {other}"
            ))),
        }
    }

    fn decode_v8_v9(data: &[u8], version: u8, key_subchunk_y: i8) -> Result<Self> {
        if data.len() < 2 {
            return Err(WorldError::ChunkDecode(
                "truncated v8/v9 subchunk header".into(),
            ));
        }
        let num_storages = data[1] as usize;
        let (subchunk_y, mut pos) = if version == 9 {
            if data.len() < 3 {
                return Err(WorldError::ChunkDecode(
                    "truncated v9 subchunk index".into(),
                ));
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
            match decode_paletted_storage(&data[pos..]) {
                Ok((layer, consumed)) => {
                    pos += consumed;
                    layers.push(layer);
                }
                Err(e) => {
                    // Never drop Layer 0 terrain if secondary waterlog layer has unexpected trailing data
                    if layer_idx == 0 {
                        return Err(e);
                    }
                    break;
                }
            }
        }

        Ok(Self { subchunk_y, layers })
    }

    fn decode_legacy_v0_v7(data: &[u8], key_subchunk_y: i8) -> Result<Self> {
        if data.len() < 1 + 4096 {
            return Err(WorldError::ChunkDecode("truncated legacy subchunk".into()));
        }
        let block_ids = &data[1..1 + 4096];
        let mut palette_map = std::collections::HashMap::<u8, u16>::new();
        let mut palette = Vec::new();
        let mut indices = Vec::with_capacity(4096);

        for &id in block_ids {
            let idx = *palette_map.entry(id).or_insert_with(|| {
                let next = palette.len() as u16;
                palette.push(BlockState::from_name(legacy_numeric_block_name(id).into()));
                next
            });
            indices.push(idx);
        }

        Ok(Self {
            subchunk_y: key_subchunk_y,
            layers: vec![BlockLayer { palette, indices }],
        })
    }
}

/// Decodes one Bedrock disk paletted block storage (v1/v8/v9).
fn decode_paletted_storage(data: &[u8]) -> Result<(BlockLayer, usize)> {
    if data.is_empty() {
        return Err(WorldError::ChunkDecode("empty paletted storage".into()));
    }
    let header = data[0];
    // Sentinel 0xFF / 0xFE: empty / copy-previous storage marker
    if header == 0xFF || header == 0xFE {
        return Ok((BlockLayer::empty_air(), 1));
    }

    let is_runtime = (header & 1) != 0;
    let bits_per_block = (header >> 1) as usize;
    if is_runtime {
        return Err(WorldError::ChunkDecode(
            "unexpected runtime-encoded subchunk storage on disk".into(),
        ));
    }

    let mut pos = 1usize;

    // Special case: bits_per_block == 0 means uniform single-block subchunk.
    if bits_per_block == 0 {
        if pos >= data.len() {
            return Ok((BlockLayer::empty_air(), pos));
        }
        // Handle direct TAG_COMPOUND (0x0A) OR 4-byte LE count (0 or 1) + TAG_COMPOUND
        if data[pos] != 0x0A && pos + 4 <= data.len() {
            let count = i32::from_le_bytes(data[pos..pos + 4].try_into().unwrap());
            pos += 4;
            if count <= 0 {
                return Ok((BlockLayer::empty_air(), pos));
            }
        }
        let (_root_name, comp, consumed) = read_le_root_with_len(&data[pos..])?;
        pos += consumed;
        let state = BlockState::from_nbt(&comp);
        return Ok((
            BlockLayer {
                palette: vec![state],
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
        return Err(WorldError::ChunkDecode(format!(
            "truncated block words (need {}, have {})",
            word_bytes + 4,
            data.len() - pos
        )));
    }

    let words_slice = &data[pos..pos + word_bytes];
    pos += word_bytes;

    let palette_len = i32::from_le_bytes(data[pos..pos + 4].try_into().unwrap());
    pos += 4;
    if palette_len == 0 {
        return Ok((BlockLayer::empty_air(), pos));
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
        palette.push(BlockState::from_nbt(&comp));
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

    Ok((BlockLayer { palette, indices }, pos))
}

/// Decoded heightmap and surface biome IDs for a 16x16 chunk column.
#[derive(Debug, Clone)]
pub struct ChunkBiomeData {
    pub heightmap: [i16; 256],
    pub surface_biomes: [i32; 256],
}

impl Default for ChunkBiomeData {
    fn default() -> Self {
        Self {
            heightmap: [64; 256],
            surface_biomes: [1; 256],
        }
    }
}

/// Decodes Bedrock `Data3D` (tag 43) or falls back to `Data2D` (tag 45), checking an optional
/// unsaved `pending_kv` draft map first.
pub fn decode_chunk_biomes_with_overlay(
    db: &LevelDb,
    pending_kv: Option<&std::collections::BTreeMap<Vec<u8>, Option<Vec<u8>>>>,
    cx: i32,
    cz: i32,
    dim: Dimension,
) -> ChunkBiomeData {
    let read_key = |key: &[u8]| -> Option<Vec<u8>> {
        if let Some(ov) = pending_kv {
            if let Some(entry) = ov.get(key) {
                return entry.clone();
            }
        }
        db.get(key).ok().flatten()
    };
    if let Some(data3d) = read_key(&chunk_key(cx, cz, dim, chunk_tag::DATA_3D)) {
        if let Some(parsed) = parse_data3d(&data3d, dim) {
            return parsed;
        }
    }
    if let Some(data2d) = read_key(&chunk_key(cx, cz, dim, chunk_tag::DATA_2D)) {
        if let Some(parsed) = parse_data2d(&data2d) {
            return parsed;
        }
    }
    ChunkBiomeData::default()
}

/// Decodes Bedrock `Data3D` (tag 43) or falls back to `Data2D` (tag 45).
pub fn decode_chunk_biomes(db: &LevelDb, cx: i32, cz: i32, dim: Dimension) -> ChunkBiomeData {
    decode_chunk_biomes_with_overlay(db, None, cx, cz, dim)
}

fn parse_data2d(data: &[u8]) -> Option<ChunkBiomeData> {
    if data.len() < 512 + 256 {
        return None;
    }
    let mut heightmap = [0i16; 256];
    let mut surface_biomes = [1i32; 256];
    for i in 0..256 {
        heightmap[i] = i16::from_le_bytes([data[i * 2], data[i * 2 + 1]]);
        surface_biomes[i] = data[512 + i] as i32;
    }
    Some(ChunkBiomeData {
        heightmap,
        surface_biomes,
    })
}

fn parse_data3d(data: &[u8], dim: Dimension) -> Option<ChunkBiomeData> {
    if data.len() < 512 {
        return None;
    }
    let min_y = dim.min_y() as i16;
    let mut heightmap = [0i16; 256];
    for i in 0..256 {
        let raw = u16::from_le_bytes([data[i * 2], data[i * 2 + 1]]) as i16;
        heightmap[i] = min_y.saturating_add(raw);
    }

    let mut sections: Vec<BiomeSection> = Vec::new();
    let mut pos = 512usize;
    while pos < data.len() && sections.len() < 32 {
        let header = data[pos];
        pos += 1;
        if header == 0xFF {
            if let Some(prev) = sections.last().cloned() {
                sections.push(prev);
            } else {
                sections.push(BiomeSection::Uniform(1));
            }
            continue;
        }

        let bits = (header >> 1) as usize;
        if bits == 0 {
            if pos + 4 > data.len() {
                break;
            }
            let biome_id = i32::from_le_bytes(data[pos..pos + 4].try_into().unwrap());
            pos += 4;
            sections.push(BiomeSection::Uniform(biome_id));
            continue;
        }
        if bits > 16 {
            break;
        }

        let per_word = 32 / bits;
        let word_count = (4096 + per_word - 1) / per_word;
        let word_bytes = word_count * 4;
        if pos + word_bytes + 4 > data.len() {
            break;
        }
        let words_raw = &data[pos..pos + word_bytes];
        pos += word_bytes;

        let pal_len = i32::from_le_bytes(data[pos..pos + 4].try_into().unwrap());
        pos += 4;
        if pal_len <= 0 || pal_len > 4096 || pos + (pal_len as usize) * 4 > data.len() {
            break;
        }
        let mut palette = Vec::with_capacity(pal_len as usize);
        for _ in 0..pal_len {
            palette.push(i32::from_le_bytes(data[pos..pos + 4].try_into().unwrap()));
            pos += 4;
        }

        let mask = (1u32 << bits) - 1;
        let mut ids = vec![palette[0]; 4096];
        let mut idx = 0usize;
        for w in 0..word_count {
            let word = u32::from_le_bytes(words_raw[w * 4..w * 4 + 4].try_into().unwrap());
            for b in 0..per_word {
                if idx >= 4096 {
                    break;
                }
                let pi = ((word >> (b * bits)) & mask) as usize;
                ids[idx] = *palette.get(pi).unwrap_or(&palette[0]);
                idx += 1;
            }
        }
        sections.push(BiomeSection::Grid(ids));
    }

    let mut surface_biomes = [1i32; 256];
    if !sections.is_empty() {
        for z in 0..16 {
            for x in 0..16 {
                let col_idx = z * 16 + x;
                let y = heightmap[col_idx].clamp(min_y, dim.max_y() as i16);
                let rel_y = (y - min_y).max(0) as usize;
                let sec_idx = (rel_y >> 4).min(sections.len() - 1);
                let local_y = rel_y & 15;
                surface_biomes[col_idx] = sections[sec_idx].get(x, local_y, z);
            }
        }
    }

    Some(ChunkBiomeData {
        heightmap,
        surface_biomes,
    })
}

#[derive(Clone)]
enum BiomeSection {
    Uniform(i32),
    Grid(Vec<i32>),
}

impl BiomeSection {
    #[inline]
    fn get(&self, x: usize, y: usize, z: usize) -> i32 {
        match self {
            BiomeSection::Uniform(id) => *id,
            BiomeSection::Grid(grid) => grid[(x << 8) | (z << 4) | y],
        }
    }
}

/// Decoded 16x16 top-down summary of a chunk ready for fast multi-layer rendering & block inspection.
#[derive(Debug, Clone)]
pub struct ChunkSurfaceSummary {
    pub cx: i32,
    pub cz: i32,
    pub dim: Dimension,
    pub has_terrain: bool,
    pub top_block: Vec<String>,
    pub is_water: [bool; 256],
    pub water_depth: [u8; 256],
    pub is_foliage: [bool; 256],
    pub surface_y: [i16; 256],
    pub cave_y: [i16; 256],
    pub biome_id: [i32; 256],
}

impl ChunkSurfaceSummary {
    /// Full 16x16 column decode (including cave scan if needed).
    pub fn decode_from_db(db: &LevelDb, cx: i32, cz: i32, dim: Dimension) -> Result<Option<Self>> {
        Self::decode_with_options(db, cx, cz, dim, 1, true)
    }

    /// Optimized chunk decoder supporting LOD column stride (`step = 1, 2, 4`) and optional cave scan.
    pub fn decode_with_options(
        db: &LevelDb,
        cx: i32,
        cz: i32,
        dim: Dimension,
        step: usize,
        need_cave: bool,
    ) -> Result<Option<Self>> {
        Self::decode_with_overlay(db, None, cx, cz, dim, step, need_cave)
    }

    /// Overlay-aware chunk decoder: checks unsaved `pending_kv` draft entries before LevelDB so
    /// pasted or cropped chunks render live on the 2D map even before saving to disk.
    pub fn decode_with_overlay(
        db: &LevelDb,
        pending_kv: Option<&std::collections::BTreeMap<Vec<u8>, Option<Vec<u8>>>>,
        cx: i32,
        cz: i32,
        dim: Dimension,
        step: usize,
        need_cave: bool,
    ) -> Result<Option<Self>> {
        let step = step.clamp(1, 4);
        let min_sc = dim.min_subchunk_y();
        let max_sc = dim.max_subchunk_y().saturating_add(1); // tolerate Y=320 edge builds

        let read_key = |key: &[u8]| -> Result<Option<Vec<u8>>> {
            if let Some(ov) = pending_kv {
                if let Some(entry) = ov.get(key) {
                    return Ok(entry.clone());
                }
            }
            Ok(db.get(key)?)
        };

        let mut subchunks: Vec<(i8, DecodedSubChunk)> = Vec::new();
        for sc_y in (min_sc..=max_sc).rev() {
            let key = subchunk_key(cx, cz, dim, sc_y);
            if let Some(raw) = read_key(&key)? {
                if let Ok(sc) = DecodedSubChunk::decode(&raw, sc_y) {
                    subchunks.push((sc_y, sc));
                }
            }
        }

        // LegacyTerrain (tag 48) fallback for pre-1.0 upgraded worlds
        if subchunks.is_empty() {
            if let Some(legacy) = read_key(&chunk_key(cx, cz, dim, chunk_tag::LEGACY_TERRAIN))? {
                if legacy.len() >= 32768 {
                    return Ok(Some(Self::decode_legacy_terrain(db, cx, cz, dim, &legacy)));
                }
            }
            return Ok(None);
        }

        let biome_data = decode_chunk_biomes_with_overlay(db, pending_kv, cx, cz, dim);
        let mut top_block = vec!["minecraft:air".to_string(); 256];
        let mut is_water = [false; 256];
        let mut water_depth = [0u8; 256];
        let mut is_foliage = [false; 256];
        let mut surface_y = [dim.min_y() as i16; 256];
        let mut cave_y = [i16::MIN; 256];

        let ceiling_y = if dim == Dimension::Nether { 122 } else { i32::MAX };

        for z in (0..16).step_by(step) {
            for x in (0..16).step_by(step) {
                let col = z * 16 + x;
                let mut found_surface = false;
                let mut in_water = false;
                let mut w_depth = 0u8;
                let mut saw_solid_below_surface = false;

                'sc_loop: for (sc_y, sc) in &subchunks {
                    let Some(layer0) = sc.layers.first() else {
                        continue;
                    };
                    let layer1 = sc.layers.get(1);

                    if !found_surface
                        && layer0.is_all_skip()
                        && layer1.map(|l| l.is_all_air()).unwrap_or(true)
                    {
                        continue;
                    }

                    let base_y = (*sc_y as i32) * 16;
                    for ly in (0..16).rev() {
                        let world_y = base_y + ly as i32;
                        if world_y > ceiling_y {
                            continue;
                        }
                        let Some(b0) = layer0.block_at(x, ly, z) else {
                            continue;
                        };
                        let b1_water = layer1
                            .and_then(|l| l.block_at(x, ly, z))
                            .map(|b| b.is_water)
                            .unwrap_or(false);

                        if !found_surface {
                            if b0.is_water || b1_water {
                                if !in_water {
                                    in_water = true;
                                    top_block[col] = "minecraft:water".to_string();
                                    is_water[col] = true;
                                    surface_y[col] = world_y as i16;
                                }
                                w_depth = w_depth.saturating_add(1);
                                if !b0.is_water && !b0.is_air && !b0.is_clutter {
                                    found_surface = true;
                                    water_depth[col] = w_depth;
                                    if !need_cave {
                                        break 'sc_loop;
                                    }
                                }
                            } else if !b0.is_air && !b0.is_clutter {
                                if in_water {
                                    water_depth[col] = w_depth;
                                    found_surface = true;
                                } else {
                                    top_block[col] = b0.name.clone();
                                    is_foliage[col] = b0.is_foliage;
                                    // Thin snow layers sit atop terrain without forming a real 1-block cliff
                                    surface_y[col] = if b0.is_snow_layer {
                                        (world_y - 1) as i16
                                    } else {
                                        world_y as i16
                                    };
                                    found_surface = true;
                                }
                                if !need_cave {
                                    break 'sc_loop;
                                }
                            }
                        } else {
                            if !b0.is_air && !b0.is_water && !b0.is_clutter {
                                saw_solid_below_surface = true;
                            } else if saw_solid_below_surface && (b0.is_air || b0.is_lava) {
                                cave_y[col] = world_y as i16;
                                break 'sc_loop;
                            }
                        }
                    }
                }

                if in_water && !found_surface {
                    water_depth[col] = w_depth;
                }
            }
        }

        Ok(Some(Self {
            cx,
            cz,
            dim,
            has_terrain: true,
            top_block,
            is_water,
            water_depth,
            is_foliage,
            surface_y,
            cave_y,
            biome_id: biome_data.surface_biomes,
        }))
    }

    fn decode_legacy_terrain(
        db: &LevelDb,
        cx: i32,
        cz: i32,
        dim: Dimension,
        data: &[u8],
    ) -> Self {
        let biome_data = decode_chunk_biomes(db, cx, cz, dim);
        let mut top_block = vec!["minecraft:air".to_string(); 256];
        let mut is_water = [false; 256];
        let mut water_depth = [0u8; 256];
        let mut is_foliage = [false; 256];
        let mut surface_y = [0i16; 256];
        let cave_y = [i16::MIN; 256];

        for z in 0..16 {
            for x in 0..16 {
                let col = z * 16 + x;
                for y in (0..128).rev() {
                    let id = data[(x << 11) | (z << 7) | y];
                    if id != 0 {
                        let name = legacy_numeric_block_name(id);
                        let bs = BlockState::from_name(name.into());
                        top_block[col] = bs.name;
                        is_water[col] = bs.is_water;
                        water_depth[col] = if bs.is_water { 6 } else { 0 };
                        is_foliage[col] = bs.is_foliage;
                        surface_y[col] = y as i16;
                        break;
                    }
                }
            }
        }

        Self {
            cx,
            cz,
            dim,
            has_terrain: true,
            top_block,
            is_water,
            water_depth,
            is_foliage,
            surface_y,
            cave_y,
            biome_id: biome_data.surface_biomes,
        }
    }
}

fn legacy_numeric_block_name(id: u8) -> &'static str {
    match id {
        0 => "minecraft:air",
        1 => "minecraft:stone",
        2 => "minecraft:grass_block",
        3 => "minecraft:dirt",
        4 => "minecraft:cobblestone",
        5 => "minecraft:oak_planks",
        7 => "minecraft:bedrock",
        8 | 9 => "minecraft:water",
        10 | 11 => "minecraft:lava",
        12 => "minecraft:sand",
        13 => "minecraft:gravel",
        14 => "minecraft:gold_ore",
        15 => "minecraft:iron_ore",
        16 => "minecraft:coal_ore",
        17 => "minecraft:oak_log",
        18 => "minecraft:oak_leaves",
        24 => "minecraft:sandstone",
        56 => "minecraft:diamond_ore",
        78 => "minecraft:snow_layer",
        79 => "minecraft:ice",
        80 => "minecraft:snow",
        87 => "minecraft:netherrack",
        88 => "minecraft:soul_sand",
        121 => "minecraft:end_stone",
        _ => "minecraft:stone",
    }
}
