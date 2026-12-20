package com.zcl.client

import android.content.Context
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.*
import com.zcl.client.download.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import org.json.JSONArray
import org.json.JSONObject

private fun obj(vararg entries:Pair<String,Any?>)=JSONObject().apply { entries.forEach { put(it.first,it.second) } }
private fun array(items:Iterable<*>)=JSONArray().apply { items.forEach { put(it) } }
private val icons=listOf("Trees","Mountain","Flower","Box","Leaf","Sun")
private fun loader(key:String)=when(key.lowercase()){
    "原版","vanilla"->"vanilla"
    "fabric","forge","neoforge"->key.lowercase()
    else->error("不支持的加载器")
}
private fun label(kind:String)=when(kind.lowercase()){
    "fabric"->"Fabric";"forge"->"Forge";"neoforge"->"NeoForge";else->"原版"
}

internal class NativeCommands(
    private val ctx:Context, private val l:LauncherState,
    private val emit:(Int,String)->Unit,private val launch:suspend(String)->Unit
){
    private val store=ctx.applicationContext.visualStore
    private val nav=ctx.getSharedPreferences("launcher.navigation",0)
    private var prefs by mutableStateOf(emptyPreferences())
    private var revision by mutableIntStateOf(0)
    private var page by mutableIntStateOf(-1)
    private var preview:Pair<String,ModImporter.Manifest>?=null
    private var searchVersion by mutableStateOf("")
    private var searchLoader by mutableStateOf("")
    private val logs get()=listOf("latest.log","jvm-launch.log","graphics.log","input-startup.log","affinity.log")+l.install.crashReports.map { it.name }
    private fun pref(key:String)=prefs[stringPreferencesKey(key)].orEmpty()
    suspend fun initialize(){
        prefs=store.data.first()
        snapshotFlow { l.accountsLoaded }.first {it}
        if(page<0)page=when {
            pref("welcome")=="yes"&&l.activeAccount!=null->5
            pref("welcome")=="yes"->2
            else->0
        }
    }
    private suspend fun set(values:Map<String,String>){
        prefs=store.edit { data->values.forEach { (k,v)->data[stringPreferencesKey(k)]=v } }
    }
    private var readyIds by mutableStateOf(emptySet<String>())
    suspend fun watchCatalog(){
        snapshotFlow { Triple(l.instances,l.activeInstanceId,l.downloadRunning||l.modImportRunning) }.collectLatest { (games,current,_)->
            readyIds=withContext(Dispatchers.IO){
                games.filter { it.id!=current }.mapNotNull { g->
                    ensureActive()
                    try{ if(!g.installPending.exists()&&readInstallState(g).runtimeReady)g.id else null }
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){null}
                }.toSet()
            }
        }
    }
    fun shed(){
        preview=null
        readyIds=emptySet()
        l.suspendLauncherWork()
    }
    fun state():JSONObject{
        val jobs=JSONArray()
        fun job(id:String,name:String,running:Boolean,p:DownloadProgress?,error:String,done:Boolean=false){
            if(!running&&p==null&&error.isEmpty()&&!done)return
            val percent=if(!running&&error.isEmpty())100 else ((p?.fraction?:0f)*100).toInt().coerceIn(0,99)
            jobs.put(obj("id" to id,"name" to name,"instanceId" to l.transferInstanceId(),"p" to percent,
                "error" to error,"speed" to (humanBytes(p?.bytesPerSecond?:0L)+"/s"),
                "files" to (p?.let { "${it.doneFiles} / ${it.totalFiles}" }?:"")))
        }
        job("game","游戏安装",l.downloadRunning,l.downloadProgress,l.downloadError)
        job("cloud","网络导入",l.modImportRunning,l.modImportProgress,l.modImportError)
        job("project","Modrinth",l.modInstallRunning,l.projectProgress,l.projectError,l.projectResult.isNotBlank())
        val users=l.accounts.map { obj("id" to it.id,"name" to it.name,"ms" to it.online,
            "expired" to (it.online&&it.expiresAt in 1..System.currentTimeMillis())) }
        val games=l.instances.map { g->
            val current=l.install.instanceId==g.id
            val mods=if(current)l.install.mods.map {obj("name" to it.name.removeSuffix(".disabled"),"enabled" to !it.name.endsWith(".disabled"))} else emptyList()
            obj("id" to g.id,"name" to g.name,"version" to g.versionId,"loader" to label(g.loaderKind),
                "ready" to (if(current)l.install.runtimeReady else g.id in readyIds),"icon" to icons.getOrElse(l.instanceIcon(g.id)){"Trees"},
                "ram" to l.instanceMemory(g.id)/1024.0,"res" to l.instanceHeight(g.id),"mods" to array(mods))
        }
        val options=obj("ram" to l.memoryMb/1024.0,"res" to l.renderHeight,"eventInput" to l.eventInput,
            "performanceCapture" to l.performanceCapture,"coreExperiment" to l.coreExperiment,
            "surfaceViewExperiment" to l.surfaceViewExperiment,"modParallel" to l.modParallel)
        listOf("renderDistance","simulationDistance","maxFps","guiScale","graphicsPreset","enableVsync").forEach { k->
            l.install.options[k]?.let { v->options.put(k,v.toIntOrNull()?:v.toBooleanStrictOrNull()?:v) }
        }
        val advanced=AdvancedPreferences.read(ctx)
        advanced.keys().forEach { options.put(it,advanced.get(it)) }
        val projects=l.modrinthResults.map { obj("id" to it.projectId,"name" to it.title,"description" to it.description.take(500),
            "version" to searchVersion,"loader" to label(searchLoader),"icon" to "Blocks") }
        val color=pref("color").ifBlank{"397A4A"}
        val data=obj("step" to (if(l.activeAccount==null&&page>2)2 else page),"users" to array(users),
            "u" to l.accounts.indexOfFirst {it.id==l.activeAccountId}.coerceAtLeast(0),
            "games" to array(games),"g" to l.instances.indexOfFirst {it.id==l.activeInstanceId}.coerceAtLeast(0),
            "versions" to array(ClientLoader.versions),"jobs" to jobs,"projects" to array(projects),
            "logs" to array(logs),"settings" to options,"ram" to l.memoryMb/1024.0,"res" to l.renderHeight,
            "manifestUrl" to l.manifestUrl,"operationError" to l.operationError,
            "message" to l.maintenanceMessage,"searchMessage" to l.modrinthMessage,"socReport" to l.socReport,
            "color" to (if(color=="wallpaper")"wallpaper" else "#"+color),"resolvedColor" to (if(color=="wallpaper")"#%06X".format(ctx.getColor(android.R.color.system_accent1_600) and 0xffffff) else "#"+color),
            "dynamic" to (color=="wallpaper"),"recent" to array(pref("recent").split(",").filter{it.length==6}.map{"#"+it}),
            "layout" to (pref("layout").toIntOrNull()?:0),"mode" to (pref("mode").toIntOrNull()?:0),
            "auth" to obj("code" to l.deviceCode?.userCode.orEmpty(),"status" to l.authStatus,
                "url" to (l.deviceCode?.verificationUri?.toString()?:""),"running" to l.authRunning))
        nav.getString("snapshot",null)?.let { data.put("snapshot",JSONObject(it)) }
        return obj("type" to "state","revision" to revision,"data" to data)
    }

    suspend fun dispatch(action:String,a:JSONObject):Any {
        val id=a.optString("id")
        fun active()=check(id==l.activeInstanceId&&l.activeInstance!=null){"请先选用目标实例"}
        fun instance()=l.instances.firstOrNull{it.id==id}?:error("实例不存在")
        fun icon(o:JSONObject)=icons.indexOf(o.optString("icon")).coerceAtLeast(0)
        fun ram(v:Double)=(v*1024).toInt().also{require(it in 1024..8192)}
        fun res(v:Int)=v.also{require(it in listOf(0,720,900,1080))}
        fun color(v:String)=v.removePrefix("#").uppercase().also {require(it.matches(Regex("[A-F0-9]{6}")))}
        val result:Any=when(action){
            "step"->{
                val n=a.getInt("step")
                require(n in 0..5&&(n<3||l.activeAccount!=null)){"请先添加一个账户"}
                require(n!=5||page==4||pref("welcome")=="yes")
                if(n==5)set(mapOf("welcome" to "yes"))
                page=n;true
            }
            "appearance"->{
                val values=mutableMapOf<String,String>()
                for(k in listOf("mode","layout"))if(a.has(k))values[k]=a.getInt(k).also{require(it in 0..2)}.toString()
                if(a.has("color"))values["color"]=if(a.getString("color")=="wallpaper")"wallpaper" else color(a.getString("color"))
                a.optJSONArray("recent")?.let { arr->values["recent"]=(0 until minOf(6,arr.length())).joinToString(","){color(arr.getString(it))} }
                set(values)
            }
            "account.offline"->{
                check(!l.authRunning)
                val name=a.getString("name").trim()
                require(name.matches(Regex("[A-Za-z0-9_]{1,16}"))){"请输入 1–16 位字母、数字或下划线"}
                l.addOfflineAccount(name)
                snapshotFlow { l.authRunning }.first{!it}
                check(l.activeAccount?.name==name) { l.authStatus }
            }
            "account.microsoft"->l.signIn()
            "account.browser"->{
                val url=l.deviceCode?.verificationUri?.toString()?:error("请重新获取授权码")
                require(url.startsWith("https://"))
                emit(OPEN_URI,url)
            }
            "account.select","account.remove"->{
                require(l.accounts.any { it.id==id })
                if(action=="account.select")l.selectAccount(id) else l.removeAccount(id)
                true
            }
            "versions.list"->array(ClientLoader.versions)
            "game.create"->{
                require(l.activeAccount!=null)
                val name=a.getString("name").trim()
                require(name.length in 1..80)
                check(l.createAndDownload(name,a.getString("version"),loader(a.getString("loader")),icon(a))){"无法创建实例，请检查版本与当前任务"}
            }
            "game.install"->{active();l.startDownload()}
            "game.select"->{
                instance()
                if(l.activeInstanceId!=id){
                    check(!l.instanceBusy&&!l.downloadRunning&&!l.modInstallRunning&&!l.modImportRunning){"请从游戏库直接启动已安装的实例"}
                    l.selectInstance(id)
                    withTimeoutOrNull(10000){snapshotFlow{l.instanceBusy}.first{!it}}
                    check(l.activeInstanceId==id){l.operationError.ifBlank{"无法切换实例"}}
                }
                true
            }
            "game.duplicate"->l.duplicateInstance(instance().id)
            "game.remove"->l.deleteInstance(instance().id)
            "game.update"->{
                val g=instance()
                val patch=a.getJSONObject("patch")
                l.configureInstance(id,patch.optString("name",g.name).trim(),if(patch.has("icon"))icon(patch) else l.instanceIcon(id),
                    ram(patch.optDouble("ram",l.instanceMemory(id)/1024.0)),res(patch.optInt("res",l.instanceHeight(id))))
            }
            "game.launch"->{
                instance()
                val snap=a.optJSONObject("snapshot")?:JSONObject()
                val clean=JSONObject()
                for(k in listOf("page","sub","query","filter","scroll","draft"))if(snap.has(k))clean.put(k,snap.get(k))
                check(withContext(Dispatchers.IO){nav.edit().putString("snapshot",clean.toString()).commit()})
                launch(id)
            }
            "mod.remove","mod.toggle"->{
                active()
                val file=l.install.mods.firstOrNull{it.name.removeSuffix(".disabled")==a.getString("name")}?:error("模组不存在")
                if(action=="mod.remove")l.deleteMod(file) else l.toggleMod(file)
            }
            "mods.search"->{
                val version=a.optString("version").takeIf{it in ClientLoader.versions}?:l.activeInstance?.versionId?:"26.3"
                val kind=a.optString("loader").takeUnless{it.isBlank()||it.startsWith("全部")}?.let(::loader)
                    ?:l.activeInstance?.loaderKind?.takeUnless{it=="vanilla"}?:"fabric"
                check(!l.modrinthRunning){"请等待上一项任务完成"}
                searchVersion=version;searchLoader=kind
                l.searchModrinth(a.optString("query").trim().take(160).ifBlank{"fabric"},version,kind)
            }
            "mod.install"->{
                active()
                val g=instance()
                require(g.versionId==searchVersion&&g.loaderKind==searchLoader&&searchLoader!="vanilla"){"版本或加载器不兼容"}
                val project=a.getString("projectId")
                require(l.modrinthResults.any{it.projectId==project})
                l.installModrinth(project)
            }
            "import.preview"->{
                preview=null
                val url=ModImporter.manifestAddress(a.getString("url"))
                val m=withContext(Dispatchers.IO){ModImporter.read(url){}}
                require(m.game in ClientLoader.versions&&(m.loader!="vanilla"||m.entries.isEmpty())){"版本或加载器不兼容"}
                val target=l.cloudTarget(url,m)
                preview=url to m
                l.changeManifestUrl(url)
                obj("name" to m.name,"version" to m.game,"loader" to m.loader,"count" to m.entries.size,"target" to target)
            }
            "import"->{
                val (url,m)=preview?:error("请先预览清单")
                require(url==ModImporter.manifestAddress(a.getString("url")))
                check(!l.downloadRunning&&!l.instanceBusy&&!l.modImportRunning)
                l.importMods(url,m);preview=null;true
            }
            "downloads.retry"->when(id){
                "game"->l.retryInstall()
                "cloud"->l.importMods(l.lastCloudLink)
                "project"->l.retryProjectInstall()
                else->error("任务不存在")
            }
            "runtime.repair"->l.repairJre()
            "cache.clear"->l.clearDownloadCache()
            "diagnostics.run"->l.runSocDiagnostics()
            "controls.open"->emit(EDIT,l.activeInstanceId)
            "logs.read","logs.export"->{
                val name=a.getString("name")
                require(name in logs)
                l.loadLog(name,l.install.crashReports.find{it.name==name})
                val text=withTimeoutOrNull(3000){snapshotFlow{l.logText}.first{it.isNotEmpty()}}?.takeLast(60000).orEmpty()
                if(action=="logs.export")emit(EXPORT,text)
                obj("text" to text)
            }
            "settings.save"->{
                val k=a.getString("key")
                when(k){
                    "ram"->l.setMemory(ram(a.getDouble("value")))
                    "res"->l.changeRenderHeight(res(a.getInt("value")))
                    "eventInput"->l.changeEventInput(a.getBoolean("value"))
                    "performanceCapture"->l.changePerformanceCapture(a.getBoolean("value"))
                    "coreExperiment"->l.changeCoreExperiment(a.getBoolean("value"))
                    "surfaceViewExperiment"->l.changeSurfaceViewExperiment(a.getBoolean("value"))
                    "modParallel"->l.changeModParallel(a.getInt("value").coerceIn(1,128))
                    "enableVsync"->l.setOption(k,a.getBoolean("value").toString())
                    "graphicsPreset"->l.setOption(k,a.getString("value").also{require(it in listOf("fast","fancy","fabulous"))})
                    "renderDistance","simulationDistance","maxFps","guiScale"->{
                        val range=when(k){"guiScale"->0..4;"maxFps"->10..260;"simulationDistance"->5..32;else->2..32}
                        l.setOption(k,a.getInt("value").coerceIn(range).toString())
                    }
                    else->AdvancedPreferences.save(ctx,k,a.get("value"))
                }
            }
            else->error("不支持的操作")
        }
        revision++
        return if(result is Unit)true else result
    }
}
