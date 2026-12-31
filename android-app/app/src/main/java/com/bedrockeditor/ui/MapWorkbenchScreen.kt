package com.bedrockeditor.ui

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backpack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bedrockeditor.bridge.BlockInspect
import com.bedrockeditor.bridge.NativeWorldBridge
import com.bedrockeditor.bridge.StructureLocation
import com.bedrockeditor.storage.SandboxWorldEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

private data class PendingCaptureRequest(
    val enterPasteAfter: Boolean,
    val cutSource: Boolean,
)

private enum class CanvasGestureKind {
    UNDECIDED,
    PAN_ZOOM,
    BOX_CREATE,
    BOX_RESIZE,
    PASTE_DRAG,
}

private enum class ResizeCorner {
    NW, NE, SW, SE
}

private fun dimDisplayName(dim: Int): String = when (dim) {
    1 -> "下界"
    2 -> "末地"
    else -> "主世界"
}

private fun movePasteAnchor(
    p: PastePlacementState,
    newAnchorBlockX: Int,
    newAnchorBlockZ: Int,
): PastePlacementState {
    val cx = Math.floorDiv(newAnchorBlockX, 16)
    val cz = Math.floorDiv(newAnchorBlockZ, 16)
    val ox = if (p.alignToChunk) 0 else Math.floorMod(newAnchorBlockX, 16)
    val oz = if (p.alignToChunk) 0 else Math.floorMod(newAnchorBlockZ, 16)
    return p.copy(
        targetChunkX = cx,
        targetChunkZ = cz,
        blockOffsetX = ox,
        blockOffsetZ = oz,
    )
}

