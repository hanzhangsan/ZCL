package com.zcl.client

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zcl.client.download.DownloadProgress
import com.zcl.client.download.ModrinthHit
import com.zcl.client.ui.OreButton
import com.zcl.client.ui.OreCard
import com.zcl.client.ui.OreColors
import com.zcl.client.ui.OreDivider
import com.zcl.client.ui.OreLabel
import com.zcl.client.ui.OreProgressBar
import com.zcl.client.ui.OreSectionTitle
import com.zcl.client.ui.OreStatRow
import java.io.File

@Composable
internal fun DownloadsRoute(launcher: LauncherState) {
    DownloadsPage(
        state = launcher.install,
        progress = launcher.downloadProgress,
        running = launcher.downloadRunning,
        error = launcher.downloadError,
        onDownload = launcher::startDownload,
        onRefresh = launcher::refresh,
        onMods = { launcher.navigate(Page.Mods) },
        onCreateDownload = launcher::createAndDownload,
        modrinthResults = launcher.modrinthResults,
        modrinthRunning = launcher.modrinthRunning,
        modrinthMessage = launcher.modrinthMessage,
        onSearchModrinth = launcher::searchModrinth,
        onInstallModrinth = launcher::installModrinth,
        importProgress = launcher.modImportProgress,
        importRunning = launcher.modImportRunning,
        importError = launcher.modImportError,
        importMessage = launcher.modImportMessage,
        onImportMods = launcher::importMods,
        manifestUrl = launcher.manifestUrl,
    )
}

@Composable
internal fun ModsRoute(launcher: LauncherState) {
    ModsPage(
        state = launcher.install,
        instances = launcher.instances,
        activeId = launcher.activeInstanceId,
        onSelectInstance = launcher::selectInstance,
        onRefresh = launcher::refresh,
        onToggle = launcher::toggleMod,
        onDelete = launcher::deleteMod,
    )
}

