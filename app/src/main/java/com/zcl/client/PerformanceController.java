package com.zcl.client;

import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;
import android.widget.TextView;
import com.zcl.performance.PerformanceSnapshot;
import com.zcl.performance.ThermalPolicy;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Main-thread controller. Surface frame-rate requests are display hints. */
final class PerformanceController {
    private final GameActivity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ThermalPolicy policy = new ThermalPolicy();
    private final PowerManager power;
    private final String profile;
    private final int custom;
    private final boolean monitor;
    private boolean running;
    private int applied = -1;
    private int observed;
    private float headroom = Float.NaN;
    private boolean headroomWarning;
    private int persisted = -1;
    private long lastHeadroom = -10_000;
    private TextView hud;
    private Surface surface;
    private final PowerManager.OnThermalStatusChangedListener listener = this::status;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            long now = SystemClock.elapsedRealtime();
            if (power != null && Build.VERSION.SDK_INT >= 30 && now - lastHeadroom >= 10_000) {
                lastHeadroom = now;
                try { headroom = power.getThermalHeadroom(10); }
                catch (RuntimeException ignored) { headroom = Float.NaN; }
                boolean warning = Float.isFinite(headroom) && headroom >= 0.8f;
                if (warning && !headroomWarning) Log.w("ZCLPerformance", "Thermal headroom warning: " + headroom);
                headroomWarning = warning;
            }
            apply(policy.update(observed, now));
            if (monitor || hud != null && hud.getVisibility() == android.view.View.VISIBLE) {
                long[] stats = null;
                try { stats = GameActivity.nativePerformanceStats(); }
                catch (UnsatisfiedLinkError ignored) { }
                PerformanceSnapshot snapshot = PerformanceSnapshot.from(stats, policy.level(), headroom,
                        applied, System.currentTimeMillis());
                if (monitor) Log.i("ZCLPerformance", snapshot.toString());
                if (hud != null) {
                    String room = Float.isFinite(headroom)
                            ? String.format(java.util.Locale.ROOT, "%.2f", headroom) : "—";
                    hud.setText(snapshot.hud() + "\n" + (profile == null ? "legacy" : profile)
                            + "  " + GameActivity.gameSurfaceHeight + "p  H " + room
                            + (headroomWarning ? " ⚠" : ""));
                }
            }
            handler.postDelayed(this, 1000);
        }
    };

    PerformanceController(GameActivity activity, Intent intent) {
        this.activity = activity;
        power = activity.getSystemService(PowerManager.class);
        profile = intent.getStringExtra("zclProfile");
        custom = intent.getIntExtra("zclTargetFps", 60);
        monitor = intent.getBooleanExtra("zclMonitor", false);
    }

    void setHud(TextView view) { hud = view; }
    void setSurface(Surface value) {
        surface = value;
        requestRate();
    }
    void start() {
        if (running) return;
        running = true;
        if (power != null) {
            status(power.getCurrentThermalStatus());
            power.addThermalStatusListener(listener);
        }
        handler.post(tick);
    }
    void stop() {
        if (!running) return;
        running = false;
        handler.removeCallbacks(tick);
        if (power != null) power.removeThermalStatusListener(listener);
        persist(policy.level());
    }
    void finish() {
        stop();
        persist(policy.level());
    }
    private void status(int status) {
        if (!running) return;
        int previous = observed;
        observed = status >= PowerManager.THERMAL_STATUS_SEVERE ? 3
                : status >= PowerManager.THERMAL_STATUS_MODERATE ? 2
                : status >= PowerManager.THERMAL_STATUS_LIGHT ? 1 : 0;
        if (observed == 3 && previous != 3) {
            try { GameActivity.nativeThermalFallback(); }
            catch (LinkageError | RuntimeException error) {
                Log.w("ZCLPerformance", "Native thermal fallback unavailable", error);
            }
            activity.reportThermalAffinity();
        }
        apply(policy.update(observed, SystemClock.elapsedRealtime()));
    }
    private void apply(int level) {
        if (persisted != level) persist(level);
        int target = ThermalPolicy.target(profile, custom, level);
        if (target == applied) return;
        applied = target;
        requestRate();
    }
    private void requestRate() {
        if (Build.VERSION.SDK_INT < 30 || surface == null || !surface.isValid() || applied <= 0) return;
        try { surface.setFrameRate(applied, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT); }
        catch (RuntimeException error) { Log.w("ZCLPerformance", "Frame rate request failed", error); }
    }
    private void persist(int level) {
        long timestamp = System.currentTimeMillis();
        File file = new File(activity.getFilesDir(), "zcl-thermal");
        android.util.AtomicFile atomic = new android.util.AtomicFile(file);
        FileOutputStream stream = null;
        try {
            stream = atomic.startWrite();
            stream.write((level + " " + timestamp + "\n").getBytes(StandardCharsets.UTF_8));
            atomic.finishWrite(stream);
            persisted = level;
        } catch (Exception error) {
            if (stream != null) atomic.failWrite(stream);
            Log.w("ZCLPerformance", "Cannot persist thermal state", error);
        }
    }
}
