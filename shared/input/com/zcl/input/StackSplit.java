package com.zcl.input;

/** Pure count/plan logic; the game bridge owns gesture lifetime and commits using native menu clicks. */
public final class StackSplit {
    public static final long START_NANOS = 500_000_000L;
    public static final long STEP_NANOS = 120_000_000L;

    private StackSplit() {}

    public static int[] levels(int size) {
        if (size < 2) return new int[0];
        int[] values = new int[15];
        int used = 0;
        for (int i = 1; i <= 15; i++) {
            int amount = (int) Math.max(1, Math.min(size - 1L, (long) size * i / 16));
            if (used == 0 || values[used - 1] != amount) values[used++] = amount;
        }
        return java.util.Arrays.copyOf(values, used);
    }

    public static int preview(int[] levels, long elapsedNanos) {
        if (levels.length == 0 || elapsedNanos < START_NANOS) return 0;
        return levels[(int) Math.min(levels.length - 1L, (elapsedNanos - START_NANOS) / STEP_NANOS)];
    }

    public record Plan(int firstButton, int firstTake, int putBack) {}

    public static Plan plan(int size, int count) {
        if (count <= 0 || count >= size) throw new IllegalArgumentException("not a split");
        int half = size / 2 + size % 2;
        boolean withRight = count <= half;
        int firstTake = withRight ? half : size;
        return new Plan(withRight ? 1 : 0, firstTake, firstTake - count);
    }
}
