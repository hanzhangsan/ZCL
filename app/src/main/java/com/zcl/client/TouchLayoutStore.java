package com.zcl.client;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.AtomicFile;
import android.util.Base64;
import android.util.Log;
import android.view.KeyEvent;

import com.zcl.input.TouchLayout;
import com.zcl.input.TouchLayout.Binding;
import com.zcl.input.TouchLayout.BindingType;
import com.zcl.input.TouchLayout.Button;
import com.zcl.input.TouchLayout.Icon;
import com.zcl.input.TouchLayout.IconType;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class TouchLayoutStore {
    private static final String FILENAME = InstanceStoreKt.TOUCH_LAYOUT_FILE;
    private static final int MAX_SOURCE = 8 * 1024 * 1024;
    private static final int MAX_SNAPSHOT = 12 * 1024 * 1024;
    private static final int ICON_EDGE = 256;
    private static final int MAX_ICON = 280 * 1024;
    private static final int VERSION = 1;
    public static final List<String> BUILTINS = List.of(
            "btn_forward", "btn_backward", "btn_left", "btn_right", "btn_jump", "btn_sneak",
            "btn_left_click", "btn_right_click", "btn_chat", "btn_bag_close", "btn_bag_open",
            "btn_travelers_backpack", "btn_keyboard");
    public record Key(int code, String label) {
        public boolean matches(String query) {
            String term = query.trim().toLowerCase(Locale.ROOT);
            return label.toLowerCase(Locale.ROOT).contains(term)
                    || KeyEvent.keyCodeToString(code).toLowerCase(Locale.ROOT).contains(term);
        }
    }
    public static final List<Key> KEYS = createKeys();
    private static final Set<Integer> KEY_CODES = keyCodes();

    private static final List<Button> DEFAULTS = createDefaults();

    private TouchLayoutStore() {}

    public static List<Button> defaults() { return DEFAULTS; }

    private static List<Button> createDefaults() {
        float movementOffset = .16f * 9 / 16;
        return List.of(
                mouse("attack", 1, "btn_left_click", .86f, .52f),
                mouse("use", 3, "btn_right_click", .93f, .58f),
                key("jump", KeyEvent.KEYCODE_SPACE, "btn_jump", .93f, .80f, .12f),
                key("sneak", KeyEvent.KEYCODE_SHIFT_LEFT, "btn_sneak", .855f, .80f, .10f),
                key(TouchLayout.INVENTORY, KeyEvent.KEYCODE_E, "btn_bag_close", .78f, .93f, .10f),
                key("chat", KeyEvent.KEYCODE_T, "btn_chat", .96f, .07f, .10f),
                key(TouchLayout.BACKPACK, KeyEvent.KEYCODE_B, "btn_travelers_backpack", .89f, .07f, .10f),
                key("forward", KeyEvent.KEYCODE_W, "btn_forward", .17f, .60f, .14f),
                key("backward", KeyEvent.KEYCODE_S, "btn_backward", .17f, .92f, .14f),
                key("left", KeyEvent.KEYCODE_A, "btn_left", .17f - movementOffset, .76f, .14f),
                key("right", KeyEvent.KEYCODE_D, "btn_right", .17f + movementOffset, .76f, .14f));
    }

    public static boolean needsBackpackMod(Button button) {
        return TouchLayout.BACKPACK.equals(button.id()) && button.equals(defaults().get(6));
    }

    private static Button key(String id, int code, String icon, float x, float y, float size) {
        return new Button(id, new Binding(BindingType.KEY, code), new Icon(IconType.BUILTIN, icon), x, y, size);
    }

    private static Button mouse(String id, int code, String icon, float x, float y) {
        return new Button(id, new Binding(BindingType.MOUSE, code), new Icon(IconType.BUILTIN, icon), x, y, .10f);
    }

    public static List<Button> resolve(File global, File instance) {
        List<Button> buttons = read(instance);
        if (buttons == null) buttons = read(global);
        return buttons == null ? defaults() : buttons;
    }

    public static List<Button> read(File directory) {
        if (directory == null) return null;
        File snapshot = layoutFile(directory).getBaseFile();
        if (!snapshot.isFile()) return null;
        // AtomicFile's openRead can discard a pending .new file. The game process
        // only needs the last complete snapshot while the launcher saves a new one.
        try (InputStream input = new FileInputStream(snapshot)) {
            JSONObject root = new JSONObject(new String(readBounded(input, MAX_SNAPSHOT), StandardCharsets.UTF_8));
            if (root.getInt("version") != VERSION) throw new IOException("未知布局版本");
            JSONArray array = root.getJSONArray("buttons");
            if (array.length() > TouchLayout.MAX_BUTTONS) throw new IOException("按钮数量超出上限");
            ArrayList<Button> buttons = new ArrayList<>(array.length());
            Set<String> ids = new HashSet<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject entry = array.getJSONObject(i);
                Button button = new Button(entry.getString("id"),
                        new Binding(BindingType.valueOf(entry.getString("binding")), entry.getInt("code")),
                        new Icon(IconType.valueOf(entry.getString("icon")), entry.getString("value")),
                        (float) entry.getDouble("x"), (float) entry.getDouble("y"), (float) entry.getDouble("size"));
                validate(button, ids);
                buttons.add(button);
            }
            return List.copyOf(buttons);
        } catch (IOException | JSONException | IllegalArgumentException invalid) {
            Log.w("ZCLTouchLayout", "Ignoring invalid touch layout in " + directory, invalid);
            return null;
        }
    }

    public static void save(File directory, List<Button> buttons) throws IOException {
        if (buttons.size() > TouchLayout.MAX_BUTTONS) throw new IOException("按钮数量超出上限");
        byte[] data;
        try {
            JSONArray array = new JSONArray();
            Set<String> ids = new HashSet<>();
            for (Button button : buttons) {
                validate(button, ids);
                array.put(new JSONObject()
                        .put("id", button.id()).put("binding", button.binding().type().name())
                        .put("code", button.binding().code()).put("icon", button.icon().type().name())
                        .put("value", button.icon().value()).put("x", button.x()).put("y", button.y())
                        .put("size", button.size()));
            }
            data = new JSONObject().put("version", VERSION).put("buttons", array).toString()
                    .getBytes(StandardCharsets.UTF_8);
        } catch (JSONException | IllegalArgumentException invalid) {
            throw new IOException("布局数据无效", invalid);
        }
        if (data.length > MAX_SNAPSHOT) throw new IOException("布局文件过大");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建布局目录");
        AtomicFile file = layoutFile(directory);
        FileOutputStream output = file.startWrite();
        try {
            output.write(data);
            output.getFD().sync();
            file.finishWrite(output);
        } catch (IOException | RuntimeException error) {
            file.failWrite(output);
            throw error;
        }
    }

    public static void remove(File directory) throws IOException {
        AtomicFile file = layoutFile(directory);
        file.delete();
        if (file.getBaseFile().exists() || new File(directory, FILENAME + ".bak").exists()) {
            throw new IOException("无法移除实例布局");
        }
    }

    public static Icon importImage(ContentResolver resolver, Uri uri) throws IOException {
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) throw new IOException("无法读取图片");
            return normalizeImage(readBounded(input, MAX_SOURCE));
        }
    }

    static Icon normalizeImage(byte[] data) throws IOException {
        if (data.length > MAX_SOURCE) throw new IOException("图片不能超过 8 MiB");
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (options.outWidth <= 0 || options.outHeight <= 0 || options.outMimeType == null
                || !Set.of("image/png", "image/jpeg", "image/webp").contains(options.outMimeType)) {
            throw new IOException("请选择 PNG、JPEG 或 WebP 图片");
        }
        int max = Math.max(options.outWidth, options.outHeight);
        options.inSampleSize = Math.max(1, Integer.highestOneBit(max / ICON_EDGE));
        options.inJustDecodeBounds = false;
        Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (bitmap == null) throw new IOException("图片无法解码");
        Bitmap scaled = bitmap;
        try {
            int edge = Math.max(bitmap.getWidth(), bitmap.getHeight());
            if (edge > ICON_EDGE) {
                float scale = (float) ICON_EDGE / edge;
                scaled = Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(bitmap.getWidth() * scale)),
                        Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, output) || output.size() > MAX_ICON) {
                throw new IOException("无法保存图片");
            }
            return new Icon(IconType.IMAGE, Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP));
        } finally {
            if (scaled != bitmap) scaled.recycle();
            bitmap.recycle();
        }
    }

    public static Bitmap decodeIcon(Icon icon) {
        if (icon.type() != IconType.IMAGE) return null;
        try {
            byte[] bytes = checkedIconBytes(icon.value());
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (IOException | IllegalArgumentException invalid) {
            return null;
        }
    }

    public static String bindingLabel(Binding binding) {
        if (binding.type() == BindingType.MOUSE) {
            return switch (binding.code()) {
                case 1 -> "鼠标左键";
                case 2 -> "鼠标中键";
                default -> "鼠标右键";
            };
        }
        for (Key key : KEYS) if (key.code() == binding.code()) return key.label();
        return KeyEvent.keyCodeToString(binding.code());
    }

    private static void validate(Button button, Set<String> ids) throws IOException {
        if (!button.id().matches("[a-zA-Z0-9_-]{1,64}") || !ids.add(button.id())
                || !inRange(button.x(), 0, 1) || !inRange(button.y(), 0, 1)
                || !inRange(button.size(), TouchLayout.MIN_SIZE, TouchLayout.MAX_SIZE)) {
            throw new IOException("按钮位置或标识无效");
        }
        Binding binding = button.binding();
        if (binding.type() == BindingType.KEY ? !KEY_CODES.contains(binding.code())
                : binding.code() < 1 || binding.code() > 3) throw new IOException("键位无效");
        String value = button.icon().value();
        switch (button.icon().type()) {
            case BUILTIN -> {
                if (!BUILTINS.contains(value)) throw new IOException("内置图标不存在");
            }
            case TEXT -> {
                if (value.codePoints().allMatch(Character::isWhitespace) || value.codePointCount(0, value.length()) > TouchLayout.MAX_LABEL
                        || value.codePoints().anyMatch(c -> Character.isISOControl(c) || c == 0x2028 || c == 0x2029)) {
                    throw new IOException("请输入 1 到 12 个字符的单行文字");
                }
            }
            case IMAGE -> checkedIconBytes(value);
        }
    }

    private static byte[] checkedIconBytes(String value) throws IOException {
        if (value.length() > MAX_ICON * 4 / 3 + 4) throw new IOException("图标过大");
        byte[] bytes = Base64.decode(value, Base64.DEFAULT);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bytes.length > MAX_ICON || !"image/png".equals(bounds.outMimeType)
                || bounds.outWidth <= 0 || bounds.outHeight <= 0
                || bounds.outWidth > ICON_EDGE || bounds.outHeight > ICON_EDGE) {
            throw new IOException("图标数据无效");
        }
        return bytes;
    }

    private static boolean inRange(float value, float min, float max) {
        return value >= min && value <= max;
    }

    private static AtomicFile layoutFile(File directory) {
        return new AtomicFile(new File(directory, FILENAME));
    }

    private static byte[] readBounded(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (count > limit - output.size()) throw new IOException("文件超过大小限制");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static Set<Integer> keyCodes() {
        Set<Integer> result = new HashSet<>();
        for (Key key : KEYS) result.add(key.code());
        return Set.copyOf(result);
    }

    private static List<Key> createKeys() {
        ArrayList<Key> keys = new ArrayList<>();
        addKeys(keys, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_Z);
        addKeys(keys, KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_9);
        addKeys(keys, KeyEvent.KEYCODE_F1, KeyEvent.KEYCODE_F12);
        addKeys(keys, KeyEvent.KEYCODE_NUMPAD_0, KeyEvent.KEYCODE_NUMPAD_EQUALS);
        int[] other = {
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_INSERT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT,
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT, KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT,
            KeyEvent.KEYCODE_CAPS_LOCK, KeyEvent.KEYCODE_NUM_LOCK, KeyEvent.KEYCODE_SCROLL_LOCK,
            KeyEvent.KEYCODE_GRAVE, KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_LEFT_BRACKET,
            KeyEvent.KEYCODE_RIGHT_BRACKET, KeyEvent.KEYCODE_BACKSLASH, KeyEvent.KEYCODE_SEMICOLON, KeyEvent.KEYCODE_APOSTROPHE,
            KeyEvent.KEYCODE_COMMA, KeyEvent.KEYCODE_PERIOD, KeyEvent.KEYCODE_SLASH
        };
        for (int code : other) addKeys(keys, code, code);
        return List.copyOf(keys);
    }

    private static void addKeys(ArrayList<Key> keys, int first, int last) {
        for (int code = first; code <= last; code++) {
            String shortName = KeyEvent.keyCodeToString(code).substring("KEYCODE_".length());
            String label = switch (code) {
                case KeyEvent.KEYCODE_SPACE -> "空格 Space";
                case KeyEvent.KEYCODE_ENTER -> "回车 Enter";
                case KeyEvent.KEYCODE_ESCAPE -> "退出 Esc";
                case KeyEvent.KEYCODE_DEL -> "退格 Backspace";
                case KeyEvent.KEYCODE_FORWARD_DEL -> "删除 Delete";
                case KeyEvent.KEYCODE_DPAD_UP -> "方向键 ↑";
                case KeyEvent.KEYCODE_DPAD_DOWN -> "方向键 ↓";
                case KeyEvent.KEYCODE_DPAD_LEFT -> "方向键 ←";
                case KeyEvent.KEYCODE_DPAD_RIGHT -> "方向键 →";
                case KeyEvent.KEYCODE_SHIFT_LEFT -> "左 Shift";
                case KeyEvent.KEYCODE_SHIFT_RIGHT -> "右 Shift";
                case KeyEvent.KEYCODE_CTRL_LEFT -> "左 Ctrl";
                case KeyEvent.KEYCODE_CTRL_RIGHT -> "右 Ctrl";
                case KeyEvent.KEYCODE_ALT_LEFT -> "左 Alt";
                case KeyEvent.KEYCODE_ALT_RIGHT -> "右 Alt";
                default -> shortName.startsWith("NUMPAD_") ? "小键盘 " + shortName.substring(7) : shortName;
            };
            keys.add(new Key(code, label));
        }
    }
}
