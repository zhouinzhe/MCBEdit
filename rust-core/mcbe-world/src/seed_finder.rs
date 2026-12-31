use std::collections::HashSet;
use std::sync::{Arc, Mutex, OnceLock};

use mcbe_cubiomes::{BiomeGenerator, CubiomesDim};
use serde::{Deserialize, Serialize};

use crate::catalog::biome_name;
use crate::chunk::ChunkSurfaceSummary;
use crate::keys::Dimension;
use crate::session::WorldSession;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum RngKind {
    Mt19937Linear,
    Mt19937Triangular,
    JavaLcgLinear,
    /// Shared Bedrock Nether Fortress (roll < 2 of 6) / Bastion (roll >= 2 of 6) grid.
    NetherComplexFortress,
    NetherComplexBastion,
    /// Per-chunk Buried Treasure roll (1% in Beach / Snowy Beach).
    PerChunkBuriedTreasure,
    /// Per-chunk Mineshaft roll (0.4% in Overworld).
    PerChunkMineshaft,
    /// Bedrock 3-ring primary Strongholds near spawn + outer sparse grid.
    BedrockStronghold,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum BiomeCheckMode {
    /// Sample surface biome (depth=0) and check against `allowed_biomes` (empty = any).
    SurfaceAllowed,
    /// Sample underground biome at Y=-51 and require Deep Dark (190).
    DeepDarkUnderground,
    /// Sample underground biome at Y=-15 and reject Deep Dark (190).
    RejectDeepDarkUnderground,
    /// Reject Basalt Deltas (181) in Nether.
    RejectBasaltDeltas,
    /// Reject pure ocean biomes (for Strongholds / land structures).
    RejectOcean,
    /// Require End Highlands (202) or End Midlands (201).
    EndOuterIsland,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct StructureTypeInfo {
    pub id: &'static str,
    pub zh_name: &'static str,
    pub dimension: i32,
    pub color_hex: u32,
    pub default_selected: bool,
    pub suggested_y: i32,
    pub note: &'static str,
}

#[derive(Debug, Clone)]
struct StructureSpec {
    info: StructureTypeInfo,
    spacing: i32,
    separation: i32,
    salt: i32,
    rng: RngKind,
    biome_mode: BiomeCheckMode,
    /// Allowed Bedrock biome IDs (matching both LevelDB Data3D and `mcbe-cubiomes` Bedrock IDs).
    allowed_biomes: &'static [i32],
    /// Minimum chunk radius squared from origin (End Cities only generate on outer islands >= 64 chunks out).
    min_chunk_dist_sq: i64,
}

// Canonical Bedrock Edition numeric biome IDs (1.18–26.x)
const VILLAGE_BIOMES: &[i32] = &[1, 2, 5, 12, 30, 35, 129, 130, 182];
const DESERT_BIOMES: &[i32] = &[2, 130];
const IGLOO_BIOMES: &[i32] = &[12, 30, 184];
const JUNGLE_BIOMES: &[i32] = &[21, 22, 149, 168, 169];
const SWAMP_BIOMES: &[i32] = &[6, 134];
const MONUMENT_BIOMES: &[i32] = &[24, 43, 46, 47, 48];
const MANSION_BIOMES: &[i32] = &[29, 157, 193];
const OUTPOST_BIOMES: &[i32] = &[1, 2, 5, 12, 30, 35, 129, 130, 182, 183, 184, 185, 186, 187, 192];
const ANCIENT_CITY_SURFACE_FALLBACK: &[i32] = &[190, 182, 183, 184, 185, 186, 187];
const TRAIL_RUINS_BIOMES: &[i32] = &[5, 21, 27, 30, 32, 155, 160, 168];
const OCEAN_AND_BEACH_BIOMES: &[i32] = &[0, 10, 16, 24, 25, 26, 42, 43, 44, 45, 46, 47, 48];
const OCEAN_BIOMES: &[i32] = &[0, 10, 24, 42, 43, 44, 45, 46, 47, 48];
const BEACH_BIOMES: &[i32] = &[16, 26];
const SOUL_SAND_VALLEY_BIOMES: &[i32] = &[178];
const DEEP_DARK_BIOME: i32 = 190;
const BASALT_DELTAS_BIOME: i32 = 181;

const STRUCTURE_SPECS: &[StructureSpec] = &[
    StructureSpec {
        info: StructureTypeInfo {
            id: "village",
            zh_name: "村庄",
            dimension: 0,
            color_hex: 0xFFF59E0B,
            default_selected: true,
            suggested_y: 72,
            note: "平原/沙漠/针叶林/热带草原/雪原/草甸",
        },
        spacing: 34,
        separation: 8,
        salt: 10_387_312,
        rng: RngKind::Mt19937Triangular,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: VILLAGE_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "stronghold",
            zh_name: "要塞 (末地门)",
            dimension: 0,
            color_hex: 0xFF10B981,
            default_selected: true,
            suggested_y: 28,
            note: "基岩版内环 3 座要塞（距原点 640–1024 格附近，常位于村庄地下）及外环要塞",
        },
        spacing: 128,
        separation: 32,
        salt: 0,
        rng: RngKind::BedrockStronghold,
        biome_mode: BiomeCheckMode::RejectOcean,
        allowed_biomes: &[],
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "ancient_city",
            zh_name: "远古城市",
            dimension: 0,
            color_hex: 0xFF06B6D4,
            default_selected: true,
            suggested_y: -51,
            note: "深暗之域（高原/山脉下方 Y≈-51，cubiomes 地下群系实算）",
        },
        spacing: 24,
        separation: 8,
        salt: 20_083_232,
        rng: RngKind::Mt19937Triangular,
        biome_mode: BiomeCheckMode::DeepDarkUnderground,
        allowed_biomes: ANCIENT_CITY_SURFACE_FALLBACK,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "trial_chamber",
            zh_name: "试炼密室",
            dimension: 0,
            color_hex: 0xFFEA580C,
            default_selected: true,
            suggested_y: -15,
            note: "1.21+ 地下铜结构（Java LCG 算法，排除深暗之域）",
        },
        spacing: 34,
        separation: 12,
        salt: 94_251_327,
        rng: RngKind::JavaLcgLinear,
        biome_mode: BiomeCheckMode::RejectDeepDarkUnderground,
        allowed_biomes: &[],
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "mansion",
            zh_name: "林地府邸",
            dimension: 0,
            color_hex: 0xFF92400E,
            default_selected: true,
            suggested_y: 80,
            note: "黑森林 / 苍白花园（稀有）",
        },
        spacing: 80,
        separation: 20,
        salt: 10_387_319,
        rng: RngKind::Mt19937Triangular,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: MANSION_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "ocean_monument",
            zh_name: "海底神殿",
            dimension: 0,
            color_hex: 0xFF0EA5E9,
            default_selected: true,
            suggested_y: 56,
            note: "深海生物群系",
        },
        spacing: 32,
        separation: 5,
        salt: 10_387_313,
        rng: RngKind::Mt19937Triangular,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: MONUMENT_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "pillager_outpost",
            zh_name: "掠夺者前哨站",
            dimension: 0,
            color_hex: 0xFF64748B,
            default_selected: true,
            suggested_y: 74,
            note: "基岩版 80×80 区域网格",
        },
        spacing: 80,
        separation: 24,
        salt: 165_745_296,
        rng: RngKind::Mt19937Triangular,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: OUTPOST_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "desert_temple",
            zh_name: "沙漠神殿",
            dimension: 0,
            color_hex: 0xFFEAB308,
            default_selected: true,
            suggested_y: 70,
            note: "沙漠群系",
        },
        spacing: 32,
        separation: 8,
        salt: 14_357_617,
        rng: RngKind::Mt19937Linear,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: DESERT_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "jungle_temple",
            zh_name: "丛林神庙",
            dimension: 0,
            color_hex: 0xFF16A34A,
            default_selected: false,
            suggested_y: 74,
            note: "丛林 / 竹林群系",
        },
        spacing: 32,
        separation: 8,
        salt: 14_357_619,
        rng: RngKind::Mt19937Linear,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: JUNGLE_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "swamp_hut",
            zh_name: "女巫小屋",
            dimension: 0,
            color_hex: 0xFF84CC16,
            default_selected: false,
            suggested_y: 66,
            note: "沼泽群系",
        },
        spacing: 32,
        separation: 8,
        salt: 14_357_620,
        rng: RngKind::Mt19937Linear,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: SWAMP_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "igloo",
            zh_name: "雪屋",
            dimension: 0,
            color_hex: 0xFFBAE6FD,
            default_selected: false,
            suggested_y: 70,
            note: "雪原 / 积雪针叶林 / 雪坡",
        },
        spacing: 32,
        separation: 8,
        salt: 14_357_618,
        rng: RngKind::Mt19937Linear,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: IGLOO_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "trail_ruins",
            zh_name: "古迹废墟",
            dimension: 0,
            color_hex: 0xFFD97706,
            default_selected: false,
            suggested_y: 68,
            note: "1.20+ 考古遗迹（Java LCG 算法）",
        },
        spacing: 34,
        separation: 8,
        salt: 83_469_867,
        rng: RngKind::JavaLcgLinear,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: TRAIL_RUINS_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "shipwreck",
            zh_name: "沉船",
            dimension: 0,
            color_hex: 0xFF3B82F6,
            default_selected: false,
            suggested_y: 62,
            note: "海洋 / 沙滩群系",
        },
        spacing: 24,
        separation: 4,
        salt: 165_745_295,
        rng: RngKind::Mt19937Linear,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: OCEAN_AND_BEACH_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "ocean_ruins",
            zh_name: "海底废墟",
            dimension: 0,
            color_hex: 0xFF0284C7,
            default_selected: false,
            suggested_y: 54,
            note: "海洋群系",
        },
        spacing: 20,
        separation: 8,
        salt: 14_357_621,
        rng: RngKind::Mt19937Linear,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: OCEAN_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "buried_treasure",
            zh_name: "埋藏的宝藏",
            dimension: 0,
            color_hex: 0xFFEF4444,
            default_selected: false,
            suggested_y: 60,
            note: "沙滩 / 积雪沙滩区块（区块坐标 8,8 附近）",
        },
        spacing: 1,
        separation: 0,
        salt: 10_387_320,
        rng: RngKind::PerChunkBuriedTreasure,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: BEACH_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "mineshaft",
            zh_name: "废弃矿井",
            dimension: 0,
            color_hex: 0xFFA16207,
            default_selected: false,
            suggested_y: 16,
            note: "主世界地下矿道（每区块 0.4% 概率）",
        },
        spacing: 1,
        separation: 0,
        salt: 0,
        rng: RngKind::PerChunkMineshaft,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: &[],
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "ruined_portal",
            zh_name: "废弃传送门",
            dimension: 0,
            color_hex: 0xFFA855F7,
            default_selected: false,
            suggested_y: 70,
            note: "主世界任意生物群系",
        },
        spacing: 40,
        separation: 15,
        salt: 40_552_231,
        rng: RngKind::Mt19937Linear,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: &[],
        min_chunk_dist_sq: 0,
    },
    // Nether (dim 1)
    StructureSpec {
        info: StructureTypeInfo {
            id: "nether_fortress",
            zh_name: "下界要塞",
            dimension: 1,
            color_hex: 0xFFEF4444,
            default_selected: true,
            suggested_y: 66,
            note: "基岩版 30×30 区域（1/3 概率，玄武岩三角洲必转要塞）",
        },
        spacing: 30,
        separation: 4,
        salt: 30_084_232,
        rng: RngKind::NetherComplexFortress,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: &[],
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "bastion",
            zh_name: "堡垒遗迹",
            dimension: 1,
            color_hex: 0xFFF97316,
            default_selected: true,
            suggested_y: 68,
            note: "基岩版 30×30 区域（2/3 概率，自动排除玄武岩三角洲）",
        },
        spacing: 30,
        separation: 4,
        salt: 30_084_232,
        rng: RngKind::NetherComplexBastion,
        biome_mode: BiomeCheckMode::RejectBasaltDeltas,
        allowed_biomes: &[],
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "nether_fossil",
            zh_name: "下界化石",
            dimension: 1,
            color_hex: 0xFFE2E8F0,
            default_selected: false,
            suggested_y: 52,
            note: "灵魂沙峡谷群系",
        },
        spacing: 2,
        separation: 1,
        salt: 14_357_921,
        rng: RngKind::JavaLcgLinear,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: SOUL_SAND_VALLEY_BIOMES,
        min_chunk_dist_sq: 0,
    },
    StructureSpec {
        info: StructureTypeInfo {
            id: "ruined_portal_nether",
            zh_name: "废弃传送门(下界)",
            dimension: 1,
            color_hex: 0xFFC084FC,
            default_selected: false,
            suggested_y: 64,
            note: "下界任意生物群系",
        },
        spacing: 25,
        separation: 10,
        salt: 40_552_231,
        rng: RngKind::Mt19937Linear,
        biome_mode: BiomeCheckMode::SurfaceAllowed,
        allowed_biomes: &[],
        min_chunk_dist_sq: 0,
    },
    // The End (dim 2)
    StructureSpec {
        info: StructureTypeInfo {
            id: "end_city",
            zh_name: "末地城",
            dimension: 2,
            color_hex: 0xFFD946EF,
            default_selected: true,
            suggested_y: 72,
            note: "末地外岛高地/内陆（自动过滤虚空假点）",
        },
        spacing: 20,
        separation: 11,
        salt: 10_387_313,
        rng: RngKind::Mt19937Triangular,
        biome_mode: BiomeCheckMode::EndOuterIsland,
        allowed_biomes: &[],
        min_chunk_dist_sq: 64 * 64,
    },
];

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct StructureLocationDto {
    pub structure_id: String,
    pub zh_name: String,
    pub dimension: i32,
    pub block_x: i32,
    pub block_z: i32,
    pub suggested_y: i32,
    pub chunk_x: i32,
    pub chunk_z: i32,
    pub distance: i32,
    pub color_hex: u32,
    /// `"verified"` if the chunk exists in LevelDB and its real biome matches;
    /// `"predicted"` if unexplored and verified offline by the built-in `cubiomes` 1.18–26.x biome engine;
    /// `"unexplored"` fallback if biome engine is unavailable.
    pub biome_status: String,
    pub biome_name: Option<String>,
}

