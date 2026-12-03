package com.zcl.client

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Separate short settings writes from operations that own instance files. */
internal class LauncherOperations {
    private val settings = Mutex()
    private val catalog = Mutex()
    private val occupied = mutableSetOf<File>()

    suspend fun <T> settings(action: () -> T): T =
        settings.withLock { withContext(Dispatchers.IO) { action() } }

    suspend fun <T> catalog(action: () -> T): T =
        catalog.withLock { withContext(Dispatchers.IO) { action() } }

    suspend fun <T> useFiles(instance: Instance, action: suspend () -> T): T {
        val paths = withContext(Dispatchers.IO) {
            listOf(instance.rootDir, instance.runtimeDir, instance.clientJar).map { it.canonicalFile }.toSet()
        }
        synchronized(occupied) {
            check(paths.none { target ->
                occupied.any { other ->
                    target.toPath().startsWith(other.toPath()) || other.toPath().startsWith(target.toPath())
                }
            }) { "实例或共享运行时正在使用" }
            occupied.addAll(paths)
        }
        try {
            return action()
        } finally {
            synchronized(occupied) { occupied.removeAll(paths) }
        }
    }
}
