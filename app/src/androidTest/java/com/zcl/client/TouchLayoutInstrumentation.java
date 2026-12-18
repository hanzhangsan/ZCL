package com.zcl.client;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.zcl.input.TouchLayout.Binding;
import com.zcl.input.TouchLayout.BindingType;
import com.zcl.input.TouchLayout.Button;
import com.zcl.input.TouchLayout.Icon;
import com.zcl.input.TouchLayout.IconType;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

public final class TouchLayoutInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            verify();
            verifyLaunchSession();
            verifyV2();
            result.putString("stream", "Touch layout storage, image, and game launch persistence regressions passed\n");
            finish(Activity.RESULT_OK, result);
        } catch (Exception | AssertionError error) {
            result.putString("stream", android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void verifyV2() throws Exception {
        File dir = Files.createTempDirectory(getTargetContext().getCacheDir().toPath(), "touch-v2-").toFile();
        try {
            Button button = new Button("legacy", new Binding(BindingType.KEY, KeyEvent.KEYCODE_F), verifyImage(), .4f, .3f, .09f);
            TouchLayoutStore.save(dir, List.of(button));
            File file = new File(dir, InstanceStoreKt.TOUCH_LAYOUT_FILE);
            org.json.JSONObject old = new org.json.JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            old.put("version", 1);
            old.getJSONArray("buttons").getJSONObject(0).remove("extra");
            byte[] original = old.toString().getBytes(StandardCharsets.UTF_8);
            Files.write(file.toPath(), original);
            check(TouchLayoutStore.read(dir).equals(TouchLayoutStore.defaults()), "switch to classic after upgrade");
            check(java.util.Arrays.equals(original, Files.readAllBytes(new File(dir, file.getName() + ".v1.bak").toPath())), "exact V1 backup");
            check(TouchLayoutStore.restoreV1(dir) && TouchLayoutStore.read(dir).equals(List.of(button)), "V1 image restore");
            for (var preset : TouchLayoutStore.presets()) {
                var buttons = new java.util.ArrayList<>(preset.buttons());
                buttons.add(button);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                TouchLayoutStore.exportLayout(out, buttons);
                check(TouchLayoutStore.importLayout(new java.io.ByteArrayInputStream(out.toByteArray())).equals(buttons),
                        "archive round trip " + preset.name());
            }
            ByteArrayOutputStream bad = new ByteArrayOutputStream();
            try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bad)) {
                zip.putNextEntry(new java.util.zip.ZipEntry("../layout.json"));
                zip.write(original);
            }
            try {
                TouchLayoutStore.importLayout(new java.io.ByteArrayInputStream(bad.toByteArray()));
                throw new AssertionError("unsafe archive accepted");
            } catch (IOException expected) { /* rejected */ }
        } finally {
            File[] entries = dir.listFiles();
            if (entries != null) for (File f : entries) Files.deleteIfExists(f.toPath());
            Files.deleteIfExists(dir.toPath());
        }
    }

    private void verifyLaunchSession() throws IOException {
        File directory = Files.createTempDirectory(getTargetContext().getCacheDir().toPath(), "game-session-").toFile();
        try {
            GameLaunchSession first = new GameLaunchSession(directory, "first");
            first.prepare();
            first.record("jvm", "");
            GameLaunchSession reopened = new GameLaunchSession(directory, "first");
            check("jvm".equals(reopened.read().optString("stage")) && !reopened.read().optBoolean("ready"),
                    "early game exit retains the failed stage");
            reopened.record("ready", "");
            reopened.record("failed", "");
            check(reopened.read().optBoolean("ready"), "first frame remains recorded after failure");
            GameLaunchSession second = new GameLaunchSession(directory, "second");
            second.prepare();
            first.record("ready", "");
            check("second".equals(second.read().optString("id")) && !second.read().optBoolean("ready"),
                    "old process cannot update a new launch session");
        } finally {
            new File(directory, "zcl-launch-session.json").delete();
            directory.delete();
        }
    }

    private void verify() throws IOException {
        File directory = Files.createTempDirectory(getTargetContext().getCacheDir().toPath(), "touch-layout-").toFile();
        File global = new File(directory, "global");
        File instance = new File(directory, "instance");
        try {
            check(TouchLayoutStore.resolve(global, instance).equals(TouchLayoutStore.defaults()), "built-in fallback");
            Icon text = new Icon(IconType.TEXT, "冲刺");
            Button button = new Button("test", new Binding(BindingType.KEY, KeyEvent.KEYCODE_F), text, .6f, .4f, .12f);
            TouchLayoutStore.save(global, List.of(button));
            check(TouchLayoutStore.resolve(global, instance).equals(List.of(button)), "global inheritance");

            Button aligned = verifyEditorDrag(button);
            TouchLayoutStore.save(instance, List.of(aligned));
            check(TouchLayoutStore.resolve(global, instance).equals(List.of(aligned)), "alignment survives reopening");

            Icon icon = verifyImage();
            Button override = button.style(icon).bind(new Binding(BindingType.MOUSE, 2));
            TouchLayoutStore.save(instance, List.of(override));
            check(TouchLayoutStore.resolve(global, instance).equals(List.of(override)), "instance image and binding round trip");
            TouchLayoutStore.save(instance, List.of());
            check(TouchLayoutStore.resolve(global, instance).isEmpty(), "empty override is valid");
            Files.write(new File(instance, InstanceStoreKt.TOUCH_LAYOUT_FILE).toPath(), new byte[]{'{'});
            check(TouchLayoutStore.resolve(global, instance).equals(List.of(button)), "damaged override inherits");
            TouchLayoutStore.remove(instance);
            check(TouchLayoutStore.read(instance) == null, "removed override");
            Files.write(new File(global, InstanceStoreKt.TOUCH_LAYOUT_FILE).toPath(),
                    "{\"version\":99,\"buttons\":[]}".getBytes(StandardCharsets.UTF_8));
            check(TouchLayoutStore.resolve(global, instance).equals(TouchLayoutStore.defaults()), "unsupported schema falls back");
        } finally {
            TouchLayoutStore.remove(instance);
            TouchLayoutStore.remove(global);
            Files.deleteIfExists(instance.toPath());
            Files.deleteIfExists(global.toPath());
            Files.deleteIfExists(directory.toPath());
        }
    }

    private Button verifyEditorDrag(Button binding) {
        AtomicReference<Button> saved = new AtomicReference<>();
        AtomicReference<AssertionError> failure = new AtomicReference<>();
        runOnMainSync(() -> {
            try {
                for (int mode = 0; mode < 4; mode++) {
                    boolean canvas = (mode & 1) != 0;
                    boolean buttons = (mode & 2) != 0;
                    TouchLayoutPreview preview = new TouchLayoutPreview(getTargetContext());
                    float density = preview.getResources().getDisplayMetrics().density;
                    int width = Math.round(1000 * density);
                    int height = Math.round(600 * density);
                    preview.layout(0, 0, width, height);
                    Button moving = binding.move(.65f, .25f);
                    Button target = new Button("anchor", binding.binding(), binding.icon(), .3f, .7f, .1f);
                    AtomicReference<Button> committed = new AtomicReference<>();
                    preview.setEditorPreferences(true, canvas, buttons, false);
                    preview.update(List.of(moving, target), null, Map.of(), Map.of(), true,
                            new TouchLayoutPreview.Changes() {
                                @Override public void select(String id) {}
                                @Override public void move(String id, float x, float y) {
                                    check(id.equals(moving.id()), "move selected button only");
                                    committed.set(moving.move(x, y));
                                }
                                @Override public void resize(String id, float size) {
                                    throw new AssertionError("drag unexpectedly resized");
                                }
                            }, java.util.Set.of(), false, false);
                    float downX = width * .65f;
                    float downY = height * .25f;
                    float destX = width * .305f;
                    float destY = height * .49f;
                    touch(preview, MotionEvent.ACTION_DOWN, downX, downY);
                    touch(preview, MotionEvent.ACTION_MOVE, destX, destY);
                    check(committed.get() == null, "preview does not commit on move");
                    touch(preview, MotionEvent.ACTION_CANCEL, destX, destY);
                    check(committed.get() == null, "cancel discards alignment");
                    touch(preview, MotionEvent.ACTION_DOWN, downX, downY);
                    touch(preview, MotionEvent.ACTION_MOVE, destX, destY);
                    touch(preview, MotionEvent.ACTION_UP, destX, destY);
                    Button moved = committed.get();
                    check(moved != null, "up commits alignment");
                    check(Math.abs(moved.x() - (buttons ? .3f : .305f)) < .001f, "button toggle controls X alignment");
                    check(Math.abs(moved.y() - (canvas ? .5f : .49f)) < .001f, "canvas toggle controls Y alignment");
                    saved.set(moved);
                }
            } catch (AssertionError error) {
                failure.set(error);
            }
        });
        if (failure.get() != null) throw failure.get();
        return saved.get();
    }

    private static void touch(TouchLayoutPreview preview, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(0, 0, action, x, y, 0);
        try {
            check(preview.onTouchEvent(event), "preview handles drag event");
        } finally {
            event.recycle();
        }
    }

    private Icon verifyImage() throws IOException {
        byte[] png = encode(Bitmap.CompressFormat.PNG);
        Icon icon = TouchLayoutStore.normalizeImage(png);
        Bitmap bitmap = TouchLayoutStore.decodeIcon(icon);
        check(bitmap != null && bitmap.getWidth() == 256 && bitmap.getHeight() == 128, "normalize aspect and size");
        check(Color.alpha(bitmap.getPixel(0, 0)) == 0, "preserve alpha");
        bitmap.recycle();
        for (Bitmap.CompressFormat format : List.of(Bitmap.CompressFormat.JPEG, Bitmap.CompressFormat.WEBP_LOSSLESS)) {
            Bitmap decoded = TouchLayoutStore.decodeIcon(TouchLayoutStore.normalizeImage(encode(format)));
            check(decoded != null && decoded.getWidth() == 256 && decoded.getHeight() == 128, "decode " + format);
            decoded.recycle();
        }
        rejectImage(new byte[]{1, 2, 3});
        rejectImage(new byte[8 * 1024 * 1024 + 1]);
        return icon;
    }

    private byte[] encode(Bitmap.CompressFormat format) {
        Bitmap source = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888);
        source.setPixel(799, 399, Color.RED);
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        check(source.compress(format, 90, encoded), "encode " + format);
        source.recycle();
        return encoded.toByteArray();
    }

    private void rejectImage(byte[] bytes) {
        try {
            TouchLayoutStore.normalizeImage(bytes);
            throw new AssertionError("invalid image was accepted");
        } catch (IOException expected) {
            // Expected validation failure.
        }
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
