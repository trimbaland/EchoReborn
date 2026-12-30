package org.echoreborn.display.core.ui;

/**
 * Line icons drawn from primitives on a 24-unit grid, so they stay crisp at
 * any size and need no image assets. One consistent stroke weight throughout.
 */
public final class Icons {
    public enum Icon { MUSIC, BULB, MIC, TIMER, LIST, SLIDERS, BACK, PLUS, MINUS, CLOSE, PAUSE, PLAY, CHECK, SKIP_NEXT, SKIP_PREV, BOOK, SUN, PLUG, POT, RADIO, PHONE, BELL, HEART, HEART_FULL }

    private Icons() {}

    /** Draws an icon centred on (cx, cy), size = box edge in logical px. */
    public static void draw(Painter p, Icon icon, float cx, float cy, float size, float stroke, int c) {
        final float s = size / 24f;
        final float ox = cx - size / 2f, oy = cy - size / 2f;
        G g = new G(p, ox, oy, s, stroke, c);
        switch (icon) {
            case SUN:
                g.circle(12,12,5);
                for(int i=0;i<8;i++){double a=i*Math.PI/4;g.line(12+(float)Math.cos(a)*8,12+(float)Math.sin(a)*8,12+(float)Math.cos(a)*11,12+(float)Math.sin(a)*11);}
                break;
            case MUSIC:
                g.circle(7, 18, 3);
                g.circle(17, 16, 3);
                g.line(10, 18, 10, 5.5f);
                g.line(20, 16, 20, 3.5f);
                g.line(10, 5.5f, 20, 3.5f);
                g.line(10, 9.5f, 20, 7.5f);
                break;
            case BULB:
                g.arc(12, 9.5f, 6.5f, 135, 270);
                g.line(7.4f, 14.1f, 9.5f, 17);
                g.line(16.6f, 14.1f, 14.5f, 17);
                g.line(9.5f, 17, 14.5f, 17);
                g.line(9.8f, 19.8f, 14.2f, 19.8f);
                g.line(10.8f, 22.2f, 13.2f, 22.2f);
                break;
            case MIC:
                g.roundRect(9, 2.5f, 15, 14.5f, 3);
                g.arc(12, 11.5f, 6.5f, 0, 180);
                g.line(12, 18, 12, 21.5f);
                g.line(8.5f, 21.5f, 15.5f, 21.5f);
                break;
            case TIMER:
                g.circle(12, 13.5f, 8);
                g.line(12, 13.5f, 12, 9);
                g.line(12, 13.5f, 15, 15.5f);
                g.line(10, 2.5f, 14, 2.5f);
                g.line(12, 2.5f, 12, 5.5f);
                break;
            case BOOK:
                g.poly(false, 12, 6, 5, 4, 3, 5, 3, 19, 5, 18, 12, 20, 19, 18, 21, 19, 21, 5, 19, 4, 12, 6, 12, 20);
                break;
            case RADIO:
                g.roundRect(3, 9, 21, 20.5f, 2.5f);
                g.line(6.5f, 9, 17.5f, 3.5f);
                g.circle(8.5f, 14.8f, 2.6f);
                g.line(14, 13, 18, 13);
                g.line(14, 16.5f, 18, 16.5f);
                break;
            case PHONE:
                g.roundRect(6.5f, 2.5f, 17.5f, 21.5f, 2.5f);
                g.line(10.8f, 18.4f, 13.2f, 18.4f);
                break;
            case HEART_FULL:
                // Filled with strokes, since the painter fills only circles and rectangles.
                for (float k = .85f; k > .1f; k -= .15f) heart(g, k);
                heart(g, 1); break;
            case HEART: heart(g, 1); break;
            case BELL:
                g.poly(false, 4, 17.5f, 6, 15, 6, 10.5f, 7.6f, 7, 12, 5, 16.4f, 7, 18, 10.5f, 18, 15, 20, 17.5f, 4, 17.5f);
                g.line(12, 5, 12, 3);
                g.line(10.3f, 20.6f, 13.7f, 20.6f);
                break;
            case PLUG:
                g.roundRect(5.5f, 8.5f, 18.5f, 16, 3);
                g.line(9, 8.5f, 9, 3.5f);
                g.line(15, 8.5f, 15, 3.5f);
                g.line(12, 16, 12, 21.5f);
                break;
            case POT:
                g.line(3.5f, 9, 20.5f, 9);
                g.poly(false, 5.5f, 9, 5.5f, 17.5f, 7.5f, 19.5f, 16.5f, 19.5f, 18.5f, 17.5f, 18.5f, 9);
                g.line(9, 5.8f, 15, 5.8f);
                g.line(12, 5.8f, 12, 4);
                g.line(2, 12.5f, 5.5f, 12.5f);
                g.line(18.5f, 12.5f, 22, 12.5f);
                break;
            case LIST:
                g.dot(5, 7, 1.3f);
                g.dot(5, 12, 1.3f);
                g.dot(5, 17, 1.3f);
                g.line(9.5f, 7, 20, 7);
                g.line(9.5f, 12, 20, 12);
                g.line(9.5f, 17, 20, 17);
                break;
            case SLIDERS:
                g.line(4, 8, 6.6f, 8);
                g.circle(9, 8, 2.4f);
                g.line(11.4f, 8, 20, 8);
                g.line(4, 16, 12.6f, 16);
                g.circle(15, 16, 2.4f);
                g.line(17.4f, 16, 20, 16);
                break;
            case BACK:
                g.poly(false, 15, 4.5f, 7.5f, 12, 15, 19.5f);
                break;
            case PLUS:
                g.line(12, 5, 12, 19);
                g.line(5, 12, 19, 12);
                break;
            case MINUS:
                g.line(5, 12, 19, 12);
                break;
            case CLOSE:
                g.line(6.5f, 6.5f, 17.5f, 17.5f);
                g.line(17.5f, 6.5f, 6.5f, 17.5f);
                break;
            case PAUSE:
                g.line(9, 6, 9, 18);
                g.line(15, 6, 15, 18);
                break;
            case PLAY:
                g.poly(true, 8.5f, 5.5f, 18.5f, 12, 8.5f, 18.5f);
                break;
            case SKIP_NEXT:
                g.poly(true, 6, 6, 15, 12, 6, 18);
                g.line(18, 6, 18, 18);
                break;
            case SKIP_PREV:
                g.poly(true, 18, 6, 9, 12, 18, 18);
                g.line(6, 6, 6, 18);
                break;
            case CHECK:
                g.poly(false, 5, 12.5f, 10, 17.5f, 19, 7);
                break;
        }
    }

