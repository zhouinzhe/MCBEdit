use mcbe_nbt::{LevelDat, NbtTag};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct WorldSettingsDto {
    pub level_name: String,
    pub game_type: i32,
    pub difficulty: i32,
    pub seed: String,
    pub commands_enabled: bool,
    pub has_been_loaded_in_creative: bool,
    pub spawn_x: i32,
    pub spawn_y: i32,
    pub spawn_z: i32,
    pub time: String,
    pub rain_level: f32,
    pub lightning_level: f32,
    pub keep_inventory: bool,
    pub mob_griefing: bool,
    pub do_daylight_cycle: bool,
    pub do_weather_cycle: bool,
    pub do_mob_spawning: bool,
    pub show_coordinates: bool,
    pub pvp: bool,
    pub natural_regeneration: bool,
    pub random_tick_speed: i32,
    pub storage_version: i32,
    pub last_opened_version: String,
}

pub fn read_world_settings(ld: &LevelDat) -> WorldSettingsDto {
    let r = &ld.root;
    let last_opened_version = r
        .get_list("lastOpenedWithVersion")
        .map(|l| {
            l.items
                .iter()
                .filter_map(|t| match t {
                    NbtTag::Int(v) => Some(v.to_string()),
                    _ => None,
                })
                .take(3)
                .collect::<Vec<_>>()
                .join(".")
        })
        .filter(|s| !s.is_empty())
        .or_else(|| r.get_str("InventoryVersion").map(|s| s.to_string()))
        .unwrap_or_else(|| "Unknown".to_string());

    WorldSettingsDto {
        level_name: r.get_str("LevelName").unwrap_or("Bedrock World").to_string(),
        game_type: r.get_int("GameType").unwrap_or(0),
        difficulty: r.get_int("Difficulty").unwrap_or(2),
        seed: r.get_long("RandomSeed").unwrap_or(0).to_string(),
        commands_enabled: r.get_bool("commandsEnabled").unwrap_or(false),
        has_been_loaded_in_creative: r.get_bool("hasBeenLoadedInCreative").unwrap_or(false),
        spawn_x: r.get_int("SpawnX").unwrap_or(0),
        spawn_y: r.get_int("SpawnY").unwrap_or(64),
        spawn_z: r.get_int("SpawnZ").unwrap_or(0),
        time: r.get_long("Time").unwrap_or(0).to_string(),
        rain_level: r.get_float("rainLevel").unwrap_or(0.0),
        lightning_level: r.get_float("lightningLevel").unwrap_or(0.0),
        keep_inventory: r.get_bool("keepinventory").unwrap_or(false),
        mob_griefing: r.get_bool("mobgriefing").unwrap_or(true),
        do_daylight_cycle: r.get_bool("dodaylightcycle").unwrap_or(true),
        do_weather_cycle: r.get_bool("doweathercycle").unwrap_or(true),
        do_mob_spawning: r.get_bool("domobspawning").unwrap_or(true),
        show_coordinates: r.get_bool("showcoordinates").unwrap_or(true),
        pvp: r.get_bool("pvp").unwrap_or(true),
        natural_regeneration: r.get_bool("naturalregeneration").unwrap_or(true),
        random_tick_speed: r.get_int("randomtickspeed").unwrap_or(1),
        storage_version: ld.storage_version,
        last_opened_version,
    }
}

pub fn apply_world_settings(ld: &mut LevelDat, dto: &WorldSettingsDto) {
    let r = &mut ld.root;
    r.insert("LevelName", NbtTag::String(dto.level_name.clone()));
    r.insert("GameType", NbtTag::Int(dto.game_type));
    r.insert("Difficulty", NbtTag::Int(dto.difficulty));
    if let Ok(seed) = dto.seed.trim().parse::<i64>() {
        r.insert("RandomSeed", NbtTag::Long(seed));
    }
    r.insert(
        "commandsEnabled",
        NbtTag::Byte(if dto.commands_enabled { 1 } else { 0 }),
    );
    r.insert(
        "hasBeenLoadedInCreative",
        NbtTag::Byte(if dto.has_been_loaded_in_creative { 1 } else { 0 }),
    );
    r.insert("SpawnX", NbtTag::Int(dto.spawn_x));
    r.insert("SpawnY", NbtTag::Int(dto.spawn_y));
    r.insert("SpawnZ", NbtTag::Int(dto.spawn_z));
    if let Ok(time) = dto.time.trim().parse::<i64>() {
        r.insert("Time", NbtTag::Long(time));
    }
    r.insert("rainLevel", NbtTag::Float(dto.rain_level));
    r.insert("lightningLevel", NbtTag::Float(dto.lightning_level));
    r.insert(
        "keepinventory",
        NbtTag::Byte(if dto.keep_inventory { 1 } else { 0 }),
    );
    r.insert(
        "mobgriefing",
        NbtTag::Byte(if dto.mob_griefing { 1 } else { 0 }),
    );
    r.insert(
        "dodaylightcycle",
        NbtTag::Byte(if dto.do_daylight_cycle { 1 } else { 0 }),
    );
    r.insert(
        "doweathercycle",
        NbtTag::Byte(if dto.do_weather_cycle { 1 } else { 0 }),
    );
    r.insert(
        "domobspawning",
        NbtTag::Byte(if dto.do_mob_spawning { 1 } else { 0 }),
    );
    r.insert(
        "showcoordinates",
        NbtTag::Byte(if dto.show_coordinates { 1 } else { 0 }),
    );
    r.insert("pvp", NbtTag::Byte(if dto.pvp { 1 } else { 0 }));
    r.insert(
        "naturalregeneration",
        NbtTag::Byte(if dto.natural_regeneration { 1 } else { 0 }),
    );
    r.insert("randomtickspeed", NbtTag::Int(dto.random_tick_speed));
}
