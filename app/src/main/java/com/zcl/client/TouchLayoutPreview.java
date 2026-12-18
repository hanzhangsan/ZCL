package com.zcl.client;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import com.zcl.input.InputCoordinates.Viewport;
import com.zcl.input.TouchLayout;
import com.zcl.input.TouchLayout.Button;
import com.zcl.input.TouchLayout.Icon;
import com.zcl.input.TouchLayout.Placement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Game-like canvas for the touch HUD editor. The visuals intentionally follow
 * the in-game overlay: a faux hotbar, controls at their normalized positions,
 * a dashed selection ring and a draggable bottom-right resize handle.
 */
final class TouchLayoutPreview extends View {
    interface Changes {
        void select(String id);
        void move(String id, float x, float y);
        void resize(String id, float size);
    }

    private final TouchButtonPainter painter = new TouchButtonPainter();
    private final Paint marks = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint guide = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect dash;
    private final List<Placement> placements = new ArrayList<>();
    private final float density;
    private List<Button> buttons = List.of();
    private Map<String, Bitmap> builtins = Map.of();
    private Map<Icon, Bitmap> images = Map.of();
    private String selected;
    private java.util.Set<String> selectedIds = java.util.Set.of();
    private boolean multiSelect;
    private boolean trial;
    private String pressedId;
    private Changes changes;
    private Placement dragging;
    private Placement resizing;
    private Placement edited;
    private Placement sizePreview;
    private int editedIndex = -1;
    private Placement keyboard;
    private boolean editingEnabled;
    private int pointer = -1;
    private float touchX, touchY;
    private float resizeCenterX, resizeCenterY;
    private boolean guideX, guideY;
    private boolean showGrid = true;
    private boolean snapToCenter = true;
    private boolean snapToButtons = true;
    private float dragX, dragY;
    private boolean haptics = true;
    private Viewport viewport = new Viewport(0, 0, 0, 0);

    TouchLayoutPreview(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        dash = new DashPathEffect(new float[] {6 * density, 5 * density}, 0);
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(Math.max(1f, density));
        guide.setColor(0x6686D65D);
    }

    void setEditorPreferences(boolean showGrid, boolean snapToCenter, boolean snapToButtons, boolean haptics) {
        boolean snappingChanged = this.snapToCenter != snapToCenter || this.snapToButtons != snapToButtons;
        this.showGrid = showGrid;
        this.snapToCenter = snapToCenter;
        this.snapToButtons = snapToButtons;
        this.haptics = haptics;
        if (snappingChanged && dragging != null && edited != null) alignDrag();
    }

    void update(List<Button> buttons, String selected, Map<String, Bitmap> builtins,
            Map<Icon, Bitmap> images, boolean enabled, Changes changes, java.util.Set<String> selectedIds, boolean multiSelect, boolean trial) {
        if (!enabled || !this.buttons.equals(buttons)) finishGesture(false);
        if (!this.buttons.equals(buttons)) {
            this.buttons = buttons;
            project();
        }
        this.selected = selected;
        this.selectedIds = selectedIds;
        this.multiSelect = multiSelect;
        this.trial = trial;
        if (!trial) pressedId = null;
        if (!enabled || sizePreview != null && !sizePreview.button().id().equals(selected)) sizePreview = null;
        this.builtins = builtins;
        this.images = images;
        this.changes = changes;
        editingEnabled = enabled;
        invalidate();
    }

    void previewSize(String id, Float size) {
        if (size == null) {
            if (sizePreview != null && sizePreview.button().id().equals(id)) sizePreview = null;
        } else if (editingEnabled && dragging == null && resizing == null && id.equals(selected)) {
            for (Button button : buttons) {
                if (button.id().equals(id)) {
                    sizePreview = TouchLayout.project(button.resize(size), viewport);
                    break;
                }
            }
        }
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        finishGesture(false);
        sizePreview = null;
        viewport = new Viewport(0, 0, w, h);
        keyboard = TouchLayout.softKeyboard(viewport);
        project();
    }

