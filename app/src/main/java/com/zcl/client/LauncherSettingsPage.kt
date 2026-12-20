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

import android.os.Build
import kotlin.math.roundToInt

internal fun graphicsPresetLabel(preset: String): String = when (preset) {
    "fast" -> "流畅"
    "fabulous" -> "极佳"
    "custom" -> "自定义"
    else -> "精细"
}


@Composable
private fun SettingRange(label:String,current:Int,lo:Int,hi:Int,step:Int=1,suffix:String="",commit:(Int)->Unit) {
    var n by rememberSaveable(current){mutableIntStateOf(current.coerceIn(lo,hi))}
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(label,Modifier.weight(1f))
            Text("$n$suffix",color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
        }
        Slider(n.toFloat(),{n=(lo+((it-lo)/step).roundToInt()*step).coerceIn(lo,hi)},
            valueRange=lo.toFloat()..hi.toFloat(),onValueChangeFinished={commit(n)})
    }
}

@Composable
internal fun SettingsContent(l:LauncherState,section:Int,downloads:()->Unit) {
    val state=l.install
    val opts=state.options
    when(section){
        2-> key(state.instanceName) {
            Surface(shape=RoundedCornerShape(24.dp),color=MaterialTheme.colorScheme.surfaceContainer){
                Column {
                    SettingRange("内存分配",l.memoryMb,1024,8192,256," MB",l::setMemory)
                    SettingRange("渲染距离",opts["renderDistance"]?.toIntOrNull()?:12,2,32,suffix=" 区块"){l.setOption("renderDistance",it.toString())}
                    SettingRange("模拟距离",opts["simulationDistance"]?.toIntOrNull()?:12,5,32,suffix=" 区块"){l.setOption("simulationDistance",it.toString())}
                    SettingRange("帧率上限",opts["maxFps"]?.toIntOrNull()?:120,10,260,10," FPS"){l.setOption("maxFps",it.toString())}
                    SettingRange("GUI 缩放（0 为自动）",opts["guiScale"]?.toIntOrNull()?:0,0,4){l.setOption("guiScale",it.toString())}
                }
            }
            val heights=listOf(0,720,900,1080)
            Text("渲染分辨率")
            SegmentedButtons(listOf("原生","720p","900p","1080p"),heights.indexOf(l.renderHeight)){l.changeRenderHeight(heights[it])}
            val presets=listOf("fast","fancy","fabulous")
            Text("图形预设")
            SegmentedButtons(presets.map(::graphicsPresetLabel),presets.indexOf(GameOptions.presetName(opts["graphicsPreset"]))){l.setOption("graphicsPreset",presets[it])}
            SettingSwitch("垂直同步",opts["enableVsync"]?.toBooleanStrictOrNull()?:true){l.setOption("enableVsync",it.toString())}
        }
        5->{
            GroupedList {
                ActionRow("修复 JRE","Java "+jreDisplay(state.jreVersion)+" · "+Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),Glyph.Wrench){l.repairJre()}
                ActionRow("下载与安装","查看下载任务",Glyph.Download,downloads)
            }
            Text("并行下载")
            val limits=listOf(16,32,64,96,128)
            SegmentedButtons(limits.map{it.toString()},limits.indexOf(l.modParallel)){l.changeModParallel(limits[it])}
            ActionRow("清理临时下载",icon=Glyph.Trash2){l.clearDownloadCache()}
            if(l.maintenanceMessage.isNotBlank())Text(l.maintenanceMessage)
        }
        6->{
            ActionRow(if(l.socRunning)"检测中…" else "设备诊断",Build.MODEL+" · Android "+Build.VERSION.RELEASE+" · "+Build.SUPPORTED_ABIS.joinToString(),Glyph.Cpu){if(!l.socRunning)l.runSocDiagnostics()}
            if(l.socReport.isNotBlank())ZclSurface { Text(l.socReport) }
            ZclSurface { Text("Java "+jreDisplay(state.jreVersion));Text(state.jreHome.absolutePath,style=MaterialTheme.typography.bodySmall) }
        }
    }
}
