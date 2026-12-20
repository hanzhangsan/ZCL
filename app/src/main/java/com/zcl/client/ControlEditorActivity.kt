package com.zcl.client

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewAssetLoader
import com.zcl.input.TouchLayout
import com.zcl.input.TouchLayout.Binding
import com.zcl.input.TouchLayout.BindingType
import com.zcl.input.TouchLayout.Button
import com.zcl.input.TouchLayout.Icon
import com.zcl.input.TouchLayout.IconType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** The preview owns canvas gestures. The two local web views own the toolbar and properties. */
class ControlEditorActivity : ComponentActivity() {
    private lateinit var root: FrameLayout
    private lateinit var preview: TouchLayoutPreview
    private lateinit var toolbar: WebView
    private lateinit var properties: WebView
    private var instance: Instance? = null
    private var own = false
    private var exists = false
    private var buttons = emptyList<Button>()
    private var baseline = emptyList<Button>()
    private var selected = emptySet<String>()
    private var undo = emptyList<List<Button>>()
    private var redo = emptyList<List<Button>>()
    private var multi = false
    private var trial = false
    private var busy = true
    private var grid = true
    private var center = true
    private var snap = true
    private var haptics = true
    private var advanced = false
    private var panelVisible = true
    private var builtins = emptyMap<String, android.graphics.Bitmap>()
    private var images = emptyMap<Icon, android.graphics.Bitmap>()
    private var imported = emptyMap<Icon, android.graphics.Bitmap>()
    private var pendingIconId: String? = null
    private var importSnapshot = emptyList<Button>()
    private var exportShare = false
    private val global get() = filesDir
    private val directory get() = if (own) instance?.rootDir ?: global else global
    private val prefs get() = getSharedPreferences("zcl.touch_editor", MODE_PRIVATE)
    private val loader by lazy {
        WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
    }

