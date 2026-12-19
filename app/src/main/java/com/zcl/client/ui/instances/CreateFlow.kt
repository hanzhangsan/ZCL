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

import com.zcl.client.download.ModImporter
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.CancellationException

internal val instanceIcons=listOf(Icons.Default.Forest,Icons.Default.Landscape,Icons.Default.Park,Icons.Default.Layers,Icons.Default.LightMode)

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
            if(query.isBlank()) put("推荐版本",matches.take(1))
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
                        TextButton({menu=true}){Text(name);Icon(Icons.Default.ExpandMore,null)}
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
                if(name=="推荐版本"){
                    item { ActionRow("网络导入","从云端清单安装",Icons.Default.CloudDownload,cloud) }
                    index++
                }
                val visible=versions.take((limit-index).coerceAtLeast(0))
                items(visible,key={name+":"+it}){v->
                    ActionRow(v,if(v=="26.2")"实验性 · Vulkan 兼容性待验证" else "Minecraft Java",Icons.Default.Layers){onPick(v)}
                }
                index+=versions.size
            }
        }
    }
}

@Composable
internal fun CreateFlow(l:LauncherState,tablet:Boolean,dismiss:()->Unit,started:()->Unit){
    var request by remember {mutableStateOf<kotlinx.coroutines.Job?>(null)}
    var step by rememberSaveable {mutableIntStateOf(0)}
    var query by rememberSaveable {mutableStateOf("")}
    var game by rememberSaveable {mutableStateOf("26.3")}
    var loader by rememberSaveable {mutableStateOf("fabric")}
    var name by rememberSaveable {mutableStateOf("")}
    var icon by rememberSaveable {mutableIntStateOf(0)}
    var link by rememberSaveable {mutableStateOf(l.manifestUrl)}
    var target by remember {mutableStateOf("")}
    var preview by remember {mutableStateOf<ModImporter.Manifest?>(null)}
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf("")}
    val holder=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val scope=rememberCoroutineScope()
    val available=!l.instanceBusy&&!l.downloadRunning&&!l.modImportRunning&&!l.modrinthRunning
    fun back(){
        request?.cancel();busy=false;error=""
        if(step==0)dismiss() else if(step==4&&preview!=null)preview=null else step=if(step==4)0 else step-1
    }
    Dialog({back()},properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.widthIn(max=if(tablet)560.dp else 840.dp).fillMaxWidth().fillMaxHeight(if(tablet).88f else 1f),shape=RoundedCornerShape(if(tablet)24.dp else 0.dp), color=MaterialTheme.colorScheme.background){
            Column(Modifier.safeDrawingPadding().imePadding().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    IconButton({back()}){Icon(Icons.Default.ArrowBack,"返回")}
                    Text(listOf("新建实例","选择加载器","名称与图标","确认安装","网络导入")[step],Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall)
                    IconButton(dismiss){Icon(Icons.Default.Close,"关闭")}
                }
                if(step in 0..3) LinearProgressIndicator(progress={ (step+1)/4f },modifier=Modifier.fillMaxWidth())
                if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
                if(step==0){
                    Text("Vulkan · 推荐 26.3，26.2 为实验性支持")
                    OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text("搜索版本号")},shape=RoundedCornerShape(12.dp),leadingIcon={Icon(Icons.Default.Search,null)},singleLine=true)
                    holder.SaveableStateProvider("versions"){ VersionList(query,{game=it;step=1},{step=4}) }
                }else ScrollPane(Modifier.fillMaxWidth()){
                    when(step){
                        1->listOf("vanilla","fabric","forge","neoforge").forEach { k->
                            ActionRow(if(k=="vanilla")"原版" else k.replaceFirstChar{it.uppercase()},when(k){"vanilla"->"无模组加载器";"fabric"->"轻量模组支持";"forge"->"Forge 模组生态";else->"NeoForge 模组生态"},Icons.Default.Extension){
                                loader=k
                                if(name.isBlank())name="Minecraft "+game+" "+loader
                                step=2
                            }
                        }
                        2->{
                            OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),label={Text("实例名称")},singleLine=true)
                            LazyRow {itemsIndexed(instanceIcons){i,image->IconToggleButton(icon==i,{icon=i}){Icon(image,"图标 "+(i+1))}}}
                            Button({step=3},enabled=name.isNotBlank(),shape=RoundedCornerShape(12.dp)){Text("下一步")}
                        }
                        3->{
                            Icon(instanceIcons[icon],null,Modifier.size(56.dp))
                            Text(name,style=MaterialTheme.typography.titleLarge)
                            Text(game+" · "+loader)
                            if(game=="26.2")Text("实验性版本，尚未完成 ARM64 Vulkan 真机验证。")
                            Button({if(l.createAndDownload(name.trim(),game,loader,icon))started() else error="请等待当前操作完成"},enabled=available,shape=RoundedCornerShape(12.dp)){Text("确认安装")}
                        }
                        4->{
                            val manifest=preview
                            if(manifest==null){
                                OutlinedTextField(link,{link=it},Modifier.fillMaxWidth(),label={Text("HTTPS 清单地址")},enabled=!busy,singleLine=true)
                                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                Button({
                                    busy=true;error=""
                                    request=scope.launch{
                                        try{
                                            val url=ModImporter.manifestAddress(link)
                                            val result=ModImporter.read(url){}
                                            check(result.game in ClientLoader.versions){"此版本尚未适配"}
                                            check(result.loader!="vanilla"||result.entries.isEmpty()){"模组需要加载器"}
                                            target=l.cloudTarget(url,result)
                                            if(step==4){l.changeManifestUrl(url);preview=result}
                                        }catch(e:CancellationException){throw e}
                                        catch(e:Exception){error=e.message?:"读取失败，请重试"}
                                        finally{busy=false}
                                    }
                                },enabled=link.isNotBlank()&&!busy){Text(if(error.isBlank())"读取清单" else "重试")}
                            }else{
                                Text(manifest.name,style=MaterialTheme.typography.titleLarge)
                                Text(manifest.game+" · "+manifest.loader+" · "+manifest.entries.size+" 个模组")
                                Text(target)
                                Button({l.importMods(link,manifest);started()},enabled=available){Text("确认导入")}
                            }
                        }
                    }
                }
            }
        }
    }
}
