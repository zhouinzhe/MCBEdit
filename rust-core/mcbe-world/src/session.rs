use std::collections::{BTreeMap, HashSet};
use std::fs::{self, File};
use std::io::Write;
use std::path::{Path, PathBuf};

use mcbe_leveldb::log::WriteBatch;
use mcbe_leveldb::LevelDb;
use mcbe_nbt::tree_json::{
    parse_scalar_tag, remove_by_path, set_by_path, tag_to_tree_node, NbtTreeNode,
};
use mcbe_nbt::{
    read_le_root, read_le_stream, read_level_dat, write_le_root, write_le_stream, write_level_dat,
    LevelDat, NbtCompound, NbtList, NbtTag,
};
use serde::{Deserialize, Serialize};

use crate::catalog::biome_name;
use crate::chunk::ChunkSurfaceSummary;
use crate::entities::{hex_decode_8, hex_encode, BlockInspectDto, MapMarkerDto};
use crate::error::{Result, WorldError};
use crate::inventory::{
    apply_player_profile, read_player_profile, read_player_summary, PlayerProfileDto,
    PlayerSummaryDto,
};
use crate::keys::{
    actor_key, chunk_key, chunk_tag, digp_key, key_belongs_to_chunk, parse_chunk_key, subchunk_key,
    Dimension, LOCAL_PLAYER_KEY, PLAYER_SERVER_PREFIX,
};
use crate::world_settings::{apply_world_settings, read_world_settings, WorldSettingsDto};

const MAX_UNDO_HISTORY: usize = 50;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct WorldSummaryDto {
    pub world_dir: String,
    pub level_name: String,
    pub seed: String,
    pub game_type: i32,
    pub difficulty: i32,
    pub storage_version: i32,
    pub last_opened_version: String,
    pub spawn_x: i32,
    pub spawn_y: i32,
    pub spawn_z: i32,
    pub player_count: usize,
    pub dirty_changes: usize,
    pub can_undo: bool,
    pub can_redo: bool,
    pub has_icon: bool,
}

#[derive(Clone)]
struct DraftSnapshot {
    level_dat: LevelDat,
    level_dat_dirty: bool,
    pending_kv: BTreeMap<Vec<u8>, Option<Vec<u8>>>,
}

/// Active editing session for a Minecraft Bedrock world located inside the App sandbox workspace.
pub struct WorldSession {
    world_dir: PathBuf,
    db: LevelDb,
    level_dat: LevelDat,
    level_dat_dirty: bool,
    /// Unsaved LevelDB mutations (`Some(val)` = Put, `None` = Delete).
    pending_kv: BTreeMap<Vec<u8>, Option<Vec<u8>>>,
    undo_stack: Vec<DraftSnapshot>,
    redo_stack: Vec<DraftSnapshot>,
    /// Pre-indexed set of generated `(cx, cz)` chunks per dimension for O(1) empty-chunk skipping.
    chunk_index: BTreeMap<Dimension, HashSet<(i32, i32)>>,
    /// Pre-indexed list of valid player LevelDB keys (`~local_player` first, then `player_server_*`).
    player_keys: Vec<Vec<u8>>,
}

impl WorldSession {
    pub fn open(world_dir: impl AsRef<Path>) -> Result<Self> {
        let world_dir = world_dir.as_ref().to_path_buf();
        let level_dat_path = world_dir.join("level.dat");
        if !level_dat_path.exists() {
            return Err(WorldError::InvalidWorld(format!(
                "missing level.dat in {:?}",
                world_dir
            )));
        }
        let db_dir = world_dir.join("db");
        if !db_dir.exists() {
            return Err(WorldError::InvalidWorld(format!(
                "missing db/ directory in {:?}",
                world_dir
            )));
        }

        let ld_bytes = fs::read(&level_dat_path)?;
        let level_dat = read_level_dat(&ld_bytes)?;
        let db = LevelDb::open(&db_dir)?;
        let chunk_index = Self::build_chunk_index(&db);
        let player_keys = Self::build_player_index(&db);

        Ok(Self {
            world_dir,
            db,
            level_dat,
            level_dat_dirty: false,
            pending_kv: BTreeMap::new(),
            undo_stack: Vec::new(),
            redo_stack: Vec::new(),
            chunk_index,
            player_keys,
        })
    }

    fn build_player_index(db: &LevelDb) -> Vec<Vec<u8>> {
        let mut keys = Vec::new();
        if db.get(LOCAL_PLAYER_KEY).ok().flatten().is_some() {
            keys.push(LOCAL_PLAYER_KEY.to_vec());
        }
        if let Ok(mut server_keys) = db.list_keys_matching(|k| k.starts_with(PLAYER_SERVER_PREFIX)) {
            server_keys.sort();
            server_keys.dedup();
            keys.extend(server_keys);
        }
        keys
    }

    fn build_chunk_index(db: &LevelDb) -> BTreeMap<Dimension, HashSet<(i32, i32)>> {
        let mut map: BTreeMap<Dimension, HashSet<(i32, i32)>> = BTreeMap::new();
        if let Ok(keys) = db.list_keys_matching(|k| {
            parse_chunk_key(k)
                .map(|p| {
                    matches!(
                        p.tag,
                        chunk_tag::SUBCHUNK_PREFIX
                            | chunk_tag::VERSION
                            | chunk_tag::VERSION_LEGACY
                            | chunk_tag::LEGACY_TERRAIN
                            | chunk_tag::DATA_3D
                            | chunk_tag::DATA_2D
                    )
                })
                .unwrap_or(false)
        }) {
            for k in keys {
                if let Some(p) = parse_chunk_key(&k) {
                    map.entry(p.dim).or_default().insert((p.cx, p.cz));
                }
            }
        }
        map
    }

    pub fn chunk_index_for(&self, dim: Dimension) -> Option<&HashSet<(i32, i32)>> {
        self.chunk_index.get(&dim)
    }

