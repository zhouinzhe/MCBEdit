package com.bedrockeditor.root

import android.content.Intent
import android.os.IBinder
import android.system.Os
import android.system.StructStat
import com.topjohnwu.superuser.ipc.RootService
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

/**
 * Minimal-privilege-surface RootService running via libsu Binder IPC.
 *
 * Security design tailored for SukiSU Nova / KernelSU / Magisk / APatch:
 * 1. Performs ONLY whitelisted file synchronization, metadata capture/restoration, and /proc checks.
 *    Complex LevelDB/NBT/Zlib parsing NEVER runs inside this uid=0 process.
 * 2. Zero shell string interpolation — all file I/O uses POSIX/Java APIs and SELinux restoration
 *    uses argv-array ProcessBuilder (preventing command injection via crafted world folder names).
 * 3. Preserves exact UID, GID, POSIX mode, and SELinux security context on atomic write-back so
 *    Minecraft Bedrock retains full access under Enforcing SELinux.
 */
class WorldBridgeRootService : RootService() {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun onBind(intent: Intent): IBinder = binder

    private val binder = object : IWorldBridgeService.Stub() {
        override fun inspectEnvironment(targetPackages: Array<String>?): String {
            val pkgs = PathSecurityPolicy.sanitizePackages(targetPackages)
            val uid = Os.getuid()
            val gid = Os.getgid()

            val statusText = runCatching { File("/proc/self/status").readText() }.getOrDefault("")
            val capEff = parseHexField(statusText, "CapEff:")
            val capChown = (capEff and (1L shl 0)) != 0L
            val capDacOverride = (capEff and (1L shl 1)) != 0L
            val capFowner = (capEff and (1L shl 3)) != 0L
            val capSetuid = (capEff and (1L shl 7)) != 0L

            val selinuxEnforcing = runCatching {
                File("/sys/fs/selinux/enforce").readText().trim() == "1"
            }.getOrDefault(true)
            val selinuxContext = runCatching {
                File("/proc/self/attr/current").readText().trim('\u0000', '\n', ' ')
            }.getOrDefault("unknown")

            val selfMntNs = runCatching { Os.readlink("/proc/self/ns/mnt") }.getOrNull()
            val initMntNs = runCatching { Os.readlink("/proc/1/ns/mnt") }.getOrNull()
            val isGlobalMntNs = selfMntNs != null && initMntNs != null && selfMntNs == initMntNs

            val rootHint = detectRootManagerHint()
            val runningPkgs = findRunningPackages(pkgs)
            val accessibleRoots = probeCandidateRoots(pkgs, 0).filter { it.first.exists() && it.first.canRead() }
                .map { it.first.absolutePath }

            val advisories = mutableListOf<String>()
            if (uid != 0) {
                advisories += "当前 RootService UID=$uid（非 0），请在 SukiSU Nova / Root 管理器中确认已授予本应用 Root 权限。"
            }
            if (!isGlobalMntNs) {
                advisories += "当前挂载命名空间与 init(PID 1) 不同。若无法扫描到外部存储存档，建议在 SukiSU Nova -> 应用配置(App Profile) 中将“挂载命名空间”设为 Global。"
            }
            if (!capChown || !capDacOverride || !capFowner) {
                advisories += "检测到 Capabilities 被裁剪（CHOWN=$capChown, DAC_OVERRIDE=$capDacOverride, FOWNER=$capFowner）。写回存档需保留归属权限，请在 SukiSU Nova App Profile 中恢复默认权限或使用导出 .mcworld 模式。"
            }
            if (runningPkgs.isNotEmpty()) {
                advisories += "检测到 Minecraft 正在运行（${runningPkgs.joinToString()}），同步与回写前请先彻底关闭游戏，防止 LevelDB 坏档。"
            }
            if (advisories.isEmpty()) {
                advisories += "环境检测正常（SELinux=${if (selinuxEnforcing) "Enforcing" else "Permissive"}，已满足沙盒安全读写与属主/SELinux 无损还原条件）。"
            }

            val diag = RootDiagnostics(
                granted = uid == 0,
                uid = uid,
                gid = gid,
                rootManagerHint = rootHint,
                selinuxEnforcing = selinuxEnforcing,
                selinuxContext = selinuxContext,
                isGlobalMountNamespace = isGlobalMntNs,
                capChown = capChown,
                capDacOverride = capDacOverride,
                capFowner = capFowner,
                capSetuid = capSetuid,
                minecraftRunning = runningPkgs.isNotEmpty(),
                runningPackages = runningPkgs,
                accessibleWorldRoots = accessibleRoots,
                advisories = advisories,
            )
            return json.encodeToString(diag)
        }

        override fun listMinecraftWorlds(targetPackages: Array<String>?, userId: Int): String {
            val pkgs = PathSecurityPolicy.sanitizePackages(targetPackages)
            val safeUserId = userId.coerceAtLeast(0)
            val results = mutableListOf<RootWorldMeta>()
            val seenCanonical = HashSet<String>()

            for ((rootDir, pkg, area) in probeCandidateRoots(pkgs, safeUserId)) {
                if (!rootDir.exists() || !rootDir.isDirectory) continue
                val children = rootDir.listFiles() ?: continue
                for (child in children) {
                    if (!child.isDirectory || child.name.startsWith(".mcbe_")) continue
                    val levelDat = File(child, "level.dat")
                    val dbDir = File(child, "db")
                    if (!levelDat.exists() || !dbDir.isDirectory) continue

                    val canonical = runCatching { child.canonicalPath }.getOrDefault(child.absolutePath)
                    if (!PathSecurityPolicy.isAllowedMinecraftWorldPath(canonical)) continue
                    if (!seenCanonical.add(canonical)) continue

                    val levelNameFile = File(child, "levelname.txt")
                    val worldName = runCatching {
                        if (levelNameFile.exists()) levelNameFile.readText(Charsets.UTF_8).trim()
                        else ""
                    }.getOrDefault("").ifBlank { child.name }

                    results.add(
                        RootWorldMeta(
                            folderName = child.name,
                            worldName = worldName,
                            fullPath = canonical,
                            packageName = pkg,
                            storageArea = area,
                            lastModifiedMs = levelDat.lastModified(),
                            sizeBytes = computeDirectorySize(child),
                            hasIcon = File(child, "world_icon.jpeg").exists(),
                        )
                    )
                }
            }

            results.sortByDescending { it.lastModifiedMs }
            return json.encodeToString(results)
        }

        override fun isMinecraftRunning(targetPackages: Array<String>?): Boolean {
            val pkgs = PathSecurityPolicy.sanitizePackages(targetPackages)
            return findRunningPackages(pkgs).isNotEmpty()
        }

        override fun pullWorldToSandbox(
            sourceWorldDir: String,
            destSandboxDir: String,
            allowedAppSandboxRoot: String,
        ): String {
            val srcCanonical = File(sourceWorldDir).canonicalPath
            if (!PathSecurityPolicy.isAllowedMinecraftWorldPath(srcCanonical)) {
                throw SecurityException("拒绝访问非白名单路径: $sourceWorldDir")
            }
            if (!PathSecurityPolicy.isInsideSandboxRoot(destSandboxDir, allowedAppSandboxRoot)) {
                throw SecurityException("拒绝写入沙盒外路径: $destSandboxDir")
            }

            val srcDir = File(srcCanonical)
            if (!srcDir.isDirectory || !File(srcDir, "level.dat").exists()) {
                throw IllegalArgumentException("源目录不是有效的基岩版存档: $srcCanonical")
            }

            // Capture original owner, permissions, and SELinux context before copying
            val srcStat: StructStat = Os.lstat(srcCanonical)
            val levelDatStat = runCatching { Os.lstat(File(srcDir, "level.dat").canonicalPath) }.getOrNull()
            val selinuxCtx = readSelinuxContext(srcCanonical)
            val preserved = PreservedFileMeta(
                uid = srcStat.st_uid,
                gid = srcStat.st_gid,
                dirMode = (srcStat.st_mode and 0x0FFF).let { if (it == 0) 0b111_111_000 else it },
                fileMode = levelDatStat?.let { it.st_mode and 0x0FFF }?.takeIf { it != 0 } ?: 0b110_110_000,
                selinuxContext = selinuxCtx,
            )

            // Determine owning UID/GID of the unprivileged app sandbox
            val sandboxRootStat = Os.lstat(File(allowedAppSandboxRoot).canonicalPath)
            val sandboxSelinux = readSelinuxContext(File(allowedAppSandboxRoot).canonicalPath)

            val destDir = File(destSandboxDir)
            if (destDir.exists()) {
                destDir.deleteRecursively()
            }
            destDir.mkdirs()

            copyDirectoryRaw(srcDir, destDir)

            // Hand ownership of sandbox copy back to unprivileged App UID so Rust engine can edit safely
            applyOwnershipAndModeRecursive(
                destDir,
                sandboxRootStat.st_uid,
                sandboxRootStat.st_gid,
                0b111_000_000,
                0b110_000_000,
            )
            if (sandboxSelinux.isNotBlank()) {
                restoreSelinuxContextRecursive(destDir.canonicalPath, sandboxSelinux)
            }

            return json.encodeToString(preserved)
        }

        override fun pushWorldFromSandbox(
            sourceSandboxDir: String,
            targetWorldDir: String,
            allowedAppSandboxRoot: String,
            originalMetadataJson: String,
        ): String {
            if (!PathSecurityPolicy.isInsideSandboxRoot(sourceSandboxDir, allowedAppSandboxRoot)) {
                throw SecurityException("拒绝从沙盒外路径回写: $sourceSandboxDir")
            }
            val targetCanonical = File(targetWorldDir).canonicalPath
            if (!PathSecurityPolicy.isAllowedMinecraftWorldPath(targetCanonical)) {
                throw SecurityException("拒绝回写非白名单路径: $targetWorldDir")
            }

            val pkg = PathSecurityPolicy.extractPackageFromWorldPath(targetCanonical)
            if (pkg != null && findRunningPackages(listOf(pkg)).isNotEmpty()) {
                throw IllegalStateException("检测到 $pkg 正在运行！请先彻底关闭 Minecraft 后再回写，防止 LevelDB 坏档。")
            }

            val srcDir = File(sourceSandboxDir)
            if (!File(srcDir, "level.dat").exists() || !File(srcDir, "db/CURRENT").exists()) {
                throw IllegalStateException("沙盒存档缺少 level.dat 或 db/CURRENT，已中止回写保护原存档。")
            }

            val targetDir = File(targetCanonical)
            val parentDir = targetDir.parentFile
                ?: throw IllegalStateException("无法获取目标存档父目录")

            val meta = runCatching {
                json.decodeFromString<PreservedFileMeta>(originalMetadataJson)
            }.getOrElse {
                val st = Os.lstat(if (targetDir.exists()) targetCanonical else parentDir.canonicalPath)
                PreservedFileMeta(
                    uid = st.st_uid,
                    gid = st.st_gid,
                    dirMode = st.st_mode and 0x0FFF,
                    fileMode = 0b110_110_000,
                    selinuxContext = readSelinuxContext(if (targetDir.exists()) targetCanonical else parentDir.canonicalPath),
                )
            }

            val token = UUID.randomUUID().toString().substring(0, 8)
            val stagingDir = File(parentDir, ".mcbe_staging_$token")
            val oldSwapDir = File(parentDir, ".mcbe_old_$token")

            try {
                if (stagingDir.exists()) stagingDir.deleteRecursively()
                stagingDir.mkdirs()

                // 1. Copy sandbox world into same-filesystem staging directory
                copyDirectoryRaw(srcDir, stagingDir)

                // Verify integrity inside staging directory before swapping
                if (!File(stagingDir, "level.dat").exists() || !File(stagingDir, "db/CURRENT").exists()) {
                    throw IllegalStateException("暂存目录校验失败，已自动回滚。")
                }

                // 2. Restore exact POSIX UID/GID/permissions & SELinux context on staging dir
                applyOwnershipAndModeRecursive(
                    stagingDir,
                    meta.uid,
                    meta.gid,
                    meta.dirMode,
                    meta.fileMode,
                )
                restoreSelinuxContextRecursive(stagingDir.canonicalPath, meta.selinuxContext)

                // 3. Atomic same-filesystem swap with rollback guard
                val hadExisting = targetDir.exists()
                if (hadExisting && !targetDir.renameTo(oldSwapDir)) {
                    throw IllegalStateException("无法原子移出旧存档目录，请检查挂载命名空间与权限。")
                }
                if (!stagingDir.renameTo(targetDir)) {
                    // Rollback original directory immediately!
                    if (hadExisting) {
                        oldSwapDir.renameTo(targetDir)
                    }
                    throw IllegalStateException("原子替换目标存档失败，已恢复原存档。")
                }

                // 4. Clean up old directory only after swap succeeds
                if (oldSwapDir.exists()) {
                    oldSwapDir.deleteRecursively()
                }
                return "OK"
            } catch (t: Throwable) {
                runCatching { if (stagingDir.exists()) stagingDir.deleteRecursively() }
                throw t
            }
        }

        override fun resolvePackageApkPaths(targetPackages: Array<String>?): String {
            val pkgs = PathSecurityPolicy.sanitizePackages(targetPackages)
            val results = mutableListOf<PackageApkInfo>()
            for (pkg in pkgs) {
                val out = runArgvCommand(listOf("/system/bin/pm", "path", pkg)) ?: continue
                val paths = out.lineSequence()
                    .map { it.trim() }
                    .filter { it.startsWith("package:") }
                    .map { it.removePrefix("package:").trim() }
                    .filter { p ->
                        p.endsWith(".apk") &&
                            !p.contains("..") &&
                            (p.startsWith("/data/app/") || p.startsWith("/system/") || p.startsWith("/product/") || p.startsWith("/vendor/"))
                    }
                    .toList()
                if (paths.isNotEmpty()) {
                    results.add(PackageApkInfo(packageName = pkg, apkPaths = paths))
                }
            }
            return json.encodeToString(results)
        }
    }

