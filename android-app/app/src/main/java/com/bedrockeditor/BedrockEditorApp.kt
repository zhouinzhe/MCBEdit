package com.bedrockeditor

import android.app.Application
import com.topjohnwu.superuser.Shell

class BedrockEditorApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Configure libsu builder lazily; DO NOT invoke Shell.getShell() on launch so
        // SukiSU Nova / KernelSU root hiding and App Profiles are untouched unless user enables Root.
        Shell.enableVerboseLogging = BuildConfig.DEBUG
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setTimeout(10)
        )
    }
}
