package com.zcl.client.download

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit
import java.net.URLEncoder

internal data class ModrinthHit(
    val projectId: String,
    val slug: String,
    val title: String,
    val description: String,
    val downloads: Long,
    val iconUrl: String? = null,
)

/**
 * Minimal Modrinth client for the download page: search, pick a compatible
 * version, install the primary file and follow required dependencies.
 */
internal object ModrinthClient {
    private const val API = "https://api.modrinth.com/v2"
    private const val USER_AGENT = "ZCL/0.2 (Android; Minecraft launcher)"

    suspend fun search(
        query: String,
        gameVersion: String,
        loader: String,
    ): List<ModrinthHit> = withContext(Dispatchers.IO) {
        val facets = JSONArray().apply {
            put(JSONArray().put("project_type:mod"))
            if (loader != "vanilla") put(JSONArray().put("categories:$loader"))
            put(JSONArray().put("versions:$gameVersion"))
        }
        val url = "$API/search?query=${encode(query)}&limit=20&facets=${encode(facets.toString())}"
        val root = JSONObject(fetch(url))
        val hits = root.optJSONArray("hits") ?: JSONArray()
        buildList {
            for (i in 0 until hits.length()) {
                val hit = hits.getJSONObject(i)
                add(
                    ModrinthHit(
                        projectId = hit.optString("project_id"),
                        slug = hit.optString("slug"),
                        title = hit.optString("title", hit.optString("slug")),
                        description = hit.optString("description"),
                        downloads = hit.optLong("downloads", 0),
                        iconUrl = hit.optString("icon_url").takeIf { it.startsWith("https://cdn.modrinth.com/") },
                    )
                )
            }
        }
    }

    suspend fun install(
        projectId: String,
        modsDir: File,
        gameVersion: String,
        loader: String,
        transfers: CoroutineDispatcher,
        parallel: Int,
        onProgress: (DownloadProgress) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        check(loader != "vanilla") { "请选择兼容的模组加载器实例" }
        modsDir.mkdirs()
        installProject(projectId, modsDir, gameVersion, loader, transfers, parallel, onProgress, HashSet())
    }

    private suspend fun installProject(
        projectId: String,
        modsDir: File,
        gameVersion: String,
        loader: String,
        transfers: CoroutineDispatcher,
        parallel: Int,
        onProgress: (DownloadProgress) -> Unit,
        visited: MutableSet<String>,
    ): Int {
        if (!visited.add(projectId)) return 0
        val version = withContext(transfers) { pickVersion(projectId, gameVersion, loader) }
            ?: throw DownloadException("没有适用于 Minecraft $gameVersion / $loader 的版本")
        val file = version.files.firstOrNull { it.primary } ?: version.files.firstOrNull()
            ?: throw DownloadException("${version.name} 没有可下载文件")
        check(file.filename.endsWith(".jar", ignoreCase = true) && file.filename == File(file.filename).name &&
            '/' !in file.filename && '\\' !in file.filename) { "Modrinth 返回了无效文件名" }
        val hash = checkNotNull(file.sha1) { "Modrinth 未提供 SHA-1 校验值" }
        val destination = File(modsDir, file.filename)
        check(destination.canonicalFile.parentFile == modsDir.canonicalFile) { "模组目标目录无效" }
        if (!destination.isFile || !DownloadSupport.sha1(destination).equals(hash, ignoreCase = true)) {
            onProgress(DownloadProgress("下载模组", 0, 1, 0, file.size, file.filename))
            ParallelDownloader.download(file.url, destination, hash, parallel, transfers, file.size) { done, total, rate ->
                onProgress(DownloadProgress("下载模组", 0, 1, done, total, file.filename, rate))
            }
        }
        var count = 1
        for (dependency in version.dependencies) {
            if (dependency.type != "required") continue
            val dependencyId = dependency.projectId ?: continue
            onProgress(DownloadProgress("查询模组依赖", 0, 0, 0, 0, dependencyId.take(8)))
            count += installProject(dependencyId, modsDir, gameVersion, loader, transfers, parallel, onProgress, visited)
        }
        return count
    }

    suspend fun compatibleName(slug: String, game: String, loader: String): String? = withContext(Dispatchers.IO) {
        require(slug in setOf("lithium", "ferrite-core", "modernfix"))
        pickVersion(slug, game, loader)?.takeIf { v -> v.files.any { it.sha1 != null && it.filename.endsWith(".jar") } }?.name
    }

    private suspend fun pickVersion(projectId: String, gameVersion: String, loader: String): Version? {
        val root = JSONArray(fetch("$API/project/$projectId/version"))
        val candidates = buildList {
            for (i in 0 until root.length()) {
                val item = root.getJSONObject(i)
                val versions = item.optJSONArray("game_versions") ?: continue
                val loaders = item.optJSONArray("loaders") ?: continue
                var versionMatches = false
                for (k in 0 until versions.length()) {
                    if (versions.optString(k) == gameVersion) versionMatches = true
                }
                if (!versionMatches) continue
                if (loader != "vanilla") {
                    var loaderMatches = false
                    for (k in 0 until loaders.length()) {
                        if (loaders.optString(k) == loader) loaderMatches = true
                    }
                    if (!loaderMatches) continue
                }
                val files = item.optJSONArray("files") ?: continue
                val parsedFiles = buildList {
                    for (j in 0 until files.length()) {
                        val file = files.getJSONObject(j)
                        add(
                            VersionFile(
                                filename = file.optString("filename"),
                                url = file.optString("url"),
                                sha1 = file.optJSONObject("hashes")?.optString("sha1")
                                    ?.takeIf { it.length == 40 },
                                primary = file.optBoolean("primary", false),
                                size = file.optLong("size", -1L),
                            )
                        )
                    }
                }
                if (parsedFiles.isEmpty()) continue
                val dependencies = ArrayList<Dependency>()
                item.optJSONArray("dependencies")?.let { deps ->
                    for (j in 0 until deps.length()) {
                        val dep = deps.getJSONObject(j)
                        dependencies += Dependency(
                            projectId = dep.optString("project_id").takeIf { it.isNotBlank() },
                            type = dep.optString("dependency_type", "optional"),
                        )
                    }
                }
                add(
                    Version(
                        name = item.optString("name", item.optString("version_number")),
                        files = parsedFiles,
                        dependencies = dependencies,
                    )
                )
            }
        }
        // The Modrinth endpoint returns newest first.
        return candidates.firstOrNull()
    }

    // Share the connection pool across searches and dependency lookups.
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private suspend fun fetch(url: String): String = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        val call = http.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        if (!it.isSuccessful) throw DownloadException("Modrinth 请求失败：HTTP ${it.code}")
                        it.body?.string() ?: throw DownloadException("Modrinth 返回了空响应")
                    }
                }
                result.fold({ continuation.resume(it) }, { continuation.resumeWithException(it) })
            }
        })
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private data class Version(
        val name: String,
        val files: List<VersionFile>,
        val dependencies: List<Dependency>,
    )

    private data class VersionFile(
        val filename: String,
        val url: String,
        val sha1: String?,
        val primary: Boolean,
        val size: Long,
    )

    private data class Dependency(val projectId: String?, val type: String)
}
