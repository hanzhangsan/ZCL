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
internal fun ExploreScreen(l:LauncherState,wide:Boolean,switch:()->Unit,create:()->Unit){
    var query by rememberSaveable {mutableStateOf("")}
    var project by rememberSaveable(l.activeInstanceId){mutableStateOf("")}
    val g=l.activeInstance
    var game by rememberSaveable(g?.id){mutableStateOf(g?.versionId?.takeIf{it in ClientLoader.versions}?:ClientLoader.versions.first())}
    var kind by rememberSaveable(g?.id){mutableStateOf(g?.loaderKind?:"vanilla")}
    var searched by rememberSaveable(g?.id){mutableStateOf("")}
    val match=g!=null&&g.loaderKind!="vanilla"&&g.loaderKind==kind&&g.versionId==game
    val results=if(searched==game+":"+kind) l.modrinthResults else emptyList()
    val hit=results.find { it.projectId==project }
    val details:@Composable ()->Unit={
        if(hit!=null){
            hit.iconUrl?.let { coil.compose.AsyncImage(model=it,contentDescription=null,modifier=Modifier.size(64.dp).clip(RoundedCornerShape(16.dp))) }
            Text(hit.title,style=MaterialTheme.typography.headlineSmall)
            Text(hit.description)
            Text(hit.downloads.toString()+" 次下载")
            Text(if(match)"目标："+g?.name.orEmpty() else "需要选择匹配版本和加载器的实例")
            Button({l.installModrinth(hit.projectId)},enabled=match&&!l.modrinthRunning&&!l.instanceBusy){Text("安装模组及必要依赖")}
            TextButton({project=""}){Text("关闭详情")}
        }
    }
    Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(16.dp)){
        ScrollPane(Modifier.weight(1f)){
            Text("探索",style=MaterialTheme.typography.headlineMedium)
            ActionRow(g?.name?:"新建实例",if(g!=null)"匹配 "+g.versionId+" · "+g.loaderTitle else "选择目标游戏版本与加载器",Icons.Default.Layers,if(g==null)create else switch)
            if(g?.loaderKind=="vanilla") Text("安装模组需要带加载器的实例。")
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                ClientLoader.versions.forEach{v->FilterChip(game==v,{game=v;project=""},{Text(v)},enabled=!l.modrinthRunning)}
            }
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                listOf("vanilla","fabric","forge","neoforge").forEach{k->FilterChip(kind==k,{kind=k;project=""},{Text(if(k=="vanilla")"全部加载器" else k)},enabled=!l.modrinthRunning)}
            }
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text("搜索 Modrinth")},singleLine=true,
                trailingIcon={IconButton({searched=game+":"+kind;project="";l.searchModrinth(query,game,kind)},enabled=!l.modrinthRunning&&query.isNotBlank()){Icon(Icons.Default.Search,"搜索")}})
            if(l.modrinthRunning)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(l.modrinthMessage.isNotBlank())Text(l.modrinthMessage)
            results.chunked(if(wide&&hit==null)2 else 1).forEach { line->
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    line.forEach { result->
                        Box(Modifier.weight(1f)){
                            ActionRow(result.title,result.description.take(86),Icons.Default.Extension){project=result.projectId}
                        }
                    }
                }
            }
        }
        if(wide&&hit!=null)ScrollPane(Modifier.weight(.8f)){details()}
    }
    if(!wide&&hit!=null) Dialog({project=""}){
        Surface(shape=RoundedCornerShape(24.dp)){
            ScrollPane(Modifier.padding(20.dp)){details();Text(l.modrinthMessage)}
        }
    }
}
