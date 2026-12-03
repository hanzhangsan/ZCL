package com.zcl.input;

import com.zcl.input.InputCoordinates.Viewport;
import com.zcl.input.TouchLayout.Binding;
import com.zcl.input.TouchLayout.BindingType;
import com.zcl.input.TouchLayout.Button;
import com.zcl.input.TouchLayout.Icon;
import com.zcl.input.TouchLayout.IconType;

import java.util.ArrayList;
import java.util.List;

public final class TouchLayoutRegression {
    private static final Binding KEY = new Binding(BindingType.KEY, 30);
    private static final Binding MIDDLE = new Binding(BindingType.MOUSE, 2);

    public static void main(String[] args) {
        geometry();
        axisSnapping();
        holds();
        System.out.println("Touch layout geometry and binding regression passed");
    }

    private static void geometry() {
        Icon text = new Icon(IconType.TEXT, "自定义");
        Button small = new Button("bottom", KEY, text, .5f, .5f, .1f);
        Button top = new Button("top", KEY, text, .5f, .5f, .2f);
        Viewport hd = new Viewport(70, 24, 1280, 720);
        var a = TouchLayout.project(small, hd);
        var b = TouchLayout.project(top, hd);
        check(a.x() == 710 && a.y() == 384 && a.diameter() == 72, "offset projection");
        check(TouchLayout.hit(List.of(a, b), 710, 384) == b, "most recent/top button wins");
        check(TouchLayout.hit(List.of(a, b), 20, 384) == null, "outside buttons");
        var highDpi = TouchLayout.project(small, new Viewport(140, 48, 2560, 1440));
        check(a.x() * 2 == highDpi.x() && a.diameter() * 2 == highDpi.diameter(), "density scales uniformly");
        var edge = TouchLayout.project(top.move(0, 1), new Viewport(12, 50, 1200, 800));
        near(12 + 160 * .575f, edge.x());
        near(850 - 160 * .575f, edge.y());
        check(!edge.hit(11, edge.y()), "hit box remains within the viewport");
        check(TouchLayout.softKeyboard(hd).hit(1120, 75), "soft keyboard follows viewport");
        near(.2f, TouchLayout.sizeFromHandle(100, 100, 180, 100, 800, .06f, .3f));
        check(TouchLayout.sizeFromHandle(100, 100, 100, 100, 800, .06f, .3f) == .06f,
                "handle resize clamps the minimum");
        check(TouchLayout.sizeFromHandle(100, 100, 500, 100, 800, .06f, .3f) == .3f,
                "handle resize clamps the maximum");
    }

