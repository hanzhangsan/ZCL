package com.zcl.client.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicReference

/**
 * Downloads the server-hosted mod manifest and installs the jars it lists.
 *
 * Files are downloaded in parallel too: the total connection budget is split
 * between up to 8 active files, and each file splits its share into HTTP Range
 * slices. A single missing file gets the whole budget for its slices; a large
 * set of files gets several files at once. Larger files are submitted first.
 */
object ModImporter {
    const val DEFAULT_PARALLEL = 64
    private const val MAX_ACTIVE_FILES = 8

    data class Result(
        val name: String,
        val total: Int,
        val installed: Int,
        val skipped: Int,
    )

    internal data class Entry(
        val file: String,
        val url: String,
        val sha1: String?,
        val size: Long,
    )

    internal data class Manifest(
        val name: String, val game: String, val loader: String, val loaderVersion: String?, val entries: List<Entry>,
    )

    internal fun manifestAddress(value: String): String {
        val address = java.net.URI(value.trim()).normalize()
        check(address.host != null && address.rawUserInfo == null && address.rawFragment == null &&
            (address.scheme == "https" || address.scheme == "http" && address.host == "134.175.186.87")) {
            "请输入 HTTPS 清单链接"
        }
        return address.toASCIIString()
    }

    internal suspend fun read(manifestUrl: String, onRetry: () -> Unit): Manifest = withContext(Dispatchers.IO) {
        val url = manifestAddress(manifestUrl)
        val manifest = JSONObject(DownloadSupport.fetchCloudManifest(url, onRetry))
        val schema = manifest.optInt("schema", 0)
        if (schema != 1) {
            throw IllegalStateException("不支持的清单版本: $schema")
        }
        val array = manifest.optJSONArray("mods")
            ?: throw IllegalStateException("清单缺少 mods 数组")
        val name = manifest.optString("name", "服务器配置")
        val entries = ArrayList<Entry>(array.length())
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val file = item.optString("file").trim()
            if (!file.endsWith(".jar") || file.contains('/') || file.contains('\\')) {
                throw IllegalStateException("清单包含非法文件名: $file")
            }
            val link = item.optString("url").trim()
            check(link.isNotEmpty()) { "清单缺少下载地址: $file" }
            val resolved = java.net.URI(url).resolve(link).toASCIIString()
            entries += Entry(
                file = file,
                url = manifestAddress(resolved),
                sha1 = item.optString("sha1").trim().ifEmpty { null }?.also {
                    check(it.matches(Regex("[0-9A-Fa-f]{40}"))) { "清单 SHA-1 无效: $file" }
                },
                size = item.optLong("size", 0L).coerceAtLeast(0L),
            )
        }

        check(entries.distinctBy { it.file }.size == entries.size) { "清单包含重复文件名" }

        Manifest(name, manifest.getString("game"), manifest.getString("loader").lowercase(),
            manifest.optString("loaderVersion").ifBlank { null }, entries)
    }

    internal suspend fun install(
        gameDir: File, parallel: Int, onProgress: (DownloadProgress) -> Unit,
        manifest: Manifest, transfers: kotlinx.coroutines.CoroutineDispatcher,
    ): Result = withContext(Dispatchers.IO) {
        val (name, _, _, _, entries) = manifest
        val modsDir = File(gameDir, "mods").apply { mkdirs() }
        val total = entries.size
        var skippedBytes = 0L
        val pending = ArrayList<Entry>()
        for (entry in entries) {
            val dst = File(modsDir, entry.file)
            if (dst.isFile && (entry.size <= 0 || dst.length() == entry.size) && (entry.sha1 == null || DownloadSupport.sha1(dst).equals(entry.sha1, ignoreCase = true))) {
                skippedBytes += entry.size.takeIf { it > 0 } ?: dst.length()
            } else {
                pending += entry
            }
        }
        // Start the largest files first; the outer pool fills with them.
        pending.sortByDescending { it.size }
        val totalBytes = skippedBytes + pending.sumOf { it.size }
        val skippedCount = total - pending.size

        if (pending.isEmpty()) {
            val done = maxOf(totalBytes, skippedBytes)
            onProgress(DownloadProgress("导入完成", total, total, done, done, "", 0L))
            return@withContext Result(name, total, 0, skippedCount)
        }

        val budget = parallel.coerceIn(1, 128)
        val activeFiles = minOf(MAX_ACTIVE_FILES, pending.size, budget)
        val parts = AtomicLongArray(pending.size)
        val completed = AtomicInteger(0)
        val latest = AtomicReference(pending.first().file)
        val transferred = java.util.concurrent.atomic.AtomicLong()
        val rate = TransferRate(smooth = false)

        fun report() {
            rate.sample(transferred.get()) { speed ->
                val current = skippedBytes + (0 until pending.size).sumOf { parts.get(it) }
                onProgress(DownloadProgress("下载模组", skippedCount + completed.get(), total,
                    current, maxOf(totalBytes, current), latest.get(), speed))
            }
        }

        onProgress(
            DownloadProgress(
                "下载模组", skippedCount, total, skippedBytes,
                maxOf(totalBytes, skippedBytes),
                if (pending.size > 1) "${pending.size} 个文件并行" else pending.first().file,
                0L,
            )
        )

        val failures = ConcurrentLinkedQueue<Exception>()
        coroutineScope {
            val status = launch {
                while (true) {
                    delay(1_000)
                    report()
                }
            }
            try {
                val next = AtomicInteger(0)
                List(activeFiles) { worker ->
                    val slicesPerFile = budget / activeFiles + if (worker < budget % activeFiles) 1 else 0
                    async {
                        while (true) {
                            val index = next.getAndIncrement()
                            val entry = pending.getOrNull(index) ?: break
                            val dst = File(modsDir, entry.file)
                            try {
                                latest.set(entry.file)
                                ParallelDownloader.download(entry.url, dst, entry.sha1, slicesPerFile, transfers, entry.size,
                                    onNetworkBytes = { transferred.addAndGet(it.toLong()) }) { fileDone, _, _ ->
                                    parts.set(index, fileDone)
                                }
                                parts.set(index, dst.length())
                                File(modsDir, "${entry.file}.disabled").delete()
                                completed.incrementAndGet()
                            } catch (error: Exception) {
                                if (error is CancellationException) throw error
                                failures.add(IllegalStateException("${entry.file}: ${error.message}", error))
                            }
                        }
                    }
                }.awaitAll()
            } finally {
                status.cancel()
            }
        }
        if (failures.isNotEmpty()) {
            throw IllegalStateException("已安装 ${completed.get()} 个，${failures.size} 个下载失败："
                    + failures.joinToString("；") { it.message.orEmpty() }, failures.peek())
        }
        var finalBytes = skippedBytes
        for (i in pending.indices) finalBytes += parts.get(i)
        val done = maxOf(totalBytes, finalBytes)
        onProgress(DownloadProgress("导入完成", total, total, done, done, "", 0L))
        Result(name, total, pending.size, skippedCount)
    }

}
