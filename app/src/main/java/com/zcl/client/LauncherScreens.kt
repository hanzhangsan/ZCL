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

import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import com.zcl.client.ui.OreColors

internal enum class Page(val label:String) {
    Home("首页"), Instances("游戏库"), Explore("探索"), Settings("设置"),
    Mods("模组管理"), Downloads("下载中心"), Account("账户")
}
internal enum class SettingsRoute(val title:String) {
    TouchControls("触控键位"), Logs("日志"), About("关于")
}

@Composable
internal fun Brand(){
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Image(painterResource(R.mipmap.ic_zcl_launcher),null,Modifier.size(44.dp).drawWithContent {
            val u=size.width/192f
            val mask=Path().apply {
                addRect(androidx.compose.ui.geometry.Rect(86*u,29*u,106*u,50*u))
                moveTo(38*u,87*u);lineTo(96*u,56*u);lineTo(154*u,87*u)
                lineTo(153*u,148*u);lineTo(96*u,175*u);lineTo(39*u,148*u);close()
            }
            clipPath(mask){ this@drawWithContent.drawContent() }
        })
        Text("ZCL",fontSize=25.sp,fontWeight=FontWeight.Black)
    }
}

@Composable
internal fun Forest(modifier:Modifier){
    Image(painterResource(R.drawable.zcl_forest),null,modifier,contentScale=ContentScale.Crop)
}

@Composable
internal fun ActionRow(title:String,subtitle:String="",icon:ImageVector=Icons.Default.Settings,onClick:()->Unit){
    ListItem(headlineContent={Text(title,fontWeight=FontWeight.SemiBold)},
        supportingContent=if(subtitle.isEmpty()) null else ({ Text(subtitle) }),
        leadingContent={Icon(icon,null,tint=MaterialTheme.colorScheme.primary)},
        trailingContent={Icon(Icons.Default.ChevronRight,null)},
        colors=ListItemDefaults.colors(containerColor=MaterialTheme.colorScheme.surfaceContainer),
        modifier=Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick=onClick))
}

