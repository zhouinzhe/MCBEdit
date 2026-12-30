use mcbe_nbt::{NbtCompound, NbtList, NbtTag};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct EnchantmentDto {
    pub id: i16,
    pub level: i16,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct ItemSlotDto {
    pub slot: u8,
    pub name: String,
    pub count: u8,
    pub damage: i16,
    #[serde(default)]
    pub custom_name: Option<String>,
    #[serde(default)]
    pub lore: Vec<String>,
    #[serde(default)]
    pub enchantments: Vec<EnchantmentDto>,
    #[serde(default)]
    pub unbreakable: bool,
    #[serde(default)]
    pub keep_on_death: bool,
    #[serde(default)]
    pub nested_items: Vec<ItemSlotDto>,
}

impl ItemSlotDto {
    pub fn empty(slot: u8) -> Self {
        Self {
            slot,
            name: String::new(),
            count: 0,
            damage: 0,
            custom_name: None,
            lore: Vec::new(),
            enchantments: Vec::new(),
            unbreakable: false,
            keep_on_death: false,
            nested_items: Vec::new(),
        }
    }

    pub fn is_empty(&self) -> bool {
        self.name.trim().is_empty() || self.count == 0
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlayerSummaryDto {
    pub key: String,
    pub display_name: String,
    pub dimension: i32,
    pub pos_x: f32,
    pub pos_y: f32,
    pub pos_z: f32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlayerProfileDto {
    pub key: String,
    pub display_name: String,
    pub pos_x: f32,
    pub pos_y: f32,
    pub pos_z: f32,
    pub dimension: i32,
    pub spawn_x: i32,
    pub spawn_y: i32,
    pub spawn_z: i32,
    pub spawn_dimension: i32,
    pub player_level: i32,
    pub xp_progress: f32,
    pub game_mode: i32,
    pub health: f32,
    pub hunger: f32,
    pub inventory: Vec<ItemSlotDto>,
    pub armor: Vec<ItemSlotDto>,
    pub offhand: Vec<ItemSlotDto>,
    pub ender_chest: Vec<ItemSlotDto>,
}

fn is_damageable_item(name: &str) -> bool {
    let s = name.strip_prefix("minecraft:").unwrap_or(name);
    s.ends_with("_sword")
        || s.ends_with("_pickaxe")
        || s.ends_with("_axe")
        || s.ends_with("_shovel")
        || s.ends_with("_hoe")
        || s.ends_with("_helmet")
        || s.ends_with("_chestplate")
        || s.ends_with("_leggings")
        || s.ends_with("_boots")
        || s.ends_with("_spear")
        || matches!(
            s,
            "bow"
                | "crossbow"
                | "trident"
                | "mace"
                | "shield"
                | "elytra"
                | "fishing_rod"
                | "flint_and_steel"
                | "shears"
                | "brush"
                | "carrot_on_a_stick"
                | "warped_fungus_on_a_stick"
                | "turtle_helmet"
                | "wolf_armor"
        )
}

pub fn decode_item_compound(comp: &NbtCompound, fallback_slot: u8) -> ItemSlotDto {
    let slot = comp.get_byte("Slot").map(|b| b as u8).unwrap_or(fallback_slot);
    let name = comp.get_str("Name").unwrap_or("").to_string();
    let count = comp.get_byte("Count").map(|b| b as u8).unwrap_or(0);
    let mut damage = comp.get_short("Damage").unwrap_or(0);

    let mut custom_name = None;
    let mut lore = Vec::new();
    let mut enchantments = Vec::new();
    let mut unbreakable = false;
    let mut keep_on_death = false;
    let mut nested_items = Vec::new();

    if let Some(tag) = comp.get_compound("tag") {
        // Modern Bedrock 1.18-26.x stores tool/armor wear in tag.Damage (Int)
        if damage == 0 {
            if let Some(tag_dmg) = tag.get_int("Damage") {
                damage = tag_dmg.clamp(i16::MIN as i32, i16::MAX as i32) as i16;
            }
        }
        if let Some(display) = tag.get_compound("display") {
            custom_name = display.get_str("Name").map(|s| s.to_string());
            if let Some(lore_list) = display.get_list("Lore") {
                for l in &lore_list.items {
                    if let NbtTag::String(s) = l {
                        lore.push(s.clone());
                    }
                }
            }
        }
        if let Some(ench_list) = tag.get_list("ench") {
            for e in &ench_list.items {
                if let Some(ec) = e.as_compound() {
                    let id = ec.get_short("id").unwrap_or(0);
                    let lvl = ec.get_short("lvl").unwrap_or(1);
                    enchantments.push(EnchantmentDto { id, level: lvl });
                }
            }
        }
        unbreakable = tag.get_bool("Unbreakable").unwrap_or(false);
        keep_on_death = tag.get_bool("minecraft:keep_on_death").unwrap_or(false);

        // Shulker Box nested items (`tag.Items`) or Bundle (`tag.storage_item_component_content`)
        if let Some(items_list) = tag
            .get_list("Items")
            .or_else(|| tag.get_list("storage_item_component_content"))
        {
            for (i, item_tag) in items_list.items.iter().enumerate() {
                if let Some(ic) = item_tag.as_compound() {
                    nested_items.push(decode_item_compound(ic, i as u8));
                }
            }
        }
    }

    ItemSlotDto {
        slot,
        name,
        count,
        damage,
        custom_name,
        lore,
        enchantments,
        unbreakable,
        keep_on_death,
        nested_items,
    }
}

/// Encodes an `ItemSlotDto` into a Bedrock item NBT Compound, optionally merging with an existing
/// compound to preserve extra game/addon tags (`Block`, `Trim`, `RepairCost`, etc.).
pub fn encode_item_compound(
    dto: &ItemSlotDto,
    existing: Option<&NbtCompound>,
    include_slot: bool,
) -> NbtCompound {
    let mut comp = if let Some(old) = existing {
        if old.get_str("Name").unwrap_or("") == dto.name {
            old.clone()
        } else {
            NbtCompound::new()
        }
    } else {
        NbtCompound::new()
    };

    if dto.is_empty() {
        comp = NbtCompound::new();
        comp.insert("Count", NbtTag::Byte(0));
        comp.insert("Damage", NbtTag::Short(0));
        comp.insert("Name", NbtTag::String(String::new()));
        if include_slot {
            comp.insert("Slot", NbtTag::Byte(dto.slot as i8));
        }
        comp.insert("WasPickedUp", NbtTag::Byte(0));
        return comp;
    }

    let full_name = if dto.name.contains(':') {
        dto.name.clone()
    } else {
        format!("minecraft:{}", dto.name)
    };

    let mut tag = comp.get_compound("tag").cloned().unwrap_or_default();
    let use_tag_damage = tag.get("Damage").is_some() || is_damageable_item(&full_name);

    comp.insert("Count", NbtTag::Byte(dto.count as i8));
    if use_tag_damage {
        comp.insert("Damage", NbtTag::Short(0));
        if dto.damage != 0 {
            tag.insert("Damage", NbtTag::Int(dto.damage as i32));
        } else {
            tag.remove("Damage");
        }
    } else {
        comp.insert("Damage", NbtTag::Short(dto.damage));
    }
    comp.insert("Name", NbtTag::String(full_name.clone()));
    if include_slot {
        comp.insert("Slot", NbtTag::Byte(dto.slot as i8));
    }
    if comp.get("WasPickedUp").is_none() {
        comp.insert("WasPickedUp", NbtTag::Byte(0));
    }

    // Custom display name & lore
    if dto.custom_name.as_deref().map(|s| !s.is_empty()).unwrap_or(false) || !dto.lore.is_empty() {
        let mut display = tag.get_compound("display").cloned().unwrap_or_default();
        if let Some(ref cn) = dto.custom_name {
            if !cn.is_empty() {
                display.insert("Name", NbtTag::String(cn.clone()));
            } else {
                display.remove("Name");
            }
        } else {
            display.remove("Name");
        }
        if !dto.lore.is_empty() {
            display.insert("Lore", NbtTag::List(NbtList::of_strings(dto.lore.clone())));
        } else {
            display.remove("Lore");
        }
        tag.insert("display", NbtTag::Compound(display));
    } else if let Some(display) = tag.get_compound_mut("display") {
        display.remove("Name");
        display.remove("Lore");
        if display.is_empty() {
            tag.remove("display");
        }
    }

    // Enchantments
    if !dto.enchantments.is_empty() {
        let ench_compounds: Vec<NbtCompound> = dto
            .enchantments
            .iter()
            .map(|e| {
                let mut ec = NbtCompound::new();
                ec.insert("id", NbtTag::Short(e.id));
                ec.insert("lvl", NbtTag::Short(e.level));
                ec
            })
            .collect();
        tag.insert("ench", NbtTag::List(NbtList::of_compounds(ench_compounds)));
    } else {
        tag.remove("ench");
    }

    if dto.unbreakable {
        tag.insert("Unbreakable", NbtTag::Byte(1));
    } else {
        tag.remove("Unbreakable");
    }

    if dto.keep_on_death {
        tag.insert("minecraft:keep_on_death", NbtTag::Byte(1));
    } else {
        tag.remove("minecraft:keep_on_death");
    }

    // Nested container items (Shulker Box or Bundle)
    if !dto.nested_items.is_empty() {
        let is_bundle = full_name.contains("bundle");
        let target_key = if is_bundle {
            "storage_item_component_content"
        } else {
            "Items"
        };
        let encoded_nested: Vec<NbtCompound> = dto
            .nested_items
            .iter()
            .filter(|i| !i.is_empty())
            .map(|i| encode_item_compound(i, None, true))
            .collect();
        tag.insert(
            target_key,
            NbtTag::List(NbtList::of_compounds(encoded_nested)),
        );
    }

    if !tag.is_empty() {
        comp.insert("tag", NbtTag::Compound(tag));
    } else {
        comp.remove("tag");
    }

    comp
}

fn read_slot_list(player: &NbtCompound, key: &str, fixed_size: usize) -> Vec<ItemSlotDto> {
    let mut slots: Vec<ItemSlotDto> = (0..fixed_size)
        .map(|i| ItemSlotDto::empty(i as u8))
        .collect();
    if let Some(list) = player.get_list(key) {
        for (i, item) in list.items.iter().enumerate() {
            if let Some(comp) = item.as_compound() {
                let mut decoded = decode_item_compound(comp, i as u8);
                let idx = if comp.get_byte("Slot").is_some() {
                    decoded.slot as usize
                } else {
                    i
                };
                if idx < fixed_size {
                    decoded.slot = idx as u8;
                    slots[idx] = decoded;
                }
            }
        }
    }
    slots
}

fn write_slot_list(
    player: &mut NbtCompound,
    key: &str,
    slots: &[ItemSlotDto],
    include_slot: bool,
    sparse_only_non_empty: bool,
) {
    let existing_map: std::collections::HashMap<u8, NbtCompound> = player
        .get_list(key)
        .map(|l| {
            l.items
                .iter()
                .enumerate()
                .filter_map(|(i, t)| {
                    let c = t.as_compound()?;
                    let s = c.get_byte("Slot").map(|b| b as u8).unwrap_or(i as u8);
                    Some((s, c.clone()))
                })
                .collect()
        })
        .unwrap_or_default();

    let mut out = Vec::new();
    for slot_dto in slots {
        if sparse_only_non_empty && slot_dto.is_empty() {
            continue;
        }
        let existing = existing_map.get(&slot_dto.slot);
        out.push(encode_item_compound(slot_dto, existing, include_slot));
    }

    player.insert(key, NbtTag::List(NbtList::of_compounds(out)));
}

fn get_pos(player: &NbtCompound) -> (f32, f32, f32) {
    if let Some(pos) = player.get_list("Pos") {
        let f = |i: usize| match pos.items.get(i) {
            Some(NbtTag::Float(v)) => *v,
            Some(NbtTag::Double(v)) => *v as f32,
            _ => 0.0,
        };
        return (f(0), f(1), f(2));
    }
    (0.0, 64.0, 0.0)
}

fn get_attribute(player: &NbtCompound, attr_name: &str, default_val: f32) -> f32 {
    if let Some(attrs) = player.get_list("Attributes") {
        for item in &attrs.items {
            if let Some(c) = item.as_compound() {
                if c.get_str("Name") == Some(attr_name) {
                    return c.get_float("Current").unwrap_or(default_val);
                }
            }
        }
    }
    default_val
}

fn set_attribute(player: &mut NbtCompound, attr_name: &str, val: f32) {
    if let Some(attrs) = player.get_list_mut("Attributes") {
        for item in &mut attrs.items {
            if let Some(c) = item.as_compound_mut() {
                if c.get_str("Name") == Some(attr_name) {
                    c.insert("Current", NbtTag::Float(val));
                    return;
                }
            }
        }
    }
}

fn format_player_display_name(key: &str) -> String {
    if key == "~local_player" {
        return "本地玩家 (~local_player)".to_string();
    }
    if let Some(rest) = key.strip_prefix("player_server_") {
        if rest.len() > 14 {
            let head = &rest[..6];
            let tail = &rest[rest.len() - 4..];
            return format!("联机玩家 ({head}…{tail})");
        }
        return format!("联机玩家 ({rest})");
    }
    key.to_string()
}

pub fn read_player_summary(key: &str, player: &NbtCompound) -> PlayerSummaryDto {
    let (pos_x, pos_y, pos_z) = get_pos(player);
    PlayerSummaryDto {
        key: key.to_string(),
        display_name: format_player_display_name(key),
        dimension: player.get_int("DimensionId").unwrap_or(0),
        pos_x,
        pos_y,
        pos_z,
    }
}

pub fn read_player_profile(key: &str, player: &NbtCompound) -> PlayerProfileDto {
    let (pos_x, pos_y, pos_z) = get_pos(player);

    PlayerProfileDto {
        key: key.to_string(),
        display_name: format_player_display_name(key),
        pos_x,
        pos_y,
        pos_z,
        dimension: player.get_int("DimensionId").unwrap_or(0),
        spawn_x: player.get_int("SpawnX").unwrap_or(0),
        spawn_y: player.get_int("SpawnY").unwrap_or(64),
        spawn_z: player.get_int("SpawnZ").unwrap_or(0),
        spawn_dimension: player.get_int("SpawnDimension").unwrap_or(0),
        player_level: player.get_int("PlayerLevel").unwrap_or(0),
        xp_progress: player.get_float("PlayerLevelProgress").unwrap_or(0.0),
        game_mode: player.get_int("PlayerGameMode").unwrap_or(0),
        health: get_attribute(player, "minecraft:health", 20.0),
        hunger: get_attribute(player, "minecraft:player.hunger", 20.0),
        inventory: read_slot_list(player, "Inventory", 36),
        armor: read_slot_list(player, "Armor", 4),
        offhand: read_slot_list(player, "Offhand", 1),
        ender_chest: read_slot_list(player, "EnderChestInventory", 27),
    }
}

pub fn apply_player_profile(player: &mut NbtCompound, dto: &PlayerProfileDto) {
    player.insert(
        "Pos",
        NbtTag::List(NbtList::of_floats(vec![dto.pos_x, dto.pos_y, dto.pos_z])),
    );
    player.insert("DimensionId", NbtTag::Int(dto.dimension));
    player.insert("SpawnX", NbtTag::Int(dto.spawn_x));
    player.insert("SpawnY", NbtTag::Int(dto.spawn_y));
    player.insert("SpawnZ", NbtTag::Int(dto.spawn_z));
    player.insert("SpawnDimension", NbtTag::Int(dto.spawn_dimension));
    player.insert("PlayerLevel", NbtTag::Int(dto.player_level));
    player.insert("PlayerLevelProgress", NbtTag::Float(dto.xp_progress));
    player.insert("PlayerGameMode", NbtTag::Int(dto.game_mode));

    set_attribute(player, "minecraft:health", dto.health);
    set_attribute(player, "minecraft:player.hunger", dto.hunger);

    write_slot_list(player, "Inventory", &dto.inventory, true, false);
    write_slot_list(player, "Armor", &dto.armor, false, false);
    write_slot_list(player, "Offhand", &dto.offhand, false, false);
    write_slot_list(player, "EnderChestInventory", &dto.ender_chest, true, true);
}
