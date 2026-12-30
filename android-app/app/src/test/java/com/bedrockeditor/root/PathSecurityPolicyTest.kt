package com.bedrockeditor.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PathSecurityPolicyTest {
    @Test
    fun allowsValidMinecraftBedrockWorldPaths() {
        assertTrue(
            PathSecurityPolicy.isAllowedMinecraftWorldPath(
                "/data/media/0/Android/data/com.mojang.minecraftpe/files/games/com.mojang/minecraftWorlds/abc123=="
            )
        )
        assertTrue(
            PathSecurityPolicy.isAllowedMinecraftWorldPath(
                "/data/user/0/com.mojang.minecraftbeta/files/games/com.mojang/minecraftWorlds/My World 1"
            )
        )
        assertEquals(
            "com.mojang.minecraftpe",
            PathSecurityPolicy.extractPackageFromWorldPath(
                "/data/media/0/Android/data/com.mojang.minecraftpe/files/games/com.mojang/minecraftWorlds/w1"
            )
        )
    }

    @Test
    fun rejectsTraversalAndNonMinecraftPaths() {
        assertFalse(PathSecurityPolicy.isAllowedMinecraftWorldPath("/system/bin/sh"))
        assertFalse(PathSecurityPolicy.isAllowedMinecraftWorldPath("/data/data/com.android.settings/files"))
        assertFalse(
            PathSecurityPolicy.isAllowedMinecraftWorldPath(
                "/data/media/0/Android/data/com.mojang.minecraftpe/files/games/com.mojang/minecraftWorlds/../../evil"
            )
        )
        assertFalse(
            PathSecurityPolicy.isAllowedMinecraftWorldPath(
                "/data/media/0/Android/data/com.mojang.minecraftpe/files/games/com.mojang/minecraftWorlds/.mcbe_staging_1234"
            )
        )
    }

    @Test
    fun validatesSandboxContainmentAndZipSlip() {
        assertTrue(
            PathSecurityPolicy.isInsideSandboxRoot(
                "/data/user/0/com.bedrockeditor/files/workspaces/ws1/world",
                "/data/user/0/com.bedrockeditor/files/workspaces"
            )
        )
        assertFalse(
            PathSecurityPolicy.isInsideSandboxRoot(
                "/data/user/0/com.bedrockeditor/files/workspaces/../databases/secret.db",
                "/data/user/0/com.bedrockeditor/files/workspaces"
            )
        )
        assertTrue(PathSecurityPolicy.isSafeRelativeEntryPath("db/000005.ldb"))
        assertFalse(PathSecurityPolicy.isSafeRelativeEntryPath("../../etc/passwd"))
        assertFalse(PathSecurityPolicy.isSafeRelativeEntryPath("/absolute/path"))
    }
}
