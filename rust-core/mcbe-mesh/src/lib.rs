//! 3-Tier OpenGL ES 3.0 Voxel Mesher for MCBEdit.
//!
//! Builds compact GPU-ready vertex/index streams from either a live `WorldSession` chunk range
//! or a saved `.mcbclip` cross-world building bundle, supporting:
//! - Tier 0 (`ClayAo`): Solid matte voxel colors + 6-face directional shade + 4-level smooth Voxel AO.
//! - Tier 1 (`VanillaTextured`): Official 16x16 per-face Mojang terrain textures + directional shade + AO.
//! - Tier 2 (`FancyGeometry`): Non-cubic geometry (slabs, stairs, fences/walls, carpets/snow, cross-plants/torches,
//!   lowered water) + dual-pass opaque & translucent (water/glass/ice/slime/honey) meshes.

pub mod terrain_atlas_table;

use std::collections::HashMap;

use mcbe_render::palette::block_rgb;
use mcbe_world::chunk::DecodedSubChunk;
use mcbe_world::keys::{subchunk_key, Dimension};
use mcbe_world::transfer::ChunkClipBundle;
use mcbe_world::{Result, WorldError, WorldSession};

use crate::terrain_atlas_table::{
    lookup_block_faces, ATLAS_COLS, ATLAS_HEIGHT_PX, ATLAS_WIDTH_PX, CELL_PX, PAD_PX, TILE_PX,
};

const MESH_MAGIC: &[u8; 4] = b"MCBM";
const MAX_3D_CHUNKS: usize = 64; // Up to 8x8 chunks in 3D preview to keep phone RAM & FPS buttery smooth

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u32)]
pub enum RenderTier {
    /// Tier 0: Solid voxel colors + 4-level AO (ultra-fast clay architectural silhouette)
    ClayAo = 0,
    /// Tier 1: Official 16x16 per-face vanilla textures + 4-level AO
    VanillaTextured = 1,
    /// Tier 2: Non-cubic Minecraft shapes + dual-pass translucent water/glass/ice
    FancyGeometry = 2,
}