    pub fn db(&self) -> &LevelDb {
        &self.db
    }

    pub fn pending_kv(&self) -> &BTreeMap<Vec<u8>, Option<Vec<u8>>> {
        &self.pending_kv
    }

    pub fn world_dir(&self) -> &Path {
        &self.world_dir
    }

    pub(crate) fn push_undo_snapshot(&mut self) {
        self.push_undo();
    }

    pub(crate) fn set_pending_kv(&mut self, key: Vec<u8>, val: Option<Vec<u8>>) {
        self.pending_kv.insert(key, val);
    }

    pub(crate) fn mark_chunk_indexed(&mut self, dim: Dimension, cx: i32, cz: i32) {
        self.chunk_index.entry(dim).or_default().insert((cx, cz));
    }

    pub(crate) fn unmark_chunk_indexed(&mut self, dim: Dimension, cx: i32, cz: i32) {
        if let Some(set) = self.chunk_index.get_mut(&dim) {
            set.remove(&(cx, cz));
        }
    }

    fn rebuild_effective_chunk_index(&mut self) {
        let mut idx = Self::build_chunk_index(&self.db);
        for (k, v_opt) in &self.pending_kv {
            if let Some(p) = parse_chunk_key(k) {
                if matches!(
                    p.tag,
                    chunk_tag::SUBCHUNK_PREFIX
                        | chunk_tag::VERSION
                        | chunk_tag::DATA_3D
                        | chunk_tag::DATA_2D
                ) {
                    if v_opt.is_some() {
                        idx.entry(p.dim).or_default().insert((p.cx, p.cz));
                    }
                }
            }
        }
        self.chunk_index = idx;
    }

    pub fn is_chunk_pending_deleted(&self, cx: i32, cz: i32, dim: Dimension) -> bool {
        let ver_key = chunk_key(cx, cz, dim, chunk_tag::VERSION);
        if matches!(self.pending_kv.get(&ver_key), Some(None)) {
            return true;
        }
        let sc0 = subchunk_key(cx, cz, dim, 0);
        matches!(self.pending_kv.get(&sc0), Some(None))
    }

    fn push_undo(&mut self) {
        if self.undo_stack.len() >= MAX_UNDO_HISTORY {
            self.undo_stack.remove(0);
        }
        self.undo_stack.push(DraftSnapshot {
            level_dat: self.level_dat.clone(),
            level_dat_dirty: self.level_dat_dirty,
            pending_kv: self.pending_kv.clone(),
        });
        self.redo_stack.clear();
    }

    pub fn undo(&mut self) -> bool {
        let Some(prev) = self.undo_stack.pop() else {
            return false;
        };
        self.redo_stack.push(DraftSnapshot {
            level_dat: self.level_dat.clone(),
            level_dat_dirty: self.level_dat_dirty,
            pending_kv: self.pending_kv.clone(),
        });
        self.level_dat = prev.level_dat;
        self.level_dat_dirty = prev.level_dat_dirty;
        self.pending_kv = prev.pending_kv;
        self.rebuild_effective_chunk_index();
        true
    }

    pub fn redo(&mut self) -> bool {
        let Some(next) = self.redo_stack.pop() else {
            return false;
        };
        self.undo_stack.push(DraftSnapshot {
            level_dat: self.level_dat.clone(),
            level_dat_dirty: self.level_dat_dirty,
            pending_kv: self.pending_kv.clone(),
        });
        self.level_dat = next.level_dat;
        self.level_dat_dirty = next.level_dat_dirty;
        self.pending_kv = next.pending_kv;
        self.rebuild_effective_chunk_index();
        true
    }

    /// Reads the effective value for a LevelDB key, checking unsaved draft mutations first.
    pub fn get_effective(&self, key: &[u8]) -> Result<Option<Vec<u8>>> {
        if let Some(pending) = self.pending_kv.get(key) {
            return Ok(pending.clone());
        }
        Ok(self.db.get(key)?)
    }

    pub fn summary(&self) -> Result<WorldSummaryDto> {
        let settings = read_world_settings(&self.level_dat);
        let dirty_changes = self.pending_kv.len() + if self.level_dat_dirty { 1 } else { 0 };
        Ok(WorldSummaryDto {
            world_dir: self.world_dir.to_string_lossy().into_owned(),
            level_name: settings.level_name,
            seed: settings.seed,
            game_type: settings.game_type,
            difficulty: settings.difficulty,
            storage_version: settings.storage_version,
            last_opened_version: settings.last_opened_version,
            spawn_x: settings.spawn_x,
            spawn_y: settings.spawn_y,
            spawn_z: settings.spawn_z,
            player_count: self.player_keys.len(),
            dirty_changes,
            can_undo: !self.undo_stack.is_empty(),
            can_redo: !self.redo_stack.is_empty(),
            has_icon: self.world_dir.join("world_icon.jpeg").exists(),
        })
    }

    pub fn world_settings(&self) -> WorldSettingsDto {
        read_world_settings(&self.level_dat)
    }

    pub fn update_world_settings(&mut self, dto: &WorldSettingsDto) {
        self.push_undo();
        apply_world_settings(&mut self.level_dat, dto);
        self.level_dat_dirty = true;
    }

    pub fn list_players(&self) -> Result<Vec<PlayerSummaryDto>> {
        let mut out = Vec::with_capacity(self.player_keys.len());
        for k in &self.player_keys {
            if let Some(raw) = self.get_effective(k)? {
                if let Ok((_, comp)) = read_le_root(&raw) {
                    // Filter out non-entity lookup stub keys that lack both Pos and Inventory
                    if comp.get("Pos").is_none() && comp.get("Inventory").is_none() {
                        continue;
                    }
                    let key_str = String::from_utf8_lossy(k).into_owned();
                    out.push(read_player_summary(&key_str, &comp));
                }
            }
        }
        Ok(out)
    }

