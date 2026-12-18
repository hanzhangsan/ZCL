package com.zcl.client

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zcl.input.TouchLayout.Button as PadButton
import com.zcl.input.TouchLayout.Extra
import com.zcl.input.TouchLayout.Binding
import kotlin.math.roundToInt

internal fun touchBundle(context: Context) = Bundle().apply {
    context.getSharedPreferences("touch-v2", 0).all.forEach { (k, v) ->
        when (v) {
            is String -> putString(k, v)
            is Boolean -> putBoolean(k, v)
            is Float -> putFloat(k, v)
            else -> Unit
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, change)
    }
}

@Composable
private fun ValueRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
                     unit: String = "%", factor: Float = 100f, change: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f))
        Text((value * factor).roundToInt().toString() + unit, color = MaterialTheme.colorScheme.primary)
    }
    Slider(value, change, valueRange = range)
}

@Composable
private fun SelectRow(label: String, current: String, options: Map<String, String>, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilledTonalButton({ open = true }, Modifier.fillMaxWidth()) {
            Text(label + "  ·  " + (options[current] ?: current), Modifier.weight(1f))
            Text("▾")
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (value, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { select(value); open = false })
            }
        }
    }
}

@Composable
internal fun TouchOptions(diagnostics: Boolean = false) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("touch-v2", 0) }
    val sensor = remember(context) {
        context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    }
    @Composable fun slider(id: String, title: String, default: Float, range: ClosedFloatingPointRange<Float>) {
        var value by remember(id) { mutableFloatStateOf(prefs.getFloat(id, default)) }
        ValueRow(title, value, range) {
            value = it
            prefs.edit().putFloat(id, it).apply()
        }
    }
    @Composable fun toggle(id: String, title: String, default: Boolean = false) {
        var value by remember(id) { mutableStateOf(prefs.getBoolean(id, default)) }
        ToggleRow(title, value) {
            value = it
            prefs.edit().putBoolean(id, it).apply()
        }
    }
    if (diagnostics) {
        toggle("diag", "触控诊断浮层")
        Text("每秒汇总移动采样、触控分发 P95 与传感器频率。下次启动游戏生效。", style = MaterialTheme.typography.bodySmall)
        return
    }
    Text("视角与移动", style = MaterialTheme.typography.titleMedium)
    Text("设置在下次启动游戏时生效。", style = MaterialTheme.typography.bodySmall)
    slider("sx", "水平灵敏度", 1f, .1f..3f)
    slider("sy", "垂直灵敏度", 1f, .1f..3f)
    slider("start", "视角区左边界", .30f, 0f.. .8f)
    toggle("invert", "反转视角 Y 轴")
    toggle("smooth", "轻度平滑")
    toggle("accel", "滑动加速")
    slider("dead", "摇杆死区", .18f, .05f.. .45f)
    slider("sprint", "前推自动疾跑阈值", .88f, .55f..1f)
    toggle("drop", "长按快捷栏丢弃物品")
    Text("背包操作", style = MaterialTheme.typography.titleMedium)
    toggle("inventoryTools", "显示左键、右键与 Shift 切换按钮", true)
    toggle("holdRight", "可分堆物品长按改用右键")
    Text("关闭时沿用长按分堆。物品浏览器保留原有配方与用途手势。", style = MaterialTheme.typography.bodySmall)
    Text("陀螺仪", style = MaterialTheme.typography.titleMedium)
    if (sensor == null) Text("设备没有可用的陀螺仪。")
    else {
        var mode by remember { mutableStateOf(prefs.getString("gyro", "off") ?: "off") }
        SelectRow("启用方式", mode, mapOf("off" to "关闭", "always" to "游戏内始终开启",
            "touch" to "触摸转向时", "key" to "按住指定按钮")) {
            mode = it
            prefs.edit().putString("gyro", it).apply()
        }
        if (mode == "key") Text("请在布局编辑器中将一个按钮的行为设为陀螺仪。")
        if (mode != "off") {
            slider("gx", "水平增益", 1f, .1f..3f)
            slider("gy", "垂直增益", 1f, .1f..3f)
            toggle("invertX", "反转陀螺仪 X 轴")
            toggle("invertY", "反转陀螺仪 Y 轴")
            toggle("calibrate", "静止时自动校准", true)
            var noise by remember { mutableFloatStateOf(prefs.getFloat("noise", .012f)) }
            ValueRow("死区", noise, 0f.. .08f, " mrad/s", 1000f) {
                noise = it
                prefs.edit().putFloat("noise", it).apply()
            }
        }
    }
}