impl RenderTier {
    pub fn from_i32(v: i32) -> Self {
        match v {
            0 => Self::ClayAo,
            1 => Self::VanillaTextured,
            _ => Self::FancyGeometry,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum BlockShape {
    Air,
    FullCube,
    Slab,
    Stairs,
    ThinLayer, // carpets, snow_layer, pressure plates, trapdoors
    Fence,     // wooden/nether fences, iron bars, glass panes, chains
    Wall,      // stone/cobble/brick walls
    Cross,     // flowers, grass, saplings, torches, crops, vines
    Water,
}

#[derive(Debug, Clone)]
struct MeshBlockInfo {
    shape: BlockShape,
    rgb: (u8, u8, u8),
    /// `(top, bottom, side)` tile indices into `terrain_faces.png` (`0` = pure white)
    faces: (u16, u16, u16),
    has_vanilla_tex: bool,
    is_occluder: bool,
    is_translucent: bool,
    is_leaves: bool,
    is_clutter: bool,
    alpha: u8,
}

impl MeshBlockInfo {
    fn air() -> Self {
        Self {
            shape: BlockShape::Air,
            rgb: (0, 0, 0),
            faces: (0, 0, 0),
            has_vanilla_tex: false,
            is_occluder: false,
            is_translucent: false,
            is_leaves: false,
            is_clutter: false,
            alpha: 0,
        }
    }

    fn classify(raw_name: &str) -> Self {
        let short = raw_name.strip_prefix("minecraft:").unwrap_or(raw_name);
        if matches!(
            short,
            "air" | "cave_air" | "void_air" | "structure_void" | "barrier"
        ) || short.starts_with("light_block")
        {
            return Self::air();
        }

        let is_water = matches!(
            short,
            "water" | "flowing_water" | "bubble_column"
        );
        let is_leaves = short.ends_with("_leaves") || short == "leaves" || short == "leaves2";
        let is_glass = short == "glass"
            || short == "tinted_glass"
            || short.ends_with("_stained_glass")
            || short == "glass_pane"
            || short.ends_with("_stained_glass_pane");
        let is_ice = short == "ice" || short == "frosted_ice";
        let is_translucent =
            is_water || is_glass || is_ice || short == "slime" || short == "honey_block";

        let is_cross = matches!(
            short,
            "short_grass"
                | "tall_grass"
                | "tallgrass"
                | "fern"
                | "large_fern"
                | "deadbush"
                | "dead_bush"
                | "bush"
                | "firefly_bush"
                | "dandelion"
                | "poppy"
                | "blue_orchid"
                | "allium"
                | "azure_bluet"
                | "oxeye_daisy"
                | "cornflower"
                | "lily_of_the_valley"
                | "wither_rose"
                | "sunflower"
                | "lilac"
                | "rose_bush"
                | "peony"
                | "brown_mushroom"
                | "red_mushroom"
                | "crimson_fungus"
                | "warped_fungus"
                | "crimson_roots"
                | "warped_roots"
                | "sugar_cane"
                | "reeds"
                | "bamboo"
                | "kelp"
                | "seagrass"
                | "tall_seagrass"
                | "wheat"
                | "carrots"
                | "potatoes"
                | "beetroot"
                | "nether_wart"
                | "cobweb"
                | "web"
                | "vine"
                | "torch"
                | "wall_torch"
                | "soul_torch"
                | "redstone_torch"
                | "unlit_redstone_torch"
                | "copper_torch"
                | "lantern"
                | "soul_lantern"
                | "end_rod"
                | "lightning_rod"
                | "lever"
                | "redstone_wire"
                | "flower_pot"
                | "sweet_berry_bush"
                | "pointed_dripstone"
        ) || short.ends_with("_sapling")
            || short.ends_with("_tulip")
            || short.ends_with("_torch")
            || short.ends_with("_coral")
            || short.ends_with("_coral_fan")
            || short.ends_with("_rail")
            || short == "rail";

        let shape = if is_water {
            BlockShape::Water
        } else if is_cross {
            BlockShape::Cross
        } else if short.ends_with("_stairs") {
            BlockShape::Stairs
        } else if short.ends_with("_slab") && !short.starts_with("double_") && !short.contains("_double_") {
            BlockShape::Slab
        } else if short.ends_with("_carpet")
            || short == "snow_layer"
            || short.ends_with("_pressure_plate")
            || short.ends_with("_trapdoor")
            || short == "trapdoor"
            || short == "waterlily"
            || short == "lily_pad"
            || short == "leaf_litter"
            || short == "pink_petals"
            || short == "wildflowers"
        {
            BlockShape::ThinLayer
        } else if short.ends_with("_fence")
            || short.ends_with("_fence_gate")
            || short == "fence"
            || short == "nether_brick_fence"
            || short == "iron_bars"
            || short == "chain"
            || short == "glass_pane"
            || short.ends_with("_stained_glass_pane")
        {
            BlockShape::Fence
        } else if short.ends_with("_wall") || short == "cobblestone_wall" {
            BlockShape::Wall
        } else {
            BlockShape::FullCube
        };

        let is_occluder = shape == BlockShape::FullCube && !is_translucent && !is_leaves;
        let rgb = block_rgb(raw_name);
        let (faces, has_vanilla_tex) = match lookup_block_faces(short) {
            Some(f) => (f, true),
            None => ((0, 0, 0), false),
        };
        let alpha = if is_water {
            190
        } else if is_glass || is_ice {
            175
        } else if short == "slime" || short == "honey_block" {
            210
        } else {
            255
        };

        Self {
            shape,
            rgb,
            faces,
            has_vanilla_tex,
            is_occluder,
            is_translucent,
            is_leaves,
            is_clutter: is_cross,
            alpha,
        }
    }
}

/// Dense palette-indexed 3D voxel buffer for a cropped chunk volume.
struct VoxelVolume {
    width: usize,
    height: usize,
    depth: usize,
    base_y: i32,
    dim_min_y: i32,
    palette: Vec<MeshBlockInfo>,
    /// Index into `palette` in `(y * depth + z) * width + x` order for cache-friendly Y-slice sweeps.
    voxels: Vec<u16>,
}

impl VoxelVolume {
    #[inline]
    fn get_id(&self, x: i32, y: i32, z: i32) -> u16 {
        if x < 0
            || y < 0
            || z < 0
            || x >= self.width as i32
            || y >= self.height as i32
            || z >= self.depth as i32
        {
            return 0;
        }
        self.voxels[(y as usize * self.depth + z as usize) * self.width + x as usize]
    }

    #[inline]
    fn get(&self, x: i32, y: i32, z: i32) -> &MeshBlockInfo {
        &self.palette[self.get_id(x, y, z) as usize]
    }

    #[inline]
    fn is_occluder_at(&self, x: i32, y: i32, z: i32, tier: RenderTier) -> bool {
        let info = self.get(x, y, z);
        if info.shape == BlockShape::Air {
            return false;
        }
        match tier {
            RenderTier::ClayAo => !info.is_clutter && info.shape != BlockShape::Water,
            RenderTier::VanillaTextured => !info.is_clutter && info.is_occluder,
            RenderTier::FancyGeometry => info.is_occluder,
        }
    }
}

#[derive(Default)]
struct MeshBuf {
    /// Interleaved 24-byte vertices: `[x:f32, y:f32, z:f32, u:f32, v:f32, rgba:u32]`
    vertices: Vec<u8>,
    indices: Vec<u32>,
    vertex_count: u32,
}

impl MeshBuf {
    #[inline]
    fn push_vertex(&mut self, x: f32, y: f32, z: f32, u: f32, v: f32, rgba: u32) {
        self.vertices.extend_from_slice(&x.to_le_bytes());
        self.vertices.extend_from_slice(&y.to_le_bytes());
        self.vertices.extend_from_slice(&z.to_le_bytes());
        self.vertices.extend_from_slice(&u.to_le_bytes());
        self.vertices.extend_from_slice(&v.to_le_bytes());
        self.vertices.extend_from_slice(&rgba.to_le_bytes());
        self.vertex_count += 1;
    }

    #[inline]
    fn push_quad(
        &mut self,
        p: [[f32; 3]; 4],
        uv: [[f32; 2]; 4],
        rgba: [u32; 4],
        ao: [u8; 4],
    ) {
        let base = self.vertex_count;
        for i in 0..4 {
            self.push_vertex(p[i][0], p[i][1], p[i][2], uv[i][0], uv[i][1], rgba[i]);
        }
        // Flip diagonal when anisotropy avoids AO interpolation crease
        if ao[0] + ao[2] > ao[1] + ao[3] {
            self.indices
                .extend_from_slice(&[base, base + 1, base + 2, base, base + 2, base + 3]);
        } else {
            self.indices
                .extend_from_slice(&[base + 1, base + 2, base + 3, base + 1, base + 3, base]);
        }
    }
}

#[inline]
fn tile_uv_rect(tile_idx: u16) -> (f32, f32, f32, f32) {
    let col = (tile_idx as u32) % ATLAS_COLS;
    let row = (tile_idx as u32) / ATLAS_COLS;
    let x0 = (col as f32) * CELL_PX + PAD_PX;
    let y0 = (row as f32) * CELL_PX + PAD_PX;
    let u0 = (x0 + 0.05) / ATLAS_WIDTH_PX;
    let v0 = (y0 + 0.05) / ATLAS_HEIGHT_PX;
    let u1 = (x0 + TILE_PX - 0.05) / ATLAS_WIDTH_PX;
    let v1 = (y0 + TILE_PX - 0.05) / ATLAS_HEIGHT_PX;
    (u0, v0, u1, v1)
}

#[inline]
fn pack_rgba(r: u8, g: u8, b: u8, a: u8, shade: f32) -> u32 {
    let rr = ((r as f32 * shade).round() as i32).clamp(0, 255) as u32;
    let gg = ((g as f32 * shade).round() as i32).clamp(0, 255) as u32;
    let bb = ((b as f32 * shade).round() as i32).clamp(0, 255) as u32;
    let aa = a as u32;
    rr | (gg << 8) | (bb << 16) | (aa << 24)
}

#[inline]
fn ao_value(side1: bool, side2: bool, corner: bool) -> u8 {
    if side1 && side2 {
        0
    } else {
        3 - (side1 as u8) - (side2 as u8) - (corner as u8)
    }
}

#[inline]
fn ao_factor(level: u8) -> f32 {
    match level {
        0 => 0.54,
        1 => 0.70,
        2 => 0.85,
        _ => 1.00,
    }
}

/// Builds a compact binary 3D mesh directly from a live `WorldSession` chunk range.
pub fn build_world_region_mesh(
    session: &WorldSession,
    min_cx: i32,
    max_cx: i32,
    min_cz: i32,
    max_cz: i32,
    dim: Dimension,
    tier: RenderTier,
) -> Result<Vec<u8>> {
    let x0 = min_cx.min(max_cx);
    let x1 = min_cx.max(max_cx);
    let z0 = min_cz.min(max_cz);
    let z1 = min_cz.max(max_cz);
    let w_chunks = (x1 - x0 + 1) as usize;
    let d_chunks = (z1 - z0 + 1) as usize;
    if w_chunks == 0 || d_chunks == 0 || w_chunks * d_chunks > MAX_3D_CHUNKS {
        return Err(WorldError::InvalidOperation(format!(
            "3D 预览单次最多支持 {MAX_3D_CHUNKS} 个区块（建议 ≤ 8×8，当前 {w_chunks}×{d_chunks}）"
        )));
    }

    let min_sc = dim.min_subchunk_y();
    let max_sc = dim.max_subchunk_y().saturating_add(1);

    // Collect decoded subchunks from effective draft state
    let mut raw_subchunks: Vec<(usize, usize, i8, DecodedSubChunk)> = Vec::new();
    let mut occ_min_sy = i8::MAX;
    let mut occ_max_sy = i8::MIN;

    for cz in z0..=z1 {
        for cx in x0..=x1 {
            if session.is_chunk_pending_deleted(cx, cz, dim) {
                continue;
            }
            for sy in min_sc..=max_sc {
                if let Some(raw) = session.get_effective(&subchunk_key(cx, cz, dim, sy))? {
                    if let Ok(dec) = DecodedSubChunk::decode(&raw, sy) {
                        if let Some(l0) = dec.layers.first() {
                            if !l0.is_all_air() {
                                occ_min_sy = occ_min_sy.min(sy);
                                occ_max_sy = occ_max_sy.max(sy);
                                raw_subchunks.push(((cx - x0) as usize, (cz - z0) as usize, sy, dec));
                            }
                        }
                    }
                }
            }
        }
    }

    let vol = build_volume_from_subchunks(
        w_chunks * 16,
        d_chunks * 16,
        dim.min_y(),
        occ_min_sy,
        occ_max_sy,
        raw_subchunks,
    );
    Ok(mesh_volume(&vol, tier))
}

/// Builds a compact binary 3D mesh directly from a saved `.mcbclip` bundle (works across worlds!).
pub fn build_clip_mesh(bundle: &ChunkClipBundle, tier: RenderTier) -> Result<Vec<u8>> {
    let w_chunks = bundle.meta.width_chunks.max(1) as usize;
    let d_chunks = bundle.meta.depth_chunks.max(1) as usize;
    if w_chunks * d_chunks > MAX_3D_CHUNKS {
        return Err(WorldError::InvalidOperation(format!(
            "3D 预览单次最多支持 {MAX_3D_CHUNKS} 个区块（当前 {w_chunks}×{d_chunks}）"
        )));
    }

    let mut raw_subchunks: Vec<(usize, usize, i8, DecodedSubChunk)> = Vec::new();
    let mut occ_min_sy = i8::MAX;
    let mut occ_max_sy = i8::MIN;

    for c in &bundle.chunks {
        if c.dx < 0 || c.dz < 0 {
            continue;
        }
        let dx = c.dx as usize;
        let dz = c.dz as usize;
        if dx >= w_chunks || dz >= d_chunks {
            continue;
        }
        for (sy, raw) in &c.subchunks {
            if let Ok(dec) = DecodedSubChunk::decode(raw, *sy) {
                if let Some(l0) = dec.layers.first() {
                    if !l0.is_all_air() {
                        occ_min_sy = occ_min_sy.min(*sy);
                        occ_max_sy = occ_max_sy.max(*sy);
                        raw_subchunks.push((dx, dz, *sy, dec));
                    }
                }
            }
        }
    }

    let vol = build_volume_from_subchunks(
        w_chunks * 16,
        d_chunks * 16,
        bundle.meta.dim_min_y,
        occ_min_sy,
        occ_max_sy,
        raw_subchunks,
    );
    Ok(mesh_volume(&vol, tier))
}

fn build_volume_from_subchunks(
    width: usize,
    depth: usize,
    dim_min_y: i32,
    occ_min_sy: i8,
    occ_max_sy: i8,
    raw_subchunks: Vec<(usize, usize, i8, DecodedSubChunk)>,
) -> VoxelVolume {
    if raw_subchunks.is_empty() || occ_min_sy > occ_max_sy {
        return VoxelVolume {
            width,
            height: 1,
            depth,
            base_y: 64,
            dim_min_y,
            palette: vec![MeshBlockInfo::air()],
            voxels: vec![0u16; width * depth],
        };
    }

    let base_y = (occ_min_sy as i32) * 16;
    let height = ((occ_max_sy as i32 - occ_min_sy as i32 + 1) * 16) as usize;

    let mut palette = vec![MeshBlockInfo::air()];
    let mut name_to_id: HashMap<String, u16> = HashMap::new();
    let mut voxels = vec![0u16; width * height * depth];

    for (dx, dz, sy, dec) in raw_subchunks {
        let Some(l0) = dec.layers.first() else {
            continue;
        };
        let sc_base_y = ((sy as i32) * 16 - base_y) as usize;
        let sc_base_x = dx * 16;
        let sc_base_z = dz * 16;

        // Pre-map this subchunk's palette to global volume palette IDs
        let local_map: Vec<u16> = l0
            .palette
            .iter()
            .map(|bs| {
                if bs.is_air {
                    return 0u16;
                }
                if let Some(&id) = name_to_id.get(&bs.name) {
                    id
                } else {
                    let info = MeshBlockInfo::classify(&bs.name);
                    if info.shape == BlockShape::Air {
                        0u16
                    } else {
                        let id = palette.len() as u16;
                        palette.push(info);
                        name_to_id.insert(bs.name.clone(), id);
                        id
                    }
                }
            })
            .collect();

        for lx in 0..16usize {
            let vx = sc_base_x + lx;
            for lz in 0..16usize {
                let vz = sc_base_z + lz;
                let col_base = (lx << 8) | (lz << 4);
                for ly in 0..16usize {
                    let p_idx = l0.indices[col_base | ly] as usize;
                    let gid = *local_map.get(p_idx).unwrap_or(&0);
                    if gid != 0 {
                        let vy = sc_base_y + ly;
                        voxels[(vy * depth + vz) * width + vx] = gid;
                    }
                }
            }
        }
    }

    VoxelVolume {
        width,
        height,
        depth,
        base_y,
        dim_min_y,
        palette,
        voxels,
    }
}

fn mesh_volume(vol: &VoxelVolume, tier: RenderTier) -> Vec<u8> {
    let mut opaque = MeshBuf::default();
    let mut translucent = MeshBuf::default();

    let mut min_x = i32::MAX;
    let mut max_x = i32::MIN;
    let mut min_y = i32::MAX;
    let mut max_y = i32::MIN;
    let mut min_z = i32::MAX;
    let mut max_z = i32::MIN;
    let mut total_blocks = 0u32;

    for vy in 0..vol.height as i32 {
        let wy = vol.base_y + vy;
        for vz in 0..vol.depth as i32 {
            for vx in 0..vol.width as i32 {
                let id = vol.get_id(vx, vy, vz);
                if id == 0 {
                    continue;
                }
                let info = &vol.palette[id as usize];
                if info.shape == BlockShape::Air {
                    continue;
                }
                // In Tier 0/1 skip tiny non-solid surface plants/torches for super-clean silhouette
                if tier != RenderTier::FancyGeometry && info.is_clutter {
                    continue;
                }

                total_blocks += 1;
                min_x = min_x.min(vx);
                max_x = max_x.max(vx);
                min_y = min_y.min(wy);
                max_y = max_y.max(wy);
                min_z = min_z.min(vz);
                max_z = max_z.max(vz);

                let (base_r, base_g, base_b) = match tier {
                    RenderTier::ClayAo => info.rgb,
                    RenderTier::VanillaTextured | RenderTier::FancyGeometry => {
                        if info.has_vanilla_tex {
                            (255, 255, 255)
                        } else {
                            info.rgb
                        }
                    }
                };
                let faces = match tier {
                    RenderTier::ClayAo => (0u16, 0u16, 0u16),
                    RenderTier::VanillaTextured | RenderTier::FancyGeometry => info.faces,
                };
                let alpha = if tier == RenderTier::FancyGeometry {
                    info.alpha
                } else {
                    255
                };
                let target_buf = if tier == RenderTier::FancyGeometry && info.is_translucent {
                    &mut translucent
                } else {
                    &mut opaque
                };

                if tier == RenderTier::FancyGeometry {
                    match info.shape {
                        BlockShape::Cross => {
                            emit_cross_quads(
                                target_buf,
                                vx as f32,
                                wy as f32,
                                vz as f32,
                                faces.2,
                                (base_r, base_g, base_b),
                            );
                            continue;
                        }
                        BlockShape::Slab => {
                            emit_box(
                                target_buf,
                                vx as f32,
                                wy as f32,
                                vz as f32,
                                [0.0, 0.0, 0.0],
                                [1.0, 0.5, 1.0],
                                faces,
                                (base_r, base_g, base_b),
                                alpha,
                            );
                            continue;
                        }
                        BlockShape::Stairs => {
                            emit_box(
                                target_buf,
                                vx as f32,
                                wy as f32,
                                vz as f32,
                                [0.0, 0.0, 0.0],
                                [1.0, 0.5, 1.0],
                                faces,
                                (base_r, base_g, base_b),
                                alpha,
                            );
                            emit_box(
                                target_buf,
                                vx as f32,
                                wy as f32,
                                vz as f32,
                                [0.0, 0.5, 0.0],
                                [1.0, 1.0, 0.5],
                                faces,
                                (base_r, base_g, base_b),
                                alpha,
                            );
                            continue;
                        }
                        BlockShape::ThinLayer => {
                            emit_box(
                                target_buf,
                                vx as f32,
                                wy as f32,
                                vz as f32,
                                [0.0, 0.0, 0.0],
                                [1.0, 0.125, 1.0],
                                faces,
                                (base_r, base_g, base_b),
                                alpha,
                            );
                            continue;
                        }
                        BlockShape::Fence | BlockShape::Wall => {
                            let half = if info.shape == BlockShape::Wall { 0.25 } else { 0.125 };
                            emit_box(
                                target_buf,
                                vx as f32,
                                wy as f32,
                                vz as f32,
                                [0.5 - half, 0.0, 0.5 - half],
                                [0.5 + half, 1.0, 0.5 + half],
                                faces,
                                (base_r, base_g, base_b),
                                alpha,
                            );
                            // Auto-connect fence/wall arms toward solid or fence/wall neighbors
                            let arm_h = if info.shape == BlockShape::Wall { 0.82 } else { 0.78 };
                            let arm_w = half * 0.75;
                            let connects = |nx: i32, nz: i32| {
                                let nb = vol.get(nx, vy, nz);
                                nb.is_occluder
                                    || nb.shape == BlockShape::Fence
                                    || nb.shape == BlockShape::Wall
                            };
                            if connects(vx + 1, vz) {
                                emit_box(
                                    target_buf,
                                    vx as f32,
                                    wy as f32,
                                    vz as f32,
                                    [0.5, 0.22, 0.5 - arm_w],
                                    [1.0, arm_h, 0.5 + arm_w],
                                    faces,
                                    (base_r, base_g, base_b),
                                    alpha,
                                );
                            }
                            if connects(vx - 1, vz) {
                                emit_box(
                                    target_buf,
                                    vx as f32,
                                    wy as f32,
                                    vz as f32,
                                    [0.0, 0.22, 0.5 - arm_w],
                                    [0.5, arm_h, 0.5 + arm_w],
                                    faces,
                                    (base_r, base_g, base_b),
                                    alpha,
                                );
                            }
                            if connects(vx, vz + 1) {
                                emit_box(
                                    target_buf,
                                    vx as f32,
                                    wy as f32,
                                    vz as f32,
                                    [0.5 - arm_w, 0.22, 0.5],
                                    [0.5 + arm_w, arm_h, 1.0],
                                    faces,
                                    (base_r, base_g, base_b),
                                    alpha,
                                );
                            }
                            if connects(vx, vz - 1) {
                                emit_box(
                                    target_buf,
                                    vx as f32,
                                    wy as f32,
                                    vz as f32,
                                    [0.5 - arm_w, 0.22, 0.0],
                                    [0.5 + arm_w, arm_h, 0.5],
                                    faces,
                                    (base_r, base_g, base_b),
                                    alpha,
                                );
                            }
                            continue;
                        }
                        BlockShape::Water => {
                            let above_water = vol.get(vx, vy + 1, vz).shape == BlockShape::Water;
                            let top_h = if above_water { 1.0 } else { 0.875 };
                            emit_culled_cube(
                                vol,
                                target_buf,
                                tier,
                                vx,
                                vy,
                                vz,
                                wy as f32,
                                top_h,
                                id,
                                info,
                                faces,
                                (base_r, base_g, base_b),
                                alpha,
                            );
                            continue;
                        }
                        _ => {}
                    }
                }

                // Standard culled voxel cube with smooth 4-level vertex AO
                emit_culled_cube(
                    vol,
                    target_buf,
                    tier,
                    vx,
                    vy,
                    vz,
                    wy as f32,
                    1.0,
                    id,
                    info,
                    faces,
                    (base_r, base_g, base_b),
                    alpha,
                );
            }
        }
    }

    if total_blocks == 0 {
        min_x = 0;
        max_x = (vol.width as i32 - 1).max(0);
        min_y = vol.base_y;
        max_y = vol.base_y;
        min_z = 0;
        max_z = (vol.depth as i32 - 1).max(0);
    }

    // Serialize compact binary payload: 64-byte header + opaque VB/IB + translucent VB/IB
    let total_bytes = 64
        + opaque.vertices.len()
        + opaque.indices.len() * 4
        + translucent.vertices.len()
        + translucent.indices.len() * 4;
    let mut out = Vec::with_capacity(total_bytes);
    out.extend_from_slice(MESH_MAGIC);
    out.extend_from_slice(&(vol.width as i32).to_le_bytes());
    out.extend_from_slice(&(vol.depth as i32).to_le_bytes());
    out.extend_from_slice(&min_y.to_le_bytes());
    out.extend_from_slice(&max_y.to_le_bytes());
    out.extend_from_slice(&min_x.to_le_bytes());
    out.extend_from_slice(&max_x.to_le_bytes());
    out.extend_from_slice(&min_z.to_le_bytes());
    out.extend_from_slice(&max_z.to_le_bytes());
    out.extend_from_slice(&opaque.vertex_count.to_le_bytes());
    out.extend_from_slice(&(opaque.indices.len() as u32).to_le_bytes());
    out.extend_from_slice(&translucent.vertex_count.to_le_bytes());
    out.extend_from_slice(&(translucent.indices.len() as u32).to_le_bytes());
    out.extend_from_slice(&(tier as u32).to_le_bytes());
    out.extend_from_slice(&total_blocks.to_le_bytes());
    out.extend_from_slice(&vol.dim_min_y.to_le_bytes());

    out.extend_from_slice(&opaque.vertices);
    for &idx in &opaque.indices {
        out.extend_from_slice(&idx.to_le_bytes());
    }
    out.extend_from_slice(&translucent.vertices);
    for &idx in &translucent.indices {
        out.extend_from_slice(&idx.to_le_bytes());
    }
    out
}

#[allow(clippy::too_many_arguments)]
fn emit_culled_cube(
    vol: &VoxelVolume,
    buf: &mut MeshBuf,
    tier: RenderTier,
    vx: i32,
    vy: i32,
    vz: i32,
    wy: f32,
    top_h: f32,
    self_id: u16,
    self_info: &MeshBlockInfo,
    faces: (u16, u16, u16),
    rgb: (u8, u8, u8),
    alpha: u8,
) {
    let should_draw_face = |nx: i32, ny: i32, nz: i32| -> bool {
        let nb_id = vol.get_id(nx, ny, nz);
        if nb_id == 0 {
            return true;
        }
        let nb = &vol.palette[nb_id as usize];
        if self_info.is_translucent && tier == RenderTier::FancyGeometry {
            // Cull internal faces between identical translucent blocks (water-water, glass-glass)
            if nb_id == self_id || (self_info.shape == BlockShape::Water && nb.shape == BlockShape::Water) {
                return false;
            }
            return !nb.is_occluder;
        }
        if self_info.is_leaves && tier == RenderTier::FancyGeometry {
            // Always show leaf exterior unless buried by solid occluder
            return !nb.is_occluder;
        }
        !vol.is_occluder_at(nx, ny, nz, tier)
    };

    let x0 = vx as f32;
    let x1 = x0 + 1.0;
    let y0 = wy;
    let y1 = wy + top_h;
    let z0 = vz as f32;
    let z1 = z0 + 1.0;

    // 1. +Y Top face (brightness 1.00)
    if should_draw_face(vx, vy + 1, vz) {
        let (u0, v0, u1, v1) = tile_uv_rect(faces.0);
        let occ = |dx: i32, dz: i32| vol.is_occluder_at(vx + dx, vy + 1, vz + dz, tier);
        let a0 = ao_value(occ(-1, 0), occ(0, -1), occ(-1, -1)); // (x0, z0)
        let a1 = ao_value(occ(-1, 0), occ(0, 1), occ(-1, 1));   // (x0, z1)
        let a2 = ao_value(occ(1, 0), occ(0, 1), occ(1, 1));     // (x1, z1)
        let a3 = ao_value(occ(1, 0), occ(0, -1), occ(1, -1));   // (x1, z0)
        let cols = [
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 1.00 * ao_factor(a0)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 1.00 * ao_factor(a1)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 1.00 * ao_factor(a2)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 1.00 * ao_factor(a3)),
        ];
        buf.push_quad(
            [[x0, y1, z0], [x0, y1, z1], [x1, y1, z1], [x1, y1, z0]],
            [[u0, v0], [u0, v1], [u1, v1], [u1, v0]],
            cols,
            [a0, a1, a2, a3],
        );
    }

    // 2. -Y Bottom face (brightness 0.58)
    if should_draw_face(vx, vy - 1, vz) {
        let (u0, v0, u1, v1) = tile_uv_rect(faces.1);
        let occ = |dx: i32, dz: i32| vol.is_occluder_at(vx + dx, vy - 1, vz + dz, tier);
        let a0 = ao_value(occ(-1, 0), occ(0, 1), occ(-1, 1));
        let a1 = ao_value(occ(-1, 0), occ(0, -1), occ(-1, -1));
        let a2 = ao_value(occ(1, 0), occ(0, -1), occ(1, -1));
        let a3 = ao_value(occ(1, 0), occ(0, 1), occ(1, 1));
        let cols = [
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.58 * ao_factor(a0)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.58 * ao_factor(a1)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.58 * ao_factor(a2)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.58 * ao_factor(a3)),
        ];
        buf.push_quad(
            [[x0, y0, z1], [x0, y0, z0], [x1, y0, z0], [x1, y0, z1]],
            [[u0, v0], [u0, v1], [u1, v1], [u1, v0]],
            cols,
            [a0, a1, a2, a3],
        );
    }

    // 3. +Z South face (brightness 0.86)
    if should_draw_face(vx, vy, vz + 1) {
        let (u0, v0, u1, v1) = tile_uv_rect(faces.2);
        let occ = |dx: i32, dy: i32| vol.is_occluder_at(vx + dx, vy + dy, vz + 1, tier);
        let a0 = ao_value(occ(-1, 0), occ(0, 1), occ(-1, 1));   // (x0, y1)
        let a1 = ao_value(occ(-1, 0), occ(0, -1), occ(-1, -1)); // (x0, y0)
        let a2 = ao_value(occ(1, 0), occ(0, -1), occ(1, -1));   // (x1, y0)
        let a3 = ao_value(occ(1, 0), occ(0, 1), occ(1, 1));     // (x1, y1)
        let cols = [
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.86 * ao_factor(a0)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.86 * ao_factor(a1)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.86 * ao_factor(a2)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.86 * ao_factor(a3)),
        ];
        buf.push_quad(
            [[x0, y1, z1], [x0, y0, z1], [x1, y0, z1], [x1, y1, z1]],
            [[u0, v0], [u0, v1], [u1, v1], [u1, v0]],
            cols,
            [a0, a1, a2, a3],
        );
    }

