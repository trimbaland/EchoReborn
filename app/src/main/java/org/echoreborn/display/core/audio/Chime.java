package org.echoreborn.display.core.audio;

/**
 * The alarm: a short music-box tune, then a rest. Made here from sine waves, so there
 * is no recording to license or ship.
 *
 * Kept soft by three things: nothing above {@link #HIGHEST} Hz carries any weight, each
 * note swells in and dies away like a struck bar, and the first rounds are quieter. The
 * rest at the end is what lets "Hey Pepe" be heard; see tools/wake/train/alarm_test.py.
 */
public final class Chime {
    public static final int RATE = 22050;
    /** One round, tune and rest together. */
    public static final int LENGTH = RATE * 48 / 10;
    /** The top note's pitch, a G. The old alarm's notes went up to 1319 Hz, held at full strength. */
    static final double HIGHEST = 784;
    private static final double PEAK = .8, FADE_FROM = 2.0, FADE = .5;

    /** Start in seconds, pitch in Hz, strength. Lower notes underneath are quiet company for the tune. */
    private static final double[][] TUNE = {
            {0, 392.0, .8}, {.2, 523.3, .85}, {.4, 659.3, .95}, {.6, 784.0, .9},
            {1.0, 659.3, .85}, {1.2, 587.3, .8}, {1.4, 523.3, .95},
            {0, 261.6, .35}, {.6, 329.6, .3}, {1.0, 349.2, .3}, {1.4, 329.6, .35}};

    private Chime() { }

    public static short[] pcm() { return pcm(TUNE, .32); }

    /** @param ring seconds for a note to die to about a third */
    static short[] pcm(double[][] tune, double ring) {
        double[] mix = new double[LENGTH];
        double top = 0;
        for (double[] note : tune) {
            int from = (int) (note[0] * RATE);
            double w = 2 * Math.PI * note[1];
            for (int i = from; i < LENGTH; i++) {
                double t = (i - from) / (double) RATE;
                double swell = t < .012 ? .5 - .5 * Math.cos(Math.PI * t / .012) : 1;
                // The bar itself, a little of its octave, and a brief touch of the mallet.
                mix[i] += note[2] * swell * (Math.sin(w * t) * Math.exp(-t / ring)
                        + .1 * Math.sin(2 * w * t) * Math.exp(-t / (ring * .45))
                        + .05 * Math.sin(4 * w * t) * Math.exp(-t / .05));
            }
        }
        for (int i = 0; i < LENGTH; i++) {
            double t = i / (double) RATE;
            if (t > FADE_FROM) mix[i] *= Math.max(0, 1 - (t - FADE_FROM) / FADE);
            top = Math.max(top, Math.abs(mix[i]));
        }
        short[] out = new short[LENGTH];
        for (int i = 0; i < LENGTH; i++) out[i] = (short) (mix[i] / top * PEAK * Short.MAX_VALUE);
        return out;
    }

    /** How loud a round is, 0 to 1 of the alarm level: a gentle start, full by the fourth, so it still carries to the next room. */
    public static float volume(int round) { return Math.min(1, .4f + .2f * Math.max(0, round)); }
}
