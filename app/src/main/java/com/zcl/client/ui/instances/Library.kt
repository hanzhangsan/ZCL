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
internal fun Library(l:LauncherState,wide:Boolean,create:()->Unit,play:(String?)->Unit){
    var query by rememberSaveable { mutableStateOf("") }
    var loader by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val matches=l.instances.filter { it.name.contains(query,true)&&(loader.isEmpty()||it.loaderKind==loader) }
    val selected=l.instanceDetail?:if(wide) matches.firstOrNull{it.id==l.activeInstanceId}?:matches.firstOrNull() else null
    BackHandler(l.instanceDetail!=null){l.closeInstanceDetail()}
    Row(verticalAlignment=Alignment.CenterVertically){
        Text("游戏库",Modifier.weight(1f),style=MaterialTheme.typography.headlineMedium)
        Button(create){ Icon(Icons.Default.Add,null);Text("新建实例") }
    }
    Row(Modifier.fillMaxSize().padding(top=14.dp),horizontalArrangement=Arrangement.spacedBy(16.dp)){
        if(wide||selected==null) Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("搜索实例")})
            Box{
                OutlinedButton({menu=true},Modifier.fillMaxWidth()){
                    Text(loader.ifEmpty{"全部加载器"},Modifier.weight(1f));Icon(Icons.Default.ExpandMore,null)
                }
                DropdownMenu(menu,{menu=false}){
                    (listOf("")+l.instances.map{it.loaderKind}.distinct()).forEach { k->
                        DropdownMenuItem({Text(k.ifEmpty{"全部加载器"})},{loader=k;menu=false;l.closeInstanceDetail()})
                    }
                }
            }
            if(matches.isEmpty()) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){ Text(if(l.instances.isEmpty())"尚未创建实例" else "没有匹配的实例") }
            LazyColumn(verticalArrangement=Arrangement.spacedBy(6.dp)){
                items(matches,key={it.id}){g->
                    val icon=instanceIcons.getOrNull(l.instanceIcon(g.id))?:Icons.Default.Layers
                    ActionRow(g.name,g.versionId+" · "+g.loaderTitle,if(g.id==l.activeInstanceId) Icons.Default.CheckCircle else icon){l.openInstanceDetail(g.id)}
                }
            }
        }
        if(selected!=null) key(selected.id){
            ScrollPane(Modifier.weight(if(wide)1.5f else 1f)){
                val active=selected.id==l.activeInstanceId
                if(!active) FilledTonalButton({l.selectInstance(selected.id)},enabled=!l.instanceBusy){Text("设为当前实例")}
                else Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    FilledTonalButton({l.navigate(Page.Mods)}){Text("模组管理")}
                    FilledTonalButton({l.navigate(Page.Settings)}){Text("游戏设置")}
                }
                InstanceDetailPage(selected,if(active)l.install else null,l.renderHeight,l.memoryMb,
                    {if(wide)l.navigate(Page.Home) else l.closeInstanceDetail()},{play(selected.id)},
                    {l.duplicateInstance(selected.id)},l.instanceBusy,!l.instanceBusy&&!l.downloadRunning&&!l.modImportRunning&&!l.modrinthRunning,
                    {l.deleteInstance(selected.id)})
            }
        }
    }
}