    // 4. -Z North face (brightness 0.86)
    if should_draw_face(vx, vy, vz - 1) {
        let (u0, v0, u1, v1) = tile_uv_rect(faces.2);
        let occ = |dx: i32, dy: i32| vol.is_occluder_at(vx + dx, vy + dy, vz - 1, tier);
        let a0 = ao_value(occ(1, 0), occ(0, 1), occ(1, 1));     // (x1, y1)
        let a1 = ao_value(occ(1, 0), occ(0, -1), occ(1, -1));   // (x1, y0)
        let a2 = ao_value(occ(-1, 0), occ(0, -1), occ(-1, -1)); // (x0, y0)
        let a3 = ao_value(occ(-1, 0), occ(0, 1), occ(-1, 1));   // (x0, y1)
        let cols = [
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.86 * ao_factor(a0)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.86 * ao_factor(a1)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.86 * ao_factor(a2)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.86 * ao_factor(a3)),
        ];
        buf.push_quad(
            [[x1, y1, z0], [x1, y0, z0], [x0, y0, z0], [x0, y1, z0]],
            [[u0, v0], [u0, v1], [u1, v1], [u1, v0]],
            cols,
            [a0, a1, a2, a3],
        );
    }

    // 5. +X East face (brightness 0.74)
    if should_draw_face(vx + 1, vy, vz) {
        let (u0, v0, u1, v1) = tile_uv_rect(faces.2);
        let occ = |dy: i32, dz: i32| vol.is_occluder_at(vx + 1, vy + dy, vz + dz, tier);
        let a0 = ao_value(occ(0, 1), occ(1, 0), occ(1, 1));     // (y1, z1)
        let a1 = ao_value(occ(0, 1), occ(-1, 0), occ(-1, 1));   // (y0, z1)
        let a2 = ao_value(occ(0, -1), occ(-1, 0), occ(-1, -1)); // (y0, z0)
        let a3 = ao_value(occ(0, -1), occ(1, 0), occ(1, -1));   // (y1, z0)
        let cols = [
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.74 * ao_factor(a0)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.74 * ao_factor(a1)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.74 * ao_factor(a2)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.74 * ao_factor(a3)),
        ];
        buf.push_quad(
            [[x1, y1, z1], [x1, y0, z1], [x1, y0, z0], [x1, y1, z0]],
            [[u0, v0], [u0, v1], [u1, v1], [u1, v0]],
            cols,
            [a0, a1, a2, a3],
        );
    }

    // 6. -X West face (brightness 0.74)
    if should_draw_face(vx - 1, vy, vz) {
        let (u0, v0, u1, v1) = tile_uv_rect(faces.2);
        let occ = |dy: i32, dz: i32| vol.is_occluder_at(vx - 1, vy + dy, vz + dz, tier);
        let a0 = ao_value(occ(0, -1), occ(1, 0), occ(1, -1));   // (y1, z0)
        let a1 = ao_value(occ(0, -1), occ(-1, 0), occ(-1, -1)); // (y0, z0)
        let a2 = ao_value(occ(0, 1), occ(-1, 0), occ(-1, 1));   // (y0, z1)
        let a3 = ao_value(occ(0, 1), occ(1, 0), occ(1, 1));     // (y1, z1)
        let cols = [
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.74 * ao_factor(a0)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.74 * ao_factor(a1)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.74 * ao_factor(a2)),
            pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.74 * ao_factor(a3)),
        ];
        buf.push_quad(
            [[x0, y1, z0], [x0, y0, z0], [x0, y0, z1], [x0, y1, z1]],
            [[u0, v0], [u0, v1], [u1, v1], [u1, v0]],
            cols,
            [a0, a1, a2, a3],
        );
    }
}

