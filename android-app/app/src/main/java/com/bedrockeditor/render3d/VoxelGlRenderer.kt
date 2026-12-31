package com.bedrockeditor.render3d

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import com.bedrockeditor.bridge.CropBoxDto
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 3 selectable OpenGL ES 3.0 voxel rendering tiers matching Rust `mcbe_mesh::RenderTier`.
 */
enum class VoxelRenderTier(val nativeId: Int, val shortLabel: String, val desc: String) {
    CLAY_AO(0, "纯色白模 AO", "极速体素白模 + 平滑环境光遮蔽，适合大范围构型检查"),
    VANILLA_TEX(1, "原版 16×16 贴图", "官方原版 16×16 方块六面贴图 + 方向光与 AO"),
    FANCY_TRANSPARENT(2, "精细+半透明", "半砖/楼梯/栅栏/花草立体模型 + 水与玻璃双 Pass 半透明"),
}

/**
 * Parsed binary `MCBM` mesh payload produced by Rust `mcbe-mesh`.
 */
class VoxelMeshData(
    val widthBlocks: Int,
    val depthBlocks: Int,
    val minY: Int,
    val maxY: Int,
    val autoMinX: Int,
    val autoMaxX: Int,
    val autoMinZ: Int,
    val autoMaxZ: Int,
    val opaqueVertexCount: Int,
    val opaqueIndexCount: Int,
    val translucentVertexCount: Int,
    val translucentIndexCount: Int,
    val renderTier: Int,
    val totalBlocks: Int,
    val dimMinY: Int,
    val opaqueVertices: ByteBuffer,
    val opaqueIndices: ByteBuffer,
    val translucentVertices: ByteBuffer,
    val translucentIndices: ByteBuffer,
) {
    val totalTriangles: Int get() = (opaqueIndexCount + translucentIndexCount) / 3

    val autoTightCrop: CropBoxDto
        get() = CropBoxDto(
            minX = autoMinX.coerceIn(0, (widthBlocks - 1).coerceAtLeast(0)),
            maxX = autoMaxX.coerceIn(autoMinX.coerceAtLeast(0), (widthBlocks - 1).coerceAtLeast(0)),
            minY = minY,
            maxY = maxY.coerceAtLeast(minY),
            minZ = autoMinZ.coerceIn(0, (depthBlocks - 1).coerceAtLeast(0)),
            maxZ = autoMaxZ.coerceIn(autoMinZ.coerceAtLeast(0), (depthBlocks - 1).coerceAtLeast(0)),
        )

    companion object {
        const val VERTEX_STRIDE_BYTES = 24

        fun parse(bytes: ByteArray): VoxelMeshData {
            require(bytes.size >= 64) { "Invalid MCBM mesh buffer (< 64 bytes)" }
            require(
                bytes[0] == 'M'.code.toByte() &&
                    bytes[1] == 'C'.code.toByte() &&
                    bytes[2] == 'B'.code.toByte() &&
                    bytes[3] == 'M'.code.toByte()
            ) { "Invalid MCBM magic header" }

            val hdr = ByteBuffer.wrap(bytes, 0, 64).order(ByteOrder.LITTLE_ENDIAN)
            hdr.position(4)
            val width = hdr.int
            val depth = hdr.int
            val minY = hdr.int
            val maxY = hdr.int
            val autoMinX = hdr.int
            val autoMaxX = hdr.int
            val autoMinZ = hdr.int
            val autoMaxZ = hdr.int
            val opV = hdr.int
            val opI = hdr.int
            val trV = hdr.int
            val trI = hdr.int
            val tier = hdr.int
            val totalBlocks = hdr.int
            val dimMinY = hdr.int

            val opVBytes = opV * VERTEX_STRIDE_BYTES
            val opIBytes = opI * 4
            val trVBytes = trV * VERTEX_STRIDE_BYTES
            val trIBytes = trI * 4
            require(bytes.size >= 64 + opVBytes + opIBytes + trVBytes + trIBytes) {
                "Truncated MCBM payload"
            }

            fun directSlice(offset: Int, len: Int): ByteBuffer {
                val buf = ByteBuffer.allocateDirect(len.coerceAtLeast(4)).order(ByteOrder.LITTLE_ENDIAN)
                if (len > 0) {
                    buf.put(bytes, offset, len)
                    buf.flip()
                }
                return buf
            }

            var off = 64
            val opVb = directSlice(off, opVBytes); off += opVBytes
            val opIb = directSlice(off, opIBytes); off += opIBytes
            val trVb = directSlice(off, trVBytes); off += trVBytes
            val trIb = directSlice(off, trIBytes)

            return VoxelMeshData(
                widthBlocks = width,
                depthBlocks = depth,
                minY = minY,
                maxY = maxY,
                autoMinX = autoMinX,
                autoMaxX = autoMaxX,
                autoMinZ = autoMinZ,
                autoMaxZ = autoMaxZ,
                opaqueVertexCount = opV,
                opaqueIndexCount = opI,
                translucentVertexCount = trV,
                translucentIndexCount = trI,
                renderTier = tier,
                totalBlocks = totalBlocks,
                dimMinY = dimMinY,
                opaqueVertices = opVb,
                opaqueIndices = opIb,
                translucentVertices = trVb,
                translucentIndices = trIb,
            )
        }
    }
}

