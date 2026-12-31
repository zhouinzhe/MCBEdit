package com.bedrockeditor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bedrockeditor.R
import com.bedrockeditor.root.RootDiagnostics
import com.bedrockeditor.root.RootWorldMeta
import com.bedrockeditor.storage.BackupRecord
import com.bedrockeditor.storage.SandboxWorldEntry
import com.bedrockeditor.storage.TrashedWorldEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed interface PendingDeleteAction {
    data class MoveSandboxToTrash(val entry: SandboxWorldEntry) : PendingDeleteAction
    data class PermanentDeleteTrash(val entry: TrashedWorldEntry) : PendingDeleteAction
    data object EmptyAllTrash : PendingDeleteAction
    data class DeleteBackup(val record: BackupRecord) : PendingDeleteAction
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: AppUiState,
    vm: EditorViewModel,
    onImportMcworld: () -> Unit,
    onImportFolder: () -> Unit,
    onExportMcworld: (SandboxWorldEntry) -> Unit,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var pendingDelete by remember { mutableStateOf<PendingDeleteAction?>(null) }

    BackHandler(enabled = pendingDelete != null || state.showStashSheet) {
        when {
            pendingDelete != null -> pendingDelete = null
            state.showStashSheet -> vm.setShowStashSheet(false)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_mcbedit_logo),
                            contentDescription = "MCBEdit",
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        )
                        Column {
                            Text("MCBEdit", fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(
                                "Rust 基岩版存档编辑器 · arm64",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { vm.setShowStashSheet(true) }) {
                        BadgedBox(
                            badge = {
                                if (state.buildingStash.isNotEmpty()) {
                                    Badge { Text(state.buildingStash.size.toString()) }
                                }
                            },
                        ) {
                            Icon(Icons.Default.ViewInAr, contentDescription = "跨存档建筑搬家库")
                        }
                    }
                    FilledTonalIconButton(onClick = { vm.openSeedFinder(fromWorkbench = false) }) {
                        Icon(Icons.Default.Explore, contentDescription = "离线种子地图")
                    }
                    IconButton(onClick = { vm.setShowDiagnostics(true) }) {
                        Icon(Icons.Default.Security, contentDescription = "SukiSU Nova / Root 诊断")
                    }
                    IconButton(onClick = onImportMcworld) {
                        Icon(Icons.Default.Download, contentDescription = "导入 .mcworld")
                    }
                    IconButton(onClick = { vm.openAppSettings(fromWorkbench = false) }) {
                        Icon(Icons.Default.Settings, contentDescription = "应用全局设置")
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (state.rootWorlds.isNotEmpty()) {
                                    Badge { Text(state.rootWorlds.size.toString()) }
                                }
                            },
                        ) {
                            Icon(Icons.Default.AdminPanelSettings, contentDescription = null)
                        }
                    },
                    label = { Text("游戏存档") },
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (state.sandboxWorlds.isNotEmpty()) {
                                    Badge { Text(state.sandboxWorlds.size.toString()) }
                                }
                            },
                        ) {
                            Icon(Icons.Default.Inventory2, contentDescription = null)
                        }
                    },
                    label = { Text("本地沙盒") },
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (state.backups.isNotEmpty()) {
                                    Badge { Text(state.backups.size.toString()) }
                                }
                            },
                        ) {
                            Icon(Icons.Default.History, contentDescription = null)
                        }
                    },
                    label = { Text("备份库") },
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (state.trashedWorlds.isNotEmpty()) {
                                    Badge { Text(state.trashedWorlds.size.toString()) }
                                }
                            },
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null)
                        }
                    },
                    label = { Text("回收站") },
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (selectedTab) {
                0 -> RootWorldsTab(state, vm)
                1 -> SandboxWorldsTab(
                    worlds = state.sandboxWorlds,
                    onOpen = { vm.openSandboxWorld(it) },
                    onExport = onExportMcworld,
                    onBackup = { vm.backupWorkspace(it) },
                    onRequestDelete = { pendingDelete = PendingDeleteAction.MoveSandboxToTrash(it) },
                    onImportMcworld = onImportMcworld,
                    onImportFolder = onImportFolder,
                    onCreateDemo = { vm.createDemoWorld() },
                    onOpenSeedFinder = { vm.openSeedFinder(fromWorkbench = false) },
                )
                2 -> BackupsTab(
                    backups = state.backups,
                    onRestore = { vm.restoreBackup(it) },
                    onRequestDelete = { pendingDelete = PendingDeleteAction.DeleteBackup(it) },
                )
                3 -> RecycleBinTab(
                    trashed = state.trashedWorlds,
                    onRestore = { vm.restoreTrashedWorld(it) },
                    onRequestPermanentDelete = { pendingDelete = PendingDeleteAction.PermanentDeleteTrash(it) },
                    onRequestEmptyTrash = { pendingDelete = PendingDeleteAction.EmptyAllTrash },
                )
            }
        }
    }

    if (state.showDiagnosticsDialog) {
        RootDiagnosticsDialog(
            state = state,
            onDismiss = { vm.setShowDiagnostics(false) },
            onRefresh = { vm.refreshRootDiagnostics() },
            onAddPackage = { vm.addCustomPackage(it) },
            onRemovePackage = { vm.removeCustomPackage(it) },
        )
    }

    if (state.showStashSheet) {
        BuildingStashSheet(
            clips = state.buildingStash,
            hasOpenWorld = false,
            onDismiss = { vm.setShowStashSheet(false) },
            onPlaceOnMap = { clip -> vm.startPasteFromClip(clip) },
            onPreview3d = { clip -> vm.openVoxelPreviewForClip(clip, fromPasteMode = false) },
            onDelete = { clip -> vm.deleteStashClip(clip) },
        )
    }

    pendingDelete?.let { action ->
        when (action) {
            is PendingDeleteAction.MoveSandboxToTrash -> ConfirmDeleteDialog(
                title = "移入回收站",
                targetName = action.entry.worldName,
                description = "将沙盒中的「${action.entry.worldName}」（${formatSize(action.entry.sizeBytes)}）移入回收站，不会影响游戏原始存档。可在「回收站」中随时一键还原。",
                confirmLabel = "移入回收站",
                isPermanent = false,
                onConfirm = {
                    pendingDelete = null
                    vm.moveWorkspaceToTrash(action.entry)
                },
                onDismiss = { pendingDelete = null },
            )
            is PendingDeleteAction.PermanentDeleteTrash -> ConfirmDeleteDialog(
                title = "彻底删除存档",
                targetName = action.entry.worldName,
                description = "将从回收站永久删除「${action.entry.worldName}」（${formatSize(action.entry.sizeBytes)}），删除后不可恢复，确认继续？",
                confirmLabel = "彻底删除",
                isPermanent = true,
                onConfirm = {
                    pendingDelete = null
                    vm.permanentlyDeleteTrashedWorld(action.entry)
                },
                onDismiss = { pendingDelete = null },
            )
            PendingDeleteAction.EmptyAllTrash -> ConfirmDeleteDialog(
                title = "清空回收站",
                targetName = "全部 ${state.trashedWorlds.size} 个已删除存档",
                description = "将永久清空回收站内的全部 ${state.trashedWorlds.size} 个存档副本，释放存储空间且不可恢复，确认继续？",
                confirmLabel = "确认清空",
                isPermanent = true,
                onConfirm = {
                    pendingDelete = null
                    vm.emptyTrash()
                },
                onDismiss = { pendingDelete = null },
            )
            is PendingDeleteAction.DeleteBackup -> ConfirmDeleteDialog(
                title = "删除备份文件",
                targetName = action.record.fileName,
                description = "将永久删除备份文件「${action.record.fileName}」（${formatSize(action.record.sizeBytes)}），删除后无法恢复，确认继续？",
                confirmLabel = "确认删除",
                isPermanent = true,
                onConfirm = {
                    pendingDelete = null
                    vm.deleteBackup(action.record)
                },
                onDismiss = { pendingDelete = null },
            )
        }
    }
}

