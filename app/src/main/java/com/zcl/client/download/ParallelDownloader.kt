package com.zcl.client.download

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.BitSet
import java.util.Properties
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class DownloadHttpException(val status: Int, val retryAfter: Long?) : IOException("HTTP $status")

object ParallelDownloader {
    private const val MIN_CHUNK = 1024L * 1024
    private const val MAX_CHUNKS = 4096
    private const val BUFFER = 64 * 1024

    private class RangeRejected(message: String) : IOException(message)

    private data class Probe(val total: Long, val validator: String?)
    private data class Segment(val start: Long, val end: Long) {
        val size get() = end - start + 1
    }

    internal suspend fun download(
        url: String,
        dst: File,
        sha1: String?,
        parallel: Int,
        transfers: CoroutineDispatcher,
        expectedSize: Long = -1,
        requestTimeoutMillis: Int? = null,
        onNetworkBytes: (Int) -> Unit = {},
        allowRangeRecovery: Boolean = true,
        onProgress: (done: Long, total: Long, bytesPerSecond: Long) -> Unit,
    ) {
        val part = File(dst.parentFile, "${dst.name}.part")
        val journal = File(dst.parentFile, "${dst.name}.part.ranges")
        dst.parentFile?.mkdirs()
        val sliced = try {
            val probe = if (expectedSize in 1..MIN_CHUNK) null else withContext(transfers) {
                val connection = open(url, "bytes=0-0", requestTimeoutMillis = requestTimeoutMillis)
                try {
                    val status = connection.responseCode
                    if (status == HttpURLConnection.HTTP_PARTIAL) {
                        val range = connection.getHeaderField("Content-Range")
                        val total = range?.takeIf { it.startsWith("bytes 0-0/") }?.substringAfter('/')?.toLongOrNull()
                        if (total == null || total <= 0 || (expectedSize > 0 && total != expectedSize)) {
                            throw RangeRejected("分片探测长度不匹配：$range")
                        }
                        val validator = connection.getHeaderField("ETag")?.trim()
                            ?.takeIf { it.length >= 2 && it.first() == '"' && it.last() == '"' }
                            ?: connection.getHeaderField("Last-Modified")
                        if (sha1 != null || validator != null) Probe(total, validator) else null
                    } else if (status == HttpURLConnection.HTTP_OK) {
                        null
                    } else if (status == 416) {
                        throw RangeRejected("源站拒绝分片探测：HTTP $status")
                    } else {
                        throw responseError(connection, status)
                    }
                } finally {
                    connection.disconnect()
                }
            }
            if (probe != null) {
                downloadRanges(url, part, journal, probe, sha1, parallel, transfers, requestTimeoutMillis, onNetworkBytes, onProgress)
            }
            probe != null
        } catch (error: RangeRejected) {
            if (!allowRangeRecovery) throw error
            false
        }

        // Keep verified ranges while an ordinary GET is in flight. A failed stream can
        // be retried without erasing their journal or making them look complete.
        val candidate = if (sliced) part else File(dst.parentFile, "${dst.name}.part.stream")
        if (!sliced) withContext(transfers) {
            downloadStream(url, candidate, expectedSize, requestTimeoutMillis, onNetworkBytes, onProgress)
        }
        // Hashing and promotion do not consume a network connection slot.
        withContext(Dispatchers.IO) {
            if ((expectedSize > 0 && candidate.length() != expectedSize) ||
                (sha1 != null && !DownloadSupport.sha1(candidate).equals(sha1, ignoreCase = true))) {
                if (sliced) journal.delete()
                candidate.delete()
                throw IOException("SHA-1 校验失败: ${dst.name}")
            }
            DownloadSupport.replace(candidate, dst)
            journal.delete()
            part.delete()
        }
    }

