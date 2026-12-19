package com.zcl.client

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun Welcome(l: LauncherState, wide: Boolean, create: () -> Unit, returning: Boolean, installed: Int = 0) {
    val style = LocalAppearance.current
    var step by rememberSaveable { mutableIntStateOf(if (returning) 2 else 0) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val accountId = l.activeAccount?.id
    val initialAccount = rememberSaveable { accountId }
    val initialInstalled = rememberSaveable { installed }
    val locked = accountId == null
    val page = if (locked && step > 2) 2 else step
    val busy = l.downloadRunning || l.modImportRunning
    LaunchedEffect(accountId) {
        if (step == 2 && accountId != null && accountId != initialAccount) {
            adding = false
            step = 3
        }
    }
    LaunchedEffect(installed) {
        if (step == 3 && installed > initialInstalled) step = 4
    }
    fun back() { if (step > (if (returning) 2 else 0)) step-- }
    BackHandler(page > (if (returning) 2 else 0)) { back() }
    val form: @Composable () -> Unit = {
        ScrollPane(Modifier.fillMaxSize().padding(18.dp)) {
            Brand()
            if (!wide && page == 0) Forest(Modifier.fillMaxWidth().height(238.dp).clip(RoundedCornerShape(88.dp,24.dp,88.dp,24.dp)))
            LinearProgressIndicator(progress = { (page + 1) / 5f }, modifier = Modifier.width(112.dp))
            Text(listOf("欢迎使用 ZCL","选择你的外观","添加游戏账户","创建游戏实例","一切准备就绪")[page],
                style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            when (page) {
                0 -> Text("在 Android 上开启你的 Minecraft Java 版之旅。")
                1 -> { Text("选一种喜欢的颜色，随时可以在设置中更改。"); AppearancePanel(false) }
                2 -> {
                    Text("登录 Microsoft 正版账户，或创建一个离线玩家。")
                    GroupedList {
                        l.accounts.forEach { account ->
                            ActionRow(account.name, if (account.id == accountId) "当前账户" else if (account.online) "Microsoft 在线账户" else "离线账户") {
                                if (account.id == accountId) step = 3 else l.selectAccount(account.id)
                            }
                        }
                        ActionRow("添加账户", "Microsoft 登录或离线玩家") { adding = true }
                    }
                }
                3 -> {
                    Text("每个实例独立保存游戏版本、模组和配置。也可以稍后再创建。")
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else GroupedList {
                        ActionRow("安装推荐版本", "Minecraft 26.3 · Fabric") {
                            if (l.createAndDownload("我的生存世界", "26.3", "fabric")) step = 4
                        }
                        ActionRow("新建实例", "选择游戏版本或网络导入", onClick = create)
                    }
                }
                4 -> {
                    Text("你的启动器已经配置好了。")
                    GroupedList {
                        ActionRow(l.activeAccount?.name.orEmpty(), "当前账户") { step = 2 }
                        ActionRow(appearanceName(style), "主题颜色") { step = 1 }
                        ActionRow(l.activeInstance?.name ?: "暂未创建", "游戏实例") { step = 3 }
                    }
                    if (l.downloadError.isNotBlank() || l.modImportError.isNotBlank())
                        Text(l.downloadError + l.modImportError, color = MaterialTheme.colorScheme.error)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (page > (if (returning) 2 else 0)) IconButton({ back() }) { Icon(Icons.Default.ArrowBack, "上一步") }
                if (page == 2 && locked) Text("请先添加一个账户以继续")
                else ZclPrimary(
                    label = when (page) { 0 -> "开始使用"; 3 -> if (busy || l.activeInstance != null) "继续" else "暂时跳过"; 4 -> "进入启动器"; else -> "继续" },
                    onClick = {
                        if (page == 4 && !locked) style.update("welcome","yes")
                        else step = (page + 1).coerceAtMost(4)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
    if (wide) Row(Modifier.fillMaxSize().padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
        Forest(Modifier.weight(1f).fillMaxHeight(.88f).clip(RoundedCornerShape(120.dp,32.dp,120.dp,32.dp)))
        Box(Modifier.weight(1f)) { form() }
    } else form()
    if (adding) AddAccountDialog(l) { adding = false }
}
