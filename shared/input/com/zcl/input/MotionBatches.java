package com.zcl.input;

/** One queued worker task per run of adjacent movement samples. */
public final class MotionBatches {
    public static final class Batch {
        public final int pointer;
        public final boolean relative;
        private final int generation;
        private float x;
        private float y;

        private Batch(int pointer, boolean relative, int generation, float x, float y) {
            this.pointer = pointer;
            this.relative = relative;
            this.generation = generation;
            this.x = x;
            this.y = y;
        }

        public float x() { return x; }
        public float y() { return y; }
    }

    private Batch pending;
    private int generation;

    /** Returns a token only when a new worker task is required. */
    public synchronized Batch offer(int pointer, boolean relative, float x, float y) {
        if (pending != null && pending.pointer == pointer && pending.relative == relative) {
            pending.x = relative ? pending.x + x : x;
            pending.y = relative ? pending.y + y : y;
            return null;
        }
        pending = new Batch(pointer, relative, generation, x, y);
        return pending;
    }

    public synchronized Batch take(Batch batch) {
        if (pending == batch) pending = null;
        return generation == batch.generation ? batch : null;
    }

    public synchronized void seal() { pending = null; }

    public synchronized void cancel() {
        generation++;
        pending = null;
    }
}