    private suspend fun downloadRanges(
        url: String,
        part: File,
        journal: File,
        probe: Probe,
        sha1: String?,
        parallel: Int,
        transfers: CoroutineDispatcher,
        requestTimeoutMillis: Int?,
        onNetworkBytes: (Int) -> Unit,
        onProgress: (Long, Long, Long) -> Unit,
    ) {
        val total = probe.total
        val chunk = maxOf(MIN_CHUNK, (total - 1) / MAX_CHUNKS + 1)
        val segments = List(((total - 1) / chunk + 1).toInt()) { index ->
            val start = index * chunk
            Segment(start, start + minOf(chunk, total - start) - 1)
        }
        val identity = sha1?.lowercase() ?: probe.validator
        val journalSource = if (sha1 == null) url else "sha1"
        val completed = readJournal(journal, part, total, identity, journalSource, chunk, segments.size)
        if (completed.isEmpty) {
            journal.delete()
            part.delete()
        }
        val done = AtomicLong(segments.indices.filter(completed::get).sumOf { segments[it].size })
        val networkBytes = AtomicLong()
        val report = TransferRate()
        fun progress(force: Boolean = false) {
            report.sample(networkBytes.get(), force) { speed -> onProgress(done.get(), total, speed) }
        }
        progress(force = true)

        val pending = segments.indices.filterNot(completed::get)
        if (pending.isEmpty()) return
        RandomAccessFile(part, "rw").use { file ->
            file.setLength(total)
            val channel = file.channel
            val next = AtomicInteger()
            coroutineScope {
                List(minOf(parallel.coerceIn(1, 128), pending.size)) {
                    async {
                        while (true) {
                            val index = pending.getOrNull(next.getAndIncrement()) ?: break
                            val segment = segments[index]
                            var position = segment.start
                            repeat(3) { attempt ->
                                if (position > segment.end) return@repeat
                                try {
                                    withContext(transfers) {
                                        // A trusted content hash keeps fragments safe across validators and mirrors.
                                        // Some CDNs return a full response for If-Range even with the probed ETag.
                                        val validator = if (sha1 == null) probe.validator else null
                                        val connection = open(url, "bytes=$position-${segment.end}", validator, requestTimeoutMillis)
                                        try {
                                            val expected = "bytes $position-${segment.end}/$total"
                                            val status = connection.responseCode
                                            val range = connection.getHeaderField("Content-Range")
                                            if (status == 416 || (status in 200..299 &&
                                                    (status != HttpURLConnection.HTTP_PARTIAL || range != expected))) {
                                                throw RangeRejected("分片不匹配：期望 $expected，收到 HTTP $status ${range.orEmpty()}")
                                            }
                                            if (status != HttpURLConnection.HTTP_PARTIAL) throw responseError(connection, status)
                                            val length = connection.contentLengthLong
                                            if (length >= 0 && length != segment.end - position + 1) {
                                                throw RangeRejected("分片 Content-Length 不匹配：$length")
                                            }
                                            connection.inputStream.use { input ->
                                                val buffer = ByteArray(BUFFER)
                                                while (true) {
                                                    currentCoroutineContext().ensureActive()
                                                    val read = input.read(buffer)
                                                    if (read < 0) break
                                                    onNetworkBytes(read)
                                                    if (read > segment.end - position + 1) throw RangeRejected("分片超出范围")
                                                    val bytes = ByteBuffer.wrap(buffer, 0, read)
                                                    while (bytes.hasRemaining()) {
                                                        val written = channel.write(bytes, position)
                                                        if (written <= 0) throw IOException("分片写入失败")
                                                        position += written
                                                    }
                                                    networkBytes.addAndGet(read.toLong())
                                                    done.addAndGet(read.toLong())
                                                    progress()
                                                }
                                            }
                                            if (position <= segment.end) throw IOException("分片不完整")
                                        } finally {
                                            connection.disconnect()
                                        }
                                    }
                                } catch (error: IOException) {
                                    currentCoroutineContext().ensureActive()
                                    if (error is RangeRejected) throw error
                                    if (error is DownloadHttpException && (error.status == 429 || error.status == 503)) throw error
                                    if (position > segment.end) {
                                        done.addAndGet(segment.start - position)
                                        position = segment.start
                                    }
                                    // Continue from the last written byte on the next attempt.
                                    if (attempt == 2) throw error
                                    delay(500L * (attempt + 1))
                                }
                            }
                            withContext(Dispatchers.IO) {
                                synchronized(completed) {
                                    if (identity != null) channel.force(false)
                                    completed.set(index)
                                    if (identity != null) writeJournal(journal, total, identity, journalSource, chunk, completed)
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
            channel.force(true)
        }
        progress(force = true)
    }

    private fun readJournal(
        journal: File, part: File, total: Long, identity: String?, url: String, chunk: Long, count: Int,
    ): BitSet {
        if (identity == null || part.length() != total || !journal.isFile || journal.length() > 65_536) return BitSet()
        return try {
            val values = Properties()
            journal.inputStream().use(values::load)
            if (values.getProperty("identity") != identity || values.getProperty("url") != url ||
                values.getProperty("total") != total.toString() || values.getProperty("chunk") != chunk.toString()) {
                return BitSet()
            }
            val bits = BitSet()
            for (value in values.getProperty("completed", "").split(',')) {
                val index = value.toIntOrNull() ?: continue
                if (index in 0 until count) bits.set(index)
            }
            bits
        } catch (_: IOException) {
            BitSet()
        } catch (_: IllegalArgumentException) {
            BitSet()
        }
    }

    private fun writeJournal(journal: File, total: Long, identity: String, url: String, chunk: Long, complete: BitSet) {
        val values = Properties().apply {
            setProperty("identity", identity)
            setProperty("url", url)
            setProperty("total", total.toString())
            setProperty("chunk", chunk.toString())
            setProperty("completed", complete.stream().toArray().joinToString(","))
        }
        val temporary = File(journal.parentFile, "${journal.name}.tmp")
        try {
            FileOutputStream(temporary).use { output ->
                values.store(output, null)
                output.fd.sync()
            }
            DownloadSupport.replace(temporary, journal)
        } finally {
            temporary.delete()
        }
    }

    private suspend fun downloadStream(
        url: String, part: File, expectedSize: Long, requestTimeoutMillis: Int?, onNetworkBytes: (Int) -> Unit,
        onProgress: (Long, Long, Long) -> Unit,
    ) {
        val connection = open(url, null, requestTimeoutMillis = requestTimeoutMillis)
        try {
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw responseError(connection, status)
            val total = connection.contentLengthLong
            if (expectedSize > 0 && total >= 0 && total != expectedSize) {
                throw IOException("整文件长度不匹配：期望 $expectedSize，收到 $total")
            }
            val rate = TransferRate()
            var done = 0L
            onProgress(0L, total.coerceAtLeast(0L), 0L)
            FileOutputStream(part).use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        onNetworkBytes(read)
                        output.write(buffer, 0, read)
                        done += read
                        rate.sample(done) { speed -> onProgress(done, maxOf(total, done), speed) }
                    }
                }
            }
            if (total >= 0 && done != total) throw IOException("文件下载不完整")
            onProgress(done, maxOf(total, done), 0)
        } finally {
            connection.disconnect()
        }
    }

    private fun responseError(connection: HttpURLConnection, status: Int) =
        DownloadHttpException(status, connection.getHeaderField("Retry-After")?.toLongOrNull())

    private fun open(
        url: String, range: String?, validator: String? = null, requestTimeoutMillis: Int? = null,
    ) = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = requestTimeoutMillis ?: 15_000
            readTimeout = requestTimeoutMillis ?: 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ZCL/0.2.10 (Android; Minecraft 26.3)")
            setRequestProperty("Accept-Encoding", "identity")
            if (range != null) setRequestProperty("Range", range)
            if (validator != null) setRequestProperty("If-Range", validator)
        }
}

internal class TransferRate(
    private val smooth: Boolean = true,
    private val clockNanos: () -> Long = System::nanoTime,
) {
    private var time = clockNanos()
    private var bytes = 0L
    private var speed = 0L

    @Synchronized
    fun sample(transferred: Long, force: Boolean = false, report: (Long) -> Unit) {
        val now = clockNanos()
        val elapsed = now - time
        if (!force && elapsed < 200_000_000L) return
        if (elapsed >= 200_000_000L) {
            val instant = ((transferred - bytes).coerceAtLeast(0) * 1e9 / elapsed).toLong()
            speed = if (!smooth || speed == 0L) instant else (speed * 2 + instant) / 3
            bytes = maxOf(bytes, transferred)
            time = now
        }
        report(speed)
    }
}
