package com.zcl.client

import org.json.JSONObject
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.zip.ZipFile

internal object GameOptions {
    const val PENDING_FILE = "zcl-options.pending"

    fun read(directory: File): Map<String, String> {
        val pending = readPairs(File(directory, PENDING_FILE))
        return readPairs(File(directory, "options.txt")) + pending
    }

    @Synchronized
    fun queue(directory: File, key: String, value: String) {
        val changes = when (key) {
            "graphicsPreset" -> graphicsPreset(value)
            "renderDistance" -> mapOf(key to integer(value, 2..32), "graphicsPreset" to "\"custom\"")
            "simulationDistance" -> mapOf(key to integer(value, 5..32), "graphicsPreset" to "\"custom\"")
            "maxFps" -> mapOf(key to integer(value, 10..260))
            "guiScale" -> mapOf(key to integer(value, 0..Int.MAX_VALUE - 1))
            "enableVsync" -> mapOf(key to value.toBooleanStrict().toString())
            else -> error("不支持的游戏设置 $key")
        }
        withLock(directory) {
            val pending = File(directory, PENDING_FILE)
            replace(pending, readPairs(pending) + changes)
        }
    }

    @JvmStatic
    @Synchronized
    fun prepareLaunch(directory: File, clientJar: File): Map<String, String> =
        withLock(directory) {
            restoreLocked(directory)
            val options = File(directory, "options.txt")
            val pending = File(directory, PENDING_FILE)
            val merged = readPairs(options)
            merged.putAll(readPairs(pending))
            // Launcher-created options are already in this client's format. Do not run
            // legacy data fixes on a new file, since the graphics preset fix sets Custom.
            if ("version" !in merged) {
                val version = ZipFile(clientJar).use { jar ->
                    val entry = jar.getEntry("version.json")
                    if (entry == null) null else jar.getInputStream(entry).bufferedReader().use {
                        JSONObject(it.readText()).optInt("world_version").takeIf { number -> number > 0 }
                    }
                }
                if (version != null) merged["version"] = version.toString()
            }
            if (merged["simulationDistance"] == "4") merged["simulationDistance"] = "5"
            merged["onboardAccessibility"] = "false"
            merged["tutorialStep"] = "none"
            merged["skipMultiplayerWarning"] = "true"
            applyPerformance(directory, merged)
            replace(options, merged)
            Files.deleteIfExists(pending.toPath())
            merged
        }

    private const val PERFORMANCE_JOURNAL = "zcl-perf-options.json"