private fun Extra.edit(
    mode: String = mode(), chord: List<Binding> = chord(), hold: Binding? = hold(), twice: Binding? = twice(),
    ms: Int = holdMs(), look: Boolean = look(), haptic: Boolean = haptic(),
    aspect: Float = aspect(), hit: Float = hit(), opacity: Float = opacity(), pressed: Float = pressed(),
    scale: Float = iconScale(), shape: String = shape(), color: Int = color(),
    locked: Boolean = locked(), group: String = group()
) = Extra(mode, chord, hold, twice, ms, look, haptic, aspect, hit, opacity, pressed, scale, shape, color, locked, group)

@Composable
internal fun AdvancedTouchProperties(button: PadButton, enabled: Boolean, onChange: (PadButton) -> Unit) {
    var open by remember(button.id()) { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.fillMaxWidth(), enabled = enabled) { Text("行为与外观") }
    if (!open) return
    var e by remember(button.id()) { mutableStateOf(button.extra()) }
    var picker by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(if (e.color() == 0) "" else "%06X".format(e.color() and 0xffffff)) }
    val valid = color.isEmpty() || color.length == 6
    AlertDialog(onDismissRequest = { open = false }, title = { Text("行为与外观") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SelectRow("类型", e.mode(), mapOf("normal" to "按住", "toggle" to "开关", "stick" to "固定摇杆",
                    "dynamic" to "动态摇杆", "gyro" to "陀螺仪", "scroll" to "滚轮", "group" to "控件组开关")) {
                    e = e.edit(mode = it)
                }
                OutlinedTextField(e.group(), { if (it.length <= 16 && it.all { c -> c.isLetterOrDigit() || c == '_' || c == '-' }) e = e.edit(group = it) },
                    label = { Text("控件组名称") }, singleLine = true)
                if (e.mode() == "normal" || e.mode() == "toggle") {
                    Text("组合键按排列顺序按下，最后按主键。", style = MaterialTheme.typography.bodySmall)
                    e.chord().forEachIndexed { index, key ->
                        TextButton({ e = e.edit(chord = e.chord().filterIndexed { i, _ -> i != index }) }) {
                            Text("移除 " + TouchLayoutStore.bindingLabel(key))
                        }
                    }
                    if (e.chord().size < 3) TextButton({ picker = "chord" }) { Text("添加组合键") }
                    if (e.mode() == "normal") {
                        for ((id, title) in listOf("hold" to "长按", "twice" to "双击")) {
                            val binding = if (id == "hold") e.hold() else e.twice()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton({ picker = id }, Modifier.weight(1f)) {
                                    Text(title + " · " + (binding?.let { TouchLayoutStore.bindingLabel(it) } ?: "未设置"))
                                }
                                if (binding != null) TextButton({ e = if (id == "hold") e.edit(hold = null) else e.edit(twice = null) }) { Text("清除") }
                            }
                        }
                        if (e.hold() != null) ValueRow("长按阈值", e.holdMs().toFloat(), 150f..1200f, " ms", 1f) {
                            e = e.edit(ms = it.roundToInt())
                        }
                        ToggleRow("按住滑动转向", e.look()) { e = e.edit(look = it) }
                    }
                }
                ToggleRow("触觉反馈", e.haptic()) { e = e.edit(haptic = it) }
                ToggleRow("锁定位置", e.locked()) { e = e.edit(locked = it) }
                HorizontalDivider()
                SelectRow("形状", e.shape(), mapOf("circle" to "椭圆", "round" to "圆角矩形", "square" to "矩形")) {
                    e = e.edit(shape = it)
                }
                OutlinedTextField(color, { raw ->
                    val value = raw.removePrefix("#")
                    if (value.length <= 6 && value.all { it.digitToIntOrNull(16) != null }) color = value
                }, singleLine = true, label = { Text("背景 HEX · 留空用默认色") }, isError = !valid)
                ValueRow("宽高比", e.aspect(), .5f..3f) { e = e.edit(aspect = it) }
                ValueRow("触摸范围", e.hit(), .6f..2f) { e = e.edit(hit = it) }
                ValueRow("常态可见度", e.opacity(), 0f..1f) { e = e.edit(opacity = it) }
                ValueRow("按下可见度", e.pressed(), 0f..1f) { e = e.edit(pressed = it) }
                ValueRow("图标尺寸", e.iconScale(), .5f..1.5f) { e = e.edit(scale = it) }
            }
        }, confirmButton = {
            TextButton({
                val tint = if (color.isEmpty()) 0 else color.toInt(16) or 0xff000000.toInt()
                onChange(button.withExtra(e.edit(color = tint)))
                open = false
            }, enabled = valid && (e.mode() != "group" || e.group().isNotBlank())) { Text("应用") }
        }, dismissButton = { TextButton({ open = false }) { Text("取消") } })
    if (picker.isNotEmpty()) BindingPicker({ picker = "" }) { key ->
        e = when (picker) {
            "hold" -> e.edit(hold = key)
            "twice" -> e.edit(twice = key)
            else -> if (key == button.binding() || key in e.chord()) e else e.edit(chord = e.chord() + key)
        }
        picker = ""
    }
}