    private void project() {
        placements.clear();
        if (getWidth() <= 0 || getHeight() <= 0) return;
        for (Button button : buttons) placements.add(TouchLayout.project(button, viewport));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (viewport.width() <= 0 || viewport.height() <= 0) return;
        drawBackdrop(canvas);
        drawHotbar(canvas);
        if (edited != null) {
            if (guideX) canvas.drawLine(edited.x(), 0, edited.x(), getHeight(), guide);
            if (guideY) canvas.drawLine(0, edited.y(), getWidth(), edited.y(), guide);
        }

        for (int index = 0; index < placements.size(); index++) {
            Placement placement = index == editedIndex && edited != null ? edited : placements.get(index);
            if (sizePreview != null && sizePreview.button().id().equals(placement.button().id())) placement = sizePreview;
            if (edited != null && dragging != null && selectedIds.contains(placement.button().id())
                    && !placement.button().extra().locked() && index != editedIndex) {
                float dx = edited.button().x() - dragging.button().x();
                float dy = edited.button().y() - dragging.button().y();
                Button b = placement.button();
                placement = TouchLayout.project(b.move(Math.max(0, Math.min(1, b.x() + dx)),
                        Math.max(0, Math.min(1, b.y() + dy))), viewport);
            }
            painter.draw(canvas, placement, false, false, builtins, images);
            if (trial && placement.button().id().equals(pressedId)) {
                marks.setStyle(Paint.Style.FILL);
                marks.setColor(0x5586D65D);
                canvas.drawCircle(placement.x(), placement.y(), placement.diameter() * .5f, marks);
            }
            if (!trial && selectedIds.contains(placement.button().id())) {
                marks.setStyle(Paint.Style.STROKE);
                marks.setStrokeWidth(Math.max(2f, density * 1.5f));
                marks.setPathEffect(dash);
                marks.setColor(0xFFFFFFFF);
                canvas.drawCircle(placement.x(), placement.y(), placement.diameter() * .56f, marks);
                marks.setPathEffect(null);
            }
        }
        Placement selectedPlacement = sizePreview != null ? sizePreview : selectedPlacement();
        if (selectedPlacement != null) {
            float radius = selectedPlacement.diameter() * .56f;
            marks.setStyle(Paint.Style.STROKE);
            marks.setStrokeWidth(Math.max(2f, density * 1.5f));
            marks.setPathEffect(dash);
            marks.setColor(0xFFFFFFFF);
            canvas.drawCircle(selectedPlacement.x(), selectedPlacement.y(), radius, marks);
            marks.setPathEffect(null);
            float hx = handleX(selectedPlacement);
            float hy = handleY(selectedPlacement);
            marks.setStyle(Paint.Style.FILL);
            marks.setColor(0xFF86D65D);
            canvas.drawCircle(hx, hy, 9 * density, marks);
            marks.setStyle(Paint.Style.STROKE);
            marks.setStrokeWidth(Math.max(1.5f, density * 1.2f));
            marks.setColor(0xFFFFFFFF);
            canvas.drawCircle(hx, hy, 9 * density, marks);
            marks.setPathEffect(null);
        }
        painter.draw(canvas, keyboard.x(), keyboard.y(), keyboard.diameter(),
                builtins.get("btn_keyboard"), "键", false);
    }

    private void drawBackdrop(Canvas canvas) {
        marks.setStyle(Paint.Style.FILL);
        marks.setColor(0xFF121816);
        canvas.drawRect(0, 0, getWidth(), getHeight(), marks);
        marks.setColor(0xFF1B2A23);
        canvas.drawRect(0, 0, getWidth(), getHeight() * .60f, marks);
        marks.setColor(0xFF22342B);
        canvas.drawRect(0, getHeight() * .60f, getWidth(), getHeight() * .64f, marks);
        marks.setColor(0xFF151D19);
        canvas.drawRect(0, getHeight() * .64f, getWidth(), getHeight(), marks);
        marks.setStyle(Paint.Style.STROKE);
        marks.setStrokeWidth(Math.max(1f, density));
        if (!showGrid) return;
        marks.setColor(0x12FFFFFF);
        for (int i = 1; i < 10; i++) {
            float x = getWidth() * i / 10f;
            float y = getHeight() * i / 10f;
            canvas.drawLine(x, 0, x, getHeight(), marks);
            canvas.drawLine(0, y, getWidth(), y, marks);
        }
    }