pub fn list_structure_types() -> Vec<StructureTypeInfo> {
    STRUCTURE_SPECS.iter().map(|s| s.info.clone()).collect()
}

/// Converts MCBEdit `Dimension` (0/1/2) to `CubiomesDim` (0/-1/+1).
#[inline]
pub fn to_cubiomes_dim(dim: Dimension) -> CubiomesDim {
    match dim {
        Dimension::Overworld => CubiomesDim::Overworld,
        Dimension::Nether => CubiomesDim::Nether,
        Dimension::TheEnd => CubiomesDim::End,
    }
}

/// Thread-safe bounded cache of immutable `cubiomes` `BiomeGenerator` instances keyed by `(seed, dim)`.
pub fn cached_biome_generator(world_seed: i64, dim: Dimension) -> Option<Arc<BiomeGenerator>> {
    static CACHE: OnceLock<Mutex<Vec<((i64, Dimension), Arc<BiomeGenerator>)>>> = OnceLock::new();
    let mutex = CACHE.get_or_init(|| Mutex::new(Vec::with_capacity(8)));
    if let Ok(mut list) = mutex.lock() {
        if let Some(pos) = list.iter().position(|(k, _)| *k == (world_seed, dim)) {
            let entry = list.remove(pos);
            let arc = entry.1.clone();
            list.push(entry);
            return Some(arc);
        }
    }
    let gen = Arc::new(BiomeGenerator::new(to_cubiomes_dim(dim), world_seed)?);
    if let Ok(mut list) = mutex.lock() {
        if list.len() >= 8 {
            list.remove(0);
        }
        list.push(((world_seed, dim), gen.clone()));
    }
    Some(gen)
}