/**
 * Clean single-step Material 3 confirmation dialog for deletion / Recycle Bin actions.
 */
@Composable
private fun ConfirmDeleteDialog(
    title: String,
    targetName: String,
    description: String,
    confirmLabel: String,
    isPermanent: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                if (isPermanent) Icons.Default.DeleteForever else Icons.Default.DeleteOutline,
                contentDescription = null,
                tint = if (isPermanent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isPermanent) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ) {
                    Text(
                        targetName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isPermanent) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                    )
                }
                Text(description, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            Button(
                colors = if (isPermanent) {
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.buttonColors()
                },
                onClick = onConfirm,
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
private fun RootWorldsTab(
    state: AppUiState,
    vm: EditorViewModel,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ElevatedCard(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "SukiSU Nova / KernelSU / Magisk 安全直连",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        "仅按需授权，不干扰 Root 隐藏；拉取至应用沙盒后由非特权 Rust 引擎编辑，回写前自动备份并精确还原 UID/GID 与 SELinux 上下文。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.rootDiagnostics?.let { diag ->
                        if (diag.minecraftRunning) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "检测到 Minecraft 正在运行，请先彻底关闭游戏再读写存档！",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.connectAndScanRoot() }) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.rootConnected) "重新扫描存档" else "授权并扫描游戏存档")
                        }
                        OutlinedButton(onClick = { vm.setShowDiagnostics(true) }) {
                            Text("环境诊断")
                        }
                    }
                }
            }
        }

        if (state.rootWorlds.isEmpty()) {
            item {
                OutlinedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            if (state.rootConnected) "暂未在白名单游戏路径中发现存档" else "尚未连接 RootService",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            "• 请确认在 SukiSU Nova 中已为本应用授予 Root 权限；若扫描不到外部存储存档，可在 SukiSU Nova -> 应用配置(App Profile) 中将挂载命名空间设为 Global。\n• 也可切换到底部「本地沙盒」导入 .mcworld 或生成演示世界体验。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(state.rootWorlds, key = { it.fullPath }) { world ->
                RootWorldCard(world = world, onPullAndEdit = { vm.pullRootWorldAndOpen(world) })
            }
        }
    }
}

