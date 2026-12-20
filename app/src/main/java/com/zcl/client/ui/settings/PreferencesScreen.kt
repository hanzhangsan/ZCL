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
import kotlinx.coroutines.ensureActive

@Composable
internal fun SettingSwitch(label:String,value:Boolean,update:(Boolean)->Unit){
    ListItem(headlineContent={Text(label)},trailingContent={Switch(value,update)},
        modifier=Modifier.clip(RoundedCornerShape(20.dp)).clickable {update(!value)},
        colors=ListItemDefaults.colors(containerColor=MaterialTheme.colorScheme.surfaceContainer))
}

@Composable
internal fun PreferencesScreen(l:LauncherState,wide:Boolean,g1:()->Unit,downloads:()->Unit){
    val names=listOf("外观与布局","账户管理","游戏设置","操作与控制","性能设置","存储与维护","日志与诊断","关于","高级实验选项")
    val icons=listOf(Glyph.Palette,Glyph.User,Glyph.Gamepad2,Glyph.MousePointer2,
        Glyph.Gauge,Glyph.HardDrive,Glyph.FileText,Glyph.Info)
    var selected by rememberSaveable {mutableIntStateOf(-1)}
    val index=when(l.settingsRoute){SettingsRoute.Accounts->1;SettingsRoute.Logs->6;SettingsRoute.About->7;else->selected.coerceAtLeast(0)}
    fun back(){
        when{
            l.settingsRoute!=null->{if(l.settingsRoute==SettingsRoute.About)selected=-1;l.closeSettingsRoute()}
            selected==8->selected=4
            selected>=0->selected=-1
            else->l.navigate(Page.Home)
        }
    }
    BackHandler { back() }
    if(wide||selected<0&&l.settingsRoute==null)Text("设置",style=MaterialTheme.typography.headlineLarge)
    Row(Modifier.fillMaxSize().padding(top=10.dp),horizontalArrangement=Arrangement.spacedBy(24.dp)){
        if(wide||selected<0&&l.settingsRoute==null)ScrollPane(Modifier.weight(.8f)){
            GroupedList { icons.forEachIndexed { n,icon->
                ChoiceRow(names[n],icon=icon,selected=wide&&(if(index==8)4 else index)==n){
                    selected=n;l.closeSettingsRoute()
                    if(n==7)l.openSettingsRoute(SettingsRoute.About)
                } }
            }
        }
        if(wide||selected>=0||l.settingsRoute!=null) key(index,l.settingsRoute) {
            ScrollPane(Modifier.weight(if(wide)1.3f else 1f)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    if(!wide||index==8||l.settingsRoute==SettingsRoute.Logs)IconButton({
                        if(index==7){l.closeSettingsRoute();selected=-1}else back()
                    }){Icon(Glyph.ArrowLeft,"返回")}
                    Text(l.settingsRoute?.title?:names[index],style=MaterialTheme.typography.headlineSmall)
                }
                if(l.settingsRoute==SettingsRoute.Logs){
                    LogsPage(logName=l.logName,logText=l.logText,crashReports=l.install.crashReports,
                        onLatest={l.loadLog("latest.log")},onProbe={l.loadLog("jvm-launch.log")},
                        onAffinity={l.loadLog("affinity.log")},onInputStartup={l.loadLog("input-startup.log")},
                        onGraphics={l.loadLog("graphics.log")},onCrash={l.loadLog(it.name,it)},
                        onLaunchG1=g1,onRunSmoke=l::runSmoke,smoke=l.smoke,smokeRunning=l.smokeRunning)
                }else when(index){
                    0->AppearancePanel()
                    1->AccountRoute(l)
                    3->{
                        ActionRow("触控键位","编辑全局或实例布局",Glyph.MousePointer2){l.openSettingsRoute(SettingsRoute.TouchControls)}
                        SettingSwitch("事件输入",l.eventInput,l::changeEventInput)
                        TouchOptions()
                    }
                    4->{
                        PerformancePanel(l)
                        SettingSwitch("性能采集",l.performanceCapture,l::changePerformanceCapture)
                        ActionRow("高级实验选项","线程亲和性与画面合成",Glyph.SlidersHorizontal){selected=8}
                    }
                    6->{
                        ActionRow("查看日志","启动、图形和崩溃报告",Glyph.FileText){l.openSettingsRoute(SettingsRoute.Logs)}
                        SettingsContent(l,index,downloads)
                    }
                    7->{Brand();AboutPage(l.install)}
                    8->{
                        TouchOptions(diagnostics = true)
                        SettingSwitch("线程亲和性优化",l.coreExperiment,l::changeCoreExperiment)
                        SettingSwitch("SurfaceView 合成",l.surfaceViewExperiment,l::changeSurfaceViewExperiment)
                        Text("实验选项在下次启动时生效。画面异常时请关闭独立合成层。")
                    }
                    else->SettingsContent(l,index,downloads)
                }
            }
        }
    }
}

