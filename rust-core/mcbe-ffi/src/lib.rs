use std::collections::HashMap;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, Mutex, OnceLock, RwLock};

use jni::objects::{JByteArray, JClass, JIntArray, JString};
use jni::sys::{jboolean, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use mcbe_mesh::RenderTier;
use mcbe_render::slime::is_slime_chunk;
use mcbe_render::{
    lod_chunks_per_tile, RenderLayer, RenderOptions, TileRenderer, TILE_SIZE_PX,
};
use mcbe_world::catalog::{item_catalog, ENCHANTMENTS};
use mcbe_world::inventory::PlayerProfileDto;
use mcbe_world::transfer::{
    capture_chunks_to_clip, load_clip_bundle, paste_clip_into_session, read_clip_meta,
    update_clip_crop, CropBox, PasteOptions,
};
use mcbe_world::world_settings::WorldSettingsDto;
use mcbe_world::{Dimension, WorldSession};

/// Uses RwLock for WorldSession so concurrent Android map tile workers read in parallel with zero blocking.
struct SessionEntry {
    session: RwLock<WorldSession>,
    renderer: TileRenderer,
}

static NEXT_HANDLE: AtomicI64 = AtomicI64::new(1);
static SESSIONS: OnceLock<Mutex<HashMap<i64, Arc<SessionEntry>>>> = OnceLock::new();

fn registry() -> &'static Mutex<HashMap<i64, Arc<SessionEntry>>> {
    SESSIONS.get_or_init(|| Mutex::new(HashMap::new()))
}

fn init_logging() {
    #[cfg(target_os = "android")]
    {
        static INIT: OnceLock<()> = OnceLock::new();
        INIT.get_or_init(|| {
            android_logger::init_once(
                android_logger::Config::default()
                    .with_max_level(log::LevelFilter::Info)
                    .with_tag("McbeRustCore"),
            );
        });
    }
}

fn throw_runtime(env: &mut JNIEnv, msg: &str) {
    let _ = env.throw_new("java/lang/RuntimeException", msg);
}

fn get_jstring(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
    env.get_string(s)
        .map(|js| js.into())
        .map_err(|e| format!("JNI string read error: {e}"))
}

fn make_jstring(env: &mut JNIEnv, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(js) => js.into_raw(),
        Err(e) => {
            throw_runtime(env, &format!("JNI new_string error: {e}"));
            std::ptr::null_mut()
        }
    }
}

