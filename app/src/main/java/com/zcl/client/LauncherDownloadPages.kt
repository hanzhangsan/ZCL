package com.zcl.client

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zcl.client.ui.ActionRow
import com.zcl.client.ui.GroupedList
import java.io.File

@Composable
internal fun ModsRoute(launcher:LauncherState) {
    ModsPage(launcher.install,launcher.instances,launcher.activeInstanceId,
        launcher::selectInstance,launcher::refresh,launcher::toggleMod,launcher::deleteMod)
}

private fun isBlockedMod(name:String):Boolean {
    val lower=name.lowercase()
    return listOf("iris","optifine","vulkanmod","embeddium","canvas","optifabric").any { lower.contains(it) }
}

@Composable
private fun ModsPage(state:InstallState,instances:List<Instance>,activeId:String,
    onSelectInstance:(String)->Unit,onRefresh:()->Unit,onToggle:(File)->Unit,onDelete:(File)->Unit) {
    var selected by rememberSaveable(activeId) { mutableStateOf("") }
    var deleting by remember { mutableStateOf<File?>(null) }
    Text("模组",style=MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(16.dp))
    Text("目标实例",style=MaterialTheme.typography.titleLarge)
    Spacer(Modifier.height(8.dp))
    FeatureFilter("实例",instances.firstOrNull { it.id==activeId }?.name?:"当前实例",
        instances.map { it.name }.distinct()) { name ->
        instances.firstOrNull { it.name==name }?.let { onSelectInstance(it.id) }
    }
    Spacer(Modifier.height(8.dp))
    Text(state.instanceName+" · "+(if(state.loaderKind=="vanilla") "原版" else state.loaderKind+" "+state.loaderVersion),
        color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
    Text(state.gameDir.absolutePath,color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("已安装",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
        IconButton(onRefresh) { Icon(Icons.Default.Refresh,"刷新") }
    }
    val blocked=state.mods.filter { isBlockedMod(it.name)&&!it.name.endsWith(".disabled") }
    if(blocked.isNotEmpty()) Text("冲突：${blocked.joinToString { it.name.removeSuffix(".disabled") }} 与 Sodium/Vulkan 不兼容，请在启动前禁用。",
        color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
    if(state.mods.isEmpty()) FeatureEmpty("尚未安装模组，请前往探索页搜索。")
    else GroupedList {
        state.mods.forEach { mod ->
            val disabled=mod.name.endsWith(".disabled")
            ActionRow(mod.name.removeSuffix(".disabled"),if(disabled) "已禁用" else humanBytes(state.modBytes[mod]?:0),
                Icons.Default.Extension) { selected=if(selected==mod.absolutePath) "" else mod.absolutePath }
            if(selected==mod.absolutePath) Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedButton({onToggle(mod)},Modifier.weight(1f),shape=RoundedCornerShape(12.dp)) { Text(if(disabled) "启用" else "禁用") }
                OutlinedButton({deleting=mod},Modifier.weight(1f),shape=RoundedCornerShape(12.dp)) {
                    Text("删除",color=MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("禁用 Sodium 后 Fabric Loader + API 仍会生效，并回退至原版 Vulkan 渲染器。",
        style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    deleting?.let { mod ->
        AlertDialog(onDismissRequest={deleting=null},title={Text("删除模组？")},text={Text(mod.name)},
            confirmButton={TextButton({deleting=null;onDelete(mod)}) { Text("删除",color=MaterialTheme.colorScheme.error) }},
            dismissButton={TextButton({deleting=null}) { Text("取消") }})
    }
}
