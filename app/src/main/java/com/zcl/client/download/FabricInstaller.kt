package com.zcl.client.download

import android.content.Context
import com.zcl.client.Instance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Installs the pinned Fabric stack from official sources at runtime.
 * The Fabric loader/ASM/mixin jars are bundled in assets (the Maven CDN is
 * unreliable on mobile networks). Fabric API and Sodium come from Modrinth.
 * SHA-1 is checked when the source publishes it.
 */
object FabricInstaller {
    private const val LOADER = "0.20.1"
    private const val GAME = "26.3"
    private const val API_VERSION = "lPHkrIVF"
    private const val SODIUM_VERSION = "tFcTKXDx"

    private data class Task(
        val label: String,
        val url: String,
        val dst: File,
        val sha1: String?,
        val asset: String? = null,
        val size: Long = -1,
    )

    internal suspend fun install(
        context: Context,
        instance: Instance,
        onProgress: (DownloadProgress) -> Unit,
        pool: kotlinx.coroutines.CoroutineDispatcher,
        parallel: Int,
        includeMods: Boolean,
    ) = withContext(Dispatchers.IO) {
        val gameDir = instance.rootDir
        val gameVersion = instance.versionId
        val loaderVersion = instance.loaderVersion.ifBlank { LOADER }
        val loaderLibraries = File(gameDir, ".zcl-loader/libraries")
        val tasks = ArrayList<Task>()
        val coordinates = HashSet<String>()
        val profile = run {
            val profileUrl = "https://meta.fabricmc.net/v2/versions/loader/$gameVersion/$loaderVersion/profile/json"
            onProgress(DownloadProgress("读取 Fabric 配置", 0, 0, 0, 0, "加载器 $loaderVersion"))
            val profile = JSONObject(DownloadMirrors.metadata(profileUrl) { JSONObject(it).getJSONArray("libraries") })

            val libraries = profile.getJSONArray("libraries")
            for (i in 0 until libraries.length()) {
                val lib = libraries.getJSONObject(i)
                val name = lib.optString("name")
                val base = lib.optString("url", "https://maven.fabricmc.net/").trimEnd('/')
                if (name.isBlank()) continue
                val path = mavenPath(name)
                coordinates += name.substringBeforeLast(':')
                val assetPath = "fabric-loader/libraries/$path"
                val bundled = assetExists(context, assetPath)
                val url = "$base/$path"
                val sha1 = if (bundled) {
                    null
                } else {
                    runCatching { DownloadSupport.fetchText("$url.sha1").trim().split(' ')[0] }
                        .getOrNull()
                        ?.takeIf { it.length == 40 }
                }
                tasks += Task(
                    name.substringAfterLast(':'), url, File(loaderLibraries, path), sha1,
                    if (bundled) assetPath else null,
                )
            }

            val intermediary = "net.fabricmc:intermediary:$gameVersion"
            val intermediaryPath = mavenPath(intermediary)
            val intermediaryAsset = "fabric-loader/libraries/$intermediaryPath"
            if (tasks.none { it.dst == File(loaderLibraries, intermediaryPath) }) tasks += Task(
                "intermediary",
                "https://maven.fabricmc.net/$intermediaryPath",
                File(loaderLibraries, intermediaryPath),
                null,
                if (assetExists(context, intermediaryAsset)) intermediaryAsset else null,
            )
            profile
        }
        val classpath = tasks.map { it.dst }.toMutableList()
        val libraries = JSONObject(File(instance.runtimeDir, "versions/$gameVersion/$gameVersion.json").readText())
            .getJSONArray("libraries")
        for (index in 0 until libraries.length()) {
            val library = libraries.getJSONObject(index)
            if (!VersionDownloader.allowedByRules(library.optJSONArray("rules")) ||
                library.getString("name").substringBeforeLast(':') in coordinates) continue
            val path = library.optJSONObject("downloads")?.optJSONObject("artifact")?.optString("path").orEmpty()
            if (path.isNotBlank()) classpath += File(instance.librariesDir, path)
        }
        classpath.add(0, instance.clientJar)
        instance.modsDir.mkdirs()
        // The pinned Modrinth builds target 26.3; for other game versions only
        // the loader profile is installed and mods are chosen by the user.
        val versions = when {
            !includeMods || gameVersion != GAME -> emptyList()
            else -> listOf(API_VERSION, SODIUM_VERSION)
        }
        for (versionId in versions) {
            val json = JSONObject(DownloadSupport.fetchText("https://api.modrinth.com/v2/version/$versionId"))
            val file = json.getJSONArray("files").getJSONObject(0)
            val filename = file.getString("filename")
            val sha1 = file.optJSONObject("hashes")?.optString("sha1")?.takeIf { it.length == 40 }
            tasks += Task(filename, file.getString("url"), File(gameDir, "mods/$filename"), sha1,
                size = file.optLong("size", -1))
        }

        var done = 0
        for (task in tasks) {
            onProgress(DownloadProgress("安装 Fabric", done, tasks.size, 0, 0, task.label))
            if (task.asset != null) {
                task.dst.parentFile?.mkdirs()
                context.assets.open(task.asset).use { input ->
                    FileOutputStream(task.dst).use { output -> input.copyTo(output) }
                }
            } else {
                if (!task.dst.isFile || task.size > 0 && task.dst.length() != task.size ||
                    task.sha1 != null && !DownloadSupport.sha1(task.dst).equals(task.sha1, true)) {
                    var phase = "安装 Fabric"
                    DownloadMirrors.file(task.url, task.dst, task.sha1, task.size, parallel, pool, {
                        phase = "回退官方源"
                        onProgress(DownloadProgress(phase, done, tasks.size, 0, 0, task.label))
                    }) { received, total, speed ->
                        onProgress(DownloadProgress(phase, done, tasks.size, received, total, task.label, speed))
                    }
                }
            }
            done++
        }
        check(classpath.all(File::isFile)) { "Fabric 启动依赖缺失" }
        val draft = File(gameDir, ".zcl-loader/launch.tmp")
        draft.writeText(JSONObject().apply {
            put("game", gameVersion)
            put("loader", "fabric")
            put("loaderVersion", loaderVersion)
            put("main", profile.getString("mainClass"))
            put("classpath", JSONArray(classpath.distinct().map(File::getPath)))
            put("jvm", JSONArray())
            put("args", JSONArray())
        }.toString())
        DownloadSupport.replace(draft, File(gameDir, "zcl-loader.json"))
        onProgress(DownloadProgress("Fabric 安装完成", tasks.size, tasks.size, 0, 0, ""))
    }

    private fun assetExists(context: Context, path: String): Boolean =
        runCatching {
            context.assets.open(path).use { }
            true
        }.getOrDefault(false)

    private fun mavenPath(name: String): String {
        val parts = name.split(':')
        val group = parts[0]
        val artifact = parts[1]
        val version = parts[2]
        return group.replace('.', '/') + "/" + artifact + "/" + version + "/" + artifact + "-" + version + ".jar"
    }
}
