use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
#[repr(i32)]
pub enum Dimension {
    Overworld = 0,
    Nether = 1,
    TheEnd = 2,
}

impl Dimension {
    pub fn from_i32(v: i32) -> Option<Self> {
        match v {
            0 => Some(Self::Overworld),
            1 => Some(Self::Nether),
            2 => Some(Self::TheEnd),
            _ => None,
        }
    }

    pub fn min_y(self) -> i32 {
        match self {
            Dimension::Overworld => -64,
            Dimension::Nether => 0,
            Dimension::TheEnd => 0,
        }
    }

    pub fn max_y(self) -> i32 {
        match self {
            Dimension::Overworld => 319,
            Dimension::Nether => 127,
            Dimension::TheEnd => 255,
        }
    }

    pub fn min_subchunk_y(self) -> i8 {
        (self.min_y() >> 4) as i8
    }

    pub fn max_subchunk_y(self) -> i8 {
        (self.max_y() >> 4) as i8
    }
}

/// Minecraft Bedrock LevelDB chunk tag bytes (1.18–26.x).
pub mod chunk_tag {
    pub const DATA_3D: u8 = 43; // 0x2B - 1.18+ heightmap + 3D biome palette
    pub const VERSION: u8 = 44; // 0x2C - Modern chunk version
    pub const DATA_2D: u8 = 45; // 0x2D - Pre-1.18 heightmap + 2D biomes
    pub const DATA_2D_LEGACY: u8 = 46;
    pub const SUBCHUNK_PREFIX: u8 = 47; // 0x2F - followed by subchunk_y: i8
    pub const LEGACY_TERRAIN: u8 = 48;
    pub const BLOCK_ENTITY: u8 = 49; // 0x31 - concatenated LE NBT compounds
    pub const ENTITY_LEGACY: u8 = 50; // 0x32 - pre-1.18.30 entities
    pub const PENDING_TICKS: u8 = 51;
    pub const FINALIZED_STATE: u8 = 54;
    pub const RANDOM_TICKS: u8 = 58;
    pub const VERSION_LEGACY: u8 = 118; // 0x76
}

pub const LOCAL_PLAYER_KEY: &[u8] = b"~local_player";
pub const PLAYER_SERVER_PREFIX: &[u8] = b"player_server_";
pub const DIGP_PREFIX: &[u8] = b"digp";
pub const ACTOR_PREFIX: &[u8] = b"actorprefix";

/// Builds a chunk LevelDB key for a given coordinate, dimension, and tag byte.
pub fn chunk_key(cx: i32, cz: i32, dim: Dimension, tag: u8) -> Vec<u8> {
    match dim {
        Dimension::Overworld => {
            let mut k = Vec::with_capacity(9);
            k.extend_from_slice(&cx.to_le_bytes());
            k.extend_from_slice(&cz.to_le_bytes());
            k.push(tag);
            k
        }
        _ => {
            let mut k = Vec::with_capacity(13);
            k.extend_from_slice(&cx.to_le_bytes());
            k.extend_from_slice(&cz.to_le_bytes());
            k.extend_from_slice(&(dim as i32).to_le_bytes());
            k.push(tag);
            k
        }
    }
}

/// Builds a SubChunkPrefix (0x2F) key for `(cx, cz, dim, subchunk_y)`.
pub fn subchunk_key(cx: i32, cz: i32, dim: Dimension, subchunk_y: i8) -> Vec<u8> {
    let mut k = chunk_key(cx, cz, dim, chunk_tag::SUBCHUNK_PREFIX);
    k.push(subchunk_y as u8);
    k
}

/// Builds the 1.18.30–26.x actor digest key (`digp<cx><cz>[dim]`).
pub fn digp_key(cx: i32, cz: i32, dim: Dimension) -> Vec<u8> {
    let mut k = Vec::with_capacity(if dim == Dimension::Overworld { 12 } else { 16 });
    k.extend_from_slice(DIGP_PREFIX);
    k.extend_from_slice(&cx.to_le_bytes());
    k.extend_from_slice(&cz.to_le_bytes());
    if dim != Dimension::Overworld {
        k.extend_from_slice(&(dim as i32).to_le_bytes());
    }
    k
}

