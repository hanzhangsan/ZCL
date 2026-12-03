package net.minecraft.client;

public final class Minecraft {
    public static int fps;
    public void renderFrame(boolean updateFps) {
        if (updateFps) fps = 73;
    }
}
