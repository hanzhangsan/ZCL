package com.zcl.client

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID

/**
 * A launchable game installation. Runtime files (libraries/assets and the
 * version jar) are shared where possible; mods/config/saves/logs/options stay
 * inside rootDir so the default isolation is real.
 */
internal const val TOUCH_LAYOUT_FILE = "touch-layout.json"

internal data class Instance(
    val id: String,
    val name: String,
    val versionId: String,
    val loaderKind: String,
    val loaderVersion: String,
    val rootDir: File,
    val runtimeDir: File,
    val clientJar: File,
    val isolated: Boolean,
    val createdAt: Long,
    val lastPlayedAt: Long,
    val icon: Int = 0,
    val memoryMb: Int = 0,
    val renderHeight: Int = -1,
) {
    val installPending: File get() = File(rootDir, ".zcl-install-incomplete")
    val modsDir: File get() = File(rootDir, "mods")
    val configDir: File get() = File(rootDir, "config")
    val savesDir: File get() = File(rootDir, "saves")
    val logsDir: File get() = File(rootDir, "logs")
    val librariesDir: File get() = File(runtimeDir, "libraries")
    val assetsDir: File get() = File(runtimeDir, "assets")
    val optionsFile: File get() = File(rootDir, "options.txt")
    val xmxFile: File get() = File(rootDir, "zcl-xmx")

    val isFabric: Boolean get() = loaderKind == "fabric"
    val isLegacy: Boolean get() = id == "legacy-26.3"
    val loaderTitle: String
        get() = when (loaderKind) {
            "fabric" -> "Fabric $loaderVersion"
            "forge" -> "Forge $loaderVersion"
            "neoforge" -> "NeoForge $loaderVersion"
            else -> "原版"
        }
}

internal data class InstanceSnapshot(
    val instances: List<Instance>,
    val activeInstanceId: String,
    val pendingRemoval: List<String> = emptyList(),
) {
    val active: Instance?
        get() = instances.firstOrNull { it.id == activeInstanceId } ?: instances.firstOrNull()
}

/**
 * Persistent [instances.json] store. The existing `mc26.3` directory is
 * registered in place as `legacy-26.3`, so saves and mods are not moved.
 * New instances live under `instances/<id>` and share `shared/` runtime files.
 */
internal class InstanceStore(private val filesDir: File) {
    constructor(context: Context) : this(context.filesDir)
    private val storeFile = File(filesDir, "instances.json")
    private val instancesDir = File(filesDir, "instances")
    private val sharedDir = File(filesDir, "shared")

    @Synchronized
    fun load(): InstanceSnapshot {
        val parsed = if (storeFile.isFile) parse(storeFile.readText()) else null
        val existing = parsed?.instances?.toMutableList() ?: mutableListOf()
        if (parsed == null && File(filesDir, "mc26.3").isDirectory) existing.add(legacyInstance())
        existing.replaceAll { current ->
            if (current.isLegacy) {
                val detected = legacyInstance()
                detected.copy(
                    createdAt = current.createdAt,
                    lastPlayedAt = current.lastPlayedAt,
                    name = current.name,
                    isolated = current.isolated,
                    icon = current.icon,
                    memoryMb = current.memoryMb,
                    renderHeight = current.renderHeight,
                )
            } else {
                current
            }
        }
        val active = parsed?.activeInstanceId
            ?.takeIf { id -> existing.any { it.id == id } }
            ?: existing.firstOrNull()?.id.orEmpty()
        val snapshot = InstanceSnapshot(existing, active, parsed?.pendingRemoval.orEmpty())
        if (parsed == null || parsed.instances.size != existing.size || parsed.activeInstanceId != active
            || parsed.instances != existing
        ) {
            write(snapshot)
        }
        return recoverRemoval(snapshot)
    }

    @Synchronized
    fun create(
        name: String,
        versionId: String,
        loaderKind: String,
        loaderVersion: String,
        isolated: Boolean = true,
    ): Instance {
        val snapshot = load()
        val cleanName = name.trim().ifBlank { "Minecraft $versionId" }
        val id = "i-" + UUID.randomUUID().toString().take(8)
        val root = File(instancesDir, id)
        listOf("mods", "config", "saves", "logs", "resourcepacks").forEach { File(root, it).mkdirs() }
        val instance = Instance(
            id = id,
            name = cleanName,
            versionId = versionId,
            loaderKind = loaderKind,
            loaderVersion = loaderVersion,
            rootDir = root,
            runtimeDir = sharedDir,
            clientJar = File(sharedDir, "versions/$versionId/client.jar"),
            isolated = isolated,
            createdAt = System.currentTimeMillis(),
            lastPlayedAt = 0L,
        )
        write(snapshot.copy(instances = snapshot.instances + instance, activeInstanceId = id))
        return instance
    }