    private fun applyPerformance(directory: File, values: MutableMap<String, String>) {
        val parts = runCatching {
            File(directory, "zcl-perf-profile").readText().trim().split(Regex("\\s+"))
        }.getOrNull() ?: return
        val fps = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 10..260 } ?: return
        val limits = when (parts.firstOrNull()) {
            "balanced" -> 12 to 8
            "fast" -> 8 to 6
            "save" -> 6 to 5
            else -> return
        }
        val render = parts.getOrNull(2)?.toIntOrNull()?.takeIf { it in 2..32 } ?: limits.first
        val simulation = parts.getOrNull(3)?.toIntOrNull()?.takeIf { it in 5..32 } ?: limits.second
        val changes = mapOf(
            "maxFps" to fps.toString(),
            "renderDistance" to render.toString(),
            "simulationDistance" to simulation.toString(),
        )
        val journal = JSONObject()
        for ((key, value) in changes) {
            if (values[key] == value) continue
            journal.put(key, JSONObject().put("before", values[key] ?: JSONObject.NULL).put("applied", value))
        }
        if (journal.length() == 0) return
        // Persist recovery data before changing options. A failed launch can recover on the next launch.
        val file = File(directory, PERFORMANCE_JOURNAL)
        val temporary = Files.createTempFile(directory.toPath(), "zcl-perf-", ".tmp")
        try {
            temporary.toFile().writeText(journal.toString())
            try {
                Files.move(temporary, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
        values.putAll(changes)
    }

    @JvmStatic
    @Synchronized
    fun restorePerformance(directory: File) {
        withLock(directory) { restoreLocked(directory) }
    }

    private fun restoreLocked(directory: File) {
        val journalFile = File(directory, PERFORMANCE_JOURNAL)
        if (!journalFile.isFile) return
        val journal = JSONObject(journalFile.readText())
        val options = File(directory, "options.txt")
        val values = readPairs(options)
        // Preserve any settings the player changed during the session.
        val keys = journal.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = journal.getJSONObject(key)
            if (values[key] != entry.getString("applied")) continue
            if (entry.isNull("before")) values.remove(key) else values[key] = entry.getString("before")
        }
        if (options.isFile) replace(options, values)
        Files.deleteIfExists(journalFile.toPath())
    }

    fun presetName(value: String?): String = value?.removeSurrounding("\"") ?: "fancy"

    private fun integer(value: String, range: IntRange): String {
        val number = value.toInt()
        require(number in range) { "游戏设置超出范围：$value" }
        return number.toString()
    }

    private fun graphicsPreset(value: String): Map<String, String> {
        require(value == "fast" || value == "fancy" || value == "fabulous") { "未知图形预设" }
        val fast = value == "fast"
        val fabulous = value == "fabulous"
        // Minecraft 26.3's preset callback is skipped while Options.load reads the file.
        // Persist its individual values as well as the preset label.
        return mapOf(
            "graphicsPreset" to "\"$value\"",
            "biomeBlendRadius" to if (fast) "1" else "2",
            "renderDistance" to if (fast) "8" else if (fabulous) "32" else "16",
            "prioritizeChunkUpdates" to if (fast) "0" else "1",
            "simulationDistance" to if (fast) "6" else "12",
            "ao" to (!fast).toString(),
            "renderClouds" to if (fast) "\"fast\"" else "\"true\"",
            "particles" to if (fast) "1" else "0",
            "mipmapLevels" to if (fast) "2" else "4",
            "entityShadows" to (!fast).toString(),
            "entityDistanceScaling" to if (fast) "0.75" else if (fabulous) "1.25" else "1.0",
            "menuBackgroundBlurriness" to if (fast) "2" else "5",
            "cloudRange" to if (fast) "32" else if (fabulous) "128" else "64",
            "cutoutLeaves" to (!fast).toString(),
            "improvedTransparency" to fabulous.toString(),
            "weatherRadius" to if (fast) "5" else "10",
            "maxAnisotropyBit" to if (fabulous) "2" else "1",
            // RGSS is the game's fallback when anisotropic sampling is unavailable.
            "textureFiltering" to if (fast) "0" else "1",
        )
    }

    private fun readPairs(file: File): LinkedHashMap<String, String> {
        val values = LinkedHashMap<String, String>()
        try {
            Files.newBufferedReader(file.toPath()).useLines { lines ->
                lines.forEach { line ->
                    val split = line.indexOf(':')
                    if (split > 0) values[line.substring(0, split)] = line.substring(split + 1)
                }
            }
        } catch (_: NoSuchFileException) {
            // A committed pending file may disappear as the game starts.
        }
        return values
    }

    private fun <T> withLock(directory: File, action: () -> T): T {
        Files.createDirectories(directory.toPath())
        val lockFile = File(directory, "zcl-options.lock")
        return FileChannel.open(lockFile.toPath(), StandardOpenOption.WRITE, StandardOpenOption.CREATE).use { channel ->
            channel.lock().use { action() }
        }
    }

    private fun replace(file: File, values: Map<String, String>) {
        val temporary = Files.createTempFile(file.parentFile!!.toPath(), file.name, ".tmp")
        try {
            temporary.toFile().bufferedWriter().use { output ->
                for ((key, value) in values) {
                    output.append(key).append(':').append(value)
                    output.newLine()
                }
            }
            try {
                Files.move(temporary, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}
