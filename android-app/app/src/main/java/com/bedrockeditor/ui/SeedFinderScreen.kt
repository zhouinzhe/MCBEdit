package com.bedrockeditor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bedrockeditor.bridge.NativeWorldBridge
import com.bedrockeditor.bridge.StructureLocation
import kotlin.math.roundToInt
import kotlin.random.Random

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SeedFinderScreen(
    state: AppUiState,
    vm: EditorViewModel,
) {
    val allStructureTypes = remember { NativeWorldBridge.structureTypes }
    val clipboard = LocalClipboardManager.current
    val hasOpenWorld = state.sessionHandle > 0

    var seedText by remember(state.seedQueryText) { mutableStateOf(state.seedQueryText) }
    var dim by remember(state.seedQueryDim) { mutableIntStateOf(state.seedQueryDim) }
    var centerXText by remember(state.seedQueryCenterX) { mutableStateOf(state.seedQueryCenterX.toString()) }
    var centerZText by remember(state.seedQueryCenterZ) { mutableStateOf(state.seedQueryCenterZ.toString()) }
    var radius by remember(state.seedQueryRadius) { mutableIntStateOf(state.seedQueryRadius) }
    var selectedIds by remember(state.selectedStructureIds, dim) {
        val forDim = state.selectedStructureIds.filter { id ->
            allStructureTypes.any { it.id == id && it.dimension == dim }
        }.toSet()
        mutableStateOf(
            forDim.ifEmpty {
                allStructureTypes.filter { it.dimension == dim && it.defaultSelected }.map { it.id }.toSet()
            }
        )
    }

    val dimStructures = remember(dim) {
        allStructureTypes.filter { it.dimension == dim }
    }

    val triggerSearch = {
        val cx = centerXText.trim().toIntOrNull() ?: 0
        val cz = centerZText.trim().toIntOrNull() ?: 0
        vm.runSeedStructureSearch(seedText, dim, cx, cz, radius, selectedIds)
    }

    BackHandler {
        vm.closeSeedFinder()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.closeSeedFinder() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Column {
                        Text(
                            "种子与遗迹查询",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            "基岩版 1.18–26.x · 支持 18 种结构定位",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Query Controls Card
            item {
                ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedTextField(
                                value = seedText,
                                onValueChange = { seedText = it },
                                label = { Text("世界种子（数字或文本）") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    seedText = Random.nextLong(-9_999_999_999L, 9_999_999_999L).toString()
                                },
                            ) {
                                Icon(Icons.Default.Casino, contentDescription = "随机种子")
                            }
                        }

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.worldSummary?.seed?.takeIf { it.isNotBlank() }?.let { worldSeed ->
                                AssistChip(
                                    onClick = { seedText = worldSeed },
                                    label = { Text("填入当前存档种子 ($worldSeed)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            }
                            if (hasOpenWorld) {
                                AssistChip(
                                    onClick = {
                                        centerXText = state.cameraX.roundToInt().toString()
                                        centerZText = state.cameraZ.roundToInt().toString()
                                    },
                                    label = { Text("以地图中心为起点") },
                                )
                            }
                            AssistChip(
                                onClick = {
                                    centerXText = "0"
                                    centerZText = "0"
                                },
                                label = { Text("原点 (0, 0)") },
                            )
                        }

                        // Dimension Selector
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(0 to "主世界", 1 to "下界", 2 to "末地").forEach { (d, label) ->
                                FilterChip(
                                    selected = dim == d,
                                    onClick = {
                                        dim = d
                                        selectedIds = allStructureTypes
                                            .filter { it.dimension == d && it.defaultSelected }
                                            .map { it.id }
                                            .toSet()
                                    },
                                    label = { Text(label) },
                                )
                            }
                        }

                        // Center X / Z & Radius
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = centerXText,
                                onValueChange = { centerXText = it },
                                label = { Text("中心 X") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = centerZText,
                                onValueChange = { centerZText = it },
                                label = { Text("中心 Z") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("半径:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            listOf(1500, 3000, 6000, 12000).forEach { r ->
                                FilterChip(
                                    selected = radius == r,
                                    onClick = { radius = r },
                                    label = { Text("${r / 1000.0}".removeSuffix(".0") + "k") },
                                )
                            }
                        }

                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "选择遗迹类型 (${selectedIds.size}/${dimStructures.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { selectedIds = dimStructures.map { it.id }.toSet() }) {
                                    Text("全选")
                                }
                                TextButton(
                                    onClick = {
                                        selectedIds = dimStructures.filter { it.defaultSelected }.map { it.id }.toSet()
                                    },
                                ) {
                                    Text("热门")
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            dimStructures.forEach { st ->
                                val isSelected = st.id in selectedIds
                                FilterChip(
                                    selected = isSelected,
                                    onClick = {
                                        selectedIds = if (isSelected) selectedIds - st.id else selectedIds + st.id
                                    },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(Color(st.colorHex)),
                                        )
                                    },
                                    label = { Text(st.zhName, maxLines = 1) },
                                )
                            }
                        }

                        Button(
                            onClick = triggerSearch,
                            enabled = !state.seedSearching,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.seedSearching) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("正在计算遗迹坐标...")
                            } else {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("开始查询遗迹坐标")
                            }
                        }
                    }
                }
            }

            // Info Banner
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (hasOpenWorld) {
                            "当前已打开存档：对已生成区块会自动读取 LevelDB 真实群系过滤无效点并标注「已验证群系 ✓」；未探索区块显示种子理论候选点。查询结果也会自动以图钉标注在地图上。"
                        } else {
                            "使用基岩版 1.18–26.x 原生区域网格算法（MT19937 + 试炼密室/古迹废墟 Java LCG）。打开存档后可自动结合已探索区块的生物群系进行交叉验证，并一键跳转或传送。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // Results Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "查询结果 (${state.seedResults.size} 个，按距离排序)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (hasOpenWorld && state.seedResults.isNotEmpty()) {
                        TextButton(onClick = { vm.closeSeedFinder() }) {
                            Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("回地图看图钉")
                        }
                    }
                }
            }

            if (state.seedResults.isEmpty()) {
                item {
                    OutlinedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Icons.Default.Explore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp),
                            )
                            Text("输入种子并点击「开始查询遗迹坐标」", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "支持查询村庄、远古城市、试炼密室、林地府邸、海底神殿、掠夺者前哨站、下界要塞、堡垒遗迹、末地城等 18 种结构。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(
                    items = state.seedResults,
                    key = { "${it.structureId}_${it.chunkX}_${it.chunkZ}" },
                ) { loc ->
                    StructureResultCard(
                        loc = loc,
                        hasOpenWorld = hasOpenWorld,
                        onCopyTp = {
                            val cmd = "/tp @s ${loc.blockX} ${loc.suggestedY} ${loc.blockZ}"
                            clipboard.setText(AnnotatedString(cmd))
                            vm.showToast("已复制指令：$cmd")
                        },
                        onJumpMap = { vm.jumpToStructureOnMap(loc) },
                        onTeleportPlayer = {
                            vm.teleportLocalPlayerTo(loc.blockX, loc.suggestedY, loc.blockZ, loc.dimension)
                        },
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun StructureResultCard(
    loc: StructureLocation,
    hasOpenWorld: Boolean,
    onCopyTp: () -> Unit,
    onJumpMap: () -> Unit,
    onTeleportPlayer: () -> Unit,
) {
    val dotColor = Color(loc.colorHex)
    val isVerified = loc.biomeStatus == "verified"

    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        loc.zhName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isVerified) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF15803D).copy(alpha = 0.18f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    Icons.Default.Verified,
                                    contentDescription = null,
                                    tint = Color(0xFF22C55E),
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    "已验证${loc.biomeName?.let { " · $it" } ?: ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF22C55E),
                                    maxLines = 1,
                                )
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                "种子候选",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    "距 ${loc.distance} 格",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Text(
                "坐标 X: ${loc.blockX}, Z: ${loc.blockZ} (建议 Y≈${loc.suggestedY}) · 区块 (${loc.chunkX}, ${loc.chunkZ})",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCopyTp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("复制 /tp", style = MaterialTheme.typography.labelMedium)
                }
                if (hasOpenWorld) {
                    FilledTonalButton(
                        onClick = onJumpMap,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("地图定位", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onTeleportPlayer,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("传送", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
