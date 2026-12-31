package com.bedrockeditor.ui

import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.bedrockeditor.bridge.MapMarker
import com.bedrockeditor.bridge.NativeWorldBridge
import com.bedrockeditor.bridge.StructureLocation
import com.bedrockeditor.bridge.StructureTypeInfo
import com.bedrockeditor.storage.ItemTextureSprite
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Fallback 1-character emblem if a structure sprite is unavailable.
 */
internal fun structureEmblem(structureId: String): String = when (structureId) {
    "village" -> "村"
    "stronghold" -> "要"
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
    "buried_treasure" -> "宝"
    "mineshaft" -> "矿"
    "ruined_portal", "ruined_portal_nether" -> "门"
    "nether_fortress" -> "堡"
    "bastion" -> "猪"
    "nether_fossil" -> "骨"
    "end_city" -> "末"
    else -> "遗"
}

/**
 * Crisp ChunkBase-style pixel structure icon badge for Compose UI (filter chips, list items, popups).
 */
@Composable
internal fun StructurePixelIcon(
    structureId: String,
    sprite: ItemTextureSprite?,
    colorHex: Long,
    size: Dp = 22.dp,
    active: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val accent = Color(colorHex)
    Box(
        modifier = modifier
            .size(size)
            .alpha(if (active) 1f else 0.45f)
            .clip(CircleShape)
            .background(if (sprite != null) Color(0xFFF8FAFC) else accent)
            .border(
                width = 1.5.dp,
                color = if (active) accent else accent.copy(alpha = 0.55f),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (sprite != null) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(2.dp),
            ) {
                val side = minOf(this.size.width, this.size.height).roundToInt().coerceAtLeast(8)
                val ox = ((this.size.width - side) / 2f).roundToInt()
                val oy = ((this.size.height - side) / 2f).roundToInt()
                drawImage(
                    image = sprite.bitmap,
                    srcOffset = sprite.srcOffset,
                    srcSize = sprite.srcSize,
                    dstOffset = IntOffset(ox, oy),
                    dstSize = IntSize(side, side),
                    filterQuality = FilterQuality.None,
                )
            }
        } else {
            Text(
                text = structureEmblem(structureId),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * Reusable ChunkBase-style pixel structure pin badge renderer for both the
 * standalone offline Seed Map canvas and the World Map workbench overlay.
 */
internal fun DrawScope.drawChunkBaseStructurePin(
    loc: StructureLocation,
    sprite: ItemTextureSprite?,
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
    val baseRadius = (if (selected) 17.5f else if (isVerified) 14.5f else 13.5f) * densityPx
    val fillColor = Color(loc.colorHex)

    // Selection glow ring
    if (selected) {
        drawCircle(
            color = Color(0xFFFACC15).copy(alpha = 0.40f),
            radius = baseRadius + 6.5f * densityPx,
            center = Offset(sx, sy),
        )
    }

    // Soft drop shadow
    drawCircle(
        color = Color.Black.copy(alpha = 0.58f),
        radius = baseRadius + 2.0f * densityPx,
        center = Offset(sx, sy + 1.5f * densityPx),
    )

    // Outer status rim (gold when selected, emerald when verified in LevelDB, crisp white otherwise)
    val rimColor = when {
        selected -> Color(0xFFFACC15)
        isVerified -> Color(0xFF22C55E)
        else -> Color.White
    }
    drawCircle(
        color = rimColor,
        radius = baseRadius + (if (selected || isVerified) 2.2f else 1.5f) * densityPx,
        center = Offset(sx, sy),
    )

    // Structure accent ring
    drawCircle(
        color = fillColor,
        radius = baseRadius,
        center = Offset(sx, sy),
    )

    val canvas = drawContext.canvas.nativeCanvas
    if (sprite != null) {
        // High-contrast light backing disk so dark & light pixel icons pop on every biome color
        drawCircle(
            color = Color(0xFFF8FAFC),
            radius = (baseRadius - 2.0f * densityPx).coerceAtLeast(4f),
            center = Offset(sx, sy),
        )
        val iconPx = (baseRadius * 1.44f).roundToInt().coerceAtLeast(14)
        val halfIcon = iconPx / 2
        drawImage(
            image = sprite.bitmap,
            srcOffset = sprite.srcOffset,
            srcSize = sprite.srcSize,
            dstOffset = IntOffset(sx.roundToInt() - halfIcon, sy.roundToInt() - halfIcon),
            dstSize = IntSize(iconPx, iconPx),
            filterQuality = FilterQuality.None,
        )
    } else {
        // Fallback 1-char emblem
        emblemPaint.textSize = (if (selected) 12.5f else 10.5f) * densityPx
        val fm = emblemPaint.fontMetrics
        val textY = sy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(structureEmblem(loc.structureId), sx, textY, emblemPaint)
    }

    // Tiny emerald verification badge dot at top-right for explored LevelDB chunks
    if (isVerified) {
        val bx = sx + baseRadius * 0.72f
        val by = sy - baseRadius * 0.72f
        drawCircle(
            color = Color.White,
            radius = 4.4f * densityPx,
            center = Offset(bx, by),
        )
        drawCircle(
            color = Color(0xFF16A34A),
            radius = 3.2f * densityPx,
            center = Offset(bx, by),
        )
    }

    if (showLabel) {
        val label = if (selected) "${loc.zhName} (${loc.blockX}, ${loc.blockZ})" else loc.zhName
        val ly = sy + baseRadius + 12.5f * densityPx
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
    color = android.graphics.Color.argb(230, 10, 14, 20)
    textSize = 10.5f * densityPx
    textAlign = Paint.Align.CENTER
    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    style = Paint.Style.STROKE
    strokeWidth = 3.4f * densityPx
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

    // Keep local interactive camera/query state decoupled from search result echo so panning never rubber-bands
    var seedText by remember { mutableStateOf(state.seedQueryText) }
    var dim by remember { mutableIntStateOf(state.seedQueryDim) }
    var mapCenterX by remember { mutableFloatStateOf(state.seedQueryCenterX.toFloat()) }
    var mapCenterZ by remember { mutableFloatStateOf(state.seedQueryCenterZ.toFloat()) }
    // Default scale ~0.085 px/block: shows ~5000 blocks across a phone screen with full offline biome tiles
    var pixelsPerBlock by remember { mutableFloatStateOf(0.085f) }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }
    var showListView by remember { mutableStateOf(false) }
    var showSlimeOverlay by remember { mutableStateOf(false) }
    var showChunkGridOverlay by remember { mutableStateOf(true) }
    var selectedPin by remember { mutableStateOf<StructureLocation?>(null) }
    var showJumpDialog by remember { mutableStateOf(false) }

    var selectedIds by remember {
        val forDim = state.selectedStructureIds.filter { id ->
            allStructureTypes.any { it.id == id && it.dimension == state.seedQueryDim }
        }.toSet()
        mutableStateOf(
            forDim.ifEmpty {
                allStructureTypes.filter { it.dimension == state.seedQueryDim && it.defaultSelected }.map { it.id }.toSet()
            }
        )
    }

    val dimStructures = remember(dim) {
        allStructureTypes.filter { it.dimension == dim }
    }

    // Auto-calculate visible radius from canvas size & zoom for smooth offline panning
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

    // Debounced auto-refresh on pan/zoom/seed/dimension/filter changes
    LaunchedEffect(
        seedText,
        dim,
        bucketX,
        bucketZ,
        viewportRadiusBlocks / 512,
        selectedIds,
    ) {
        val clean = seedText.trim()
        if (clean.isEmpty() || selectedIds.isEmpty()) {
            selectedPin = null
            vm.clearSeedResults()
            return@LaunchedEffect
        }
        delay(200)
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
                            "离线种子地图 (Seed Map)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            "内置 cubiomes 群系底图 · ${allStructureTypes.size} 种基岩遗迹",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showListView = !showListView }) {
                        Icon(
                            imageVector = if (showListView) Icons.Default.Map else Icons.AutoMirrored.Filled.List,
                            contentDescription = if (showListView) "切回图层地图" else "切到坐标列表",
                        )
                    }
                    IconButton(
                        onClick = {
                            val url = vm.buildChunkBaseUrl(
                                seed = seedText.ifBlank { state.worldSummary?.seed ?: "0" },
                                dim = dim,
                                x = mapCenterX.roundToInt(),
                                z = mapCenterZ.roundToInt(),
                                platformOverride = state.appPreferences.chunkBasePlatform,
                            )
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }.onFailure {
                                vm.showToast("无法打开外部浏览器")
                            }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "在外部浏览器核对")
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

            // Main Offline Biome + Structure Map Area or List View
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
                            getSprite = { vm.getStructureTexture(it) },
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
                        )
                    } else {
                        NativeSeedMapLayerCanvas(
                            vm = vm,
                            dim = dim,
                            seedText = seedText,
                            biomeTileRevision = state.seedBiomeTileRevision,
                            showSlime = showSlimeOverlay,
                            showGrid = showChunkGridOverlay,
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

                        // Top-Start Status Pill + Slime / Grid Quick Toggles
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                                tonalElevation = 4.dp,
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
                                    val predictedCount = state.seedResults.count { it.biomeStatus == "predicted" }
                                    Text(
                                        text = when {
                                            seedText.isBlank() -> "请输入上方种子"
                                            hasOpenWorld && verifiedCount > 0 ->
                                                "遗迹 ${state.seedResults.size} · 实测 $verifiedCount · 推算 $predictedCount"
                                            else -> "离线遗迹 ${state.seedResults.size} 个（已过滤群系）"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (dim == 0) {
                                    FilterChip(
                                        selected = showSlimeOverlay,
                                        onClick = { showSlimeOverlay = !showSlimeOverlay },
                                        label = { Text("史莱姆", style = MaterialTheme.typography.labelSmall) },
                                    )
                                }
                                FilterChip(
                                    selected = showChunkGridOverlay,
                                    onClick = { showChunkGridOverlay = !showChunkGridOverlay },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.GridOn,
                                            contentDescription = null,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    },
                                    label = { Text("网格", style = MaterialTheme.typography.labelSmall) },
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
                                onClick = { pixelsPerBlock = (pixelsPerBlock * 1.6f).coerceIn(0.015f, 2.5f) },
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "放大")
                            }
                            FilledTonalIconButton(
                                onClick = { pixelsPerBlock = (pixelsPerBlock * 0.625f).coerceIn(0.015f, 2.5f) },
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

                        // Selected Structure Floating Tooltip Card
                        selectedPin?.let { pin ->
                            StructurePinPopupCard(
                                loc = pin,
                                sprite = vm.getStructureTexture(pin.structureId),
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
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(10.dp),
                            )
                        }
                    }
                }

                // Bottom ChunkBase-Style Horizontal Pixel-Icon Structure Filter Dock
                StructureFilterDock(
                    structures = dimStructures,
                    selectedIds = selectedIds,
                    getSprite = { vm.getStructureTexture(it) },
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
    vm: EditorViewModel,
    dim: Int,
    seedText: String,
    biomeTileRevision: Long,
    showSlime: Boolean,
    showGrid: Boolean,
    results: List<StructureLocation>,
    markers: List<MapMarker>,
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
    val axisFillPaint = remember(densityPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(235, 245, 248, 255)
            textSize = 9.5f * densityPx
            typeface = Typeface.MONOSPACE
        }
    }
    val axisStrokePaint = remember(densityPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(200, 12, 16, 22)
            textSize = 9.5f * densityPx
            typeface = Typeface.MONOSPACE
            style = Paint.Style.STROKE
            strokeWidth = 2.8f * densityPx
        }
    }

    var localSize by remember { mutableStateOf(IntSize(1, 1)) }
    val bgColor = when (dim) {
        1 -> Color(0xFF281216)
        2 -> Color(0xFF14111E)
        else -> Color(0xFF101920)
    }

    val lod = vm.selectSeedBiomeLod(pixelsPerBlock)
    val tileBlocks = vm.seedBiomeBlocksPerTile(lod).toFloat()
    val halfW = localSize.width / 2f
    val halfH = localSize.height / 2f

    val minWorldX = centerX - halfW / pixelsPerBlock
    val maxWorldX = centerX + halfW / pixelsPerBlock
    val minWorldZ = centerZ - halfH / pixelsPerBlock
    val maxWorldZ = centerZ + halfH / pixelsPerBlock

    val minTileX = floor(minWorldX / tileBlocks).toInt()
    val maxTileX = floor(maxWorldX / tileBlocks).toInt()
    val minTileZ = floor(minWorldZ / tileBlocks).toInt()
    val maxTileZ = floor(maxWorldZ / tileBlocks).toInt()

    // Schedule offline cubiomes biome tiles for the visible Seed Map viewport
    LaunchedEffect(
        seedText.trim(),
        dim,
        showSlime,
        showGrid,
        lod,
        minTileX,
        maxTileX,
        minTileZ,
        maxTileZ,
    ) {
        if (seedText.isNotBlank() && localSize.width > 1 && localSize.height > 1) {
            vm.ensureSeedBiomeViewportTiles(
                seed = seedText,
                dim = dim,
                showSlime = showSlime,
                showGrid = showGrid,
                lod = lod,
                minTx = minTileX,
                maxTx = maxTileX,
                minTz = minTileZ,
                maxTz = maxTileZ,
            )
        }
    }

    // Keep latest values for gesture handlers safely via rememberUpdatedState
    val latestCenterX = rememberUpdatedState(centerX)
    val latestCenterZ = rememberUpdatedState(centerZ)
    val latestPpb = rememberUpdatedState(pixelsPerBlock)
    val latestResults = rememberUpdatedState(results)
    val latestOnTransform = rememberUpdatedState(onTransform)
    val latestOnSelectPin = rememberUpdatedState(onSelectPin)

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .onSizeChanged {
                localSize = it
                onCanvasSizeChanged(it)
            }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val oldPpb = latestPpb.value
                    val nextPpb = (oldPpb * zoom).coerceIn(0.015f, 2.5f)
                    val hw = localSize.width / 2f
                    val hh = localSize.height / 2f
                    val focusDx = centroid.x - hw
                    val focusDy = centroid.y - hh
                    val worldUnderX = latestCenterX.value + focusDx / oldPpb
                    val worldUnderZ = latestCenterZ.value + focusDy / oldPpb
                    val nextX = worldUnderX - (focusDx + pan.x) / nextPpb
                    val nextZ = worldUnderZ - (focusDy + pan.y) / nextPpb
                    latestOnTransform.value(nextX, nextZ, nextPpb)
                }
            }
            .pointerInput(densityPx) {
                detectTapGestures { offset ->
                    val hw = localSize.width / 2f
                    val hh = localSize.height / 2f
                    val cx = latestCenterX.value
                    val cz = latestCenterZ.value
                    val ppb = latestPpb.value
                    val hitRadiusPx = 30f * densityPx

                    var closest: StructureLocation? = null
                    var bestDist = hitRadiusPx
                    for (loc in latestResults.value) {
                        val sx = (loc.blockX - cx) * ppb + hw
                        val sy = (loc.blockZ - cz) * ppb + hh
                        val d = hypot(offset.x - sx, offset.y - sy)
                        if (d < bestDist) {
                            bestDist = d
                            closest = loc
                        }
                    }
                    latestOnSelectPin.value(closest)
                }
            },
    ) {
        @Suppress("UNUSED_VARIABLE")
        val revTrigger = biomeTileRevision

        val drawHalfW = size.width / 2f
        val drawHalfH = size.height / 2f

        // 1. Offline cubiomes biome map tiles
        if (seedText.isNotBlank()) {
            val tileScreenSize = (tileBlocks * pixelsPerBlock).roundToInt().coerceAtLeast(1)
            for (tz in minTileZ..maxTileZ) {
                for (tx in minTileX..maxTileX) {
                    val screenX = ((tx * tileBlocks - centerX) * pixelsPerBlock + drawHalfW).roundToInt()
                    val screenY = ((tz * tileBlocks - centerZ) * pixelsPerBlock + drawHalfH).roundToInt()
                    val resolved = vm.getCachedSeedBiomeTileOrFallback(
                        seed = seedText,
                        dim = dim,
                        showSlime = showSlime,
                        showGrid = showGrid,
                        tileX = tx,
                        tileZ = tz,
                        lod = lod,
                    )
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
                            color = if (((tx + tz) and 1) == 0) bgColor else bgColor.copy(alpha = 0.85f),
                            topLeft = Offset(screenX.toFloat(), screenY.toFloat()),
                            size = androidx.compose.ui.geometry.Size(tileScreenSize.toFloat(), tileScreenSize.toFloat()),
                        )
                    }
                }
            }
        }

        // 2. Crisp coordinate reference grid & axis numbers
        if (showGrid) {
            val targetWorldStep = (100f * densityPx) / pixelsPerBlock
            val gridStep = listOf(64, 128, 256, 512, 1024, 2048, 4096, 8192, 16384)
                .firstOrNull { it >= targetWorldStep } ?: 16384

            val startGx = (floor(minWorldX / gridStep).toInt()) * gridStep
            val endGx = (ceil(maxWorldX / gridStep).toInt()) * gridStep
            val startGz = (floor(minWorldZ / gridStep).toInt()) * gridStep
            val endGz = (ceil(maxWorldZ / gridStep).toInt()) * gridStep

            val native = drawContext.canvas.nativeCanvas
            var gx = startGx
            while (gx <= endGx) {
                val sx = (gx - centerX) * pixelsPerBlock + drawHalfW
                val isAxis = gx == 0
                drawLine(
                    color = if (isAxis) Color(0xFFFFFFFF).copy(alpha = 0.65f) else Color.Black.copy(alpha = 0.24f),
                    start = Offset(sx, 0f),
                    end = Offset(sx, size.height),
                    strokeWidth = if (isAxis) 1.6f * densityPx else 1f,
                )
                if (sx in 36f * densityPx..(size.width - 28f * densityPx)) {
                    axisFillPaint.textAlign = Paint.Align.CENTER
                    axisStrokePaint.textAlign = Paint.Align.CENTER
                    val ly = size.height - 8f * densityPx
                    native.drawText("$gx", sx, ly, axisStrokePaint)
                    native.drawText("$gx", sx, ly, axisFillPaint)
                }
                gx += gridStep
            }

            var gz = startGz
            while (gz <= endGz) {
                val sy = (gz - centerZ) * pixelsPerBlock + drawHalfH
                val isAxis = gz == 0
                drawLine(
                    color = if (isAxis) Color(0xFFFFFFFF).copy(alpha = 0.65f) else Color.Black.copy(alpha = 0.24f),
                    start = Offset(0f, sy),
                    end = Offset(size.width, sy),
                    strokeWidth = if (isAxis) 1.6f * densityPx else 1f,
                )
                if (sy in 36f * densityPx..(size.height - 26f * densityPx)) {
                    axisFillPaint.textAlign = Paint.Align.LEFT
                    axisStrokePaint.textAlign = Paint.Align.LEFT
                    val ly = sy - 4f * densityPx
                    native.drawText("$gz", 6f * densityPx, ly, axisStrokePaint)
                    native.drawText("$gz", 6f * densityPx, ly, axisFillPaint)
                }
                gz += gridStep
            }
        }

        // 3. Draw Player / Spawn reference markers if an active world is open
        for (m in markers) {
            if (m.kind != "player" && m.kind != "spawn") continue
            val sx = (m.x - centerX) * pixelsPerBlock + drawHalfW
            val sy = (m.z - centerZ) * pixelsPerBlock + drawHalfH
            if (sx < -24f || sx > size.width + 24f || sy < -24f || sy > size.height + 24f) continue
            val col = if (m.kind == "player") Color(0xFF38BDF8) else Color(0xFF34D399)
            drawCircle(color = Color.White, radius = 9.5f * densityPx, center = Offset(sx, sy))
            drawCircle(color = Color.Black.copy(alpha = 0.75f), radius = 8.0f * densityPx, center = Offset(sx, sy))
            drawCircle(color = col, radius = 6.2f * densityPx, center = Offset(sx, sy))
        }

        // 4. Draw ChunkBase-style pixel structure pins (non-selected first, selected on top)
        if (seedText.isNotBlank()) {
            val showAllLabels = pixelsPerBlock >= 0.14f
            for (loc in results) {
                if (loc.dimension != dim || loc == selectedPin) continue
                val sx = (loc.blockX - centerX) * pixelsPerBlock + drawHalfW
                val sy = (loc.blockZ - centerZ) * pixelsPerBlock + drawHalfH
                if (sx < -38f * densityPx || sx > size.width + 38f * densityPx ||
                    sy < -38f * densityPx || sy > size.height + 38f * densityPx
                ) continue
                drawChunkBaseStructurePin(
                    loc = loc,
                    sprite = vm.getStructureTexture(loc.structureId),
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
                val sx = (sel.blockX - centerX) * pixelsPerBlock + drawHalfW
                val sy = (sel.blockZ - centerZ) * pixelsPerBlock + drawHalfH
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

        // 5. Center reticle
        drawCircle(
            color = Color.Black.copy(alpha = 0.55f),
            radius = 5.5f * densityPx,
            center = Offset(drawHalfW, drawHalfH),
            style = Stroke(width = 2.4f * densityPx),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.85f),
            radius = 5.5f * densityPx,
            center = Offset(drawHalfW, drawHalfH),
            style = Stroke(width = 1.2f * densityPx),
        )
    }
}

