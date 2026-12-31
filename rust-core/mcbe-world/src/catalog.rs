use std::sync::OnceLock;

use serde::Serialize;

#[derive(Debug, Clone, Serialize)]
pub struct ItemCatalogEntry {
    pub id: &'static str,
    pub zh_name: &'static str,
    pub en_name: &'static str,
    pub category: &'static str,
    pub max_stack: u8,
}

#[derive(Debug, Clone, Serialize)]
pub struct EnchantmentDef {
    pub id: i16,
    pub key: &'static str,
    pub zh_name: &'static str,
    pub max_vanilla_level: i16,
}

const ITEMS_CATALOG_TSV: &str = include_str!("items_catalog.tsv");
static ITEM_CATALOG_CACHE: OnceLock<Vec<ItemCatalogEntry>> = OnceLock::new();

/// Complete Minecraft Bedrock 1.21–26.x item catalog (1,450+ items, Chinese + English searchable).
/// Users can also enter ANY custom/addon `namespace:item_id` freely.
pub fn item_catalog() -> &'static [ItemCatalogEntry] {
    ITEM_CATALOG_CACHE.get_or_init(|| {
        let mut out = Vec::with_capacity(1500);
        for line in ITEMS_CATALOG_TSV.lines() {
            let trimmed = line.trim();
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            let mut parts = trimmed.split('\t');
            let (Some(id), Some(zh_name), Some(en_name), Some(category), Some(stack_str)) = (
                parts.next(),
                parts.next(),
                parts.next(),
                parts.next(),
                parts.next(),
            ) else {
                continue;
            };
            let max_stack = stack_str.parse::<u8>().unwrap_or(64);
            out.push(ItemCatalogEntry {
                id,
                zh_name,
                en_name,
                category,
                max_stack,
            });
        }
        out
    })
}

