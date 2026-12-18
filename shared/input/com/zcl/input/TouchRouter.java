package com.zcl.input;

import com.zcl.input.TouchLayout.Binding;
import com.zcl.input.TouchLayout.Button;
import com.zcl.input.TouchLayout.Extra;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Pointer ownership and button gestures. All calls and scheduled callbacks use one thread. */
public final class TouchRouter {
    public interface Output {
        void press(Binding key);
        void release(Binding key);
        void later(Runnable task, long delay);
        void remove(Runnable task);
        void changed();
        void pulse(boolean haptic);
        void scroll(int direction);
    }
    private final Output out;
    private final Map<Integer, Contact> contacts = new HashMap<>();
    private final Map<String, Binding[]> toggled = new HashMap<>();
    private final Map<String, String> toggleGroups = new HashMap<>();
    private final Map<String, Tap> taps = new HashMap<>();
    private long lastForward = -1000;
    private static final Binding SPRINT = new Binding(TouchLayout.BindingType.KEY, 113);
    private final Set<String> hidden = new HashSet<>();
    private static final Binding W = new Binding(TouchLayout.BindingType.KEY, 51);
    private static final Binding A = new Binding(TouchLayout.BindingType.KEY, 29);
    private static final Binding S = new Binding(TouchLayout.BindingType.KEY, 47);
    private static final Binding D = new Binding(TouchLayout.BindingType.KEY, 32);
    private static final Binding[] DIRECTIONS = {W, A, S, D, SPRINT};
    private static final class Contact {
        Button button;
        Binding[] held = new Binding[0];
        Runnable timer;
        boolean fired;
        int directions;
        Contact(Button button) { this.button = button; }
    }
    private static final class Tap {
        Runnable task;
        long at;
        Binding key;
        String group;
    }
    public TouchRouter(Output out) { this.out = out; }
    public boolean visible(Button b) {
        Extra e = b.extra();
        return e == null || "group".equals(e.mode()) || !hidden.contains(e.group());
    }
    public boolean looking() {
        for (Contact c : contacts.values()) if (c.button.extra().look() && "normal".equals(mode(c.button))) return true;
        return false;
    }
    public boolean lockedOn(Button button) { return toggled.containsKey(button.id()); }
    public boolean gyroHeld() {
        for (Contact c : contacts.values()) if ("gyro".equals(mode(c.button))) return true;
        return false;
    }
    private static String mode(Button b) {
        return b.extra() == null ? "normal" : b.extra().mode();
    }
    private Binding[] keys(Button b, Binding primary) {
        if (primary == null) return new Binding[0];
        var result = new java.util.ArrayList<Binding>();
        if (b.extra() != null && b.extra().chord() != null)
            for (Binding key : b.extra().chord()) if (key != null && !result.contains(key)) result.add(key);
        if (!result.contains(primary)) result.add(primary);
        return result.toArray(new Binding[0]);
    }
    private void down(Binding[] keys) { for (Binding key : keys) out.press(key); }
    private void up(Binding[] keys) { for (int i = keys.length - 1; i >= 0; i--) out.release(keys[i]); }
    private void tap(Button b, Binding key) {
        Binding[] keys = keys(b, key);
        down(keys);
        up(keys);
    }
    public void begin(int id, Button b, long now) {
        end(id, now, true);
        if (b == null || !visible(b)) return;
        Contact c = new Contact(b);
        contacts.put(id, c);
        Extra e = b.extra();
        out.pulse(e != null && e.haptic());
        String m = mode(b);
        if ("group".equals(m)) {
            String group = e.group();
            if (group != null && !group.isEmpty()) {
                if (!hidden.remove(group)) {
                    hidden.add(group);
                    for (String button : new java.util.ArrayList<>(toggleGroups.keySet())) {
                        if (group.equals(toggleGroups.get(button))) {
                            up(toggled.remove(button));
                            toggleGroups.remove(button);
                        }
                    }
                    for (String button : new java.util.ArrayList<>(taps.keySet())) {
                        if (group.equals(taps.get(button).group)) out.remove(taps.remove(button).task);
                    }
                }
                for (Integer owner : new java.util.ArrayList<>(contacts.keySet())) {
                    Contact other = contacts.get(owner);
                    if (other != c && !visible(other.button)) end(owner, now, true);
                }
                out.changed();
            }
        } else if ("scroll".equals(m)) {
            out.scroll(b.binding() != null && b.binding().code() == 2 ? -1 : 1);
        } else if ("stick".equals(m) || "dynamic".equals(m) || "gyro".equals(m)) {
            out.changed();
        } else if ("toggle".equals(m)) {
            Binding[] previous = toggled.remove(b.id());
            if (previous != null) { up(previous); toggleGroups.remove(b.id()); }
            else {
                Binding[] keys = keys(b, b.binding());
                toggled.put(b.id(), keys);
                toggleGroups.put(b.id(), e.group());
                down(keys);
            }
            out.changed();
        } else if (e != null && (e.hold() != null || e.twice() != null)) {
            if (e.hold() != null) {
                c.timer = () -> {
                    if (contacts.get(id) != c) return;
                    c.fired = true;
                    c.held = keys(b, e.hold());
                    down(c.held);
                    out.changed();
                };
                out.later(c.timer, Math.max(150, e.holdMs()));
            }
        } else {
            c.held = keys(b, b.binding());
            if (W.equals(b.binding())) {
                if (now - lastForward <= 300) {
                    c.held = java.util.Arrays.copyOf(c.held, c.held.length + 1);
                    c.held[c.held.length - 1] = SPRINT;
                    lastForward = -1000;
                } else lastForward = now;
            }
            down(c.held);
        }
        out.changed();
    }
    public void scroll(int id, int direction) {
        Contact c = contacts.get(id);
        if (c != null && "scroll".equals(mode(c.button))) out.scroll(direction);
    }
    /** Direction mask uses W=1 A=2 S=4 D=8. */
    public void stick(int id, float x, float y, float deadZone) {
        stick(id, x, y, deadZone, .88f);
    }
    public void stick(int id, float x, float y, float deadZone, float sprint) {
        Contact c = contacts.get(id);
        if (c == null || !("stick".equals(mode(c.button)) || "dynamic".equals(mode(c.button)))) return;
        double length = Math.hypot(x, y);
        double cutoff = length * .38268343;
        int mask = length < deadZone ? 0 :
                (y < -cutoff ? 1 : 0) | (x < -cutoff ? 2 : 0) | (y > cutoff ? 4 : 0)
                | (x > cutoff ? 8 : 0) | (y <= -sprint ? 16 : 0);
        if (c.directions == mask) return;
        Binding[] dirs = DIRECTIONS;
        for (int i = 0; i < dirs.length; i++) {
            int bit = 1 << i;
            if ((c.directions & bit) != 0 && (mask & bit) == 0) out.release(dirs[i]);
        }
        for (int i = 0; i < dirs.length; i++) {
            int bit = 1 << i;
            if ((c.directions & bit) == 0 && (mask & bit) != 0) out.press(dirs[i]);
        }
        c.directions = mask;
    }
    public void end(int id, long now, boolean cancel) {
        Contact c = contacts.remove(id);
        if (c == null) return;
        if (c.timer != null) out.remove(c.timer);
        if (c.directions != 0) {
            Binding[] dirs = DIRECTIONS;
            for (int i = 0; i < dirs.length; i++) if ((c.directions & (1 << i)) != 0) out.release(dirs[i]);
        }
        up(c.held);
        Extra e = c.button.extra();
        if (!cancel && !c.fired && e != null && (e.hold() != null || e.twice() != null)
                && !Set.of("toggle", "group", "stick", "dynamic", "gyro", "scroll").contains(mode(c.button))) {
            String key = c.button.id();
            Tap previous = taps.remove(key);
            if (previous != null) {
                out.remove(previous.task);
                if (e.twice() != null && now - previous.at <= 300) {
                    tap(c.button, e.twice());
                    out.changed();
                    return;
                }
                tap(c.button, previous.key);
            }
            if (e.twice() == null) tap(c.button, c.button.binding());
            else {
                Tap pending = new Tap();
                pending.at = now;
                pending.key = c.button.binding();
                pending.group = e.group();
                pending.task = () -> {
                    if (taps.remove(key, pending)) tap(c.button, pending.key);
                };
                taps.put(key, pending);
                out.later(pending.task, 300);
            }
        }
        out.changed();
    }
    public void cancel() {
        for (Integer id : new java.util.ArrayList<>(contacts.keySet())) end(id, 0, true);
        toggled.values().forEach(this::up);
        toggled.clear();
        toggleGroups.clear();
        for (Tap tap : taps.values()) out.remove(tap.task);
        taps.clear();
        lastForward = -1000;
        out.changed();
    }
}
