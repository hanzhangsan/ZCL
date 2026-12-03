package com.zcl.client

import android.content.Context
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

internal data class InstallState(
    val gameDir: File,
    val clientJar: Boolean,
    val libraryCount: Int,
    val assetObjects: Int,
    val assetIndex: Boolean,
    val mods: List<File>,
    val crashReports: List<File>,
    val jreVersion: String,
    val jreHome: File,
    val options: Map<String, String>,
    val instanceId: String,
    val instanceName: String,
    val versionId: String,
    val loaderKind: String,
    val loaderVersion: String,
    val clientJarFile: File,
    val librariesDir: File,
    val assetsDir: File,
    val fabricLoaderReady: Boolean = false,
    val installIncomplete: Boolean = false,
    val clientJarBytes: Long = 0L,
    val modBytes: Map<File, Long> = emptyMap(),
) {
    val jreReady: Boolean get() = jreVersion != "missing"
    val runtimeReady: Boolean
        get() = !installIncomplete && clientJar && libraryCount > 0 && assetIndex && assetObjects > 0 && jreReady
    val fabricReady: Boolean get() = runtimeReady && fabricLoaderReady
}

/** Cheap placeholder shown before the background scan completes; touches no files. */
internal fun defaultInstallState(instance: Instance?, filesDir: File): InstallState = InstallState(
    gameDir = instance?.rootDir ?: filesDir,
    clientJar = false,
    libraryCount = 0,
    assetObjects = 0,
    assetIndex = false,
    mods = emptyList(),
    crashReports = emptyList(),
    jreVersion = "missing",
    jreHome = File(filesDir, "jre25"),
    options = emptyMap(),
    instanceId = instance?.id ?: "",
    instanceName = instance?.name ?: "尚未创建实例",
    versionId = instance?.versionId ?: "",
    loaderKind = instance?.loaderKind ?: "vanilla",
    loaderVersion = instance?.loaderVersion ?: "",
    clientJarFile = instance?.clientJar ?: File(filesDir, "shared/client.jar"),
    librariesDir = instance?.librariesDir ?: File(filesDir, "shared/libraries"),
    assetsDir = instance?.assetsDir ?: File(filesDir, "shared/assets"),
)

