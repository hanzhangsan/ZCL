import java.security.MessageDigest
import java.io.FileInputStream
import java.util.Properties
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import java.util.jar.Manifest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        FileInputStream(keystorePropsFile).use { load(it) }
    }
}

val inputSources = rootProject.file("shared/input")
val compileInputHooks by tasks.registering(JavaCompile::class) {
    source(rootProject.fileTree("bridge/input-hooks"))
    classpath = files()
    destinationDirectory.set(layout.buildDirectory.dir("gameBridge/hooks"))
    options.release.set(17)
}

val compileInputAgent by tasks.registering(JavaCompile::class) {
    source(rootProject.fileTree("bridge/input-agent"))
    classpath = files(compileInputHooks.flatMap { it.destinationDirectory })
    destinationDirectory.set(layout.buildDirectory.dir("gameBridge/agent"))
    val jdk = rootProject.file(".toolchain/jdk-25/bin/javac.exe")
    if (jdk.isFile) {
        options.isFork = true
        options.forkOptions.executable = jdk.absolutePath
    } else {
        javaCompiler.set(javaToolchains.compilerFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    }
    options.release.set(25)
}

val compileGameBridge by tasks.registering(JavaCompile::class) {
    source(rootProject.fileTree("bridge/src"), rootProject.fileTree(inputSources), rootProject.fileTree("shared/performance"))
    classpath = files(compileInputHooks.flatMap { it.destinationDirectory })
    destinationDirectory.set(layout.buildDirectory.dir("gameBridge/classes"))
    options.release.set(17)
}

val compileInputRegression by tasks.registering(JavaCompile::class) {
    source(rootProject.fileTree("shared/input-tests"))
    classpath = files(compileGameBridge.flatMap { it.destinationDirectory })
    destinationDirectory.set(layout.buildDirectory.dir("gameBridge/testClasses"))
    options.release.set(17)
}

val testInput by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Tests the Android-to-Minecraft coordinate and menu gesture layer."
    classpath = files(
        compileGameBridge.flatMap { it.destinationDirectory },
        compileInputRegression.flatMap { it.destinationDirectory },
    )
    mainClass.set("com.zcl.input.InputRegression")
}

tasks.named("check") { dependsOn(testInput) }

abstract class GameBridgeAssets : DefaultTask() {
    @get:InputDirectory
    abstract val classes: DirectoryProperty

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @get:InputDirectory
    abstract val hooks: DirectoryProperty

    @get:InputDirectory
    abstract val agent: DirectoryProperty

    @TaskAction
    fun writeJars() {
        val manifest = Manifest().apply {
            mainAttributes.putValue("Manifest-Version", "1.0")
            mainAttributes.putValue("Premain-Class", "com.zcl.agent.InputAgent")
        }
        writeJar(classes.get().asFile, "game-bridge.jar")
        writeJar(hooks.get().asFile, "zcl-input-hooks.jar")
        writeJar(agent.get().asFile, "zcl-input-agent.jar", manifest)
    }

    private fun writeJar(source: File, name: String, manifest: Manifest? = null) {
        val output = assets.file(name).get().asFile
        output.parentFile.mkdirs()
        JarOutputStream(output.outputStream().buffered()).use { jar ->
            if (manifest != null) {
                jar.putNextEntry(JarEntry("META-INF/MANIFEST.MF").apply { time = 0L })
                manifest.write(jar)
                jar.closeEntry()
            }
            source.walkTopDown().filter { it.isFile }.sortedBy { it.relativeTo(source).invariantSeparatorsPath }
                .forEach { entry ->
                    jar.putNextEntry(JarEntry(entry.relativeTo(source).invariantSeparatorsPath).apply { time = 0L })
                    entry.inputStream().use { it.copyTo(jar) }
                    jar.closeEntry()
                }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        output.inputStream().buffered().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val expected = digest.digest().joinToString("") { "%02x".format(it) }
        assets.file("$name.sha256").get().asFile.writeText(expected + "\n")
    }
}

val verifyFreeType by tasks.registering {
    val library = layout.projectDirectory.file("src/main/jniLibs/arm64-v8a/libfreetype.so")
    doLast {
        check(library.asFile.isFile) {
            "Android FreeType is missing. Run scripts/build-freetype.ps1 before assembling the APK."
        }
    }
}

tasks.named("preBuild") { dependsOn(verifyFreeType) }

androidComponents.onVariants { variant ->
    val title = variant.name.replaceFirstChar { it.uppercaseChar() }
    val bridge = tasks.register<GameBridgeAssets>("generate${title}GameBridgeAssets") {
        classes.set(compileGameBridge.flatMap { it.destinationDirectory })
        hooks.set(compileInputHooks.flatMap { it.destinationDirectory })
        agent.set(compileInputAgent.flatMap { it.destinationDirectory })
    }
    variant.sources.assets?.addGeneratedSourceDirectory(bridge, GameBridgeAssets::assets)
}

android {
    namespace = "com.zcl.client"
    compileSdk = 35
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "com.zcl.client"
        minSdk = 32
        targetSdk = 35
        testInstrumentationRunner = if (providers.gradleProperty("zclComposeTests").isPresent)
            "androidx.test.runner.AndroidJUnitRunner" else "com.zcl.client.TouchLayoutInstrumentation"
        versionCode = 37
        versionName = "0.3.2-beta"
        ndk {
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_shared"
            }
        }
    }

    signingConfigs {
        if (keystorePropsFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug { applicationIdSuffix = ".parity" }
        release {
            isMinifyEnabled = false
            if (keystorePropsFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildFeatures {
        compose = true
    }

    sourceSets {
        getByName("main") {
            java.srcDir("$rootDir/sdl-backend/java")
            java.srcDir(inputSources)
            java.srcDir("$rootDir/shared/performance")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.12.01")
    implementation(composeBom)
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.navigation:navigation-compose:2.8.9")
    implementation("androidx.compose.material3.adaptive:adaptive:1.1.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    constraints {
        // Match the app's resolved lifecycle variants on the instrumentation compile classpath.
        androidTestImplementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
        androidTestImplementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.9.4")
    }
}

val hostRegressionJson by configurations.creating
dependencies {
    hostRegressionJson("org.json:json:20240303")
}

tasks.register<Copy>("stageHostRegressionJson") {
    from(hostRegressionJson)
    into(layout.buildDirectory.dir("host-regression"))
}
