package com.zcl.client

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exportMessage by remember { mutableStateOf("") }
    var pendingText by remember { mutableStateOf("") }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            val text = pendingText
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val stream = context.contentResolver.openOutputStream(uri) ?: error("无法打开目标文件")
                        stream.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
                    }
                }
                exportMessage = if (result.isSuccess) "日志已导出" else "导出失败：${result.exceptionOrNull()?.message.orEmpty()}"
            }
        }
    }
    Text("查看最新的游戏与测试输出", style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledTonalButton(onClick = onRunSmoke, enabled = !smokeRunning) { Text(if (smokeRunning) "运行中…" else "JVM 冒烟测试") }
        FilledTonalButton(onClick = onLaunchG1) { Text("G1 Vulkan 演示") }
    }
    Text(smoke, color = MaterialTheme.colorScheme.onSurfaceVariant)
    GroupedList {
        ActionRow("latest.log", if (logName == "latest.log") "当前日志" else "最新游戏日志", Glyph.FileText, onLatest)
        ActionRow("启动日志", if (logName == "jvm-launch.log") "当前日志" else "JVM 启动输出", Glyph.FileText, onProbe)
        if (crashReports.isNotEmpty()) {
            ActionRow("最新崩溃", "${crashReports.size} 份报告", Glyph.FileText) { onCrash(crashReports.first()) }
        }
        ActionRow("大小核策略", if (logName == "affinity.log") "当前日志" else "查看处理器调度", Glyph.FileText, onAffinity)
        ActionRow("事件输入", if (logName == "input-startup.log") "当前日志" else "查看输入启动日志", Glyph.FileText, onInputStartup)
        ActionRow("图形能力", if (logName == "graphics.log") "当前日志" else "查看图形能力日志", Glyph.FileText, onGraphics)
    }
    FilledTonalButton(onClick = {
        pendingText = logText
        export.launch(logName.substringAfterLast('/').ifBlank { "zcl-log.txt" })
    }, enabled = logText.isNotBlank()) { Text("导出日志") }
    if (exportMessage.isNotBlank()) Text(exportMessage, style = MaterialTheme.typography.bodySmall)
    Card(Modifier.fillMaxWidth()) {
        Text(logText.ifEmpty { "未加载日志。" }, Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun AboutPage(state: InstallState) {
    val context = LocalContext.current
    val version = remember(context) {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            "${info.versionName ?: "未知"} / vc$code"
        }.getOrDefault("未知")
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ZCL Client", style = MaterialTheme.typography.titleLarge)
            Text("应用  $version")
            Text("游戏  Minecraft Java 26.3")
            Text("JRE  ${jreDisplay(state.jreVersion)}")
            Text("ABI  ${Build.SUPPORTED_ABIS.joinToString()}")
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("许可证", style = MaterialTheme.typography.titleLarge)
            Text("OpenJDK 25 — GPLv2+CE (source offer on the project page)")
            Text("LWJGL 3.4 — BSD-3-Clause")
            Text("SDL3 — zlib")
            Text("OpenAL Soft — LGPL-2.1 (dynamic linking)")
            Text("Sodium — PolyForm Shield 1.0.0 (downloaded from official source)")
            Text("净室实现的启动器：不含 MojoLauncher/PojavLauncher/Amethyst 代码，不含 Bedrock 资源、字体或 UI 文件。视觉设计为原创。")
        }
    }
}
