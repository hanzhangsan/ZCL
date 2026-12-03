package org.lwjgl.sdl;

public final class SDLMouse {
    public static boolean SDL_SetWindowRelativeMouseMode(long window, boolean enabled) {
        return window != 0;
    }
}
