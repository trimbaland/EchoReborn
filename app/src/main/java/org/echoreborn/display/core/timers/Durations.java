package org.echoreborn.display.core.timers;

/** Formatting helpers for countdowns. */
public final class Durations {
    private Durations() {}

    /** "4:05", "12:00", "1:02:03". */
    public static String clock(long totalSeconds) {
        long s = Math.max(0, totalSeconds);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (h > 0) return h + ":" + two(m) + ":" + two(sec);
        return m + ":" + two(sec);
    }

    private static String two(long v) {
        return v < 10 ? "0" + v : String.valueOf(v);
    }
}