    private fun probeCandidateRoots(pkgs: List<String>, userId: Int): List<Triple<File, String, String>> {
        val list = mutableListOf<Triple<File, String, String>>()
        for (pkg in pkgs) {
            list += Triple(
                File("/data/media/$userId/Android/data/$pkg/files/games/com.mojang/minecraftWorlds"),
                pkg,
                "external",
            )
            list += Triple(
                File("/storage/emulated/$userId/Android/data/$pkg/files/games/com.mojang/minecraftWorlds"),
                pkg,
                "external",
            )
            list += Triple(
                File("/data/user/$userId/$pkg/files/games/com.mojang/minecraftWorlds"),
                pkg,
                "internal",
            )
        }
        list += Triple(
            File("/data/media/$userId/games/com.mojang/minecraftWorlds"),
            "legacy",
            "legacy",
        )
        return list
    }

    private fun findRunningPackages(packages: List<String>): List<String> {
        val targetSet = packages.toSet()
        val found = mutableSetOf<String>()
        val proc = File("/proc")
        val entries = proc.listFiles() ?: return emptyList()
        for (entry in entries) {
            val name = entry.name
            if (name.isEmpty() || !name[0].isDigit()) continue
            val cmdlineFile = File(entry, "cmdline")
            val raw = runCatching { cmdlineFile.readBytes() }.getOrNull() ?: continue
            if (raw.isEmpty()) continue
            val procName = String(raw, Charsets.UTF_8).substringBefore('\u0000').trim()
            for (pkg in targetSet) {
                if (procName == pkg || procName.startsWith("$pkg:")) {
                    found.add(pkg)
                }
            }
        }
        return found.toList()
    }