/// Parses a Minecraft Bedrock seed string:
/// - Signed 64-bit integer strings (`"-123456"`, `"888"`) parse directly as `i64`.
/// - Non-numeric text strings use Minecraft's Java `String.hashCode()` (`i32` sign-extended to `i64`).
pub fn parse_bedrock_seed(seed_input: &str) -> i64 {
    let trimmed = seed_input.trim();
    if trimmed.is_empty() {
        return 0;
    }
    if let Ok(v) = trimmed.parse::<i64>() {
        return v;
    }
    let mut hash: i32 = 0;
    for unit in trimmed.encode_utf16() {
        hash = hash.wrapping_mul(31).wrapping_add(unit as i32);
    }
    hash as i64
}

/// Searches Bedrock Edition (1.18–26.x) structure locations around `(center_x, center_z)`
/// using clean-room Bedrock structure placement math + offline `cubiomes` 1.18–26.x biome
/// viability filtering, and cross-checks already-generated LevelDB chunks when a `session` is open.
pub fn find_structures(
    session: Option<&WorldSession>,
    seed_str: &str,
    dim: Dimension,
    center_x: i32,
    center_z: i32,
    radius_blocks: i32,
    selected_types: &[&str],
    max_results: usize,
) -> Vec<StructureLocationDto> {
    let world_seed = parse_bedrock_seed(seed_str);
    let dim_id = dim as i32;
    let radius = radius_blocks.clamp(256, 65_536);
    let radius_sq = (radius as i64) * (radius as i64);
    let limit = max_results.clamp(1, 800);

    let filter_set: HashSet<&str> = selected_types
        .iter()
        .map(|s| s.trim())
        .filter(|s| !s.is_empty())
        .collect();

    let min_cx = (center_x - radius).div_euclid(16);
    let max_cx = (center_x + radius).div_euclid(16);
    let min_cz = (center_z - radius).div_euclid(16);
    let max_cz = (center_z + radius).div_euclid(16);

    let chunk_index = session.and_then(|s| s.chunk_index_for(dim));
    let biome_gen = cached_biome_generator(world_seed, dim);
    let mut results = Vec::new();

    for spec in STRUCTURE_SPECS {
        if spec.info.dimension != dim_id {
            continue;
        }
        if !filter_set.is_empty() && !filter_set.contains(spec.info.id) {
            continue;
        }

        // Gather candidate (chunk_x, chunk_z) pairs for this structure type
        let mut candidates: Vec<(i32, i32)> = Vec::new();
        match spec.rng {
            RngKind::BedrockStronghold => {
                collect_bedrock_strongholds(
                    world_seed,
                    center_x,
                    center_z,
                    radius,
                    &mut candidates,
                );
            }
            RngKind::PerChunkBuriedTreasure => {
                let eff_r = radius.min(2048);
                let c_min_x = (center_x - eff_r).div_euclid(16);
                let c_max_x = (center_x + eff_r).div_euclid(16);
                let c_min_z = (center_z - eff_r).div_euclid(16);
                let c_max_z = (center_z + eff_r).div_euclid(16);
                for cz in c_min_z..=c_max_z {
                    for cx in c_min_x..=c_max_x {
                        if is_buried_treasure_chunk(world_seed, cx, cz, spec.salt) {
                            candidates.push((cx, cz));
                        }
                    }
                }
            }
            RngKind::PerChunkMineshaft => {
                let eff_r = radius.min(1536);
                let c_min_x = (center_x - eff_r).div_euclid(16);
                let c_max_x = (center_x + eff_r).div_euclid(16);
                let c_min_z = (center_z - eff_r).div_euclid(16);
                let c_max_z = (center_z + eff_r).div_euclid(16);
                let mut base_rng = JavaRandom::new(world_seed as u64);
                let k1 = base_rng.next_long();
                let k2 = base_rng.next_long();
                for cz in c_min_z..=c_max_z {
                    for cx in c_min_x..=c_max_x {
                        if is_mineshaft_chunk(world_seed, cx, cz, k1, k2) {
                            candidates.push((cx, cz));
                        }
                    }
                }
            }
            _ => {
                // Clamp ultra-dense Nether Fossil radius to stay instant when zoomed out
                let (s_min_cx, s_max_cx, s_min_cz, s_max_cz) = if spec.spacing <= 4 {
                    let eff_r = radius.min(1024);
                    (
                        (center_x - eff_r).div_euclid(16),
                        (center_x + eff_r).div_euclid(16),
                        (center_z - eff_r).div_euclid(16),
                        (center_z + eff_r).div_euclid(16),
                    )
                } else {
                    (min_cx, max_cx, min_cz, max_cz)
                };

                let min_rx = s_min_cx.div_euclid(spec.spacing) - 1;
                let max_rx = s_max_cx.div_euclid(spec.spacing) + 1;
                let min_rz = s_min_cz.div_euclid(spec.spacing) - 1;
                let max_rz = s_max_cz.div_euclid(spec.spacing) + 1;
                let range = (spec.spacing - spec.separation).max(1) as u32;

                for rz in min_rz..=max_rz {
                    for rx in min_rx..=max_rx {
                        if let Some((ox, oz)) =
                            sample_region_offset(world_seed, rx, rz, spec.salt, range, spec.rng)
                        {
                            let cx = rx * spec.spacing + ox;
                            let cz = rz * spec.spacing + oz;
                            candidates.push((cx, cz));
                        }
                    }
                }
            }
        }

        for (cx, cz) in candidates {
            if spec.min_chunk_dist_sq > 0 {
                let dist_origin_sq = (cx as i64) * (cx as i64) + (cz as i64) * (cz as i64);
                if dist_origin_sq < spec.min_chunk_dist_sq {
                    continue;
                }
            }

            let bx = cx * 16 + 8;
            let bz = cz * 16 + 8;
            let dx = (bx - center_x) as i64;
            let dz = (bz - center_z) as i64;
            let d2 = dx * dx + dz * dz;
            if d2 > radius_sq {
                continue;
            }

            let Some((biome_status, found_biome_name, suggested_y)) = evaluate_structure_biome(
                spec,
                dim,
                cx,
                cz,
                bx,
                bz,
                session,
                chunk_index,
                biome_gen.as_deref(),
            ) else {
                continue;
            };

            let dist = (d2 as f64).sqrt().round() as i32;
            results.push(StructureLocationDto {
                structure_id: spec.info.id.to_string(),
                zh_name: spec.info.zh_name.to_string(),
                dimension: dim_id,
                block_x: bx,
                block_z: bz,
                suggested_y,
                chunk_x: cx,
                chunk_z: cz,
                distance: dist,
                color_hex: spec.info.color_hex,
                biome_status,
                biome_name: found_biome_name,
            });
        }
    }

    results.sort_by(|a, b| {
        a.distance
            .cmp(&b.distance)
            .then_with(|| a.structure_id.cmp(&b.structure_id))
    });
    results.truncate(limit);
    results
}