/// Complete Minecraft Bedrock numeric enchantment ID table (through 1.21–26.x including Mace enchants).
pub const ENCHANTMENTS: &[EnchantmentDef] = &[
    EnchantmentDef { id: 0, key: "protection", zh_name: "保护", max_vanilla_level: 4 },
    EnchantmentDef { id: 1, key: "fire_protection", zh_name: "火焰保护", max_vanilla_level: 4 },
    EnchantmentDef { id: 2, key: "feather_falling", zh_name: "摔落保护", max_vanilla_level: 4 },
    EnchantmentDef { id: 3, key: "blast_protection", zh_name: "爆炸保护", max_vanilla_level: 4 },
    EnchantmentDef { id: 4, key: "projectile_protection", zh_name: "弹射物保护", max_vanilla_level: 4 },
    EnchantmentDef { id: 5, key: "thorns", zh_name: "荆棘", max_vanilla_level: 3 },
    EnchantmentDef { id: 6, key: "respiration", zh_name: "水下呼吸", max_vanilla_level: 3 },
    EnchantmentDef { id: 7, key: "depth_strider", zh_name: "深海探索者", max_vanilla_level: 3 },
    EnchantmentDef { id: 8, key: "aqua_affinity", zh_name: "水下速掘", max_vanilla_level: 1 },
    EnchantmentDef { id: 9, key: "sharpness", zh_name: "锋利", max_vanilla_level: 5 },
    EnchantmentDef { id: 10, key: "smite", zh_name: "亡灵杀手", max_vanilla_level: 5 },
    EnchantmentDef { id: 11, key: "bane_of_arthropods", zh_name: "节肢杀手", max_vanilla_level: 5 },
    EnchantmentDef { id: 12, key: "knockback", zh_name: "击退", max_vanilla_level: 2 },
    EnchantmentDef { id: 13, key: "fire_aspect", zh_name: "火焰附加", max_vanilla_level: 2 },
    EnchantmentDef { id: 14, key: "looting", zh_name: "抢夺", max_vanilla_level: 3 },
    EnchantmentDef { id: 15, key: "efficiency", zh_name: "效率", max_vanilla_level: 5 },
    EnchantmentDef { id: 16, key: "silk_touch", zh_name: "精准采集", max_vanilla_level: 1 },
    EnchantmentDef { id: 17, key: "unbreaking", zh_name: "耐久", max_vanilla_level: 3 },
    EnchantmentDef { id: 18, key: "fortune", zh_name: "时运", max_vanilla_level: 3 },
    EnchantmentDef { id: 19, key: "power", zh_name: "力量", max_vanilla_level: 5 },
    EnchantmentDef { id: 20, key: "punch", zh_name: "冲击", max_vanilla_level: 2 },
    EnchantmentDef { id: 21, key: "flame", zh_name: "火矢", max_vanilla_level: 1 },
    EnchantmentDef { id: 22, key: "infinity", zh_name: "无限", max_vanilla_level: 1 },
    EnchantmentDef { id: 23, key: "luck_of_the_sea", zh_name: "海之眷顾", max_vanilla_level: 3 },
    EnchantmentDef { id: 24, key: "lure", zh_name: "饵钓", max_vanilla_level: 3 },
    EnchantmentDef { id: 25, key: "frost_walker", zh_name: "冰霜行者", max_vanilla_level: 2 },
    EnchantmentDef { id: 26, key: "mending", zh_name: "经验修补", max_vanilla_level: 1 },
    EnchantmentDef { id: 27, key: "binding", zh_name: "绑定诅咒", max_vanilla_level: 1 },
    EnchantmentDef { id: 28, key: "vanishing", zh_name: "消失诅咒", max_vanilla_level: 1 },
    EnchantmentDef { id: 29, key: "impaling", zh_name: "穿刺", max_vanilla_level: 5 },
    EnchantmentDef { id: 30, key: "riptide", zh_name: "激流", max_vanilla_level: 3 },
    EnchantmentDef { id: 31, key: "loyalty", zh_name: "忠诚", max_vanilla_level: 3 },
    EnchantmentDef { id: 32, key: "channeling", zh_name: "引雷", max_vanilla_level: 1 },
    EnchantmentDef { id: 33, key: "multishot", zh_name: "多重射击", max_vanilla_level: 1 },
    EnchantmentDef { id: 34, key: "piercing", zh_name: "穿透", max_vanilla_level: 4 },
    EnchantmentDef { id: 35, key: "quick_charge", zh_name: "快速装填", max_vanilla_level: 3 },
    EnchantmentDef { id: 36, key: "soul_speed", zh_name: "灵魂疾行", max_vanilla_level: 3 },
    EnchantmentDef { id: 37, key: "swift_sneak", zh_name: "迅捷潜行", max_vanilla_level: 3 },
    EnchantmentDef { id: 38, key: "wind_burst", zh_name: "风爆", max_vanilla_level: 3 },
    EnchantmentDef { id: 39, key: "density", zh_name: "致密", max_vanilla_level: 5 },
    EnchantmentDef { id: 40, key: "breach", zh_name: "破甲", max_vanilla_level: 4 },
];

