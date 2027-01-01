package org.echoreborn.display.core.audio;

/**
 * Makes Pepe's two voices equally loud. Each comes from Google at its own
 * level, so one can sound soft beside the other. It measures how loud a voice
 * is while he speaks and turns the quieter one up; nothing is ever turned down.
 * Levels are in decibels below full scale, so always negative; 0 is not known.
 */
public final class VoiceLevel {
    /** Comfortable speech. A voice softer than this is raised even before the other has been heard. */
    public static final float TARGET = -20;
    static final float MOST = 10;
    private static final int BLOCK = 480, LOWEST = -50; // 20 ms at 24 kHz; quieter than this is a pause
    private static final int ENOUGH = 25, SURE = 50;    // half a second of speech, and a whole one

    private final int[] blocks = new int[-LOWEST + 1];
    private final double[] power = new double[-LOWEST + 1];
    private int speech, filled;
    private double sum;
    private float low;
    private float gain; // 0 until the answer starts

    /** A new answer. */
    public void reset() { java.util.Arrays.fill(blocks, 0); java.util.Arrays.fill(power, 0); speech = filled = 0; sum = 0; low = 0; gain = 0; }

    /**
     * @param known this voice's level from earlier answers, or 0
     * @param other the other language's, or 0
     * @return the sound to play; the one given is left as it was
     */
    public byte[] match(byte[] pcm, float known, float other) {
        measure(pcm);
        float level = known < 0 ? known : speech >= ENOUGH ? now() : 0;
        float want = level < 0 ? gainFor(level, other) : 1;
        // Known from earlier, he starts at the right level; otherwise he rises to it, without a jump.
        if (gain == 0) gain = known < 0 ? want : 1;
        if (gain == 1 && want == 1) return pcm;
        byte[] out = pcm.clone();
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            if (gain < want) gain = Math.min(want, gain * 1.00005f); // about 10 dB a second
            else if (gain > want) gain = Math.max(want, gain * .99995f);
            int v = Math.round(32767 * soften((short) (pcm[i] & 255 | pcm[i + 1] << 8) * gain / 32768));
            out[i] = (byte) v; out[i + 1] = (byte) (v >> 8);
        }
        return out;
    }

    static float gainFor(float level, float other) {
        float target = other < 0 ? Math.max(TARGET, other) : TARGET;
        return (float) Math.pow(10, Math.max(0, Math.min(MOST, target - level)) / 20);
    }

    /** Peaks are rounded off on their way to full scale instead of being cut flat. */
    private static float soften(float x) {
        float a = Math.abs(x);
        return a <= .7f ? x : Math.signum(x) * (.7f + .3f * (float) Math.tanh((a - .7f) / .3f));
    }

    private void measure(byte[] pcm) {
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            float x = (short) (pcm[i] & 255 | pcm[i + 1] << 8) / 32768f;
            low += .05f * (x - low); // below about 200 Hz, which neither the ear nor a small speaker makes much of
            float y = x - low; sum += y * y;
            if (++filled < BLOCK) continue;
            double p = sum / BLOCK; sum = 0; filled = 0;
            int db = (int) Math.round(10 * Math.log10(p + 1e-12));
            if (db < LOWEST) continue;
            int n = Math.min(0, db) - LOWEST; blocks[n]++; power[n] += p; speech++;
        }
    }
    private float average(double above) {
        double p = 0; int n = 0;
        for (int i = 0; i < blocks.length; i++) if (i + LOWEST >= above) { p += power[i]; n += blocks[i]; }
        return n == 0 ? 0 : (float) Math.min(-.1, 10 * Math.log10(p / n));
    }
    /** As loudness meters do: the average, leaving out whatever is ten below it. */
    private float now() { return average(average(LOWEST) - 10); }

    /** What to remember after an answer; unchanged when it was too short to say. */
    public float learn(float known) { return speech < SURE ? known : known < 0 ? .7f * known + .3f * now() : now(); }
}
