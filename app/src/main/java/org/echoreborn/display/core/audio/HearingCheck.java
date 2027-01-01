package org.echoreborn.display.core.audio;

import java.util.Locale;

/**
 * What a few seconds of microphone sound say about hearing over music: how
 * loud each channel is, whether it is overloaded, and how much of the music
 * could be taken out of one channel by predicting it from another. Works on a
 * short recording in memory, which is then thrown away; only numbers leave.
 */
public final class HearingCheck {
    private HearingCheck() {}
    private static final int TAPS = 256, LEAD = 32;

    /** One channel out of an interleaved recording. */
    static float[] channel(short[] all, int length, int channels, int which) {
        float[] x = new float[length / channels];
        for (int i = 0; i < x.length; i++) x[i] = all[i * channels + which];
        return x;
    }
    static double rms(float[] x, int from) {
        double sum = 0; for (int i = from; i < x.length; i++) sum += x[i] * (double) x[i];
        return x.length <= from ? 0 : Math.sqrt(sum / (x.length - from));
    }
    /** Share of samples at the very end of the scale, where sound is cut off. */
    static double clipped(float[] x) {
        int n = 0; for (float v : x) if (Math.abs(v) >= 32700) n++;
        return x.length == 0 ? 0 : n / (double) x.length;
    }
    /**
     * Decibels by which {@code wanted} gets quieter once all that can be
     * predicted from {@code from} is taken out. Learns on the first 60% and is
     * measured on the rest. Identical channels say nothing about cancelling, so
     * the caller must look at {@link #same} first.
     */
    static double removable(float[] wanted, float[] from) {
        int n = Math.min(wanted.length, from.length), measureFrom = n * 6 / 10;
        double[] w = new double[TAPS]; double power = 1, before = 0, after = 0;
        for (int i = TAPS; i + LEAD < n; i++) {
            double in = from[i + LEAD], out = from[i + LEAD - TAPS]; // LEAD: the reference may arrive a little later
            power += in * in - (i == TAPS ? 0 : out * out);
            if (i == TAPS) { power = 1; for (int k = 0; k < TAPS; k++) { double v = from[i + LEAD - k]; power += v * v; } }
            double guess = 0; for (int k = 0; k < TAPS; k++) guess += w[k] * from[i + LEAD - k];
            double left = wanted[i] - guess, step = .3 * left / (power + TAPS * 100.0);
            for (int k = 0; k < TAPS; k++) w[k] += step * from[i + LEAD - k];
            if (i >= measureFrom) { before += wanted[i] * (double) wanted[i]; after += left * left; }
        }
        return before == 0 ? 0 : 10 * Math.log10(before / Math.max(after, 1e-9));
    }
    static boolean same(float[] a, float[] b) {
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) return false;
        return true;
    }

    /** One line of plain numbers, the same in every language. */
    public static String describe(String name, short[] all, int length, int channels) {
        StringBuilder s = new StringBuilder(name).append(": ");
        float[] first = channel(all, length, channels, 0);
        for (int c = 0; c < channels; c++) {
            float[] x = c == 0 ? first : channel(all, length, channels, c);
            if (c > 0) s.append(" | ");
            s.append(String.format(Locale.ROOT, "ch%d %.0f", c, rms(x, 0)));
            if (clipped(x) > 0) s.append(String.format(Locale.ROOT, " (cut off %.1f%%)", 100 * clipped(x)));
            if (c > 0) s.append(same(first, x) ? " same" : String.format(Locale.ROOT, " removes %.0f dB", removable(first, x)));
        }
        return s.toString();
    }
}
