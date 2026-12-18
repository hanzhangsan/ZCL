package com.zcl.input;

import java.util.ArrayList;
import java.util.List;
import com.zcl.input.InputCoordinates.Point;
import com.zcl.input.InputCoordinates.State;
import com.zcl.input.InputCoordinates.Viewport;
import com.zcl.input.InputCoordinates.Window;

public final class InputRegression {
    private record Event(MenuGesture.Action action, Point point) {}

    public static void main(String[] args) {
        com.zcl.performance.ThermalRegression.main(args);
        geometry();
        hotbar();
        screenRevision();
        menuGestures();
        motionBatches();
        TouchRouterRegression.run();
        stackSplit();
        touchMetadata();
        surfaceStartup();
        boundaryRegression();
        System.out.println("ZCL input regression checks passed");
    }

    private static void touchMetadata() {
        long preview = (12L << 1) | (32456L << 17) | (31789L << 33);
        check(InputCoordinates.touchJeiLeftFrom(preview) == -1, "no JEI layout encoded");
        check(InputCoordinates.touchJeiLeftFrom(InputCoordinates.touchJeiLeft(0)) == 0,
                "zero is an actual edge, not an absent layout");
        long state = preview | InputCoordinates.TOUCH_JEI_VISIBLE | InputCoordinates.TOUCH_SPLIT_INTERRUPTED
                | InputCoordinates.touchJeiLeft(16382);
        check(InputCoordinates.touchJeiLeftFrom(state) == 16382 && ((state >>> 1) & 0xffff) == 12,
                "the JEI edge and preview remain independent");
        long cancelled = state & InputCoordinates.TOUCH_JEI_LAYOUT_MASK;
        check(InputCoordinates.touchJeiLeftFrom(cancelled) == 16382
                && (cancelled & InputCoordinates.TOUCH_JEI_VISIBLE) != 0
                && ((cancelled >>> 1) & 0xffff) == 0
                && (cancelled & InputCoordinates.TOUCH_SPLIT_INTERRUPTED) == 0,
                "screen gesture reset clears only the split");
    }

    private static void stackSplit() {
        check(StackSplit.levels(1).length == 0, "single items never split");
        check(java.util.Arrays.equals(StackSplit.levels(2), new int[]{1}), "two items split once");
        check(java.util.Arrays.equals(StackSplit.levels(7), new int[]{1, 2, 3, 4, 5, 6}), "small stacks skip repeats");
        int[] levels = StackSplit.levels(64);
        check(levels[0] == 4 && levels[14] == 60 && levels.length == 15, "64 advances by four");
        check(StackSplit.preview(levels, StackSplit.START_NANOS - 1) == 0, "no early preview");
        check(StackSplit.preview(levels, StackSplit.START_NANOS) == 4, "first preview");
        check(StackSplit.preview(levels, StackSplit.START_NANOS + StackSplit.STEP_NANOS) == 8, "second preview");
        check(StackSplit.preview(levels, Long.MAX_VALUE) == 60, "final preview stays fixed");
        for (int size = 2; size <= 99; size++) {
            int previous = 0;
            for (int k : StackSplit.levels(size)) {
                check(k > previous && k < size, "levels remain eligible");
                StackSplit.Plan plan = StackSplit.plan(size, k);
                check(plan.firstTake() - plan.putBack() == k, "cursor total");
                check(size - plan.firstTake() + plan.putBack() == size - k, "slot total");
                previous = k;
            }
        }
    }

