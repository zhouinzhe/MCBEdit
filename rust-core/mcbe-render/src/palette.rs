use mcbe_world::Dimension;

/// Top-down map RGB color lookup covering Minecraft Bedrock 1.18–26.x blocks.
pub fn block_rgb(name: &str) -> (u8, u8, u8) {
    let short = name.strip_prefix("minecraft:").unwrap_or(name);
    match short {
        // Void / Air
        "air" | "cave_air" | "void_air" => (18, 22, 31),

        // Natural Overworld terrain
        "grass_block" | "grass" | "short_grass" | "tallgrass" | "tall_grass" => (106, 168, 79),
        "dirt" | "coarse_dirt" | "rooted_dirt" | "dirt_with_roots" => (134, 96, 67),
        "grass_path" | "dirt_path" => (148, 121, 65),
        "farmland" => (114, 78, 49),
        "podzol" => (114, 83, 46),
        "mycelium" => (111, 99, 105),
        "mud" | "packed_mud" | "mud_bricks" | "mud_brick_stairs" | "mud_brick_slab" => (96, 86, 84),
        "muddy_mangrove_roots" => (76, 66, 60),
        "moss_block" | "moss_carpet" | "azalea" | "flowering_azalea" | "big_dripleaf" => (98, 124, 46),
        "pale_moss_block" | "pale_moss_carpet" => (118, 125, 114),
        "stone" | "cobblestone" | "smooth_stone" | "mossy_cobblestone" | "infested_stone" => (125, 125, 125),
        "andesite" | "polished_andesite" => (136, 136, 138),
        "diorite" | "polished_diorite" => (196, 196, 198),
        "granite" | "polished_granite" => (154, 108, 88),
        "deepslate" | "cobbled_deepslate" | "polished_deepslate" | "deepslate_bricks" | "deepslate_tiles" | "reinforced_deepslate" => (72, 72, 79),
        "tuff" | "tuff_bricks" | "polished_tuff" | "chiseled_tuff" => (108, 109, 102),
        "calcite" => (223, 224, 220),
        "dripstone_block" | "pointed_dripstone" => (134, 107, 92),
        "bedrock" => (42, 42, 42),
        "gravel" | "suspicious_gravel" => (132, 127, 126),
        "clay" => (158, 164, 176),
        "sand" | "suspicious_sand" | "sandstone" | "smooth_sandstone" | "chiseled_sandstone" | "cut_sandstone" => (219, 207, 163),
        "red_sand" | "red_sandstone" | "smooth_red_sandstone" | "cut_red_sandstone" => (190, 102, 33),
        "snow" | "snow_layer" | "powder_snow" => (240, 245, 247),
        "ice" | "packed_ice" | "blue_ice" | "frosted_ice" => (145, 189, 255),
        "water" | "flowing_water" | "bubble_column" => (48, 108, 212),
        "lava" | "flowing_lava" => (235, 96, 20),

        // Foliage, Trees & Crops (through 1.21–26.x)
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
        "cherry_log" | "cherry_planks" | "cherry_wood" => (224, 174, 168),
        "oak_log" | "oak_planks" | "oak_wood" | "log" | "planks" => (156, 127, 78),
        "spruce_log" | "spruce_planks" | "spruce_wood" => (114, 84, 48),
        "birch_log" | "birch_planks" | "birch_wood" => (208, 196, 144),
        "jungle_log" | "jungle_planks" | "jungle_wood" => (158, 114, 78),
        "acacia_log" | "acacia_planks" | "acacia_wood" => (168, 92, 54),
        "dark_oak_log" | "dark_oak_planks" | "dark_oak_wood" | "log2" => (76, 52, 26),
        "mangrove_log" | "mangrove_planks" | "mangrove_wood" => (122, 58, 52),
        "bamboo" | "bamboo_block" | "bamboo_planks" | "bamboo_mosaic" => (128, 166, 56),
        "cactus" => (82, 132, 46),
        "sugar_cane" | "reeds" => (134, 184, 92),
        "waterlily" | "lily_pad" => (62, 132, 52),
        "wheat" | "hay_block" => (196, 164, 52),
        "carrots" | "potatoes" | "beetroot" => (92, 148, 54),
        "pumpkin" | "carved_pumpkin" | "lit_pumpkin" | "jack_o_lantern" => (210, 126, 32),
        "melon_block" => (136, 168, 48),
        "red_mushroom_block" => (182, 44, 42),
        "brown_mushroom_block" => (148, 112, 82),
        "mushroom_stem" => (208, 202, 190),
        "bee_nest" | "beehive" | "honeycomb_block" | "honey_block" => (224, 174, 54),
        "slime" => (118, 196, 98),
        "sponge" | "wet_sponge" => (206, 196, 74),
        "dried_kelp_block" => (56, 72, 44),

        // Terracotta / Badlands (all 16 colors)
        "hardened_clay" | "terracotta" => (152, 94, 67),
        "white_terracotta" => (209, 178, 161),
        "orange_terracotta" => (161, 83, 37),
        "magenta_terracotta" => (149, 88, 108),
        "light_blue_terracotta" => (113, 108, 137),
        "yellow_terracotta" => (186, 133, 35),
        "lime_terracotta" => (103, 117, 52),
        "pink_terracotta" => (161, 78, 78),
        "gray_terracotta" => (57, 42, 35),
        "light_gray_terracotta" | "silver_terracotta" => (135, 106, 97),
        "cyan_terracotta" => (86, 91, 91),
        "purple_terracotta" => (118, 70, 86),
        "blue_terracotta" => (74, 59, 91),
        "brown_terracotta" => (77, 51, 35),
        "green_terracotta" => (76, 83, 42),
        "red_terracotta" => (143, 61, 46),
        "black_terracotta" => (37, 22, 16),

        // Deep Dark, Trial Chambers & Ores
        "sculk" | "sculk_vein" | "sculk_catalyst" | "sculk_shrieker" | "sculk_sensor" | "calibrated_sculk_sensor" => (14, 44, 54),
        "amethyst_block" | "budding_amethyst" => (138, 96, 196),
        "obsidian" | "crying_obsidian" => (28, 20, 44),
        "coal_ore" | "deepslate_coal_ore" | "coal_block" => (54, 54, 56),
        "iron_ore" | "deepslate_iron_ore" | "iron_block" | "raw_iron_block" => (188, 178, 170),
        "copper_ore" | "deepslate_copper_ore" | "raw_copper_block" => (168, 110, 82),
        "gold_ore" | "deepslate_gold_ore" | "nether_gold_ore" | "gold_block" | "raw_gold_block" => (232, 198, 68),
        "redstone_ore" | "deepslate_redstone_ore" | "redstone_block" => (196, 44, 44),
        "lapis_ore" | "deepslate_lapis_ore" | "lapis_block" => (46, 90, 186),
        "diamond_ore" | "deepslate_diamond_ore" | "diamond_block" => (78, 224, 214),
        "emerald_ore" | "deepslate_emerald_ore" | "emerald_block" => (46, 208, 96),
        "netherite_block" | "ancient_debris" => (78, 66, 68),
        "trial_spawner" | "vault" => (62, 112, 114),
        "crafter" => (148, 132, 126),

        // Nether blocks
        "netherrack" => (112, 42, 42),
        "nether_brick" | "nether_bricks" | "red_nether_brick" | "cracked_nether_bricks" | "chiseled_nether_bricks" => (56, 28, 34),
        "crimson_nylium" | "nether_wart_block" | "crimson_stem" | "crimson_planks" => (144, 34, 46),
        "warped_nylium" | "warped_wart_block" | "warped_stem" | "warped_planks" => (28, 134, 126),
        "soul_sand" | "soul_soil" => (82, 62, 50),
        "basalt" | "polished_basalt" | "smooth_basalt" => (78, 78, 86),
        "blackstone" | "polished_blackstone" | "polished_blackstone_bricks" | "gilded_blackstone" => (44, 40, 48),
        "glowstone" | "shroomlight" | "ochre_froglight" | "verdant_froglight" | "pearlescent_froglight" => (240, 204, 116),
        "magma" => (168, 72, 34),
        "quartz_ore" | "quartz_block" | "smooth_quartz" | "quartz_bricks" | "bone_block" => (224, 216, 204),

        // End blocks
        "end_stone" | "end_bricks" | "end_stone_bricks" => (219, 222, 158),
        "purpur_block" | "purpur_stairs" | "purpur_pillar" => (170, 126, 170),
        "chorus_plant" | "chorus_flower" => (104, 68, 110),
        "end_portal" | "end_gateway" => (12, 16, 28),
        "end_portal_frame" => (86, 124, 108),

        // Structures & Utility
        "chest" | "trapped_chest" | "barrel" | "crafting_table" | "bookshelf" | "chiseled_bookshelf" | "lectern" | "composter" | "loom" | "cartography_table" | "fletching_table" => (162, 118, 62),
        "copper_chest" => (196, 114, 78),
        "ender_chest" => (36, 54, 58),
        "spawner" | "mob_spawner" => (42, 64, 88),
        "brick_block" | "bricks" => (154, 92, 76),
        "stonebrick" | "stone_bricks" | "mossy_stone_bricks" | "cracked_stone_bricks" => (122, 122, 122),
        "prismarine" | "prismarine_bricks" | "dark_prismarine" | "sea_lantern" => (96, 162, 152),
        "torch" | "lantern" | "soul_lantern" => (244, 202, 86),
        "tnt" => (208, 62, 48),
        "beacon" => (116, 228, 224),

        // Keyword fallbacks for dyed / variant / slab / stairs / addon blocks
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
                } else if short.contains("exposed") {
                    (156, 126, 104)
                } else {
                    (192, 108, 78)
                }
            } else if short.contains("cherry") {
                (224, 174, 168)
            } else if short.contains("pale_oak") {
                (212, 205, 197)
            } else if short.contains("crimson") {
                (144, 42, 54)
            } else if short.contains("warped") {
                (38, 134, 126)
            } else if short.contains("spruce") {
                (114, 84, 48)
            } else if short.contains("birch") {
                (204, 190, 140)
            } else if short.contains("dark_oak") {
                (76, 52, 26)
            } else if short.contains("acacia") {
                (168, 92, 54)
            } else if short.contains("mangrove") {
                (122, 58, 52)
            } else if short.contains("bamboo") {
                (186, 168, 86)
            } else if short.contains("wood") || short.contains("plank") || short.contains("log") || short.contains("oak") || short.contains("fence") || short.contains("door") || short.contains("trapdoor") {
                (152, 122, 78)
            } else if short.contains("red_sand") {
                (190, 102, 33)
            } else if short.contains("sand") {
                (218, 206, 160)
            } else if short.contains("quartz") || short.contains("snow") || short.contains("white_") {
                (234, 238, 240)
            } else if short.contains("orange_") {
                (224, 124, 42)
            } else if short.contains("magenta_") {
                (188, 78, 176)
            } else if short.contains("light_blue_") {
                (96, 172, 224)
            } else if short.contains("yellow_") || short.contains("gold") {
                (232, 204, 58)
            } else if short.contains("lime_") {
                (122, 196, 46)
            } else if short.contains("pink_") {
                (234, 144, 174)
            } else if short.contains("light_gray_") || short.contains("silver_") {
                (156, 156, 152)
            } else if short.contains("gray_") {
                (86, 90, 94)
            } else if short.contains("cyan_") {
                (42, 144, 156)
            } else if short.contains("purple_") {
                (136, 58, 178)
            } else if short.contains("blue_") {
                (56, 84, 178)
            } else if short.contains("brown_") {
                (122, 82, 52)
            } else if short.contains("green_") {
                (84, 126, 46)
            } else if short.contains("red_") || short.contains("brick") {
                (168, 56, 48)
            } else if short.contains("black_") || short.contains("deepslate") || short.contains("blackstone") {
                (56, 56, 62)
            } else if short.contains("prismarine") {
                (96, 162, 152)
            } else if short.contains("purpur") {
                (170, 126, 170)
            } else if short.contains("glass") {
                (178, 204, 214)
            } else if short.contains("terracotta") {
                (152, 94, 67)
            } else if short.contains("stone") || short.contains("cobble") || short.contains("tuff") {
                (124, 124, 126)
            } else {
                (132, 132, 132)
            }
        }
    }
}