/**
 * Material 3 MCBEdit top-down map workbench with:
 * - Exclusive 360dp-safe WorkbenchMode state machine (Browse / ChunkSelect / PastePlace)
 * - Vector-crisp 16×16 chunk grid drawn directly on Canvas (0ms toggle, zero tile-cache eviction)
 * - Centroid-anchored pinch-zoom, debounced marker reload on pan, and unified gesture arbitration
 * - Live green/blue/amber 2D paste footprint preview, cross-world Building Stash sheet, & 3D Free-Crop entry
 * - Full hierarchical Android Back button/gesture interception
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MapWorkbenchScreen(
    state: AppUiState,
    vm: EditorViewModel,
    onExportMcworld: (SandboxWorldEntry) -> Unit,
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var showJumpDialog by remember { mutableStateOf(false) }
    var showPushConfirm by remember { mutableStateOf(false) }
    var showExitUnsavedDialog by remember { mutableStateOf(false) }
    var pendingPruneChunk by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var pendingCapture by remember { mutableStateOf<PendingCaptureRequest?>(null) }
    var showLayerPanel by remember { mutableStateOf(false) }

    val dimStructures = remember(state.currentDimension) {
        NativeWorldBridge.structureTypes.filter { it.dimension == state.currentDimension }
    }
    val dimSeedCount = remember(state.seedResults, state.currentDimension) {
        state.seedResults.count { it.dimension == state.currentDimension }
    }

    val attemptLeaveWorkbench = {
        val dirty = state.worldSummary?.dirtyChanges ?: 0
        if (dirty > 0) {
            showExitUnsavedDialog = true
        } else {
            vm.closeWorldToHome()
        }
    }

    // Hierarchical system Back interception: drawer -> stash -> dialogs -> pins/sheets -> transfer modes -> unsaved guard -> Home
    BackHandler {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            state.showStashSheet -> vm.setShowStashSheet(false)
            pendingCapture != null -> pendingCapture = null
            showJumpDialog -> showJumpDialog = false
            showPushConfirm -> showPushConfirm = false
            pendingPruneChunk != null -> pendingPruneChunk = null
            showExitUnsavedDialog -> showExitUnsavedDialog = false
            state.selectedStructurePin != null -> vm.selectStructurePin(null)
            state.inspectedBlock != null -> vm.dismissInspectSheet()
            state.workbenchMode == WorkbenchMode.PastePlace -> vm.setWorkbenchMode(WorkbenchMode.Browse)
            state.workbenchMode == WorkbenchMode.ChunkSelect -> {
                if (state.chunkSelection != null) {
                    vm.setChunkSelection(null)
                } else {
                    vm.setWorkbenchMode(WorkbenchMode.Browse)
                }
            }
            showLayerPanel -> showLayerPanel = false
            else -> attemptLeaveWorkbench()
        }
    }

    val currentLod = vm.selectLod(state.pixelsPerBlock)

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.width(308.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        state.worldSummary?.levelName ?: "基岩版世界",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "版本 ${state.worldSummary?.lastOpenedVersion ?: "-"} · 种子 ${state.worldSummary?.seed ?: "-"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider()

                    Text("视图图层", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RenderLayerUi.entries.forEach { layer ->
                            FilterChip(
                                selected = state.renderLayer == layer,
                                onClick = { vm.setRenderLayer(layer) },
                                label = { Text(layer.label) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("史莱姆区块（基岩算法）", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = state.showSlimeChunks, onCheckedChange = { vm.toggleSlimeChunks(it) })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("区块网格线（矢量绘制）", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = state.showChunkGrid, onCheckedChange = { vm.toggleChunkGrid(it) })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("实体与容器图钉", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = state.showMarkers, onCheckedChange = { vm.toggleMarkers(it) })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("未探索区域种子群系底图", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = state.showSeedBiomes, onCheckedChange = { vm.toggleSeedBiomes(it) })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "种子遗迹图层 ($dimSeedCount)",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Switch(checked = state.showSeedPinsOnMap, onCheckedChange = { vm.toggleSeedPinsOnMap(it) })
                    }

                    HorizontalDivider()
                    Text("建筑搬家与跨存档迁移", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.CropFree, contentDescription = null) },
                        label = { Text("框选区块 / 3D 自由裁剪搬家") },
                        selected = state.workbenchMode == WorkbenchMode.ChunkSelect,
                        onClick = {
                            scope.launch { drawerState.close() }
                            vm.setWorkbenchMode(WorkbenchMode.ChunkSelect)
                        },
                    )
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.ViewInAr, contentDescription = null) },
                        label = { Text("跨存档建筑搬家库 (${state.buildingStash.size})") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            vm.setShowStashSheet(true)
                        },
                    )

                    HorizontalDivider()
                    Text("存档编辑器与查询", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Explore, contentDescription = null) },
                        label = { Text("离线种子地图（全图群系）") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            vm.openSeedFinder(fromWorkbench = true)
                        },
                    )
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Backpack, contentDescription = null) },
                        label = { Text("玩家与物品栏编辑器 (${state.players.size} 人)") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            vm.openInventoryEditor()
                        },
                    )
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("世界设置 (level.dat)") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            vm.openWorldSettingsEditor()
                        },
                    )
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.AccountTree, contentDescription = null) },
                        label = { Text("世界 NBT 树 (level.dat)") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            vm.openNbtTree("level_dat", "", "level.dat")
                        },
                    )
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.AccountTree, contentDescription = null) },
                        label = { Text("本地玩家 NBT 树") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            vm.openNbtTree("player", "~local_player", "~local_player")
                        },
                    )

                    HorizontalDivider()
                    Text("保存、同步与设置", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    state.activeWorkspace?.let { ws ->
                        if (ws.linkedRootPath != null) {
                            NavigationDrawerItem(
                                icon = { Icon(Icons.Default.CloudUpload, contentDescription = null) },
                                label = { Text("安全写回游戏存档 (Root)") },
                                selected = false,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    showPushConfirm = true
                                },
                            )
                        }
                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Share, contentDescription = null) },
                            label = { Text("导出为 .mcworld") },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                onExportMcworld(ws)
                            },
                        )
                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Backup, contentDescription = null) },
                            label = { Text("立即创建备份") },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                vm.backupWorkspace(ws)
                            },
                        )
                    }
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Tune, contentDescription = null) },
                        label = { Text("应用全局设置") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            vm.openAppSettings(fromWorkbench = true)
                        },
                    )
                }
            }
        },
    ) {
        Scaffold(
            topBar = {
                WorkbenchContextualTopBar(
                    state = state,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onUndo = { vm.undo() },
                    onRedo = { vm.redo() },
                    onSave = { vm.saveToSandbox() },
                    onLeaveWorkbench = attemptLeaveWorkbench,
                    onExitTransferMode = { vm.setWorkbenchMode(WorkbenchMode.Browse) },
                    onSwitchToChunkSelect = { vm.setWorkbenchMode(WorkbenchMode.ChunkSelect) },
                    onClearSelection = { vm.setChunkSelection(null) },
                    onOpenStash = { vm.setShowStashSheet(true) },
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                TopDownMapCanvas(
                    state = state,
                    vm = vm,
                    onDismissBrowsePanels = {
                        if (showLayerPanel) showLayerPanel = false
                    },
                )

                // Top-Start Mode-Separated Floating HUD (strictly bounded away from Top-End zoom cluster)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 10.dp, top = 10.dp, end = 80.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when (state.workbenchMode) {
                        WorkbenchMode.Browse -> {
                            CompactDimensionCapsule(
                                currentDimension = state.currentDimension,
                                onSelectDimension = { vm.setDimension(it) },
                            )

                            // Single compact collapsible Layer & Seed Filter trigger
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (showLayerPanel) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f)
                                    } else {
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
                                    },
                                    tonalElevation = 4.dp,
                                    shadowElevation = 2.dp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(18.dp))
                                        .clickable { showLayerPanel = !showLayerPanel },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        if (state.seedSearching && state.showSeedPinsOnMap) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(13.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            Icon(
                                                Icons.Default.Layers,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp),
                                                tint = if (showLayerPanel) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                },
                                            )
                                        }
                                        Text(
                                            text = if (state.showSeedPinsOnMap) {
                                                "图层 · 遗迹($dimSeedCount)"
                                            } else {
                                                "图层与网格"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = showLayerPanel,
                                enter = expandVertically(),
                                exit = shrinkVertically(),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                        tonalElevation = 5.dp,
                                    ) {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            item {
                                                FilterChip(
                                                    selected = state.showSeedPinsOnMap,
                                                    onClick = { vm.toggleSeedPinsOnMap(!state.showSeedPinsOnMap) },
                                                    leadingIcon = {
                                                        Icon(Icons.Default.Explore, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    },
                                                    label = { Text("遗迹", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                                )
                                            }
                                            item {
                                                FilterChip(
                                                    selected = state.showSeedBiomes,
                                                    onClick = { vm.toggleSeedBiomes(!state.showSeedBiomes) },
                                                    leadingIcon = {
                                                        Icon(Icons.Default.Terrain, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    },
                                                    label = { Text("群系", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                                )
                                            }
                                            item {
                                                FilterChip(
                                                    selected = state.showChunkGrid,
                                                    onClick = { vm.toggleChunkGrid(!state.showChunkGrid) },
                                                    leadingIcon = {
                                                        Icon(Icons.Default.GridOn, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    },
                                                    label = { Text("网格", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                                )
                                            }
                                            item {
                                                FilterChip(
                                                    selected = state.showSlimeChunks,
                                                    onClick = { vm.toggleSlimeChunks(!state.showSlimeChunks) },
                                                    label = { Text("史莱姆", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                                )
                                            }
                                        }
                                    }

                                    if (state.showSeedPinsOnMap) {
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                                            tonalElevation = 4.dp,
                                        ) {
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                items(dimStructures, key = { it.id }) { st ->
                                                    val active = st.id in state.selectedStructureIds
                                                    FilterChip(
                                                        selected = active,
                                                        onClick = { vm.toggleMapSeedStructureFilter(st.id) },
                                                        leadingIcon = {
                                                            StructurePixelIcon(
                                                                structureId = st.id,
                                                                sprite = vm.getStructureTexture(st.id),
                                                                colorHex = st.colorHex,
                                                                size = 20.dp,
                                                                active = active,
                                                            )
                                                        },
                                                        label = { Text(st.zhName, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        WorkbenchMode.ChunkSelect -> {
                            SelectToolSegmentedCapsule(
                                activeTool = state.selectGestureTool,
                                onSelectTool = { vm.setSelectGestureTool(it) },
                            )
                            CompactDimensionCapsule(
                                currentDimension = state.currentDimension,
                                onSelectDimension = {
                                    vm.setChunkSelection(null)
                                    vm.setDimension(it)
                                },
                            )
                        }

                        WorkbenchMode.PastePlace -> {
                            val placement = state.pastePlacement
                            CompactDimensionCapsule(
                                currentDimension = state.currentDimension,
                                onSelectDimension = { vm.setDimension(it) },
                            )
                            if (placement != null) {
                                val dimMismatch = placement.clip.sourceDim != state.currentDimension
                                val isCrossWorld = placement.clip.sourceWorldDir != state.activeWorkspace?.sandboxWorldDir
                                val bannerBg = when {
                                    dimMismatch -> Color(0xFFFFB300).copy(alpha = 0.22f)
                                    placement.cutSource -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f)
                                    isCrossWorld -> Color(0xFF29B6F6).copy(alpha = 0.22f)
                                    else -> Color(0xFF4CAF50).copy(alpha = 0.20f)
                                }
                                val bannerFg = when {
                                    dimMismatch -> Color(0xFFFFCA28)
                                    placement.cutSource -> MaterialTheme.colorScheme.onErrorContainer
                                    isCrossWorld -> Color(0xFF81D4FA)
                                    else -> Color(0xFF81C784)
                                }
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                    border = BorderStroke(1.dp, bannerFg.copy(alpha = 0.7f)),
                                    tonalElevation = 4.dp,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .background(bannerBg)
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        if (dimMismatch || placement.cutSource) {
                                            Icon(
                                                Icons.Default.Warning,
                                                contentDescription = null,
                                                tint = bannerFg,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                        Text(
                                            text = when {
                                                dimMismatch -> "跨维度：源 ${dimDisplayName(placement.clip.sourceDim)} → ${dimDisplayName(state.currentDimension)}"
                                                placement.cutSource -> "剪切模式：确认粘贴后将清空原址区块"
                                                isCrossWorld -> "跨存档摆放 · 点击或拖动蓝框定位"
                                                else -> "点击或拖动绿框定位 · 双指缩放地图"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Top-End Compact LOD Badge + Zoom & Map Utilities (max ~62dp wide -> zero collision on 360dp!)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
                        tonalElevation = 4.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Default.Layers,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                vm.lodDisplayLabel(currentLod),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                    FilledTonalIconButton(onClick = { vm.adjustZoom(1.45f) }) {
                        Icon(Icons.Default.Add, contentDescription = "放大 1:1 像素视角")
                    }
                    FilledTonalIconButton(onClick = { vm.adjustZoom(0.68f) }) {
                        Icon(Icons.Default.Remove, contentDescription = "缩小节能概览")
                    }
                    if (state.workbenchMode == WorkbenchMode.Browse) {
                        FilledTonalIconButton(onClick = { showJumpDialog = true }) {
                            Icon(Icons.Default.LocationOn, contentDescription = "跳转坐标")
                        }
                    } else if (state.workbenchMode == WorkbenchMode.PastePlace) {
                        state.pastePlacement?.let { p ->
                            FilledTonalIconButton(
                                onClick = {
                                    vm.jumpToCoordinate(
                                        p.anchorBlockX + p.crop.sizeX / 2f,
                                        p.anchorBlockZ + p.crop.sizeZ / 2f,
                                    )
                                },
                            ) {
                                Icon(Icons.Default.CenterFocusStrong, contentDescription = "居中到粘贴框")
                            }
                        }
                    }
                }

                // Bottom Mode-Exclusive HUD Area (zero overlap between modes or pin cards)
                when (state.workbenchMode) {
                    WorkbenchMode.Browse -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.End,
                        ) {
                            state.selectedStructurePin?.let { pin ->
                                StructurePinPopupCard(
                                    loc = pin,
                                    sprite = vm.getStructureTexture(pin.structureId),
                                    hasOpenWorld = true,
                                    onDismiss = { vm.selectStructurePin(null) },
                                    onCopyTp = {
                                        val cmd = "/tp @s ${pin.blockX} ${pin.suggestedY} ${pin.blockZ}"
                                        clipboard.setText(AnnotatedString(cmd))
                                        vm.showToast("已复制指令：$cmd")
                                    },
                                    onJumpWorldMap = null,
                                    onTeleportPlayer = {
                                        vm.teleportLocalPlayerTo(pin.blockX, pin.suggestedY, pin.blockZ, pin.dimension)
                                    },
                                )
                            }

                            if (state.activeWorkspace?.linkedRootPath != null) {
                                ExtendedFloatingActionButton(
                                    onClick = { showPushConfirm = true },
                                    icon = { Icon(Icons.Default.CloudUpload, contentDescription = null) },
                                    text = { Text("安全回写游戏") },
                                )
                            }

                            BrowseBottomDock(
                                stashCount = state.buildingStash.size,
                                onStartChunkTransfer = { vm.setWorkbenchMode(WorkbenchMode.ChunkSelect) },
                                onOpenStash = { vm.setShowStashSheet(true) },
                                onOpenSeedFinder = { vm.openSeedFinder(fromWorkbench = true) },
                                onOpenInventory = { vm.openInventoryEditor() },
                                onJumpToPlayer = { vm.jumpToPlayer() },
                            )
                        }
                    }

                    WorkbenchMode.ChunkSelect -> {
                        ChunkSelectBottomDock(
                            selection = state.chunkSelection,
                            stashCount = state.buildingStash.size,
                            onOpenStash = { vm.setShowStashSheet(true) },
                            onPreview3d = { vm.openVoxelPreviewForSelection() },
                            onCopyToStash = {
                                pendingCapture = PendingCaptureRequest(enterPasteAfter = false, cutSource = false)
                            },
                            onCopyAndPaste = {
                                pendingCapture = PendingCaptureRequest(enterPasteAfter = true, cutSource = false)
                            },
                            onCutAndMove = {
                                pendingCapture = PendingCaptureRequest(enterPasteAfter = true, cutSource = true)
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth(),
                        )
                    }

                    WorkbenchMode.PastePlace -> {
                        state.pastePlacement?.let { placement ->
                            PastePlaceBottomDock(
                                placement = placement,
                                onNudgeXZ = { dx, dz ->
                                    vm.updatePastePlacement { cur ->
                                        movePasteAnchor(cur, cur.anchorBlockX + dx, cur.anchorBlockZ + dz)
                                    }
                                },
                                onAdjustY = { dy ->
                                    vm.updatePastePlacement { cur ->
                                        cur.copy(yOffset = if (dy == 0) 0 else (cur.yOffset + dy).coerceIn(-256, 256))
                                    }
                                },
                                onToggleIgnoreAir = {
                                    vm.updatePastePlacement { it.copy(ignoreAir = !it.ignoreAir) }
                                },
                                onToggleCopyBiomes = {
                                    vm.updatePastePlacement { it.copy(copyBiomes = !it.copyBiomes) }
                                },
                                onToggleIncludeEntities = {
                                    vm.updatePastePlacement { it.copy(includeEntities = !it.includeEntities) }
                                },
                                onToggleAlignToChunk = {
                                    vm.updatePastePlacement { cur ->
                                        val nextAlign = !cur.alignToChunk
                                        if (nextAlign) {
                                            cur.copy(alignToChunk = true, blockOffsetX = 0, blockOffsetZ = 0)
                                        } else {
                                            cur.copy(alignToChunk = false)
                                        }
                                    }
                                },
                                onOpen3dCrop = {
                                    vm.openVoxelPreviewForClip(placement.clip, fromPasteMode = true)
                                },
                                onConfirmPaste = { vm.executePastePlacement() },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }

    // Cross-World Building Stash Sheet
    if (state.showStashSheet) {
        BuildingStashSheet(
            clips = state.buildingStash,
            hasOpenWorld = state.sessionHandle > 0,
            onDismiss = { vm.setShowStashSheet(false) },
            onPlaceOnMap = { clip -> vm.startPasteFromClip(clip) },
            onPreview3d = { clip -> vm.openVoxelPreviewForClip(clip, fromPasteMode = false) },
            onDelete = { clip -> vm.deleteStashClip(clip) },
        )
    }

    // Bottom Block / Chunk Inspector Sheet (Browse mode)
    state.inspectedBlock?.let { info ->
        ModalBottomSheet(onDismissRequest = { vm.dismissInspectSheet() }) {
            BlockInspectSheetContent(
                info = info,
                showDangerWarnings = state.appPreferences.showDangerWarnings,
                onTeleportHere = {
                    vm.teleportLocalPlayerTo(info.blockX, info.surfaceY, info.blockZ, info.dimension)
                },
                onOpenNbt = { kind, id, title ->
                    vm.dismissInspectSheet()
                    vm.openNbtTree(kind, id, title)
                },
                onDeleteActor = { actorHex ->
                    vm.deleteActor(actorHex, info.chunkX, info.chunkZ, info.dimension)
                },
                onRequestPruneChunk = {
                    pendingPruneChunk = info.chunkX to info.chunkZ
                },
            )
        }
    }

    // Capture Selection Name & Cut Confirmation Dialog
    pendingCapture?.let { req ->
        val sel = state.chunkSelection?.normalized()
        if (sel == null) {
            pendingCapture = null
        } else {
            val defaultName = "${state.worldSummary?.levelName ?: "建筑"}_${sel.widthChunks}x${sel.depthChunks}"
            var nameInput by remember(req, sel) { mutableStateOf(defaultName) }
            AlertDialog(
                onDismissRequest = { pendingCapture = null },
                title = {
                    Text(
                        when {
                            req.cutSource -> "确认剪切搬走选区"
                            req.enterPasteAfter -> "复制并粘贴选区"
                            else -> "保存选区到搬家库"
                        }
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "选区范围：区块 (${sel.minChunkX}, ${sel.minChunkZ}) → (${sel.maxChunkX}, ${sel.maxChunkZ})，共 ${sel.widthChunks}×${sel.depthChunks} 区块（${sel.widthBlocks}×${sel.depthBlocks} 格）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (req.cutSource) {
                            DangerWarningBanner(
                                title = "剪切搬运说明",
                                message = "将先无损备份选区到跨存档搬家库，随后进入粘贴摆放模式；当您点击「确认粘贴」后，原址区块将被清空（支持顶部撤销，保存前不改写原盘）。",
                                severity = CautionSeverity.MEDIUM,
                            )
                        }
                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            label = { Text("建筑/选区名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    Button(
                        colors = if (req.cutSource) {
                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        onClick = {
                            val captured = req
                            pendingCapture = null
                            vm.captureSelectionToStash(
                                name = nameInput,
                                enterPasteAfter = captured.enterPasteAfter,
                                cutSourceFlag = captured.cutSource,
                            )
                        },
                    ) {
                        Text(
                            when {
                                req.cutSource -> "剪切并去摆放"
                                req.enterPasteAfter -> "复制并去摆放"
                                else -> "存入搬家库"
                            }
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingCapture = null }) { Text("取消") }
                },
            )
        }
    }

    if (showExitUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showExitUnsavedDialog = false },
            title = { Text("有未保存的修改") },
            text = {
                Text("当前存档有 ${state.worldSummary?.dirtyChanges ?: 0} 处尚未写入沙盒的更改。是否先保存到沙盒再返回存档列表？")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showExitUnsavedDialog = false
                        vm.saveToSandbox { vm.closeWorldToHome() }
                    },
                ) { Text("保存并返回") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            showExitUnsavedDialog = false
                            vm.closeWorldToHome()
                        },
                    ) { Text("放弃修改", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { showExitUnsavedDialog = false }) { Text("继续编辑") }
                }
            },
        )
    }

    if (showJumpDialog) {
        JumpCoordDialog(
            initialX = state.cameraX.roundToInt(),
            initialZ = state.cameraZ.roundToInt(),
            onJump = { x, z ->
                showJumpDialog = false
                vm.jumpToCoordinate(x.toFloat(), z.toFloat())
            },
            onJumpSpawn = {
                showJumpDialog = false
                vm.jumpToSpawn()
            },
            onDismiss = { showJumpDialog = false },
        )
    }

    pendingPruneChunk?.let { (cx, cz) ->
        AlertDialog(
            onDismissRequest = { pendingPruneChunk = null },
            title = { Text("确认裁剪/重置区块 ($cx, $cz)？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DangerWarningBanner(
                        title = "高危破坏性操作警告",
                        message = "该区块内的所有玩家建筑、箱子物品、红石机器、展示框、村民和生物都将被彻底清空！保存至磁盘后无法还原（保存前可撤销），强烈建议先在抽屉中「立即创建备份」。",
                        severity = CautionSeverity.HIGH,
                    )
                    Text(
                        "重置后下次在 Minecraft 中靠近该区域时，游戏将按当前存档版本与种子重新生成全新地形。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        pendingPruneChunk = null
                        vm.pruneChunk(cx, cz, state.currentDimension)
                    },
                ) {
                    Text("确认裁剪")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPruneChunk = null }) { Text("取消") }
            },
        )
    }

    if (showPushConfirm) {
        val strictCheck = state.appPreferences.strictMinecraftRunningCheck
        val autoBackup = state.appPreferences.autoBackupBeforeRootPush
        AlertDialog(
            onDismissRequest = { showPushConfirm = false },
            title = { Text("安全原子回写至游戏目录") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!strictCheck || !autoBackup) {
                        DangerWarningBanner(
                            title = "部分安全防护已在全局设置中关闭",
                            message = buildString {
                                if (!strictCheck) append("• 未开启「检测 Minecraft 正在运行」，若游戏在后台打开极易导致 LevelDB 存档损坏！\n")
                                if (!autoBackup) append("• 未开启「回写前自动备份」，覆盖原存档后无法自动回滚！")
                            }.trim(),
                            severity = CautionSeverity.HIGH,
                        )
                    }
                    Text(
                        "执行步骤：\n" +
                            "1. 提交沙盒中所有未保存更改\n" +
                            "2. ${if (strictCheck) "检测 Minecraft 是否已彻底关闭" else "跳过运行状态检测（用户已关闭）"}\n" +
                            "3. ${if (autoBackup) "自动将原游戏存档备份为时间戳 .mcworld" else "跳过自动备份（用户已关闭）"}\n" +
                            "4. 推送至同分区临时目录并精确还原 UID/GID/SELinux 上下文\n" +
                            "5. 原子替换目标存档\n\n确认继续？",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPushConfirm = false
                        vm.pushActiveWorkspaceToGameViaRoot()
                    },
                ) {
                    Text("确认回写")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPushConfirm = false }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkbenchContextualTopBar(
    state: AppUiState,
    onOpenDrawer: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit,
    onLeaveWorkbench: () -> Unit,
    onExitTransferMode: () -> Unit,
    onSwitchToChunkSelect: () -> Unit,
    onClearSelection: () -> Unit,
    onOpenStash: () -> Unit,
) {
    when (state.workbenchMode) {
        WorkbenchMode.Browse -> {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(Icons.Default.Menu, contentDescription = "打开工具抽屉")
                    }
                },
                title = {
                    Column {
                        Text(
                            state.worldSummary?.levelName ?: "俯视地图",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "${state.renderLayer.label} · (${state.cameraX.roundToInt()}, ${state.cameraZ.roundToInt()})",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(
                        enabled = state.worldSummary?.canUndo == true,
                        onClick = onUndo,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "撤销")
                    }
                    IconButton(
                        enabled = state.worldSummary?.canRedo == true,
                        onClick = onRedo,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "重做")
                    }
                    val dirty = state.worldSummary?.dirtyChanges ?: 0
                    IconButton(onClick = onSave) {
                        BadgedBox(
                            badge = {
                                if (dirty > 0) {
                                    Badge { Text(dirty.toString()) }
                                }
                            },
                        ) {
                            Icon(Icons.Default.Save, contentDescription = "保存到沙盒")
                        }
                    }
                    IconButton(onClick = onLeaveWorkbench) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回存档列表")
                    }
                },
            )
        }

        WorkbenchMode.ChunkSelect -> {
            val sel = state.chunkSelection?.normalized()
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                ),
                navigationIcon = {
                    IconButton(onClick = onExitTransferMode) {
                        Icon(Icons.Default.Close, contentDescription = "退出框选模式")
                    }
                },
                title = {
                    Column {
                        Text(
                            if (sel != null) "已选 ${sel.widthChunks}×${sel.depthChunks} 区块" else "拖动或点击框选区块",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (sel != null) {
                                "(${sel.minChunkX},${sel.minChunkZ})→(${sel.maxChunkX},${sel.maxChunkZ}) · ${sel.widthBlocks}×${sel.depthBlocks} 格"
                            } else {
                                "双指随时缩放平移 · 选好后支持 3D 裁剪"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (sel != null) {
                        IconButton(onClick = onClearSelection) {
                            Icon(Icons.Default.ClearAll, contentDescription = "清空选区")
                        }
                    }
                    IconButton(onClick = onOpenStash) {
                        BadgedBox(
                            badge = {
                                if (state.buildingStash.isNotEmpty()) {
                                    Badge { Text(state.buildingStash.size.toString()) }
                                }
                            },
                        ) {
                            Icon(Icons.Default.ViewInAr, contentDescription = "搬家库")
                        }
                    }
                },
            )
        }

        WorkbenchMode.PastePlace -> {
            val p = state.pastePlacement
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.80f),
                ),
                navigationIcon = {
                    IconButton(onClick = onExitTransferMode) {
                        Icon(Icons.Default.Close, contentDescription = "取消粘贴")
                    }
                },
                title = {
                    Column {
                        Text(
                            p?.clip?.name ?: "摆放建筑",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            p?.let {
                                "尺寸 ${it.crop.sizeX}×${it.crop.sizeY}×${it.crop.sizeZ} · 锚点 (${it.anchorBlockX}, ${it.anchorBlockZ})"
                            } ?: "请选择摆放位置",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.82f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onSwitchToChunkSelect) {
                        Icon(Icons.Default.CropFree, contentDescription = "切回区块选择")
                    }
                    IconButton(onClick = onOpenStash) {
                        BadgedBox(
                            badge = {
                                if (state.buildingStash.isNotEmpty()) {
                                    Badge { Text(state.buildingStash.size.toString()) }
                                }
                            },
                        ) {
                            Icon(Icons.Default.ViewInAr, contentDescription = "搬家库")
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun CompactDimensionCapsule(
    currentDimension: Int,
    onSelectDimension: (Int) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        tonalElevation = 5.dp,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(0 to "主世界", 1 to "下界", 2 to "末地").forEach { (id, label) ->
                val selected = currentDimension == id
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSelectDimension(id) },
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectToolSegmentedCapsule(
    activeTool: SelectGestureTool,
    onSelectTool: (SelectGestureTool) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 6.dp,
        shadowElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectGestureTool.entries.forEach { tool ->
                val selected = activeTool == tool
                val icon = if (tool == SelectGestureTool.BOX_SELECT) Icons.Default.CropFree else Icons.Default.OpenWith
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSelectTool(tool) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            icon,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            tool.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseBottomDock(
    stashCount: Int,
    onStartChunkTransfer: () -> Unit,
    onOpenStash: () -> Unit,
    onOpenSeedFinder: () -> Unit,
    onOpenInventory: () -> Unit,
    onJumpToPlayer: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DockActionItem(
                icon = Icons.Default.CropFree,
                label = "建筑搬家",
                badgeCount = stashCount,
                highlighted = true,
                onClick = onStartChunkTransfer,
                modifier = Modifier.weight(1f),
            )
            DockActionItem(
                icon = Icons.Default.ViewInAr,
                label = "搬家库",
                onClick = onOpenStash,
                modifier = Modifier.weight(1f),
            )
            DockActionItem(
                icon = Icons.Default.Explore,
                label = "种子图",
                onClick = onOpenSeedFinder,
                modifier = Modifier.weight(1f),
            )
            DockActionItem(
                icon = Icons.Default.Backpack,
                label = "物品栏",
                onClick = onOpenInventory,
                modifier = Modifier.weight(1f),
            )
            DockActionItem(
                icon = Icons.Default.MyLocation,
                label = "定位",
                onClick = onJumpToPlayer,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DockActionItem(
    icon: ImageVector,
    label: String,
    badgeCount: Int = 0,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (highlighted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f) else Color.Transparent
    val fg = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Box(
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp, horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BadgedBox(
                badge = {
                    if (badgeCount > 0) {
                        Badge { Text(badgeCount.toString()) }
                    }
                },
            ) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp), tint = fg)
            }
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChunkSelectBottomDock(
    selection: ChunkSelectionRect?,
    stashCount: Int,
    onOpenStash: () -> Unit,
    onPreview3d: () -> Unit,
    onCopyToStash: () -> Unit,
    onCopyAndPaste: () -> Unit,
    onCutAndMove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
        tonalElevation = 8.dp,
        shadowElevation = 10.dp,
        modifier = modifier,
    ) {
        val sel = selection?.normalized()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (sel == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "在地图上单指点击或拖拽框选区块",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "框选后可拖动四角微调，或直接从搬家库选择已有建筑摆放",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onOpenStash,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("搬家库($stashCount)", maxLines = 1)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "已选 ${sel.widthChunks}×${sel.depthChunks} 区块（共 ${sel.totalChunks} 块 · ${sel.widthBlocks}×${sel.depthBlocks} 格）",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (sel.totalChunks > 64) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (sel.totalChunks > 64) {
                        Text(
                            "3D 限 ≤64 块",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                // Row 1: Primary 3D Preview & Copy+Paste
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        enabled = sel.totalChunks <= 64,
                        onClick = onPreview3d,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                    ) {
                        Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("3D 预览裁剪", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = onCopyAndPaste,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("复制并粘贴", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // Row 2: Copy to Stash & Cut Move
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onCopyToStash,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("复制入库", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onCutAndMove,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("剪切搬走", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun PastePlaceBottomDock(
    placement: PastePlacementState,
    onNudgeXZ: (Int, Int) -> Unit,
    onAdjustY: (Int) -> Unit,
    onToggleIgnoreAir: () -> Unit,
    onToggleCopyBiomes: () -> Unit,
    onToggleIncludeEntities: () -> Unit,
    onToggleAlignToChunk: () -> Unit,
    onOpen3dCrop: () -> Unit,
    onConfirmPaste: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val step = if (placement.alignToChunk) 16 else 1

    Surface(
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
        tonalElevation = 8.dp,
        shadowElevation = 10.dp,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            // Row 1: 4-way XZ Nudge + Y-offset stepper
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (placement.alignToChunk) "微调(16格)" else "微调(1格)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalIconButton(
                        onClick = { onNudgeXZ(-step, 0) },
                        modifier = Modifier.size(42.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "向西微调", modifier = Modifier.size(20.dp))
                    }
                    FilledTonalIconButton(
                        onClick = { onNudgeXZ(0, -step) },
                        modifier = Modifier.size(42.dp),
                    ) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "向北微调", modifier = Modifier.size(20.dp))
                    }
                    FilledTonalIconButton(
                        onClick = { onNudgeXZ(0, step) },
                        modifier = Modifier.size(42.dp),
                    ) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "向南微调", modifier = Modifier.size(20.dp))
                    }
                    FilledTonalIconButton(
                        onClick = { onNudgeXZ(step, 0) },
                        modifier = Modifier.size(42.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "向东微调", modifier = Modifier.size(20.dp))
                    }
                }
                Text(
                    "Y:${placement.pasteMinY}..${placement.pasteMaxY}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }

            // Row 2: Y-Offset Stepper (-16, -1, 0, +1, +16)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Y 偏移",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                listOf(-16 to "-16", -1 to "-1", 0 to "0(${placement.yOffset})", 1 to "+1", 16 to "+16").forEach { (delta, lbl) ->
                    val isReset = delta == 0
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isReset) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onAdjustY(delta) },
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 6.dp)) {
                            Text(
                                text = lbl,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (isReset) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Row 3: Compact Paste Option Chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item {
                    FilterChip(
                        selected = placement.ignoreAir,
                        onClick = onToggleIgnoreAir,
                        label = { Text("忽略空气", style = MaterialTheme.typography.labelSmall) },
                    )
                }
                item {
                    FilterChip(
                        selected = placement.copyBiomes,
                        onClick = onToggleCopyBiomes,
                        label = { Text("连群系搬", style = MaterialTheme.typography.labelSmall) },
                    )
                }
                item {
                    FilterChip(
                        selected = placement.includeEntities,
                        onClick = onToggleIncludeEntities,
                        label = { Text("含实体", style = MaterialTheme.typography.labelSmall) },
                    )
                }
                item {
                    FilterChip(
                        selected = placement.alignToChunk,
                        onClick = onToggleAlignToChunk,
                        label = { Text("对齐区块", style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            // Row 4: Primary Actions (3D Crop & Confirm Paste)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onOpen3dCrop,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("3D 裁剪", maxLines = 1)
                }
                Button(
                    onClick = onConfirmPaste,
                    modifier = Modifier.weight(1.35f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (placement.cutSource) "确认剪切粘贴" else "确认粘贴", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun TopDownMapCanvas(
    state: AppUiState,
    vm: EditorViewModel,
    onDismissBrowsePanels: () -> Unit,
) {
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }
    val revision = state.tileRevision
    val densityPx = LocalDensity.current.density
    val haptic = LocalHapticFeedback.current
    val latestDismissBrowsePanels = rememberUpdatedState(onDismissBrowsePanels)

    val emblemPaint = remember { createStructureEmblemPaint() }
    val labelFillPaint = remember(densityPx) { createStructureLabelFillPaint(densityPx) }
    val labelStrokePaint = remember(densityPx) { createStructureLabelStrokePaint(densityPx) }
    val overlayBadgeBgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(215, 15, 23, 34)
            style = Paint.Style.FILL
        }
    }
    val overlayBadgeTextPaint = remember(densityPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 11f * densityPx
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
    }

    val lod = vm.selectLod(state.pixelsPerBlock)
    val tileBlocks = vm.blocksPerTile(lod).toFloat()
    val halfW = canvasSize.width / 2f
    val halfH = canvasSize.height / 2f
    val ppb = state.pixelsPerBlock

    val minBlockX = state.cameraX - halfW / ppb
    val maxBlockX = state.cameraX + halfW / ppb
    val minBlockZ = state.cameraZ - halfH / ppb
    val maxBlockZ = state.cameraZ + halfH / ppb

    val minTileX = floor(minBlockX / tileBlocks).toInt()
    val maxTileX = floor(maxBlockX / tileBlocks).toInt()
    val minTileZ = floor(minBlockZ / tileBlocks).toInt()
    val maxTileZ = floor(maxBlockZ / tileBlocks).toInt()

    // Drive viewport tile scheduling strictly from LaunchedEffect (showChunkGrid excluded — drawn vector-crisp on Canvas!)
    LaunchedEffect(
        state.sessionHandle,
        state.currentDimension,
        state.renderLayer,
        state.showSlimeChunks,
        state.showSeedBiomes,
        lod,
        minTileX,
        maxTileX,
        minTileZ,
        maxTileZ,
    ) {
        if (canvasSize.width > 1 && canvasSize.height > 1) {
            vm.ensureViewportTiles(lod, minTileX, maxTileX, minTileZ, maxTileZ)
        }
    }

    // Debounced marker reload after panning settles so chest/entity/spawn markers stay up to date
    val markerBucketX = floor(state.cameraX / 64f).toInt()
    val markerBucketZ = floor(state.cameraZ / 64f).toInt()
    LaunchedEffect(
        state.sessionHandle,
        state.currentDimension,
        markerBucketX,
        markerBucketZ,
    ) {
        if (state.sessionHandle > 0) {
            delay(300)
            vm.reloadMarkers()
        }
    }

    // Debounced live ChunkBase-style Seed Layer refresh when panning/zooming the world map
    val seedBucketX = floor(state.cameraX / 512f).toInt()
    val seedBucketZ = floor(state.cameraZ / 512f).toInt()
    val visibleHalfBlocks = if (canvasSize.width > 1 && canvasSize.height > 1) {
        (max(canvasSize.width, canvasSize.height) / 2f / ppb).roundToInt()
    } else {
        1500
    }
    val dynamicSeedRadius = max(state.appPreferences.defaultSeedScanRadius, (visibleHalfBlocks * 1.8f).roundToInt())
        .coerceIn(1500, 24000)

    LaunchedEffect(
        state.sessionHandle,
        state.showSeedPinsOnMap,
        state.currentDimension,
        seedBucketX,
        seedBucketZ,
        dynamicSeedRadius / 1024,
    ) {
        if (state.showSeedPinsOnMap && state.sessionHandle > 0) {
            delay(280)
            vm.refreshViewportSeedLayer(
                centerX = state.cameraX.roundToInt(),
                centerZ = state.cameraZ.roundToInt(),
                radiusBlocks = dynamicSeedRadius,
            )
        }
    }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF10131A))
            .onSizeChanged { canvasSize = it }
            // Single unified mode-aware gesture state machine (zero pan/select/tap conflicts!)
            .pointerInput(densityPx) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val startState = vm.state.value
                    val startHalfW = canvasSize.width / 2f
                    val startHalfH = canvasSize.height / 2f
                    val startWorldX = startState.cameraX + (downPos.x - startHalfW) / startState.pixelsPerBlock
                    val startWorldZ = startState.cameraZ + (downPos.y - startHalfH) / startState.pixelsPerBlock
                    val startChunkX = floor(startWorldX / 16f).toInt()
                    val startChunkZ = floor(startWorldZ / 16f).toInt()

                    // Hit-test existing ChunkSelection corner handles when in BoxSelect mode
                    var resizeCorner: ResizeCorner? = null
                    var fixedOppCx = startChunkX
                    var fixedOppCz = startChunkZ
                    if (startState.workbenchMode == WorkbenchMode.ChunkSelect &&
                        startState.selectGestureTool == SelectGestureTool.BOX_SELECT
                    ) {
                        val sel = startState.chunkSelection?.normalized()
                        if (sel != null) {
                            val handleHitPx = 30f * densityPx
                            val nwX = (sel.minChunkX * 16f - startState.cameraX) * startState.pixelsPerBlock + startHalfW
                            val nwY = (sel.minChunkZ * 16f - startState.cameraZ) * startState.pixelsPerBlock + startHalfH
                            val seX = ((sel.maxChunkX + 1) * 16f - startState.cameraX) * startState.pixelsPerBlock + startHalfW
                            val seY = ((sel.maxChunkZ + 1) * 16f - startState.cameraZ) * startState.pixelsPerBlock + startHalfH
                            val corners = listOf(
                                Triple(ResizeCorner.NW, Offset(nwX, nwY), sel.maxChunkX to sel.maxChunkZ),
                                Triple(ResizeCorner.NE, Offset(seX, nwY), sel.minChunkX to sel.maxChunkZ),
                                Triple(ResizeCorner.SW, Offset(nwX, seY), sel.maxChunkX to sel.minChunkZ),
                                Triple(ResizeCorner.SE, Offset(seX, seY), sel.minChunkX to sel.minChunkZ),
                            )
                            var bestCorner: Triple<ResizeCorner, Offset, Pair<Int, Int>>? = null
                            var bestDist = handleHitPx
                            for (c in corners) {
                                val d = hypot(downPos.x - c.second.x, downPos.y - c.second.y)
                                if (d < bestDist) {
                                    bestDist = d
                                    bestCorner = c
                                }
                            }
                            if (bestCorner != null) {
                                resizeCorner = bestCorner.first
                                fixedOppCx = bestCorner.third.first
                                fixedOppCz = bestCorner.third.second
                            }
                        }
                    }

                    // Hit-test existing PastePlacement footprint when in PastePlace mode
                    var startedInPasteBox = false
                    val initialPlacement = startState.pastePlacement
                    if (startState.workbenchMode == WorkbenchMode.PastePlace && initialPlacement != null) {
                        val pLeft = (initialPlacement.anchorBlockX - startState.cameraX) * startState.pixelsPerBlock + startHalfW
                        val pTop = (initialPlacement.anchorBlockZ - startState.cameraZ) * startState.pixelsPerBlock + startHalfH
                        val pRight = (initialPlacement.anchorBlockX + initialPlacement.crop.sizeX - startState.cameraX) * startState.pixelsPerBlock + startHalfW
                        val pBottom = (initialPlacement.anchorBlockZ + initialPlacement.crop.sizeZ - startState.cameraZ) * startState.pixelsPerBlock + startHalfH
                        val pad = 16f * densityPx
                        if (downPos.x in (pLeft - pad)..(pRight + pad) && downPos.y in (pTop - pad)..(pBottom + pad)) {
                            startedInPasteBox = true
                        }
                    }

                    var gestureKind = CanvasGestureKind.UNDECIDED
                    var prevPressedCount = 1
                    var lastAppliedSel: ChunkSelectionRect? = startState.chunkSelection
                    var lastPasteAnchor: Pair<Int, Int>? = initialPlacement?.let { it.anchorBlockX to it.anchorBlockZ }

                    do {
                        val event = awaitPointerEvent()
                        val pressedChanges = event.changes.filter { it.pressed }
                        val pressedCount = pressedChanges.size
                        if (pressedCount == 0) break

                        // Skip 1 transition frame whenever finger count changes (prevents pinch-release jump!)
                        if (pressedCount != prevPressedCount) {
                            if (pressedCount >= 2) {
                                gestureKind = CanvasGestureKind.PAN_ZOOM
                            }
                            prevPressedCount = pressedCount
                            if (gestureKind != CanvasGestureKind.UNDECIDED) {
                                event.changes.forEach { it.consume() }
                            }
                            continue
                        }

                        if (pressedCount >= 2) {
                            // 2-finger pinch & pan ALWAYS zooms around pinch centroid + pans the map
                            gestureKind = CanvasGestureKind.PAN_ZOOM
                            val centroid = event.calculateCentroid(useCurrent = true)
                            val pan = event.calculatePan()
                            val zoom = event.calculateZoom()
                            if (centroid != Offset.Unspecified) {
                                val s = vm.state.value
                                val oldPpb = s.pixelsPerBlock
                                val nextPpb = (oldPpb * zoom).coerceIn(0.35f, 18.0f)
                                val hw = canvasSize.width / 2f
                                val hh = canvasSize.height / 2f
                                val focusDx = centroid.x - hw
                                val focusDy = centroid.y - hh
                                val worldUnderX = s.cameraX + focusDx / oldPpb
                                val worldUnderZ = s.cameraZ + focusDy / oldPpb
                                val nextX = worldUnderX - (focusDx + pan.x) / nextPpb
                                val nextZ = worldUnderZ - (focusDy + pan.y) / nextPpb
                                vm.updateCamera(nextX, nextZ, nextPpb)
                            }
                            event.changes.forEach { it.consume() }
                        } else {
                            val ptr = pressedChanges[0]
                            if (gestureKind == CanvasGestureKind.UNDECIDED) {
                                val dist = hypot(ptr.position.x - downPos.x, ptr.position.y - downPos.y)
                                if (dist > touchSlop) {
                                    val s = vm.state.value
                                    gestureKind = when (s.workbenchMode) {
                                        WorkbenchMode.Browse -> CanvasGestureKind.PAN_ZOOM
                                        WorkbenchMode.ChunkSelect -> {
                                            if (s.selectGestureTool == SelectGestureTool.PAN_MAP) {
                                                CanvasGestureKind.PAN_ZOOM
                                            } else if (resizeCorner != null) {
                                                CanvasGestureKind.BOX_RESIZE
                                            } else {
                                                CanvasGestureKind.BOX_CREATE
                                            }
                                        }
                                        WorkbenchMode.PastePlace -> {
                                            if (startedInPasteBox) CanvasGestureKind.PASTE_DRAG
                                            else CanvasGestureKind.PAN_ZOOM
                                        }
                                    }
                                    if (gestureKind == CanvasGestureKind.PAN_ZOOM && s.workbenchMode == WorkbenchMode.Browse) {
                                        latestDismissBrowsePanels.value()
                                    }
                                }
                            }

                            when (gestureKind) {
                                CanvasGestureKind.UNDECIDED -> Unit
                                CanvasGestureKind.PAN_ZOOM -> {
                                    val pan = event.calculatePan()
                                    if (pan.x != 0f || pan.y != 0f) {
                                        val s = vm.state.value
                                        val nextX = s.cameraX - pan.x / s.pixelsPerBlock
                                        val nextZ = s.cameraZ - pan.y / s.pixelsPerBlock
                                        vm.updateCamera(nextX, nextZ, s.pixelsPerBlock)
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                                CanvasGestureKind.BOX_CREATE -> {
                                    val s = vm.state.value
                                    val hw = canvasSize.width / 2f
                                    val hh = canvasSize.height / 2f
                                    val curWx = s.cameraX + (ptr.position.x - hw) / s.pixelsPerBlock
                                    val curWz = s.cameraZ + (ptr.position.y - hh) / s.pixelsPerBlock
                                    val curCx = floor(curWx / 16f).toInt()
                                    val curCz = floor(curWz / 16f).toInt()
                                    val nextSel = ChunkSelectionRect(startChunkX, curCx, startChunkZ, curCz).normalized()
                                    if (nextSel != lastAppliedSel) {
                                        lastAppliedSel = nextSel
                                        vm.setChunkSelection(nextSel)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                                CanvasGestureKind.BOX_RESIZE -> {
                                    val s = vm.state.value
                                    val hw = canvasSize.width / 2f
                                    val hh = canvasSize.height / 2f
                                    val curWx = s.cameraX + (ptr.position.x - hw) / s.pixelsPerBlock
                                    val curWz = s.cameraZ + (ptr.position.y - hh) / s.pixelsPerBlock
                                    val xBias = if (resizeCorner == ResizeCorner.NE || resizeCorner == ResizeCorner.SE) -8f else 8f
                                    val zBias = if (resizeCorner == ResizeCorner.SW || resizeCorner == ResizeCorner.SE) -8f else 8f
                                    val curCx = floor((curWx + xBias) / 16f).toInt()
                                    val curCz = floor((curWz + zBias) / 16f).toInt()
                                    val nextSel = ChunkSelectionRect(fixedOppCx, curCx, fixedOppCz, curCz).normalized()
                                    if (nextSel != lastAppliedSel) {
                                        lastAppliedSel = nextSel
                                        vm.setChunkSelection(nextSel)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                                CanvasGestureKind.PASTE_DRAG -> {
                                    val initP = initialPlacement
                                    if (initP != null) {
                                        val s = vm.state.value
                                        val dxPx = ptr.position.x - downPos.x
                                        val dyPx = ptr.position.y - downPos.y
                                        var stepped = false
                                        vm.updatePastePlacement { cur ->
                                            val updated = if (cur.alignToChunk) {
                                                val dCx = (dxPx / (s.pixelsPerBlock * 16f)).roundToInt()
                                                val dCz = (dyPx / (s.pixelsPerBlock * 16f)).roundToInt()
                                                cur.copy(
                                                    targetChunkX = initP.targetChunkX + dCx,
                                                    targetChunkZ = initP.targetChunkZ + dCz,
                                                    blockOffsetX = 0,
                                                    blockOffsetZ = 0,
                                                )
                                            } else {
                                                val dBx = (dxPx / s.pixelsPerBlock).roundToInt()
                                                val dBz = (dyPx / s.pixelsPerBlock).roundToInt()
                                                movePasteAnchor(
                                                    cur,
                                                    initP.anchorBlockX + dBx,
                                                    initP.anchorBlockZ + dBz,
                                                )
                                            }
                                            val nextAnchor = updated.anchorBlockX to updated.anchorBlockZ
                                            if (nextAnchor != lastPasteAnchor) {
                                                lastPasteAnchor = nextAnchor
                                                stepped = true
                                            }
                                            updated
                                        }
                                        if (stepped) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    // Clean single-finger TAP when touchSlop was never crossed
                    if (gestureKind == CanvasGestureKind.UNDECIDED) {
                        val cur = vm.state.value
                        val cx = canvasSize.width / 2f
                        val cy = canvasSize.height / 2f
                        val worldX = floor(cur.cameraX + (downPos.x - cx) / cur.pixelsPerBlock).toInt()
                        val worldZ = floor(cur.cameraZ + (downPos.y - cy) / cur.pixelsPerBlock).toInt()
                        val chunkX = Math.floorDiv(worldX, 16)
                        val chunkZ = Math.floorDiv(worldZ, 16)

                        when (cur.workbenchMode) {
                            WorkbenchMode.Browse -> {
                                latestDismissBrowsePanels.value()
                                // Hit-test ChunkBase structure pins first when Seed Layer is visible
                                if (cur.showSeedPinsOnMap && cur.seedResults.isNotEmpty()) {
                                    val hitRadiusPx = 28f * densityPx
                                    var closest: StructureLocation? = null
                                    var bestDist = hitRadiusPx
                                    for (sLoc in cur.seedResults) {
                                        if (sLoc.dimension != cur.currentDimension) continue
                                        val sx = (sLoc.blockX - cur.cameraX) * cur.pixelsPerBlock + cx
                                        val sy = (sLoc.blockZ - cur.cameraZ) * cur.pixelsPerBlock + cy
                                        val dist = hypot(downPos.x - sx, downPos.y - sy)
                                        if (dist < bestDist) {
                                            bestDist = dist
                                            closest = sLoc
                                        }
                                    }
                                    if (closest != null) {
                                        vm.selectStructurePin(closest)
                                        return@awaitEachGesture
                                    }
                                }
                                if (cur.selectedStructurePin != null) {
                                    vm.selectStructurePin(null)
                                }
                                vm.inspectWorldBlock(worldX, worldZ)
                            }

                            WorkbenchMode.ChunkSelect -> {
                                vm.setChunkSelection(ChunkSelectionRect(chunkX, chunkX, chunkZ, chunkZ))
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }

                            WorkbenchMode.PastePlace -> {
                                vm.updatePastePlacement { p ->
                                    if (p.alignToChunk) {
                                        p.copy(targetChunkX = chunkX, targetChunkZ = chunkZ, blockOffsetX = 0, blockOffsetZ = 0)
                                    } else {
                                        movePasteAnchor(p, worldX, worldZ)
                                    }
                                }
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                }
            },
    ) {
        @Suppress("UNUSED_VARIABLE")
        val revTrigger = revision

        val tileScreenSize = (tileBlocks * ppb).roundToInt().coerceAtLeast(1)

        // 1. Terrain / Biome Tiles
        for (tz in minTileZ..maxTileZ) {
            for (tx in minTileX..maxTileX) {
                val screenX = ((tx * tileBlocks - state.cameraX) * ppb + halfW).roundToInt()
                val screenY = ((tz * tileBlocks - state.cameraZ) * ppb + halfH).roundToInt()
                val resolved = vm.getCachedTileOrFallback(tx, tz, lod)
                if (resolved != null) {
                    drawImage(
                        image = resolved.image,
                        srcOffset = resolved.srcOffset,
                        srcSize = resolved.srcSize,
                        dstOffset = IntOffset(screenX, screenY),
                        dstSize = IntSize(tileScreenSize + 1, tileScreenSize + 1),
                        filterQuality = FilterQuality.None,
                    )
                } else {
                    drawRect(
                        color = if (((tx + tz) and 1) == 0) Color(0xFF151A24) else Color(0xFF181E2A),
                        topLeft = Offset(screenX.toFloat(), screenY.toFloat()),
                        size = Size(tileScreenSize.toFloat(), tileScreenSize.toFloat()),
                    )
                }
            }
        }

        // 2. Vector-crisp 16×16 Chunk Grid (always crisp 1px lines, zero LRU cache eviction!)
        val showVectorGrid = state.showChunkGrid || state.workbenchMode != WorkbenchMode.Browse
        if (showVectorGrid && ppb >= 0.6f) {
            val isTransferMode = state.workbenchMode != WorkbenchMode.Browse
            val minGridCx = floor(minBlockX / 16f).toInt()
            val maxGridCx = floor(maxBlockX / 16f).toInt() + 1
            val minGridCz = floor(minBlockZ / 16f).toInt()
            val maxGridCz = floor(maxBlockZ / 16f).toInt() + 1
            val minorColor = Color.White.copy(alpha = if (isTransferMode) 0.34f else 0.18f)
            val majorColor = Color(0xFF93C5FD).copy(alpha = if (isTransferMode) 0.62f else 0.38f)

            for (cx in minGridCx..maxGridCx) {
                val sx = (cx * 16f - state.cameraX) * ppb + halfW
                val isRegion = (cx and 7) == 0
                drawLine(
                    color = if (isRegion) majorColor else minorColor,
                    start = Offset(sx, 0f),
                    end = Offset(sx, size.height),
                    strokeWidth = if (isRegion) 1.5f else 1f,
                )
            }
            for (cz in minGridCz..maxGridCz) {
                val sy = (cz * 16f - state.cameraZ) * ppb + halfH
                val isRegion = (cz and 7) == 0
                drawLine(
                    color = if (isRegion) majorColor else minorColor,
                    start = Offset(0f, sy),
                    end = Offset(size.width, sy),
                    strokeWidth = if (isRegion) 1.5f else 1f,
                )
            }
        }

        // 3. Markers overlay (Players, Spawn, BlockEntities, Actors)
        if (state.showMarkers) {
            for (m in state.markers) {
                val sx = (m.x - state.cameraX) * ppb + halfW
                val sy = (m.z - state.cameraZ) * ppb + halfH
                if (sx < -24f || sx > size.width + 24f || sy < -24f || sy > size.height + 24f) continue
                val color = when (m.kind) {
                    "player" -> Color(0xFF38BDF8)
                    "spawn" -> Color(0xFF34D399)
                    "block_entity" -> Color(0xFFFBBF24)
                    else -> Color(0xFFF87171)
                }
                val radius = when (m.kind) {
                    "player" -> 9f
                    "spawn" -> 8f
                    else -> 5.5f
                }
                drawCircle(color = Color.Black.copy(alpha = 0.72f), radius = radius + 2.5f, center = Offset(sx, sy))
                drawCircle(color = color, radius = radius, center = Offset(sx, sy))
            }
        }

        // 4. Live ChunkBase-style pixel structure badges overlay (hidden in transfer modes to avoid clutter)
        if (state.workbenchMode == WorkbenchMode.Browse && state.showSeedPinsOnMap && state.seedResults.isNotEmpty()) {
            val showLabels = ppb >= 1.15f
            val selPin = state.selectedStructurePin
            for (sLoc in state.seedResults) {
                if (sLoc.dimension != state.currentDimension || sLoc == selPin) continue
                val sx = (sLoc.blockX - state.cameraX) * ppb + halfW
                val sy = (sLoc.blockZ - state.cameraZ) * ppb + halfH
                if (sx < -38f * densityPx || sx > size.width + 38f * densityPx ||
                    sy < -38f * densityPx || sy > size.height + 38f * densityPx
                ) continue
                drawChunkBaseStructurePin(
                    loc = sLoc,
                    sprite = vm.getStructureTexture(sLoc.structureId),
                    sx = sx,
                    sy = sy,
                    densityPx = densityPx,
                    selected = false,
                    showLabel = showLabels,
                    emblemPaint = emblemPaint,
                    labelFillPaint = labelFillPaint,
                    labelStrokePaint = labelStrokePaint,
                )
            }
            selPin?.takeIf { it.dimension == state.currentDimension }?.let { sel ->
                val sx = (sel.blockX - state.cameraX) * ppb + halfW
                val sy = (sel.blockZ - state.cameraZ) * ppb + halfH
                if (sx in (-48f * densityPx)..(size.width + 48f * densityPx) &&
                    sy in (-48f * densityPx)..(size.height + 48f * densityPx)
                ) {
                    drawChunkBaseStructurePin(
                        loc = sel,
                        sprite = vm.getStructureTexture(sel.structureId),
                        sx = sx,
                        sy = sy,
                        densityPx = densityPx,
                        selected = true,
                        showLabel = true,
                        emblemPaint = emblemPaint,
                        labelFillPaint = labelFillPaint,
                        labelStrokePaint = labelStrokePaint,
                    )
                }
            }
        }

        // 5. Chunk Selection Highlight Rectangle + 4 Draggable Corner Handles (ChunkSelect mode)
        if (state.workbenchMode == WorkbenchMode.ChunkSelect) {
            state.chunkSelection?.normalized()?.let { sel ->
                val left = (sel.minChunkX * 16f - state.cameraX) * ppb + halfW
                val top = (sel.minChunkZ * 16f - state.cameraZ) * ppb + halfH
                val right = ((sel.maxChunkX + 1) * 16f - state.cameraX) * ppb + halfW
                val bottom = ((sel.maxChunkZ + 1) * 16f - state.cameraZ) * ppb + halfH
                val w = (right - left).coerceAtLeast(2f)
                val h = (bottom - top).coerceAtLeast(2f)
                val accent = if (sel.totalChunks > 64) Color(0xFFFFB300) else Color(0xFF38BDF8)

                // Translucent fill + outer glow + crisp border
                drawRect(
                    color = accent.copy(alpha = 0.22f),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                )
                drawRect(
                    color = accent.copy(alpha = 0.34f),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    style = Stroke(width = 6f * densityPx),
                )
                drawRect(
                    color = accent,
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    style = Stroke(width = 2.4f * densityPx),
                )

                // 4 Corner Resize Handles
                val handleRadius = 7.5f * densityPx
                listOf(
                    Offset(left, top),
                    Offset(right, top),
                    Offset(left, bottom),
                    Offset(right, bottom),
                ).forEach { pt ->
                    drawCircle(color = Color.Black.copy(alpha = 0.55f), radius = handleRadius + 2f * densityPx, center = pt)
                    drawCircle(color = Color.White, radius = handleRadius, center = pt)
                    drawCircle(color = accent, radius = handleRadius - 2.4f * densityPx, center = pt)
                }

                // Centered N×M Chunk Badge
                val badgeLabel = "${sel.widthChunks}×${sel.depthChunks} 区块 (${sel.widthBlocks}×${sel.depthBlocks})"
                val midX = (left + right) / 2f
                val midY = (top + bottom) / 2f
                val textW = overlayBadgeTextPaint.measureText(badgeLabel)
                val padX = 9f * densityPx
                val padY = 5f * densityPx
                val fm = overlayBadgeTextPaint.fontMetrics
                val textH = fm.descent - fm.ascent
                val rect = RectF(
                    midX - textW / 2f - padX,
                    midY - textH / 2f - padY,
                    midX + textW / 2f + padX,
                    midY + textH / 2f + padY,
                )
                val nc = drawContext.canvas.nativeCanvas
                nc.drawRoundRect(rect, 10f * densityPx, 10f * densityPx, overlayBadgeBgPaint)
                nc.drawText(badgeLabel, midX, midY - (fm.ascent + fm.descent) / 2f, overlayBadgeTextPaint)
            }
        }

        // 6. Live 2D Paste Footprint Overlay (PastePlace mode: Green / Blue / Amber)
        if (state.workbenchMode == WorkbenchMode.PastePlace) {
            state.pastePlacement?.let { p ->
                val left = (p.anchorBlockX - state.cameraX) * ppb + halfW
                val top = (p.anchorBlockZ - state.cameraZ) * ppb + halfH
                val right = (p.anchorBlockX + p.crop.sizeX - state.cameraX) * ppb + halfW
                val bottom = (p.anchorBlockZ + p.crop.sizeZ - state.cameraZ) * ppb + halfH
                val w = (right - left).coerceAtLeast(2f)
                val h = (bottom - top).coerceAtLeast(2f)

                val dimMismatch = p.clip.sourceDim != state.currentDimension
                val isCrossWorld = p.clip.sourceWorldDir != state.activeWorkspace?.sandboxWorldDir
                val footprintColor = when {
                    dimMismatch -> Color(0xFFFFB300) // Amber: dimension mismatch
                    isCrossWorld -> Color(0xFF29B6F6) // Blue: cross-world paste
                    else -> Color(0xFF4CAF50) // Green: same-world same-dim paste
                }

                // Translucent footprint fill + outer glow + crisp dashed/solid border
                drawRect(
                    color = footprintColor.copy(alpha = 0.24f),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                )
                drawRect(
                    color = footprintColor.copy(alpha = 0.32f),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    style = Stroke(width = 6f * densityPx),
                )
                drawRect(
                    color = footprintColor,
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    style = Stroke(
                        width = 2.5f * densityPx,
                        pathEffect = if (dimMismatch) {
                            PathEffect.dashPathEffect(floatArrayOf(12f * densityPx, 6f * densityPx))
                        } else {
                            null
                        },
                    ),
                )

                // Origin Anchor Crosshair at NW corner (anchorBlockX, anchorBlockZ)
                val anchorR = 7f * densityPx
                drawCircle(color = Color.Black.copy(alpha = 0.65f), radius = anchorR + 2f * densityPx, center = Offset(left, top))
                drawCircle(color = Color.White, radius = anchorR, center = Offset(left, top))
                drawCircle(color = footprintColor, radius = anchorR - 2.2f * densityPx, center = Offset(left, top))

                // Footprint Size & Target Anchor Pill
                val badgeText = buildString {
                    if (dimMismatch) append("⚠ ")
                    append("${p.crop.sizeX}×${p.crop.sizeZ} · (${p.anchorBlockX}, ${p.anchorBlockZ})")
                }
                val midX = (left + right) / 2f
                val badgeY = if (h >= 34f * densityPx) (top + bottom) / 2f else top - 16f * densityPx
                val textW = overlayBadgeTextPaint.measureText(badgeText)
                val padX = 9f * densityPx
                val padY = 5f * densityPx
                val fm = overlayBadgeTextPaint.fontMetrics
                val textH = fm.descent - fm.ascent
                val rect = RectF(
                    midX - textW / 2f - padX,
                    badgeY - textH / 2f - padY,
                    midX + textW / 2f + padX,
                    badgeY + textH / 2f + padY,
                )
                val nc = drawContext.canvas.nativeCanvas
                nc.drawRoundRect(rect, 10f * densityPx, 10f * densityPx, overlayBadgeBgPaint)
                nc.drawText(badgeText, midX, badgeY - (fm.ascent + fm.descent) / 2f, overlayBadgeTextPaint)
            }
        }

        // 7. Center reticle
        drawCircle(
            color = Color.White.copy(alpha = 0.55f),
            radius = 5f,
            center = Offset(halfW, halfH),
            style = Stroke(width = 1.5f),
        )
    }
}

@Composable
private fun BlockInspectSheetContent(
    info: BlockInspect,
    showDangerWarnings: Boolean,
    onTeleportHere: () -> Unit,
    onOpenNbt: (String, String, String) -> Unit,
    onDeleteActor: (String) -> Unit,
    onRequestPruneChunk: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "坐标 (${info.blockX}, ${info.surfaceY}, ${info.blockZ}) · 区块 (${info.chunkX}, ${info.chunkZ})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            if (info.generated) {
                "地表方块：${info.surfaceBlock}\n生物群系：${info.biomeName} (#${info.biomeId})" +
                    if (info.isSlimeChunk) "\n✓ 史莱姆区块（基岩版）" else ""
            } else {
                buildString {
                    append("该区块尚未生成或已被标记裁剪。")
                    if (info.biomeName.isNotBlank() && info.biomeName != "未知") {
                        append("\n离线种子预测群系：${info.biomeName} (#${info.biomeId})")
                        append("\n估算地表高度：Y≈${info.surfaceY}")
                    }
                    if (info.isSlimeChunk) {
                        append("\n✓ 史莱姆区块（基岩版）")
                    }
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onTeleportHere) {
                Text("传送玩家到此")
            }
            if (info.generated) {
                OutlinedButton(
                    onClick = onRequestPruneChunk,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("裁剪/重置区块")
                }
            }
        }

        if (showDangerWarnings && info.generated) {
            DangerWarningBanner(
                title = "区块操作注意事项",
                message = "「裁剪/重置区块」会清空该 16×16 区块内的所有建筑与容器；编辑方块实体或删除实体前建议先创建备份。",
                severity = CautionSeverity.INFO,
            )
        }

        if (info.blockEntities.isNotEmpty()) {
            HorizontalDivider()
            Text("区块内方块实体 (${info.blockEntities.size})", style = MaterialTheme.typography.labelLarge)
            info.blockEntities.forEach { be ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${be.label} (${be.x.toInt()}, ${be.y.toInt()}, ${be.z.toInt()})",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    AssistChip(
                        onClick = { onOpenNbt("block_entity", be.id, "${be.label} NBT") },
                        label = { Text("编辑 NBT") },
                    )
                }
            }
        }

        if (info.actors.isNotEmpty()) {
            HorizontalDivider()
            Text("区块内实体 (${info.actors.size})", style = MaterialTheme.typography.labelLarge)
            info.actors.forEach { act ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${act.label} (${act.x.toInt()}, ${act.y.toInt()}, ${act.z.toInt()})",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistChip(
                            onClick = { onOpenNbt("actor", act.id, "${act.label} NBT") },
                            label = { Text("NBT") },
                        )
                        TextButton(onClick = { onDeleteActor(act.id) }) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun JumpCoordDialog(
    initialX: Int,
    initialZ: Int,
    onJump: (Int, Int) -> Unit,
    onJumpSpawn: () -> Unit,
    onDismiss: () -> Unit,
) {
    var xText by remember { mutableStateOf(initialX.toString()) }
    var zText by remember { mutableStateOf(initialZ.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("跳转至世界坐标") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = xText, onValueChange = { xText = it }, label = { Text("X 坐标") }, singleLine = true)
                OutlinedTextField(value = zText, onValueChange = { zText = it }, label = { Text("Z 坐标") }, singleLine = true)
                TextButton(onClick = onJumpSpawn) { Text("快速跳转到世界出生点") }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val x = xText.trim().toIntOrNull() ?: initialX
                    val z = zText.trim().toIntOrNull() ?: initialZ
                    onJump(x, z)
                },
            ) {
                Text("跳转")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
