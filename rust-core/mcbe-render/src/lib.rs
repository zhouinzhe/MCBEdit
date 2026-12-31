pub mod palette;
pub mod slime;

use std::collections::HashSet;
use std::num::NonZeroUsize;
use std::sync::Mutex;

use lru::LruCache;
use mcbe_cubiomes::BiomeGenerator;
use mcbe_leveldb::LevelDb;
use mcbe_world::chunk::ChunkSurfaceSummary;
use mcbe_world::Dimension;
use rayon::prelude::*;
use serde::{Deserialize, Serialize};

/// Every rendered tile is fixed at 128x128 ARGB8888 pixels (64 KB) across all LOD levels.
pub const TILE_SIZE_PX: usize = 128;

/// Adaptive Level-of-Detail tile pyramid:
/// - LOD 0: 8x8 chunks (128x128 blocks) rendered at exact 1x1 px/block (authentic crisp pixel per block)
/// - LOD 1: 16x16 chunks (256x256 blocks) sampled at stride 2 (fast mid-zoom overview)
/// - LOD 2: 32x32 chunks (512x512 blocks) sampled at stride 4 (ultra-fast macro overview)
pub fn lod_chunks_per_tile(lod: u8) -> i32 {
    match lod {
        0 => 8,
        1 => 16,
        _ => 32,
    }
}

