package com.zcl.client

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zcl.client.ui.OreBadge
import com.zcl.client.ui.OreButton
import com.zcl.client.ui.OreCard
import com.zcl.client.ui.OreColors
import com.zcl.client.ui.OreLabel
import com.zcl.client.ui.OreSectionTitle
import com.zcl.client.ui.OreStatRow
import com.zcl.client.ui.OreValue

@Composable
internal fun HomeRoute(launcher: LauncherState, onLaunch: (String?) -> Unit) {
    HomePage(
        instance = launcher.activeInstance,
        state = launcher.install,
        accountName = launcher.activeAccount?.name,
        memoryMb = launcher.memoryMb,
        renderHeight = launcher.renderHeight,
        onPlay = onLaunch,
        onRefresh = { launcher.refresh() },
        onDownloads = { launcher.navigate(Page.Downloads) },
        onInstances = { launcher.navigate(Page.Instances) },
    )
}

@Composable
internal fun InstancesRoute(launcher: LauncherState, onLaunch: (String?) -> Unit) {
    InstancesPage(
        instances = launcher.instances,
        activeId = launcher.activeInstanceId,
        activeState = launcher.install,
        onPlay = { onLaunch(it) },
        onDetails = launcher::openInstanceDetail,
        onSelect = launcher::selectInstance,
        onCreate = launcher::createInstance,
        instanceBusy = launcher.instanceBusy,
    )
}

@Composable
private fun HomePage(
    instance: Instance?,
    state: InstallState,
    accountName: String?,
    memoryMb: Int,
    renderHeight: Int,
    onPlay: (String?) -> Unit,
    onRefresh: () -> Unit,
    onDownloads: () -> Unit,
    onInstances: () -> Unit,
) {
    PageHeader("首页", "上次启动的实例、运行时与性能")
    if (instance == null) {
        OreCard(accent = OreColors.Yellow) {
            OreSectionTitle("尚无实例")
            Spacer(Modifier.height(8.dp))
            OreLabel("创建第一个实例后，这里会显示它的启动状态。")
            Spacer(Modifier.height(12.dp))
            OreButton("前往实例", Modifier.fillMaxWidth(), primary = true) { onInstances() }
        }
    } else {
        OreCard(accent = OreColors.Green) {
            Text(instance.name, color = OreColors.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OreBadge(instance.loaderTitle)
                OreBadge("MC ${instance.versionId}", OreColors.Yellow)
                OreBadge(accountName ?: "离线", if (accountName != null) OreColors.GreenBright else OreColors.Yellow)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                when {
                    !state.runtimeReady -> "游戏文件不完整，请前往「下载」页补全。"
                    instance.isFabric && !state.fabricLoaderReady -> "运行时已就绪，但缺少 Fabric 加载器文件。"
                    else -> "已就绪，可启动当前实例。"
                },
                color = OreColors.TextMuted,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(6.dp))
            OreLabel("上次启动：${formatLastPlayed(instance.lastPlayedAt)}")
            Spacer(Modifier.height(14.dp))
            OreButton(
                "启动 ${instance.name}",
                Modifier.fillMaxWidth(),
                primary = true,
                enabled = state.runtimeReady,
            ) { onPlay(instance.id) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OreButton("管理实例", Modifier.weight(1f)) { onInstances() }
                OreButton("前往下载", Modifier.weight(1f)) { onDownloads() }
            }
        }
    }
    if (accountName == null) {
        Spacer(Modifier.height(12.dp))
        OreCard(accent = OreColors.Yellow) {
            OreSectionTitle("离线模式")
            Spacer(Modifier.height(6.dp))
            OreLabel("未登录时使用离线开发配置文件；可在「账户」页添加 Microsoft 账户。")
        }
    }
    Spacer(Modifier.height(16.dp))
    OreCard {
        OreSectionTitle("运行时") { OreButton("重新扫描") { onRefresh() } }
        Spacer(Modifier.height(10.dp))
        OreStatRow("实例", state.instanceName)
        OreStatRow("版本", "Minecraft ${state.versionId}")
        OreStatRow("加载器", if (state.loaderKind == "vanilla") "原版" else "${state.loaderKind} ${state.loaderVersion}")
        OreStatRow("JRE", jreDisplay(state.jreVersion))
        OreStatRow("渲染器", "Vulkan（系统驱动）")
        OreStatRow("内存", "-Xmx${memoryMb}m")
        OreStatRow("设备", "${Build.MODEL} / Android ${Build.VERSION.RELEASE}")
    }
    Spacer(Modifier.height(12.dp))
    OreCard {
        OreSectionTitle("内容")
        Spacer(Modifier.height(10.dp))
        OreStatRow("依赖库", "${state.libraryCount} 个 jar")
        OreStatRow("资源", "${state.assetObjects} 个对象")
        OreStatRow("模组", "${state.mods.size} 个文件")
        OreStatRow("图形预设", graphicsPresetLabel(GameOptions.presetName(state.options["graphicsPreset"])))
    }
    Spacer(Modifier.height(16.dp))
    OreCard {
        OreSectionTitle("性能")
        Spacer(Modifier.height(10.dp))
        OreStatRow("渲染距离", state.options["renderDistance"] ?: "12")
        OreStatRow("模拟距离", state.options["simulationDistance"] ?: "8")
        OreStatRow("最高 FPS", state.options["maxFps"] ?: "120")
        OreStatRow("分辨率", if (renderHeight == 0) "原生" else "${renderHeight}p")
        Spacer(Modifier.height(8.dp))
        OreLabel("详细参数可在「设置」页修改。")
    }
}

