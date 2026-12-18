package com.zcl.client;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;

import org.libsdl.app.SDLActivity;
import com.zcl.input.InputCoordinates;
import com.zcl.input.MenuGesture;
import com.zcl.input.MotionBatches;
import com.zcl.input.TouchBindings;
import com.zcl.input.TouchRouter;
import com.zcl.input.TouchLayout;
import com.zcl.input.TouchLayout.Binding;
import com.zcl.input.TouchLayout.BindingType;
import com.zcl.input.TouchLayout.Button;
import com.zcl.input.TouchLayout.Icon;
import com.zcl.input.TouchLayout.Placement;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * In-game touch controls: a D-pad (W/A/S/D), a look area that
 * injects relative mouse motion through SDL, and buttons for jump, sneak,
 * attack, use, inventory and chat.
 *
 * Keyboard events go through SDLActivity.onNativeKeyDown/Up (the same path a
 * hardware keyboard uses). Mouse buttons go through gamehost's native bridge
 * into Minecraft's MouseHandler, which is the reliable path on this build.
 */
public final class GameControlsView extends View {
    private static final Binding INVENTORY_KEY = new Binding(BindingType.KEY, KeyEvent.KEYCODE_E);
    private final GameFpsView fpsView;
    private final boolean performanceCapture;
    private volatile boolean hudVisible;
    private final TouchButtonPainter painter = new TouchButtonPainter();
    private List<Button> layout = List.of();
    private final List<Placement> buttons = new ArrayList<>();
    private final Map<Integer, Placement> pressedButtons = new HashMap<>();
    private Map<String, Bitmap> icons = Map.of();
    private Map<Icon, Bitmap> importedIcons = Map.of();
    private InputCoordinates.Viewport layoutViewport;
    private android.graphics.Insets safe = android.graphics.Insets.NONE;
    private final Map<Integer, Binding> diagonals = new HashMap<>();
    private void diagonal(int id, Binding next) {
        Binding old = diagonals.get(id);
        if (java.util.Objects.equals(old, next)) return;
        long now = SystemClock.uptimeMillis();
        if (old != null) bindings.release(old, now);
        if (next == null) diagonals.remove(id);
        else {
            diagonals.put(id, next);
            bindings.press(next, now);
        }
    }
    // The gap between two orthogonal D-pad buttons belongs to both directions.
    private Placement directionAt(int id, float x, float y) {
        Placement first = null, second = null;
        float nearest = Float.MAX_VALUE, next = Float.MAX_VALUE;
        for (int i = 0; i < buttons.size(); i++) {
            Placement p = buttons.get(i);
            if (slideKind(p) != 1 || !router.visible(p.button())) continue;
            float dx = x - p.x(), dy = y - p.y();
            float distance = (dx*dx + dy*dy) / (p.diameter() * p.diameter());
            if (distance > .90f) continue;
            if (distance < nearest) {
                second = first; next = nearest;
                first = p; nearest = distance;
            } else if (distance < next) { next = distance; second = p; }
        }
        if (second != null && nearest > .20f) {
            int a = first.button().binding().code(), b = second.button().binding().code();
            if ((a == 51 || a == 47) != (b == 51 || b == 47)) {
                if (pressedButtons.get(id) == second) { Placement temp = first; first = second; second = temp; }
                diagonal(id, second.button().binding());
                return first;
            }
        }
        diagonal(id, null);
        return first;
    }
    private Placement keyboard;
    private final File instanceDir;
    private boolean layoutLoaded;
    private boolean inventoryOpen;
    private int bagPointer = -1;
    private boolean textInputOpen;
    private boolean keyboardShown;
    private long lastKeyboardToggle;
    private int keyboardPointer = -1;

    private final TouchAssist assist;
    private final TouchRouter router;
    private final Map<Integer, float[]> buttonPositions = new HashMap<>();
    private final Map<Integer, Boolean> slidePointers = new HashMap<>();
    private final Map<Integer, float[]> stickOrigins = new HashMap<>();
    private final Map<Integer, Runnable> hotbarTimers = new HashMap<>();
    private int hotbarSelection = -1;
    private int hotbarPointerId = -1;
    private int lookPointer = -1;
    private float lookLastX, lookLastY;

    private volatile boolean screenOpen;
    private volatile long screenState;
    private boolean bridgeFailed;
    private InputCoordinates.State screenGeometry = InputCoordinates.State.unpack(0);
    private long touchMeta;
    private final JeiModeSlider jeiSlider = new JeiModeSlider(this);
    private long menuState;
    private int menuTraceCookie;
    private int renderedSplitCount, menuReleaseCount;

