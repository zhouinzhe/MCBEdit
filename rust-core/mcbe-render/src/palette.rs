use mcbe_world::Dimension;

/// Top-down map RGB color lookup covering Minecraft Bedrock 1.18–26.x blocks.
pub fn block_rgb(name: &str) -> (u8, u8, u8) {
    let short = name.strip_prefix("minecraft:").unwrap_or(name);
    match short {
        // Natural Overworld terrain
        "grass_block" | "grass" => (106, 168, 79),
        "dirt" | "coarse_dirt" | "rooted_dirt" => (134, 96, 67),
        "dirt_with_roots" => (134, 96, 67),
        "grass_path" | "dirt_path" => (148, 121, 65),
        "farmland" => (114, 78, 49),
        "podzol" => (114, 83, 46),
        "mycelium" => (111, 99, 105),
        "mud" | "packed_mud" => (60, 57, 61),
        "moss_block" | "moss_carpet" => (98, 120, 45),
        "pale_moss_block" | "pale_moss_carpet" => (118, 125, 114),
        "stone" | "cobblestone" | "smooth_stone" => (125, 125, 125),
        "andesite" | "polished_andesite" => (136, 136, 138),
        "diorite" | "polished_diorite" => (196, 196, 198),
        "granite" | "polished_granite" => (154, 108, 88),
        "deepslate" | "cobbled_deepslate" | "polished_deepslate" => (72, 72, 79),
        "tuff" | "tuff_bricks" | "polished_tuff" => (108, 109, 102),
        "calcite" => (223, 224, 220),
        "dripstone_block" | "pointed_dripstone" => (134, 107, 92),
        "bedrock" => (42, 42, 42),
        "gravel" => (132, 127, 126),
        "clay" => (158, 164, 176),
        "sand" | "sandstone" | "smooth_sandstone" | "chiseled_sandstone" => (219, 207, 163),
        "red_sand" | "red_sandstone" | "smooth_red_sandstone" => (190, 102, 33),
        "snow" | "snow_layer" | "powder_snow" => (240, 245, 247),
        "ice" | "packed_ice" | "blue_ice" | "frosted_ice" => (145, 189, 255),
        "water" | "flowing_water" | "bubble_column" => (48, 108, 212),
        "lava" | "flowing_lava" => (235, 96, 20),

        // Foliage & Trees (through 1.21–26.x including Cherry, Mangrove, Pale Oak)
        "oak_leaves" | "leaves" => (72, 128, 46),
        "spruce_leaves" => (55, 94, 56),
        "birch_leaves" => (102, 146, 72),
        "jungle_leaves" => (62, 148, 40),
        "acacia_leaves" | "leaves2" => (116, 136, 52),
        "dark_oak_leaves" => (52, 98, 34),
        "mangrove_leaves" | "mangrove_roots" => (86, 124, 46),
        "azalea_leaves" | "azalea_leaves_flowered" => (96, 136, 54),
        "cherry_leaves" => (239, 173, 197),
        "pale_oak_leaves" => (140, 148, 137),
        "pale_oak_log" | "pale_oak_wood" | "pale_oak_planks" => (214, 207, 199),
        "creaking_heart" => (94, 77, 66),
        "resin_block" | "resin_bricks" | "resin_clump" => (222, 118, 38),
        "cherry_log" | "cherry_planks" => (224, 174, 168),
        "oak_log" | "oak_planks" | "log" | "planks" => (156, 127, 78),
        "spruce_log" | "spruce_planks" => (114, 84, 48),
        "birch_log" | "birch_planks" => (208, 196, 144),
        "dark_oak_log" | "dark_oak_planks" | "log2" => (76, 52, 26),
        "bamboo" | "bamboo_block" | "bamboo_planks" => (128, 166, 56),
        "cactus" => (82, 132, 46),
        "sugar_cane" | "reeds" => (134, 184, 92),

        // Terracotta / Badlands
        "hardened_clay" | "terracotta" => (152, 94, 67),
        "red_terracotta" => (143, 61, 46),
        "orange_terracotta" => (161, 83, 37),
        "yellow_terracotta" => (186, 133, 35),
        "white_terracotta" => (209, 178, 161),
        "brown_terracotta" => (77, 51, 35),
        "light_gray_terracotta" => (135, 106, 97),

        // Deep Dark, Trial Chambers & Ores
        "sculk" | "sculk_vein" | "sculk_catalyst" | "sculk_shrieker" | "sculk_sensor" => (14, 44, 54),
        "amethyst_block" | "budding_amethyst" => (138, 96, 196),
        "obsidian" | "crying_obsidian" => (28, 20, 44),
        "coal_ore" | "deepslate_coal_ore" => (62, 62, 62),
        "iron_ore" | "deepslate_iron_ore" => (176, 148, 128),
        "copper_ore" | "deepslate_copper_ore" => (168, 110, 82),
        "gold_ore" | "deepslate_gold_ore" | "nether_gold_ore" => (224, 196, 70),
        "redstone_ore" | "deepslate_redstone_ore" => (196, 44, 44),
        "lapis_ore" | "deepslate_lapis_ore" => (46, 90, 186),
        "diamond_ore" | "deepslate_diamond_ore" => (78, 224, 214),
        "emerald_ore" | "deepslate_emerald_ore" => (46, 208, 96),
        "ancient_debris" => (108, 76, 62),
        "trial_spawner" | "vault" => (62, 112, 114),
        "crafter" => (148, 132, 126),

        // Nether blocks
        "netherrack" => (112, 42, 42),
        "nether_brick" | "nether_bricks" | "red_nether_brick" => (56, 28, 34),
        "crimson_nylium" | "nether_wart_block" | "crimson_stem" => (144, 34, 46),
        "warped_nylium" | "warped_wart_block" | "warped_stem" => (28, 134, 126),
        "soul_sand" | "soul_soil" => (82, 62, 50),
        "basalt" | "polished_basalt" | "smooth_basalt" => (78, 78, 86),
        "blackstone" | "polished_blackstone" | "polished_blackstone_bricks" => (44, 40, 48),
        "glowstone" | "shroomlight" => (240, 204, 116),
        "magma" => (168, 72, 34),
        "quartz_ore" | "quartz_block" => (224, 216, 204),

        // End blocks
        "end_stone" | "end_bricks" => (219, 222, 158),
        "purpur_block" | "purpur_stairs" | "purpur_pillar" => (170, 126, 170),
        "chorus_plant" | "chorus_flower" => (104, 68, 110),
        "end_portal" | "end_gateway" => (12, 16, 28),
        "end_portal_frame" => (86, 124, 108),

        // Structures & Utility
        "chest" | "trapped_chest" | "barrel" | "crafting_table" => (162, 118, 62),
        "copper_chest" => (196, 114, 78),
        "ender_chest" => (36, 54, 58),
        "spawner" | "mob_spawner" => (42, 64, 88),
        "brick_block" | "bricks" => (154, 92, 76),
        "stonebrick" | "stone_bricks" => (122, 122, 122),
        "prismarine" | "dark_prismarine" | "sea_lantern" => (96, 162, 152),
        "hay_block" => (196, 164, 52),
        "torch" | "lantern" | "soul_lantern" => (244, 202, 86),

        // Keyword fallbacks for dyed / variant / addon blocks
        _ => {
            if short.contains("water") || short.contains("kelp") || short.contains("seagrass") {
                (48, 108, 212)
            } else if short.contains("lava") {
                (235, 96, 20)
            } else if short.contains("leaves") || short.contains("vine") || short.contains("fern") {
                (76, 134, 52)
            } else if short.contains("copper") {
                if short.contains("oxidized") {
                    (82, 162, 132)
                } else if short.contains("weathered") {
                    (108, 154, 108)
                } else {
                    (192, 108, 78)
                }
            } else if short.contains("wood") || short.contains("plank") || short.contains("log") || short.contains("fence") || short.contains("stairs") {
                (152, 122, 78)
            } else if short.contains("sand") {
                (218, 206, 160)
            } else if short.contains("snow") || short.contains("white_") {
                (236, 240, 242)
            } else if short.contains("red_") {
                (176, 48, 42)
            } else if short.contains("blue_") || short.contains("cyan_") {
                (58, 110, 178)
            } else if short.contains("green_") || short.contains("lime_") {
                (94, 148, 52)
            } else if short.contains("yellow_") || short.contains("gold") {
                (224, 194, 58)
            } else if short.contains("purple_") || short.contains("magenta_") {
                (142, 68, 172)
            } else if short.contains("pink_") {
                (232, 146, 176)
            } else if short.contains("black_") || short.contains("deepslate") {
                (56, 56, 62)
            } else if short.contains("glass") {
                (178, 204, 214)
            } else {
                (132, 132, 132)
            }
        }
    }
}

