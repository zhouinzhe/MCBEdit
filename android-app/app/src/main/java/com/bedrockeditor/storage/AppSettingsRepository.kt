package com.bedrockeditor.storage

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppThemeMode(val key: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色模式"),
    DARK("dark", "深色模式");

    companion object {
        fun fromKey(k: String?): AppThemeMode = entries.firstOrNull { it.key == k } ?: SYSTEM
    }
}

enum class SeedMapMode(val key: String, val label: String) {
    NATIVE_LAYER("native", "原生离线图层"),
    CHUNKBASE_WEB("chunkbase", "ChunkBase 在线地图");

    companion object {
        fun fromKey(k: String?): SeedMapMode = entries.firstOrNull { it.key == k } ?: NATIVE_LAYER
    }
}

data class AppPreferences(
    // Appearance
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,

    // Map & Performance
    val defaultShowChunkGrid: Boolean = true,
    val defaultShowMarkers: Boolean = true,
    val defaultShowSeedBiomes: Boolean = true,
    val defaultShowSeedLayer: Boolean = true,
    val tileCacheSize: Int = 512,
    val default3dRenderTier: Int = 2,

    // Seed Map & ChunkBase
    val defaultSeedMapMode: SeedMapMode = SeedMapMode.NATIVE_LAYER,
    val chunkBasePlatform: String = "bedrock_1_21_60",
    val defaultSeedScanRadius: Int = 3000,

    // Editor & Safety
    val nbtShowChineseTranslations: Boolean = true,
    val strictLegalEnchantments: Boolean = true,
    val showDangerWarnings: Boolean = true,
    val strictMinecraftRunningCheck: Boolean = true,
    val autoBackupBeforeRootPush: Boolean = true,
) {
    companion object {
        val CHUNKBASE_BEDROCK_PLATFORMS = listOf(
            "bedrock_1_21_60" to "Bedrock 1.21.60+ / 26.x（推荐）",
            "bedrock_1_21_50" to "Bedrock 1.21.50 (Winter Drop)",
            "bedrock_1_21" to "Bedrock 1.21",
            "bedrock_1_20" to "Bedrock 1.20",
            "bedrock_1_19" to "Bedrock 1.19",
            "bedrock_1_18" to "Bedrock 1.18",
        )
    }
}

class AppSettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("mcbedit_global_prefs", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppPreferences> = _settings.asStateFlow()

    private fun load(): AppPreferences = AppPreferences(
        themeMode = AppThemeMode.fromKey(prefs.getString("theme_mode", AppThemeMode.SYSTEM.key)),
        dynamicColor = prefs.getBoolean("dynamic_color", true),
        defaultShowChunkGrid = prefs.getBoolean("default_chunk_grid", true),
        defaultShowMarkers = prefs.getBoolean("default_markers", true),
        defaultShowSeedBiomes = prefs.getBoolean("default_seed_biomes", true),
        defaultShowSeedLayer = prefs.getBoolean("default_seed_layer", true),
        tileCacheSize = prefs.getInt("tile_cache_size", 512).coerceIn(128, 1024),
        default3dRenderTier = prefs.getInt("default_3d_render_tier", 2).coerceIn(0, 2),
        defaultSeedMapMode = SeedMapMode.fromKey(prefs.getString("seed_map_mode", SeedMapMode.NATIVE_LAYER.key)),
        chunkBasePlatform = prefs.getString("chunkbase_platform", "bedrock_1_21_60") ?: "bedrock_1_21_60",
        defaultSeedScanRadius = prefs.getInt("seed_scan_radius", 3000).coerceIn(1500, 12000),
        nbtShowChineseTranslations = prefs.getBoolean("nbt_cn_trans", true),
        strictLegalEnchantments = prefs.getBoolean("strict_legal_enchants", true),
        showDangerWarnings = prefs.getBoolean("show_danger_warnings", true),
        strictMinecraftRunningCheck = prefs.getBoolean("strict_mc_running_check", true),
        autoBackupBeforeRootPush = prefs.getBoolean("auto_backup_before_push", true),
    )

    fun update(transform: (AppPreferences) -> AppPreferences) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit()
            .putString("theme_mode", next.themeMode.key)
            .putBoolean("dynamic_color", next.dynamicColor)
            .putBoolean("default_chunk_grid", next.defaultShowChunkGrid)
            .putBoolean("default_markers", next.defaultShowMarkers)
            .putBoolean("default_seed_biomes", next.defaultShowSeedBiomes)
            .putBoolean("default_seed_layer", next.defaultShowSeedLayer)
            .putInt("tile_cache_size", next.tileCacheSize)
            .putInt("default_3d_render_tier", next.default3dRenderTier.coerceIn(0, 2))
            .putString("seed_map_mode", next.defaultSeedMapMode.key)
            .putString("chunkbase_platform", next.chunkBasePlatform)
            .putInt("seed_scan_radius", next.defaultSeedScanRadius)
            .putBoolean("nbt_cn_trans", next.nbtShowChineseTranslations)
            .putBoolean("strict_legal_enchants", next.strictLegalEnchantments)
            .putBoolean("show_danger_warnings", next.showDangerWarnings)
            .putBoolean("strict_mc_running_check", next.strictMinecraftRunningCheck)
            .putBoolean("auto_backup_before_push", next.autoBackupBeforeRootPush)
            .apply()
    }

    fun resetToDefaults() {
        prefs.edit().clear().apply()
        _settings.value = AppPreferences()
    }
}
