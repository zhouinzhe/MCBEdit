package com.bedrockeditor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backpack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.bedrockeditor.bridge.BlockInspect
import com.bedrockeditor.storage.SandboxWorldEntry
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Material 3 MCBEdit top-down map workbench with:
 * - Authentic 1:1 block-to-pixel close-up (LOD 0) + zoomed-out downsampled LOD 1/2 for performance
 * - Side-effect-free Canvas + center-out viewport scheduler + parent-LOD seamless fallback
 * - Integrated Bedrock Seed/Structure Finder diamond pins overlay
 * - Full Android Back button/gesture interception (drawer -> sheet -> unsaved-changes guard -> Home)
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
    var showJumpDialog by remember { mutableStateOf(false) }
    var showPushConfirm by remember { mutableStateOf(false) }
    var showExitUnsavedDialog by remember { mutableStateOf(false) }
    var pendingPruneChunk by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    val attemptLeaveWorkbench = {
        val dirty = state.worldSummary?.dirtyChanges ?: 0
        if (dirty > 0) {
            showExitUnsavedDialog = true
        } else {
            vm.closeWorldToHome()
        }
    }

    // Proper hierarchical system Back interception so Back NEVER dumps user to launcher desktop!
    BackHandler {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            state.inspectedBlock != null -> vm.dismissInspectSheet()
            showJumpDialog -> showJumpDialog = false
            showPushConfirm -> showPushConfirm = false
            pendingPruneChunk != null -> pendingPruneChunk = null
            showExitUnsavedDialog -> showExitUnsavedDialog = false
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
                        Text("区块网格线", style = MaterialTheme.typography.bodyMedium)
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
                        Text("种子遗迹图钉 (${state.seedResults.count { it.dimension == state.currentDimension }})", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = state.showSeedPinsOnMap, onCheckedChange = { vm.toggleSeedPinsOnMap(it) })
                    }

                    HorizontalDivider()
                    Text("存档编辑器与查询", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Explore, contentDescription = null) },
                        label = { Text("种子与遗迹查询") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            vm.openSeedFinder(fromWorkbench = true)
                        },
                    )
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Backpack, contentDescription = null) },
                        label = { Text("玩家与物品栏编辑器") },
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
                    Text("保存与同步", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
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
                }
            }
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            enabled = state.worldSummary?.canUndo == true,
                            onClick = { vm.undo() },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "撤销")
                        }
                        IconButton(
                            enabled = state.worldSummary?.canRedo == true,
                            onClick = { vm.redo() },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "重做")
                        }
                        val dirty = state.worldSummary?.dirtyChanges ?: 0
                        IconButton(onClick = { vm.saveToSandbox() }) {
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
                        IconButton(onClick = attemptLeaveWorkbench) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回存档列表")
                        }
                    },
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                TopDownMapCanvas(state = state, vm = vm)

                // Dimension Switcher Floating Material 3 Pill (Top-Start)
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    tonalElevation = 6.dp,
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val dims = listOf(0 to "主世界", 1 to "下界", 2 to "末地")
                        dims.forEach { (id, label) ->
                            FilterChip(
                                selected = state.currentDimension == id,
                                onClick = { vm.setDimension(id) },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                            )
                        }
                    }
                }

                // Adaptive LOD / Zoom Controls (Top-End)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
                        tonalElevation = 4.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Default.Layers,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                vm.lodDisplayLabel(currentLod),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    FilledTonalIconButton(onClick = { vm.adjustZoom(1.45f) }) {
                        Icon(Icons.Default.Add, contentDescription = "放大 1:1 像素视角")
                    }
                    FilledTonalIconButton(onClick = { vm.adjustZoom(0.68f) }) {
                        Icon(Icons.Default.Remove, contentDescription = "缩小节能概览")
                    }
                }

                // Quick Navigation & Action Floating Cluster (Bottom-End)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    if (state.activeWorkspace?.linkedRootPath != null) {
                        ExtendedFloatingActionButton(
                            onClick = { showPushConfirm = true },
                            icon = { Icon(Icons.Default.CloudUpload, contentDescription = null) },
                            text = { Text("安全回写游戏") },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(onClick = { vm.openSeedFinder(fromWorkbench = true) }) {
                            Icon(Icons.Default.Explore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("遗迹")
                        }
                        FilledTonalButton(onClick = { vm.openInventoryEditor() }) {
                            Icon(Icons.Default.Backpack, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("物品栏")
                        }
                        FilledTonalIconButton(onClick = { showJumpDialog = true }) {
                            Icon(Icons.Default.LocationOn, contentDescription = "跳转坐标")
                        }
                        FilledTonalIconButton(onClick = { vm.jumpToPlayer() }) {
                            Icon(Icons.Default.MyLocation, contentDescription = "定位玩家")
                        }
                    }
                }
            }
        }
    }

    // Bottom Block / Chunk Inspector Sheet
    state.inspectedBlock?.let { info ->
        ModalBottomSheet(onDismissRequest = { vm.dismissInspectSheet() }) {
            BlockInspectSheetContent(
                info = info,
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
                Text("此操作会删除该区块的全部地形、方块实体与实体数据，下次进入 Minecraft 时将按最新游戏版本重新生成。保存前支持撤销。")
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
        AlertDialog(
            onDismissRequest = { showPushConfirm = false },
            title = { Text("安全原子回写至游戏目录") },
            text = {
                Text(
                    "执行步骤：\n" +
                        "1. 提交沙盒中所有未保存更改\n" +
                        "2. 检测 Minecraft 是否已彻底关闭\n" +
                        "3. 自动将原游戏存档备份为时间戳 .mcworld\n" +
                        "4. 推送至同分区临时目录并精确还原 UID/GID/SELinux 上下文\n" +
                        "5. 原子替换目标存档\n\n确认继续？"
                )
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

@Composable
private fun TopDownMapCanvas(
    state: AppUiState,
    vm: EditorViewModel,
) {
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }
    val revision = state.tileRevision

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

    // Drive viewport tile scheduling strictly from LaunchedEffect (never during Canvas draw!)
    LaunchedEffect(
        state.sessionHandle,
        state.currentDimension,
        state.renderLayer,
        state.showSlimeChunks,
        state.showChunkGrid,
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

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF10131A))
            .onSizeChanged { canvasSize = it }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val cur = vm.state.value
                    val nextPpb = (cur.pixelsPerBlock * zoom).coerceIn(0.35f, 18.0f)
                    val nextX = cur.cameraX - pan.x / nextPpb
                    val nextZ = cur.cameraZ - pan.y / nextPpb
                    vm.updateCamera(nextX, nextZ, nextPpb)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val cur = vm.state.value
                    val cx = canvasSize.width / 2f
                    val cy = canvasSize.height / 2f
                    val worldX = floor(cur.cameraX + (offset.x - cx) / cur.pixelsPerBlock).toInt()
                    val worldZ = floor(cur.cameraZ + (offset.y - cy) / cur.pixelsPerBlock).toInt()
                    vm.inspectWorldBlock(worldX, worldZ)
                }
            },
    ) {
        @Suppress("UNUSED_VARIABLE")
        val revTrigger = revision

        val tileScreenSize = (tileBlocks * ppb).roundToInt().coerceAtLeast(1)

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
                        size = androidx.compose.ui.geometry.Size(tileScreenSize.toFloat(), tileScreenSize.toFloat()),
                    )
                }
            }
        }

        // Seed Finder structure pins overlay (diamond markers)
        if (state.showSeedPinsOnMap && state.seedResults.isNotEmpty()) {
            val path = Path()
            for (sLoc in state.seedResults) {
                if (sLoc.dimension != state.currentDimension) continue
                val sx = (sLoc.blockX - state.cameraX) * ppb + halfW
                val sy = (sLoc.blockZ - state.cameraZ) * ppb + halfH
                if (sx < -28f || sx > size.width + 28f || sy < -28f || sy > size.height + 28f) continue
                val r = if (sLoc.biomeStatus == "verified") 11f else 8.5f
                path.reset()
                path.moveTo(sx, sy - r - 2.5f)
                path.lineTo(sx + r + 2.5f, sy)
                path.lineTo(sx, sy + r + 2.5f)
                path.lineTo(sx - r - 2.5f, sy)
                path.close()
                drawPath(path = path, color = Color.Black.copy(alpha = 0.78f))

                path.reset()
                path.moveTo(sx, sy - r)
                path.lineTo(sx + r, sy)
                path.lineTo(sx, sy + r)
                path.lineTo(sx - r, sy)
                path.close()
                drawPath(path = path, color = Color(sLoc.colorHex))

                if (sLoc.biomeStatus == "verified") {
                    drawCircle(color = Color.White, radius = 3.2f, center = Offset(sx, sy))
                }
            }
        }

        // Markers overlay (Players, Spawn, BlockEntities, Actors)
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

        // Center reticle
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
                "该区块尚未生成或已被标记裁剪。"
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
