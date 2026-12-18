package com.zcl.client;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.Base64;
import com.zcl.input.TouchLayout;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.zip.*;

final class TouchArchive {
    private static final int ARCHIVE = 16 * 1024 * 1024;
    private static final int TOTAL = 24 * 1024 * 1024;
    private static final int IMAGE = 2 * 1024 * 1024;
    private static final int JSON = 12 * 1024 * 1024;
    private static final int COUNT = 40;
    private static final String FORMAT = "zcllayout";
    private TouchArchive() {}

    private static byte[] bounded(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (n == 0) continue;
            if (n > limit - out.size()) throw new IOException("Archive size limit exceeded");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }
    private static String hash(byte[] bytes) throws IOException {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder out = new StringBuilder();
            for (byte b : digest) out.append(String.format(Locale.ROOT, "%02x", b & 255));
            return out.toString();
        } catch (NoSuchAlgorithmException e) { throw new IOException(e); }
    }
    private static Bitmap image(byte[] data) throws IOException {
        if (data.length == 0 || data.length > IMAGE) throw new IOException("Invalid image size");
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 2048
                || bounds.outHeight > 2048 || (long) bounds.outWidth * bounds.outHeight > 2097152L)
            throw new IOException("Invalid image dimensions");
        String mime = bounds.outMimeType;
        if (!"image/png".equals(mime) && !"image/jpeg".equals(mime) && !"image/webp".equals(mime))
            throw new IOException("Unsupported image format");
        Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
        if (bitmap == null) throw new IOException("Invalid image");
        return bitmap;
    }
    private static byte[] png(Bitmap bitmap) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("PNG encoding failed");
        if (out.size() > IMAGE) throw new IOException("PNG too large");
        return out.toByteArray();
    }
    private static void collect(Object value, Map<String, byte[]> icons) throws IOException, JSONException {
        if (value instanceof JSONObject obj) {
            if ("IMAGE".equals(obj.optString("icon"))) {
                String encoded = obj.optString("value", "");
                if (encoded.length() > (IMAGE * 4L / 3 + 8)) throw new IOException("Image too large");
                byte[] bytes;
                try { bytes = Base64.decode(encoded, Base64.DEFAULT); }
                catch (IllegalArgumentException e) { throw new IOException("Invalid base64", e); }
                Bitmap bmp = image(bytes);
                byte[] normalized;
                try { normalized = png(bmp); } finally { bmp.recycle(); }
                icons.put("icons/" + hash(normalized) + ".png", normalized);
                if (icons.size() > TouchLayout.MAX_BUTTONS) throw new IOException("Too many icons");
            }
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) collect(obj.get(keys.next()), icons);
        } else if (value instanceof JSONArray array) {
            for (int i = 0; i < array.length(); i++) collect(array.get(i), icons);
        }
    }
    private static Map<String, byte[]> icons(byte[] layout) throws IOException {
        try {
            String json = new String(layout, java.nio.charset.StandardCharsets.UTF_8);
            Object root = new org.json.JSONTokener(json).nextValue();
            Map<String, byte[]> icons = new LinkedHashMap<>();
            collect(root, icons);
            return icons;
        } catch (JSONException | StackOverflowError e) { throw new IOException("Invalid layout JSON", e); }
    }
    private static byte[] preview(List<TouchLayout.Button> buttons) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xff242a31);
        var painter = new TouchButtonPainter();
        var bounds = new com.zcl.input.InputCoordinates.Viewport(0, 0, 640, 360);
        var icons = TouchButtonPainter.images(buttons);
        for (TouchLayout.Button button : buttons) {
            painter.draw(canvas, TouchLayout.project(button, bounds), false, false, java.util.Map.of(), icons);
        }
        try { return png(bitmap); } finally { bitmap.recycle(); }
    }
    private static void entry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        CRC32 crc = new CRC32();
        crc.update(bytes);
        ZipEntry entry = new ZipEntry(name);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(bytes.length);
        entry.setCompressedSize(bytes.length);
        entry.setCrc(crc.getValue());
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }
    static void write(OutputStream out, List<TouchLayout.Button> buttons) throws IOException {
        if (buttons == null || buttons.size() > TouchLayout.MAX_BUTTONS) throw new IOException("Invalid buttons");
        byte[] layout = TouchLayoutStore.encode(buttons);
        if (layout.length > JSON) throw new IOException("Layout too large");
        Map<String, byte[]> icons = icons(layout);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            entry(zip, "manifest.json", "{\"format\":\"zcllayout\",\"version\":1}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            entry(zip, "layout.json", layout);
            entry(zip, "preview.png", preview(buttons));
            for (Map.Entry<String, byte[]> icon : icons.entrySet()) entry(zip, icon.getKey(), icon.getValue());
        }
        if (bytes.size() > ARCHIVE) throw new IOException("Archive too large");
        bytes.writeTo(out);
    }
    static List<TouchLayout.Button> read(InputStream in) throws IOException {
        byte[] bytes = bounded(in, ARCHIVE);
        Map<String, byte[]> entries = new LinkedHashMap<>();
        int total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                String name = e.getName();
                if (e.isDirectory() || !(name.equals("manifest.json") || name.equals("layout.json")
                        || name.equals("preview.png") || name.matches("icons/[0-9a-f]{64}\\.png"))
                        || entries.containsKey(name) || entries.size() >= COUNT)
                    throw new IOException("Invalid or duplicate archive entry");
                int limit = name.equals("manifest.json") ? 1024 : name.equals("layout.json") ? JSON : IMAGE;
                if (e.getSize() > limit || e.getCompressedSize() > ARCHIVE) throw new IOException("Entry too large");
                byte[] data = bounded(zip, Math.min(limit, TOTAL - total));
                total += data.length;
                if (total > Math.min(TOTAL, Math.max(1024 * 1024L, bytes.length * 200L)))
                    throw new IOException("Excessive compression");
                if (name.equals("preview.png") || name.startsWith("icons/")) {
                    if (data.length < 8 || data[0] != (byte) 0x89 || data[1] != 'P' || data[2] != 'N' || data[3] != 'G')
                        throw new IOException("Expected PNG");
                    Bitmap bmp = image(data);
                    bmp.recycle();
                    if (name.startsWith("icons/") && !name.equals("icons/" + hash(data) + ".png"))
                        throw new IOException("Icon digest mismatch");
                }
                entries.put(name, data);
                zip.closeEntry();
            }
        }
        byte[] manifest = entries.remove("manifest.json");
        byte[] layout = entries.remove("layout.json");
        byte[] preview = entries.remove("preview.png");
        if (manifest == null || layout == null || preview == null) throw new IOException("Incomplete archive");
        try {
            JSONObject meta = new JSONObject(new String(manifest, java.nio.charset.StandardCharsets.UTF_8));
            if (!FORMAT.equals(meta.getString("format")) || meta.getInt("version") != 1)
                throw new IOException("Unsupported archive version");
        } catch (JSONException e) { throw new IOException("Invalid manifest", e); }
        Map<String, byte[]> expected = icons(layout);
        if (!entries.keySet().equals(expected.keySet())) throw new IOException("Icon entries do not match layout");
        List<TouchLayout.Button> result = TouchLayoutStore.decode(layout);
        if (result.size() > TouchLayout.MAX_BUTTONS) throw new IOException("Too many buttons");
        return result;
    }
}