@Composable
private fun RootWorldCard(world: RootWorldMeta, onPullAndEdit: () -> Unit) {
    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    world.worldName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${world.packageName} · ${world.storageArea} · ${formatSize(world.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "目录：${world.folderName} · ${formatTime(world.lastModifiedMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(10.dp))
            FilledTonalButton(onClick = onPullAndEdit) {
                Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("拉取编辑")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SandboxWorldsTab(
    worlds: List<SandboxWorldEntry>,
    onOpen: (SandboxWorldEntry) -> Unit,
    onExport: (SandboxWorldEntry) -> Unit,
    onBackup: (SandboxWorldEntry) -> Unit,
    onRequestDelete: (SandboxWorldEntry) -> Unit,
    onImportMcworld: () -> Unit,
    onImportFolder: () -> Unit,
    onCreateDemo: () -> Unit,
    onOpenSeedFinder: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onImportMcworld) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导入 .mcworld")
                }
                OutlinedButton(onClick = onImportFolder) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导入目录")
                }
                FilledTonalButton(onClick = onOpenSeedFinder) {
                    Icon(Icons.Default.Explore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("种子遗迹查询")
                }
                FilledTonalButton(onClick = onCreateDemo) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("26.x 演示世界")
                }
            }
        }

        if (worlds.isEmpty()) {
            item {
                OutlinedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("沙盒工作区为空", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "支持免 Root 导入 .mcworld / 存档目录，或一键生成 26.x 演示世界测试俯视地图、物品栏附魔、种子遗迹查询与 NBT 树编辑。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(worlds, key = { it.workspaceId }) { entry ->
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    entry.worldName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val sourceLabel = when (entry.sourceType) {
                                    "ROOT_SYNC" -> "Root 同步 (${entry.linkedPackage ?: "MCBE"})"
                                    "SAF_MCWORLD" -> ".mcworld 导入"
                                    "SAF_FOLDER" -> "SAF 目录导入"
                                    else -> "内置演示世界"
                                }
                                Text(
                                    "$sourceLabel · ${formatSize(entry.sizeBytes)} · ${formatTime(entry.lastSyncedMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = { onOpen(entry) }) {
                                Text("打开")
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onExport(entry) }) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("导出")
                                }
                                OutlinedButton(onClick = { onBackup(entry) }) {
                                    Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("备份")
                                }
                            }
                            IconButton(onClick = { onRequestDelete(entry) }) {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = "移入回收站",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupsTab(
    backups: List<BackupRecord>,
    onRestore: (BackupRecord) -> Unit,
    onRequestDelete: (BackupRecord) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (backups.isEmpty()) {
            item {
                OutlinedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text("暂无备份记录", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "每次 Root 安全回写前都会自动生成时间戳 .mcworld 备份，防止意外损坏原存档。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(backups, key = { it.filePath }) { rec ->
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rec.fileName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "${formatSize(rec.sizeBytes)} · ${formatTime(rec.createdAtMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row {
                            IconButton(onClick = { onRestore(rec) }) {
                                Icon(Icons.Default.Restore, contentDescription = "恢复到沙盒")
                            }
                            IconButton(onClick = { onRequestDelete(rec) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除备份", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecycleBinTab(
    trashed: List<TrashedWorldEntry>,
    onRestore: (TrashedWorldEntry) -> Unit,
    onRequestPermanentDelete: (TrashedWorldEntry) -> Unit,
    onRequestEmptyTrash: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (trashed.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "回收站中有 ${trashed.size} 个存档（可随时还原）",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onRequestEmptyTrash,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("清空回收站")
                    }
                }
            }
        }

        if (trashed.isEmpty()) {
            item {
                OutlinedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("回收站为空", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "在「本地沙盒」中删除存档时，确认后将安全暂存到此处，可随时一键还原，防止误删。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(trashed, key = { it.workspaceId }) { item ->
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                item.worldName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${formatSize(item.sizeBytes)} · 移入于 ${formatTime(item.trashedAtMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilledTonalButton(onClick = { onRestore(item) }) {
                                Icon(Icons.Default.RestoreFromTrash, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("还原")
                            }
                            IconButton(onClick = { onRequestPermanentDelete(item) }) {
                                Icon(
                                    Icons.Default.DeleteForever,
                                    contentDescription = "彻底删除",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RootDiagnosticsDialog(
    state: AppUiState,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onAddPackage: (String) -> Unit,
    onRemovePackage: (String) -> Unit,
) {
    var customPkg by remember { mutableStateOf("") }
    val diag: RootDiagnostics? = state.rootDiagnostics

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Security, contentDescription = null) },
        title = { Text("SukiSU Nova / Root 安全诊断") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (diag == null) {
                    Text(
                        "尚未连接 RootService。点击下方「立即检测」仅会在已授权时读取当前权限与命名空间状态。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Text("管理器：${diag.rootManagerHint}", style = MaterialTheme.typography.bodyMedium)
                    Text("UID/GID：${diag.uid} / ${diag.gid}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "SELinux：${if (diag.selinuxEnforcing) "Enforcing" else "Permissive"} (${diag.selinuxContext})",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "挂载命名空间：${if (diag.isGlobalMountNamespace) "Global（推荐）" else "Inherited / Individual"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (diag.isGlobalMountNamespace) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                    Text(
                        "关键 Capabilities：CHOWN=${flagText(diag.capChown)}, DAC=${flagText(diag.capDacOverride)}, FOWNER=${flagText(diag.capFowner)}, SETUID=${flagText(diag.capSetuid)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (diag.accessibleWorldRoots.isNotEmpty()) {
                        Text(
                            "可访问路径：\n" + diag.accessibleWorldRoots.joinToString("\n"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    diag.advisories.forEach { tip ->
                        Text("• $tip", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text("白名单扫描包名", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.targetPackages.forEach { pkg ->
                        AssistChip(
                            onClick = { onRemovePackage(pkg) },
                            label = { Text("$pkg ×", style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = customPkg,
                        onValueChange = { customPkg = it },
                        label = { Text("添加自定义包名") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = {
                            if (customPkg.isNotBlank()) {
                                onAddPackage(customPkg)
                                customPkg = ""
                            }
                        },
                    ) {
                        Text("添加")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onRefresh) {
                Text("立即检测")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

private fun flagText(ok: Boolean): String = if (ok) "✓" else "✗"

private fun formatSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "${bytes} B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "-"
    return SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(ms))
}