/**
 * Pure OpenGL ES 3.0 Orbit-Turntable Voxel Diorama Renderer with:
 * - Zero-stall real-time 6-plane GPU crop slicing (`uCropMin` / `uCropMax`)
 * - 16x16 edge-extruded vanilla terrain texture atlas (`assets/terrain_3d/terrain_faces.png`)
 * - Dual-pass rendering (Opaque/Cutout Pass 1 + Translucent Water/Glass/Ice Pass 2)
 * - 3D chunk boundary grid, live crop bounding wireframe, and RGB XYZ axis indicator
 * - Orbit turntable camera ONLY (no player FPS mode)
 */
class VoxelGlRenderer(private val context: Context) : GLSurfaceView.Renderer {

    private val pendingMesh = AtomicReference<VoxelMeshData?>(null)
    private val lastMesh = AtomicReference<VoxelMeshData?>(null)
    @Volatile
    private var hasUploadedMesh = false

    // Orbit turntable camera state (protected by lock for UI-thread gestures -> GL-thread draw)
    private val camLock = Any()
    private var yawDeg = 42f
    private var pitchDeg = 32f
    private var distance = 68f
    private var pivotX = 16f
    private var pivotY = 68f
    private var pivotZ = 16f
    private var volumeWidth = 32f
    private var volumeDepth = 32f

    // Real-time 6-plane crop bounds (inclusive block coords -> shader clips [min, max+1])
    private var cropMinX = 0f
    private var cropMinY = -64f
    private var cropMinZ = 0f
    private var cropMaxX = 32f
    private var cropMaxY = 320f
    private var cropMaxZ = 32f

    private var viewportW = 1
    private var viewportH = 1

    // GL handles
    private var voxelProgram = 0
    private var lineProgram = 0
    private var atlasTextureId = 0

    private var opVao = 0
    private var opVbo = 0
    private var opIbo = 0
    private var opIndexCount = 0

    private var trVao = 0
    private var trVbo = 0
    private var trIbo = 0
    private var trIndexCount = 0

    private var lineVao = 0
    private var lineVbo = 0

