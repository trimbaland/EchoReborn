package org.echoreborn.display;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;

import org.echoreborn.display.core.ui.AppUi;

/**
 * A single custom-drawn view for the whole interface. Redraws only when the
 * displayed content changes (see {@link AppUi#nextRedrawDelay()}): once a
 * minute for the clock, once a second only while a countdown is visible.
 */
final class DisplayView extends View {
    interface FrameListener { void onFrameDrawn(); }

    private final AndroidPainter painter;
    private AppUi ui;
    private FrameListener frameListener;
    private float unit = 1f;
    private boolean active;
    private final Runnable frame = this::invalidate;

    DisplayView(Context context) {
        super(context);
        painter = new AndroidPainter(context.getAssets());
        setFocusable(true);
        setContentDescription(context.getString(R.string.app_name));
    }

    void bind(AppUi ui, FrameListener listener) {
        this.ui = ui;
        this.frameListener = listener;
    }

    /** Starts or stops scheduled redraws (activity resume/pause). */
    void setActive(boolean active) {
        this.active = active;
        removeCallbacks(frame);
        if (active) invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (ui == null || getHeight() == 0) return;
        ui.tick();
        unit = getHeight() / 480f;
        canvas.save();
        canvas.scale(unit, unit);
        painter.setCanvas(canvas);
        ui.draw(painter, getWidth() / unit, 480f);
        canvas.restore();
        if (frameListener != null) frameListener.onFrameDrawn();
        removeCallbacks(frame);
        if (active) postDelayed(frame, ui.nextRedrawDelay());
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (ui == null) return false;
        float x = e.getX() / unit, y = e.getY() / unit;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: ui.onDown(x, y); return true;
            case MotionEvent.ACTION_MOVE: ui.onMove(x, y); return true;
            case MotionEvent.ACTION_UP: ui.onUp(x, y); performClick(); return true;
            case MotionEvent.ACTION_CANCEL: ui.onCancel(); return true;
            default: return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(frame);
        super.onDetachedFromWindow();
    }
}
