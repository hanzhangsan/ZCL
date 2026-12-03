package com.zcl.smoke;

public final class HelloZcl {
    private HelloZcl() {
    }

    public static String run() {
        String base = "OK: " + System.getProperty("java.vm.name")
                + " " + System.getProperty("java.version")
                + " / " + System.getProperty("os.arch")
                + " / heap=" + (Runtime.getRuntime().maxMemory() / (1024 * 1024)) + "MB";
        try {
            Class<?> c = Class.forName("com.zcl.smoke.LwjglSmoke");
            Object r = c.getMethod("run").invoke(null);
            return base + " / " + r;
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            return base + " / lwjgl=skipped(" + c + ")";
        }
    }
}
