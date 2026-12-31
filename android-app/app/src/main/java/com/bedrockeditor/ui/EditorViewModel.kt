package com.bedrockeditor.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bedrockeditor.bridge.BlockInspect
import com.bedrockeditor.bridge.MapMarker
import com.bedrockeditor.bridge.NativeWorldBridge
import com.bedrockeditor.bridge.NbtTreeNode
import com.bedrockeditor.bridge.PlayerProfile
import com.bedrockeditor.bridge.PlayerSummary
import com.bedrockeditor.bridge.StructureLocation
import com.bedrockeditor.bridge.WorldSettings
import com.bedrockeditor.bridge.WorldSummary
import com.bedrockeditor.root.PathSecurityPolicy
import com.bedrockeditor.root.RootBridgeClient
import com.bedrockeditor.root.RootDiagnostics
import com.bedrockeditor.root.RootWorldMeta
import com.bedrockeditor.storage.AppPreferences
import com.bedrockeditor.storage.AppSettingsRepository
import com.bedrockeditor.storage.BackupRecord
import com.bedrockeditor.storage.ItemTextureSprite
import com.bedrockeditor.storage.MinecraftTextureRepository
import com.bedrockeditor.storage.SandboxWorkspaceManager
import com.bedrockeditor.storage.SandboxWorldEntry
import com.bedrockeditor.storage.SeedMapMode
import com.bedrockeditor.storage.TexturePackStatus
import com.bedrockeditor.storage.TrashedWorldEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor
import kotlin.math.roundToInt

enum class AppScreen {
    HOME,
    WORKBENCH,
    INVENTORY,
    WORLD_SETTINGS,
    NBT_TREE,
    SEED_FINDER,
    APP_SETTINGS,
}

enum class RenderLayerUi(val id: String, val label: String) {
    SURFACE("surface", "地表俯视"),
    CAVE("cave", "洞穴透视"),
    BIOME("biome", "生物群系"),
    HEIGHTMAP("heightmap", "高度热力"),
}

data class NbtTarget(
    val kind: String,
    val id: String,
    val title: String,
)

data class ResolvedTileBitmap(
    val image: ImageBitmap,
    val srcOffset: IntOffset,
    val srcSize: IntSize,
    val isExact: Boolean,
)

