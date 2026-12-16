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
    val user=l.activeAccount
    val busy=l.downloadRunning||l.modImportRunning
    val accountRow:@Composable ()->Unit={ActionRow(user?.name?:"添加账户",if(user?.online==true)"Microsoft 正版账户" else "离线账户",Icons.Default.AccountCircle,account)}
    val hero:@Composable ()->Unit={
        ElevatedCard(Modifier.fillMaxWidth(),shape=RoundedCornerShape(32.dp)){
            Forest(Modifier.fillMaxWidth().height(if(wide) 286.dp else 184.dp))
            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text(g?.name?:"创建你的第一个实例",Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                    if(g!=null) IconButton(switch){ Icon(Icons.Default.ExpandMore,"切换实例") }
                }
                val unsupported=g!=null&&g.versionId !in ClientLoader.versions
                if(g!=null) Text(g.versionId+" · "+g.loaderTitle+if(g.versionId=="26.2")" · 实验性" else "")
                val ready=l.install.runtimeReady&&l.install.instanceId==g?.id
                val action=when {
                    l.launchPending->"正在启动…"
                    busy->"查看下载进度"
                    g==null||unsupported->"新建实例"
                    !l.install.jreReady->"修复运行环境"
                    !ready->"继续安装"
                    else->"启动游戏"
                }
                if(g!=null && ready && !unsupported) Text("准备就绪",color=MaterialTheme.colorScheme.primary)
                if(unsupported) Text("此版本不受支持，原有文件已保留。")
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
                    Icon(if(ready) Icons.Default.PlayArrow else Icons.Default.Add,null)
                    Text(action,fontSize=19.sp)
                }
            }
        }
    }
    val quick:@Composable ()->Unit={
        if(user?.online==true && user.expiresAt in 1..System.currentTimeMillis()){
            ActionRow("重新授权","登录已过期，启动时会尝试自动刷新",Icons.Default.AccountCircle,account)
        }
        if(g!=null){
            ActionRow("模组管理","已安装 "+l.install.mods.size+" 个",Icons.Default.Extension){l.navigate(Page.Mods)}
            ActionRow("实例设置",g.name,Icons.Default.Settings){l.openInstanceDetail(g.id)}
            TextButton(switch,Modifier.fillMaxWidth()){Text("切换或添加实例")}
        }else ActionRow("探索模组","Modrinth",Icons.Default.Explore){l.navigate(Page.Explore)}
        if(wide) ActionRow("下载中心",icon=Icons.Default.Download,onClick=downloads)
    }
    if(wide) Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(18.dp)){
        ScrollPane(Modifier.weight(1.65f)){hero()}
        ScrollPane(Modifier.weight(1f)){accountRow();quick()}
    }else ScrollPane(Modifier.fillMaxWidth()){accountRow();hero();quick()}
}
