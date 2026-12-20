package com.zcl.client

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape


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
    var config by rememberSaveable {mutableStateOf("")}
    val matches=l.instances.filter { (it.name.contains(query.trim(),true)||it.versionId.contains(query.trim(),true))&&(loader.isEmpty()||it.loaderKind==loader) }
    val selected=(l.instanceDetail?.takeIf { !wide || it in matches })?:if(wide) matches.firstOrNull{it.id==l.activeInstanceId}?:matches.firstOrNull() else null
    BackHandler(l.instanceDetail!=null){l.closeInstanceDetail()}
    Row(verticalAlignment=Alignment.CenterVertically){
        if(!wide&&selected!=null)IconButton(l::closeInstanceDetail){Icon(Glyph.ArrowLeft,"返回")}
        Text("游戏库",Modifier.weight(1f),style=MaterialTheme.typography.headlineLarge)
        Button(create,Modifier.heightIn(min=48.dp),shape=RoundedCornerShape(30.dp)){ Icon(Glyph.Plus,null);Spacer(Modifier.width(8.dp));Text("新建实例") }
    }
    Row(Modifier.fillMaxSize().padding(top=14.dp),horizontalArrangement=Arrangement.spacedBy(24.dp)){
        if(wide||selected==null) Column(Modifier.weight(if(wide) .8f else 1f),verticalArrangement=Arrangement.spacedBy(16.dp)){
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(12.dp),leadingIcon={Icon(Glyph.Search,null)},label={Text("搜索实例")})
            FeatureFilter("加载器",loader.ifEmpty{"全部加载器"},listOf("全部加载器")+l.instances.map{it.loaderKind}.distinct()) { k ->
                loader=if(k=="全部加载器") "" else k
                l.closeInstanceDetail()
            }
            if(matches.isEmpty()) FeatureEmpty(if(l.instances.isEmpty()) "尚未创建实例" else "没有匹配的实例")
            LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)){
                items(matches,key={it.id}){g->
                    val icon=instanceIcons.getOrNull(l.instanceIcon(g.id))?:Glyph.Layers
                    ChoiceRow(g.name,g.versionId+" · "+g.loaderTitle,icon,g.id==l.activeInstanceId){l.openInstanceDetail(g.id)}
                }
            }
        }
        if(selected!=null) key(selected.id){
            ScrollPane(Modifier.weight(if(wide)1.3f else 1f)){
                InstanceDetailPage(l,selected){config=selected.id}
            }
        }else if(wide){
            Box(Modifier.weight(1.3f)){ FeatureEmpty("点击「新建实例」安装游戏。") }
        }
    }
    l.instances.firstOrNull { it.id==config }?.let { instance->
        InstanceConfiguration(l,instance){config=""}
    }
}