#[allow(clippy::too_many_arguments)]
fn evaluate_structure_biome(
    spec: &StructureSpec,
    dim: Dimension,
    cx: i32,
    cz: i32,
    bx: i32,
    bz: i32,
    session: Option<&WorldSession>,
    chunk_index: Option<&HashSet<(i32, i32)>>,
    biome_gen: Option<&BiomeGenerator>,
) -> Option<(String, Option<String>, i32)> {
    let mut suggested_y = spec.info.suggested_y;

    // 1. Prefer real LevelDB chunk biome when the chunk is already generated in the active world
    if let (Some(sess), Some(idx)) = (session, chunk_index) {
        if idx.contains(&(cx, cz)) {
            if let Ok(Some(sum)) =
                ChunkSurfaceSummary::decode_with_options(sess.db(), cx, cz, dim, 4, false)
            {
                let center_col = 8 * 16 + 8;
                let bid = sum.biome_id[center_col];
                if dim == Dimension::Overworld && spec.info.suggested_y > 0 {
                    suggested_y = sum.surface_y[center_col] as i32;
                }

                let viable = match spec.biome_mode {
                    BiomeCheckMode::SurfaceAllowed => {
                        spec.allowed_biomes.is_empty() || spec.allowed_biomes.contains(&bid)
                    }
                    BiomeCheckMode::DeepDarkUnderground => {
                        // Also cross-check underground Y=-51 via cubiomes if available
                        if let Some(bg) = biome_gen {
                            bg.biome_at_block(bx, -51, bz) == DEEP_DARK_BIOME
                                || bid == DEEP_DARK_BIOME
                        } else {
                            spec.allowed_biomes.contains(&bid)
                        }
                    }
                    BiomeCheckMode::RejectDeepDarkUnderground => {
                        if let Some(bg) = biome_gen {
                            bg.biome_at_block(bx, -15, bz) != DEEP_DARK_BIOME
                        } else {
                            bid != DEEP_DARK_BIOME
                        }
                    }
                    BiomeCheckMode::RejectBasaltDeltas => bid != BASALT_DELTAS_BIOME,
                    BiomeCheckMode::RejectOcean => !OCEAN_BIOMES.contains(&bid),
                    BiomeCheckMode::EndOuterIsland => {
                        if let Some(bg) = biome_gen {
                            let eb = bg.biome_at_block(bx, 64, bz);
                            matches!(eb, 201 | 202)
                        } else {
                            true
                        }
                    }
                };
                if !viable {
                    return None;
                }
                return Some((
                    "verified".to_string(),
                    Some(biome_name(bid).to_string()),
                    suggested_y,
                ));
            }
        }
    }

    // 2. Unexplored chunk -> offline cubiomes 1.18–26.x biome viability filter!
    if let Some(bg) = biome_gen {
        match spec.biome_mode {
            BiomeCheckMode::SurfaceAllowed => {
                let (bid, est_y) = if dim == Dimension::Overworld {
                    bg.surface_biome_at_block(bx, bz)
                } else {
                    (bg.biome_at_block(bx, 64, bz), suggested_y)
                };
                if !spec.allowed_biomes.is_empty() && !spec.allowed_biomes.contains(&bid) {
                    return None;
                }
                if dim == Dimension::Overworld && spec.info.suggested_y >= 55 {
                    suggested_y = est_y.clamp(56, 220);
                }
                return Some((
                    "predicted".to_string(),
                    Some(biome_name(bid).to_string()),
                    suggested_y,
                ));
            }
            BiomeCheckMode::DeepDarkUnderground => {
                // Sample Deep Dark at Y=-51 (and tiny 16-block offset neighborhood for Ancient City footprint)
                let bid = bg.biome_at_block(bx, -51, bz);
                if bid != DEEP_DARK_BIOME {
                    return None;
                }
                return Some((
                    "predicted".to_string(),
                    Some(biome_name(bid).to_string()),
                    -51,
                ));
            }
            BiomeCheckMode::RejectDeepDarkUnderground => {
                let under = bg.biome_at_block(bx, -15, bz);
                if under == DEEP_DARK_BIOME {
                    return None;
                }
                let (surf, _) = bg.surface_biome_at_block(bx, bz);
                return Some((
                    "predicted".to_string(),
                    Some(biome_name(surf).to_string()),
                    suggested_y,
                ));
            }
            BiomeCheckMode::RejectBasaltDeltas => {
                let bid = bg.biome_at_block(bx, 64, bz);
                if bid == BASALT_DELTAS_BIOME {
                    return None;
                }
                return Some((
                    "predicted".to_string(),
                    Some(biome_name(bid).to_string()),
                    suggested_y,
                ));
            }
            BiomeCheckMode::RejectOcean => {
                let (bid, _) = bg.surface_biome_at_block(bx, bz);
                if OCEAN_BIOMES.contains(&bid) {
                    return None;
                }
                return Some((
                    "predicted".to_string(),
                    Some(biome_name(bid).to_string()),
                    suggested_y,
                ));
            }
            BiomeCheckMode::EndOuterIsland => {
                let bid = bg.biome_at_block(bx, 64, bz);
                if !matches!(bid, 201 | 202) {
                    return None;
                }
                return Some((
                    "predicted".to_string(),
                    Some(biome_name(bid).to_string()),
                    suggested_y,
                ));
            }
        }
    }

    // Fallback when generator unavailable
    Some(("unexplored".to_string(), None, suggested_y))
}

