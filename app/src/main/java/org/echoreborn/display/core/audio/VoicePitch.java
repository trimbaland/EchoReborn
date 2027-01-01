package org.echoreborn.display.core.audio;

import java.util.Arrays;

/**
 * How high a voice is speaking, from the sound itself. Gemini now and then
 * slips out of the voice it was given and carries on as somebody else, without
 * saying so. Pepe is a man, and a woman's voice is about half as high again or
 * more, so the change can be caught within about a second of speech.
 */
public final class VoicePitch {
    private static final int RATE = 8000, FRAME = 320, HOP = 160; // 40 ms, every 20 ms
    /** Voiced frames looked at together: one second of them, more in ordinary speech. */
    static final int WINDOW = 50;
    /** No man's ordinary speech stays above this for a second, if nothing is known of his voice yet. */
    private static final float UNKNOWN_LIMIT = 185;

    private final float[] frame = new float[FRAME];
    private int filled, third; private float sum; private boolean half; private int low;
    private final float[] recent = new float[WINDOW];
    private int voiced;
    private float[] all = new float[256];

    /** Starts a new answer. */
    public void reset() { filled = third = voiced = 0; sum = 0; half = false; }

    /** 16-bit mono sound at 24 kHz. */
    public void add(byte[] pcm) {
        for (byte b : pcm) {
            if (!half) { low = b & 255; half = true; continue; }
            half = false; sum += (short) (low | b << 8);
            if (++third < 3) continue;
            frame[filled++] = sum / 3; third = 0; sum = 0;
            if (filled == FRAME) { measure(); System.arraycopy(frame, HOP, frame, 0, FRAME - HOP); filled = FRAME - HOP; }
        }
    }

    private void measure() {
        float energy = 0; for (float x : frame) energy += x * x;
        if (energy / FRAME < 300 * 300) return;
        int first = RATE / 600, last = RATE / 65; float best = 0; float[] match = new float[last + 2];
        for (int lag = first; lag <= last; lag++) {
            float xy = 0, xx = 0, yy = 0;
            for (int i = 0; i + lag < FRAME; i++) { float x = frame[i], y = frame[i + lag]; xy += x * y; xx += x * x; yy += y * y; }
            match[lag] = xy <= 0 ? 0 : (float) (xy / Math.sqrt((double) xx * yy + 1)); best = Math.max(best, match[lag]);
        }
        if (best < .6f) return; // a consonant, a breath or noise
        // The shortest repeat that fits about as well as the best; longer ones are whole multiples of it.
        for (int lag = first + 1; lag < last; lag++) if (match[lag] >= .9f * best && match[lag] >= match[lag - 1] && match[lag] >= match[lag + 1]) {
            float hz = (float) RATE / lag;
            if (hz > 330) return; // a tone or a squeak, not speech
            recent[voiced % WINDOW] = hz;
            if (voiced == all.length && voiced < 16_384) all = Arrays.copyOf(all, voiced * 2);
            if (voiced < all.length) all[voiced] = hz;
            voiced++; return;
        }
    }

    private static float middle(float[] of, int n) { float[] a = Arrays.copyOf(of, n); Arrays.sort(a); return a[n / 2]; }

    /** The usual height of this answer so far, or 0 when there is too little of it to say. */
    public float usual() { return voiced < WINDOW ? 0 : middle(all, Math.min(voiced, all.length)); }
    /** The height he started at. */
    public float first() { return voiced < WINDOW ? 0 : middle(all, WINDOW); }
    /** The height of the last second. */
    public float now() { return voiced < WINDOW ? 0 : middle(recent, WINDOW); }

    /** Above this it is no longer him. @param known his usual height from earlier answers, or 0 */
    public static float limit(float known) { return known <= 0 ? UNKNOWN_LIMIT : Math.max(170, Math.min(270, known * 1.25f)); }
    /** Somebody else has been speaking for the last second. */
    public boolean changed(float known) { return now() > limit(known); }
}