    private static void motionBatches() {
        MotionBatches queue = new MotionBatches();
        MotionBatches.Batch look = queue.offer(2, true, 5, -2);
        check(queue.offer(2, true, -2, 7) == null, "adjacent look samples share a worker task");
        queue.seal();
        MotionBatches.Batch menu = queue.offer(4, false, 10, 20);
        check(queue.offer(4, false, 70, 80) == null, "menu retains latest owner coordinates");
        queue.seal();
        MotionBatches.Batch afterLift = queue.offer(4, false, 90, 100);
        List<String> submitted = new ArrayList<>();
        List<Runnable> worker = List.of(
                () -> submitted.add("look " + queue.take(look).x() + "," + look.y()),
                () -> submitted.add("down"),
                () -> submitted.add("menu " + queue.take(menu).x() + "," + menu.y()),
                () -> submitted.add("up"),
                () -> submitted.add("next " + queue.take(afterLift).x()));
        worker.forEach(Runnable::run);
        check(submitted.equals(List.of("look 3.0,5.0", "down", "menu 70.0,80.0", "up", "next 90.0")),
                "movement never merges across press or release");
        check(queue.offer(4, false, 100, 110) != null, "idle worker gets a new task");
        MotionBatches.Batch staleLook = queue.offer(2, true, 4, 7);
        queue.seal();
        MotionBatches.Batch staleMenu = queue.offer(8, false, 81, 95);
        queue.cancel();
        check(queue.take(staleLook) == null && queue.take(staleMenu) == null,
                "screen change or background drops sealed and unsealed movement");
        MotionBatches.Batch fresh = queue.offer(8, false, 12, 12);
        check(queue.take(fresh) == fresh, "new gesture proceeds after cancellation");
    }

    private static void surfaceStartup() {
        check(GameSurfacePolicy.ready(true, true, 2400, 1080, 1600, 720, 1600, 720),
                "displayed view and render buffer sizes are independent");
        check(!GameSurfacePolicy.ready(true, false, 1080, 2400, 1600, 720, 1600, 720),
                "portrait does not start the JVM");
        check(!GameSurfacePolicy.ready(false, true, 2400, 1080, 1600, 720, 1600, 720),
                "invalid native surface does not start the JVM");
        check(!GameSurfacePolicy.ready(true, true, 2400, 1080, 2400, 1080, 1600, 720),
                "wait for the requested fixed buffer size");
        check(!GameSurfacePolicy.shouldFallback(true, false, 2_999), "wait for full foreground budget");
        check(GameSurfacePolicy.shouldFallback(true, false, 3_000), "invalid surface falls back at timeout");
        check(!GameSurfacePolicy.shouldFallback(true, true, 3_000), "ready surface is kept");
        GameSurfacePolicy.ForegroundWait wait = new GameSurfacePolicy.ForegroundWait();
        check(wait.start(20) == 3_000, "initial foreground timeout");
        wait.stop(1_020); // Holder became ready.
        check(!wait.waiting(), "valid surface stops its deadline");
        check(wait.start(9_000) == 2_000, "holder lost before SDL start uses remaining budget");
        wait.stop(9_500); // Background.
        check(wait.start(15_000) == 1_500, "background time does not count");
        check(GameSurfacePolicy.shouldFallback(true, false, wait.elapsed(16_500)), "rearmed deadline falls back");
        check(!GameSurfacePolicy.shouldFallback(false, false, 3_000), "texture mode never arms the timeout");
    }

