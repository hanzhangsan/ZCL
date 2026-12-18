package com.zcl.input;

import java.util.ArrayList;
import java.util.List;
import com.zcl.input.TouchLayout.Binding;
import com.zcl.input.TouchLayout.BindingType;
import com.zcl.input.TouchLayout.Button;
import com.zcl.input.TouchLayout.Extra;

public final class TouchRouterRegression {
    private static final Binding W = new Binding(BindingType.KEY, 51);
    private static final Binding SHIFT = new Binding(BindingType.KEY, 59);
    private static Button button(String id, Binding key, String mode, List<Binding> chord, Binding hold, Binding twice, String group) {
        return new Button(id, key, null, .5f, .5f, .1f).withExtra(
                new Extra(mode, chord, hold, twice, 500, false, false, 1, 1, 1, 1, 1, "circle", 0, false, group));
    }
    private static final class Sink implements TouchRouter.Output {
        final List<String> events = new ArrayList<>();
        final List<Runnable> timers = new ArrayList<>();
        public void press(Binding b) { events.add("+" + b.code()); }
        public void release(Binding b) { events.add("-" + b.code()); }
        public void later(Runnable r, long delay) { timers.add(r); }
        public void remove(Runnable r) { timers.remove(r); }
        public void changed() {}
        public void pulse(boolean haptic) {}
        public void scroll(int direction) { events.add("scroll" + direction); }
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    public static void run() {
        Sink sink = new Sink();
        TouchRouter router = new TouchRouter(sink);
        Button normal = button("w", W, "normal", List.of(SHIFT), null, null, "");
        router.begin(1, normal, 1000);
        router.end(1, 1050, false);
        check(sink.events.equals(List.of("+59", "+51", "-51", "-59")), "chord ordering");
        sink.events.clear();
        router.begin(2, normal, 1200);
        router.cancel();
        check(sink.events.contains("+113") && sink.events.contains("-113"), "double forward sprint released");
        sink.events.clear();
        Button stick = button("stick", W, "stick", List.of(), null, null, "");
        router.begin(3, stick, 2000);
        router.stick(3, -.8f, -.8f, .15f);
        router.end(3, 2100, true);
        check(sink.events.contains("+51") && sink.events.contains("+29")
                && sink.events.contains("-51") && sink.events.contains("-29"), "stick diagonal and cancel");
        sink.events.clear();
        Button toggle = button("toggle", SHIFT, "toggle", List.of(), null, null, "");
        router.begin(4, toggle, 3000);
        router.end(4, 3010, false);
        router.begin(5, toggle, 3100);
        router.end(5, 3110, false);
        check(sink.events.equals(List.of("+59", "-59")), "toggle retains until next press");
        sink.events.clear();
        Button hold = button("hold", W, "normal", List.of(), SHIFT, null, "");
        router.begin(7, hold, 3500);
        sink.timers.remove(0).run();
        router.end(7, 4100, false);
        check(sink.events.equals(List.of("+59", "-59")), "hold fires alternate");
        sink.events.clear();
        Button twice = button("twice", W, "normal", List.of(), null, SHIFT, "");
        router.begin(8, twice, 5000);
        router.end(8, 5010, false);
        router.begin(9, twice, 5100);
        router.end(9, 5110, false);
        check(sink.events.equals(List.of("+59", "-59")), "double tap fires alternate");
        Button group = button("group", null, "group", List.of(), null, null, "a");
        Button member = button("member", W, "normal", List.of(), null, null, "a");
        router.begin(6, group, 4000);
        check(router.visible(group) && !router.visible(member), "group switch remains visible");
        router.cancel();
        sink.events.clear();
        for (int i = 0; i < 5; i++) router.begin(i, button("p" + i, new Binding(BindingType.KEY, 30+i), "normal", List.of(), null, null, ""), 7000);
        router.end(2, 7020, false);
        check(sink.events.size() == 6 && sink.events.get(5).equals("-32"), "independent five-finger release");
        router.cancel();
        check(sink.events.size() == 10, "all owners released on cancel");
        sink.events.clear();
        router.begin(7, stick, 8000);
        router.stick(7, 0, -.9f, .1f, .8f);
        router.stick(7, 0, -.2f, .1f, .8f);
        router.end(7, 8100, false);
        check(sink.events.equals(List.of("+51", "+113", "-113", "-51")), "stick sprint threshold and inner zone");
    }
}