pub fn biome_name(id: i32) -> &'static str {
    match id {
        0 => "海洋 (Ocean)",
        1 => "平原 (Plains)",
        2 => "沙漠 (Desert)",
        3 => "风袭丘陵 (Windswept Hills)",
        4 => "森林 (Forest)",
        5 => "针叶林 (Taiga)",
        6 => "沼泽 (Swamp)",
        7 => "河流 (River)",
        8 => "下界荒地 (Nether Wastes)",
        9 => "末地主岛 (The End)",
        10 => "冻洋 (Frozen Ocean)",
        11 => "冻河 (Frozen River)",
        12 => "积雪平原 (Snowy Plains)",
        13 => "雪山 (Snowy Mountains)",
        14 => "蘑菇岛 (Mushroom Fields)",
        15 => "蘑菇岛岸 (Mushroom Field Shore)",
        16 => "沙滩 (Beach)",
        17 => "沙漠丘陵 (Desert Hills)",
        18 => "繁茂丘陵 (Wooded Hills)",
        19 => "针叶林丘陵 (Taiga Hills)",
        20 => "山地边缘 (Mountain Edge)",
        21 => "丛林 (Jungle)",
        22 => "丛林丘陵 (Jungle Hills)",
        23 => "稀疏丛林 (Sparse Jungle)",
        24 => "深海 (Deep Ocean)",
        25 => "石岸 (Stony Shore)",
        26 => "积雪沙滩 (Snowy Beach)",
        27 => "桦木森林 (Birch Forest)",
        28 => "桦木森林丘陵 (Birch Forest Hills)",
        29 => "黑森林 (Dark Forest)",
        30 => "积雪针叶林 (Snowy Taiga)",
        31 => "积雪针叶林丘陵 (Snowy Taiga Hills)",
        32 => "原始松木针叶林 (Old Growth Pine Taiga)",
        33 => "原始针叶林丘陵 (Giant Tree Taiga Hills)",
        34 => "风袭森林 (Windswept Forest)",
        35 => "热带草原 (Savanna)",
        36 => "热带高原 (Savanna Plateau)",
        37 => "恶地 (Badlands)",
        38 => "疏林恶地 (Wooded Badlands)",
        39 => "恶地高原 (Badlands Plateau)",
        42 => "暖水海洋 (Warm Ocean)",
        43 => "暖水深海 (Deep Warm Ocean)",
        44 => "温水海洋 (Lukewarm Ocean)",
        45 => "冷水海洋 (Cold Ocean)",
        46 => "温水深海 (Deep Lukewarm Ocean)",
        47 => "冷水深海 (Deep Cold Ocean)",
        48 => "冰冻深海 (Deep Frozen Ocean)",
        129 => "向日葵平原 (Sunflower Plains)",
        130 => "沙漠湖泊 (Desert Lakes)",
        131 => "风袭沙砾丘陵 (Windswept Gravelly Hills)",
        132 => "繁花森林 (Flower Forest)",
        133 => "针叶林山地 (Taiga Mountains)",
        134 => "沼泽丘陵 (Swamp Hills)",
        140 => "冰刺之地 (Ice Spikes)",
        149 => "丛林变种 (Modified Jungle)",
        151 => "稀疏丛林变种 (Modified Jungle Edge)",
        155 => "原始桦木森林 (Old Growth Birch Forest)",
        156 => "原始桦木丘陵 (Tall Birch Hills)",
        157 => "黑森林丘陵 (Dark Forest Hills)",
        158 => "积雪针叶林山地 (Snowy Taiga Mountains)",
        160 => "原始云杉针叶林 (Old Growth Spruce Taiga)",
        161 => "原始云杉丘陵 (Giant Spruce Taiga Hills)",
        162 => "风袭森林变种 (Modified Gravelly Mountains)",
        163 => "风袭热带草原 (Windswept Savanna)",
        164 => "破碎热带高原 (Shattered Savanna Plateau)",
        165 => "风蚀恶地 (Eroded Badlands)",
        166 => "疏林恶地变种 (Modified Wooded Badlands)",
        167 => "恶地高原变种 (Modified Badlands Plateau)",
        168 => "竹林 (Bamboo Jungle)",
        169 => "竹林丘陵 (Bamboo Jungle Hills)",
        178 => "灵魂沙峡谷 (Soul Sand Valley)",
        179 => "绯红森林 (Crimson Forest)",
        180 => "诡异森林 (Warped Forest)",
        181 => "玄武岩三角洲 (Basalt Deltas)",
        182 => "草甸 (Meadow)",
        183 => "雪林 (Grove)",
        184 => "积雪山坡 (Snowy Slopes)",
        185 => "尖峭山峰 (Jagged Peaks)",
        186 => "冰封山峰 (Frozen Peaks)",
        187 => "裸岩山峰 (Stony Peaks)",
        188 => "繁茂洞穴 (Lush Caves)",
        189 => "溶洞 (Dripstone Caves)",
        190 => "深暗之域 (Deep Dark)",
        191 => "红树林沼泽 (Mangrove Swamp)",
        192 => "樱花树林 (Cherry Grove)",
        193 => "苍白花园 (Pale Garden)",
        200 => "末地小型岛屿 (Small End Islands)",
        201 => "末地内陆 (End Midlands)",
        202 => "末地高地 (End Highlands)",
        203 => "末地荒地 (End Barrens)",
        _ => "未知生物群系",
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn loads_full_bedrock_item_catalog() {
        let items = item_catalog();
        assert!(items.len() >= 1400, "expected >= 1400 items, got {}", items.len());
        assert!(items.iter().any(|i| i.id == "minecraft:netherite_sword"));
        assert!(items.iter().any(|i| i.id == "minecraft:creaking_spawn_egg"));
        assert!(items.iter().any(|i| i.id == "minecraft:light_block_15"));
    }
}
