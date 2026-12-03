package com.zcl.client;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import com.zcl.input.InputCoordinates;

final class JeiModeSlider {
    private final View owner;
    private final Paint paint = new Paint();
    private final Paint labels = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Bitmap plate;
    private final RectF target = new RectF();
    private ValueAnimator animator;
    private float position;
    private volatile boolean uses;
    private int pointer = -1;
    private boolean dragging;
    private float downX, offset;
    private float x, y, scale;

    JeiModeSlider(View owner, Context context) {
        this.owner = owner;
        Bitmap bitmap = null;
        try (var stream = context.getAssets().open("gamepad/btn_jei_thumb.png")) {
            bitmap = BitmapFactory.decodeStream(stream);
        } catch (java.io.IOException ignored) { }
        plate = bitmap;
        labels.setTextAlign(Paint.Align.CENTER);
        labels.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
    }

    boolean place(boolean enabled, InputCoordinates.Viewport bounds, int guiWidth) {
        float dp = owner.getResources().getDisplayMetrics().density;
        float available = guiWidth > 176 ? (float) ((guiWidth - 176) * .5 * bounds.width() / guiWidth) : 0;
        scale = Math.min(.74f * dp, (available - 12 * dp) / 166);
        if (!enabled || scale < .52f * dp || bounds.height() < 112 * scale) return false;
        x = (float) bounds.left() + 6 * dp;
        y = (float) (bounds.top() + bounds.height() * .50 - 52 * scale);
        return true;
    }

    boolean hit(float px, float py) {
        return px >= x && px < x + 166 * scale && py >= y && py < y + 112 * scale;
    }

    boolean owns(int id) { return pointer == id; }
    int pointer() { return pointer; }

    void down(int id, float px) {
        stopAnimation();
        pointer = id;
        downX = px;
        dragging = false;
        offset = px - (x + (35 + 96 * position) * scale);
        if (Math.abs(offset) > 36 * scale) offset = 0;
    }

    void move(float px) {
        if (Math.abs(px - downX) >= 5 * scale) dragging = true;
        if (dragging) {
            position = Math.max(0f, Math.min(1f, ((px - offset - x) / scale - 35) / 96));
            owner.invalidate();
        }
    }

    boolean usesMode() { return uses; }

    void up(float px) {
        if (dragging) move(px);
        uses = dragging ? position >= .5f : px >= x + 83 * scale;
        pointer = -1;
        settle();
    }

    void resetGesture() {
        pointer = -1;
        stopAnimation();
        position = uses ? 1f : 0f;
    }

    private void stopAnimation() {
        if (animator != null) animator.cancel();
        animator = null;
    }

    private void settle() {
        stopAnimation();
        float end = uses ? 1f : 0f;
        if (Math.abs(end - position) < .001f
                || (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())) {
            position = end;
            owner.invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(position, end);
        animator.setDuration(160);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> {
            position = (float) a.getAnimatedValue();
            owner.invalidate();
        });
        animator.start();
    }

    void draw(Canvas canvas) {
        canvas.save();
        canvas.translate(x, y);
        canvas.scale(scale, scale);
        rect(canvas, 0, 25, 166, 42, 0xff101710);
        rect(canvas, 4, 29, 158, 34, 0xff293429);
        rect(canvas, 4, 29, 158, 4, 0xff202920);
        float left = 96 * position - 1;
        if (plate != null) {
            target.set(left, 10, left + 72, 82);
            canvas.drawBitmap(plate, null, target, paint);
        } else {
            rect(canvas, left, 10, 72, 72, 0xff0c0e0a);
            rect(canvas, left + 3, 13, 66, 63, 0xff9aa096);
            rect(canvas, left + 9, 19, 54, 54, 0xff7e847a);
        }
        glyph(canvas, 13, false, position < .25f);
        glyph(canvas, 109, true, position > .75f);
        labels.setTextSize(16f);
        label(canvas, "\u5408\u6210\u65b9\u5f0f", 35, !uses);
        label(canvas, "\u7528\u9014", 131, uses);
        canvas.restore();
    }

    private void label(Canvas c, String name, int cx, boolean active) {
        labels.setShadowLayer(1.5f, 0, 1, 0xff141c15);
        labels.setColor(active ? 0xffe7efdc : 0xffaab7aa);
        c.drawText(name, cx, 103, labels);
    }

    private void rect(Canvas c, float x0, float y0, float w, float h, int color) {
        paint.setColor(color);
        c.drawRect(x0, y0, x0 + w, y0 + h, paint);
    }

    private void glyph(Canvas c, int left, boolean usesMode, boolean selected) {
        int ink = selected ? 0xff1b2217 : 0xffa8b5a6;
        int lit = selected ? 0xffe1edc1 : 0xffd4e6aa;
        int cluster = left + (usesMode ? 30 : 0);
        int item = left + (usesMode ? 0 : 32);
        rect(c, cluster, 36, 6, 6, ink);
        rect(c, cluster + 8, 36, 6, 6, ink);
        rect(c, cluster, 44, 6, 6, ink);
        rect(c, cluster + 8, 44, 6, 6, ink);
        rect(c, item, 38, 12, 12, ink);
        rect(c, item + 2, 40, 8, 8, lit);
        rect(c, left + 16, 42, 10, 4, ink);
        rect(c, left + 22, 38, 2, 12, ink);
        rect(c, left + 24, 40, 2, 8, ink);
        rect(c, left + 26, 42, 2, 4, ink);
    }
}
