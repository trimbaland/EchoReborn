package org.echoreborn.display.core.audio;

import java.util.Random;

/**
 * The alarm: a few seconds of gentle flamenco guitar, then a rest. An original phrase over
 * the Andalusian cadence (A minor, G, F, E), chosen by the owner on 31 December 2026. It is
 * worked out here, string by string, so there is no recording to license or ship.
 *
 * The low, dull strings keep it soft, and so do quieter first rounds. The rest at the
 * end is what lets "Hey Pepe" be heard; see tools/wake/train/alarm_test.py.
 */
public final class Chime {
    public static final int RATE = 22050;
    /** One round: 3.6 seconds of tune and as much rest. With a shorter rest "Hey Pepe" was missed more than over the old beeps. */
    public static final int LENGTH = RATE * 72 / 10;
    private static final double PEAK = .8, FADE_FROM = 3.0, FADE = .6, BEAT = .12, CHORD = .72, STRUM = 2.16;

    /** Picked one string at a time, as piano key numbers (69 is the A at 440 Hz). */
    private static final int[][] PICKED = {{57, 64, 69, 72, 69, 64}, {55, 62, 67, 71, 67, 62}, {53, 60, 65, 69, 65, 60}};
    private static final int[] LAST = {52, 59, 64, 68, 71};

    private Chime() { }

    public static short[] pcm() {
        double[] mix = new double[LENGTH], string = new double[LENGTH];
        for (int c = 0; c < PICKED.length; c++) for (int i = 0; i < PICKED[c].length; i++)
            pluck(mix, string, c * CHORD + i * BEAT, PICKED[c][i], i == 0 ? .8 : i == 3 ? 1 : .6, 2.2, .75);
        for (int i = 0; i < LAST.length; i++)
            pluck(mix, string, STRUM + i * .035, LAST[i], i == LAST.length - 1 ? .8625 : .6, 2.6, 1);

        double soft = 0, top = 0;
        for (int i = 0; i < LENGTH; i++) {
            double t = i / (double) RATE;
            soft += .8 * (mix[i] - soft);
            mix[i] = t > FADE_FROM ? soft * Math.max(0, 1 - (t - FADE_FROM) / FADE) : soft;
            top = Math.max(top, Math.abs(mix[i]));
        }
        short[] out = new short[LENGTH];
        for (int i = 0; i < LENGTH; i++) out[i] = (short) (mix[i] / top * PEAK * Short.MAX_VALUE);
        return out;
    }

    /**
     * One nylon string (Karplus and Strong's method): a soft burst of noise goes round and
     * round a loop as long as the note's wave, losing a little of its edge each time.
     *
     * @param ring seconds to fall by 60 dB
     * @param held seconds before the finger comes off
     */
    private static void pluck(double[] mix, double[] y, double at, int key, double strength, double ring, double held) {
        double hz = 440 * Math.pow(2, (key - 69) / 12.0), loop = RATE / hz - .5, loss = Math.pow(10, -3 / (hz * ring));
        int n = (int) loop, size = n + 1, start = (int) (at * RATE);
        double part = loop - n;

        double[] noise = new double[size], burst = new double[size];
        Random random = new Random(key * 31L); // the same every time
        double low = 0, mean = 0, top = 0;
        for (int pass = 0; pass < 4; pass++) for (int i = 0; i < size; i++) {
            low += .42 * ((pass == 0 ? random.nextDouble() * 2 - 1 : noise[i]) - low);
            noise[i] = low;
        }
        int finger = (int) (n * .28); // how far along the string it is plucked
        for (int i = 0; i < size; i++) { burst[i] = noise[i] - noise[(i + size - finger) % size]; mean += burst[i] / size; }
        for (int i = 0; i < size; i++) { burst[i] -= mean; top = Math.max(top, Math.abs(burst[i])); }

        int end = Math.min(mix.length - start, (int) ((held + .6) * RATE));
        for (int i = 0; i < end; i++) {
            double a = i >= n ? y[i - n] : 0, b = i > n ? y[i - n - 1] : 0, c = i > n + 1 ? y[i - n - 2] : 0;
            y[i] = (i < size ? burst[i] / top : 0) + loss * .5 * (a * (1 - part) + b + c * part);
            double t = i / (double) RATE, touch = Math.min(1, t / .003);
            if (t > held) touch *= Math.exp(-(t - held) / .06);
            mix[start + i] += strength * touch * y[i];
        }
    }

    /** How loud a round is, 0 to 1 of the alarm level: a gentle start, full by the third, so that it still carries. */
    public static float volume(int round) { return Math.min(1, .4f + .3f * Math.max(0, round)); }
}
