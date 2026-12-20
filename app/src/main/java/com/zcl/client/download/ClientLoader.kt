package com.zcl.client.download

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.zcl.client.Instance
import com.zcl.client.LoaderInstallService
import java.io.DataOutputStream
import java.io.File
import java.util.jar.JarFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withTimeoutOrNull
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import org.json.JSONArray
import org.json.JSONObject

internal object ClientLoader {
    @Volatile var installerReleaseUncertain: Boolean = false
        private set
    // The bundled ARM64 runtime has a verified 26.3 renderer ABI. 26.2 is experimental.
    val versions = listOf("26.3", "26.2")

    suspend fun resolve(game: String, loader: String, requested: String? = null): String = withContext(Dispatchers.IO) {
        check(game in versions) { "不支持的游戏版本：$game" }
        check(loader in setOf("vanilla", "fabric", "forge", "neoforge")) { "不支持的加载器：$loader" }
        if (loader == "vanilla") {
            check(requested.isNullOrBlank()) { "原版实例不能指定加载器版本" }
            return@withContext ""
        }
        val version = requested ?: when (loader) {
            "fabric" -> {
                fun stable(text: String): String? = objects(JSONArray(text)).map { it.getJSONObject("loader") }
                    .firstOrNull { it.optBoolean("stable") }?.getString("version")
                stable(DownloadMirrors.metadata("https://meta.fabricmc.net/v2/versions/loader/$game") {
                    check(stable(it) != null) { "没有可用的 Fabric 稳定版" }
                })
            }
            "forge" -> {
                val url = "https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json"
                val versions = JSONObject(DownloadMirrors.metadata(url) {
                    val entries = JSONObject(it).getJSONObject("promos")
                    check(entries.optString("$game-recommended").isNotBlank() ||
                        entries.optString("$game-latest").isNotBlank()) { "没有适用于 Minecraft $game 的 Forge 构建" }
                }).getJSONObject("promos")
                versions.optString("$game-recommended").ifBlank { versions.optString("$game-latest") }
            }
            else -> {
                val builds = Regex("<version>(${Regex.escape(game)}[.][0-9]+[.][0-9]+)</version>")
                val xml = DownloadMirrors.metadata("https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml") {
                    check(builds.containsMatchIn(it)) { "没有适用于 Minecraft $game 的 NeoForge 稳定版" }
                }
                builds.findAll(xml).map { it.groupValues[1] }
                    .maxWithOrNull(compareBy({ it.split('.')[2].toInt() }, { it.split('.')[3].toInt() }))
            }
        }
        check(version != null && version.matches(Regex("[0-9][A-Za-z0-9._+-]{0,63}"))) { "没有可用的加载器版本" }
        if (loader == "fabric") {
            DownloadMirrors.metadata("https://meta.fabricmc.net/v2/versions/loader/$game/$version/profile/json") {
                JSONObject(it).getJSONArray("libraries")
            }
        } else {
            officialSha(installerUrl(game, loader, version))
        }
        version
    }

    private fun installerUrl(game: String, loader: String, version: String): String =
        if (loader == "forge") {
            val build = "$game-$version"
            "https://maven.minecraftforge.net/net/minecraftforge/forge/$build/forge-$build-installer.jar"
        } else {
            "https://maven.neoforged.net/releases/net/neoforged/neoforge/$version/neoforge-$version-installer.jar"
        }

    private fun officialSha(url: String): String = DownloadSupport.fetchText("$url.sha1")
        .trim().substringBefore(' ').also {
            check(it.matches(Regex("[0-9a-fA-F]{40}"))) { "官方文件校验值无效" }
        }

