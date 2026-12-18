package com.zcl.client;

import android.app.Activity;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.hardware.*;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.*;
import java.util.Arrays;

/** Main looper only. Sensor and touch deltas feed the same ordered motion queue. */
final class TouchAssist implements SensorEventListener, View.OnAttachStateChangeListener {
    interface Motion { void send(float dx, float dy); }
    final float cameraStart, deadZone, sprint;
    final boolean drop, holdRight, inventoryTools;
    private final GameControlsView view;
    private final Motion output;
    private final SensorManager sensors;
    private final Sensor gyro;
    private final String mode;
    private final float sx, sy, gx, gy, threshold;
    private final boolean smooth, acceleration, calibrate;
    private boolean world, looking, held, active;
    private long previous;
    private float bx, by, bz, lastX, lastY;
    private int still;
    private final Gauge gauge;

    TouchAssist(GameControlsView view, Motion output) {
        this.view = view;
        this.output = output;
        Bundle b = ((Activity)view.getContext()).getIntent().getBundleExtra("touchOptions");
        if (b == null) b = Bundle.EMPTY;
        cameraStart = b.getFloat("start", .30f);
        deadZone = b.getFloat("dead", .18f);
        sprint = b.getFloat("sprint", .88f);
        drop = b.getBoolean("drop");
        inventoryTools = b.getBoolean("inventoryTools", true);
        holdRight = b.getBoolean("holdRight");
        sx = b.getFloat("sx", 1f);
        sy = b.getFloat("sy", 1f) * (b.getBoolean("invert") ? -1 : 1);
        smooth = b.getBoolean("smooth");
        acceleration = b.getBoolean("accel");
        gx = b.getFloat("gx", 1f) * (b.getBoolean("invertX") ? -1 : 1);
        gy = b.getFloat("gy", 1f) * (b.getBoolean("invertY") ? -1 : 1);
        threshold = b.getFloat("noise", .012f);
        calibrate = b.getBoolean("calibrate", true);
        mode = b.getString("gyro", "off");
        sensors = view.getContext().getSystemService(SensorManager.class);
        gyro = sensors == null || "off".equals(mode) ? null : sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        gauge = b.getBoolean("diag") ? new Gauge() : null;
        view.addOnAttachStateChangeListener(this);
    }

