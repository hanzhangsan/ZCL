package com.zcl.input;

public final class GameSurfacePolicy {
    public static final long TIMEOUT_MS = 3_000L;

    private GameSurfacePolicy() {}

    public static boolean ready(boolean valid, boolean landscape, int viewWidth, int viewHeight,
                                int bufferWidth, int bufferHeight, int expectedWidth, int expectedHeight) {
        return valid && landscape && viewWidth >= viewHeight && viewHeight > 0
                && expectedWidth >= expectedHeight && expectedHeight > 0
                && bufferWidth == expectedWidth && bufferHeight == expectedHeight;
    }

    /** Tracks only foreground intervals spent waiting on a valid render surface. */
    public static final class ForegroundWait {
        private long started = -1;
        private long elapsed;

        public boolean waiting() { return started >= 0; }

        public long start(long now) {
            if (!waiting()) started = now;
            return Math.max(0, TIMEOUT_MS - elapsed(now));
        }

        public void stop(long now) {
            elapsed = elapsed(now);
            started = -1;
        }

        public long elapsed(long now) {
            return elapsed + (waiting() ? now - started : 0);
        }
    }

    public static boolean shouldFallback(boolean armed, boolean ready, long foregroundWaitMs) {
        return armed && !ready && foregroundWaitMs >= TIMEOUT_MS;
    }
}
