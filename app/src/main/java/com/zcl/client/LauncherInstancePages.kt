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
internal fun InstanceDetailPage(l:LauncherState,g:Instance,configure:()->Unit){
    val active=g.id==l.activeInstanceId
    val current=active&&l.install.instanceId==g.id
    val busy=l.instanceBusy||l.downloadRunning||l.modImportRunning||l.modInstallRunning||l.launchPending
    var confirm by rememberSaveable(g.id){mutableStateOf(false)}
    ZclSurface {
        Icon(instanceIcons.getOrNull(l.instanceIcon(g.id))?:Glyph.Box,null,
            Modifier.size(48.dp).background(MaterialTheme.colorScheme.secondaryContainer,RoundedCornerShape(16.dp)).padding(12.dp),
            tint=MaterialTheme.colorScheme.primary)
        Text(g.name,fontWeight=FontWeight.Bold,fontSize=24.sp)
        val status=when {
            active&&l.downloadRunning->"安装中"
            active&&l.downloadError.isNotEmpty()->"安装失败"
            current&&l.install.runtimeReady->"已安装"
            current->"待安装"
            else->""
        }
        Text(listOf(g.versionId,g.loaderTitle,status).filter{it.isNotEmpty()}.joinToString(" · "))
        Button({l.selectInstanceThen(g.id){l.navigate(Page.Home)}},Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=!busy){
            Icon(Glyph.Check,null);Spacer(Modifier.width(8.dp));Text("选用并返回首页")
        }
        GroupedList {
            ActionRow("管理模组",if(current)"${l.install.mods.size} 个" else "",Glyph.Blocks){
                if(!busy)l.selectInstanceThen(g.id){l.navigate(Page.Mods)}
            }
            ActionRow("实例配置","名称、内存与分辨率",Glyph.Settings,configure)
            ActionRow("复制实例","保留模组与配置",Glyph.Copy){if(!busy)l.duplicateInstance(g.id)}
            TextButton({confirm=true},Modifier.fillMaxWidth().heightIn(min=56.dp),enabled=!busy,
                colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)){
                Icon(Glyph.Trash2,null);Spacer(Modifier.width(12.dp));Text("删除实例",Modifier.weight(1f))
            }
        }
    }
    if(confirm)AdaptiveDialog("删除实例",{confirm=false}){
        Text("删除「"+g.name+"」后，此实例的存档、模组和配置将无法恢复。")
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
            TextButton({confirm=false}){Text("取消")}
            Button({confirm=false;l.deleteInstance(g.id)},enabled=!busy,colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error)){Text("确认删除")}
        }
    }
}

@Composable
internal fun InstanceConfiguration(l:LauncherState,g:Instance,close:()->Unit){
    var name by rememberSaveable(g.id){mutableStateOf(g.name)}
    var icon by rememberSaveable(g.id){mutableIntStateOf(l.instanceIcon(g.id))}
    var memory by rememberSaveable(g.id){mutableIntStateOf(l.instanceMemory(g.id))}
    var height by rememberSaveable(g.id){mutableIntStateOf(l.instanceHeight(g.id))}
    AdaptiveDialog("实例配置",close){
        OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),label={Text("实例名称")},singleLine=true,shape=RoundedCornerShape(16.dp))
        LazyRow {itemsIndexed(instanceIcons){i,image->IconToggleButton(icon==i,{icon=i}){Icon(image,"图标 "+(i+1))}}}
        Text("内存分配 · $memory MB")
        Slider(memory.toFloat(),{memory=it.toInt()},valueRange=1024f..8192f,steps=27)
        Text("渲染分辨率")
        val heights=listOf(0,720,900,1080)
        SegmentedButtons(listOf("原生","720p","900p","1080p"),heights.indexOf(height)){height=heights[it]}
        Button({l.configureInstance(g.id,name.trim(),icon,memory,height);close()},Modifier.fillMaxWidth().heightIn(min=48.dp),
            enabled=name.isNotBlank()&&!l.instanceBusy&&!l.downloadRunning&&!l.modImportRunning&&!l.modInstallRunning&&!l.launchPending){
            Icon(Glyph.Save,null);Text("保存")
        }
    }
}
