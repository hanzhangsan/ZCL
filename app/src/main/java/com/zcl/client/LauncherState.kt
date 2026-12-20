package com.zcl.client

import android.app.Application
import com.zcl.client.download.ClientLoader
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zcl.client.auth.Account
import com.zcl.client.auth.AccountStore
import com.zcl.client.auth.MicrosoftAuth
import com.zcl.client.download.DownloadProgress
import com.zcl.client.download.DownloadSupport
import com.zcl.client.download.ModImporter
import com.zcl.client.download.ModrinthClient
import com.zcl.client.download.ModrinthHit
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import org.json.JSONObject
import org.json.JSONArray
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class LauncherState(private val app: Application) : AndroidViewModel(app) {
    private val settings = app.getSharedPreferences("zcl.settings", Context.MODE_PRIVATE)
    private val files = LauncherFiles(app)
    private val accountStore = AccountStore(app)
    private val instanceStore = InstanceStore(app)
    private val operations = LauncherOperations()
    private val launches = GameLaunchCoordinator(app, settings, operations)
    private val installs = LauncherInstallCoordinator(app, files, operations)
    private var scan: Job? = null
    private var logJob: Job? = null
    var launchPending by mutableStateOf(false)
        private set
    private val gameRunning get() = pendingGame != null
    private var pendingGame by mutableStateOf<Pair<File, String>?>(null)
    var modInstallRunning by mutableStateOf(false)
        private set
    var projectProgress by mutableStateOf<DownloadProgress?>(null)
        private set
    var projectError by mutableStateOf("")
        private set
    var projectResult by mutableStateOf("")
        private set
    private var retryProject: (() -> Unit)? = null
    fun retryProjectInstall() { retryProject?.invoke() }
    var accountsLoaded by mutableStateOf(false)
        private set
    private var catalogLoading by mutableStateOf(true)
    private var mutatingInstance by mutableStateOf(false)
    private var deletingInstance by mutableStateOf(false)
    private var maintenanceRunning by mutableStateOf(false)
    val instanceBusy: Boolean get() = catalogLoading || mutatingInstance || deletingInstance || maintenanceRunning
    private var optionsRevision = 0L
    private val thermal = app.getSystemService(PowerManager::class.java)
    private val thermalListener = PowerManager.OnThermalStatusChangedListener {
        if (it >= PowerManager.THERMAL_STATUS_SEVERE && DownloadSupport.placeChecksumWorkers) {
            DownloadSupport.placeChecksumWorkers = false
            restoreChecksumWorkersForThermal()
        }
    }

    override fun onCleared() {
        thermal?.removeThermalStatusListener(thermalListener)
    }

    var page by mutableStateOf(Page.Home)
        private set
    var instanceDetailId by mutableStateOf<String?>(null)
        private set
    var settingsRoute by mutableStateOf<SettingsRoute?>(null)
        private set
    var instances by mutableStateOf<List<Instance>>(emptyList())
        private set
    var activeInstanceId by mutableStateOf("")
        private set
    var install by mutableStateOf(defaultInstallState(null, app.filesDir))
        private set
    val activeInstance: Instance?
        get() = instances.firstOrNull { it.id == activeInstanceId } ?: instances.firstOrNull()
    val instanceDetail: Instance?
        get() = instanceDetailId?.let { id -> instances.firstOrNull { it.id == id } }
    var accounts by mutableStateOf<List<Account>>(emptyList())
        private set
    var activeAccountId by mutableStateOf("")
        private set
    val activeAccount: Account?
        get() = accounts.firstOrNull { it.id == activeAccountId } ?: accounts.firstOrNull()
    var authStatus by mutableStateOf("")
        private set
    var authRunning by mutableStateOf(false)
        private set
    var deviceCode by mutableStateOf<MicrosoftAuth.DeviceCode?>(null)
        private set
    var downloadRunning by mutableStateOf(false)
        private set
    var downloadProgress by mutableStateOf<DownloadProgress?>(null)
        private set
    var downloadError by mutableStateOf("")
        private set
    var modImportRunning by mutableStateOf(false)
        private set
    var modImportProgress by mutableStateOf<DownloadProgress?>(null)
        private set
    var modImportError by mutableStateOf("")
        private set
    var modImportMessage by mutableStateOf("")
        private set
    var renderHeight by mutableStateOf(settings.getInt("render_height", 0))
        private set
    var memoryMb by mutableStateOf(settings.getInt("xmx_mb", 3072).coerceIn(1024, 8192))
        private set
    var modParallel by mutableStateOf(settings.getInt("mod_parallel", ModImporter.DEFAULT_PARALLEL).coerceIn(1, 128))
        private set
    var eventInput by mutableStateOf(settings.getBoolean("event_input", false))
        private set
    var performanceCapture by mutableStateOf(settings.getBoolean("performance_capture", false))
        private set
    var surfaceViewExperiment by mutableStateOf(settings.getBoolean("surface_view_experiment", false))
        private set
    var coreExperiment by mutableStateOf(settings.getBoolean("core_experiment", false))
        private set
    var logName by mutableStateOf("latest.log")
        private set
    var logText by mutableStateOf("")
        private set
    var smoke by mutableStateOf("未运行")
        private set
    var smokeRunning by mutableStateOf(false)
        private set
    var operationError by mutableStateOf("")
        private set
    var modrinthResults by mutableStateOf<List<ModrinthHit>>(emptyList())
        private set
    var modrinthRunning by mutableStateOf(false)
        private set
    var modrinthMessage by mutableStateOf("")
        private set
    private var modSearchJob: Job? = null
    var manifestUrl by mutableStateOf(
        settings.getString("cloud_manifest_url", null)
            ?: settings.getString("manifest_url", null).orEmpty().takeUnless {
                it in setOf("http://134.175.186.87/zcl/mods.json", "http://134.175.186.87:66/zcl/mods.json")
            }.orEmpty(),
    )
        private set
    var socReport by mutableStateOf("")
        private set
    var socRunning by mutableStateOf(false)
        private set
    var maintenanceMessage by mutableStateOf("")
        private set

    init {
        thermal?.addThermalStatusListener(thermalListener)
        viewModelScope.launch {
            try {
                publishInstances(withContext(Dispatchers.IO) {
                    val snapshot = instanceStore.load()
                    val prefs = app.getSharedPreferences("touch-v2", 0)
                    if (!prefs.getBoolean("catalogUpgraded", false)) {
                        TouchLayoutStore.read(app.filesDir)
                        snapshot.instances.forEach { TouchLayoutStore.read(it.rootDir) }
                        // read() will retry on access if a backup was unavailable.
                        prefs.edit().putBoolean("catalogUpgraded", true).apply()
                    }
                    snapshot
                })
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                operationError = "读取实例失败：${error.message}"
            } finally {
                catalogLoading = false
            }
            try {
                val saved = withContext(Dispatchers.IO) { accountStore.load() }
                if (!authRunning && authStatus.isEmpty()) {
                    accounts = saved.accounts
                    activeAccountId = saved.activeId
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                authStatus = error.message ?: "读取账户失败"
            } finally { accountsLoaded = true }
            try {
                withContext(Dispatchers.IO) { files.ensureJre() }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                operationError = "JRE：${error.message}"
            } finally {
                refresh()
                resumeSavedTransfer()
            }
        }
    }

    /** Every primary-tab tap returns to that tab's root, even when it is current. */
    fun dismissError(){ operationError="" }

    fun navigate(destination: Page) {
        instanceDetailId = null
        settingsRoute = null
        page = destination
    }

    fun openInstanceDetail(id: String) {
        page = Page.Instances
        settingsRoute = null
        instanceDetailId = id
    }

    fun closeInstanceDetail() {
        instanceDetailId = null
    }

    private fun publishInstances(snapshot: InstanceSnapshot) {
        instances = snapshot.instances
        activeInstanceId = snapshot.activeInstanceId
    }

    private fun resetModSearch() {
        modSearchJob?.cancel()
        modrinthRunning = false
        modrinthResults = emptyList()
        modrinthMessage = ""
    }

    fun selectInstance(id: String) {
        selectInstanceThen(id) {}
    }

    fun selectInstanceThen(id: String, done: () -> Unit) {
        if (instances.none { it.id == id }) return
        if (id == activeInstanceId) {
            done()
            return
        }
        if (modrinthRunning && modSearchJob?.isActive != true) return
        changeInstances("切换实例", onSuccess = {
            if (activeInstanceId == id) {
                resetModSearch()
                refresh()
                done()
            }
        }) { instanceStore.setActive(id) }
    }

    fun instanceMemory(id: String): Int =
        instances.firstOrNull { it.id == id }?.memoryMb?.takeIf { it > 0 } ?: memoryMb

    fun instanceHeight(id: String): Int =
        instances.firstOrNull { it.id == id }?.renderHeight?.takeIf { it >= 0 } ?: renderHeight

    fun configureInstance(id: String, name: String, icon: Int, memory: Int, height: Int) {
        changeInstances("保存实例设置",onSuccess={settings.edit().putInt("icon."+id,icon).apply()}) { instanceStore.configure(id, name, icon, memory, height) }
    }

    fun createInstance(
        name: String,
        versionId: String,
        loaderKind: String,
        loaderVersion: String,
        onCreated: () -> Unit,
    ) {
        if (!supported(versionId)) return
        changeInstances("创建实例", onSuccess = {
            resetModSearch()
            refresh()
            onCreated()
        }) {
            val created = instanceStore.create(name, versionId, loaderKind, loaderVersion)
            instanceStore.setActive(created.id)
        }
    }

    private fun supported(version: String): Boolean {
        if (version in ClientLoader.versions) return true
        operationError = "暂不支持 $version，Vulkan 启动器最低版本为 26.2。原有文件已保留。"
        return false
    }

    fun duplicateInstance(id: String) {
        if (!supported(instances.firstOrNull { it.id == id }?.versionId ?: return)) return
        changeInstances("复制实例") { instanceStore.duplicate(id) }
    }

    private fun changeInstances(
        label: String,
        onSuccess: () -> Unit = {},
        action: () -> InstanceSnapshot,
    ) {
        if (downloadRunning || modImportRunning || modInstallRunning || launchPending || gameRunning || instanceBusy ||
            (modrinthRunning && modSearchJob?.isActive != true)) return
        mutatingInstance = true
        viewModelScope.launch {
            try {
                publishInstances(operations.catalog(action))
                operationError = ""
                onSuccess()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                operationError = "${label}失败：${error.message}"
            } finally {
                mutatingInstance = false
            }
        }
    }

    fun deleteInstance(id: String) {
        if (downloadRunning || modImportRunning || modInstallRunning || launchPending || gameRunning || instanceBusy || modrinthRunning) return
        deletingInstance = true
        operationError = ""
        scan?.cancel()
        viewModelScope.launch {
            try {
                val snapshot = operations.catalog { instanceStore.delete(id) }
                instances = snapshot.instances
                activeInstanceId = snapshot.activeInstanceId
                if (instanceDetailId == id) instanceDetailId = null
                if (id in snapshot.pendingRemoval) {
                    operationError = "实例已移除，剩余文件会在下次读取时继续清理"
                }
                refresh()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                operationError = "删除实例失败：" + error.message
                refresh()
            } finally {
                deletingInstance = false
            }
        }
    }

    fun openSettingsRoute(route: SettingsRoute) {
        page = Page.Settings
        instanceDetailId = null
        settingsRoute = route
        if (route == SettingsRoute.Logs) {
            loadLog(logName, install.crashReports.find { it.name == logName })
        }
    }

    fun closeSettingsRoute() {
        settingsRoute = null
    }

    fun back() {
        when {
            settingsRoute != null -> settingsRoute = null
            instanceDetailId != null -> instanceDetailId = null
        }
    }

    fun transferInstanceId():String = savedTransfer()?.optString("instanceId")?.takeIf{it.isNotBlank()} ?: activeInstanceId

    /** No catalog reads, network searches or log tails while the game has the screen. */
    fun suspendLauncherWork(){
        scan?.cancel()
        logJob?.cancel()
        logText=""
        if(modSearchJob?.isActive==true||!modInstallRunning)resetModSearch()
        socReport=""
        install=defaultInstallState(activeInstance,app.filesDir)
    }

    fun refresh() {
        scan?.cancel()
        val instance = activeInstance
        if (instance == null) {
            install = defaultInstallState(null, app.filesDir)
            return
        }
        if (install.instanceId != instance.id) install = defaultInstallState(instance, app.filesDir)
        scan = viewModelScope.launch {
            try {
                val startingRevision = optionsRevision
                val result = withContext(Dispatchers.IO) { readInstallState(instance) }
                if (activeInstance?.id == instance.id) {
                    install = if (optionsRevision == startingRevision) result else result.copy(options = install.options)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                operationError = "扫描失败：${error.message}"
            }
        }
    }

    fun signIn() {
        if (authRunning) return
        authRunning = true
        deviceCode = null
        authStatus = "正在请求设备代码…"
        viewModelScope.launch {
            try {
                val code = MicrosoftAuth.beginDeviceCode()
                deviceCode = code
                authStatus = "在 ${code.verificationUri} 输入代码"
                val result = MicrosoftAuth.completeDeviceCode(code) { status ->
                    viewModelScope.launch { if (authRunning) authStatus = status }
                }
                val snapshot = withContext(Dispatchers.IO) { accountStore.addOnline(result) }
                accounts = snapshot.accounts
                activeAccountId = snapshot.activeId
                authStatus = "已登录为 ${result.name}"
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                authStatus = error.message ?: error.toString()
            } finally {
                authRunning = false
                deviceCode = null
            }
        }
    }

    fun signOut() {
        val current = activeAccount ?: return
        removeAccount(current.id)
    }

    fun addOfflineAccount(name: String) {
        if (authRunning) return
        authRunning = true
        viewModelScope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) { accountStore.addOffline(name) }
                accounts = snapshot.accounts
                activeAccountId = snapshot.activeId
                authStatus = "已添加离线账户 ${snapshot.active?.name.orEmpty()}"
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                authStatus = error.message ?: error.toString()
            } finally {
                authRunning = false
            }
        }
    }

    fun selectAccount(id: String) {
        viewModelScope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) { accountStore.setActive(id) }
                accounts = snapshot.accounts
                activeAccountId = snapshot.activeId
                authStatus = "当前账户：${snapshot.active?.name.orEmpty()}"
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                authStatus = error.message ?: error.toString()
            }
        }
    }

    fun removeAccount(id: String) {
        viewModelScope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) { accountStore.remove(id) }
                accounts = snapshot.accounts
                activeAccountId = snapshot.activeId
                authStatus = if (snapshot.accounts.isEmpty()) "请先添加账户后再启动" else "已移除账户"
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                authStatus = error.message ?: error.toString()
            }
        }
    }

    private fun enqueueWrite(action: () -> Unit) = enqueueWrite({}, action = action)

    private fun <T> enqueueWrite(onSaved: (T) -> Unit, catalog: Boolean = false, action: () -> T) {
        viewModelScope.launch {
            try {
                val result = if (catalog) operations.catalog(action) else operations.settings(action)
                operationError = ""
                onSaved(result)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                operationError = "保存失败：${error.message}"
            }
        }
    }

    fun setMemory(value: Int) {
        memoryMb = value.coerceIn(1024, 8192)
        val chosen = memoryMb
        enqueueWrite { check(settings.edit().putInt("xmx_mb", chosen).commit()) }
    }

    fun changeRenderHeight(height: Int) {
        renderHeight = height
        enqueueWrite { check(settings.edit().putInt("render_height", height).commit()) }
    }

    fun setOption(key: String, value: String) {
        val instance = activeInstance ?: return
        enqueueWrite(onSaved = { options ->
            if (activeInstance?.id == instance.id && install.instanceId == instance.id) {
                optionsRevision++
                install = install.copy(options = options)
            }
        }) {
            GameOptions.queue(instance.rootDir, key, value)
            GameOptions.read(instance.rootDir)
        }
    }

    fun changeModParallel(value: Int) {
        modParallel = value.coerceIn(1, 128)
        val chosen = modParallel
        enqueueWrite { check(settings.edit().putInt("mod_parallel", chosen).commit()) }
    }

    fun changeEventInput(value: Boolean) {
        eventInput = value
        enqueueWrite {
            val update = settings.edit().putBoolean("event_input", value)
            if (value) update.putLong("event_input_attempt", settings.getLong("event_input_attempt", 0L) + 1L)
            check(update.commit())
        }
    }

    fun changePerformanceCapture(value: Boolean) {
        performanceCapture = value
        enqueueWrite { check(settings.edit().putBoolean("performance_capture", value).commit()) }
    }

    fun changeSurfaceViewExperiment(value: Boolean) {
        surfaceViewExperiment = value
        enqueueWrite {
            val update = settings.edit().putBoolean("surface_view_experiment", value)
            if (value) update.putLong("surface_view_attempt", settings.getLong("surface_view_attempt", 0L) + 1L)
            check(update.commit())
        }
    }

    fun changeCoreExperiment(value: Boolean) {
        coreExperiment = value
        enqueueWrite { check(settings.edit().putBoolean("core_experiment", value).commit()) }
    }

    fun toggleMod(mod: File) {
        if (downloadRunning || modImportRunning || modInstallRunning || launchPending || gameRunning || instanceBusy) return
        enqueueWrite({ refresh() }, catalog = true) {
            val name = if (mod.name.endsWith(".disabled")) mod.name.removeSuffix(".disabled") else "${mod.name}.disabled"
            val destination = File(mod.parentFile, name)
            check(!destination.exists() && mod.renameTo(destination)) { "无法切换 ${mod.name}" }
        }
    }

    fun deleteMod(mod: File) {
        if (downloadRunning || modImportRunning || modInstallRunning || launchPending || gameRunning || instanceBusy) return
        enqueueWrite({ refresh() }, catalog = true) { check(mod.delete()) { "无法删除 ${mod.name}" } }
    }

    suspend fun launchIntent(instanceId: String? = null): Intent? {
        if (launchPending || gameRunning || instanceBusy) return null
        if (activeAccount == null) return null
        val instance = (if(instanceId==null) activeInstance else instances.firstOrNull { it.id==instanceId }) ?: return null
        if (!supported(instance.versionId)) return null
        launchPending = true
        return try {
            if (!pauseForGame(instance.id)) return null
            operations.useFiles(instance) {
                withContext(Dispatchers.IO) {
                    check(!instance.installPending.exists()) { "实例安装尚未完成，请在下载页重试" }
                    check(instance.loaderKind !in setOf("forge", "neoforge") ||
                        File(instance.rootDir, "zcl-loader.json").isFile) { "请先在下载页完成加载器安装" }
                }
                val launchSettings = launches.snapshotSettings(instance.memoryMb, instance.renderHeight)
                withContext(Dispatchers.IO) { files.ensureJre() }
                val account = prepareLaunchAccount(activeAccount)
                val sessionId = java.util.UUID.randomUUID().toString()
                val snapshot = operations.catalog {
                    launchSettings.profile.stage(instance.rootDir)
                    GameLaunchSession(instance.rootDir, sessionId).prepare()
                    instance.xmxFile.writeText(launchSettings.memory.toString())
                    instanceStore.markPlayed(instance.id)
                    instanceStore.setActive(instance.id)
                }
                publishInstances(snapshot)
                launches.intent(instance, launchSettings, sessionId, account).also {
                    pendingGame = instance.rootDir to sessionId
                }
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            operationError = "游戏启动准备失败：${error.message}"
            null
        } finally {
            launchPending = false
            if (pendingGame == null) resumeAfterGame()
        }
    }

    fun saveGameRequest(out: android.os.Bundle) {
        pendingGame?.let { (root, id) ->
            out.putString("zclGameRoot", root.path)
            out.putString("zclGameSession", id)
        }
    }

    fun restoreGameRequest(saved: android.os.Bundle?) {
        val root = saved?.getString("zclGameRoot")
        val id = saved?.getString("zclGameSession")
        if (root == null || id == null) {
            if (gameHold && pendingGame == null) resumeAfterGame()
            return
        }
        if (pendingGame == null) pendingGame = File(root) to id
    }

    fun onGameReturned(startError: Exception? = null) {
        val (root, id) = pendingGame ?: return
        pendingGame = null
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    GameOptions.restorePerformance(root)
                    val session = GameLaunchSession(root, id)
                    if (startError != null) session.record("android-start", "无法打开游戏进程")
                    val state = session.read()
                    if (state.optString("id") != id || state.optBoolean("ready") && state.optString("stage") != "failed") {
                        return@withContext null
                    }
                    val phase = when (state.optString("stage")) {
                        "prepared", "android-start" -> "启动游戏进程"
                        "surface" -> "准备游戏画面"
                        "jvm" -> "启动 Java 游戏"
                        else -> "运行游戏"
                    }
                    val detail = state.optString("detail").takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                    "$phase 失败$detail。请查看「日志」里的游戏启动日志。"
                } catch (_: java.io.IOException) {
                    "无法读取游戏启动结果，请查看「日志」。"
                }
            }
            if (!gameRunning && !launchPending && message != null) operationError = message
            refresh()
            resumeAfterGame()
        }
    }

    private suspend fun prepareLaunchAccount(account: Account?): Account? {
        if (account == null || !account.online || account.refreshToken.isBlank()
            || account.expiresAt !in 1..(System.currentTimeMillis() + 300_000L)) return account
        val refreshed = MicrosoftAuth.refresh(account.refreshToken)
        val updated = account.copy(accessToken = refreshed.accessToken, refreshToken = refreshed.refreshToken,
            expiresAt = refreshed.expiresAt, name = refreshed.name)
        val snapshot = withContext(Dispatchers.IO) { accountStore.update(updated, account) }
        accounts = snapshot.accounts
        activeAccountId = snapshot.activeId
        return snapshot.accounts.firstOrNull { it.id == account.id }
            ?: error("所选账户在启动期间已移除")
    }

    fun instanceIcon(id: String) = instances.firstOrNull { it.id==id && it.memoryMb>0 }?.icon ?: settings.getInt("icon."+id,0)

    fun startDownload() {
        val instance = activeInstance ?: return
        startDownloadFor(instance)
    }

    private fun startDownloadFor(instance: Instance) {
        if (!supported(instance.versionId)) return
        runDownload(false, transfer("install", "instanceId" to instance.id)) { progress ->
            retryAction = { if (activeInstanceId == instance.id) startDownload() else operationError = "请先切换至 "+instance.name }
            withContext(Dispatchers.IO) {
                check(!instance.installPending.exists() || !File(instance.rootDir, ".zcl-cloud-source").isFile) {
                    "请从云端导入卡片重试此实例的安装"
                }
            }
            installs.provision(instance) {
                val budget = modParallel
                com.zcl.client.download.downloadConnections(budget).use { installs.install(instance, budget, progress, it) }
            }
        }
    }

    fun createAndDownload(name: String, versionId: String, loaderKind: String, icon: Int = 0): Boolean {
        if (!supported(versionId)) return false
        if (gameHold || downloadRunning || modImportRunning || modInstallRunning || launchPending || gameRunning || instanceBusy) return false
        runDownload(false, transfer("create", "name" to name, "version" to versionId,
            "loader" to loaderKind, "icon" to icon)) { progress ->
            retryAction = { createAndDownload(name, versionId, loaderKind, icon) }
            val version = com.zcl.client.download.ClientLoader.resolve(versionId, loaderKind)
            val instance = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                newInstallInstance(name, versionId, loaderKind, version).also { target ->
                    check(settings.edit().putInt("icon."+target.id, icon).commit())
                    savedTransfer()?.let { record ->
                        record.put("kind", "install"); record.put("instanceId", target.id); saveTransfer(record)
                    }
                }
            }
            retryAction = { if (activeInstanceId == instance.id) startDownload() else operationError = "请先切换至 "+instance.name }
            installs.provision(instance) {
                val budget = modParallel
                com.zcl.client.download.downloadConnections(budget).use { installs.install(instance, budget, progress, it) }
            }
        }
        return true
    }

    private suspend fun newInstallInstance(name: String, game: String, kind: String, version: String, source: String? = null): Instance {
        val (instance, snapshot) = withContext(Dispatchers.IO) {
            val existing = source?.let { key ->
                instanceStore.load().instances.firstOrNull {
                    it.versionId == game && it.loaderKind == kind && it.loaderVersion == version &&
                        File(it.rootDir, ".zcl-cloud-source").takeIf(File::isFile)?.readText() == key
                }
            }
            val target = existing ?: instanceStore.create(name, game, kind, version).also {
                if (source != null) File(it.rootDir, ".zcl-cloud-source").writeText(source)
            }
            target to instanceStore.setActive(target.id)
        }
        instances = snapshot.instances
        activeInstanceId = snapshot.activeInstanceId
        modSearchJob?.cancel()
        modrinthResults = emptyList()
        modrinthMessage = ""
        modrinthRunning = false
        return instance
    }

    fun searchModrinth(query: String, game: String, loader: String) {
        val targetId = activeInstanceId
        if (!supported(game)) return
        if (modrinthRunning || instanceBusy || query.isBlank()) return
        modrinthRunning = true
        modrinthResults = emptyList()
        modrinthMessage = ""
        modSearchJob = viewModelScope.launch {
            try {
                val results = ModrinthClient.search(query.trim(), game, loader)
                if (activeInstanceId != targetId) return@launch
                modrinthResults = results
                if (modrinthResults.isEmpty()) modrinthMessage = "没有找到匹配的模组。"
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                modrinthMessage = "搜索失败：${error.message}"
            } finally {
                if (activeInstanceId == targetId) modrinthRunning = false
            }
        }
    }

    fun installModrinth(projectId: String) {
        val instance = activeInstance ?: return
        installModrinthFor(projectId, instance)
    }

    private fun installModrinthFor(projectId: String, instance: Instance) {
        if (ClientLoader.installerReleaseUncertain || gameHold || modrinthRunning || instanceBusy || downloadRunning || modImportRunning || launchPending || gameRunning) return
        projectError = ""
        projectProgress = null
        projectResult = ""
        retryProject = { if(activeInstanceId==instance.id) installModrinth(projectId) else operationError="请先切换至 "+instance.name }
        modInstallRunning = true
        modrinthRunning = true
        modrinthMessage = "准备安装到 ${instance.name}…"
        val record = transfer("project", "instanceId" to instance.id, "projectId" to projectId)
        saveTransfer(record)
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val progress = AtomicReference<DownloadProgress?>()
            val ticker = launch {
                while (true) {
                    progress.getAndSet(null)?.let {
                        projectProgress = it
                        modrinthMessage = "${it.phase} · ${it.current}" + if (it.totalBytes > 0)
                            " · ${it.doneBytes * 100 / it.totalBytes}%" else ""
                    }
                    delay(200)
                }
            }
            try {
                val budget = modParallel
                val count = operations.useFiles(instance) {
                    com.zcl.client.download.downloadConnections(budget).use { pool ->
                        ModrinthClient.install(projectId, instance.modsDir, instance.versionId,
                            instance.loaderKind, pool, budget, progress::set)
                    }
                }
                modrinthMessage = "已安装 $count 个文件到「${instance.name}」"
                projectResult = modrinthMessage
                finishTransfer(record)
                refresh()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                saveTransfer(record, "failed")
                modrinthMessage = "安装失败：${error.message}"
                projectError = modrinthMessage
            } finally {
                ticker.cancel()
                modInstallRunning = false
                modrinthRunning = false
                transferJob = null
            }
        }
        transferJob = job
        job.start()
    }

    var lastCloudLink by mutableStateOf("")
        private set
    private var transferJob: Job? = null
    private var gameHold = settings.getBoolean("transfer_game_hold", false)
    private fun transfer(kind: String, vararg fields: Pair<String, Any>): JSONObject =
        JSONObject().apply {
            put("token", java.util.UUID.randomUUID().toString())
            put("kind", kind)
            fields.forEach { (key, value) -> put(key, value) }
        }
    private fun savedTransfer(): JSONObject? = settings.getString("transfer_record", null)?.let {
        runCatching { JSONObject(it) }.getOrNull()
    }
    private fun saveTransfer(record: JSONObject, status: String = "running") {
        record.put("status", status)
        check(settings.edit().putString("transfer_record", record.toString()).commit()) { "无法保存下载任务" }
    }
    private fun finishTransfer(record: JSONObject) {
        if (savedTransfer()?.optString("token") == record.optString("token"))
            settings.edit().remove("transfer_record").commit()
    }
    private fun manifestJson(manifest: ModImporter.Manifest): JSONObject = JSONObject().apply {
        put("name", manifest.name); put("game", manifest.game); put("loader", manifest.loader)
        put("loaderVersion", manifest.loaderVersion ?: JSONObject.NULL)
        put("entries", JSONArray().apply {
            manifest.entries.forEach { e -> put(JSONObject().apply {
                put("file", e.file); put("url", e.url); put("sha1", e.sha1 ?: JSONObject.NULL); put("size", e.size)
            }) }
        })
    }
    private fun readManifest(json: JSONObject): ModImporter.Manifest {
        val entries = json.getJSONArray("entries")
        return ModImporter.Manifest(json.getString("name"), json.getString("game"), json.getString("loader"),
            if (json.isNull("loaderVersion")) null else json.getString("loaderVersion"),
            (0 until entries.length()).map { i ->
                val e = entries.getJSONObject(i)
                ModImporter.Entry(e.getString("file"), e.getString("url"),
                    if (e.isNull("sha1")) null else e.getString("sha1"), e.getLong("size"))
            })
    }

    suspend fun pauseForGame(id: String): Boolean {
        if (ClientLoader.installerReleaseUncertain) {
            operationError = "加载器安装进程尚未释放，请稍后重试"
            return false
        }
        val job = transferJob
        val record = savedTransfer()
        if (job != null && record?.optString("instanceId") == id) return false
        if (job == null && (downloadRunning || modImportRunning || modInstallRunning)) return false
        gameHold = true
        check(settings.edit().putBoolean("transfer_game_hold", true).commit()) { "无法保存暂停状态" }
        if (job != null) {
            job.cancelAndJoin()
            if (transferJob === job) transferJob = null
            downloadRunning = false
            modImportRunning = false
            if (record?.optString("kind") == "project") {
                modInstallRunning = false
                modrinthRunning = false
            }
            savedTransfer()?.let { saveTransfer(it, "paused") }
        }
        if (ClientLoader.installerReleaseUncertain) {
            gameHold = false
            settings.edit().remove("transfer_game_hold").commit()
            operationError = "加载器安装进程尚未释放，请稍后重试"
            return false
        }
        return true
    }

    fun resumeAfterGame() {
        gameHold = false
        settings.edit().remove("transfer_game_hold").commit()
        resumeSavedTransfer()
    }

    private fun resumeSavedTransfer() {
        if (ClientLoader.installerReleaseUncertain || gameHold || catalogLoading || transferJob != null || downloadRunning || modImportRunning ||
            modInstallRunning || launchPending || gameRunning) return
        val record = savedTransfer() ?: return
        if (record.optString("status") == "failed") return
        when (record.optString("kind")) {
            "install" -> {
                val target = instances.firstOrNull { it.id == record.optString("instanceId") }
                if (target != null) startDownloadFor(target) else finishTransfer(record)
            }
            "create" -> createAndDownload(record.optString("name"), record.optString("version"),
                record.optString("loader"), record.optInt("icon"))
            "cloud" -> {
                val manifest = record.optJSONObject("manifest")?.let(::readManifest)
                importModsFor(record.optString("link"), manifest, record.optString("instanceId").ifBlank { null })
            }
            "project" -> {
                val target = instances.firstOrNull { it.id == record.optString("instanceId") }
                if (target != null) installModrinthFor(record.optString("projectId"), target)
                else finishTransfer(record)
            }
            else -> finishTransfer(record)
        }
    }

    private var retryAction: (() -> Unit)? = null
    fun retryInstall() { retryAction?.invoke() }

    suspend fun cloudTarget(link:String, manifest:ModImporter.Manifest): String {
        val url = ModImporter.manifestAddress(link)
        val snapshot = instances
        val matching = withContext(Dispatchers.IO) {
            snapshot.filter { it.versionId==manifest.game && it.loaderKind==manifest.loader &&
                File(it.rootDir, ".zcl-cloud-source").takeIf(File::isFile)?.readText()==url }
        }
        val version = ClientLoader.resolve(manifest.game,manifest.loader,
            manifest.loaderVersion ?: matching.firstOrNull()?.loaderVersion?.ifBlank { null })
        val existing = matching.firstOrNull { it.loaderVersion==version }
        return if(existing==null) "新建实例 · "+manifest.name else "复用实例 · "+existing.name
    }

    fun importMods(link: String, preview: ModImporter.Manifest? = null) {
        importModsFor(link, preview, null)
    }

    private fun importModsFor(link: String, preview: ModImporter.Manifest?, targetId: String?) {
        lastCloudLink = link
        val record = transfer("cloud", "link" to link)
        if (preview != null) record.put("manifest", manifestJson(preview))
        if (targetId != null) record.put("instanceId", targetId)
        runDownload(true, record) { progress ->
            val url = ModImporter.manifestAddress(link)
            progress(DownloadProgress("正在读取云端清单", 0, 0, 0, 0, ""))
            val manifest = preview ?: ModImporter.read(url) {
                progress(DownloadProgress("云端清单连接中断，正在重试", 0, 0, 0, 0, ""))
            }
            record.put("manifest", manifestJson(manifest))
            saveTransfer(record)
            check(manifest.loader != "vanilla" || manifest.entries.isEmpty()) { "含模组的清单必须指定模组加载器" }
            val previous = withContext(Dispatchers.IO) {
                instances.firstOrNull {
                    it.versionId == manifest.game && it.loaderKind == manifest.loader &&
                        File(it.rootDir, ".zcl-cloud-source").takeIf(File::isFile)?.readText() == url
                }
            }
            val version = com.zcl.client.download.ClientLoader.resolve(manifest.game, manifest.loader,
                manifest.loaderVersion ?: previous?.loaderVersion?.ifBlank { null })
            changeManifestUrl(url)
            modImportMessage = "${manifest.name} · Minecraft ${manifest.game} · ${manifest.loader} $version · ${manifest.entries.size} 个模组"
            val instance = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                val existing = targetId?.let { id -> instances.firstOrNull { it.id == id } }
                check(targetId == null || existing != null) { "导入实例已移除" }
                val target = existing ?: newInstallInstance(manifest.name, manifest.game, manifest.loader, version, url)
                check(target.versionId == manifest.game && target.loaderKind == manifest.loader &&
                    target.loaderVersion == version) { "导入实例配置已更改" }
                record.put("instanceId", target.id)
                saveTransfer(record)
                target
            }
            val result = installs.provision(instance) {
                val budget = modParallel
                com.zcl.client.download.downloadConnections(budget).use { pool ->
                    installs.install(instance, budget, progress, pool)
                    ModImporter.install(instance.rootDir, budget, progress, manifest, pool)
                }
            }
            modImportMessage = "已导入「${result.name}」：新装 ${result.installed} 个，已跳过 ${result.skipped} 个"
        }
    }

    fun changeManifestUrl(value: String) {
        val clean = runCatching { ModImporter.manifestAddress(value) }.getOrElse {
            maintenanceMessage = it.message ?: "清单链接无效"
            return
        }
        manifestUrl = clean
        settings.edit().putString("cloud_manifest_url", clean).apply()
        maintenanceMessage = "服务器清单地址已保存"
    }

    fun runSocDiagnostics() {
        if (socRunning) return
        socRunning = true
        val instance = activeInstance
        val jreHome = File(instance?.runtimeDir?.parentFile ?: app.filesDir, "jre25")
        viewModelScope.launch {
            try {
                socReport = withContext(Dispatchers.IO) { SocDiagnostics.run(app, jreHome) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                socReport = "诊断失败：${error.message}"
            } finally {
                socRunning = false
            }
        }
    }

    fun repairJre() {
        if (downloadRunning || modImportRunning || modInstallRunning || launchPending || gameRunning || instanceBusy) return
        maintenanceRunning = true
        viewModelScope.launch {
            maintenanceMessage = "正在校验并修复 JRE…"
            try {
                withContext(Dispatchers.IO) { files.repairJre() }
                maintenanceMessage = "JRE 已重新解压并通过存在性校验"
                refresh()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                maintenanceMessage = "JRE 修复失败：${error.message}"
            } finally {
                maintenanceRunning = false
            }
        }
    }

    fun clearDownloadCache() {
        if (downloadRunning || modImportRunning || modInstallRunning || launchPending || gameRunning || instanceBusy) {
            maintenanceMessage = "请在当前操作完成后清理临时文件"
            return
        }
        val instance = activeInstance ?: return
        maintenanceRunning = true
        viewModelScope.launch {
            try {
                val removed = operations.useFiles(instance) {
                    withContext(Dispatchers.IO) {
                        instance.runtimeDir.walkTopDown().count { file ->
                            file.isFile && (file.name.endsWith(".part") || file.name.endsWith(".part.stream") ||
                                file.name.endsWith(".part.ranges") || file.name.contains(".zcl-promote-")) && file.delete()
                        }
                    }
                }
                maintenanceMessage = "已清理 $removed 个临时下载文件"
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                maintenanceMessage = "清理临时文件失败：${error.message}"
            } finally {
                maintenanceRunning = false
            }
        }
    }

    private fun runDownload(mods: Boolean, record: JSONObject, action: suspend ((DownloadProgress) -> Unit) -> Unit) {
        if (ClientLoader.installerReleaseUncertain || gameHold || downloadRunning || modImportRunning || modInstallRunning || launchPending || gameRunning || instanceBusy) return
        if (mods) {
            modImportRunning = true
            modImportProgress = null
            modImportError = ""
            modImportMessage = ""
        } else {
            downloadRunning = true
            downloadProgress = null
            downloadError = ""
        }
        fun update(value: DownloadProgress) {
            if (mods) modImportProgress = value else downloadProgress = value
        }
        saveTransfer(record)
        val progress = AtomicReference<DownloadProgress?>()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                coroutineScope {
                    val ticker = launch {
                        while (true) {
                            progress.getAndSet(null)?.let(::update)
                            delay(200)
                        }
                    }
                    try {
                        if (coreExperiment) {
                            withContext(Dispatchers.IO) {
                                DownloadSupport.placeChecksumWorkers = configureChecksumAffinity()
                            }
                            thermalListener.onThermalStatusChanged(
                                thermal?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE,
                            )
                        }
                        try {
                            action { progress.set(it) }
                        } finally {
                            DownloadSupport.placeChecksumWorkers = false
                        }
                    } finally {
                        ticker.cancel()
                        progress.getAndSet(null)?.let(::update)
                    }
                }
                finishTransfer(record)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val latest = savedTransfer()?.takeIf { it.optString("token") == record.optString("token") } ?: record
                saveTransfer(latest, "failed")
                if (mods) modImportError = error.message ?: error.toString()
                else downloadError = error.message ?: error.toString()
            } finally {
                if (mods) modImportRunning = false else downloadRunning = false
                transferJob = null
                refresh()
            }
        }
        transferJob = job
        job.start()
    }

    fun loadLog(name: String, crash: File? = null) {
        logName = name
        logText = ""
        logJob?.cancel()
        val gameDir = activeInstance?.rootDir
        logJob = viewModelScope.launch {
            logText = withContext(Dispatchers.IO) {
                try {
                    if (crash != null) crash.useLines { it.take(400).joinToString("\n") }
                    else {
                        if (gameDir == null) return@withContext "尚未选择实例。"
                        val file = listOf(File(gameDir, "logs/$name"), File(gameDir, name)).firstOrNull { it.isFile }
                        if (file == null) "尚无 $name。" else tailLog(file, 300)
                    }
                } catch (error: java.io.IOException) {
                    "读取失败：${error.message}"
                }
            }
        }
    }

    fun runSmoke() {
        if (smokeRunning) return
        smokeRunning = true
        viewModelScope.launch {
            try {
                smoke = withContext(Dispatchers.IO) { files.runSmokeTest() }
            } finally {
                smokeRunning = false
            }
        }
    }
}
