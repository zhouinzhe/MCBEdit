package com.bedrockeditor.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.bedrockeditor.root.PackageApkInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Lightweight sprite descriptor pointing either to a single cell inside the bundled vanilla
 * sprite atlas or to an individual decoded custom resource-pack texture.
 */
data class ItemTextureSprite(
    val bitmap: ImageBitmap,
    val srcOffset: IntOffset,
    val srcSize: IntSize,
)

@Serializable
data class TexturePackStatus(
    val textureCount: Int = 0,
    val mappedKeyCount: Int = 0,
    val sourceLabel: String = "内置原版材质",
    val extractedAtMs: Long = 0L,
    val revision: Long = 0L,
    val bundledCount: Int = 0,
    val bundledMappedCount: Int = 0,
    val bundledSourceLabel: String = "",
    val customTextureCount: Int = 0,
    val customMappedCount: Int = 0,
    val customSourceLabel: String = "",
) {
    val hasCustomOverride: Boolean get() = customTextureCount > 0
}

@Serializable
private data class BundledAtlasMeta(
    val formatVersion: Int = 1,
    val source: String = "",
    val tileSize: Int = 32,
    val columns: Int = 1,
    val rows: Int = 1,
    val uniqueTiles: Int = 0,
    val mappedItems: Int = 0,
    val items: Map<String, Int> = emptyMap(),
)

/**
 * Serves authentic Minecraft Bedrock vanilla item & 3D isometric block textures out of the box
 * via a compact bundled 32×32 sprite atlas (`assets/vanilla_textures/atlas.png` + `atlas.json`),
 * and optionally layers user-imported `.mcpack` / `.zip` / `.apk` custom textures on top.
 *
 * Security & Performance:
 * - Zero Root / zero runtime APK extraction required for full 1,452+ vanilla item icons.
 * - Bundled atlas uploads once to GPU as a single ImageBitmap (~5.7 MB RAM) and renders every
 *   item with zero per-item bitmap allocations using FilterQuality.None.
 * - Custom pack extraction always runs inside the unprivileged App process (never uid=0 RootService),
 *   decodes PNG + TGA (type 2/10), filters PBR maps (`_mers.tga`, `_mer.*`), and crops animated strips.
 */