    private static final java.util.concurrent.atomic.AtomicInteger MENU_TRACE_COUNTER =
            new java.util.concurrent.atomic.AtomicInteger();
    private int hotbarPointer = -1;
    private final MotionBatches moves = new MotionBatches();
    private int menuTouchPointer = -1;
    private volatile int inputGeneration;
    private Runnable pendingMenuRelease;
    private volatile int inventoryMode;
    private int modeFinger = -1;
    private final android.graphics.RectF modeBounds = new android.graphics.RectF();
    private final android.graphics.Paint modePaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    private void inventoryModeButton(Canvas canvas) {
        float dp = getResources().getDisplayMetrics().density;
        float left = safe.left + 8 * dp, top = safe.top + 8 * dp;
        modeBounds.set(left, top, left + 84 * dp, top + 44 * dp);
        modePaint.setColor(inventoryMode == 0 ? 0xb0202421 : 0xdf306944);
        canvas.drawRoundRect(modeBounds, 20 * dp, 20 * dp, modePaint);
        modePaint.setTextAlign(android.graphics.Paint.Align.CENTER);
        modePaint.setColor(0xffffffff);
        modePaint.setTextSize(13 * dp);
        canvas.drawText(inventoryMode == 0 ? "左键  ›" : inventoryMode == 1 ? "右键  ›" : "Shift  ›",
                modeBounds.centerX(), modeBounds.centerY() + 4 * dp, modePaint);
    }
    private int downMode() {
        if (jeiSlider.usesMode()) return InputCoordinates.MENU_DOWN_USES;
        if (!inventoryOpen) return 0;
        if (inventoryMode == 1) return InputCoordinates.MENU_DOWN_RIGHT;
        if (inventoryMode == 2) return InputCoordinates.MENU_DOWN_SHIFT;
        return assist.holdRight ? InputCoordinates.MENU_DOWN_HOLD_RIGHT : 0;
    }
    private final MenuGesture menu = new MenuGesture((action, point) -> {
        switch (action) {
            case DOWN -> submitMenuEvent(downMode(),
                    menuState, point.x(), point.y(), menuTraceCookie);
            case DRAG -> submitMenuEvent(1, menuState, point.x(), point.y(), 0);
            case UP -> submitMenuEvent(2 | (menuReleaseCount << InputCoordinates.MENU_PREVIEW_SHIFT),
                    menuState, point.x(), point.y(), 0);
            case CANCEL -> submitMenuEvent(5, menuState, 0, 0, 0);
        }
    });

    private volatile boolean foreground;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final TouchBindings bindings = new TouchBindings(new TouchBindings.Output() {
        @Override public void send(Binding binding, boolean down) {
            if (binding.type() == BindingType.MOUSE) sendMouseButton(binding.code(), down);
            else if (down) sendKeyDown(binding.code());
            else sendKeyUp(binding.code());
        }

        @Override public void schedule(Runnable action, long delayMs) {
            mainHandler.postDelayed(action, delayMs);
        }

        @Override public void remove(Runnable action) {
            mainHandler.removeCallbacks(action);
        }
    });
    private HandlerThread pollThread;
    private volatile Handler pollHandler;
    private volatile boolean polling;
    private volatile Runnable refreshInput;
    private Runnable closeInputNotifications;
    private volatile boolean eventInputActive;
    private int captureMode;

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (polling) return;
        polling = true;
        foreground = hasWindowFocus() && getWindowVisibility() == VISIBLE;
        updateHudVisibility();
        pollThread = new HandlerThread("ZCLInput");
        pollThread.start();
        Handler handler = new Handler(pollThread.getLooper());
        pollHandler = handler;
        if (!layoutLoaded) handler.post(() -> loadLayout(handler));

        class InputUpdates implements Runnable {
            boolean eventMode;
            boolean subscribed;
            boolean roleConfigured;
            long seenState = -1;
            long seenTouchMeta = -1;
            int seenFps = -1;
            int seenMode;
            int seenCapture;
            int reportedMode;
            boolean seenFailure;
            android.os.ParcelFileDescriptor notifications;

            void close() {
                if (notifications == null) return;
                android.os.Looper.myQueue().removeOnFileDescriptorEventListener(notifications.getFileDescriptor());
                try { notifications.close(); }
                catch (java.io.IOException ignored) { }
                notifications = null;
            }

            void update(long state, int mode, int capture, int frames) {
                if (!foreground || !polling || pollHandler != handler) return;
                boolean failed = GameActivity.nativeInputBridgeFailed();
                long meta = GameActivity.nativeTouchMeta(state);
                if (state != 0 && !roleConfigured) {
                    GameActivity.nativeInputRole(2);
                    roleConfigured = true;
                }
                if (state == seenState && frames == seenFps && failed == seenFailure
                        && mode == seenMode && capture == seenCapture && meta == seenTouchMeta) return;
                seenTouchMeta = meta;
                seenState = state;
                seenFps = frames;
                seenFailure = failed;
                seenMode = mode;
                seenCapture = capture;
                mainHandler.post(() -> applyInputSnapshot(handler, state, mode, capture, frames, failed, meta));
            }

            void readEvent() {
                if (!polling || pollHandler != handler) return;
                long[] snapshot = GameActivity.nativeReadInputNotification();
                if (snapshot == null) return;
                int mode = (int) snapshot[7];
                eventMode = mode == 1;
                if (mode != 0) {
                    GameActivity activity = (GameActivity) getContext();
                    activity.onInputModeResolved();
                    if (mode != reportedMode) {
                        activity.reportActualInputMode(mode);
                        reportedMode = mode;
                    }
                }
                handler.removeCallbacks(this);
                if (eventMode) update(snapshot[0], mode, (int) snapshot[1], hudVisible ? (int) snapshot[6] : -1);
                else run();
            }