    void post(android.os.Handler worker, Runnable action) {
        if (gauge == null) { worker.post(action); return; }
        long start = System.nanoTime();
        gauge.pending.incrementAndGet();
        if (!worker.post(() -> {
            gauge.pending.decrementAndGet();
            gauge.delay = (System.nanoTime() - start) / 1000;
            android.os.Trace.beginSection("ZCL input dispatch to bridge");
            try { action.run(); } finally { android.os.Trace.endSection(); }
        })) gauge.pending.decrementAndGet();
    }
    void begin(MotionEvent e) {
        if (gauge != null) {
            gauge.start = System.nanoTime();
            int action = e.getActionMasked();
            gauge.pointers = action == MotionEvent.ACTION_CANCEL ? 0 : e.getPointerCount() -
                    ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) ? 1 : 0);
            if (action == MotionEvent.ACTION_MOVE) gauge.samples += e.getHistorySize() + 1;
        }
    }
    void end() {
        if (gauge != null) {
            gauge.times[gauge.index++ % gauge.times.length] = System.nanoTime() - gauge.start;
        }
    }
    void move(float x, float y) {
        if (x == 0 && y == 0) return;
        float scale = 1080f / Math.max(1, view.getHeight());
        x *= scale * sx;
        y *= scale * sy;
        if (acceleration) {
            float gain = 1 + Math.min(1f, (Math.abs(x) + Math.abs(y)) / 120f);
            x *= gain;
            y *= gain;
        }
        if (smooth) {
            lastX = x = .7f * x + .3f * lastX;
            lastY = y = .7f * y + .3f * lastY;
        }
        output.send(x, y);
    }
    void state(boolean world, boolean looking, boolean held) {
        this.world = world;
        this.looking = looking;
        this.held = held;
        if (!looking) lastX = lastY = 0;
        update();
    }
    private void update() {
        boolean want = world && gyro != null && view.isAttachedToWindow() && view.hasWindowFocus()
                && ("always".equals(mode) || ("touch".equals(mode) && looking) || ("key".equals(mode) && held));
        if (want == active) return;
        previous = 0;
        if (want) {
            try { active = sensors.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME); }
            catch (RuntimeException ignored) { active = false; }
        } else {
            sensors.unregisterListener(this);
            active = false;
        }
    }
    private final ViewTreeObserver.OnWindowFocusChangeListener focus = focused -> {
        if (!focused) state(false, false, false);
        else update();
    };
    @Override public void onViewAttachedToWindow(View v) {
        v.getViewTreeObserver().addOnWindowFocusChangeListener(focus);
        if (gauge != null) {
            v.getOverlay().add(gauge);
            v.post(gauge);
        }
        update();
    }
    @Override public void onViewDetachedFromWindow(View v) {
        state(false, false, false);
        v.getViewTreeObserver().removeOnWindowFocusChangeListener(focus);
        if (gauge != null) {
            v.removeCallbacks(gauge);
            v.getOverlay().remove(gauge);
        }
    }
    @Override public void onAccuracyChanged(Sensor s, int accuracy) {}
    @Override public void onSensorChanged(SensorEvent e) {
        if (!active || !world) return;
        if (gauge != null) gauge.gyroSamples++;
        long old = previous;
        previous = e.timestamp;
        if (old == 0 || previous <= old || previous - old > 100_000_000L) return;
        float x = e.values[0], y = e.values[1], z = e.values[2];
        if (calibrate && x*x + y*y + z*z < .0004f) {
            if (++still > 20) {
                bx += .04f * (x - bx);
                by += .04f * (y - by);
                bz += .04f * (z - bz);
            }
        } else still = 0;
        x -= bx; y -= by;
        Display d = view.getDisplay();
        if (d == null) return;
        float pitch, yaw;
        switch (d.getRotation()) {
            case Surface.ROTATION_90 -> { pitch = y; yaw = -x; }
            case Surface.ROTATION_180 -> { pitch = -x; yaw = -y; }
            case Surface.ROTATION_270 -> { pitch = -y; yaw = x; }
            default -> { pitch = x; yaw = y; }
        }
        float scale = (previous - old) * 1e-9f * 720f;
        float dx = Math.abs(yaw) <= threshold ? 0 : -yaw * scale * gx;
        float dy = Math.abs(pitch) <= threshold ? 0 : -pitch * scale * gy;
        if (dx != 0 || dy != 0) output.send(dx, dy);
    }

    private final class Gauge extends Drawable implements Runnable {
        final java.util.concurrent.atomic.AtomicInteger pending = new java.util.concurrent.atomic.AtomicInteger();
        volatile long delay;
        final long[] times = new long[256];
        final long[] sorted = new long[256];
        int index, pointers, samples, gyroSamples;
        long start, since = SystemClock.elapsedRealtime();
        String line = "", sub = "", queue = "";
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float dp = view.getResources().getDisplayMetrics().density;
        @Override public void run() {
            if (!view.isAttachedToWindow()) return;
            long now = SystemClock.elapsedRealtime(), dt = Math.max(1, now - since);
            int n = Math.min(index, times.length);
            System.arraycopy(times, 0, sorted, 0, n);
            Arrays.sort(sorted, 0, n);
            line = (view.touchEventMode() ? "Event" : "SDL") + "  ·  " + pointers + " 指  ·  移动 "
                + (samples * 1000L / dt) + " Hz  ·  陀螺仪 " + gyroSamples * 1000L / dt + " Hz";
            sub = "触控分发 P95  " + (n == 0 ? "—" : (sorted[(n * 95 + 99) / 100 - 1] / 1000) + " μs")
                + "  ·  不含游戏与显示";
            queue = "待分发 " + pending.get() + "  ·  最近排队 " + delay + " μs";
            since = now;
            samples = gyroSamples = index = 0;
            int left = Math.max(0, (view.getWidth() - (int)(300 * dp)) / 2);
            setBounds(left, (int)(38*dp), left + (int)(300*dp), (int)(100*dp));
            invalidateSelf();
            view.postDelayed(this, 1000);
        }
        @Override public void draw(Canvas c) {
            Rect r = getBounds();
            paint.setColor(0xb0202521);
            c.drawRoundRect(r.left, r.top, r.right, r.bottom, 10*dp, 10*dp, paint);
            paint.setTextSize(11*dp);
            paint.setColor(Color.WHITE);
            c.drawText(line, r.left+10*dp, r.top+17*dp, paint);
            c.drawText(sub, r.left+10*dp, r.top+35*dp, paint);
            c.drawText(queue, r.left+10*dp, r.top+52*dp, paint);
        }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
