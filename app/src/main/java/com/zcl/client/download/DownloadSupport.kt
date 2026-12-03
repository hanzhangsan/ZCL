package com.zcl.client.download

import com.zcl.client.placeChecksumWorker
import kotlinx.coroutines.delay
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

/** Small shared HTTP/SHA-1 helpers for the game and Fabric installers. */
internal object DownloadSupport {
    private const val USER_AGENT = "ZCL/0.1 (Android; Minecraft 26.3)"

    fun fetchText(url: String, connectTimeoutMillis: Int = 15_000, readTimeoutMillis: Int = 30_000): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMillis
            readTimeout = readTimeoutMillis
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "*/*")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw DownloadException("GET $url 失败：HTTP $code")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun fetchCloudManifest(
        url: String,
        onRetry: () -> Unit,
        request: (String) -> String = { fetchText(it, connectTimeoutMillis = 10_000, readTimeoutMillis = 15_000) },
    ): String {
        try {
            return request(url)
        } catch (first: IOException) {
            if (!first.isTransientConnectionFailure()) throw first
            onRetry()
            delay(400)
            try {
                return request(url)
            } catch (last: IOException) {
                if (!last.isTransientConnectionFailure()) throw last
                val address = URL(url)
                val port = address.port.takeIf { it >= 0 } ?: address.defaultPort
                throw IOException("两次尝试均未能读取云端清单（${address.host}:$port），请检查网络后重试。", last)
            }
        }
    }

    private fun IOException.isTransientConnectionFailure() =
        this is SocketTimeoutException || this is SocketException

    @Volatile
    var placeChecksumWorkers = false

    fun sha1(file: File): String {
        val bound = placeChecksumWorkers && placeChecksumWorker(2) > 0
        return try {
            computeSha1(file)
        } finally {
            if (bound) placeChecksumWorker(0)
        }
    }

    private fun computeSha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        val bytes = digest.digest()
        val hex = CharArray(bytes.size * 2)
        val digits = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xff
            hex[i * 2] = digits[v ushr 4]
            hex[i * 2 + 1] = digits[v and 0x0f]
        }
        return String(hex)
    }

    fun replace(part: File, destination: File) {
        try {
            Files.move(part.toPath(), destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            val stage = File.createTempFile(".zcl-promote-", ".tmp", destination.parentFile)
            try {
                Files.copy(part.toPath(), stage.toPath(), REPLACE_EXISTING)
                Files.move(stage.toPath(), destination.toPath(), REPLACE_EXISTING)
                part.delete()
            } finally {
                stage.delete()
            }
        }
    }

    /**
     * Download with .part resume. Returns true when a transfer happened.
     * SHA-1 is optional; when absent an existing file is accepted as-is.
     */
    fun download(url: String, dst: File, sha1: String?, onBytes: (Long) -> Unit = {}): Boolean {
        if (dst.isFile && (sha1 == null || sha1(dst).equals(sha1, ignoreCase = true))) {
            return false
        }
        dst.parentFile?.mkdirs()
        val part = File(dst.parentFile, dst.name + ".part")
        if (part.isFile && sha1 != null && sha1(part).equals(sha1, ignoreCase = true)) {
            replace(part, dst)
            return true
        }
        val existing = if (part.isFile) part.length() else 0L
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept-Encoding", "identity")
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
            val code = connection.responseCode
            if (code != 200 && code != 206) {
                throw DownloadException("GET $url 失败：HTTP $code")
            }
            val append = existing > 0 && code == 206
            if (append && connection.getHeaderField("Content-Range")?.startsWith("bytes $existing-") != true) {
                throw DownloadException("续传位置不匹配")
            }
            FileOutputStream(part, append).use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        onBytes(read.toLong())
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (sha1 != null && !sha1(part).equals(sha1, ignoreCase = true)) {
            part.delete()
            throw DownloadException("${dst.name} 的 SHA-1 校验不匹配")
        }
        replace(part, dst)
        return true
    }
}
