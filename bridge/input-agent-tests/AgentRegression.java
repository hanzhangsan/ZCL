import com.zcl.agent.InputAgent;
import com.zcl.hooks.InputHooks;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class AgentRegression {
    public static void main(String[] args) throws Exception {
        Path fixtures = Path.of(args[0]);
        check(InputHooks.class.getClassLoader() == null, "callbacks must be bootstrap visible");
        byte[] wrongSignature = Files.readAllBytes(fixtures.resolve("net/minecraft/client/gui/Gui.class"));
        check(new InputAgent().transform(null, null, "org/lwjgl/sdl/SDLMouse", null, null, wrongSignature) == null,
                "must skip unknown signature");
        URL[] classes = { fixtures.toUri().toURL() };
        try (URLClassLoader first = new URLClassLoader(classes, null);
             URLClassLoader second = new URLClassLoader(classes, null)) {
            verify(first);
            verify(second);
        }
        check(InputHooks.installed() == 15, "all four transform groups ready");
        if (args.length >= 3) {
            Path client = Path.of(args[1]);
            Path lwjgl = Path.of(args[2]);
            verifyActual(client, lwjgl, client);
            for (int i = 3; i < args.length; i++) verifyActual(client, lwjgl, Path.of(args[i]));
        }
        System.out.println("ZCL startup agent and bootstrap callback regression passed");
    }

    private static void verify(ClassLoader loader) throws Exception {
        List<Object> result = new ArrayList<>();
        InputHooks.connect((code, subject) -> {
            try {
                switch (code) {
                    case 1 -> {
                        if (subject.getClass().getName().endsWith(".Gui")) {
                            result.add(subject.getClass().getMethod("screen").invoke(subject));
                        } else {
                            Class<?> window = subject.getClass();
                            result.add(List.of(window.getField("logical").getInt(subject),
                                    window.getField("framebuffer").getInt(subject),
                                    window.getField("scale").getInt(subject)));
                        }
                    }
                    case 2 -> result.add(subject.getClass().getField("fps").getInt(null));
                    case InputHooks.FRAME_END -> result.add("frame");
                    default -> result.add("capture " + code);
                }
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        });
        Class<?> gui = loader.loadClass("net.minecraft.client.gui.Gui");
        Class<?> screen = loader.loadClass("net.minecraft.client.gui.screens.Screen");
        Object instance = gui.getConstructor().newInstance();
        var setScreen = gui.getMethod("setScreen", screen);
        Object a = screen.getConstructor().newInstance();
        Object b = screen.getConstructor().newInstance();
        setScreen.invoke(instance, a);
        setScreen.invoke(instance, b);
        setScreen.invoke(instance, a);
        Class<?> window = loader.loadClass("com.mojang.blaze3d.platform.Window");
        Object view = window.getConstructor().newInstance();
        window.getMethod("onResize", int.class, int.class).invoke(view, 1200, 720);
        window.getMethod("onFramebufferResize", int.class, int.class).invoke(view, 1800, 1200);
        window.getMethod("setGuiScale", int.class).invoke(view, 3);
        Class<?> sdl = loader.loadClass("org.lwjgl.sdl.SDLMouse");
        var relative = sdl.getMethod("SDL_SetWindowRelativeMouseMode", long.class, boolean.class);
        check(!(boolean) relative.invoke(null, 0L, true), "failed SDL result is preserved");
        check((boolean) relative.invoke(null, 1L, true), "successful SDL result is preserved");
        relative.invoke(null, 1L, false);
        Class<?> game = loader.loadClass("net.minecraft.client.Minecraft");
        Object minecraft = game.getConstructor().newInstance();
        var render = game.getMethod("renderFrame", boolean.class);
        render.invoke(minecraft, false);
        render.invoke(minecraft, false);
        render.invoke(minecraft, true);
        render.invoke(minecraft, false);
        check(result.equals(List.of(a, b, a, List.of(1200, 0, 0), List.of(1200, 1800, 0),
                List.of(1200, 1800, 3), "capture 4", "capture 3", "frame", "frame", 73, "frame", "frame")), result.toString());
    }

    private static void verifyActual(Path client, Path lwjgl, Path patched) throws Exception {
        List<URL> classpath = new ArrayList<>();
        if (!client.equals(patched)) classpath.add(patched.toUri().toURL());
        classpath.add(client.toUri().toURL());
        try (var libraries = Files.walk(client.getParent().resolve("libraries"))) {
            for (Path jar : libraries.filter(p -> p.toString().endsWith(".jar")).toList()) {
                classpath.add(jar.toUri().toURL());
            }
        }
        try (var loader = new URLClassLoader(classpath.toArray(URL[]::new), ClassLoader.getSystemClassLoader());
             var game = new java.util.jar.JarFile(client.toFile());
             var overlay = new java.util.jar.JarFile(patched.toFile());
             var sdl = new java.util.jar.JarFile(lwjgl.toFile())) {
            for (String name : List.of("net/minecraft/client/Minecraft", "net/minecraft/client/gui/Gui",
                    "com/mojang/blaze3d/platform/Window", "org/lwjgl/sdl/SDLMouse")) {
                String entry = name + ".class";
                var jar = name.startsWith("org/") ? sdl : overlay.getJarEntry(entry) == null ? game : overlay;
                try (var stream = jar.getInputStream(jar.getJarEntry(entry))) {
                    check(new InputAgent().transform(null, loader, name, null, null, stream.readAllBytes()) != null, name);
                }
            }
            System.out.println("ZCL actual hook signatures verified: " + patched.getFileName());
        }
    }

    private static void check(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
    }
}
