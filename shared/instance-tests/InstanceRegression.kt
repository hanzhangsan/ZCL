package com.zcl.client

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

fun main() {
    val root = Files.createTempDirectory("zcl-instance-regression").toFile()
    try {
        val empty = InstanceStore(File(root, "empty").apply { mkdirs() })
        check(empty.load().instances.isEmpty() && empty.load().active == null)
        File(root, "mc26.3").mkdirs()
        val store = InstanceStore(root)
        val legacy = checkNotNull(store.load().active)
        check(legacy.isLegacy)
        legacy.clientJar.parentFile.mkdirs()
        legacy.clientJar.writeText("legacy client")
        File(legacy.assetsDir, "index").apply { parentFile.mkdirs(); writeText("legacy assets") }
        File(legacy.savesDir, "world").apply { parentFile.mkdirs(); writeText("legacy save") }
        File(legacy.rootDir, TOUCH_LAYOUT_FILE).writeText("independent touch layout")
        GameOptions.queue(legacy.rootDir, "maxFps", "60")
        val copy = store.duplicate(legacy.id).instances.last()
        check(File(copy.rootDir, TOUCH_LAYOUT_FILE).readText() == "independent touch layout")
        check(GameOptions.read(copy.rootDir)["maxFps"] == "60")
        val second = store.duplicate(copy.id).instances.last()
        check(second.runtimeDir == legacy.runtimeDir && second.clientJar == legacy.clientJar)

        val remaining = store.delete(legacy.id)
        check(remaining.active?.id == copy.id)
        check(InstanceStore(root).load().instances.map { it.id } == listOf(copy.id, second.id))
        check(!legacy.savesDir.exists() && legacy.clientJar.readText() == "legacy client")
        check(!File(legacy.rootDir, TOUCH_LAYOUT_FILE).exists())
        check(File(second.rootDir, TOUCH_LAYOUT_FILE).readText() == "independent touch layout")
        check(File(legacy.assetsDir, "index").readText() == "legacy assets")
        check(File(copy.savesDir, "world").readText() == "legacy save")
        check(File(second.savesDir, "world").readText() == "legacy save")

        store.delete(copy.id)
        check(store.delete(second.id).active == null)
        check(InstanceStore(root).load().instances.isEmpty())
        val fresh = store.create("", "26.3", "vanilla", "")
        check(store.load().active == fresh)
        val shared = File(fresh.runtimeDir, "marker").apply { parentFile.mkdirs(); writeText("shared") }
        check(store.delete(fresh.id).instances.isEmpty())
        check(!fresh.rootDir.exists() && shared.readText() == "shared")
        val standalone = File(root, "standalone").apply { mkdirs() }
        File(standalone, "mc26.3").mkdirs()
        val onlyLegacy = checkNotNull(InstanceStore(standalone).load().active)
        File(onlyLegacy.savesDir, "world").apply { parentFile.mkdirs(); writeText("legacy save") }
        check(InstanceStore(standalone).delete(onlyLegacy.id).instances.isEmpty())
        check(!onlyLegacy.rootDir.exists() && InstanceStore(standalone).load().active == null)
        val interrupted = store.create("interrupted", "26.3", "vanilla", "")
        val interruptedPath = File(interrupted.savesDir, "uncommitted")
        interruptedPath.writeText("save")
        val index = File(root, "instances.json")
        val existing = org.json.JSONObject(index.readText())
        existing.put("instances", org.json.JSONArray())
        existing.put("activeInstanceId", "")
        existing.put("pendingRemoval", org.json.JSONArray(listOf(interrupted.id)))
        index.writeText(existing.toString())
        check(InstanceStore(root).load().instances.isEmpty())
        check(!interruptedPath.exists() && !interrupted.rootDir.exists())
        check(org.json.JSONObject(index.readText()).getJSONArray("pendingRemoval").length() == 0)
        index.writeText("{")
        check(runCatching { InstanceStore(root).load() }.isFailure && index.readText() == "{")
        checkGameOptions(root)
        checkOperationIsolation(root)
        println("ZCL instance and game options regression checks passed")
    } finally {
        root.deleteRecursively()
    }
}


