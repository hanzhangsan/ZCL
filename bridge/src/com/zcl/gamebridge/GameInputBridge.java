package com.zcl.gamebridge;

import com.zcl.input.InputCoordinates;
import com.zcl.input.InputRevision;
import com.zcl.hooks.InputHooks;
import java.lang.reflect.Method;

/** Android input adapter for the Minecraft JVM. */
public final class GameInputBridge {
    private GameInputBridge() {}

    private static boolean fabric;
    private static Thread launchThread;
    private static long startedAt;
    private static long nextLaunchCheck;
    private static long nextDiscoveryLog;
    private static volatile ClassLoader gameClassLoader;
    private static volatile boolean screenOpen;
    private static volatile String screenName;
    private static volatile int currentFps;
    private static native int nativeThreadRole(int role);
    private static native boolean nativeIsForeground();
    private static native void nativeUnidentifiedRender();
    private static native void nativeTraceInput(boolean begin, int cookie, int outcome);

    private static int placeThread(int role, String name) {
        try {
            int applied = nativeThreadRole(role);
            if (applied != 0) log(name + " CPU placement: " + (applied > 0 ? "applied" : "system fallback"));
            return applied;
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

    private static void traceInput(boolean begin, int cookie, int outcome) {
        try {
            nativeTraceInput(begin, cookie, outcome);
        } catch (UnsatisfiedLinkError ignored) {
            // Standalone bridge harness has no Android trace hooks.
        }
    }

    private static native void nativeLog(String message);

    private static void log(String message) {
        nativeLog(message);
    }

    private static final Object eventLock = new Object();
    private static volatile boolean eventRequested;
    private static volatile boolean eventActive;
    private static int captureMode;
    private static volatile int latestCapture;
    private static volatile long firstCompatibleState;
    private static long nextFpsSample;

    private static native void nativePublishState(long state, int capture, int logicalWidth, int logicalHeight,
                                                  int framebufferWidth, int framebufferHeight);
    private static native void nativePublishFps(int fps);
    private static native void nativePublishTouchMeta(long state, long meta);
    private static native boolean nativeHudVisible();
    private static native void nativeEventMode(int mode);

    public static void start(boolean useFabric, boolean useEvents) {
        fabric = useFabric;
        eventRequested = useEvents;
        if (useEvents) {
            captureMode = latestCapture = 1; // SDL's initial window mode is absolute.
            try {
                Class.forName("com.zcl.hooks.InputHooks", true, null);
                InputHooks.connect(GameInputBridge::onGameEvent);
            } catch (ReflectiveOperationException | LinkageError error) {
                fallback("bootstrap callback unavailable");
            }
        }
        launchThread = Thread.currentThread();
        startedAt = System.nanoTime();
        log("probe start requested");
        Thread t = new Thread(GameInputBridge::loop, "ZCLGameState");
        t.setDaemon(true);
        t.start();
    }

    public static void fallback(String reason) {
        synchronized (eventLock) {
            if (!eventRequested) return;
            eventRequested = false;
            eventActive = false;
            log("input events fallback: " + reason);
            nativeEventMode(-1);
            eventLock.notifyAll();
        }
    }

    private static void onGameEvent(int kind, Object subject) {
        if (!eventRequested) return;
        if (kind == 3 || kind == 4) latestCapture = kind == 4 ? 2 : 1;
        try {
            if (kind == InputHooks.FRAME_END) {
                // FPS callbacks only arrive about once a second, not once per frame.
                if (eventActive && ((pendingTouch != null && pendingTouch.target != null)
                        || splitCommit != null || splitInterruptedUntil != 0)) {
                    updateTouchFrame();
                }
                return;
            }
            if (kind == 2 && eventActive) {
                if (!renderIdentificationComplete) sampleState(subject);
                else updateTouchFrame();
                if (foreground() && nativeHudVisible() && !screenOpen) publishFps(gameAccess(subject).fps(subject));
                return;
            }
            ClassLoader loader = gameClassLoader;
            if (loader == null) loader = subject == null ? findGameLoader() : subject.getClass().getClassLoader();
            if (loader == null) return;
            Class<?> type = Class.forName("net.minecraft.client.Minecraft", false, loader);
            GameAccess access = gameAccess(type);
            Object instance = type.isInstance(subject) ? subject : access.instance.invoke(null);
            if (instance == null) return;
            gameClassLoader = type.getClassLoader();
            Runnable commit = () -> {
                if (!eventRequested) return;
                if (kind == 3 || kind == 4) captureMode = kind == 4 ? 2 : 1;
                else if (captureMode == 0) captureMode = latestCapture;
                sampleState(instance);
                if (kind == 2 && foreground() && nativeHudVisible() && !screenOpen) publishFps(access.fps(instance));
                synchronized (eventLock) {
                    if (eventRequested && !eventActive && inputState != 0 && InputHooks.installed() == 15) {
                        eventActive = true;
                        nativeEventMode(1);
                        log("input events ready");
                    }
                }
            };
            if ((boolean) access.sameThread.invoke(instance)) commit.run();
            else access.execute.invoke(instance, commit);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            fallback("callback failed: " + error);
        }
    }

    private static void publishFps(int value) {
        if (currentFps == value) return;
        currentFps = value;
        nativePublishFps(value);
    }

    private static final class GameAccess {
        final Method instance;
        final Method execute;
        final Method sameThread;
        final Method window;
        final java.lang.reflect.Field gui;
        final Method getFps;

        GameAccess(Class<?> type) throws ReflectiveOperationException {
            instance = type.getMethod("getInstance");
            execute = type.getMethod("execute", Runnable.class);
            sameThread = type.getMethod("isSameThread");
            window = type.getMethod("getWindow");
            gui = type.getField("gui");
            getFps = type.getMethod("getFps");
        }

        int fps(Object game) {
            try {
                return (int) getFps.invoke(game);
            } catch (ReflectiveOperationException error) {
                return currentFps;
            }
        }
    }

    private static final ClassValue<GameAccess> GAME = new ClassValue<>() {
        @Override protected GameAccess computeValue(Class<?> type) {
            try {
                return new GameAccess(type);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        }
    };

    private static GameAccess gameAccess(Object instance) { return GAME.get(instance.getClass()); }
    private static GameAccess gameAccess(Class<?> type) { return GAME.get(type); }

    private static ClassValue<Method[]> methods(String... names) {
        return new ClassValue<>() {
            @Override protected Method[] computeValue(Class<?> type) {
                try {
                    Method[] result = new Method[names.length];
                    for (int i = 0; i < names.length; i++) result[i] = type.getMethod(names[i]);
                    return result;
                } catch (ReflectiveOperationException error) {
                    throw new IllegalStateException(error);
                }
            }
        };
    }

    private static final ClassValue<Method[]> WINDOW = methods("getScreenWidth", "getScreenHeight",
            "getGuiScaledWidth", "getGuiScaledHeight", "getWidth", "getHeight");
    private static final ClassValue<Method[]> GUI = methods("screen");

    private static final ClassValue<java.lang.reflect.Field> MOUSE_HANDLER = new ClassValue<>() {
        @Override protected java.lang.reflect.Field computeValue(Class<?> type) {
            try {
                return type.getField("mouseHandler");
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        }
    };
    private static final ClassValue<Method[]> WINDOW_HANDLE = methods("handle");

    private static final class MouseAccess {
        final Method move;
        final Method button;
        final java.lang.reflect.Constructor<?> buttonInfo;
        final java.lang.reflect.Constructor<?> clickEvent;
        final java.lang.reflect.Field activeButton;
        final Object menuButton;

        MouseAccess(Class<?> type) throws ReflectiveOperationException {
            ClassLoader loader = type.getClassLoader();
            Class<?> info = Class.forName("net.minecraft.client.input.MouseButtonInfo", false, loader);
            Class<?> event = Class.forName("net.minecraft.client.input.MouseButtonEvent", false, loader);
            move = type.getMethod("onMove", long.class, double.class, double.class, double.class, double.class);
            button = type.getMethod("onButton", long.class, info, int.class);
            buttonInfo = info.getConstructor(int.class, int.class);
            clickEvent = event.getConstructor(double.class, double.class, info);
            activeButton = findField(type, "activeButton");
            menuButton = buttonInfo.newInstance(1, 0);
        }
    }

    private static final ClassValue<MouseAccess> MOUSE = new ClassValue<>() {
        @Override protected MouseAccess computeValue(Class<?> type) {
            try {
                return new MouseAccess(type);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        }
    };

    private static final class ScreenAccess {
        final Method moved;
        final Method dragged;
        final Method setDragging;
        final Method getMenu;
        final java.lang.reflect.Field scrolling;
        final java.lang.reflect.Field quickCrafting;

        ScreenAccess(Class<?> type) throws ReflectiveOperationException {
            Class<?> event = Class.forName("net.minecraft.client.input.MouseButtonEvent", false, type.getClassLoader());
            moved = type.getMethod("mouseMoved", double.class, double.class);
            dragged = type.getMethod("mouseDragged", event, double.class, double.class);
            setDragging = type.getMethod("setDragging", boolean.class);
            Method menu;
            try {
                menu = type.getMethod("getMenu");
            } catch (NoSuchMethodException ignored) {
                menu = null;
            }
            getMenu = menu;
            scrolling = findField(type, "scrolling");
            quickCrafting = findField(type, "isQuickCrafting");
        }
    }

    private static final ClassValue<ScreenAccess> SCREEN = new ClassValue<>() {
        @Override protected ScreenAccess computeValue(Class<?> type) {
            try {
                return new ScreenAccess(type);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        }
    };
    private static final ClassValue<Method[]> CARRIED = methods("getCarried");
    private static final ClassValue<Method[]> STACK = methods("isEmpty");

    private record GameEntry(ClassLoader loader, GameAccess access) {}
    private static volatile GameEntry gameEntry;

    private static GameAccess gameEntry(ClassLoader loader) throws ClassNotFoundException {
        GameEntry entry = gameEntry;
        if (entry != null && entry.loader() == loader) return entry.access();
        GameAccess access = gameAccess(Class.forName("net.minecraft.client.Minecraft", false, loader));
        gameEntry = new GameEntry(loader, access);
        return access;
    }

    private static int gameplayButtons;

    public static void mouseButton(int buttonCode, boolean down, long expectedState) {
        ClassLoader loader = gameClassLoader;
        if (loader == null || (buttonCode < 1 || buttonCode > 3)) return;
        try {
            GameAccess access = gameEntry(loader);
            Object instance = access.instance.invoke(null);
            if (instance == null) return;
            access.execute.invoke(instance, (Runnable) () -> {
                try {
                    int bit = 1 << buttonCode;
                    boolean stale = eventActive && expectedState != inputState;
                    Object gui = access.gui.get(instance);
                    Object screen = GUI.get(gui.getClass())[0].invoke(gui);
                    if (down && (stale || screen != null || !foreground()
                            || (eventActive && captureMode == 1))) return;
                    if (!down && (gameplayButtons & bit) == 0) return;
                    Object mouse = MOUSE_HANDLER.get(instance.getClass()).get(instance);
                    if (!down) {
                        gameplayButtons &= ~bit;
                        if (screen != null || stale || !foreground() || (eventActive && captureMode == 1)) {
                            releaseGameplayButton(loader, mouse, buttonCode);
                            return;
                        }
                    } else {
                        gameplayButtons |= bit;
                    }
                    Object window = access.window.invoke(instance);
                    long handle = (long) WINDOW_HANDLE.get(window.getClass())[0].invoke(window);
                    MouseAccess mouseAccess = MOUSE.get(mouse.getClass());
                    Object info = mouseAccess.buttonInfo.newInstance(buttonCode, 0);
                    mouseAccess.button.invoke(mouse, handle, info, down ? 1 : 0);
                } catch (ReflectiveOperationException | RuntimeException error) {
                    log("mouse event failed: " + error);
                }
            });
        } catch (ReflectiveOperationException | RuntimeException error) {
            log("mouse dispatch failed: " + error);
        }
    }

    private static void releaseGameplayButton(ClassLoader loader, Object mouse, int button)
            throws ReflectiveOperationException {
        Class<?> type = Class.forName("com.mojang.blaze3d.platform.InputConstants$Type", true, loader);
        Object key = type.getMethod("getOrCreate", int.class).invoke(type.getField("MOUSE").get(null), button);
        Class<?> keyMapping = Class.forName("net.minecraft.client.KeyMapping", true, loader);
        keyMapping.getMethod("set", key.getClass(), boolean.class).invoke(null, key, false);
        String pressedField = switch (button) {
            case 1 -> "isLeftPressed";
            case 2 -> "isMiddlePressed";
            case 3 -> "isRightPressed";
            default -> throw new IllegalArgumentException("Unexpected SDL mouse button: " + button);
        };
        java.lang.reflect.Field pressed = findField(mouse, pressedField);
        if (pressed != null) pressed.setBoolean(mouse, false);
    }

    private static ClassLoader findGameLoader() {
        if (gameClassLoader != null) return gameClassLoader;
        // Never resolve Minecraft through the system classloader in Fabric
        // mode. Knot must finish initializing its own loader first.
        return fabric ? fabricTargetLoader() : launchThread.getContextClassLoader();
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
        return findField(target.getClass(), name);
    }

    private static java.lang.reflect.Field findField(Class<?> type, String name) {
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
            Method getMenu = SCREEN.get(screen.getClass()).getMenu;
            if (getMenu == null) return true;
            Object menu = getMenu.invoke(screen);
            Object carried = CARRIED.get(menu.getClass())[0].invoke(menu);
            return (boolean) STACK.get(carried.getClass())[0].invoke(carried);
        } catch (Throwable t) {
            return false;
        }
    }

    private static volatile long inputState;
    private static final InputRevision stateRevision = new InputRevision();
    private static boolean renderIdentificationComplete;
    private static long renderIdentificationStarted;

    public static long inputState() {
        return inputState;
    }

    private static Object touchScreen;
    private static class PendingTouch {
        final JeiTouchAdapter.Hit ingredient;
        final InventoryTouchSplit.Target target;
        final InputCoordinates.Point origin;
        final long started = System.nanoTime();
        int visibleCount;
        boolean uses;
        boolean holdRight;
        boolean cancelled;

        PendingTouch(JeiTouchAdapter.Hit ingredient, InventoryTouchSplit.Target target, InputCoordinates.Point origin) {
            this.ingredient = ingredient;
            this.target = target;
            this.origin = origin;
        }
    }
    private static class SplitCommit {
        final InventoryTouchSplit.Target target;
        final int requested;
        int onCursor;
        long nextAt;

        SplitCommit(InventoryTouchSplit.Target target, int requested, int onCursor) {
            this.target = target;
            this.requested = requested;
            this.onCursor = onCursor;
        }
    }
    private static PendingTouch pendingTouch;
    private static SplitCommit splitCommit;
    private static JeiTouchAdapter jeiAdapter;
    private static ClassLoader jeiLoader;
    private static InventoryTouchSplit inventorySplit;
    private static boolean triedInventorySplit;
    private static boolean jeiVisible, jeiRecipesOpen;
    private static int jeiLeft = -1;
    private static long splitInterruptedUntil;
    private static long nextOverlayCheck, publishedTouchState = -1, publishedTouchMeta = -1;

    private static JeiTouchAdapter jei(ClassLoader loader) {
        if (loader != null && jeiLoader != loader) {
            jeiLoader = loader;
            jeiAdapter = JeiTouchAdapter.discover(loader);
        }
        return jeiAdapter;
    }

    private static void publishTouchMeta() {
        long meta = (jeiVisible ? InputCoordinates.TOUCH_JEI_VISIBLE | InputCoordinates.touchJeiLeft(jeiLeft) : 0)
                | (splitInterruptedUntil != 0 ? InputCoordinates.TOUCH_SPLIT_INTERRUPTED : 0);
        PendingTouch current = pendingTouch;
        if (current != null && !current.cancelled && current.visibleCount > 0) {
            meta |= ((long) current.visibleCount << 1)
                    | (Math.round(current.origin.x() * 65535) << 17)
                    | (Math.round(current.origin.y() * 65535) << 33);
        }
        if (publishedTouchState != inputState || publishedTouchMeta != meta) {
            nativePublishTouchMeta(inputState, meta);
            publishedTouchState = inputState;
            publishedTouchMeta = meta;
        }
    }

    private static void updateTouchFrame() {
        boolean jeiEligible = isInventoryOpen() || jeiRecipesOpen;
        if (!jeiEligible && pendingTouch == null && splitCommit == null && splitInterruptedUntil == 0) return;
        long now = System.nanoTime();
        if (now >= splitInterruptedUntil) splitInterruptedUntil = 0;
        if (now >= nextOverlayCheck) {
            nextOverlayCheck = now + 100_000_000L;
            JeiTouchAdapter adapter = jei(gameClassLoader);
            jeiVisible = jeiEligible && adapter != null && adapter.visible();
            jeiLeft = jeiVisible && jeiRecipesOpen ? adapter.recipesLeft(touchScreen) : -1;
        }
        try {
            if (!foreground()) {
                pendingTouch = null;
                splitCommit = null;
            }
            PendingTouch pending = pendingTouch;
            if (pending != null && pending.target != null && !pending.holdRight && !pending.cancelled) {
                int count = com.zcl.input.StackSplit.preview(pending.target.levels(), now - pending.started);
                if (pending.visibleCount != count) {
                    if (inventorySplit.matches(pending.target, pending.target.size(), 0)) {
                        pending.visibleCount = count;
                    } else pending.cancelled = true;
                }
            }
            SplitCommit commit = splitCommit;
            if (commit != null && now >= commit.nextAt) {
                commit.nextAt = now + 50_000_000L;
                for (int step = 0; step < 4 && commit.onCursor > commit.requested; step++) {
                    if (touchScreen != commit.target.screen()
                            || !inventorySplit.matches(commit.target, commit.target.size() - commit.onCursor, commit.onCursor)) {
                        splitCommit = null;
                        splitInterruptedUntil = now + 1_600_000_000L;
                        log("touch split stopped: inventory changed");
                        break;
                    }
                    inventorySplit.pickup(commit.target, 1);
                    commit.onCursor--;
                }
                if (commit.onCursor == commit.requested) {
                    splitCommit = null;
                    if (!inventorySplit.matches(commit.target, commit.target.size() - commit.onCursor, commit.onCursor))
                        splitInterruptedUntil = now + 1_600_000_000L;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            if (pendingTouch != null) pendingTouch.cancelled = true;
            if (splitCommit != null) splitInterruptedUntil = now + 1_600_000_000L;
            splitCommit = null;
            log("touch split stopped: " + error);
        }
        publishTouchMeta();
    }

    private static void publishState(Object screen, InputCoordinates.Window window) {
        if (!stateRevision.update(screen, window, captureMode)) return;
        touchScreen = screen;
        splitInterruptedUntil = 0;
        pendingTouch = null;
        splitCommit = null;
        jeiVisible = false;
        jeiLeft = -1;
        JeiTouchAdapter adapter = screen == null ? null : jei(gameClassLoader);
        jeiRecipesOpen = adapter != null && adapter.isRecipesScreen(screen);
        nextOverlayCheck = 0;
        screenName = screen == null ? null : screen.getClass().getName();
        screenOpen = screen != null;
        inputState = new InputCoordinates.State(stateRevision.value(), screenOpen, isInventoryOpen(),
                isTextInputOpen(), window.guiWidth(), window.guiHeight()).pack();
        if (!window.ready()) inputState = 0;
        nativePublishState(inputState, captureMode, window.logicalWidth(), window.logicalHeight(),
                window.framebufferWidth(), window.framebufferHeight());
        updateTouchFrame();
        publishTouchMeta();
        if (pressedScreen != null) {
            try { cancelPressedScreen(); }
            catch (ReflectiveOperationException | RuntimeException error) { log("input cancellation failed: " + error); }
        }
    }
    private static int menuPressMode;
    private static Object pressedScreen;
    private static InputCoordinates.Window pressedWindow;
    private static InputCoordinates.Point previousPoint;
    private static boolean pressMoved;

    private static void finishTrace(int cookie) {
        if (cookie != 0) {
            traceInput(true, 0, 0);
            traceInput(false, cookie, 0);
        }
    }

    public static void menuEvent(int action, long state, double x, double y, int traceCookie,
                                 boolean performanceCapture) {
        try {
            ClassLoader loader = gameClassLoader;
            if (loader == null) { finishTrace(traceCookie); return; }
            GameAccess access = gameEntry(loader);
            Object instance = access.instance.invoke(null);
            if (instance == null) {
                finishTrace(traceCookie);
                return;
            }
            access.execute.invoke(instance, (Runnable) () -> {
                if (performanceCapture) traceInput(true, 0, 0);
                boolean accepted = false;
                try {
                    accepted = dispatchScreenEvent(loader, instance, x, y, action, state);
                } catch (ReflectiveOperationException | RuntimeException error) {
                    log("screen event error " + error);
                } finally {
                    if (performanceCapture) traceInput(false, traceCookie, accepted ? 1 : 0);
                }
            });
        } catch (ReflectiveOperationException | RuntimeException error) {
            finishTrace(traceCookie);
            log("screen dispatch error " + error);
        }
    }

    private static InputCoordinates.Window readWindow(Object window) throws ReflectiveOperationException {
        Method[] methods = WINDOW.get(window.getClass());
        return new InputCoordinates.Window((int) methods[0].invoke(window), (int) methods[1].invoke(window),
                (int) methods[2].invoke(window), (int) methods[3].invoke(window),
                (int) methods[4].invoke(window), (int) methods[5].invoke(window));
    }

    private static boolean dispatchScreenEvent(ClassLoader loader, Object instance,
                                            double x, double y, int action, long state)
            throws ReflectiveOperationException {
        GameAccess access = gameAccess(instance);
        Object window = access.window.invoke(instance);
        InputCoordinates.Window dimensions = readWindow(window);
        Object gui = access.gui.get(instance);
        Object screen = GUI.get(gui.getClass())[0].invoke(gui);
        boolean validateGeneration = eventActive;
        if (validateGeneration && !stateRevision.matches(screen, dimensions)) {
            fallback("input validation found an unpublished Screen or window");
        }
        publishState(screen, dimensions);
        int renderedPreview = action >>> InputCoordinates.MENU_PREVIEW_SHIFT;
        action &= InputCoordinates.MENU_ACTION_MASK;
        if (action == 5) {
            if (state == inputState || !foreground()) cancelPressedScreen();
            return false;
        }
        if (!foreground() || !dimensions.ready() || screen == null || state != inputState) return false;
        if (!Double.isFinite(x) || !Double.isFinite(y) || x < 0 || y < 0 || x >= 1 || y >= 1) return false;
        InputCoordinates.Point point = new InputCoordinates.Point(x, y);
        InputCoordinates.Point guiPoint = dimensions.gui(point);
        JeiTouchAdapter jei = (isInventoryOpen() || jeiRecipesOpen) ? jei(loader) : null;
        if (action == 0 || action == InputCoordinates.MENU_DOWN_USES
                || action == InputCoordinates.MENU_DOWN_RIGHT || action == InputCoordinates.MENU_DOWN_SHIFT
                || action == InputCoordinates.MENU_DOWN_HOLD_RIGHT) {
            if (pressedScreen != null || pendingTouch != null || splitCommit != null) return false;
            menuPressMode = action;
            JeiTouchAdapter.Hit ingredient = jei == null ? null : jei.ingredientAt(screen, guiPoint);
            if (ingredient != null) {
                pendingTouch = new PendingTouch(ingredient, null, point);
                pendingTouch.uses = action == InputCoordinates.MENU_DOWN_USES;
                return true;
            }
            boolean baseHit = menuHit(loader, screen, guiPoint);
            if (!baseHit) {
                // Never forward a broad overlay hit through vanilla with a carried stack.
                if (jei == null || !jei.overlayHit(guiPoint) || !carriedEmpty(screen)) return false;
            } else if (action != InputCoordinates.MENU_DOWN_RIGHT && action != InputCoordinates.MENU_DOWN_SHIFT
                    && InventoryTouchSplit.isVanillaContainer(screen) && !recipeBookHit(screen, guiPoint)) {
                InventoryTouchSplit.Target target = splitTarget(instance, screen, guiPoint);
                if (target != null) {
                    pendingTouch = new PendingTouch(null, target, point);
                    pendingTouch.holdRight = action == InputCoordinates.MENU_DOWN_HOLD_RIGHT;
                    return true;
                }
            }
            startScreenPress(instance, window, screen, dimensions, point);
            return true;
        }
        PendingTouch pending = pendingTouch;
        if (pending != null && (action == 1 || action == 2)) {
            if (action == 1) {
                if (pending.ingredient != null || pending.cancelled || pending.visibleCount > 0
                        || System.nanoTime() - pending.started >= com.zcl.input.StackSplit.START_NANOS) {
                    pending.cancelled = true;
                    publishTouchMeta();
                    return true;
                }
                if (!inventorySplit.matches(pending.target, pending.target.size(), 0)) {
                    pending.cancelled = true;
                    return true;
                }
                pendingTouch = null;
                startScreenPress(instance, window, screen, dimensions, pending.origin);
            } else {
                pendingTouch = null;
                publishTouchMeta();
                if (pending.cancelled) return true;
                if (pending.ingredient != null) {
                    if (jei != null) jei.show(pending.ingredient, guiPoint, pending.uses);
                    publishState(GUI.get(gui.getClass())[0].invoke(gui), dimensions);
                    return true;
                }
                // A DRAG already cancelled or converted the pending gesture. Use the locked slot
                // rather than cancelling a hold for a sub-slop wobble over its edge on lift.
                if (!inventorySplit.matches(pending.target, pending.target.size(), 0)) return true;
                if (pending.visibleCount > 0) {
                    // Only commit a level that the Android overlay actually drew before lift.
                    if (renderedPreview <= 0 || renderedPreview > pending.visibleCount
                            || java.util.Arrays.binarySearch(pending.target.levels(), renderedPreview) < 0) return true;
                    var plan = com.zcl.input.StackSplit.plan(pending.target.size(), renderedPreview);
                    inventorySplit.pickup(pending.target, plan.firstButton());
                    if (!inventorySplit.matches(pending.target, pending.target.size() - plan.firstTake(), plan.firstTake())) {
                        splitInterruptedUntil = System.nanoTime() + 1_600_000_000L;
                        publishTouchMeta();
                        return true;
                    }
                    if (plan.putBack() > 0) {
                        splitCommit = new SplitCommit(pending.target, renderedPreview, plan.firstTake());
                        splitCommit.nextAt = System.nanoTime() + 50_000_000L;
                    }
                    return true;
                }
                if (System.nanoTime() - pending.started >= com.zcl.input.StackSplit.START_NANOS) {
                    if (!pending.holdRight) return true;
                    menuPressMode = InputCoordinates.MENU_DOWN_RIGHT;
                }
                startScreenPress(instance, window, screen, dimensions, pending.origin);
            }
        }
        if (action == 3 || pressedScreen == screen) {
            if (action == 1) pressMoved = true;
            InputCoordinates.Point delivery = action == 2 && !pressMoved ? previousPoint : point;
            deliverScreenEvent(instance, window, screen, dimensions, delivery, action);
            previousPoint = point;
            if (action == 2) pressedScreen = null;
            return true;
        }
        return false;
    }

    private static void startScreenPress(Object instance, Object window, Object screen,
                                         InputCoordinates.Window dimensions, InputCoordinates.Point point)
            throws ReflectiveOperationException {
        pressedScreen = screen;
        pressedWindow = dimensions;
        pressMoved = false;
        previousPoint = point;
        deliverScreenEvent(instance, window, screen, dimensions, point, 0);
    }

    private static InventoryTouchSplit.Target splitTarget(Object game, Object screen, InputCoordinates.Point point) {
        try {
            if (!triedInventorySplit) {
                triedInventorySplit = true;
                inventorySplit = InventoryTouchSplit.discover(screen, game);
            }
            return inventorySplit == null ? null : inventorySplit.target(game, screen, point);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            log("touch split unavailable on this touch: " + error);
            return null;
        }
    }

    private static void cancelPressedScreen() throws ReflectiveOperationException {
        Object screen = pressedScreen;
        pressedScreen = null;
        pendingTouch = null;
        splitCommit = null;
        publishTouchMeta();
        if (screen == null) return;
        ScreenAccess access = SCREEN.get(screen.getClass());
        access.setDragging.invoke(screen, false);
        clearBoolean(access.scrolling, screen);
        clearBoolean(access.quickCrafting, screen);
    }

    private static void clearBoolean(java.lang.reflect.Field field, Object target) throws IllegalAccessException {
        if (field != null && field.getType() == boolean.class) field.setBoolean(target, false);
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

    private static void deliverScreenEvent(Object instance, Object window, Object screen,
                                            InputCoordinates.Window dimensions, InputCoordinates.Point point,
                                            int action) throws ReflectiveOperationException {
        Object mouse = MOUSE_HANDLER.get(instance.getClass()).get(instance);
        long handle = (long) WINDOW_HANDLE.get(window.getClass())[0].invoke(window);
        MouseAccess mouseAccess = MOUSE.get(mouse.getClass());
        ScreenAccess screenAccess = SCREEN.get(screen.getClass());
        InputCoordinates.Point logical = dimensions.logical(point);
        InputCoordinates.Point gui = dimensions.gui(point);
        mouseAccess.move.invoke(mouse, handle, logical.x(), logical.y(), 0d, 0d);
        Object menuButton = menuPressMode == InputCoordinates.MENU_DOWN_RIGHT ? mouseAccess.buttonInfo.newInstance(3, 0)
                : menuPressMode == InputCoordinates.MENU_DOWN_SHIFT ? mouseAccess.buttonInfo.newInstance(1, 1)
                : mouseAccess.menuButton;
        if (action == 3) {
            screenMoved(screenAccess, screen, gui);
        } else if (action == 0 || action == 2) {
            mouseAccess.button.invoke(mouse, handle, menuButton, action == 0 ? 1 : 0);
            if (action == 0 && mouseAccess.activeButton != null) {
                // Own dragging explicitly so a carried stack cannot start quick-crafting.
                mouseAccess.activeButton.set(mouse, null);
            }
        } else if (carriedEmpty(screen)) {
            InputCoordinates.Point previous = dimensions.gui(previousPoint);
            Object event = mouseAccess.clickEvent.newInstance(gui.x(), gui.y(), menuButton);
            screenMoved(screenAccess, screen, gui);
            screenAccess.dragged.invoke(screen, event, gui.x() - previous.x(), gui.y() - previous.y());
        }
    }

    private static void screenMoved(ScreenAccess access, Object screen, InputCoordinates.Point point) {
        try {
            access.moved.invoke(screen, point.x(), point.y());
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // A failed hover must not break the press/drag/release sequence.
        }
    }

    private static final java.util.concurrent.atomic.AtomicBoolean sampling =
            new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * Minecraft renames its launch thread to "Render thread". Some launchers
     * start the JVM on a bootstrap thread instead, so also recognise the game
     * in the launch stack; after a grace period, try discovery anyway rather
     * than leaving input permanently dead.
     */
    private static boolean launchThreadReady(long now) {
        Thread thread = launchThread;
        if (thread == null) return true;
        if ("Render thread".equals(thread.getName())) return true;
        if (now < nextLaunchCheck) return false;
        nextLaunchCheck = now + 1_000_000_000L;
        for (StackTraceElement frame : thread.getStackTrace()) {
            String type = frame.getClassName();
            if ("net.minecraft.client.Minecraft".equals(type)
                    || type.startsWith("net.minecraft.client.main.Main")) {
                return true;
            }
        }
        return now - startedAt > 15_000_000_000L;
    }

    private static void loop() {
        placeThread(2, "game state");
        Object instance = null;
        Method execute = null;
        long diagnosticAt = System.nanoTime() + 20_000_000_000L;
        while (!Thread.currentThread().isInterrupted()) {
            try {
                synchronized (eventLock) {
                    while (eventActive) eventLock.wait();
                }
                if (foreground()) {
                    long now = System.nanoTime();
                    if (inputState == 0 && now >= diagnosticAt) {
                        diagnosticAt = Long.MAX_VALUE;
                        log("Minecraft startup delayed, launch thread: " + launchThread.getState());
                        for (StackTraceElement frame : launchThread.getStackTrace()) log("  at " + frame);
                    }
                    if (instance == null && launchThreadReady(now)) {
                        try {
                            ClassLoader loader = findGameLoader();
                            if (loader != null) {
                                Class<?> mc = Class.forName("net.minecraft.client.Minecraft", false, loader);
                                Object candidate = mc.getMethod("getInstance").invoke(null);
                                if (candidate != null) {
                                    instance = candidate;
                                    execute = mc.getMethod("execute", Runnable.class);
                                    gameClassLoader = loader;
                                }
                            }
                        } catch (Throwable error) {
                            if (now >= nextDiscoveryLog) {
                                nextDiscoveryLog = now + 5_000_000_000L;
                                log("input discovery failed: " + error);
                            }
                        }
                    }
                    if (eventRequested && (now - startedAt > 60_000_000_000L
                            || (firstCompatibleState != 0 && now - firstCompatibleState > 8_000_000_000L))) {
                        fallback("a required hook or initial event is missing");
                    }
                    if (!eventActive && instance != null && sampling.compareAndSet(false, true)) {
                        Object game = instance;
                        try {
                            execute.invoke(game, (Runnable) () -> sample(game));
                        } catch (ReflectiveOperationException | RuntimeException error) {
                            sampling.set(false);
                            throw error;
                        }
                    }
                }
                Thread.sleep(foreground() ? 100L : 500L);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } catch (ReflectiveOperationException | RuntimeException error) {
                log("input snapshot failed: " + error);
                try {
                    Thread.sleep(500L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        placeThread(0, "game state");
    }

    private static void sample(Object instance) {
        try {
            if (eventActive) return;
            sampleState(instance);
            long now = System.nanoTime();
            if (inputState != 0 && firstCompatibleState == 0) firstCompatibleState = now;
            if (now >= nextFpsSample && !screenOpen && foreground() && nativeHudVisible()) {
                nextFpsSample = now + 1_000_000_000L;
                publishFps(gameAccess(instance).fps(instance));
            }
        } finally {
            sampling.set(false);
        }
    }

    private static void sampleState(Object instance) {
        try {
            GameAccess access = gameAccess(instance);
            Object window = access.window.invoke(instance);
            Object gui = access.gui.get(instance);
            if (window == null || gui == null) return;
            InputCoordinates.Window size = readWindow(window);
            Object screen = GUI.get(gui.getClass())[0].invoke(gui);
            publishState(screen, size);
            updateTouchFrame();
            if (!renderIdentificationComplete && size.ready()) {
                long now = System.nanoTime();
                if (renderIdentificationStarted == 0) renderIdentificationStarted = now;
                Class<?> renderer = Class.forName("com.mojang.blaze3d.systems.RenderSystem", false, gameClassLoader);
                if (Boolean.TRUE.equals(renderer.getMethod("isOnRenderThread").invoke(null))) {
                    renderIdentificationComplete = true;
                    placeThread(1, Thread.currentThread().getName());
                } else if (now - renderIdentificationStarted > 10_000_000_000L) {
                    renderIdentificationComplete = true;
                    nativeUnidentifiedRender();
                }
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            if (eventRequested) fallback("snapshot failed: " + error);
            else log("input snapshot failed: " + error);
        }
    }
}
