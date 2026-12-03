package com.zcl.debug;

import com.zcl.input.InputCoordinates;

import java.io.File;
import java.io.FileWriter;
import java.lang.reflect.Method;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Minecraft input bridge and diagnostics, started by gamehost.c.
 * Writes the active Minecraft screen, widget tree and GUI metrics to
 * &lt;gameDir&gt;/probe.log every few seconds so harness runs can be verified
 * without OCR. Also accepts one-shot commands from &lt;gameDir&gt;/input.cmd:
 *   press &lt;message-key&gt;   invoke a widget's onClick
 *   dump                 print the widget tree
 *   &lt;guiX&gt; &lt;guiY&gt;        synthesize a click at GUI coordinates
 *
 * In Fabric mode Minecraft is loaded by Knot's class loader, not the system
 * loader, so the probe locates the game class loader through thread context
 * class loaders before touching Minecraft classes.
 */
public final class ScreenProbe {
    private ScreenProbe() {
    }

    private static final String FALLBACK_LOG =
            "/data/user/0/com.zcl.client/files/mc26.3/probe.log";
    private static final String EXTERNAL_LOG =
            "/sdcard/Android/data/com.zcl.client/files/probe.log";
    private static volatile File logFile;
    private static final LinkedBlockingQueue<String> LOG_QUEUE = new LinkedBlockingQueue<>();
    private static final Object LOG_START_LOCK = new Object();
    private static volatile boolean logWriterStarted;
    private static FileWriter logWriter;
    private static File logWriterFile;
    private static FileWriter externalWriter;
    private static volatile ClassLoader gameClassLoader;
    private static volatile boolean screenOpen;
    private static volatile String screenName;
    private static volatile int guiScale;
    private static volatile int windowWidth;
    private static volatile int windowHeight;
    private static volatile int currentFps;
    private static native int nativeThreadRole(int role);
    private static native boolean nativeIsForeground();
    private static native void nativeUnidentifiedRender();
    private static native void nativeTraceInput(boolean begin, int cookie);

    private static int placeThread(int role, String name) {
        try {
            int mask = nativeThreadRole(role);
            if (mask != 0) log(name + " CPU placement: " + (mask > 0 ? "0x" + Integer.toHexString(mask) : "system fallback"));
            return mask;
        } catch (UnsatisfiedLinkError ignored) {
            return 0;
        }
    }

    private static boolean foreground() {
        try {
            return nativeIsForeground();
        } catch (UnsatisfiedLinkError ignored) {
            return true;
        }
    }

    private static void traceInput(boolean begin, int cookie) {
        try {
            nativeTraceInput(begin, cookie);
        } catch (UnsatisfiedLinkError ignored) {
            // Standalone bridge harness has no Android trace hooks.
        }
    }

    private static void log(String line) {
        String stamped = "[ZCLProbe] " + line;
        System.out.println(stamped);
        try {
            Class<?> logCls = Class.forName("android.util.Log");
            logCls.getMethod("i", String.class, String.class)
                    .invoke(null, "ZCLProbe", line);
        } catch (Throwable ignored) {
        }
        LOG_QUEUE.offer(stamped);
        startLogWriter();
    }

    private static void startLogWriter() {
        if (logWriterStarted) {
            return;
        }
        synchronized (LOG_START_LOCK) {
            if (logWriterStarted) {
                return;
            }
            logWriterStarted = true;
            Thread t = new Thread(ScreenProbe::logLoop, "ZCLProbeLog");
            t.setDaemon(true);
            // Keep findGameLoader() from mistaking this helper thread for a Minecraft thread.
            t.setContextClassLoader(ClassLoader.getSystemClassLoader());
            t.start();
        }
    }

