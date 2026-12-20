package com.zcl.client

import androidx.compose.foundation.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape


import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.zcl.client.download.ClientLoader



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
                ActionRow(g?.name?:"新建实例",if(match)"安装目标" else "需要选择匹配版本和加载器的实例",Glyph.Layers,if(g==null)create else switch)
                Button({l.installModrinth(hit.projectId)},Modifier.fillMaxWidth(),enabled=match&&!l.modrinthRunning&&!l.instanceBusy,
                    shape=RoundedCornerShape(12.dp)) { Text("安装模组及必要依赖") }
                TextButton({project=""}) { Text("关闭详情") }
            }
        }
    }
    Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(24.dp)) {
        if(wide||hit==null) Column(Modifier.weight(if(wide&&hit!=null) .8f else 1f).verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("探索",style=MaterialTheme.typography.headlineLarge)
            Text("Modrinth · 搜索与安装模组",color=MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text("搜索模组")},singleLine=true,
                shape=RoundedCornerShape(12.dp),leadingIcon={Icon(Glyph.Search,null)},
                trailingIcon={IconButton({searched=game+":"+kind;project="";l.searchModrinth(query,game,kind)},enabled=!l.modrinthRunning&&query.isNotBlank()){Icon(Glyph.ArrowRight,"搜索")}})
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Box(Modifier.weight(1f)){FeatureFilter("游戏版本",game,ClientLoader.versions,!l.modrinthRunning) {game=it;project=""}}
                Box(Modifier.weight(1f)){FeatureFilter("加载器",kind,listOf("vanilla","fabric","forge","neoforge"),!l.modrinthRunning) {kind=it;project=""}}
            }
            if(l.modrinthRunning) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(l.modrinthMessage.isNotBlank()) Text(l.modrinthMessage,style=MaterialTheme.typography.bodySmall)
            if(results.isNotEmpty()) {
                val count=if(wide&&hit==null)2 else 1
                results.chunked(count).forEach { line->
                    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        line.forEach { result->
                            Box(Modifier.weight(1f)){ActionRow(result.title,result.description.take(86),Glyph.Blocks){project=result.projectId}}
                        }
                        if(line.size<count)Spacer(Modifier.weight(1f))
                    }
                }
            } else if(!l.modrinthRunning) FeatureEmpty(if(searched.isBlank()) "搜索 Modrinth 模组" else "暂无匹配的模组")
        }
        if(wide&&hit!=null) Column(Modifier.weight(1.3f).verticalScroll(rememberScrollState()).padding(16.dp)) { details() }
    }
    if(!wide&&hit!=null) AdaptiveDialog("模组详情",{project=""}) { details() }
}

@Composable
internal fun FeatureFilter(label:String,selected:String,options:List<String>,enabled:Boolean=true,onSelect:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({open=true},Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=enabled,shape=RoundedCornerShape(16.dp)) {
            Text(selected,Modifier.weight(1f),maxLines=1)
            Icon(Glyph.ChevronDown,null)
        }
        DropdownMenu(open,{open=false},modifier=Modifier.widthIn(min=200.dp).background(MaterialTheme.colorScheme.surface)) {
            options.forEach { value ->
                DropdownMenuItem(text={Text(value)},onClick={onSelect(value);open=false},
                    leadingIcon={if(value==selected) Icon(Glyph.Check,null) })
            }
        }
    }
}

@Composable
internal fun FeatureEmpty(message:String) {
    Box(Modifier.fillMaxWidth().height(140.dp),contentAlignment=Alignment.Center) {
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Icon(Glyph.Box,null,tint=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(message,color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
        }
    }
}
