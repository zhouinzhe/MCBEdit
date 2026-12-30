use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MapMarkerDto {
    /// `"player"`, `"spawn"`, `"block_entity"`, `"actor"`
    pub kind: String,
    /// Stable identifier (e.g. `"~local_player"`, actor hex ID, or `"cx,cz,dim,idx"` for block entity)
    pub id: String,
    pub label: String,
    pub x: f32,
    pub y: f32,
    pub z: f32,
    pub dimension: i32,
    pub chunk_x: i32,
    pub chunk_z: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BlockInspectDto {
    pub block_x: i32,
    pub block_z: i32,
    pub chunk_x: i32,
    pub chunk_z: i32,
    pub dimension: i32,
    pub generated: bool,
    pub surface_block: String,
    pub surface_y: i32,
    pub biome_id: i32,
    pub biome_name: String,
    pub is_slime_chunk: bool,
    pub block_entities: Vec<MapMarkerDto>,
    pub actors: Vec<MapMarkerDto>,
}

pub fn hex_encode(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

pub fn hex_decode_8(hex: &str) -> Option<[u8; 8]> {
    if hex.len() != 16 {
        return None;
    }
    let mut out = [0u8; 8];
    for i in 0..8 {
        out[i] = u8::from_str_radix(&hex[i * 2..i * 2 + 2], 16).ok()?;
    }
    Some(out)
}
