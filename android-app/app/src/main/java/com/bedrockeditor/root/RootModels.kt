package com.bedrockeditor.root

import kotlinx.serialization.Serializable

@Serializable
data class RootDiagnostics(
    val granted: Boolean = false,
    val uid: Int = -1,
    val gid: Int = -1,
    val rootManagerHint: String = "未连接",
    val selinuxEnforcing: Boolean = true,
    val selinuxContext: String = "unknown",
    val isGlobalMountNamespace: Boolean = false,
    val capChown: Boolean = false,
    val capDacOverride: Boolean = false,
    val capFowner: Boolean = false,
    val capSetuid: Boolean = false,
    val minecraftRunning: Boolean = false,
    val runningPackages: List<String> = emptyList(),
    val accessibleWorldRoots: List<String> = emptyList(),
    val advisories: List<String> = emptyList(),
)

@Serializable
data class RootWorldMeta(
    val folderName: String,
    val worldName: String,
    val fullPath: String,
    val packageName: String,
    val storageArea: String, // "external" | "internal" | "legacy"
    val lastModifiedMs: Long,
    val sizeBytes: Long,
    val hasIcon: Boolean,
)

@Serializable
data class PreservedFileMeta(
    val uid: Int,
    val gid: Int,
    val dirMode: Int,
    val fileMode: Int,
    val selinuxContext: String,
)

@Serializable
data class PackageApkInfo(
    val packageName: String,
    val apkPaths: List<String> = emptyList(),
)