/// Distinct map colors for the Biome view mode.
pub fn biome_map_rgb(biome_id: i32) -> (u8, u8, u8) {
    match biome_id {
        0 | 44 | 45 => (38, 86, 186),     // Ocean
        24 | 46 | 47 => (22, 54, 138),    // Deep Ocean
        10 | 48 => (124, 164, 218),       // Frozen Ocean
        42 => (58, 164, 208),             // Warm Ocean
        1 | 129 => (134, 184, 92),        // Plains
        2 | 130 => (234, 208, 128),       // Desert
        3 | 131 => (118, 136, 118),       // Windswept Hills
        4 | 132 => (62, 128, 52),         // Forest
        5 | 133 => (48, 102, 76),         // Taiga
        6 | 134 => (68, 98, 72),          // Swamp
        7 => (56, 118, 214),              // River
        8 => (148, 52, 52),               // Nether Wastes
        9 => (196, 198, 148),             // The End
        11 => (146, 186, 232),            // Frozen River
        12 | 140 => (232, 240, 246),      // Snowy Plains / Ice Spikes
        14 | 15 => (164, 88, 178),        // Mushroom Fields
        16 => (236, 224, 152),            // Beach
        21 | 22 | 23 | 168 => (78, 168, 34), // Jungle / Bamboo
        27 | 28 => (112, 166, 86),        // Birch Forest
        29 | 157 => (54, 86, 36),         // Dark Forest
        30 | 31 => (182, 212, 204),       // Snowy Taiga
        35 | 36 => (182, 168, 86),        // Savanna
        37 | 38 | 39 => (208, 112, 58),   // Badlands
        178 => (98, 76, 66),              // Soul Sand Valley
        179 => (192, 42, 62),             // Crimson Forest
        180 => (36, 168, 156),            // Warped Forest
        181 => (94, 92, 104),             // Basalt Deltas
        182 => (124, 182, 114),           // Meadow
        183 | 184 => (208, 226, 234),     // Grove / Snowy Slopes
        185 | 186 => (224, 234, 244),     // Jagged / Frozen Peaks
        187 => (146, 148, 152),           // Stony Peaks
        188 => (122, 182, 68),            // Lush Caves
        189 => (154, 126, 104),           // Dripstone Caves
        190 => (18, 56, 68),              // Deep Dark
        191 => (82, 124, 62),             // Mangrove Swamp
        192 => (244, 164, 198),           // Cherry Grove
        193 => (166, 174, 162),           // Pale Garden
        _ => {
            // Deterministic pleasant color hash for unknown/custom biomes
            let h = (biome_id as u32).wrapping_mul(2654435761);
            let r = 80 + ((h >> 16) & 0x7F) as u8;
            let g = 80 + ((h >> 8) & 0x7F) as u8;
            let b = 80 + (h & 0x7F) as u8;
            (r, g, b)
        }
    }
}

