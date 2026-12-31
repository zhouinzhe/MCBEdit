#!/usr/bin/env python3
"""
MCBEdit Vanilla Texture Atlas Builder
=====================================
Pulls official Minecraft: Bedrock Edition vanilla textures from Mojang/bedrock-samples
(via fast git sparse-checkout) and compiles a compact, crisp 32x32 sprite atlas +
JSON index aligned to `rust-core/mcbe-world/src/items_catalog.tsv`.

Features:
- 2D items & flat blocks: crisp 2x nearest-neighbor integer upscale from vanilla 16x16.
- 3D blocks: authentic Minecraft inventory-style 32x32 isometric cubes, half-slabs,
  L-shaped stairs, thin carpets/plates/trapdoors, fences, walls, and buttons, using
  per-face textures from Mojang's `blocks.json` + `terrain_texture.json`.
- Automatic biome tinting for grayscale foliage/grass and vanilla carried textures.
- Filters out Vibrant Visuals PBR maps (*_mers.tga, *_mer.*, *_normal.*, *_heightmap.*).
- Deduplicates identical tiles so aliases share atlas slots, keeping APK bloat < 1 MB.

Usage:
    # Auto sparse-clone Mojang/bedrock-samples (pinned release tag) and build atlas:
    python3 scripts/build-vanilla-textures.py

    # Or use an already cloned local Mojang/bedrock-samples checkout:
    python3 scripts/build-vanilla-textures.py --source /path/to/bedrock-samples
"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import pathlib
import shutil
import subprocess
import sys
import tempfile
from typing import Any

from PIL import Image, ImageChops, ImageDraw

DEFAULT_TAG = "v1.26.70.3"
TILE_SIZE = 32

# Official Minecraft 16 dye colors (RGB) for banners / dyed overlays
DYE_COLORS: dict[str, tuple[int, int, int]] = {
    "white": (249, 255, 254),
    "light_gray": (157, 157, 151),
    "gray": (71, 79, 82),
    "black": (29, 29, 33),
    "brown": (131, 84, 50),
    "red": (176, 46, 38),
    "orange": (249, 128, 29),
    "yellow": (254, 216, 61),
    "lime": (128, 199, 31),
    "green": (94, 124, 22),
    "cyan": (22, 156, 156),
    "light_blue": (58, 179, 218),
    "blue": (60, 68, 170),
    "purple": (137, 50, 184),
    "magenta": (199, 78, 189),
    "pink": (243, 139, 170),
}

# Default Plains biome tints for grayscale vanilla textures
GRASS_TINT = (121, 192, 90)     # #79C05A
FOLIAGE_TINT = (89, 174, 48)    # #59AE30
SPRUCE_TINT = (97, 153, 97)     # #619961
BIRCH_TINT = (128, 167, 85)     # #80A755
MANGROVE_TINT = (146, 198, 73)  # #92C649
LILY_TINT = (32, 128, 48)       # #208030
WATER_TINT = (63, 118, 228)     # #3F76E4
LEATHER_TINT = (160, 101, 64)   # #A06540

# Blocks that should always be rendered as flat 2D icons (not 3D cubes)
FLAT_BLOCK_EXACT: set[str] = {
    "torch", "soul_torch", "redstone_torch", "copper_torch",
    "rail", "golden_rail", "detector_rail", "activator_rail",
    "ladder", "web", "cobweb", "lever", "tripwire_hook",
    "glass_pane", "iron_bars", "vine", "waterlily", "lily_pad",
    "short_grass", "tall_grass", "tallgrass", "fern", "large_fern",
    "deadbush", "dead_bush", "bush", "firefly_bush", "short_dry_grass", "tall_dry_grass",
    "seagrass", "kelp", "bamboo", "sugar_cane", "reeds", "cactus_flower",
    "dandelion", "poppy", "blue_orchid", "allium", "azure_bluet",
    "red_tulip", "orange_tulip", "white_tulip", "pink_tulip", "oxeye_daisy",
    "cornflower", "lily_of_the_valley", "wither_rose", "torchflower",
    "closed_eyeblossom", "open_eyeblossom", "sunflower", "lilac",
    "rose_bush", "peony", "pitcher_plant", "pink_petals", "wildflowers", "leaf_litter",
    "brown_mushroom", "red_mushroom", "crimson_fungus", "warped_fungus",
    "crimson_roots", "warped_roots", "nether_sprouts", "weeping_vines",
    "twisting_vines", "glow_lichen", "sculk_vein", "hanging_roots",
    "small_dripleaf_block", "big_dripleaf", "spore_blossom", "pale_hanging_moss",
    "small_amethyst_bud", "medium_amethyst_bud", "large_amethyst_bud", "amethyst_cluster",
    "pointed_dripstone", "sweet_berries", "glow_berries", "frog_spawn",
    "sea_pickle", "turtle_egg", "sniffer_egg", "dragon_egg",
    "end_rod", "lightning_rod", "exposed_lightning_rod", "weathered_lightning_rod", "oxidized_lightning_rod",
    "waxed_lightning_rod", "waxed_exposed_lightning_rod", "waxed_weathered_lightning_rod", "waxed_oxidized_lightning_rod",
    "conduit", "flower_pot", "bell", "lantern", "soul_lantern", "chain",
    "campfire", "soul_campfire", "brewing_stand", "cauldron", "hopper",
    "repeater", "comparator", "cake", "barrier", "structure_void",
    "frame", "glow_frame", "painting", "armor_stand",
    "heavy_core", "decorated_pot", "mob_spawner",
}

FLAT_BLOCK_SUFFIXES: tuple[str, ...] = (
    "_sapling",
    "_stained_glass_pane",
    "_coral",
    "_coral_fan",
    "_bars",
    "_chain",
    "_lantern",
    "_candle",
    "_door",
    "_sign",
    "_hanging_sign",
    "_bed",
    "_banner",
    "_banner_pattern",
    "_torch",
    "_rail",
    "_seeds",
    "_grate",
)

# Explicit short-ID -> item/block resolution overrides for Bedrock legacy/special names
EXPLICIT_ITEM_PATH: dict[str, str] = {
    "wooden_sword": "textures/items/wood_sword",
    "golden_sword": "textures/items/gold_sword",
    "wooden_pickaxe": "textures/items/wood_pickaxe",
    "golden_pickaxe": "textures/items/gold_pickaxe",
    "wooden_axe": "textures/items/wood_axe",
    "golden_axe": "textures/items/gold_axe",
    "wooden_shovel": "textures/items/wood_shovel",
    "golden_shovel": "textures/items/gold_shovel",
    "wooden_hoe": "textures/items/wood_hoe",
    "golden_hoe": "textures/items/gold_hoe",
    "wooden_spear": "textures/items/spear/wood_spear",
    "golden_spear": "textures/items/spear/gold_spear",
    "golden_helmet": "textures/items/gold_helmet",
    "golden_chestplate": "textures/items/gold_chestplate",
    "golden_leggings": "textures/items/gold_leggings",
    "golden_boots": "textures/items/gold_boots",
    "golden_horse_armor": "textures/items/gold_horse_armor",
    "golden_nautilus_armor": "textures/items/nautilus_armor/gold_nautilus_armor",
    "bow": "textures/items/bow_standby",
    "crossbow": "textures/items/crossbow_standby",
    "fishing_rod": "textures/items/fishing_rod_uncast",
    "totem_of_undying": "textures/items/totem",
    "fire_charge": "textures/items/fireball",
    "compass": "textures/items/compass_item",
    "recovery_compass": "textures/items/recovery_compass_item",
    "clock": "textures/items/clock_item",
    "bucket": "textures/items/bucket_empty",
    "water_bucket": "textures/items/bucket_water",
    "lava_bucket": "textures/items/bucket_lava",
    "milk_bucket": "textures/items/bucket_milk",
    "powder_snow_bucket": "textures/items/bucket_powder_snow",
    "cod_bucket": "textures/items/bucket_cod",
    "salmon_bucket": "textures/items/bucket_salmon",
    "tropical_fish_bucket": "textures/items/bucket_tropical",
    "pufferfish_bucket": "textures/items/bucket_pufferfish",
    "axolotl_bucket": "textures/items/bucket_axolotl",
    "tadpole_bucket": "textures/items/bucket_tadpole",
    "firework_rocket": "textures/items/fireworks",
    "firework_star": "textures/items/fireworks_charge",
    "empty_map": "textures/items/map_empty",
    "filled_map": "textures/items/map_filled",
    "writable_book": "textures/items/book_writable",
    "written_book": "textures/items/book_written",
    "book": "textures/items/book_normal",
    "enchanted_book": "textures/items/book_enchanted",
    "knowledge_book": "textures/items/book_portfolio",
    "bone_meal": "textures/items/dye_powder_white",
    "ink_sac": "textures/items/dye_powder_black",
    "glow_ink_sac": "textures/items/dye_powder_glow",
    "lapis_lazuli": "textures/items/dye_powder_blue",
    "cocoa_beans": "textures/items/dye_powder_brown",
    "white_dye": "textures/items/dye_powder_white_new",
    "black_dye": "textures/items/dye_powder_black_new",
    "blue_dye": "textures/items/dye_powder_blue_new",
    "brown_dye": "textures/items/dye_powder_brown_new",
    "light_gray_dye": "textures/items/dye_powder_silver",
    "golden_apple": "textures/items/apple_golden",
    "enchanted_golden_apple": "textures/items/apple_golden",
    "golden_carrot": "textures/items/carrot_golden",
    "beef": "textures/items/beef_raw",
    "cooked_beef": "textures/items/beef_cooked",
    "porkchop": "textures/items/porkchop_raw",
    "cooked_porkchop": "textures/items/porkchop_cooked",
    "mutton": "textures/items/mutton_raw",
    "cooked_mutton": "textures/items/mutton_cooked",
    "chicken": "textures/items/chicken_raw",
    "cooked_chicken": "textures/items/chicken_cooked",
    "rabbit": "textures/items/rabbit_raw",
    "cooked_rabbit": "textures/items/rabbit_cooked",
    "cod": "textures/items/fish_raw",
    "cooked_cod": "textures/items/fish_cooked",
    "salmon": "textures/items/fish_salmon_raw",
    "cooked_salmon": "textures/items/fish_salmon_cooked",
    "tropical_fish": "textures/items/fish_clownfish_raw",
    "pufferfish": "textures/items/fish_pufferfish_raw",
    "baked_potato": "textures/items/potato_baked",
    "poisonous_potato": "textures/items/potato_poisonous",
    "melon_slice": "textures/items/melon",
    "glistering_melon_slice": "textures/items/melon_speckled",
    "potion": "textures/items/potion_bottle_drinkable",
    "splash_potion": "textures/items/potion_bottle_splash",
    "lingering_potion": "textures/items/potion_bottle_lingering",
    "glass_bottle": "textures/items/potion_bottle_empty",
    "dragon_breath": "textures/items/dragons_breath",
    "tipped_arrow": "textures/items/tipped_arrow_healing",
    "sugar_cane": "textures/items/reeds",
    "wheat_seeds": "textures/items/seeds_wheat",
    "pumpkin_seeds": "textures/items/seeds_pumpkin",
    "melon_seeds": "textures/items/seeds_melon",
    "beetroot_seeds": "textures/items/seeds_beetroot",
    "redstone": "textures/items/redstone_dust",
    "slime_ball": "textures/items/slimeball",
    "turtle_scute": "textures/items/turtle_shell_piece",
    "fermented_spider_eye": "textures/items/spider_eye_fermented",
    "popped_chorus_fruit": "textures/items/chorus_fruit_popped",
    "minecart": "textures/items/minecart_normal",
    "chest_minecart": "textures/items/minecart_chest",
    "hopper_minecart": "textures/items/minecart_hopper",
    "tnt_minecart": "textures/items/minecart_tnt",
    "command_block_minecart": "textures/items/minecart_command_block",
    "oak_door": "textures/items/door_wood",
    "spruce_door": "textures/items/door_spruce",
    "birch_door": "textures/items/door_birch",
    "jungle_door": "textures/items/door_jungle",
    "acacia_door": "textures/items/door_acacia",
    "dark_oak_door": "textures/items/door_dark_oak",
    "iron_door": "textures/items/door_iron",
    "oak_sign": "textures/items/sign",
    "spruce_sign": "textures/items/sign_spruce",
    "birch_sign": "textures/items/sign_birch",
    "jungle_sign": "textures/items/sign_jungle",
    "acacia_sign": "textures/items/sign_acacia",
    "dark_oak_sign": "textures/items/sign_darkoak",
    "crimson_sign": "textures/items/sign_crimson",
    "warped_sign": "textures/items/sign_warped",
    "oak_boat": "textures/items/boat_oak",
    "spruce_boat": "textures/items/boat_spruce",
    "birch_boat": "textures/items/boat_birch",
    "jungle_boat": "textures/items/boat_jungle",
    "acacia_boat": "textures/items/boat_acacia",
    "dark_oak_boat": "textures/items/boat_dark_oak",
    "mangrove_boat": "textures/items/mangrove_boat",
    "cherry_boat": "textures/items/cherry_boat",
    "pale_oak_boat": "textures/items/pale_oak_boat",
    "bamboo_raft": "textures/items/bamboo_raft",
    "frame": "textures/items/item_frame",
    "glow_frame": "textures/items/glow_item_frame",
    "debug_stick": "textures/items/stick",
    "nautilus_shell": "textures/items/nautilus",
    "rabbit_stew": "textures/items/rabbit_stew",
    "suspicious_stew": "textures/items/suspicious_stew",
    "mushroom_stew": "textures/items/mushroom_stew",
    "beetroot_soup": "textures/items/beetroot_soup",
    "honey_bottle": "textures/items/honey_bottle",
    "ominous_bottle": "textures/items/ominous_bottle",
    "ominous_trial_key": "textures/items/ominous_trial_key",
    "trial_key": "textures/items/trial_key",
    "breeze_rod": "textures/items/breeze_rod",
    "wind_charge": "textures/items/wind_charge",
    "oak_hanging_sign": "textures/items/oak_hanging_sign",
    "flower_banner_pattern": "textures/items/flower_banner_pattern",
    "creeper_banner_pattern": "textures/items/creeper_banner_pattern",
    "skull_banner_pattern": "textures/items/skull_banner_pattern",
    "mojang_banner_pattern": "textures/items/mojang_banner_pattern",
    "globe_banner_pattern": "textures/items/globe_banner_pattern",
    "piglin_banner_pattern": "textures/items/piglin_banner_pattern",
    "flow_banner_pattern": "textures/items/flow_banner_pattern",
    "guster_banner_pattern": "textures/items/guster_banner_pattern",
    "field_masoned_banner_pattern": "textures/items/field_masoned_banner_pattern",
    "bordure_indented_banner_pattern": "textures/items/bordure_indented_banner_pattern",
    "iron_chain": "textures/items/chain",
    "glass_pane": "textures/blocks/glass",
    "iron_bars": "textures/blocks/iron_bars",
    "copper_bars": "textures/blocks/copper_bars",
    "exposed_copper_bars": "textures/blocks/exposed_copper_bars",
    "weathered_copper_bars": "textures/blocks/weathered_copper_bars",
    "oxidized_copper_bars": "textures/blocks/oxidized_copper_bars",
    "light_gray_bed": "textures/items/bed_silver",
    "resin_brick": "textures/items/resin_brick",
    "resin_clump": "textures/items/resin_clump",
    "pitcher_pod": "textures/items/pitcher_pod",
    "torchflower_seeds": "textures/items/torchflower_seeds",
    "blue_egg": "textures/items/blue_egg",
    "brown_egg": "textures/items/brown_egg",
    "trident": "textures/items/trident",
    "rail": "textures/blocks/rail_normal",
    "lodestone_compass": "textures/items/lodestonecompass_item",
}

EXPLICIT_BLOCK_ID: dict[str, str] = {
    "grass_block": "grass",
    "oak_fence_gate": "fence_gate",
    "oak_trapdoor": "trapdoor",
    "oak_pressure_plate": "wooden_pressure_plate",
    "oak_button": "wooden_button",
    "light_gray_glazed_terracotta": "silver_glazed_terracotta",
    "waxed_copper_block": "copper_block",
    "infested_stone": "stone",
    "infested_cobblestone": "cobblestone",
    "infested_stone_bricks": "stonebrick",
    "infested_deepslate": "deepslate",
    "undyed_shulker_box": "undyed_shulker_box",
    "short_grass": "short_grass",
    "tall_grass": "tall_grass",
    "lily_pad": "waterlily",
    "cobweb": "web",
    "dead_bush": "deadbush",
    "nether_bricks": "nether_brick",
    "bricks": "brick_block",
    "terracotta": "hardened_clay",
    "slime_block": "slime",
    "snow_block": "snow",
    "end_stone_bricks": "end_bricks",
    "quartz_bricks": "quartz_bricks",
    "mud_bricks": "mud_bricks",
    "stone_bricks": "stonebrick",
    "mossy_stone_bricks": "mossy_stone_bricks",
    "cracked_stone_bricks": "cracked_stone_bricks",
    "chiseled_stone_bricks": "chiseled_stone_bricks",
    "nether_quartz_ore": "quartz_ore",
    "jack_o_lantern": "lit_pumpkin",
    "melon": "melon_block",
    "magma_block": "magma",
    "dirt_path": "grass_path",
    "spawner": "mob_spawner",
}

# Explicit spawn egg filename mismatches (catalog mob -> spawn_egg file stem)
SPAWN_EGG_ALIAS: dict[str, str] = {
    "zombie_pigman": "spawn_egg_zombified_piglin",
    "mooshroom": "spawn_egg_mooshroom",
    "snow_golem": "spawn_egg_snow_golem",
    "iron_golem": "spawn_egg_iron_golem",
    "wither_skeleton": "spawn_egg_wither_skeleton",
    "elder_guardian": "spawn_egg_elder_guardian",
    "cave_spider": "spawn_egg_cave_spider",
    "magma_cube": "spawn_egg_magma_cube",
    "polar_bear": "spawn_egg_polar_bear",
    "wandering_trader": "spawn_egg_wandering_trader",
    "trader_llama": "spawn_egg_trader_llama",
    "tropical_fish": "spawn_egg_tropical_fish",
    "skeleton_horse": "spawn_egg_skeleton_horse",
    "zombie_horse": "spawn_egg_zombie_horse",
    "zombie_villager": "spawn_egg_zombie_villager",
    "glow_squid": "spawn_egg_glow_squid",
    "ender_dragon": "spawn_egg_ender_dragon",
    "copper_golem": "spawn_egg_copper_golem",
    "happy_ghast": "spawn_egg_happy_ghast",
}

# Items whose grayscale textures should receive biome/material tint
ITEM_TINT_OVERRIDES: dict[str, tuple[int, int, int]] = {
    "short_grass": GRASS_TINT,
    "tall_grass": GRASS_TINT,
    "fern": GRASS_TINT,
    "large_fern": GRASS_TINT,
    "bush": GRASS_TINT,
    "leaf_litter": (140, 128, 86),
    "vine": FOLIAGE_TINT,
    "waterlily": LILY_TINT,
    "lily_pad": LILY_TINT,
    "oak_leaves": FOLIAGE_TINT,
    "jungle_leaves": (72, 181, 24),
    "acacia_leaves": (107, 169, 44),
    "dark_oak_leaves": (66, 130, 31),
    "spruce_leaves": SPRUCE_TINT,
    "birch_leaves": BIRCH_TINT,
    "mangrove_leaves": MANGROVE_TINT,
    "leather_helmet": LEATHER_TINT,
    "leather_chestplate": LEATHER_TINT,
    "leather_leggings": LEATHER_TINT,
    "leather_boots": LEATHER_TINT,
    "leather_horse_armor": LEATHER_TINT,
    "wolf_armor": (214, 186, 160),
}

# Items that get a subtle purple enchantment sheen in vanilla inventory
ENCHANTED_GLINT_ITEMS: set[str] = {
    "enchanted_golden_apple",
    "debug_stick",
}


def strip_json_comments(src: str) -> str:
    out: list[str] = []
    i = 0
    n = len(src)
    in_str = False
    esc = False
    while i < n:
        c = src[i]
        if in_str:
            out.append(c)
            if esc:
                esc = False
            elif c == "\\":
                esc = True
            elif c == '"':
                in_str = False
            i += 1
        else:
            if c == '"':
                in_str = True
                out.append(c)
                i += 1
            elif c == "/" and i + 1 < n and src[i + 1] == "/":
                i += 2
                while i < n and src[i] != "\n":
                    i += 1
            elif c == "/" and i + 1 < n and src[i + 1] == "*":
                i += 2
                while i + 1 < n and not (src[i] == "*" and src[i + 1] == "/"):
                    i += 1
                i += 2
            else:
                out.append(c)
                i += 1
    return "".join(out)


def load_jsonc(path: pathlib.Path) -> Any:
    return json.loads(strip_json_comments(path.read_text("utf-8")))


def sparse_clone_bedrock_samples(tag: str, dest: pathlib.Path) -> pathlib.Path:
    print(f"[1/4] Sparse-cloning Mojang/bedrock-samples ({tag}) into {dest} ...")
    subprocess.run(
        [
            "git",
            "clone",
            "--depth=1",
            "--branch",
            tag,
            "--filter=blob:none",
            "--sparse",
            "https://github.com/Mojang/bedrock-samples.git",
            str(dest),
        ],
        check=True,
    )
    subprocess.run(
        [
            "git",
            "-C",
            str(dest),
            "sparse-checkout",
            "set",
            "--no-cone",
            "/resource_pack/blocks.json",
            "/resource_pack/textures/item_texture.json",
            "/resource_pack/textures/terrain_texture.json",
            "/resource_pack/textures/items/",
            "/resource_pack/textures/blocks/",
            "/resource_pack/textures/entity/shield.png",
            "/resource_pack/textures/entity/chest/",
            "/resource_pack/textures/entity/shulker/",
        ],
        check=True,
    )
    return dest


def load_texture(path: pathlib.Path) -> Image.Image:
    im = Image.open(path).convert("RGBA")
    # Crop animated vertical texture strips (e.g. 16x512 compass/prismarine/water/fire) to frame 0
    w, h = im.size
    if w >= 4 and h > w and h % w == 0:
        im = im.crop((0, 0, w, w))
    return im


def is_grayscale_image(im: Image.Image) -> bool:
    px = im.get_flattened_data() if hasattr(im, "get_flattened_data") else list(im.getdata())
    vis = [c for c in px if c[3] > 20]
    if not vis:
        return False
    return all(abs(c[0] - c[1]) <= 3 and abs(c[1] - c[2]) <= 3 for c in vis)


def apply_multiply_tint(im: Image.Image, rgb: tuple[int, int, int]) -> Image.Image:
    r_t, g_t, b_t = rgb
    out = im.copy()
    px = out.load()
    w, h = out.size
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            if a > 0:
                px[x, y] = (
                    (r * r_t) // 255,
                    (g * g_t) // 255,
                    (b * b_t) // 255,
                    a,
                )
    return out


def apply_enchant_glint(im: Image.Image) -> Image.Image:
    """Subtle purple diagonal enchantment glint on non-transparent pixels."""
    out = im.copy()
    px = out.load()
    w, h = out.size
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            if a > 20:
                band = ((x + y) % 10)
                boost = 0.34 if band in (0, 1, 2) else 0.16
                nr = min(255, int(r * (1 - boost) + 188 * boost))
                ng = min(255, int(g * (1 - boost) + 92 * boost))
                nb = min(255, int(b * (1 - boost) + 255 * boost))
                px[x, y] = (nr, ng, nb, a)
    return out


def scale_2d_crisp(im: Image.Image, size: int = TILE_SIZE) -> Image.Image:
    """Crisp nearest-neighbor fit into `size x size`, preserving aspect ratio and centering."""
    w, h = im.size
    if w == size and h == size:
        return im.copy()
    if w == 16 and h == 16 and size == 32:
        return im.resize((32, 32), Image.Resampling.NEAREST)
    scale = min(size / w, size / h)
    nw = max(1, int(round(w * scale)))
    nh = max(1, int(round(h * scale)))
    resized = im.resize((nw, nh), Image.Resampling.NEAREST)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    canvas.paste(resized, ((size - nw) // 2, (size - nh) // 2), resized)
    return canvas


def render_shield_icon(rp: pathlib.Path) -> Image.Image:
    """Extracts the crisp front face from vanilla `textures/entity/shield.png`."""
    p = rp / "textures/entity/shield.png"
    if p.exists():
        raw = Image.open(p).convert("RGBA")
        # In Minecraft's 64x64 shield UV, front face is at (1, 1) size 12x22
        if raw.size[0] >= 14 and raw.size[1] >= 24:
            front = raw.crop((1, 1, 13, 23))
            # Scale slightly into 32x32 centered (12x22 -> 15x28 or 16x28 crisp)
            canvas = Image.new("RGBA", (TILE_SIZE, TILE_SIZE), (0, 0, 0, 0))
            scaled = front.resize((16, 28), Image.Resampling.NEAREST)
            canvas.paste(scaled, (8, 2), scaled)
            return canvas
    # Fallback minimal wooden/iron shield
    return Image.new("RGBA", (TILE_SIZE, TILE_SIZE), (0, 0, 0, 0))


def render_banner_icon(color_name: str) -> Image.Image:
    """Renders a crisp 32x32 pixel-art Minecraft hanging banner in the exact dye color."""
    r, g, b = DYE_COLORS.get(color_name, (240, 240, 240))
    # Build on 16x16 grid then exact 2x upscale to 32x32 for authentic pixel look
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()

    wood_dark = (104, 78, 42, 255)
    wood_mid = (142, 108, 60, 255)
    wood_light = (168, 130, 74, 255)

    # Bottom wooden pole (x=7..8, y=12..15)
    for y in range(12, 16):
        px[7, y] = wood_mid
        px[8, y] = wood_dark
    # Top crossbar (x=3..12, y=1)
    for x in range(3, 13):
        px[x, 1] = wood_light if x % 2 == 0 else wood_mid
        px[x, 2] = wood_dark

    # Banner cloth (x=4..11, y=2..12) with subtle vertical weave & edge shade
    for y in range(2, 13):
        for x in range(4, 12):
            shade = 1.0
            if x == 4:
                shade = 1.06
            elif x == 11 or y == 12:
                shade = 0.78
            elif y == 2:
                shade = 0.88
            elif (x + y) % 4 == 0:
                shade = 0.94
            cr = max(0, min(255, int(r * shade)))
            cg = max(0, min(255, int(g * shade)))
            cb = max(0, min(255, int(b * shade)))
            px[x, y] = (cr, cg, cb, 255)

    return im.resize((TILE_SIZE, TILE_SIZE), Image.Resampling.NEAREST)


def sample_tex_nearest(px_data: Any, tw: int, th: int, u: float, v: float) -> tuple[int, int, int, int]:
    ix = min(tw - 1, max(0, int(u * tw)))
    iy = min(th - 1, max(0, int(v * th)))
    return px_data[ix, iy]


def shade_rgba(rgba: tuple[int, int, int, int], factor: float) -> tuple[int, int, int, int]:
    r, g, b, a = rgba
    if a == 0:
        return (0, 0, 0, 0)
    return (
        max(0, min(255, int(r * factor))),
        max(0, min(255, int(g * factor))),
        max(0, min(255, int(b * factor))),
        a,
    )


def composite_over(dst: tuple[int, int, int, int], src: tuple[int, int, int, int]) -> tuple[int, int, int, int]:
    sr, sg, sb, sa = src
    if sa == 0:
        return dst
    if sa == 255 or dst[3] == 0:
        return src
    dr, dg, db, da = dst
    af = sa / 255.0
    inv = 1.0 - af
    out_a = sa + int(da * inv)
    if out_a == 0:
        return (0, 0, 0, 0)
    out_r = int((sr * af + dr * (da / 255.0) * inv) / (out_a / 255.0))
    out_g = int((sg * af + dg * (da / 255.0) * inv) / (out_a / 255.0))
    out_b = int((sb * af + db * (da / 255.0) * inv) / (out_a / 255.0))
    return (min(255, out_r), min(255, out_g), min(255, out_b), min(255, out_a))


def render_iso_boxes(
    boxes: list[tuple[float, float, float, float, float, float]],
    top_img: Image.Image,
    left_img: Image.Image,
    right_img: Image.Image,
    size: int = TILE_SIZE,
) -> Image.Image:
    """
    Renders one or more axis-aligned boxes in [0,1]^3 in authentic Minecraft
    isometric GUI projection onto a 32x32 RGBA tile using exact ray-box intersection.

    Coordinate system (Minecraft-style):
      x in [0, 1] -> goes down-right on screen
      z in [0, 1] -> goes down-left on screen
      y in [0, 1] -> goes up on screen (y=0 bottom, y=1 top)
    Camera looks from (+X, +Y, +Z) toward origin along orthographic ray (-1, -1, -1):
      - Visible faces are:
          +Y (Top face):    100% brightness
          +Z (Front-Left):   82% brightness  (distinctive front face: furnace/chest/pumpkin)
          +X (Right side):   64% brightness  (shadowed side face)
    """
    top_px = top_img.load()
    left_px = left_img.load()
    right_px = right_img.load()
    tw, th = top_img.size
    lw, lh = left_img.size
    rw, rh = right_img.size

    # Projection constants chosen so a [0,1]^3 cube spans 28x30 inside 32x32 with crisp 2:1 slopes:
    #   screen_x = cx + (x - z) * HX
    #   screen_y = cy + (x + z) * HY - y * VY
    # For (x,y,z) in [0,1]^3:
    #   x-z in [-1, 1] => screen_x in [cx - HX, cx + HX] => width = 2*HX = 28 (HX=14)
    #   top corner (0,1,0): screen_y = cy - VY
    #   bottom corner (1,0,1): screen_y = cy + 2*HY
    #   height = 2*HY + VY = 14 + 16 = 30 => top=1, bottom=31!
    cx = size * 0.5
    HX = 13.8
    HY = 6.9
    VY = 15.8
    cy = 1.0 + VY  # top vertex at y=1.0, bottom vertex at y=30.6

    # Orthographic ray direction in world space (moving away from camera):
    # From screen_x = cx + (x - z)*HX, screen_y = cy + (x + z)*HY - y*VY
    # Solving for a point on ray at y = 0:
    #   x - z = (sx - cx) / HX = a
    #   x + z = (sy - cy) / HY = b  (at y = 0)
    #   => x0 = (a + b)/2, z0 = (b - a)/2, y0 = 0
    # Ray vector d = (dx, dy, dz) keeping screen_x, screen_y constant:
    #   dx - dz = 0 => dx = dz = -1
    #   (dx + dz)*HY - dy*VY = 0 => -2*HY = dy*VY => dy = -2*HY/VY
    dx = -1.0
    dz = -1.0
    dy = -(2.0 * HY) / VY

    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out_px = out.load()

    # Check if textures have meaningful alpha transparency (glass, leaves, spawner, etc.)
    def has_transparency(im: Image.Image) -> bool:
        extrema = im.getextrema()
        return extrema[3][0] < 250

    transparent_mode = has_transparency(top_img) or has_transparency(left_img) or has_transparency(right_img)

    for py in range(size):
        sy = py + 0.5
        b = (sy - cy) / HY
        for px in range(size):
            sx = px + 0.5
            a = (sx - cx) / HX

            # Ray origin far in front of camera (t = -10 along d, i.e. +10 toward camera)
            x0 = 0.5 * (a + b) - 10.0 * dx
            y0 = 0.0 - 10.0 * dy
            z0 = 0.5 * (b - a) - 10.0 * dz

            # Collect all front-face hits across boxes, sorted front-to-back by t
            hits: list[tuple[float, tuple[int, int, int, int]]] = []
            for bx0, by0, bz0, bx1, by1, bz1 in boxes:
                # Top face (+Y): y = by1
                t = (by1 - y0) / dy
                hx = x0 + t * dx
                hz = z0 + t * dz
                if bx0 - 1e-6 <= hx <= bx1 + 1e-6 and bz0 - 1e-6 <= hz <= bz1 + 1e-6:
                    u = max(0.0, min(0.9999, hx))
                    v = max(0.0, min(0.9999, hz))
                    col = shade_rgba(sample_tex_nearest(top_px, tw, th, u, v), 1.00)
                    if col[3] > 0:
                        hits.append((t, col))

                # Front-Left face (+Z): z = bz1
                t = (bz1 - z0) / dz
                hx = x0 + t * dx
                hy = y0 + t * dy
                if bx0 - 1e-6 <= hx <= bx1 + 1e-6 and by0 - 1e-6 <= hy <= by1 + 1e-6:
                    u = max(0.0, min(0.9999, hx))
                    v = max(0.0, min(0.9999, 1.0 - hy))
                    col = shade_rgba(sample_tex_nearest(left_px, lw, lh, u, v), 0.84)
                    if col[3] > 0:
                        hits.append((t, col))

                # Right-Side face (+X): x = bx1
                t = (bx1 - x0) / dx
                hy = y0 + t * dy
                hz = z0 + t * dz
                if by0 - 1e-6 <= hy <= by1 + 1e-6 and bz0 - 1e-6 <= hz <= bz1 + 1e-6:
                    u = max(0.0, min(0.9999, 1.0 - hz))
                    v = max(0.0, min(0.9999, 1.0 - hy))
                    col = shade_rgba(sample_tex_nearest(right_px, rw, rh, u, v), 0.66)
                    if col[3] > 0:
                        hits.append((t, col))

                # For translucent blocks (stained glass, ice), also sample inner back faces subtly
                if transparent_mode:
                    # Back-bottom (-Y): y = by0
                    t = (by0 - y0) / dy
                    hx = x0 + t * dx
                    hz = z0 + t * dz
                    if bx0 <= hx <= bx1 and bz0 <= hz <= bz1:
                        col = shade_rgba(sample_tex_nearest(top_px, tw, th, hx, hz), 0.50)
                        if col[3] > 0:
                            hits.append((t, col))

            if not hits:
                continue
            hits.sort(key=lambda item: item[0])
            if not transparent_mode:
                out_px[px, py] = hits[0][1]
            else:
                # Composite back-to-front
                acc = (0, 0, 0, 0)
                for _, col in reversed(hits):
                    acc = composite_over(acc, col)
                out_px[px, py] = acc

    return out


# Predefined 3D block geometries in [0,1]^3
BOX_FULL_CUBE = [(0.0, 0.0, 0.0, 1.0, 1.0, 1.0)]
BOX_SLAB = [(0.0, 0.0, 0.0, 1.0, 0.5, 1.0)]
BOX_STAIRS = [
    (0.0, 0.0, 0.0, 1.0, 0.5, 1.0),
    (0.0, 0.5, 0.0, 0.5, 1.0, 1.0),
]
BOX_CARPET = [(0.0, 0.0, 0.0, 1.0, 0.14, 1.0)]
BOX_PRESSURE_PLATE = [(0.08, 0.0, 0.08, 0.92, 0.14, 0.92)]
BOX_TRAPDOOR = [(0.0, 0.0, 0.0, 1.0, 0.22, 1.0)]
BOX_BUTTON = [(0.26, 0.0, 0.34, 0.74, 0.26, 0.66)]
BOX_FENCE = [
    # Two vertical posts + two crossbars along X
    (0.12, 0.0, 0.37, 0.37, 1.0, 0.63),
    (0.63, 0.0, 0.37, 0.88, 1.0, 0.63),
    (0.0, 0.68, 0.43, 1.0, 0.86, 0.57),
    (0.0, 0.28, 0.43, 1.0, 0.46, 0.57),
]
BOX_FENCE_GATE = [
    (0.05, 0.18, 0.42, 0.20, 0.94, 0.58),
    (0.80, 0.18, 0.42, 0.95, 0.94, 0.58),
    (0.20, 0.32, 0.44, 0.80, 0.82, 0.56),
]
BOX_WALL = [
    (0.24, 0.0, 0.24, 0.76, 1.0, 0.76),
    (0.0, 0.0, 0.31, 1.0, 0.80, 0.69),
]
BOX_ENCHANTING_TABLE = [(0.0, 0.0, 0.0, 1.0, 0.75, 1.0)]
BOX_DAYLIGHT_DETECTOR = [(0.0, 0.0, 0.0, 1.0, 0.38, 1.0)]
BOX_END_PORTAL_FRAME = [(0.0, 0.0, 0.0, 1.0, 0.82, 1.0)]
BOX_CHEST = [(0.06, 0.0, 0.06, 0.94, 0.88, 0.94)]
BOX_CACTUS = [(0.06, 0.0, 0.06, 0.94, 1.0, 0.94)]
BOX_ANVIL = [
    (0.12, 0.0, 0.12, 0.88, 0.25, 0.88),
    (0.25, 0.25, 0.28, 0.75, 0.62, 0.72),
    (0.06, 0.62, 0.18, 0.94, 1.0, 0.82),
]


class VanillaResourceIndex:
    def __init__(self, rp_dir: pathlib.Path) -> None:
        self.rp = rp_dir
        self.blocks_json: dict[str, Any] = load_jsonc(rp_dir / "blocks.json")
        self.item_tex: dict[str, Any] = load_jsonc(rp_dir / "textures/item_texture.json").get("texture_data", {})
        self.terrain_tex: dict[str, Any] = load_jsonc(rp_dir / "textures/terrain_texture.json").get("texture_data", {})

        self.rel_to_file: dict[str, pathlib.Path] = {}
        self.item_stem_to_file: dict[str, pathlib.Path] = {}
        self.block_stem_to_file: dict[str, pathlib.Path] = {}
        self.spawn_egg_stem_to_file: dict[str, pathlib.Path] = {}

        for sub in ("items", "blocks", "entity"):
            base = rp_dir / "textures" / sub
            if not base.exists():
                continue
            for p in sorted(base.rglob("*")):
                if not p.is_file():
                    continue
                low = p.name.lower()
                if not (low.endswith(".png") or low.endswith(".tga")):
                    continue
                if any(tag in low for tag in ("_mer.", "_mers.", "_normal.tga", "_heightmap.")):
                    continue
                rel_no_ext = p.relative_to(rp_dir).as_posix().rsplit(".", 1)[0].lower()
                # Prefer PNG over TGA when both exist
                if rel_no_ext not in self.rel_to_file or low.endswith(".png"):
                    self.rel_to_file[rel_no_ext] = p
                stem = p.stem.lower()
                if sub == "items":
                    if "spawn_eggs" in p.parts:
                        self.spawn_egg_stem_to_file[stem] = p
                    if stem not in self.item_stem_to_file or low.endswith(".png"):
                        self.item_stem_to_file[stem] = p
                elif sub == "blocks":
                    if stem not in self.block_stem_to_file or low.endswith(".png"):
                        self.block_stem_to_file[stem] = p

        # Lowercase key lookups for JSON maps
        self.item_tex_lower = {k.lower(): v for k, v in self.item_tex.items()}
        self.terrain_tex_lower = {k.lower(): v for k, v in self.terrain_tex.items()}
        self.blocks_lower = {k.lower(): v for k, v in self.blocks_json.items() if k != "format_version"}

    def resolve_rel_path(self, rel_path: str) -> pathlib.Path | None:
        norm = rel_path.strip().lower().removesuffix(".png").removesuffix(".tga")
        if not norm.startswith("textures/"):
            norm = "textures/" + norm
        return self.rel_to_file.get(norm)

    def extract_first_atlas_path(self, node: Any) -> tuple[str | None, str | None]:
        """Returns (texture_rel_path, optional_hex_tint_or_overlay)."""
        if isinstance(node, str) and node.strip():
            return node.strip(), None
        if isinstance(node, dict):
            path = node.get("path")
            tint = node.get("tint_color") or node.get("overlay_color")
            if isinstance(path, str) and path.strip():
                return path.strip(), tint
        if isinstance(node, list):
            for el in node:
                p, t = self.extract_first_atlas_path(el)
                if p:
                    return p, t
        return None, None

    def resolve_terrain_key(self, tex_key: str) -> tuple[pathlib.Path | None, str | None]:
        k = tex_key.lower()
        entry = self.terrain_tex_lower.get(k)
        if isinstance(entry, dict):
            rel, tint = self.extract_first_atlas_path(entry.get("textures"))
            if rel:
                p = self.resolve_rel_path(rel)
                if p:
                    return p, tint
        # Direct block stem fallback
        if k in self.block_stem_to_file:
            return self.block_stem_to_file[k], None
        return None, None

    def resolve_item_tex_key(self, key: str) -> pathlib.Path | None:
        entry = self.item_tex_lower.get(key.lower())
        if isinstance(entry, dict):
            rel, _ = self.extract_first_atlas_path(entry.get("textures"))
            if rel:
                p = self.resolve_rel_path(rel)
                if p:
                    return p
        return None

    def resolve_block_faces(self, block_id: str) -> tuple[pathlib.Path, pathlib.Path, pathlib.Path] | None:
        """
        Resolves (top_path, front_left_path, right_side_path) for a Bedrock block ID
        using `blocks.json` (`carried_textures` preferred over `textures`) + `terrain_texture.json`.
        """
        bid = EXPLICIT_BLOCK_ID.get(block_id, block_id)

        # Special crisp handling for grass_block using pre-colored carried assets
        if bid == "grass":
            top_p = self.resolve_rel_path("textures/blocks/grass_carried")
            side_p = self.resolve_rel_path("textures/blocks/grass_side_carried")
            if top_p and side_p:
                return (top_p, side_p, side_p)

        # Waxed copper variants share exact textures with unwaxed variants
        if bid.startswith("waxed_") and bid not in self.blocks_lower:
            unwaxed = bid.removeprefix("waxed_")
            res = self.resolve_block_faces(unwaxed)
            if res:
                return res

        # Colored shulker boxes: combine shulker_top_<color>
        if bid.endswith("_shulker_box") or bid == "shulker_box":
            color = bid.removesuffix("_shulker_box") if bid.endswith("_shulker_box") else "undyed"
            if color == "light_gray":
                color = "silver"
            top_p = (
                self.resolve_rel_path(f"textures/blocks/shulker_top_{color}")
                or self.resolve_rel_path("textures/blocks/shulker_top_undyed")
            )
            if top_p:
                return (top_p, top_p, top_p)

        # Chests
        if bid == "chest":
            t = self.resolve_rel_path("textures/blocks/chest_top")
            f = self.resolve_rel_path("textures/blocks/chest_front")
            s = self.resolve_rel_path("textures/blocks/chest_side")
            if t and f and s:
                return (t, f, s)
        if bid == "trapped_chest":
            t = self.resolve_rel_path("textures/blocks/chest_top")
            f = self.resolve_rel_path("textures/blocks/trapped_chest_front") or self.resolve_rel_path("textures/blocks/chest_front")
            s = self.resolve_rel_path("textures/blocks/chest_side")
            if t and f and s:
                return (t, f, s)
        if bid == "ender_chest":
            t = self.resolve_rel_path("textures/blocks/ender_chest_top")
            f = self.resolve_rel_path("textures/blocks/ender_chest_front")
            s = self.resolve_rel_path("textures/blocks/ender_chest_side")
            if t and f and s:
                return (t, f, s)

        obj = self.blocks_lower.get(bid)
        if isinstance(obj, dict):
            tex_spec = obj.get("carried_textures") or obj.get("textures")
            if isinstance(tex_spec, str):
                p, _ = self.resolve_terrain_key(tex_spec)
                if p:
                    return (p, p, p)
            elif isinstance(tex_spec, dict):
                def pick(*keys: str) -> pathlib.Path | None:
                    for kk in keys:
                        val = tex_spec.get(kk)
                        if isinstance(val, str):
                            p, _ = self.resolve_terrain_key(val)
                            if p:
                                return p
                    return None

                up = pick("up", "side", "south", "north", "east", "west", "down")
                # In Bedrock blocks.json, front face of furnace/chest/pumpkin/dispenser is usually `south` or `north`
                front = pick("south", "north", "side", "east", "west", "up")
                side = pick("east", "west", "side", "north", "south", "up")
                if up and front and side:
                    return (up, front, side)

        # Fallback: derive from base material for stairs/slabs/fences/walls/buttons/plates/trapdoors/carpets
        for suffix in (
            "_stairs", "_slab", "_wall", "_fence_gate", "_fence",
            "_pressure_plate", "_button", "_trapdoor", "_carpet",
        ):
            if bid.endswith(suffix):
                base = bid.removesuffix(suffix)
                for cand in (
                    base,
                    base + "s",
                    base + "_planks",
                    base + "_block",
                    "planks_" + base,
                    base.removeprefix("waxed_"),
                    base.removeprefix("waxed_") + "_block",
                ):
                    if cand != bid:
                        res = self.resolve_block_faces(cand)
                        if res:
                            return res

        # Direct stem patterns in textures/blocks
        direct_cands = [
            bid,
            f"{bid}_carried",
        ]
        for c in direct_cands:
            if c in self.block_stem_to_file:
                p = self.block_stem_to_file[c]
                return (p, p, p)

        top = (
            self.block_stem_to_file.get(f"{bid}_top")
            or self.block_stem_to_file.get(f"{bid}_side")
            or self.block_stem_to_file.get(f"{bid}_front")
        )
        front = (
            self.block_stem_to_file.get(f"{bid}_front_off")
            or self.block_stem_to_file.get(f"{bid}_front")
            or self.block_stem_to_file.get(f"{bid}_side")
            or top
        )
        side = (
            self.block_stem_to_file.get(f"{bid}_side")
            or front
            or top
        )
        if top and front and side:
            return (top, front, side)

        return None

    def resolve_2d_item_file(self, short: str) -> pathlib.Path | None:
        # 1. Explicit item overrides
        if short in EXPLICIT_ITEM_PATH:
            p = self.resolve_rel_path(EXPLICIT_ITEM_PATH[short])
            if p:
                return p

        # 2. Spawn eggs -> prioritize new individual pixel-art spawn_eggs/!
        if short.endswith("_spawn_egg"):
            mob = short.removesuffix("_spawn_egg")
            alias_stem = SPAWN_EGG_ALIAS.get(mob, f"spawn_egg_{mob}")
            for stem in (
                alias_stem,
                f"spawn_egg_{mob}",
                f"spawn_egg_{mob.replace('_', '')}",
                f"egg_{mob}",
                f"egg_{mob.replace('_', '')}",
            ):
                if stem in self.spawn_egg_stem_to_file:
                    return self.spawn_egg_stem_to_file[stem]
                if stem in self.item_stem_to_file:
                    return self.item_stem_to_file[stem]
            # Final fallback to generic spawn_egg
            return self.item_stem_to_file.get("spawn_egg")

        # 3. Harnesses (<color>_harness -> textures/items/harness/harness_<color>)
        if short.endswith("_harness"):
            color = short.removesuffix("_harness")
            p = self.resolve_rel_path(f"textures/items/harness/harness_{color}")
            if p:
                return p

        # 4. Bundles (<color>_bundle -> textures/items/bundle_<color>)
        if short.endswith("_bundle"):
            color = short.removesuffix("_bundle")
            p = self.resolve_rel_path(f"textures/items/bundle_{color}")
            if p:
                return p

        # 5. Beds (<color>_bed -> textures/items/bed_<color>)
        if short.endswith("_bed"):
            color = short.removesuffix("_bed")
            if color == "light_gray":
                color = "silver"
            p = self.resolve_rel_path(f"textures/items/bed_{color}")
            if p:
                return p

        # 6. Candles (<color>_candle -> textures/items/candles/<color>_candle)
        if short.endswith("_candle") or short == "candle":
            p = self.resolve_rel_path(f"textures/items/candles/{short}")
            if p:
                return p

        # 7. Dyes (<color>_dye -> textures/items/dye_powder_<color>)
        if short.endswith("_dye"):
            color = short.removesuffix("_dye")
            if color == "light_gray":
                color = "silver"
            for cand in (f"textures/items/dye_powder_{color}_new", f"textures/items/dye_powder_{color}"):
                p = self.resolve_rel_path(cand)
                if p:
                    return p

        # 8. Music discs (music_disc_* -> music_disc_* or record_*)
        if short.startswith("music_disc_"):
            suffix = short.removeprefix("music_disc_")
            for stem in (short, f"record_{suffix}"):
                if stem in self.item_stem_to_file:
                    return self.item_stem_to_file[stem]

        # 9. Nautilus armor (<mat>_nautilus_armor)
        if short.endswith("_nautilus_armor"):
            mat = short.removesuffix("_nautilus_armor")
            if mat == "golden":
                mat = "gold"
            p = self.resolve_rel_path(f"textures/items/nautilus_armor/{mat}_nautilus_armor")
            if p:
                return p

        # 10. Spears
        if short.endswith("_spear"):
            mat = short.removesuffix("_spear")
            if mat == "golden":
                mat = "gold"
            elif mat == "wooden":
                mat = "wood"
            p = self.resolve_rel_path(f"textures/items/spear/{mat}_spear")
            if p:
                return p

        # 11. Doors & Signs & Boats
        if short.endswith("_door"):
            p = self.item_stem_to_file.get(short) or self.item_stem_to_file.get("door_" + short.removesuffix("_door"))
            if p:
                return p
        if short.endswith("_sign"):
            wood = short.removesuffix("_sign")
            for stem in (short, f"sign_{wood}", f"sign_{wood.replace('_', '')}"):
                if stem in self.item_stem_to_file:
                    return self.item_stem_to_file[stem]
        if short.endswith("_chest_boat") or short.endswith("_chest_raft"):
            if short in self.item_stem_to_file:
                return self.item_stem_to_file[short]
        if short.endswith("_boat"):
            wood = short.removesuffix("_boat")
            for stem in (short, f"boat_{wood}", f"boat_{wood.replace('_', '')}"):
                if stem in self.item_stem_to_file:
                    return self.item_stem_to_file[stem]

        # 12. Direct item_texture.json & textures/items stem lookup
        p = self.resolve_item_tex_key(short)
        if p:
            return p
        if short in self.item_stem_to_file:
            return self.item_stem_to_file[short]

        # 13. Stained glass panes -> flat glass texture
        if short.endswith("_stained_glass_pane"):
            color = short.removesuffix("_stained_glass_pane")
            if color == "light_gray":
                color = "silver"
            p = self.block_stem_to_file.get(f"glass_{color}") or self.block_stem_to_file.get(f"{color}_stained_glass")
            if p:
                return p

        # 14. Waxed copper chains/lanterns/bars/grates/doors/lightning_rods
        if short.startswith("waxed_"):
            unwaxed = short.removeprefix("waxed_")
            p = self.resolve_2d_item_file(unwaxed)
            if p:
                return p

        return None

    def is_flat_block(self, short: str) -> bool:
        if short in FLAT_BLOCK_EXACT:
            return True
        if short.endswith(FLAT_BLOCK_SUFFIXES):
            return True
        return False

    def render_item(self, short: str, category: str) -> tuple[Image.Image | None, str]:
        """Returns (32x32 RGBA Image, mode_tag) for any catalog short item ID."""
        # Special procedural / entity-cropped vanilla icons
        if short == "shield":
            return render_shield_icon(self.rp), "entity_shield"
        if short.endswith("_banner") and not short.endswith("_banner_pattern"):
            color = short.removesuffix("_banner")
            if color in DYE_COLORS:
                return render_banner_icon(color), "banner"

        # 1. Check dedicated 2D item texture FIRST
        # (Wait: for true 3D blocks like `cake` or `hopper`, they DO have a 2D item icon in vanilla MC!)
        # Only skip item_tex if a block like `campfire`/`lantern`/`door`/`bed`/`sign` shouldn't be 3D —
        # actually in vanilla MC, ALL items that have an entry in textures/items/ render as 2D item icons!
        # Exceptions where a block stem accidentally collides with a non-matching item? Let's guard none needed except `snowball` vs `snow`, etc.
        item_file = self.resolve_2d_item_file(short)
        if item_file is not None:
            im = load_texture(item_file)
            if short in ITEM_TINT_OVERRIDES and is_grayscale_image(im):
                im = apply_multiply_tint(im, ITEM_TINT_OVERRIDES[short])
            elif short.startswith("leather_") or short == "wolf_armor":
                # Vanilla leather armor items in Bedrock are grayscale masks or already brown; tint if grayscale
                if is_grayscale_image(im):
                    im = apply_multiply_tint(im, ITEM_TINT_OVERRIDES.get(short, LEATHER_TINT))
            out = scale_2d_crisp(im, TILE_SIZE)
            if short in ENCHANTED_GLINT_ITEMS:
                out = apply_enchant_glint(out)
            return out, "2d_item"

        # 2. Check flat non-cube blocks (flowers, saplings, rails, torches, glass panes, etc.)
        if self.is_flat_block(short):
            faces = self.resolve_block_faces(short)
            if faces is not None:
                im = load_texture(faces[1])  # side/front texture
                if short in ITEM_TINT_OVERRIDES and is_grayscale_image(im):
                    im = apply_multiply_tint(im, ITEM_TINT_OVERRIDES[short])
                return scale_2d_crisp(im, TILE_SIZE), "2d_flat_block"

        # 3. 3D Isometric Block Rendering!
        faces = self.resolve_block_faces(short)
        if faces is not None:
            top_im = load_texture(faces[0])
            front_im = load_texture(faces[1])
            side_im = load_texture(faces[2])

            # Apply biome tint if any face is grayscale foliage/grass
            tint = ITEM_TINT_OVERRIDES.get(short)
            if tint is not None:
                if is_grayscale_image(top_im):
                    top_im = apply_multiply_tint(top_im, tint)
                if is_grayscale_image(front_im):
                    front_im = apply_multiply_tint(front_im, tint)
                if is_grayscale_image(side_im):
                    side_im = apply_multiply_tint(side_im, tint)

            # Choose exact 3D shape based on block type
            if short.endswith("_slab"):
                boxes, kind = BOX_SLAB, "3d_slab"
            elif short.endswith("_stairs"):
                boxes, kind = BOX_STAIRS, "3d_stairs"
            elif short.endswith("_carpet") or short == "snow_layer":
                boxes, kind = BOX_CARPET, "3d_carpet"
            elif short.endswith("_pressure_plate"):
                boxes, kind = BOX_PRESSURE_PLATE, "3d_plate"
            elif short.endswith("_trapdoor"):
                boxes, kind = BOX_TRAPDOOR, "3d_trapdoor"
            elif short.endswith("_button"):
                boxes, kind = BOX_BUTTON, "3d_button"
            elif short.endswith("_fence_gate"):
                boxes, kind = BOX_FENCE_GATE, "3d_fence_gate"
            elif short.endswith("_fence"):
                boxes, kind = BOX_FENCE, "3d_fence"
            elif short.endswith("_wall"):
                boxes, kind = BOX_WALL, "3d_wall"
            elif short == "enchanting_table":
                boxes, kind = BOX_ENCHANTING_TABLE, "3d_block"
            elif short == "daylight_detector":
                boxes, kind = BOX_DAYLIGHT_DETECTOR, "3d_block"
            elif short == "end_portal_frame":
                boxes, kind = BOX_END_PORTAL_FRAME, "3d_block"
            elif short in ("chest", "trapped_chest", "ender_chest") or short.endswith("_chest"):
                boxes, kind = BOX_CHEST, "3d_chest"
            elif short == "cactus":
                boxes, kind = BOX_CACTUS, "3d_block"
            elif short == "anvil":
                boxes, kind = BOX_ANVIL, "3d_block"
            else:
                boxes, kind = BOX_FULL_CUBE, "3d_cube"

            return render_iso_boxes(boxes, top_im, front_im, side_im, TILE_SIZE), kind

        return None, "missing"


def load_catalog(tsv_path: pathlib.Path) -> list[tuple[str, str, str]]:
    items: list[tuple[str, str, str]] = []
    for raw in tsv_path.read_text("utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split("\t")
        if len(parts) < 5:
            continue
        short = parts[0].strip().lower().removeprefix("minecraft:")
        items.append((short, parts[1], parts[3]))
    return items


def build_atlas(
    source_dir: pathlib.Path,
    catalog_tsv: pathlib.Path,
    out_dir: pathlib.Path,
    version_tag: str,
    preview_out: pathlib.Path | None = None,
) -> None:
    rp_dir = source_dir / "resource_pack"
    if not (rp_dir / "blocks.json").exists():
        raise SystemExit(f"Invalid Mojang/bedrock-samples directory: missing {rp_dir / 'blocks.json'}")

    catalog = load_catalog(catalog_tsv)
    print(f"[2/4] Loaded {len(catalog)} catalog items from {catalog_tsv}")

    idx = VanillaResourceIndex(rp_dir)

    unique_tiles: list[Image.Image] = []
    tile_hash_to_index: dict[str, int] = {}
    item_to_tile: dict[str, int] = {}
    mode_counts: dict[str, int] = {}
    missing: list[tuple[str, str, str]] = []

    for short, zh, cat in catalog:
        tile, mode = idx.render_item(short, cat)
        mode_counts[mode] = mode_counts.get(mode, 0) + 1
        if tile is None:
            missing.append((short, zh, cat))
            continue
        digest = hashlib.sha256(tile.tobytes()).hexdigest()
        tile_idx = tile_hash_to_index.get(digest)
        if tile_idx is None:
            tile_idx = len(unique_tiles)
            tile_hash_to_index[digest] = tile_idx
            unique_tiles.append(tile)
        item_to_tile[short] = tile_idx

    # Render bonus valid Bedrock inventory items that may exist in saves outside items_catalog.tsv
    bonus_items = [
        ("tipped_arrow", "药箭", "weapon"),
        ("lodestone_compass", "磁石指针", "tool"),
        ("furnace_minecart", "动力矿车", "redstone"),
    ]
    for short, zh, cat in bonus_items:
        if short in item_to_tile:
            continue
        tile, mode = idx.render_item(short, cat)
        if tile is not None:
            digest = hashlib.sha256(tile.tobytes()).hexdigest()
            tile_idx = tile_hash_to_index.get(digest)
            if tile_idx is None:
                tile_idx = len(unique_tiles)
                tile_hash_to_index[digest] = tile_idx
                unique_tiles.append(tile)
            item_to_tile[short] = tile_idx

    # Also register common legacy / alternate Bedrock item ID aliases pointing to existing catalog tiles
    legacy_aliases = {
        "grass": "grass_block",
        "reeds": "sugar_cane",
        "web": "cobweb",
        "deadbush": "dead_bush",
        "waterlily": "lily_pad",
        "brick_block": "bricks",
        "nether_brick": "nether_bricks",
        "hardened_clay": "terracotta",
        "slime": "slime_block",
        "snow": "snow_block",
        "end_bricks": "end_stone_bricks",
        "stonebrick": "stone_bricks",
        "quartz_ore": "nether_quartz_ore",
        "lit_pumpkin": "jack_o_lantern",
        "melon_block": "melon",
        "magma": "magma_block",
        "grass_path": "dirt_path",
        "wooden_door": "oak_door",
        "trapdoor": "oak_trapdoor",
        "fence_gate": "oak_fence_gate",
        "wooden_pressure_plate": "oak_pressure_plate",
        "wooden_button": "oak_button",
        "sign": "oak_sign",
        "tallgrass": "short_grass",
        "silver_glazed_terracotta": "light_gray_glazed_terracotta",
        "silver_dye": "light_gray_dye",
        "mob_spawner": "spawner",
        "light_block": "light_block_15",
        "cobblestone_stairs": "stone_stairs",
    }
    for alias, target in legacy_aliases.items():
        if alias not in item_to_tile and target in item_to_tile:
            item_to_tile[alias] = item_to_tile[target]

    # Register 22 ChunkBase-style 32x32 pixel structure icons (`struct:<id>`) inside the same atlas!
    structure_tiles = build_structure_icons(idx, item_to_tile, unique_tiles)
    for sid, stile in structure_tiles.items():
        digest = hashlib.sha256(stile.tobytes()).hexdigest()
        tile_idx = tile_hash_to_index.get(digest)
        if tile_idx is None:
            tile_idx = len(unique_tiles)
            tile_hash_to_index[digest] = tile_idx
            unique_tiles.append(stile)
        item_to_tile[f"struct:{sid}"] = tile_idx

    print(f"[3/4] Rendered {len(catalog) - len(missing)}/{len(catalog)} items + {len(structure_tiles)} structure icons ({len(unique_tiles)} unique 32x32 tiles)")
    print("      Render modes:", json.dumps(mode_counts, ensure_ascii=False))
    if missing:
        print(f"      WARNING: {len(missing)} missing items:")
        for m in missing[:40]:
            print("       -", m)

    # Pack unique tiles into compact square-ish sprite sheet
    cols = math.ceil(math.sqrt(len(unique_tiles)))
    rows = math.ceil(len(unique_tiles) / cols)
    atlas = Image.new("RGBA", (cols * TILE_SIZE, rows * TILE_SIZE), (0, 0, 0, 0))
    for i, tile in enumerate(unique_tiles):
        cx = (i % cols) * TILE_SIZE
        cy = (i // cols) * TILE_SIZE
        atlas.paste(tile, (cx, cy))

    out_dir.mkdir(parents=True, exist_ok=True)
    atlas_png = out_dir / "atlas.png"
    atlas_json = out_dir / "atlas.json"

    # Save lossless optimized PNG (keep RGBA for crisp alpha; quantize would lose smooth glass alpha)
    atlas.save(atlas_png, format="PNG", optimize=True, compress_level=9)

    meta = {
        "formatVersion": 1,
        "source": f"Mojang/bedrock-samples {version_tag}",
        "tileSize": TILE_SIZE,
        "columns": cols,
        "rows": rows,
        "uniqueTiles": len(unique_tiles),
        "mappedItems": len(item_to_tile),
        "items": item_to_tile,
    }
    atlas_json.write_text(json.dumps(meta, separators=(",", ":"), sort_keys=True), encoding="utf-8")

    png_kb = atlas_png.stat().st_size / 1024
    json_kb = atlas_json.stat().st_size / 1024
    print(f"[4/4] Wrote {atlas_png} ({atlas.size[0]}x{atlas.size[1]}, {png_kb:.1f} KB)")
    print(f"      Wrote {atlas_json} ({json_kb:.1f} KB)")

    if preview_out is not None:
        # Build a zoomed 2x curated visual QA sheet of all 22 structure icons inside ChunkBase-style circular pins!
        struct_ids = list(structure_tiles.keys())
        sc_cols = 6
        sc_rows = math.ceil(len(struct_ids) / sc_cols)
        cell = 84
        sheet = Image.new("RGBA", (sc_cols * cell + 16, sc_rows * cell + 16), (30, 42, 34, 255))
        draw = ImageDraw.Draw(sheet)
        for idx_s, sid in enumerate(struct_ids):
            r = idx_s // sc_cols
            c = idx_s % sc_cols
            x0 = 8 + c * cell
            y0 = 8 + r * cell
            # ChunkBase-style white bordered rounded badge
            draw.ellipse([x0 + 6, y0 + 8, x0 + cell - 6, y0 + cell - 4], fill=(0, 0, 0, 140))
            draw.ellipse([x0 + 6, y0 + 6, x0 + cell - 6, y0 + cell - 6], fill=(246, 248, 252, 255), outline=(28, 34, 44, 255), width=2)
            ti = item_to_tile.get(f"struct:{sid}")
            if ti is not None:
                icon = unique_tiles[ti].resize((52, 52), Image.Resampling.NEAREST)
                sheet.paste(icon, (x0 + (cell - 52) // 2, y0 + (cell - 52) // 2), icon)
        preview_out.parent.mkdir(parents=True, exist_ok=True)
        sheet.save(preview_out, format="PNG")
        print(f"      Wrote structure icons visual QA showcase: {preview_out}")


def _draw_px_grid(rows: list[str], palette: dict[str, tuple[int, int, int, int]]) -> Image.Image:
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    for y, row in enumerate(rows[:16]):
        for x, ch in enumerate(row[:16]):
            col = palette.get(ch)
            if col is not None:
                px[x, y] = col
    return im.resize((TILE_SIZE, TILE_SIZE), Image.Resampling.NEAREST)


def build_structure_icons(
    idx: VanillaResourceIndex,
    item_to_tile: dict[str, int],
    unique_tiles: list[Image.Image],
) -> dict[str, Image.Image]:
    """Builds 22 crisp 32x32 ChunkBase-style pixel structure icons using official Mojang textures + pixel architecture emblems."""

    def from_item(item_key: str) -> Image.Image:
        ti = item_to_tile.get(item_key)
        if ti is not None:
            return unique_tiles[ti].copy()
        tile, _ = idx.render_item(item_key, "block")
        return tile if tile is not None else Image.new("RGBA", (TILE_SIZE, TILE_SIZE), (0, 0, 0, 0))

    # Crisp 16x16 pixel-art architectural icons scaled 2x to 32x32
    village_house = _draw_px_grid(
        [
            ".......oo.......",
            "......oRRoo.....",
            ".....oRRRRRo....",
            "....oRrrrrRRo...",
            "...oRRrrrrRRRo..",
            "..oRRRrrrrRRRRo.",
            ".oRRRRrrrrRRRRRo",
            ".oLLLLLLLLLLLLLo",
            "..oLWWLLWWLLWLo.",
            "..oLWWLggGLWWLo.",
            "..oLWWLggGLWWLo.",
            "..oLLLLddLLLLLo.",
            "..oCCCCddCCCCCo.",
            "..oCccCddCccCCo.",
            "..oCCCCCCCCCCCo.",
            "..ooooooooooooo.",
        ],
        {
            "o": (36, 26, 18, 255),
            "R": (166, 94, 46, 255),
            "r": (132, 72, 34, 255),
            "L": (108, 80, 48, 255),
            "W": (212, 184, 134, 255),
            "g": (132, 224, 244, 255),
            "G": (214, 248, 255, 255),
            "d": (118, 76, 38, 255),
            "C": (138, 140, 142, 255),
            "c": (104, 106, 110, 255),
        },
    )

    desert_pyramid = _draw_px_grid(
        [
            "................",
            "..oooo....oooo..",
            "..oSSo....oSSo..",
            "..oSOo....oSOo..",
            "..oSSo.oo.oSSo..",
            "..oSSooSSooSSo..",
            ".ooSSSoSSoSSSoo.",
            ".oSSSSoSOoSSSSo.",
            ".oSOSSoBBoSSOSo.",
            ".oSSSSoSOoSSSSo.",
            ".oSSSoSddSoSSSo.",
            ".oSSSoSddSoSSSo.",
            ".oSSSoSddSoSSSo.",
            ".oSSSoSddSoSSSo.",
            ".oooooooooooooo.",
            "................",
        ],
        {
            "o": (64, 52, 32, 255),
            "S": (228, 212, 156, 255),
            "s": (198, 180, 126, 255),
            "O": (214, 114, 42, 255),
            "B": (46, 118, 184, 255),
            "d": (42, 34, 24, 255),
        },
    )

    jungle_temple = _draw_px_grid(
        [
            "................",
            "....oooooooo....",
            "....oCCMMCCo....",
            "...ooCMCCMCoo...",
            "...oMCCMMCCMo...",
            "..ooCCCCCCCCoo..",
            "..oMCMCCCCMCMo..",
            ".ooCCCMCCMCCCo..",
            ".oMMCCddddCCMo..",
            ".oCCCCddddCCCo..",
            ".oCMCCddddCCMo..",
            ".oCCCCddddCCCo..",
            ".oMMCCddddCMMo..",
            ".oCCMMCCCCCMCo..",
            ".ooooooooooooo..",
            "................",
        ],
        {
            "o": (34, 42, 30, 255),
            "C": (128, 132, 124, 255),
            "M": (78, 136, 56, 255),
            "d": (28, 30, 26, 255),
        },
    )

    igloo_dome = _draw_px_grid(
        [
            "................",
            "................",
            ".....oooooo.....",
            "...ooWWWWWWoo...",
            "..oWWWiWWiWWWo..",
            ".oWWWWWiiWWWWWo.",
            ".oWiWWWWWWWWiWo.",
            ".oWWWWooooWWWWo.",
            ".oWWWoBBBBooWWo.",
            ".oWWWoBddBBoWWo.",
            ".oWWWoBddBBoWWo.",
            ".oWWWoBddBBoWWo.",
            ".oWWWoBddBBoWWo.",
            ".oiiioBBBBBiioo.",
            ".oooooooooooooo.",
            "................",
        ],
        {
            "o": (52, 74, 96, 255),
            "W": (244, 250, 255, 255),
            "i": (196, 224, 246, 255),
            "B": (146, 194, 232, 255),
            "d": (44, 62, 86, 255),
        },
    )

    buried_treasure_x = _draw_px_grid(
        [
            "................",
            ".ooo........ooo.",
            ".oRRo......oRRo.",
            ".oRRRo....oRRRo.",
            "..oRRRo..oRRRo..",
            "...oRRRooRRRo...",
            "....oRRRRRRo....",
            ".....oRRRRo.....",
            ".....oRRRRo.....",
            "....oRRRRRRo....",
            "...oRRRooRRRo...",
            "..oRRRo..oRRRo..",
            ".oRRRo....oRRRo.",
            ".oRRo......oRRo.",
            ".ooo........ooo.",
            "................",
        ],
        {
            "o": (62, 12, 12, 255),
            "R": (232, 42, 42, 255),
        },
    )

    ruined_portal_icon = _draw_px_grid(
        [
            "....ooGGoo......",
            "...oOOGGOOo.....",
            "...oOooooOO.....",
            "...oOoPPoOOo....",
            "...oOoPPpoOO....",
            "...oOoPPPoCo....",
            "...oCoPPPoo.....",
            "...oOopPPo......",
            "...oOoPPPoOO....",
            "...oOoPPpoOO....",
            "...oOoPPPoOO....",
            "..oOOoPPPoOOo...",
            "..oNOOOOOOONo...",
            ".oNNNNNNNNNNNo..",
            ".ooooooooooooo..",
            "................",
        ],
        {
            "o": (22, 14, 30, 255),
            "O": (48, 34, 72, 255),
            "C": (118, 42, 214, 255),
            "P": (182, 74, 255, 255),
            "p": (224, 152, 255, 255),
            "G": (246, 206, 62, 255),
            "N": (146, 48, 48, 255),
        },
    )

    return {
        "village": village_house,
        "stronghold": from_item("ender_eye"),
        "ancient_city": from_item("warden_spawn_egg"),
        "trial_chamber": from_item("trial_spawner"),
        "mansion": from_item("totem_of_undying"),
        "ocean_monument": from_item("elder_guardian_spawn_egg"),
        "pillager_outpost": from_item("pillager_spawn_egg"),
        "desert_temple": desert_pyramid,
        "jungle_temple": jungle_temple,
        "swamp_hut": from_item("witch_spawn_egg"),
        "igloo": igloo_dome,
        "trail_ruins": from_item("brush"),
        "shipwreck": from_item("oak_boat"),
        "ocean_ruins": from_item("heart_of_the_sea"),
        "buried_treasure": buried_treasure_x,
        "mineshaft": from_item("chest_minecart"),
        "ruined_portal": ruined_portal_icon,
        "ruined_portal_nether": ruined_portal_icon,
        "nether_fortress": from_item("blaze_spawn_egg"),
        "bastion": from_item("piglin_brute_spawn_egg"),
        "nether_fossil": from_item("bone"),
        "end_city": from_item("elytra"),
    }


def main() -> None:
    repo_root = pathlib.Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser(description="Build MCBEdit bundled vanilla texture atlas from Mojang/bedrock-samples.")
    parser.add_argument("--source", type=pathlib.Path, default=None, help="Existing Mojang/bedrock-samples checkout directory")
    parser.add_argument("--tag", type=str, default=DEFAULT_TAG, help=f"Git tag to pull when --source is omitted (default: {DEFAULT_TAG})")
    parser.add_argument("--catalog", type=pathlib.Path, default=repo_root / "rust-core/mcbe-world/src/items_catalog.tsv")
    parser.add_argument("--out", type=pathlib.Path, default=repo_root / "android-app/app/src/main/assets/vanilla_textures")
    parser.add_argument("--preview", type=pathlib.Path, default=None, help="Optional PNG path to save visual QA showcase")
    args = parser.parse_args()

    if args.source is not None:
        build_atlas(args.source, args.catalog, args.out, args.tag, args.preview)
    else:
        with tempfile.TemporaryDirectory(prefix="mcbe_bedrock_samples_") as tmp:
            cloned = sparse_clone_bedrock_samples(args.tag, pathlib.Path(tmp) / "bedrock-samples")
            build_atlas(cloned, args.catalog, args.out, args.tag, args.preview)


if __name__ == "__main__":
    main()
