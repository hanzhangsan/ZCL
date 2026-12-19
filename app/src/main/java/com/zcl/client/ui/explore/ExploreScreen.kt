package com.zcl.client

import androidx.compose.foundation.*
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.zcl.client.download.ClientLoader
import com.zcl.client.ui.ActionRow
import com.zcl.client.ui.GroupedList

@Composable
internal fun ExploreScreen(l:LauncherState,wide:Boolean,switch:()->Unit,create:()->Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var project by rememberSaveable(l.activeInstanceId) { mutableStateOf("") }
    val g=l.activeInstance
    var game by rememberSaveable(g?.id) { mutableStateOf(g?.versionId?.takeIf { it in ClientLoader.versions }?:ClientLoader.versions.first()) }
    var kind by rememberSaveable(g?.id) { mutableStateOf(g?.loaderKind?:"vanilla") }
    var searched by rememberSaveable(g?.id) { mutableStateOf("") }
    val match=g!=null&&g.loaderKind!="vanilla"&&g.loaderKind==kind&&g.versionId==game
    val results=if(searched==game+":"+kind) l.modrinthResults else emptyList()
    val hit=results.find { it.projectId==project }
    val details:@Composable ()->Unit={
        if(hit!=null) {
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                hit.iconUrl?.let { coil.compose.AsyncImage(model=it,contentDescription=null,modifier=Modifier.size(64.dp).clip(RoundedCornerShape(16.dp))) }
                Text(hit.title,style=MaterialTheme.typography.headlineSmall)
                Text(hit.description,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${hit.downloads} 次下载",style=MaterialTheme.typography.bodyMedium)
                Text(if(match) "目标："+g?.name.orEmpty() else "需要选择匹配版本和加载器的实例")
                Button({l.installModrinth(hit.projectId)},Modifier.fillMaxWidth(),enabled=match&&!l.modrinthRunning&&!l.instanceBusy,
                    shape=RoundedCornerShape(12.dp)) { Text("安装模组及必要依赖") }
                TextButton({project=""}) { Text("关闭详情") }
            }
        }
    }
    Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(24.dp)) {
        if(wide||hit==null) Column(Modifier.weight(if(wide&&hit!=null) .8f else 1f).verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("探索",style=MaterialTheme.typography.headlineMedium)
            Text("Modrinth · 搜索与安装模组",color=MaterialTheme.colorScheme.onSurfaceVariant)
            GroupedList {
                ActionRow(g?.name?:"新建实例",if(g!=null) "匹配 "+g.versionId+" · "+g.loaderTitle else "选择目标游戏版本与加载器",Icons.Default.Layers,if(g==null) create else switch)
            }
            if(g?.loaderKind=="vanilla") Text("安装模组需要带加载器的实例。",color=MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text("搜索 Modrinth")},singleLine=true,
                shape=RoundedCornerShape(12.dp),leadingIcon={Icon(Icons.Default.Search,null)},
                trailingIcon={IconButton({searched=game+":"+kind;project="";l.searchModrinth(query,game,kind)},enabled=!l.modrinthRunning&&query.isNotBlank()){Icon(Icons.Default.ArrowForward,"搜索")}})
            FeatureFilter("游戏版本",game,ClientLoader.versions,!l.modrinthRunning) {game=it;project=""}
            FeatureFilter("加载器",kind,listOf("vanilla","fabric","forge","neoforge"),!l.modrinthRunning) {kind=it;project=""}
            if(l.modrinthRunning) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(l.modrinthMessage.isNotBlank()) Text(l.modrinthMessage,style=MaterialTheme.typography.bodySmall)
            if(results.isNotEmpty()) GroupedList {
                results.forEach { result ->
                    ActionRow(result.title,result.description.take(86),Icons.Default.Extension) {project=result.projectId}
                }
            } else if(!l.modrinthRunning) FeatureEmpty(if(searched.isBlank()) "搜索 Modrinth 模组" else "暂无匹配的模组")
        }
        if(wide&&hit!=null) Column(Modifier.weight(1.3f).verticalScroll(rememberScrollState()).padding(16.dp)) { details() }
    }
    if(!wide&&hit!=null) Dialog({project=""}) {
        Surface(shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.surface) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) { details() }
        }
    }
}

@Composable
internal fun FeatureFilter(label:String,selected:String,options:List<String>,enabled:Boolean=true,onSelect:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({open=true},Modifier.fillMaxWidth(),enabled=enabled,shape=RoundedCornerShape(12.dp)) {
            Text("$label · $selected",Modifier.weight(1f))
            Icon(Icons.Default.ExpandMore,null)
        }
        DropdownMenu(open,{open=false},modifier=Modifier.widthIn(min=200.dp).background(MaterialTheme.colorScheme.surface)) {
            options.forEach { value ->
                DropdownMenuItem(text={Text(value)},onClick={onSelect(value);open=false},
                    leadingIcon={if(value==selected) Icon(Icons.Default.Check,null) })
            }
        }
    }
}

@Composable
internal fun FeatureEmpty(message:String) {
    Box(Modifier.fillMaxWidth().height(140.dp),contentAlignment=Alignment.Center) {
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Inbox,null,tint=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(message,color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
        }
    }
}
