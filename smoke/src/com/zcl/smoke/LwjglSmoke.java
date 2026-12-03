package com.zcl.smoke;

import org.lwjgl.system.MemoryUtil;

public final class LwjglSmoke {
    private LwjglSmoke() {
    }

    public static String run() {
        long p = MemoryUtil.nmemAlloc(64);
        if (p == 0) return "FAIL: nmemAlloc returned 0";
        MemoryUtil.memPutInt(p, 0x5A434C); // "ZCL"
        int v = MemoryUtil.memGetInt(p);
        MemoryUtil.nmemFree(p);
        return "OK: lwjgl ptr=" + Long.toHexString(p) + " v=0x" + Integer.toHexString(v);
    }
}
