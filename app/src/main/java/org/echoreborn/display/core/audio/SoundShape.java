package org.echoreborn.display.core.audio;

/**
 * How much each part of the sound is raised or lowered, in decibels, for each
 * choice in Settings → Music → Sound. The Echo Show 5 has one speaker about
 * 4 cm across: it cannot produce deep bass, and asking for it only makes the
 * rest rattle, so both shapes take the deepest notes out. The curves are
 * chosen from that and from reviews of the speaker, not measured on one.
 */
public final class SoundShape {
    private SoundShape() {}
    public static final int ORIGINAL = 0, FULLER = 1, CLEARER = 2, COUNT = 3;

    /** Pairs of frequency (Hz) and gain (dB), joined by straight lines over pitch. */
    private static final float[][] CURVES = {
        {1000, 0},
        {50, -9, 80, -3, 120, 4, 200, 4.5f, 320, 2, 600, 0, 2000, 0, 5000, 1, 10000, 2.5f},
        {50, -9, 100, -4, 200, -2.5f, 350, -3, 700, -0.5f, 1500, 1, 3000, 3.5f, 5000, 3, 9000, 2.5f, 16000, 2},
    };

    /**
     * Cuts always apply in full. Boosts shrink above half volume, where the
     * speaker has little left to give and would distort instead.
     */
    public static float gain(int shape, float hz, int volumePercent) {
        float g = curve(CURVES[shape < 0 || shape >= COUNT ? ORIGINAL : shape], hz);
        return g <= 0 ? g : g * boost(volumePercent);
    }
    /** 1 up to half volume, falling to 0.3 at full. An unknown volume counts as full. */
    static float boost(int volumePercent) {
        if (volumePercent < 0) return 0.3f;
        return 1 - 0.7f * Math.max(0, Math.min(1, (volumePercent - 50) / 50f));
    }
    private static float curve(float[] c, float hz) {
        if (hz <= c[0]) return c[1];
        for (int i = 2; i < c.length; i += 2)
            if (hz <= c[i]) {
                double at = Math.log(hz / c[i - 2]) / Math.log(c[i] / c[i - 2]);
                return (float) (c[i - 1] + at * (c[i + 1] - c[i - 1]));
            }
        return c[c.length - 1];
    }

    /** Upper edges of the bands, evenly spaced in pitch from 50 Hz to 20 kHz. */
    public static float[] edges(int bands) {
        float[] e = new float[bands];
        for (int i = 0; i < bands; i++) e[i] = (float) (50 * Math.pow(400, i / (double) (bands - 1)));
        return e;
    }
    /** The pitch in the middle of a band, where its gain is read. */
    public static float middle(float[] edges, int band) { return band == 0 ? edges[0] : (float) Math.sqrt(edges[band - 1] * edges[band]); }
}