#[allow(clippy::too_many_arguments)]
fn emit_box(
    buf: &mut MeshBuf,
    bx: f32,
    by: f32,
    bz: f32,
    min: [f32; 3],
    max: [f32; 3],
    faces: (u16, u16, u16),
    rgb: (u8, u8, u8),
    alpha: u8,
) {
    let x0 = bx + min[0];
    let y0 = by + min[1];
    let z0 = bz + min[2];
    let x1 = bx + max[0];
    let y1 = by + max[1];
    let z1 = bz + max[2];
    let ao = [3u8; 4];

    let (tu0, tv0, tu1, tv1) = tile_uv_rect(faces.0);
    let c_top = [pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 1.00); 4];
    buf.push_quad(
        [[x0, y1, z0], [x0, y1, z1], [x1, y1, z1], [x1, y1, z0]],
        [[tu0, tv0], [tu0, tv1], [tu1, tv1], [tu1, tv0]],
        c_top,
        ao,
    );

    let (bu0, bv0, bu1, bv1) = tile_uv_rect(faces.1);
    let c_bot = [pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.58); 4];
    buf.push_quad(
        [[x0, y0, z1], [x0, y0, z0], [x1, y0, z0], [x1, y0, z1]],
        [[bu0, bv0], [bu0, bv1], [bu1, bv1], [bu1, bv0]],
        c_bot,
        ao,
    );

    let (su0, sv0, su1, sv1) = tile_uv_rect(faces.2);
    let sv_bot = sv0 + (sv1 - sv0) * (max[1] - min[1]).clamp(0.125, 1.0);
    let c_ns = [pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.86); 4];
    let c_ew = [pack_rgba(rgb.0, rgb.1, rgb.2, alpha, 0.74); 4];

    // +Z
    buf.push_quad(
        [[x0, y1, z1], [x0, y0, z1], [x1, y0, z1], [x1, y1, z1]],
        [[su0, sv0], [su0, sv_bot], [su1, sv_bot], [su1, sv0]],
        c_ns,
        ao,
    );
    // -Z
    buf.push_quad(
        [[x1, y1, z0], [x1, y0, z0], [x0, y0, z0], [x0, y1, z0]],
        [[su0, sv0], [su0, sv_bot], [su1, sv_bot], [su1, sv0]],
        c_ns,
        ao,
    );
    // +X
    buf.push_quad(
        [[x1, y1, z1], [x1, y0, z1], [x1, y0, z0], [x1, y1, z0]],
        [[su0, sv0], [su0, sv_bot], [su1, sv_bot], [su1, sv0]],
        c_ew,
        ao,
    );
    // -X
    buf.push_quad(
        [[x0, y1, z0], [x0, y0, z0], [x0, y0, z1], [x0, y1, z1]],
        [[su0, sv0], [su0, sv_bot], [su1, sv_bot], [su1, sv0]],
        c_ew,
        ao,
    );
}

