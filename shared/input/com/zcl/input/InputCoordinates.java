package com.zcl.input;

/** Coordinate spaces used by the Android overlay and the Minecraft JVM. */
public final class InputCoordinates {
    private InputCoordinates() {}

    /** Touch DOWN carrying the local JEI Uses selection (ordinary DOWN is Recipes). */
    public static final int MENU_DOWN_USES = 6;
    public static final int MENU_DOWN_RIGHT = 7;
    public static final int MENU_DOWN_SHIFT = 8;
    public static final int MENU_DOWN_HOLD_RIGHT = 9;
    public static final int MENU_ACTION_MASK = 0xff;
    public static final int MENU_PREVIEW_SHIFT = 8;

    public static final long TOUCH_JEI_VISIBLE = 1L;
    public static final long TOUCH_SPLIT_INTERRUPTED = 1L << 49;
    private static final int TOUCH_JEI_LEFT_SHIFT = 50;
    private static final int TOUCH_JEI_LEFT_MAX = 0x3fff;
    public static final long TOUCH_JEI_LAYOUT_MASK = TOUCH_JEI_VISIBLE | (-1L << TOUCH_JEI_LEFT_SHIFT);

    /** Zero is reserved for an unavailable JEI layout; an actual left edge of zero is valid. */
    public static long touchJeiLeft(int guiLeft) {
        return guiLeft < 0 ? 0 : (Math.min(guiLeft, TOUCH_JEI_LEFT_MAX - 1) + 1L) << TOUCH_JEI_LEFT_SHIFT;
    }

    public static int touchJeiLeftFrom(long meta) {
        return (int) (meta >>> TOUCH_JEI_LEFT_SHIFT) - 1;
    }

    public record Point(double x, double y) {}

    public record Viewport(double left, double top, double width, double height) {
        public boolean contains(double x, double y) {
            return width > 0 && height > 0
                    && x >= left && x < left + width && y >= top && y < top + height;
        }

        public Point normalize(double x, double y) {
            return new Point(unit((x - left) / width), unit((y - top) / height));
        }

        public Point project(Point point) {
            return new Point(left + point.x * width, top + point.y * height);
        }
    }

    public record Window(int logicalWidth, int logicalHeight, int guiWidth, int guiHeight,
                         int framebufferWidth, int framebufferHeight) {
        public boolean ready() {
            return logicalWidth > 0 && logicalHeight > 0 && guiWidth > 0 && guiHeight > 0
                    && framebufferWidth > 0 && framebufferHeight > 0;
        }

        public Point logical(Point point) {
            return new Point(point.x * logicalWidth, point.y * logicalHeight);
        }

        public Point gui(Point point) {
            return new Point(point.x * guiWidth, point.y * guiHeight);
        }

        public Point normalizeGui(double x, double y) {
            return new Point(unit(x / guiWidth), unit(y / guiHeight));
        }
    }

    public record State(int revision, boolean screenOpen, boolean inventoryOpen,
                        boolean textOpen, int guiWidth, int guiHeight) {
        public long pack() {
            if (guiWidth <= 0 || guiHeight <= 0 || guiWidth > 0xffff || guiHeight > 0xffff) return 0;
            return ((long) (revision & 0x1fffffff) << 35)
                    | (screenOpen ? 1L << 34 : 0)
                    | (inventoryOpen ? 1L << 33 : 0)
                    | (textOpen ? 1L << 32 : 0)
                    | ((long) guiWidth << 16) | guiHeight;
        }

        public static State unpack(long packed) {
            return new State((int) (packed >>> 35), (packed & (1L << 34)) != 0,
                    (packed & (1L << 33)) != 0, (packed & (1L << 32)) != 0,
                    (int) ((packed >>> 16) & 0xffff), (int) (packed & 0xffff));
        }
    }

    public static int hotbarSlot(Point gui, int width, int height) {
        double x = gui.x - (width / 2 - 91);
        double y = gui.y - (height - 22);
        return x >= 1 && x < 181 && y >= 0 && y < 22 ? (int) ((x - 1) / 20) : -1;
    }

    private static double unit(double coordinate) {
        return Math.max(0, Math.min(Math.nextDown(1.0), coordinate));
    }
}
