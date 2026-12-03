package com.zcl.client;

public final class NativeBridge {
    static {
        System.loadLibrary("zclgamehost");
    }

    private NativeBridge() {
    }

    public static native String runJvmSmokeTest(
            String jreHome,
            String classPath,
            String nativeLibraryDir,
            String tmpDir);
}