    private val changes = object : TouchLayoutPreview.Changes {
        override fun select(id: String?) {
            if (busy || trial) return
            selected = if (id == null) emptySet() else if (multi) {
                if (id in selected) selected - id else selected + id
            } else setOf(id)
            refresh()
        }
        override fun move(id: String, x: Float, y: Float) {
            val anchor = buttons.firstOrNull { it.id() == id } ?: return
            val group = if (id in selected) selected else setOf(id)
            val moving = buttons.filter { it.id() in group && !it.extra().locked() }
            if (moving.isEmpty()) return
            val dx = (x - anchor.x()).coerceIn(-moving.minOf { it.x() }, 1f - moving.maxOf { it.x() })
            val dy = (y - anchor.y()).coerceIn(-moving.minOf { it.y() }, 1f - moving.maxOf { it.y() })
            commit(buttons.map { if (it.id() in group && !it.extra().locked()) it.move(it.x()+dx, it.y()+dy) else it })
        }
        override fun resize(id: String, size: Float) { update(id) { it.resize(size) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(android.R.color.black)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        grid = prefs.getBoolean("grid", true)
        center = prefs.getBoolean("center_snap", true)
        snap = prefs.getBoolean("button_axis_snap", true)
        haptics = prefs.getBoolean("haptics", true)
        val id = intent.getStringExtra("instance")
        lifecycleScope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    val snapshot = InstanceStore(applicationContext).load()
                    val target = snapshot.instances.firstOrNull { it.id == id }
                    val local = target?.let { TouchLayoutStore.read(it.rootDir) }
                    val layout = local ?: TouchLayoutStore.resolve(global, null)
                    Triple(target, local, layout) to TouchButtonPainter.builtins(applicationContext)
                }
                instance = data.first.first
                own = instance != null
                exists = data.first.second != null
                buttons = data.first.third
                baseline = buttons
                builtins = data.second
                images = withContext(Dispatchers.IO) { TouchButtonPainter.images(buttons) }
                imported = images
                busy = false
                installEditor()
            } catch (e: Exception) {
                toast(e.message ?: "无法读取布局")
                finish()
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (advanced) { reloadEditor(); return }
                if (busy) return
                leave { finish() }
            }
        })
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
    private fun installEditor() {
        advanced = false
        root = FrameLayout(this)
        setContentView(root)
        preview = TouchLayoutPreview(this)
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        toolbar = webPanel("toolbar")
        root.addView(toolbar, FrameLayout.LayoutParams(-1, dp(58), Gravity.TOP))
        properties = webPanel("properties")
        root.addView(properties, FrameLayout.LayoutParams(dp(236), -1, Gravity.END).apply { topMargin = dp(58) })
        properties.visibility = if (panelVisible) View.VISIBLE else View.GONE
        refresh()
    }

    private fun webPanel(mode: String): WebView {
        val view = WebView(this)
        view.setBackgroundColor(0xff20282b.toInt())
        view.settings.javaScriptEnabled = true
        view.settings.allowFileAccess = false
        view.settings.allowContentAccess = false
        view.settings.blockNetworkLoads = false
        view.settings.javaScriptCanOpenWindowsAutomatically = false
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                return loader.shouldInterceptRequest(request.url)
                    ?: WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), "Blocked".byteInputStream())
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
            override fun onPageFinished(view: WebView, url: String) { if (!advanced) publish(view, mode) }
        }
        view.addJavascriptInterface(object {
            @JavascriptInterface fun send(raw: String) {
                if (raw.length > 4096) return
                runOnUiThread {
                    if (!advanced && !busy) try { command(JSONObject(raw)) }
                    catch (e: Exception) { toast(e.message ?: "操作失败"); refresh() }
                }
            }
        }, "editor")
        view.loadUrl("https://appassets.androidplatform.net/assets/launcher/editor.html?panel=" + mode)
        return view
    }

    private fun publish(view: WebView, mode: String) {
        val b = buttons.firstOrNull { it.id() in selected }
        val state = JSONObject().apply {
            put("panel", mode); put("selected", b?.id() ?: "")
            put("count", selected.size); put("size", b?.size()?.toDouble() ?: .1)
            put("x", b?.x()?.toDouble() ?: 0); put("y", b?.y()?.toDouble() ?: 0)
            put("minSize", TouchLayout.MIN_SIZE.toDouble()); put("maxSize", TouchLayout.MAX_SIZE.toDouble())
            put("binding", b?.let { TouchLayoutStore.bindingLabel(it.binding()) } ?: "")
            put("icon", b?.icon()?.value() ?: "")
            put("own", own); put("hasInstance", instance != null); put("exists", exists)
            put("dirty", buttons != baseline); put("undo", undo.isNotEmpty()); put("redo", redo.isNotEmpty())
            put("multi", multi); put("trial", trial); put("grid", grid); put("center", center)
            put("snap", snap); put("haptics", haptics); put("busy", busy); put("panelVisible", panelVisible)
        }
        view.evaluateJavascript("if(window.render) render(JSON.parse(" + JSONObject.quote(state.toString()) + "))", null)
    }

    private fun refresh() {
        if (advanced || !::preview.isInitialized) return
        preview.setEditorPreferences(grid, center, snap, haptics)
        preview.update(buttons, selected.firstOrNull(), builtins, images, !busy && !trial, changes, selected, multi, trial)
        publish(toolbar, "toolbar")
        publish(properties, "properties")
    }

    private fun commit(next: List<Button>) {
        if (next == buttons) return
        undo = (undo + listOf(buttons)).takeLast(60)
        redo = emptyList()
        buttons = next
        selected = selected.intersect(buttons.map { it.id() }.toSet())
        refresh()
    }
    private fun update(id: String, transform: (Button) -> Button) =
        commit(buttons.map { if (it.id() == id) transform(it) else it })

    private fun command(c: JSONObject) {
        val action = c.getString("action")
        val b = buttons.firstOrNull { it.id() in selected }
        when (action) {
            "panel" -> { panelVisible = !panelVisible; properties.visibility = if (panelVisible) View.VISIBLE else View.GONE; refresh() }
            "undo" -> if (undo.isNotEmpty()) {
                redo = redo + listOf(buttons); buttons = undo.last(); undo = undo.dropLast(1)
                selected = emptySet(); refresh()
            }
            "redo" -> if (redo.isNotEmpty()) {
                undo = undo + listOf(buttons); buttons = redo.last(); redo = redo.dropLast(1)
                selected = emptySet(); refresh()
            }
            "add" -> if (buttons.size < TouchLayout.MAX_BUTTONS) {
                val button = Button(UUID.randomUUID().toString(), Binding(BindingType.KEY, KeyEvent.KEYCODE_F),
                    Icon(IconType.TEXT, "F"), .5f, .5f, .11f)
                selected = setOf(button.id()); commit(buttons + button)
            }
            "delete" -> if (b != null) commit(buttons.filterNot { it.id() in selected })
            "duplicate" -> if (b != null && buttons.size + selected.size <= TouchLayout.MAX_BUTTONS) {
                val copies = buttons.filter { it.id() in selected }.map {
                    Button(UUID.randomUUID().toString(), it.binding(), it.icon(),
                        (it.x()+.03f).coerceAtMost(1f), (it.y()+.03f).coerceAtMost(1f), it.size()).withExtra(it.extra())
                }
                selected = copies.map { it.id() }.toSet(); commit(buttons + copies)
            }
            "sizePreview" -> if (b != null) preview.previewSize(b.id(), c.optDouble("value").toFloat().coerceIn(TouchLayout.MIN_SIZE, TouchLayout.MAX_SIZE))
            "size" -> if (b != null) {
                preview.previewSize(b.id(), null)
                update(b.id()) { it.resize(c.optDouble("value").toFloat().coerceIn(TouchLayout.MIN_SIZE, TouchLayout.MAX_SIZE)) }
            }
            "binding" -> if (b != null) bindingDialog(b)
            "icon" -> if (b != null) iconDialog(b)
            "text" -> if (b != null) textDialog(b)
            "image" -> if (b != null) { pendingIconId = b.id(); pickImage.launch(arrayOf("image/png", "image/jpeg", "image/webp")) }
            "resetButton" -> if (b != null) TouchLayoutStore.defaults().firstOrNull { it.id() == b.id() }?.let { update(b.id()) { _ -> it } }
            "save" -> save {}
            "scope" -> if (instance != null && own != c.optBoolean("value")) leave { loadScope(c.optBoolean("value")) }
            "presets" -> leave { presetDialog() }
            "reset" -> confirm("恢复默认布局？") { commit(TouchLayoutStore.defaults()); selected = emptySet(); refresh() }
            "inherit" -> if (own) confirm("删除实例独立布局并使用全局布局？") { inheritLayout() }
            "import" -> leave { pickLayout.launch(arrayOf("*/*")) }
            "export", "share" -> {
                exportShare = action == "share"; importSnapshot = buttons.toList()
                exportLayout.launch("layout.zcllayout")
            }
            "backup", "restore" -> maintenance(action == "restore")
            "advanced" -> leave { openAdvanced() }
            "back" -> leave { finish() }
            "multi", "trial", "grid", "center", "snap", "haptics" -> {
                val v = c.optBoolean("value")
                when (action) {
                    "multi" -> { multi = v; if (!v) selected = selected.take(1).toSet() }
                    "trial" -> { trial = v; selected = emptySet() }
                    "grid" -> { grid = v; prefs.edit().putBoolean("grid", v).apply() }
                    "center" -> { center = v; prefs.edit().putBoolean("center_snap", v).apply() }
                    "snap" -> { snap = v; prefs.edit().putBoolean("button_axis_snap", v).apply() }
                    "haptics" -> { haptics = v; prefs.edit().putBoolean("haptics", v).apply() }
                }
                refresh()
            }
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    private fun confirm(title: String, action: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setNegativeButton("取消", null)
            .setPositiveButton("确定") { _, _ -> action() }.show()
    }
    private fun leave(action: () -> Unit) {
        if (buttons == baseline) { action(); return }
        AlertDialog.Builder(this).setTitle("保存布局修改？")
            .setPositiveButton("保存") { _, _ -> save(action) }
            .setNegativeButton("放弃") { _, _ -> buttons = baseline; undo = emptyList(); redo = emptyList(); selected = emptySet(); refresh(); action() }
            .setNeutralButton("继续编辑", null).show()
    }
    private fun task(work: () -> Unit, done: () -> Unit) {
        if (busy) return
        busy = true; refresh()
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { work() }
                busy = false
                done()
            } catch (e: Exception) {
                busy = false
                toast(e.message ?: "操作失败")
            } finally { refresh() }
        }
    }
    private fun save(after: () -> Unit) {
        val target = directory
        val snapshot = buttons.toList()
        task({ TouchLayoutStore.save(target, snapshot) }) {
            baseline = snapshot
            if (own) exists = true
            toast("布局已保存"); after()
        }
    }
    private fun loadScope(local: Boolean) {
        if (local && instance == null) return
        var result = emptyList<Button>()
        var has = false
        var icons = emptyMap<Icon, android.graphics.Bitmap>()
        task({
            val ownLayout = if (local) TouchLayoutStore.read(instance?.rootDir) else null
            has = ownLayout != null
            result = ownLayout ?: TouchLayoutStore.resolve(global, null)
            icons = TouchButtonPainter.images(result)
        }) {
            own = local; exists = has; buttons = result; baseline = result; images = icons; imported = icons
            selected = emptySet(); undo = emptyList(); redo = emptyList()
        }
    }
    private fun inheritLayout() {
        val target = instance?.rootDir ?: return
        task({ TouchLayoutStore.remove(target) }) { loadScope(true) }
    }
    private fun presetDialog() {
        val presets = TouchLayoutStore.presets()
        AlertDialog.Builder(this).setTitle("布局预设").setItems(presets.map { it.name() }.toTypedArray()) { _, i ->
            selected = emptySet(); commit(presets[i].buttons())
        }.setNegativeButton("取消", null).show()
    }
    private fun bindingDialog(b: Button) {
        val keys = TouchLayoutStore.KEYS
        val mouse = listOf("左键", "中键", "右键")
        val labels = (mouse + keys.map { it.label() }).toTypedArray()
        AlertDialog.Builder(this).setTitle("选择键位").setItems(labels) { _, i ->
            update(b.id()) { it.bind(if (i < 3) Binding(BindingType.MOUSE, i + 1) else Binding(BindingType.KEY, keys[i-3].code())) }
        }.setNegativeButton("取消", null).show()
    }
    private fun iconDialog(b: Button) {
        val icons = TouchLayoutStore.BUILTINS
        AlertDialog.Builder(this).setTitle("内置图标").setItems(icons.toTypedArray()) { _, i ->
            update(b.id()) { it.style(Icon(IconType.BUILTIN, icons[i])) }
        }.setNegativeButton("取消", null).show()
    }
    private fun textDialog(b: Button) {
        val input = EditText(this)
        input.setText(if (b.icon().type() == IconType.TEXT) b.icon().value() else "")
        AlertDialog.Builder(this).setTitle("文字图标").setView(input).setNegativeButton("取消", null)
            .setPositiveButton("应用") { _, _ ->
                val s = input.text.toString().trim()
                if (s.isNotEmpty() && s.codePointCount(0, s.length) <= TouchLayout.MAX_LABEL && !s.any { it.isISOControl() })
                    update(b.id()) { it.style(Icon(IconType.TEXT, s)) }
                else toast("文字长度无效")
            }.show()
    }
    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = pendingIconId
        pendingIconId = null
        if (uri != null && id != null) {
            var icon: Icon? = null
            var bitmap: android.graphics.Bitmap? = null
            task({
                icon = TouchLayoutStore.importImage(contentResolver, uri)
                bitmap = icon?.let { TouchLayoutStore.decodeIcon(it) }
            }) {
                val i = icon ?: return@task
                bitmap?.let { imported = imported + (i to it); images = imported }
                update(id) { it.style(i) }
            }
        }
    }
    private val pickLayout = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            var next = emptyList<Button>()
            task({
                next = contentResolver.openInputStream(uri)?.use { TouchLayoutStore.importLayout(it) } ?: error("无法读取布局")
            }) {
                AlertDialog.Builder(this).setTitle("应用导入的布局？").setNegativeButton("取消", null)
                    .setPositiveButton("应用") { _, _ ->
                        selected = emptySet(); commit(next)
                        var icons = emptyMap<Icon, android.graphics.Bitmap>()
                        task({ icons = TouchButtonPainter.images(next) }) { images = icons; imported = icons }
                    }.show()
            }
        }
    }
    private val exportLayout = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            val snapshot = importSnapshot
            val share = exportShare
            task({
                contentResolver.openOutputStream(uri)?.use { TouchLayoutStore.exportLayout(it, snapshot) } ?: error("无法写入布局")
            }) {
                toast("布局已导出")
                if (share) startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/octet-stream")
                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "分享布局"))
            }
        }
    }
    private fun maintenance(restore: Boolean) {
        val dir = directory
        val action = {
            var ok = false
            task({ ok = if (restore) TouchLayoutStore.restoreV1(dir) else TouchLayoutStore.backupV1(dir) }) {
                toast(if (ok) "操作完成" else "没有可用的 V1 布局")
                if (restore && ok) loadScope(own)
            }
        }
        if (restore) leave { confirm("恢复 V1 备份？", action) } else action()
    }
    private fun openAdvanced() {
        advanced = true
        root.removeView(toolbar); root.removeView(properties)
        toolbar.destroy(); properties.destroy()
        val compose = ComposeView(this)
        compose.setContent { TouchLayoutEditor(instance) { reloadEditor() } }
        setContentView(compose)
    }
    private fun reloadEditor() {
        if (!advanced) return
        advanced = false
        installEditor()
        loadScope(own)
    }
}
