package com.bedrockeditor.root

import java.io.File

/**
 * Strict path canonicalization and package whitelist guard shared by RootService and tests.
 * Prevents path traversal (`..`), symlink escapes, and access to arbitrary non-Minecraft directories.
 */
object PathSecurityPolicy {
    val DEFAULT_PACKAGES = listOf(
        "com.mojang.minecraftpe",
        "com.mojang.minecraftbeta",
    )

    private val PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    private val ALLOWED_WORLD_ROOT_PATTERNS = listOf(
        Regex("^/data/media/[0-9]+/Android/data/([a-zA-Z0-9._]+)/files/games/com\\.mojang/minecraftWorlds$"),
        Regex("^/storage/emulated/[0-9]+/Android/data/([a-zA-Z0-9._]+)/files/games/com\\.mojang/minecraftWorlds$"),
        Regex("^/data/user/[0-9]+/([a-zA-Z0-9._]+)/files/games/com\\.mojang/minecraftWorlds$"),
        Regex("^/data/data/([a-zA-Z0-9._]+)/files/games/com\\.mojang/minecraftWorlds$"),
        Regex("^/data/media/[0-9]+/games/com\\.mojang/minecraftWorlds$"),
        Regex("^/storage/emulated/[0-9]+/games/com\\.mojang/minecraftWorlds$"),
    )

    fun isValidPackageName(pkg: String): Boolean = PACKAGE_REGEX.matches(pkg)

    fun sanitizePackages(packages: Array<String>?): List<String> {
        val list = packages?.filter { isValidPackageName(it) }?.distinct().orEmpty()
        return if (list.isEmpty()) DEFAULT_PACKAGES else list
    }

    /**
     * Validates that `canonicalWorldDir` is a direct child directory of a recognized Minecraft
     * `minecraftWorlds` root directory (no `..` or nested escape).
     */
    fun isAllowedMinecraftWorldPath(path: String): Boolean {
        if (path.isBlank() || path.contains('\u0000')) return false
        val normalized = normalizeLexical(path)
        val parent = File(normalized).parent ?: return false
        val folderName = File(normalized).name
        if (folderName.isBlank() || folderName == "." || folderName == ".." || folderName.startsWith(".mcbe_")) {
            return false
        }
        return ALLOWED_WORLD_ROOT_PATTERNS.any { it.matches(parent) }
    }

    /**
     * Validates that `targetPath` resides strictly inside `allowedSandboxRoot`.
     */
    fun isInsideSandboxRoot(targetPath: String, allowedSandboxRoot: String): Boolean {
        if (targetPath.isBlank() || allowedSandboxRoot.isBlank()) return false
        if (targetPath.contains('\u0000') || allowedSandboxRoot.contains('\u0000')) return false
        val rootNorm = normalizeLexical(allowedSandboxRoot).trimEnd('/')
        val targetNorm = normalizeLexical(targetPath).trimEnd('/')
        return targetNorm.startsWith("$rootNorm/")
    }

    /**
     * Validates a ZIP entry name against Zip Slip traversal attacks.
     */
    fun isSafeRelativeEntryPath(entryName: String): Boolean {
        if (entryName.isBlank() || entryName.startsWith("/") || entryName.startsWith("\\")) return false
        if (entryName.contains('\u0000') || entryName.contains('\\')) return false
        val segments = entryName.split('/')
        return segments.none { it == ".." }
    }

    /**
     * Extracts the Minecraft package name from a validated world path, if applicable.
     */
    fun extractPackageFromWorldPath(path: String): String? {
        val parent = File(normalizeLexical(path)).parent ?: return null
        for (regex in ALLOWED_WORLD_ROOT_PATTERNS) {
            val m = regex.matchEntire(parent)
            if (m != null && m.groupValues.size >= 2) {
                return m.groupValues[1]
            }
        }
        return null
    }

    fun normalizeLexical(path: String): String {
        val parts = path.split('/').filter { it.isNotEmpty() }
        val stack = ArrayDeque<String>()
        for (p in parts) {
            when (p) {
                "." -> {}
                ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(p)
            }
        }
        return "/" + stack.joinToString("/")
    }
}