/// Builds the 1.18.30–26.x individual actor key (`actorprefix<8-byte unique_id>`).
pub fn actor_key(unique_id_bytes: &[u8; 8]) -> Vec<u8> {
    let mut k = Vec::with_capacity(ACTOR_PREFIX.len() + 8);
    k.extend_from_slice(ACTOR_PREFIX);
    k.extend_from_slice(unique_id_bytes);
    k
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ParsedChunkKey {
    pub cx: i32,
    pub cz: i32,
    pub dim: Dimension,
    pub tag: u8,
    pub subchunk_y: Option<i8>,
}

/// Attempts to parse an arbitrary LevelDB key as a Bedrock chunk key.
/// Carefully avoids misclassifying ASCII keys such as `~local_player`, `digp...`, `scoreboard`, etc.
pub fn parse_chunk_key(key: &[u8]) -> Option<ParsedChunkKey> {
    // Reject known ASCII keys that happen to be 9/10/13/14 bytes long.
    // IMPORTANT: Never use a 1-byte prefix like `b"~"` (0x7E = 126), because that matches
    // valid little-endian chunk X coordinates where `(cx & 0xFF) == 126` (cx = 126, -130, 382...).
    if key == LOCAL_PLAYER_KEY
        || key.starts_with(b"digp")
        || key.starts_with(b"actor")
        || key.starts_with(b"player")
        || key.starts_with(b"map_")
        || key.starts_with(b"VILLAGE_")
        || key.starts_with(b"tickingarea_")
        || key.starts_with(b"structuretemplate_")
        || key == b"scoreboard"
        || key == b"mobevents"
        || key == b"Overworld"
        || key == b"Nether"
        || key == b"TheEnd"
        || key == b"BiomeData"
        || key == b"portals"
        || key == b"schedulerWT"
    {
        return None;
    }

    match key.len() {
        9 => {
            let tag = key[8];
            if !is_known_chunk_tag(tag) {
                return None;
            }
            let cx = i32::from_le_bytes(key[0..4].try_into().unwrap());
            let cz = i32::from_le_bytes(key[4..8].try_into().unwrap());
            Some(ParsedChunkKey {
                cx,
                cz,
                dim: Dimension::Overworld,
                tag,
                subchunk_y: None,
            })
        }
        10 => {
            let tag = key[8];
            if tag != chunk_tag::SUBCHUNK_PREFIX {
                return None;
            }
            let cx = i32::from_le_bytes(key[0..4].try_into().unwrap());
            let cz = i32::from_le_bytes(key[4..8].try_into().unwrap());
            let subchunk_y = key[9] as i8;
            Some(ParsedChunkKey {
                cx,
                cz,
                dim: Dimension::Overworld,
                tag,
                subchunk_y: Some(subchunk_y),
            })
        }
        13 => {
            let dim_raw = i32::from_le_bytes(key[8..12].try_into().unwrap());
            let dim = Dimension::from_i32(dim_raw)?;
            if dim == Dimension::Overworld {
                return None;
            }
            let tag = key[12];
            if !is_known_chunk_tag(tag) {
                return None;
            }
            let cx = i32::from_le_bytes(key[0..4].try_into().unwrap());
            let cz = i32::from_le_bytes(key[4..8].try_into().unwrap());
            Some(ParsedChunkKey {
                cx,
                cz,
                dim,
                tag,
                subchunk_y: None,
            })
        }
        14 => {
            let dim_raw = i32::from_le_bytes(key[8..12].try_into().unwrap());
            let dim = Dimension::from_i32(dim_raw)?;
            if dim == Dimension::Overworld {
                return None;
            }
            let tag = key[12];
            if tag != chunk_tag::SUBCHUNK_PREFIX {
                return None;
            }
            let cx = i32::from_le_bytes(key[0..4].try_into().unwrap());
            let cz = i32::from_le_bytes(key[4..8].try_into().unwrap());
            let subchunk_y = key[13] as i8;
            Some(ParsedChunkKey {
                cx,
                cz,
                dim,
                tag,
                subchunk_y: Some(subchunk_y),
            })
        }
        _ => None,
    }
}

fn is_known_chunk_tag(tag: u8) -> bool {
    matches!(tag, 43..=65 | 118)
}

/// Checks if a LevelDB key belongs to the specified `(cx, cz, dim)` chunk (for chunk pruning).
pub fn key_belongs_to_chunk(key: &[u8], cx: i32, cz: i32, dim: Dimension) -> bool {
    if let Some(parsed) = parse_chunk_key(key) {
        return parsed.cx == cx && parsed.cz == cz && parsed.dim == dim;
    }
    // Also match digp actor digest keys for this chunk
    let expected_digp = digp_key(cx, cz, dim);
    key == expected_digp.as_slice()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_chunk_x_126_without_tilde_collision() {
        let k1 = subchunk_key(126, 0, Dimension::Overworld, 4);
        assert_eq!(k1[0], b'~');
        let p1 = parse_chunk_key(&k1).expect("cx=126 subchunk must parse");
        assert_eq!(p1.cx, 126);
        assert_eq!(p1.cz, 0);
        assert_eq!(p1.subchunk_y, Some(4));

        let k2 = subchunk_key(-130, 5, Dimension::Overworld, -4);
        assert_eq!(k2[0], b'~');
        let p2 = parse_chunk_key(&k2).expect("cx=-130 subchunk must parse");
        assert_eq!(p2.cx, -130);
        assert_eq!(p2.cz, 5);
        assert_eq!(p2.subchunk_y, Some(-4));

        assert!(parse_chunk_key(LOCAL_PLAYER_KEY).is_none());
    }
}
