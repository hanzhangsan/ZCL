package com.mojang.blaze3d.platform;

public final class Window {
    public int logical;
    public int framebuffer;
    public int scale;

    public void onResize(int width, int height) { logical = width; }
    public void onFramebufferResize(int width, int height) { framebuffer = width; }
    public void setGuiScale(int scale) { this.scale = scale; }
}
