package com.zcl.client

import androidx.activity.compose.BackHandler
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
internal fun Welcome(l:LauncherState,wide:Boolean,create:()->Unit,returning:Boolean){
    val style=LocalAppearance.current
    var step by rememberSaveable { mutableIntStateOf(if(returning) 2 else 0) }
    val existing=rememberSaveable { l.activeAccount!=null }
    if(existing&&!returning){ LaunchedEffect(Unit){style.update("welcome","yes")};return }
    fun back(){step=(step-1).coerceAtLeast(0)}
    BackHandler(step>0&&!returning){back()}
    val locked=l.activeAccount==null
    val page=if(locked&&step>2) 2 else step
    val busy=l.downloadRunning||l.modImportRunning
    val form:@Composable ()->Unit={
        ScrollPane(Modifier.fillMaxSize().padding(18.dp)){
            Brand()
            if(!wide&&page==0) Forest(Modifier.fillMaxWidth().height(238.dp).clip(RoundedCornerShape(88.dp,24.dp,88.dp,24.dp)))
            LinearProgressIndicator(progress={ (page+1)/5f },modifier=Modifier.width(112.dp))
            Text(listOf("欢迎使用 ZCL","选择你的外观","添加游戏账户","创建游戏实例","一切准备就绪")[page],style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold)
            when(page){
                0->Text("在 Android 上开启你的 Minecraft Java 版之旅。")
                1->AppearancePanel(false)
                2->AccountRoute(l)
                3->{
                    Text("每个实例独立保存存档、模组与配置。也可以稍后再创建。")
                    if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else {
                        ActionRow("安装推荐版本","26.3 · Fabric",Icons.Default.Star){
                            if(l.createAndDownload("我的生存世界","26.3","fabric")) step=4
                        }
                        ActionRow("新建实例","选择游戏版本或网络导入",Icons.Default.Add,create)
                    }
                }
                4->{
                    Text(l.activeAccount?.name.orEmpty())
                    Text(if(busy)"安装将在后台继续" else l.activeInstance?.name?:"稍后创建游戏实例")
                    Text(style["color"].ifBlank { "森林绿" })
                    if(l.downloadError.isNotBlank()||l.modImportError.isNotBlank()) Text(l.downloadError+l.modImportError,color=MaterialTheme.colorScheme.error)
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                if(page>0&&!returning) IconButton({back()}){ Icon(Icons.Default.ArrowBack,"上一步") }
                if(page==2&&locked) Text("请先添加一个账户以继续")
                else Button({
                    if(page==4&&!locked) style.update("welcome","yes") else step=page+1
                },Modifier.weight(1f).heightIn(min=56.dp)){Text(when(page){0->"开始使用";3->if(busy||l.activeInstance!=null)"继续" else "暂时跳过";4->"进入启动器";else->"继续"})}
            }
        }
    }
    if(wide) Row(Modifier.fillMaxSize().padding(24.dp),verticalAlignment=Alignment.CenterVertically){
        Forest(Modifier.weight(1f).fillMaxHeight(.88f).clip(RoundedCornerShape(120.dp,32.dp,120.dp,32.dp)))
        Box(Modifier.weight(1f)){form()}
    } else form()
}
