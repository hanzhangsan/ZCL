package com.zcl.client

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zcl.client.ui.OreBadge
import com.zcl.client.ui.OreButton
import com.zcl.client.ui.OreCard
import com.zcl.client.ui.OreColors
import com.zcl.client.ui.OreLabel
import com.zcl.client.ui.OreSectionTitle
import com.zcl.client.ui.OreStatRow
import com.zcl.client.ui.OreValue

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
    Row(verticalAlignment = Alignment.CenterVertically) {
        OreButton("← 返回", Modifier.width(120.dp)) { onBack() }
        Spacer(Modifier.width(14.dp))
        Text(instance.name, color = OreColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    }
    Spacer(Modifier.height(16.dp))
    OreCard(accent = OreColors.Green) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OreBadge(instance.loaderTitle)
            Spacer(Modifier.width(8.dp))
            OreBadge("MC ${instance.versionId}", OreColors.Yellow)
            Spacer(Modifier.width(8.dp))
            OreBadge(if (renderHeight == 0) "原生" else "${renderHeight}P")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (instance.isolated) "版本隔离已开启" else "与其他实例共享目录",
            color = OreColors.TextMuted,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(12.dp))
        OreButton(
            "启动此实例",
            Modifier.fillMaxWidth(),
            primary = true,
            enabled = state == null || state.runtimeReady,
        ) { onPlay() }
        if (state == null) {
            Spacer(Modifier.height(8.dp))
            OreLabel("切换为当前实例后，才能在这里看到实时的文件扫描结果。")
        }
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("运行时")
        Spacer(Modifier.height(10.dp))
        OreStatRow("游戏版本", "Minecraft ${instance.versionId}")
        OreStatRow("加载器", instance.loaderTitle)
        OreStatRow("JRE", jreDisplay(state?.jreVersion ?: "unknown"))
        OreStatRow("内存", "-Xmx${memoryMb}m")
        OreStatRow("渲染器", "Vulkan（系统驱动）")
        OreStatRow("分辨率", if (renderHeight == 0) "原生" else "${renderHeight}p")
        OreStatRow("实例目录", instance.rootDir.absolutePath, mono = true)
        OreStatRow("运行时目录", instance.runtimeDir.absolutePath, mono = true)
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("内容")
        Spacer(Modifier.height(8.dp))
        OreStatRow("客户端 jar", if (state?.clientJar == true) "已就绪" else "缺失")
        OreStatRow("依赖库", if (state == null) "未扫描" else "${state.libraryCount} 个 jar")
        OreStatRow("资源", if (state == null) "未扫描" else "${state.assetObjects} 个对象")
        OreStatRow("模组", if (state == null) "未扫描" else "${state.mods.size} 个文件")
        if (state != null && state.mods.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            state.mods.forEach { mod ->
                val disabled = mod.name.endsWith(".disabled")
                OreLabel("• ${mod.name.removeSuffix(".disabled")}${if (disabled) "（已禁用）" else ""}")
            }
        }
        Spacer(Modifier.height(10.dp))
        OreLabel(
            "隔离：${if (instance.isolated) "mods/config/saves/logs/options.txt 独立" else "共享目录"}" +
                "；libraries/assets/JRE 共享。",
        )
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("实例操作")
        Spacer(Modifier.height(8.dp))
        OreLabel("复制会保留模组、配置与存档；运行时文件仍共享。")
        Spacer(Modifier.height(10.dp))
        OreButton("复制此实例", Modifier.fillMaxWidth(), enabled = !instanceBusy) { onDuplicate() }
    }
    var confirmDelete by rememberSaveable(instance.id) { mutableStateOf(false) }
    Spacer(Modifier.height(14.dp))
    OreCard(accent = OreColors.Red) {
        OreSectionTitle("危险操作")
        Spacer(Modifier.height(8.dp))
        OreLabel("删除会移除此实例的模组、配置和存档。其它实例使用的运行时文件会保留。")
        Spacer(Modifier.height(10.dp))
        OreButton("删除此实例", Modifier.fillMaxWidth(), enabled = canDelete) { confirmDelete = true }
    }
    if (confirmDelete) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除 " + instance.name + "？") },
            text = { Text("此实例的存档、模组和配置将无法恢复。") },
            confirmButton = {
                OreButton("确认删除", enabled = canDelete) {
                    confirmDelete = false
                    onDelete()
                }
            },
            dismissButton = { OreButton("取消") { confirmDelete = false } },
        )
    }
}
