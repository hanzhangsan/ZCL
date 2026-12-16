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
private fun SettingSwitch(label:String,value:Boolean,update:(Boolean)->Unit){
    ListItem(headlineContent={Text(label)},trailingContent={Switch(value,update)},
        modifier=Modifier.clip(RoundedCornerShape(20.dp)).clickable {update(!value)},
        colors=ListItemDefaults.colors(containerColor=MaterialTheme.colorScheme.surfaceContainer))
}

@Composable
internal fun PreferencesScreen(l:LauncherState,wide:Boolean,g1:()->Unit){
    val names=listOf("外观与布局","账户管理","游戏设置","操作与控制","性能设置","存储与维护","日志与诊断","关于","高级实验选项")
    val icons=listOf(Icons.Default.Palette,Icons.Default.AccountCircle,Icons.Default.SportsEsports,Icons.Default.TouchApp,
        Icons.Default.Speed,Icons.Default.Storage,Icons.Default.Description,Icons.Default.Info)
    var selected by rememberSaveable {mutableIntStateOf(-1)}
    val index=when(l.settingsRoute){SettingsRoute.Logs->6;SettingsRoute.About->7;else->selected.coerceAtLeast(0)}
    fun back(){
        when{
            l.settingsRoute!=null->l.closeSettingsRoute()
            selected==8->selected=4
            selected>=0->selected=-1
            else->l.navigate(Page.Home)
        }
    }
    BackHandler { back() }
    if(wide||selected<0&&l.settingsRoute==null)Text("设置",style=MaterialTheme.typography.headlineLarge)
    Row(Modifier.fillMaxSize().padding(top=10.dp),horizontalArrangement=Arrangement.spacedBy(16.dp)){
        if(wide||selected<0&&l.settingsRoute==null)ScrollPane(Modifier.weight(1f)){
            icons.forEachIndexed { n,icon->
                ActionRow(names[n],icon=icon){
                    selected=n;l.closeSettingsRoute()
                    if(n==7)l.openSettingsRoute(SettingsRoute.About)
                }
            }
        }
        if(wide||selected>=0||l.settingsRoute!=null) key(index,l.settingsRoute) {
            ScrollPane(Modifier.weight(if(wide)1.65f else 1f)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    if(!wide||index==8||l.settingsRoute==SettingsRoute.Logs)IconButton({
                        if(index==7){l.closeSettingsRoute();selected=-1}else back()
                    }){Icon(Icons.Default.ArrowBack,"返回")}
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
                        ActionRow("触控键位","编辑全局或实例布局",Icons.Default.TouchApp){l.openSettingsRoute(SettingsRoute.TouchControls)}
                        SettingSwitch("事件输入",l.eventInput,l::changeEventInput)
                    }
                    4->{
                        SettingSwitch("性能采集",l.performanceCapture,l::changePerformanceCapture)
                        ActionRow("高级实验选项","线程亲和性与画面合成",Icons.Default.Tune){selected=8}
                    }
                    6->{
                        ActionRow("查看日志","启动、图形和崩溃报告",Icons.Default.Description){l.openSettingsRoute(SettingsRoute.Logs)}
                        SettingsRoute(l,index)
                    }
                    7->{Brand();AboutPage(l.install)}
                    8->{
                        SettingSwitch("线程亲和性优化",l.coreExperiment,l::changeCoreExperiment)
                        SettingSwitch("SurfaceView 合成",l.surfaceViewExperiment,l::changeSurfaceViewExperiment)
                        Text("实验选项在下次启动时生效。画面异常时请关闭独立合成层。")
                    }
                    else->SettingsRoute(l,index)
                }
            }
        }
    }
}