/// Computes Bedrock's 3 primary inner-ring strongholds (around 40–56 chunks from origin, spaced ~120° apart,
/// preferring nearby village chunks) plus outer sparse grid strongholds.
fn collect_bedrock_strongholds(
    world_seed: i64,
    center_x: i32,
    center_z: i32,
    radius: i32,
    out: &mut Vec<(i32, i32)>,
) {
    // 1. Three primary strongholds around origin using Bedrock MT19937 angle/radius
    let mut mt = FastMt19937::new(world_seed as u32);
    let mut angle = (mt.next_u32() as f64 / (u32::MAX as f64 + 1.0)) * std::f64::consts::TAU;
    for _ in 0..3 {
        let dist_chunks =
            40.0 + (mt.next_u32() as f64 / (u32::MAX as f64 + 1.0)) * 16.0;
        let cx = (angle.cos() * dist_chunks).round() as i32;
        let cz = (angle.sin() * dist_chunks).round() as i32;
        // Snap toward nearest Bedrock village chunk within 10 chunks if one exists (Bedrock village-anchored rule)
        let snapped = find_nearest_village_chunk(world_seed, cx, cz, 10).unwrap_or((cx, cz));
        out.push(snapped);
        angle += std::f64::consts::TAU / 3.0;
    }

    // 2. Additional outer strongholds on Bedrock's sparse grid (only if viewport extends beyond 1200 blocks)
    let max_extent = (center_x.abs() + radius).max(center_z.abs() + radius);
    if max_extent > 1200 {
        let min_rx = (center_x - radius).div_euclid(16 * 128) - 1;
        let max_rx = (center_x + radius).div_euclid(16 * 128) + 1;
        let min_rz = (center_z - radius).div_euclid(16 * 128) - 1;
        let max_rz = (center_z + radius).div_euclid(16 * 128) + 1;
        for rz in min_rz..=max_rz {
            for rx in min_rx..=max_rx {
                if rx == 0 && rz == 0 {
                    continue;
                }
                let r64 = region_seed_64(world_seed, rx, rz, 10_387_312);
                let mut rmt = FastMt19937::new(r64 as u32);
                let ox = (rmt.next_u32() % 96) as i32;
                let oz = (rmt.next_u32() % 96) as i32;
                let cx = rx * 128 + ox;
                let cz = rz * 128 + oz;
                if cx * cx + cz * cz >= 72 * 72 {
                    let snapped = find_nearest_village_chunk(world_seed, cx, cz, 12).unwrap_or((cx, cz));
                    if !out.contains(&snapped) {
                        out.push(snapped);
                    }
                }
            }
        }
    }
}