/// Applies subtle biome tinting to foliage blocks in Surface mode.
pub fn tint_foliage(rgb: (u8, u8, u8), biome_id: i32) -> (u8, u8, u8) {
    let tint: (f32, f32, f32) = match biome_id {
        2 | 35 | 36 | 37..=39 => (1.16, 1.02, 0.72), // Desert / Savanna / Badlands warm olive
        5 | 30 | 183..=186 => (0.82, 0.98, 0.92),    // Taiga / Snowy cool green
        6 | 191 => (0.76, 0.86, 0.66),               // Swamp / Mangrove dark green
        21 | 168 => (0.84, 1.18, 0.64),              // Jungle lush green
        192 => (1.06, 1.12, 0.88),                   // Cherry Grove bright grass
        193 => (0.94, 0.92, 0.96),                   // Pale Garden desaturated
        _ => (1.0, 1.0, 1.0),
    };
    (
        ((rgb.0 as f32) * tint.0).clamp(0.0, 255.0) as u8,
        ((rgb.1 as f32) * tint.1).clamp(0.0, 255.0) as u8,
        ((rgb.2 as f32) * tint.2).clamp(0.0, 255.0) as u8,
    )
}

/// Topographic elevation heatmap color for Heightmap mode.
pub fn height_rgb(y: i16, dim: Dimension) -> (u8, u8, u8) {
    let min_y = dim.min_y() as f32;
    let max_y = (dim.max_y().min(220)) as f32;
    let t = ((y as f32 - min_y) / (max_y - min_y)).clamp(0.0, 1.0);
    if t < 0.25 {
        let k = t / 0.25;
        ((24.0 + 16.0 * k) as u8, (32.0 + 90.0 * k) as u8, (112.0 + 88.0 * k) as u8)
    } else if t < 0.5 {
        let k = (t - 0.25) / 0.25;
        ((40.0 + 38.0 * k) as u8, (122.0 + 78.0 * k) as u8, (200.0 - 110.0 * k) as u8)
    } else if t < 0.75 {
        let k = (t - 0.5) / 0.25;
        ((78.0 + 158.0 * k) as u8, (200.0 - 12.0 * k) as u8, (90.0 - 44.0 * k) as u8)
    } else {
        let k = (t - 0.75) / 0.25;
        ((236.0 + 18.0 * k) as u8, (188.0 + 60.0 * k) as u8, (46.0 + 204.0 * k) as u8)
    }
}

/// Depth-colored underground cave visualization (inspired by Blocktopograph Cave mode).
pub fn cave_rgb(cave_y: i16, dim: Dimension) -> (u8, u8, u8) {
    if cave_y == i16::MIN {
        return (18, 20, 26); // Solid rock background
    }
    let min_y = dim.min_y() as f32;
    let t = ((cave_y as f32 - min_y) / 140.0).clamp(0.0, 1.0);
    if t < 0.35 {
        // Deep caves (deepslate / diamond level): vivid violet-magenta
        let k = t / 0.35;
        ((190.0 - 70.0 * k) as u8, (48.0 + 78.0 * k) as u8, (218.0 + 20.0 * k) as u8)
    } else if t < 0.7 {
        // Mid caves: cyan-teal
        let k = (t - 0.35) / 0.35;
        ((120.0 - 60.0 * k) as u8, (126.0 + 92.0 * k) as u8, (238.0 - 78.0 * k) as u8)
    } else {
        // Shallow caves: warm emerald-yellow
        let k = (t - 0.7) / 0.3;
        ((60.0 + 168.0 * k) as u8, (218.0 + 18.0 * k) as u8, (160.0 - 95.0 * k) as u8)
    }
}
