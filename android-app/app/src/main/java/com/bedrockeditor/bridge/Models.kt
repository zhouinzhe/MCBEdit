package com.bedrockeditor.bridge

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class WorldSummary(
    @SerialName("world_dir") val worldDir: String = "",
    @SerialName("level_name") val levelName: String = "",
    val seed: String = "0",
    @SerialName("game_type") val gameType: Int = 0,
    val difficulty: Int = 2,
    @SerialName("storage_version") val storageVersion: Int = 10,
    @SerialName("last_opened_version") val lastOpenedVersion: String = "",
    @SerialName("spawn_x") val spawnX: Int = 0,
    @SerialName("spawn_y") val spawnY: Int = 64,
    @SerialName("spawn_z") val spawnZ: Int = 0,
    @SerialName("player_count") val playerCount: Int = 0,
    @SerialName("dirty_changes") val dirtyChanges: Int = 0,
    @SerialName("can_undo") val canUndo: Boolean = false,
    @SerialName("can_redo") val canRedo: Boolean = false,
    @SerialName("has_icon") val hasIcon: Boolean = false,
)

@Serializable
data class WorldSettings(
    @SerialName("level_name") val levelName: String = "",
    @SerialName("game_type") val gameType: Int = 0,
    val difficulty: Int = 2,
    val seed: String = "0",
    @SerialName("commands_enabled") val commandsEnabled: Boolean = false,
    @SerialName("has_been_loaded_in_creative") val hasBeenLoadedInCreative: Boolean = false,
    @SerialName("spawn_x") val spawnX: Int = 0,
    @SerialName("spawn_y") val spawnY: Int = 64,
    @SerialName("spawn_z") val spawnZ: Int = 0,
    val time: String = "0",
    @SerialName("rain_level") val rainLevel: Float = 0f,
    @SerialName("lightning_level") val lightningLevel: Float = 0f,
    @SerialName("keep_inventory") val keepInventory: Boolean = false,
    @SerialName("mob_griefing") val mobGriefing: Boolean = true,
    @SerialName("do_daylight_cycle") val doDaylightCycle: Boolean = true,
    @SerialName("do_weather_cycle") val doWeatherCycle: Boolean = true,
    @SerialName("do_mob_spawning") val doMobSpawning: Boolean = true,
    @SerialName("show_coordinates") val showCoordinates: Boolean = true,
    val pvp: Boolean = true,
    @SerialName("natural_regeneration") val naturalRegeneration: Boolean = true,
    @SerialName("random_tick_speed") val randomTickSpeed: Int = 1,
    @SerialName("storage_version") val storageVersion: Int = 10,
    @SerialName("last_opened_version") val lastOpenedVersion: String = "",
)

@Serializable
data class EnchantmentItem(
    val id: Int,
    val level: Int,
)

@Serializable
data class ItemSlot(
    val slot: Int,
    val name: String = "",
    val count: Int = 0,
    val damage: Int = 0,
    @SerialName("custom_name") val customName: String? = null,
    val lore: List<String> = emptyList(),
    val enchantments: List<EnchantmentItem> = emptyList(),
    val unbreakable: Boolean = false,
    @SerialName("keep_on_death") val keepOnDeath: Boolean = false,
    @SerialName("nested_items") val nestedItems: List<ItemSlot> = emptyList(),
) {
    val isEmpty: Boolean get() = name.isBlank() || count <= 0
}

@Serializable
data class PlayerSummary(
    val key: String,
    @SerialName("display_name") val displayName: String,
    val dimension: Int = 0,
    @SerialName("pos_x") val posX: Float = 0f,
    @SerialName("pos_y") val posY: Float = 64f,
    @SerialName("pos_z") val posZ: Float = 0f,
)

@Serializable
data class PlayerProfile(
    val key: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("pos_x") val posX: Float = 0f,
    @SerialName("pos_y") val posY: Float = 64f,
    @SerialName("pos_z") val posZ: Float = 0f,
    val dimension: Int = 0,
    @SerialName("spawn_x") val spawnX: Int = 0,
    @SerialName("spawn_y") val spawnY: Int = 64,
    @SerialName("spawn_z") val spawnZ: Int = 0,
    @SerialName("spawn_dimension") val spawnDimension: Int = 0,
    @SerialName("player_level") val playerLevel: Int = 0,
    @SerialName("xp_progress") val xpProgress: Float = 0f,
    @SerialName("game_mode") val gameMode: Int = 0,
    val health: Float = 20f,
    val hunger: Float = 20f,
    val inventory: List<ItemSlot> = emptyList(),
    val armor: List<ItemSlot> = emptyList(),
    val offhand: List<ItemSlot> = emptyList(),
    @SerialName("ender_chest") val enderChest: List<ItemSlot> = emptyList(),
)

@Serializable
data class MapMarker(
    val kind: String,
    val id: String,
    val label: String,
    val x: Float,
    val y: Float,
    val z: Float,
    val dimension: Int,
    @SerialName("chunk_x") val chunkX: Int,
    @SerialName("chunk_z") val chunkZ: Int,
)

@Serializable
data class BlockInspect(
    @SerialName("block_x") val blockX: Int,
    @SerialName("block_z") val blockZ: Int,
    @SerialName("chunk_x") val chunkX: Int,
    @SerialName("chunk_z") val chunkZ: Int,
    val dimension: Int,
    val generated: Boolean,
    @SerialName("surface_block") val surfaceBlock: String,
    @SerialName("surface_y") val surfaceY: Int,
    @SerialName("biome_id") val biomeId: Int,
    @SerialName("biome_name") val biomeName: String,
    @SerialName("is_slime_chunk") val isSlimeChunk: Boolean,
    @SerialName("block_entities") val blockEntities: List<MapMarker> = emptyList(),
    val actors: List<MapMarker> = emptyList(),
)

@Serializable
data class NbtTreeNode(
    val name: String,
    @SerialName("tag_type") val tagType: String,
    val value: String? = null,
    @SerialName("elem_type") val elemType: String? = null,
    val children: List<NbtTreeNode> = emptyList(),
)

@Serializable
data class ItemCatalogEntry(
    val id: String,
    @SerialName("zh_name") val zhName: String,
    @SerialName("en_name") val enName: String,
    val category: String,
    @SerialName("max_stack") val maxStack: Int,
)

@Serializable
data class EnchantmentDef(
    val id: Int,
    val key: String,
    @SerialName("zh_name") val zhName: String,
    @SerialName("max_vanilla_level") val maxVanillaLevel: Int,
)

@Serializable
data class StructureTypeInfo(
    val id: String,
    @SerialName("zh_name") val zhName: String,
    val dimension: Int,
    @SerialName("color_hex") val colorHex: Long,
    @SerialName("default_selected") val defaultSelected: Boolean = false,
    @SerialName("suggested_y") val suggestedY: Int = 70,
    val note: String = "",
)

@Serializable
data class StructureLocation(
    @SerialName("structure_id") val structureId: String,
    @SerialName("zh_name") val zhName: String,
    val dimension: Int,
    @SerialName("block_x") val blockX: Int,
    @SerialName("block_z") val blockZ: Int,
    @SerialName("suggested_y") val suggestedY: Int,
    @SerialName("chunk_x") val chunkX: Int,
    @SerialName("chunk_z") val chunkZ: Int,
    val distance: Int,
    @SerialName("color_hex") val colorHex: Long,
    @SerialName("biome_status") val biomeStatus: String = "unexplored",
    @SerialName("biome_name") val biomeName: String? = null,
)