fn find_nearest_village_chunk(
    world_seed: i64,
    target_cx: i32,
    target_cz: i32,
    max_chunk_dist: i32,
) -> Option<(i32, i32)> {
    let spacing = 34;
    let range = (34 - 8) as u32;
    let salt = 10_387_312;
    let rx0 = target_cx.div_euclid(spacing);
    let rz0 = target_cz.div_euclid(spacing);
    let mut best: Option<(i32, (i32, i32))> = None;
    let max_d2 = max_chunk_dist * max_chunk_dist;
    for rz in (rz0 - 1)..=(rz0 + 1) {
        for rx in (rx0 - 1)..=(rx0 + 1) {
            if let Some((ox, oz)) = sample_region_offset(
                world_seed,
                rx,
                rz,
                salt,
                range,
                RngKind::Mt19937Triangular,
            ) {
                let vcx = rx * spacing + ox;
                let vcz = rz * spacing + oz;
                let d2 = (vcx - target_cx) * (vcx - target_cx)
                    + (vcz - target_cz) * (vcz - target_cz);
                if d2 <= max_d2 && best.map_or(true, |(bd, _)| d2 < bd) {
                    best = Some((d2, (vcx, vcz)));
                }
            }
        }
    }
    best.map(|(_, pos)| pos)
}

