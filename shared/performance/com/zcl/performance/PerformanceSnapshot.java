package com.zcl.performance;

public record PerformanceSnapshot(long gameHeapUsed, long gameHeapMax,
        long frameIntervalNs, long presentNs, int thermalLevel, float thermalHeadroom,
        int requestedFps, long timestampMs) {
    public static PerformanceSnapshot from(long[] stats, int level, float headroom, int fps, long time) {
        return new PerformanceSnapshot(value(stats, 0), value(stats, 1), value(stats, 2),
                value(stats, 3), level, headroom, fps, time);
    }
    private static long value(long[] values, int index) {
        return values == null || values.length <= index ? -1 : values[index];
    }
    public String hud() {
        String fps = frameIntervalNs > 0 ? String.format(java.util.Locale.ROOT, "%.1f", 1e9 / frameIntervalNs) : "—";
        String frame = frameIntervalNs > 0 ? String.format(java.util.Locale.ROOT, "%.1f", frameIntervalNs / 1e6) : "—";
        return fps + " FPS  " + frame + " ms  T" + thermalLevel
                + (gameHeapUsed >= 0 ? "  " + gameHeapUsed / 1048576 + " MB" : "");
    }
}
