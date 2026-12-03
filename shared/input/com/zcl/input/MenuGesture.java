package com.zcl.input;

import com.zcl.input.InputCoordinates.Point;
import com.zcl.input.InputCoordinates.Viewport;

/** Serial state for a menu touch, owned by the input worker. */
public final class MenuGesture {
    public enum Action { DOWN, DRAG, UP, CANCEL }

    @FunctionalInterface
    public interface Sink {
        void accept(Action action, Point point);
    }

    private final Sink sink;
    private Viewport viewport;
    private int pointerId = -1;
    private double downX;
    private double downY;
    private double slop;
    private long downAt;
    private boolean dragging;

    public MenuGesture(Sink sink) {
        this.sink = sink;
    }

    public int pointerId() {
        return pointerId;
    }

    public boolean isActive() {
        return viewport != null;
    }

    /**
     * Hands an in-progress menu gesture to a new finger. The old press is
     * cancelled before the new one starts so the game cannot keep a stale
     * carried stack attached to the previous pointer.
     */
    public boolean takeover(int id, Viewport bounds, double x, double y,
                            long time, double touchSlop) {
        if (pointerId < 0 || id == pointerId || !bounds.contains(x, y)) return false;
        cancel();
        down(id, bounds, x, y, time, touchSlop);
        return true;
    }

    public boolean fingerLifted(int id) {
        if (id != pointerId || pointerId < 0) return false;
        pointerId = -1;
        return true;
    }

    public void down(int id, Viewport bounds, double x, double y, long time, double touchSlop) {
        if (pointerId != -1 || !bounds.contains(x, y)) return;
        cancel();
        pointerId = id;
        viewport = bounds;
        downX = x;
        downY = y;
        downAt = time;
        slop = touchSlop;
        dragging = false;
        sink.accept(Action.DOWN, bounds.normalize(x, y));
    }

    public void move(double x, double y) {
        if (viewport == null) return;
        dragging |= Math.hypot(x - downX, y - downY) >= slop;
        if (dragging) sink.accept(Action.DRAG, viewport.normalize(x, y));
    }

    public long releaseDelay(long time, long minimumHold) {
        // Drags need the same settling window as taps: the game must process
        // the final move before MouseHandler sees the release, otherwise the
        // stack is placed at the previous hovered slot.
        return viewport == null ? 0 : Math.max(0, minimumHold - (time - downAt));
    }

    public void up(double x, double y) {
        up(x, y, false);
    }

    public void up(double x, double y, boolean useActualPosition) {
        if (viewport == null) return;
        Point point = viewport.normalize(dragging || useActualPosition ? x : downX,
                dragging || useActualPosition ? y : downY);
        viewport = null;
        pointerId = -1;
        sink.accept(Action.UP, point);
    }

    public void cancel() {
        if (viewport == null) return;
        viewport = null;
        pointerId = -1;
        sink.accept(Action.CANCEL, null);
    }
}