    @Synchronized
    fun duplicate(id: String): InstanceSnapshot {
        val snapshot = load()
        val source = snapshot.instances.firstOrNull { it.id == id } ?: return snapshot
        val newId = "i-" + UUID.randomUUID().toString().take(8)
        val root = File(instancesDir, newId).apply { mkdirs() }
        listOf("mods", "config", "saves", "resourcepacks").forEach { name ->
            val from = File(source.rootDir, name)
            if (from.isDirectory) from.copyRecursively(File(root, name), overwrite = false)
        }
        source.optionsFile.takeIf { it.isFile }?.copyTo(File(root, "options.txt"), overwrite = false)
        File(source.rootDir, TOUCH_LAYOUT_FILE).takeIf(File::isFile)
            ?.copyTo(File(root, TOUCH_LAYOUT_FILE), overwrite = false)
        File(source.rootDir, GameOptions.PENDING_FILE).takeIf(File::isFile)
            ?.copyTo(File(root, GameOptions.PENDING_FILE), overwrite = false)
        if (source.installPending.isFile) File(root, source.installPending.name).createNewFile()
        val descriptor = File(source.rootDir, "zcl-loader.json")
        if (descriptor.isFile) {
            val sourceLoader = File(source.rootDir, ".zcl-loader")
            val targetLoader = File(root, ".zcl-loader")
            File(sourceLoader, "libraries").copyRecursively(File(targetLoader, "libraries"), overwrite = false)
            File(root, "zcl-loader.json").writeText(descriptor.readText().replace(sourceLoader.path, targetLoader.path))
        }
        val copy = source.copy(
            id = newId,
            name = "${source.name} 副本",
            rootDir = root,
            createdAt = System.currentTimeMillis(),
            lastPlayedAt = 0L,
        )
        val updated = snapshot.copy(instances = snapshot.instances + copy)
        write(updated)
        return updated
    }

    @Synchronized
    fun setActive(id: String): InstanceSnapshot {
        val snapshot = load()
        if (snapshot.instances.none { it.id == id }) return snapshot
        val updated = snapshot.copy(activeInstanceId = id)
        write(updated)
        return updated
    }

    @Synchronized
    fun configure(id: String, name: String, icon: Int, memory: Int, height: Int): InstanceSnapshot {
        val snapshot = load()
        val cleanName = name.trim().take(80)
        require(cleanName.isNotBlank()) { "请输入实例名称" }
        check(snapshot.instances.any { it.id == id }) { "实例不存在" }
        val updated = snapshot.copy(instances = snapshot.instances.map {
            if (it.id == id) it.copy(name = cleanName, icon = icon.coerceAtLeast(0),
                memoryMb = memory.coerceIn(1024, 8192), renderHeight = height.coerceIn(0, 2160))
            else it
        })
        write(updated)
        return updated
    }

    @Synchronized
    fun markPlayed(id: String, at: Long = System.currentTimeMillis()): InstanceSnapshot {
        val snapshot = load()
        val updated = snapshot.copy(instances = snapshot.instances.map {
            if (it.id == id) it.copy(lastPlayedAt = at) else it
        })
        write(updated)
        return updated
    }

    @Synchronized
    fun delete(id: String): InstanceSnapshot {
        val snapshot = load()
        val target = snapshot.instances.firstOrNull { it.id == id } ?: return snapshot
        val canonical = removalRoot(id)
        check(target.rootDir.canonicalFile == canonical) { "实例目录不在预期位置" }
        val remaining = snapshot.instances.filterNot { it.id == id }
        retainedEntries(id, canonical, remaining)
        val active = snapshot.activeInstanceId.takeIf { current -> remaining.any { it.id == current } }
            ?: remaining.firstOrNull()?.id.orEmpty()
        val updated = InstanceSnapshot(remaining, active, snapshot.pendingRemoval + id)
        write(updated)
        return recoverRemoval(updated)
    }

    private fun removalRoot(id: String): File {
        val legacy = id == "legacy-26.3"
        check(legacy || id.matches(Regex("i-[a-f0-9]{8}"))) { "实例删除记录无效" }
        val parent = (if (legacy) filesDir else instancesDir).canonicalFile
        val name = if (legacy) "mc26.3" else id
        val canonical = File(parent, name).canonicalFile
        check(canonical.parentFile == parent && canonical.name == name) { "实例目录不在预期位置" }
        return canonical
    }

    private fun retainedEntries(id: String, canonical: File, remaining: List<Instance>): Set<String> {
        val root = canonical.toPath()
        val retained = mutableSetOf<String>()
        for (instance in remaining) {
            check(!instance.rootDir.canonicalFile.toPath().startsWith(root)) { "另一个实例还在使用此目录" }
            for (dependency in listOf(instance.runtimeDir, instance.clientJar)) {
                val path = dependency.canonicalFile.toPath()
                if (path == root) {
                    check(id == "legacy-26.3") { "另一个实例还在使用此运行时" }
                    retained += setOf("assets", "libraries", "versions", "client.jar")
                } else if (path.startsWith(root)) {
                    retained += root.relativize(path).getName(0).toString()
                }
            }
        }
        return retained
    }

