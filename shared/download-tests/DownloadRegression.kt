package com.zcl.client.download

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking

private const val MIB = 1024 * 1024

fun main() {
    val content = ByteArray(4 * MIB + 1) { (it % 251).toByte() }
    val root = Files.createTempDirectory("zcl-download-test").toFile()
    val fixture = root.resolve("fixture").apply { writeBytes(content) }
    val hash = DownloadSupport.sha1(fixture)
    val serving = Executors.newCachedThreadPool()
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 256)
    server.executor = serving
    val active = AtomicInteger()
    val peak = AtomicInteger()
    val resumed = AtomicInteger()
    val officialFirstRanges = AtomicInteger()
    val interrupt = AtomicBoolean(true)
    val throttledRequests = AtomicInteger()
    val ifRangeRequests = AtomicInteger()
    val streamRecoveries = AtomicInteger()

    server.createContext("/") { response ->
        val path = response.requestURI.path
        if (path == "/budget") peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
        try {
            val range = response.requestHeaders.getFirst("Range")
            val ifRange = response.requestHeaders.getFirst("If-Range")
            if (path == "/if-range" && ifRange != null) ifRangeRequests.incrementAndGet()
            if (path == "/wrong" && range == null) streamRecoveries.incrementAndGet()
            if (path == "/stalled") Thread.sleep(800)
            if (path == "/throttle" || path == "/manifest-http-error") {
                if (path == "/throttle") throttledRequests.incrementAndGet()
                response.responseHeaders.set("Retry-After", "60")
                response.sendResponseHeaders(429, -1)
                return@createContext
            }
            if (path == "/budget") {
                Thread.sleep(250)
                response.sendResponseHeaders(200, 1)
                response.responseBody.use { it.write(42) }
            } else if (path == "/index" || path == "/stalled") {
                response.sendResponseHeaders(200, 4096)
                response.responseBody.use { it.write(ByteArray(4096) { 42 }) }
            } else if (range == null || path == "/stream" || (path == "/if-range" && ifRange != null)) {
                response.sendResponseHeaders(200, content.size.toLong())
                response.responseBody.use { it.write(if (path == "/wrong-and-corrupt") ByteArray(content.size) else content) }
            } else {
                val (start, end) = range.removePrefix("bytes=").split("-").map(String::toInt)
                val length = end - start + 1
                if (path in setOf("/mirror", "/corrupt") && start >= MIB) {
                    response.sendResponseHeaders(503, -1)
                    return@createContext
                }
                val reportedEnd = if (path.startsWith("/wrong") && length > 1) end - 1 else end
                response.responseHeaders.set("Content-Range", "bytes $start-$reportedEnd/${content.size}")
                response.responseHeaders.set("ETag", "\"$path\"")
                if (path == "/official" && start == 0 && length > 1) officialFirstRanges.incrementAndGet()
                if (path == "/interrupt" && start == MIB + 65000) resumed.incrementAndGet()
                response.sendResponseHeaders(206, length.toLong())
                response.responseBody.use {
                    when {
                        path == "/interrupt" && start == MIB && interrupt.getAndSet(false) -> it.write(content, start, 65000)
                        path == "/corrupt" && length > 1 -> it.write(ByteArray(length))
                        else -> it.write(content, start, length)
                    }
                }
            }
        } catch (_: java.io.IOException) {
            // Deliberately interrupted transfers may close the response early.
        } finally {
            if (path == "/budget") active.decrementAndGet()
            response.close()
        }
    }

    val base = "http://127.0.0.1:${server.address.port}"
    try {
        server.start()
        runBlocking {
            var attempts = 0
            var retries = 0
            val manifest = DownloadSupport.fetchCloudManifest("$base/index", onRetry = { retries++ }) { url ->
                attempts++
                if (attempts == 1) throw java.net.SocketTimeoutException("interrupted connection")
                DownloadSupport.fetchText(url)
            }
            check(attempts == 2 && retries == 1 && manifest == "*".repeat(4096))
            val statusFailure = runCatching {
                DownloadSupport.fetchCloudManifest("$base/manifest-http-error", onRetry = { retries++ })
            }.exceptionOrNull()
            check(statusFailure is DownloadException && retries == 1)
            val offline = runCatching {
                DownloadSupport.fetchCloudManifest("$base/index", onRetry = { retries++ }) {
                    throw java.net.ConnectException("offline")
                }
            }.exceptionOrNull()
            check(offline is java.io.IOException && offline.cause is java.net.ConnectException && retries == 2)
            downloadConnections(4).use { pool ->
                val progress: (Long, Long, Long) -> Unit = { _, _, speed -> check(speed >= 0) }
                fun verify(name: String) {
                    check(DownloadSupport.sha1(root.resolve(name)) == hash)
                    check(!root.resolve("$name.part.ranges").exists())
                }
                for (route in listOf("interrupt", "stream", "wrong", "if-range")) {
                    ParallelDownloader.download("$base/$route", root.resolve(route), hash, 4, pool,
                        content.size.toLong(), requestTimeoutMillis = 3_000, onProgress = progress)
                    verify(route)
                }
                check(resumed.get() == 1) { "partial response was not resumed at its last byte" }
                check(streamRecoveries.get() == 1) { "invalid ranges should fall back to one ordinary GET" }
                check(ifRangeRequests.get() == 0) { "trusted SHA-1 should bypass If-Range" }
                val noHash = root.resolve("no-hash")
                ParallelDownloader.download("$base/if-range", noHash, null, 2, pool, content.size.toLong(), onProgress = progress)
                check(ifRangeRequests.get() > 0 && noHash.readBytes().contentEquals(content))
                val corrupt = root.resolve("invalid-stream")
                check(runCatching {
                    ParallelDownloader.download("$base/wrong-and-corrupt", corrupt, hash, 4, pool,
                        content.size.toLong(), onProgress = progress)
                }.isFailure)
                check(!corrupt.exists())

                // Force the first slice to finish before the next slice fails.
                for (mirror in listOf("mirror", "corrupt")) {
                    val before = officialFirstRanges.get()
                    val fallback = AtomicInteger()
                    DownloadMirrors.file("$base/official", root.resolve(mirror), hash, content.size.toLong(), 1, pool,
                        { fallback.incrementAndGet() }, "$base/$mirror", progress = progress)
                    check(fallback.get() == 1)
                    check(officialFirstRanges.get() - before == if (mirror == "corrupt") 1 else 0)
                    verify(mirror)
                }
                val index = root.resolve("index.json")
                val small = ByteArray(4096) { 42 }
                val smallFixture = root.resolve("small").apply { writeBytes(small) }
                var fellBack = false
                DownloadMirrors.file(
                    "$base/index", index, DownloadSupport.sha1(smallFixture), small.size.toLong(), 1, pool,
                    fallback = { fellBack = true }, alternate = "$base/stalled", requestTimeoutMillis = 200,
                ) { _, _, _ -> }
                check(fellBack && index.readBytes().contentEquals(small))
                val session = DownloadMirrors.Session()
                var networkBytes = 0
                var fallbackCount = 0
                repeat(3) { attempt ->
                    DownloadMirrors.file(
                        "$base/index", root.resolve("rate-$attempt"), DownloadSupport.sha1(smallFixture),
                        small.size.toLong(), 1, pool, fallback = { fallbackCount++ },
                        alternate = "$base/throttle", session = session, onNetworkBytes = { networkBytes += it },
                    ) { _, _, _ -> }
                }
                check(throttledRequests.get() == 1 && fallbackCount == 3)
                check(networkBytes == small.size * 3)
                var now = 0L
                val actualRate = TransferRate(smooth = false) { now }
                now += 1_000_000_000
                actualRate.sample(networkBytes.toLong()) { check(it == networkBytes.toLong()) }
                now += 1_000_000_000
                actualRate.sample(networkBytes.toLong()) { check(it == 0L) }


            }
            for (limit in listOf(1, 64, 128)) {
                peak.set(0)
                downloadConnections(limit).use { pool ->
                    coroutineScope {
                        val fileCount = if (limit == 1) 4 else 144
                        val files = List(fileCount) { i ->
                            async {
                                ParallelDownloader.download("$base/budget", root.resolve("tiny-$i"), null, limit, pool, 1) { _, _, _ -> }
                            }
                        }
                        // Large file requests compete for the very same pool.
                        val large = async {
                            ParallelDownloader.download("$base/official", root.resolve("large-$limit"), hash, limit, pool,
                                content.size.toLong()) { _, _, _ -> }
                        }
                        files.awaitAll()
                        large.await()
                    }
                }
                check(peak.get() in (if (limit == 1) 1 else limit / 2)..limit) {
                    "connection budget $limit measured peak ${peak.get()}"
                }
                println("Connection budget $limit, peak ${peak.get()}")
            }
        }
        println("Range validation, verified stream recovery, trusted SHA-1 with If-Range compatibility, in-slice resume, mirror fallback, cross-source reuse, and hash recovery, shared rate-limit cooldown and actual byte accounting passed.")
    } finally {
        server.stop(0)
        serving.shutdownNow()
        root.deleteRecursively()
    }
}