    /** Scaled drawing helper. */
    /** Drawn about its middle, at this fraction of full size. */
    private static void heart(G g, float k) {
        float[] at = {12, 20.2f, 4.4f, 12.6f, 3.2f, 10, 3.4f, 7.2f, 5.2f, 5.2f, 7.8f, 4.6f, 10.2f, 5.4f, 12, 7.6f, 13.8f, 5.4f, 16.2f, 4.6f, 18.8f, 5.2f, 20.6f, 7.2f, 20.8f, 10, 19.6f, 12.6f};
        for (int i = 0; i < at.length; i += 2) { at[i] = 12 + (at[i] - 12) * k; at[i + 1] = 11.8f + (at[i + 1] - 11.8f) * k; }
        g.poly(true, at);
    }

    private static final class G {
        final Painter p;
        final float ox, oy, s, w;
        final int c;

        G(Painter p, float ox, float oy, float s, float w, int c) {
            this.p = p; this.ox = ox; this.oy = oy; this.s = s; this.w = w; this.c = c;
        }

        float x(float v) { return ox + v * s; }
        float y(float v) { return oy + v * s; }

        void line(float x1, float y1, float x2, float y2) { p.line(x(x1), y(y1), x(x2), y(y2), w, c); }
        void circle(float cx, float cy, float r) { p.circle(x(cx), y(cy), r * s, w, c); }
        void dot(float cx, float cy, float r) { p.circle(x(cx), y(cy), Math.max(r * s, w * 0.75f), 0, c); }
        void arc(float cx, float cy, float r, float a, float sweep) { p.arc(x(cx), y(cy), r * s, a, sweep, w, c); }
        void roundRect(float l, float t, float r, float b, float rad) { p.strokeRoundRect(x(l), y(t), x(r), y(b), rad * s, w, c); }

        void poly(boolean closed, float... pts) {
            float[] out = new float[pts.length];
            for (int i = 0; i < pts.length; i += 2) { out[i] = x(pts[i]); out[i + 1] = y(pts[i + 1]); }
            p.poly(out, closed, w, c);
        }
    }
}
