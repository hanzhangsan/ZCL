package com.zcl.client

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zcl.client.auth.Account
import com.zcl.client.ui.OreButton
import com.zcl.client.ui.OreColors

internal enum class Page(val label: String) {
    Home("首页"),
    Instances("实例"),
    Mods("模组"),
    Downloads("下载"),
    Account("账户"),
    Settings("设置"),
}

internal enum class SettingsRoute(val title: String) {
    TouchControls("触控键位"),
    Logs("日志"),
    About("关于"),
}

@Composable
internal fun LauncherApp(launcher: LauncherState, onLaunch: (String?) -> Unit, onLaunchG1: () -> Unit) {
    val page = launcher.page
    val activeInstance = launcher.activeInstance
    val instanceDetail = launcher.instanceDetail
    val settingsRoute = launcher.settingsRoute
    val scrollStates = remember { mutableMapOf<String, ScrollState>() }

    BackHandler(enabled = instanceDetail != null || settingsRoute != null && settingsRoute != SettingsRoute.TouchControls) { launcher.back() }

    if (settingsRoute == SettingsRoute.TouchControls) {
        TouchLayoutEditor(activeInstance, launcher::closeSettingsRoute)
        return
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(OreColors.Background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val wide = maxWidth >= 700.dp && maxWidth > maxHeight
        val routeKey = when {
            instanceDetail != null -> "instance-${instanceDetail.name}"
            settingsRoute != null -> "settings-${settingsRoute.name}"
            else -> "page-${page.name}"
        }
        val contentScroll = scrollStates.getOrPut(routeKey) { ScrollState(0) }
        val content: @Composable () -> Unit = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier
                        .fillMaxHeight()
                        .widthIn(max = 1000.dp)
                        .fillMaxWidth()
                        .verticalScroll(contentScroll)
                        .padding(if (wide) 28.dp else 18.dp),
                ) {
                    if (launcher.operationError.isNotEmpty()) {
                        Text(launcher.operationError, color = OreColors.Red, fontSize = 12.sp)
                    }
                    when {
                        page == Page.Instances && instanceDetail != null -> InstanceDetailPage(
                            instance = instanceDetail,
                            state = if (instanceDetail.id == launcher.activeInstanceId) launcher.install else null,
                            renderHeight = launcher.renderHeight,
                            memoryMb = launcher.memoryMb,
                            onBack = launcher::closeInstanceDetail,
                            onPlay = { onLaunch(instanceDetail.id) },
                            onDuplicate = { launcher.duplicateInstance(instanceDetail.id) },
                            instanceBusy = launcher.instanceBusy,
                            canDelete = !launcher.instanceBusy && !launcher.downloadRunning &&
                                !launcher.modImportRunning && !launcher.modrinthRunning,
                            onDelete = { launcher.deleteInstance(instanceDetail.id) },
                        )
                        settingsRoute == SettingsRoute.Logs -> {
                            BackRow(launcher::closeSettingsRoute)
                            LogsPage(
                                logName = launcher.logName,
                                logText = launcher.logText,
                                crashReports = launcher.install.crashReports,
                                onLatest = { launcher.loadLog("latest.log") },
                                onProbe = { launcher.loadLog("jvm-launch.log") },
                                onAffinity = { launcher.loadLog("affinity.log") },
                                onInputStartup = { launcher.loadLog("input-startup.log") },
                                onGraphics = { launcher.loadLog("graphics.log") },
                                onCrash = { launcher.loadLog(it.name, it) },
                                onLaunchG1 = onLaunchG1,
                                onRunSmoke = launcher::runSmoke,
                                smoke = launcher.smoke,
                                smokeRunning = launcher.smokeRunning,
                            )
                        }
                        settingsRoute == SettingsRoute.About -> {
                            BackRow(launcher::closeSettingsRoute)
                            AboutPage(launcher.install)
                        }
                        else -> when (page) {
                            Page.Home -> HomeRoute(launcher, onLaunch)
                            Page.Instances -> InstancesRoute(launcher, onLaunch)
                            Page.Mods -> ModsRoute(launcher)
                            Page.Downloads -> DownloadsRoute(launcher)
                            Page.Account -> AccountRoute(launcher)
                            Page.Settings -> SettingsRoute(launcher)
                        }
                    }
                    Spacer(Modifier.height(32.dp))
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                SideNav(page, launcher::navigate)
                Box(Modifier.weight(1f)) { content() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                TopTabStrip(page, launcher::navigate)
                Box(Modifier.weight(1f)) { content() }
            }
        }
    }
}

@Composable
private fun BackRow(onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OreButton("← 返回", Modifier.width(120.dp)) { onBack() }
    }
    Spacer(Modifier.height(12.dp))
}

internal fun formatLastPlayed(at: Long): String =
    if (at <= 0L) "从未" else java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(at))

internal fun humanBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824 -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

internal fun jreDisplay(version: String): String = if (version == "missing") "缺失" else version

@Composable
private fun SideNav(page: Page, onSelect: (Page) -> Unit) {
    Column(
        Modifier
            .width(210.dp)
            .fillMaxHeight()
            .background(OreColors.Surface)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text("ZCL", color = OreColors.GreenBright, fontSize = 30.sp, fontWeight = FontWeight.Black)
        Text("Java 26.3 / Android", color = OreColors.TextMuted, fontSize = 11.sp)
        Spacer(Modifier.height(22.dp))
        Page.entries.forEach { p ->
            val selected = p == page
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .background(
                        if (selected) OreColors.Green.copy(alpha = 0.22f) else Color.Transparent,
                        RoundedCornerShape(8.dp)
                    )
                    .clickable { onSelect(p) }
                    .padding(horizontal = 12.dp, vertical = 11.dp)
            ) {
                Text(
                    p.label,
                    color = if (selected) OreColors.GreenBright else OreColors.Text,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(
            "NOT AN OFFICIAL\nMINECRAFT PRODUCT",
            color = OreColors.TextMuted.copy(alpha = 0.7f),
            fontSize = 9.sp,
            lineHeight = 12.sp,
        )
        Text(
            "非 Minecraft 官方产品",
            color = OreColors.TextMuted.copy(alpha = 0.7f),
            fontSize = 9.sp,
            lineHeight = 12.sp,
        )
    }
}

@Composable
private fun TopTabStrip(page: Page, onSelect: (Page) -> Unit) {
    val pages = Page.entries
    val listState = rememberLazyListState()
    LaunchedEffect(page) {
        val index = pages.indexOf(page)
        if (index >= 0) listState.animateScrollToItem(index)
    }
    LazyRow(
        Modifier
            .fillMaxWidth()
            .background(OreColors.Surface),
        state = listState,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(pages) { _, p ->
            val selected = p == page
            Box(
                Modifier
                    .background(
                        if (selected) OreColors.Green.copy(alpha = 0.22f) else Color.Transparent,
                        RoundedCornerShape(8.dp),
                    )
                    .clickable { onSelect(p) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    p.label,
                    color = if (selected) OreColors.GreenBright else OreColors.Text,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
internal fun PageHeader(title: String, subtitle: String) {
    Text(title, color = OreColors.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
    Text(subtitle, color = OreColors.TextMuted, fontSize = 13.sp)
    Spacer(Modifier.height(20.dp))
}
