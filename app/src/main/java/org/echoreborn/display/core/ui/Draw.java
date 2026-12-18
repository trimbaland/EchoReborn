package org.echoreborn.display.core.ui;

/** Text helpers shared by all screens. */
public final class Draw {
    private Draw() {}

    /**
     * Draws numbers with fixed-width digit cells so countdowns do not jitter as
     * digits change. Non-digits use their natural width.
     * @return the drawn width.
     */
    public static float tabular(Painter p, String s, float x, float baseline, float size,
                                Painter.Weight w, int color, int align) {
        float cell = p.measure("0", size, w, 0);
        for (char d = '1'; d <= '9'; d++) cell = Math.max(cell, p.measure(String.valueOf(d), size, w, 0));
        float total = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            total += Character.isDigit(c) ? cell : p.measure(String.valueOf(c), size, w, 0);
        }
        float cx = align == Painter.CENTER ? x - total / 2f : align == Painter.RIGHT ? x - total : x;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            String ch = String.valueOf(c);
            if (Character.isDigit(c)) {
                p.text(ch, cx + cell / 2f, baseline, size, w, color, Painter.CENTER, 0);
                cx += cell;
            } else {
                float cw = p.measure(ch, size, w, 0);
                p.text(ch, cx, baseline, size, w, color, Painter.LEFT, 0);
                cx += cw;
            }
        }
        return total;
    }

    /** Shortens text with an ellipsis to fit maxWidth. */
    public static String fit(Painter p, String s, float size, Painter.Weight w, float tracking, float maxWidth) {
        if (p.measure(s, size, w, tracking) <= maxWidth) return s;
        String e = "…";
        int lo = 0, hi = s.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (p.measure(s.substring(0, mid).trim() + e, size, w, tracking) <= maxWidth) lo = mid; else hi = mid - 1;
        }
        return s.substring(0, lo).trim() + e;
    }

    /** Largest font size (<= size) at which s fits maxWidth. */
    public static float shrinkToFit(Painter p, String s, float size, Painter.Weight w, float tracking,
                                    float maxWidth, float minSize) {
        float sz = size;
        while (sz > minSize && p.measure(s, sz, w, tracking) > maxWidth) sz -= 1f;
        return sz;
    }
}
