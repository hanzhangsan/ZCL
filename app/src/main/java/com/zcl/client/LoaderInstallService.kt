package com.zcl.client

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Bundle
import android.os.ResultReceiver
import java.io.File

/** Owns one HotSpot VM. Android destroys the process when the install is released. */
class LoaderInstallService : Service() {
    private var started = false

    override fun onBind(intent: Intent): IBinder {
        if (!started) {
            started = true
            @Suppress("DEPRECATION")
            val completion = requireNotNull(intent.getParcelableExtra<ResultReceiver>(EXTRA_COMPLETION))
            Thread {
                val dir = File(requireNotNull(intent.getStringExtra("work")))
                val result = try {
                    System.loadLibrary("zclgamehost")
                    val bridge = File(dir, "installer-bridge.jar")
                    assets.open("game-bridge.jar").use { input -> bridge.outputStream().use { input.copyTo(it) } }
                    runProcessors(
                        File(filesDir, "jre25").absolutePath, bridge.absolutePath,
                        applicationInfo.nativeLibraryDir, cacheDir.absolutePath, dir.absolutePath,
                        File(dir, "processor-plan.bin").absolutePath,
                    )
                } catch (error: Throwable) {
                    "FAIL: ${error.message}"
                }
                completion.send(if (result.startsWith("OK:")) 0 else 1, Bundle().apply {
                    putString("status", result)
                })
            }.start()
        }
        return Binder()
    }

    override fun onDestroy() {
        super.onDestroy()
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    companion object {
        const val EXTRA_COMPLETION = "processor-completion"
    }

    private external fun runProcessors(
        jre: String, bridge: String, nativeLibraries: String, cache: String, root: String, job: String,
    ): String
}
