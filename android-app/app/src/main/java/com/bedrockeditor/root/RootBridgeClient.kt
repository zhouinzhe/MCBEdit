package com.bedrockeditor.root

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json

/**
 * On-demand RootService Binder client.
 * Never probes `su` automatically during cold start to preserve SukiSU Nova / KernelSU hiding semantics.
 */
class RootBridgeClient(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile
    private var service: IWorldBridgeService? = null
    private var connection: ServiceConnection? = null

    val isConnected: Boolean
        get() = service?.asBinder()?.isBinderAlive == true

    /**
     * Explicitly connects to WorldBridgeRootService when the user activates Root mode.
     */
    suspend fun connect(): Result<IWorldBridgeService> = withContext(Dispatchers.Main) {
        service?.takeIf { it.asBinder().isBinderAlive }?.let { return@withContext Result.success(it) }

        val hasRoot = withContext(Dispatchers.IO) {
            runCatching {
                Shell.getShell().isRoot
            }.getOrDefault(false)
        }
        if (!hasRoot) {
            return@withContext Result.failure(
                IllegalStateException("未获取到 Root 权限。请在 SukiSU Nova / KernelSU / Magisk 管理器中为本应用授予 Root 权限后重试。")
            )
        }

        val deferred = CompletableDeferred<Result<IWorldBridgeService>>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val iface = IWorldBridgeService.Stub.asInterface(binder)
                service = iface
                if (!deferred.isCompleted) {
                    if (iface != null) deferred.complete(Result.success(iface))
                    else deferred.complete(Result.failure(IllegalStateException("RootService 绑定返回空接口")))
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
            }
        }
        connection = conn

        val intent = Intent(context, WorldBridgeRootService::class.java)
        try {
            RootService.bind(intent, conn)
            withTimeout(12_000L) { deferred.await() }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    fun disconnect() {
        connection?.let { conn ->
            runCatching { RootService.unbind(conn) }
        }
        connection = null
        service = null
    }

    suspend fun inspectEnvironment(targetPackages: List<String>): Result<RootDiagnostics> =
        withService { svc ->
            val raw = svc.inspectEnvironment(targetPackages.toTypedArray())
            json.decodeFromString(raw)
        }

    suspend fun listMinecraftWorlds(targetPackages: List<String>, userId: Int = 0): Result<List<RootWorldMeta>> =
        withService { svc ->
            val raw = svc.listMinecraftWorlds(targetPackages.toTypedArray(), userId)
            json.decodeFromString(raw)
        }

    suspend fun isMinecraftRunning(targetPackages: List<String>): Result<Boolean> =
        withService { svc ->
            svc.isMinecraftRunning(targetPackages.toTypedArray())
        }

    suspend fun pullWorldToSandbox(
        sourceWorldDir: String,
        destSandboxDir: String,
        allowedSandboxRoot: String,
    ): Result<String> = withService { svc ->
        svc.pullWorldToSandbox(sourceWorldDir, destSandboxDir, allowedSandboxRoot)
    }

    suspend fun pushWorldFromSandbox(
        sourceSandboxDir: String,
        targetWorldDir: String,
        allowedSandboxRoot: String,
        originalMetadataJson: String,
    ): Result<String> = withService { svc ->
        svc.pushWorldFromSandbox(
            sourceSandboxDir,
            targetWorldDir,
            allowedSandboxRoot,
            originalMetadataJson,
        )
    }

    suspend fun resolvePackageApkPaths(targetPackages: List<String>): Result<List<PackageApkInfo>> =
        withService { svc ->
            val raw = svc.resolvePackageApkPaths(targetPackages.toTypedArray())
            json.decodeFromString(raw)
        }

    private suspend fun <T> withService(block: (IWorldBridgeService) -> T): Result<T> {
        val svc = connect().getOrElse { return Result.failure(it) }
        return withContext(Dispatchers.IO) {
            runCatching { block(svc) }
        }
    }
}