    private fun recoverRemoval(snapshot: InstanceSnapshot): InstanceSnapshot {
        if (snapshot.pendingRemoval.isEmpty()) return snapshot
        val pending = snapshot.pendingRemoval.filter { id ->
            try {
                check(snapshot.instances.none { it.id == id }) { "正在使用的实例不能出现在待删除列表" }
                val canonical = removalRoot(id)
                val retained = retainedEntries(id, canonical, snapshot.instances)
                val root = canonical.toPath()
                if (Files.exists(root, NOFOLLOW_LINKS)) {
                    if (retained.isEmpty()) deleteTree(root)
                    else Files.newDirectoryStream(root).use { entries ->
                        for (entry in entries) {
                            if (entry.fileName.toString() !in retained) deleteTree(entry)
                        }
                    }
                }
                false
            } catch (error: IOException) {
                true
            }
        }
        if (pending == snapshot.pendingRemoval) return snapshot
        return snapshot.copy(pendingRemoval = pending).also(::write)
    }

    private fun deleteTree(root: Path) {
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, error: IOException?): FileVisitResult {
                if (error != null) throw error
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    private fun legacyInstance(): Instance {
        val root = File(filesDir, "mc26.3")
        val fabric = File(root, "libraries/net/fabricmc/fabric-loader").walkTopDown()
            .any { it.isFile && it.name.endsWith(".jar") }
        return Instance(
            id = "legacy-26.3",
            name = "Minecraft 26.3",
            versionId = "26.3",
            loaderKind = if (fabric) "fabric" else "vanilla",
            loaderVersion = if (fabric) "0.20.1" else "",
            rootDir = root,
            runtimeDir = root,
            clientJar = File(root, "client.jar"),
            isolated = true,
            createdAt = 0L,
            lastPlayedAt = 0L,
        )
    }

    private fun parse(text: String): InstanceSnapshot {
        val root = JSONObject(text)
        val array = root.getJSONArray("instances")
        val list = ArrayList<Instance>(array.length())
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val id = item.getString("id")
            val legacy = id == "legacy-26.3"
            val rootDir = File(filesDir, item.optString("rootDir", if (legacy) "mc26.3" else "instances/$id"))
            val runtimeDir = if (legacy) rootDir else File(filesDir, item.optString("runtimeDir", "shared"))
            list += Instance(
                id = id,
                name = item.optString("name", id),
                versionId = item.optString("versionId", "26.3"),
                loaderKind = item.optString("loaderKind", "vanilla"),
                loaderVersion = item.optString("loaderVersion", ""),
                rootDir = rootDir,
                runtimeDir = runtimeDir,
                clientJar = File(
                    filesDir,
                    item.optString(
                        "clientJar",
                        if (legacy) "mc26.3/client.jar" else "shared/versions/${item.optString("versionId", "26.3")}/client.jar",
                    ),
                ),
                isolated = item.optBoolean("isolated", true),
                createdAt = item.optLong("createdAt", 0L),
                lastPlayedAt = item.optLong("lastPlayedAt", 0L),
                icon = item.optInt("icon", 0),
                memoryMb = item.optInt("memoryMb", 0),
                renderHeight = item.optInt("renderHeight", -1),
            )
        }
        val removals = root.optJSONArray("pendingRemoval") ?: JSONArray()
        return InstanceSnapshot(list, root.optString("activeInstanceId", list.firstOrNull()?.id.orEmpty()),
            List(removals.length()) { removals.getString(it) })
    }

    private fun write(snapshot: InstanceSnapshot) {
        storeFile.parentFile?.mkdirs()
        val array = JSONArray()
        snapshot.instances.forEach { instance ->
            array.put(JSONObject().apply {
                put("id", instance.id)
                put("name", instance.name)
                put("versionId", instance.versionId)
                put("loaderKind", instance.loaderKind)
                put("loaderVersion", instance.loaderVersion)
                put("rootDir", relative(instance.rootDir))
                put("runtimeDir", relative(instance.runtimeDir))
                put("clientJar", relative(instance.clientJar))
                put("isolated", instance.isolated)
                put("createdAt", instance.createdAt)
                put("lastPlayedAt", instance.lastPlayedAt)
                put("icon", instance.icon)
                put("memoryMb", instance.memoryMb)
                put("renderHeight", instance.renderHeight)
            })
        }
        val text = JSONObject().apply {
            put("schema", 1)
            put("activeInstanceId", snapshot.activeInstanceId)
            put("instances", array)
            put("pendingRemoval", JSONArray(snapshot.pendingRemoval))
        }.toString(2)
        val temporary = File(storeFile.parentFile, storeFile.name + ".tmp")
        java.io.FileOutputStream(temporary).use { output ->
            output.write(text.toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        java.nio.file.Files.move(
            temporary.toPath(), storeFile.toPath(),
            java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
        )
    }

    private fun relative(file: File): String {
        val base = filesDir.absolutePath + File.separator
        return file.absolutePath.removePrefix(base)
    }
}
