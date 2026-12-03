package com.zcl.client;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

final class GameFpsView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int frames = -1;
    private String label = "";

    GameFpsView(Context context) {
        super(context);
        setVisibility(INVISIBLE);
        paint.setColor(0xFF6CC349);
        paint.setTextSize(26f);
        paint.setFakeBoldText(true);
    }

    void update(int value) {
        if (frames == value) return;
        frames = value;
        label = value >= 0 ? value + " 帧" : "";
        if (getVisibility() == VISIBLE) invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawText(label, 24f, 46f, paint);
    }
}