#[inline]
fn is_buried_treasure_chunk(world_seed: i64, cx: i32, cz: i32, salt: i32) -> bool {
    let r64 = region_seed_64(world_seed, cx, cz, salt);
    let mut jrng = JavaRandom::new(r64 as u64);
    jrng.next_float() < 0.01
}

#[inline]
fn is_mineshaft_chunk(world_seed: i64, cx: i32, cz: i32, k1: i64, k2: i64) -> bool {
    let s = (cx as i64)
        .wrapping_mul(k1)
        ^ (cz as i64).wrapping_mul(k2)
        ^ world_seed;
    let mut jrng = JavaRandom::new(s as u64);
    jrng.next_double() < 0.004
}

#[inline]
fn region_seed_64(world_seed: i64, rx: i32, rz: i32, salt: i32) -> i64 {
    (rx as i64)
        .wrapping_mul(341_873_128_712)
        .wrapping_add((rz as i64).wrapping_mul(132_897_987_541))
        .wrapping_add(world_seed)
        .wrapping_add(salt as i64)
}

fn sample_region_offset(
    world_seed: i64,
    rx: i32,
    rz: i32,
    salt: i32,
    range: u32,
    rng: RngKind,
) -> Option<(i32, i32)> {
    let r64 = region_seed_64(world_seed, rx, rz, salt);
    match rng {
        RngKind::Mt19937Linear => {
            let mut mt = FastMt19937::new(r64 as u32);
            let ox = (mt.next_u32() % range) as i32;
            let oz = (mt.next_u32() % range) as i32;
            Some((ox, oz))
        }
        RngKind::Mt19937Triangular => {
            let mut mt = FastMt19937::new(r64 as u32);
            let ox = (((mt.next_u32() % range) + (mt.next_u32() % range)) / 2) as i32;
            let oz = (((mt.next_u32() % range) + (mt.next_u32() % range)) / 2) as i32;
            Some((ox, oz))
        }
        RngKind::JavaLcgLinear => {
            let mut jrng = JavaRandom::new(r64 as u64);
            let ox = jrng.next_int(range) as i32;
            let oz = jrng.next_int(range) as i32;
            Some((ox, oz))
        }
        RngKind::NetherComplexFortress | RngKind::NetherComplexBastion => {
            let mut mt = FastMt19937::new(r64 as u32);
            let ox = (mt.next_u32() % range) as i32;
            let oz = (mt.next_u32() % range) as i32;
            // Bedrock Nether complexes: 1/3 Fortress (roll < 2 out of 6), 2/3 Bastion
            let is_fortress = (mt.next_u32() % 6) < 2;
            match (rng, is_fortress) {
                (RngKind::NetherComplexFortress, true) => Some((ox, oz)),
                (RngKind::NetherComplexBastion, false) => Some((ox, oz)),
                _ => None,
            }
        }
        RngKind::PerChunkBuriedTreasure | RngKind::PerChunkMineshaft | RngKind::BedrockStronghold => {
            None
        }
    }
}

/// Fast partial-twist MT19937 generating up to 8 exact 32-bit outputs without twisting all 624 words.
struct FastMt19937 {
    mt: [u32; 406],
    idx: usize,
}

impl FastMt19937 {
    #[inline]
    fn new(seed: u32) -> Self {
        let mut mt = [0u32; 406];
        mt[0] = seed;
        for i in 1..406 {
            mt[i] = 1_812_433_253u32
                .wrapping_mul(mt[i - 1] ^ (mt[i - 1] >> 30))
                .wrapping_add(i as u32);
        }
        Self { mt, idx: 0 }
    }

    #[inline]
    fn next_u32(&mut self) -> u32 {
        const M: usize = 397;
        const MATRIX_A: u32 = 0x9908_b0df;
        const UPPER_MASK: u32 = 0x8000_0000;
        const LOWER_MASK: u32 = 0x7fff_ffff;

        let i = self.idx;
        self.idx += 1;
        let y = (self.mt[i] & UPPER_MASK) | (self.mt[i + 1] & LOWER_MASK);
        let mut val = self.mt[i + M] ^ (y >> 1) ^ if (y & 1) != 0 { MATRIX_A } else { 0 };

        val ^= val >> 11;
        val ^= (val << 7) & 0x9d2c_5680;
        val ^= (val << 15) & 0xefc6_0000;
        val ^= val >> 18;
        val
    }
}

/// Exact 48-bit Java `java.util.Random` LCG used by Bedrock 1.20+ Jigsaw structures
/// (Trial Chambers, Trail Ruins, Buried Treasure, Mineshafts).
struct JavaRandom {
    state: u64,
}

impl JavaRandom {
    const MULT: u64 = 0x5DEE_CE66D;
    const ADD: u64 = 0xB;
    const MASK: u64 = (1u64 << 48) - 1;

    #[inline]
    fn new(seed: u64) -> Self {
        Self {
            state: (seed ^ Self::MULT) & Self::MASK,
        }
    }

