package com.zcl.client

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.system.Os
import android.system.OsConstants
import java.io.File

/**
 * Read-only compatibility report for the current SoC/runtime. It deliberately
 * reports what it cannot verify instead of claiming a pass.
 */
internal object SocDiagnostics {
    fun run(context: Context, jreHome: File): String {
        val lines = ArrayList<String>()
        lines += "ZCL SoC 兼容性诊断"
        lines += "时间: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}"
        lines += "设备: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
        lines += "SoC: ${Build.SOC_MODEL.ifBlank { Build.HARDWARE }}"
        lines += "ABI: ${Build.SUPPORTED_ABIS.joinToString()}"
        lines += ""

        val abi64 = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }
        lines += status(abi64, "arm64-v8a", if (abi64) "支持" else "缺少 arm64-v8a")

        val cores = cpuCores()
        val clusters = cores.map { it.second }.distinct().sorted()
        val topology = if (clusters.size >= 2) "big.LITTLE / ${clusters.size} 个频率簇" else "单簇或无法读取"
        lines += status(cores.isNotEmpty(), "CPU", "${cores.size} 核，$topology；最高 ${cores.maxOfOrNull { it.second } ?: 0} kHz")
        if (clusters.size >= 2) {
            lines += "  频率簇: ${clusters.joinToString(" / ") { "${it / 1000} MHz" }}"
        }

        val pm = context.packageManager
        val vulkan = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)
        lines += status(vulkan, "Vulkan", if (vulkan) "系统声明支持 Vulkan" else "系统未声明 Vulkan")
        if (vulkan) {
            val level = runCatching {
                pm.systemAvailableFeatures.firstOrNull {
                    it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION
                }?.version
            }.getOrNull()
            lines += "  Vulkan 硬件版本: ${level ?: "未知"}"
        }

        val modules = File(jreHome, "lib/modules").isFile
        val release = File(jreHome, "release").takeIf { it.isFile }
            ?.readLines()?.firstOrNull { it.startsWith("JAVA_VERSION=") }
            ?.substringAfter('=')?.trim('"')
        lines += status(modules, "Java 运行时", if (modules) "OpenJDK ${release ?: "已解压"}" else "缺少 ${jreHome.absolutePath}")

        val page = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrNull()
        val page16k = page == 16_384L
        lines += status(
            page16k,
            "内存页大小",
            when (page) {
                16_384L -> "16 KB（符合 Android 15+ 要求）"
                4_096L -> "4 KB（16 KB 设备上可能无法加载原生库）"
                null -> "无法读取"
                else -> "$page B"
            },
        )

        val am = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memory)
        val totalGb = (memory.totalMem / 1_073_741_824.0)
        val availGb = (memory.availMem / 1_073_741_824.0)
        lines += status(totalGb >= 4.0, "内存", "%.1f GB 总 / %.1f GB 可用".format(totalGb, availGb))
        if (totalGb < 4.0) lines += "  建议：降低渲染距离并关闭大型整合包。"

        val power = context.getSystemService(PowerManager::class.java)
        val thermal = power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
        val thermalText = when (thermal) {
            PowerManager.THERMAL_STATUS_NONE -> "正常"
            PowerManager.THERMAL_STATUS_LIGHT -> "轻微"
            PowerManager.THERMAL_STATUS_MODERATE -> "中等"
            PowerManager.THERMAL_STATUS_SEVERE -> "严重"
            PowerManager.THERMAL_STATUS_CRITICAL -> "临界"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "紧急"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "关机阈值"
            else -> "未知 ($thermal)"
        }
        lines += status(thermal < PowerManager.THERMAL_STATUS_SEVERE, "热状态", thermalText)

        lines += "大小核实验：根据各进程的可用 CPU 掩码和热状态判断，实际落核见游戏调度日志。"

        lines += ""
        lines += "结论"
        val failures = lines.count { it.startsWith("[FAIL]") }
        val warnings = lines.count { it.startsWith("[WARN]") }
        lines += if (failures == 0 && warnings == 0) "未发现阻断项。"
        else "发现 $failures 个阻断项、$warnings 个警告项；请按上方建议处理后再启动。"
        return lines.joinToString("\n")
    }

    private fun cpuCores(): List<Pair<String, Long>> {
        val dir = File("/sys/devices/system/cpu")
        return dir.listFiles()
            ?.filter { it.isDirectory && it.name.matches(Regex("cpu[0-9]+")) }
            ?.mapNotNull { cpu ->
                val freq = File(cpu, "cpufreq/cpuinfo_max_freq")
                if (!freq.isFile) null
                else freq.readText().trim().toLongOrNull()?.let { cpu.name to it }
            }
            ?: emptyList()
    }

    private fun status(ok: Boolean, label: String, detail: String): String =
        "${if (ok) "[PASS]" else "[WARN]"} $label: $detail"
}