@Composable
internal fun ScrollPane(modifier:Modifier=Modifier,body:@Composable ColumnScope.()->Unit){
    Column(modifier.verticalScroll(rememberScrollState()).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp),content=body)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LauncherApp(launcher:LauncherState,onLaunch:(String?)->Unit,onLaunchG1:()->Unit){
    val l=launcher
    val style=LocalAppearance.current
    var overlay by rememberSaveable { mutableStateOf("") }
    var experimental by rememberSaveable { mutableStateOf<String?>(null) }
    val play:(String?)->Unit={ id->
        val target=l.instances.firstOrNull { it.id==id }?:l.activeInstance
        if(target?.versionId=="26.2"&&style["ack26"]!="yes") experimental=target.id
        else onLaunch(id)
    }
    if(!l.accountsLoaded){ Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator()};return }
    if(l.settingsRoute==SettingsRoute.TouchControls){ TouchLayoutEditor(l.activeInstance,l::closeSettingsRoute);return }
    val holder=rememberSaveableStateHolder()
    val entryUser=remember(overlay){ l.activeAccountId }
    LaunchedEffect(l.activeAccountId,overlay){
        if(overlay=="account" && entryUser!=l.activeAccountId) overlay=""
    }
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)){
        val tablet=style.layout==2||style.layout==0&&maxWidth>=600.dp
        val homeWide=tablet&&maxWidth>=680.dp
        val split=tablet&&maxWidth>=840.dp
        val rail=tablet&&maxWidth>=480.dp
        val pages=listOf(Page.Home,Page.Instances,Page.Explore,Page.Settings)
        val icons=listOf(Icons.Default.Home,Icons.Default.LibraryBooks,Icons.Default.Explore,Icons.Default.Settings)
        val create={overlay="create"}
        val downloads={overlay="downloads"}
        val account={overlay="account"}
        val switch={overlay="switch"}
        val ready=style["welcome"]=="yes"
        if(!ready||l.activeAccount==null){
            Welcome(l,tablet&&maxWidth>=600.dp,create,ready)
        }else{
            BackHandler(l.page!=Page.Home && l.page!=Page.Settings && l.instanceDetail==null){l.navigate(Page.Home)}
            Row(Modifier.fillMaxSize()){
                if(rail) NavigationRail {
                    Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterVertically)){
                        pages.forEachIndexed { i,p-> NavigationRailItem(l.page==p,{l.navigate(p)},{Icon(icons[i],null)},label={Text(p.label)}) }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight()){
                    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
                        Brand()
                        Spacer(Modifier.weight(1f))
                        if(l.downloadRunning||l.modImportRunning||l.modInstallRunning) CircularProgressIndicator(Modifier.size(18.dp))
                        IconButton(downloads){Icon(Icons.Default.Download,"下载中心")}
                        IconButton(account){Icon(Icons.Default.AccountCircle,"切换账户")}
                    }
                    Column(Modifier.weight(1f).padding(horizontal=if(split) 26.dp else 16.dp)){
                        if(l.operationError.isNotBlank()) Row(verticalAlignment=Alignment.CenterVertically){
                            Text(l.operationError,Modifier.weight(1f).heightIn(max=90.dp).verticalScroll(rememberScrollState()),color=MaterialTheme.colorScheme.error)
                            TextButton({l.openSettingsRoute(SettingsRoute.Logs)}){Text("日志")}
                            IconButton(l::dismissError){Icon(Icons.Default.Close,"关闭提示")}
                        }
                        holder.SaveableStateProvider(l.page.name){
                            when(l.page){
                                Page.Home->Dashboard(l,homeWide,play,account,switch,create,downloads)
                                Page.Instances->Library(l,split,create,play)
                                Page.Settings->PreferencesScreen(l,split,onLaunchG1)
                                Page.Explore->ExploreScreen(l,split,switch,create)
                                Page.Mods->ScrollPane { ModsRoute(l) }
                                Page.Account->ScrollPane { AccountRoute(l) }
                                Page.Downloads->ScrollPane { ActionRow("下载中心",onClick=downloads) }
                            }
                        }
                    }
                    if(!rail) NavigationBar {
                        pages.forEachIndexed { i,p-> NavigationBarItem(l.page==p,{l.navigate(p)},{Icon(icons[i],null)},label={Text(p.label)}) }
                    }
                }
            }
        }
        val dismiss={overlay=""}
        when(overlay){
            "create"->CreateFlow(l,tablet,dismiss,{ overlay=if(ready) "downloads" else "" })
            "downloads"->DownloadCenter(l,dismiss)
            "account","switch"->{
                val content:@Composable ()->Unit={
                    ScrollPane(Modifier.fillMaxWidth().padding(18.dp)){
                        if(overlay=="account") AccountRoute(l) else {
                            Text("切换实例",style=MaterialTheme.typography.headlineSmall)
                            l.instances.forEach { g->ActionRow(g.name,g.versionId+" · "+g.loaderTitle,if(g.id==l.activeInstanceId) Icons.Default.Check else Icons.Default.Layers){l.selectInstance(g.id);dismiss()} }
                            Button(create){Text("新建实例")}
                        }
                    }
                }
                if(tablet) Dialog(dismiss){ Surface(shape=RoundedCornerShape(28.dp)){content()} }
                else ModalBottomSheet(onDismissRequest=dismiss){content()}
            }
        }
        experimental?.let { id->
            AlertDialog(onDismissRequest={experimental=null},title={Text("26.2 实验性支持")},text={Text("此版本的 Vulkan 渲染、模组加载和 SDL 输入尚未完成真机验证。建议先备份存档。")},
                confirmButton={TextButton({style.update("ack26","yes");experimental=null;onLaunch(id)}){Text("继续启动")}},
                dismissButton={TextButton({experimental=null}){Text("取消")}})
        }
    }
}

internal fun formatLastPlayed(at: Long): String =
    if (at <= 0L) "从未" else java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(at))

internal fun humanBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824 -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

internal fun jreDisplay(version: String): String = if (version == "missing") "缺失" else version

@Composable
internal fun PageHeader(title: String, subtitle: String) {
    Text(title, color = OreColors.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
    Text(subtitle, color = OreColors.TextMuted, fontSize = 13.sp)
    Spacer(Modifier.height(20.dp))
}
