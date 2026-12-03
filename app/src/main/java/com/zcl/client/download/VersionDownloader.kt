package com.zcl.client.download

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong

class DownloadException(message: String) : Exception(message)

data class DownloadProgress(
    val phase: String,
    val doneFiles: Int,
    val totalFiles: Int,
    val doneBytes: Long,
    val totalBytes: Long,
    val current: String,
    val bytesPerSecond: Long = 0L,
) {
    val fraction: Float
        get() = if (totalBytes > 0) (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

private data class DownloadTask(
    val label: String,
    val url: String,
    val dst: File,
    val sha1: String?,
    val size: Long,
)

/**
 * Runtime 26.3 installer: version manifest -> client jar, libraries, asset
 * index and content-addressed asset objects. Files are verified by SHA-1,
 * partial downloads resume via Range and a .part file. All transfers share
 * the installation connection budget.
 */
object VersionDownloader {
    private const val MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
    private const val ASSET_BASE = "https://resources.download.minecraft.net"
    private const val USER_AGENT = "ZCL/0.1 (Android; Minecraft 26.3)"

    suspend fun download(
        versionId: String,
        gameDir: File,
        parallel: Int,
        onProgress: (DownloadProgress) -> Unit,
        runtimeDir: File = gameDir,
        clientJar: File = File(gameDir, "client.jar"),
        pool: CoroutineDispatcher? = null,
    ): Unit = withContext(Dispatchers.IO) {
        if (pool == null) {
            downloadConnections(parallel).use { download(versionId, gameDir, parallel, onProgress, runtimeDir, clientJar, it) }
            return@withContext
        }
        gameDir.mkdirs()
        runtimeDir.mkdirs()
        clientJar.parentFile?.mkdirs()

        report(onProgress, "正在读取版本清单", 0, 0, 0, 0, "")
        val manifest = JSONObject(DownloadMirrors.metadata(MANIFEST_URL) {
            val entries = JSONObject(it).getJSONArray("versions")
            check((0 until entries.length()).any { index ->
                val entry = entries.getJSONObject(index)
                entry.optString("id") == versionId && entry.optString("url").isNotBlank()
            }) { "版本 $versionId 不在版本清单中" }
        })
        val versions = manifest.getJSONArray("versions")
        var versionUrl: String? = null
        var versionSha1 = ""
        for (i in 0 until versions.length()) {
            val entry = versions.getJSONObject(i)
            if (entry.optString("id") == versionId) {
                versionUrl = entry.optString("url")
                versionSha1 = entry.optString("sha1")
                break
            }
        }
        if (versionUrl.isNullOrBlank()) {
            throw DownloadException("版本 $versionId 不在 Mojang 清单中")
        }

        report(onProgress, "正在读取版本 JSON", 0, 0, 0, 0, "")
        val versionJsonText = DownloadMirrors.metadata(versionUrl) {
            if (versionSha1.isNotBlank()) {
                val digest = java.security.MessageDigest.getInstance("SHA-1").digest(it.toByteArray(Charsets.UTF_8))
                check(digest.joinToString("") { byte -> "%02x".format(byte) }.equals(versionSha1, true)) {
                    "版本 JSON 校验失败"
                }
            }
            val data = JSONObject(it)
            check(data.optString("id") == versionId)
            data.getJSONObject("downloads").getJSONObject("client")
            data.getJSONObject("assetIndex")
        }
        val versionJson = File(runtimeDir, "versions/$versionId/$versionId.json")
        versionJson.parentFile?.mkdirs()
        versionJson.writeText(versionJsonText)
        val version = JSONObject(versionJsonText)

        val fileTasks = ArrayList<DownloadTask>(256)
        val client = version.optJSONObject("downloads")?.optJSONObject("client")
            ?: throw DownloadException("版本 JSON 缺少客户端下载信息")
        fileTasks += DownloadTask(
            label = "client.jar",
            url = client.getString("url"),
            dst = clientJar,
            sha1 = client.optString("sha1").ifBlank { null },
            size = client.optLong("size", -1),
        )

        val libraries = version.optJSONArray("libraries") ?: JSONArray()
        for (i in 0 until libraries.length()) {
            val lib = libraries.getJSONObject(i)
            if (!allowedByRules(lib.optJSONArray("rules"))) continue
            val artifact = lib.optJSONObject("downloads")?.optJSONObject("artifact") ?: continue
            val path = artifact.optString("path")
            val url = artifact.optString("url")
            if (path.isBlank() || url.isBlank()) continue
            fileTasks += DownloadTask(
                label = path.substringAfterLast('/'),
                url = url,
                dst = File(runtimeDir, "libraries/$path"),
                sha1 = artifact.optString("sha1").ifBlank { null },
                size = artifact.optLong("size", -1),
            )
        }

        val assetIndex = version.optJSONObject("assetIndex")
            ?: throw DownloadException("版本 JSON 缺少 assetIndex")
        val indexId = assetIndex.optString("id", versionId)
        val indexDst = File(runtimeDir, "assets/indexes/$indexId.json")
        val indexTask = DownloadTask(
            label = "assets index $indexId",
            url = assetIndex.getString("url"),
            dst = indexDst,
            sha1 = assetIndex.optString("sha1").ifBlank { null },
            size = assetIndex.optLong("size", -1),
        )

        // The index is small and needed before the objects can be enumerated.
        var indexPhase = "正在下载资源索引"
        fun indexProgress(bytes: Long = 0, speed: Long = 0) {
            onProgress(DownloadProgress(indexPhase, 0, 1, bytes, maxOf(bytes, indexTask.size), "indexes/$indexId.json", speed))
        }
        indexProgress()
        val indexBytes = try {
            downloadOne(indexTask, pool, 1, fallback = {
                indexPhase = "资源索引 · 回退官方源"
                indexProgress()
            }, requestTimeoutMillis = 8_000, onBytes = ::indexProgress)
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            throw DownloadException("资源索引 $indexId 下载失败：${error.message}")
        }
        onProgress(DownloadProgress("资源索引已校验", 1, 1, indexBytes, indexBytes, "indexes/$indexId.json"))
        val objects = JSONObject(indexDst.readText()).getJSONObject("objects")
        val names = objects.keys()
        val objectTasks = ArrayList<DownloadTask>(objects.length())
        while (names.hasNext()) {
            val name = names.next()
            val obj = objects.getJSONObject(name)
            val hash = obj.optString("hash")
            if (hash.length < 2) continue
            val prefix = hash.substring(0, 2)
            objectTasks += DownloadTask(
                label = name,
                url = "$ASSET_BASE/$prefix/$hash",
                dst = File(runtimeDir, "assets/objects/$prefix/$hash"),
                sha1 = hash,
                size = obj.optLong("size", -1),
            )
        }

        val totalFiles = fileTasks.size + 1 + objectTasks.size
        val totalBytes = (fileTasks.sumOf { if (it.size > 0) it.size else 0L } +
            (if (indexTask.size > 0) indexTask.size else 0L) +
            objectTasks.sumOf { if (it.size > 0) it.size else 0L })
        val doneBytes = AtomicLong(indexBytes)
        val doneFiles = AtomicLong(1)
        val transferred = AtomicLong()
        val latest = java.util.concurrent.atomic.AtomicReference("")
        val rate = TransferRate(smooth = false)
        val failed = java.util.concurrent.ConcurrentLinkedQueue<Exception>()
        val workers = parallel.coerceIn(1, 128)
        val mirrorSession = DownloadMirrors.Session()
        val fallingBack = java.util.concurrent.ConcurrentHashMap.newKeySet<File>()

        val channel = Channel<DownloadTask>(capacity = 128)
        coroutineScope {
            val status = launch {
                while (true) {
                    delay(1_000)
                    rate.sample(transferred.get()) { speed ->
                        onProgress(DownloadProgress(
                            if (fallingBack.isEmpty()) "正在下载游戏文件" else "回退官方源",
                            doneFiles.get().toInt(), totalFiles,
                            doneBytes.get().coerceIn(0, totalBytes), totalBytes, latest.get(), speed,
                        ))
                    }
                }
            }
            try {
                val jobs = List(workers) {
                    launch {
                        for (task in channel) {
                            var received = 0L
                            try {
                                val slices = if (task.size > 1024 * 1024) workers else 1
                                latest.set(task.label)
                                val completed = downloadOne(task, pool, slices, fallback = {
                                    fallingBack.add(task.dst)
                                }, session = mirrorSession, onNetworkBytes = { transferred.addAndGet(it.toLong()) }) { bytes, _ ->
                                    doneBytes.addAndGet(bytes - received)
                                    received = bytes
                                }
                                doneBytes.addAndGet(completed - received)
                                received = 0
                                doneFiles.incrementAndGet()
                            } catch (error: Exception) {
                                if (error is kotlinx.coroutines.CancellationException) throw error
                                failed.add(DownloadException(task.label + "：" + error.message))
                            } finally {
                                doneBytes.addAndGet(-received)
                                fallingBack.remove(task.dst)
                            }
                        }
                    }
                }
                for (task in fileTasks) channel.send(task)
                for (task in objectTasks) channel.send(task)
                channel.close()
                jobs.forEach { it.join() }
            } finally {
                status.cancel()
            }
        }
        if (failed.isNotEmpty()) {
            val details = failed.joinToString("\n") { it.message.orEmpty() }
            val report = File(gameDir, "download-failures.txt")
            report.writeText(details)
            throw DownloadException("${failed.size} 个游戏文件下载失败：${failed.take(8).joinToString("；") { it.message.orEmpty() }}\n完整列表：${report.path}")
        }

        File(gameDir, "download-failures.txt").delete()
        onProgress(
            DownloadProgress(
                phase = "已完成",
                doneFiles = totalFiles,
                totalFiles = totalFiles,
                doneBytes = doneBytes.get(),
                totalBytes = totalBytes,
                current = "",
            )
        )
    }

    private fun report(
        onProgress: (DownloadProgress) -> Unit,
        phase: String,
        doneFiles: Int,
        totalFiles: Int,
        doneBytes: Long,
        totalBytes: Long,
        current: String,
    ) {
        onProgress(DownloadProgress(phase, doneFiles, totalFiles, doneBytes, totalBytes, current))
    }

    internal fun allowedByRules(rules: JSONArray?): Boolean {
        if (rules == null) return true
        var allowed = false
        for (i in 0 until rules.length()) {
            val rule = rules.getJSONObject(i)
            val action = rule.optString("action", "allow")
            var matches = true
            val os = rule.optJSONObject("os")
            if (os != null) {
                val name = os.optString("name")
                if (name.isNotBlank() && name != "linux") matches = false
                val arch = os.optString("arch")
                if (arch.isNotBlank() && arch != "aarch64" && arch != "arm64") matches = false
            }
            if (rule.has("features")) matches = false
            if (matches) allowed = action == "allow"
        }
        return allowed
    }

    private suspend fun downloadOne(
        task: DownloadTask, transfers: CoroutineDispatcher, slices: Int, fallback: () -> Unit,
        requestTimeoutMillis: Int? = null,
        session: DownloadMirrors.Session? = null,
        onNetworkBytes: (Int) -> Unit = {},
        onBytes: (Long, Long) -> Unit,
    ): Long {
        val dst = task.dst
        if (!dst.isFile || (task.size > 0 && dst.length() != task.size) ||
            (task.sha1 != null && !DownloadSupport.sha1(dst).equals(task.sha1, ignoreCase = true))) {
            DownloadMirrors.file(
                task.url, dst, task.sha1, task.size, slices, transfers, fallback,
                requestTimeoutMillis = requestTimeoutMillis, session = session, onNetworkBytes = onNetworkBytes,
            ) { done, _, speed ->
                onBytes(done, speed)
            }
        }
        return dst.length()
    }
}
