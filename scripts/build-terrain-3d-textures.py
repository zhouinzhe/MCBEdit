#!/usr/bin/env python3
"""
MCBEdit 3D Voxel Terrain Face Atlas Builder
===========================================
Extracts 16x16 per-face (top / bottom / side) block textures from official
Mojang/bedrock-samples and generates:
  1. `android-app/app/src/main/assets/terrain_3d/terrain_faces.png`
     Compact 18x18-cell atlas (16x16 tile + 1px edge-extruded border to prevent
     seam bleeding across mipmaps/angles on every OpenGL ES 3.0 GPU).
     Tile 0 is always solid white (255, 255, 255, 255) for Tier 1 Solid AO mode.
  2. `rust-core/mcbe-mesh/src/terrain_atlas_table.rs`
     Auto-generated zero-overhead Rust static lookup mapping Bedrock block IDs
     to `(top_tile, bottom_tile, side_tile)` indices and atlas dimensions.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import pathlib
import sys
from typing import Any

from PIL import Image

TILE_PX = 16
PAD_PX = 1
CELL_PX = TILE_PX + 2 * PAD_PX  # 18x18 cell

GRASS_TINT = (121, 192, 90)
FOLIAGE_TINT = (89, 174, 48)
SPRUCE_TINT = (97, 153, 97)
BIRCH_TINT = (128, 167, 85)
MANGROVE_TINT = (146, 198, 73)
WATER_TINT = (52, 118, 224)
LILY_TINT = (42, 146, 56)


def strip_json_comments(src: str) -> str:
    out: list[str] = []
    in_str = False
    esc = False
    i = 0
    n = len(src)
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
    return json.loads(strip_json_comments(path.read_text(encoding="utf-8-sig")))


def is_mostly_grayscale(im: Image.Image) -> bool:
    px = list(im.getdata())
    vis = [c for c in px if c[3] > 20]
    if not vis:
        return False
    return all(abs(c[0] - c[1]) <= 4 and abs(c[1] - c[2]) <= 4 for c in vis)


def multiply_tint(im: Image.Image, rgb: tuple[int, int, int], force_alpha: int | None = None) -> Image.Image:
    rt, gt, bt = rgb
    out = im.copy()
    px = out.load()
    w, h = out.size
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            if a > 0:
                na = force_alpha if force_alpha is not None else a
                px[x, y] = ((r * rt) // 255, (g * gt) // 255, (b * bt) // 255, na)
    return out


def load_tile_16(path: pathlib.Path) -> Image.Image:
    im = Image.open(path).convert("RGBA")
    w, h = im.size
    # Crop animated vertical strips (e.g. 16x512 water/lava/fire/prismarine) to frame 0
    if h > w and w > 0 and h % w == 0:
        im = im.crop((0, 0, w, w))
    if im.size != (TILE_PX, TILE_PX):
        im = im.resize((TILE_PX, TILE_PX), Image.Resampling.NEAREST)
    return im


def extrude_border(tile: Image.Image) -> Image.Image:
    """Wraps a 16x16 tile into an 18x18 cell with 1px edge-clamped border."""
    cell = Image.new("RGBA", (CELL_PX, CELL_PX), (0, 0, 0, 0))
    cell.paste(tile, (PAD_PX, PAD_PX))
    src = tile.load()
    dst = cell.load()
    # Top & bottom rows
    for x in range(TILE_PX):
        dst[x + PAD_PX, 0] = src[x, 0]
        dst[x + PAD_PX, CELL_PX - 1] = src[x, TILE_PX - 1]
    # Left & right columns
    for y in range(TILE_PX):
        dst[0, y + PAD_PX] = src[0, y]
        dst[CELL_PX - 1, y + PAD_PX] = src[TILE_PX - 1, y]
    # 4 corners
    dst[0, 0] = src[0, 0]
    dst[CELL_PX - 1, 0] = src[TILE_PX - 1, 0]
    dst[0, CELL_PX - 1] = src[0, TILE_PX - 1]
    dst[CELL_PX - 1, CELL_PX - 1] = src[TILE_PX - 1, TILE_PX - 1]
    return cell


class TerrainResolver:
    def __init__(self, rp_dir: pathlib.Path) -> None:
        self.rp_dir = rp_dir
        self.blocks_json = load_jsonc(rp_dir / "blocks.json")
        self.terrain_tex = load_jsonc(rp_dir / "textures/terrain_texture.json").get("texture_data", {})
        self.blocks_lower = {k.lower(): v for k, v in self.blocks_json.items() if k != "format_version"}
        self.terrain_lower = {k.lower(): v for k, v in self.terrain_tex.items()}

        self.rel_to_file: dict[str, pathlib.Path] = {}
        self.stem_to_file: dict[str, pathlib.Path] = {}
        blocks_dir = rp_dir / "textures/blocks"
        for p in sorted(blocks_dir.rglob("*")):
            if not p.is_file():
                continue
            low = p.name.lower()
            if not (low.endswith(".png") or low.endswith(".tga")):
                continue
            if any(tag in low for tag in ("_mer.", "_mers.", "_normal.tga", "_heightmap.")):
                continue
            rel_no_ext = p.relative_to(rp_dir).as_posix().rsplit(".", 1)[0].lower()
            if rel_no_ext not in self.rel_to_file or low.endswith(".png"):
                self.rel_to_file[rel_no_ext] = p
            stem = p.stem.lower()
            if stem not in self.stem_to_file or low.endswith(".png"):
                self.stem_to_file[stem] = p

    def resolve_rel(self, rel: str) -> pathlib.Path | None:
        norm = rel.strip().lower().removesuffix(".png").removesuffix(".tga")
        if not norm.startswith("textures/"):
            norm = "textures/" + norm
        return self.rel_to_file.get(norm)

    def extract_path(self, node: Any) -> str | None:
        if isinstance(node, str) and node.strip():
            return node.strip()
        if isinstance(node, dict):
            p = node.get("path")
            if isinstance(p, str) and p.strip():
                return p.strip()
        if isinstance(node, list):
            for item in node:
                p = self.extract_path(item)
                if p:
                    return p
        return None

    def resolve_terrain_key(self, key: str) -> pathlib.Path | None:
        k = key.lower()
        entry = self.terrain_lower.get(k)
        if isinstance(entry, dict):
            rel = self.extract_path(entry.get("textures"))
            if rel:
                p = self.resolve_rel(rel)
                if p:
                    return p
        return self.stem_to_file.get(k)

    def resolve_faces(self, bid: str, depth: int = 0) -> tuple[pathlib.Path, pathlib.Path, pathlib.Path] | None:
        """Returns (top_path, bottom_path, side_path)."""
        if depth > 4:
            return None

        # Special high-impact blocks for 3D terrain fidelity
        if bid in ("grass", "grass_block"):
            top = self.resolve_rel("textures/blocks/grass_carried") or self.resolve_rel("textures/blocks/grass_top")
            side = self.resolve_rel("textures/blocks/grass_side_carried") or self.resolve_rel("textures/blocks/grass_side")
            bot = self.resolve_rel("textures/blocks/dirt")
            if top and side and bot:
                return (top, bot, side)

        if bid in ("water", "flowing_water", "bubble_column"):
            w = self.resolve_rel("textures/blocks/water_still") or self.resolve_rel("textures/blocks/water_placeholder")
            if w:
                return (w, w, w)

        if bid in ("lava", "flowing_lava"):
            l = self.resolve_rel("textures/blocks/lava_still") or self.resolve_rel("textures/blocks/lava_placeholder")
            if l:
                return (l, l, l)

        if bid == "snow_layer":
            s = self.resolve_rel("textures/blocks/snow")
            if s:
                return (s, s, s)

        if bid == "dirt_path" or bid == "grass_path":
            t = self.resolve_rel("textures/blocks/grass_path_top")
            s = self.resolve_rel("textures/blocks/grass_path_side")
            b = self.resolve_rel("textures/blocks/dirt")
            if t and s and b:
                return (t, b, s)

        if bid == "chest" or bid == "trapped_chest":
            t = self.resolve_rel("textures/blocks/chest_top")
            s = self.resolve_rel("textures/blocks/chest_front") or self.resolve_rel("textures/blocks/chest_side")
            if t and s:
                return (t, t, s)

        if bid == "ender_chest":
            t = self.resolve_rel("textures/blocks/ender_chest_top")
            s = self.resolve_rel("textures/blocks/ender_chest_front")
            if t and s:
                return (t, t, s)

        if bid.startswith("waxed_") and bid not in self.blocks_lower:
            res = self.resolve_faces(bid.removeprefix("waxed_"), depth + 1)
            if res:
                return res

        if bid.startswith("infested_") and bid not in self.blocks_lower:
            res = self.resolve_faces(bid.removeprefix("infested_"), depth + 1)
            if res:
                return res

        if bid.startswith("double_") and bid not in self.blocks_lower:
            res = self.resolve_faces(bid.removeprefix("double_"), depth + 1)
            if res:
                return res

        obj = self.blocks_lower.get(bid)
        if isinstance(obj, dict):
            spec = obj.get("carried_textures") or obj.get("textures")
            if isinstance(spec, str):
                p = self.resolve_terrain_key(spec)
                if p:
                    return (p, p, p)
            elif isinstance(spec, dict):
                def pick(*keys: str) -> pathlib.Path | None:
                    for kk in keys:
                        v = spec.get(kk)
                        if isinstance(v, str):
                            p = self.resolve_terrain_key(v)
                            if p:
                                return p
                    return None

                top = pick("up", "side", "north", "south", "east", "west", "down")
                bot = pick("down", "up", "side", "north", "south", "east", "west")
                side = pick("side", "south", "north", "east", "west", "up", "down")
                if top and bot and side:
                    return (top, bot, side)

        # Material suffix fallbacks for slabs/stairs/fences/walls/carpets/etc.
        for suffix in (
            "_stairs", "_slab", "_double_slab", "_wall", "_fence_gate", "_fence",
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
                        res = self.resolve_faces(cand, depth + 1)
                        if res:
                            return res

        if bid in self.stem_to_file:
            p = self.stem_to_file[bid]
            return (p, p, p)

        top = self.stem_to_file.get(f"{bid}_top") or self.stem_to_file.get(f"{bid}_side")
        bot = self.stem_to_file.get(f"{bid}_bottom") or top
        side = self.stem_to_file.get(f"{bid}_side") or self.stem_to_file.get(f"{bid}_front") or top
        if top and bot and side:
            return (top, bot, side)
        return None


def tint_if_needed(bid: str, face_role: str, path: pathlib.Path, im: Image.Image) -> Image.Image:
    stem = path.stem.lower()
    if bid in ("water", "flowing_water", "bubble_column"):
        return multiply_tint(im, WATER_TINT, force_alpha=182)
    if bid in ("grass", "grass_block") and face_role == "top" and is_mostly_grayscale(im):
        return multiply_tint(im, GRASS_TINT)
    if bid in ("short_grass", "tall_grass", "tallgrass", "fern", "large_fern", "vine", "sugar_cane", "reeds"):
        if is_mostly_grayscale(im):
            return multiply_tint(im, GRASS_TINT)
    if bid in ("waterlily", "lily_pad") and is_mostly_grayscale(im):
        return multiply_tint(im, LILY_TINT)
    if "leaves" in bid or "leaves" in stem:
        if is_mostly_grayscale(im):
            if "spruce" in bid:
                return multiply_tint(im, SPRUCE_TINT)
            if "birch" in bid:
                return multiply_tint(im, BIRCH_TINT)
            if "mangrove" in bid:
                return multiply_tint(im, MANGROVE_TINT)
            return multiply_tint(im, FOLIAGE_TINT)
    return im


def main() -> int:
    parser = argparse.ArgumentParser(description="Build 16x16 3D terrain face atlas + Rust lookup table")
    parser.add_argument("--source", type=pathlib.Path, required=True, help="Path to Mojang/bedrock-samples")
    args = parser.parse_args()

    repo_root = pathlib.Path(__file__).resolve().parent.parent
    rp_dir = args.source / "resource_pack"
    if not (rp_dir / "blocks.json").exists():
        print(f"ERROR: blocks.json not found under {rp_dir}", file=sys.stderr)
        return 1

    resolver = TerrainResolver(rp_dir)

    # Collect all candidate block IDs from blocks.json + items_catalog.tsv + essential aliases
    block_ids: set[str] = set(resolver.blocks_lower.keys())
    block_ids.update({
        "grass_block", "short_grass", "tall_grass", "tallgrass", "water", "flowing_water",
        "lava", "flowing_lava", "snow_layer", "dirt_path", "grass_path", "stone_bricks",
        "mossy_stone_bricks", "cracked_stone_bricks", "chiseled_stone_bricks",
        "oak_planks", "spruce_planks", "birch_planks", "jungle_planks", "acacia_planks",
        "dark_oak_planks", "mangrove_planks", "cherry_planks", "bamboo_planks", "pale_oak_planks",
        "oak_log", "spruce_log", "birch_log", "jungle_log", "acacia_log", "dark_oak_log",
        "oak_leaves", "spruce_leaves", "birch_leaves", "jungle_leaves", "acacia_leaves",
        "dark_oak_leaves", "mangrove_leaves", "cherry_leaves", "pale_oak_leaves",
        "white_wool", "orange_wool", "magenta_wool", "light_blue_wool", "yellow_wool",
        "lime_wool", "pink_wool", "gray_wool", "light_gray_wool", "cyan_wool", "purple_wool",
        "blue_wool", "brown_wool", "green_wool", "red_wool", "black_wool",
        "white_concrete", "orange_concrete", "magenta_concrete", "light_blue_concrete",
        "yellow_concrete", "lime_concrete", "pink_concrete", "gray_concrete",
        "light_gray_concrete", "cyan_concrete", "purple_concrete", "blue_concrete",
        "brown_concrete", "green_concrete", "red_concrete", "black_concrete",
        "white_stained_glass", "orange_stained_glass", "magenta_stained_glass",
        "light_blue_stained_glass", "yellow_stained_glass", "lime_stained_glass",
        "pink_stained_glass", "gray_stained_glass", "light_gray_stained_glass",
        "cyan_stained_glass", "purple_stained_glass", "blue_stained_glass",
        "brown_stained_glass", "green_stained_glass", "red_stained_glass", "black_stained_glass",
    })

    catalog_tsv = repo_root / "rust-core/mcbe-world/src/items_catalog.tsv"
    if catalog_tsv.exists():
        for line in catalog_tsv.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            short = line.split("\t", 1)[0].strip().lower().removeprefix("minecraft:")
            block_ids.add(short)

    # Deduplicated 16x16 tiles (Tile 0 = pure white for Tier 1 & fallback tint)
    tiles: list[Image.Image] = [Image.new("RGBA", (TILE_PX, TILE_PX), (255, 255, 255, 255))]
    hash_to_idx: dict[str, int] = {hashlib.sha256(tiles[0].tobytes()).hexdigest(): 0}
    raw_cache: dict[pathlib.Path, Image.Image] = {}

    def intern_tile(im: Image.Image) -> int:
        h = hashlib.sha256(im.tobytes()).hexdigest()
        idx = hash_to_idx.get(h)
        if idx is None:
            idx = len(tiles)
            tiles.append(im)
            hash_to_idx[h] = idx
        return idx

    def load_cached(p: pathlib.Path) -> Image.Image:
        im = raw_cache.get(p)
        if im is None:
            im = load_tile_16(p)
            raw_cache[p] = im
        return im

    block_map: dict[str, tuple[int, int, int]] = {}
    for bid in sorted(block_ids):
        if bid in ("air", "cave_air", "void_air", "structure_void", "barrier"):
            continue
        faces = resolver.resolve_faces(bid)
        if not faces:
            continue
        top_p, bot_p, side_p = faces
        try:
            top_im = tint_if_needed(bid, "top", top_p, load_cached(top_p))
            bot_im = tint_if_needed(bid, "bottom", bot_p, load_cached(bot_p))
            side_im = tint_if_needed(bid, "side", side_p, load_cached(side_p))
        except Exception:
            continue
        t_idx = intern_tile(top_im)
        b_idx = intern_tile(bot_im)
        s_idx = intern_tile(side_im)
        block_map[bid] = (t_idx, b_idx, s_idx)

    total_tiles = len(tiles)
    cols = math.ceil(math.sqrt(total_tiles))
    rows = math.ceil(total_tiles / cols)
    atlas_w = cols * CELL_PX
    atlas_h = rows * CELL_PX
    atlas = Image.new("RGBA", (atlas_w, atlas_h), (0, 0, 0, 0))
    for i, tile in enumerate(tiles):
        c = i % cols
        r = i // cols
        atlas.paste(extrude_border(tile), (c * CELL_PX, r * CELL_PX))

    out_dir = repo_root / "android-app/app/src/main/assets/terrain_3d"
    out_dir.mkdir(parents=True, exist_ok=True)
    out_png = out_dir / "terrain_faces.png"
    atlas.save(out_png, format="PNG", optimize=True)

    out_json = out_dir / "terrain_faces.json"
    out_json.write_text(
        json.dumps(
            {
                "formatVersion": 1,
                "tilePx": TILE_PX,
                "padPx": PAD_PX,
                "cellPx": CELL_PX,
                "columns": cols,
                "rows": rows,
                "uniqueTiles": total_tiles,
                "mappedBlocks": len(block_map),
            },
            indent=2,
        )
        + "\n",
        encoding="utf-8",
    )

    # Generate Rust zero-alloc static lookup table
    rs_dir = repo_root / "rust-core/mcbe-mesh/src"
    rs_dir.mkdir(parents=True, exist_ok=True)
    rs_file = rs_dir / "terrain_atlas_table.rs"
    lines = [
        "// @generated by scripts/build-terrain-3d-textures.py — DO NOT EDIT MANUALLY",
        "",
        f"pub const ATLAS_COLS: u32 = {cols};",
        f"pub const ATLAS_ROWS: u32 = {rows};",
        f"pub const TILE_PX: f32 = {TILE_PX}.0;",
        f"pub const PAD_PX: f32 = {PAD_PX}.0;",
        f"pub const CELL_PX: f32 = {CELL_PX}.0;",
        f"pub const ATLAS_WIDTH_PX: f32 = {atlas_w}.0;",
        f"pub const ATLAS_HEIGHT_PX: f32 = {atlas_h}.0;",
        f"pub const UNIQUE_TILES: u16 = {total_tiles};",
        "",
        "/// Returns `(top_tile, bottom_tile, side_tile)` indices into `assets/terrain_3d/terrain_faces.png`.",
        "#[inline]",
        "pub fn lookup_block_faces(short_name: &str) -> Option<(u16, u16, u16)> {",
        "    match short_name {",
    ]
    for bid, (ti, bi, si) in sorted(block_map.items()):
        esc = bid.replace("\\", "\\\\").replace('"', '\\"')
        lines.append(f'        "{esc}" => Some(({ti}, {bi}, {si})),')
    lines.extend([
        "        _ => None,",
        "    }",
        "}",
        "",
    ])
    rs_file.write_text("\n".join(lines), encoding="utf-8")

    kb = out_png.stat().st_size / 1024.0
    print(
        f"Built 3D terrain atlas: {atlas_w}x{atlas_h} ({cols}x{rows} cells, "
        f"{total_tiles} unique 16x16 tiles, {len(block_map)} mapped blocks) -> "
        f"{out_png} ({kb:.1f} KB)"
    )
    print(f"Generated Rust lookup table -> {rs_file}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