    pub fn get_player_profile(&self, player_key: &str) -> Result<PlayerProfileDto> {
        let raw = self
            .get_effective(player_key.as_bytes())?
            .ok_or_else(|| WorldError::NotFound(format!("player key '{player_key}'")))?;
        let (_, comp) = read_le_root(&raw)?;
        Ok(read_player_profile(player_key, &comp))
    }

    pub fn update_player_profile(&mut self, dto: &PlayerProfileDto) -> Result<()> {
        let key_bytes = dto.key.as_bytes().to_vec();
        let raw = self
            .get_effective(&key_bytes)?
            .ok_or_else(|| WorldError::NotFound(format!("player key '{}'", dto.key)))?;
        let (root_name, mut comp) = read_le_root(&raw)?;
        apply_player_profile(&mut comp, dto);
        let encoded = write_le_root(&root_name, &comp);

        self.push_undo();
        self.pending_kv.insert(key_bytes, Some(encoded));
        Ok(())
    }

    /// Inspects a single block column and collects its BlockEntities and Actors.
    pub fn inspect_block(
        &self,
        block_x: i32,
        block_z: i32,
        dim: Dimension,
        is_slime: bool,
    ) -> Result<BlockInspectDto> {
        let cx = block_x.div_euclid(16);
        let cz = block_z.div_euclid(16);
        let lx = block_x.rem_euclid(16) as usize;
        let lz = block_z.rem_euclid(16) as usize;
        let col = lz * 16 + lx;

        let summary_opt = if self.is_chunk_pending_deleted(cx, cz, dim) {
            None
        } else {
            ChunkSurfaceSummary::decode_with_overlay(
                &self.db,
                Some(&self.pending_kv),
                cx,
                cz,
                dim,
                1,
                true,
            )?
        };

        let (generated, surface_block, surface_y, biome_id, biome_label) = match summary_opt {
            Some(s) => {
                let bid = s.biome_id[col];
                (
                    true,
                    s.top_block[col].clone(),
                    s.surface_y[col] as i32,
                    bid,
                    biome_name(bid).to_string(),
                )
            }
            None => {
                let seed = self.world_seed();
                if let Some(bg) = crate::seed_finder::cached_biome_generator(seed, dim) {
                    let (bid, est_y) = if dim == Dimension::Overworld {
                        bg.surface_biome_at_block(block_x, block_z)
                    } else {
                        (bg.biome_at_block(block_x, 64, block_z), 64)
                    };
                    (
                        false,
                        "minecraft:air".to_string(),
                        est_y,
                        bid,
                        format!("{}（种子预测）", biome_name(bid)),
                    )
                } else {
                    (false, "minecraft:air".to_string(), 0, 1, biome_name(1).to_string())
                }
            }
        };

        let block_entities = self.read_chunk_block_entity_markers(cx, cz, dim)?;
        let actors = self.read_chunk_actor_markers(cx, cz, dim)?;

        Ok(BlockInspectDto {
            block_x,
            block_z,
            chunk_x: cx,
            chunk_z: cz,
            dimension: dim as i32,
            generated,
            surface_block,
            surface_y,
            biome_id,
            biome_name: biome_label,
            is_slime_chunk: is_slime,
            block_entities,
            actors,
        })
    }

    /// Returns the parsed 64-bit world seed from `level.dat`.
    pub fn world_seed(&self) -> i64 {
        let ws = self.world_settings();
        crate::seed_finder::parse_bedrock_seed(&ws.seed)
    }

    /// Lists map markers (spawn, players, block entities, actors) within the visible chunk viewport.
    pub fn list_markers_in_range(
        &self,
        dim: Dimension,
        min_cx: i32,
        max_cx: i32,
        min_cz: i32,
        max_cz: i32,
    ) -> Result<Vec<MapMarkerDto>> {
        let mut markers = Vec::new();

        // World spawn (Overworld only)
        if dim == Dimension::Overworld {
            let ws = self.world_settings();
            markers.push(MapMarkerDto {
                kind: "spawn".into(),
                id: "world_spawn".into(),
                label: "世界出生点".into(),
                x: ws.spawn_x as f32,
                y: ws.spawn_y as f32,
                z: ws.spawn_z as f32,
                dimension: 0,
                chunk_x: ws.spawn_x.div_euclid(16),
                chunk_z: ws.spawn_z.div_euclid(16),
            });
        }

        // Players in this dimension
        for p in self.list_players()? {
            if p.dimension == dim as i32 {
                markers.push(MapMarkerDto {
                    kind: "player".into(),
                    id: p.key,
                    label: p.display_name,
                    x: p.pos_x,
                    y: p.pos_y,
                    z: p.pos_z,
                    dimension: p.dimension,
                    chunk_x: (p.pos_x.floor() as i32).div_euclid(16),
                    chunk_z: (p.pos_z.floor() as i32).div_euclid(16),
                });
            }
        }

        // Clamp scan box so zooming far out stays snappy on mobile
        let clamped_min_cx = min_cx.max(max_cx - 24);
        let clamped_min_cz = min_cz.max(max_cz - 24);
        let max_extra = 250usize;

        'outer: for cz in clamped_min_cz..=max_cz {
            for cx in clamped_min_cx..=max_cx {
                if self.is_chunk_pending_deleted(cx, cz, dim) {
                    continue;
                }
                for m in self.read_chunk_block_entity_markers(cx, cz, dim)? {
                    markers.push(m);
                    if markers.len() >= max_extra {
                        break 'outer;
                    }
                }
                for m in self.read_chunk_actor_markers(cx, cz, dim)? {
                    markers.push(m);
                    if markers.len() >= max_extra {
                        break 'outer;
                    }
                }
            }
        }