    private static void logLoop() {
        placeThread(2, "probe log");
        while (true) {
            String line;
            try {
                line = LOG_QUEUE.poll(200L, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                placeThread(0, "probe log");
                return;
            }
            if (line != null) {
                writeLogLine(line);
                String next;
                while ((next = LOG_QUEUE.poll()) != null) {
                    writeLogLine(next);
                }
            }
            flushLog();
        }
    }

    private static void writeLogLine(String line) {
        try {
            File target = logFile;
            if (target == null) {
                target = new File(FALLBACK_LOG);
            }
            File parent = target.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            if (logWriter == null || !target.equals(logWriterFile)) {
                closeLogWriter();
                logWriter = new FileWriter(target, true);
                logWriterFile = target;
            }
            logWriter.write(line);
            logWriter.write('\n');
        } catch (Throwable ignored) {
            closeLogWriter();
        }
        // Mirror to the app's external files dir so `adb pull` can read it
        // without a debuggable build or the in-app log viewer.
        try {
            if (externalWriter == null) {
                File ext = new File(EXTERNAL_LOG);
                File extParent = ext.getParentFile();
                if (extParent != null) {
                    extParent.mkdirs();
                }
                externalWriter = new FileWriter(ext, true);
            }
            externalWriter.write(line);
            externalWriter.write('\n');
        } catch (Throwable ignored) {
            try {
                if (externalWriter != null) {
                    externalWriter.close();
                }
            } catch (Throwable ignored2) {
            }
            externalWriter = null;
        }
    }

    private static void flushLog() {
        FileWriter w = logWriter;
        if (w != null) {
            try {
                w.flush();
            } catch (Throwable ignored) {
                closeLogWriter();
            }
        }
        FileWriter e = externalWriter;
        if (e != null) {
            try {
                e.flush();
            } catch (Throwable ignored) {
                externalWriter = null;
            }
        }
    }

    private static void closeLogWriter() {
        FileWriter w = logWriter;
        logWriter = null;
        logWriterFile = null;
        if (w != null) {
            try {
                w.close();
            } catch (Throwable ignored) {
            }
        }
        FileWriter e = externalWriter;
        externalWriter = null;
        if (e != null) {
            try {
                e.close();
            } catch (Throwable ignored) {
            }
        }
    }

    public static void start() {
        log("probe start requested");
        Thread t = new Thread(ScreenProbe::loop, "ZCLScreenProbe");
        t.setDaemon(true);
        t.start();
    }

    public static void tapVirtual(double guiX, double guiY) {
        menuEvent(4, inputState, guiX, guiY, 0);
    }

    /**
     * Inject a mouse button for gameplay. 26.3 uses SDL button ids:
     * 1 = left, 2 = middle, 3 = right. The caller is the Android UI thread
     * attached by gamehost.
     */
    private static int gameplayButtons;

    public static void mouseButton(int buttonCode, boolean down) {
        try {
            ClassLoader cl = findGameLoader();
            Class<?> mc = Class.forName("net.minecraft.client.Minecraft", true, cl);
            Object inst = mc.getMethod("getInstance").invoke(null);
            if (inst == null) {
                return;
            }
            Object window = mc.getMethod("getWindow").invoke(inst);
            long handle = (long) window.getClass().getMethod("handle").invoke(window);
            Object mouse = mc.getField("mouseHandler").get(inst);
            Class<?> infoCls = Class.forName("net.minecraft.client.input.MouseButtonInfo", true, cl);
            Object info = infoCls.getConstructor(int.class, int.class).newInstance(buttonCode, 0);
            Method onButton = mouse.getClass().getMethod("onButton", long.class, infoCls, int.class);
            Method execute = mc.getMethod("execute", Runnable.class);
            final int action = down ? 1 : 0;
            execute.invoke(inst, (Runnable) () -> {
                try {
                    onButton.invoke(mouse, handle, info, action);
                } catch (Throwable t) {
                    log("mouse err " + t);
                }
            });
        } catch (Throwable t) {
            log("mouse err " + t);
        }
    }

    private static void releaseGameplayButton(ClassLoader loader, Object mouse, int button)
            throws ReflectiveOperationException {
        Class<?> type = Class.forName("com.mojang.blaze3d.platform.InputConstants$Type", true, loader);
        Object key = type.getMethod("getOrCreate", int.class).invoke(type.getField("MOUSE").get(null), button);
        Class<?> keyMapping = Class.forName("net.minecraft.client.KeyMapping", true, loader);
        keyMapping.getMethod("set", key.getClass(), boolean.class).invoke(null, key, false);
        java.lang.reflect.Field pressed = findField(mouse, button == 1 ? "isLeftPressed" : "isRightPressed");
        if (pressed != null) pressed.setBoolean(mouse, false);
    }

    private static ClassLoader findGameLoader() {
        ClassLoader cached = gameClassLoader;
        if (cached != null) {
            try {
                Class.forName("net.minecraft.client.Minecraft", false, cached);
                return cached;
            } catch (Throwable ignored) {
                gameClassLoader = null;
            }
        }
        ClassLoader fabric = fabricTargetLoader();
        if (fabric != null) {
            try {
                Class.forName("net.minecraft.client.Minecraft", false, fabric);
                gameClassLoader = fabric;
                log("game loader via Fabric target " + fabric);
                return fabric;
            } catch (Throwable ignored) {
            }
        }
        ClassLoader system = ClassLoader.getSystemClassLoader();
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            ClassLoader cl = t.getContextClassLoader();
            if (cl == null || cl == system) {
                continue;
            }
            try {
                Class.forName("net.minecraft.client.Minecraft", false, cl);
                log("game loader candidate from " + t.getName() + ": " + cl);
                return cl;
            } catch (Throwable ignored) {
            }
        }
        return system;
    }