    private static void geometry() {
        Window tablet = new Window(1280, 800, 427, 267, 2560, 1600);
        check(tablet.ready(), "high DPI window should be ready");
        check(!new Window(0, 800, 427, 267, 2560, 1600).ready(), "zero logical size");
        Viewport viewport = new Viewport(60, 30, 2400, 1080);
        Point center = viewport.normalize(1260, 570);
        check(center.equals(new Point(0.5, 0.5)), "offset viewport center");
        check(tablet.logical(center).equals(new Point(640, 400)), "cursor uses logical pixels");
        check(tablet.gui(center).equals(new Point(213.5, 133.5)), "menu uses GUI pixels");
        check(!viewport.contains(59, 30), "outside left edge");
        check(!viewport.contains(2460, 1109), "outside right edge");
        check(!viewport.contains(60, 1110), "outside bottom edge");
        check(tablet.logical(viewport.normalize(10000, 10000)).x() < 1280, "clamp captured drag");
        check(!new Viewport(0, 0, 0, 0).contains(0, 0), "invalid viewport rejects press");

        for (int height : new int[] {720, 900, 1080, 1600}) {
            for (int scale : new int[] {2, 3, 4}) {
                int width = height * 16 / 10;
                Window window = new Window(width / 2, height / 2, (width + scale - 1) / scale,
                        (height + scale - 1) / scale, width, height);
                Point gui = new Point(window.guiWidth() * 0.27, window.guiHeight() * 0.81);
                Point view = viewport.project(window.normalizeGui(gui.x(), gui.y()));
                Point target = window.gui(viewport.normalize(view.x(), view.y()));
                close(target.x(), gui.x(), "same horizontal target across resolutions");
                close(target.y(), gui.y(), "same vertical target across resolutions");
            }
        }
    }

    private static void hotbar() {
        for (int width : new int[] {240, 427, 800}) {
            for (int slot = 0; slot < 9; slot++) {
                check(InputCoordinates.hotbarSlot(new Point(width / 2 - 90 + 20 * slot + 10, 199),
                        width, 200) == slot, "hotbar slot " + slot);
            }
            check(InputCoordinates.hotbarSlot(new Point(width / 2, 177.9), width, 200) == -1,
                    "outside top of hotbar");
            check(InputCoordinates.hotbarSlot(new Point(width / 2 + 90, 198), width, 200) == -1,
                    "outside right edge of hotbar");
        }
    }

    private static void screenRevision() {
        State state = new State(42, true, true, false, 427, 267);
        check(state.equals(State.unpack(state.pack())), "JNI snapshot round trip");
        check(state.pack() != new State(43, true, true, false, 427, 267).pack(), "new screen invalidates old press");
        check(state.pack() != new State(42, true, true, false, 428, 267).pack(), "resize invalidates old press");
        check(new State(42, true, true, false, 0, 267).pack() == 0, "unready GUI snapshot");

        InputRevision tracker = new InputRevision();
        Window window = new Window(1280, 800, 427, 267, 2560, 1600);
        Object a = new Object();
        Object b = new Object();
        check(tracker.update(a, window, 0), "first ready window");
        int first = tracker.value();
        check(!tracker.update(a, window, 0), "unchanged state does not notify");
        check(tracker.update(b, window, 0) && tracker.update(a, window, 0), "A to B to A");
        check(tracker.value() == first + 2, "coalesced notification still invalidates an old press");
        check(tracker.update(a, new Window(1280, 800, 427, 267, 1920, 1200), 0), "framebuffer-only change");
        check(tracker.update(a, window, 1) && tracker.update(a, window, 2), "relative capture change");
    }