internal suspend fun readInstallState(instance: Instance): InstallState {
    val scan = currentCoroutineContext()
    val gameDir = instance.rootDir
    val libraries = instance.librariesDir
    val fabricPath = File(libraries, "net/fabricmc/fabric-loader").toPath()
    var fabricLibrary = false
    val libs = libraries.walkTopDown().onEnter {
        scan.ensureActive()
        true
    }.count { file ->
        scan.ensureActive()
        if (!file.isFile || !file.name.endsWith(".jar")) return@count false
        if (!fabricLibrary && instance.isFabric && file.toPath().startsWith(fabricPath)) fabricLibrary = true
        true
    }
    val objectsDir = File(instance.assetsDir, "objects")
    var objects = 0
    if (objectsDir.isDirectory) {
        objectsDir.listFiles()?.forEach { prefix ->
            scan.ensureActive()
            if (prefix.isDirectory) objects += prefix.listFiles()?.size ?: 0
        }
    }
    val mods = instance.modsDir.listFiles()
        ?.filter { it.isFile && (it.name.endsWith(".jar") || it.name.endsWith(".jar.disabled")) }
        ?.sortedBy { it.name }
        ?: emptyList()
    var jreVersion = "missing"
    val jreHome = File(instance.runtimeDir.parentFile ?: gameDir, "jre25")
    val release = File(jreHome, "release")
    if (release.isFile) {
        release.readLines().firstOrNull { it.startsWith("JAVA_VERSION=") }
            ?.let { jreVersion = it.substringAfter('=').trim('"') }
    }
    val versionJson = File(instance.runtimeDir, "versions/${instance.versionId}/${instance.versionId}.json")
    val expectedIndex = if (versionJson.isFile) {
        runCatching {
            JSONObject(versionJson.readText()).optJSONObject("assetIndex")?.optString("id")
        }.getOrNull()
    } else {
        null
    }
    val assetIndexReady = if (expectedIndex != null) {
        File(instance.assetsDir, "indexes/$expectedIndex.json").isFile
    } else {
        File(instance.assetsDir, "indexes").listFiles()
            ?.any { it.isFile && it.name.endsWith(".json") } == true
    }
    return InstallState(
        gameDir = gameDir,
        clientJar = instance.clientJar.isFile,
        libraryCount = libs,
        assetObjects = objects,
        assetIndex = assetIndexReady,
        mods = mods,
        crashReports = File(gameDir, "crash-reports").listFiles()
            ?.filter { it.isFile && it.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList(),
        jreVersion = jreVersion,
        jreHome = jreHome,
        options = GameOptions.read(gameDir),
        instanceId = instance.id,
        instanceName = instance.name,
        versionId = instance.versionId,
        loaderKind = instance.loaderKind,
        loaderVersion = instance.loaderVersion,
        clientJarFile = instance.clientJar,
        librariesDir = instance.librariesDir,
        assetsDir = instance.assetsDir,
        fabricLoaderReady = instance.loaderKind == "fabric" &&
            (File(instance.rootDir, "zcl-loader.json").isFile || fabricLibrary),
        installIncomplete = instance.installPending.exists(),
        clientJarBytes = instance.clientJar.length(),
        modBytes = mods.associateWith(File::length),
    )
}

internal fun tailLog(file: File, lineLimit: Int): String {
    if (lineLimit <= 0) return ""
    return java.io.RandomAccessFile(file, "r").use { input ->
        val end = input.length()
        var start = end
        var lines = 0
        val block = ByteArray(8192)
        // Bound I/O even if a damaged log contains one very long line.
        val earliest = (end - 2L * 1024 * 1024).coerceAtLeast(0)
        scan@ while (start > earliest) {
            val offset = (start - block.size).coerceAtLeast(earliest)
            val count = (start - offset).toInt()
            input.seek(offset)
            input.readFully(block, 0, count)
            for (index in count - 1 downTo 0) {
                if (block[index] == 10.toByte() && offset + index < end - 1 && ++lines == lineLimit) {
                    start = offset + index + 1
                    break@scan
                }
            }
            start = offset
        }
        input.seek(start)
        val bytes = ByteArray((end - start).toInt())
        input.readFully(bytes)
        val text = bytes.toString(Charsets.UTF_8).removeSuffix("\n").removeSuffix("\r")
        if (earliest > 0 && start == earliest) "…\n" + text.substringAfter('\n', text) else text
    }
}

internal class LauncherFiles(private val context: Context) {
    private val filesDir = context.filesDir
    private val assets = context.assets
    private val applicationInfo = context.applicationInfo
    private val cacheDir = context.cacheDir

    fun runSmokeTest(): String {
        return try {
            val jreHome = ensureJre()
            val smokeJar = copyAsset("smoke.jar", File(filesDir, "smoke.jar"))
            val lwjglJar = copyAsset("lwjgl.jar", File(filesDir, "lwjgl.jar"))
            NativeBridge.runJvmSmokeTest(
                jreHome = jreHome.absolutePath,
                classPath = "${smokeJar.absolutePath}:${lwjglJar.absolutePath}",
                nativeLibraryDir = applicationInfo.nativeLibraryDir,
                tmpDir = cacheDir.absolutePath,
            )
        } catch (t: Throwable) {
            "失败：${t.javaClass.simpleName}：${t.message}"
        }
    }

    @Synchronized
    fun ensureJre(): File = ensureAssetArchive("jre25.zip", File(filesDir, "jre25"))

    @Synchronized
    fun repairJre(): File {
        File(filesDir, "jre25").deleteRecursively()
        return ensureJre()
    }

    private fun ensureAssetArchive(name: String, dst: File): File {
        val marker = File(dst, "lib/modules")
        if (marker.exists()) return dst
        dst.mkdirs()
        assets.open(name).use { input ->
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val entryName = entry.name.replace('\\', '/')
                    val out = File(dst, entryName)
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { output -> zip.copyTo(output) }
                    }
                    zip.closeEntry()
                }
            }
        }
        if (!marker.exists()) error("JRE archive did not contain lib/modules")
        return dst
    }

    private fun copyAsset(name: String, dst: File): File {
        if (dst.exists() && dst.length() > 0) return dst
        dst.parentFile?.mkdirs()
        assets.open(name).use { input ->
            FileOutputStream(dst).use { output -> input.copyTo(output) }
        }
        return dst
    }
}