fn emit_cross_quads(
    buf: &mut MeshBuf,
    bx: f32,
    by: f32,
    bz: f32,
    tile_idx: u16,
    rgb: (u8, u8, u8),
) {
    let (u0, v0, u1, v1) = tile_uv_rect(tile_idx);
    let c = [pack_rgba(rgb.0, rgb.1, rgb.2, 255, 0.94); 4];
    let ao = [3u8; 4];
    let a = 0.15;
    let b = 0.85;
    // Diagonal 1 (both winding sides so visible from any orbit angle)
    buf.push_quad(
        [
            [bx + a, by + 1.0, bz + a],
            [bx + a, by, bz + a],
            [bx + b, by, bz + b],
            [bx + b, by + 1.0, bz + b],
        ],
        [[u0, v0], [u0, v1], [u1, v1], [u1, v0]],
        c,
        ao,
    );
    buf.push_quad(
        [
            [bx + b, by + 1.0, bz + b],
            [bx + b, by, bz + b],
            [bx + a, by, bz + a],
            [bx + a, by + 1.0, bz + a],
        ],
        [[u0, v0], [u0, v1], [u1, v1], [u1, v0]],
        c,
        ao,
    );
    // Diagonal 2 (both winding sides)
    buf.push_quad(
        [
            [bx + a, by + 1.0, bz + b],
            [bx + a, by, bz + b],
            [bx + b, by, bz + a],
            [bx + b, by + 1.0, bz + a],
        ],
        [[u0, v0], [u0, v1], [u1, v1], [u1, v0]],
        c,
        ao,
    );
    buf.push_quad(
        [
            [bx + b, by + 1.0, bz + a],
            [bx + b, by, bz + a],
            [bx + a, by, bz + b],
            [bx + a, by + 1.0, bz + b],
        ],
        [[u0, v0], [u0, v1], [u1, v1], [u1, v0]],
        c,
        ao,
    );
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    #[test]
    fn builds_all_three_render_tiers_from_demo_world() {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let dir = std::env::temp_dir().join(format!("mcbe_mesh_test_{nanos}"));
        WorldSession::create_demo_world(&dir).unwrap();
        let session = WorldSession::open(&dir).unwrap();

        for tier in [
            RenderTier::ClayAo,
            RenderTier::VanillaTextured,
            RenderTier::FancyGeometry,
        ] {
            // Chunks (0..=2, 0..=2) include Plains grass + Ocean water + Stone/Deepslate
            let blob = build_world_region_mesh(&session, 0, 2, 0, 2, Dimension::Overworld, tier).unwrap();
            assert!(blob.len() > 64);
            assert_eq!(&blob[0..4], b"MCBM");
            let w = i32::from_le_bytes(blob[4..8].try_into().unwrap());
            let d = i32::from_le_bytes(blob[8..12].try_into().unwrap());
            let op_v = u32::from_le_bytes(blob[36..40].try_into().unwrap());
            let op_i = u32::from_le_bytes(blob[40..44].try_into().unwrap());
            let tr_v = u32::from_le_bytes(blob[44..48].try_into().unwrap());
            let tr_i = u32::from_le_bytes(blob[48..52].try_into().unwrap());
            assert_eq!(w, 48);
            assert_eq!(d, 48);
            assert!(op_v > 100 && op_i > 100);
            if tier == RenderTier::FancyGeometry {
                assert!(tr_v > 0 && tr_i > 0, "Tier 2 must separate water into translucent pass");
            } else {
                assert_eq!(tr_v, 0);
            }
            let expected_len = 64 + (op_v as usize) * 24 + (op_i as usize) * 4 + (tr_v as usize) * 24 + (tr_i as usize) * 4;
            assert_eq!(blob.len(), expected_len);
        }

        let _ = fs::remove_dir_all(&dir);
    }
}
