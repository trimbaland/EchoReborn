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
        unit = getHeight() / 480f;
        int level = canvas.save();
        canvas.scale(unit, unit);
        painter.setCanvas(canvas);
        try {
            if (fault) { fault = false; throw new IllegalStateException("Test fault"); }
            ui.tick();
            ui.draw(painter, getWidth() / unit, 480f);
            failures = 0;
        } catch (RuntimeException e) {
            // One bad screen must not take the clock and timers with it. Go home; if even that fails, show the time.
            Recovery.note(getContext(), "Drawing " + ui.screen(), e);
            canvas.restoreToCount(level); level = canvas.save(); canvas.scale(unit, unit);
            ui.recover();
            if (++failures > 2) plainClock();
            else postInvalidate();
        }
        canvas.restoreToCount(level);
        if (frameListener != null) frameListener.onFrameDrawn();
        removeCallbacks(frame);
        if (active) postDelayed(frame, ui.nextRedrawDelay());
    }

    private int failures;
    /** Set by the emulator check only. */
    boolean fault;
    private void plainClock() {
        float w = getWidth() / unit;
        painter.fillRect(0, 0, w, 480, 0xff24251f);
        String now = android.text.format.DateFormat.getTimeFormat(getContext()).format(new java.util.Date());
        painter.text(now, w / 2, 290, 150, org.echoreborn.display.core.ui.Painter.Weight.LIGHT, 0xffefe7d8, org.echoreborn.display.core.ui.Painter.CENTER, 0);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (ui == null) return false;
        float x = e.getX() / unit, y = e.getY() / unit;
        try {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: ui.onDown(x, y); break;
                case MotionEvent.ACTION_MOVE: ui.onMove(x, y); break;
                case MotionEvent.ACTION_UP: ui.onUp(x, y); performClick(); break;
                case MotionEvent.ACTION_CANCEL: ui.onCancel(); break;
                default: break;
            }
        } catch (RuntimeException problem) {
            Recovery.note(getContext(), "Touch on " + ui.screen(), problem);
            ui.recover();
            invalidate();
        }
        return true;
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
