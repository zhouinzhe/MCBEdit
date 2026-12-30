use std::collections::HashSet;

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
    /// Allowed Bedrock biome IDs for live world verification (empty = any biome in that dimension).
    allowed_biomes: &'static [i32],
    /// Minimum chunk radius from origin (End Cities only generate on outer islands >= 64 chunks out).
    min_chunk_dist_sq: i64,
}

const VILLAGE_BIOMES: &[i32] = &[1, 2, 5, 12, 30, 35, 129, 177];
const DESERT_BIOMES: &[i32] = &[2];
const IGLOO_BIOMES: &[i32] = &[12, 30, 179];
const JUNGLE_BIOMES: &[i32] = &[21, 168];
const SWAMP_BIOMES: &[i32] = &[6];
const MONUMENT_BIOMES: &[i32] = &[24, 48, 49, 50];
const MANSION_BIOMES: &[i32] = &[29, 157, 186];
const OUTPOST_BIOMES: &[i32] = &[1, 2, 5, 12, 30, 35, 129, 177, 178, 179, 180, 181, 182, 185];
const ANCIENT_CITY_BIOMES: &[i32] = &[183, 177, 178, 179, 180, 181, 182];
const TRAIL_RUINS_BIOMES: &[i32] = &[5, 21, 27, 30, 32, 155, 160];
const OCEAN_BIOMES: &[i32] = &[0, 10, 16, 24, 26, 44, 45, 46, 48, 49, 50];
const BASTION_EXCLUDED_BIOME: i32 = 173; // Basalt Deltas -> Bastion converts to Fortress in Bedrock 1.18+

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
        allowed_biomes: VILLAGE_BIOMES,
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
            note: "深暗之域（高原/山脉下方 Y≈-51）",
        },
        spacing: 24,
        separation: 8,
        salt: 20_083_232,
        rng: RngKind::Mt19937Triangular,
        allowed_biomes: ANCIENT_CITY_BIOMES,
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
            note: "1.21+ 地下铜结构（Java LCG 算法）",
        },
        spacing: 34,
        separation: 12,
        salt: 94_251_327,
        rng: RngKind::JavaLcgLinear,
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
            note: "黑森林 / 苍白之园（稀有）",
        },
        spacing: 80,
        separation: 20,
        salt: 10_387_319,
        rng: RngKind::Mt19937Triangular,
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
        allowed_biomes: OCEAN_BIOMES,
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
        allowed_biomes: OCEAN_BIOMES,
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
            note: "基岩版 30×30 区域（2/3 概率，玄武岩三角洲不生成）",
        },
        spacing: 30,
        separation: 4,
        salt: 30_084_232,
        rng: RngKind::NetherComplexBastion,
        allowed_biomes: &[],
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
            note: "末地外岛（距原点 ≥1024 格）",
        },
        spacing: 20,
        separation: 11,
        salt: 10_387_313,
        rng: RngKind::Mt19937Triangular,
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
    /// `"verified"` if the chunk is already generated in the active save and its biome matches,
    /// `"unexplored"` if not generated yet (pure seed math candidate).
    pub biome_status: String,
    pub biome_name: Option<String>,
}