@Composable
private fun InstancesPage(
    instances: List<Instance>,
    activeId: String,
    activeState: InstallState,
    onPlay: (String) -> Unit,
    onDetails: (String) -> Unit,
    onSelect: (String) -> Unit,
    onCreate: (String, String, String, String, () -> Unit) -> Unit,
    instanceBusy: Boolean,
) {
    PageHeader("实例", "独立保存模组、配置与存档；运行时文件共享")
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var version by remember { mutableStateOf("26.3") }
    var loader by remember { mutableStateOf("fabric") }
    OreCard(accent = OreColors.Green) {
        OreSectionTitle("新建实例") {
            OreButton(if (creating) "收起" else "新建") { creating = !creating }
        }
        Spacer(Modifier.height(8.dp))
        if (creating) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("实例名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = version,
                onValueChange = { version = it },
                label = { Text("游戏版本（26.3+）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OreLabel("加载器")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OreButton("Fabric", Modifier.weight(1f), primary = loader == "fabric") { loader = "fabric" }
                OreButton("原版", Modifier.weight(1f), primary = loader == "vanilla") { loader = "vanilla" }
            }
            Spacer(Modifier.height(10.dp))
            OreButton("创建并设为当前", Modifier.fillMaxWidth(), primary = true, enabled = version.isNotBlank() && !instanceBusy) {
                onCreate(name, version.trim(), loader, if (loader == "fabric") "0.20.1" else "") {
                    creating = false
                    name = ""
                }
            }
            Spacer(Modifier.height(8.dp))
            OreLabel("默认隔离：mods/config/saves/logs/options.txt 各自独立。")
        } else {
            OreLabel("默认开启版本隔离；libraries/assets/JRE 在实例间共享，避免重复占用。")
        }
    }
    Spacer(Modifier.height(14.dp))
    if (instances.isEmpty()) {
        OreCard { OreLabel("尚无实例。") }
    }
    instances.forEach { instance ->
        InstanceCard(
            instance = instance,
            active = instance.id == activeId,
            state = if (instance.id == activeId) activeState else null,
            onPlay = { onPlay(instance.id) },
            onDetails = { onDetails(instance.id) },
            onSelect = { onSelect(instance.id) },
        )
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun InstanceCard(
    instance: Instance,
    active: Boolean,
    state: InstallState?,
    onPlay: () -> Unit,
    onDetails: () -> Unit,
    onSelect: () -> Unit,
) {
    OreCard(accent = if (active) OreColors.Green else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(instance.name, color = OreColors.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(10.dp))
            if (active) OreBadge("当前")
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "${instance.loaderTitle} · Minecraft ${instance.versionId} · ${if (instance.isolated) "版本隔离" else "共享目录"}",
            color = OreColors.TextMuted,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            OreLabel("最后启动 ${formatLastPlayed(instance.lastPlayedAt)}")
            OreLabel(
                when {
                    state == null -> "未选为当前"
                    state.runtimeReady -> "就绪"
                    else -> "文件缺失"
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        OreValue(instance.rootDir.absolutePath, mono = true)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OreButton(
                "启动",
                Modifier.weight(1f),
                primary = true,
                enabled = state == null || state.runtimeReady,
            ) { onPlay() }
            OreButton("详情", Modifier.width(110.dp)) { onDetails() }
            if (!active) OreButton("设为当前", Modifier.width(130.dp)) { onSelect() }
        }
    }
}

@Composable
internal fun InstanceDetailPage(
    instance: Instance,
    state: InstallState?,
    renderHeight: Int,
    memoryMb: Int,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onDuplicate: () -> Unit,
    instanceBusy: Boolean,
    canDelete: Boolean,
    onDelete: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OreButton("← 返回", Modifier.width(120.dp)) { onBack() }
        Spacer(Modifier.width(14.dp))
        Text(instance.name, color = OreColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    }
    Spacer(Modifier.height(16.dp))
    OreCard(accent = OreColors.Green) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OreBadge(instance.loaderTitle)
            Spacer(Modifier.width(8.dp))
            OreBadge("MC ${instance.versionId}", OreColors.Yellow)
            Spacer(Modifier.width(8.dp))
            OreBadge(if (renderHeight == 0) "原生" else "${renderHeight}P")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (instance.isolated) "版本隔离已开启" else "与其他实例共享目录",
            color = OreColors.TextMuted,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(12.dp))
        OreButton(
            "启动此实例",
            Modifier.fillMaxWidth(),
            primary = true,
            enabled = state == null || state.runtimeReady,
        ) { onPlay() }
        if (state == null) {
            Spacer(Modifier.height(8.dp))
            OreLabel("切换为当前实例后，才能在这里看到实时的文件扫描结果。")
        }
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("运行时")
        Spacer(Modifier.height(10.dp))
        OreStatRow("游戏版本", "Minecraft ${instance.versionId}")
        OreStatRow("加载器", instance.loaderTitle)
        OreStatRow("JRE", jreDisplay(state?.jreVersion ?: "unknown"))
        OreStatRow("内存", "-Xmx${memoryMb}m")
        OreStatRow("渲染器", "Vulkan（系统驱动）")
        OreStatRow("分辨率", if (renderHeight == 0) "原生" else "${renderHeight}p")
        OreStatRow("实例目录", instance.rootDir.absolutePath, mono = true)
        OreStatRow("运行时目录", instance.runtimeDir.absolutePath, mono = true)
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("内容")
        Spacer(Modifier.height(8.dp))
        OreStatRow("客户端 jar", if (state?.clientJar == true) "已就绪" else "缺失")
        OreStatRow("依赖库", if (state == null) "未扫描" else "${state.libraryCount} 个 jar")
        OreStatRow("资源", if (state == null) "未扫描" else "${state.assetObjects} 个对象")
        OreStatRow("模组", if (state == null) "未扫描" else "${state.mods.size} 个文件")
        if (state != null && state.mods.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            state.mods.forEach { mod ->
                val disabled = mod.name.endsWith(".disabled")
                OreLabel("• ${mod.name.removeSuffix(".disabled")}${if (disabled) "（已禁用）" else ""}")
            }
        }
        Spacer(Modifier.height(10.dp))
        OreLabel(
            "隔离：${if (instance.isolated) "mods/config/saves/logs/options.txt 独立" else "共享目录"}" +
                "；libraries/assets/JRE 共享。",
        )
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("实例操作")
        Spacer(Modifier.height(8.dp))
        OreLabel("复制会保留模组、配置与存档；运行时文件仍共享。")
        Spacer(Modifier.height(10.dp))
        OreButton("复制此实例", Modifier.fillMaxWidth(), enabled = !instanceBusy) { onDuplicate() }
    }
    var confirmDelete by rememberSaveable(instance.id) { mutableStateOf(false) }
    Spacer(Modifier.height(14.dp))
    OreCard(accent = OreColors.Red) {
        OreSectionTitle("危险操作")
        Spacer(Modifier.height(8.dp))
        OreLabel("删除会移除此实例的模组、配置和存档。其它实例使用的运行时文件会保留。")
        Spacer(Modifier.height(10.dp))
        OreButton("删除此实例", Modifier.fillMaxWidth(), enabled = canDelete) { confirmDelete = true }
    }
    if (confirmDelete) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除 " + instance.name + "？") },
            text = { Text("此实例的存档、模组和配置将无法恢复。") },
            confirmButton = {
                OreButton("确认删除", enabled = canDelete) {
                    confirmDelete = false
                    onDelete()
                }
            },
            dismissButton = { OreButton("取消") { confirmDelete = false } },
        )
    }
}
