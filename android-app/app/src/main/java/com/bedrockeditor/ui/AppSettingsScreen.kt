package com.bedrockeditor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bedrockeditor.BuildConfig
import com.bedrockeditor.render3d.VoxelRenderTier
import com.bedrockeditor.storage.AppPreferences
import com.bedrockeditor.storage.AppThemeMode
import com.bedrockeditor.storage.SeedMapMode

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppSettingsScreen(
    state: AppUiState,
    vm: EditorViewModel,
    onImportTexturePack: () -> Unit = {},
) {
    val prefs = state.appPreferences
    val tex = state.textureStatus
    var showResetConfirm by remember { mutableStateOf(false) }

    BackHandler {
        vm.closeAppSettings()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.closeAppSettings() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Column {
                        Text("MCBEdit 全局设置", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "外观、游戏贴图、地图渲染、ChunkBase 与安全保护",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. 外观与主题
            SettingsSectionCard(icon = Icons.Default.Palette, title = "外观与主题") {
                Text("主题模式", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = prefs.themeMode == mode,
                            onClick = { vm.updateAppPreferences { it.copy(themeMode = mode) } },
                            label = { Text(mode.label) },
                        )
                    }
                }
                SettingsSwitchRow(
                    title = "Material You 动态取色",
                    subtitle = "Android 12+ 自动跟随系统壁纸主题色，关闭后使用 MCBEdit 专属绿松石主题",
                    checked = prefs.dynamicColor,
                    onCheckedChange = { enabled ->
                        vm.updateAppPreferences { it.copy(dynamicColor = enabled) }
                    },
                )
            }

            // 1.5 原版物品贴图 & 自定义材质包覆盖
            SettingsSectionCard(icon = Icons.Default.Image, title = "物品栏原版贴图与材质包") {
                Text(
                    text = buildString {
                        if (tex.bundledCount > 0) {
                            append("已内置原版材质图集（${tex.bundledMappedCount} 个物品与 3D 立体方块，离线免提取）\n")
                            append("内置来源：${tex.bundledSourceLabel}")
                        } else {
                            append("内置原版图集未加载")
                        }
                        if (tex.hasCustomOverride) {
                            append("\n当前已叠加自定义覆盖：${tex.customTextureCount} 张贴图（${tex.customSourceLabel}）")
                        } else {
                            append("\n如需替换风格，可选导入自定义 .mcpack / .zip 材质包进行叠加覆盖。")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(onClick = onImportTexturePack) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (tex.hasCustomOverride) "更换自定义材质包" else "导入自定义材质包 (.mcpack)")
                    }
                    OutlinedButton(onClick = { vm.pullGameTexturesFromDevice() }) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("从本机 APK 覆盖")
                    }
                    if (tex.hasCustomOverride) {
                        OutlinedButton(onClick = { vm.clearGameTextureCache() }) {
                            Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("恢复内置原版材质")
                        }
                    }
                }
            }

            // 2. 地图渲染与默认图层
            SettingsSectionCard(icon = Icons.Default.Map, title = "俯视地图与渲染性能") {
                SettingsSwitchRow(
                    title = "打开地图时默认显示区块网格线",
                    subtitle = "16×16 区块边界线，便于对齐生电建筑与裁剪区块",
                    checked = prefs.defaultShowChunkGrid,
                    onCheckedChange = { v -> vm.updateAppPreferences { it.copy(defaultShowChunkGrid = v) } },
                )
                SettingsSwitchRow(
                    title = "打开地图时默认显示实体与容器图钉",
                    subtitle = "显示玩家位置、世界出生点、箱子方块实体及附近生物",
                    checked = prefs.defaultShowMarkers,
                    onCheckedChange = { v -> vm.updateAppPreferences { it.copy(defaultShowMarkers = v) } },
                )
                SettingsSwitchRow(
                    title = "打开地图时默认显示未探索种子群系底图",
                    subtitle = "在尚未生成的空白区块无缝显示内置 cubiomes 离线群系彩色底图，与已探索 1:1 地形自然衔接",
                    checked = prefs.defaultShowSeedBiomes,
                    onCheckedChange = { v -> vm.updateAppPreferences { it.copy(defaultShowSeedBiomes = v) } },
                )
                SettingsSwitchRow(
                    title = "打开地图时默认叠加种子遗迹图层",
                    subtitle = "在存档俯视地图上实时渲染 22 种像素遗迹图标，并自动按离线群系过滤假阳性坐标",
                    checked = prefs.defaultShowSeedLayer,
                    onCheckedChange = { v -> vm.updateAppPreferences { it.copy(defaultShowSeedLayer = v) } },
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("3D 体素预览默认画质档位（轨道沙盘视角）", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    VoxelRenderTier.entries.forEach { tier ->
                        FilterChip(
                            selected = prefs.default3dRenderTier == tier.nativeId,
                            onClick = { vm.updateAppPreferences { it.copy(default3dRenderTier = tier.nativeId) } },
                            label = { Text(tier.shortLabel) },
                        )
                    }
                }
                val selectedTier = VoxelRenderTier.entries.firstOrNull { it.nativeId == prefs.default3dRenderTier }
                    ?: VoxelRenderTier.FANCY_TRANSPARENT
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            "当前档位：${selectedTier.shortLabel} — ${selectedTier.desc}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            "预览时可在 3D 界面顶部随时一键切换，所有档位均采用轨道沙盘操控。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("瓦片内存缓存上限（越大拖动越丝滑，内存占用略增）", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(256 to "256 块 (~16MB)", 512 to "512 块 (~32MB)", 768 to "768 块 (~48MB)").forEach { (cap, lbl) ->
                        FilterChip(
                            selected = prefs.tileCacheSize == cap,
                            onClick = { vm.updateAppPreferences { it.copy(tileCacheSize = cap) } },
                            label = { Text(lbl) },
                        )
                    }
                }
                OutlinedButton(
                    onClick = { vm.clearRuntimeMapCache() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("立即清理当前地图瓦片缓存")
                }
            }

            // 3. 离线种子地图设置
            SettingsSectionCard(icon = Icons.Default.Explore, title = "离线种子地图与遗迹扫描") {
                Text("种子遗迹图层默认扫描半径", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1500, 3000, 6000, 12000).forEach { r ->
                        FilterChip(
                            selected = prefs.defaultSeedScanRadius == r,
                            onClick = { vm.updateAppPreferences { it.copy(defaultSeedScanRadius = r) } },
                            label = { Text("${r} 格") },
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("外部浏览器核对目标版本（可选）", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AppPreferences.CHUNKBASE_BEDROCK_PLATFORMS.forEach { (id, label) ->
                        FilterChip(
                            selected = prefs.chunkBasePlatform == id,
                            onClick = { vm.updateAppPreferences { it.copy(chunkBasePlatform = id) } },
                            label = { Text(label) },
                        )
                    }
                }
            }

            // 4. 编辑器与安全保护
            SettingsSectionCard(icon = Icons.Default.Security, title = "编辑器、NBT 翻译与安全防护") {
                SettingsSwitchRow(
                    title = "物品附魔默认仅显示合法类型",
                    subtitle = "开启后按原版规则过滤兼容附魔（如剑可附锋利、弓不可附锋利）并自动处理互斥附魔；也可在添加附魔时随时开关",
                    checked = prefs.strictLegalEnchantments,
                    onCheckedChange = { v -> vm.updateAppPreferences { it.copy(strictLegalEnchantments = v) } },
                )
                SettingsSwitchRow(
                    title = "NBT 树显示中文键名与数值翻译",
                    subtitle = "为 150+ 基岩版核心键名、游戏规则、维度与附魔 ID 自动标注中文释义",
                    checked = prefs.nbtShowChineseTranslations,
                    onCheckedChange = { v -> vm.updateAppPreferences { it.copy(nbtShowChineseTranslations = v) } },
                )
                SettingsSwitchRow(
                    title = "显示危险修改项注意事项",
                    subtitle = "在种子、随机刻速度、超限附魔、坐标传送与原始 NBT 编辑处醒目提醒风险",
                    checked = prefs.showDangerWarnings,
                    onCheckedChange = { v -> vm.updateAppPreferences { it.copy(showDangerWarnings = v) } },
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                SettingsSwitchRow(
                    title = "Root 回写前强制检查 Minecraft 进程",
                    subtitle = "防止在游戏运行期间覆盖 LevelDB 导致存档损坏（强烈建议保持开启）",
                    checked = prefs.strictMinecraftRunningCheck,
                    onCheckedChange = { v -> vm.updateAppPreferences { it.copy(strictMinecraftRunningCheck = v) } },
                )
                SettingsSwitchRow(
                    title = "Root 回写前自动备份原存档",
                    subtitle = "每次写回游戏目录前自动在备份库生成时间戳 .mcworld 副本",
                    checked = prefs.autoBackupBeforeRootPush,
                    onCheckedChange = { v -> vm.updateAppPreferences { it.copy(autoBackupBeforeRootPush = v) } },
                )
                if (!prefs.strictMinecraftRunningCheck || !prefs.autoBackupBeforeRootPush) {
                    DangerWarningBanner(
                        title = "安全防护已减弱",
                        message = "关闭进程检测或自动备份将显著提高损坏原存档的风险，仅建议高级用户在确认已手动备份且游戏已彻底退出时关闭。",
                        severity = CautionSeverity.HIGH,
                    )
                }
            }

            // 5. 关于与重置
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("关于 MCBEdit", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "版本：v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) · arm64-v8a\n" +
                            "核心引擎：纯 Rust (Mojang LevelDB / Bedrock NBT / Rayon Tile / Seed Finder)\n" +
                            "GitHub：https://github.com/zhouinzhe/MCBEdit",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { showResetConfirm = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("恢复默认全局设置")
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("恢复默认设置？") },
            text = { Text("将重置主题、地图默认选项、ChunkBase 版本及安全开关为推荐默认值，不会删除任何存档或备份。") },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirm = false
                        vm.resetAppPreferences()
                    },
                ) { Text("确认重置") }
            },
            dismissButton = { TextButton(onClick = { showResetConfirm = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit,
) {
    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
