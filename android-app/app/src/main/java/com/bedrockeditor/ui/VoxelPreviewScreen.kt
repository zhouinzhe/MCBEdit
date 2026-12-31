package com.bedrockeditor.ui

import android.opengl.GLSurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bedrockeditor.render3d.VoxelGlRenderer
import com.bedrockeditor.render3d.VoxelRenderTier
import kotlin.math.roundToInt

/**
 * Dedicated OpenGL ES 3.0 3D Diorama Preview & Free-Crop Workbench.
 * - Orbit turntable camera ONLY (single-finger orbit, two-finger pinch zoom + pan; no player FPS mode).
 * - 3 user-selectable render tiers: Clay AO / Vanilla 16x16 Textured / Fancy Geometry + Dual-Pass Translucency.
 * - Zero-stall 60fps X/Y/Z free-crop sliders driving GPU clip uniforms directly.
 */
@Composable
fun VoxelPreviewScreen(
    state: AppUiState,
    vm: EditorViewModel,
) {
    val vp = state.voxelPreview
    if (vp == null) {
        LaunchedEffect(Unit) { vm.closeVoxelPreview() }
        return
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val renderer = remember { VoxelGlRenderer(context.applicationContext) }
    var glViewRef by remember { mutableStateOf<GLSurfaceView?>(null) }
    var lastSubmittedMeshRev by remember { mutableLongStateOf(-1L) }
    var cropExpanded by remember { mutableStateOf(true) }
    var showNameDialog by remember { mutableStateOf(false) }
    var pendingPasteAfterSave by remember { mutableStateOf(false) }

    val defaultTitle = when (val src = vp.source) {
        is VoxelPreviewSource.WorldChunks -> src.title
        is VoxelPreviewSource.StashClip -> src.clip.name
    }

    BackHandler {
        if (showNameDialog) {
            showNameDialog = false
        } else {
            vm.closeVoxelPreview()
        }
    }

    // Bind GLSurfaceView pause/resume to Android Lifecycle cleanly
    DisposableEffect(lifecycleOwner, glViewRef) {
        val view = glViewRef
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view?.onResume()
                Lifecycle.Event.ON_PAUSE -> view?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            view?.onPause()
        }
    }

    // Push newly built Rust binary mesh to GL renderer (also re-fires once glViewRef attaches)
    LaunchedEffect(vp.meshRevision, glViewRef) {
        val mesh = vp.mesh ?: return@LaunchedEffect
        val view = glViewRef ?: return@LaunchedEffect
        if (lastSubmittedMeshRev != vp.meshRevision) {
            renderer.submitMesh(mesh, resetCameraIfFirst = lastSubmittedMeshRev < 0L)
            lastSubmittedMeshRev = vp.meshRevision
        }
        vp.crop?.let { renderer.setCropBounds(it) }
        view.requestRender()
    }

    // Push live crop slider updates directly to GPU shader uniforms (60fps, zero remesh!)
    LaunchedEffect(vp.crop, glViewRef) {
        val view = glViewRef ?: return@LaunchedEffect
        vp.crop?.let {
            renderer.setCropBounds(it)
            view.requestRender()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF131822)),
    ) {
        // 1. Full-bleed OpenGL ES 3.0 Viewport with unified Orbit/Zoom/Pan touch controller (Orbit turntable ONLY)
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(renderer) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var prevActiveCount = 0
                        do {
                            val event = awaitPointerEvent()
                            val activeCount = event.changes.count { it.pressed }
                            if (activeCount != prevActiveCount) {
                                // Skip single transition frame (1<->2 fingers) to eliminate orbit whip jumps
                                prevActiveCount = activeCount
                                if (activeCount >= 2) {
                                    event.changes.forEach { it.consume() }
                                }
                                continue
                            }
                            if (activeCount >= 2) {
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                if (centroidSize > 0f && zoom != 1f) {
                                    renderer.zoom(zoom)
                                }
                                if (pan.x != 0f || pan.y != 0f) {
                                    renderer.pan(pan.x, pan.y)
                                }
                                glViewRef?.requestRender()
                                event.changes.forEach { it.consume() }
                            } else if (activeCount == 1) {
                                val pan = event.calculatePan()
                                if (pan.x != 0f || pan.y != 0f) {
                                    renderer.orbit(-pan.x * 0.34f, pan.y * 0.30f)
                                    glViewRef?.requestRender()
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    setEGLConfigChooser(8, 8, 8, 8, 24, 0)
                    setRenderer(renderer)
                    renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                    glViewRef = this
                }
            },
        )

        // 2. Top Translucent Header + 3-Tier Render Mode Selector
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                tonalElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { vm.closeVoxelPreview() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回地图")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            defaultTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val crop = vp.crop
                        val triText = vp.mesh?.let {
                            val k = it.totalTriangles / 1000f
                            if (k >= 1f) "${"%.1f".format(k)}k 面" else "${it.totalTriangles} 面"
                        } ?: "构建中..."
                        Text(
                            if (crop != null) {
                                "裁剪 ${crop.sizeX}×${crop.sizeY}×${crop.sizeZ} 格 · $triText"
                            } else {
                                "OpenGL ES 3.0 轨道预览 · $triText"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    IconButton(
                        onClick = {
                            vp.crop?.let { renderer.resetCameraToCrop(it) }
                            glViewRef?.requestRender()
                        },
                    ) {
                        Icon(Icons.Default.CenterFocusStrong, contentDescription = "重置视角")
                    }
                    IconButton(onClick = { cropExpanded = !cropExpanded }) {
                        Icon(
                            if (cropExpanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                            contentDescription = if (cropExpanded) "收起裁剪栏" else "展开裁剪栏",
                        )
                    }
                }
            }

            // 3-Tier Render Quality Selector (360dp-safe segmented bar, zero label clipping)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 5.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        VoxelRenderTier.entries.forEach { tier ->
                            val selected = vp.renderTier == tier
                            val chipLabel = when (tier) {
                                VoxelRenderTier.CLAY_AO -> "纯色白模 AO"
                                VoxelRenderTier.VANILLA_TEX -> "原版 16×16"
                                VoxelRenderTier.FANCY_TRANSPARENT -> "精细+半透明"
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = if (selected) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { vm.setVoxelRenderTier(tier) },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = chipLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    if (vp.loading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.5.dp))
                    }
                }
            }
        }

        // Center loading / error feedback
        if (vp.loading && vp.mesh == null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                tonalElevation = 6.dp,
                modifier = Modifier.align(Alignment.Center),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Text("Rust 正在构建 3D 体素网格...", style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else if (vp.error != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "3D 网格构建失败",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        vp.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        // 3. Bottom Collapsible Free-Crop Workbench & Transfer Action Bar
        val activeCrop = vp.crop
        val fullCrop = vp.defaultFullCrop
        Surface(
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.93f),
            tonalElevation = 8.dp,
            shadowElevation = 10.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Header row with quick auto-fit & reset controls (weight(1f) prevents pushing actions off 360dp phones)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Default.Crop,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            "自由裁剪（单指旋转 · 双指缩放）",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(
                        onClick = { vm.autoTightenVoxelCrop() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Default.FitScreen, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("贴合", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                    TextButton(
                        onClick = { vm.resetVoxelCrop() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("重置", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }

                // Expandable X / Y / Z RangeSliders (60fps GPU clip)
                AnimatedVisibility(
                    visible = cropExpanded && activeCrop != null && fullCrop != null,
                    enter = expandVertically(),
                    exit = shrinkVertically(),
                ) {
                    if (activeCrop != null && fullCrop != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val maxXBound = (vp.widthBlocks - 1).coerceAtLeast(1)
                            val maxZBound = (vp.depthBlocks - 1).coerceAtLeast(1)
                            val minYBound = fullCrop.minY.coerceAtMost(activeCrop.minY)
                            val maxYBound = fullCrop.maxY.coerceAtLeast(activeCrop.maxY).coerceAtLeast(minYBound + 1)

                            CropAxisRow(
                                axisLabel = "X 东西",
                                accentColor = Color(0xFFEF4444),
                                range = activeCrop.minX..activeCrop.maxX,
                                bounds = 0..maxXBound,
                                onChange = { lo, hi ->
                                    vm.updateVoxelCrop(activeCrop.copy(minX = lo, maxX = hi))
                                },
                            )
                            CropAxisRow(
                                axisLabel = "Y 高度",
                                accentColor = Color(0xFF22C55E),
                                range = activeCrop.minY..activeCrop.maxY,
                                bounds = minYBound..maxYBound,
                                onChange = { lo, hi ->
                                    vm.updateVoxelCrop(activeCrop.copy(minY = lo, maxY = hi))
                                },
                            )
                            CropAxisRow(
                                axisLabel = "Z 南北",
                                accentColor = Color(0xFF3B82F6),
                                range = activeCrop.minZ..activeCrop.maxZ,
                                bounds = 0..maxZBound,
                                onChange = { lo, hi ->
                                    vm.updateVoxelCrop(activeCrop.copy(minZ = lo, maxZ = hi))
                                },
                            )
                        }
                    }
                }

                // Pinned Primary Action Row (360dp-safe labels, supports direct paste confirmation from PastePlace)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val clipSource = vp.source as? VoxelPreviewSource.StashClip
                    val isFromActivePaste = clipSource?.fromPasteMode == true && state.pastePlacement != null
                    OutlinedButton(
                        enabled = activeCrop != null && !vp.loading,
                        onClick = {
                            when {
                                isFromActivePaste -> vm.saveVoxelCropAndAction(
                                    customName = "",
                                    enterPasteMode = false,
                                    closeAfterSave = true,
                                )
                                clipSource != null -> vm.saveVoxelCropAndAction(
                                    customName = "",
                                    enterPasteMode = false,
                                )
                                else -> {
                                    pendingPasteAfterSave = false
                                    showNameDialog = true
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            when {
                                isFromActivePaste -> "应用裁剪返回"
                                clipSource != null -> "保存裁剪到库"
                                else -> "按裁剪复制到搬家库"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Button(
                        enabled = activeCrop != null && !vp.loading && state.sessionHandle > 0,
                        onClick = {
                            when {
                                isFromActivePaste -> vm.applyVoxelCropAndExecutePaste()
                                clipSource != null -> vm.saveVoxelCropAndAction(
                                    customName = "",
                                    enterPasteMode = true,
                                )
                                else -> {
                                    pendingPasteAfterSave = true
                                    showNameDialog = true
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            if (isFromActivePaste) Icons.Default.Check else Icons.Default.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (isFromActivePaste) "确认粘贴" else "按裁剪去地图摆放",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    if (showNameDialog) {
        var nameInput by remember { mutableStateOf(defaultTitle) }
        AlertDialog(
            onDismissRequest = { showNameDialog = false },
            title = { Text("命名裁剪后的建筑/区块") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    vp.crop?.let { c ->
                        Text(
                            "裁剪尺寸：${c.sizeX}×${c.sizeY}×${c.sizeZ} 格（Y: ${c.minY}..${c.maxY}），存入搬家库后可跨存档反复粘贴。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("建筑名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                FilledTonalButton(
                    onClick = {
                        showNameDialog = false
                        vm.saveVoxelCropAndAction(
                            customName = nameInput,
                            enterPasteMode = pendingPasteAfterSave,
                        )
                    },
                ) {
                    Text(if (pendingPasteAfterSave) "保存并去摆放" else "保存到搬家库")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNameDialog = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun CropAxisRow(
    axisLabel: String,
    accentColor: Color,
    range: IntRange,
    bounds: IntRange,
    onChange: (Int, Int) -> Unit,
) {
    val safeMin = bounds.first
    val safeMax = maxOf(bounds.last, safeMin + 1)
    val safeStart = range.first.coerceIn(safeMin, safeMax).toFloat()
    val safeEnd = range.last.coerceIn(range.first.coerceIn(safeMin, safeMax), safeMax).toFloat()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            axisLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = accentColor,
            maxLines = 1,
            modifier = Modifier.width(42.dp),
        )
        RangeSlider(
            value = safeStart..safeEnd,
            valueRange = safeMin.toFloat()..safeMax.toFloat(),
            onValueChange = { r ->
                val lo = r.start.roundToInt().coerceIn(safeMin, safeMax)
                val hi = r.endInclusive.roundToInt().coerceIn(lo, safeMax)
                onChange(lo, hi)
            },
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 38.dp),
        )
        Text(
            "${range.first}..${range.last}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(74.dp),
        )
    }
}
