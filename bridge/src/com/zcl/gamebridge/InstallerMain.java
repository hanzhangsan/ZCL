package com.zcl.gamebridge;

import java.io.DataInputStream;
import java.io.FileInputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

public final class InstallerMain {
    private InstallerMain() {}

    public static void main(String[] args) throws Exception {
        try (var input = new DataInputStream(new FileInputStream(args[0]))) {
            int count = input.readInt();
            for (int index = 0; index < count; index++) {
                URL[] classpath = new URL[input.readInt()];
                for (int i = 0; i < classpath.length; i++) classpath[i] = Path.of(input.readUTF()).toUri().toURL();
                String main = input.readUTF();
                String[] arguments = new String[input.readInt()];
                for (int i = 0; i < arguments.length; i++) arguments[i] = input.readUTF();
                Thread thread = Thread.currentThread();
                ClassLoader previous = thread.getContextClassLoader();
                try (var loader = new URLClassLoader(classpath, ClassLoader.getPlatformClassLoader())) {
                    thread.setContextClassLoader(loader);
                    Class.forName(main, true, loader).getMethod("main", String[].class).invoke(null, (Object) arguments);
                } finally {
                    thread.setContextClassLoader(previous);
                }
            }
        }
    }
}
