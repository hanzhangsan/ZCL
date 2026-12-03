package com.zcl.hooks;

import java.util.function.BiConsumer;

/** Loaded by the bootstrap loader. Only JDK types cross loader boundaries. */
public final class InputHooks {
    private static volatile BiConsumer<Integer, Object> sink;
    private static volatile int installed;
    public static final int FRAME_END = 5;

    private InputHooks() {}

    public static synchronized void installed(int flags) { installed |= flags; }
    public static int installed() { return installed; }
    public static void connect(BiConsumer<Integer, Object> consumer) { sink = consumer; }

    public static void changed(int kind, Object subject) {
        var receiver = sink;
        if (receiver != null) receiver.accept(kind, subject);
    }

    public static boolean relative(boolean ok, boolean enabled) {
        if (ok) changed(enabled ? 4 : 3, null);
        return ok;
    }
}
