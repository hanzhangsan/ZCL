package com.zcl.client

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.zcl.client.ui.OreButton
import com.zcl.client.ui.OreColors
import com.zcl.input.TouchLayout
import com.zcl.input.TouchLayout.Binding
import com.zcl.input.TouchLayout.BindingType
import com.zcl.input.TouchLayout.Button
import com.zcl.input.TouchLayout.Icon
import com.zcl.input.TouchLayout.IconType
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class EditorPanel { SAVE, CONTROLS }

private enum class EditorDialog { BINDING, ICON, TEXT }

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Full-screen WYSIWYG touch HUD editor. It follows the Bedrock interaction
 * model: the controls sit on the game-like canvas, a tap selects, a drag moves,
 * and the selected control exposes a size slider plus a corner resize handle.
 */
@Composable
internal fun TouchLayoutEditor(instance: Instance?, onBack: () -> Unit) {
    val localContext = LocalContext.current
    val context = localContext.applicationContext
    val scope = rememberCoroutineScope()
    val activity = localContext.findActivity()
    val global = context.filesDir
    // Bedrock customizes controls on a landscape HUD. Rotate only while this
    // editor is open, then restore the launcher's normal orientation policy.
    DisposableEffect(activity) {
        val previous = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            if (activity != null) {
                activity.requestedOrientation =
                    if (previous == null || previous == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
                        ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                    } else {
                        previous
                    }
            }
        }
    }
    val instanceDirectory = instance?.rootDir
    var editingInstance by remember(instanceDirectory) { mutableStateOf(false) }
    var overrideExists by remember(instanceDirectory) { mutableStateOf(false) }
    var baseline by remember { mutableStateOf<List<Button>>(emptyList()) }
    var buttons by remember { mutableStateOf<List<Button>>(emptyList()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var multiSelect by remember { mutableStateOf(false) }
    var undo by remember { mutableStateOf(listOf<List<Button>>()) }
    var redo by remember { mutableStateOf(listOf<List<Button>>()) }
    var instancePicker by remember { mutableStateOf<List<Instance>?>(null) }
    var presetPicker by remember { mutableStateOf(false) }
    var importPreview by remember { mutableStateOf<List<Button>?>(null) }
    var trial by remember { mutableStateOf(false) }
    var shareExport by remember { mutableStateOf(false) }
    fun commit(next: List<Button>) {
        if (next == buttons) return
        undo = (undo + listOf(buttons)).takeLast(60)
        redo = emptyList()
        buttons = next
    }
    fun selectOnly(id: String?) {
        selected = id
        selectedIds = if (id == null) emptySet() else setOf(id)
    }
    fun restoreHistory(next: List<Button>) {
        buttons = next
        val ids = next.map { it.id() }.toSet()
        selectedIds = selectedIds.intersect(ids)
        selected = selectedIds.firstOrNull()
    }
    var loadedScope by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var chooser by remember { mutableStateOf<EditorDialog?>(null) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var resetConfirm by remember { mutableStateOf(false) }
    var inheritConfirm by remember { mutableStateOf(false) }
    var openPanels by remember { mutableStateOf(emptyList<EditorPanel>()) }
    val preferences = remember(context) {
        context.getSharedPreferences("zcl.touch_editor", Context.MODE_PRIVATE)
    }
    var showGrid by remember(preferences) { mutableStateOf(preferences.getBoolean("grid", true)) }
    var snapToCenter by remember(preferences) { mutableStateOf(preferences.getBoolean("center_snap", true)) }
    var snapToButtons by remember(preferences) { mutableStateOf(preferences.getBoolean("button_axis_snap", true)) }
    var haptics by remember(preferences) { mutableStateOf(preferences.getBoolean("haptics", true)) }
    var importFor by remember { mutableStateOf<String?>(null) }

    val selectedButton = buttons.firstOrNull { it.id() == selected }
    val defaultSelected = selectedButton?.let { button ->
        TouchLayoutStore.defaults().firstOrNull { it.id() == button.id() }
    }
    val ready = loadedScope == editingInstance
    val changed = ready && buttons != baseline
    val builtins by produceState<Map<String, Bitmap>>(emptyMap(), context) {
        value = withContext(Dispatchers.IO) { TouchButtonPainter.builtins(context) }
    }
    val imageIcons = (importPreview ?: buttons).map { it.icon() }.filter { it.type() == IconType.IMAGE }.toSet()
    val imported by produceState<Map<Icon, Bitmap>>(emptyMap(), imageIcons) {
        value = withContext(Dispatchers.IO) {
            imageIcons.mapNotNull { icon -> TouchLayoutStore.decodeIcon(icon)?.let { icon to it } }.toMap()
        }
    }

    fun update(id: String, transform: (Button) -> Button) {
        commit(buttons.map { if (it.id() == id) transform(it) else it })
    }

    val previewView = remember { arrayOfNulls<TouchLayoutPreview>(1) }
    val previewChanges = remember {
        object : TouchLayoutPreview.Changes {
            override fun select(id: String?) {
                if (!busy && !trial) {
                    if (multiSelect && id != null) {
                        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                        selected = selectedIds.lastOrNull()
                    } else selectOnly(id)
                }
            }

            override fun move(id: String, x: Float, y: Float) {
                if (!busy && !trial) {
                    val anchor = buttons.firstOrNull { it.id() == id } ?: return
                    val group = if (id in selectedIds) selectedIds else setOf(id)
                    val moving = buttons.filter { it.id() in group && !it.extra().locked() }
                    if (moving.isEmpty()) return
                    val dx = (x - anchor.x()).coerceIn(-moving.minOf { it.x() }, 1f - moving.maxOf { it.x() })
                    val dy = (y - anchor.y()).coerceIn(-moving.minOf { it.y() }, 1f - moving.maxOf { it.y() })
                    commit(buttons.map { if (it.id() in group && !it.extra().locked()) it.move(it.x() + dx, it.y() + dy) else it })
                }
            }

            override fun resize(id: String, size: Float) {
                if (!busy) update(id) { it.resize(size) }
            }
        }
    }

    fun runTask(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                work()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                message = error.message ?: "无法完成操作"
            } finally {
                busy = false
            }
        }
    }

    fun save(after: () -> Unit = {}) {
        val destination = if (editingInstance) instanceDirectory ?: return else global
        val snapshot = buttons
        runTask {
            withContext(Dispatchers.IO) { TouchLayoutStore.save(destination, snapshot) }
            baseline = snapshot
            if (editingInstance) overrideExists = true
            message = "已保存，下次启动游戏时生效"
            after()
        }
    }

    fun navigate(action: () -> Unit) {
        if (busy) return
        if (changed) pending = action else action()
    }

    fun addButton() {
        if (busy || buttons.size >= TouchLayout.MAX_BUTTONS) return
        val button = Button(
            UUID.randomUUID().toString(),
            Binding(BindingType.KEY, KeyEvent.KEYCODE_F),
            Icon(IconType.TEXT, "F"),
            .5f, .5f, .11f,
        )
        commit(buttons + button)
        selectOnly(button.id())
    }

    fun resetSelected() {
        val current = selectedButton ?: return
        val original = TouchLayoutStore.defaults().firstOrNull { it.id() == current.id() } ?: return
        update(current.id()) { original }
    }

    fun resetAll() {
        commit(TouchLayoutStore.defaults())
        selectOnly(null)
    }

    LaunchedEffect(editingInstance, instanceDirectory) {
        selectOnly(null)
        undo = emptyList()
        redo = emptyList()
        chooser = null
        val (loaded, exists) = withContext(Dispatchers.IO) {
            val own = if (editingInstance) TouchLayoutStore.read(instanceDirectory) else null
            (own ?: TouchLayoutStore.resolve(global, null)) to (own != null)
        }
        baseline = loaded
        buttons = loaded
        overrideExists = exists
        loadedScope = editingInstance
    }

    val importLayout = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTask {
            importPreview = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { TouchLayoutStore.importLayout(it) }
                    ?: error("无法读取布局")
            }
            openPanels = emptyList()
        }
    }
    val exportLayout = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) runTask {
            val snapshot = buttons
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri)?.use { TouchLayoutStore.exportLayout(it, snapshot) }
                    ?: error("无法写入布局")
            }
            message = "布局已导出"
            if (shareExport) {
                shareExport = false
                val intent = Intent(Intent.ACTION_SEND).setType("application/octet-stream")
                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(Intent.createChooser(intent, "分享布局").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = importFor
        importFor = null
        if (uri != null && id != null) runTask {
            val icon = withContext(Dispatchers.IO) { TouchLayoutStore.importImage(context.contentResolver, uri) }
            update(id) { it.style(icon) }
        }
    }

    fun togglePanel(panel: EditorPanel) {
        openPanels = if (panel in openPanels) openPanels - panel else listOf(panel)
    }

    BackHandler {
        if (openPanels.isNotEmpty()) openPanels = openPanels.dropLast(1) else navigate(onBack)
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF0E1311))) {
        val widthForEachPanel = ((maxWidth - 112.dp) / 2).coerceAtLeast(0.dp)
        val panelWidth = (maxWidth * .28f).coerceIn(208.dp, 248.dp).coerceAtMost(widthForEachPanel)
        val phone = maxHeight < 520.dp
        val leftOpen = EditorPanel.SAVE in openPanels
        val rightOpen = EditorPanel.CONTROLS in openPanels
        val layoutDirection = LocalLayoutDirection.current
        val cutout = WindowInsets.displayCutout
        val density = LocalDensity.current
        val leftCutout = with(density) { cutout.getLeft(density, layoutDirection).toDp() }
        val rightCutout = with(density) { cutout.getRight(density, layoutDirection).toDp() }
        if (ready) {
            AndroidView(
                factory = { context -> TouchLayoutPreview(context).also { previewView[0] = it } },
                modifier = Modifier.matchParentSize(),
                update = { preview ->
                    preview.setEditorPreferences(showGrid, snapToCenter, snapToButtons, haptics)
                    preview.update(importPreview ?: buttons, selected, builtins, imported, !busy && !trial && importPreview == null, previewChanges, selectedIds, multiSelect, trial)
                },
            )
        } else {
            Text("正在读取布局…", Modifier.align(Alignment.Center), color = OreColors.TextMuted, fontSize = 12.sp)
        }

        if (leftOpen) {
            EditorSidePanel(
                "保存配置", if (phone) Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight * .52f) else Modifier.align(AbsoluteAlignment.CenterLeft).width(panelWidth).fillMaxHeight(),
                onClose = { togglePanel(EditorPanel.SAVE) },
            ) {
                if (message.isNotBlank()) {
                    Text(message, color = OreColors.TextMuted, fontSize = 12.sp)
                } else if (changed) {
                    Text("布局有未保存的修改", color = OreColors.TextMuted, fontSize = 12.sp)
                }
                PanelHeading("保存范围")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OreButton("全局默认", Modifier.weight(1f), !editingInstance, ready && !busy) {
                        if (editingInstance) navigate { editingInstance = false }
                    }
                    OreButton("当前实例", Modifier.weight(1f), editingInstance, ready && !busy && instance != null) {
                        if (!editingInstance) navigate { editingInstance = true }
                    }
                }
                if (editingInstance && instance != null) {
                    Text(instance.name, color = OreColors.Text)
                    Text(if (overrideExists) "独立布局" else "继承全局布局", color = OreColors.TextMuted, fontSize = 12.sp)
                }
                Spacer(Modifier.height(4.dp))
                PanelHeading("预设与文件")
                OreButton("选择预设", Modifier.fillMaxWidth(), enabled = ready && !busy) { presetPicker = true }
                OreButton("从其他实例复制", Modifier.fillMaxWidth(), enabled = ready && !busy) {
                    runTask {
                        val instances = withContext(Dispatchers.IO) { InstanceStore(context).load().instances }
                        instancePicker = instances.filter { it.rootDir != instanceDirectory }
                    }
                }
                OreButton("导入并预览", Modifier.fillMaxWidth(), enabled = ready && !busy) {
                    importLayout.launch(arrayOf("*/*"))
                }
                OreButton("导出布局", Modifier.fillMaxWidth(), enabled = ready && !busy) {
                    shareExport = false
                    exportLayout.launch("layout.zcllayout")
                }
                OreButton("导出并分享", Modifier.fillMaxWidth(), enabled = ready && !busy) {
                    shareExport = true
                    exportLayout.launch("layout.zcllayout")
                }
                OreButton("备份 V1", Modifier.fillMaxWidth(), enabled = ready && !busy) {
                    val directory = if (editingInstance) instanceDirectory ?: return@OreButton else global
                    runTask {
                        val ok = withContext(Dispatchers.IO) { TouchLayoutStore.backupV1(directory) }
                        message = if (ok) "V1 已备份" else "没有可备份的 V1 布局"
                    }
                }
                OreButton("恢复 V1 备份", Modifier.fillMaxWidth(), enabled = ready && !busy) {
                    val directory = if (editingInstance) instanceDirectory ?: return@OreButton else global
                    runTask {
                        val ok = withContext(Dispatchers.IO) { TouchLayoutStore.restoreV1(directory) }
                        if (ok) {
                            val restored = withContext(Dispatchers.IO) { TouchLayoutStore.resolve(global, if (editingInstance) directory else null) }
                            commit(restored)
                            selectOnly(null)
                        }
                        message = if (ok) "已恢复 V1 布局" else "没有 V1 备份"
                    }
                }
                PanelHeading("布局操作")
                OreButton(
                    if (editingInstance) "保存到当前实例" else "保存全局布局",
                    Modifier.fillMaxWidth(), primary = true,
                    enabled = ready && !busy && (changed || editingInstance && !overrideExists),
                ) { save() }
                OreButton(
                    "恢复默认", Modifier.fillMaxWidth(), enabled = ready && !busy && buttons != TouchLayoutStore.defaults(),
                ) { resetConfirm = true }
                if (editingInstance && overrideExists) {
                    OreButton("改用全局布局", Modifier.fillMaxWidth(), enabled = ready && !busy) {
                        inheritConfirm = true
                    }
                }
                OreButton("返回设置", Modifier.fillMaxWidth(), enabled = !busy) { navigate(onBack) }
            }
        }
        if (rightOpen) {
            EditorSidePanel(
                "空间与触控配置", if (phone) Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight * .52f) else Modifier.align(AbsoluteAlignment.CenterRight).width(panelWidth).fillMaxHeight(),
                onClose = { togglePanel(EditorPanel.CONTROLS) },
            ) {
                PanelHeading("编辑")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OreButton("撤销", Modifier.weight(1f), enabled = undo.isNotEmpty() && !busy) {
                        redo = redo + listOf(buttons)
                        val next = undo.last()
                        undo = undo.dropLast(1)
                        restoreHistory(next)
                    }
                    OreButton("重做", Modifier.weight(1f), enabled = redo.isNotEmpty() && !busy) {
                        undo = undo + listOf(buttons)
                        val next = redo.last()
                        redo = redo.dropLast(1)
                        restoreHistory(next)
                    }
                }
                EditorPreference("多选模式", multiSelect) { multiSelect = it }
                EditorPreference("试用", trial) { trial = it; if (it) selectOnly(null) }
                if (selectedIds.isNotEmpty()) {
                    Text("已选 ${selectedIds.size} 个", color = OreColors.TextMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OreButton("复制", Modifier.weight(1f), enabled = !busy && buttons.size + selectedIds.size <= TouchLayout.MAX_BUTTONS) {
                            val copies = buttons.filter { it.id() in selectedIds }.map {
                                Button(UUID.randomUUID().toString(), it.binding(), it.icon(),
                                    (it.x() + .03f).coerceAtMost(1f), (it.y() + .03f).coerceAtMost(1f), it.size()).withExtra(it.extra())
                            }
                            commit(buttons + copies)
                            selectedIds = copies.map { it.id() }.toSet()
                            selected = copies.lastOrNull()?.id()
                        }
                        OreButton("层级前移", Modifier.weight(1f), enabled = !busy) {
                            commit(buttons.filterNot { it.id() in selectedIds } + buttons.filter { it.id() in selectedIds })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OreButton("左对齐", Modifier.weight(1f), enabled = selectedIds.size > 1 && !busy) {
                            val x = buttons.filter { it.id() in selectedIds }.minOf { it.x() }
                            commit(buttons.map { if (it.id() in selectedIds && !it.extra().locked()) it.move(x, it.y()) else it })
                        }
                        OreButton("镜像", Modifier.weight(1f), enabled = !busy) {
                            commit(buttons.map { if (it.id() in selectedIds && !it.extra().locked()) it.move(1f - it.x(), it.y()) else it })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OreButton("水平等距", Modifier.weight(1f), enabled = selectedIds.size > 2 && !busy) {
                            val group = buttons.filter { it.id() in selectedIds }.sortedBy { it.x() }
                            val step = (group.last().x() - group.first().x()) / (group.size - 1)
                            val positions = group.mapIndexed { index, b -> b.id() to (group.first().x() + index * step) }.toMap()
                            commit(buttons.map { if (it.id() in positions && !it.extra().locked()) it.move(positions.getValue(it.id()), it.y()) else it })
                        }
                        OreButton("层级后移", Modifier.weight(1f), enabled = !busy) {
                            commit(buttons.filter { it.id() in selectedIds } + buttons.filterNot { it.id() in selectedIds })
                        }
                    }
                }
                PanelHeading("按键编辑")
                if (message.isNotBlank()) Text(message, color = OreColors.TextMuted, fontSize = 12.sp)
                EditorButtonControls(
                    selected = selectedButton,
                    canReset = defaultSelected != null,
                    enabled = ready && !busy,
                    canAdd = buttons.size < TouchLayout.MAX_BUTTONS,
                    onAdd = { addButton() },
                    onBinding = { chooser = EditorDialog.BINDING },
                    onIcon = { chooser = EditorDialog.ICON },
                    onImportIcon = {
                        selectedButton?.let { button ->
                            importFor = button.id()
                            pickImage.launch(arrayOf("image/png", "image/jpeg", "image/webp"))
                        }
                    },
                    onTextIcon = { chooser = EditorDialog.TEXT },
                    onPreviewSize = { id, size -> previewView[0]?.previewSize(id, size) },
                    onResize = { size -> selectedButton?.let { button -> update(button.id()) { it.resize(size) } } },
                    onReset = { resetSelected() },
                    onDeselect = { selectOnly(null) },
                    onDelete = {
                        selectedButton?.let { button ->
                            commit(buttons.filterNot { it.id() == button.id() })
                            selectOnly(null)
                        }
                    },
                )
                if (selectedButton != null && selectedIds.size == 1) {
                    AdvancedTouchProperties(selectedButton, ready && !busy) { next -> update(selectedButton.id()) { next } }
                }
                Spacer(Modifier.height(4.dp))
                PanelHeading("空间")
                EditorPreference("显示网格", showGrid) {
                    showGrid = it
                    preferences.edit().putBoolean("grid", it).apply()
                }
                EditorPreference("画布中轴吸附", snapToCenter) {
                    snapToCenter = it
                    preferences.edit().putBoolean("center_snap", it).apply()
                }
                EditorPreference("按键中轴吸附", snapToButtons) {
                    snapToButtons = it
                    preferences.edit().putBoolean("button_axis_snap", it).apply()
                }
                Spacer(Modifier.height(4.dp))
                PanelHeading("触控")
                EditorPreference("触感反馈", haptics) {
                    haptics = it
                    preferences.edit().putBoolean("haptics", it).apply()
                }
            }
        }

        PanelEdgeButton(
            if (leftOpen) "<" else ">", if (leftOpen) "收起保存配置" else "展开保存配置",
            if (phone) Modifier.align(Alignment.TopStart) else Modifier.align(AbsoluteAlignment.CenterLeft).absoluteOffset(x = if (leftOpen) panelWidth else leftCutout),
        ) { togglePanel(EditorPanel.SAVE) }
        PanelEdgeButton(
            if (rightOpen) ">" else "<", if (rightOpen) "收起空间与触控配置" else "展开空间与触控配置",
            if (phone) Modifier.align(Alignment.TopEnd) else Modifier.align(AbsoluteAlignment.CenterRight).absoluteOffset(x = if (rightOpen) -panelWidth else -rightCutout),
        ) { togglePanel(EditorPanel.CONTROLS) }
    }

    instancePicker?.let { instances ->
        AlertDialog(
            onDismissRequest = { instancePicker = null },
            title = { Text("从实例复制布局") },
            text = {
                if (instances.isEmpty()) Text("没有其他实例")
                else LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(instances, key = { it.id }) { source ->
                        TextButton(onClick = {
                            instancePicker = null
                            runTask {
                                val layout = withContext(Dispatchers.IO) {
                                    TouchLayoutStore.resolve(global, source.rootDir)
                                }
                                importPreview = layout
                                openPanels = emptyList()
                            }
                        }) { Text(source.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { instancePicker = null }) { Text("取消") } },
        )
    }
    if (presetPicker) {
        AlertDialog(onDismissRequest = { presetPicker = false }, title = { Text("选择布局预设") },
            text = {
                Column {
                    TouchLayoutStore.presets().forEach { preset ->
                        TextButton(onClick = {
                            commit(preset.buttons())
                            selectOnly(null)
                            presetPicker = false
                        }) { Text(preset.name()) }
                    }
                }
            }, confirmButton = { TextButton(onClick = { presetPicker = false }) { Text("取消") } })
    }
    if (importPreview != null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Row(Modifier.background(OreColors.Background).padding(8.dp)) {
                TextButton(onClick = { importPreview = null }) { Text("取消预览") }
                TextButton(onClick = {
                    importPreview?.let { commit(it) }
                    importPreview = null
                    selectOnly(null)
                }) { Text("应用导入") }
            }
        }
    }

    if (selectedButton != null) {
        val id = selectedButton.id()
        when (chooser) {
            EditorDialog.BINDING -> BindingPicker({ chooser = null }) { binding ->
                update(id) { it.bind(binding) }
                chooser = null
            }
            EditorDialog.ICON -> BuiltinPicker(builtins, { chooser = null }) { icon ->
                update(id) { it.style(Icon(IconType.BUILTIN, icon)) }
                chooser = null
            }
            EditorDialog.TEXT -> TextIconPicker(selectedButton.icon(), { chooser = null }) { label ->
                update(id) { it.style(Icon(IconType.TEXT, label)) }
                chooser = null
            }
            null -> Unit
        }
    }

    if (resetConfirm) {
        AlertDialog(
            onDismissRequest = { resetConfirm = false },
            title = { Text("恢复默认布局？") },
            text = { Text("所有按钮的位置、大小、键位和图标都会恢复为内置布局。") },
            confirmButton = {
                TextButton(onClick = {
                    resetConfirm = false
                    resetAll()
                }) { Text("恢复") }
            },
            dismissButton = { TextButton(onClick = { resetConfirm = false }) { Text("取消") } },
        )
    }

    if (inheritConfirm) {
        AlertDialog(
            onDismissRequest = { inheritConfirm = false },
            title = { Text("改用全局布局？") },
            text = { Text("当前实例的独立布局和未保存的修改会被清除。") },
            confirmButton = {
                TextButton(onClick = {
                    inheritConfirm = false
                    val directory = instanceDirectory ?: return@TextButton
                    runTask {
                        val inherited = withContext(Dispatchers.IO) {
                            TouchLayoutStore.remove(directory)
                            TouchLayoutStore.resolve(global, null)
                        }
                        buttons = inherited
                        undo = emptyList()
                        redo = emptyList()
                        selectedIds = emptySet()
                        baseline = inherited
                        selected = null
                        overrideExists = false
                        message = "当前实例使用全局布局"
                    }
                }) { Text("改用全局布局") }
            },
            dismissButton = { TextButton(onClick = { inheritConfirm = false }) { Text("取消") } },
        )
    }

    pending?.let { action ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("保存对触控布局的修改？") },
            text = { Text("离开前可以保存当前布局，或放弃本次修改。") },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    save(action)
                }) { Text("保存并继续") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { pending = null }) { Text("继续编辑") }
                    TextButton(onClick = {
                        pending = null
                        action()
                    }) { Text("放弃") }
                }
            },
        )
    }
}

