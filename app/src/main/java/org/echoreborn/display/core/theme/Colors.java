package org.echoreborn.display.core.theme;

/** Colour maths on packed ARGB ints. */
public final class Colors {
    private Colors() {}

    public static int mix(int from, int to, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int a = Math.round(ch(from, 24) + (ch(to, 24) - ch(from, 24)) * t);
        int r = Math.round(ch(from, 16) + (ch(to, 16) - ch(from, 16)) * t);
        int g = Math.round(ch(from, 8) + (ch(to, 8) - ch(from, 8)) * t);
        int b = Math.round(ch(from, 0) + (ch(to, 0) - ch(from, 0)) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static int withAlpha(int color, float alpha) {
        int a = Math.round(Math.max(0f, Math.min(1f, alpha)) * 255f);
        return (a << 24) | (color & 0x00FFFFFF);
    }

    private static int ch(int c, int shift) {
        return (c >>> shift) & 0xFF;
    }

    /** WCAG relative luminance. */
    public static double luminance(int c) {
        return 0.2126 * lin(ch(c, 16)) + 0.7152 * lin(ch(c, 8)) + 0.0722 * lin(ch(c, 0));
    }

    private static double lin(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    /** WCAG contrast ratio between two opaque colours. */
    public static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        double hi = Math.max(la, lb), lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }
}
