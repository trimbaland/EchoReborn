package org.echoreborn.display.core.ui;

/**
 * Minimal drawing surface. Implemented by Android's Canvas (on device) and by
 * Java2D (the desktop preview renderer), so every screen is drawn by exactly
 * the same layout code in both places.
 *
 * Coordinates are logical pixels: the screen is always 480 units tall and at
 * least 800 units wide. Angles are degrees clockwise from 3 o'clock.
 * Strokes use round caps and joins.
 */
public interface Painter {
    enum Weight { LIGHT, REGULAR, MEDIUM }

    int LEFT = 0, CENTER = 1, RIGHT = 2;

    void fillRect(float l, float t, float r, float b, int color);

    void fillRoundRect(float l, float t, float r, float b, float radius, int color);

    void strokeRoundRect(float l, float t, float r, float b, float radius, float width, int color);

    void line(float x1, float y1, float x2, float y2, float width, int color);

    /** Filled when strokeWidth <= 0. */
    void circle(float cx, float cy, float radius, float strokeWidth, int color);

    void arc(float cx, float cy, float radius, float startDeg, float sweepDeg, float width, int color);

    /** Polyline/polygon from x,y pairs. Filled when strokeWidth <= 0 (implies closed). */
    void poly(float[] xy, boolean closed, float strokeWidth, int color);

    /** Draws text with its baseline at y. Tracking is in em units (0.05 = 5%). */
    void text(String s, float x, float baseline, float size, Weight weight, int color, int align, float tracking);

    float measure(String s, float size, Weight weight, float tracking);

    void save();

    void clip(float l, float t, float r, float b);

    void translate(float dx, float dy);

    void restore();
}
