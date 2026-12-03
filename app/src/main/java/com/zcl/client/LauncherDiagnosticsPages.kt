package com.zcl.client

import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import java.io.File

@Composable
internal fun LogsPage(
    logName: String,
    logText: String,
    crashReports: List<File>,
    onLatest: () -> Unit,
    onProbe: () -> Unit,
    onAffinity: () -> Unit,
    onInputStartup: () -> Unit,
    onGraphics: () -> Unit,
    onCrash: (File) -> Unit,
    onLaunchG1: () -> Unit,
    onRunSmoke: () -> Unit,
    smoke: String,
    smokeRunning: Boolean,
) {
    PageHeader("日志", "查看最新的游戏与测试输出")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OreButton(if (smokeRunning) "运行中…" else "JVM 冒烟测试", enabled = !smokeRunning) { onRunSmoke() }
        OreButton("G1 Vulkan 演示") { onLaunchG1() }
    }
    Text(smoke, color = OreColors.TextMuted, fontSize = 11.sp)

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OreButton(if (logName == "latest.log") "latest.log *" else "latest.log") { onLatest() }
        OreButton(if (logName == "jvm-launch.log") "启动日志 *" else "启动日志") { onProbe() }
        OreButton("最新崩溃 (${crashReports.size})", enabled = crashReports.isNotEmpty()) {
            crashReports.firstOrNull()?.let(onCrash)
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OreButton(if (logName == "affinity.log") "大小核策略 *" else "大小核策略", Modifier.width(128.dp)) { onAffinity() }
        OreButton(if (logName == "input-startup.log") "事件输入 *" else "事件输入", Modifier.width(114.dp)) { onInputStartup() }
        OreButton(if (logName == "graphics.log") "图形能力 *" else "图形能力", Modifier.width(114.dp)) { onGraphics() }
    }
    Spacer(Modifier.height(12.dp))
    OreCard {
        Text(
            logText.ifEmpty { "未加载日志。" },
            color = OreColors.TextMuted,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            lineHeight = 13.sp,
        )
    }
}

@Composable
internal fun AboutPage(state: InstallState) {
    PageHeader("关于", "构建、许可证与合规信息")
    OreCard {
        OreSectionTitle("ZCL Client")
        Spacer(Modifier.height(10.dp))
        OreStatRow("应用", "0.3.0-beta / vc35")
        OreStatRow("游戏", "Minecraft Java 26.3")
        OreStatRow("JRE", jreDisplay(state.jreVersion))
        OreStatRow("ABI", Build.SUPPORTED_ABIS.joinToString())
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("许可证")
        Spacer(Modifier.height(8.dp))
        OreLabel("OpenJDK 25 — GPLv2+CE (source offer on the project page)")
        OreLabel("LWJGL 3.4 — BSD-3-Clause")
        OreLabel("SDL3 — zlib")
        OreLabel("OpenAL Soft — LGPL-2.1 (dynamic linking)")
        OreLabel("Sodium — PolyForm Shield 1.0.0 (downloaded from official source)")
        Spacer(Modifier.height(10.dp))
        OreLabel(
            "净室实现的启动器：不含 MojoLauncher/PojavLauncher/Amethyst 代码，" +
                "不含 Bedrock 资源、字体或 UI 文件。Ore 风格视觉为原创。"
        )
    }
}
