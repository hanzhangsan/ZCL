package com.zcl.input;

/** The game executor advances this revision even if Android merges notifications. */
public final class InputRevision {
    private Object screen;
    private InputCoordinates.Window window;
    private int capture;
    private int revision;

    public boolean update(Object nextScreen, InputCoordinates.Window nextWindow, int nextCapture) {
        if (screen == nextScreen && nextWindow.equals(window) && capture == nextCapture) return false;
        screen = nextScreen;
        window = nextWindow;
        capture = nextCapture;
        revision = (revision + 1) & 0x1fffffff;
        return true;
    }

    public int value() { return revision; }

    public boolean matches(Object expectedScreen, InputCoordinates.Window expectedWindow) {
        return screen == expectedScreen && expectedWindow.equals(window);
    }
}