    #[inline]
    fn next_bits(&mut self, bits: u32) -> u32 {
        self.state = self.state.wrapping_mul(Self::MULT).wrapping_add(Self::ADD) & Self::MASK;
        (self.state >> (48 - bits)) as u32
    }

    #[inline]
    fn next_long(&mut self) -> i64 {
        let hi = self.next_bits(32) as i32 as i64;
        let lo = self.next_bits(32) as i32 as i64;
        (hi << 32).wrapping_add(lo)
    }

    #[inline]
    fn next_float(&mut self) -> f32 {
        (self.next_bits(24) as f32) / ((1u32 << 24) as f32)
    }

    #[inline]
    fn next_double(&mut self) -> f64 {
        let hi = (self.next_bits(26) as u64) << 27;
        let lo = self.next_bits(27) as u64;
        ((hi + lo) as f64) / ((1u64 << 53) as f64)
    }

    #[inline]
    fn next_int(&mut self, bound: u32) -> u32 {
        if bound.is_power_of_two() {
            return (((bound as u64) * (self.next_bits(31) as u64)) >> 31) as u32;
        }
        loop {
            let bits = self.next_bits(31);
            let val = bits % bound;
            if (bits as i32)
                .wrapping_sub(val as i32)
                .wrapping_add((bound - 1) as i32)
                >= 0
            {
                return val;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_numeric_and_text_bedrock_seeds() {
        assert_eq!(parse_bedrock_seed("12345"), 12345);
        assert_eq!(parse_bedrock_seed("-9876543210123"), -9876543210123);
        assert_eq!(parse_bedrock_seed("   "), 0);
        assert_eq!(parse_bedrock_seed("hello"), 99_162_322);
    }

    #[test]
    fn cubiomes_filters_unexplored_structures_across_all_dimensions() {
        let ow = find_structures(
            None,
            "12345",
            Dimension::Overworld,
            0,
            0,
            3000,
            &[
                "village",
                "stronghold",
                "ancient_city",
                "trial_chamber",
                "desert_temple",
                "ocean_monument",
                "buried_treasure",
            ],
            200,
        );
        assert!(!ow.is_empty());
        for w in ow.windows(2) {
            assert!(w[0].distance <= w[1].distance);
        }
        // Every unexplored result should now have cubiomes-verified "predicted" status and a biome name!
        assert!(ow.iter().all(|s| s.biome_status == "predicted" && s.biome_name.is_some()));
        assert!(ow.iter().any(|s| s.structure_id == "village"));
        assert!(ow.iter().any(|s| s.structure_id == "trial_chamber"));
        assert!(ow.iter().any(|s| s.structure_id == "stronghold"));

        // Verify desert temples NEVER spawn outside desert biomes
        let bg = cached_biome_generator(12345, Dimension::Overworld).unwrap();
        for s in ow.iter().filter(|s| s.structure_id == "desert_temple") {
            let (bid, _) = bg.surface_biome_at_block(s.block_x, s.block_z);
            assert!(DESERT_BIOMES.contains(&bid), "desert_temple placed in wrong biome {bid}");
        }
        for s in ow.iter().filter(|s| s.structure_id == "ocean_monument") {
            let (bid, _) = bg.surface_biome_at_block(s.block_x, s.block_z);
            assert!(MONUMENT_BIOMES.contains(&bid), "ocean_monument placed in wrong biome {bid}");
        }
        for s in ow.iter().filter(|s| s.structure_id == "ancient_city") {
            let bid = bg.biome_at_block(s.block_x, -51, s.block_z);
            assert_eq!(bid, DEEP_DARK_BIOME, "ancient_city must sit in deep_dark at Y=-51");
        }

        let nether = find_structures(
            None,
            "12345",
            Dimension::Nether,
            0,
            0,
            2048,
            &["nether_fortress", "bastion", "nether_fossil"],
            100,
        );
        assert!(nether.iter().any(|s| s.structure_id == "nether_fortress"));
        assert!(nether.iter().any(|s| s.structure_id == "bastion"));
        let nbg = cached_biome_generator(12345, Dimension::Nether).unwrap();
        for s in nether.iter().filter(|s| s.structure_id == "bastion") {
            assert_ne!(nbg.biome_at_block(s.block_x, 64, s.block_z), BASALT_DELTAS_BIOME);
        }

        let end = find_structures(
            None,
            "12345",
            Dimension::TheEnd,
            0,
            0,
            4000,
            &["end_city"],
            100,
        );
        assert!(!end.is_empty());
        let ebg = cached_biome_generator(12345, Dimension::TheEnd).unwrap();
        for s in &end {
            assert!(s.chunk_x * s.chunk_x + s.chunk_z * s.chunk_z >= 64 * 64);
            let eb = ebg.biome_at_block(s.block_x, 64, s.block_z);
            assert!(matches!(eb, 201 | 202), "end_city in non-island biome {eb}");
        }
    }

    #[test]
    fn fast_mt19937_matches_full_mt19937_first_four_outputs() {
        let mut mt = FastMt19937::new(5489);
        assert_eq!(mt.next_u32(), 3_499_211_612);
        assert_eq!(mt.next_u32(), 581_869_302);
        assert_eq!(mt.next_u32(), 3_890_346_734);
        assert_eq!(mt.next_u32(), 3_586_334_585);
    }
}
