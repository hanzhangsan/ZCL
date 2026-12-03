package com.zcl.client

import android.content.Context
import com.zcl.client.download.ClientLoader
import com.zcl.client.download.DownloadProgress
import com.zcl.client.download.FabricInstaller
import com.zcl.client.download.VersionDownloader
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class LauncherInstallCoordinator(
    private val app: Context,
    private val files: LauncherFiles,
    private val operations: LauncherOperations,
) {
    suspend fun install(
        instance: Instance, budget: Int, progress: (DownloadProgress) -> Unit,
        pool: CoroutineDispatcher,
    ) {
        VersionDownloader.download(instance.versionId, instance.rootDir, budget, progress,
            instance.runtimeDir, instance.clientJar, pool)
        when (instance.loaderKind) {
            "fabric" -> FabricInstaller.install(app, instance, progress, pool, budget,
                includeMods = !File(instance.rootDir, ".zcl-cloud-source").isFile)
            "forge", "neoforge" -> {
                withContext(Dispatchers.IO) { files.ensureJre() }
                ClientLoader.install(app, instance, pool, budget, progress)
            }
        }
    }

    suspend fun <T> provision(instance: Instance, install: suspend () -> T): T =
        operations.useFiles(instance) {
            withContext(Dispatchers.IO) { instance.installPending.createNewFile() }
            val result = install()
            withContext(Dispatchers.IO) {
                check(instance.installPending.delete() || !instance.installPending.exists()) { "无法发布安装结果" }
            }
            result
        }
}
