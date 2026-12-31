package com.bedrockeditor

import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.bedrockeditor.storage.AppThemeMode
import com.bedrockeditor.storage.SandboxWorldEntry
import com.bedrockeditor.ui.AppScreen
import com.bedrockeditor.ui.AppSettingsScreen
import com.bedrockeditor.ui.EditorViewModel
import com.bedrockeditor.ui.HomeScreen
import com.bedrockeditor.ui.InventoryEditorScreen
import com.bedrockeditor.ui.MapWorkbenchScreen
import com.bedrockeditor.ui.NbtTreeEditorScreen
import com.bedrockeditor.ui.SeedFinderScreen
import com.bedrockeditor.ui.VoxelPreviewScreen
import com.bedrockeditor.ui.WorldSettingsScreen
import com.bedrockeditor.ui.theme.BedrockEditorTheme

class MainActivity : ComponentActivity() {
    private val vm: EditorViewModel by viewModels()
    private var pendingExportEntry: SandboxWorldEntry? = null

    private val openMcworldLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = queryDisplayName(uri)
            vm.importMcworld(uri, name)
        }
    }

    private val openFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            vm.importFolder(uri)
        }
    }

    private val exportMcworldLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val entry = pendingExportEntry
        pendingExportEntry = null
        if (uri != null && entry != null) {
            vm.exportWorkspaceToMcworld(entry, uri)
        }
    }

    private val openTexturePackLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = queryDisplayName(uri)
            vm.importTexturePackArchive(uri, name)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val state by vm.state.collectAsState()
            val darkTheme = when (state.appPreferences.themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }

            BedrockEditorTheme(
                darkTheme = darkTheme,
                dynamicColor = state.appPreferences.dynamicColor,
            ) {
                val snackbarHostState = remember { SnackbarHostState() }
                var lastHomeBackMs by remember { mutableLongStateOf(0L) }

                // Guard HomeScreen against accidental single-back exit to launcher desktop
                BackHandler(enabled = state.screen == AppScreen.HOME) {
                    when {
                        state.errorMessage != null -> vm.clearError()
                        state.showDiagnosticsDialog -> vm.setShowDiagnostics(false)
                        else -> {
                            val now = System.currentTimeMillis()
                            if (now - lastHomeBackMs <= 2000L) {
                                finish()
                            } else {
                                lastHomeBackMs = now
                                vm.showToast("再按一次返回键退出 MCBEdit")
                            }
                        }
                    }
                }

                LaunchedEffect(state.toastMessage) {
                    val msg = state.toastMessage
                    if (msg != null) {
                        snackbarHostState.showSnackbar(msg)
                        vm.clearToast()
                    }
                }

                val triggerExport: (SandboxWorldEntry) -> Unit = { entry ->
                    pendingExportEntry = entry
                    val safeName = entry.worldName
                        .replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fa5_-]"), "_")
                        .ifBlank { "bedrock_world" }
                    exportMcworldLauncher.launch("$safeName.mcworld")
                }

                val triggerImportTexturePack: () -> Unit = {
                    openTexturePackLauncher.launch(
                        arrayOf("application/zip", "application/vnd.android.package-archive", "application/octet-stream", "*/*")
                    )
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        when (state.screen) {
                            AppScreen.HOME -> HomeScreen(
                                state = state,
                                vm = vm,
                                onImportMcworld = {
                                    openMcworldLauncher.launch(
                                        arrayOf("application/zip", "application/octet-stream", "*/*")
                                    )
                                },
                                onImportFolder = { openFolderLauncher.launch(null) },
                                onExportMcworld = triggerExport,
                            )
                            AppScreen.WORKBENCH -> MapWorkbenchScreen(
                                state = state,
                                vm = vm,
                                onExportMcworld = triggerExport,
                            )
                            AppScreen.INVENTORY -> InventoryEditorScreen(
                                state = state,
                                vm = vm,
                                onImportTexturePack = triggerImportTexturePack,
                            )
                            AppScreen.WORLD_SETTINGS -> WorldSettingsScreen(state = state, vm = vm)
                            AppScreen.NBT_TREE -> NbtTreeEditorScreen(state = state, vm = vm)
                            AppScreen.SEED_FINDER -> SeedFinderScreen(state = state, vm = vm)
                            AppScreen.APP_SETTINGS -> AppSettingsScreen(
                                state = state,
                                vm = vm,
                                onImportTexturePack = triggerImportTexturePack,
                            )
                            AppScreen.VOXEL_PREVIEW -> VoxelPreviewScreen(
                                state = state,
                                vm = vm,
                            )
                        }

                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 84.dp),
                        )

                        // Highest-priority Back interception while any native/IO busy task is running
                        BackHandler(enabled = state.busyMessage != null) {}

                        state.busyMessage?.let { msg ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.62f))
                                    .pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = MaterialTheme.shapes.large,
                                    tonalElevation = 8.dp,
                                ) {
                                    Column(
                                        modifier = Modifier.padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        CircularProgressIndicator()
                                        Spacer(Modifier.height(14.dp))
                                        Text(msg, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }

                        state.errorMessage?.let { err ->
                            AlertDialog(
                                onDismissRequest = { vm.clearError() },
                                title = { Text("操作提示 / 安全拦截") },
                                text = { Text(err) },
                                confirmButton = {
                                    TextButton(onClick = { vm.clearError() }) { Text("知道了") }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun queryDisplayName(uri: android.net.Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
