package com.zcl.client

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.ComponentName
import android.content.ServiceConnection
import android.content.res.Configuration
import android.net.Uri
import android.os.*
import android.view.*
import android.webkit.*
import android.webkit.WebViewClient
import android.os.Process
import android.os.Messenger
import android.widget.*
import androidx.webkit.*
import org.json.JSONObject
import java.io.ByteArrayInputStream

internal const val ORIGIN="https://appassets.androidplatform.net"
internal const val HELLO=1
internal const val COMMAND=2
internal const val DATA=3
internal const val RELEASE=4
internal const val EDIT=5
internal const val EXIT=6
internal const val EXPORT=7
internal const val CHUNK=8
internal const val OPEN_URI=9
internal fun Messenger.deliver(code:Int,payload:String="",callback:Messenger?=null):Boolean =
    try {
        send(Message.obtain(null,code).also {
            it.data=Bundle().apply { putString("json",payload) }
            it.replyTo=callback
        })
        true
    } catch (_:RemoteException){false}

// The activity in the default process is stopped behind :ui. A bound service
// lets Android account for the visible client's dependency on the logic process.
// The actual commands still require the session Messenger and the same UID.
class LauncherLogicService : android.app.Service() {
    private val lifetime = Binder()
    override fun onBind(intent: Intent): IBinder = lifetime
}

class WebLauncherActivity : Activity() {
    private var bound = false
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit
        override fun onServiceDisconnected(name: ComponentName) = Unit
    }
    private var page:WebView?=null
    private val packet=StringBuilder()
    private var channel:JavaScriptReplyProxy?=null
    private lateinit var host:Messenger
    private var exportText=""
    private var released=false
    private val events=Messenger(Handler(Looper.getMainLooper()){ msg->
        if(msg.sendingUid!=Process.myUid()) return@Handler true
        val body=msg.data.getString("json").orEmpty()
        when(msg.what){
            CHUNK->packet.append(body)
            DATA->{
                if(packet.isEmpty())channel?.postMessage(body)
                else {
                    channel?.postMessage(packet.append(body).toString())
                    packet.clear()
                    packet.trimToSize()
                }
            }
            RELEASE->{
                released=true
                teardown()
                finish()
                Handler(Looper.getMainLooper()).post { Process.killProcess(Process.myPid()) }
            }
            EDIT->startActivity(Intent(this,ControlEditorActivity::class.java).putExtra("instance",body))
            OPEN_URI->runCatching { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(body))) }
                .onFailure { Toast.makeText(this,"无法打开浏览器",Toast.LENGTH_LONG).show() }
            EXPORT->{
                exportText=body
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    type="text/plain";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,"ZCL.log")
                },8)
            }
        }
        true
    })
    private val lost=IBinder.DeathRecipient { runOnUiThread {
        if(!released&&!isFinishing) {
            startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
        }
    }}
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==8&&resultCode==RESULT_OK)data?.data?.let { uri->
            val copy=exportText
            Thread {
                val ok=runCatching { checkNotNull(contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(copy) } }.isSuccess
                runOnUiThread { Toast.makeText(this,if(ok)"已导出" else "导出失败",Toast.LENGTH_SHORT).show() }
            }.start()
        }
        exportText=""
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val binder=intent.extras?.getBinder("host")
        if(binder==null||!binder.isBinderAlive){lost.binderDied();return}
        host=Messenger(binder)
        try { binder.linkToDeath(lost,0) } catch(_:RemoteException){lost.binderDied();return}
        bound = bindService(Intent(this, LauncherLogicService::class.java), connection, BIND_AUTO_CREATE)
        host.deliver(HELLO,callback=events)
        runCatching { load() }.onFailure { failure() }
        // PhoneWindow requires an installed decor before accessing its insets controller.
        bars()
    }
    private fun bars(){
        val ctl=window.decorView.windowInsetsController?:return
        if(resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE){
            ctl.hide(WindowInsets.Type.systemBars())
            ctl.systemBarsBehavior=WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }else ctl.show(WindowInsets.Type.systemBars())
    }
    override fun onWindowFocusChanged(hasFocus:Boolean){
        super.onWindowFocusChanged(hasFocus)
        if(hasFocus)bars()
    }
    override fun onConfigurationChanged(newConfig:Configuration){super.onConfigurationChanged(newConfig);bars()}
    private fun failure(){
        teardown()
        setContentView(Button(this).apply {
            text="请启用或更新 Android System WebView，点此重试"
            setOnClickListener { recreate() }
        })
    }
    @SuppressLint("SetJavaScriptEnabled")
    private fun load(){
        check(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
        val assets=WebViewAssetLoader.Builder().addPathHandler("/launcher/",WebViewAssetLoader.AssetsPathHandler(this)).build()
        val web=WebView(this)
        page=web
        web.setBackgroundColor(android.graphics.Color.rgb(243,247,243))
        web.settings.apply {
            javaScriptEnabled=true;domStorageEnabled=true;allowFileAccess=false;allowContentAccess=false
            mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
        }
        web.webViewClient=object:WebViewClient(){
            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=true
            override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse {
                val u=request.url
                if(u.scheme=="https"&&u.authority=="appassets.androidplatform.net"&&u.path?.startsWith("/launcher/")==true&&u.path?.contains("..")==false){
                    val response=assets.shouldInterceptRequest(u.buildUpon().path("/launcher"+u.path).build())
                    if(response!=null){
                        response.responseHeaders=mapOf("Content-Security-Policy" to "default-src 'none'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; font-src 'self' data:; base-uri 'none'; form-action 'none'; frame-src 'none'")
                        return response
                    }
                }
                return WebResourceResponse("text/plain","UTF-8",403,"Blocked",emptyMap(),ByteArrayInputStream(ByteArray(0)))
            }
            override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean {failure();return true}
        }
        WebViewCompat.addWebMessageListener(web,"Zcl",setOf(ORIGIN)){_,message,source,main,reply->
            if(main&&source.toString().trimEnd('/')==ORIGIN&&message.type==WebMessageCompat.TYPE_STRING){
                val json=message.data.orEmpty()
                if(json.length in 1..32768){
                    channel=reply
                    host.deliver(COMMAND,json,events)
                }
            }
        }
        window.setDecorFitsSystemWindows(false)
        web.setOnApplyWindowInsetsListener { view,insets->
            val safe=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            view.setPadding(safe.left,safe.top,safe.right,safe.bottom)
            insets
        }
        setContentView(web)
        web.loadUrl("$ORIGIN/launcher/index.html")
    }
    @Deprecated("System navigation")
    override fun onBackPressed(){
        page?.evaluateJavascript("!!(window.zclBack && window.zclBack())"){if(it!="true")moveTaskToBack(true)}
            ?:finish()
    }
    private fun teardown(){
        channel=null
        page?.let { (it.parent as? ViewGroup)?.removeView(it);it.destroy() }
        page=null
    }
    override fun onDestroy(){
        if(::host.isInitialized) runCatching { host.binder.unlinkToDeath(lost,0) }
        teardown()
        if (bound) unbindService(connection)
        super.onDestroy()
    }
}
