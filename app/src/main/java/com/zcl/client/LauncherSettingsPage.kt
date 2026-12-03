package com.zcl.client

import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zcl.client.ui.OreButton
import com.zcl.client.ui.OreCard
import com.zcl.client.ui.OreColors
import com.zcl.client.ui.OreLabel
import com.zcl.client.ui.OreSectionTitle
import com.zcl.client.ui.OreStatRow
import com.zcl.client.ui.OreValue

@Composable
internal fun SettingsRoute(launcher: LauncherState) {
    SettingsPage(
        state = launcher.install,
        renderHeight = launcher.renderHeight,
        memoryMb = launcher.memoryMb,
        onMemoryChange = launcher::setMemory,
        onRenderHeightChange = launcher::changeRenderHeight,
        onOptionChange = launcher::setOption,
        parallel = launcher.modParallel,
        onParallelChange = launcher::changeModParallel,
        eventInput = launcher.eventInput,
        onEventInputChange = launcher::changeEventInput,
        performanceCapture = launcher.performanceCapture,
        onPerformanceCaptureChange = launcher::changePerformanceCapture,
        surfaceViewExperiment = launcher.surfaceViewExperiment,
        onSurfaceViewExperimentChange = launcher::changeSurfaceViewExperiment,
        coreExperiment = launcher.coreExperiment,
        onCoreExperimentChange = launcher::changeCoreExperiment,
        onOpenTouchControls = { launcher.openSettingsRoute(SettingsRoute.TouchControls) },
        onOpenLogs = { launcher.openSettingsRoute(SettingsRoute.Logs) },
        onOpenAbout = { launcher.openSettingsRoute(SettingsRoute.About) },
        socReport = launcher.socReport,
        socRunning = launcher.socRunning,
        onRunSoc = launcher::runSocDiagnostics,
        onRepairJre = launcher::repairJre,
        onClearCache = launcher::clearDownloadCache,
        maintenanceMessage = launcher.maintenanceMessage,
    )
}

internal fun graphicsPresetLabel(preset: String): String = when (preset) {
    "fast" -> "流畅"
    "fabulous" -> "极佳"
    "custom" -> "自定义"
    else -> "精细"
}

