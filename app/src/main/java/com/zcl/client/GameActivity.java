package com.zcl.client;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.View;
import android.widget.RelativeLayout;
import android.widget.TextView;

import com.zcl.input.GameSurfacePolicy;

import org.libsdl.app.SDLActivity;
import org.libsdl.app.SDLSurface;

import java.io.File;
import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * G1 host: SDLActivity owns the SurfaceView/lifecycle, and native code creates
 * a Vulkan surface with SDL_Vulkan_CreateSurface + clears 300 frames.
 */
public final class GameActivity extends SDLActivity {
    static {
        System.loadLibrary("zclgamehost");
        System.loadLibrary("zclg1");
    }

    private static final String GAME_READY = "com.zcl.client.GAME_READY";
    private static final String UI_RELEASED = "com.zcl.client.UI_RELEASED";
    private static final String SESSION = "zclSession";
    private final java.util.concurrent.CountDownLatch uiReleased = new java.util.concurrent.CountDownLatch(1);
    private volatile boolean gateClosed;
    private boolean receiverRegistered;
    private volatile boolean released;
    private long readyDeadline;
    private final Runnable repeatReady = this::announceReady;
    private String handoffSession;
    private LoadingGateView loadingView;
    private final BroadcastReceiver releaseReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (handoffSession == null || !handoffSession.equals(intent.getStringExtra(SESSION))) return;
            if (UI_RELEASED.equals(intent.getAction())) {
                released = true;
                surfaceHandler.removeCallbacks(repeatReady);
                uiReleased.countDown();
            } else if ("com.zcl.client.GAME_QUERY".equals(intent.getAction()) && !gateClosed) {
                sendBroadcast(new Intent("com.zcl.client.GAME_ALIVE").setPackage(getPackageName())
                        .putExtra(SESSION, handoffSession));
            }
        }
    };

    private void prepareHandoff() {
        handoffSession = getIntent().getStringExtra(SESSION);
        if (handoffSession == null || handoffSession.isEmpty()) return;
        IntentFilter filter = new IntentFilter(UI_RELEASED);
        filter.addAction("com.zcl.client.GAME_QUERY");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(releaseReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(releaseReceiver, filter);
        receiverRegistered = true;
    }

    private void loadingFrameCommitted() {
        readyDeadline = SystemClock.uptimeMillis() + 45_000L;
        announceReady();
    }

    private void announceReady() {
        if (gateClosed || released || handoffSession == null || handoffSession.isEmpty()) return;
        if (SystemClock.uptimeMillis() >= readyDeadline) return;
        sendBroadcast(new Intent(GAME_READY).setPackage(getPackageName()).putExtra(SESSION, handoffSession));
        surfaceHandler.removeCallbacks(repeatReady);
        surfaceHandler.postDelayed(repeatReady, 1000L);
    }

    private void removeLoadingView() {
        if (loadingView != null) {
            if (loadingView.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) loadingView.getParent()).removeView(loadingView);
            }
            loadingView = null;
        }
    }

    private TextView overlay;
    private boolean graphicsPreflightFailed;
    private GameControlsView touchControls;
    private View gameView;
    private volatile boolean useSurfaceView;
    private boolean performanceCapture;
    private boolean surfaceReady;
    private boolean foreground;
    private volatile boolean frameReady;
    private GameLaunchSession launchSession;
    private String launchSessionId;
    private final java.util.concurrent.atomic.AtomicLong captureRevision = new java.util.concurrent.atomic.AtomicLong();
    private volatile String captureInputMode = "unknown";
    private final Runnable frameProbe = this::probeFrame;
    private final GameSurfacePolicy.ForegroundWait surfaceWait = new GameSurfacePolicy.ForegroundWait();
    private int frameProbeAttempts;
    private int surfaceGeneration;
    private final Handler surfaceHandler = new Handler(Looper.getMainLooper());
    private final Runnable surfaceTimeout = this::checkSurfaceTimeout;
    private File surfaceMarker;
    private String surfaceAttempt;
    private volatile boolean inputModeLogged;

    private volatile boolean reportNativeAffinity;
    private String lastAffinityReport;
    private File affinityDirectory;
    private PerformanceController performance;

    @Override
    protected void onResume() {
        super.onResume();
        nativeProbeForeground(true);
        foreground = true;
        if (performance != null) performance.start();
        captureRevision.incrementAndGet();
        armSurfaceTimeout();
        scheduleFrameProbe();
    }

    private void armSurfaceTimeout() {
        if (!foreground || !useSurfaceView || surfaceReady || mSDLThread != null || surfaceWait.waiting()) return;
        surfaceHandler.postDelayed(surfaceTimeout, surfaceWait.start(SystemClock.uptimeMillis()));
    }

    @Override
    protected void onPause() {
        foreground = false;
        if (performance != null) performance.stop();
        captureRevision.incrementAndGet();
        surfaceHandler.removeCallbacks(frameProbe);
        stopSurfaceTimeout();
        if (touchControls != null) touchControls.cancelInput();
        nativeProbeForeground(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        gateClosed = true;
        surfaceHandler.removeCallbacks(repeatReady);
        uiReleased.countDown();
        if (receiverRegistered) {
            unregisterReceiver(releaseReceiver);
            receiverRegistered = false;
        }
        removeLoadingView();
        if (performance != null) performance.finish();
        stopSurfaceTimeout();
        surfaceHandler.removeCallbacks(frameProbe);
        super.onDestroy();
    }

    void reportThermalAffinity() {
        if (touchControls != null) touchControls.reportAffinity();
    }

    private void configureAffinity(File gameDir) {
        boolean experiment = getIntent().getBooleanExtra("coreExperiment", false);
        affinityDirectory = gameDir;
        reportNativeAffinity = experiment;
        if (reportNativeAffinity) {
            nativeConfigureAffinity(true);
            refreshAffinityReport();
        } else {
            writeAffinityReport(gameDir, experiment ? "system: unsupported device\n" : "system: experiment off\n");
        }
    }

    void refreshAffinityReport() {
        if (reportNativeAffinity && affinityDirectory != null) {
            writeAffinityReport(affinityDirectory, nativeAffinityReport());
        }
    }

    private synchronized void writeAffinityReport(File gameDir, String report) {
        if (report.equals(lastAffinityReport)) return;
        try (java.io.FileWriter output = new java.io.FileWriter(new File(gameDir, "affinity.log"))) {
            output.write(report);
            lastAffinityReport = report;
        } catch (java.io.IOException ex) {
            Log.w("ZCLAffinity", "Unable to record scheduling policy", ex);
        }
    }

    private static native String nativeAffinityReport();
    static native long nativeInputState();
    static native long nativeTouchMeta(long state);
    static native boolean nativeInputEventsAvailable();
    static native boolean nativeEventInputActive();
    static native int nativeOpenInputNotifications();
    static native long[] nativeReadInputNotification();
    static native void nativeDisableInputEvents();
    static native void nativeInputHudVisible(boolean visible);

    private volatile File pendingEventStartup;

    boolean affinityExperimentRequested() {
        return getIntent().getBooleanExtra("coreExperiment", false);
    }

    boolean eventInputRequested() {
        return getIntent().getBooleanExtra("eventInput", false);
    }

    void onInputModeResolved() {
        File marker = pendingEventStartup;
        if (marker != null && (marker.delete() || !marker.exists())) pendingEventStartup = null;
    }

    void reportActualInputMode(int mode) {
        updateCaptureInput(mode == 1 ? "event" : "compatibility");
        inputModeLogged = true;
    }

    private String[] prepareInputAgent(File gameDir, File jre, String version, File bridge, String[] options) {
        if (!eventInputRequested()) return options;
        File marker = new File(gameDir, ".input-agent-v2-starting");
        String attempt = Long.toString(getIntent().getLongExtra("eventInputAttempt", 0L));
        try {
            if (marker.isFile() && attempt.equals(new String(java.nio.file.Files.readAllBytes(marker.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8))) {
                inputStartupLog(gameDir, "compatibility: prior event startup did not become ready; re-enable event input to retry");
                return options;
            }
            // HotSpot splits -agentpath at the first '='. Android package install
            // directories contain '=' padding, while the staged JRE path does not.
            File instrument = new File(jre, "lib/libinstrument.so");
            if (!"26.3".equals(version) || !bridge.isFile() || !nativeInputEventsAvailable()
                    || !instrument.isFile() || instrument.getAbsolutePath().contains("=")
                    || !new String(java.nio.file.Files.readAllBytes(new File(jre, "release").toPath()),
                            java.nio.charset.StandardCharsets.UTF_8).contains("java.instrument")) {
                inputStartupLog(gameDir, "compatibility: Java agent prerequisites unavailable");
                return options;
            }
            stageGameJar(gameDir, "zcl-input-agent.jar");
            stageGameJar(gameDir, "zcl-input-hooks.jar");
            java.nio.file.Files.write(marker.toPath(), attempt.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            pendingEventStartup = marker;
            // The bundled Android JRE's manifest path conversion can fault in its iconv shim.
            // HotSpot can load the callback JAR directly from the bootstrap append option.
            String[] result = java.util.Arrays.copyOf(options, options.length + 2);
            result[options.length] = "-Xbootclasspath/a:" + new File(gameDir, "zcl-input-hooks.jar").getAbsolutePath();
            result[options.length + 1] = "-agentpath:" + instrument.getAbsolutePath()
                    + "=" + new File(gameDir, "zcl-input-agent.jar").getAbsolutePath();
            inputStartupLog(gameDir, "event input requested");
            return result;
        } catch (java.io.IOException | RuntimeException error) {
            onInputModeResolved();
            inputStartupLog(gameDir, "compatibility: " + error);
            return options;
        }
    }

    private static void inputStartupLog(File dir, String message) {
        Log.i("ZCLInput", message);
        try {
            java.nio.file.Files.write(new File(dir, "input-startup.log").toPath(),
                    (message + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException error) {
            Log.w("ZCLInput", "Cannot write input startup log", error);
        }
    }
    static native boolean nativeInputBridgeFailed();
    static native void nativeMenuEvent(int action, long state, double x, double y, int traceCookie,
                                       boolean performanceCapture);
    static native int nativeInputRole(int role);
    private static native int nativeConfigureAffinity(boolean supported);
    static native void nativeThermalFallback();
    static native long[] nativePerformanceStats();
    private static native void nativeProbeForeground(boolean foreground);


    com.zcl.input.InputCoordinates.Viewport viewportFor(android.view.View overlay) {
        if (gameView == null || gameSurfaceWidth <= 0 || gameSurfaceHeight <= 0) {
            return new com.zcl.input.InputCoordinates.Viewport(0, 0, 0, 0);
        }
        // The displayed rectangle is independent of the backing buffer size.
        return new com.zcl.input.InputCoordinates.Viewport(
                gameView.getX() - overlay.getX(), gameView.getY() - overlay.getY(),
                gameView.getWidth(), gameView.getHeight());
    }

    static volatile int gameSurfaceWidth = 0;
    static volatile int gameSurfaceHeight = 0;
    /** Set from the launcher when the Fabric profile contains Traveler's Backpack. */
    static volatile boolean travelersBackpack = false;

    @Override
    protected String[] getLibraries() {
        // SDL3 only: the JVM host does not use SDL_main/libmain.
        return new String[] { "SDL3" };
    }

    private void hideSystemBars() {
        androidx.core.view.WindowInsetsControllerCompat controller =
                androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        controller.setSystemBarsBehavior(
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // System Back is a navigation gesture on the K80; map it to Esc so it
        // closes the current screen instead of finishing the game activity.
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                SDLActivity.onNativeKeyDown(KeyEvent.KEYCODE_ESCAPE);
                SDLActivity.onNativeKeyUp(KeyEvent.KEYCODE_ESCAPE);
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        // Gesture navigation calls this directly. Never finish the activity.
        SDLActivity.onNativeKeyDown(KeyEvent.KEYCODE_ESCAPE);
        SDLActivity.onNativeKeyUp(KeyEvent.KEYCODE_ESCAPE);
    }

    static void showSoftKeyboard() {
        SDLActivity.showTextInput(android.text.InputType.TYPE_CLASS_TEXT, 0, 0, 1, 1);
    }

    static void hideSoftKeyboard() {
        SDLActivity.sendMessage(3, 0);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
        }
    }

    @Override
    public void setOrientationBis(int w, int h, boolean resizable, String hint) {
        // SDL asks for FULL_USER or a size-derived orientation when its window
        // is created. That can flip a rotation-locked phone to portrait after
        // the window already exists, leaving the game buffer rotated. FCL
        // solves this by swallowing the request and forcing sensor landscape.
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    @Override
    protected void main() {
        String result;
        try {
            if (handoffSession != null && !handoffSession.isEmpty()) {
                if (!uiReleased.await(45, java.util.concurrent.TimeUnit.SECONDS) || gateClosed) {
                    result = "失败：启动界面交接超时";
                    completeMain(result);
                    return;
                }
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            completeMain("失败：启动已取消");
            return;
        }
        String loaderKind = getIntent().getStringExtra("loaderKind");
        boolean fabric = "fabric".equals(loaderKind)
                || (loaderKind == null && getIntent().getBooleanExtra("fabric", false));
        if (getIntent().getBooleanExtra("minecraft", false) || fabric) {
            result = runMinecraft(fabric);
        } else {
            result = nativeRunSdlVulkanDemo();
        }
        completeMain(result);
    }

    private void completeMain(String result) {
        synchronized (this) {
            vmStarting = false;
            if (result.startsWith("OK") && frameReady) recordLaunch("exited", "");
            else recordLaunch("failed", graphicsPreflightFailed ? "图形能力检查失败"
                    : frameReady ? "游戏运行中退出" : vmAttempted ? "Java 未生成游戏画面" : "游戏运行时准备失败");
        }
        final String shown = graphicsPreflightFailed
                ? result + "\n图形能力检查未通过。请查看「日志 → 图形能力」。" : result;
        runOnUiThread(() -> {
            gateClosed = true;
            surfaceHandler.removeCallbacks(repeatReady);
            removeLoadingView();
            if (overlay != null) {
                overlay.setVisibility(View.VISIBLE);
                overlay.setText(shown.startsWith("OK") ? shown : "G1/G2：" + shown);
                overlay.setTextColor(shown.startsWith("OK") ? 0xFF6CC349 : 0xFFF46D6D);
            }
        });
    }

    void hideStartupStatus() {
        if (overlay != null) overlay.setVisibility(View.GONE);
        if (!inputModeLogged) reportActualInputMode(nativeEventInputActive() ? 1 : 0);
    }

    private void updateCaptureInput(String mode) {
        if (!mode.equals(captureInputMode)) {
            captureInputMode = mode;
            captureRevision.incrementAndGet();
            Log.i("ZCLPerformance", "input=" + mode);
        }
    }

    void showBridgeWarning() {
        updateCaptureInput("sdl-fallback");
        if (overlay == null) return;
        overlay.setText("触控桥接不可用，已切换到 SDL 输入");
        overlay.setVisibility(View.VISIBLE);
    }

    private void recordLaunch(String stage, String detail) {
        if (launchSession == null) return;
        try {
            launchSession.record(stage, detail);
        } catch (java.io.IOException error) {
            Log.w("ZCLG2", "Cannot record launch stage " + stage, error);
        }
    }

    private synchronized void firstFrame() {
        if (frameReady || !vmStarting) return;
        recordLaunch("ready", "");
        frameReady = true;
        if (useSurfaceView && surfaceMarker != null) {
            if (surfaceMarker.delete() || !surfaceMarker.exists()) {
                Log.i("ZCLPerformance", "SurfaceView game window ready");
            } else {
                Log.w("ZCLPerformance", "Cannot clear SurfaceView startup marker");
            }
        }
        runOnUiThread(this::removeLoadingView);
        if (overlay != null && !nativeInputBridgeFailed()) overlay.setVisibility(View.GONE);
    }

    private volatile boolean vmStarting;
    private boolean vmAttempted;

    private void scheduleFrameProbe() {
        surfaceHandler.removeCallbacks(frameProbe);
        if (foreground && useSurfaceView && surfaceReady && launchSession != null && !frameReady) {
            surfaceHandler.postDelayed(frameProbe, frameProbeAttempts < 8 ? 250L : 1_000L);
        }
    }

    private void probeFrame() {
        if (!foreground || !useSurfaceView || !surfaceReady || frameReady || isFinishing()) return;
        android.view.Surface surface = mSurface.getHolder().getSurface();
        frameProbeAttempts++;
        if (!vmStarting || !surface.isValid()) {
            scheduleFrameProbe();
            return;
        }
        android.graphics.Bitmap pixel = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888);
        int generation = surfaceGeneration;
        try {
            android.view.PixelCopy.request(surface, pixel, result -> {
                pixel.recycle();
                if (result == android.view.PixelCopy.SUCCESS && generation == surfaceGeneration
                        && foreground && surfaceReady && !isFinishing()) firstFrame();
                else scheduleFrameProbe();
            }, surfaceHandler);
        } catch (IllegalArgumentException error) {
            pixel.recycle();
            scheduleFrameProbe();
        }
    }

    private String vulkanLibrary(File gameDir) {
        File diagnostics = new File(gameDir, "graphics.log");
        try {
            System.loadLibrary("zclvulkan");
            int result = nativeProbeGraphics(diagnostics.getAbsolutePath());
            graphicsPreflightFailed = result == 0;
            nativeUseSurfaceViewTransformCompat(useSurfaceView);
            if (result == 2 || useSurfaceView) {
                File adapter = new File(getApplicationInfo().nativeLibraryDir, "libzclvulkan.so");
                if (adapter.isFile()) {
                    Log.i("ZCLGraphics", "System Vulkan adapter: SurfaceView transform=" + useSurfaceView
                            + ", KHR vertex divisor alias=" + (result == 2));
                    return adapter.getAbsolutePath();
                }
            }
        } catch (LinkageError error) {
            Log.w("ZCLGraphics", "Graphics preflight is unavailable", error);
        }
        return "libvulkan.so";
    }

    private static native int nativeProbeGraphics(String reportPath);
    private static native void nativeUseSurfaceViewTransformCompat(boolean enabled);

    private String runMinecraft(boolean fabric) {
        try {
            Log.i("ZCLG2", "runMinecraft start fabric=" + fabric);
            File jre = new File(getFilesDir(), "jre25");
            File gameDir = pathExtra("instanceDir", new File(getFilesDir(), "mc26.3"));
            File runtimeDir = pathExtra("runtimeDir", gameDir);
            File librariesDir = pathExtra("librariesDir", new File(runtimeDir, "libraries"));
            File assetsDir = pathExtra("assetsDir", new File(runtimeDir, "assets"));
            File client = pathExtra("clientJar", new File(gameDir, "client.jar"));
            String versionId = getIntent().getStringExtra("versionId");
            if (versionId == null || versionId.isEmpty()) versionId = "26.3";
            configureAffinity(gameDir);
            Log.i("ZCLG2", "jre=" + jre + " exists=" + new File(jre, "lib/modules").exists());
            Log.i("ZCLG2", "gameDir=" + gameDir + " client=" + client.exists());
            if (!new File(jre, "lib/modules").exists()) {
                return "失败：缺少 JRE，请先运行 G0";
            }
            if (!client.exists()) {
                return "失败：缺少 " + client;
            }
            File mods = new File(gameDir, "mods");
            if (fabric && !mods.isDirectory()) {
                return "失败：缺少 " + mods;
            }
            List<String> jars = new ArrayList<>();
            String kind = getIntent().getStringExtra("loaderKind");
            if (kind == null) kind = fabric ? "fabric" : "vanilla";
            org.json.JSONObject loader = null;
            String[] extraJvm = new String[0];
            File descriptor = new File(gameDir, "zcl-loader.json");
            if ("forge".equals(kind) || "neoforge".equals(kind) || fabric && descriptor.isFile()) {
                String loaderVersion = getIntent().getStringExtra("loaderVersion");
                if (fabric && (loaderVersion == null || loaderVersion.isEmpty())) loaderVersion = "0.20.1";
                loader = new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(descriptor.toPath()),
                        java.nio.charset.StandardCharsets.UTF_8));
                if (!kind.equals(loader.getString("loader")) || !versionId.equals(loader.getString("game"))
                        || !loader.getString("loaderVersion").equals(loaderVersion)) {
                    return "失败：实例启动描述与加载器不匹配";
                }
                org.json.JSONArray classpath = loader.getJSONArray("classpath");
                for (int i = 0; i < classpath.length(); i++) {
                    String path = classpath.getString(i);
                    if (!new File(path).isFile()) return "失败：启动依赖缺失 " + new File(path).getName();
                    jars.add(path);
                }
                org.json.JSONArray jvm = loader.getJSONArray("jvm");
                extraJvm = new String[jvm.length()];
                for (int i = 0; i < jvm.length(); i++) extraJvm[i] = jvm.getString(i);
            } else {
                jars.add(client.getAbsolutePath());
                collectJars(librariesDir, jars, fabric);
            }
            File bridge = null;
            try {
                bridge = stageGameJar(gameDir, "game-bridge.jar");
                jars.add(bridge.getAbsolutePath());
            } catch (java.io.IOException error) {
                Log.e("ZCLG2", "Game input bridge extraction failed; continuing with SDL", error);
            }
            StringBuilder cp = new StringBuilder();
            for (String j : jars) {
                if (cp.length() > 0) cp.append(':');
                cp.append(j);
            }
            String token = getIntent().getStringExtra("accessToken");
            String uuid = getIntent().getStringExtra("uuid");
            String username = getIntent().getStringExtra("username");
            if (token == null || token.isEmpty()) token = "0";
            if (uuid == null || uuid.isEmpty()) uuid = "00000000000000000000000000000000";
            if (username == null || username.isEmpty()) username = "Dev";
            String userType = "0".equals(token) ? "legacy" : "msa";
            String mainClass = loader != null ? loader.getString("main") : fabric
                    ? "net.fabricmc.loader.impl.launch.knot.KnotClient"
                    : "net.minecraft.client.main.Main";
            String assetIndex = "34";
            File versionJson = new File(runtimeDir, "versions/" + versionId + "/" + versionId + ".json");
            if (versionJson.isFile()) {
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.FileReader(versionJson))) {
                    StringBuilder text = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) text.append(line);
                    String id = new org.json.JSONObject(text.toString())
                            .optJSONObject("assetIndex").optString("id");
                    if (!id.isEmpty()) assetIndex = id;
                } catch (Exception ignored) {
                }
            }
            File[] indexes = new File(assetsDir, "indexes").listFiles(
                    (dir, name) -> name.endsWith(".json"));
            if ("34".equals(assetIndex) && indexes != null && indexes.length > 0) {
                assetIndex = indexes[0].getName().replace(".json", "");
            }
            String args = String.join("\n",
                    "--username", username,
                    "--version", versionId,
                    "--gameDir", gameDir.getAbsolutePath(),
                    "--assetsDir", assetsDir.getAbsolutePath(),
                    "--assetIndex", assetIndex,
                    "--uuid", uuid,
                    "--accessToken", token,
                    "--clientId", "0",
                    "--xuid", "0",
                    "--userType", userType,
                    "--versionType", "release",
                    "--graphicsBackend", "vulkan",
                    "--width", "1280",
                    "--height", "720");
            if (loader != null) {
                org.json.JSONArray additional = loader.getJSONArray("args");
                for (int i = 0; i < additional.length(); i++) args += "\n" + additional.getString(i);
            }
            java.util.Map<String, String> gameOptions = GameOptions.prepareLaunch(gameDir, client);
            Log.i("ZCLOptions", "instance=" + gameDir.getName()
                    + " renderDistance=" + gameOptions.getOrDefault("renderDistance", "default")
                    + " simulationDistance=" + gameOptions.getOrDefault("simulationDistance", "default")
                    + " maxFps=" + gameOptions.getOrDefault("maxFps", "default"));
            if (bridge != null) {
                extraJvm = prepareInputAgent(gameDir, jre, versionId, bridge, extraJvm);
            }
            Log.i("ZCLG2", "classpath jars=" + jars.size() + " gameDir=" + gameDir + " main=" + mainClass);
            String vulkan = vulkanLibrary(gameDir);
            if (useSurfaceView && surfaceMarker != null) {
                try {
                    java.nio.file.Files.write(surfaceMarker.toPath(),
                            surfaceAttempt.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                } catch (java.io.IOException error) {
                    Log.w("ZCLPerformance", "Cannot save SurfaceView startup marker", error);
                }
            }
            recordLaunch("jvm", "");
            vmAttempted = true;
            vmStarting = true;
            return nativeRunJvmMain(
                    jre.getAbsolutePath(),
                    cp.toString(),
                    getApplicationInfo().nativeLibraryDir,
                    getCacheDir().getAbsolutePath(),
                    mainClass,
                    args,
                    gameDir.getAbsolutePath(),
                    vulkan, extraJvm, false);
        } catch (Throwable t) {
            Log.e("ZCLG2", "runMinecraft failed", t);
            return "失败：" + t;
        }
    }

    private File stageGameJar(File directory, String name) throws java.io.IOException {
        String expected;
        try (java.io.BufferedReader asset = new java.io.BufferedReader(new java.io.InputStreamReader(
                getAssets().open(name + ".sha256"), java.nio.charset.StandardCharsets.US_ASCII))) {
            expected = asset.readLine();
        }
        if (expected == null || !expected.matches("[a-f0-9]{64}")) throw new java.io.IOException("Invalid digest for " + name);
        java.nio.file.Path target = new File(directory, name).toPath();
        if (java.nio.file.Files.isRegularFile(target)) {
            try {
                if (expected.equals(jarDigest(target))) return target.toFile();
            } catch (java.io.IOException error) {
                Log.w("ZCLG2", "Could not read staged " + name + "; replacing", error);
            }
        }
        java.nio.file.Path stage = java.nio.file.Files.createTempFile(directory.toPath(), name, ".tmp");
        try (java.io.InputStream asset = getAssets().open(name)) {
            java.nio.file.Files.copy(asset, stage, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            if (!expected.equals(jarDigest(stage))) throw new java.io.IOException("Digest mismatch for " + name);
            verifyBridgeJar(stage, name);
            try {
                java.nio.file.Files.move(stage, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                java.nio.file.Files.move(stage, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return target.toFile();
        } finally {
            java.nio.file.Files.deleteIfExists(stage);
        }
    }

    private static void verifyBridgeJar(java.nio.file.Path file, String name) throws java.io.IOException {
        String entry = switch (name) {
            case "zcl-input-hooks.jar" -> "com/zcl/hooks/InputHooks.class";
            case "zcl-input-agent.jar" -> "com/zcl/agent/InputAgent.class";
            default -> "com/zcl/gamebridge/GameInputBridge.class";
        };
        try (java.util.jar.JarFile jar = new java.util.jar.JarFile(file.toFile())) {
            if (jar.getJarEntry(entry) == null) throw new java.io.IOException("Missing entry in " + name);
            if (name.equals("zcl-input-agent.jar")) {
                java.util.jar.Manifest manifest = jar.getManifest();
                if (manifest == null
                        || !"com.zcl.agent.InputAgent".equals(manifest.getMainAttributes().getValue("Premain-Class"))
                        || manifest.getMainAttributes().getValue("Boot-Class-Path") != null) {
                    throw new java.io.IOException("Invalid input agent manifest");
                }
            }
        }
    }

    private static String jarDigest(java.nio.file.Path jar) throws java.io.IOException {
        java.security.MessageDigest digest;
        try {
            digest = java.security.MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
        try (java.io.InputStream input = java.nio.file.Files.newInputStream(jar)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        char[] digits = "0123456789abcdef".toCharArray();
        StringBuilder hex = new StringBuilder(64);
        for (byte value : digest.digest()) {
            hex.append(digits[(value & 0xff) >> 4]).append(digits[value & 0xf]);
        }
        return hex.toString();
    }

    private File pathExtra(String key, File fallback) {
        String value = getIntent().getStringExtra(key);
        return value == null || value.isEmpty() ? fallback : new File(value);
    }

    private static void collectJars(File dir, List<String> out, boolean fabric) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                if (!fabric && "fabricmc".equals(f.getName())) continue;
                collectJars(f, out, fabric);
            } else if (f.getName().endsWith(".jar")) {
                out.add(f.getAbsolutePath());
            }
        }
    }

    private void chooseSurfacePath() {
        if (!getIntent().getBooleanExtra("surfaceViewExperiment", false)) return;
        File instance = pathExtra("instanceDir", new File(getFilesDir(), "mc26.3"));
        surfaceMarker = new File(instance, ".surface-view-starting");
        surfaceAttempt = Long.toString(getIntent().getLongExtra("surfaceViewAttempt", 0L));
        try {
            if (surfaceMarker.isFile()
                    && surfaceAttempt.equals(new String(java.nio.file.Files.readAllBytes(surfaceMarker.toPath()),
                            java.nio.charset.StandardCharsets.UTF_8))) {
                Log.w("ZCLPerformance", "TextureView fallback: prior SurfaceView JVM exited before window ready");
                return;
            }
        } catch (java.io.IOException error) {
            Log.w("ZCLPerformance", "TextureView fallback: cannot read SurfaceView startup marker", error);
            return;
        }
        useSurfaceView = true;
    }

    private int[] renderSize() {
        android.graphics.Rect bounds = getWindowManager().getCurrentWindowMetrics().getBounds();
        int width = Math.max(bounds.width(), bounds.height());
        int height = Math.min(bounds.width(), bounds.height());
        int targetHeight = getIntent().getIntExtra("renderHeight", 0);
        if (targetHeight > 0 && height > 0) {
            width = (Math.round(targetHeight * (width / (float) height)) / 2) * 2;
            height = targetHeight;
        }
        return new int[]{width, height};
    }

    private void changeGameBuffer(int width, int height) {
        if (touchControls != null) touchControls.cancelInput();
        gameSurfaceWidth = width;
        gameSurfaceHeight = height;
        boolean wasReady = surfaceReady;
        surfaceReady = width > 0 && height > 0;
        surfaceGeneration++;
        captureRevision.incrementAndGet();
        if (surfaceReady) {
            stopSurfaceTimeout();
            if (!wasReady && !vmStarting && !frameReady) recordLaunch("surface", "");
        } else {
            armSurfaceTimeout();
        }
        scheduleFrameProbe();
    }

    private void reportSurface(String path) {
        Log.i("ZCLPerformance", "surface=" + path + " buffer=" + gameSurfaceWidth + "x" + gameSurfaceHeight
                + " view=" + gameView.getWidth() + "x" + gameView.getHeight());
    }

    private void stopSurfaceTimeout() {
        surfaceHandler.removeCallbacks(surfaceTimeout);
        surfaceWait.stop(SystemClock.uptimeMillis());
    }

    private void checkSurfaceTimeout() {
        if (!surfaceWait.waiting()) return;
        long elapsed = surfaceWait.elapsed(SystemClock.uptimeMillis());
        if (GameSurfacePolicy.shouldFallback(useSurfaceView && mSDLThread == null, surfaceReady, elapsed)) {
            stopSurfaceTimeout();
            useSurfaceView = false;
            Log.w("ZCLPerformance", "TextureView fallback: no valid landscape SurfaceView buffer after 3s in foreground");
            installTextureView();
        }
    }

    @Override protected SDLSurface createSDLSurface(android.content.Context context) {
        return new SDLSurface(context) {
            private int expectedWidth;
            private int expectedHeight;
            private int bufferWidth;
            private int bufferHeight;
            private int surfaceFormat;
            private boolean forwarded;

            {
                if (useSurfaceView) {
                    updateFixedSize();
                    addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                        if (!useSurfaceView) return;
                        updateFixedSize();
                        forwardIfReady(getHolder());
                    });
                }
            }

            private void updateFixedSize() {
                int[] size = renderSize();
                if (size[0] <= 0 || size[1] <= 0
                        || size[0] == expectedWidth && size[1] == expectedHeight) return;
                expectedWidth = size[0];
                expectedHeight = size[1];
                getHolder().setFixedSize(expectedWidth, expectedHeight);
            }

            @Override public void surfaceCreated(SurfaceHolder holder) {
                if (holder == null && !useSurfaceView) super.surfaceCreated(null);
            }

            @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                if (holder == null) {
                    if (!useSurfaceView) super.surfaceChanged(null, format, width, height);
                } else if (useSurfaceView) {
                    bufferWidth = width;
                    bufferHeight = height;
                    surfaceFormat = format;
                    updateFixedSize();
                    forwardIfReady(holder);
                }
            }

            private void forwardIfReady(SurfaceHolder holder) {
                boolean landscape = getResources().getConfiguration().orientation
                        == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
                if (gameView == null || !GameSurfacePolicy.ready(holder.getSurface().isValid(), landscape,
                        getWidth(), getHeight(), bufferWidth, bufferHeight, expectedWidth, expectedHeight)) return;
                if (forwarded && bufferWidth == gameSurfaceWidth && bufferHeight == gameSurfaceHeight) return;
                if (performance != null) performance.setSurface(holder.getSurface());
                if (!forwarded) super.surfaceCreated(holder);
                forwarded = true;
                changeGameBuffer(bufferWidth, bufferHeight);
                reportSurface("SurfaceView");
                super.surfaceChanged(holder, surfaceFormat, bufferWidth, bufferHeight);
            }

            @Override public void surfaceDestroyed(SurfaceHolder holder) {
                if (holder == null) {
                    if (!useSurfaceView) super.surfaceDestroyed(null);
                    return;
                }
                if (!useSurfaceView || !forwarded) return;
                if (performance != null) performance.setSurface(null);
                forwarded = false;
                bufferWidth = 0;
                bufferHeight = 0;
                changeGameBuffer(0, 0);
                super.surfaceDestroyed(holder);
            }
        };
    }

    @Override
    public void dump(String prefix, FileDescriptor fd, PrintWriter writer, String[] args) {
        if (args != null && args.length == 1 && "--zcl-performance-capture".equals(args[0])) {
            writer.println(prefix + "ZCL performance capture pid=" + android.os.Process.myPid()
                    + " enabled=" + performanceCapture);
            writer.println(prefix + "ZCL capture state id=" + (launchSessionId == null ? "none" : launchSessionId)
                    + " revision=" + captureRevision.get() + " foreground=" + foreground + " ready=" + frameReady
                    + " path=" + (useSurfaceView ? "SurfaceView" : "TextureView")
                    + " buffer=" + gameSurfaceWidth + "x" + gameSurfaceHeight
                    + " input=" + captureInputMode);
            return;
        }
        super.dump(prefix, fd, writer, args);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prepareHandoff();
        performanceCapture = getIntent().getBooleanExtra("performanceCapture", false);
        launchSessionId = getIntent().getStringExtra(GameLaunchSession.EXTRA);
        if (launchSessionId != null) {
            launchSession = new GameLaunchSession(pathExtra("instanceDir", new File(getFilesDir(), "mc26.3")), launchSessionId);
            recordLaunch("process", "");
        }
        chooseSurfacePath();
        super.onCreate(savedInstanceState);
        performance = new PerformanceController(this, getIntent());
        travelersBackpack = getIntent().getBooleanExtra("travelersBackpack", false);

        // Immersive edge-to-edge: hide the status/navigation bars and the
        // navigation-bar contrast scrim; transient swipe reveals them.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            getWindow().setNavigationBarContrastEnforced(false);
            getWindow().setStatusBarContrastEnforced(false);
        }
        getWindow().setBackgroundDrawable(
                new android.graphics.drawable.ColorDrawable(0xFF1E1F22));
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();

        if (mLayout == null || mSurface == null) return;
        if (useSurfaceView) {
            SDLSurface.clearInjectedSurface();
            gameView = mSurface;
            mSurface.setLayoutParams(new RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
        } else {
            installTextureView();
        }

        overlay = new TextView(this);
        boolean minecraft = getIntent().getBooleanExtra("minecraft", false);
        boolean fabric = getIntent().getBooleanExtra("fabric", false);
        overlay.setText(fabric ? "正在启动 Fabric…" : minecraft ? "正在启动 Minecraft…" : "正在启动 SDL3/Vulkan…");
        overlay.setTextColor(0xFFFFFFFF);
        overlay.setTextSize(12);
        overlay.setPadding(24, 24, 24, 24);
        overlay.setGravity(Gravity.START);
        if (mLayout != null) {
            RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.MATCH_PARENT,
                    RelativeLayout.LayoutParams.WRAP_CONTENT);
            params.addRule(RelativeLayout.ALIGN_PARENT_TOP);
            mLayout.addView(overlay, params);
            // Touch controls: joystick, look area, jump/sneak/attack/use,
            // inventory/chat. Menus are tapped through the JNI bridge.
            GameFpsView fps = new GameFpsView(this);
            GameControlsView controls = new GameControlsView(this,
                    pathExtra("instanceDir", new File(getFilesDir(), "mc26.3")), fps, performanceCapture);
            touchControls = controls;
            RelativeLayout.LayoutParams controlsParams = new RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.MATCH_PARENT,
                    RelativeLayout.LayoutParams.MATCH_PARENT);
            mLayout.addView(controls, controlsParams);
            mLayout.addView(fps, new RelativeLayout.LayoutParams(150, 54));
            fps.bringToFront();
            if (getIntent().getBooleanExtra("zclMonitor", false)) {
                TextView monitor = new TextView(this);
                monitor.setTextColor(0xffaaff99);
                monitor.setBackgroundColor(0x99000000);
                monitor.setTextSize(12);
                monitor.setClickable(false);
                RelativeLayout.LayoutParams mp = new RelativeLayout.LayoutParams(
                        RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT);
                mp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
                mp.addRule(RelativeLayout.ALIGN_PARENT_END);
                mLayout.addView(monitor, mp);
                performance.setHud(monitor);
            }
        }
        if (handoffSession != null && !handoffSession.isEmpty() && mLayout != null) {
            loadingView = new LoadingGateView(this, this::loadingFrameCommitted);
            mLayout.addView(loadingView, new RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
            loadingView.bringToFront();
        }
    }

    private void installTextureView() {
        SDLSurface.clearInjectedSurface();
        mSurface.setVisibility(View.GONE);
        android.view.TextureView textureView = new android.view.TextureView(this);
        gameView = textureView;
        textureView.setSurfaceTextureListener(new android.view.TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture st, int width, int height) {
                int[] size = renderSize();
                changeGameBuffer(size[0], size[1]);
                st.setDefaultBufferSize(size[0], size[1]);
                SDLSurface.setInjectedSurface(new android.view.Surface(st), size[0], size[1]);
                reportSurface("TextureView");
            }

            @Override
            public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture st, int width, int height) {
                int[] size = renderSize();
                changeGameBuffer(size[0], size[1]);
                st.setDefaultBufferSize(size[0], size[1]);
                SDLSurface.injectedSurfaceChanged(size[0], size[1]);
                reportSurface("TextureView");
            }

            @Override
            public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture st) {
                changeGameBuffer(0, 0);
                SDLSurface.destroyInjectedSurface();
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture st) {
                if (!frameReady && foreground && surfaceReady) firstFrame();
            }
        });
        RelativeLayout.LayoutParams gameParams = new RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT,
                RelativeLayout.LayoutParams.MATCH_PARENT);
        mLayout.addView(gameView, 0, gameParams);

    }

    private native String nativeRunSdlVulkanDemo();


    static native void nativeMouseButton(int button, boolean down, long state);




    static native int nativeCurrentFps();









    private native String nativeRunJvmMain(
            String jreHome,
            String classPath,
            String nativeLibraryDir,
            String tmpDir,
            String mainClass,
            String argsText,
            String workingDir,
            String vulkanLibrary, String[] extraOptions, boolean installer);
}
