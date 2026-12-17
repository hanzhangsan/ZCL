package com.zcl.performance;

/** Stateful thermal limits. All timestamps use a monotonic clock. */
public final class ThermalPolicy {
    public static final long RECOVERY_MS = 60_000;
    private int level;
    private long coolSince = -1;
    public int level() { return level; }
    public int update(int observed, long nowMs) {
        observed = Math.max(0, Math.min(3, observed));
        if (observed >= level) {
            level = observed;
            coolSince = -1;
        } else {
            if (coolSince < 0) coolSince = nowMs;
            if (nowMs - coolSince >= RECOVERY_MS) {
                level = observed;
                coolSince = -1;
            }
        }
        return level;
    }
    public static int target(String profile, int custom, int level) {
        int base = switch (profile == null ? "legacy" : profile) {
            case "balanced" -> 60;
            case "fast" -> 120;
            case "save" -> 30;
            case "custom" -> Math.max(15, Math.min(240, custom));
            default -> 0;
        };
        if (base == 0) return 0;
        return switch (level) {
            case 1 -> Math.min(base, 60);
            case 2 -> Math.min(base, 45);
            case 3 -> Math.min(base, 30);
            default -> base;
        };
    }
}
