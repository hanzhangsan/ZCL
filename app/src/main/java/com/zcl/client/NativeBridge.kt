package com.zcl.client

/** JVM smoke test and native background-worker placement. */
object NativeBridge {
    init {
        System.loadLibrary("zclgamehost")
    }

    external fun configureWorkers(supported: Boolean): Int
    external fun placeWorker(role: Int): Int
    external fun workersThermalFallback()

    /**
     * Loads libjvm.so from the app's nativeLibraryDir, creates a JVM and calls
     * com.zcl.smoke.HelloZcl.run(). Returns the Java string or an error text.
     */
    external fun runJvmSmokeTest(
        jreHome: String,
        classPath: String,
        nativeLibraryDir: String,
        tmpDir: String,
    ): String
}

internal fun configureChecksumAffinity(): Boolean = try {
    NativeBridge.configureWorkers(true) > 0
} catch (_: LinkageError) {
    false
}

internal fun placeChecksumWorker(role: Int): Int = try {
    NativeBridge.placeWorker(role)
} catch (_: LinkageError) {
    0
}

internal fun restoreChecksumWorkersForThermal() {
    try {
        NativeBridge.workersThermalFallback()
    } catch (_: LinkageError) {
        // An unavailable native feature leaves downloads on the OS scheduler.
    }
}
