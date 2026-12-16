package com.zcl.client

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zcl.client.download.DownloadProgress
import com.zcl.client.download.ModrinthHit
import com.zcl.client.ui.OreButton
import com.zcl.client.ui.OreCard
import com.zcl.client.ui.OreColors
import com.zcl.client.ui.OreDivider
import com.zcl.client.ui.OreLabel
import com.zcl.client.ui.OreProgressBar
import com.zcl.client.ui.OreSectionTitle
import com.zcl.client.ui.OreStatRow
import java.io.File

@Composable
internal fun ModsRoute(launcher: LauncherState) {
    ModsPage(
        state = launcher.install,
        instances = launcher.instances,
        activeId = launcher.activeInstanceId,
        onSelectInstance = launcher::selectInstance,
        onRefresh = launcher::refresh,
        onToggle = launcher::toggleMod,
        onDelete = launcher::deleteMod,
    )
}

private fun isBlockedMod(name: String): Boolean {
    val lower = name.lowercase()
    return lower.contains("iris") || lower.contains("optifine") || lower.contains("vulkanmod") ||
        lower.contains("embeddium") || lower.contains("canvas") || lower.contains("optifabric")
}

@Composable
private fun ModsPage(
    state: InstallState,
    instances: List<Instance>,
    activeId: String,
    onSelectInstance: (String) -> Unit,
    onRefresh: () -> Unit,
    onToggle: (File) -> Unit,
    onDelete: (File) -> Unit,
) {
    PageHeader("模组", "按实例查看、启用或禁用模组")
    OreCard(accent = OreColors.Green) {
        OreSectionTitle("目标实例")
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(instances) { _, instance ->
                OreButton(
                    if (instance.id == activeId) "${instance.name} *" else instance.name,
                    primary = instance.id == activeId,
                ) { onSelectInstance(instance.id) }
            }
        }
        Spacer(Modifier.height(8.dp))
        OreLabel(
            "${state.instanceName} · " +
                (if (state.loaderKind == "vanilla") "原版" else "${state.loaderKind} ${state.loaderVersion}") +
                " · ${state.gameDir.absolutePath}",
        )
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("已安装") { OreButton("刷新") { onRefresh() } }
        Spacer(Modifier.height(10.dp))
        if (state.mods.isEmpty()) {
            OreLabel("尚未安装模组，请前往探索页搜索。")
        } else {
            val blocked = state.mods.filter { isBlockedMod(it.name) }
            if (blocked.isNotEmpty()) {
                Text(
                    "冲突：${blocked.joinToString { it.name.removeSuffix(".disabled") }} — 与 Sodium/Vulkan 不兼容。请在启动前禁用。",
                    color = OreColors.Red,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(8.dp))
            }
            state.mods.forEach { mod ->
                val disabled = mod.name.endsWith(".disabled")
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.width(8.dp).height(8.dp)
                            .background(if (disabled) OreColors.TextMuted else OreColors.GreenBright, RoundedCornerShape(50))
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(mod.name.removeSuffix(".disabled"), color = OreColors.Text, fontSize = 13.sp)
                        OreLabel(if (disabled) "已禁用" else humanBytes(state.modBytes[mod] ?: 0))
                    }
                    OreButton(if (disabled) "启用" else "禁用", Modifier.width(96.dp)) {
                        onToggle(mod)
                    }
                    Spacer(Modifier.width(6.dp))
                    OreButton("删除", Modifier.width(68.dp)) { onDelete(mod) }
                }
                OreDivider()
            }
        }
        Spacer(Modifier.height(8.dp))
        OreLabel("禁用 Sodium 后 Fabric Loader + API 仍会生效，并回退至原版 Vulkan 渲染器。")
    }
}
