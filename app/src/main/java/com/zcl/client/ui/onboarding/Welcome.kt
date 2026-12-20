package com.zcl.client

import androidx.compose.animation.core.animateDpAsState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun Welcome(l: LauncherState, wide: Boolean, create: () -> Unit, returning: Boolean, installed: Int = 0) {
    val style = LocalAppearance.current
    val first = if (returning) 2 else 0
    var step by rememberSaveable { mutableIntStateOf(first) }
    var initialAccount by rememberSaveable { mutableStateOf(l.activeAccountId) }
    var seen by rememberSaveable { mutableIntStateOf(installed) }
    LaunchedEffect(installed){ if(installed>seen && step==3)step=4;seen=installed }
    val accountId = l.activeAccount?.let { l.activeAccountId }
    LaunchedEffect(accountId) {
        if (step == 2 && accountId != null && accountId != initialAccount) step = 3
        initialAccount = l.activeAccountId
    }
    val page = if (accountId == null && step > 2) 2 else step
    BackHandler(page > first) { step = (page - 1).coerceAtLeast(first) }
    BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
        val compact = maxWidth < 840.dp
        val width=maxWidth.coerceAtMost(1360.dp)
        val pad=if(!wide)20.dp else if(compact)18.dp else width*.04f
        val titleSize=if(wide)(width.value*.04f).coerceIn(34f,60f) else 34f
        val availableHeight = maxHeight
        Column(Modifier.widthIn(max=if(wide)1360.dp else 560.dp).fillMaxSize().verticalScroll(key(page){rememberScrollState()}).padding(horizontal=pad,vertical=if(wide)22.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Brand()
            val form: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(if(wide)23.dp else 17.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        repeat(5) { i ->
                            val dot by animateDpAsState(if(i==page)32.dp else 8.dp,label="引导步骤")
                            Box(Modifier.size(dot, 8.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (i == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer))
                        }
                    }
                    Text(listOf("欢迎使用 ZCL", "选择你的外观", "添加游戏账户", "创建游戏实例", "一切准备就绪")[page],
                        fontSize = titleSize.sp,lineHeight=(titleSize*1.2f).sp, fontWeight = FontWeight.Bold)
                    Text(listOf("在 Android 上开启你的 Minecraft Java 版之旅。", "选一种喜欢的颜色，随时可以在设置中更改。",
                        "登录 Microsoft 正版账户，或创建一个离线玩家。", "实例会单独保存游戏版本、模组和配置。", "你的启动器已经配置好了。")[page],
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize=18.sp,lineHeight=28.sp)
                    when (page) {
                        1 -> AppearancePanel(false)
                        2 -> {
                            if(accountId!=null) CurrentUserRow(l){step=3}
                            AccountChoices(l)
                        }
                        3 -> {
                            GroupedList {
                                ActionRow("安装推荐版本", "Minecraft 26.3 · Fabric", Glyph.Sparkles) {
                                    if (l.createAndDownload("我的生存世界", "26.3", "fabric")) step = 4
                                }
                                ActionRow("新建实例", "手动选择版本或从网络导入", Glyph.Box, create)
                            }
                        }
                        4 -> GroupedList {
                            ActionRow(l.activeAccount?.name ?: "添加账户", "当前账户", Glyph.User) { step = 2 }
                            ActionRow(appearanceName(style), "主题颜色", Glyph.Palette) { step = 1 }
                            ActionRow(l.activeInstance?.name ?: if(l.downloadRunning||l.modImportRunning)"正在创建" else "暂未创建", "游戏实例", Glyph.Box) { step = 3 }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (page > first) IconButton(onClick = { step = page - 1 }) { Icon(Glyph.ArrowLeft, "上一步") }
                        if (page == 2 && accountId == null) Text("请先添加一个账户以继续",fontSize=13.sp)
                        else if(page==3)TextButton({step=4},Modifier.weight(1f).heightIn(min=48.dp)){Icon(Glyph.ArrowRight,null);Spacer(Modifier.width(9.dp));Text(if(l.activeInstance!=null||l.downloadRunning||l.modImportRunning)"继续" else "暂时跳过")}
                        else ZclPrimary(
                            label = when (page) { 0 -> "开始使用"; 3 -> if (l.activeInstance != null) "继续" else "暂时跳过"; 4 -> "进入启动器"; else -> "继续" },
                            onClick = { if (page == 4) {l.navigate(Page.Home);style.update("welcome", "yes")} else step = (page + 1).coerceAtMost(4) },
                            modifier = Modifier.weight(1f))
                    }
                }
            }
            if (wide) {
                Row(Modifier.fillMaxWidth().heightIn(min = (availableHeight - 128.dp).coerceAtLeast(300.dp)),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((width-pad*2f)*(if(compact).04f else .06f))) {
                    Forest(Modifier.weight(if (compact) .75f else 1.12f)
                        .height((availableHeight * .76f).coerceIn(300.dp, 820.dp))
                        .clip(RoundedCornerShape(180.dp, 48.dp, 160.dp, 48.dp)))
                    Box(Modifier.weight(1f)) { form() }
                }
            } else {
                if (page == 0) Forest(Modifier.fillMaxWidth().height(238.dp).clip(RoundedCornerShape(90.dp, 28.dp, 90.dp, 28.dp)))
                form()
            }
        }
    }
}
