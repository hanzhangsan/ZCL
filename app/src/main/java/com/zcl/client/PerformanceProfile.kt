package com.zcl.client

import android.app.ActivityManager
import android.content.Context
import java.io.File

internal data class PerformanceProfile(
    val name: String,
    val monitor: Boolean,
    val autoHeap: Boolean,
    val gcLog: Boolean,
    val targetFps: Int,
    val heapMb: Int,
    val renderDistance: Int,
    val simulationDistance: Int,
) {
    fun stage(directory: File) {
        directory.mkdirs()
        File(directory, "zcl-perf-profile").writeText("$name $targetFps $renderDistance $simulationDistance")
        val marker = File(directory, "zcl-gc-log")
        if (gcLog) marker.writeText("1") else if (marker.exists()) check(marker.delete())
    }

    companion object {
        fun read(context: Context, manualHeap: Int): PerformanceProfile {
            val prefs = context.getSharedPreferences("zcl_perf", 0)
            val name = prefs.getString("profile", "balanced")?.takeIf {
                it in setOf("balanced", "fast", "save", "custom", "legacy")
            } ?: "balanced"
            val auto = prefs.getBoolean("autoHeap", false)
            val thermal = runCatching {
                val parts = File(context.filesDir, "zcl-thermal").readText().trim().split(Regex("\\s+"))
                val level = parts[0].toInt()
                val age = System.currentTimeMillis() - parts[1].toLong()
                if (age in 0..120000 && level in 0..3) level else 0
            }.getOrDefault(0)
            val baseFps = when (name) {
                "fast" -> 90
                "save" -> 30
                "balanced" -> 60
                else -> 0
            }
            val fps = if (baseFps == 0) 0 else when (thermal) {
                3 -> minOf(baseFps, 30)
                2 -> minOf(baseFps, 60)
                else -> baseFps
            }
            val distances = when (name) {
                "fast" -> 8 to 6
                "save" -> 6 to 5
                "balanced" -> 12 to 8
                else -> 0 to 0
            }
            val heap = if (auto) {
                val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val info = ActivityManager.MemoryInfo()
                manager.getMemoryInfo(info)
                val totalMb = info.totalMem / (1024 * 1024)
                val availableMb = info.availMem / (1024 * 1024)
                val tier = when {
                    totalMb < 5500 -> 1536
                    totalMb < 7500 -> 2048
                    totalMb < 11000 -> 3072
                    totalMb < 15000 -> 4096
                    else -> 6144
                }
                val budget = minOf(tier.toLong(), (availableMb - 1024).coerceAtLeast(0) * 65 / 100)
                (budget.toInt() / 256 * 256).coerceIn(1024, 8192)
            } else manualHeap.coerceIn(1024, 8192)
            return PerformanceProfile(name, prefs.getBoolean("monitor", false), auto,
                prefs.getBoolean("gcLog", false), fps, heap, distances.first, distances.second)
        }
    }
}