    private fun detectRootManagerHint(): String {
        val ksuEnv = System.getenv("KSU")
        val ksuVer = System.getenv("KSU_VER")
        val suVer = runArgvCommand(listOf("su", "-v"))?.trim().orEmpty()
        return when {
            suVer.contains("SukiSU", ignoreCase = true) -> "SukiSU ($suVer)"
            suVer.contains("KernelSU", ignoreCase = true) || ksuEnv == "true" ->
                "KernelSU / SukiSU (${ksuVer ?: suVer.ifBlank { "KSU" }})"
            suVer.contains("APatch", ignoreCase = true) -> "APatch ($suVer)"
            suVer.contains("MAGISK", ignoreCase = true) -> "Magisk ($suVer)"
            suVer.isNotBlank() -> suVer
            else -> "Standard su (UID=${Os.getuid()})"
        }
    }

    private fun readSelinuxContext(path: String): String {
        // Use argv array (never a shell string) to query SELinux label safely
        val out = runArgvCommand(listOf("/system/bin/ls", "-Zd", path))
            ?: runArgvCommand(listOf("toybox", "ls", "-Zd", path))
            ?: return ""
        val token = out.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        return if (token.startsWith("u:object_r:")) token else ""
    }

    private fun restoreSelinuxContextRecursive(path: String, context: String) {
        if (context.startsWith("u:object_r:")) {
            val ok = runArgvCommandStatus(listOf("/system/bin/chcon", "-R", context, path))
            if (ok == 0) return
        }
        runArgvCommandStatus(listOf("/system/bin/restorecon", "-R", path))
    }

