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
import com.zcl.input.TouchLayout.Extra;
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
    private static final int VERSION = 2;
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
                key("right", KeyEvent.KEYCODE_D, "btn_right", .17f + movementOffset, .76f, .14f),
                textKey("sprint", KeyEvent.KEYCODE_CTRL_LEFT, "疾跑", .315f, .85f),
                textKey("pause", KeyEvent.KEYCODE_ESCAPE, "菜单", .055f, .23f));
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

    public record Preset(String name, List<Button> buttons) {}
    private static Button textKey(String id, int code, String label, float x, float y) {
        return new Button(id, new Binding(BindingType.KEY, code), new Icon(IconType.TEXT, label), x, y, .096f);
    }
    public static List<Preset> presets() {
        ArrayList<Button> stick = new ArrayList<>(defaults());
        stick.removeIf(b -> Set.of("forward","left","right","backward").contains(b.id()));
        stick.add(new Button("stick", new Binding(BindingType.KEY, KeyEvent.KEYCODE_W),
                new Icon(IconType.TEXT, "移动"), .17f, .74f, .29f,
                new Extra("dynamic", List.of(), null, null, 350, false, false, 1, 1.3f, .7f, 1, 1, "circle", 0, false, "")));
        ArrayList<Button> combat = new ArrayList<>(), tablet = new ArrayList<>(), mods = new ArrayList<>(defaults());
        for (Button b : defaults()) {
            combat.add(switch (b.id()) {
                case "attack" -> b.move(.14f, .16f).resize(.15f);
                case "use" -> b.move(.86f, .23f).resize(.14f);
                default -> b;
            });
            tablet.add(b.move(.5f + (b.x() - .5f) * .94f, .5f + (b.y() - .5f) * .94f).resize(b.size() * .9f));
        }
        for (int i = 0; i < 6; i++) mods.add(textKey("function-" + i, KeyEvent.KEYCODE_F1 + i, "F" + (i+1), .06f + .07f*i, .08f));
        return List.of(new Preset("经典增强", defaults()), new Preset("现代摇杆", List.copyOf(stick)),
                new Preset("四指竞技", List.copyOf(combat)), new Preset("模组增强", List.copyOf(mods)),
                new Preset("平板布局", List.copyOf(tablet)));
    }
    private static JSONObject binding(Binding b) throws JSONException {
        return b == null ? null : new JSONObject().put("type", b.type().name()).put("code", b.code());
    }
    private static Binding binding(JSONObject o) throws JSONException {
        return o == null ? null : new Binding(BindingType.valueOf(o.getString("type")), o.getInt("code"));
    }
    private static JSONObject encodeExtra(Extra e) throws JSONException {
        JSONArray keys = new JSONArray();
        for (Binding key : e.chord()) keys.put(binding(key));
        return new JSONObject().put("mode", e.mode()).put("chord", keys)
                .put("hold", binding(e.hold())).put("twice", binding(e.twice())).put("holdMs", e.holdMs())
                .put("look", e.look()).put("haptic", e.haptic()).put("aspect", e.aspect())
                .put("hit", e.hit()).put("opacity", e.opacity()).put("pressed", e.pressed())
                .put("iconScale", e.iconScale()).put("shape", e.shape()).put("color", e.color())
                .put("locked", e.locked()).put("group", e.group());
    }

    private static Extra decodeExtra(JSONObject o) throws JSONException, IOException {
        JSONArray keys = o.getJSONArray("chord");
        if (keys.length() > 3) throw new IOException("组合键过多");
        List<Binding> chord = new ArrayList<>();
        for (int i = 0; i < keys.length(); i++) chord.add(binding(keys.getJSONObject(i)));
        return new Extra(o.getString("mode"), chord, binding(o.optJSONObject("hold")), binding(o.optJSONObject("twice")),
                o.getInt("holdMs"), o.getBoolean("look"), o.getBoolean("haptic"),
                (float)o.getDouble("aspect"), (float)o.getDouble("hit"), (float)o.getDouble("opacity"),
                (float)o.getDouble("pressed"), (float)o.getDouble("iconScale"), o.getString("shape"),
                o.getInt("color"), o.getBoolean("locked"), o.getString("group"));
    }
    private static void checkKey(Binding b) throws IOException {
        if (b != null && (b.type() == BindingType.KEY ? !KEY_CODES.contains(b.code()) :
                b.code() < 1 || b.code() > 3)) throw new IOException("不支持的按键");
    }
    private static void checkExtra(Extra e) throws IOException {
        if (!Set.of("normal", "toggle", "stick", "dynamic", "group", "scroll", "gyro").contains(e.mode())
                || !Set.of("circle", "round", "square").contains(e.shape())
                || e.group().length() > 16 || !e.group().matches("[\\p{L}\\p{N}_-]*")
                || ("group".equals(e.mode()) && e.group().isEmpty())
                || !inRange(e.aspect(), .5f, 3) || !inRange(e.hit(), .6f, 2)
                || !inRange(e.opacity(), 0, 1) || !inRange(e.pressed(), 0, 1)
                || !inRange(e.iconScale(), .5f, 1.5f) || e.holdMs() < 150 || e.holdMs() > 1200
                || e.chord().size() > 3 || new HashSet<>(e.chord()).size() != e.chord().size())
            throw new IOException("无效的触控行为或外观参数");
        for (Binding b : e.chord()) checkKey(b);
        checkKey(e.hold());
        checkKey(e.twice());
    }

    public static List<Button> importLayout(InputStream input) throws IOException {
        return TouchArchive.read(input);
    }
    public static void exportLayout(java.io.OutputStream output, List<Button> buttons) throws IOException {
        TouchArchive.write(output, buttons);
    }

    private static File backup(File dir) { return new File(dir, FILENAME + ".v1.bak"); }
    private static byte[] bytes(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) { return readBounded(in, MAX_SNAPSHOT); }
    }
    private static int version(byte[] data) throws IOException {
        try { return new JSONObject(new String(data, StandardCharsets.UTF_8)).getInt("version"); }
        catch (JSONException ex) { throw new IOException("无效的布局版本", ex); }
    }
    private static void writeAtomic(File destination, byte[] data) throws IOException {
        AtomicFile file = new AtomicFile(destination);
        FileOutputStream out = file.startWrite();
        try {
            out.write(data);
            out.getFD().sync();
            file.finishWrite(out);
        } catch (IOException | RuntimeException ex) {
            file.failWrite(out);
            throw ex;
        }
    }
    public static synchronized boolean backupV1(File directory) throws IOException {
        File current = layoutFile(directory).getBaseFile(), saved = backup(directory);
        if (!current.isFile()) return false;
        byte[] source = bytes(current);
        if (version(source) != 1) return saved.isFile() && version(bytes(saved)) == 1;
        decode(source);
        if (!saved.exists()) writeAtomic(saved, source);
        if (!java.util.Arrays.equals(source, bytes(saved))) throw new IOException("旧布局备份校验失败，保留原文件");
        return true;
    }

    public static synchronized boolean restoreV1(File directory) throws IOException {
        File saved = backup(directory);
        if (!saved.isFile()) return false;
        byte[] data = bytes(saved);
        if (version(data) != 1) throw new IOException("无效的旧布局备份");
        List<Button> old = decode(data);
        File current = layoutFile(directory).getBaseFile();
        if (current.isFile() && version(bytes(current)) == VERSION)
            writeAtomic(new File(directory, FILENAME + ".before-restore"), bytes(current));
        // Re-encode the old controls so the automatic migration will not run again.
        save(directory, old);
        return true;
    }
    public static synchronized List<Button> read(File directory) {
        if (directory == null) return null;
        File current = layoutFile(directory).getBaseFile();
        if (!current.isFile()) return null;
        try {
            byte[] data = bytes(current);
            List<Button> original = decode(data);
            if (version(data) == 1) {
                try {
                    if (backupV1(directory) && java.util.Arrays.equals(data, bytes(current))) {
                        save(directory, defaults());
                        return defaults();
                    }
                } catch (IOException | RuntimeException failure) {
                    Log.w("ZCLTouchLayout", "Keeping original controls", failure);
                }
            }
            return original;
        } catch (IOException | RuntimeException ex) {
            Log.w("ZCLTouchLayout", "Invalid touch layout", ex);
            return null;
        }
    }

    static List<Button> decode(byte[] data) throws IOException {
        if (data.length > MAX_SNAPSHOT) throw new IOException("布局文件过大");
        try {
            JSONObject root = new JSONObject(new String(data, StandardCharsets.UTF_8));
            int v = root.getInt("version");
            if (v != 1 && v != VERSION) throw new IOException("未知布局版本");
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
                if (v == VERSION) button = button.withExtra(decodeExtra(entry.getJSONObject("extra")));
                validate(button, ids);
                buttons.add(button);
            }
            return List.copyOf(buttons);
        } catch (JSONException | IllegalArgumentException invalid) {
            throw new IOException("无效的布局数据", invalid);
        }
    }

    static byte[] encode(List<Button> buttons) throws IOException {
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
                        .put("size", button.size()).put("extra", encodeExtra(button.extra())));
            }
            data = new JSONObject().put("version", VERSION).put("buttons", array).toString()
                    .getBytes(StandardCharsets.UTF_8);
        } catch (JSONException | IllegalArgumentException invalid) {
            throw new IOException("布局数据无效", invalid);
        }
        if (data.length > MAX_SNAPSHOT) throw new IOException("布局文件过大");
        return data;
    }

    public static synchronized void save(File directory, List<Button> buttons) throws IOException {
        byte[] data = encode(buttons);
        File current = layoutFile(directory).getBaseFile();
        if (current.isFile() && version(bytes(current)) == 1 && !backupV1(directory))
            throw new IOException("请先备份旧布局");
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

    public static synchronized void remove(File directory) throws IOException {
        File current = layoutFile(directory).getBaseFile();
        if (current.isFile()) {
            byte[] data = bytes(current);
            int v;
            try { v = version(data); } catch (IOException malformed) { v = -1; }
            if (v == 1) backupV1(directory);
        }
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
        checkExtra(button.extra());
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