    private static void menuGestures() {
        Viewport viewport = new Viewport(20, 10, 100, 100);
        List<Event> events = new ArrayList<>();
        MenuGesture gesture = new MenuGesture((action, point) -> events.add(new Event(action, point)));
        gesture.down(5, viewport, 10, 10, 0, 5);
        check(events.isEmpty(), "outside tap never starts");

        gesture.down(5, viewport, 30, 20, 100, 5);
        gesture.down(7, viewport, 55, 55, 110, 5);
        check(gesture.pointerId() == 5 && events.size() == 1, "second finger cannot steal ownership");
        check(!gesture.fingerLifted(7), "other finger cannot release");
        gesture.move(31, 21);
        check(events.size() == 1, "movement below slop remains a click");
        check(gesture.fingerLifted(5), "origin finger releases");
        check(gesture.releaseDelay(130, 120) == 90, "short click hold");
        gesture.up(31, 21);
        check(events.get(0).point().equals(events.get(1).point()), "click release uses press position");

        gesture.down(5, viewport, 40, 30, 140, 5);
        gesture.move(60, 40);
        check(gesture.releaseDelay(150, 120) == 110, "short drag waits for the final move");
        check(gesture.releaseDelay(300, 120) == 0, "long drag releases immediately");
        check(gesture.fingerLifted(5), "drag release owner");
        gesture.up(65, 40);

        gesture.down(5, viewport, 30, 20, 160, 5);
        check(gesture.fingerLifted(5), "tap can wait for minimum hold");
        gesture.cancel();
        gesture.up(30, 20);
        gesture.move(35, 25);
        check(gesture.pointerId() == -1, "cancel releases ownership");
        check(events.stream().map(Event::action).toList().equals(List.of(
                MenuGesture.Action.DOWN, MenuGesture.Action.UP, MenuGesture.Action.DOWN,
                MenuGesture.Action.DRAG, MenuGesture.Action.UP, MenuGesture.Action.DOWN,
                MenuGesture.Action.CANCEL)), "click, drag and cancel sequence");

        List<Event> takeover = new ArrayList<>();
        MenuGesture handoff = new MenuGesture((action, point) -> takeover.add(new Event(action, point)));
        handoff.down(3, viewport, 30, 20, 0, 5);
        check(!handoff.takeover(3, viewport, 40, 40, 30, 5), "same finger cannot take over");
        check(!handoff.takeover(9, viewport, 5, 5, 30, 5), "outside finger cannot take over");
        check(handoff.takeover(9, viewport, 60, 60, 30, 5), "second finger hands off an active press");
        check(handoff.pointerId() == 9, "new finger owns the gesture");
        check(takeover.stream().map(Event::action).toList().equals(List.of(
                MenuGesture.Action.DOWN, MenuGesture.Action.CANCEL,
                MenuGesture.Action.DOWN)), "handoff cancels the old press before the new one");
    }

    private static void boundaryRegression() {
        for (int width : new int[]{1, 65535}) {
            for (int height : new int[]{1, 65535}) {
                for (int flags = 0; flags < 8; flags++) {
                    State state = new State(123, (flags & 1) != 0, (flags & 2) != 0,
                            (flags & 4) != 0, width, height);
                    check(state.equals(State.unpack(state.pack())), "state boundary round trip");
                }
            }
        }
        check(new State(1, false, false, false, 65536, 1).pack() == 0, "width overflow rejected");
        check(new State(1, false, false, false, 1, 65536).pack() == 0, "height overflow rejected");
        check(InputCoordinates.touchJeiLeftFrom(InputCoordinates.touchJeiLeft(-1)) == -1,
                "missing JEI layout remains absent");
        check(InputCoordinates.touchJeiLeftFrom(InputCoordinates.touchJeiLeft(Integer.MAX_VALUE)) == 16382,
                "JEI edge saturates");
        Viewport viewport = new Viewport(10, 20, 100, 50);
        check(viewport.contains(10, 20), "top left inclusive");
        check(!viewport.contains(110, 20) && !viewport.contains(10, 70), "far edges exclusive");
        Point clamped = viewport.normalize(-100, 999);
        check(clamped.x() == 0 && clamped.y() == Math.nextDown(1.0), "drag clamps into viewport");
        for (int size = 2; size <= 99; size++) {
            for (int count = 1; count < size; count++) {
                StackSplit.Plan plan = StackSplit.plan(size, count);
                check(plan.firstTake() - plan.putBack() == count && plan.putBack() >= 0,
                        "every valid split preserves count");
                check(plan.firstButton() == (count <= size / 2 + size % 2 ? 1 : 0),
                        "split chooses correct initial button");
            }
        }
        for (int count : new int[]{-1, 0, 8, 9}) {
            boolean rejected = false;
            try {
                StackSplit.plan(8, count);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            check(rejected, "invalid split rejected");
        }
    }

    private static void close(double value, double expected, String description) {
        check(Math.abs(value - expected) < 1e-9, description);
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
