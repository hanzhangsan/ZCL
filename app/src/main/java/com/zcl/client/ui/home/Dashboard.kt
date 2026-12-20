package com.zcl.client

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zcl.client.download.ClientLoader
import kotlinx.coroutines.launch

@Composable
internal fun Dashboard(l:LauncherState,wide:Boolean,play:(String?)->Unit,account:()->Unit,switch:()->Unit,create:()->Unit,downloads:()->Unit){
    val g=l.activeInstance
    var configuring by rememberSaveable {mutableStateOf(false)}
    if(configuring&&g!=null)InstanceConfiguration(l,g){configuring=false}
    val user=l.activeAccount
    val busy=l.downloadRunning||l.modImportRunning
    val accountRow:@Composable ()->Unit={CurrentUserRow(l,account)}
    val hero:@Composable ()->Unit={
        val h=androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
        Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(38.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainer)){
            if(h>500) Forest(Modifier.fillMaxWidth().height(when {wide&&h<=720->80.dp;wide->(h*.41f).coerceIn(225f,490f).dp;h<=720->(h*.20f).dp;else->(h*.28f).coerceIn(145f,320f).dp}))
            Column(Modifier.padding(if(wide)24.dp else 18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text(g?.name?:"创建你的第一个实例",Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                    if(g!=null) IconButton(switch){ Icon(Glyph.ChevronDown,"切换实例") }
                }
                val unsupported=g!=null&&g.versionId !in ClientLoader.versions
                if(g!=null) Text(g.versionId+" · "+g.loaderTitle+if(g.versionId=="26.2")" · 实验性" else "")
                val ready=l.install.runtimeReady&&l.install.instanceId==g?.id
                val action=when {
                    l.launchPending->"正在启动…"
                    busy->"查看下载进度"
                    g==null->"创建第一个实例"
                    unsupported->"新建兼容实例"
                    !l.install.jreReady->"修复运行环境"
                    !ready->"继续安装"
                    else->"启动游戏"
                }
                if(g==null)Text("选择游戏版本，开始一段新的旅程。")
                else Row(Modifier.background(MaterialTheme.colorScheme.secondaryContainer,RoundedCornerShape(20.dp)).padding(horizontal=12.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    Icon(when{busy->Glyph.Download;ready&&!unsupported->Glyph.CircleCheck;else->Glyph.TriangleAlert},null,Modifier.size(16.dp))
                    Text(when{unsupported->"版本不支持";busy->"安装中";l.downloadError.isNotBlank()->"安装失败";ready->"准备就绪";else->"待安装"},fontSize=13.sp)
                }
                if(l.maintenanceMessage.isNotBlank()) Text(l.maintenanceMessage)
                Button({
                    when{
                        busy->downloads()
                        g==null||unsupported->create()
                        !l.install.jreReady->l.repairJre()
                        !ready->{l.startDownload();downloads()}
                        else->play(g.id)
                    }
                },Modifier.fillMaxWidth().animateContentSize().heightIn(min=68.dp),enabled=!l.launchPending&&(busy||!l.instanceBusy)){
                    Icon(if(ready) Glyph.Play else Glyph.Plus,null)
                    Text(action,fontSize=19.sp)
                }
            }
        }
    }
    val quick:@Composable ()->Unit={
        GroupedList {
        if(user?.online==true && user.expiresAt in 1..System.currentTimeMillis()){
            ActionRow("重新授权","登录已过期，启动时会尝试自动刷新",Glyph.User,account)
        }
        if(g!=null){
            ActionRow("模组管理",l.install.mods.size.toString()+" 个已安装",Glyph.Blocks){l.navigate(Page.Mods)}
            ActionRow("实例设置","名称与运行配置",Glyph.Settings){configuring=true}

        }else ActionRow("探索模组","浏览 Modrinth",Glyph.Compass){l.navigate(Page.Explore)}
        if(wide) ActionRow("下载中心","查看任务",Glyph.Download,downloads)
        }
        if(g!=null)TextButton(switch,Modifier.fillMaxWidth()){Text("切换或添加实例")}
        else TextButton({l.navigate(Page.Instances)},Modifier.fillMaxWidth()){Text("打开游戏库")}
    }
    if(wide) Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(24.dp)){
        ScrollPane(Modifier.weight(if(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp>=840)1.75f else 1.4f)){hero()}
        ScrollPane(Modifier.weight(1f)){accountRow();quick()}
    }else ScrollPane(Modifier.fillMaxWidth()){accountRow();hero();quick()}
}