    private void drawHotbar(Canvas canvas) {
        // The preview uses a 480x270 logical GUI, like the reference HUD.
        float unit = getHeight() / 270f;
        float left = getWidth() / 2f - 90 * unit;
        float top = getHeight() - 22 * unit;
        marks.setStyle(Paint.Style.FILL);
        marks.setColor(0xFF323A37);
        canvas.drawRect(left, top, left + 180 * unit, getHeight(), marks);
        marks.setStyle(Paint.Style.STROKE);
        marks.setStrokeWidth(Math.max(1f, density));
        marks.setColor(0xFF66736C);
        for (int i = 0; i < 9; i++) {
            float start = left + i * 20 * unit;
            canvas.drawRect(start, top, start + 20 * unit, getHeight() - 1, marks);
        }
    }

    private Placement selectedPlacement() {
        if (selected == null) return null;
        if (edited != null && edited.button().id().equals(selected)) return edited;
        for (Placement placement : placements) {
            if (placement.button().id().equals(selected)) return placement;
        }
        return null;
    }

    private float handleX(Placement placement) {
        return placement.x() + placement.diameter() * .36f;
    }

    private float handleY(Placement placement) {
        return placement.y() + placement.diameter() * .36f;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (trial) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                Placement hit = TouchLayout.hit(placements, event.getX(), event.getY());
                pressedId = hit == null ? null : hit.button().id();
                invalidate();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                pressedId = null;
                invalidate();
            }
            return true;
        }
        if (!editingEnabled || changes == null || getWidth() <= 0 || getHeight() <= 0) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                sizePreview = null;
                pointer = event.getPointerId(0);
                touchX = event.getX();
                touchY = event.getY();
                Placement selectedPlacement = selectedPlacement();
                if (!multiSelect && selectedPlacement != null && !selectedPlacement.button().extra().locked() && Math.hypot(
                        touchX - handleX(selectedPlacement), touchY - handleY(selectedPlacement)) <= 18 * density) {
                    resizing = selectedPlacement;
                    editedIndex = placements.indexOf(selectedPlacement);
                    resizeCenterX = selectedPlacement.x();
                    resizeCenterY = selectedPlacement.y();
                    if (haptics) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    requestParent(true);
                    return true;
                }
                Placement hit = TouchLayout.hit(placements, touchX, touchY);
                if (hit == null) {
                    changes.select(null);
                    return true;
                }
                changes.select(hit.button().id());
                dragging = hit;
                editedIndex = placements.indexOf(hit);
                guideX = false;
                guideY = false;
                if (haptics) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                requestParent(true);
                return true;
            }
            case MotionEvent.ACTION_MOVE -> {
                int index = event.findPointerIndex(pointer);
                if (index < 0) return true;
                if (resizing != null) {
                    float size = TouchLayout.sizeFromHandle(
                            resizeCenterX, resizeCenterY, event.getX(index), event.getY(index),
                            Math.min(getWidth(), getHeight()), TouchLayout.MIN_SIZE, TouchLayout.MAX_SIZE);
                    edited = TouchLayout.project(resizing.button().resize(size), viewport);
                    invalidate();
                } else if (dragging != null) {
                    dragX = dragging.x() + event.getX(index) - touchX;
                    dragY = dragging.y() + event.getY(index) - touchY;
                    alignDrag();
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.getActionMasked() != MotionEvent.ACTION_POINTER_UP
                        || event.getPointerId(event.getActionIndex()) == pointer) {
                    finishGesture(event.getActionMasked() != MotionEvent.ACTION_CANCEL);
                }
                return true;
            }
            default -> {
                return true;
            }
        }
    }

    private void alignDrag() {
        TouchLayout.DragAlignment result = TouchLayout.alignDrag(dragging, placements, viewport,
                dragX, dragY, 12f * density, snapToCenter, snapToButtons);
        edited = result.placement();
        guideX = result.snappedX();
        guideY = result.snappedY();
    }

    private void finishGesture(boolean commit) {
        if (pointer == -1) return;
        Placement result = edited;
        boolean wasResizing = resizing != null;
        
        dragging = null;
        resizing = null;
        edited = null;
        editedIndex = -1;
        pointer = -1;
        guideX = false;
        guideY = false;
        requestParent(false);
        invalidate();
        if (commit && result != null) {
            Button button = result.button();
            if (wasResizing) changes.resize(button.id(), button.size());
            else changes.move(button.id(), button.x(), button.y());
        }
    }

    private void requestParent(boolean disallow) {
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(disallow);
    }
}
