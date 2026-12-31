package com.bedrockeditor.ui

import com.bedrockeditor.bridge.ClipMeta
import com.bedrockeditor.bridge.CropBoxDto
import com.bedrockeditor.render3d.VoxelMeshData
import com.bedrockeditor.render3d.VoxelRenderTier

/**
 * Exclusive workbench interaction mode so normal browsing and chunk/building transfer
 * HUDs & touch gestures never collide on compact phones.
 */
sealed interface WorkbenchMode {
    data object Browse : WorkbenchMode
    data object ChunkSelect : WorkbenchMode
    data object PastePlace : WorkbenchMode
}

enum class SelectGestureTool(val label: String) {
    BOX_SELECT("框选区块"),
    PAN_MAP("拖动地图"),
}

data class ChunkSelectionRect(
    val minChunkX: Int,
    val maxChunkX: Int,
    val minChunkZ: Int,
    val maxChunkZ: Int,
) {
    val widthChunks: Int get() = (maxChunkX - minChunkX + 1).coerceAtLeast(1)
    val depthChunks: Int get() = (maxChunkZ - minChunkZ + 1).coerceAtLeast(1)
    val totalChunks: Int get() = widthChunks * depthChunks
    val widthBlocks: Int get() = widthChunks * 16
    val depthBlocks: Int get() = depthChunks * 16

    fun normalized(): ChunkSelectionRect = ChunkSelectionRect(
        minChunkX = minOf(minChunkX, maxChunkX),
        maxChunkX = maxOf(minChunkX, maxChunkX),
        minChunkZ = minOf(minChunkZ, maxChunkZ),
        maxChunkZ = maxOf(minChunkZ, maxChunkZ),
    )
}

data class PastePlacementState(
    val clip: ClipMeta,
    val crop: CropBoxDto,
    val targetChunkX: Int,
    val targetChunkZ: Int,
    val blockOffsetX: Int = 0,
    val blockOffsetZ: Int = 0,
    val yOffset: Int = 0,
    val ignoreAir: Boolean = false,
    val copyBiomes: Boolean = false,
    val includeEntities: Boolean = true,
    val includeBlockEntities: Boolean = true,
    val cutSource: Boolean = false,
    val alignToChunk: Boolean = true,
) {
    val anchorBlockX: Int get() = targetChunkX * 16 + if (alignToChunk) 0 else blockOffsetX
    val anchorBlockZ: Int get() = targetChunkZ * 16 + if (alignToChunk) 0 else blockOffsetZ
    val pasteMinY: Int get() = crop.minY + yOffset
    val pasteMaxY: Int get() = crop.maxY + yOffset
}

sealed interface VoxelPreviewSource {
    data class WorldChunks(
        val minCx: Int,
        val maxCx: Int,
        val minCz: Int,
        val maxCz: Int,
        val dim: Int,
        val title: String,
    ) : VoxelPreviewSource

    data class StashClip(
        val clip: ClipMeta,
        val fromPasteMode: Boolean = false,
    ) : VoxelPreviewSource
}

data class VoxelPreviewState(
    val source: VoxelPreviewSource,
    val renderTier: VoxelRenderTier = VoxelRenderTier.FANCY_TRANSPARENT,
    val loading: Boolean = true,
    val error: String? = null,
    val mesh: VoxelMeshData? = null,
    val meshRevision: Long = 0L,
    val crop: CropBoxDto? = null,
    val defaultFullCrop: CropBoxDto? = null,
    val dimMinY: Int = -64,
    val dimMaxY: Int = 319,
    val widthBlocks: Int = 16,
    val depthBlocks: Int = 16,
    val returnScreen: AppScreen = AppScreen.WORKBENCH,
)