    // Uniform locations
    private var uMvpVoxel = -1
    private var uAtlas = -1
    private var uCropMin = -1
    private var uCropMax = -1
    private var uMvpLine = -1

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)

    // Reusable scratch buffer for wireframe lines (6 floats per vertex: x,y,z,r,g,b)
    private var lineFloatBuf: FloatBuffer = ByteBuffer
        .allocateDirect(4096 * 6 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    fun submitMesh(mesh: VoxelMeshData, resetCameraIfFirst: Boolean = false) {
        lastMesh.set(mesh)
        pendingMesh.set(mesh)
        synchronized(camLock) {
            volumeWidth = mesh.widthBlocks.toFloat().coerceAtLeast(16f)
            volumeDepth = mesh.depthBlocks.toFloat().coerceAtLeast(16f)
        }
        if (resetCameraIfFirst || !hasUploadedMesh) {
            resetCameraToBounds(
                minX = mesh.autoMinX.toFloat(),
                maxX = (mesh.autoMaxX + 1).toFloat(),
                minY = mesh.minY.toFloat(),
                maxY = (mesh.maxY + 1).toFloat(),
                minZ = mesh.autoMinZ.toFloat(),
                maxZ = (mesh.autoMaxZ + 1).toFloat(),
            )
        }
    }

    fun setCropBounds(crop: CropBoxDto) {
        synchronized(camLock) {
            cropMinX = crop.minX.toFloat()
            cropMinY = crop.minY.toFloat()
            cropMinZ = crop.minZ.toFloat()
            cropMaxX = (crop.maxX + 1).toFloat()
            cropMaxY = (crop.maxY + 1).toFloat()
            cropMaxZ = (crop.maxZ + 1).toFloat()
        }
    }

    fun resetCameraToCrop(crop: CropBoxDto) {
        resetCameraToBounds(
            minX = crop.minX.toFloat(),
            maxX = (crop.maxX + 1).toFloat(),
            minY = crop.minY.toFloat(),
            maxY = (crop.maxY + 1).toFloat(),
            minZ = crop.minZ.toFloat(),
            maxZ = (crop.maxZ + 1).toFloat(),
        )
    }

    private fun resetCameraToBounds(
        minX: Float,
        maxX: Float,
        minY: Float,
        maxY: Float,
        minZ: Float,
        maxZ: Float,
    ) {
        val sx = (maxX - minX).coerceAtLeast(4f)
        val sy = (maxY - minY).coerceAtLeast(4f)
        val sz = (maxZ - minZ).coerceAtLeast(4f)
        val diag = sqrt(sx * sx + sy * sy + sz * sz)
        synchronized(camLock) {
            pivotX = (minX + maxX) * 0.5f
            pivotY = (minY + maxY) * 0.5f
            pivotZ = (minZ + maxZ) * 0.5f
            yawDeg = 42f
            pitchDeg = 32f
            distance = (diag * 1.18f).coerceIn(14f, 420f)
        }
    }

    fun orbit(deltaYawDeg: Float, deltaPitchDeg: Float) {
        synchronized(camLock) {
            yawDeg = (yawDeg + deltaYawDeg) % 360f
            pitchDeg = (pitchDeg + deltaPitchDeg).coerceIn(5f, 88f)
        }
    }

    fun zoom(scaleFactor: Float) {
        if (scaleFactor <= 0f) return
        synchronized(camLock) {
            distance = (distance / scaleFactor).coerceIn(6f, 520f)
        }
    }

    fun pan(dxPx: Float, dyPx: Float) {
        synchronized(camLock) {
            val scale = distance * 0.0016f
            val yawRad = Math.toRadians(yawDeg.toDouble())
            // Camera right vector on horizontal plane
            val rightX = cos(yawRad).toFloat()
            val rightZ = -sin(yawRad).toFloat()
            // Camera forward projected on horizontal plane
            val fwdX = -sin(yawRad).toFloat()
            val fwdZ = -cos(yawRad).toFloat()

            pivotX -= (dxPx * rightX - dyPx * fwdX) * scale
            pivotZ -= (dxPx * rightZ - dyPx * fwdZ) * scale
            pivotY += dyPx * scale * 0.45f
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.075f, 0.095f, 0.135f, 1.0f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glFrontFace(GLES30.GL_CCW)

        voxelProgram = buildProgram(VOXEL_VERT_SRC, VOXEL_FRAG_SRC)
        uMvpVoxel = GLES30.glGetUniformLocation(voxelProgram, "uMvp")
        uAtlas = GLES30.glGetUniformLocation(voxelProgram, "uAtlas")
        uCropMin = GLES30.glGetUniformLocation(voxelProgram, "uCropMin")
        uCropMax = GLES30.glGetUniformLocation(voxelProgram, "uCropMax")

        lineProgram = buildProgram(LINE_VERT_SRC, LINE_FRAG_SRC)
        uMvpLine = GLES30.glGetUniformLocation(lineProgram, "uMvp")

        atlasTextureId = loadTerrainAtlasTexture()
        initBuffers()
        opIndexCount = 0
        trIndexCount = 0
        hasUploadedMesh = false
        if (pendingMesh.get() == null) {
            lastMesh.get()?.let { pendingMesh.set(it) }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportW, viewportH)
        val aspect = viewportW.toFloat() / viewportH.toFloat()
        Matrix.perspectiveM(projMatrix, 0, 48f, aspect, 0.5f, 1200f)
    }

    override fun onDrawFrame(gl: GL10?) {
        // Upload any newly produced Rust mesh on the GL thread
        pendingMesh.getAndSet(null)?.let { uploadMesh(it) }

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val yaw: Float
        val pitch: Float
        val dist: Float
        val px: Float
        val py: Float
        val pz: Float
        val cMinX: Float
        val cMinY: Float
        val cMinZ: Float
        val cMaxX: Float
        val cMaxY: Float
        val cMaxZ: Float
        val volW: Float
        val volD: Float
        synchronized(camLock) {
            yaw = yawDeg
            pitch = pitchDeg
            dist = distance
            px = pivotX
            py = pivotY
            pz = pivotZ
            cMinX = cropMinX
            cMinY = cropMinY
            cMinZ = cropMinZ
            cMaxX = cropMaxX
            cMaxY = cropMaxY
            cMaxZ = cropMaxZ
            volW = volumeWidth
            volD = volumeDepth
        }

        val yawRad = Math.toRadians(yaw.toDouble())
        val pitchRad = Math.toRadians(pitch.toDouble())
        val horiz = dist * cos(pitchRad).toFloat()
        val eyeX = px + horiz * sin(yawRad).toFloat()
        val eyeY = py + dist * sin(pitchRad).toFloat()
        val eyeZ = pz + horiz * cos(yawRad).toFloat()

        Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, px, py, pz, 0f, 1f, 0f)
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        // Pass 1: Opaque & alpha-cutout voxel geometry
        if (opIndexCount > 0) {
            GLES30.glUseProgram(voxelProgram)
            GLES30.glUniformMatrix4fv(uMvpVoxel, 1, false, vpMatrix, 0)
            GLES30.glUniform3f(uCropMin, cMinX - 0.01f, cMinY - 0.01f, cMinZ - 0.01f)
            GLES30.glUniform3f(uCropMax, cMaxX + 0.01f, cMaxY + 0.01f, cMaxZ + 0.01f)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, atlasTextureId)
            GLES30.glUniform1i(uAtlas, 0)

            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDepthMask(true)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glBindVertexArray(opVao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, opIndexCount, GLES30.GL_UNSIGNED_INT, 0)
            GLES30.glBindVertexArray(0)
        }

        // Pass 2: Translucent water / stained glass / ice (Tier 3)
        if (trIndexCount > 0) {
            GLES30.glUseProgram(voxelProgram)
            GLES30.glUniformMatrix4fv(uMvpVoxel, 1, false, vpMatrix, 0)
            GLES30.glUniform3f(uCropMin, cMinX - 0.01f, cMinY - 0.01f, cMinZ - 0.01f)
            GLES30.glUniform3f(uCropMax, cMaxX + 0.01f, cMaxY + 0.01f, cMaxZ + 0.01f)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, atlasTextureId)
            GLES30.glUniform1i(uAtlas, 0)

            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glBindVertexArray(trVao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, trIndexCount, GLES30.GL_UNSIGNED_INT, 0)
            GLES30.glBindVertexArray(0)
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
        }

        // Pass 3: Base 16x16 chunk floor grid + live 3D Crop Bounding Box + RGB XYZ orientation triad
        drawWireframeOverlay(volW, volD, cMinX, cMinY, cMinZ, cMaxX, cMaxY, cMaxZ)
    }

    private fun initBuffers() {
        val vaos = IntArray(3)
        val bufs = IntArray(5)
        GLES30.glGenVertexArrays(3, vaos, 0)
        GLES30.glGenBuffers(5, bufs, 0)

        opVao = vaos[0]; trVao = vaos[1]; lineVao = vaos[2]
        opVbo = bufs[0]; opIbo = bufs[1]
        trVbo = bufs[2]; trIbo = bufs[3]
        lineVbo = bufs[4]

        configureVoxelVao(opVao, opVbo, opIbo)
        configureVoxelVao(trVao, trVbo, trIbo)

        GLES30.glBindVertexArray(lineVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)
        GLES30.glBindVertexArray(0)
    }

    private fun configureVoxelVao(vao: Int, vbo: Int, ibo: Int) {
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        val stride = VoxelMeshData.VERTEX_STRIDE_BYTES
        // aPos (vec3 @ offset 0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        // aUv (vec2 @ offset 12)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, 12)
        // aColor (normalized u8x4 @ offset 20)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_UNSIGNED_BYTE, true, stride, 20)
        GLES30.glBindVertexArray(0)
    }

    private fun uploadMesh(mesh: VoxelMeshData) {
        opIndexCount = mesh.opaqueIndexCount
        if (opIndexCount > 0) {
            mesh.opaqueVertices.rewind()
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, opVbo)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                mesh.opaqueVertexCount * VoxelMeshData.VERTEX_STRIDE_BYTES,
                mesh.opaqueVertices,
                GLES30.GL_STATIC_DRAW,
            )
            mesh.opaqueIndices.rewind()
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, opIbo)
            GLES30.glBufferData(
                GLES30.GL_ELEMENT_ARRAY_BUFFER,
                mesh.opaqueIndexCount * 4,
                mesh.opaqueIndices,
                GLES30.GL_STATIC_DRAW,
            )
        }

        trIndexCount = mesh.translucentIndexCount
        if (trIndexCount > 0) {
            mesh.translucentVertices.rewind()
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, trVbo)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                mesh.translucentVertexCount * VoxelMeshData.VERTEX_STRIDE_BYTES,
                mesh.translucentVertices,
                GLES30.GL_STATIC_DRAW,
            )
            mesh.translucentIndices.rewind()
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, trIbo)
            GLES30.glBufferData(
                GLES30.GL_ELEMENT_ARRAY_BUFFER,
                mesh.translucentIndexCount * 4,
                mesh.translucentIndices,
                GLES30.GL_STATIC_DRAW,
            )
        }
        hasUploadedMesh = true
    }

    private fun drawWireframeOverlay(
        volW: Float,
        volD: Float,
        x0: Float,
        y0: Float,
        z0: Float,
        x1: Float,
        y1: Float,
        z1: Float,
    ) {
        lineFloatBuf.clear()
        var vertCount = 0

        fun addLine(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, r: Float, g: Float, b: Float) {
            if (vertCount + 2 > 4096) return
            lineFloatBuf.put(ax).put(ay).put(az).put(r).put(g).put(b)
            lineFloatBuf.put(bx).put(by).put(bz).put(r).put(g).put(b)
            vertCount += 2
        }

        // 1. Subtle 16x16 chunk floor grid at bottom crop plane
        val gridY = y0 - 0.04f
        val chunksX = max(1, (volW / 16f).toInt())
        val chunksZ = max(1, (volD / 16f).toInt())
        for (cx in 0..chunksX) {
            val gx = cx * 16f
            addLine(gx, gridY, 0f, gx, gridY, volD, 0.30f, 0.42f, 0.56f)
        }
        for (cz in 0..chunksZ) {
            val gz = cz * 16f
            addLine(0f, gridY, gz, volW, gridY, gz, 0.30f, 0.42f, 0.56f)
        }

        // 2. Live 3D Crop Bounding Box (crisp emerald/teal outline)
        val br = 0.22f; val bg = 0.88f; val bb = 0.68f
        // Bottom rectangle
        addLine(x0, y0, z0, x1, y0, z0, br, bg, bb)
        addLine(x1, y0, z0, x1, y0, z1, br, bg, bb)
        addLine(x1, y0, z1, x0, y0, z1, br, bg, bb)
        addLine(x0, y0, z1, x0, y0, z0, br, bg, bb)
        // Top rectangle
        addLine(x0, y1, z0, x1, y1, z0, br, bg, bb)
        addLine(x1, y1, z0, x1, y1, z1, br, bg, bb)
        addLine(x1, y1, z1, x0, y1, z1, br, bg, bb)
        addLine(x0, y1, z1, x0, y1, z0, br, bg, bb)
        // 4 vertical edges
        addLine(x0, y0, z0, x0, y1, z0, br, bg, bb)
        addLine(x1, y0, z0, x1, y1, z0, br, bg, bb)
        addLine(x1, y0, z1, x1, y1, z1, br, bg, bb)
        addLine(x0, y0, z1, x0, y1, z1, br, bg, bb)

        // 3. RGB XYZ orientation triad at origin corner (Red=+X East, Green=+Y Up, Blue=+Z South)
        val axisLen = max(4f, max(x1 - x0, z1 - z0) * 0.28f).coerceAtMost(20f)
        addLine(0f, gridY, 0f, axisLen, gridY, 0f, 0.96f, 0.30f, 0.30f)
        addLine(0f, gridY, 0f, 0f, gridY + axisLen, 0f, 0.30f, 0.92f, 0.42f)
        addLine(0f, gridY, 0f, 0f, gridY, axisLen, 0.32f, 0.62f, 0.98f)

        lineFloatBuf.flip()
        if (vertCount == 0) return

        GLES30.glUseProgram(lineProgram)
        GLES30.glUniformMatrix4fv(uMvpLine, 1, false, vpMatrix, 0)
        GLES30.glLineWidth(2.4f)
        GLES30.glBindVertexArray(lineVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertCount * 24, lineFloatBuf, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, vertCount)
        GLES30.glBindVertexArray(0)
    }

    private fun loadTerrainAtlasTexture(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPremultiplied = false
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        val bmp = runCatching {
            context.assets.open("terrain_3d/terrain_faces.png").use { input ->
                BitmapFactory.decodeStream(input, null, opts)
            }
        }.getOrNull()
        if (bmp != null) {
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            bmp.recycle()
        } else {
            val white = ByteBuffer.allocateDirect(4).apply {
                put(0xFF.toByte()); put(0xFF.toByte()); put(0xFF.toByte()); put(0xFF.toByte()); flip()
            }
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, white)
        }
        return texId
    }

    private fun buildProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VOXEL_VERT_SRC = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUv;
