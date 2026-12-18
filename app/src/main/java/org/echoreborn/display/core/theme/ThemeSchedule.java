package org.echoreborn.display.core.theme;

/**
 * Maps a minute of the day to a palette. Each palette has a start minute;
 * a palette runs until the next start (wrapping past midnight).
 */
public final class ThemeSchedule {
    /** Default starts: morning 06:00, day 10:00, evening 17:00, night 22:00. */
    public static final int[] DEFAULT_STARTS = {6 * 60, 10 * 60, 17 * 60, 22 * 60};

    private ThemeSchedule() {}

    public static int phaseAt(int minuteOfDay, int[] starts) {
        int m = ((minuteOfDay % 1440) + 1440) % 1440;
        int best = -1, bestStart = -1;
        int latest = -1, latestStart = -1;
        for (int i = 0; i < starts.length; i++) {
            int s = starts[i];
            if (s <= m && s > bestStart) { best = i; bestStart = s; }
            if (s > latestStart) { latest = i; latestStart = s; }
        }
        // Before the earliest start of the day: still in the last phase of yesterday.
        return best >= 0 ? best : latest;
    }

    /** Minutes until the phase could next change (minimum 1). */
    public static int minutesUntilNextChange(int minuteOfDay, int[] starts) {
        int m = ((minuteOfDay % 1440) + 1440) % 1440;
        int best = Integer.MAX_VALUE;
        for (int s : starts) {
            int d = ((s - m) % 1440 + 1440) % 1440;
            if (d == 0) d = 1440;
            best = Math.min(best, d);
        }
        return Math.max(1, best);
    }

    /** True if starts are strictly increasing and within a day. */
    public static boolean isValid(int[] starts) {
        if (starts == null || starts.length != 4) return false;
        for (int i = 0; i < starts.length; i++) {
            if (starts[i] < 0 || starts[i] >= 1440) return false;
            if (i > 0 && starts[i] <= starts[i - 1]) return false;
        }
        return true;
    }
}
