package com.zcl.client

import java.io.File
import java.util.zip.ZipFile
import org.json.JSONObject
import android.system.Os
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Advisory only. Never substitutes for the installer's hash verification. */
internal object ModAudit {
    data class Report(val summary: String, val ids: Set<String>)
    private data class Metadata(val id: String, val conflicts: Set<String>)
    private val metadata = android.util.LruCache<String, Metadata>(2048)
    private val hashes = android.util.LruCache<String, String>(2048)
    private fun key(file: File): String {
        val s = Os.stat(file.path)
        return listOf(file.path, s.st_ino, s.st_size, file.lastModified(), s.st_ctime).joinToString("|")
    }

    private fun read(file: File): Metadata = ZipFile(file).use { zip ->
        val path = listOf("fabric.mod.json", "META-INF/neoforge.mods.toml", "META-INF/mods.toml")
            .firstOrNull { zip.getEntry(it) != null } ?: return Metadata("", emptySet())
        val entry = zip.getEntry(path)
        require(entry.size in 1L..524288L)
        val bytes = ByteArray(entry.size.toInt())
        java.io.DataInputStream(zip.getInputStream(entry)).use { it.readFully(bytes) }
        val data = bytes.toString(Charsets.UTF_8)
        if (path.endsWith(".json")) {
            val json = JSONObject(data)
            val conflicts = listOf("breaks", "conflicts").flatMap {
                json.optJSONObject(it)?.keys()?.asSequence()?.toList().orEmpty()
            }
            Metadata(json.optString("id"), conflicts.toSet())
        } else {
            val id = Regex("""(?m)^\s*modId\s*=\s*["']([a-zA-Z0-9_.-]+)["']""")
                .find(data)?.groupValues?.get(1).orEmpty()
            Metadata(id, emptySet())
        }
    }

    suspend fun inspect(dir: File): Report {
        val files = dir.listFiles().orEmpty().filter {
            it.extension.equals("jar", true) && it.isFile && it.canonicalFile.parentFile == dir.canonicalFile
        }
        val ids = mutableMapOf<String, MutableList<String>>()
        val conflicts = mutableListOf<Pair<String, String>>()
        val details = mutableListOf<String>()
        var unknown = 0
        for (file in files) {
            currentCoroutineContext().ensureActive()
            val info = try {
                val k = key(file)
                metadata.get(k) ?: read(file).also { metadata.put(k, it) }
            } catch (_: Exception) { null }
            if (info == null || info.id.isBlank()) { unknown++; continue }
            ids.getOrPut(info.id) { mutableListOf() }.add(file.name)
            info.conflicts.forEach { conflicts.add(info.id to it) }
        }
        for ((id, names) in ids) if (names.size > 1) details.add("重复 ID · $id × ${names.size}")
        for ((a, b) in conflicts) if (b in ids) details.add("请核对版本冲突 · $a / $b")
        for (group in files.groupBy { it.length() }.values.filter { it.size > 1 }) {
            val seen = mutableMapOf<String, String>()
            for (file in group) {
                currentCoroutineContext().ensureActive()
                val k = key(file)
                val hash = hashes.get(k) ?: file.inputStream().buffered().use { input ->
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(65536)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                    }
                    android.util.Base64.encodeToString(digest.digest(), android.util.Base64.NO_WRAP)
                }.also { hashes.put(k, it) }
                seen.put(hash, file.name)?.let { details.add("重复文件 · $it / ${file.name}") }
            }
        }
        return Report((listOf("已扫描 ${files.size} 个文件 · ${details.size} 条提示 · $unknown 个未识别",
            "仅检查顶层模组 ID、相同文件和 Fabric 冲突声明，版本范围需另行核对。") + details).joinToString("\n"), ids.keys)
    }
}
