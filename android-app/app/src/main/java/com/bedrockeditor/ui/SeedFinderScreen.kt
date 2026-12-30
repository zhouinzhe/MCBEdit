package com.bedrockeditor.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bedrockeditor.bridge.NativeWorldBridge
import com.bedrockeditor.bridge.StructureLocation
import com.bedrockeditor.bridge.StructureTypeInfo
import com.bedrockeditor.storage.AppPreferences
import com.bedrockeditor.storage.SeedMapMode
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Compact 1-character ChunkBase-style emblem for each Bedrock structure type.
 */
internal fun structureEmblem(structureId: String): String = when (structureId) {
    "village" -> "村"
    "ancient_city" -> "古"
    "trial_chamber" -> "试"
    "mansion" -> "府"
    "ocean_monument" -> "殿"
    "pillager_outpost" -> "哨"
    "desert_temple" -> "沙"
    "jungle_temple" -> "丛"
    "swamp_hut" -> "巫"
    "igloo" -> "雪"
    "trail_ruins" -> "迹"
    "shipwreck" -> "船"
    "ocean_ruins" -> "海"
    "ruined_portal", "ruined_portal_nether" -> "门"
    "nether_fortress" -> "要"
    "bastion" -> "堡"
    "end_city" -> "末"
    else -> "遗"
}

/**
 * Reusable ChunkBase-style circular structure pin badge renderer for both the
 * standalone Seed Map canvas and the World Map workbench overlay.
 */
internal fun DrawScope.drawChunkBaseStructurePin(
    loc: StructureLocation,
    sx: Float,
    sy: Float,
    densityPx: Float,
    selected: Boolean,
    showLabel: Boolean,
    emblemPaint: Paint,
    labelFillPaint: Paint,
    labelStrokePaint: Paint,
) {
    val isVerified = loc.biomeStatus == "verified"
    val baseRadius = (if (selected) 15.5f else if (isVerified) 12.5f else 11f) * densityPx
    val fillColor = Color(loc.colorHex)

    // Selection glow ring
    if (selected) {
        drawCircle(
            color = Color(0xFFFACC15).copy(alpha = 0.38f),
            radius = baseRadius + 6f * densityPx,
            center = Offset(sx, sy),
        )
    }

    // Verified biome emerald outer halo
    if (isVerified) {
        drawCircle(
            color = Color(0xFF22C55E),
            radius = baseRadius + 2.8f * densityPx,
            center = Offset(sx, sy),
        )
    }

    // Dark drop shadow + crisp white border + colored circular medallion
    drawCircle(
        color = Color.Black.copy(alpha = 0.65f),
        radius = baseRadius + 1.8f * densityPx,
        center = Offset(sx, sy + 1.2f * densityPx),
    )
    drawCircle(
        color = if (selected) Color(0xFFFACC15) else Color.White,
        radius = baseRadius + 1.4f * densityPx,
        center = Offset(sx, sy),
    )
    drawCircle(
        color = fillColor,
        radius = baseRadius,
        center = Offset(sx, sy),
    )

    // Centered 1-char Chinese emblem
    val canvas = drawContext.canvas.nativeCanvas
    emblemPaint.textSize = (if (selected) 12.5f else 10.5f) * densityPx
    val fm = emblemPaint.fontMetrics
    val textY = sy - (fm.ascent + fm.descent) / 2f
    canvas.drawText(structureEmblem(loc.structureId), sx, textY, emblemPaint)

    if (showLabel) {
        val label = if (selected) "${loc.zhName} (${loc.blockX}, ${loc.blockZ})" else loc.zhName
        val ly = sy + baseRadius + 12f * densityPx
        canvas.drawText(label, sx, ly, labelStrokePaint)
        canvas.drawText(label, sx, ly, labelFillPaint)
    }
}

internal fun createStructureEmblemPaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = android.graphics.Color.WHITE
    textAlign = Paint.Align.CENTER
    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    setShadowLayer(2f, 0f, 1f, android.graphics.Color.argb(190, 0, 0, 0))
}

internal fun createStructureLabelFillPaint(densityPx: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = android.graphics.Color.WHITE
    textSize = 10.5f * densityPx
    textAlign = Paint.Align.CENTER
    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
}

