package com.bedrockeditor.storage

import android.content.Context
import com.bedrockeditor.bridge.ClipMeta
import com.bedrockeditor.bridge.CropBoxDto
import com.bedrockeditor.bridge.NativeWorldBridge
import java.io.File
import java.util.UUID

/**
 * Persistent cross-world Building & Chunk Stash repository (`filesDir/building_stash/<id>.mcbclip`).
 * Allows copying chunks/cropped buildings from World A, closing World A, opening World B,
 * previewing/cropping in 3D, and pasting into World B safely.
 */
class BuildingStashRepository(context: Context) {
    private val stashDir = File(context.filesDir, "building_stash").apply { mkdirs() }

    fun allocateClipPath(clipId: String = "clip_${UUID.randomUUID().toString().substring(0, 8)}"): Pair<String, File> {
        val safeId = clipId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return safeId to File(stashDir, "$safeId.mcbclip")
    }

    fun listClips(): List<ClipMeta> {
        val files = stashDir.listFiles { f -> f.isFile && f.name.endsWith(".mcbclip") } ?: return emptyList()
        return files.mapNotNull { file ->
            runCatching { NativeWorldBridge.readClipMeta(file.absolutePath) }.getOrNull()
        }.sortedByDescending { it.createdAtMs }
    }

    fun updateClipCrop(clipPath: String, crop: CropBoxDto, newName: String = ""): ClipMeta {
        return NativeWorldBridge.updateClipCrop(clipPath, crop, newName)
    }

    fun deleteClip(clipPath: String): Boolean {
        val f = File(clipPath)
        if (!f.canonicalPath.startsWith(stashDir.canonicalPath)) return false
        return f.delete()
    }
}
