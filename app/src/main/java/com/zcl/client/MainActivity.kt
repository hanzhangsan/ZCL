package com.zcl.client

import android.content.*
import android.os.*
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.util.UUID

/** Owns the task and the authenticated game session, never the HTML document. */
class MainActivity:ComponentActivity(){
    // No Compose root lives in this process to drive snapshotFlow notifications.
    private val applyPending = AtomicBoolean()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val applyChanges = Runnable {
        applyPending.set(false)
        Snapshot.sendApplyNotifications()
    }
    private val snapshotObserver = Snapshot.registerGlobalWriteObserver {
        if (applyPending.compareAndSet(false, true)) mainHandler.post(applyChanges)
    }

    private val launcher by lazy { ViewModelProvider(this)[LauncherState::class.java] }
    private val session by lazy { getSharedPreferences("zcl.session",0) }
    private var token=""
    private var ui:Messenger?=null
    private var observer:Job?=null
    private var opening=false
    private var starting=false
    private var delegated=false
    private var alive=false
    private var recoveryPending=false
    private var gameReady=false
    private var generation=0L
    private val pending=mutableSetOf<String>()
    private val completed=object:LinkedHashMap<String,String>(){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,String>?)=size>48
    }
    private val bridge by lazy { NativeCommands(this,launcher,{code,body->ui?.deliver(code,body)},{startGame(it)}) }
    private val game=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){ finishSession() }
    private fun send(action:String){
        sendBroadcast(Intent("com.zcl.client."+action).setPackage(packageName).putExtra("zclSession",token))
    }
    private val receiver=object:BroadcastReceiver(){
        override fun onReceive(context:Context,intent:Intent){
            if(token.isBlank()||intent.getStringExtra("zclSession")!=token)return
            recoveryPending=false
            alive=true
            if(intent.action=="com.zcl.client.GAME_READY"){
                if(!gameReady){
                    gameReady=true
                    observer?.cancel()
                    completed.clear()
                    bridge.shed()
                }
                val target=ui
                if(target==null||!target.binder.isBinderAlive)send("UI_RELEASED")
                else target.deliver(RELEASE)
            }
        }
    }
    private val inbox=Messenger(Handler(Looper.getMainLooper()){msg->
        if(msg.sendingUid!=Process.myUid())return@Handler true
        val peer=msg.replyTo?:return@Handler true
        if(msg.what==HELLO){
            if(gameReady){peer.deliver(RELEASE);return@Handler true}
            opening=false
            ui=peer
            val id=++generation
            val dead=IBinder.DeathRecipient {runOnUiThread {
                if(id==generation&&!isDestroyed){
                    ui=null
                    observer?.cancel()
                    if(gameReady&&token.isNotEmpty())send("UI_RELEASED")
                    else if(token.isBlank()&&!isFinishing&&hasWindowFocus())showUi()
                }
            }}
            try{peer.binder.linkToDeath(dead,0)}catch(_:RemoteException){dead.binderDied()}
        }else if(msg.what==COMMAND&&ui?.binder==peer.binder&&!gameReady){
            val raw=msg.data.getString("json").orEmpty()
            if(raw.length in 1..32768)runCatching { handle(JSONObject(raw),peer) }
        }
        true
    })
    private fun handle(request:JSONObject,peer:Messenger){
        val id=request.optString("id")
        if(id.isBlank()||id.length>120)return
        val action=request.getString("action")
        if(action=="ready"){
            completed.clear()
            peer.deliver(DATA,JSONObject().put("type","result").put("id",id).put("ok",true).toString())
            observer?.cancel()
            observer=lifecycleScope.launch {
                bridge.initialize()
                launch { bridge.watchCatalog() }
                snapshotFlow { if(!launcher.accountsLoaded)null else bridge.state().toString() }
                    .filterNotNull().conflate().collect { json->
                        if(ui?.binder==peer.binder){
                            var start=0
                            while(json.length-start>48000){
                                if(!peer.deliver(CHUNK,json.substring(start,start+48000)))return@collect
                                start+=48000
                            }
                            peer.deliver(DATA,json.substring(start))
                        }
                        delay(120)
                    }
            }
            return
        }
        val key=generation.toString()+":"+action+":"+id
        completed[key]?.let {peer.deliver(DATA,it);return}
        if(pending.size>=32||!pending.add(key))return
        lifecycleScope.launch {
            val result=JSONObject().put("type","result").put("id",id)
            try{
                val data=bridge.dispatch(action,request.optJSONObject("args")?:JSONObject())
                result.put("ok",true).put("data",data)
            }catch(e:Exception){
                if(e is CancellationException)throw e
                result.put("ok",false).put("error",e.message?.take(240)?:"操作失败")
            }finally{pending.remove(key)}
            val json=result.toString()
            if(json.length<4096)completed[key]=json
            peer.deliver(DATA,json)
        }
    }
    private suspend fun startGame(id:String){
        check(!starting&&token.isEmpty()){"游戏正在启动"}
        starting=true
        try{
            val intent=launcher.launchIntent(id)?:error(launcher.operationError.ifBlank{"请先完成实例安装"})
            val saved=Bundle().also{ launcher.saveGameRequest(it) }
            token=UUID.randomUUID().toString()
            check(withContext(Dispatchers.IO){session.edit().putString("token",token)
                .putString("root",saved.getString("zclGameRoot")).putString("session",saved.getString("zclGameSession")).commit()})
            intent.putExtra("zclSession",token)
            game.launch(intent)
            delegated=true
        }catch(e:Exception){
            finishSession(e)
            throw e
        }finally{starting=false}
    }
    private fun finishSession(error:Exception?=null){
        token=""
        gameReady=false
        delegated=false
        alive=false
        recoveryPending=false
        session.edit().clear().apply()
        launcher.onGameReturned(error)
        if(ui?.binder?.isBinderAlive!=true)showUi()
        else if(observer?.isActive!=true)ui?.deliver(RELEASE)
    }
    private fun showUi(){
        if(opening||isFinishing||isDestroyed||token.isNotEmpty()||ui?.binder?.isBinderAlive==true)return
        opening=true
        startActivity(Intent(this,WebLauncherActivity::class.java).apply {
            putExtras(Bundle().apply{putBinder("host",inbox.binder)})
        })
    }
    override fun onCreate(saved:Bundle?){
        super.onCreate(saved)
        androidx.core.content.ContextCompat.registerReceiver(this,receiver,IntentFilter().apply {
            addAction("com.zcl.client.GAME_READY");addAction("com.zcl.client.GAME_ALIVE")
        },androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        token=session.getString("token","").orEmpty()
        if(token.isEmpty()){launcher.restoreGameRequest(null);showUi();return}
        launcher.restoreGameRequest(Bundle().apply{
            putString("zclGameRoot",session.getString("root",null))
            putString("zclGameSession",session.getString("session",null))
        })
        delegated=true
        lifecycleScope.launch {
            val original=token
            repeat(6){
                if(token!=original||alive)return@launch
                send("GAME_QUERY")
                delay(500)
            }
            if(!alive&&token==original){
                if(hasWindowFocus()) finishSession() else recoveryPending=true
            }
        }
    }
    override fun onResume(){
        super.onResume()
        if(token.isEmpty())showUi()
        else if(delegated&&alive)send("GAME_QUERY")
    }
    override fun onWindowFocusChanged(focus:Boolean){
        super.onWindowFocusChanged(focus)
        if(!focus)return
        if(token.isEmpty())showUi()
        else if(recoveryPending){
            recoveryPending=false
            val original=token
            send("GAME_QUERY")
            lifecycleScope.launch {
                delay(1000)
                if(token==original&&!alive){
                    if(hasWindowFocus()) finishSession() else recoveryPending=true
                }
            }
        }
    }
    override fun onDestroy(){
        snapshotObserver.dispose()
        mainHandler.removeCallbacks(applyChanges)
        unregisterReceiver(receiver)
        generation++
        super.onDestroy()
    }
}
