package com.zcl.client;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Build;
import android.view.View;

/** Android-drawn startup surface, independent of the game runtime. */
final class LoadingGateView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable committed;
    private boolean requested;
    private boolean notified;

    private void notifyCommitted() {
        if (notified || !isAttachedToWindow()) return;
        notified = true;
        committed.run();
    }

    LoadingGateView(Context context, Runnable committed) {
        super(context);
        this.committed = committed;
        setBackgroundColor(0xff15191f);
        setClickable(true);
        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription("正在启动游戏");
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float x = getWidth() / 2f;
        float y = getHeight() / 2f;
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setColor(0xffa5d8be);
        paint.setTextSize(dp(34));
        canvas.drawText("ZCL", x, y - dp(12), paint);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        paint.setColor(Color.WHITE);
        paint.setTextSize(dp(15));
        canvas.drawText("正在启动游戏…", x, y + dp(24), paint);
        if (!requested && getWidth() > 0 && getHeight() > 0) {
            requested = true;
            if (Build.VERSION.SDK_INT >= 29 && isHardwareAccelerated()
                    && getViewTreeObserver().isAlive()) {
                getViewTreeObserver().registerFrameCommitCallback(() -> post(this::notifyCommitted));
                // Some surface configurations never deliver a frame commit callback.
                // Allow the drawn gate to hand off after a bounded delay.
                postDelayed(this::notifyCommitted, 1000L);
            } else {
                // Software rendering has no frame-commit callback.
                postOnAnimation(() -> postOnAnimation(this::notifyCommitted));
            }
        }
    }
}