@Composable
private fun DownloadsPage(
    state: InstallState,
    progress: DownloadProgress?,
    running: Boolean,
    error: String,
    onDownload: () -> Unit,
    onRefresh: () -> Unit,
    onMods: () -> Unit,
    onCreateDownload: (String, String, String) -> Boolean,
    modrinthResults: List<ModrinthHit>,
    modrinthRunning: Boolean,
    modrinthMessage: String,
    onSearchModrinth: (String) -> Unit,
    onInstallModrinth: (String) -> Unit,
    importProgress: DownloadProgress?,
    importRunning: Boolean,
    importError: String,
    importMessage: String,
    onImportMods: (String) -> Unit,
    manifestUrl: String,
) {
    var name by remember { mutableStateOf("") }
    val versions = com.zcl.client.download.ClientLoader.versions
    var version by rememberSaveable { mutableStateOf(versions.first()) }
    var versionMenu by remember { mutableStateOf(false) }
    var cloudLink by remember(manifestUrl) { mutableStateOf(manifestUrl) }
    var loader by remember(state.instanceId) { mutableStateOf(if (state.loaderKind == "fabric") "fabric" else "vanilla") }
    var query by remember(state.instanceId) { mutableStateOf("") }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val submitSearch = { if (query.isNotBlank() && !modrinthRunning) { keyboard?.hide(); onSearchModrinth(query.trim()) } }

    PageHeader("下载", "Minecraft 26.3+、加载器、Modrinth 与服务器清单")
    OreCard(accent = OreColors.Green) {
        OreSectionTitle("当前实例")
        Spacer(Modifier.height(8.dp))
        if (state.instanceId.isBlank()) {
            OreLabel("尚未创建实例")
        } else {
            OreStatRow("实例", state.instanceName)
            OreStatRow("版本", "Minecraft ${state.versionId}")
            OreStatRow("加载器", if (state.loaderKind == "vanilla") "原版" else "${state.loaderKind} ${state.loaderVersion}")
            OreStatRow("目录", state.gameDir.absolutePath, mono = true)
        }
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("新建实例并下载")
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("实例名称（可选）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OreLabel("游戏版本")
        Box {
            OreButton("$version ▾", Modifier.width(112.dp), primary = true) { versionMenu = true }
            androidx.compose.material3.DropdownMenu(expanded = versionMenu, onDismissRequest = { versionMenu = false }) {
                versions.forEach { release ->
                    androidx.compose.material3.DropdownMenuItem(text = { Text(release) }, onClick = {
                        version = release
                        versionMenu = false
                    })
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        OreLabel("加载器")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((kind, label) in listOf("vanilla" to "原版", "fabric" to "Fabric", "forge" to "Forge", "neoforge" to "NeoForge")) {
                OreButton(label, Modifier.width(112.dp), primary = loader == kind) { loader = kind }
            }
        }
        Spacer(Modifier.height(10.dp))
        OreButton(
            "创建并下载",
            Modifier.fillMaxWidth(),
            primary = true,
            enabled = version.isNotBlank() && !running,
        ) {
            if (onCreateDownload(name, version.trim(), loader)) name = ""
        }

    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("当前实例安装") { OreButton("重新扫描") { onRefresh() } }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OreButton(
                if (running) "处理中…" else "下载 / 校验 ${state.versionId}",
                Modifier.weight(1f),
                enabled = !running && state.instanceId.isNotBlank(),
            ) { onDownload() }
        }
        Spacer(Modifier.height(10.dp))
        if (progress != null) {
            Text(progress.phase, color = OreColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (running) OreLabel("下载速度 ${humanBytes(progress.bytesPerSecond)}/s")
            Spacer(Modifier.height(6.dp))
            OreProgressBar(progress.fraction)
            Spacer(Modifier.height(6.dp))
            Text(
                "${progress.doneFiles}/${progress.totalFiles} 个文件 · " +
                    "${humanBytes(progress.doneBytes)} / ${humanBytes(progress.totalBytes)}",
                color = OreColors.TextMuted,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
            )
            if (progress.current.isNotBlank()) {
                Text(progress.current, color = OreColors.TextMuted, fontSize = 11.sp)
            }
        } else {
            OreLabel("获取 Mojang 版本清单、客户端 jar、依赖库与资源对象；已有文件会做 SHA-1 校验，未完成文件通过 HTTP Range 续传。")
        }
        if (error.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text("错误：$error", color = OreColors.Red, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        ComponentRow("client.jar", state.clientJar, if (state.clientJar) humanBytes(state.clientJarBytes) else "缺失")
        ComponentRow("依赖库", state.libraryCount > 0, "${state.libraryCount} 个 jar")
        ComponentRow("资源索引", state.assetIndex, if (state.assetIndex) "已就绪" else "缺失")
        ComponentRow("资源对象", state.assetObjects > 0, "${state.assetObjects} 个文件")
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("Modrinth 模组")
        Spacer(Modifier.height(8.dp))
        OreLabel("目标：${state.instanceName} · Minecraft ${state.versionId} · ${if (state.loaderKind == "vanilla") "原版" else state.loaderKind}")
        if (state.loaderKind == "vanilla") OreLabel("安装模组需先选择兼容的加载器实例。")
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("搜索模组") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OreButton(
            if (modrinthRunning) "处理中…" else "搜索 Modrinth",
            Modifier.fillMaxWidth(),
            enabled = !modrinthRunning && query.isNotBlank(),
        ) { submitSearch() }
        if (modrinthMessage.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(modrinthMessage, color = OreColors.TextMuted, fontSize = 12.sp)
        }
        modrinthResults.forEach { hit ->
            Spacer(Modifier.height(10.dp))
            OreDivider()
            Spacer(Modifier.height(8.dp))
            Text(hit.title, color = OreColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(hit.description, color = OreColors.TextMuted, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OreLabel("${hit.downloads} 次下载")
                Spacer(Modifier.weight(1f))
                OreButton("安装", Modifier.width(100.dp), enabled = !modrinthRunning && state.loaderKind != "vanilla") {
                    onInstallModrinth(hit.projectId)
                }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OreSectionTitle("云端导入")
            OreLabel("按清单安装游戏、加载器和模组到独立实例")
            OutlinedTextField(
                value = cloudLink, onValueChange = { cloudLink = it },
                label = { Text("云端清单链接") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                enabled = !importRunning,
            )
            OreButton(
                if (importRunning) "导入中…" else "导入并下载",
                Modifier.fillMaxWidth(), primary = true,
                enabled = !running && !importRunning && cloudLink.isNotBlank(),
            ) { onImportMods(cloudLink) }
            if (importProgress != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OreLabel(importProgress.phase)
                    if (importProgress.totalBytes > 0) {
                        OreProgressBar(importProgress.fraction)
                        OreLabel("${humanBytes(importProgress.doneBytes)} / ${humanBytes(importProgress.totalBytes)}")
                    } else if (importRunning) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    if (importRunning && (importProgress.totalBytes > 0 || importProgress.bytesPerSecond > 0)) {
                        OreLabel("下载速度 ${humanBytes(importProgress.bytesPerSecond)}/s")
                    }
                    if (importProgress.current.isNotBlank()) {
                        OreLabel(importProgress.current)
                    }
                }
            }
            if (importError.isNotBlank()) {
                Text(importError, color = OreColors.Red, fontSize = 12.sp)
            }
            if (importMessage.isNotBlank()) {
                Text(importMessage, color = OreColors.GreenBright, fontSize = 12.sp)
            }
            OreButton("前往模组页", Modifier.fillMaxWidth()) { onMods() }
        }
    }
}

@Composable
private fun ComponentRow(name: String, ok: Boolean, detail: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.width(10.dp).height(10.dp)
                .background(if (ok) OreColors.GreenBright else OreColors.Red, RoundedCornerShape(50))
        )
        Spacer(Modifier.width(10.dp))
        Text(name, color = OreColors.Text, fontSize = 14.sp, modifier = Modifier.width(180.dp))
        Text(detail, color = OreColors.TextMuted, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
    }
}

private fun isBlockedMod(name: String): Boolean {
    val lower = name.lowercase()
    return lower.contains("iris") || lower.contains("optifine") || lower.contains("vulkanmod") ||
        lower.contains("embeddium") || lower.contains("canvas") || lower.contains("optifabric")
}

@Composable
private fun ModsPage(
    state: InstallState,
    instances: List<Instance>,
    activeId: String,
    onSelectInstance: (String) -> Unit,
    onRefresh: () -> Unit,
    onToggle: (File) -> Unit,
    onDelete: (File) -> Unit,
) {
    PageHeader("模组", "按实例查看、启用或禁用模组")
    OreCard(accent = OreColors.Green) {
        OreSectionTitle("目标实例")
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(instances) { _, instance ->
                OreButton(
                    if (instance.id == activeId) "${instance.name} *" else instance.name,
                    primary = instance.id == activeId,
                ) { onSelectInstance(instance.id) }
            }
        }
        Spacer(Modifier.height(8.dp))
        OreLabel(
            "${state.instanceName} · " +
                (if (state.loaderKind == "vanilla") "原版" else "${state.loaderKind} ${state.loaderVersion}") +
                " · ${state.gameDir.absolutePath}",
        )
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("已安装") { OreButton("刷新") { onRefresh() } }
        Spacer(Modifier.height(10.dp))
        if (state.mods.isEmpty()) {
            OreLabel("未找到模组。请运行 scripts/fetch-fabric.py + install-fabric.ps1。")
        } else {
            val blocked = state.mods.filter { isBlockedMod(it.name) }
            if (blocked.isNotEmpty()) {
                Text(
                    "冲突：${blocked.joinToString { it.name.removeSuffix(".disabled") }} — 与 Sodium/Vulkan 不兼容。请在启动前禁用。",
                    color = OreColors.Red,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(8.dp))
            }
            state.mods.forEach { mod ->
                val disabled = mod.name.endsWith(".disabled")
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.width(8.dp).height(8.dp)
                            .background(if (disabled) OreColors.TextMuted else OreColors.GreenBright, RoundedCornerShape(50))
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(mod.name.removeSuffix(".disabled"), color = OreColors.Text, fontSize = 13.sp)
                        OreLabel(if (disabled) "已禁用" else humanBytes(state.modBytes[mod] ?: 0))
                    }
                    OreButton(if (disabled) "启用" else "禁用", Modifier.width(96.dp)) {
                        onToggle(mod)
                    }
                    Spacer(Modifier.width(6.dp))
                    OreButton("删除", Modifier.width(68.dp)) { onDelete(mod) }
                }
                OreDivider()
            }
        }
        Spacer(Modifier.height(8.dp))
        OreLabel("禁用 Sodium 后 Fabric Loader + API 仍会生效，并回退至原版 Vulkan 渲染器。")
    }
}
