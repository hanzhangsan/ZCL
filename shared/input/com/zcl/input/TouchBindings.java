package com.zcl.input;

import java.util.HashMap;
import java.util.Map;

/** Owns virtual holds by binding, so different buttons and fingers can share a key. */
public final class TouchBindings {
    public interface Output {
        void send(TouchLayout.Binding binding, boolean down);
        void schedule(Runnable action, long delayMs);
        void remove(Runnable action);
    }

    public static final long MIN_MOUSE_HOLD_MS = 120;
    private final Output output;
    private final Map<TouchLayout.Binding, Hold> holds = new HashMap<>();

    private static final class Hold {
        int count = 1;
        final long startedAt;
        Runnable pending;
        Hold(long startedAt) { this.startedAt = startedAt; }
    }

    public TouchBindings(Output output) { this.output = output; }

    public void press(TouchLayout.Binding binding, long now) {
        Hold hold = holds.get(binding);
        if (hold != null && hold.pending == null) {
            hold.count++;
            return;
        }
        if (hold != null) {
            output.remove(hold.pending);
            finish(binding);
        }
        holds.put(binding, new Hold(now));
        output.send(binding, true);
    }

    public void release(TouchLayout.Binding binding, long now) {
        Hold hold = holds.get(binding);
        if (hold == null || hold.count == 0 || --hold.count != 0) return;
        long delay = binding.type() == TouchLayout.BindingType.MOUSE
                ? MIN_MOUSE_HOLD_MS - (now - hold.startedAt) : 0;
        if (delay <= 0) {
            finish(binding);
            return;
        }
        hold.pending = () -> {
            if (holds.get(binding) == hold && hold.count == 0) finish(binding);
        };
        output.schedule(hold.pending, delay);
    }

    public void cancel() {
        holds.forEach((binding, hold) -> {
            if (hold.pending != null) output.remove(hold.pending);
            output.send(binding, false);
        });
        holds.clear();
    }

    private void finish(TouchLayout.Binding binding) {
        holds.remove(binding);
        output.send(binding, false);
    }
}