/// Distinct ChunkBase-inspired map colors for the Biome view mode & unexplored seed biome underlay.
pub fn biome_map_rgb(biome_id: i32) -> (u8, u8, u8) {
    match biome_id {
        // Oceans & Rivers
        0 => (32, 82, 178),               // Ocean
        24 => (18, 46, 126),              // Deep Ocean
        42 => (52, 176, 212),             // Warm Ocean
        43 => (34, 132, 178),             // Deep Warm Ocean
        44 => (44, 134, 198),             // Lukewarm Ocean
        46 => (26, 92, 158),              // Deep Lukewarm Ocean
        45 => (38, 92, 168),              // Cold Ocean
        47 => (22, 60, 132),              // Deep Cold Ocean
        10 => (124, 168, 224),            // Frozen Ocean
        48 => (88, 124, 186),             // Deep Frozen Ocean
        7 => (54, 124, 220),              // River
        11 => (148, 190, 236),            // Frozen River

        // Shores & Beaches
        16 => (238, 224, 148),            // Beach
        25 => (162, 162, 132),            // Stony Shore
        26 => (240, 240, 200),            // Snowy Beach

        // Plains, Meadows, Forests & Taigas
        1 => (141, 179, 96),              // Plains
        129 => (181, 219, 136),           // Sunflower Plains
        182 => (140, 164, 112),           // Meadow
        4 | 18 => (5, 102, 33),           // Forest
        132 => (45, 142, 73),             // Flower Forest
        27 | 28 => (48, 116, 68),         // Birch Forest
        155 | 156 => (88, 156, 108),      // Old Growth Birch Forest
        29 | 157 => (64, 81, 26),         // Dark Forest
        192 => (247, 185, 220),           // Cherry Grove
        193 => (168, 176, 164),           // Pale Garden
        5 | 19 | 133 => (11, 102, 89),    // Taiga
        32 | 33 => (89, 102, 81),         // Old Growth Pine Taiga
        160 | 161 => (129, 142, 121),     // Old Growth Spruce Taiga
        30 | 31 | 158 => (49, 85, 74),    // Snowy Taiga

        // Swamps & Jungles
        6 | 134 => (7, 249, 178),         // Swamp (bright teal-green distinguishable from forest)
        191 => (58, 146, 110),            // Mangrove Swamp
        21 | 22 | 149 => (83, 123, 9),    // Jungle
        23 | 151 => (98, 139, 23),        // Sparse Jungle
        168 | 169 => (118, 142, 20),      // Bamboo Jungle

        // Dry / Warm Biomes
        2 | 17 | 130 => (250, 148, 24),   // Desert (warm ChunkBase sand-amber)
        35 => (189, 178, 95),             // Savanna
        36 => (167, 157, 100),            // Savanna Plateau
        163 | 164 => (229, 218, 135),     // Windswept Savanna
        37 | 39 | 167 => (217, 69, 21),   // Badlands
        38 | 166 => (176, 151, 101),      // Wooded Badlands
        165 => (255, 109, 61),            // Eroded Badlands

        // Snowy & Mountain Peaks
        12 | 13 => (240, 246, 250),       // Snowy Plains
        140 => (180, 220, 224),           // Ice Spikes
        3 | 20 => (96, 96, 96),           // Windswept Hills
        34 => (80, 112, 80),              // Windswept Forest
        131 | 162 => (136, 136, 136),     // Windswept Gravelly Hills
        183 => (196, 216, 224),           // Grove
        184 => (218, 234, 242),           // Snowy Slopes
        185 => (228, 236, 242),           // Jagged Peaks
        186 => (208, 230, 246),           // Frozen Peaks
        187 => (154, 156, 160),           // Stony Peaks

        // Rare & Cave Biomes
        14 | 15 => (255, 0, 255),         // Mushroom Fields
        188 => (122, 182, 68),            // Lush Caves
        189 => (154, 126, 104),           // Dripstone Caves
        190 => (16, 48, 62),              // Deep Dark

        // Nether Biomes
        8 => (156, 56, 56),               // Nether Wastes
        178 => (94, 72, 62),              // Soul Sand Valley
        179 => (206, 44, 66),             // Crimson Forest
        180 => (34, 166, 156),            // Warped Forest
        181 => (88, 86, 100),             // Basalt Deltas

        // End Biomes
        9 => (214, 212, 154),             // The End (central island)
        200 => (42, 34, 58),              // Small End Islands (void-purple)
        201 => (186, 182, 130),           // End Midlands
        202 => (228, 220, 152),           // End Highlands (End City islands!)
        203 => (132, 126, 102),           // End Barrens

        _ => {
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
