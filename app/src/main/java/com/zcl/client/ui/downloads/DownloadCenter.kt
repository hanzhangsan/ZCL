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

import com.zcl.client.download.DownloadProgress
import com.zcl.client.ui.OreProgressBar

@Composable
internal fun DownloadCenter(l:LauncherState,dismiss:()->Unit){
    var tab by rememberSaveable { mutableIntStateOf(if(l.downloadRunning||l.modImportRunning||l.modInstallRunning)0 else if(l.projectError.isNotBlank()||l.downloadError.isNotEmpty()||l.modImportError.isNotEmpty())2 else 1) }
    Dialog(dismiss){
        Surface(shape=RoundedCornerShape(30.dp)){
            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("下载中心",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    IconButton(dismiss){Icon(Icons.Default.Close,"关闭")}
                }
                Row(Modifier.fillMaxWidth()){
                    listOf("进行中","已完成","失败").forEachIndexed { i,t->
                        Tab(selected=tab==i,onClick={tab=i},text={Text(t)},modifier=Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(if(tab==i)MaterialTheme.colorScheme.primaryContainer else Color.Transparent))
                    }
                }
                Box(Modifier.fillMaxWidth().height(308.dp),contentAlignment=Alignment.Center){
                    val available=listOf(false,true).filter { cloud->
                        val running=if(cloud)l.modImportRunning else l.downloadRunning
                        val error=if(cloud)l.modImportError else l.downloadError
                        val progress=if(cloud)l.modImportProgress else l.downloadProgress
                        when(tab){0->running;1->!running&&error.isEmpty()&&progress!=null;else->error.isNotEmpty()}
                    }
                    val project=when(tab){0->l.modInstallRunning;1->l.projectResult.isNotEmpty();else->l.projectError.isNotEmpty()}
                    if(available.isEmpty()&&!project)Text(listOf("暂无进行中的下载","暂无已完成的任务","暂无失败任务")[tab])
                    else ScrollPane(Modifier.fillMaxSize()){
                        if(project)TaskCard("Modrinth",l.projectProgress,l.projectError,tab==1,l.projectResult){l.retryProjectInstall();if(l.modInstallRunning)tab=0}
                        available.forEach { cloud->
                            TaskCard(if(cloud)"网络导入" else "游戏安装",if(cloud)l.modImportProgress else l.downloadProgress,
                                if(cloud)l.modImportError else l.downloadError,tab==1,
                                if(cloud)l.modImportMessage else ""){
                                if(cloud)l.importMods(l.lastCloudLink) else l.retryInstall()
                                if(l.modImportRunning||l.downloadRunning)tab=0
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskCard(title:String,p:DownloadProgress?,error:String,done:Boolean,message:String,retry:()->Unit){
    Card(Modifier.fillMaxWidth()){
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(title,style=MaterialTheme.typography.titleLarge)
            if(message.isNotBlank())Text(message)
            if(p!=null){
                Text(if(done)"已完成" else p.phase)
                OreProgressBar(if(done)1f else p.fraction)
                if(p.totalFiles>0)Text(p.doneFiles.toString()+" / "+p.totalFiles+" 个文件")
                if(!done&&error.isEmpty())Text(humanBytes(p.bytesPerSecond)+"/s · "+p.current)
            }else if(error.isBlank()&&!done)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(error.isNotBlank()){Text(error,color=MaterialTheme.colorScheme.error);Button(retry){Text("重试")}}
        }
    }
}