@Composable
private fun StructureFilterDock(
    structures: List<StructureTypeInfo>,
    selectedIds: Set<String>,
    getSprite: (String) -> ItemTextureSprite?,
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
                            StructurePixelIcon(
                                structureId = st.id,
                                sprite = getSprite(st.id),
                                colorHex = st.colorHex,
                                size = 22.dp,
                                active = active,
                            )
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
    sprite: ItemTextureSprite?,
    hasOpenWorld: Boolean,
    onDismiss: () -> Unit,
    onCopyTp: () -> Unit,
    onJumpWorldMap: (() -> Unit)? = null,
    onTeleportPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isVerified = loc.biomeStatus == "verified"
    val isPredicted = loc.biomeStatus == "predicted"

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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    StructurePixelIcon(
                        structureId = loc.structureId,
                        sprite = sprite,
                        colorHex = loc.colorHex,
                        size = 36.dp,
                        active = true,
                    )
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
                            when {
                                isVerified -> {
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
                                                "实测 · ${loc.biomeName ?: "已验群系"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF22C55E),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                                isPredicted -> {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Icon(
                                                Icons.Default.AutoAwesome,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.size(11.dp),
                                            )
                                            Text(
                                                "推算 · ${loc.biomeName ?: "符合群系"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                                else -> {
                                    Text(
                                        "理论候选",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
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
                IconButton(onClick = onDismiss) {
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
            }
        }
    }
}

@Composable
private fun SeedResultsListView(
    results: List<StructureLocation>,
    hasOpenWorld: Boolean,
    searching: Boolean,
    getSprite: (String) -> ItemTextureSprite?,
    onCopyTp: (StructureLocation) -> Unit,
    onLocateOnSeedMap: (StructureLocation) -> Unit,
    onJumpWorldMap: (StructureLocation) -> Unit,
    onTeleportPlayer: (StructureLocation) -> Unit,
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
                val isPredicted = loc.biomeStatus == "predicted"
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
                                StructurePixelIcon(
                                    structureId = loc.structureId,
                                    sprite = getSprite(loc.structureId),
                                    colorHex = loc.colorHex,
                                    size = 30.dp,
                                    active = true,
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
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color(0xFF15803D).copy(alpha = 0.18f),
                                    ) {
                                        Text(
                                            "✓ ${loc.biomeName ?: "实测群系"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF22C55E),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                } else if (isPredicted && !loc.biomeName.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            loc.biomeName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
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
                                    Text("地图居中", style = MaterialTheme.typography.labelSmall)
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
                        }
                    }
                }
            }
        }
    }
}
