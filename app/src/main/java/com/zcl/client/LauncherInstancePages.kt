package com.zcl.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zcl.client.ui.ActionRow
import com.zcl.client.ui.GroupedList

@Composable
internal fun InstanceDetailPage(
    instance: Instance,
    state: InstallState?,
    renderHeight: Int,
    memoryMb: Int,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onDuplicate: () -> Unit,
    instanceBusy: Boolean,
    canDelete: Boolean,
    onDelete: () -> Unit,
) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.Default.ArrowBack, "返回") }
        Text(instance.name, style=MaterialTheme.typography.headlineSmall, fontWeight=FontWeight.Bold)
    }
    Spacer(Modifier.height(16.dp))
    val shape=RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface)
        .border(1.dp,MaterialTheme.colorScheme.outlineVariant,shape).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(instance.loaderTitle+" · Minecraft "+instance.versionId, style=MaterialTheme.typography.titleMedium)
        Text(if(instance.isolated) "版本隔离已开启" else "与其他实例共享目录", color=MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onPlay,Modifier.fillMaxWidth(),enabled=state==null||state.runtimeReady,shape=RoundedCornerShape(12.dp)) {
            Icon(Icons.Default.PlayArrow,null)
            Spacer(Modifier.width(8.dp))
            Text("启动此实例")
        }
        if(state==null) Text("切换为当前实例后可查看实时文件扫描结果。",style=MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(16.dp))
    Text("运行时",style=MaterialTheme.typography.titleLarge)
    Spacer(Modifier.height(8.dp))
    GroupedList {
        InstanceValue("游戏版本","Minecraft "+instance.versionId)
        InstanceValue("加载器",instance.loaderTitle)
        InstanceValue("JRE",jreDisplay(state?.jreVersion?:"unknown"))
        InstanceValue("内存","-Xmx${memoryMb}m")
        InstanceValue("渲染器","Vulkan（系统驱动）")
        InstanceValue("分辨率",if(renderHeight==0) "原生" else "${renderHeight}p")
        InstanceValue("实例目录",instance.rootDir.absolutePath)
        InstanceValue("运行时目录",instance.runtimeDir.absolutePath)
    }
    Spacer(Modifier.height(16.dp))
    Text("内容",style=MaterialTheme.typography.titleLarge)
    Spacer(Modifier.height(8.dp))
    GroupedList {
        InstanceValue("客户端 jar",if(state==null) "未扫描" else if(state.clientJar) "已就绪" else "缺失")
        InstanceValue("依赖库",if(state==null) "未扫描" else "${state.libraryCount} 个 jar")
        InstanceValue("资源",if(state==null) "未扫描" else "${state.assetObjects} 个对象")
        InstanceValue("模组",if(state==null) "未扫描" else "${state.mods.size} 个文件")
        state?.mods?.forEach { mod ->
            InstanceValue(mod.name.removeSuffix(".disabled"),if(mod.name.endsWith(".disabled")) "已禁用" else "已启用")
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("隔离：${if(instance.isolated) "mods/config/saves/logs/options.txt 独立" else "共享目录"}；libraries/assets/JRE 共享。",
        style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(16.dp))
    Text("实例操作",style=MaterialTheme.typography.titleLarge)
    Spacer(Modifier.height(8.dp))
    GroupedList {
        ActionRow("复制此实例","保留模组、配置与存档，运行时文件共享",Icons.Default.ContentCopy) { if(!instanceBusy) onDuplicate() }
    }
    var confirmDelete by rememberSaveable(instance.id) { mutableStateOf(false) }
    Spacer(Modifier.height(12.dp))
    OutlinedButton({confirmDelete=true},Modifier.fillMaxWidth(),enabled=canDelete,
        colors=ButtonDefaults.outlinedButtonColors(contentColor=MaterialTheme.colorScheme.error),shape=RoundedCornerShape(12.dp)) { Text("删除此实例") }
    if(confirmDelete) AlertDialog(
        onDismissRequest={confirmDelete=false},
        title={Text("删除 "+instance.name+"？")},
        text={Text("此实例的存档、模组和配置将无法恢复。")},
        confirmButton={TextButton({confirmDelete=false;onDelete()},enabled=canDelete) { Text("确认删除",color=MaterialTheme.colorScheme.error) }},
        dismissButton={TextButton({confirmDelete=false}) { Text("取消") }},
    )
}

@Composable
private fun InstanceValue(label:String,value:String) {
    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Text(label,Modifier.weight(.8f),color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
        Text(value,Modifier.weight(1.3f),style=MaterialTheme.typography.bodyMedium)
    }
    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
}