private fun checkOperationIsolation(root: File) = runBlocking {
    val store = InstanceStore(File(root, "operations").apply { mkdirs() })
    val first = store.create("First", "26.3", "vanilla", "")
    val second = store.create("Second", "26.3", "fabric", "fixture")
    val operations = LauncherOperations()
    val locked = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val task = async {
        operations.useFiles(first) {
            locked.complete(Unit)
            release.await()
        }
    }
    locked.await()
    try {
        check(runCatching { operations.useFiles(second) {} }.isFailure)
        val settingsSaved = CompletableDeferred<Unit>()
        val allowSave = CompletableDeferred<Unit>()
        val write = async {
            operations.settings {
                runBlocking {
                    settingsSaved.complete(Unit)
                    allowSave.await()
                }
            }
        }
        settingsSaved.await()
        val snapshot = async { operations.settings { "saved" } }
        yield()
        check(!snapshot.isCompleted)
        allowSave.complete(Unit)
        write.await()
        check(snapshot.await() == "saved")
    } finally {
        release.complete(Unit)
    }
    task.await()
    operations.useFiles(second) {}
}

private fun checkGameOptions(root: File) {
    val client = File(root, "option-fixture.jar")
    ZipOutputStream(client.outputStream()).use {
        it.putNextEntry(ZipEntry("version.json"))
        it.write("""{"world_version":5023}""".toByteArray())
        it.closeEntry()
    }

    val instance = File(root, "game-options").apply { mkdirs() }
    val other = File(root, "untouched-options").apply { mkdirs() }
    val options = File(instance, "options.txt")
    options.writeText("simulationDistance:4\nkey_key.jump:key.keyboard.space\n")
    GameOptions.queue(instance, "graphicsPreset", "fast")
    GameOptions.queue(instance, "maxFps", "60")
    GameOptions.queue(instance, "guiScale", "3")
    GameOptions.queue(instance, "enableVsync", "false")
    check(!options.readText().contains("maxFps"))
    check(GameOptions.read(instance)["simulationDistance"] == "6")
    check(GameOptions.read(other).isEmpty())

    options.appendText("resourcePacks:[\"file/mod:pack.zip\"]\nmaxFps:120\n")
    GameOptions.prepareLaunch(instance, client)
    check(!File(instance, GameOptions.PENDING_FILE).exists())
    val configured = GameOptions.read(instance)
    check(configured["version"] == "5023")
    check(configured["graphicsPreset"] == "\"fast\"")
    check(configured["renderClouds"] == "\"fast\"" && configured["ao"] == "false")
    check(configured["renderDistance"] == "8" && configured["simulationDistance"] == "6")
    check(configured["maxFps"] == "60" && configured["guiScale"] == "3" && configured["enableVsync"] == "false")
    check(configured["resourcePacks"] == "[\"file/mod:pack.zip\"]")
    check(configured["key_key.jump"] == "key.keyboard.space")
    check(GameOptions.presetName(configured["graphicsPreset"]) == "fast")

    options.appendText("maxFps:120\nsimulationDistance:4\n")
    GameOptions.prepareLaunch(instance, client)
    check(GameOptions.read(instance)["maxFps"] == "120")
    check(GameOptions.read(instance)["simulationDistance"] == "5")

    GameOptions.queue(instance, "graphicsPreset", "fabulous")
    GameOptions.queue(instance, "renderDistance", "16")
    check(GameOptions.read(instance)["graphicsPreset"] == "\"custom\"")
    check(GameOptions.read(instance)["improvedTransparency"] == "true")
    check(GameOptions.read(instance)["renderDistance"] == "16")
    check(runCatching { GameOptions.queue(instance, "simulationDistance", "4") }.isFailure)

    GameOptions.queue(instance, "renderDistance", "10")
    GameOptions.queue(instance, "simulationDistance", "10")
    options.appendText("renderDistance:8\nsimulationDistance:6\n")
    val relaunched = GameOptions.prepareLaunch(instance, client)
    check(relaunched["renderDistance"] == "10" && relaunched["simulationDistance"] == "10")
    check(GameOptions.read(instance)["renderDistance"] == "10" && GameOptions.read(instance)["simulationDistance"] == "10")
    check(GameOptions.read(other).isEmpty())
}
