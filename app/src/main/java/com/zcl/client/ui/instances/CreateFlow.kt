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

import com.zcl.client.download.ModImporter
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.CancellationException

internal val instanceIcons=listOf(Glyph.Trees,Glyph.Mountain,Glyph.Flower,Glyph.Layers,Glyph.Sun)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VersionList(query:String,onPick:(String)->Unit,cloud:()->Unit){
    val list=rememberLazyListState()
    var previous by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(query){ if(query!=previous){previous=query;list.scrollToItem(0)} }
    val scope=rememberCoroutineScope()
    val matches=remember(query){ClientLoader.versions.filter { it.contains(query.trim(),true) }.sortedByDescending { it==query.trim() }}
    val groups=remember(matches,query){
        buildMap<String,List<String>> {
            if(query.isBlank()) put("推荐版本",matches.filter { it=="26.3" })
            val rest=matches
            putAll(rest.groupBy { it.split('.').take(2).joinToString(".")+" 系列" })
        }
    }
    val names=groups.keys.toList()
    val rows=groups.values.sumOf { it.size } + names.size + if(query.isBlank()) 1 else 0
    var limit by rememberSaveable(query){mutableIntStateOf(30)}
    val accent=MaterialTheme.colorScheme.primary.copy(alpha=.42f)
    LaunchedEffect(list,rows,limit){
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?:-1 }.collect {
            if(it>=limit-2&&limit<rows)limit+=30
        }
    }
    if(matches.isEmpty()){ Box(Modifier.fillMaxWidth().height(140.dp),contentAlignment=Alignment.Center){Text("没有可用版本，最低支持 26.2")};return }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max=390.dp).drawWithContent {
        drawContent()
        val info=list.layoutInfo
        if(info.totalItemsCount>info.visibleItemsInfo.size){
            val h=size.height*info.visibleItemsInfo.size/info.totalItemsCount
            drawRect(accent,Offset(size.width-3.dp.toPx(),size.height*list.firstVisibleItemIndex/info.totalItemsCount),Size(3.dp.toPx(),h))
        }
    },state=list){
        var index=0
        groups.forEach { (name,versions)->
            if(index<limit){
                stickyHeader {
                    var menu by remember {mutableStateOf(false)}
                    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)){
                        TextButton({menu=true}){Text(name);Icon(Glyph.ChevronDown,null)}
                        DropdownMenu(menu,{menu=false}){
                            names.forEach { label->
                                DropdownMenuItem({Text(label)},{
                                    menu=false
                                    val pos=names.takeWhile { it!=label }.sumOf { 1+groups.getValue(it).size+if(it=="推荐版本")1 else 0 }
                                    limit=maxOf(limit,pos+30)
                                    scope.launch { withFrameNanos{};list.scrollToItem(pos) }
                                })
                            }
                        }
                    }
                }
                index++
                
                val visible=versions.take((limit-index).coerceAtLeast(0))
                items(visible,key={name+":"+it}){v->
                    ActionRow(v,if(v=="26.2")"实验性 · Vulkan 兼容性待验证" else "Minecraft Java",Glyph.Layers){onPick(v)}
                }
                index+=versions.size
                if(name=="推荐版本"){
                    item { ActionRow("网络导入","从云端清单安装",Glyph.Cloud,cloud) }
                    index++
                }
            }
        }
    }
}

