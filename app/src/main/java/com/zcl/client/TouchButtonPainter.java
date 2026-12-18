package com.zcl.client;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

import com.zcl.input.TouchLayout.Button;
import com.zcl.input.TouchLayout.Icon;
import com.zcl.input.TouchLayout.IconType;
import com.zcl.input.TouchLayout.Placement;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class TouchButtonPainter {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF destination = new RectF();

    TouchButtonPainter() {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2);
        text.setColor(Color.WHITE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
    }

    static Map<String, Bitmap> builtins(Context context) {
        Map<String, Bitmap> result = new HashMap<>();
        for (String name : TouchLayoutStore.BUILTINS) {
            load(context, result, name);
            load(context, result, name + "_pressed");
        }
        return result;
    }

    private static void load(Context context, Map<String, Bitmap> result, String name) {
        try (InputStream stream = context.getAssets().open("gamepad/" + name + ".png")) {
            Bitmap bitmap = BitmapFactory.decodeStream(stream);
            if (bitmap != null) result.put(name, bitmap);
        } catch (IOException ignored) {
            // Text remains available when an asset is missing.
        }
    }

    static Map<Icon, Bitmap> images(List<Button> buttons) {
        Map<Icon, Bitmap> result = new HashMap<>();
        for (Button button : buttons) {
            Icon icon = button.icon();
            if (!result.containsKey(icon)) {
                Bitmap bitmap = TouchLayoutStore.decodeIcon(icon);
                if (bitmap != null) result.put(icon, bitmap);
            }
        }
        return result;
    }

    void draw(Canvas canvas, Placement placement, boolean down, boolean inventory,
            Map<String, Bitmap> builtins, Map<Icon, Bitmap> images) {
        Icon icon = placement.button().icon();
        Bitmap bitmap = switch (icon.type()) {
            case BUILTIN -> {
                String id = icon.value();
                if (inventory && id.equals("btn_bag_close")) id = "btn_bag_open";
                Bitmap selected = down ? builtins.get(id + "_pressed") : null;
                yield selected != null ? selected : builtins.get(id);
            }
            case IMAGE -> images.get(icon);
            case TEXT -> null;
        };
        String label = bitmap != null ? "" : icon.type() == IconType.TEXT
                ? icon.value() : TouchLayoutStore.bindingLabel(placement.button().binding());
        var extra = placement.button().extra();
        int alpha = Math.round(255f * (down ? extra.pressed() : extra.opacity()));
        if (alpha <= 0) return;
        float x = placement.x(), y = placement.y();
        float height = placement.diameter(), width = height * extra.aspect();
        float radius = Math.min(height, width) * (extra.shape().equals("square") ? 0f :
                extra.shape().equals("round") ? .22f : .5f);
        if (down) radius *= .85f;
        fill.setColor(extra.color() == 0 ? (down ? 0xff427752 : 0xff202523) : extra.color());
        fill.setAlpha(alpha * (down ? 85 : 64) / 100);
        stroke.setColor(Color.WHITE);
        stroke.setAlpha(alpha * (down ? 90 : 38) / 100);
        destination.set(x - width/2, y - height/2, x + width/2, y + height/2);
        canvas.drawRoundRect(destination, radius, radius, fill);
        canvas.drawRoundRect(destination, radius, radius, stroke);
        float edge = Math.min(height, width) * extra.iconScale() * (down ? .76f : .82f);
        if (extra.mode().equals("stick") || extra.mode().equals("dynamic")) {
            fill.setColor(Color.WHITE);
            fill.setAlpha(alpha * 2 / 3);
            canvas.drawCircle(x, y, edge * .24f, fill);
        } else if (bitmap != null) {
            image.setAlpha(alpha);
            draw(canvas, x, y, edge, bitmap, label, down);
            image.setAlpha(255);
        } else {
            text.setAlpha(alpha);
            text.setTextSize(edge * .45f);
            float measured = text.measureText(label);
            if (measured > width * .86f) text.setTextSize(text.getTextSize() * width * .86f / measured);
            canvas.drawText(label, x, y - (text.ascent() + text.descent()) * .5f, text);
            text.setAlpha(255);
        }
    }

    void draw(Canvas canvas, float x, float y, float diameter, Bitmap bitmap, String label, boolean down) {
        float radius = diameter * .5f;
        if (bitmap != null) {
            float scale = diameter / Math.max(bitmap.getWidth(), bitmap.getHeight());
            float halfWidth = bitmap.getWidth() * scale * .5f;
            float halfHeight = bitmap.getHeight() * scale * .5f;
            destination.set(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight);
            canvas.drawBitmap(bitmap, null, destination, image);
            return;
        }
        fill.setColor(down ? 0xB03C8527 : 0xA0292C2B);
        stroke.setColor(down ? 0xEEFFFFFF : 0xA0FFFFFF);
        canvas.drawCircle(x, y, radius, fill);
        canvas.drawCircle(x, y, radius, stroke);
        float size = diameter * .39f;
        text.setTextSize(size);
        float measured = text.measureText(label);
        if (measured > diameter * .82f) text.setTextSize(size * diameter * .82f / measured);
        canvas.drawText(label, x, y - (text.ascent() + text.descent()) * .5f, text);
    }
}