@Composable
private fun EditorSidePanel(
    title: String,
    modifier: Modifier,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier
            .background(OreColors.Background, RoundedCornerShape(24.dp))
            .border(1.dp, OreColors.Border, RoundedCornerShape(24.dp))
            // Make the whole opaque surface a hit target, including gaps between controls.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent()
                }
            }
            .padding(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = OreColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            PanelEdgeButton("×", "关闭$title", Modifier, onClose)
        }
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { content() }
    }
}

@Composable
private fun PanelHeading(title: String) {
    Text(title, color = OreColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
}

@Composable
private fun PanelEdgeButton(glyph: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(40.dp, 48.dp)
            .background(OreColors.SurfaceRaised, RoundedCornerShape(24.dp))
            .semantics { contentDescription = label }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(glyph, color = OreColors.Text, fontWeight = FontWeight.Bold, fontSize = 21.sp) }
}

@Composable
private fun EditorPreference(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(OreColors.Surface, RoundedCornerShape(18.dp)).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = OreColors.Text, fontSize = 13.sp)
        Switch(value, onChange, modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun EditorButtonControls(
    selected: Button?,
    canReset: Boolean,
    enabled: Boolean,
    canAdd: Boolean,
    onAdd: () -> Unit,
    onBinding: () -> Unit,
    onIcon: () -> Unit,
    onImportIcon: () -> Unit,
    onTextIcon: () -> Unit,
    onPreviewSize: (String, Float?) -> Unit,
    onResize: (Float) -> Unit,
    onReset: () -> Unit,
    onDeselect: () -> Unit,
    onDelete: () -> Unit,
) {
    OreButton("新增按钮", Modifier.fillMaxWidth(), enabled = enabled && canAdd, onClick = onAdd)
    if (selected == null) {
        Text("点击画布上的按钮选中它。", color = OreColors.TextMuted, fontSize = 12.sp)
        return
    }
    val binding = TouchLayoutStore.bindingLabel(selected.binding())
    val title = if (selected.icon().type() == IconType.TEXT) selected.icon().value() else binding
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = OreColors.Text, fontWeight = FontWeight.SemiBold)
            if (title != binding) Text(binding, color = OreColors.TextMuted, fontSize = 12.sp)
            if (TouchLayoutStore.needsBackpackMod(selected)) {
                Text("需旅行者背包模组", color = OreColors.TextMuted, fontSize = 12.sp)
            }
        }
        TextButton(onClick = onDeselect, enabled = enabled) { Text("取消选中") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OreButton("设置键位", Modifier.weight(1f), enabled = enabled, onClick = onBinding)
        OreButton("内置图标", Modifier.weight(1f), enabled = enabled, onClick = onIcon)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OreButton("导入图片", Modifier.weight(1f), enabled = enabled, onClick = onImportIcon)
        OreButton("文字图标", Modifier.weight(1f), enabled = enabled, onClick = onTextIcon)
    }
    val id = selected.id()
    var size by remember(id, selected.size()) { mutableStateOf(selected.size()) }
    DisposableEffect(id) {
        onDispose { onPreviewSize(id, null) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("大小", color = OreColors.TextMuted, fontSize = 12.sp)
        Slider(
            value = size,
            onValueChange = {
                size = it
                onPreviewSize(id, it)
            },
            onValueChangeFinished = {
                onPreviewSize(id, null)
                onResize(size)
            },
            valueRange = TouchLayout.MIN_SIZE..TouchLayout.MAX_SIZE,
            enabled = enabled,
            modifier = Modifier.weight(1f),
        )
        Text(((size * 100).roundToInt()).toString() + "%", color = OreColors.TextMuted, fontSize = 12.sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OreButton("重置按钮", Modifier.weight(1f), enabled = enabled && canReset, onClick = onReset)
        OreButton("删除按钮", Modifier.weight(1f), enabled = enabled, onClick = onDelete)
    }
}

@Composable
private fun EditorRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
internal fun BindingPicker(onDismiss: () -> Unit, onSelect: (Binding) -> Unit) {
    var query by remember { mutableStateOf("") }
    val matches = TouchLayoutStore.KEYS.filter { it.matches(query) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择键位") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("搜索键盘键") })
                EditorRow {
                    for ((code, label) in listOf(1 to "左键", 2 to "中键", 3 to "右键")) {
                        OreButton(label) { onSelect(Binding(BindingType.MOUSE, code)) }
                    }
                }
                LazyColumn(Modifier.heightIn(max = 235.dp)) {
                    items(matches, key = { it.code() }) { key ->
                        Text(
                            key.label(),
                            modifier = Modifier.fillMaxWidth()
                                .clickable { onSelect(Binding(BindingType.KEY, key.code())) }.padding(12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private val iconLabels = listOf(
    "前进", "后退", "向左", "向右", "跳跃", "潜行", "攻击", "使用", "聊天",
    "关闭背包", "打开背包", "旅行者背包", "键盘",
)

@Composable
private fun BuiltinPicker(builtins: Map<String, Bitmap>, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择内置图标") },
        text = {
            LazyColumn(Modifier.heightIn(max = 300.dp)) {
                items(TouchLayoutStore.BUILTINS.zip(iconLabels)) { (key, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(key) }.padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        builtins[key]?.let { Image(it.asImageBitmap(), null, Modifier.size(34.dp)) }
                        Text(label)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun TextIconPicker(icon: Icon, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    var value by remember { mutableStateOf(if (icon.type() == IconType.TEXT) icon.value() else "") }
    val count = value.codePointCount(0, value.length)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("文字图标") },
        text = {
            OutlinedTextField(
                value,
                { candidate ->
                    if (candidate.codePointCount(0, candidate.length) <= TouchLayout.MAX_LABEL &&
                        !candidate.any { it.isISOControl() || it == '\u2028' || it == '\u2029' }
                    ) {
                        value = candidate
                    }
                },
                label = { Text("显示文字") },
                supportingText = { Text("$count / ${TouchLayout.MAX_LABEL}") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(enabled = value.isNotBlank(), onClick = { onSelect(value.trim()) }) { Text("应用") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
