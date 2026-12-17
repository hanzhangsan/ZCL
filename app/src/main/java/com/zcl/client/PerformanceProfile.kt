package com.zcl.client

import android.app.ActivityManager
import android.content.Context
import java.io.File

internal data class PerformanceProfile(
    val name: String,
    val monitor: Boolean,
    val autoHeap: Boolean,
    val gcLog: Boolean,
    val g1: Boolean,
    val workers: Int,
    val targetFps: Int,
    val heapMb: Int,
) {
    fun stage(directory: File) {
        directory.mkdirs()
        File(directory, "zcl-perf-profile").writeText("$name $targetFps")
        marker(directory, "zcl-gc-log", gcLog)
        marker(directory, "zcl-g1", g1)
    }

    companion object {
        private fun marker(directory: File, name: String, enabled: Boolean) {
            val file = File(directory, name)
            if (enabled) file.writeText("1") else if (file.exists()) check(file.delete())
        }

        fun read(context: Context, manualHeap: Int): PerformanceProfile {
            val prefs = context.getSharedPreferences("zcl_perf", 0)
            val name = prefs.getString("profile", "balanced")?.takeIf {
                it in setOf("balanced", "fast", "save", "custom", "legacy")
            } ?: "balanced"
            val auto = prefs.getBoolean("autoHeap", false)
            val monitor = prefs.getBoolean("monitor", false)
            val thermal = if (monitor) {
                runCatching {
                    val parts = File(context.filesDir, "zcl-thermal").readText().trim().split(Regex("\\s+"))
                    val level = parts[0].toInt()
                    val age = System.currentTimeMillis() - parts[1].toLong()
                    if (age in 0..120000 && level in 0..3) level else 0
                }.getOrDefault(0)
            } else 0
            val baseFps = when (name) {
                "fast" -> 90
                "save" -> 30
                "balanced" -> 60
                else -> 0
            }
            val fps = if (baseFps == 0) 0 else when (thermal) {
                3 -> minOf(baseFps, 30)
                2 -> minOf(baseFps, 45)
                else -> baseFps
            }
            val heap = if (auto) {
                val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val info = ActivityManager.MemoryInfo()
                manager.getMemoryInfo(info)
                val availableMb = info.availMem / (1024 * 1024)
                ((availableMb * 55 / 100).toInt() / 256 * 256).coerceIn(1024, 8192)
            } else manualHeap.coerceIn(1024, 8192)
            return PerformanceProfile(name, monitor, auto, prefs.getBoolean("gcLog", false),
                prefs.getBoolean("g1", false), prefs.getInt("workers", 0).coerceAtLeast(0), fps, heap)
        }
    }
}