    suspend fun install(
        context: Context, instance: Instance, pool: CoroutineDispatcher, parallel: Int,
        progress: (DownloadProgress) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val game = instance.versionId
        val work = File(instance.rootDir, ".zcl-loader").apply { mkdirs() }
        val libs = File(work, "libraries").apply { mkdirs() }
        val descriptor = File(instance.rootDir, "zcl-loader.json")
        val installer = File(work, "${instance.loaderKind}-${instance.loaderVersion}-installer.jar")
        val url = installerUrl(game, instance.loaderKind, instance.loaderVersion)

        suspend fun verified(source: String, dst: File, hash: String?, size: Long, slices: Int = parallel) {
            if (dst.isFile && (size <= 0 || dst.length() == size) &&
                (hash == null || DownloadSupport.sha1(dst).equals(hash, ignoreCase = true))) return
            var phase = "下载加载器"
            DownloadMirrors.file(source, dst, hash, size, slices, pool, {
                phase = "回退官方源"
                progress(DownloadProgress(phase, 0, 0, 0, 0, dst.name))
            }) { bytes, total, rate ->
                progress(DownloadProgress(phase, 0, 0, bytes, total, dst.name, rate))
            }
        }

        verified(url, installer, officialSha(url), -1)
        JarFile(installer).use { archive ->
            fun json(path: String): JSONObject = JSONObject(archive.getInputStream(
                checkNotNull(archive.getJarEntry(path)) { "安装器缺少 $path" },
            ).bufferedReader().use { it.readText() })
            val profile = json("install_profile.json")
            val child = json("version.json")
            check(profile.getString("minecraft") == game && child.getString("inheritsFrom") == game) {
                "安装器与 Minecraft $game 不匹配"
            }
            val data = profile.getJSONObject("data")
            val base = JSONObject(File(instance.runtimeDir, "versions/$game/$game.json").readText())
            val profileLibraries = objects(profile.optJSONArray("libraries"))
            val childLibraries = objects(child.getJSONArray("libraries")).filter { VersionDownloader.allowedByRules(it.optJSONArray("rules")) }

            val libraryFiles = (profileLibraries + childLibraries).mapNotNull { lib ->
                val artifact = lib.optJSONObject("downloads")?.optJSONObject("artifact") ?: return@mapNotNull null
                val path = artifact.optString("path").ifBlank { coordinate(lib.getString("name")) }
                path to artifact
            }.distinctBy { it.first }
            val workers = minOf(8, parallel.coerceAtLeast(1))
            val failures = mutableListOf<String>()
            for (batch in libraryFiles.chunked(workers)) {
                val slices = maxOf(1, parallel / batch.size)
                failures += coroutineScope {
                    batch.map { (path, artifact) ->
                        async {
                            try {
                                val file = under(libs, path)
                                val download = artifact.optString("url")
                                val embedded = archive.getJarEntry("maven/$path")
                                if (embedded != null) {
                                    file.parentFile?.mkdirs()
                                    val draft = File(file.parentFile, "${file.name}.embedded.tmp")
                                    archive.getInputStream(embedded).use { input -> draft.outputStream().use { input.copyTo(it) } }
                                    DownloadSupport.replace(draft, file)
                                } else if (download.isNotBlank()) {
                                    verified(download, file, artifact.optString("sha1").ifBlank { null },
                                        artifact.optLong("size", -1), slices)
                                }
                                null
                            } catch (error: Exception) {
                                if (error is CancellationException) throw error
                                "${File(path).name}：${error.message}"
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
            }
            check(failures.isEmpty()) { "下载加载器依赖失败：${failures.joinToString("；")}" }

            val extracted = File(work, "data").apply { mkdirs() }
            val values = mutableMapOf(
                "ROOT" to work.path, "LIBRARY_DIR" to libs.path, "MINECRAFT_JAR" to instance.clientJar.path,
                "INSTALLER" to installer.path, "SIDE" to "client", "MINECRAFT_VERSION" to game,
            )
            val variables = Regex("\\{([^{}]+)}")
            fun resolveData(raw: String): String {
                val value = variables.replace(raw) { match ->
                    values[match.groupValues[1]] ?: error("未知安装参数 ${match.value}")
                }
                return when {
                    value.startsWith("[") && value.endsWith("]") -> under(libs, coordinate(value.substring(1, value.length - 1))).path
                    value.startsWith("'") && value.endsWith("'") -> value.substring(1, value.length - 1)
                    raw.startsWith("/data/") -> {
                        val path = raw.removePrefix("/")
                        val target = under(extracted, path.removePrefix("data/"))
                        target.parentFile?.mkdirs()
                        archive.getInputStream(checkNotNull(archive.getJarEntry(path))).use { input ->
                            target.outputStream().use { input.copyTo(it) }
                        }
                        target.path
                    }
                    else -> value
                }
            }
            for (key in data.keys()) values[key] = resolveData(data.getJSONObject(key).getString("client"))
            val patched = File(values.getValue("PATCHED"))
            patched.parentFile?.mkdirs()
            val processors = objects(profile.getJSONArray("processors")).filter { processor ->
                val sides = processor.optJSONArray("sides")
                sides == null || strings(sides).contains("client")
            }
            val plan = File(work, "processor-plan.bin")
            val jobs = processors.filter { processor ->
                val outputs = processor.optJSONObject("outputs")
                outputs == null || outputs.length() == 0 || !outputs.keys().asSequence().all { path ->
                    val target = File(resolveData(path))
                    target.isFile && DownloadSupport.sha1(target).equals(resolveData(outputs.getString(path)), true)
                }
            }
            if (jobs.isNotEmpty()) {
                DataOutputStream(plan.outputStream().buffered()).use { output ->
                    output.writeInt(jobs.size)
                    for (processor in jobs) {
                        val mainJar = under(libs, coordinate(processor.getString("jar")))
                        val cp = listOf(mainJar) + strings(processor.optJSONArray("classpath")).map { under(libs, coordinate(it)) }
                        check(cp.all(File::isFile)) { "客户端处理器依赖缺失" }
                        output.writeInt(cp.size)
                        cp.forEach { output.writeUTF(it.path) }
                        JarFile(mainJar).use { output.writeUTF(checkNotNull(it.manifest.mainAttributes.getValue("Main-Class"))) }
                        val args = strings(processor.getJSONArray("args")).map(::resolveData)
                        output.writeInt(args.size)
                        args.forEach(output::writeUTF)
                    }
                }
                progress(DownloadProgress("运行客户端安装器", 0, jobs.size, 0, 0, instance.loaderTitle))
                runProcessors(context, work)
            }
            check(patched.isFile && patched.length() > 0) { "客户端安装器未生成补丁产物" }
            JarFile(patched).use { check(it.size() > 0) { "客户端补丁产物无效" } }
            for (processor in processors) {
                val outputs = processor.optJSONObject("outputs") ?: continue
                for (key in outputs.keys()) {
                    val file = File(resolveData(key))
                    check(file.isFile && DownloadSupport.sha1(file).equals(resolveData(outputs.getString(key)), true)) {
                        "客户端处理器校验失败：${file.name}"
                    }
                }
            }

            val overrides = childLibraries.map { artifactKey(it.getString("name")) }.toSet()
            val gameLibraries = objects(base.optJSONArray("libraries"))
                .filter { VersionDownloader.allowedByRules(it.optJSONArray("rules")) && artifactKey(it.getString("name")) !in overrides }
                .mapNotNull { it.optJSONObject("downloads")?.optJSONObject("artifact")?.optString("path") }
                .filter(String::isNotBlank).map { under(instance.librariesDir, it) }
            val loaderLibraries = childLibraries.map { under(libs, coordinate(it.getString("name"))) }
            val cp = (loaderLibraries + gameLibraries + instance.clientJar).distinct()
            check(cp.all(File::isFile)) { "启动依赖缺失：${cp.first { !it.isFile }.name}" }
            val selectArgs: (JSONArray?) -> List<String> = { args ->
                buildList {
                    if (args != null) for (i in 0 until args.length()) when (val arg = args.get(i)) {
                        is String -> add(arg)
                        is JSONObject -> if (VersionDownloader.allowedByRules(arg.optJSONArray("rules"))) {
                            when (val value = arg.get("value")) {
                                is String -> add(value)
                                is JSONArray -> addAll(strings(value))
                            }
                        }
                    }
                }
            }
            val args = child.getJSONObject("arguments")
            val tokens = mapOf("library_directory" to libs.path, "classpath_separator" to File.pathSeparator,
                "version_name" to child.getString("id"), "classpath" to cp.joinToString(File.pathSeparator) { it.path })
            fun expand(input: String): String = Regex("\\$\\{([^}]+)}").replace(input) {
                tokens[it.groupValues[1]] ?: error("未知加载器启动参数 ${it.value}")
            }
            val jvm = selectArgs(args.optJSONArray("jvm")).map(::expand)
            val normalized = buildList {
                var i = 0
                while (i < jvm.size) {
                    val item = jvm[i++]
                    if (item in setOf("--module-path", "-p", "--add-modules", "--add-opens", "--add-exports", "--add-reads")) {
                        check(i < jvm.size)
                        add((if (item == "-p") "--module-path" else item) + "=" + jvm[i++])
                    } else {
                        check(item.startsWith("-D") || item.startsWith("-XX:") || item.startsWith("--")) {
                            "不支持的加载器 JVM 参数：$item"
                        }
                        add(item)
                    }
                }
            }
            val draft = File(work, "launch.tmp")
            draft.writeText(JSONObject().apply {
                put("game", game)
                put("loader", instance.loaderKind)
                put("loaderVersion", instance.loaderVersion)
                put("main", child.getString("mainClass"))
                put("classpath", JSONArray(cp.map(File::getPath)))
                put("jvm", JSONArray(normalized))
                put("args", JSONArray(selectArgs(args.optJSONArray("game")).map(::expand)))
                put("patched", patched.path)
            }.toString())
            DownloadSupport.replace(draft, descriptor)
        }
    }

    private suspend fun runProcessors(context: Context, work: File) {
        withContext(Dispatchers.Main.immediate) {
            val result = CompletableDeferred<String>()
            val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
                override fun onReceiveResult(resultCode: Int, data: Bundle?) {
                    val status = data?.getString("status").orEmpty()
                    if (resultCode == 0 && status.startsWith("OK:")) result.complete(status)
                    else result.completeExceptionally(IllegalStateException(
                        "${status.ifBlank { "安装进程未返回结果" }}。详情：${File(work, "jvm-launch.log").path}",
                    ))
                }
            }
            val connected = CompletableDeferred<Unit>()
            val released = CompletableDeferred<Unit>()
            val death = IBinder.DeathRecipient {
                installerReleaseUncertain = false
                released.complete(Unit)
            }
            val connection = object : ServiceConnection {
                private fun failed() {
                    result.completeExceptionally(IllegalStateException(
                        "安装进程异常退出。详情：${File(work, "jvm-launch.log").path}",
                    ))
                }
                override fun onServiceConnected(name: ComponentName, service: IBinder) {
                    try { service.linkToDeath(death, 0) }
                    catch (_: android.os.RemoteException) { released.complete(Unit) }
                    connected.complete(Unit)
                }
                override fun onServiceDisconnected(name: ComponentName) {
                    released.complete(Unit); connected.complete(Unit); failed()
                }
                override fun onBindingDied(name: ComponentName) { connected.complete(Unit); failed() }
                override fun onNullBinding(name: ComponentName) {
                    released.complete(Unit); connected.complete(Unit); failed()
                }
            }
            val request = Intent(context, LoaderInstallService::class.java)
                .putExtra("work", work.path)
                .putExtra(LoaderInstallService.EXTRA_COMPLETION, receiver)
            check(context.bindService(request, connection, Context.BIND_AUTO_CREATE)) { "无法启动独立安装进程" }
            try {
                withTimeout(300_000L) { result.await() }
            } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
                throw IllegalStateException("客户端处理阶段超时。详情：${File(work, "jvm-launch.log").path}", error)
            } finally {
                // Wait for the installer JVM process before releasing the instance file lease.
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    withTimeoutOrNull(10_000L) { connected.await() }
                    context.unbindService(connection)
                    if (withTimeoutOrNull(30_000L) { released.await() } == null) {
                        installerReleaseUncertain = true
                        released.invokeOnCompletion { installerReleaseUncertain = false }
                        error("加载器安装进程未释放")
                    }
                }
            }
        }
    }

    private fun objects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else List(array.length(), array::getJSONObject)
    private fun strings(array: JSONArray?): List<String> =
        if (array == null) emptyList() else List(array.length(), array::getString)
    private fun coordinate(name: String): String {
        val parts = name.substringBefore('@').split(':')
        check(parts.size in 3..4 && parts.all { it.matches(Regex("[A-Za-z0-9_+.-]+")) && it != "." && it != ".." })
        val (group, artifact, version) = parts
        val classifier = parts.getOrNull(3)?.let { "-$it" }.orEmpty()
        val extension = name.substringAfter('@', "jar")
        check(extension.matches(Regex("[A-Za-z0-9]+")))
        return "${group.replace('.', '/')}/$artifact/$version/$artifact-$version$classifier.$extension"
    }

    private fun artifactKey(name: String): String = name.split(':').let {
        "${it[0]}:${it[1]}:${it.getOrNull(3).orEmpty()}"
    }

    private fun under(root: File, path: String): File = File(root, path).canonicalFile.also {
        check(it.path.startsWith(root.canonicalPath + File.separator)) { "安装路径越界：$path" }
    }
}