@Composable
private fun PerformancePanel(l: LauncherState) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("zcl_perf", 0) }
    var profile by remember { mutableStateOf(prefs.getString("profile", "balanced") ?: "balanced") }
    val modes = listOf(
        Triple("balanced", "持久流畅", "目标 60 FPS · 根据温控记录调整下次启动画质"),
        Triple("fast", "极致性能", "优先帧率，耗电量和发热可能增加"),
        Triple("save", "省电模式", "目标 30 FPS · 适合长时间游玩"),
        Triple("custom", "自定义", "沿用游戏设置中的帧率、分辨率和视距")
    )
    fun select(id: String) {
        profile = id
        prefs.edit().putString("profile", id).apply()
    }
    Text("性能模式", style = MaterialTheme.typography.titleMedium)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        modes.forEachIndexed { index, (id, title, hint) ->
            val active = profile == id
            val edge = if (index == 0) 24.dp else 6.dp
            val bottom = if (index == modes.lastIndex) 24.dp else 6.dp
            ListItem(
                headlineContent = { Text(title, fontWeight = FontWeight.SemiBold) },
                supportingContent = { Text(hint) },
                leadingContent = { RadioButton(active, null) },
                colors = ListItemDefaults.colors(containerColor = if (active)
                    MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.clip(RoundedCornerShape(edge, edge, bottom, bottom))
                    .clickable { select(id) }
            )
        }
    }
    if (profile == "legacy") Text("已恢复原有启动策略。选择任一模式可重新启用。")
    else key(profile) {
        for ((id, title) in listOf("autoHeap" to "自动分配 Java 堆", "monitor" to "游戏内性能监视器",
            "gcLog" to "记录 GC 日志（诊断用）")) {
            var enabled by remember(id) { mutableStateOf(prefs.getBoolean(id, false)) }
            SettingSwitch(title, enabled) {
                enabled = it
                prefs.edit().putBoolean(id, it).apply()
            }
        }
        Text("自动分配会考虑当前可用内存。关闭后使用原有内存设置。更改在下次启动时生效。",
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = {
            prefs.edit().remove("autoHeap").remove("monitor").remove("gcLog").remove("g1").remove("workers").apply()
            select("legacy")
        }, modifier = Modifier.fillMaxWidth()) { Text("恢复原有性能策略") }
    }
    val instance = l.activeInstance
    if (instance != null) key(instance.id) {
        Text("整合包检查", style = MaterialTheme.typography.titleMedium)
        Text(instance.name + " · " + instance.versionId + " · " + instance.loaderKind)
        if (instance.loaderKind == "vanilla") Text("优化模组需要兼容的模组加载器。")
        else {
            val scope = rememberCoroutineScope()
            var checking by remember { mutableStateOf(false) }
            var result by remember { mutableStateOf("") }
            var matches by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
            var pending by remember { mutableStateOf<String?>(null) }
            Button(onClick = {
                checking = true
                matches = emptyList()
                result = ""
                scope.launch {
                    try {
                        val report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            ModAudit.inspect(instance.modsDir)
                        }
                        result = report.summary
                        for (slug in listOf("lithium", "ferrite-core", "modernfix")) {
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            val name = try {
                                com.zcl.client.download.ModrinthClient.compatibleName(slug, instance.versionId, instance.loaderKind)
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                result += "\n$slug · 请求失败"
                                continue
                            }
                            if (name == null) result += "\n$slug · 未找到匹配版本"
                            else if (slug.replace("-", "") in report.ids) result += "\n$slug · 已安装"
                            else matches = matches + (slug to name)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { result += "\n检查失败 · " + e.message }
                    finally { checking = false }
                }
            }, enabled = !checking && !l.modrinthRunning, modifier = Modifier.fillMaxWidth()) {
                Text(if (checking) "正在检查…" else "扫描本地模组并查询 Modrinth")
            }
            if (result.isNotBlank()) Text(result, style = MaterialTheme.typography.bodyMedium)
            matches.forEach { (id, version) ->
                ActionRow(id, version, Glyph.Download) { if (!l.modrinthRunning) pending = id }
            }
            if (l.modrinthMessage.isNotBlank()) Text(l.modrinthMessage)
            pending?.let { id ->
                AlertDialog(onDismissRequest = { pending = null }, title = { Text("安装 $id？") },
                    text = { Text("将为「" + instance.name + "」下载匹配的版本及必要依赖。版本匹配无法保证与整个整合包兼容。") },
                    confirmButton = { TextButton({ pending = null; l.installModrinth(id) },
                        enabled = !l.modrinthRunning && !checking) { Text("确认安装") } },
                    dismissButton = { TextButton({ pending = null }) { Text("取消") } })
            }
        }
    }
}