    private static void axisSnapping() {
        Viewport viewport = new Viewport(10, 20, 1000, 800);
        Button button = new Button("moving", KEY, new Icon(IconType.TEXT, "M"), .4f, .4f, .25f);
        var moving = TouchLayout.project(button, viewport);
        var vertical = TouchLayout.project(new Button("vertical", KEY, button.icon(), .25f, .2f, .1f), viewport);
        var horizontal = TouchLayout.project(new Button("horizontal", KEY, button.icon(), .7f, .75f, .1f), viewport);
        var placements = List.of(moving, vertical, horizontal);

        var both = TouchLayout.alignDrag(moving, placements, viewport, 272, 626, 12, false, true);
        check(both.snappedX() && both.snappedY(), "axes can snap to different buttons, including at the threshold");
        near(vertical.x(), both.placement().x());
        near(horizontal.y(), both.placement().y());
        var projectedAgain = TouchLayout.project(both.placement().button(), viewport);
        near(vertical.x(), projectedAgain.x());
        near(horizontal.y(), projectedAgain.y());

        var single = TouchLayout.alignDrag(moving, placements, viewport, 272, 633, 12, false, true);
        check(single.snappedX() && !single.snappedY(), "outside the threshold on one axis");
        near(633, single.placement().y());

        var canvas = TouchLayout.alignDrag(moving, placements, viewport, 505, 427, 12, true, false);
        check(canvas.snappedX() && canvas.snappedY(), "canvas-only snapping");
        near(510, canvas.placement().x());
        near(420, canvas.placement().y());

        var choice = new TouchLayout.Placement(vertical.button(), 500, 200, 80);
        var second = new TouchLayout.Placement(horizontal.button(), 510, 200, 80);
        var canvasTie = TouchLayout.alignDrag(moving, List.of(choice), viewport, 505, 300, 12, true, true);
        near(510, canvasTie.placement().x());
        var layoutTie = TouchLayout.alignDrag(moving, List.of(choice, second), viewport, 505, 300, 12, false, true);
        near(500, layoutTie.placement().x());
        var nearest = TouchLayout.alignDrag(moving, List.of(choice), viewport, 503, 300, 12, true, true);
        near(500, nearest.placement().x());

        var self = TouchLayout.alignDrag(moving, List.of(moving), viewport, moving.x() + 2, moving.y(), 12, false, true);
        check(!self.snappedX() && !self.snappedY(), "do not snap to the dragged button");
        var edge = TouchLayout.project(vertical.button().move(0, 0), viewport);
        var outside = TouchLayout.alignDrag(moving, List.of(edge), viewport, edge.x(), edge.y(), 12, false, true);
        check(!outside.snappedX() && !outside.snappedY(), "skip targets outside the dragged button's bounds");
        near(10 + moving.diameter() * .575f, outside.placement().x());
        near(20 + moving.diameter() * .575f, outside.placement().y());
        var disabled = TouchLayout.alignDrag(moving, placements, viewport, 264, 622, 12, false, false);
        check(!disabled.snappedX() && !disabled.snappedY(), "both settings disabled");
        near(264, disabled.placement().x());
        near(622, disabled.placement().y());
    }

    private static void holds() {
        class Output implements TouchBindings.Output {
            final List<String> events = new ArrayList<>();
            final List<Runnable> pending = new ArrayList<>();
            long delay;
            @Override public void send(Binding binding, boolean down) {
                events.add(binding.type() + " " + binding.code() + " " + down);
            }
            @Override public void schedule(Runnable action, long delayMs) {
                pending.add(action);
                delay = delayMs;
            }
            @Override public void remove(Runnable action) { pending.remove(action); }
        }
        Output output = new Output();
        TouchBindings bindings = new TouchBindings(output);
        bindings.press(KEY, 10);
        bindings.press(new Binding(BindingType.KEY, 30), 30);
        bindings.release(KEY, 50);
        check(output.events.equals(List.of("KEY 30 true")), "another pointer holds the same keyboard key");
        bindings.release(KEY, 60);
        check(output.events.equals(List.of("KEY 30 true", "KEY 30 false")), "last pointer releases key");
        output.events.clear();

        bindings.press(MIDDLE, 80);
        bindings.press(MIDDLE, 120);
        bindings.release(MIDDLE, 130);
        check(output.pending.isEmpty(), "another pointer still holds mouse button");
        bindings.release(MIDDLE, 140);
        check(output.delay == 60 && output.events.equals(List.of("MOUSE 2 true")), "short hold measured from first pointer");
        Runnable canceled = output.pending.get(0);
        bindings.press(KEY, 150);
        bindings.cancel();
        check(output.events.size() == 4 && output.events.contains("MOUSE 2 false")
                && output.events.contains("KEY 30 false") && output.pending.isEmpty(), "cancel releases held and delayed inputs");
        canceled.run();
        check(output.events.size() == 4, "stale callbacks cannot release again");
        output.events.clear();

        bindings.press(MIDDLE, 200);
        bindings.release(MIDDLE, 205);
        Runnable first = output.pending.get(0);
        bindings.press(MIDDLE, 210);
        first.run();
        check(output.events.equals(List.of("MOUSE 2 true", "MOUSE 2 false", "MOUSE 2 true")), "fast retry cannot release the new hold");
        bindings.release(MIDDLE, 400);
        check(output.events.get(output.events.size() - 1).equals("MOUSE 2 false"), "long hold releases immediately");
    }

    private static void near(float expected, float actual) {
        check(Math.abs(expected - actual) < .001, expected + " != " + actual);
    }

    private static void check(boolean result, String description) {
        if (!result) throw new AssertionError(description);
    }
}