        Ok(markers)
    }

    fn read_chunk_block_entity_markers(
        &self,
        cx: i32,
        cz: i32,
        dim: Dimension,
    ) -> Result<Vec<MapMarkerDto>> {
        let key = chunk_key(cx, cz, dim, chunk_tag::BLOCK_ENTITY);
        let Some(raw) = self.get_effective(&key)? else {
            return Ok(Vec::new());
        };
        let Ok(compounds) = read_le_stream(&raw) else {
            return Ok(Vec::new());
        };
        let mut out = Vec::with_capacity(compounds.len());
        for (idx, (_, c)) in compounds.iter().enumerate() {
            let id_str = c.get_str("id").unwrap_or("BlockEntity");
            let x = c.get_int("x").unwrap_or(cx * 16) as f32;
            let y = c.get_int("y").unwrap_or(64) as f32;
            let z = c.get_int("z").unwrap_or(cz * 16) as f32;
            out.push(MapMarkerDto {
                kind: "block_entity".into(),
                id: format!("{cx},{cz},{},{idx}", dim as i32),
                label: id_str.to_string(),
                x,
                y,
                z,
                dimension: dim as i32,
                chunk_x: cx,
                chunk_z: cz,
            });
        }
        Ok(out)
    }

    fn read_chunk_actor_markers(
        &self,
        cx: i32,
        cz: i32,
        dim: Dimension,
    ) -> Result<Vec<MapMarkerDto>> {
        let mut out = Vec::new();
        // Modern 1.18.30–26.x actor storage: digp + actorprefix
        let dk = digp_key(cx, cz, dim);
        if let Some(digest) = self.get_effective(&dk)? {
            for id_chunk in digest.chunks_exact(8) {
                let id_arr: [u8; 8] = id_chunk.try_into().unwrap();
                let ak = actor_key(&id_arr);
                if let Some(raw) = self.get_effective(&ak)? {
                    if let Ok((_, c)) = read_le_root(&raw) {
                        let ident = c.get_str("identifier").unwrap_or("minecraft:entity");
                        let custom = c.get_str("CustomName").filter(|s| !s.is_empty());
                        let label = match custom {
                            Some(n) => format!("{n} ({ident})"),
                            None => ident.strip_prefix("minecraft:").unwrap_or(ident).to_string(),
                        };
                        let (x, y, z) = extract_entity_pos(&c, cx, cz);
                        out.push(MapMarkerDto {
                            kind: "actor".into(),
                            id: hex_encode(&id_arr),
                            label,
                            x,
                            y,
                            z,
                            dimension: dim as i32,
                            chunk_x: cx,
                            chunk_z: cz,
                        });
                    }
                }
            }
        }
        Ok(out)
    }

    /// Reads an arbitrary NBT target (`level_dat`, `player`, `actor`, `block_entity`) as a JSON tree.
    pub fn get_nbt_tree(&self, target_kind: &str, target_id: &str) -> Result<NbtTreeNode> {
        let comp = self.load_target_compound(target_kind, target_id)?;
        let title = match target_kind {
            "level_dat" => "level.dat".to_string(),
            _ => format!("{target_kind}:{target_id}"),
        };
        Ok(tag_to_tree_node(title, &NbtTag::Compound(comp)))
    }

    /// Applies a path-based mutation (`set` or `delete`) to any NBT target.
    pub fn mutate_nbt_node(
        &mut self,
        target_kind: &str,
        target_id: &str,
        path: &[String],
        op: &str,
        tag_type: &str,
        value: &str,
        elem_type: Option<&str>,
    ) -> Result<()> {
        let mut comp = self.load_target_compound(target_kind, target_id)?;
        match op {
            "set" => {
                let new_tag = parse_scalar_tag(tag_type, value, elem_type)?;
                set_by_path(&mut comp, path, new_tag)?;
            }
            "delete" => {
                remove_by_path(&mut comp, path)?;
            }
            other => {
                return Err(WorldError::InvalidOperation(format!(
                    "unsupported NBT mutation op '{other}'"
                )));
            }
        }
        self.save_target_compound(target_kind, target_id, comp)
    }

    fn load_target_compound(&self, target_kind: &str, target_id: &str) -> Result<NbtCompound> {
        match target_kind {
            "level_dat" => Ok(self.level_dat.root.clone()),
            "player" => {
                let raw = self
                    .get_effective(target_id.as_bytes())?
                    .ok_or_else(|| WorldError::NotFound(format!("player '{target_id}'")))?;
                Ok(read_le_root(&raw)?.1)
            }
            "actor" => {
                let id_bytes = hex_decode_8(target_id).ok_or_else(|| {
                    WorldError::InvalidOperation(format!("invalid actor hex id '{target_id}'"))
                })?;
                let ak = actor_key(&id_bytes);
                let raw = self
                    .get_effective(&ak)?
                    .ok_or_else(|| WorldError::NotFound(format!("actor '{target_id}'")))?;
                Ok(read_le_root(&raw)?.1)
            }
            "block_entity" => {
                let (cx, cz, dim, idx) = parse_block_entity_id(target_id)?;
                let key = chunk_key(cx, cz, dim, chunk_tag::BLOCK_ENTITY);
                let raw = self
                    .get_effective(&key)?
                    .ok_or_else(|| WorldError::NotFound(format!("block_entity '{target_id}'")))?;
                let list = read_le_stream(&raw)?;
                list.into_iter()
                    .nth(idx)
                    .map(|(_, c)| c)
                    .ok_or_else(|| WorldError::NotFound(format!("block_entity index {idx}")))
            }
            other => Err(WorldError::InvalidOperation(format!(
                "unknown NBT target kind '{other}'"
            ))),
        }
    }

    fn save_target_compound(
        &mut self,
        target_kind: &str,
        target_id: &str,
        updated: NbtCompound,
    ) -> Result<()> {
        self.push_undo();
        match target_kind {
            "level_dat" => {
                self.level_dat.root = updated;
                self.level_dat_dirty = true;
                Ok(())
            }
            "player" => {
                let encoded = write_le_root("", &updated);
                self.pending_kv
                    .insert(target_id.as_bytes().to_vec(), Some(encoded));
                Ok(())
            }
            "actor" => {
                let id_bytes = hex_decode_8(target_id).ok_or_else(|| {
                    WorldError::InvalidOperation(format!("invalid actor hex id '{target_id}'"))
                })?;
                let ak = actor_key(&id_bytes);
                let encoded = write_le_root("", &updated);
                self.pending_kv.insert(ak, Some(encoded));
                Ok(())
            }
            "block_entity" => {
                let (cx, cz, dim, idx) = parse_block_entity_id(target_id)?;
                let key = chunk_key(cx, cz, dim, chunk_tag::BLOCK_ENTITY);
                let raw = self
                    .get_effective(&key)?
                    .ok_or_else(|| WorldError::NotFound(format!("block_entity '{target_id}'")))?;
                let mut list = read_le_stream(&raw)?;
                let slot = list
                    .get_mut(idx)
                    .ok_or_else(|| WorldError::NotFound(format!("block_entity index {idx}")))?;
                slot.1 = updated;
                let encoded = write_le_stream(&list);
                self.pending_kv.insert(key, Some(encoded));
                Ok(())
            }
            other => Err(WorldError::InvalidOperation(format!(
                "unknown NBT target kind '{other}'"
            ))),
        }
    }

    /// Queues deletion of an actor (`actorprefix<id>` + removes reference from chunk `digp`).
    pub fn delete_actor(
        &mut self,
        actor_hex: &str,
        cx: i32,
        cz: i32,
        dim: Dimension,
    ) -> Result<()> {
        let id_bytes = hex_decode_8(actor_hex).ok_or_else(|| {
            WorldError::InvalidOperation(format!("invalid actor hex id '{actor_hex}'"))
        })?;
        self.push_undo();
        self.pending_kv.insert(actor_key(&id_bytes), None);

        let dk = digp_key(cx, cz, dim);
        if let Some(digest) = self.get_effective(&dk)? {
            let mut filtered = Vec::with_capacity(digest.len());
            for chunk in digest.chunks_exact(8) {
                if chunk != id_bytes {
                    filtered.extend_from_slice(chunk);
                }
            }
            if filtered.is_empty() {
                self.pending_kv.insert(dk, None);
            } else {
                self.pending_kv.insert(dk, Some(filtered));
            }
        }
        Ok(())
    }

    /// Prunes (deletes) all LevelDB records for a chunk so Minecraft regenerates it cleanly.
    pub fn prune_chunk(&mut self, cx: i32, cz: i32, dim: Dimension) -> Result<usize> {
        let matching_keys = self
            .db
            .list_keys_matching(|k| key_belongs_to_chunk(k, cx, cz, dim))?;

        let mut to_delete: HashSet<Vec<u8>> = matching_keys.into_iter().collect();

        // Also delete actorprefix entries referenced by this chunk's digp key
        let dk = digp_key(cx, cz, dim);
        if let Some(digest) = self.get_effective(&dk)? {
            to_delete.insert(dk);
            for id_chunk in digest.chunks_exact(8) {
                let id_arr: [u8; 8] = id_chunk.try_into().unwrap();
                to_delete.insert(actor_key(&id_arr));
            }
        }

        // Always mark version + subchunk 0 tombstone so map immediately reflects deletion
        to_delete.insert(chunk_key(cx, cz, dim, chunk_tag::VERSION));
        to_delete.insert(subchunk_key(cx, cz, dim, 0));

        let count = to_delete.len();
        self.push_undo();
        for k in to_delete {
            self.pending_kv.insert(k, None);
        }
        Ok(count)
    }

    /// Lists generated chunk coordinates in `dim` (useful for statistics or world overview).
    pub fn list_generated_chunks(&self, dim: Dimension) -> Result<Vec<(i32, i32)>> {
        let keys = self.db.list_keys_matching(|k| {
            parse_chunk_key(k)
                .map(|p| p.dim == dim && (p.tag == chunk_tag::VERSION || p.tag == chunk_tag::SUBCHUNK_PREFIX))
                .unwrap_or(false)
        })?;
        let mut set = HashSet::new();
        for k in keys {
            if let Some(p) = parse_chunk_key(&k) {
                if !self.is_chunk_pending_deleted(p.cx, p.cz, dim) {
                    set.insert((p.cx, p.cz));
                }
            }
        }
        Ok(set.into_iter().collect())
    }

    /// Commits all pending LevelDB edits and `level.dat` atomically to disk.
    pub fn save(&mut self) -> Result<()> {
        if !self.pending_kv.is_empty() {
            let mut batch = WriteBatch::new();
            for (k, v_opt) in &self.pending_kv {
                match v_opt {
                    Some(v) => batch.put(k.clone(), v.clone()),
                    None => batch.delete(k.clone()),
                }
            }
            self.db.commit(&batch)?;
            self.pending_kv.clear();
        }

        if self.level_dat_dirty {
            let ld_path = self.world_dir.join("level.dat");
            let ld_old = self.world_dir.join("level.dat_old");
            let ld_tmp = self.world_dir.join("level.dat.tmp");

            if ld_path.exists() {
                let _ = fs::copy(&ld_path, &ld_old);
            }
            let encoded = write_level_dat(&self.level_dat);
            {
                let mut f = File::create(&ld_tmp)?;
                f.write_all(&encoded)?;
                f.sync_all()?;
            }
            fs::rename(&ld_tmp, &ld_path)?;

            // Keep levelname.txt in sync
            if let Some(name) = self.level_dat.root.get_str("LevelName") {
                let _ = fs::write(self.world_dir.join("levelname.txt"), name.as_bytes());
            }
            self.level_dat_dirty = false;
        }

        self.chunk_index = Self::build_chunk_index(&self.db);
        self.undo_stack.clear();
        self.redo_stack.clear();
        Ok(())
    }

    /// Creates a rich, spec-compliant synthetic Bedrock 26.x demo world for instant local testing.
    pub fn create_demo_world(world_dir: impl AsRef<Path>) -> Result<()> {
        let dir = world_dir.as_ref();
        fs::create_dir_all(dir.join("db"))?;

        // 1. level.dat
        let mut root = NbtCompound::new();
        root.insert("LevelName", NbtTag::String("演示世界 (Bedrock 26.x Demo)".into()));
        root.insert("GameType", NbtTag::Int(0));
        root.insert("Difficulty", NbtTag::Int(2));
        root.insert("RandomSeed", NbtTag::Long(2026123042));
        root.insert("commandsEnabled", NbtTag::Byte(1));
        root.insert("hasBeenLoadedInCreative", NbtTag::Byte(0));
        root.insert("SpawnX", NbtTag::Int(24));
        root.insert("SpawnY", NbtTag::Int(70));
        root.insert("SpawnZ", NbtTag::Int(24));
        root.insert("Time", NbtTag::Long(6000));
        root.insert("rainLevel", NbtTag::Float(0.0));
        root.insert("lightningLevel", NbtTag::Float(0.0));
        root.insert("keepinventory", NbtTag::Byte(1));
        root.insert("mobgriefing", NbtTag::Byte(1));
        root.insert("dodaylightcycle", NbtTag::Byte(1));
        root.insert("doweathercycle", NbtTag::Byte(1));
        root.insert("domobspawning", NbtTag::Byte(1));
        root.insert("showcoordinates", NbtTag::Byte(1));
        root.insert("pvp", NbtTag::Byte(1));
        root.insert("naturalregeneration", NbtTag::Byte(1));
        root.insert("randomtickspeed", NbtTag::Int(1));
        root.insert("InventoryVersion", NbtTag::String("26.70.0".into()));
        root.insert(
            "lastOpenedWithVersion",
            NbtTag::List(NbtList::of_ints(vec![26, 70, 0, 1, 0])),
        );

        let ld = LevelDat {
            storage_version: 10,
            root_name: String::new(),
            root,
        };
        fs::write(dir.join("level.dat"), write_level_dat(&ld))?;
        fs::write(dir.join("levelname.txt"), "演示世界 (Bedrock 26.x Demo)")?;

        // 2. LevelDB with 8x8 Overworld chunks + local player + Chest + Villager
        let mut db = LevelDb::create_empty(dir.join("db"))?;
        let mut batch = WriteBatch::new();

        for cz in -3..=4 {
            for cx in -3..=4 {
                batch.put(chunk_key(cx, cz, Dimension::Overworld, chunk_tag::VERSION), vec![41]);

                // Choose distinct terrain & biomes across chunks to showcase Surface/Biome/Height/Cave views
                let (surface_block, height_sc, biome_id) = if cx >= 2 && cz >= 1 {
                    ("minecraft:water", 4i8, 0i32) // Ocean
                } else if cx <= -2 && cz <= -1 {
                    ("minecraft:cherry_leaves", 5i8, 192i32) // Cherry Grove
                } else if cx <= -2 && cz >= 1 {
                    ("minecraft:pale_oak_leaves", 5i8, 193i32) // Pale Garden
                } else if cx >= 2 && cz <= -1 {
                    ("minecraft:sand", 4i8, 2i32) // Desert
                } else {
                    ("minecraft:grass_block", 4i8, 1i32) // Plains
                };

                // SubChunk y = 2 (deepslate with cave pocket in middle chunks)
                batch.put(
                    subchunk_key(cx, cz, Dimension::Overworld, 2),
                    encode_single_block_subchunk_v9(
                        2,
                        if (cx + cz) % 2 == 0 {
                            "minecraft:air"
                        } else {
                            "minecraft:deepslate"
                        },
                    ),
                );
                // SubChunk y = 3 (stone roof)
                batch.put(
                    subchunk_key(cx, cz, Dimension::Overworld, 3),
                    encode_single_block_subchunk_v9(3, "minecraft:stone"),
                );
                // Surface subchunk
                batch.put(
                    subchunk_key(cx, cz, Dimension::Overworld, height_sc),
                    encode_single_block_subchunk_v9(height_sc, surface_block),
                );

                // Data3D: 512 bytes heightmap + uniform 3D biome
                let mut data3d = Vec::with_capacity(512 + 24 * 5);
                let h_val = ((height_sc as i32 * 16 + 15) - (-64)) as u16;
                for _ in 0..256 {
                    data3d.extend_from_slice(&h_val.to_le_bytes());
                }
                // First subchunk uniform biome (bits_per_block = 0 -> header = 0x00, i32 LE biome_id)
                data3d.push(0x00);
                data3d.extend_from_slice(&biome_id.to_le_bytes());
                // Remaining 23 subchunks inherit previous biome (0xFF)
                data3d.resize(data3d.len() + 23, 0xFF);
                batch.put(chunk_key(cx, cz, Dimension::Overworld, chunk_tag::DATA_3D), data3d);
            }
        }

        // BlockEntity: Chest at (20, 80, 20) in chunk (1, 1)
        let mut chest = NbtCompound::new();
        chest.insert("id", NbtTag::String("Chest".into()));
        chest.insert("x", NbtTag::Int(20));
        chest.insert("y", NbtTag::Int(80));
        chest.insert("z", NbtTag::Int(20));
        let mut chest_item = NbtCompound::new();
        chest_item.insert("Name", NbtTag::String("minecraft:diamond".into()));
        chest_item.insert("Count", NbtTag::Byte(64));
        chest_item.insert("Damage", NbtTag::Short(0));
        chest_item.insert("Slot", NbtTag::Byte(0));
        chest.insert(
            "Items",
            NbtTag::List(NbtList::of_compounds(vec![chest_item])),
        );
        batch.put(
            chunk_key(1, 1, Dimension::Overworld, chunk_tag::BLOCK_ENTITY),
            write_le_stream(&[(String::new(), chest)]),
        );

        // Modern Actor (digp + actorprefix): Villager at (10, 80, 12) in chunk (0, 0)
        let villager_uid: [u8; 8] = 1001i64.to_le_bytes();
        let mut villager = NbtCompound::new();
        villager.insert("identifier", NbtTag::String("minecraft:villager_v2".into()));
        villager.insert("CustomName", NbtTag::String("图书管理员".into()));
        villager.insert(
            "Pos",
            NbtTag::List(NbtList::of_floats(vec![10.5, 80.0, 12.5])),
        );
        batch.put(digp_key(0, 0, Dimension::Overworld), villager_uid.to_vec());
        batch.put(actor_key(&villager_uid), write_le_root("", &villager));

        // Local Player with equipped items + Enchanted Netherite Sword + Shulker Box
        let mut player = NbtCompound::new();
        player.insert(
            "Pos",
            NbtTag::List(NbtList::of_floats(vec![24.5, 80.0, 24.5])),
        );
        player.insert("DimensionId", NbtTag::Int(0));
        player.insert("SpawnX", NbtTag::Int(24));
        player.insert("SpawnY", NbtTag::Int(80));
        player.insert("SpawnZ", NbtTag::Int(24));
        player.insert("SpawnDimension", NbtTag::Int(0));
        player.insert("PlayerLevel", NbtTag::Int(42));
        player.insert("PlayerLevelProgress", NbtTag::Float(0.65));
        player.insert("PlayerGameMode", NbtTag::Int(0));

        let mut health_attr = NbtCompound::new();
        health_attr.insert("Name", NbtTag::String("minecraft:health".into()));
        health_attr.insert("Current", NbtTag::Float(20.0));
        health_attr.insert("Max", NbtTag::Float(20.0));
        let mut hunger_attr = NbtCompound::new();
        hunger_attr.insert("Name", NbtTag::String("minecraft:player.hunger".into()));
        hunger_attr.insert("Current", NbtTag::Float(20.0));
        hunger_attr.insert("Max", NbtTag::Float(20.0));
        player.insert(
            "Attributes",
            NbtTag::List(NbtList::of_compounds(vec![health_attr, hunger_attr])),
        );

        let mut sword = NbtCompound::new();
        sword.insert("Name", NbtTag::String("minecraft:netherite_sword".into()));
        sword.insert("Count", NbtTag::Byte(1));
        sword.insert("Damage", NbtTag::Short(0));
        sword.insert("Slot", NbtTag::Byte(0));
        let mut sword_tag = NbtCompound::new();
        let mut sharp = NbtCompound::new();
        sharp.insert("id", NbtTag::Short(9));
        sharp.insert("lvl", NbtTag::Short(5));
        let mut mend = NbtCompound::new();
        mend.insert("id", NbtTag::Short(26));
        mend.insert("lvl", NbtTag::Short(1));
        sword_tag.insert("ench", NbtTag::List(NbtList::of_compounds(vec![sharp, mend])));
        let mut disp = NbtCompound::new();
        disp.insert("Name", NbtTag::String("§b破晓之刃".into()));
        sword_tag.insert("display", NbtTag::Compound(disp));
        sword.insert("tag", NbtTag::Compound(sword_tag));

        let mut mace = NbtCompound::new();
        mace.insert("Name", NbtTag::String("minecraft:mace".into()));
        mace.insert("Count", NbtTag::Byte(1));
        mace.insert("Damage", NbtTag::Short(0));
        mace.insert("Slot", NbtTag::Byte(1));

        let mut apples = NbtCompound::new();
        apples.insert("Name", NbtTag::String("minecraft:enchanted_golden_apple".into()));
        apples.insert("Count", NbtTag::Byte(16));
        apples.insert("Damage", NbtTag::Short(0));
        apples.insert("Slot", NbtTag::Byte(2));

        let mut shulker = NbtCompound::new();
        shulker.insert("Name", NbtTag::String("minecraft:undyed_shulker_box".into()));
        shulker.insert("Count", NbtTag::Byte(1));
        shulker.insert("Damage", NbtTag::Short(0));
        shulker.insert("Slot", NbtTag::Byte(3));
        let mut shulker_tag = NbtCompound::new();
        let mut inner_netherite = NbtCompound::new();
        inner_netherite.insert("Name", NbtTag::String("minecraft:netherite_ingot".into()));
        inner_netherite.insert("Count", NbtTag::Byte(32));
        inner_netherite.insert("Damage", NbtTag::Short(0));
        inner_netherite.insert("Slot", NbtTag::Byte(0));
        shulker_tag.insert(
            "Items",
            NbtTag::List(NbtList::of_compounds(vec![inner_netherite])),
        );
        shulker.insert("tag", NbtTag::Compound(shulker_tag));

        player.insert(
            "Inventory",
            NbtTag::List(NbtList::of_compounds(vec![sword, mace, apples, shulker])),
        );

        let mut elytra = NbtCompound::new();
        elytra.insert("Name", NbtTag::String("minecraft:elytra".into()));
        elytra.insert("Count", NbtTag::Byte(1));
        elytra.insert("Damage", NbtTag::Short(0));
        let mut empty_armor = NbtCompound::new();
        empty_armor.insert("Name", NbtTag::String(String::new()));
        empty_armor.insert("Count", NbtTag::Byte(0));
        empty_armor.insert("Damage", NbtTag::Short(0));
        player.insert(
            "Armor",
            NbtTag::List(NbtList::of_compounds(vec![
                empty_armor.clone(),
                elytra,
                empty_armor.clone(),
                empty_armor,
            ])),
        );

        let mut totem = NbtCompound::new();
        totem.insert("Name", NbtTag::String("minecraft:totem_of_undying".into()));
        totem.insert("Count", NbtTag::Byte(1));
        totem.insert("Damage", NbtTag::Short(0));
        player.insert("Offhand", NbtTag::List(NbtList::of_compounds(vec![totem])));

        batch.put(LOCAL_PLAYER_KEY, write_le_root("", &player));
        db.commit(&batch)?;

        Ok(())
    }
}

