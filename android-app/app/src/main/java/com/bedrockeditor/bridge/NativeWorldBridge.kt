package com.bedrockeditor.bridge

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object NativeWorldBridge {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    init {
        System.loadLibrary("mcbe_ffi")
    }

    private external fun nativeOpenWorld(worldDir: String): Long
    private external fun nativeCloseWorld(handle: Long)
    private external fun nativeCreateDemoWorld(worldDir: String)
    private external fun nativeGetWorldSummary(handle: Long): String
    private external fun nativeGetWorldSettings(handle: Long): String
    private external fun nativeUpdateWorldSettings(handle: Long, settingsJson: String)
    private external fun nativeListPlayers(handle: Long): String
    private external fun nativeGetPlayerProfile(handle: Long, playerKey: String): String
    private external fun nativeUpdatePlayerProfile(handle: Long, profileJson: String)
    private external fun nativeRenderTileLod(
        handle: Long,
        tileX: Int,
        tileZ: Int,
        lod: Int,
        dimId: Int,
        layerName: String,
        showSlime: Boolean,
        showGrid: Boolean,
        showSeedBiomes: Boolean,
    ): IntArray
    private external fun nativeRenderSeedBiomeTile(
        seedStr: String,
        dimId: Int,
        tileX: Int,
        tileZ: Int,
        lod: Int,
        showSlime: Boolean,
        showGrid: Boolean,
    ): IntArray
    private external fun nativeInspectBlock(handle: Long, blockX: Int, blockZ: Int, dimId: Int): String
    private external fun nativeListMarkers(
        handle: Long,
        dimId: Int,
        minCx: Int,
        maxCx: Int,
        minCz: Int,
        maxCz: Int,
    ): String
    private external fun nativeGetNbtTree(handle: Long, targetKind: String, targetId: String): String
    private external fun nativeMutateNbtNode(
        handle: Long,
        targetKind: String,
        targetId: String,
        pathJson: String,
        op: String,
        tagType: String,
        value: String,
        elemType: String,
    )
    private external fun nativePruneChunk(handle: Long, cx: Int, cz: Int, dimId: Int): Int
    private external fun nativeDeleteActor(handle: Long, actorHex: String, cx: Int, cz: Int, dimId: Int)
    private external fun nativeUndo(handle: Long): Boolean
    private external fun nativeRedo(handle: Long): Boolean
    private external fun nativeSaveWorld(handle: Long)
    private external fun nativeGetItemCatalog(): String
    private external fun nativeGetEnchantmentCatalog(): String
    private external fun nativeListStructureTypes(): String
    private external fun nativeFindStructures(
        handle: Long,
        seedStr: String,
        dimId: Int,
        centerX: Int,
        centerZ: Int,
        radiusBlocks: Int,
        typesCsv: String,
        maxResults: Int,
    ): String

    fun openWorld(worldDir: String): Long = nativeOpenWorld(worldDir)
    fun closeWorld(handle: Long) = nativeCloseWorld(handle)
    fun createDemoWorld(worldDir: String) = nativeCreateDemoWorld(worldDir)

    fun getWorldSummary(handle: Long): WorldSummary =
        json.decodeFromString(nativeGetWorldSummary(handle))

    fun getWorldSettings(handle: Long): WorldSettings =
        json.decodeFromString(nativeGetWorldSettings(handle))

    fun updateWorldSettings(handle: Long, settings: WorldSettings) {
        nativeUpdateWorldSettings(handle, json.encodeToString(settings))
    }

    fun listPlayers(handle: Long): List<PlayerSummary> =
        json.decodeFromString(nativeListPlayers(handle))

    fun getPlayerProfile(handle: Long, playerKey: String): PlayerProfile =
        json.decodeFromString(nativeGetPlayerProfile(handle, playerKey))

    fun updatePlayerProfile(handle: Long, profile: PlayerProfile) {
        nativeUpdatePlayerProfile(handle, json.encodeToString(profile))
    }

    fun renderTileLod(
        handle: Long,
        tileX: Int,
        tileZ: Int,
        lod: Int,
        dimId: Int,
        layer: String,
        showSlime: Boolean,
        showGrid: Boolean,
        showSeedBiomes: Boolean = false,
    ): IntArray = nativeRenderTileLod(handle, tileX, tileZ, lod, dimId, layer, showSlime, showGrid, showSeedBiomes)

    fun renderSeedBiomeTile(
        seed: String,
        dimId: Int,
        tileX: Int,
        tileZ: Int,
        lod: Int,
        showSlime: Boolean,
        showGrid: Boolean,
    ): IntArray = nativeRenderSeedBiomeTile(seed, dimId, tileX, tileZ, lod, showSlime, showGrid)

    fun inspectBlock(handle: Long, blockX: Int, blockZ: Int, dimId: Int): BlockInspect =
        json.decodeFromString(nativeInspectBlock(handle, blockX, blockZ, dimId))

    fun listMarkers(
        handle: Long,
        dimId: Int,
        minCx: Int,
        maxCx: Int,
        minCz: Int,
        maxCz: Int,
    ): List<MapMarker> = json.decodeFromString(nativeListMarkers(handle, dimId, minCx, maxCx, minCz, maxCz))

    fun getNbtTree(handle: Long, targetKind: String, targetId: String): NbtTreeNode =
        json.decodeFromString(nativeGetNbtTree(handle, targetKind, targetId))

    fun mutateNbtNode(
        handle: Long,
        targetKind: String,
        targetId: String,
        path: List<String>,
        op: String,
        tagType: String = "",
        value: String = "",
        elemType: String = "",
    ) {
        nativeMutateNbtNode(
            handle,
            targetKind,
            targetId,
            json.encodeToString(path),
            op,
            tagType,
            value,
            elemType,
        )
    }

    fun pruneChunk(handle: Long, cx: Int, cz: Int, dimId: Int): Int =
        nativePruneChunk(handle, cx, cz, dimId)

    fun deleteActor(handle: Long, actorHex: String, cx: Int, cz: Int, dimId: Int) =
        nativeDeleteActor(handle, actorHex, cx, cz, dimId)

    fun undo(handle: Long): Boolean = nativeUndo(handle)
    fun redo(handle: Long): Boolean = nativeRedo(handle)
    fun saveWorld(handle: Long) = nativeSaveWorld(handle)

    val itemCatalog: List<ItemCatalogEntry> by lazy {
        json.decodeFromString(nativeGetItemCatalog())
    }

    val enchantmentCatalog: List<EnchantmentDef> by lazy {
        json.decodeFromString(nativeGetEnchantmentCatalog())
    }

    val structureTypes: List<StructureTypeInfo> by lazy {
        json.decodeFromString(nativeListStructureTypes())
    }

    fun findStructures(
        handle: Long,
        seed: String,
        dimId: Int,
        centerX: Int,
        centerZ: Int,
        radiusBlocks: Int,
        structureIds: Collection<String>,
        maxResults: Int = 200,
    ): List<StructureLocation> = json.decodeFromString(
        nativeFindStructures(
            handle = handle,
            seedStr = seed,
            dimId = dimId,
            centerX = centerX,
            centerZ = centerZ,
            radiusBlocks = radiusBlocks,
            typesCsv = structureIds.joinToString(","),
            maxResults = maxResults,
        )
    )

    private external fun nativeCaptureChunksToClip(
        handle: Long,
        minCx: Int,
        maxCx: Int,
        minCz: Int,
        maxCz: Int,
        dimId: Int,
        clipId: String,
        name: String,
        outPath: String,
        cropJson: String,
    ): String

    private external fun nativeReadClipMeta(clipPath: String): String

    private external fun nativeUpdateClipCrop(
        clipPath: String,
        cropJson: String,
        newName: String,
    ): String

    private external fun nativePasteClipIntoWorld(
        handle: Long,
        clipPath: String,
        optionsJson: String,
    ): String

    private external fun nativeBuildWorldMesh3d(
        handle: Long,
        minCx: Int,
        maxCx: Int,
        minCz: Int,
        maxCz: Int,
        dimId: Int,
        renderTier: Int,
    ): ByteArray

    private external fun nativeBuildClipMesh3d(
        clipPath: String,
        renderTier: Int,
    ): ByteArray

    fun captureChunksToClip(
        handle: Long,
        minCx: Int,
        maxCx: Int,
        minCz: Int,
        maxCz: Int,
        dimId: Int,
        clipId: String,
        name: String,
        outPath: String,
        crop: CropBoxDto? = null,
    ): ClipMeta = json.decodeFromString(
        nativeCaptureChunksToClip(
            handle = handle,
            minCx = minCx,
            maxCx = maxCx,
            minCz = minCz,
            maxCz = maxCz,
            dimId = dimId,
            clipId = clipId,
            name = name,
            outPath = outPath,
            cropJson = crop?.let { json.encodeToString(it) } ?: "",
        )
    )

    fun readClipMeta(clipPath: String): ClipMeta =
        json.decodeFromString(nativeReadClipMeta(clipPath))

    fun updateClipCrop(clipPath: String, crop: CropBoxDto, newName: String = ""): ClipMeta =
        json.decodeFromString(nativeUpdateClipCrop(clipPath, json.encodeToString(crop), newName))

    fun pasteClipIntoWorld(handle: Long, clipPath: String, options: PasteOptionsDto): PasteReport =
        json.decodeFromString(nativePasteClipIntoWorld(handle, clipPath, json.encodeToString(options)))

    fun buildWorldMesh3d(
        handle: Long,
        minCx: Int,
        maxCx: Int,
        minCz: Int,
        maxCz: Int,
        dimId: Int,
        renderTier: Int,
    ): ByteArray = nativeBuildWorldMesh3d(handle, minCx, maxCx, minCz, maxCz, dimId, renderTier)

    fun buildClipMesh3d(
        clipPath: String,
        renderTier: Int,
    ): ByteArray = nativeBuildClipMesh3d(clipPath, renderTier)
}
