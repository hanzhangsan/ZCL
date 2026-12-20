package com.zcl.client

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.zcl.client.auth.Account
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class GameLaunchCoordinator(
    private val app: Context,
    private val settings: SharedPreferences,
    private val operations: LauncherOperations,
) {
    suspend fun snapshotSettings(memoryOverride: Int = 0, heightOverride: Int = -1): LaunchSettings = operations.settings {
        val profile = PerformanceProfile.read(app, memoryOverride.takeIf { it > 0 } ?: settings.getInt("xmx_mb", 3072))
        LaunchSettings(
            profile.heapMb,
            (heightOverride.takeIf { it >= 0 } ?: settings.getInt("render_height", 0)).let { selected ->
                when {
                    profile.heightLimit == 0 -> selected
                    selected == 0 -> profile.heightLimit
                    else -> minOf(selected, profile.heightLimit)
                }
            },
            settings.getBoolean("event_input", false),
            settings.getLong("event_input_attempt", 0L),
            settings.getBoolean("core_experiment", false),
            settings.getBoolean("performance_capture", false),
            settings.getBoolean("surface_view_experiment", false),
            settings.getLong("surface_view_attempt", 0L),
            profile,
        )
    }

    suspend fun intent(instance: Instance, launchSettings: LaunchSettings, sessionId: String, account: Account?): Intent {
        val backpack = instance.isFabric && withContext(Dispatchers.IO) {
            instance.modsDir.listFiles()?.any {
                it.isFile && it.name.startsWith("travelersbackpack") && it.name.endsWith(".jar")
            } == true
        }
        return Intent(app, GameActivity::class.java).apply {
            putExtra(GameLaunchSession.EXTRA, sessionId)
            putExtra("touchOptions", touchBundle(app))
            putExtra(if (instance.isFabric) "fabric" else "minecraft", true)
            putExtra("instanceId", instance.id)
            putExtra("instanceDir", instance.rootDir.absolutePath)
            putExtra("versionId", instance.versionId)
            putExtra("loaderKind", instance.loaderKind)
            putExtra("loaderVersion", instance.loaderVersion)
            putExtra("runtimeDir", instance.runtimeDir.absolutePath)
            putExtra("librariesDir", instance.librariesDir.absolutePath)
            putExtra("assetsDir", instance.assetsDir.absolutePath)
            putExtra("clientJar", instance.clientJar.absolutePath)
            putExtra("eventInput", launchSettings.eventInput)
            putExtra("eventInputAttempt", launchSettings.eventAttempt)
            putExtra("coreExperiment", launchSettings.coreExperiment)
            putExtra("performanceCapture", launchSettings.capture)
            putExtra("surfaceViewExperiment", launchSettings.surfaceView)
            putExtra("surfaceViewAttempt", launchSettings.surfaceAttempt)
            putExtra("renderHeight", launchSettings.renderHeight)
            putExtra("zclProfile", launchSettings.profile.name)
            putExtra("zclMonitor", launchSettings.profile.monitor)
            putExtra("zclTargetFps", launchSettings.profile.targetFps)
            account?.let {
                putExtra("accessToken", it.accessToken)
                putExtra("uuid", it.uuid)
                putExtra("username", it.name)
            }
            if (instance.isFabric) putExtra("travelersBackpack", backpack)
        }
    }
}

internal data class LaunchSettings(
    val memory: Int,
    val renderHeight: Int,
    val eventInput: Boolean,
    val eventAttempt: Long,
    val coreExperiment: Boolean,
    val capture: Boolean,
    val surfaceView: Boolean,
    val surfaceAttempt: Long,
    val profile: PerformanceProfile,
)