@Composable
private fun SettingsPage(
    state: InstallState,
    renderHeight: Int,
    memoryMb: Int,
    onMemoryChange: (Int) -> Unit,
    onRenderHeightChange: (Int) -> Unit,
    onOptionChange: (String, String) -> Unit,
    parallel: Int,
    onParallelChange: (Int) -> Unit,
    eventInput: Boolean,
    onEventInputChange: (Boolean) -> Unit,
    performanceCapture: Boolean,
    onPerformanceCaptureChange: (Boolean) -> Unit,
    surfaceViewExperiment: Boolean,
    onSurfaceViewExperimentChange: (Boolean) -> Unit,
    coreExperiment: Boolean,
    onCoreExperimentChange: (Boolean) -> Unit,
    onOpenTouchControls: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenAbout: () -> Unit,
    socReport: String,
    socRunning: Boolean,
    onRunSoc: () -> Unit,
    onRepairJre: () -> Unit,
    onClearCache: () -> Unit,
    maintenanceMessage: String,
) {
    PageHeader("设置", "触控、图形、Java 运行时与诊断")

    OreCard {
        OreButton("触控键位", Modifier.fillMaxWidth(), onClick = onOpenTouchControls)
    }
    Spacer(Modifier.height(14.dp))

    OreCard(accent = OreColors.Green) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OreSectionTitle("画面配置")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PresetStat("渲染目标", if (renderHeight == 0) "原生" else "${renderHeight}p", Modifier.weight(1f))
                    PresetStat("渲染距离", state.options["renderDistance"] ?: "12", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PresetStat("图形", graphicsPresetLabel(GameOptions.presetName(state.options["graphicsPreset"])), Modifier.weight(1f))
                    PresetStat("最高 FPS", state.options["maxFps"] ?: "120", Modifier.weight(1f))
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (height in listOf(0, 720, 900, 1080)) {
                    OreButton(
                        if (height == 0) "原生" else "${height}p",
                        Modifier.width(96.dp), primary = height == renderHeight,
                    ) { onRenderHeightChange(height) }
                }
            }
            OreLabel("分辨率在下次启动时生效。")
        }
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OreSectionTitle("实验性功能")
            OreButton(if (eventInput) "事件输入：开" else "事件输入：关") {
                onEventInputChange(!eventInput)
            }
            OreLabel("由游戏主动发布窗口和界面状态。钩子不可用时使用兼容输入。")
            OreButton(if (performanceCapture) "性能采集：开" else "性能采集：关") {
                onPerformanceCaptureChange(!performanceCapture)
            }
            OreLabel("下次启动游戏后生效。开启后可通过 ADB 采集帧呈现和触控延迟。")
            OreButton(if (surfaceViewExperiment) "SurfaceView：开" else "SurfaceView：关") {
                onSurfaceViewExperimentChange(!surfaceViewExperiment)
            }
            OreLabel("使用独立画面合成层，下次启动游戏后生效。启动失败时回退到 TextureView。")
            OreButton(if (coreExperiment) "大小核实验：开" else "大小核实验：关") {
                onCoreExperimentChange(!coreExperiment)
            }
            OreLabel("根据可用核心、线程身份和热状态决定是否绑定。重启游戏后生效。")
        }
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("游戏设置")
        OreLabel("当前实例 · " + state.instanceName)
        Spacer(Modifier.height(10.dp))
        OreLabel("内存（下次启动生效）")
        Spacer(Modifier.height(6.dp))
        SettingsChoiceRow(
            values = listOf(2048, 3072, 4096, 6144, 8192),
            selected = memoryMb,
            label = { "${it / 1024}G" },
            onPick = onMemoryChange,
        )
        Spacer(Modifier.height(12.dp))
        val renderDistance = state.options["renderDistance"]?.toIntOrNull() ?: 12
        OreLabel("渲染距离（区块）")
        Spacer(Modifier.height(6.dp))
        SettingsChoiceRow(
            values = listOf(4, 6, 8, 10, 12, 16, 24, 32),
            selected = renderDistance,
            label = { it.toString() },
            onPick = { onOptionChange("renderDistance", it.toString()) },
        )
        Spacer(Modifier.height(12.dp))
        val simulationDistance = state.options["simulationDistance"]?.toIntOrNull()?.coerceAtLeast(5) ?: 12
        OreLabel("模拟距离（区块）")
        Spacer(Modifier.height(6.dp))
        SettingsChoiceRow(
            values = listOf(5, 6, 8, 10, 12, 16),
            selected = simulationDistance,
            label = { it.toString() },
            onPick = { onOptionChange("simulationDistance", it.toString()) },
        )
        Spacer(Modifier.height(12.dp))
        val maxFps = state.options["maxFps"]?.toIntOrNull() ?: 120
        OreLabel("最大 FPS")
        Spacer(Modifier.height(6.dp))
        SettingsChoiceRow(
            values = listOf(30, 60, 90, 120, 144, 240, 260),
            selected = maxFps,
            label = { if (it >= 260) "不限" else it.toString() },
            onPick = { onOptionChange("maxFps", it.toString()) },
        )
        Spacer(Modifier.height(8.dp))
        OreLabel("渲染距离、模拟距离和 FPS 在此实例下次启动时生效。")
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("图形")
        Spacer(Modifier.height(10.dp))
        OreStatRow("后端", "优先 Vulkan（系统驱动）")
        val guiScale = state.options["guiScale"]?.toIntOrNull() ?: 0
        OreLabel("GUI 缩放（0 = 自动）")
        Spacer(Modifier.height(6.dp))
        SettingsChoiceRow(
            values = listOf(0, 1, 2, 3, 4),
            selected = guiScale,
            label = { if (it == 0) "自动" else it.toString() },
            onPick = { onOptionChange("guiScale", it.toString()) },
        )
        Spacer(Modifier.height(10.dp))
        OreLabel("VSync")
        Spacer(Modifier.height(6.dp))
        val vsync = state.options["enableVsync"]?.toBooleanStrictOrNull() ?: true
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OreButton("开", Modifier.width(72.dp), primary = vsync) { onOptionChange("enableVsync", "true") }
            OreButton("关", Modifier.width(72.dp), primary = !vsync) { onOptionChange("enableVsync", "false") }
        }
        Spacer(Modifier.height(10.dp))
        OreLabel("图形预设 · " + graphicsPresetLabel(GameOptions.presetName(state.options["graphicsPreset"])))
        Spacer(Modifier.height(6.dp))
        val preset = GameOptions.presetName(state.options["graphicsPreset"])
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("fast" to "流畅", "fancy" to "精细", "fabulous" to "极佳").forEach { (value, label) ->
                OreButton(label, Modifier.width(72.dp), primary = preset == value) {
                    onOptionChange("graphicsPreset", value)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        OreLabel("设置在此实例下次启动时生效。图形预设同时调整渲染距离和模拟距离。")
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("Java 运行时")
        Spacer(Modifier.height(10.dp))
        OreStatRow("版本", jreDisplay(state.jreVersion))
        OreStatRow("安装目录", state.jreHome.absolutePath, mono = true)
        OreStatRow("堆内存", "-Xmx${memoryMb}m / -Xrs / -Xshare:off")
        OreStatRow("设备", "${Build.MODEL} / Android ${Build.VERSION.RELEASE}")
        OreStatRow("ABI", Build.SUPPORTED_ABIS.joinToString())
        Spacer(Modifier.height(10.dp))
        OreButton("校验并修复 JRE", Modifier.fillMaxWidth()) { onRepairJre() }
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("下载")
        Spacer(Modifier.height(10.dp))
        OreLabel("游戏及模组下载连接上限（默认 64，最多 128）")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(16, 32, 64, 96, 128).forEach { value ->
                OreButton(
                    value.toString(),
                    Modifier.width(72.dp),
                    primary = value == parallel,
                ) { onParallelChange(value) }
            }
        }
        Spacer(Modifier.height(12.dp))
        OreButton("清理临时下载", Modifier.width(136.dp)) { onClearCache() }
        if (maintenanceMessage.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            OreLabel(maintenanceMessage)
        }
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("SoC 兼容性诊断") {
            OreButton(if (socRunning) "检测中…" else "运行诊断", enabled = !socRunning) { onRunSoc() }
        }
        Spacer(Modifier.height(8.dp))
        if (socReport.isBlank()) {
            OreLabel("检查 ABI、CPU 大小核、Vulkan、JRE、内存页、内存与热状态；不跑分。")
        } else {
            Text(
                socReport,
                color = OreColors.TextMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                lineHeight = 15.sp,
            )
        }
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("更多")
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OreButton("日志", Modifier.width(72.dp)) { onOpenLogs() }
            OreButton("关于", Modifier.width(72.dp)) { onOpenAbout() }
        }
    }
}

@Composable
private fun PresetStat(label: String, value: String, modifier: Modifier) {
    Column(
        modifier.background(OreColors.SurfaceRaised, RoundedCornerShape(8.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        OreLabel(label)
        OreValue(value)
    }
}

@Composable
private fun SettingsChoiceRow(
    values: List<Int>,
    selected: Int,
    label: (Int) -> String,
    onPick: (Int) -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEach { value ->
            OreButton(
                label(value),
                Modifier.width(72.dp),
                primary = value == selected,
            ) { onPick(value) }
        }
    }
}
