package com.bedrockeditor.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.bedrockeditor.root.PathSecurityPolicy
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class SandboxWorldEntry(
    val workspaceId: String,
    val worldName: String,
    val sandboxWorldDir: String,
    val sourceType: String, // "ROOT_SYNC" | "SAF_MCWORLD" | "SAF_FOLDER" | "DEMO"
    val linkedRootPath: String? = null,
    val linkedPackage: String? = null,
    val originalMetaJson: String? = null,
    val lastSyncedMs: Long = System.currentTimeMillis(),
    val sizeBytes: Long = 0L,
    val hasIcon: Boolean = false,
)

@Serializable
data class TrashedWorldEntry(
    val workspaceId: String,
    val worldName: String,
    val sourceType: String,
    val linkedPackage: String? = null,
    val sizeBytes: Long = 0L,
    val trashedAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class BackupRecord(
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val createdAtMs: Long,
)

/**
 * Manages App-private sandbox workspaces, Recycle Bin (`filesDir/trash`), Zip Slip-hardened
 * `.mcworld` import/export, SAF directory import, and automatic pre-write backups.
 */
class SandboxWorkspaceManager(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    val workspacesRoot: File
        get() = File(context.filesDir, "workspaces").apply { mkdirs() }

    val trashRoot: File
        get() = File(context.filesDir, "trash").apply { mkdirs() }

    val backupsRoot: File
        get() = File(context.filesDir, "backups").apply { mkdirs() }

    fun listSandboxWorlds(): List<SandboxWorldEntry> {
        val dirs = workspacesRoot.listFiles()?.filter { it.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { container ->
            val metaFile = File(container, "workspace_meta.json")
            val worldDir = File(container, "world")
            if (!File(worldDir, "level.dat").exists()) return@mapNotNull null

            val parsed = runCatching {
                if (metaFile.exists()) json.decodeFromString<SandboxWorldEntry>(metaFile.readText())
                else null
            }.getOrNull()

            val currentName = runCatching {
                File(worldDir, "levelname.txt").takeIf { it.exists() }?.readText()?.trim()
            }.getOrNull()?.takeIf { it.isNotBlank() }

            (parsed ?: SandboxWorldEntry(
                workspaceId = container.name,
                worldName = currentName ?: container.name,
                sandboxWorldDir = worldDir.absolutePath,
                sourceType = "SAF_MCWORLD",
            )).copy(
                worldName = currentName ?: parsed?.worldName ?: container.name,
                sandboxWorldDir = worldDir.absolutePath,
                sizeBytes = dirSize(worldDir),
                hasIcon = File(worldDir, "world_icon.jpeg").exists(),
            )
        }.sortedByDescending { it.lastSyncedMs }
    }

    fun prepareWorkspaceSlot(
        workspaceId: String = "ws_${UUID.randomUUID().toString().substring(0, 8)}",
    ): File {
        val container = File(workspacesRoot, workspaceId)
        val worldDir = File(container, "world")
        worldDir.mkdirs()
        return worldDir
    }

    fun saveWorkspaceMeta(entry: SandboxWorldEntry) {
        val container = File(workspacesRoot, entry.workspaceId).apply { mkdirs() }
        File(container, "workspace_meta.json").writeText(json.encodeToString(entry))
    }

    /**
     * Moves a sandbox workspace safely into the Recycle Bin (`filesDir/trash/`) instead of
     * immediately deleting it. Never deletes the original game directory under Root.
     */
    fun moveWorkspaceToTrash(workspaceId: String) {
        val srcContainer = File(workspacesRoot, workspaceId)
        if (!srcContainer.exists()) return

        val worldDir = File(srcContainer, "world")
        val existingMeta = runCatching {
            val mf = File(srcContainer, "workspace_meta.json")
            if (mf.exists()) json.decodeFromString<SandboxWorldEntry>(mf.readText()) else null
        }.getOrNull()

        val trashId = "${workspaceId}_${System.currentTimeMillis()}"
        val dstContainer = File(trashRoot, trashId)

        if (!srcContainer.renameTo(dstContainer)) {
            srcContainer.copyRecursively(dstContainer, overwrite = true)
            srcContainer.deleteRecursively()
        }

        val trashedMeta = TrashedWorldEntry(
            workspaceId = trashId,
            worldName = existingMeta?.worldName ?: workspaceId,
            sourceType = existingMeta?.sourceType ?: "SAF_MCWORLD",
            linkedPackage = existingMeta?.linkedPackage,
            sizeBytes = dirSize(File(dstContainer, "world").takeIf { it.exists() } ?: dstContainer),
            trashedAtMs = System.currentTimeMillis(),
        )
        File(dstContainer, "trashed_meta.json").writeText(json.encodeToString(trashedMeta))
    }

    fun listTrashedWorlds(): List<TrashedWorldEntry> {
        val dirs = trashRoot.listFiles()?.filter { it.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { container ->
            val worldDir = File(container, "world")
            if (!File(worldDir, "level.dat").exists()) return@mapNotNull null

            val tmFile = File(container, "trashed_meta.json")
            val parsed = runCatching {
                if (tmFile.exists()) json.decodeFromString<TrashedWorldEntry>(tmFile.readText()) else null
            }.getOrNull()

            parsed ?: TrashedWorldEntry(
                workspaceId = container.name,
                worldName = container.name,
                sourceType = "SAF_MCWORLD",
                sizeBytes = dirSize(worldDir),
                trashedAtMs = container.lastModified(),
            )
        }.sortedByDescending { it.trashedAtMs }
    }

    /**
     * Restores a trashed workspace back into `filesDir/workspaces/`.
     */
    fun restoreFromTrash(trashWorkspaceId: String): SandboxWorldEntry {
        val srcContainer = File(trashRoot, trashWorkspaceId)
        if (!srcContainer.isDirectory) {
            throw IllegalStateException("回收站中找不到该存档")
        }

        val restoredId = "restored_${UUID.randomUUID().toString().substring(0, 8)}"
        val dstContainer = File(workspacesRoot, restoredId)
        if (!srcContainer.renameTo(dstContainer)) {
            srcContainer.copyRecursively(dstContainer, overwrite = true)
            srcContainer.deleteRecursively()
        }
        File(dstContainer, "trashed_meta.json").delete()

        val worldDir = File(dstContainer, "world")
        val oldMeta = runCatching {
            val mf = File(dstContainer, "workspace_meta.json")
            if (mf.exists()) json.decodeFromString<SandboxWorldEntry>(mf.readText()) else null
        }.getOrNull()

        val updated = (oldMeta ?: SandboxWorldEntry(
            workspaceId = restoredId,
            worldName = "已还原存档",
            sandboxWorldDir = worldDir.absolutePath,
            sourceType = "SAF_MCWORLD",
        )).copy(
            workspaceId = restoredId,
            sandboxWorldDir = worldDir.absolutePath,
            lastSyncedMs = System.currentTimeMillis(),
            sizeBytes = dirSize(worldDir),
        )
        saveWorkspaceMeta(updated)
        return updated
    }

    fun permanentlyDeleteFromTrash(trashWorkspaceId: String) {
        File(trashRoot, trashWorkspaceId).deleteRecursively()
    }

    fun emptyTrash() {
        trashRoot.listFiles()?.forEach { it.deleteRecursively() }
    }

    /**
     * Imports a `.mcworld` ZIP archive via Android SAF with strict Zip Slip path traversal checks.
     */
    fun importMcworld(uri: Uri, displayLabel: String? = null): SandboxWorldEntry {
        val wsId = "mcw_${UUID.randomUUID().toString().substring(0, 8)}"
        val container = File(workspacesRoot, wsId)
        val staging = File(container, "extract_tmp").apply { mkdirs() }
        val finalWorld = File(container, "world")

        try {
            val stagingCanon = staging.canonicalPath
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("无法打开所选 .mcworld 文件")

            ZipInputStream(BufferedInputStream(stream)).use { zis ->
                val buf = ByteArray(64 * 1024)
                var totalBytes = 0L
                val maxExtractBytes = 2L * 1024L * 1024L * 1024L

                while (true) {
                    val entry = zis.nextEntry ?: break
                    val entryName = entry.name
                    if (!PathSecurityPolicy.isSafeRelativeEntryPath(entryName)) {
                        throw SecurityException("检测到非法 ZIP 路径穿越条目: $entryName")
                    }
                    val outFile = File(staging, entryName)
                    val outCanon = outFile.canonicalPath
                    if (!outCanon.startsWith("$stagingCanon/") && outCanon != stagingCanon) {
                        throw SecurityException("ZIP 条目越界: $entryName")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val read = zis.read(buf)
                                if (read <= 0) break
                                totalBytes += read
                                if (totalBytes > maxExtractBytes) {
                                    throw IllegalStateException("存档解压体积超出 2GB 安全限制")
                                }
                                fos.write(buf, 0, read)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }

            val locatedRoot = findWorldRoot(staging)
                ?: throw IllegalArgumentException("所选压缩包中未找到有效的基岩版 level.dat 与 db/ 目录")

            if (finalWorld.exists()) finalWorld.deleteRecursively()
            if (locatedRoot.canonicalPath == staging.canonicalPath) {
                if (!staging.renameTo(finalWorld)) {
                    locatedRoot.copyRecursively(finalWorld, overwrite = true)
                    staging.deleteRecursively()
                }
            } else {
                if (!locatedRoot.renameTo(finalWorld)) {
                    locatedRoot.copyRecursively(finalWorld, overwrite = true)
                }
                staging.deleteRecursively()
            }

            val worldName = runCatching {
                File(finalWorld, "levelname.txt").takeIf { it.exists() }?.readText()?.trim()
            }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: displayLabel?.removeSuffix(".mcworld")?.ifBlank { null }
                ?: "导入的存档"

            val entry = SandboxWorldEntry(
                workspaceId = wsId,
                worldName = worldName,
                sandboxWorldDir = finalWorld.absolutePath,
                sourceType = "SAF_MCWORLD",
                lastSyncedMs = System.currentTimeMillis(),
                sizeBytes = dirSize(finalWorld),
                hasIcon = File(finalWorld, "world_icon.jpeg").exists(),
            )
            saveWorkspaceMeta(entry)
            return entry
        } catch (t: Throwable) {
            container.deleteRecursively()
            throw t
        }
    }

    /**
     * Imports a world folder picked via SAF `OpenDocumentTree`.
     */
    fun importFolderTree(treeUri: Uri): SandboxWorldEntry {
        val docRoot = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("无法访问所选文件夹")
        val wsId = "dir_${UUID.randomUUID().toString().substring(0, 8)}"
        val container = File(workspacesRoot, wsId)
        val finalWorld = File(container, "world").apply { mkdirs() }

        try {
            copyDocumentTreeToFile(docRoot, finalWorld)
            if (!File(finalWorld, "level.dat").exists() || !File(finalWorld, "db").isDirectory) {
                throw IllegalArgumentException("所选文件夹不是有效的基岩版存档（缺少 level.dat 或 db/）")
            }
            val worldName = runCatching {
                File(finalWorld, "levelname.txt").takeIf { it.exists() }?.readText()?.trim()
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: (docRoot.name ?: "导入文件夹")

            val entry = SandboxWorldEntry(
                workspaceId = wsId,
                worldName = worldName,
                sandboxWorldDir = finalWorld.absolutePath,
                sourceType = "SAF_FOLDER",
                lastSyncedMs = System.currentTimeMillis(),
                sizeBytes = dirSize(finalWorld),
                hasIcon = File(finalWorld, "world_icon.jpeg").exists(),
            )
            saveWorkspaceMeta(entry)
            return entry
        } catch (t: Throwable) {
            container.deleteRecursively()
            throw t
        }
    }

    fun exportMcworld(worldDir: File, targetUri: Uri) {
        val outStream = context.contentResolver.openOutputStream(targetUri)
            ?: throw IllegalStateException("无法写入目标 .mcworld 路径")
        ZipOutputStream(BufferedOutputStream(outStream)).use { zos ->
            zipDirectoryContents(worldDir, "", zos)
        }
    }

    fun createBackup(worldDir: File, worldName: String): BackupRecord {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeTitle = worldName.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fa5_-]"), "_").take(28)
            .ifBlank { "world" }
        val backupFile = File(backupsRoot, "${safeTitle}_${stamp}.mcworld")
        ZipOutputStream(BufferedOutputStream(FileOutputStream(backupFile))).use { zos ->
            zipDirectoryContents(worldDir, "", zos)
        }
        return BackupRecord(
            fileName = backupFile.name,
            filePath = backupFile.absolutePath,
            sizeBytes = backupFile.length(),
            createdAtMs = backupFile.lastModified(),
        )
    }

    fun listBackups(): List<BackupRecord> {
        return backupsRoot.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".mcworld") }
            ?.map {
                BackupRecord(
                    fileName = it.name,
                    filePath = it.absolutePath,
                    sizeBytes = it.length(),
                    createdAtMs = it.lastModified(),
                )
            }
            ?.sortedByDescending { it.createdAtMs }
            .orEmpty()
    }

    fun restoreBackupToNewWorkspace(backupFile: File): SandboxWorldEntry {
        return importMcworld(Uri.fromFile(backupFile), backupFile.nameWithoutExtension)
    }

    fun deleteBackup(backupFile: File) {
        backupFile.delete()
    }

    private fun findWorldRoot(dir: File): File? {
        if (File(dir, "level.dat").exists() && File(dir, "db").isDirectory) return dir
        val subDirs = dir.listFiles()?.filter { it.isDirectory } ?: return null
        for (sub in subDirs) {
            if (File(sub, "level.dat").exists() && File(sub, "db").isDirectory) return sub
        }
        return null
    }

    private fun copyDocumentTreeToFile(doc: DocumentFile, dest: File) {
        val buf = ByteArray(64 * 1024)
        for (child in doc.listFiles()) {
            val name = child.name ?: continue
            if (name == "LOCK" || name.startsWith(".")) continue
            val out = File(dest, name)
            if (child.isDirectory) {
                out.mkdirs()
                copyDocumentTreeToFile(child, out)
            } else if (child.isFile) {
                context.contentResolver.openInputStream(child.uri)?.use { inp ->
                    FileOutputStream(out).use { fos ->
                        while (true) {
                            val r = inp.read(buf)
                            if (r <= 0) break
                            fos.write(buf, 0, r)
                        }
                    }
                }
            }
        }
    }

    private fun zipDirectoryContents(dir: File, prefix: String, zos: ZipOutputStream) {
        val buf = ByteArray(64 * 1024)
        val children = dir.listFiles() ?: return
        for (f in children) {
            if (f.name == "LOCK" || f.name.startsWith(".mcbe_")) continue
            val entryName = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
            if (f.isDirectory) {
                zos.putNextEntry(ZipEntry("$entryName/"))
                zos.closeEntry()
                zipDirectoryContents(f, entryName, zos)
            } else if (f.isFile) {
                zos.putNextEntry(ZipEntry(entryName))
                FileInputStream(f).use { fis ->
                    while (true) {
                        val r = fis.read(buf)
                        if (r <= 0) break
                        zos.write(buf, 0, r)
                    }
                }
                zos.closeEntry()
            }
        }
    }

    private fun dirSize(dir: File): Long {
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total
    }
}