fn encode_single_block_subchunk_v9(subchunk_y: i8, block_name: &str) -> Vec<u8> {
    let mut out = vec![9u8, 1u8, subchunk_y as u8, 0u8];
    let mut block = NbtCompound::new();
    block.insert("name", NbtTag::String(block_name.into()));
    block.insert("states", NbtTag::Compound(NbtCompound::new()));
    block.insert("version", NbtTag::Int(18163713));
    out.extend_from_slice(&write_le_root("", &block));
    out
}

fn extract_entity_pos(comp: &NbtCompound, fallback_cx: i32, fallback_cz: i32) -> (f32, f32, f32) {
    if let Some(pos) = comp.get_list("Pos") {
        let f = |i: usize| match pos.items.get(i) {
            Some(NbtTag::Float(v)) => *v,
            Some(NbtTag::Double(v)) => *v as f32,
            _ => 0.0,
        };
        return (f(0), f(1), f(2));
    }
    ((fallback_cx * 16) as f32, 64.0, (fallback_cz * 16) as f32)
}

fn parse_block_entity_id(id: &str) -> Result<(i32, i32, Dimension, usize)> {
    let parts: Vec<&str> = id.split(',').collect();
    if parts.len() != 4 {
        return Err(WorldError::InvalidOperation(format!(
            "invalid block_entity id '{id}'"
        )));
    }
    let cx = parts[0]
        .parse::<i32>()
        .map_err(|_| WorldError::InvalidOperation("invalid cx".into()))?;
    let cz = parts[1]
        .parse::<i32>()
        .map_err(|_| WorldError::InvalidOperation("invalid cz".into()))?;
    let dim_i = parts[2]
        .parse::<i32>()
        .map_err(|_| WorldError::InvalidOperation("invalid dim".into()))?;
    let dim = Dimension::from_i32(dim_i)
        .ok_or_else(|| WorldError::InvalidOperation("unknown dim".into()))?;
    let idx = parts[3]
        .parse::<usize>()
        .map_err(|_| WorldError::InvalidOperation("invalid idx".into()))?;
    Ok((cx, cz, dim, idx))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::inventory::EnchantmentDto;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn tmp_world(tag: &str) -> PathBuf {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        std::env::temp_dir().join(format!("mcbe_world_{tag}_{nanos}"))
    }

    #[test]
    fn end_to_end_demo_world_edit_undo_save_reopen() {
        let dir = tmp_world("e2e");
        WorldSession::create_demo_world(&dir).unwrap();

        let mut session = WorldSession::open(&dir).unwrap();
        let summary = session.summary().unwrap();
        assert_eq!(summary.player_count, 1);
        assert_eq!(summary.last_opened_version, "26.70.0");

        // Edit world settings & preserve achievements
        let mut ws = session.world_settings();
        ws.level_name = "已修改的基岩世界".into();
        ws.game_type = 1;
        ws.has_been_loaded_in_creative = false;
        session.update_world_settings(&ws);

        // Edit player inventory: give super-enchanted diamond pickaxe in slot 4
        let mut prof = session.get_player_profile("~local_player").unwrap();
        assert_eq!(prof.inventory[0].name, "minecraft:netherite_sword");
        assert_eq!(prof.inventory[3].nested_items.len(), 1);
        prof.inventory[4].name = "minecraft:diamond_pickaxe".into();
        prof.inventory[4].count = 1;
        prof.inventory[4].custom_name = Some("§6神镐".into());
        prof.inventory[4].enchantments.push(EnchantmentDto { id: 15, level: 32767 });
        prof.player_level = 999;
        session.update_player_profile(&prof).unwrap();

        // Test Undo & Redo
        assert!(session.undo());
        assert_eq!(
            session.get_player_profile("~local_player").unwrap().player_level,
            42
        );
        assert!(session.redo());
        assert_eq!(
            session.get_player_profile("~local_player").unwrap().player_level,
            999
        );

        // Generic NBT edit on actor
        let markers = session
            .list_markers_in_range(Dimension::Overworld, -4, 4, -4, 4)
            .unwrap();
        let actor = markers.iter().find(|m| m.kind == "actor").unwrap();
        session
            .mutate_nbt_node(
                "actor",
                &actor.id,
                &["CustomName".into()],
                "set",
                "string",
                "大师级图书管理员",
                None,
            )
            .unwrap();

        // Prune one chunk
        let deleted_keys = session.prune_chunk(3, 3, Dimension::Overworld).unwrap();
        assert!(deleted_keys >= 3);

        // Commit to disk & reopen fresh
        session.save().unwrap();
        drop(session);

        let reopened = WorldSession::open(&dir).unwrap();
        assert_eq!(reopened.world_settings().level_name, "已修改的基岩世界");
        let rp = reopened.get_player_profile("~local_player").unwrap();
        assert_eq!(rp.player_level, 999);
        assert_eq!(rp.inventory[4].name, "minecraft:diamond_pickaxe");
        assert_eq!(rp.inventory[4].enchantments[0].level, 32767);

        let insp = reopened
            .inspect_block(3 * 16 + 2, 3 * 16 + 2, Dimension::Overworld, false)
            .unwrap();
        assert!(!insp.generated);

        let _ = fs::remove_dir_all(&dir);
    }
}