    private fun runArgvCommand(argv: List<String>): String? {
        return runCatching {
            val proc = ProcessBuilder(argv).redirectErrorStream(false).start()
            val text = proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor()
            if (proc.exitValue() == 0) text else null
        }.getOrNull()
    }

    private fun runArgvCommandStatus(argv: List<String>): Int {
        return runCatching {
            val proc = ProcessBuilder(argv).redirectErrorStream(true).start()
            proc.inputStream.close()
            proc.waitFor()
        }.getOrDefault(-1)
    }

    private fun copyDirectoryRaw(src: File, dst: File) {
        if (!dst.exists()) dst.mkdirs()
        val files = src.listFiles() ?: return
        val buffer = ByteArray(64 * 1024)
        for (f in files) {
            // Skip LevelDB LOCK file and hidden staging artifacts
            if (f.name == "LOCK" || f.name.startsWith(".mcbe_")) continue
            val target = File(dst, f.name)
            if (f.isDirectory) {
                copyDirectoryRaw(f, target)
            } else if (f.isFile) {
                FileInputStream(f).use { input ->
                    FileOutputStream(target).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                        }
                        output.fd.sync()
                    }
                }
            }
        }
    }

    private fun applyOwnershipAndModeRecursive(
        root: File,
        uid: Int,
        gid: Int,
        dirMode: Int,
        fileMode: Int,
    ) {
        fun walk(f: File) {
            runCatching { Os.chown(f.absolutePath, uid, gid) }
            runCatching { Os.chmod(f.absolutePath, if (f.isDirectory) dirMode else fileMode) }
            if (f.isDirectory) {
                f.listFiles()?.forEach { walk(it) }
            }
        }
        walk(root)
    }

    private fun computeDirectorySize(dir: File): Long {
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.add(dir)
        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()
            val list = cur.listFiles() ?: continue
            for (f in list) {
                if (f.isDirectory) stack.add(f) else total += f.length()
            }
        }
        return total
    }

    private fun parseHexField(status: String, prefix: String): Long {
        val line = status.lineSequence().firstOrNull { it.startsWith(prefix) } ?: return 0L
        val hex = line.removePrefix(prefix).trim()
        return hex.toULongOrNull(16)?.toLong() ?: 0L
    }
}
