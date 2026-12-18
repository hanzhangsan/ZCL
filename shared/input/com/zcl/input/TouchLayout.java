package com.zcl.input;

import java.util.List;

public final class TouchLayout {
    public static final int MAX_BUTTONS = 32;
    public static final int MAX_LABEL = 12;
    public static final float MIN_SIZE = .06f;
    public static final float MAX_SIZE = .30f;
    public static final String INVENTORY = "inventory";
    public static final String BACKPACK = "travelers-backpack";

    private TouchLayout() {}

    public enum BindingType { KEY, MOUSE }
    public enum IconType { BUILTIN, IMAGE, TEXT }

    public record Binding(BindingType type, int code) {}
    public record Icon(IconType type, String value) {}
    public record Extra(String mode, List<Binding> chord, Binding hold, Binding twice, int holdMs,
            boolean look, boolean haptic, float aspect, float hit, float opacity, float pressed,
            float iconScale, String shape, int color, boolean locked, String group) {
        public Extra { chord = List.copyOf(chord); }
        public static Extra defaults(Binding key) {
            return new Extra("normal", List.of(), null, null, 350,
                    key != null && key.type() == BindingType.MOUSE && key.code() != 2, false,
                    1, 1.15f, .78f, 1, 1, "circle", 0, false, "");
        }
    }
    public record Button(String id, Binding binding, Icon icon, float x, float y, float size, Extra extra) {
        public Button(String id, Binding binding, Icon icon, float x, float y, float size) {
            this(id, binding, icon, x, y, size, Extra.defaults(binding));
        }
        public Button withExtra(Extra value) {
            return new Button(id, binding, icon, x, y, size, value);
        }
        public Button move(float x, float y) {
            return new Button(id, binding, icon, x, y, size, extra);
        }
        public Button resize(float size) {
            return new Button(id, binding, icon, x, y, size, extra);
        }
        public Button bind(Binding binding) {
            return new Button(id, binding, icon, x, y, size, extra);
        }
        public Button style(Icon icon) {
            return new Button(id, binding, icon, x, y, size, extra);
        }
    }
    public record Placement(Button button, float x, float y, float diameter) {
        public boolean hit(float x, float y) {
            float dx = x - this.x;
            float dy = y - this.y;
            Extra style = button.extra();
            dx /= style.aspect();
            float r = diameter * .5f * style.hit();
            if (!"circle".equals(style.shape())) return Math.abs(dx) <= r && Math.abs(dy) <= r;
            return dx * dx + dy * dy <= r * r;
        }
    }

    public static Placement softKeyboard(InputCoordinates.Viewport viewport) {
        return project(SOFT_KEYBOARD, viewport);
    }

    private static final Button SOFT_KEYBOARD = new Button(
            "soft-keyboard", null, null, .82f, .07f, .10f);

    public static Placement project(Button button, InputCoordinates.Viewport viewport) {
        float diameter = (float) Math.min(viewport.width(), viewport.height()) * button.size();
        float padding = diameter * .575f;
        float x = (float) viewport.left() + clamp((float) viewport.width() * button.x(),
                padding, (float) viewport.width() - padding);
        float y = (float) viewport.top() + clamp((float) viewport.height() * button.y(),
                padding, (float) viewport.height() - padding);
        return new Placement(button, x, y, diameter);
    }

    public static Placement hit(List<Placement> placements, float x, float y) {
        for (int i = placements.size() - 1; i >= 0; i--) {
            Placement placement = placements.get(i);
            if (placement.hit(x, y)) return placement;
        }
        return null;
    }

    public static float clamp(float value, float minimum, float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    public record DragAlignment(Placement placement, boolean snappedX, boolean snappedY) {}

    public static DragAlignment alignDrag(Placement moving, List<Placement> placements,
            InputCoordinates.Viewport viewport, float x, float y, float threshold,
            boolean snapCanvas, boolean snapButtons) {
        float left = (float) viewport.left();
        float top = (float) viewport.top();
        float width = (float) viewport.width();
        float height = (float) viewport.height();
        float padding = moving.diameter() * .575f;
        float targetX = nearestGuide(moving, placements, x, left + width / 2f,
                left + padding, left + (width - padding), threshold, true, snapCanvas, snapButtons);
        float targetY = nearestGuide(moving, placements, y, top + height / 2f,
                top + padding, top + (height - padding), threshold, false, snapCanvas, snapButtons);
        boolean snappedX = !Float.isNaN(targetX);
        boolean snappedY = !Float.isNaN(targetY);
        Button button = moving.button().move(
                clamp((snappedX ? targetX : x) - left, padding, width - padding) / width,
                clamp((snappedY ? targetY : y) - top, padding, height - padding) / height);
        return new DragAlignment(project(button, viewport), snappedX, snappedY);
    }

    private static float nearestGuide(Placement moving, List<Placement> placements,
            float coordinate, float center, float minimum, float maximum, float threshold,
            boolean horizontal, boolean snapCanvas, boolean snapButtons) {
        float best = Float.NaN;
        float bestDistance = Float.POSITIVE_INFINITY;
        float centerDistance = Math.abs(coordinate - center);
        if (snapCanvas && center >= minimum && center <= maximum && centerDistance <= threshold) {
            best = center;
            bestDistance = centerDistance;
        }
        if (!snapButtons) return best;
        for (int i = 0; i < placements.size(); i++) {
            Placement candidate = placements.get(i);
            if (candidate.button().id().equals(moving.button().id())) continue;
            float target = horizontal ? candidate.x() : candidate.y();
            float distance = Math.abs(coordinate - target);
            // A strict comparison keeps the canvas guide and earlier placements first on ties.
            if (target >= minimum && target <= maximum && distance <= threshold && distance < bestDistance) {
                best = target;
                bestDistance = distance;
            }
        }
        return best;
    }

    /**
     * Size for a control whose bottom-right handle is dragged to a point.
     * The handle sits on the control circle, so the diameter is twice the
     * distance from the centre.
     */
    public static float sizeFromHandle(float centerX, float centerY, float touchX, float touchY,
            float minSide, float minimum, float maximum) {
        float diameter = 2f * (float) Math.hypot(touchX - centerX, touchY - centerY);
        return clamp(diameter / Math.max(1f, minSide), minimum, maximum);
    }
}