pub fn list_structure_types() -> Vec<StructureTypeInfo> {
    STRUCTURE_SPECS.iter().map(|s| s.info.clone()).collect()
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

/// Searches Bedrock Edition (1.18–26.x) structure candidate coordinates around `(center_x, center_z)`.
/// If `session` is provided, already-generated chunks in LevelDB are cross-checked against actual
/// biome data so confirmed biome mismatches are filtered out and matches are marked `"verified"`.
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
    let radius = radius_blocks.clamp(256, 32_768);
    let radius_sq = (radius as i64) * (radius as i64);
    let limit = max_results.clamp(1, 500);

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
    let mut results = Vec::new();

    for spec in STRUCTURE_SPECS {
        if spec.info.dimension != dim_id {
            continue;
        }
        if !filter_set.is_empty() && !filter_set.contains(spec.info.id) {
            continue;
        }

        let min_rx = min_cx.div_euclid(spec.spacing) - 1;
        let max_rx = max_cx.div_euclid(spec.spacing) + 1;
        let min_rz = min_cz.div_euclid(spec.spacing) - 1;
        let max_rz = max_cz.div_euclid(spec.spacing) + 1;
        let range = (spec.spacing - spec.separation).max(1) as u32;

        for rz in min_rz..=max_rz {
            for rx in min_rx..=max_rx {
                let Some((ox, oz)) = sample_region_offset(world_seed, rx, rz, spec.salt, range, spec.rng)
                else {
                    continue;
                };
                let cx = rx * spec.spacing + ox;
                let cz = rz * spec.spacing + oz;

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

                // Cross-check real biome when the chunk already exists in the open world save
                let mut biome_status = "unexplored".to_string();
                let mut found_biome_name: Option<String> = None;
                let mut suggested_y = spec.info.suggested_y;

                if let (Some(sess), Some(idx)) = (session, chunk_index) {
                    if idx.contains(&(cx, cz)) {
                        if let Ok(Some(sum)) =
                            ChunkSurfaceSummary::decode_with_options(sess.db(), cx, cz, dim, 4, false)
                        {
                            let center_col = 8 * 16 + 8;
                            let bid = sum.biome_id[center_col];
                            found_biome_name = Some(biome_name(bid).to_string());
                            if dim == Dimension::Overworld && spec.info.suggested_y > 0 {
                                suggested_y = sum.surface_y[center_col] as i32;
                            }

                            if spec.rng == RngKind::NetherComplexBastion && bid == BASTION_EXCLUDED_BIOME {
                                // In Bedrock 1.18+, Bastions cannot spawn in Basalt Deltas
                                continue;
                            }

                            if spec.allowed_biomes.is_empty() || spec.allowed_biomes.contains(&bid) {
                                biome_status = "verified".to_string();
                            } else {
                                // Confirmed wrong biome in an already-generated chunk -> skip false positive!
                                continue;
                            }
                        }
                    }
                }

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
    }

    results.sort_by(|a, b| {
        a.distance
            .cmp(&b.distance)
            .then_with(|| a.structure_id.cmp(&b.structure_id))
    });
    results.truncate(limit);
    results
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
/// (Trial Chambers & Trail Ruins).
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
        // Java "hello".hashCode() == 99162322
        assert_eq!(parse_bedrock_seed("hello"), 99_162_322);
    }

    #[test]
    fn finds_deterministic_overworld_nether_and_end_structures() {
        let ow = find_structures(
            None,
            "12345",
            Dimension::Overworld,
            0,
            0,
            2048,
            &["village", "ancient_city", "trial_chamber", "desert_temple"],
            100,
        );
        assert!(!ow.is_empty());
        // Sorted by distance ascending
        for w in ow.windows(2) {
            assert!(w[0].distance <= w[1].distance);
        }
        // Must include both MT19937 (village) and Java LCG (trial_chamber)
        assert!(ow.iter().any(|s| s.structure_id == "village"));
        assert!(ow.iter().any(|s| s.structure_id == "trial_chamber"));

        let nether = find_structures(
            None,
            "12345",
            Dimension::Nether,
            0,
            0,
            2048,
            &["nether_fortress", "bastion"],
            50,
        );
        assert!(nether.iter().any(|s| s.structure_id == "nether_fortress"));
        assert!(nether.iter().any(|s| s.structure_id == "bastion"));

        let end = find_structures(
            None,
            "12345",
            Dimension::TheEnd,
            0,
            0,
            3000,
            &["end_city"],
            50,
        );
        assert!(!end.is_empty());
        // All End Cities must lie beyond central island (dist >= 1024 blocks)
        assert!(end.iter().all(|s| s.chunk_x * s.chunk_x + s.chunk_z * s.chunk_z >= 64 * 64));
    }

    #[test]
    fn fast_mt19937_matches_full_mt19937_first_four_outputs() {
        // Verify FastMt19937 produces exact standard MT19937 outputs for seed 5489
        let mut mt = FastMt19937::new(5489);
        assert_eq!(mt.next_u32(), 3_499_211_612);
        assert_eq!(mt.next_u32(), 581_869_302);
        assert_eq!(mt.next_u32(), 3_890_346_734);
        assert_eq!(mt.next_u32(), 3_586_334_585);
    }
}
