package org.echoreborn.display;

import android.content.res.AssetManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import org.echoreborn.display.core.ui.Painter;

/** {@link Painter} backed by an Android Canvas. Objects are reused; no per-frame allocation beyond strings. */
final class AndroidPainter implements Painter {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final Typeface light, regular, medium;
    private Canvas canvas;
    private final Paint coverPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    void cover(android.graphics.Bitmap bitmap, float x, float y, float size) {
        rect.set(x, y, x + size, y + size);
        canvas.drawBitmap(bitmap, null, rect, coverPaint);
    }

    void picture(android.graphics.Bitmap bitmap, float x, float y, float w, float h) {
        rect.set(x, y, x + w, y + h);
        canvas.drawBitmap(bitmap, null, rect, coverPaint);
    }

    AndroidPainter(AssetManager assets) {
        light = load(assets, "fonts/jost-300.ttf");
        regular = load(assets, "fonts/jost-400.ttf");
        medium = load(assets, "fonts/jost-500.ttf");
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        text.setTextAlign(Paint.Align.LEFT);
    }

    private static Typeface load(AssetManager assets, String file) {
        try {
            return Typeface.createFromAsset(assets, file);
        } catch (RuntimeException e) {
            return Typeface.SANS_SERIF;
        }
    }

    void setCanvas(Canvas canvas) {
        this.canvas = canvas;
    }

    @Override public void fillRect(float l, float t, float r, float b, int c) {
        fill.setColor(c);
        canvas.drawRect(l, t, r, b, fill);
    }

    @Override public void fillRoundRect(float l, float t, float r, float b, float rad, int c) {
        fill.setColor(c);
        rect.set(l, t, r, b);
        canvas.drawRoundRect(rect, rad, rad, fill);
    }

    @Override public void strokeRoundRect(float l, float t, float r, float b, float rad, float w, int c) {
        stroke.setColor(c);
        stroke.setStrokeWidth(w);
        rect.set(l, t, r, b);
        canvas.drawRoundRect(rect, rad, rad, stroke);
    }

    @Override public void line(float x1, float y1, float x2, float y2, float w, int c) {
        stroke.setColor(c);
        stroke.setStrokeWidth(w);
        canvas.drawLine(x1, y1, x2, y2, stroke);
    }

    @Override public void circle(float cx, float cy, float r, float w, int c) {
        if (w <= 0) {
            fill.setColor(c);
            canvas.drawCircle(cx, cy, r, fill);
        } else {
            stroke.setColor(c);
            stroke.setStrokeWidth(w);
            canvas.drawCircle(cx, cy, r, stroke);
        }
    }

    @Override public void arc(float cx, float cy, float r, float start, float sweep, float w, int c) {
        stroke.setColor(c);
        stroke.setStrokeWidth(w);
        rect.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(rect, start, sweep, false, stroke);
    }

    @Override public void poly(float[] xy, boolean closed, float w, int c) {
        path.reset();
        path.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
        if (closed || w <= 0) path.close();
        if (w <= 0) {
            fill.setColor(c);
            canvas.drawPath(path, fill);
        } else {
            stroke.setColor(c);
            stroke.setStrokeWidth(w);
            canvas.drawPath(path, stroke);
        }
    }

    private void font(float size, Weight w, float tracking) {
        text.setTypeface(w == Weight.LIGHT ? light : w == Weight.MEDIUM ? medium : regular);
        text.setTextSize(size);
        text.setLetterSpacing(tracking);
    }

    @Override public void text(String s, float x, float baseline, float size, Weight w, int c, int align, float tracking) {
        font(size, w, tracking);
        text.setColor(c);
        float width = align == LEFT ? 0 : text.measureText(s);
        float dx = align == CENTER ? -width / 2 : align == RIGHT ? -width : 0;
        canvas.drawText(s, x + dx, baseline, text);
    }

    @Override public float measure(String s, float size, Weight w, float tracking) {
        font(size, w, tracking);
        return text.measureText(s);
    }

    @Override public void save() {
        canvas.save();
    }

    @Override public void clip(float l, float t, float r, float b) {
        canvas.clipRect(l, t, r, b);
    }

    @Override public void translate(float dx, float dy) {
        canvas.translate(dx, dy);
    }

    @Override public void restore() {
        canvas.restore();
    }
}