layout(location = 2) in vec4 aColor;
uniform mat4 uMvp;
out vec3 vLocalPos;
out vec2 vUv;
out vec4 vColor;
void main() {
    vLocalPos = aPos;
    vUv = aUv;
    vColor = aColor;
    gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

        private const val VOXEL_FRAG_SRC = """#version 300 es
precision highp float;
uniform sampler2D uAtlas;
uniform vec3 uCropMin;
uniform vec3 uCropMax;
in vec3 vLocalPos;
in vec2 vUv;
in vec4 vColor;
out vec4 fragColor;
void main() {
    if (vLocalPos.x < uCropMin.x || vLocalPos.x > uCropMax.x ||
        vLocalPos.y < uCropMin.y || vLocalPos.y > uCropMax.y ||
        vLocalPos.z < uCropMin.z || vLocalPos.z > uCropMax.z) {
        discard;
    }
    vec4 tex = texture(uAtlas, vUv);
    if (tex.a < 0.08) discard;
    float outA = tex.a * vColor.a;
    if (outA < 0.05) discard;
    fragColor = vec4(tex.rgb * vColor.rgb, outA);
}
"""

        private const val LINE_VERT_SRC = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aColor;
uniform mat4 uMvp;
out vec3 vColor;
void main() {
    vColor = aColor;
    gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

        private const val LINE_FRAG_SRC = """#version 300 es
precision highp float;
in vec3 vColor;
out vec4 fragColor;
void main() {
    fragColor = vec4(vColor, 1.0);
}
"""
    }
}