fn get_session(handle: jlong) -> Result<Arc<SessionEntry>, String> {
    let map = registry()
        .lock()
        .map_err(|_| "session registry poisoned".to_string())?;
    map.get(&handle)
        .cloned()
        .ok_or_else(|| format!("invalid world session handle {handle}"))
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeOpenWorld(
    mut env: JNIEnv,
    _cls: JClass,
    world_dir: JString,
) -> jlong {
    init_logging();
    let path = match get_jstring(&mut env, &world_dir) {
        Ok(p) => p,
        Err(e) => {
            throw_runtime(&mut env, &e);
            return -1;
        }
    };
    match WorldSession::open(&path) {
        Ok(session) => {
            let handle = NEXT_HANDLE.fetch_add(1, Ordering::Relaxed);
            let entry = Arc::new(SessionEntry {
                session: RwLock::new(session),
                renderer: TileRenderer::new(320),
            });
            if let Ok(mut map) = registry().lock() {
                map.insert(handle, entry);
            }
            handle
        }
        Err(e) => {
            throw_runtime(&mut env, &e.to_string());
            -1
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeCloseWorld(
    _env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) {
    if let Ok(mut map) = registry().lock() {
        map.remove(&handle);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeCreateDemoWorld(
    mut env: JNIEnv,
    _cls: JClass,
    world_dir: JString,
) {
    init_logging();
    let path = match get_jstring(&mut env, &world_dir) {
        Ok(p) => p,
        Err(e) => {
            throw_runtime(&mut env, &e);
            return;
        }
    };
    if let Err(e) = WorldSession::create_demo_world(&path) {
        throw_runtime(&mut env, &e.to_string());
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeGetWorldSummary(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) -> jstring {
    let res = get_session(handle).and_then(|arc| {
        let guard = arc.session.read().map_err(|_| "session lock poisoned".to_string())?;
        let summary = guard.summary().map_err(|e| e.to_string())?;
        serde_json::to_string(&summary).map_err(|e| e.to_string())
    });
    match res {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeGetWorldSettings(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) -> jstring {
    let res = get_session(handle).and_then(|arc| {
        let guard = arc.session.read().map_err(|_| "session lock poisoned".to_string())?;
        serde_json::to_string(&guard.world_settings()).map_err(|e| e.to_string())
    });
    match res {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeUpdateWorldSettings(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    settings_json: JString,
) {
    let res = get_jstring(&mut env, &settings_json).and_then(|json| {
        let dto: WorldSettingsDto = serde_json::from_str(&json).map_err(|e| e.to_string())?;
        let arc = get_session(handle)?;
        let mut guard = arc.session.write().map_err(|_| "session lock poisoned".to_string())?;
        guard.update_world_settings(&dto);
        Ok(())
    });
    if let Err(e) = res {
        throw_runtime(&mut env, &e);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeListPlayers(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) -> jstring {
    let res = get_session(handle).and_then(|arc| {
        let guard = arc.session.read().map_err(|_| "session lock poisoned".to_string())?;
        let list = guard.list_players().map_err(|e| e.to_string())?;
        serde_json::to_string(&list).map_err(|e| e.to_string())
    });
    match res {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeGetPlayerProfile(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    player_key: JString,
) -> jstring {
    let res = get_jstring(&mut env, &player_key).and_then(|key| {
        let arc = get_session(handle)?;
        let guard = arc.session.read().map_err(|_| "session lock poisoned".to_string())?;
        let prof = guard.get_player_profile(&key).map_err(|e| e.to_string())?;
        serde_json::to_string(&prof).map_err(|e| e.to_string())
    });
    match res {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeUpdatePlayerProfile(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    profile_json: JString,
) {
    let res = get_jstring(&mut env, &profile_json).and_then(|json| {
        let dto: PlayerProfileDto = serde_json::from_str(&json).map_err(|e| e.to_string())?;
        let arc = get_session(handle)?;
        let mut guard = arc.session.write().map_err(|_| "session lock poisoned".to_string())?;
        guard.update_player_profile(&dto).map_err(|e| e.to_string())
    });
    if let Err(e) = res {
        throw_runtime(&mut env, &e);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeRenderTileLod<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass,
    handle: jlong,
    tile_x: jint,
    tile_z: jint,
    lod: jint,
    dim_id: jint,
    layer_name: JString,
    show_slime: jboolean,
    show_grid: jboolean,
    show_seed_biomes: jboolean,
) -> JIntArray<'a> {
    let layer_str = match get_jstring(&mut env, &layer_name) {
        Ok(s) => s,
        Err(e) => {
            throw_runtime(&mut env, &e);
            return JIntArray::default();
        }
    };
    let dim = Dimension::from_i32(dim_id).unwrap_or(Dimension::Overworld);
    let lod_u8 = lod.clamp(0, 2) as u8;
    let want_seed_biomes = show_seed_biomes != JNI_FALSE;
    let opts = RenderOptions {
        layer: RenderLayer::from_str_name(&layer_str),
        show_slime_chunks: show_slime != JNI_FALSE,
        show_chunk_grid: show_grid != JNI_FALSE,
        show_seed_biomes: want_seed_biomes,
    };

    let pixels_res = get_session(handle).and_then(|arc| {
        let session = arc.session.read().map_err(|_| "session lock poisoned".to_string())?;
        let biome_gen = if want_seed_biomes {
            mcbe_world::seed_finder::cached_biome_generator(session.world_seed(), dim)
        } else {
            None
        };
        let mut px = arc
            .renderer
            .render_tile_lod_with_overlay(
                session.db(),
                Some(session.pending_kv()),
                session.chunk_index_for(dim),
                biome_gen.as_deref(),
                tile_x,
                tile_z,
                lod_u8,
                dim,
                opts,
            )
            .map_err(|e| e.to_string())?;

        // Visually mask any chunk pruned in the unsaved draft
        let chunks_per_side = lod_chunks_per_tile(lod_u8);
        let chunk_px = TILE_SIZE_PX / (chunks_per_side as usize);
        let base_cx = tile_x * chunks_per_side;
        let base_cz = tile_z * chunks_per_side;
        for dz in 0..chunks_per_side {
            for dx in 0..chunks_per_side {
                if session.is_chunk_pending_deleted(base_cx + dx, base_cz + dz, dim) {
                    let px_x0 = (dx as usize) * chunk_px;
                    let px_z0 = (dz as usize) * chunk_px;
                    for lz in 0..chunk_px {
                        let row = (px_z0 + lz) * TILE_SIZE_PX + px_x0;
                        for lx in 0..chunk_px {
                            let stripe = ((lx + lz) & 3) == 0;
                            px[row + lx] = if stripe { 0xFF4A_1E24 } else { 0xFF24_1418 };
                        }
                    }
                }
            }
        }
        Ok(px)
    });

    match pixels_res {
        Ok(pixels) => match env.new_int_array(pixels.len() as i32) {
            Ok(arr) => {
                let i32_slice: &[i32] =
                    unsafe { std::slice::from_raw_parts(pixels.as_ptr() as *const i32, pixels.len()) };
                if let Err(e) = env.set_int_array_region(&arr, 0, i32_slice) {
                    throw_runtime(&mut env, &format!("set_int_array_region failed: {e}"));
                }
                arr
            }
            Err(e) => {
                throw_runtime(&mut env, &format!("new_int_array failed: {e}"));
                JIntArray::default()
            }
        },
        Err(e) => {
            throw_runtime(&mut env, &e);
            JIntArray::default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeRenderSeedBiomeTile<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass,
    seed_str: JString,
    dim_id: jint,
    tile_x: jint,
    tile_z: jint,
    lod: jint,
    show_slime: jboolean,
    show_grid: jboolean,
) -> JIntArray<'a> {
    let seed_text = match get_jstring(&mut env, &seed_str) {
        Ok(s) => s,
        Err(e) => {
            throw_runtime(&mut env, &e);
            return JIntArray::default();
        }
    };
    let dim = Dimension::from_i32(dim_id).unwrap_or(Dimension::Overworld);
    let lod_u8 = lod.clamp(0, 6) as u8;
    let world_seed = mcbe_world::seed_finder::parse_bedrock_seed(&seed_text);

    let Some(gen) = mcbe_world::seed_finder::cached_biome_generator(world_seed, dim) else {
        throw_runtime(&mut env, "failed to initialize offline cubiomes biome generator");
        return JIntArray::default();
    };
    let pixels = mcbe_render::render_seed_biome_tile(
        &gen,
        tile_x,
        tile_z,
        lod_u8,
        dim,
        show_slime != JNI_FALSE,
        show_grid != JNI_FALSE,
    );
    match env.new_int_array(pixels.len() as i32) {
        Ok(arr) => {
            let i32_slice: &[i32] =
                unsafe { std::slice::from_raw_parts(pixels.as_ptr() as *const i32, pixels.len()) };
            if let Err(e) = env.set_int_array_region(&arr, 0, i32_slice) {
                throw_runtime(&mut env, &format!("set_int_array_region failed: {e}"));
            }
            arr
        }
        Err(e) => {
            throw_runtime(&mut env, &format!("new_int_array failed: {e}"));
            JIntArray::default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeInspectBlock(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    block_x: jint,
    block_z: jint,
    dim_id: jint,
) -> jstring {
    let dim = Dimension::from_i32(dim_id).unwrap_or(Dimension::Overworld);
    let cx = block_x.div_euclid(16);
    let cz = block_z.div_euclid(16);
    let slime = dim == Dimension::Overworld && is_slime_chunk(cx, cz);

    let res = get_session(handle).and_then(|arc| {
        let guard = arc.session.read().map_err(|_| "session lock poisoned".to_string())?;
        let dto = guard
            .inspect_block(block_x, block_z, dim, slime)
            .map_err(|e| e.to_string())?;
        serde_json::to_string(&dto).map_err(|e| e.to_string())
    });
    match res {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeListMarkers(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    dim_id: jint,
    min_cx: jint,
    max_cx: jint,
    min_cz: jint,
    max_cz: jint,
) -> jstring {
    let dim = Dimension::from_i32(dim_id).unwrap_or(Dimension::Overworld);
    let res = get_session(handle).and_then(|arc| {
        let guard = arc.session.read().map_err(|_| "session lock poisoned".to_string())?;
        let list = guard
            .list_markers_in_range(dim, min_cx, max_cx, min_cz, max_cz)
            .map_err(|e| e.to_string())?;
        serde_json::to_string(&list).map_err(|e| e.to_string())
    });
    match res {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeGetNbtTree(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    target_kind: JString,
    target_id: JString,
) -> jstring {
    let res = (|| -> Result<String, String> {
        let kind = get_jstring(&mut env, &target_kind)?;
        let id = get_jstring(&mut env, &target_id)?;
        let arc = get_session(handle)?;
        let guard = arc.session.read().map_err(|_| "session lock poisoned".to_string())?;
        let tree = guard.get_nbt_tree(&kind, &id).map_err(|e| e.to_string())?;
        serde_json::to_string(&tree).map_err(|e| e.to_string())
    })();
    match res {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeMutateNbtNode(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    target_kind: JString,
    target_id: JString,
    path_json: JString,
    op: JString,
    tag_type: JString,
    value: JString,
    elem_type: JString,
) {
    let res = (|| -> Result<(), String> {
        let kind = get_jstring(&mut env, &target_kind)?;
        let id = get_jstring(&mut env, &target_id)?;
        let path_str = get_jstring(&mut env, &path_json)?;
        let op_str = get_jstring(&mut env, &op)?;
        let tt_str = get_jstring(&mut env, &tag_type)?;
        let val_str = get_jstring(&mut env, &value)?;
        let et_str = get_jstring(&mut env, &elem_type)?;
        let path: Vec<String> = serde_json::from_str(&path_str).map_err(|e| e.to_string())?;

        let arc = get_session(handle)?;
        let mut guard = arc.session.write().map_err(|_| "session lock poisoned".to_string())?;
        let et_opt = if et_str.is_empty() {
            None
        } else {
            Some(et_str.as_str())
        };
        guard
            .mutate_nbt_node(&kind, &id, &path, &op_str, &tt_str, &val_str, et_opt)
            .map_err(|e| e.to_string())
    })();
    if let Err(e) = res {
        throw_runtime(&mut env, &e);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativePruneChunk(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    cx: jint,
    cz: jint,
    dim_id: jint,
) -> jint {
    let dim = Dimension::from_i32(dim_id).unwrap_or(Dimension::Overworld);
    let res = get_session(handle).and_then(|arc| {
        let mut guard = arc.session.write().map_err(|_| "session lock poisoned".to_string())?;
        let n = guard.prune_chunk(cx, cz, dim).map_err(|e| e.to_string())?;
        arc.renderer.invalidate_chunk(cx, cz, dim);
        Ok(n as jint)
    });
    match res {
        Ok(n) => n,
        Err(e) => {
            throw_runtime(&mut env, &e);
            0
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeDeleteActor(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    actor_hex: JString,
    cx: jint,
    cz: jint,
    dim_id: jint,
) {
    let dim = Dimension::from_i32(dim_id).unwrap_or(Dimension::Overworld);
    let res = get_jstring(&mut env, &actor_hex).and_then(|hex| {
        let arc = get_session(handle)?;
        let mut guard = arc.session.write().map_err(|_| "session lock poisoned".to_string())?;
        guard
            .delete_actor(&hex, cx, cz, dim)
            .map_err(|e| e.to_string())
    });
    if let Err(e) = res {
        throw_runtime(&mut env, &e);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeUndo(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) -> jboolean {
    match get_session(handle).and_then(|arc| {
        let mut guard = arc.session.write().map_err(|_| "session lock poisoned".to_string())?;
        let ok = guard.undo();
        if ok {
            arc.renderer.clear_cache();
        }
        Ok(ok)
    }) {
        Ok(true) => JNI_TRUE,
        Ok(false) => JNI_FALSE,
        Err(e) => {
            throw_runtime(&mut env, &e);
            JNI_FALSE
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeRedo(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) -> jboolean {
    match get_session(handle).and_then(|arc| {
        let mut guard = arc.session.write().map_err(|_| "session lock poisoned".to_string())?;
        let ok = guard.redo();
        if ok {
            arc.renderer.clear_cache();
        }
        Ok(ok)
    }) {
        Ok(true) => JNI_TRUE,
        Ok(false) => JNI_FALSE,
        Err(e) => {
            throw_runtime(&mut env, &e);
            JNI_FALSE
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeSaveWorld(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
) {
    let res = get_session(handle).and_then(|arc| {
        let mut guard = arc.session.write().map_err(|_| "session lock poisoned".to_string())?;
        guard.save().map_err(|e| e.to_string())?;
        arc.renderer.clear_cache();
        Ok(())
    });
    if let Err(e) = res {
        throw_runtime(&mut env, &e);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeGetItemCatalog(
    mut env: JNIEnv,
    _cls: JClass,
) -> jstring {
    match serde_json::to_string(item_catalog()) {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e.to_string());
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeGetEnchantmentCatalog(
    mut env: JNIEnv,
    _cls: JClass,
) -> jstring {
    match serde_json::to_string(ENCHANTMENTS) {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e.to_string());
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeListStructureTypes(
    mut env: JNIEnv,
    _cls: JClass,
) -> jstring {
    let list = mcbe_world::seed_finder::list_structure_types();
    match serde_json::to_string(&list) {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e.to_string());
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeFindStructures(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    seed_str: JString,
    dim_id: jint,
    center_x: jint,
    center_z: jint,
    radius_blocks: jint,
    types_csv: JString,
    max_results: jint,
) -> jstring {
    let res = (|| -> Result<String, String> {
        let seed = get_jstring(&mut env, &seed_str)?;
        let csv = get_jstring(&mut env, &types_csv)?;
        let types: Vec<&str> = csv
            .split(',')
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .collect();
        let dim = Dimension::from_i32(dim_id).unwrap_or(Dimension::Overworld);
        let max_res = max_results.clamp(1, 800) as usize;

        let list = if handle > 0 {
            if let Ok(arc) = get_session(handle) {
                let guard = arc
                    .session
                    .read()
                    .map_err(|_| "session lock poisoned".to_string())?;
                mcbe_world::seed_finder::find_structures(
                    Some(&guard),
                    &seed,
                    dim,
                    center_x,
                    center_z,
                    radius_blocks,
                    &types,
                    max_res,
                )
            } else {
                mcbe_world::seed_finder::find_structures(
                    None,
                    &seed,
                    dim,
                    center_x,
                    center_z,
                    radius_blocks,
                    &types,
                    max_res,
                )
            }
        } else {
            mcbe_world::seed_finder::find_structures(
                None,
                &seed,
                dim,
                center_x,
                center_z,
                radius_blocks,
                &types,
                max_res,
            )
        };
        serde_json::to_string(&list).map_err(|e| e.to_string())
    })();
    match res {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeCaptureChunksToClip(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    min_cx: jint,
    max_cx: jint,
    min_cz: jint,
    max_cz: jint,
    dim_id: jint,
    clip_id: JString,
    name: JString,
    out_path: JString,
    crop_json: JString,
) -> jstring {
    let res = (|| -> Result<String, String> {
        let cid = get_jstring(&mut env, &clip_id)?;
        let cname = get_jstring(&mut env, &name)?;
        let path = get_jstring(&mut env, &out_path)?;
        let cjson = get_jstring(&mut env, &crop_json)?;
        let crop_opt: Option<CropBox> = if cjson.trim().is_empty() {
            None
        } else {
            Some(serde_json::from_str(&cjson).map_err(|e| e.to_string())?)
        };
        let dim = Dimension::from_i32(dim_id).unwrap_or(Dimension::Overworld);
        let arc = get_session(handle)?;
        let guard = arc
            .session
            .read()
            .map_err(|_| "session lock poisoned".to_string())?;
        let meta = capture_chunks_to_clip(
            &guard,
            min_cx,
            max_cx,
            min_cz,
            max_cz,
            dim,
            cid,
            cname,
            path,
            crop_opt,
        )
        .map_err(|e| e.to_string())?;
        serde_json::to_string(&meta).map_err(|e| e.to_string())
    })();
    match res {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeReadClipMeta(
    mut env: JNIEnv,
    _cls: JClass,
    clip_path: JString,
) -> jstring {
    let res = (|| -> Result<String, String> {
        let path = get_jstring(&mut env, &clip_path)?;
        let meta = read_clip_meta(path).map_err(|e| e.to_string())?;
        serde_json::to_string(&meta).map_err(|e| e.to_string())
    })();
    match res {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeUpdateClipCrop(
    mut env: JNIEnv,
    _cls: JClass,
    clip_path: JString,
    crop_json: JString,
    new_name: JString,
) -> jstring {
    let res = (|| -> Result<String, String> {
        let path = get_jstring(&mut env, &clip_path)?;
        let cjson = get_jstring(&mut env, &crop_json)?;
        let nname = get_jstring(&mut env, &new_name)?;
        let crop: CropBox = serde_json::from_str(&cjson).map_err(|e| e.to_string())?;
        let name_opt = if nname.trim().is_empty() {
            None
        } else {
            Some(nname)
        };
        let meta = update_clip_crop(path, crop, name_opt).map_err(|e| e.to_string())?;
        serde_json::to_string(&meta).map_err(|e| e.to_string())
    })();
    match res {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativePasteClipIntoWorld(
    mut env: JNIEnv,
    _cls: JClass,
    handle: jlong,
    clip_path: JString,
    options_json: JString,
) -> jstring {
    let res = (|| -> Result<String, String> {
        let path = get_jstring(&mut env, &clip_path)?;
        let ojson = get_jstring(&mut env, &options_json)?;
        let opts: PasteOptions = serde_json::from_str(&ojson).map_err(|e| e.to_string())?;
        let bundle = load_clip_bundle(path).map_err(|e| e.to_string())?;
        let arc = get_session(handle)?;
        let mut guard = arc
            .session
            .write()
            .map_err(|_| "session lock poisoned".to_string())?;
        let report = paste_clip_into_session(&mut guard, &bundle, &opts)
            .map_err(|e| e.to_string())?;
        arc.renderer.clear_cache();
        serde_json::to_string(&report).map_err(|e| e.to_string())
    })();
    match res {
        Ok(json) => make_jstring(&mut env, &json),
        Err(e) => {
            throw_runtime(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeBuildWorldMesh3d<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass,
    handle: jlong,
    min_cx: jint,
    max_cx: jint,
    min_cz: jint,
    max_cz: jint,
    dim_id: jint,
    render_tier: jint,
) -> JByteArray<'a> {
    let dim = Dimension::from_i32(dim_id).unwrap_or(Dimension::Overworld);
    let tier = RenderTier::from_i32(render_tier);
    let res = get_session(handle).and_then(|arc| {
        let guard = arc
            .session
            .read()
            .map_err(|_| "session lock poisoned".to_string())?;
        mcbe_mesh::build_world_region_mesh(&guard, min_cx, max_cx, min_cz, max_cz, dim, tier)
            .map_err(|e| e.to_string())
    });
    match res {
        Ok(bytes) => match env.byte_array_from_slice(&bytes) {
            Ok(arr) => arr,
            Err(e) => {
                throw_runtime(&mut env, &format!("byte_array_from_slice failed: {e}"));
                JByteArray::default()
            }
        },
        Err(e) => {
            throw_runtime(&mut env, &e);
            JByteArray::default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bedrockeditor_bridge_NativeWorldBridge_nativeBuildClipMesh3d<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass,
    clip_path: JString,
    render_tier: jint,
) -> JByteArray<'a> {
    let tier = RenderTier::from_i32(render_tier);
    let res = (|| -> Result<Vec<u8>, String> {
        let path = get_jstring(&mut env, &clip_path)?;
        let bundle = load_clip_bundle(path).map_err(|e| e.to_string())?;
        mcbe_mesh::build_clip_mesh(&bundle, tier).map_err(|e| e.to_string())
    })();
    match res {
        Ok(bytes) => match env.byte_array_from_slice(&bytes) {
            Ok(arr) => arr,
            Err(e) => {
                throw_runtime(&mut env, &format!("byte_array_from_slice failed: {e}"));
                JByteArray::default()
            }
        },
        Err(e) => {
            throw_runtime(&mut env, &e);
            JByteArray::default()
        }
    }
}
