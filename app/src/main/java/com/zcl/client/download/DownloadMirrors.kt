package com.zcl.client.download

import java.io.File
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher

internal object DownloadMirrors {
    private const val BASE = "https://bmclapi2.bangbang93.com"

    private fun mirror(url: String): String? {
        val source = URI(url)
        if (source.scheme != "https" || source.rawQuery != null) return null
        val path = source.rawPath
        return when (source.host) {
            "piston-meta.mojang.com", "piston-data.mojang.com", "launchermeta.mojang.com",
            "launcher.mojang.com" -> BASE + path
            "resources.download.minecraft.net" -> "$BASE/assets$path"
            "libraries.minecraft.net", "maven.fabricmc.net", "maven.minecraftforge.net" -> "$BASE/maven$path"
            "maven.neoforged.net" -> if (path.startsWith("/releases/")) "$BASE/maven" + path.removePrefix("/releases") else null
            "files.minecraftforge.net" -> if (path.endsWith("/promotions_slim.json")) "$BASE/forge/promos" else null
            "meta.fabricmc.net" -> "$BASE/fabric-meta$path"
            else -> null
        }
    }

    fun metadata(url: String, validate: (String) -> Unit = {}): String {
        val alternate = mirror(url)
        if (alternate != null) {
            try {
                return DownloadSupport.fetchText(alternate).also(validate)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
            }
        }
        return DownloadSupport.fetchText(url).also(validate)
    }

    internal class Session {
        private val cooldown = java.util.concurrent.atomic.AtomicLong(System.nanoTime())

        fun shouldTryMirror(): Boolean = System.nanoTime() - cooldown.get() >= 0

        fun noteFailure(error: Exception) {
            val seconds = when {
                error is DownloadHttpException && (error.status == 429 || error.status == 503) ->
                    error.retryAfter?.coerceIn(1, 300) ?: 60
                error is java.net.SocketTimeoutException -> 30
                else -> return
            }
            cooldown.accumulateAndGet(System.nanoTime() + seconds * 1_000_000_000L, ::maxOf)
        }
    }

    suspend fun file(
        url: String, dst: File, sha1: String?, size: Long, slices: Int,
        transfers: CoroutineDispatcher, fallback: () -> Unit,
        alternate: String? = mirror(url),
        requestTimeoutMillis: Int? = null,
        session: Session? = null,
        onNetworkBytes: (Int) -> Unit = {},
        progress: (Long, Long, Long) -> Unit,
    ) {
        if (alternate != null) {
            if (session?.shouldTryMirror() != false) {
                try {
                    val timeout = requestTimeoutMillis ?: session?.let { 15_000 }
                    ParallelDownloader.download(alternate, dst, sha1, slices, transfers, size, timeout, onNetworkBytes,
                        allowRangeRecovery = false, onProgress = progress)
                    return
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    session?.noteFailure(error)
                }
            }
            fallback()
        }
        try {
            ParallelDownloader.download(url, dst, sha1, slices, transfers, size, requestTimeoutMillis, onNetworkBytes, onProgress = progress)
        } catch (original: java.io.IOException) {
            // A failed digest removed its journal. Repeat from the official source without mixed fragments.
            if (alternate == null || !original.message.orEmpty().startsWith("SHA-1 校验失败")) {
                throw original
            }
            ParallelDownloader.download(url, dst, sha1, slices, transfers, size, requestTimeoutMillis, onNetworkBytes, onProgress = progress)
        }
    }
}