internal fun createStructureLabelStrokePaint(densityPx: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = android.graphics.Color.argb(220, 12, 16, 22)
    textSize = 10.5f * densityPx
    textAlign = Paint.Align.CENTER
    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    style = Paint.Style.STROKE
    strokeWidth = 3.2f * densityPx
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeedFinderScreen(
    state: AppUiState,
    vm: EditorViewModel,
) {
    val allStructureTypes = remember { NativeWorldBridge.structureTypes }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val hasOpenWorld = state.sessionHandle > 0

    var seedText by remember(state.seedQueryText) { mutableStateOf(state.seedQueryText) }
    var dim by remember(state.seedQueryDim) { mutableIntStateOf(state.seedQueryDim) }
    var mapCenterX by remember(state.seedQueryCenterX) { mutableFloatStateOf(state.seedQueryCenterX.toFloat()) }
    var mapCenterZ by remember(state.seedQueryCenterZ) { mutableFloatStateOf(state.seedQueryCenterZ.toFloat()) }
    // Seed map default scale: ~0.08 px/block (shows ~5000 blocks across a 400dp phone screen like ChunkBase)
    var pixelsPerBlock by remember { mutableFloatStateOf(0.085f) }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }
    var showListView by remember { mutableStateOf(false) }
    var selectedPin by remember { mutableStateOf<StructureLocation?>(null) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var webReloadNonce by remember { mutableIntStateOf(0) }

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

    val currentChunkBaseUrl = remember(
        seedText,
        dim,
        mapCenterX.roundToInt(),
        mapCenterZ.roundToInt(),
        state.appPreferences.chunkBasePlatform,
    ) {
        vm.buildChunkBaseUrl(
            seed = seedText.ifBlank { state.worldSummary?.seed ?: "0" },
            dim = dim,
            x = mapCenterX.roundToInt(),
            z = mapCenterZ.roundToInt(),
            platformOverride = state.appPreferences.chunkBasePlatform,
        )
    }

    // Auto-calculate visible radius from canvas size & zoom for smooth ChunkBase panning
    val viewportRadiusBlocks = remember(canvasSize, pixelsPerBlock) {
        if (canvasSize.width <= 1 || canvasSize.height <= 1) {
            state.appPreferences.defaultSeedScanRadius
        } else {
            val maxHalfPx = max(canvasSize.width, canvasSize.height) / 2f
            ((maxHalfPx / pixelsPerBlock) * 1.45f).roundToInt().coerceIn(1500, 48000)
        }
    }
    val bucketStep = remember(viewportRadiusBlocks) { (viewportRadiusBlocks / 3).coerceAtLeast(512) }
    val bucketX = floor(mapCenterX / bucketStep).toInt()
    val bucketZ = floor(mapCenterZ / bucketStep).toInt()

    // Debounced auto-refresh on pan/zoom/seed/dimension/filter changes when in NATIVE_LAYER mode
    LaunchedEffect(
        state.seedMapMode,
        seedText,
        dim,
        bucketX,
        bucketZ,
        viewportRadiusBlocks / 512,
        selectedIds,
    ) {
        if (state.seedMapMode != SeedMapMode.NATIVE_LAYER) return@LaunchedEffect
        val clean = seedText.trim()
        if (clean.isEmpty() || selectedIds.isEmpty()) return@LaunchedEffect
        delay(220)
        vm.runSeedStructureSearch(
            seed = clean,
            dim = dim,
            centerX = mapCenterX.roundToInt(),
            centerZ = mapCenterZ.roundToInt(),
            radius = viewportRadiusBlocks,
            structureIds = selectedIds,
            enableMapOverlay = hasOpenWorld,
        )
    }

    BackHandler {
        when {
            showJumpDialog -> showJumpDialog = false
            selectedPin != null -> selectedPin = null
            showListView -> showListView = false
            else -> vm.closeSeedFinder()
        }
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
                            "种子地图 (Seed Map)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            if (state.seedMapMode == SeedMapMode.NATIVE_LAYER) {
                                "ChunkBase 风格离线图层 · 18 种基岩结构"
                            } else {
                                "ChunkBase 在线地图 · ${state.appPreferences.chunkBasePlatform}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (state.seedMapMode == SeedMapMode.NATIVE_LAYER) {
                        IconButton(onClick = { showListView = !showListView }) {
                            Icon(
                                imageVector = if (showListView) Icons.Default.Map else Icons.AutoMirrored.Filled.List,
                                contentDescription = if (showListView) "切回图层地图" else "切到坐标列表",
                            )
                        }
                    } else {
                        IconButton(onClick = { webReloadNonce++ }) {
                            Icon(Icons.Default.Refresh, contentDescription = "重新加载 ChunkBase")
                        }
                        IconButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentChunkBaseUrl)))
                                }.onFailure {
                                    vm.showToast("无法打开外部浏览器")
                                }
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "用外部浏览器打开")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Compact Seed & Dimension Control Strip
            Surface(
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = seedText,
                            onValueChange = { seedText = it },
                            placeholder = { Text("输入数字或文本种子", maxLines = 1) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = {
                                seedText = Random.nextLong(-9_999_999_999L, 9_999_999_999L).toString()
                                selectedPin = null
                            },
                        ) {
                            Icon(Icons.Default.Casino, contentDescription = "随机种子")
                        }
                        state.worldSummary?.seed?.takeIf { it.isNotBlank() && it != seedText.trim() }?.let { worldSeed ->
                            AssistChip(
                                onClick = {
                                    seedText = worldSeed
                                    selectedPin = null
                                },
                                label = { Text("当前存档", maxLines = 1) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0 to "主世界", 1 to "下界", 2 to "末地").forEach { (d, label) ->
                                FilterChip(
                                    selected = dim == d,
                                    onClick = {
                                        dim = d
                                        selectedPin = null
                                        selectedIds = allStructureTypes
                                            .filter { it.dimension == d && it.defaultSelected }
                                            .map { it.id }
                                            .toSet()
                                    },
                                    label = { Text(label, maxLines = 1) },
                                )
                            }
                        }
                        Text(
                            "(${mapCenterX.roundToInt()}, ${mapCenterZ.roundToInt()})",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Dual-Mode Tab Switcher: Native Offline Layer vs ChunkBase Online
            val activeTabIdx = if (state.seedMapMode == SeedMapMode.NATIVE_LAYER) 0 else 1
            PrimaryTabRow(selectedTabIndex = activeTabIdx) {
                Tab(
                    selected = activeTabIdx == 0,
                    onClick = { vm.setSeedMapMode(SeedMapMode.NATIVE_LAYER) },
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Default.Explore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("原生离线图层", maxLines = 1)
                        }
                    },
                )
                Tab(
                    selected = activeTabIdx == 1,
                    onClick = { vm.setSeedMapMode(SeedMapMode.CHUNKBASE_WEB) },
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("ChunkBase 在线", maxLines = 1)
                        }
                    },
                )
            }

            when (state.seedMapMode) {
                SeedMapMode.NATIVE_LAYER -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            if (showListView) {
                                SeedResultsListView(
                                    results = state.seedResults,
                                    hasOpenWorld = hasOpenWorld,
                                    searching = state.seedSearching,
                                    onCopyTp = { loc ->
                                        val cmd = "/tp @s ${loc.blockX} ${loc.suggestedY} ${loc.blockZ}"
                                        clipboard.setText(AnnotatedString(cmd))
                                        vm.showToast("已复制指令：$cmd")
                                    },
                                    onLocateOnSeedMap = { loc ->
                                        mapCenterX = loc.blockX.toFloat()
                                        mapCenterZ = loc.blockZ.toFloat()
                                        pixelsPerBlock = pixelsPerBlock.coerceAtLeast(0.16f)
                                        selectedPin = loc
                                        showListView = false
                                    },
                                    onJumpWorldMap = { vm.jumpToStructureOnMap(it) },
                                    onTeleportPlayer = { loc ->
                                        vm.teleportLocalPlayerTo(loc.blockX, loc.suggestedY, loc.blockZ, loc.dimension)
                                    },
                                    onOpenInChunkBase = { loc ->
                                        mapCenterX = loc.blockX.toFloat()
                                        mapCenterZ = loc.blockZ.toFloat()
                                        vm.setSeedMapMode(SeedMapMode.CHUNKBASE_WEB)
                                    },
                                )
                            } else {
                                NativeSeedMapLayerCanvas(
                                    dim = dim,
                                    seedText = seedText,
                                    results = state.seedResults,
                                    markers = if (hasOpenWorld && dim == state.currentDimension) state.markers else emptyList(),
                                    centerX = mapCenterX,
                                    centerZ = mapCenterZ,
                                    pixelsPerBlock = pixelsPerBlock,
                                    selectedPin = selectedPin,
                                    onCanvasSizeChanged = { canvasSize = it },
                                    onTransform = { nextX, nextZ, nextPpb ->
                                        mapCenterX = nextX
                                        mapCenterZ = nextZ
                                        pixelsPerBlock = nextPpb
                                    },
                                    onSelectPin = { selectedPin = it },
                                )

                                // Top-Start Status Pill (Count + Scanning Spinner)
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                                    tonalElevation = 4.dp,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (state.seedSearching) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(13.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        }
                                        val verifiedCount = state.seedResults.count { it.biomeStatus == "verified" }
                                        Text(
                                            text = if (seedText.isBlank()) {
                                                "请输入上方种子"
                                            } else if (hasOpenWorld && verifiedCount > 0) {
                                                "遗迹 ${state.seedResults.size} · 已验群系 $verifiedCount"
                                            } else {
                                                "视野内遗迹 ${state.seedResults.size} 个"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }

                                // Top-End Map Zoom & Quick Jump Controls
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    horizontalAlignment = Alignment.End,
                                ) {
                                    FilledTonalIconButton(
                                        onClick = { pixelsPerBlock = (pixelsPerBlock * 1.55f).coerceIn(0.015f, 1.5f) },
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = "放大")
                                    }
                                    FilledTonalIconButton(
                                        onClick = { pixelsPerBlock = (pixelsPerBlock * 0.65f).coerceIn(0.015f, 1.5f) },
                                    ) {
                                        Icon(Icons.Default.Remove, contentDescription = "缩小")
                                    }
                                    FilledTonalIconButton(onClick = { showJumpDialog = true }) {
                                        Icon(Icons.Default.LocationOn, contentDescription = "跳转坐标")
                                    }
                                    FilledTonalIconButton(
                                        onClick = {
                                            if (hasOpenWorld) {
                                                mapCenterX = state.cameraX
                                                mapCenterZ = state.cameraZ
                                            } else {
                                                mapCenterX = 0f
                                                mapCenterZ = 0f
                                            }
                                            selectedPin = null
                                        },
                                    ) {
                                        Icon(Icons.Default.MyLocation, contentDescription = "回原点/玩家")
                                    }
                                }

                                // Selected Structure Floating ChunkBase Tooltip Card
                                selectedPin?.let { pin ->
                                    StructurePinPopupCard(
                                        loc = pin,
                                        hasOpenWorld = hasOpenWorld,
                                        onDismiss = { selectedPin = null },
                                        onCopyTp = {
                                            val cmd = "/tp @s ${pin.blockX} ${pin.suggestedY} ${pin.blockZ}"
                                            clipboard.setText(AnnotatedString(cmd))
                                            vm.showToast("已复制指令：$cmd")
                                        },
                                        onJumpWorldMap = { vm.jumpToStructureOnMap(pin) },
                                        onTeleportPlayer = {
                                            vm.teleportLocalPlayerTo(pin.blockX, pin.suggestedY, pin.blockZ, pin.dimension)
                                        },
                                        onOpenChunkBase = {
                                            mapCenterX = pin.blockX.toFloat()
                                            mapCenterZ = pin.blockZ.toFloat()
                                            vm.setSeedMapMode(SeedMapMode.CHUNKBASE_WEB)
                                        },
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(10.dp),
                                    )
                                }
                            }
                        }

                        // Bottom ChunkBase-Style Horizontal Structure Filter Dock
                        StructureFilterDock(
                            structures = dimStructures,
                            selectedIds = selectedIds,
                            onToggle = { id ->
                                selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                            },
                            onSelectPopular = {
                                selectedIds = dimStructures.filter { it.defaultSelected }.map { it.id }.toSet()
                            },
                            onSelectAll = {
                                selectedIds = dimStructures.map { it.id }.toSet()
                            },
                        )
                    }
                }

                SeedMapMode.CHUNKBASE_WEB -> {
                    ChunkBaseOnlineWebPane(
                        url = currentChunkBaseUrl,
                        platform = state.appPreferences.chunkBasePlatform,
                        reloadNonce = webReloadNonce,
                        onSelectPlatform = { nextPlatform ->
                            vm.updateAppPreferences { it.copy(chunkBasePlatform = nextPlatform) }
                        },
                        onSwitchOffline = { vm.setSeedMapMode(SeedMapMode.NATIVE_LAYER) },
                        onOpenExternal = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentChunkBaseUrl)))
                            }.onFailure {
                                vm.showToast("无法打开外部浏览器")
                            }
                        },
                    )
                }
            }
        }
    }

    if (showJumpDialog) {
        var xInput by remember { mutableStateOf(mapCenterX.roundToInt().toString()) }
        var zInput by remember { mutableStateOf(mapCenterZ.roundToInt().toString()) }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("跳转种子地图坐标") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = xInput, onValueChange = { xInput = it }, label = { Text("X 坐标") }, singleLine = true)
                    OutlinedTextField(value = zInput, onValueChange = { zInput = it }, label = { Text("Z 坐标") }, singleLine = true)
                    TextButton(
                        onClick = {
                            mapCenterX = 0f
                            mapCenterZ = 0f
                            showJumpDialog = false
                        },
                    ) { Text("跳转到世界原点 (0, 0)") }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        mapCenterX = (xInput.trim().toIntOrNull() ?: 0).toFloat()
                        mapCenterZ = (zInput.trim().toIntOrNull() ?: 0).toFloat()
                        showJumpDialog = false
                    },
                ) { Text("跳转") }
            },
            dismissButton = { TextButton(onClick = { showJumpDialog = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun NativeSeedMapLayerCanvas(
    dim: Int,
    seedText: String,
    results: List<StructureLocation>,
    markers: List<com.bedrockeditor.bridge.MapMarker>,
    centerX: Float,
    centerZ: Float,
    pixelsPerBlock: Float,
    selectedPin: StructureLocation?,
    onCanvasSizeChanged: (IntSize) -> Unit,
    onTransform: (Float, Float, Float) -> Unit,
    onSelectPin: (StructureLocation?) -> Unit,
) {
    val densityPx = LocalDensity.current.density
    val emblemPaint = remember { createStructureEmblemPaint() }
    val labelFillPaint = remember(densityPx) { createStructureLabelFillPaint(densityPx) }
    val labelStrokePaint = remember(densityPx) { createStructureLabelStrokePaint(densityPx) }
    val axisPaint = remember(densityPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(185, 195, 210, 225)
            textSize = 9.5f * densityPx
            typeface = Typeface.MONOSPACE
        }
    }

    var localSize by remember { mutableStateOf(IntSize(1, 1)) }
    val bgColor = when (dim) {
        1 -> Color(0xFF1F1215)
        2 -> Color(0xFF161322)
        else -> Color(0xFF101917)
    }
    val gridColor = when (dim) {
        1 -> Color(0xFF42232A)
        2 -> Color(0xFF33294E)
        else -> Color(0xFF213630)
    }

    // Keep latest values for gesture handlers without resetting pointerInput
    val latestCenterX = remember { mutableFloatStateOf(centerX) }
    val latestCenterZ = remember { mutableFloatStateOf(centerZ) }
    val latestPpb = remember { mutableFloatStateOf(pixelsPerBlock) }
    val latestResults = remember { mutableStateOf(results) }
    latestCenterX.floatValue = centerX
    latestCenterZ.floatValue = centerZ
    latestPpb.floatValue = pixelsPerBlock
    latestResults.value = results

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .onSizeChanged {
                localSize = it
                onCanvasSizeChanged(it)
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextPpb = (latestPpb.floatValue * zoom).coerceIn(0.015f, 1.5f)
                    val nextX = latestCenterX.floatValue - pan.x / nextPpb
                    val nextZ = latestCenterZ.floatValue - pan.y / nextPpb
                    onTransform(nextX, nextZ, nextPpb)
                }
            }
            .pointerInput(densityPx) {
                detectTapGestures { offset ->
                    val halfW = localSize.width / 2f
                    val halfH = localSize.height / 2f
                    val cx = latestCenterX.floatValue
                    val cz = latestCenterZ.floatValue
                    val ppb = latestPpb.floatValue
                    val hitRadiusPx = 28f * densityPx

                    var closest: StructureLocation? = null
                    var bestDist = hitRadiusPx
                    for (loc in latestResults.value) {
                        val sx = (loc.blockX - cx) * ppb + halfW
                        val sy = (loc.blockZ - cz) * ppb + halfH
                        val d = hypot(offset.x - sx, offset.y - sy)
                        if (d < bestDist) {
                            bestDist = d
                            closest = loc
                        }
                    }
                    onSelectPin(closest)
                }
            },
    ) {
        val halfW = size.width / 2f
        val halfH = size.height / 2f

        val minWorldX = centerX - halfW / pixelsPerBlock
        val maxWorldX = centerX + halfW / pixelsPerBlock
        val minWorldZ = centerZ - halfH / pixelsPerBlock
        val maxWorldZ = centerZ + halfH / pixelsPerBlock

        // Choose ChunkBase-like coordinate grid step (target ~95dp spacing)
        val targetWorldStep = (95f * densityPx) / pixelsPerBlock
        val gridStep = listOf(64, 128, 256, 512, 1024, 2048, 4096, 8192, 16384)
            .firstOrNull { it >= targetWorldStep } ?: 16384

        // Draw vertical & horizontal coordinate grid lines
        val startGx = (floor(minWorldX / gridStep).toInt()) * gridStep
        val endGx = (ceil(maxWorldX / gridStep).toInt()) * gridStep
        val startGz = (floor(minWorldZ / gridStep).toInt()) * gridStep
        val endGz = (ceil(maxWorldZ / gridStep).toInt()) * gridStep

        val native = drawContext.canvas.nativeCanvas
        var gx = startGx
        while (gx <= endGx) {
            val sx = (gx - centerX) * pixelsPerBlock + halfW
            val isAxis = gx == 0
            drawLine(
                color = if (isAxis) Color(0xFF4ADE80).copy(alpha = 0.45f) else gridColor,
                start = Offset(sx, 0f),
                end = Offset(sx, size.height),
                strokeWidth = if (isAxis) 1.8f * densityPx else 1f,
            )
            if (sx in 36f * densityPx..(size.width - 28f * densityPx)) {
                axisPaint.textAlign = Paint.Align.CENTER
                native.drawText("$gx", sx, size.height - 8f * densityPx, axisPaint)
            }
            gx += gridStep
        }

        var gz = startGz
        while (gz <= endGz) {
            val sy = (gz - centerZ) * pixelsPerBlock + halfH
            val isAxis = gz == 0
            drawLine(
                color = if (isAxis) Color(0xFF4ADE80).copy(alpha = 0.45f) else gridColor,
                start = Offset(0f, sy),
                end = Offset(size.width, sy),
                strokeWidth = if (isAxis) 1.8f * densityPx else 1f,
            )
            if (sy in 36f * densityPx..(size.height - 26f * densityPx)) {
                axisPaint.textAlign = Paint.Align.LEFT
                native.drawText("$gz", 6f * densityPx, sy - 4f * densityPx, axisPaint)
            }
            gz += gridStep
        }

        // Draw Player / Spawn reference markers if an active world is open
        for (m in markers) {
            if (m.kind != "player" && m.kind != "spawn") continue
            val sx = (m.x - centerX) * pixelsPerBlock + halfW
            val sy = (m.z - centerZ) * pixelsPerBlock + halfH
            if (sx < -24f || sx > size.width + 24f || sy < -24f || sy > size.height + 24f) continue
            val col = if (m.kind == "player") Color(0xFF38BDF8) else Color(0xFF34D399)
            drawCircle(color = Color.Black.copy(alpha = 0.7f), radius = 8.5f * densityPx, center = Offset(sx, sy))
            drawCircle(color = col, radius = 6.5f * densityPx, center = Offset(sx, sy))
        }

        // Draw ChunkBase-style structure medallions (non-selected first, selected on top)
        if (seedText.isNotBlank()) {
            val showAllLabels = pixelsPerBlock >= 0.14f
            for (loc in results) {
                if (loc.dimension != dim || loc == selectedPin) continue
                val sx = (loc.blockX - centerX) * pixelsPerBlock + halfW
                val sy = (loc.blockZ - centerZ) * pixelsPerBlock + halfH
                if (sx < -36f * densityPx || sx > size.width + 36f * densityPx ||
                    sy < -36f * densityPx || sy > size.height + 36f * densityPx
                ) continue
                drawChunkBaseStructurePin(
                    loc = loc,
                    sx = sx,
                    sy = sy,
                    densityPx = densityPx,
                    selected = false,
                    showLabel = showAllLabels,
                    emblemPaint = emblemPaint,
                    labelFillPaint = labelFillPaint,
                    labelStrokePaint = labelStrokePaint,
                )
            }
            selectedPin?.takeIf { it.dimension == dim }?.let { sel ->
                val sx = (sel.blockX - centerX) * pixelsPerBlock + halfW
                val sy = (sel.blockZ - centerZ) * pixelsPerBlock + halfH
                drawChunkBaseStructurePin(
                    loc = sel,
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

        // Subtle center reticle
        drawCircle(
            color = Color.White.copy(alpha = 0.45f),
            radius = 5f * densityPx,
            center = Offset(halfW, halfH),
            style = Stroke(width = 1.4f * densityPx),
        )
    }
}

@Composable
private fun StructureFilterDock(
    structures: List<StructureTypeInfo>,
    selectedIds: Set<String>,
    onToggle: (String) -> Unit,
    onSelectPopular: () -> Unit,
    onSelectAll: () -> Unit,
) {
    Surface(
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            HorizontalDivider()
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item {
                    AssistChip(
                        onClick = if (selectedIds.size == structures.size) onSelectPopular else onSelectAll,
                        label = {
                            Text(
                                if (selectedIds.size == structures.size) "热门" else "全选(${structures.size})",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                }
                items(structures, key = { it.id }) { st ->
                    val active = st.id in selectedIds
                    FilterChip(
                        selected = active,
                        onClick = { onToggle(st.id) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Color(st.colorHex).copy(alpha = if (active) 1f else 0.4f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = structureEmblem(st.id),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        },
                        label = { Text(st.zhName, maxLines = 1) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun StructurePinPopupCard(
    loc: StructureLocation,
    hasOpenWorld: Boolean,
    onDismiss: () -> Unit,
    onCopyTp: () -> Unit,
    onJumpWorldMap: (() -> Unit)? = null,
    onTeleportPlayer: () -> Unit,
    onOpenChunkBase: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isVerified = loc.biomeStatus == "verified"
    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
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
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(loc.colorHex)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            structureEmblem(loc.structureId),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                loc.zhName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isVerified) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color(0xFF15803D).copy(alpha = 0.2f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Icon(
                                            Icons.Default.Verified,
                                            contentDescription = null,
                                            tint = Color(0xFF22C55E),
                                            modifier = Modifier.size(11.dp),
                                        )
                                        Text(
                                            loc.biomeName ?: "已验群系",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF22C55E),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    "理论候选",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            "X: ${loc.blockX}, Z: ${loc.blockZ} (建议 Y≈${loc.suggestedY}) · 区块 (${loc.chunkX}, ${loc.chunkZ})",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", modifier = Modifier.size(18.dp))
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    OutlinedButton(
                        onClick = onCopyTp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("复制 /tp", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (hasOpenWorld && onJumpWorldMap != null) {
                    item {
                        FilledTonalButton(
                            onClick = onJumpWorldMap,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("存档地图", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (hasOpenWorld) {
                    item {
                        FilledTonalButton(
                            onClick = onTeleportPlayer,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("传送玩家", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                item {
                    OutlinedButton(
                        onClick = onOpenChunkBase,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ChunkBase", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ChunkBaseOnlineWebPane(
    url: String,
    platform: String,
    reloadNonce: Int,
    onSelectPlatform: (String) -> Unit,
    onSwitchOffline: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    var progress by remember { mutableIntStateOf(0) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedUrl by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Compact Bedrock Platform Version Selector for ChunkBase
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(AppPreferences.CHUNKBASE_BEDROCK_PLATFORMS, key = { it.first }) { (key, label) ->
                FilterChip(
                    selected = platform == key,
                    onClick = { onSelectPlatform(key) },
                    label = { Text(label.substringBefore("（").trim(), style = MaterialTheme.typography.labelSmall) },
                )
            }
        }

        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (loadError != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "ChunkBase 页面加载受限：$loadError",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onOpenExternal) { Text("浏览器打开") }
                    TextButton(onClick = onSwitchOffline) { Text("切离线图层") }
                }
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                                progress = 100
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?,
                            ) {
                                if (request?.isForMainFrame == true) {
                                    loadError = error?.description?.toString() ?: "网络连接失败"
                                }
                            }
                        }
                        lastLoadedUrl = url
                        loadUrl(url)
                        webViewRef = this
                    }
                },
                update = { wv ->
                    if (lastLoadedUrl != url) {
                        loadError = null
                        lastLoadedUrl = url
                        val hashPart = url.substringAfter("#", "")
                        if (wv.url?.startsWith("https://www.chunkbase.com/apps/seed-map") == true && hashPart.isNotEmpty()) {
                            // Update SPA hash cleanly and trigger hashchange so ChunkBase re-renders seed/coords
                            val escaped = hashPart.replace("'", "\\'")
                            wv.evaluateJavascript(
                                "window.location.hash='#$escaped'; window.dispatchEvent(new HashChangeEvent('hashchange'));",
                                null,
                            )
                        } else {
                            wv.loadUrl(url)
                        }
                    }
                },
            )

            LaunchedEffect(reloadNonce) {
                if (reloadNonce > 0) {
                    loadError = null
                    webViewRef?.loadUrl(url)
                }
            }
        }
    }
}

@Composable
private fun SeedResultsListView(
    results: List<StructureLocation>,
    hasOpenWorld: Boolean,
    searching: Boolean,
    onCopyTp: (StructureLocation) -> Unit,
    onLocateOnSeedMap: (StructureLocation) -> Unit,
    onJumpWorldMap: (StructureLocation) -> Unit,
    onTeleportPlayer: (StructureLocation) -> Unit,
    onOpenInChunkBase: (StructureLocation) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (searching) {
            item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        if (results.isEmpty()) {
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
                        Text("暂无遗迹结果", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "请在顶部输入有效种子，或在底部勾选要显示的遗迹类型。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(
                items = results,
                key = { "${it.structureId}_${it.chunkX}_${it.chunkZ}" },
            ) { loc ->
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
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color(loc.colorHex)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        structureEmblem(loc.structureId),
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                                Text(
                                    loc.zhName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isVerified) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color(0xFF15803D).copy(alpha = 0.18f),
                                    ) {
                                        Text(
                                            "✓ ${loc.biomeName ?: "已验群系"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF22C55E),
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
                            "X: ${loc.blockX}, Z: ${loc.blockZ} (建议 Y≈${loc.suggestedY}) · 区块 (${loc.chunkX}, ${loc.chunkZ})",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                OutlinedButton(
                                    onClick = { onCopyTp(loc) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text("复制 /tp", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            item {
                                FilledTonalButton(
                                    onClick = { onLocateOnSeedMap(loc) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text("图层居中", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            if (hasOpenWorld) {
                                item {
                                    FilledTonalButton(
                                        onClick = { onJumpWorldMap(loc) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text("存档地图", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                item {
                                    OutlinedButton(
                                        onClick = { onTeleportPlayer(loc) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text("传送", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            item {
                                OutlinedButton(
                                    onClick = { onOpenInChunkBase(loc) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text("ChunkBase", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