class MinecraftTextureRepository(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val rootDir = File(context.filesDir, "mc_textures").apply { mkdirs() }
    private val texDir = File(rootDir, "tex").apply { mkdirs() }
    private val indexFile = File(rootDir, "index.json")
    private val metaFile = File(rootDir, "meta.json")

    // Bundled vanilla sprite atlas (loaded from APK assets/vanilla_textures/)
    private val bundledMeta: BundledAtlasMeta? = loadBundledAtlasMeta()
    private val bundledItems: Map<String, Int> = bundledMeta?.items.orEmpty()
    private val atlasLoadLock = Any()
    @Volatile
    private var bundledAtlasBitmap: ImageBitmap? = null
    @Volatile
    private var bundledAtlasLoadAttempted: Boolean = false

    // Optional user-imported custom override pack cache
    private val keyToRelFile = ConcurrentHashMap<String, String>()
    private val bitmapCache = LruCache<String, ImageBitmap>(512)
    private val customNegativeCache = ConcurrentHashMap.newKeySet<String>()

    private val _status = MutableStateFlow(loadSavedStatusAndIndex())
    val status: StateFlow<TexturePackStatus> = _status.asStateFlow()

    private fun loadBundledAtlasMeta(): BundledAtlasMeta? {
        return runCatching {
            context.assets.open(BUNDLED_ATLAS_JSON_ASSET).bufferedReader(Charsets.UTF_8).use { reader ->
                json.decodeFromString<BundledAtlasMeta>(reader.readText())
            }
        }.getOrNull()
    }

    /**
     * Decodes the bundled vanilla sprite atlas once on a background thread so opening the
     * inventory editor renders every icon on frame 1 with zero stall.
     */
    fun prewarmBundledAtlas() {
        ensureBundledAtlasBitmap()
    }

    private fun ensureBundledAtlasBitmap(): ImageBitmap? {
        bundledAtlasBitmap?.let { return it }
        if (bundledAtlasLoadAttempted) return null
        synchronized(atlasLoadLock) {
            bundledAtlasBitmap?.let { return it }
            if (bundledAtlasLoadAttempted) return null
            bundledAtlasLoadAttempted = true
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = runCatching {
                context.assets.open(BUNDLED_ATLAS_PNG_ASSET).use { input ->
                    BitmapFactory.decodeStream(input, null, opts)
                }
            }.getOrNull()
            val img = bmp?.asImageBitmap()
            bundledAtlasBitmap = img
            return img
        }
    }

    private fun buildCombinedStatus(
        customCount: Int,
        customMapped: Int,
        customLabel: String,
        extractedAtMs: Long,
        revision: Long,
    ): TexturePackStatus {
        val bCount = bundledMeta?.uniqueTiles ?: 0
        val bMapped = bundledMeta?.mappedItems ?: 0
        val bSource = bundledMeta?.source?.takeIf { it.isNotBlank() }?.let { "内置原版 ($it)" }
            ?: if (bCount > 0) "内置原版材质" else ""

        val effectiveSource = when {
            customCount > 0 && bCount > 0 -> "$customLabel（叠加覆盖 $bSource）"
            customCount > 0 -> customLabel
            bCount > 0 -> bSource
            else -> "未加载"
        }
        return TexturePackStatus(
            textureCount = bCount + customCount,
            mappedKeyCount = maxOf(bMapped, customMapped),
            sourceLabel = effectiveSource,
            extractedAtMs = extractedAtMs,
            revision = revision,
            bundledCount = bCount,
            bundledMappedCount = bMapped,
            bundledSourceLabel = bSource,
            customTextureCount = customCount,
            customMappedCount = customMapped,
            customSourceLabel = customLabel,
        )
    }

    private fun loadSavedStatusAndIndex(): TexturePackStatus {
        keyToRelFile.clear()
        customNegativeCache.clear()
        if (indexFile.exists()) {
            runCatching {
                val map = json.decodeFromString<Map<String, String>>(indexFile.readText(Charsets.UTF_8))
                keyToRelFile.putAll(map)
            }
        }
        val savedMeta = if (metaFile.exists()) {
            runCatching { json.decodeFromString<TexturePackStatus>(metaFile.readText(Charsets.UTF_8)) }.getOrNull()
        } else {
            null
        }
        val customCount = if (keyToRelFile.isNotEmpty()) {
            savedMeta?.customTextureCount?.takeIf { it > 0 }
                ?: savedMeta?.textureCount?.takeIf { it > 0 && savedMeta.bundledCount == 0 }
                ?: (texDir.listFiles()?.size ?: 0)
        } else {
            0
        }
        val customLabel = if (customCount > 0) {
            savedMeta?.customSourceLabel?.takeIf { it.isNotBlank() }
                ?: savedMeta?.sourceLabel?.takeIf { it.isNotBlank() && it != "未提取" }
                ?: "本地自定义材质包"
        } else {
            ""
        }
        return buildCombinedStatus(
            customCount = customCount,
            customMapped = keyToRelFile.size,
            customLabel = customLabel,
            extractedAtMs = savedMeta?.extractedAtMs ?: 0L,
            revision = savedMeta?.revision ?: 0L,
        )
    }

    /**
     * Fast O(1) lookup returning either a custom override texture (if imported) or a crisp
     * 32×32 sprite cell from the bundled official Mojang vanilla atlas.
     */
    fun getItemSprite(itemId: String): ItemTextureSprite? {
        if (itemId.isBlank()) return null
        val short = itemId.trim().lowercase().removePrefix("minecraft:")

        // 1. Check user-imported custom override pack first (if present)
        if (keyToRelFile.isNotEmpty()) {
            val customBmp = getCustomOverrideBitmap(short)
            if (customBmp != null) {
                return ItemTextureSprite(
                    bitmap = customBmp,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(customBmp.width, customBmp.height),
                )
            }
        }

        // 2. Fallback seamlessly to the bundled Mojang vanilla sprite atlas
        val meta = bundledMeta ?: return null
        val tileIndex = resolveBundledTileIndex(short) ?: return null
        val atlas = ensureBundledAtlasBitmap() ?: return null
        val cols = meta.columns.coerceAtLeast(1)
        val tileSize = meta.tileSize.coerceAtLeast(16)
        val col = tileIndex % cols
        val row = tileIndex / cols
        val x = col * tileSize
        val y = row * tileSize
        if (x + tileSize > atlas.width || y + tileSize > atlas.height) return null
        return ItemTextureSprite(
            bitmap = atlas,
            srcOffset = IntOffset(x, y),
            srcSize = IntSize(tileSize, tileSize),
        )
    }

    /**
     * Fast O(1) lookup returning the crisp 32×32 ChunkBase-style pixel icon for a Bedrock structure
     * (e.g. `village`, `ancient_city`, `trial_chamber`, `stronghold`, `end_city`) directly from the
     * bundled sprite atlas (`struct:<id>`).
     */
    fun getStructureSprite(structureId: String): ItemTextureSprite? {
        if (structureId.isBlank()) return null
        val key = "struct:${structureId.trim().lowercase()}"
        val meta = bundledMeta ?: return null
        val tileIndex = bundledItems[key] ?: return null
        val atlas = ensureBundledAtlasBitmap() ?: return null
        val cols = meta.columns.coerceAtLeast(1)
        val tileSize = meta.tileSize.coerceAtLeast(16)
        val col = tileIndex % cols
        val row = tileIndex / cols
        val x = col * tileSize
        val y = row * tileSize
        if (x + tileSize > atlas.width || y + tileSize > atlas.height) return null
        return ItemTextureSprite(
            bitmap = atlas,
            srcOffset = IntOffset(x, y),
            srcSize = IntSize(tileSize, tileSize),
        )
    }

    private fun resolveBundledTileIndex(short: String): Int? {
        bundledItems[short]?.let { return it }
        if (short.startsWith("waxed_")) {
            bundledItems[short.removePrefix("waxed_")]?.let { return it }
        }
        if (short.startsWith("infested_")) {
            bundledItems[short.removePrefix("infested_")]?.let { return it }
        }
        EXPLICIT_ALIASES[short]?.forEach { alias ->
            bundledItems[alias]?.let { return it }
        }
        return null
    }

    private fun getCustomOverrideBitmap(short: String): ImageBitmap? {
        bitmapCache.get(short)?.let { return it }
        if (short in customNegativeCache) return null

        val relFile = resolveRelativeTextureFile(short)
        if (relFile == null) {
            customNegativeCache.add(short)
            return null
        }
        val file = File(texDir, relFile)
        if (!file.exists()) {
            customNegativeCache.add(short)
            return null
        }
        val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        if (bmp == null) {
            customNegativeCache.add(short)
            return null
        }
        val img = bmp.asImageBitmap()
        bitmapCache.put(short, img)
        return img
    }

    /**
     * Clears any user-imported custom texture override cache and restores the bundled vanilla atlas.
     */
    fun clearCache() {
        bitmapCache.evictAll()
        customNegativeCache.clear()
        keyToRelFile.clear()
        texDir.listFiles()?.forEach { it.delete() }
        if (indexFile.exists()) indexFile.delete()
        if (metaFile.exists()) metaFile.delete()
        _status.value = buildCombinedStatus(
            customCount = 0,
            customMapped = 0,
            customLabel = "",
            extractedAtMs = 0L,
            revision = _status.value.revision + 1,
        )
    }

    /**
     * Discovers installed Minecraft APKs (via PackageManager + optional Root APK paths) and extracts
     * vanilla + version-layered Bedrock item & block textures into the local cache.
     */
    fun extractFromInstalledMinecraft(
        targetPackages: List<String>,
        rootDiscoveredApks: List<PackageApkInfo> = emptyList(),
    ): TexturePackStatus {
        val candidatePackages = (targetPackages + DEFAULT_TEXTURE_PACKAGES).distinct()
        val pm = context.packageManager

        var chosenPkg: String? = null
        var chosenVersion = ""
        val apkFiles = mutableListOf<File>()

        // 1. Try standard Android PackageManager first (works without Root via <queries>)
        for (pkg in candidatePackages) {
            val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: continue
            val paths = buildList {
                info.sourceDir?.let { add(it) }
                info.splitSourceDirs?.forEach { add(it) }
            }.map { File(it) }.filter { it.exists() && it.canRead() }
            if (paths.isNotEmpty()) {
                chosenPkg = pkg
                chosenVersion = runCatching { pm.getPackageInfo(pkg, 0).versionName.orEmpty() }.getOrDefault("")
                apkFiles.addAll(paths)
                break
            }
        }

        // 2. Fallback to RootService-resolved APK paths if PackageManager visibility missed a custom clone
        if (apkFiles.isEmpty()) {
            for (entry in rootDiscoveredApks) {
                val paths = entry.apkPaths.map { File(it) }.filter { it.exists() && it.canRead() }
                if (paths.isNotEmpty()) {
                    chosenPkg = entry.packageName
                    apkFiles.addAll(paths)
                    break
                }
            }
        }

        if (apkFiles.isEmpty()) {
            throw IllegalStateException(
                "未在本机找到可读的 Minecraft 基岩版安装包。请确认已安装 Minecraft（或先连接 Root），也可以使用「导入材质包 (.mcpack/.zip/.apk)」手动提取贴图。"
            )
        }

        val label = buildString {
            append(chosenPkg ?: "Minecraft")
            if (chosenVersion.isNotBlank()) append(" v$chosenVersion")
            if (apkFiles.size > 1) append(" (${apkFiles.size} 分包)")
        }
        return extractFromZipFiles(apkFiles, label)
    }

    /**
     * Imports textures from a user-selected `.mcpack`, `.zip`, or `.apk` via Android SAF.
     */
    fun extractFromArchiveUri(uri: Uri, displayName: String?): TexturePackStatus {
        val tempFile = File(rootDir, ".import_pack_tmp.zip")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output, 64 * 1024)
                }
            } ?: throw IllegalStateException("无法读取所选材质包文件")
            val label = displayName?.takeIf { it.isNotBlank() } ?: "自定义材质包"
            return extractFromZipFiles(listOf(tempFile), label)
        } finally {
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }

    private data class PackCandidate(
        val packPriority: Int,
        val versionSortKey: String,
        val entryName: String,
        val relativeUnderTextures: String, // e.g. "items/diamond_sword.png" or "item_texture.json"
        val kind: EntryKind,
        val apkFile: File,
    )

    private enum class EntryKind {
        ITEM_TEXTURE_JSON,
        TERRAIN_TEXTURE_JSON,
        BLOCKS_JSON,
        TEXTURE_IMAGE,
    }

    private fun extractFromZipFiles(zipFiles: List<File>, sourceLabel: String): TexturePackStatus {
        val candidates = mutableListOf<PackCandidate>()

        for (file in zipFiles) {
            runCatching {
                ZipFile(file).use { zf ->
                    val entries = zf.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory) continue
                        val name = entry.name
                        classifyEntry(name, file)?.let { candidates.add(it) }
                    }
                }
            }
        }

        if (candidates.isEmpty()) {
            throw IllegalStateException("在「$sourceLabel」中未发现 Minecraft 基岩版贴图资源（textures/items 或 textures/blocks）。")
        }

        // Sort so base `vanilla` is applied first and newer `vanilla_1.21.x` / custom packs override cleanly
        candidates.sortWith(compareBy<PackCandidate> { it.packPriority }.thenBy { it.versionSortKey }.thenBy { it.entryName })

        // Prepare fresh staging directory so partial failure never wipes existing working cache
        val stagingTexDir = File(rootDir, "tex_staging")
        if (stagingTexDir.exists()) stagingTexDir.deleteRecursively()
        stagingTexDir.mkdirs()

        // Track extracted canonical texture paths: "textures/items/diamond_sword" -> "items__diamond_sword.png"
        val pathToSavedFile = LinkedHashMap<String, String>()
        val stemToSavedFile = LinkedHashMap<String, String>()
        val itemTextureMap = LinkedHashMap<String, String>()    // key -> texture path
        val terrainTextureMap = LinkedHashMap<String, String>() // key -> texture path
        val blocksJsonMap = LinkedHashMap<String, String>()     // block_id -> terrain_texture key

        val byZip = candidates.groupBy { it.apkFile }
        // Re-process in global sorted order while keeping ZipFiles open
        val openZips = HashMap<File, ZipFile>()
        try {
            for (f in byZip.keys) {
                openZips[f] = ZipFile(f)
            }
            for (c in candidates) {
                val zf = openZips[c.apkFile] ?: continue
                val entry: ZipEntry = zf.getEntry(c.entryName) ?: continue
                when (c.kind) {
                    EntryKind.TEXTURE_IMAGE -> {
                        val rawBytes = zf.getInputStream(entry).use { it.readBytes() }
                        val bmp = decodeTextureBitmap(rawBytes, c.entryName) ?: continue
                        val normalized = normalizeTextureBitmap(bmp)
                        val relNoExt = c.relativeUnderTextures.substringBeforeLast('.').lowercase()
                        val safeName = relNoExt.replace('/', '_').replace(Regex("[^a-z0-9_.-]"), "_") + ".png"
                        val outFile = File(stagingTexDir, safeName)
                        FileOutputStream(outFile).use { fos ->
                            normalized.compress(Bitmap.CompressFormat.PNG, 100, fos)
                        }
                        if (normalized !== bmp) normalized.recycle()
                        bmp.recycle()

                        val fullTexKey = "textures/$relNoExt"
                        pathToSavedFile[fullTexKey] = safeName
                        val stem = relNoExt.substringAfterLast('/')
                        // Items take precedence over blocks for colliding stems, or newer pack overrides
                        if (relNoExt.startsWith("items/") || !stemToSavedFile.containsKey(stem)) {
                            stemToSavedFile[stem] = safeName
                        }
                        if (relNoExt.startsWith("blocks/")) {
                            stemToSavedFile["block:$stem"] = safeName
                        }
                    }

                    EntryKind.ITEM_TEXTURE_JSON -> {
                        val text = zf.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                        parseTextureAtlasJson(text, itemTextureMap)
                    }

                    EntryKind.TERRAIN_TEXTURE_JSON -> {
                        val text = zf.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                        parseTextureAtlasJson(text, terrainTextureMap)
                    }

                    EntryKind.BLOCKS_JSON -> {
                        val text = zf.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                        parseBlocksJson(text, blocksJsonMap)
                    }
                }
            }
        } finally {
            openZips.values.forEach { runCatching { it.close() } }
        }

        if (pathToSavedFile.isEmpty()) {
            stagingTexDir.deleteRecursively()
            throw IllegalStateException("未能从「$sourceLabel」成功解码任何贴图文件。")
        }

        // Build final fast lookup index: short item/block ID -> saved PNG filename
        val finalIndex = LinkedHashMap<String, String>()

        // 1. Direct stem mappings (blocks first, then items override)
        for ((k, file) in stemToSavedFile) {
            if (k.startsWith("block:")) {
                finalIndex[k.removePrefix("block:")] = file
            }
        }
        for ((k, file) in stemToSavedFile) {
            if (!k.startsWith("block:")) {
                finalIndex[k] = file
            }
        }

        // 2. terrain_texture.json & blocks.json mappings
        for ((texKey, texPath) in terrainTextureMap) {
            val saved = pathToSavedFile[texPath.lowercase()] ?: continue
            finalIndex[texKey.lowercase()] = saved
        }
        for ((blockId, terrainKey) in blocksJsonMap) {
            val texPath = terrainTextureMap[terrainKey] ?: terrainTextureMap[terrainKey.lowercase()]
            val saved = texPath?.let { pathToSavedFile[it.lowercase()] }
                ?: stemToSavedFile["block:${terrainKey.lowercase()}"]
                ?: stemToSavedFile[terrainKey.lowercase()]
            if (saved != null) {
                finalIndex[blockId.lowercase()] = saved
            }
        }

        // 3. item_texture.json mappings (highest accuracy for Bedrock items!)
        for ((itemKey, texPath) in itemTextureMap) {
            val saved = pathToSavedFile[texPath.lowercase()] ?: continue
            finalIndex[itemKey.lowercase()] = saved
        }

        // Atomic swap staging directory into live texDir
        if (texDir.exists()) texDir.deleteRecursively()
        if (!stagingTexDir.renameTo(texDir)) {
            stagingTexDir.copyRecursively(texDir, overwrite = true)
            stagingTexDir.deleteRecursively()
        }

        val newStatus = buildCombinedStatus(
            customCount = pathToSavedFile.size,
            customMapped = finalIndex.size,
            customLabel = sourceLabel,
            extractedAtMs = System.currentTimeMillis(),
            revision = _status.value.revision + 1,
        )

        indexFile.writeText(json.encodeToString<Map<String, String>>(finalIndex), Charsets.UTF_8)
        metaFile.writeText(json.encodeToString(newStatus), Charsets.UTF_8)

        bitmapCache.evictAll()
        customNegativeCache.clear()
        keyToRelFile.clear()
        keyToRelFile.putAll(finalIndex)
        _status.value = newStatus
        return newStatus
    }

    private fun classifyEntry(rawName: String, apkFile: File): PackCandidate? {
        val lower = rawName.lowercase()
        // Ignore Education / Chemistry / Editor UI noise unless standard vanilla or standalone resource pack
        val (priority, verKey, packRel) = when {
            lower.contains("resource_packs/vanilla") -> {
                val after = lower.substringAfter("resource_packs/")
                val packFolder = after.substringBefore('/')
                val rel = after.substringAfter('/', "")
                val p = when {
                    packFolder == "vanilla" -> 10
                    packFolder.startsWith("vanilla_base") -> 5
                    packFolder.startsWith("vanilla_") -> 20
                    else -> 25
                }
                Triple(p, padVersionKey(packFolder), rel)
            }
            lower.startsWith("textures/") || lower == "blocks.json" -> {
                // Standalone .mcpack / .zip resource pack root
                Triple(50, "custom", lower)
            }
            lower.contains("/textures/") && !lower.contains("behavior_packs/") && !lower.contains("persona/") && !lower.contains("skin_packs/") -> {
                val idx = lower.indexOf("/textures/")
                Triple(40, lower.substring(0, idx), lower.substring(idx + 1))
            }
            else -> return null
        }

        return when {
            packRel == "textures/item_texture.json" ->
                PackCandidate(priority, verKey, rawName, "item_texture.json", EntryKind.ITEM_TEXTURE_JSON, apkFile)
            packRel == "textures/terrain_texture.json" ->
                PackCandidate(priority, verKey, rawName, "terrain_texture.json", EntryKind.TERRAIN_TEXTURE_JSON, apkFile)
            packRel == "blocks.json" ->
                PackCandidate(priority, verKey, rawName, "blocks.json", EntryKind.BLOCKS_JSON, apkFile)
            (packRel.startsWith("textures/items/") || packRel.startsWith("textures/blocks/")) &&
                (packRel.endsWith(".png") || packRel.endsWith(".tga")) &&
                !packRel.endsWith("_mer.png") && !packRel.endsWith("_mer.tga") &&
                !packRel.endsWith("_mers.png") && !packRel.endsWith("_mers.tga") &&
                !packRel.endsWith("_normal.tga") &&
                !packRel.endsWith("_heightmap.png") ->
                PackCandidate(
                    priority,
                    verKey,
                    rawName,
                    packRel.removePrefix("textures/"),
                    EntryKind.TEXTURE_IMAGE,
                    apkFile,
                )
            else -> null
        }
    }

    /**
     * Pads numeric version segments so `vanilla_1.21.110` sorts AFTER `vanilla_1.21.60` and `vanilla_1.21.50`.
     */
    private fun padVersionKey(folder: String): String {
        return Regex("\\d+").replace(folder) { m -> m.value.padStart(5, '0') }
    }

    private fun parseTextureAtlasJson(rawText: String, out: MutableMap<String, String>) {
        val cleaned = stripJsonComments(rawText)
        val root = runCatching { JSONObject(cleaned) }.getOrNull() ?: return
        val data = root.optJSONObject("texture_data") ?: return
        val keys = data.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val entryObj = data.optJSONObject(k) ?: continue
            val path = extractFirstTexturePath(entryObj.opt("textures")) ?: continue
            val normalizedPath = path.trim().removeSuffix(".png").removeSuffix(".tga").lowercase()
            if (normalizedPath.isNotEmpty()) {
                out[k.lowercase()] = if (normalizedPath.startsWith("textures/")) normalizedPath else "textures/$normalizedPath"
            }
        }
    }

    private fun extractFirstTexturePath(node: Any?): String? {
        return when (node) {
            is String -> node.takeIf { it.isNotBlank() }
            is JSONObject -> node.optString("path").takeIf { it.isNotBlank() }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    extractFirstTexturePath(node.opt(i))?.let { return it }
                }
                null
            }
            else -> null
        }
    }

    private fun parseBlocksJson(rawText: String, out: MutableMap<String, String>) {
        val cleaned = stripJsonComments(rawText)
        val root = runCatching { JSONObject(cleaned) }.getOrNull() ?: return
        val keys = root.keys()
        while (keys.hasNext()) {
            val blockId = keys.next()
            if (blockId == "format_version") continue
            val blockObj = root.optJSONObject(blockId) ?: continue
            val textures = blockObj.opt("carried_textures") ?: blockObj.opt("textures") ?: continue
            val texKey = when (textures) {
                is String -> textures
                is JSONObject -> {
                    textures.optString("side").takeIf { it.isNotBlank() }
                        ?: textures.optString("north").takeIf { it.isNotBlank() }
                        ?: textures.optString("up").takeIf { it.isNotBlank() }
                        ?: textures.optString("down").takeIf { it.isNotBlank() }
                }
                else -> null
            }
            if (!texKey.isNullOrBlank()) {
                out[blockId.lowercase()] = texKey.lowercase()
            }
        }
    }

    private fun stripJsonComments(src: String): String {
        val sb = StringBuilder(src.length)
        var inStr = false
        var esc = false
        var i = 0
        while (i < src.length) {
            val c = src[i]
            if (inStr) {
                sb.append(c)
                if (esc) {
                    esc = false
                } else if (c == '\\') {
                    esc = true
                } else if (c == '"') {
                    inStr = false
                }
                i++
            } else {
                if (c == '"') {
                    inStr = true
                    sb.append(c)
                    i++
                } else if (c == '/' && i + 1 < src.length && src[i + 1] == '/') {
                    i += 2
                    while (i < src.length && src[i] != '\n') i++
                } else if (c == '/' && i + 1 < src.length && src[i + 1] == '*') {
                    i += 2
                    while (i + 1 < src.length && !(src[i] == '*' && src[i + 1] == '/')) i++
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun decodeTextureBitmap(bytes: ByteArray, entryName: String): Bitmap? {
        return if (entryName.endsWith(".tga", ignoreCase = true)) {
            decodeTgaToBitmap(bytes)
        } else {
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }

    /**
     * Crops vertical animated Minecraft texture strips (e.g. 16x512) to frame 0 (16x16),
     * and scales down only oversized (>64px) custom textures to keep the cache tiny and snappy.
     */
    private fun normalizeTextureBitmap(bmp: Bitmap): Bitmap {
        var cur = bmp
        if (cur.width in 4..256 && cur.height > cur.width && cur.height % cur.width == 0) {
            cur = Bitmap.createBitmap(cur, 0, 0, cur.width, cur.width)
        }
        if (cur.width > 64 || cur.height > 64) {
            val scaled = Bitmap.createScaledBitmap(cur, 64, 64, false)
            if (cur !== bmp) cur.recycle()
            cur = scaled
        }
        return cur
    }

    /**
     * Lightweight pure-Kotlin TGA decoder supporting uncompressed (type 2) and RLE (type 10)
     * 24-bit BGR and 32-bit BGRA textures used inside Minecraft Bedrock APKs.
     */
    private fun decodeTgaToBitmap(data: ByteArray): Bitmap? {
        if (data.size < 18) return null
        val idLen = data[0].toInt() and 0xFF
        val colorMapType = data[1].toInt() and 0xFF
        val imageType = data[2].toInt() and 0xFF
        if (colorMapType != 0 || (imageType != 2 && imageType != 10)) return null

        val width = (data[12].toInt() and 0xFF) or ((data[13].toInt() and 0xFF) shl 8)
        val height = (data[14].toInt() and 0xFF) or ((data[15].toInt() and 0xFF) shl 8)
        val bpp = data[16].toInt() and 0xFF
        val descriptor = data[17].toInt() and 0xFF
        if (width <= 0 || height <= 0 || width > 1024 || height > 4096) return null
        if (bpp != 24 && bpp != 32) return null

        val bytesPerPixel = bpp / 8
        val totalPixels = width * height
        val rawPixels = IntArray(totalPixels)
        var offset = 18 + idLen
        if (offset >= data.size) return null

        if (imageType == 2) {
            // Uncompressed true-color
            if (offset + totalPixels * bytesPerPixel > data.size) return null
            for (i in 0 until totalPixels) {
                val b = data[offset].toInt() and 0xFF
                val g = data[offset + 1].toInt() and 0xFF
                val r = data[offset + 2].toInt() and 0xFF
                val a = if (bytesPerPixel == 4) data[offset + 3].toInt() and 0xFF else 0xFF
                rawPixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                offset += bytesPerPixel
            }
        } else {
            // RLE true-color
            var px = 0
            while (px < totalPixels && offset < data.size) {
                val header = data[offset++].toInt() and 0xFF
                val count = (header and 0x7F) + 1
                if ((header and 0x80) != 0) {
                    if (offset + bytesPerPixel > data.size) break
                    val b = data[offset].toInt() and 0xFF
                    val g = data[offset + 1].toInt() and 0xFF
                    val r = data[offset + 2].toInt() and 0xFF
                    val a = if (bytesPerPixel == 4) data[offset + 3].toInt() and 0xFF else 0xFF
                    offset += bytesPerPixel
                    val argb = (a shl 24) or (r shl 16) or (g shl 8) or b
                    repeat(count) {
                        if (px < totalPixels) rawPixels[px++] = argb
                    }
                } else {
                    repeat(count) {
                        if (offset + bytesPerPixel <= data.size && px < totalPixels) {
                            val b = data[offset].toInt() and 0xFF
                            val g = data[offset + 1].toInt() and 0xFF
                            val r = data[offset + 2].toInt() and 0xFF
                            val a = if (bytesPerPixel == 4) data[offset + 3].toInt() and 0xFF else 0xFF
                            offset += bytesPerPixel
                            rawPixels[px++] = (a shl 24) or (r shl 16) or (g shl 8) or b
                        }
                    }
                }
            }
        }

        val topOrigin = (descriptor and 0x20) != 0
        val ordered = if (topOrigin) {
            rawPixels
        } else {
            val flipped = IntArray(totalPixels)
            for (y in 0 until height) {
                System.arraycopy(rawPixels, (height - 1 - y) * width, flipped, y * width, width)
            }
            flipped
        }

        return Bitmap.createBitmap(ordered, width, height, Bitmap.Config.ARGB_8888)
    }

    /**
     * Resolves a modern Bedrock item/block short ID (`diamond_sword`, `oak_planks`, `cooked_beef`, etc.)
     * to its cached PNG file using direct lookup + comprehensive Bedrock legacy/alias rules.
     */
    private fun resolveRelativeTextureFile(short: String): String? {
        keyToRelFile[short]?.let { return it }

        // Explicit well-known Bedrock vanilla filename aliases
        EXPLICIT_ALIASES[short]?.forEach { alias ->
            keyToRelFile[alias]?.let { return it }
        }

        // Pattern-based Bedrock legacy-to-modern aliases
        val candidates = buildList {
            // wooden_* <-> wood_*, golden_* <-> gold_*
            if (short.startsWith("wooden_")) add("wood_" + short.removePrefix("wooden_"))
            if (short.startsWith("golden_")) add("gold_" + short.removePrefix("golden_"))
            // cooked_* <-> *_cooked (e.g. cooked_beef -> beef_cooked, cooked_porkchop -> porkchop_cooked)
            if (short.startsWith("cooked_")) {
                val base = short.removePrefix("cooked_")
                add("${base}_cooked")
                add("fish_${base}_cooked")
            }
            // raw meats: beef -> beef_raw, porkchop -> porkchop_raw
            if (short in setOf("beef", "porkchop", "chicken", "mutton", "rabbit")) {
                add("${short}_raw")
            }
            // *_planks -> planks_*
            if (short.endsWith("_planks")) {
                val wood = short.removeSuffix("_planks")
                add("planks_$wood")
                if (wood == "dark_oak") add("planks_big_oak")
            }
            // *_log -> log_* / *_log_side
            if (short.endsWith("_log")) {
                val wood = short.removeSuffix("_log")
                add("${short}_side")
                add("log_$wood")
                if (wood == "dark_oak") add("log_big_oak")
            }
            // *_leaves -> leaves_*_carried / leaves_*
            if (short.endsWith("_leaves")) {
                val wood = short.removeSuffix("_leaves")
                add("leaves_${wood}_carried")
                add("leaves_$wood")
                if (wood == "dark_oak") {
                    add("leaves_big_oak_carried")
                    add("leaves_big_oak")
                }
            }
            // *_sapling -> sapling_*
            if (short.endsWith("_sapling")) {
                val wood = short.removeSuffix("_sapling")
                add("sapling_$wood")
                if (wood == "dark_oak") add("sapling_roofed_oak")
            }
            // *_wool -> wool_colored_*
            if (short.endsWith("_wool")) {
                val color = mapLegacyColor(short.removeSuffix("_wool"))
                add("wool_colored_$color")
            }
            // *_carpet -> wool_colored_*
            if (short.endsWith("_carpet")) {
                val color = mapLegacyColor(short.removeSuffix("_carpet"))
                add("wool_colored_$color")
            }
            // *_concrete / *_concrete_powder
            if (short.endsWith("_concrete")) {
                val color = mapLegacyColor(short.removeSuffix("_concrete"))
                add("concrete_$color")
            }
            if (short.endsWith("_concrete_powder")) {
                val color = mapLegacyColor(short.removeSuffix("_concrete_powder"))
                add("concrete_powder_$color")
            }
            // *_terracotta / *_glazed_terracotta
            if (short.endsWith("_glazed_terracotta")) {
                val color = mapLegacyColor(short.removeSuffix("_glazed_terracotta"))
                add("glazed_terracotta_$color")
            } else if (short.endsWith("_terracotta")) {
                val color = mapLegacyColor(short.removeSuffix("_terracotta"))
                add("hardened_clay_stained_$color")
            }
            // *_stained_glass / *_stained_glass_pane
            if (short.endsWith("_stained_glass")) {
                val color = mapLegacyColor(short.removeSuffix("_stained_glass"))
                add("glass_$color")
            }
            if (short.endsWith("_stained_glass_pane")) {
                val color = mapLegacyColor(short.removeSuffix("_stained_glass_pane"))
                add("glass_$color")
            }
            // *_shulker_box -> shulker_top_*
            if (short.endsWith("_shulker_box")) {
                val color = mapLegacyColor(short.removeSuffix("_shulker_box"))
                add("shulker_top_$color")
                add("shulker_top_undyed")
            }
            // *_dye -> dye_powder_*
            if (short.endsWith("_dye")) {
                val color = mapLegacyColor(short.removeSuffix("_dye"))
                add("dye_powder_$color")
            }
            // *_bed -> bed_*
            if (short.endsWith("_bed")) {
                val color = mapLegacyColor(short.removeSuffix("_bed"))
                add("bed_$color")
            }
            // *_boat / *_chest_boat -> boat_*
            if (short.endsWith("_chest_boat")) {
                add("chest_boat_" + short.removeSuffix("_chest_boat"))
                add("boat_" + short.removeSuffix("_chest_boat"))
            } else if (short.endsWith("_boat")) {
                add("boat_" + short.removeSuffix("_boat"))
            }
            // *_door -> door_*
            if (short.endsWith("_door")) {
                add("door_" + short.removeSuffix("_door"))
            }
            // *_sign -> sign_*
            if (short.endsWith("_sign")) {
                add("sign_" + short.removeSuffix("_sign"))
            }
            // music_disc_* -> record_*
            if (short.startsWith("music_disc_")) {
                add("record_" + short.removePrefix("music_disc_"))
            }
            // *_bucket -> bucket_*
            if (short.endsWith("_bucket")) {
                add("bucket_" + short.removeSuffix("_bucket"))
            }
            // *_spawn_egg -> spawn_egg_<mob> / egg_<mob> / spawn_egg
            if (short.endsWith("_spawn_egg")) {
                val mob = short.removeSuffix("_spawn_egg")
                add("spawn_egg_$mob")
                add("egg_$mob")
                add("spawn_egg")
            }
            // *_stairs / *_slab / *_wall / *_fence -> fall back to base material texture
            for (suffix in listOf("_stairs", "_slab", "_wall", "_fence", "_fence_gate", "_pressure_plate", "_button")) {
                if (short.endsWith(suffix)) {
                    val base = short.removeSuffix(suffix)
                    add(base)
                    add("${base}s")
                    add("${base}_planks")
                    add("planks_$base")
                    add("${base}_block")
                }
            }
            // Common side/front/top suffixes for full blocks
            add("${short}_side")
            add("${short}_front")
            add("${short}_front_off")
            add("${short}_top")
            add("${short}_carried")
            add("${short}_item")
        }

        for (c in candidates) {
            keyToRelFile[c]?.let { return it }
        }
        return null
    }

    private fun mapLegacyColor(color: String): String = when (color) {
        "light_gray" -> "silver"
        else -> color
    }

    companion object {
        private const val BUNDLED_ATLAS_PNG_ASSET = "vanilla_textures/atlas.png"
        private const val BUNDLED_ATLAS_JSON_ASSET = "vanilla_textures/atlas.json"

        private val DEFAULT_TEXTURE_PACKAGES = listOf(
            "com.mojang.minecraftpe",
            "com.mojang.minecraftpe.beta",
            "com.mojang.minecraftedu",
            "com.netease.x19",
            "com.netease.mc.mi",
            "com.netease.mc.huawei",
            "com.netease.mc.vivo",
            "com.netease.mc.oppo",
            "com.netease.mc.bili",
            "com.netease.mc.nearme.gamecenter",
        )

        private val EXPLICIT_ALIASES: Map<String, List<String>> = mapOf(
            "grass_block" to listOf("grass_side_carried", "grass_carried", "grass_top"),
            "grass_path" to listOf("grass_path_side", "grass_path_top"),
            "golden_apple" to listOf("apple_golden"),
            "enchanted_golden_apple" to listOf("apple_golden"),
            "golden_carrot" to listOf("carrot_golden"),
            "ender_eye" to listOf("ender_eye", "eye_of_ender"),
            "experience_bottle" to listOf("experience_bottle", "potion_bottle_splash"),
            "firework_rocket" to listOf("fireworks"),
            "firework_star" to listOf("fireworks_charge"),
            "tnt" to listOf("tnt_side"),
            "chest" to listOf("chest_front"),
            "trapped_chest" to listOf("trapped_chest_front", "chest_front"),
            "ender_chest" to listOf("ender_chest_front"),
            "crafting_table" to listOf("crafting_table_front", "crafting_table_top"),
            "furnace" to listOf("furnace_front_off"),
            "blast_furnace" to listOf("blast_furnace_front_off"),
            "smoker" to listOf("smoker_front_off"),
            "totem_of_undying" to listOf("totem"),
            "lapis_lazuli" to listOf("dye_powder_blue"),
            "ink_sac" to listOf("dye_powder_black"),
            "bone_meal" to listOf("dye_powder_white"),
            "cocoa_beans" to listOf("dye_powder_brown"),
            "redstone" to listOf("redstone_dust"),
            "glowstone_dust" to listOf("glowstone_dust"),
            "gunpowder" to listOf("gunpowder"),
            "flint_and_steel" to listOf("flint_and_steel"),
            "bucket" to listOf("bucket_empty"),
            "minecart" to listOf("minecart_normal"),
            "chest_minecart" to listOf("minecart_chest"),
            "hopper_minecart" to listOf("minecart_hopper"),
            "tnt_minecart" to listOf("minecart_tnt"),
            "command_block_minecart" to listOf("minecart_command_block"),
            "command_block" to listOf("command_block_front_mipmap", "command_block"),
            "chain_command_block" to listOf("chain_command_block_front_mipmap", "chain_command_block"),
            "repeating_command_block" to listOf("repeating_command_block_front_mipmap", "repeating_command_block"),
            "undyed_shulker_box" to listOf("shulker_top_undyed", "shulker_top_purple"),
            "writable_book" to listOf("book_writable"),
            "written_book" to listOf("book_written"),
            "enchanted_book" to listOf("book_enchanted"),
            "book" to listOf("book_normal"),
            "empty_map" to listOf("map_empty"),
            "filled_map" to listOf("map_filled"),
            "potion" to listOf("potion_bottle_drinkable", "potion_bottle_empty"),
            "splash_potion" to listOf("potion_bottle_splash"),
            "lingering_potion" to listOf("potion_bottle_lingering"),
            "glass_bottle" to listOf("potion_bottle_empty"),
            "dragon_breath" to listOf("dragons_breath"),
            "compass" to listOf("compass_item"),
            "clock" to listOf("clock_item"),
            "bow" to listOf("bow_standby"),
            "crossbow" to listOf("crossbow_standby"),
            "fishing_rod" to listOf("fishing_rod_uncast"),
            "carrot_on_a_stick" to listOf("carrot_on_a_stick"),
            "cod" to listOf("fish_raw"),
            "cooked_cod" to listOf("fish_cooked"),
            "salmon" to listOf("fish_salmon_raw"),
            "cooked_salmon" to listOf("fish_salmon_cooked"),
            "tropical_fish" to listOf("fish_clownfish_raw"),
            "pufferfish" to listOf("fish_pufferfish_raw"),
            "baked_potato" to listOf("potato_baked"),
            "poisonous_potato" to listOf("potato_poisonous"),
            "melon_slice" to listOf("melon"),
            "glistering_melon_slice" to listOf("melon_speckled"),
            "sugar_cane" to listOf("reeds"),
            "wheat_seeds" to listOf("seeds_wheat"),
            "pumpkin_seeds" to listOf("seeds_pumpkin"),
            "melon_seeds" to listOf("seeds_melon"),
            "beetroot_seeds" to listOf("seeds_beetroot"),
            "nether_star" to listOf("nether_star"),
            "brick_block" to listOf("brick"),
            "hardened_clay" to listOf("hardened_clay"),
            "stone_bricks" to listOf("stonebrick"),
            "mossy_stone_bricks" to listOf("stonebrick_mossy"),
            "cracked_stone_bricks" to listOf("stonebrick_cracked"),
            "chiseled_stone_bricks" to listOf("stonebrick_carved"),
            "end_bricks" to listOf("end_bricks"),
            "hay_block" to listOf("hay_block_side"),
            "slime" to listOf("slime"),
            "pumpkin" to listOf("pumpkin_side"),
            "carved_pumpkin" to listOf("pumpkin_face_off"),
            "lit_pumpkin" to listOf("pumpkin_face_on"),
            "melon_block" to listOf("melon_side"),
            "torch" to listOf("torch_on"),
            "redstone_torch" to listOf("redstone_torch_on"),
            "frame" to listOf("item_frame"),
            "glow_frame" to listOf("glow_item_frame"),
            "waterlily" to listOf("waterlily"),
            "light_block_15" to listOf("light_block_15", "light_block_0"),
        )
    }
}