            @Override public void run() {
                if (!polling || pollHandler != handler || eventMode) return;
                if (!subscribed && ((GameActivity) getContext()).eventInputRequested() && GameActivity.nativeEventInputActive()) {
                    GameActivity.nativeDisableInputEvents();
                }
                if (foreground) update(GameActivity.nativeInputState(), 0, 0,
                        hudVisible ? GameActivity.nativeCurrentFps() : -1);
                handler.postDelayed(this, foreground ? 100L : 250L);
            }
        }
        InputUpdates updates = new InputUpdates();
        refreshInput = () -> {
            updates.seenState = -1;
            updates.readEvent();
        };
        closeInputNotifications = updates::close;
        handler.post(() -> {
            if (!polling || pollHandler != handler) return;
            int fd = ((GameActivity) getContext()).eventInputRequested() ? GameActivity.nativeOpenInputNotifications() : -1;
            if (fd >= 0) {
                updates.subscribed = true;
                updates.notifications = android.os.ParcelFileDescriptor.adoptFd(fd);
                android.os.Looper.myQueue().addOnFileDescriptorEventListener(updates.notifications.getFileDescriptor(),
                        android.os.MessageQueue.OnFileDescriptorEventListener.EVENT_INPUT, (descriptor, events) -> {
                            if (!polling || pollHandler != handler) return 0;
                            if ((events & android.os.MessageQueue.OnFileDescriptorEventListener.EVENT_ERROR) != 0) {
                                GameActivity.nativeDisableInputEvents();
                                updates.subscribed = false;
                                updates.eventMode = false;
                                updates.run();
                                return 0;
                            }
                            updates.readEvent();
                            return android.os.MessageQueue.OnFileDescriptorEventListener.EVENT_INPUT;
                        });
            }
            updates.run();
        });
        if (((GameActivity) getContext()).affinityExperimentRequested()) handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (!polling || pollHandler != handler) return;
                if (foreground) ((GameActivity) getContext()).refreshAffinityReport();
                handler.postDelayed(this, 1000L);
            }
        }, 1000L);
    }

    private void applyInputSnapshot(Handler handler, long state, int mode, int capture, int frames, boolean failed, long meta) {
        if (!polling || !foreground || pollHandler != handler) return;
        boolean events = mode == 1;
        if (frames >= 0) fpsView.update(frames);
        if (screenState == state && eventInputActive == events && captureMode == capture
                && (!failed || bridgeFailed) && touchMeta == meta) return;
        InputCoordinates.State view = InputCoordinates.State.unpack(state);
        boolean modeChanged = screenOpen != view.screenOpen() || inventoryOpen != view.inventoryOpen()
                || textInputOpen != view.textOpen();
        boolean geometryChanged = screenGeometry.guiWidth() != view.guiWidth()
                || screenGeometry.guiHeight() != view.guiHeight();
        boolean redraw = touchMeta != meta || modeChanged || geometryChanged || (screenState == 0) != (state == 0)
                || (failed && !bridgeFailed);
        if ((screenState != 0 && screenState != state)
                || eventInputActive != events || captureMode != capture) cancelInput();
        if (failed && !bridgeFailed) {
            bridgeFailed = true;
            ((GameActivity) getContext()).showBridgeWarning();
        }
        if (screenState == 0 && state != 0) ((GameActivity) getContext()).hideStartupStatus();
        boolean park = view.inventoryOpen() && !inventoryOpen;
        touchMeta = meta;
        screenState = state;
        screenGeometry = view;
        eventInputActive = events;
        captureMode = capture;
        inventoryOpen = view.inventoryOpen();
        screenOpen = view.screenOpen();
        if (textInputOpen && !view.textOpen()) {
            keyboardShown = false;
            keyboardPointer = -1;
        }
        textInputOpen = view.textOpen();
        if (park) {
            bagPointer = -1;
            handler.post(() -> {
                if (polling && pollHandler == handler && foreground && screenState == state
                        && !menu.isActive() && pendingMenuRelease == null) {
                    submitMenuEvent(3, state, 0.02f, 0.02f, 0);
                }
            });
        }
        updateHudVisibility();
        syncAssist();
        if (redraw) invalidate();
    }

    private void updateHudVisibility() {
        setHudVisible(polling && foreground && screenState != 0 && !screenOpen && getVisibility() == VISIBLE);
    }

    private void setHudVisible(boolean visible) {
        if (hudVisible == visible) return;
        hudVisible = visible;
        GameActivity.nativeInputHudVisible(visible);
        fpsView.setVisibility(visible ? VISIBLE : INVISIBLE);
    }

    private void refreshAfterFocusChange() {
        updateHudVisibility();
        Handler worker = pollHandler;
        Runnable refresh = refreshInput;
        if (foreground && worker != null && refresh != null) worker.post(refresh);
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        android.graphics.Insets next = insets.getInsets(WindowInsets.Type.displayCutout() | WindowInsets.Type.mandatorySystemGestures());
        if (!next.equals(safe)) {
            safe = next;
            if (layoutViewport != null) { cancelInput(); layoutViewport = null; invalidate(); }
        }
        if (SystemClock.uptimeMillis() - lastKeyboardToggle > 1200) {
            boolean visible = insets.isVisible(WindowInsets.Type.ime());
            if (keyboardShown != visible) {
                keyboardShown = visible;
                invalidate();
            }
        }
        return super.onApplyWindowInsets(insets);
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelInput();
        polling = false;
        pollHandler = null;
        refreshInput = null;
        setHudVisible(false);
        HandlerThread thread = pollThread;
        Runnable close = closeInputNotifications;
        pollThread = null;
        closeInputNotifications = null;
        if (thread != null) {
            new Handler(thread.getLooper()).post(() -> {
                if (close != null) close.run();
                GameActivity.nativeInputRole(0);
            });
            thread.quitSafely();
        }
        super.onDetachedFromWindow();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        foreground = hasFocus && getWindowVisibility() == VISIBLE;
        if (!foreground) cancelInput();
        refreshAfterFocusChange();
        syncAssist();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        foreground = visibility == VISIBLE && hasWindowFocus();
        if (!foreground) cancelInput();
        refreshAfterFocusChange();
    }

    void reportAffinity() {
        Handler worker = pollHandler;
        if (worker != null) worker.post(((GameActivity) getContext())::refreshAffinityReport);
    }

    void cancelInput() {
        Handler worker = pollHandler;
        inputGeneration++;
        jeiSlider.resetGesture();
        renderedSplitCount = 0;
        touchMeta &= InputCoordinates.TOUCH_JEI_LAYOUT_MASK;
        invalidate();
        moves.cancel();
        menuTouchPointer = -1;
        keyboardPointer = -1;
        bagPointer = -1;
        if (worker != null) {
            worker.post(() -> {
                if (pendingMenuRelease != null) worker.removeCallbacks(pendingMenuRelease);
                pendingMenuRelease = null;
                menu.cancel();
            });
        }
        releaseAll();
        if (assist != null) assist.state(false, false, false);
    }

    private void submitMenuEvent(int action, long state, double x, double y, int cookie) {
        GameActivity.nativeMenuEvent(action, state, x, y, cookie, performanceCapture);
    }

    GameControlsView(Context context, File instanceDir, GameFpsView fpsView, boolean performanceCapture) {
        super(context);
        this.instanceDir = instanceDir;
        this.fpsView = fpsView;
        this.performanceCapture = performanceCapture;
        assist = new TouchAssist(this, (dx, dy) -> submitMove(pollHandler, -2, true, dx, dy));
        router = new TouchRouter(new TouchRouter.Output() {
            public void press(Binding b) { bindings.press(b, SystemClock.uptimeMillis()); }
            public void release(Binding b) { bindings.release(b, SystemClock.uptimeMillis()); }
            public void later(Runnable r, long delay) { mainHandler.postDelayed(r, delay); }
            public void remove(Runnable r) { mainHandler.removeCallbacks(r); }
            public void changed() { syncAssist(); invalidate(); }
            public void scroll(int direction) {
                postGameInput(false, () -> SDLActivity.onNativeMouse(0, MotionEvent.ACTION_SCROLL, 0f, direction, false));
            }
            public void pulse(boolean haptic) {
                if (haptic) performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            }
        });
        setFocusable(false);
    }

    boolean touchEventMode() { return eventInputActive; }

    private void syncAssist() {
        if (assist != null && router != null)
            assist.state(foreground && screenState != 0 && !screenOpen,
                    foreground && (lookPointer != -1 || router.looking()), foreground && router.gyroHeld());
    }

    private void loadLayout(Handler worker) {
        Context context = getContext().getApplicationContext();
        List<Button> loaded = TouchLayoutStore.resolve(context.getFilesDir(), instanceDir);
        if (!GameActivity.travelersBackpack) {
            loaded = loaded.stream().filter(button -> !TouchLayoutStore.needsBackpackMod(button))
                    .collect(java.util.stream.Collectors.toList());
        }
        List<Button> ready = loaded;
        Map<String, Bitmap> builtins = TouchButtonPainter.builtins(context);
        Map<Icon, Bitmap> images = TouchButtonPainter.images(ready);
        mainHandler.post(() -> {
            if (pollHandler != worker) return;
            cancelInput();
            layout = ready;
            icons = builtins;
            importedIcons = images;
            layoutLoaded = true;
            layoutViewport = null;
            invalidate();
        });
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        cancelInput();
        layoutViewport = null;
    }

    private void projectControls(InputCoordinates.Viewport bounds) {
        if (bounds.equals(layoutViewport)) return;
        if (layoutViewport != null) cancelInput();
        layoutViewport = bounds;
        buttons.clear();
        keyboard = null;
        if (bounds.width() <= 0 || bounds.height() <= 0) return;
        // Only the virtual pad is inset. World, menu and hotbar coordinates use the original viewport.
        double x = Math.max(bounds.left(), safe.left);
        double y = Math.max(bounds.top(), safe.top);
        double w = Math.min(bounds.left() + bounds.width(), getWidth() - safe.right) - x;
        double h = Math.min(bounds.top() + bounds.height(), getHeight() - safe.bottom) - y;
        if (w > 0 && h > 0) bounds = new InputCoordinates.Viewport(x, y, w, h);
        for (Button button : layout) buttons.add(TouchLayout.project(button, bounds));
        keyboard = TouchLayout.softKeyboard(bounds);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (screenState == 0 && !bridgeFailed) return;
        projectControls(viewport());
        if (inventoryOpen) {
            Placement bag = bagButton();
            if (bag != null) painter.draw(canvas, bag, true, true, icons, importedIcons);
            if (assist.inventoryTools) inventoryModeButton(canvas);
        } else if (!screenOpen) {
            for (Placement placement : buttons) {
                if (!router.visible(placement.button())) continue;
                painter.draw(canvas, placement, pressedButtons.containsValue(placement) || router.lockedOn(placement.button()), false, icons, importedIcons);
            }
        }
        if (!screenOpen && hotbarSelection >= 0) {
            hotbarText.setTextAlign(android.graphics.Paint.Align.CENTER);
            hotbarText.setTextSize(getHeight() * .042f);
            hotbarText.setColor(0xeaffffff);
            hotbarText.setShadowLayer(4, 0, 1, 0xff000000);
            canvas.drawText(Integer.toString(hotbarSelection + 1), getWidth() * .5f, getHeight() * .78f, hotbarText);
        }
        if (placeJeiSlider(viewport())) {
            jeiSlider.draw(canvas);
        }
        drawSplitPreview(canvas);
        if (keyboard != null) {
            Bitmap bitmap = icons.get(keyboardShown ? "btn_keyboard_pressed" : "btn_keyboard");
            painter.draw(canvas, keyboard.x(), keyboard.y(), keyboard.diameter(), bitmap, "键", keyboardShown);
        }
    }

    private final android.graphics.Paint hotbarText = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Paint splitPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

    private boolean placeJeiSlider(InputCoordinates.Viewport bounds) {
        return jeiSlider.place(foreground && (touchMeta & InputCoordinates.TOUCH_JEI_VISIBLE) != 0,
                bounds, screenGeometry.guiWidth(), InputCoordinates.touchJeiLeftFrom(touchMeta));
    }

    private void drawSplitPreview(Canvas canvas) {
        int count = (int) (touchMeta >>> 1) & 0xffff;
        boolean interrupted = (touchMeta & InputCoordinates.TOUCH_SPLIT_INTERRUPTED) != 0;
        renderedSplitCount = !interrupted && foreground && screenOpen ? count : 0;
        if (!foreground || !screenOpen || (!interrupted && count == 0)) return;
        var point = viewport().project(new InputCoordinates.Point(
                ((touchMeta >>> 17) & 0xffff) / 65535d, ((touchMeta >>> 33) & 0xffff) / 65535d));
        float dp = getResources().getDisplayMetrics().density;
        final String label = interrupted ? "\u5206\u5806\u4e2d\u65ad\uff0c\u8bf7\u68c0\u67e5\u539f\u69fd\u548c\u5149\u6807" : "\u53d6 " + count;
        splitPaint.setTextAlign(android.graphics.Paint.Align.CENTER);
        splitPaint.setTextSize(16 * dp);
        float half = splitPaint.measureText(label) / 2 + 8 * dp;
        float x = interrupted ? getWidth() * .5f : Math.max(half, Math.min(getWidth() - half, (float) point.x()));
        float y = interrupted ? 42 * dp : Math.max(30 * dp, (float) point.y() - 24 * dp);
        splitPaint.setColor(0xee1d291d);
        canvas.drawRoundRect(x - half, y - 23 * dp, x + half, y + 5 * dp, 3 * dp, 3 * dp, splitPaint);
        splitPaint.setColor(0xfff3fae8);
        canvas.drawText(label, x, y - 3 * dp, splitPaint);
    }

    private Placement bagButton() {
        for (Placement placement : buttons) {
            if (TouchLayout.INVENTORY.equals(placement.button().id())) return placement;
        }
        return null;
    }

    private void postGameInput(boolean release, Runnable action) {
        moves.seal();
        Handler worker = pollHandler;
        int generation = inputGeneration;
        long state = screenState;
        boolean eventMode = eventInputActive;
        if (worker != null) {
            assist.post(worker, () -> {
                if (release || generation == inputGeneration
                        && (!eventMode || GameActivity.nativeInputState() == state)) action.run();
            });
        }
    }

    private void submitMove(Handler worker, int pointer, boolean relative, float x, float y) {
        if (worker == null) return;
        int generation = inputGeneration;
        long state = screenState;
        boolean events = eventInputActive;
        MotionBatches.Batch queued = moves.offer(pointer, relative, x, y);
        if (queued == null) return;
        assist.post(worker, () -> {
            MotionBatches.Batch batch = moves.take(queued);
            if (batch == null || generation != inputGeneration
                    || (events && GameActivity.nativeInputState() != state)) return;
            if (batch.relative) {
                SDLActivity.onNativeMouse(0, MotionEvent.ACTION_MOVE, batch.x(), batch.y(), true);
            } else if (menu.pointerId() == batch.pointer) {
                menu.move(batch.x(), batch.y());
            }
        });
    }

    private void sendKeyDown(int key) {
        postGameInput(false, () -> SDLActivity.onNativeKeyDown(key));
    }

    private void sendKeyUp(int key) {
        postGameInput(true, () -> SDLActivity.onNativeKeyUp(key));
    }

    private void sendMouseButton(int button, boolean down) {
        long state = screenState;
        postGameInput(!down, () -> GameActivity.nativeMouseButton(button, down, state));
    }

    private void releaseAll() {
        inventoryMode = 0;
        modeFinger = -1;
        router.cancel();
        bindings.cancel();
        for (Runnable timer : hotbarTimers.values()) mainHandler.removeCallbacks(timer);
        hotbarTimers.clear();
        buttonPositions.clear();
        stickOrigins.clear();
        slidePointers.clear();
        diagonals.clear();
        hotbarPointerId = -1;
        hotbarSelection = -1;
        pressedButtons.clear();
        hotbarPointer = -1;
        lookPointer = -1;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        assist.begin(event);
        try { return handleTouchEvent(event); }
        finally { assist.end(); syncAssist(); }
    }

    private boolean handleTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        int index = event.getActionIndex();
        int id = event.getPointerId(index);

        if (action == MotionEvent.ACTION_CANCEL) {
            cancelInput();
            return true;
        }

        if (action != MotionEvent.ACTION_MOVE) moves.seal();
        InputCoordinates.Viewport bounds = viewport();
        projectControls(bounds);
        if (eventInputActive && captureMode == 1 && !screenOpen) return true;

        boolean canSlide = placeJeiSlider(bounds);
        if (jeiSlider.pointer() >= 0) {
            if (action == MotionEvent.ACTION_MOVE) {
                int active = event.findPointerIndex(jeiSlider.pointer());
                if (active >= 0 && canSlide) jeiSlider.move(event.getX(active));
            } else if (jeiSlider.owns(id) && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)) {
                if (canSlide) jeiSlider.up(event.getX(index));
                else jeiSlider.resetGesture();
            }
            return true;
        }
        if (canSlide && action == MotionEvent.ACTION_DOWN && jeiSlider.hit(event.getX(index), event.getY(index))) {
            jeiSlider.down(id, event.getX(index));
            return true;
        }

        // The soft-keyboard button is always present, independent of chat.
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (keyboard != null && keyboard.hit(event.getX(index), event.getY(index))) {
                releaseAll();
                keyboardPointer = id;
                lastKeyboardToggle = SystemClock.uptimeMillis();
                if (keyboardShown) {
                    GameActivity.hideSoftKeyboard();
                    keyboardShown = false;
                } else {
                    GameActivity.showSoftKeyboard();
                    keyboardShown = true;
                }
                invalidate();
                return true;
            }
        } else if (action != MotionEvent.ACTION_MOVE && id == keyboardPointer) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
                keyboardPointer = -1;
            }
            return true;
        }

        if (inventoryOpen) {
            if (assist.inventoryTools && action != MotionEvent.ACTION_MOVE) {
                if (action == MotionEvent.ACTION_DOWN && modeBounds.contains(event.getX(index), event.getY(index))) {
                    modeFinger = id;
                    inventoryMode = (inventoryMode + 1) % 3;
                    invalidate();
                    return true;
                }
                if (modeFinger == id) { modeFinger = -1; return true; }
            }
            // Tapping the bag sends
            // E again to close; every other touch goes to the container screen.
            Placement bag = bagButton();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                if (bagPointer == -1 && bag != null && bag.hit(event.getX(index), event.getY(index))) {
                    bagPointer = id;
                    bindings.press(INVENTORY_KEY, event.getEventTime());
                    bindings.release(INVENTORY_KEY, event.getEventTime());
                    invalidate();
                    return true;
                }
            } else if (action != MotionEvent.ACTION_MOVE && id == bagPointer) {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
                    bagPointer = -1;
                }
                return true;
            }
            return handleMenuTouch(event, action, index, id);
        }
        if (screenOpen) {
            return handleMenuTouch(event, action, index, id);
        }
        if (screenState == 0) {
            if (bridgeFailed) {
                if (bounds.contains(event.getX(index), event.getY(index))) {
                    InputCoordinates.Point point = bounds.normalize(event.getX(index), event.getY(index));
                    int mouseAction = switch (action) {
                        case MotionEvent.ACTION_DOWN -> MotionEvent.ACTION_DOWN;
                        case MotionEvent.ACTION_UP -> MotionEvent.ACTION_UP;
                        default -> MotionEvent.ACTION_MOVE;
                    };
                    SDLActivity.onNativeMouse(android.view.MotionEvent.BUTTON_PRIMARY, mouseAction,
                            (float) (point.x() * GameActivity.gameSurfaceWidth),
                            (float) (point.y() * GameActivity.gameSurfaceHeight), false);
                }
            }
            return true;
        }
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                float x = event.getX(index), y = event.getY(index);
                if (!bounds.contains(x, y)) return true;
                Placement hit = hitControl(x, y);
                int slot = hotbarSlot(bounds, x, y);
                if (hit != null) {
                    pressedButtons.put(id, hit);
                    buttonPositions.put(id, new float[]{x, y});
                    stickOrigins.put(id, new float[]{x, y});
                    if (slideKind(hit) != 0) slidePointers.put(id, slideKind(hit) == 1);
                    router.begin(id, hit.button(), event.getEventTime());
                    updateStick(id, hit, x, y);
                } else if (slot >= 0 && hotbarPointerId == -1) {
                    hotbarPointerId = id;
                    selectHotbar(slot);
                    if (assist.drop) {
                        Runnable drop = () -> {
                            if (hotbarPointerId == id) {
                                Binding q = new Binding(BindingType.KEY, KeyEvent.KEYCODE_Q);
                                bindings.press(q, SystemClock.uptimeMillis());
                                bindings.release(q, SystemClock.uptimeMillis());
                            }
                        };
                        hotbarTimers.put(id, drop);
                        mainHandler.postDelayed(drop, 600);
                    }
                } else if (lookPointer == -1 && x > getWidth() * assist.cameraStart) {
                    lookPointer = id;
                    lookLastX = x;
                    lookLastY = y;
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                for (int i = 0; i < event.getPointerCount(); i++) {
                    int pid = event.getPointerId(i);
                    float x = event.getX(i), y = event.getY(i);
                    if (pid == hotbarPointerId) {
                        int slot = hotbarSlot(bounds, x, y);
                        if (slot != hotbarSelection) {
                            Runnable timer = hotbarTimers.remove(pid);
                            if (timer != null) mainHandler.removeCallbacks(timer);
                            if (slot >= 0) selectHotbar(slot);
                        }
                        continue;
                    }
                    Placement held = pressedButtons.get(pid);
                    Boolean movementSlide = slidePointers.get(pid);
                    if (movementSlide != null) {
                        Placement target = movementSlide ? directionAt(pid, x, y) : hitControl(x, y);
                        int kind = target == null ? 0 : slideKind(target);
                        if (kind != (movementSlide ? 1 : 2)) target = null;
                        if (target != held && (target == null || held == null || target.button() != held.button())) {
                            router.end(pid, event.getEventTime(), false);
                            pressedButtons.remove(pid);
                            if (target != null) {
                                pressedButtons.put(pid, target);
                                router.begin(pid, target.button(), event.getEventTime());
                            }
                            held = target;
                        }
                    }
                    if (held != null) {
                        float[] last = buttonPositions.get(pid);
                        TouchLayout.Extra extra = held.button().extra();
                        if (extra != null && "scroll".equals(extra.mode()) && last != null) {
                            float step = Math.max(16f, held.diameter() * .22f);
                            while (Math.abs(y - last[1]) >= step) {
                                int direction = y > last[1] ? -1 : 1;
                                router.scroll(pid, direction);
                                last[1] -= direction * step;
                            }
                            last[0] = x;
                            continue;
                        }
                        if (extra != null && ("stick".equals(extra.mode()) || "dynamic".equals(extra.mode()))) {
                            updateStick(pid, held, x, y);
                        } else {
                            Placement next = hitControl(x, y);
                            Binding key = held.button().binding();
                            boolean movement = key != null && key.type() == BindingType.KEY
                                    && (key.code() == 51 || key.code() == 29 || key.code() == 47 || key.code() == 32);
                            if (movement && movementSlide == null && "normal".equals(extra.mode()) && !extra.look() && next != held) {
                                router.end(pid, event.getEventTime(), false);
                                pressedButtons.remove(pid);
                                if (next != null && next.button().binding() != null
                                        && next.button().binding().type() == BindingType.KEY
                                        && (next.button().binding().code() == 51 || next.button().binding().code() == 29
                                        || next.button().binding().code() == 47 || next.button().binding().code() == 32)) {
                                    pressedButtons.put(pid, next);
                                    router.begin(pid, next.button(), event.getEventTime());
                                }
                            } else if (extra != null && extra.look() && last != null) {
                                assist.move(x - last[0], y - last[1]);
                            }
                        }
                        if (last != null) { last[0] = x; last[1] = y; }
                        continue;
                    }
                    if (movementSlide != null) {
                        float[] last = buttonPositions.get(pid);
                        if (last != null) { last[0] = x; last[1] = y; }
                        continue;
                    }
                    if (pid == lookPointer) {
                        float dx = 0f, dy = 0f;
                        float previousX = lookLastX, previousY = lookLastY;
                        for (int sample = 0; sample < event.getHistorySize(); sample++) {
                            float hx = event.getHistoricalX(i, sample), hy = event.getHistoricalY(i, sample);
                            dx += hx - previousX; dy += hy - previousY;
                            previousX = hx; previousY = hy;
                        }
                        dx += x - previousX; dy += y - previousY;
                        lookLastX = x; lookLastY = y;
                        if (dx != 0 || dy != 0) assist.move(dx, dy);
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                Runnable timer = hotbarTimers.remove(id);
                if (timer != null) mainHandler.removeCallbacks(timer);
                if (id == hotbarPointerId) { hotbarPointerId = -1; hotbarSelection = -1; }
                router.end(id, event.getEventTime(), false);
                pressedButtons.remove(id);
                slidePointers.remove(id);
                diagonal(id, null);
                buttonPositions.remove(id);
                stickOrigins.remove(id);
                if (id == lookPointer) lookPointer = -1;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                cancelInput();
                return true;
            default: return true;
        }
    }

    private int slideKind(Placement p) {
        if (!"normal".equals(p.button().extra().mode()) || p.button().extra().look()) return 0;
        Binding b = p.button().binding();
        if (b == null) return 0;
        if (b.type() == BindingType.KEY && (b.code() == 51 || b.code() == 29 || b.code() == 47 || b.code() == 32)) return 1;
        
        return 0;
    }

    private Placement hitControl(float x, float y) {
        for (int i = buttons.size() - 1; i >= 0; i--) {
            Placement p = buttons.get(i);
            if (router.visible(p.button()) && p.hit(x, y)) return p;
        }
        return null;
    }

    private void selectHotbar(int slot) {
        hotbarSelection = slot;
        invalidate();
        Binding key = new Binding(BindingType.KEY, KeyEvent.KEYCODE_1 + slot);
        bindings.press(key, SystemClock.uptimeMillis());
        bindings.release(key, SystemClock.uptimeMillis());
    }

    private void updateStick(int id, Placement p, float x, float y) {
        TouchLayout.Extra extra = p.button().extra();
        if (extra == null || !("stick".equals(extra.mode()) || "dynamic".equals(extra.mode()))) return;
        float[] origin = stickOrigins.get(id);
        float ox = "dynamic".equals(extra.mode()) && origin != null ? origin[0] : p.x();
        float oy = "dynamic".equals(extra.mode()) && origin != null ? origin[1] : p.y();
        float radius = Math.max(1, p.diameter() / 2);
        router.stick(id, (x - ox) / radius, (y - oy) / radius, assist.deadZone, assist.sprint);
    }

    /**
     * While a Minecraft screen is open the controls are hidden. Touches are
     * forwarded as a real press / drag / release sequence so buttons, container
     * slots and item drags all behave like the desktop mouse.
     */
    private boolean handleMenuTouch(MotionEvent event, int action, int index, int id) {
        Handler worker = pollHandler;
        if (worker == null || screenState == 0) return true;
        int generation = inputGeneration;
        if (action == MotionEvent.ACTION_MOVE) {
            int owner = menuTouchPointer;
            int pointerIndex = owner < 0 ? -1 : event.findPointerIndex(owner);
            if (pointerIndex >= 0) {
                submitMove(worker, owner, false, event.getX(pointerIndex), event.getY(pointerIndex));
            }
            return true;
        }

        double x = event.getX(index), y = event.getY(index);
        long time = event.getEventTime();
        long state = screenState;
        float touchSlop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
        InputCoordinates.Viewport viewport = viewport();
        boolean inventory = inventoryOpen;
        final int releasedPreview = renderedSplitCount;
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            renderedSplitCount = 0;
            if (viewport.contains(x, y) && (menuTouchPointer == -1 || inventory)) menuTouchPointer = id;
        } else if (id == menuTouchPointer) {
            menuTouchPointer = -1;
        }
        int cookie;
        if (performanceCapture && (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN)
                && android.os.Trace.isEnabled()) {
            int next = MENU_TRACE_COUNTER.incrementAndGet();
            cookie = next == 0 ? MENU_TRACE_COUNTER.incrementAndGet() : next;
            android.os.Trace.beginAsyncSection("ZCL menu input #" + cookie, cookie);
        } else {
            cookie = 0;
        }
        boolean queued = worker.post(() -> {
            if (generation != inputGeneration) {
                finishMenuTrace(cookie, "cancelled");
                return;
            }
            switch (action) {
                case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    if (!viewport.contains(x, y)) {
                        finishMenuTrace(cookie, "rejected");
                        return;
                    }
                    boolean takeover = menu.pointerId() != -1;
                    if (takeover && !inventory) {
                        finishMenuTrace(cookie, "rejected");
                        return;
                    }
                    if (pendingMenuRelease != null) {
                        worker.removeCallbacks(pendingMenuRelease);
                        pendingMenuRelease.run();
                    }
                    menuState = state;
                    menuTraceCookie = cookie;
                    if (takeover) {
                        // A second finger inside the inventory takes over the drag,
                        // so a resting thumb cannot pin the cursor to its slot.
                        if (!menu.takeover(id, viewport, x, y, time, touchSlop)) {
                            finishMenuTrace(cookie, "rejected");
                        }
                    } else {
                        menu.down(id, viewport, x, y, time, touchSlop);
                    }
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                    if (!menu.fingerLifted(id)) return;
                    Runnable release = () -> {
                        pendingMenuRelease = null;
                        if (generation == inputGeneration) {
                            menuReleaseCount = releasedPreview;
                            menu.up(x, y, true);
                            menuReleaseCount = 0;
                        }
                    };
                    long wait = menu.releaseDelay(time, TouchBindings.MIN_MOUSE_HOLD_MS);
                    if (wait <= 0) release.run();
                    else {
                        pendingMenuRelease = release;
                        worker.postDelayed(release, wait);
                    }
                }
                default -> { }
            }
        });
        if (!queued) finishMenuTrace(cookie, "cancelled");
        return true;
    }

    private static void finishMenuTrace(int cookie, String outcome) {
        if (cookie == 0) return;
        android.os.Trace.endAsyncSection("ZCL menu input #" + cookie, cookie);
        android.os.Trace.beginSection("ZCL menu " + outcome + " #" + cookie);
        android.os.Trace.endSection();
    }

    private InputCoordinates.Viewport viewport() {
        return ((GameActivity) getContext()).viewportFor(this);
    }

    private int hotbarSlot(InputCoordinates.Viewport viewport, double x, double y) {
        int width = screenGeometry.guiWidth();
        int height = screenGeometry.guiHeight();
        if (width <= 0 || height <= 0 || !viewport.contains(x, y)) return -1;
        InputCoordinates.Point point = viewport.normalize(x, y);
        return InputCoordinates.hotbarSlot(
                new InputCoordinates.Point(point.x() * width, point.y() * height), width, height);
    }
}