pub fn lod_blocks_per_tile(lod: u8) -> i32 {
    lod_chunks_per_tile(lod) * 16
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum RenderLayer {
    Surface,
    Cave,
    Biome,
    Heightmap,
}

impl RenderLayer {
    pub fn from_str_name(s: &str) -> Self {
        match s {
            "cave" => Self::Cave,
            "biome" => Self::Biome,
            "heightmap" => Self::Heightmap,
            _ => Self::Surface,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct RenderOptions {
    pub layer: RenderLayer,
    pub show_slime_chunks: bool,
    pub show_chunk_grid: bool,
    /// When enabled, ungenerated chunks seamlessly display ChunkBase-style offline `cubiomes`
    /// predicted biome maps underneath explored real terrain.
    #[serde(default)]
    pub show_seed_biomes: bool,
}

impl Default for RenderOptions {
    fn default() -> Self {
        Self {
            layer: RenderLayer::Surface,
            show_slime_chunks: false,
            show_chunk_grid: false,
            show_seed_biomes: false,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
struct TileCacheKey {
    tile_x: i32,
    tile_z: i32,
    lod: u8,
    dim: Dimension,
    opts: RenderOptions,
}

/// Multithreaded adaptive-LOD tile renderer with bounded LRU cache.
pub struct TileRenderer {
    cache: Mutex<LruCache<TileCacheKey, Vec<u32>>>,
}

impl TileRenderer {
    pub fn new(max_cached_tiles: usize) -> Self {
        let cap = NonZeroUsize::new(max_cached_tiles.max(32)).unwrap();
        Self {
            cache: Mutex::new(LruCache::new(cap)),
        }
    }

    pub fn clear_cache(&self) {
        if let Ok(mut guard) = self.cache.lock() {
            guard.clear();
        }
    }

    pub fn invalidate_chunk(&self, cx: i32, cz: i32, dim: Dimension) {
        if let Ok(mut guard) = self.cache.lock() {
            let keys_to_remove: Vec<TileCacheKey> = guard
                .iter()
                .filter(|(k, _)| {
                    if k.dim != dim {
                        return false;
                    }
                    let span = lod_chunks_per_tile(k.lod);
                    cx.div_euclid(span) == k.tile_x && cz.div_euclid(span) == k.tile_z
                })
                .map(|(k, _)| *k)
                .collect();
            for k in keys_to_remove {
                guard.pop(&k);
            }
        }
    }

    /// Renders (or returns cached) 128x128 ARGB8888 pixel buffer at the requested `lod` (0..=2).
    /// Uses `generated_chunks` pre-index when provided to skip empty chunks in O(1) without touching LevelDB.
    /// When `opts.show_seed_biomes` is true and `seed_biome_gen` is provided, ungenerated chunks render
    /// crisp offline `cubiomes` predicted biome maps seamlessly around explored terrain.
    #[allow(clippy::too_many_arguments)]
    pub fn render_tile_lod(
        &self,
        db: &LevelDb,
        generated_chunks: Option<&HashSet<(i32, i32)>>,
        seed_biome_gen: Option<&BiomeGenerator>,
        tile_x: i32,
        tile_z: i32,
        lod: u8,
        dim: Dimension,
        opts: RenderOptions,
    ) -> mcbe_world::Result<Vec<u32>> {
        self.render_tile_lod_with_overlay(
            db,
            None,
            generated_chunks,
            seed_biome_gen,
            tile_x,
            tile_z,
            lod,
            dim,
            opts,
        )
    }

    #[allow(clippy::too_many_arguments)]
    pub fn render_tile_lod_with_overlay(
        &self,
        db: &LevelDb,
        pending_kv: Option<&std::collections::BTreeMap<Vec<u8>, Option<Vec<u8>>>>,
        generated_chunks: Option<&HashSet<(i32, i32)>>,
        seed_biome_gen: Option<&BiomeGenerator>,
        tile_x: i32,
        tile_z: i32,
        lod: u8,
        dim: Dimension,
        opts: RenderOptions,
    ) -> mcbe_world::Result<Vec<u32>> {
        let lod = lod.min(2);
        let cache_key = TileCacheKey {
            tile_x,
            tile_z,
            lod,
            dim,
            opts,
        };
        if let Ok(mut guard) = self.cache.lock() {
            if let Some(hit) = guard.get(&cache_key) {
                return Ok(hit.clone());
            }
        }

        let chunks_per_side = lod_chunks_per_tile(lod);
        let base_cx = tile_x * chunks_per_side;
        let base_cz = tile_z * chunks_per_side;
        let need_cave = opts.layer == RenderLayer::Cave;
        let sample_step: usize = match lod {
            0 => 1,
            1 => 2,
            _ => 4,
        };

        let coords: Vec<(i32, i32)> = (0..chunks_per_side)
            .flat_map(|dz| (0..chunks_per_side).map(move |dx| (dx, dz)))
            .collect();

        // Parallel chunk decode: isolate any single-chunk corruption so one broken chunk
        // never blanks an entire 64/256/1024-chunk tile!
        let summaries: Vec<Option<ChunkSurfaceSummary>> = coords
            .par_iter()
            .map(|&(dx, dz)| {
                let cx = base_cx + dx;
                let cz = base_cz + dz;
                if let Some(idx) = generated_chunks {
                    if !idx.contains(&(cx, cz)) {
                        return None;
                    }
                }
                match ChunkSurfaceSummary::decode_with_overlay(
                    db,
                    pending_kv,
                    cx,
                    cz,
                    dim,
                    sample_step,
                    need_cave,
                ) {
                    Ok(sum) => sum,
                    Err(_) => None,
                }
            })
            .collect();

        // Precompute batch offline biome grid ONLY if seed biome underlay is enabled AND this tile has ungenerated chunks
        let has_ungenerated = summaries.iter().any(|s| s.is_none());
        let seed_biome_grid = if opts.show_seed_biomes && has_ungenerated {
            seed_biome_gen.map(|gen| sample_tile_biome_grid(gen, base_cx, base_cz, lod))
        } else {
            None
        };

        let mut pixels = vec![0xFF12_161Eu32; TILE_SIZE_PX * TILE_SIZE_PX];
        let side_u = chunks_per_side as usize;
        let chunk_px = 16 / sample_step;

        for (i, summary_opt) in summaries.iter().enumerate() {
            let dx = (i as i32) % chunks_per_side;
            let dz = (i as i32) / chunks_per_side;
            let cx = base_cx + dx;
            let cz = base_cz + dz;
            let is_slime = opts.show_slime_chunks
                && dim == Dimension::Overworld
                && slime::is_slime_chunk(cx, cz);

            let px_x0 = (dx as usize) * chunk_px;
            let px_z0 = (dz as usize) * chunk_px;
            let draw_grid = opts.show_chunk_grid && lod <= 1;

            match summary_opt {
                None => {
                    if let Some((ref grid, grid_side, px_per_cell)) = seed_biome_grid {
                        fill_seed_biome_chunk(
                            &mut pixels,
                            px_x0,
                            px_z0,
                            chunk_px,
                            grid,
                            grid_side,
                            px_per_cell,
                            0.80,
                            is_slime,
                            draw_grid,
                        );
                    } else {
                        let base = ungenerated_checker(cx, cz);
                        fill_rect_chunk(
                            &mut pixels,
                            px_x0,
                            px_z0,
                            chunk_px,
                            base,
                            is_slime,
                            draw_grid,
                        );
                    }
                }
                Some(sum) => {
                    let north_c = if dz > 0 { summaries[i - side_u].as_ref() } else { None };
                    let west_c = if dx > 0 { summaries[i - 1].as_ref() } else { None };

                    for pz in 0..chunk_px {
                        let lz = pz * sample_step;
                        let row_off = (px_z0 + pz) * TILE_SIZE_PX + px_x0;
                        for px in 0..chunk_px {
                            let lx = px * sample_step;
                            let col = lz * 16 + lx;
                            let h = sum.surface_y[col];
                            let h_n = if pz > 0 {
                                sum.surface_y[(lz - sample_step) * 16 + lx]
                            } else if let Some(nc) = north_c {
                                nc.surface_y[(16 - sample_step) * 16 + lx]
                            } else {
                                h
                            };
                            let h_w = if px > 0 {
                                sum.surface_y[lz * 16 + (lx - sample_step)]
                            } else if let Some(wc) = west_c {
                                wc.surface_y[lz * 16 + (16 - sample_step)]
                            } else {
                                h
                            };

                            let rgb = compute_column_rgb(sum, col, dim, opts.layer, lod, h_n, h_w);
                            let mut color = rgb_to_argb(rgb);
                            if is_slime {
                                color = blend_argb(color, 0x522E_E85A);
                            }
                            if draw_grid && (px == 0 || pz == 0) {
                                color = blend_argb(color, 0x42FF_FFFF);
                            }
                            pixels[row_off + px] = color;
                        }
                    }
                }
            }
        }

        if let Ok(mut guard) = self.cache.lock() {
            guard.put(cache_key, pixels.clone());
        }
        Ok(pixels)
    }

    /// Convenience wrapper rendering at LOD 0 (exact 1:1 block = pixel, 8x8 chunks = 128x128 blocks).
    pub fn render_tile(
        &self,
        db: &LevelDb,
        tile_x: i32,
        tile_z: i32,
        dim: Dimension,
        opts: RenderOptions,
    ) -> Vec<u32> {
        self.render_tile_lod(db, None, None, tile_x, tile_z, 0, dim, opts)
            .unwrap_or_else(|_| vec![0xFF14_161Cu32; TILE_SIZE_PX * TILE_SIZE_PX])
    }
}

/// Renders a standalone full-brightness ChunkBase-style offline biome map tile (128x128 ARGB)
/// for any arbitrary seed without requiring an open LevelDB world.
///
/// Supports dyadic LOD 0..=6 so continent-scale Seed Map views render in <30 tiles total:
/// - LOD 0: 128 blocks/tile  (scale 4,   32x32 cells)
/// - LOD 1: 256 blocks/tile  (scale 4,   64x64 cells)
/// - LOD 2: 512 blocks/tile  (scale 16,  32x32 cells)
/// - LOD 3: 1024 blocks/tile (scale 16,  64x64 cells)
/// - LOD 4: 2048 blocks/tile (scale 32,  64x64 cells)
/// - LOD 5: 4096 blocks/tile (scale 64,  64x64 cells)
/// - LOD 6: 8192 blocks/tile (scale 128, 64x64 cells)
pub fn render_seed_biome_tile(
    gen: &BiomeGenerator,
    tile_x: i32,
    tile_z: i32,
    lod: u8,
    dim: Dimension,
    show_slime_chunks: bool,
    show_chunk_grid: bool,
) -> Vec<u32> {
    let lod = lod.min(6);
    let chunks_per_side: i32 = 8 << lod;
    let base_cx = tile_x.saturating_mul(chunks_per_side);
    let base_cz = tile_z.saturating_mul(chunks_per_side);

    let (grid, grid_side, px_per_cell) = sample_tile_biome_grid(gen, base_cx, base_cz, lod);
    let mut pixels = vec![0xFF12_161Eu32; TILE_SIZE_PX * TILE_SIZE_PX];

    if lod <= 2 {
        let chunk_px = TILE_SIZE_PX / (chunks_per_side as usize);
        let draw_grid = show_chunk_grid && lod <= 1;
        for dz in 0..chunks_per_side {
            for dx in 0..chunks_per_side {
                let cx = base_cx + dx;
                let cz = base_cz + dz;
                let is_slime = show_slime_chunks
                    && dim == Dimension::Overworld
                    && slime::is_slime_chunk(cx, cz);
                fill_seed_biome_chunk(
                    &mut pixels,
                    (dx as usize) * chunk_px,
                    (dz as usize) * chunk_px,
                    chunk_px,
                    &grid,
                    grid_side,
                    px_per_cell,
                    0.96,
                    is_slime,
                    draw_grid,
                );
            }
        }
    } else {
        // Wide-overview LOD 3..=6: fill entire 128x128 tile directly from the biome grid
        fill_seed_biome_chunk(
            &mut pixels,
            0,
            0,
            TILE_SIZE_PX,
            &grid,
            grid_side,
            px_per_cell,
            0.96,
            false,
            false,
        );
    }
    pixels
}

fn sample_tile_biome_grid(
    gen: &BiomeGenerator,
    base_cx: i32,
    base_cz: i32,
    lod: u8,
) -> (Vec<i32>, usize, usize) {
    let (scale, grid_side, px_per_cell): (i32, usize, usize) = match lod {
        0 => (4, 32, 4),
        1 => (4, 64, 2),
        2 => (16, 32, 4),
        3 => (16, 64, 2),
        4 => (32, 64, 2),
        5 => (64, 64, 2),
        _ => (128, 64, 2),
    };
    let start_x = (base_cx as i64 * 16).div_euclid(scale as i64) as i32;
    let start_z = (base_cz as i64 * 16).div_euclid(scale as i64) as i32;
    let grid = gen.gen_biomes_2d(scale, start_x, start_z, grid_side, grid_side, 16);
    (grid, grid_side, px_per_cell)
}

#[allow(clippy::too_many_arguments)]
fn fill_seed_biome_chunk(
    pixels: &mut [u32],
    px_x0: usize,
    px_z0: usize,
    chunk_px: usize,
    grid: &[i32],
    grid_side: usize,
    px_per_cell: usize,
    brightness: f32,
    is_slime: bool,
    show_grid: bool,
) {
    for oz in 0..chunk_px {
        let py = px_z0 + oz;
        let gz = (py / px_per_cell).min(grid_side - 1);
        let row = py * TILE_SIZE_PX + px_x0;
        let edge_z = (py % px_per_cell) == 0;
        for ox in 0..chunk_px {
            let px = px_x0 + ox;
            let gx = (px / px_per_cell).min(grid_side - 1);
            let bid = grid[gz * grid_side + gx];
            let mut rgb = palette::biome_map_rgb(bid);

            // Crisp ChunkBase-style subtle 1px biome boundary contour
            let edge_x = (px % px_per_cell) == 0;
            let border = (edge_x && gx > 0 && grid[gz * grid_side + (gx - 1)] != bid)
                || (edge_z && gz > 0 && grid[(gz - 1) * grid_side + gx] != bid);
            let factor = if border { brightness * 0.84 } else { brightness };
            rgb = scale_rgb(rgb, factor);

            let mut c = rgb_to_argb(rgb);
            if is_slime {
                c = blend_argb(c, 0x4C22_E050);
            }
            if show_grid && (ox == 0 || oz == 0) {
                c = blend_argb(c, 0x38FF_FFFF);
            }
            pixels[row + ox] = c;
        }
    }
}

#[inline]
fn ungenerated_checker(cx: i32, cz: i32) -> u32 {
    if ((cx + cz) & 1) == 0 {
        0xFF14_1821u32
    } else {
        0xFF19_1E29u32
    }
}

fn fill_rect_chunk(
    pixels: &mut [u32],
    px_x0: usize,
    px_z0: usize,
    size: usize,
    base: u32,
    is_slime: bool,
    show_grid: bool,
) {
    for oz in 0..size {
        let row = (px_z0 + oz) * TILE_SIZE_PX + px_x0;
        for ox in 0..size {
            let mut c = base;
            if is_slime {
                c = blend_argb(c, 0x4822_E050);
            }
            if show_grid && (ox == 0 || oz == 0) {
                c = blend_argb(c, 0x38FF_FFFF);
            }
            pixels[row + ox] = c;
        }
    }
}

#[inline]
fn compute_column_rgb(
    sum: &ChunkSurfaceSummary,
    col: usize,
    dim: Dimension,
    layer: RenderLayer,
    lod: u8,
    h_n: i16,
    h_w: i16,
) -> (u8, u8, u8) {
    match layer {
        RenderLayer::Surface => {
            let block_name = &sum.top_block[col];
            if block_name == "minecraft:air" || block_name == "air" {
                return (18, 22, 31);
            }
            let mut base_rgb = palette::block_rgb(block_name);
            if sum.is_water[col] {
                let d = sum.water_depth[col];
                if d <= 2 {
                    // Shallow turquoise shoreline accent
                    base_rgb = (
                        base_rgb.0.saturating_add(22),
                        base_rgb.1.saturating_add(36),
                        base_rgb.2.saturating_add(18),
                    );
                } else {
                    let depth = (d as f32).min(24.0) / 24.0;
                    base_rgb = scale_rgb(base_rgb, 1.08 - 0.50 * depth);
                }
            } else {
                if sum.is_foliage[col] {
                    base_rgb = palette::tint_foliage(base_rgb, sum.biome_id[col]);
                }
                let h = sum.surface_y[col];
                let slope = ((h - h_n) + (h - h_w)) as f32;
                let slope_k = match lod {
                    0 => 0.058,
                    1 => 0.036,
                    _ => 0.022,
                };
                let shade = 1.0 + (slope * slope_k).clamp(-0.28, 0.25);
                base_rgb = scale_rgb(base_rgb, shade);
            }
            base_rgb
        }
        RenderLayer::Cave => palette::cave_rgb(sum.cave_y[col], dim),
        RenderLayer::Biome => palette::biome_map_rgb(sum.biome_id[col]),
        RenderLayer::Heightmap => palette::height_rgb(sum.surface_y[col], dim),
    }
}

#[inline]
fn scale_rgb(rgb: (u8, u8, u8), f: f32) -> (u8, u8, u8) {
    (
        ((rgb.0 as f32) * f).clamp(0.0, 255.0) as u8,
        ((rgb.1 as f32) * f).clamp(0.0, 255.0) as u8,
        ((rgb.2 as f32) * f).clamp(0.0, 255.0) as u8,
    )
}

#[inline]
fn rgb_to_argb(rgb: (u8, u8, u8)) -> u32 {
    0xFF00_0000 | ((rgb.0 as u32) << 16) | ((rgb.1 as u32) << 8) | (rgb.2 as u32)
}

#[inline]
fn blend_argb(dst: u32, src: u32) -> u32 {
    let sa = (src >> 24) & 0xFF;
    let inv = 255 - sa;
    let sr = (src >> 16) & 0xFF;
    let sg = (src >> 8) & 0xFF;
    let sb = src & 0xFF;
    let dr = (dst >> 16) & 0xFF;
    let dg = (dst >> 8) & 0xFF;
    let db = dst & 0xFF;
    let r = (sr * sa + dr * inv) / 255;
    let g = (sg * sa + dg * inv) / 255;
    let b = (sb * sa + db * inv) / 255;
    0xFF00_0000 | (r << 16) | (g << 8) | b
}

#[cfg(test)]
mod tests {
    use super::*;
    use mcbe_leveldb::log::WriteBatch;
    use mcbe_nbt::{write_le_root, NbtCompound, NbtTag};
    use mcbe_world::keys::subchunk_key;
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn make_synthetic_v9_subchunk(subchunk_y: i8, block_name: &str) -> Vec<u8> {
        let mut out = vec![9u8, 1u8, subchunk_y as u8, 0u8];
        let mut block = NbtCompound::new();
        block.insert("name", NbtTag::String(block_name.into()));
        block.insert("states", NbtTag::Compound(NbtCompound::new()));
        block.insert("version", NbtTag::Int(18163713));
        out.extend_from_slice(&write_le_root("", &block));
        out
    }

    #[test]
    fn renders_all_lod_levels_from_synthetic_subchunk_v9() {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let dir = std::env::temp_dir().join(format!("mcbe_render_lod_{nanos}"));
        let mut db = LevelDb::create_empty(&dir).unwrap();

        let mut wb = WriteBatch::new();
        wb.put(
            subchunk_key(0, 0, Dimension::Overworld, 4),
            make_synthetic_v9_subchunk(4, "minecraft:grass_block"),
        );
        wb.put(
            subchunk_key(1, 0, Dimension::Overworld, 4),
            make_synthetic_v9_subchunk(4, "minecraft:water"),
        );
        db.commit(&wb).unwrap();

        let renderer = TileRenderer::new(64);
        for lod in 0..=2 {
            let tile = renderer
                .render_tile_lod(&db, None, None, 0, 0, lod, Dimension::Overworld, RenderOptions::default())
                .unwrap();
            assert_eq!(tile.len(), TILE_SIZE_PX * TILE_SIZE_PX);
            let grass_px = tile[0];
            let g_green = (grass_px >> 8) & 0xFF;
            let g_red = (grass_px >> 16) & 0xFF;
            assert!(g_green > g_red, "lod={lod}: expected greenish grass pixel, got {grass_px:#x}");
        }

        // At LOD 0 (exact 1:1 block = pixel), chunk (1,0) starts at px x = 16
        let exact = renderer
            .render_tile_lod(&db, None, None, 0, 0, 0, Dimension::Overworld, RenderOptions::default())
            .unwrap();
        let water_px = exact[16];
        assert!((water_px & 0xFF) > ((water_px >> 16) & 0xFF));

        // Verify unexplored seed biome underlay fills empty chunks cleanly
        let bg = mcbe_world::seed_finder::cached_biome_generator(12345, Dimension::Overworld).unwrap();
        let with_biomes = renderer
            .render_tile_lod(
                &db,
                None,
                Some(&bg),
                0,
                0,
                0,
                Dimension::Overworld,
                RenderOptions {
                    show_seed_biomes: true,
                    ..RenderOptions::default()
                },
            )
            .unwrap();
        // Chunk (3,3) is ungenerated -> should NOT be dark checker (0xFF141821 / 0xFF191E29)
        let ungen_px = with_biomes[(3 * 16 + 4) * TILE_SIZE_PX + (3 * 16 + 4)];
        assert_ne!(ungen_px, 0xFF14_1821);
        assert_ne!(ungen_px, 0xFF19_1E29);

        for dim in [Dimension::Overworld, Dimension::Nether, Dimension::TheEnd] {
            let dgen = mcbe_world::seed_finder::cached_biome_generator(12345, dim).unwrap();
            for lod in 0..=6 {
                let standalone = render_seed_biome_tile(&dgen, 0, 0, lod, dim, true, true);
                assert_eq!(standalone.len(), TILE_SIZE_PX * TILE_SIZE_PX);
            }
        }

        let _ = fs::remove_dir_all(&dir);
    }
}