data class AppUiState(
    val screen: AppScreen = AppScreen.HOME,
    val busyMessage: String? = null,
    val toastMessage: String? = null,
    val errorMessage: String? = null,
    val appPreferences: AppPreferences = AppPreferences(),
    val appSettingsReturnScreen: AppScreen = AppScreen.HOME,
    val textureStatus: TexturePackStatus = TexturePackStatus(),

    // Home / Storage / Root / Recycle Bin state
    val targetPackages: List<String> = PathSecurityPolicy.DEFAULT_PACKAGES,
    val rootConnected: Boolean = false,
    val rootDiagnostics: RootDiagnostics? = null,
    val rootWorlds: List<RootWorldMeta> = emptyList(),
    val sandboxWorlds: List<SandboxWorldEntry> = emptyList(),
    val backups: List<BackupRecord> = emptyList(),
    val trashedWorlds: List<TrashedWorldEntry> = emptyList(),
    val showDiagnosticsDialog: Boolean = false,

    // Active editing session state
    val activeWorkspace: SandboxWorldEntry? = null,
    val sessionHandle: Long = -1L,
    val worldSummary: WorldSummary? = null,
    val currentDimension: Int = 0,
    val renderLayer: RenderLayerUi = RenderLayerUi.SURFACE,
    val showSlimeChunks: Boolean = false,
    val showChunkGrid: Boolean = true,
    val showMarkers: Boolean = true,
    val showSeedBiomes: Boolean = true,
    val showSeedPinsOnMap: Boolean = true,
    val tileRevision: Long = 0L,
    val seedBiomeTileRevision: Long = 0L,

    // Map camera (world block coordinates at center of viewport)
    val cameraX: Float = 0f,
    val cameraZ: Float = 0f,
    val pixelsPerBlock: Float = 3.5f,
    val markers: List<MapMarker> = emptyList(),
    val inspectedBlock: BlockInspect? = null,
    val selectedStructurePin: StructureLocation? = null,

    // Sub-editors
    val players: List<PlayerSummary> = emptyList(),
    val selectedPlayer: PlayerProfile? = null,
    val worldSettings: WorldSettings? = null,
    val nbtTarget: NbtTarget? = null,
    val nbtTree: NbtTreeNode? = null,

    // Bedrock Seed Map & ChunkBase state
    val seedFinderReturnScreen: AppScreen = AppScreen.HOME,
    val seedMapMode: SeedMapMode = SeedMapMode.NATIVE_LAYER,
    val seedQueryText: String = "",
    val seedQueryDim: Int = 0,
    val seedQueryCenterX: Int = 0,
    val seedQueryCenterZ: Int = 0,
    val seedQueryRadius: Int = 3000,
    val selectedStructureIds: Set<String> = emptySet(),
    val seedResults: List<StructureLocation> = emptyList(),
    val seedSearching: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val workspaceManager = SandboxWorkspaceManager(application)
    private val rootClient = RootBridgeClient(application)
    private val settingsRepo = AppSettingsRepository(application)
    private val textureRepo = MinecraftTextureRepository(application)

    private val _state = MutableStateFlow(
        AppUiState(
            appPreferences = settingsRepo.settings.value,
            textureStatus = textureRepo.status.value,
            showChunkGrid = settingsRepo.settings.value.defaultShowChunkGrid,
            showMarkers = settingsRepo.settings.value.defaultShowMarkers,
            showSeedBiomes = settingsRepo.settings.value.defaultShowSeedBiomes,
            showSeedPinsOnMap = settingsRepo.settings.value.defaultShowSeedLayer,
            seedMapMode = settingsRepo.settings.value.defaultSeedMapMode,
            seedQueryRadius = settingsRepo.settings.value.defaultSeedScanRadius,
        )
    )
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    // Bounded tile LRU caches (sized from global settings, default 512 tiles ~32 MB)
    private val tileBitmapCache = LruCache<String, ImageBitmap>(settingsRepo.settings.value.tileCacheSize)
    private val seedBiomeTileCache = LruCache<String, ImageBitmap>(384)
    private val tileRenderDispatcher = Dispatchers.IO.limitedParallelism(3)
    private val activeTileJobs = ConcurrentHashMap<String, Job>()
    private val activeSeedBiomeJobs = ConcurrentHashMap<String, Job>()
    private var seedSearchJob: Job? = null

    init {
        refreshSandboxAndBackups()
        viewModelScope.launch {
            settingsRepo.settings.collect { prefs ->
                tileBitmapCache.resize(prefs.tileCacheSize.coerceIn(128, 1024))
                _state.update { it.copy(appPreferences = prefs) }
            }
        }
        viewModelScope.launch {
            textureRepo.status.collect { texStatus ->
                _state.update { it.copy(textureStatus = texStatus) }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            textureRepo.prewarmBundledAtlas()
        }
    }

    fun getItemTexture(itemId: String): ItemTextureSprite? = textureRepo.getItemSprite(itemId)

    fun getStructureTexture(structureId: String): ItemTextureSprite? = textureRepo.getStructureSprite(structureId)

    fun pullGameTexturesFromDevice() {
        runBusy("正在从本机 Minecraft 安装包提取自定义覆盖贴图...") {
            val pkgs = _state.value.targetPackages
            val rootApks = if (rootClient.isConnected) {
                rootClient.resolvePackageApkPaths(pkgs).getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val result = try {
                textureRepo.extractFromInstalledMinecraft(pkgs, rootApks)
            } catch (e: Throwable) {
                // If non-root PackageManager didn't see custom packages and Root isn't connected yet,
                // preserve zero-unwanted-su rule: report cleanly unless Root was already granted!
                if (!rootClient.isConnected && _state.value.rootConnected) {
                    val discovered = rootClient.resolvePackageApkPaths(pkgs).getOrDefault(emptyList())
                    textureRepo.extractFromInstalledMinecraft(pkgs, discovered)
                } else {
                    throw e
                }
            }
            _state.update {
                it.copy(
                    toastMessage = "已叠加提取 ${result.customTextureCount} 张游戏贴图（来源：${result.customSourceLabel.ifBlank { result.sourceLabel }}）"
                )
            }
        }
    }

    fun importTexturePackArchive(uri: Uri, displayName: String?) {
        runBusy("正在导入自定义材质包覆盖贴图...") {
            val result = textureRepo.extractFromArchiveUri(uri, displayName)
            _state.update {
                it.copy(
                    toastMessage = "已导入 ${result.customTextureCount} 张自定义贴图（未覆盖项将自动回退至内置原版材质）"
                )
            }
        }
    }

    fun clearGameTextureCache() {
        viewModelScope.launch(Dispatchers.IO) {
            textureRepo.clearCache()
            _state.update { it.copy(toastMessage = "已清除自定义覆盖材质，恢复默认内置原版贴图") }
        }
    }

    fun updateAppPreferences(transform: (AppPreferences) -> AppPreferences) {
        settingsRepo.update(transform)
    }

    fun resetAppPreferences() {
        settingsRepo.resetToDefaults()
        _state.update { it.copy(toastMessage = "已恢复默认全局设置") }
    }

    fun openAppSettings(fromWorkbench: Boolean) {
        _state.update {
            it.copy(
                screen = AppScreen.APP_SETTINGS,
                appSettingsReturnScreen = if (fromWorkbench && it.sessionHandle > 0) AppScreen.WORKBENCH else AppScreen.HOME,
            )
        }
    }

    fun closeAppSettings() {
        val target = _state.value.appSettingsReturnScreen
        val safeTarget = if (target == AppScreen.WORKBENCH && _state.value.sessionHandle <= 0) AppScreen.HOME else target
        _state.update { it.copy(screen = safeTarget) }
    }

    fun clearRuntimeMapCache() {
        clearTileCacheAndJobs()
        clearSeedBiomeTileCacheAndJobs()
        _state.update {
            it.copy(
                tileRevision = it.tileRevision + 1,
                seedBiomeTileRevision = it.seedBiomeTileRevision + 1,
                toastMessage = "已清空地图与群系瓦片缓存",
            )
        }
    }

    fun buildChunkBaseUrl(
        seed: String,
        dim: Int,
        x: Int,
        z: Int,
        platformOverride: String? = null,
    ): String {
        val dimSlug = when (dim) {
            1 -> "nether"
            2 -> "end"
            else -> "overworld"
        }
        val platform = platformOverride ?: _state.value.appPreferences.chunkBasePlatform
        val cleanSeed = seed.trim().ifBlank { "0" }
        val encodedSeed = runCatching { URLEncoder.encode(cleanSeed, "UTF-8") }.getOrDefault(cleanSeed)
        return "https://www.chunkbase.com/apps/seed-map#seed=$encodedSeed&platform=$platform&dimension=$dimSlug&x=$x&z=$z&zoom=0.5"
    }

    fun showToast(msg: String) = _state.update { it.copy(toastMessage = msg) }
    fun clearToast() = _state.update { it.copy(toastMessage = null) }
    fun clearError() = _state.update { it.copy(errorMessage = null) }
    fun setShowDiagnostics(show: Boolean) = _state.update { it.copy(showDiagnosticsDialog = show) }

    fun addCustomPackage(pkg: String) {
        val trimmed = pkg.trim()
        if (!PathSecurityPolicy.isValidPackageName(trimmed)) {
            _state.update { it.copy(errorMessage = "包名格式无效：$trimmed") }
            return
        }
        _state.update { s ->
            if (trimmed in s.targetPackages) s
            else s.copy(targetPackages = s.targetPackages + trimmed, toastMessage = "已添加包名 $trimmed")
        }
    }

    fun removeCustomPackage(pkg: String) {
        _state.update { s ->
            val next = s.targetPackages.filterNot { it == pkg }
            s.copy(targetPackages = if (next.isEmpty()) PathSecurityPolicy.DEFAULT_PACKAGES else next)
        }
    }

    fun refreshSandboxAndBackups() {
        viewModelScope.launch(Dispatchers.IO) {
            refreshSandboxSync()
        }
    }

    fun createDemoWorld() {
        runBusy("正在生成演示世界 (Bedrock 26.x)...") {
            val wsId = "demo_${UUID.randomUUID().toString().substring(0, 6)}"
            val worldDir = workspaceManager.prepareWorkspaceSlot(wsId)
            NativeWorldBridge.createDemoWorld(worldDir.absolutePath)
            val entry = SandboxWorldEntry(
                workspaceId = wsId,
                worldName = "演示世界 (Bedrock 26.x Demo)",
                sandboxWorldDir = worldDir.absolutePath,
                sourceType = "DEMO",
                lastSyncedMs = System.currentTimeMillis(),
            )
            workspaceManager.saveWorkspaceMeta(entry)
            refreshSandboxSync()
            _state.update { it.copy(toastMessage = "已创建演示世界，可直接点击打开体验") }
        }
    }

    fun connectAndScanRoot() {
        runBusy("正在连接 RootService (SukiSU Nova / KSU / Magisk)...") {
            val pkgs = _state.value.targetPackages
            val diag = rootClient.inspectEnvironment(pkgs).getOrThrow()
            val worlds = rootClient.listMinecraftWorlds(pkgs, 0).getOrThrow()
            _state.update {
                it.copy(
                    rootConnected = diag.granted,
                    rootDiagnostics = diag,
                    rootWorlds = worlds,
                    toastMessage = if (worlds.isEmpty()) {
                        "Root 已连接（${diag.rootManagerHint}），暂未扫描到基岩版存档"
                    } else {
                        "已扫描到 ${worlds.size} 个基岩版存档"
                    },
                )
            }
        }
    }

    fun refreshRootDiagnostics() {
        runBusy("正在检测 SukiSU Nova / Root 环境...") {
            val diag = rootClient.inspectEnvironment(_state.value.targetPackages).getOrThrow()
            _state.update {
                it.copy(
                    rootConnected = diag.granted,
                    rootDiagnostics = diag,
                    showDiagnosticsDialog = true,
                )
            }
        }
    }

    fun pullRootWorldAndOpen(meta: RootWorldMeta) {
        runBusy("正在安全拉取「${meta.worldName}」至应用沙盒...") {
            val running = rootClient.isMinecraftRunning(_state.value.targetPackages).getOrDefault(false)
            if (running) {
                throw IllegalStateException("检测到 Minecraft 正在运行！为防止 LevelDB 损坏，请先彻底关闭游戏再拉取存档。")
            }

            val existing = workspaceManager.listSandboxWorlds().firstOrNull { it.linkedRootPath == meta.fullPath }
            val wsId = existing?.workspaceId ?: "root_${UUID.randomUUID().toString().substring(0, 8)}"
            val destWorldDir = workspaceManager.prepareWorkspaceSlot(wsId)

            val originalMetaJson = rootClient.pullWorldToSandbox(
                sourceWorldDir = meta.fullPath,
                destSandboxDir = destWorldDir.absolutePath,
                allowedSandboxRoot = workspaceManager.workspacesRoot.absolutePath,
            ).getOrThrow()

            val entry = SandboxWorldEntry(
                workspaceId = wsId,
                worldName = meta.worldName,
                sandboxWorldDir = destWorldDir.absolutePath,
                sourceType = "ROOT_SYNC",
                linkedRootPath = meta.fullPath,
                linkedPackage = meta.packageName,
                originalMetaJson = originalMetaJson,
                lastSyncedMs = System.currentTimeMillis(),
            )
            workspaceManager.saveWorkspaceMeta(entry)
            refreshSandboxSync()
            openSandboxWorldInternal(entry)
        }
    }

    fun importMcworld(uri: Uri, displayName: String?) {
        runBusy("正在安全解压并校验 .mcworld...") {
            val entry = workspaceManager.importMcworld(uri, displayName)
            refreshSandboxSync()
            _state.update { it.copy(toastMessage = "已导入「${entry.worldName}」") }
        }
    }

    fun importFolder(treeUri: Uri) {
        runBusy("正在导入存档目录...") {
            val entry = workspaceManager.importFolderTree(treeUri)
            refreshSandboxSync()
            _state.update { it.copy(toastMessage = "已导入目录「${entry.worldName}」") }
        }
    }

    fun exportWorkspaceToMcworld(entry: SandboxWorldEntry, targetUri: Uri) {
        runBusy("正在打包导出 .mcworld...") {
            workspaceManager.exportMcworld(File(entry.sandboxWorldDir), targetUri)
            _state.update { it.copy(toastMessage = "已成功导出 .mcworld，可直接用 Minecraft 打开") }
        }
    }

    fun backupWorkspace(entry: SandboxWorldEntry) {
        runBusy("正在创建存档备份...") {
            val rec = workspaceManager.createBackup(File(entry.sandboxWorldDir), entry.worldName)
            refreshSandboxSync()
            _state.update { it.copy(toastMessage = "备份已创建：${rec.fileName}") }
        }
    }

    fun restoreBackup(record: BackupRecord) {
        runBusy("正在从备份恢复至沙盒...") {
            val entry = workspaceManager.restoreBackupToNewWorkspace(File(record.filePath))
            refreshSandboxSync()
            _state.update { it.copy(toastMessage = "已恢复至沙盒：${entry.worldName}") }
        }
    }

    fun deleteBackup(record: BackupRecord) {
        viewModelScope.launch(Dispatchers.IO) {
            workspaceManager.deleteBackup(File(record.filePath))
            refreshSandboxSync()
            _state.update { it.copy(toastMessage = "已删除备份：${record.fileName}") }
        }
    }

    fun moveWorkspaceToTrash(entry: SandboxWorldEntry) {
        runBusy("正在移入回收站...") {
            if (_state.value.activeWorkspace?.workspaceId == entry.workspaceId) {
                closeWorldInternal()
            }
            workspaceManager.moveWorkspaceToTrash(entry.workspaceId)
            refreshSandboxSync()
            _state.update { it.copy(toastMessage = "已将「${entry.worldName}」移入回收站，可随时还原") }
        }
    }

    fun restoreTrashedWorld(trashed: TrashedWorldEntry) {
        runBusy("正在从回收站还原...") {
            val restored = workspaceManager.restoreFromTrash(trashed.workspaceId)
            refreshSandboxSync()
            _state.update { it.copy(toastMessage = "已还原存档「${restored.worldName}」至本地沙盒") }
        }
    }

    fun permanentlyDeleteTrashedWorld(trashed: TrashedWorldEntry) {
        runBusy("正在彻底删除...") {
            workspaceManager.permanentlyDeleteFromTrash(trashed.workspaceId)
            refreshSandboxSync()
            _state.update { it.copy(toastMessage = "已彻底删除「${trashed.worldName}」") }
        }
    }

    fun emptyTrash() {
        runBusy("正在清空回收站...") {
            workspaceManager.emptyTrash()
            refreshSandboxSync()
            _state.update { it.copy(toastMessage = "回收站已清空") }
        }
    }

    fun openSandboxWorld(entry: SandboxWorldEntry) {
        runBusy("正在建立区块索引并加载世界...") {
            openSandboxWorldInternal(entry)
        }
    }

    private fun openSandboxWorldInternal(entry: SandboxWorldEntry) {
        closeWorldInternal()
        val handle = NativeWorldBridge.openWorld(entry.sandboxWorldDir)
        val summary = NativeWorldBridge.getWorldSummary(handle)
        val players = NativeWorldBridge.listPlayers(handle)
        val localPlayer = players.firstOrNull { it.key == "~local_player" } ?: players.firstOrNull()
        val initDim = localPlayer?.dimension ?: 0
        val camX = localPlayer?.posX ?: summary.spawnX.toFloat()
        val camZ = localPlayer?.posZ ?: summary.spawnZ.toFloat()

        clearTileCacheAndJobs()

        val prefs = _state.value.appPreferences
        val defaultStructureIds = NativeWorldBridge.structureTypes
            .filter { it.dimension == initDim && it.defaultSelected }
            .map { it.id }
            .toSet()

        _state.update {
            it.copy(
                screen = AppScreen.WORKBENCH,
                activeWorkspace = entry,
                sessionHandle = handle,
                worldSummary = summary,
                players = players,
                currentDimension = initDim,
                showChunkGrid = prefs.defaultShowChunkGrid,
                showMarkers = prefs.defaultShowMarkers,
                showSeedBiomes = prefs.defaultShowSeedBiomes,
                showSeedPinsOnMap = prefs.defaultShowSeedLayer,
                cameraX = camX,
                cameraZ = camZ,
                pixelsPerBlock = 3.5f, // Open in crisp authentic 1:1 block = pixel view
                inspectedBlock = null,
                selectedStructurePin = null,
                seedQueryText = summary.seed,
                seedQueryDim = initDim,
                seedQueryCenterX = camX.roundToInt(),
                seedQueryCenterZ = camZ.roundToInt(),
                seedQueryRadius = prefs.defaultSeedScanRadius,
                selectedStructureIds = defaultStructureIds,
                seedResults = emptyList(),
                tileRevision = it.tileRevision + 1,
            )
        }
        reloadMarkers()
        if (prefs.defaultShowSeedLayer && summary.seed.isNotBlank()) {
            refreshViewportSeedLayer(camX.roundToInt(), camZ.roundToInt(), prefs.defaultSeedScanRadius)
        }
    }

    fun closeWorldToHome() {
        viewModelScope.launch(Dispatchers.IO) {
            closeWorldInternal()
            refreshSandboxSync()
            _state.update {
                it.copy(
                    screen = AppScreen.HOME,
                    activeWorkspace = null,
                    worldSummary = null,
                    inspectedBlock = null,
                    selectedStructurePin = null,
                    markers = emptyList(),
                    seedResults = emptyList(),
                )
            }
        }
    }

    private fun closeWorldInternal() {
        clearTileCacheAndJobs()
        val h = _state.value.sessionHandle
        if (h > 0) {
            NativeWorldBridge.closeWorld(h)
        }
        _state.update { it.copy(sessionHandle = -1L) }
    }

    private fun clearTileCacheAndJobs() {
        activeTileJobs.values.forEach { it.cancel() }
        activeTileJobs.clear()
        tileBitmapCache.evictAll()
    }

    private fun clearSeedBiomeTileCacheAndJobs() {
        activeSeedBiomeJobs.values.forEach { it.cancel() }
        activeSeedBiomeJobs.clear()
        seedBiomeTileCache.evictAll()
    }

    fun navigateTo(screen: AppScreen) {
        val h = _state.value.sessionHandle
        if (h <= 0 && screen != AppScreen.HOME && screen != AppScreen.SEED_FINDER && screen != AppScreen.APP_SETTINGS) return
        when (screen) {
            AppScreen.INVENTORY -> openInventoryEditor()
            AppScreen.WORLD_SETTINGS -> openWorldSettingsEditor()
            AppScreen.SEED_FINDER -> openSeedFinder(fromWorkbench = h > 0)
            AppScreen.APP_SETTINGS -> openAppSettings(fromWorkbench = h > 0)
            else -> _state.update { it.copy(screen = screen) }
        }
    }

    fun openSeedFinder(
        fromWorkbench: Boolean,
        modeOverride: SeedMapMode? = null,
        targetDim: Int? = null,
        targetX: Int? = null,
        targetZ: Int? = null,
    ) {
        val s = _state.value
        val dim = targetDim ?: if (fromWorkbench) s.currentDimension else s.seedQueryDim
        val defaultIds = NativeWorldBridge.structureTypes
            .filter { it.dimension == dim && it.defaultSelected }
            .map { it.id }
            .toSet()
        val validCurrentIds = s.selectedStructureIds.filter { id ->
            NativeWorldBridge.structureTypes.any { it.id == id && it.dimension == dim }
        }.toSet()
        val chosenIds = validCurrentIds.ifEmpty { defaultIds }
        val initSeed = when {
            fromWorkbench && !s.worldSummary?.seed.isNullOrBlank() -> s.worldSummary!!.seed
            s.seedQueryText.isNotBlank() -> s.seedQueryText
            else -> ""
        }
        val cx = targetX ?: if (fromWorkbench) s.cameraX.roundToInt() else s.seedQueryCenterX
        val cz = targetZ ?: if (fromWorkbench) s.cameraZ.roundToInt() else s.seedQueryCenterZ
        val chosenMode = modeOverride ?: s.appPreferences.defaultSeedMapMode

        _state.update {
            it.copy(
                screen = AppScreen.SEED_FINDER,
                seedFinderReturnScreen = if (fromWorkbench) AppScreen.WORKBENCH else AppScreen.HOME,
                seedMapMode = chosenMode,
                seedQueryText = initSeed,
                seedQueryDim = dim,
                seedQueryCenterX = cx,
                seedQueryCenterZ = cz,
                selectedStructureIds = chosenIds,
            )
        }
        if (initSeed.isNotBlank()) {
            runSeedStructureSearch(initSeed, dim, cx, cz, s.seedQueryRadius, chosenIds)
        }
    }

    fun setSeedMapMode(mode: SeedMapMode) {
        _state.update { it.copy(seedMapMode = mode) }
    }

    fun closeSeedFinder() {
        val target = _state.value.seedFinderReturnScreen
        val safeTarget = if (target == AppScreen.WORKBENCH && _state.value.sessionHandle <= 0) {
            AppScreen.HOME
        } else {
            target
        }
        _state.update { it.copy(screen = safeTarget) }
    }

    fun runSeedStructureSearch(
        seed: String,
        dim: Int,
        centerX: Int,
        centerZ: Int,
        radius: Int,
        structureIds: Set<String>,
        enableMapOverlay: Boolean = true,
    ) {
        val trimmedSeed = seed.trim()
        if (trimmedSeed.isEmpty()) {
            _state.update { it.copy(errorMessage = "请输入数字种子或文本种子") }
            return
        }
        val effectiveIds = structureIds.ifEmpty {
            NativeWorldBridge.structureTypes.filter { it.dimension == dim }.map { it.id }.toSet()
        }
        val handle = _state.value.sessionHandle
        _state.update {
            it.copy(
                seedQueryText = trimmedSeed,
                seedQueryDim = dim,
                seedQueryCenterX = centerX,
                seedQueryCenterZ = centerZ,
                seedQueryRadius = radius,
                selectedStructureIds = effectiveIds,
                seedSearching = true,
            )
        }
        seedSearchJob?.cancel()
        seedSearchJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                NativeWorldBridge.findStructures(
                    handle = handle,
                    seed = trimmedSeed,
                    dimId = dim,
                    centerX = centerX,
                    centerZ = centerZ,
                    radiusBlocks = radius,
                    structureIds = effectiveIds,
                    maxResults = 400,
                )
            }.onSuccess { list ->
                _state.update {
                    it.copy(
                        seedResults = list,
                        seedSearching = false,
                        showSeedPinsOnMap = if (enableMapOverlay) true else it.showSeedPinsOnMap,
                    )
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                _state.update {
                    it.copy(
                        seedSearching = false,
                        errorMessage = e.message ?: "种子查询失败",
                    )
                }
            }
        }
    }

    /**
     * Real-time ChunkBase-style Seed Map layer refresh for the active world viewport.
     */
    fun refreshViewportSeedLayer(centerX: Int, centerZ: Int, radiusBlocks: Int? = null) {
        val s = _state.value
        val seed = s.worldSummary?.seed?.takeIf { it.isNotBlank() } ?: s.seedQueryText.takeIf { it.isNotBlank() } ?: return
        val dim = s.currentDimension
        val validIds = s.selectedStructureIds.filter { id ->
            NativeWorldBridge.structureTypes.any { it.id == id && it.dimension == dim }
        }.toSet().ifEmpty {
            NativeWorldBridge.structureTypes.filter { it.dimension == dim && it.defaultSelected }.map { it.id }.toSet()
        }
        val radius = (radiusBlocks ?: s.appPreferences.defaultSeedScanRadius).coerceIn(1024, 32768)
        runSeedStructureSearch(seed, dim, centerX, centerZ, radius, validIds, enableMapOverlay = false)
    }

    fun toggleMapSeedStructureFilter(structureId: String) {
        val s = _state.value
        val dim = s.currentDimension
        val currentForDim = s.selectedStructureIds.filter { id ->
            NativeWorldBridge.structureTypes.any { it.id == id && it.dimension == dim }
        }.toSet().ifEmpty {
            NativeWorldBridge.structureTypes.filter { it.dimension == dim && it.defaultSelected }.map { it.id }.toSet()
        }
        val next = if (structureId in currentForDim) currentForDim - structureId else currentForDim + structureId
        _state.update { it.copy(selectedStructureIds = next) }
        if (s.showSeedPinsOnMap) {
            if (next.isEmpty()) {
                _state.update { it.copy(seedResults = emptyList()) }
            } else {
                refreshViewportSeedLayer(s.cameraX.roundToInt(), s.cameraZ.roundToInt())
            }
        }
    }

    fun selectStructurePin(loc: StructureLocation?) {
        _state.update { it.copy(selectedStructurePin = loc) }
    }

    fun jumpToStructureOnMap(loc: StructureLocation) {
        val s = _state.value
        if (s.sessionHandle <= 0) return
        if (loc.dimension != s.currentDimension) {
            clearTileCacheAndJobs()
        }
        _state.update {
            it.copy(
                screen = AppScreen.WORKBENCH,
                currentDimension = loc.dimension,
                cameraX = loc.blockX.toFloat(),
                cameraZ = loc.blockZ.toFloat(),
                pixelsPerBlock = it.pixelsPerBlock.coerceAtLeast(2.5f),
                showSeedPinsOnMap = true,
                selectedStructurePin = loc,
                tileRevision = it.tileRevision + 1,
                toastMessage = "已定位到 ${loc.zhName} (${loc.blockX}, ${loc.blockZ})",
            )
        }
        reloadMarkers()
    }

    fun toggleSeedPinsOnMap(enabled: Boolean) {
        val s = _state.value
        _state.update {
            it.copy(
                showSeedPinsOnMap = enabled,
                selectedStructurePin = if (enabled) it.selectedStructurePin else null,
            )
        }
        if (enabled && s.sessionHandle > 0) {
            refreshViewportSeedLayer(s.cameraX.roundToInt(), s.cameraZ.roundToInt())
        }
    }

    fun setDimension(dim: Int) {
        clearTileCacheAndJobs()
        val defaultIds = NativeWorldBridge.structureTypes
            .filter { it.dimension == dim && it.defaultSelected }
            .map { it.id }
            .toSet()
        _state.update {
            it.copy(
                currentDimension = dim,
                inspectedBlock = null,
                selectedStructurePin = null,
                selectedStructureIds = defaultIds,
                tileRevision = it.tileRevision + 1,
            )
        }
        reloadMarkers()
        if (_state.value.showSeedPinsOnMap) {
            refreshViewportSeedLayer(_state.value.cameraX.roundToInt(), _state.value.cameraZ.roundToInt())
        }
    }

    fun setRenderLayer(layer: RenderLayerUi) {
        clearTileCacheAndJobs()
        _state.update { it.copy(renderLayer = layer, tileRevision = it.tileRevision + 1) }
    }

    fun toggleSlimeChunks(enabled: Boolean) {
        clearTileCacheAndJobs()
        _state.update { it.copy(showSlimeChunks = enabled, tileRevision = it.tileRevision + 1) }
    }

    fun toggleChunkGrid(enabled: Boolean) {
        clearTileCacheAndJobs()
        _state.update { it.copy(showChunkGrid = enabled, tileRevision = it.tileRevision + 1) }
    }

    fun toggleMarkers(enabled: Boolean) {
        _state.update { it.copy(showMarkers = enabled) }
    }

    fun toggleSeedBiomes(enabled: Boolean) {
        clearTileCacheAndJobs()
        _state.update { it.copy(showSeedBiomes = enabled, tileRevision = it.tileRevision + 1) }
    }

    fun updateCamera(x: Float, z: Float, ppb: Float) {
        _state.update {
            it.copy(
                cameraX = x,
                cameraZ = z,
                pixelsPerBlock = ppb.coerceIn(0.35f, 18.0f),
            )
        }
    }

    fun adjustZoom(factor: Float) {
        val cur = _state.value
        updateCamera(cur.cameraX, cur.cameraZ, cur.pixelsPerBlock * factor)
    }

    fun jumpToCoordinate(x: Float, z: Float) {
        _state.update { it.copy(cameraX = x, cameraZ = z) }
        reloadMarkers()
    }

    fun jumpToPlayer() {
        val p = _state.value.players.firstOrNull { it.key == "~local_player" }
            ?: _state.value.players.firstOrNull()
            ?: return
        if (p.dimension != _state.value.currentDimension) {
            clearTileCacheAndJobs()
        }
        _state.update {
            it.copy(
                currentDimension = p.dimension,
                cameraX = p.posX,
                cameraZ = p.posZ,
                tileRevision = it.tileRevision + 1,
            )
        }
        reloadMarkers()
    }

    fun jumpToSpawn() {
        val s = _state.value.worldSummary ?: return
        if (_state.value.currentDimension != 0) {
            clearTileCacheAndJobs()
        }
        _state.update {
            it.copy(
                currentDimension = 0,
                cameraX = s.spawnX.toFloat(),
                cameraZ = s.spawnZ.toFloat(),
                tileRevision = it.tileRevision + 1,
            )
        }
        reloadMarkers()
    }

    /**
     * Authentic 1:1 block-to-pixel close-up + zoomed-out performance downsampling:
     * - LOD 0 (ppb >= 1.875): 128x128 blocks -> 128x128 px (exact 1 block = 1 crisp pixel, no supersampling)
     * - LOD 1 (ppb >= 0.9375): 256x256 blocks -> 128x128 px (stride 2 downsample, fast overview)
     * - LOD 2 (ppb < 0.9375): 512x512 blocks -> 128x128 px (stride 4 downsample, ultra-wide overview)
     */
    fun selectLod(pixelsPerBlock: Float): Int = when {
        pixelsPerBlock >= 1.875f -> 0
        pixelsPerBlock >= 0.9375f -> 1
        else -> 2
    }

    fun blocksPerTile(lod: Int): Int = when (lod) {
        0 -> 128
        1 -> 256
        else -> 512
    }

    fun lodDisplayLabel(lod: Int): String = when (lod) {
        0 -> "原始 1:1 (LOD 0)"
        1 -> "节能概览 (LOD 1)"
        else -> "超广角节能 (LOD 2)"
    }

    private fun tileKey(s: AppUiState, lod: Int, tileX: Int, tileZ: Int): String =
        "${s.sessionHandle}_${s.currentDimension}_${s.renderLayer.id}_${s.showSlimeChunks}_${s.showChunkGrid}_${s.showSeedBiomes}_${lod}_${tileX}_${tileZ}"

    /**
     * Pure side-effect-free lookup for Compose Canvas drawScope.
     * Falls back seamlessly to a cached coarser LOD parent quadrant while the sharper tile loads.
     */
    fun getCachedTileOrFallback(tileX: Int, tileZ: Int, lod: Int): ResolvedTileBitmap? {
        val s = _state.value
        if (s.sessionHandle <= 0) return null

        tileBitmapCache.get(tileKey(s, lod, tileX, tileZ))?.let { exact ->
            return ResolvedTileBitmap(exact, IntOffset.Zero, IntSize(128, 128), isExact = true)
        }

        // Seamless coarser-LOD parent fallback (prevents flashing/disappearing when zooming in!)
        var parentLod = lod + 1
        var shift = 1
        while (parentLod <= 2) {
            val px = Math.floorDiv(tileX, 1 shl shift)
            val pz = Math.floorDiv(tileZ, 1 shl shift)
            val parentBmp = tileBitmapCache.get(tileKey(s, parentLod, px, pz))
            if (parentBmp != null) {
                val subCount = 1 shl shift
                val subSize = (128 / subCount).coerceAtLeast(1)
                val subX = Math.floorMod(tileX, subCount) * subSize
                val subZ = Math.floorMod(tileZ, subCount) * subSize
                return ResolvedTileBitmap(
                    image = parentBmp,
                    srcOffset = IntOffset(subX, subZ),
                    srcSize = IntSize(subSize, subSize),
                    isExact = false,
                )
            }
            parentLod++
            shift++
        }
        return null
    }

    /**
     * Viewport-driven center-out tile scheduler. Cancels off-screen queued jobs immediately and
     * renders only missing visible tiles via a bounded 3-worker pool.
     */
    fun ensureViewportTiles(lod: Int, minTx: Int, maxTx: Int, minTz: Int, maxTz: Int) {
        val s = _state.value
        val handle = s.sessionHandle
        if (handle <= 0) return

        val visibleKeys = HashSet<String>()
        val missing = mutableListOf<Triple<Int, Int, Int>>()
        val centerTx = (minTx + maxTx) / 2
        val centerTz = (minTz + maxTz) / 2

        for (tz in minTz..maxTz) {
            for (tx in minTx..maxTx) {
                val key = tileKey(s, lod, tx, tz)
                visibleKeys.add(key)
                if (tileBitmapCache.get(key) == null && !activeTileJobs.containsKey(key)) {
                    val dist2 = (tx - centerTx) * (tx - centerTx) + (tz - centerTz) * (tz - centerTz)
                    missing.add(Triple(tx, tz, dist2))
                }
            }
        }

        // Cancel any out-of-viewport queued jobs so panning stays instantly responsive
        val it = activeTileJobs.entries.iterator()
        while (it.hasNext()) {
            val (k, job) = it.next()
            if (k !in visibleKeys) {
                job.cancel()
                it.remove()
            }
        }

        // Prioritize tiles closest to viewport center first
        missing.sortBy { it.third }

        val dim = s.currentDimension
        val layerId = s.renderLayer.id
        val slime = s.showSlimeChunks
        val grid = s.showChunkGrid
        val seedBiomes = s.showSeedBiomes

        for ((tx, tz, _) in missing) {
            val key = tileKey(s, lod, tx, tz)
            if (activeTileJobs.containsKey(key)) continue
            val job = viewModelScope.launch(tileRenderDispatcher) {
                try {
                    val pixels = NativeWorldBridge.renderTileLod(
                        handle = handle,
                        tileX = tx,
                        tileZ = tz,
                        lod = lod,
                        dimId = dim,
                        layer = layerId,
                        showSlime = slime,
                        showGrid = grid,
                        showSeedBiomes = seedBiomes,
                    )
                    if (pixels.size == 128 * 128) {
                        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
                        bmp.setPixels(pixels, 0, 128, 0, 0, 128, 128)
                        tileBitmapCache.put(key, bmp.asImageBitmap())
                        _state.update { st -> st.copy(tileRevision = st.tileRevision + 1) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Do not cache failed tiles so subsequent viewport refresh can retry cleanly
                } finally {
                    activeTileJobs.remove(key)
                }
            }
            activeTileJobs[key] = job
        }
    }

    /**
     * Dyadic LOD 0..6 selector for the standalone offline Seed Map biome canvas.
     * Targets ~128-256 screen pixels per tile across close-up to continent-scale zoom levels.
     */
    fun selectSeedBiomeLod(pixelsPerBlock: Float): Int = when {
        pixelsPerBlock >= 1.0f -> 0
        pixelsPerBlock >= 0.5f -> 1
        pixelsPerBlock >= 0.25f -> 2
        pixelsPerBlock >= 0.125f -> 3
        pixelsPerBlock >= 0.0625f -> 4
        pixelsPerBlock >= 0.03125f -> 5
        else -> 6
    }

    fun seedBiomeBlocksPerTile(lod: Int): Int = 128 shl lod.coerceIn(0, 6)

    private fun seedBiomeTileKey(
        seed: String,
        dim: Int,
        showSlime: Boolean,
        showGrid: Boolean,
        lod: Int,
        tileX: Int,
        tileZ: Int,
    ): String {
        val effSlime = showSlime && lod <= 2 && dim == 0
        val effGrid = showGrid && lod <= 1
        return "${seed}_${dim}_${effSlime}_${effGrid}_${lod}_${tileX}_${tileZ}"
    }

    fun getCachedSeedBiomeTileOrFallback(
        seed: String,
        dim: Int,
        showSlime: Boolean,
        showGrid: Boolean,
        tileX: Int,
        tileZ: Int,
        lod: Int,
    ): ResolvedTileBitmap? {
        val clean = seed.trim()
        if (clean.isEmpty()) return null
        seedBiomeTileCache.get(seedBiomeTileKey(clean, dim, showSlime, showGrid, lod, tileX, tileZ))?.let { exact ->
            return ResolvedTileBitmap(exact, IntOffset.Zero, IntSize(128, 128), isExact = true)
        }
        var parentLod = lod + 1
        var shift = 1
        while (parentLod <= 6 && shift <= 4) {
            val px = Math.floorDiv(tileX, 1 shl shift)
            val pz = Math.floorDiv(tileZ, 1 shl shift)
            val parentBmp = seedBiomeTileCache.get(seedBiomeTileKey(clean, dim, showSlime, showGrid, parentLod, px, pz))
            if (parentBmp != null) {
                val subCount = 1 shl shift
                val subSize = (128 / subCount).coerceAtLeast(1)
                val subX = Math.floorMod(tileX, subCount) * subSize
                val subZ = Math.floorMod(tileZ, subCount) * subSize
                return ResolvedTileBitmap(
                    image = parentBmp,
                    srcOffset = IntOffset(subX, subZ),
                    srcSize = IntSize(subSize, subSize),
                    isExact = false,
                )
            }
            parentLod++
            shift++
        }
        return null
    }

    fun ensureSeedBiomeViewportTiles(
        seed: String,
        dim: Int,
        showSlime: Boolean,
        showGrid: Boolean,
        lod: Int,
        minTx: Int,
        maxTx: Int,
        minTz: Int,
        maxTz: Int,
    ) {
        val clean = seed.trim()
        if (clean.isEmpty()) return
        // Safety cap against degenerate huge viewports
        if ((maxTx - minTx + 1).toLong() * (maxTz - minTz + 1).toLong() > 256L) return

        val visibleKeys = HashSet<String>()
        val missing = mutableListOf<Triple<Int, Int, Int>>()
        val centerTx = (minTx + maxTx) / 2
        val centerTz = (minTz + maxTz) / 2

        for (tz in minTz..maxTz) {
            for (tx in minTx..maxTx) {
                val key = seedBiomeTileKey(clean, dim, showSlime, showGrid, lod, tx, tz)
                visibleKeys.add(key)
                if (seedBiomeTileCache.get(key) == null && !activeSeedBiomeJobs.containsKey(key)) {
                    val dist2 = (tx - centerTx) * (tx - centerTx) + (tz - centerTz) * (tz - centerTz)
                    missing.add(Triple(tx, tz, dist2))
                }
            }
        }

        val it = activeSeedBiomeJobs.entries.iterator()
        while (it.hasNext()) {
            val (k, job) = it.next()
            if (k !in visibleKeys) {
                job.cancel()
                it.remove()
            }
        }

        missing.sortBy { it.third }

        for ((tx, tz, _) in missing) {
            val key = seedBiomeTileKey(clean, dim, showSlime, showGrid, lod, tx, tz)
            if (activeSeedBiomeJobs.containsKey(key)) continue
            val job = viewModelScope.launch(tileRenderDispatcher) {
                try {
                    val pixels = NativeWorldBridge.renderSeedBiomeTile(
                        seed = clean,
                        dimId = dim,
                        tileX = tx,
                        tileZ = tz,
                        lod = lod,
                        showSlime = showSlime,
                        showGrid = showGrid,
                    )
                    if (pixels.size == 128 * 128) {
                        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
                        bmp.setPixels(pixels, 0, 128, 0, 0, 128, 128)
                        seedBiomeTileCache.put(key, bmp.asImageBitmap())
                        _state.update { st -> st.copy(seedBiomeTileRevision = st.seedBiomeTileRevision + 1) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Retry on next viewport pass
                } finally {
                    activeSeedBiomeJobs.remove(key)
                }
            }
            activeSeedBiomeJobs[key] = job
        }
    }

    fun inspectWorldBlock(blockX: Int, blockZ: Int) {
        val s = _state.value
        if (s.sessionHandle <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                NativeWorldBridge.inspectBlock(s.sessionHandle, blockX, blockZ, s.currentDimension)
            }.onSuccess { info ->
                _state.update { it.copy(inspectedBlock = info) }
            }
        }
    }

    fun dismissInspectSheet() = _state.update { it.copy(inspectedBlock = null) }

    fun reloadMarkers() {
        val s = _state.value
        if (s.sessionHandle <= 0) return
        val centerCx = floor(s.cameraX / 16f).toInt()
        val centerCz = floor(s.cameraZ / 16f).toInt()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                NativeWorldBridge.listMarkers(
                    s.sessionHandle,
                    s.currentDimension,
                    centerCx - 12,
                    centerCx + 12,
                    centerCz - 12,
                    centerCz + 12,
                )
            }.onSuccess { list ->
                _state.update { it.copy(markers = list) }
            }
        }
    }

    fun teleportLocalPlayerTo(x: Int, y: Int, z: Int, dim: Int) {
        val h = _state.value.sessionHandle
        if (h <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val prof = NativeWorldBridge.getPlayerProfile(h, "~local_player")
                val updated = prof.copy(
                    posX = x + 0.5f,
                    posY = (y + 2).toFloat(),
                    posZ = z + 0.5f,
                    dimension = dim,
                )
                NativeWorldBridge.updatePlayerProfile(h, updated)
                refreshSessionSummarySync(h)
            }.onSuccess {
                reloadMarkers()
                _state.update { it.copy(toastMessage = "已将本地玩家传送至 ($x, ${y + 2}, $z)") }
            }.onFailure { e ->
                _state.update { it.copy(errorMessage = e.message ?: "传送失败") }
            }
        }
    }

    fun pruneChunk(cx: Int, cz: Int, dim: Int) {
        val h = _state.value.sessionHandle
        if (h <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val deleted = NativeWorldBridge.pruneChunk(h, cx, cz, dim)
                clearTileCacheAndJobs()
                refreshSessionSummarySync(h)
                deleted
            }.onSuccess { deleted ->
                _state.update {
                    it.copy(
                        inspectedBlock = null,
                        tileRevision = it.tileRevision + 1,
                        toastMessage = "已标记裁剪区块 ($cx, $cz)（删除 $deleted 个键），保存后生效",
                    )
                }
                reloadMarkers()
            }.onFailure { e ->
                _state.update { it.copy(errorMessage = e.message) }
            }
        }
    }

    fun deleteActor(actorHex: String, cx: Int, cz: Int, dim: Int) {
        val h = _state.value.sessionHandle
        if (h <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                NativeWorldBridge.deleteActor(h, actorHex, cx, cz, dim)
                refreshSessionSummarySync(h)
            }.onSuccess {
                _state.value.inspectedBlock?.let { b ->
                    inspectWorldBlock(b.blockX, b.blockZ)
                }
                reloadMarkers()
                _state.update { it.copy(toastMessage = "已删除实体（可撤销）") }
            }.onFailure { e ->
                _state.update { it.copy(errorMessage = e.message) }
            }
        }
    }

    fun undo() {
        val h = _state.value.sessionHandle
        if (h <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            if (NativeWorldBridge.undo(h)) {
                clearTileCacheAndJobs()
                refreshSessionSummarySync(h)
                _state.update { it.copy(tileRevision = it.tileRevision + 1, toastMessage = "已撤销上一步修改") }
                reloadMarkers()
            }
        }
    }

    fun redo() {
        val h = _state.value.sessionHandle
        if (h <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            if (NativeWorldBridge.redo(h)) {
                clearTileCacheAndJobs()
                refreshSessionSummarySync(h)
                _state.update { it.copy(tileRevision = it.tileRevision + 1, toastMessage = "已重做修改") }
                reloadMarkers()
            }
        }
    }

    fun openInventoryEditor(playerKey: String? = null) {
        val h = _state.value.sessionHandle
        if (h <= 0) return
        runBusy("正在加载玩家物品栏...") {
            val cached = _state.value.players
            val players = if (playerKey != null && cached.isNotEmpty()) cached else NativeWorldBridge.listPlayers(h)
            val chosenKey = playerKey
                ?: players.firstOrNull { it.key == "~local_player" }?.key
                ?: players.firstOrNull()?.key
                ?: throw IllegalStateException("该存档中未找到玩家数据")
            val profile = NativeWorldBridge.getPlayerProfile(h, chosenKey)
            _state.update {
                it.copy(
                    players = players,
                    selectedPlayer = profile,
                    screen = AppScreen.INVENTORY,
                )
            }
        }
    }

    fun savePlayerProfileEdit(updated: PlayerProfile) {
        val h = _state.value.sessionHandle
        if (h <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                NativeWorldBridge.updatePlayerProfile(h, updated)
                refreshSessionSummarySync(h)
            }.onSuccess {
                _state.update {
                    it.copy(
                        selectedPlayer = updated,
                        toastMessage = "玩家数据已更新至草稿（点击顶部保存以写入磁盘）",
                    )
                }
                reloadMarkers()
            }.onFailure { e ->
                _state.update { it.copy(errorMessage = e.message) }
            }
        }
    }

    fun openWorldSettingsEditor() {
        val h = _state.value.sessionHandle
        if (h <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { NativeWorldBridge.getWorldSettings(h) }
                .onSuccess { ws ->
                    _state.update { it.copy(worldSettings = ws, screen = AppScreen.WORLD_SETTINGS) }
                }
                .onFailure { e -> _state.update { it.copy(errorMessage = e.message) } }
        }
    }

    fun saveWorldSettingsEdit(updated: WorldSettings) {
        val h = _state.value.sessionHandle
        if (h <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                NativeWorldBridge.updateWorldSettings(h, updated)
                refreshSessionSummarySync(h)
            }.onSuccess {
                _state.update {
                    it.copy(
                        worldSettings = updated,
                        toastMessage = "世界设置已更新至草稿",
                    )
                }
            }.onFailure { e -> _state.update { it.copy(errorMessage = e.message) } }
        }
    }

    fun openNbtTree(kind: String, id: String, title: String) {
        val h = _state.value.sessionHandle
        if (h <= 0) return
        runBusy("正在解析 NBT 树...") {
            val tree = NativeWorldBridge.getNbtTree(h, kind, id)
            _state.update {
                it.copy(
                    nbtTarget = NbtTarget(kind, id, title),
                    nbtTree = tree,
                    screen = AppScreen.NBT_TREE,
                )
            }
        }
    }

    fun mutateNbtNode(
        path: List<String>,
        op: String,
        tagType: String = "",
        value: String = "",
        elemType: String = "",
    ) {
        val s = _state.value
        val target = s.nbtTarget ?: return
        if (s.sessionHandle <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                NativeWorldBridge.mutateNbtNode(
                    s.sessionHandle,
                    target.kind,
                    target.id,
                    path,
                    op,
                    tagType,
                    value,
                    elemType,
                )
                val updatedTree = NativeWorldBridge.getNbtTree(s.sessionHandle, target.kind, target.id)
                refreshSessionSummarySync(s.sessionHandle)
                updatedTree
            }.onSuccess { tree ->
                _state.update { it.copy(nbtTree = tree, toastMessage = "NBT 节点已更新") }
            }.onFailure { e ->
                _state.update { it.copy(errorMessage = e.message ?: "NBT 修改失败") }
            }
        }
    }

    fun saveToSandbox(onDone: (() -> Unit)? = null) {
        val h = _state.value.sessionHandle
        val ws = _state.value.activeWorkspace ?: return
        if (h <= 0) return
        runBusy("正在原子提交修改到沙盒存档...") {
            NativeWorldBridge.saveWorld(h)
            clearTileCacheAndJobs()
            refreshSessionSummarySync(h)
            val newName = _state.value.worldSummary?.levelName ?: ws.worldName
            val updatedWs = ws.copy(worldName = newName, lastSyncedMs = System.currentTimeMillis())
            workspaceManager.saveWorkspaceMeta(updatedWs)
            _state.update {
                it.copy(
                    activeWorkspace = updatedWs,
                    tileRevision = it.tileRevision + 1,
                    toastMessage = "已安全保存至本地沙盒",
                )
            }
            if (onDone != null) {
                withContext(Dispatchers.Main) { onDone() }
            }
        }
    }

    fun pushActiveWorkspaceToGameViaRoot() {
        val s = _state.value
        val ws = s.activeWorkspace ?: return
        val targetPath = ws.linkedRootPath ?: return
        if (s.sessionHandle <= 0) return

        runBusy("正在校验、自动备份并安全回写至游戏目录...") {
            NativeWorldBridge.saveWorld(s.sessionHandle)
            refreshSessionSummarySync(s.sessionHandle)

            if (s.appPreferences.strictMinecraftRunningCheck) {
                val running = rootClient.isMinecraftRunning(s.targetPackages).getOrDefault(false)
                if (running) {
                    throw IllegalStateException("检测到 Minecraft 仍在运行！请先彻底关闭游戏后再执行安全回写。")
                }
            }

            if (s.appPreferences.autoBackupBeforeRootPush) {
                val backupTemp = File(
                    workspaceManager.workspacesRoot,
                    ".prewrite_bak_${UUID.randomUUID().toString().substring(0, 6)}",
                )
                try {
                    rootClient.pullWorldToSandbox(
                        sourceWorldDir = targetPath,
                        destSandboxDir = backupTemp.absolutePath,
                        allowedSandboxRoot = workspaceManager.workspacesRoot.absolutePath,
                    ).getOrThrow()
                    workspaceManager.createBackup(backupTemp, "${ws.worldName}_auto")
                } finally {
                    backupTemp.deleteRecursively()
                }
            }

            rootClient.pushWorldFromSandbox(
                sourceSandboxDir = ws.sandboxWorldDir,
                targetWorldDir = targetPath,
                allowedSandboxRoot = workspaceManager.workspacesRoot.absolutePath,
                originalMetadataJson = ws.originalMetaJson.orEmpty(),
            ).getOrThrow()

            refreshSandboxSync()
            _state.update {
                it.copy(toastMessage = "已自动备份并安全原子回写至游戏存档（属主与 SELinux 上下文已还原）")
            }
        }
    }

    private fun refreshSessionSummarySync(handle: Long) {
        val summary = NativeWorldBridge.getWorldSummary(handle)
        val players = NativeWorldBridge.listPlayers(handle)
        _state.update { it.copy(worldSummary = summary, players = players) }
    }

    private fun refreshSandboxSync() {
        val worlds = workspaceManager.listSandboxWorlds()
        val backups = workspaceManager.listBackups()
        val trashed = workspaceManager.listTrashedWorlds()
        _state.update {
            it.copy(
                sandboxWorlds = worlds,
                backups = backups,
                trashedWorlds = trashed,
            )
        }
    }

    private fun runBusy(label: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(busyMessage = label, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (t: Throwable) {
                _state.update { it.copy(errorMessage = t.message ?: t.javaClass.simpleName) }
            } finally {
                _state.update { it.copy(busyMessage = null) }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        clearSeedBiomeTileCacheAndJobs()
        closeWorldInternal()
        rootClient.disconnect()
    }
}