    private static ClassLoader fabricTargetLoader() {
        try {
            ClassLoader system = ClassLoader.getSystemClassLoader();
            Class<?> base = Class.forName(
                    "net.fabricmc.loader.impl.launch.FabricLauncherBase", true, system);
            Object launcher = base.getMethod("getLauncher").invoke(null);
            if (launcher != null) {
                Object loader = launcher.getClass().getMethod("getTargetClassLoader").invoke(launcher);
                if (loader instanceof ClassLoader) {
                    return (ClassLoader) loader;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static int currentFps() {
        return currentFps;
    }

    public static boolean isScreenOpen() {
        return screenOpen;
    }

    public static boolean isInventoryOpen() {
        String name = screenName;
        return name != null && name.endsWith("InventoryScreen");
    }

    public static int guiScale() {
        return guiScale;
    }

    public static int windowWidth() {
        return windowWidth;
    }

    public static int windowHeight() {
        return windowHeight;
    }

    public static boolean isTextInputOpen() {
        String name = screenName;
        if (name == null) {
            return false;
        }
        return name.endsWith("ChatScreen")
                || name.endsWith("SignEditScreen")
                || name.endsWith("BookEditScreen")
                || name.endsWith("BookSignScreen")
                || name.endsWith("AnvilScreen")
                || name.contains("CommandBlock")
                || name.endsWith("StructureBlockEditScreen")
                || name.endsWith("JigsawBlockEditScreen");
    }

    private static java.lang.reflect.Field findField(Object target, String name) {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                java.lang.reflect.Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    /** True when the screen has no container menu or its carried stack is empty. */
    private static boolean carriedEmpty(Object screen) {
        try {
            Object menu = screen.getClass().getMethod("getMenu").invoke(screen);
            Object carried = menu.getClass().getMethod("getCarried").invoke(menu);
            return (boolean) carried.getClass().getMethod("isEmpty").invoke(carried);
        } catch (Throwable t) {
            return true;
        }
    }

    private static volatile long inputState;
    private static Object sampledScreen;
    private static InputCoordinates.Window sampledWindow;
    private static int revision;
    private static boolean renderIdentificationComplete;
    private static long renderIdentificationStarted;

    public static long inputState() {
        return inputState;
    }

    private static void publishState(Object screen, InputCoordinates.Window window) {
        boolean changed = screen != sampledScreen || !window.equals(sampledWindow);
        if (changed) {
            sampledScreen = screen;
            sampledWindow = window;
            revision = (revision + 1) & 0x1fffffff;
        }
        windowWidth = window.framebufferWidth();
        windowHeight = window.framebufferHeight();
        screenName = screen == null ? null : screen.getClass().getName();
        screenOpen = screen != null;
        inputState = new InputCoordinates.State(revision, screenOpen, isInventoryOpen(),
                isTextInputOpen(), window.guiWidth(), window.guiHeight()).pack();
    }
    private static Object pressedScreen;
    private static InputCoordinates.Window pressedWindow;
    private static InputCoordinates.Point previousPoint;

    public static void menuEvent(int action, long state, double x, double y, int traceCookie) {
        try {
            ClassLoader loader = findGameLoader();
            Class<?> mc = Class.forName("net.minecraft.client.Minecraft", true, loader);
            Object instance = mc.getMethod("getInstance").invoke(null);
            if (instance == null) {
                if (traceCookie != 0) {
                    traceInput(true, traceCookie);
                    traceInput(false, 0);
                }
                return;
            }
            mc.getMethod("execute", Runnable.class).invoke(instance, (Runnable) () -> {
                traceInput(true, traceCookie);
                try {
                    dispatchScreenEvent(loader, mc, instance, x, y, action, state);
                } catch (ReflectiveOperationException | RuntimeException error) {
                    log("screen event error " + error);
                } finally {
                    traceInput(false, 0);
                }
            });
        } catch (ReflectiveOperationException | RuntimeException error) {
            if (traceCookie != 0) {
                traceInput(true, traceCookie);
                traceInput(false, 0);
            }
            log("screen dispatch error " + error);
        }
    }

    private static InputCoordinates.Window readWindow(Object window) throws ReflectiveOperationException {
        Class<?> wc = window.getClass();
        return new InputCoordinates.Window(
                (int) wc.getMethod("getScreenWidth").invoke(window),
                (int) wc.getMethod("getScreenHeight").invoke(window),
                (int) wc.getMethod("getGuiScaledWidth").invoke(window),
                (int) wc.getMethod("getGuiScaledHeight").invoke(window),
                (int) wc.getMethod("getWidth").invoke(window),
                (int) wc.getMethod("getHeight").invoke(window));
    }

    private static void dispatchScreenEvent(ClassLoader loader, Class<?> mc, Object instance,
                                            double x, double y, int action, long state)
            throws ReflectiveOperationException {
        Object window = mc.getMethod("getWindow").invoke(instance);
        InputCoordinates.Window dimensions = readWindow(window);
        Object gui = mc.getField("gui").get(instance);
        Object screen = gui.getClass().getMethod("screen").invoke(gui);
        publishState(screen, dimensions);
        if (pressedScreen != null && (pressedScreen != screen || !dimensions.equals(pressedWindow))) {
            cancelPressedScreen();
        }
        if (action == 5) {
            cancelPressedScreen();
            return;
        }
        if (!dimensions.ready() || screen == null) return;
        if ((action == 0 || action == 4) && (state != inputState || !foreground())) return;
        if (!Double.isFinite(x) || !Double.isFinite(y)) return;
        InputCoordinates.Point point;
        if (action == 4) {
            if (x < 0 || y < 0 || x >= dimensions.guiWidth() || y >= dimensions.guiHeight()) return;
            point = dimensions.normalizeGui(x, y);
        } else {
            if (x < 0 || y < 0 || x >= 1 || y >= 1) return;
            point = new InputCoordinates.Point(x, y);
        }
        if (action == 0 || action == 4) {
            if (pressedScreen != null || !menuHit(loader, screen, dimensions.gui(point))) return;
            pressedScreen = screen;
            pressedWindow = dimensions;
            previousPoint = point;
            deliverScreenEvent(loader, mc, instance, window, screen, dimensions, point, 0);
            if (action == 4) {
                if (gui.getClass().getMethod("screen").invoke(gui) == screen) {
                    deliverScreenEvent(loader, mc, instance, window, screen, dimensions, point, 2);
                }
                pressedScreen = null;
            }
        } else if (action == 3 || pressedScreen != null) {
            deliverScreenEvent(loader, mc, instance, window, screen, dimensions, point, action);
            previousPoint = point;
            if (action == 2) pressedScreen = null;
        }
    }

    private static void cancelPressedScreen() throws ReflectiveOperationException {
        Object screen = pressedScreen;
        pressedScreen = null;
        if (screen == null) return;
        screen.getClass().getMethod("setDragging", boolean.class).invoke(screen, false);
        for (String name : new String[] {"scrolling", "isQuickCrafting"}) {
            java.lang.reflect.Field field = findField(screen, name);
            if (field != null && field.getType() == boolean.class) field.setBoolean(screen, false);
        }
    }

    private static boolean menuHit(ClassLoader loader, Object screen, InputCoordinates.Point point)
            throws ReflectiveOperationException {
        Class<?> container = Class.forName("net.minecraft.client.gui.screens.inventory.AbstractContainerScreen", false, loader);
        if (!container.isInstance(screen)) return true;
        int left = findField(screen, "leftPos").getInt(screen);
        int top = findField(screen, "topPos").getInt(screen);
        int width = findField(screen, "imageWidth").getInt(screen);
        int height = findField(screen, "imageHeight").getInt(screen);
        double relX = point.x() - left, relY = point.y() - top;
        if (relX >= 0 && relX < width && relY >= 0 && relY < height) return true;
        for (Object child : (java.util.List<?>) screen.getClass().getMethod("children").invoke(screen)) {
            try {
                if (Boolean.TRUE.equals(child.getClass().getMethod("isMouseOver", double.class, double.class)
                        .invoke(child, point.x(), point.y()))) return true;
            } catch (NoSuchMethodException ignored) {
                // A non-interactive child contributes no hit area.
            }
        }
        if (recipeBookHit(screen, point)) return true;
        Class<?> creative = Class.forName("net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen", false, loader);
        if (creative.isInstance(screen)) {
            Class<?> tabs = Class.forName("net.minecraft.world.item.CreativeModeTabs", false, loader);
            Class<?> tab = Class.forName("net.minecraft.world.item.CreativeModeTab", false, loader);
            Method hit = creative.getDeclaredMethod("checkTabClicked", tab, double.class, double.class);
            hit.setAccessible(true);
            for (Object item : (java.util.List<?>) tabs.getMethod("tabs").invoke(null)) {
                if (Boolean.TRUE.equals(hit.invoke(screen, item, relX, relY))) return true;
            }
        }
        return false;
    }

    private static boolean recipeBookHit(Object screen, InputCoordinates.Point point)
            throws ReflectiveOperationException {
        java.lang.reflect.Field component = findField(screen, "recipeBookComponent");
        if (component == null) return false;
        Object book = component.get(screen);
        if (book == null || !Boolean.TRUE.equals(book.getClass().getMethod("isVisible").invoke(book))) return false;
        Class<?> type = Class.forName("net.minecraft.client.gui.screens.recipebook.RecipeBookComponent",
                false, book.getClass().getClassLoader());
        Method getX = type.getDeclaredMethod("getXOrigin");
        Method getY = type.getDeclaredMethod("getYOrigin");
        getX.setAccessible(true);
        getY.setAccessible(true);
        int x = (int) getX.invoke(book);
        int y = (int) getY.invoke(book);
        int w = type.getField("IMAGE_WIDTH").getInt(null);
        int h = type.getField("IMAGE_HEIGHT").getInt(null);
        if (point.x() >= x && point.x() < x + w && point.y() >= y && point.y() < y + h) return true;
        java.lang.reflect.Field tabs = findField(book, "tabButtons");
        if (tabs == null) return false;
        for (Object tab : (java.util.List<?>) tabs.get(book)) {
            if (Boolean.TRUE.equals(tab.getClass().getMethod("isMouseOver", double.class, double.class)
                    .invoke(tab, point.x(), point.y()))) return true;
        }
        return false;
    }

    private static void deliverScreenEvent(ClassLoader loader, Class<?> mc, Object instance, Object window,
                                            Object screen, InputCoordinates.Window dimensions,
                                            InputCoordinates.Point point, int action) throws ReflectiveOperationException {
        Object mouse = mc.getField("mouseHandler").get(instance);
        Object handle = window.getClass().getMethod("handle").invoke(window);
        Class<?> mouseClass = mouse.getClass();
        InputCoordinates.Point logical = dimensions.logical(point);
        mouseClass.getMethod("onMove", long.class, double.class, double.class, double.class, double.class)
                .invoke(mouse, handle, logical.x(), logical.y(), 0d, 0d);
        if (action == 3) return;
        Class<?> infoClass = Class.forName("net.minecraft.client.input.MouseButtonInfo", true, loader);
        Object info = infoClass.getConstructor(int.class, int.class).newInstance(1, 0);
        if (action == 0 || action == 2) {
            mouseClass.getMethod("onButton", long.class, infoClass, int.class)
                    .invoke(mouse, handle, info, action == 0 ? 1 : 0);
            if (action == 0) {
                // Own dragging explicitly so a carried stack cannot start quick-crafting.
                java.lang.reflect.Field active = findField(mouse, "activeButton");
                if (active != null) active.set(mouse, null);
            }
        } else if (carriedEmpty(screen)) {
            InputCoordinates.Point target = dimensions.gui(point);
            InputCoordinates.Point previous = dimensions.gui(previousPoint);
            Class<?> type = Class.forName("net.minecraft.client.input.MouseButtonEvent", true, loader);
            Object event = type.getConstructor(double.class, double.class, infoClass)
                    .newInstance(target.x(), target.y(), info);
            screen.getClass().getMethod("mouseDragged", type, double.class, double.class)
                    .invoke(screen, event, target.x() - previous.x(), target.y() - previous.y());
        }
    }

    private static final java.util.concurrent.atomic.AtomicBoolean sampling =
            new java.util.concurrent.atomic.AtomicBoolean();

    private static void loop() {
        placeThread(2, "probe");
        log("probe loop up");
        String lastLogged = "";
        long nextDiagnostic = 0;
        while (!Thread.currentThread().isInterrupted()) {
            try {
                if (foreground()) {
                    ClassLoader loader = findGameLoader();
                    Class<?> mc = Class.forName("net.minecraft.client.Minecraft", false, loader);
                    Object instance = mc.getMethod("getInstance").invoke(null);
                    if (instance != null) {
                        gameClassLoader = loader;
                        if (sampling.compareAndSet(false, true)) {
                            try {
                                mc.getMethod("execute", Runnable.class).invoke(instance, (Runnable) () -> {
                                    try {
                                        Object window = mc.getMethod("getWindow").invoke(instance);
                                        InputCoordinates.Window state = readWindow(window);
                                        Object gui = mc.getField("gui").get(instance);
                                        Object screen = gui.getClass().getMethod("screen").invoke(gui);
                                        publishState(screen, state);
                                        guiScale = (int) window.getClass().getMethod("getGuiScale").invoke(window);
                                        if (!renderIdentificationComplete && state.ready()) {
                                            long now = System.nanoTime();
                                            if (renderIdentificationStarted == 0) renderIdentificationStarted = now;
                                            Class<?> renderer = Class.forName("com.mojang.blaze3d.systems.RenderSystem", false, loader);
                                            if (Boolean.TRUE.equals(renderer.getMethod("isOnRenderThread").invoke(null))) {
                                                renderIdentificationComplete = true;
                                                placeThread(1, Thread.currentThread().getName());
                                            } else if (now - renderIdentificationStarted > 10_000_000_000L) {
                                                renderIdentificationComplete = true;
                                                try {
                                                    nativeUnidentifiedRender();
                                                } catch (UnsatisfiedLinkError ignored) { }
                                            }
                                        }
                                        if (screen == null) currentFps = (int) mc.getMethod("getFps").invoke(instance);
                                    } catch (ReflectiveOperationException | RuntimeException error) {
                                        log("probe snapshot failed " + error);
                                    } finally {
                                        sampling.set(false);
                                    }
                                });
                            } catch (ReflectiveOperationException error) {
                                sampling.set(false);
                                throw error;
                            }
                        }
                        long now = System.nanoTime();
                        if (now >= nextDiagnostic) {
                            nextDiagnostic = now + 1_000_000_000L;
                            pollInputCommand(instance);
                            String name = String.valueOf(screenName);
                            if (!name.equals(lastLogged)) {
                                log("screen=" + name + " fps=" + currentFps);
                                Object gui = mc.getField("gui").get(instance);
                                Object screen = gui.getClass().getMethod("screen").invoke(gui);
                                if (screen != null) dumpWidgets(screen, name, lastLogged);
                                lastLogged = name;
                            }
                        }
                    }
                }
                Thread.sleep(foreground() ? 100L : 500L);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } catch (ClassNotFoundException ignored) {
                try {
                    Thread.sleep(500L);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                }
            } catch (ReflectiveOperationException | RuntimeException error) {
                log("probe error " + error);
                try {
                    Thread.sleep(500L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        placeThread(0, "probe");
    }

    private static void pollInputCommand(Object mcInstance) {
        try {
            File dir = (File) mcInstance.getClass().getField("gameDirectory").get(mcInstance);
            if (dir != null) {
                logFile = new File(dir, "probe.log");
            }
            File cmd = new File(dir, "input.cmd");
            if (!cmd.exists()) {
                return;
            }
            String line;
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(cmd))) {
                line = r.readLine();
            }
            cmd.delete();
            if (line == null || line.trim().isEmpty()) {
                return;
            }
            String[] parts = line.trim().split("\\s+");
            if ("press".equals(parts[0]) && parts.length >= 2) {
                pressByKey(mcInstance, parts[1]);
                return;
            }
            if ("dump".equals(parts[0])) {
                Object gui = mcInstance.getClass().getField("gui").get(mcInstance);
                Object screen = gui.getClass().getMethod("screen").invoke(gui);
                if (screen != null) {
                    dumpWidgets(screen, "forced-" + System.nanoTime(), "");
                }
                return;
            }
            if (parts.length < 2) {
                return;
            }
            tapVirtual(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]));
        } catch (Throwable t) {
            log("input err " + t);
        }
    }

    private static void pressByKey(Object mcInstance, String key) {
        try {
            Object gui = mcInstance.getClass().getField("gui").get(mcInstance);
            Object screen = gui.getClass().getMethod("screen").invoke(gui);
            if (screen == null) {
                return;
            }
            Object children = screen.getClass().getMethod("children").invoke(screen);
            for (Object child : (java.util.List<?>) children) {
                Object msg;
                try {
                    msg = child.getClass().getMethod("getMessage").invoke(child);
                } catch (NoSuchMethodException e) {
                    continue;
                }
                if (msg == null || !msg.toString().contains(key)) {
                    continue;
                }
                Class<?> c = child.getClass();
                int x = (int) c.getMethod("getX").invoke(child);
                int y = (int) c.getMethod("getY").invoke(child);
                int w = (int) c.getMethod("getWidth").invoke(child);
                int h = (int) c.getMethod("getHeight").invoke(child);
                tapVirtual(x + w / 2.0, y + h / 2.0);
                return;
            }
            log("press: key not found " + key);
        } catch (Throwable t) {
            log("press err " + t);
        }
    }

    private static void dumpWidgets(Object screen, String name, String lastDump) {
        if (name.equals(lastDump)) {
            return;
        }
        try {
            Object children = screen.getClass().getMethod("children").invoke(screen);
            if (!(children instanceof java.util.List)) {
                return;
            }
            for (Object child : (java.util.List<?>) children) {
                if (child == null) {
                    continue;
                }
                Class<?> c = child.getClass();
                try {
                    int x = (int) c.getMethod("getX").invoke(child);
                    int y = (int) c.getMethod("getY").invoke(child);
                    int w = (int) c.getMethod("getWidth").invoke(child);
                    int h = (int) c.getMethod("getHeight").invoke(child);
                    String msg = String.valueOf(c.getMethod("getMessage").invoke(child));
                    log("  widget " + c.getSimpleName()
                            + " x=" + x + " y=" + y + " w=" + w + " h=" + h + " msg=" + msg);
                } catch (NoSuchMethodException nsme) {
                    log("  child " + c.getSimpleName());
                }
            }
        } catch (Throwable t) {
            log("dump err " + t);
        }
    }
}
