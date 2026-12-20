package com.zcl.client

import android.content.Context
import org.json.JSONObject

/** Shared settings for the launcher UI and its WebView bridge. */
internal object AdvancedPreferences {
    private val profiles = setOf("balanced", "fast", "save", "custom", "legacy")
    private val gyroModes = setOf("off", "always", "touch", "key")

    fun read(context: Context): JSONObject {
        val performance = context.getSharedPreferences("zcl_perf", Context.MODE_PRIVATE)
        val touch = context.getSharedPreferences("touch-v2", Context.MODE_PRIVATE)
        return JSONObject().apply {
            put("performanceProfile", performance.getString("profile", "balanced")?.takeIf { it in profiles } ?: "balanced")
            put("monitor", performance.getBoolean("monitor", false))
            put("autoHeap", performance.getBoolean("autoHeap", false))
            put("gcLog", performance.getBoolean("gcLog", false))
            put("gyro", touch.getString("gyro", "off")?.takeIf { it in gyroModes } ?: "off")
            put("gx", touch.getFloat("gx", 1f).toDouble())
            put("gy", touch.getFloat("gy", 1f).toDouble())
            put("invertX", touch.getBoolean("invertX", false))
            put("invertY", touch.getBoolean("invertY", false))
            put("calibrate", touch.getBoolean("calibrate", true))
            put("noise", touch.getFloat("noise", .012f).toDouble())
        }
    }

    fun save(context: Context, key: String, value: Any) {
        val performance = context.getSharedPreferences("zcl_perf", Context.MODE_PRIVATE)
        val touch = context.getSharedPreferences("touch-v2", Context.MODE_PRIVATE)
        when (key) {
            "performanceProfile", "profile" -> {
                require(value is String && value in profiles) { "无效的性能模式" }
                val edit = performance.edit().putString("profile", value)
                if (value == "legacy") {
                    listOf("autoHeap", "monitor", "gcLog", "g1", "workers").forEach { edit.remove(it) }
                }
                edit.apply()
            }
            "monitor", "autoHeap", "gcLog" -> {
                require(value is Boolean) { "需要布尔值" }
                performance.edit().putBoolean(key, value).apply()
            }
            "gyro" -> {
                require(value is String && value in gyroModes) { "无效的陀螺仪模式" }
                touch.edit().putString(key, value).apply()
            }
            "invertX", "invertY", "calibrate" -> {
                require(value is Boolean) { "需要布尔值" }
                touch.edit().putBoolean(key, value).apply()
            }
            "gx", "gy", "noise" -> {
                require(value is Number && value.toFloat().isFinite()) { "需要有效数字" }
                val number = if (key == "noise") value.toFloat().coerceIn(0f, .08f)
                    else value.toFloat().coerceIn(.1f, 3f)
                touch.edit().putFloat(key, number).apply()
            }
            else -> throw IllegalArgumentException("未知高级设置")
        }
    }
}
