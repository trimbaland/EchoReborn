package org.echoreborn.display.core.audio;

/**
 * Takes the display's own sound out of what its microphone hears. Learns how
 * the kitchen changes the sound on its way from the speaker to the microphone,
 * predicts the music from a copy of it, and subtracts the prediction. A
 * partitioned frequency-domain Kalman filter (Enzner and Vary, 2006): it learns
 * fast and hardly at all while somebody speaks, so a voice stays whole.
 * The copy must already be lined up; see {@link MusicRemover}.
 */
final class EchoCanceller {
    static final int BLOCK = 256;
    private static final int PARTS = 12, BINS = BLOCK + 1, SIZE = 2 * BLOCK; // 192 ms of echo
    private static final float KEEP = .995f, FLOOR = 25f * BLOCK, SHARE = .01f;
    private final Fourier fft = new Fourier(SIZE);
    private final float[][] xr = new float[PARTS][BINS], xi = new float[PARTS][BINS], hr = new float[PARTS][BINS], hi = new float[PARTS][BINS], doubt = new float[PARTS][BINS];
    private final float[] before = new float[BLOCK], near = new float[BINS], re = new float[SIZE], im = new float[SIZE], er = new float[BINS], ei = new float[BINS], left = new float[BINS], whole = new float[BINS];
    private int newest, tidy;

    EchoCanceller() { forget(); }
    /** Starts learning again. */
    void forget() {
        for (int p = 0; p < PARTS; p++) { java.util.Arrays.fill(hr[p], 0); java.util.Arrays.fill(hi[p], 0); }
        java.util.Arrays.fill(near, 0); doubt();
    }
    /** The path from the speaker may have moved: ready to learn all of it anew, from what is known. */
    void doubt() { for (int p = 0; p < PARTS; p++) java.util.Arrays.fill(doubt[p], (float) Math.pow(.7, p)); }

    /** Takes BLOCK samples of each; returns what is left of the microphone's. */
    void clean(float[] music, float[] mic, float[] out) {
        newest = (newest + PARTS - 1) % PARTS;
        System.arraycopy(before, 0, re, 0, BLOCK); System.arraycopy(music, 0, re, BLOCK, BLOCK); System.arraycopy(music, 0, before, 0, BLOCK);
        java.util.Arrays.fill(im, 0); fft.forward(re, im);
        System.arraycopy(re, 0, xr[newest], 0, BINS); System.arraycopy(im, 0, xi[newest], 0, BINS);

        for (int k = 0; k < BINS; k++) { re[k] = 0; im[k] = 0; }
        for (int p = 0; p < PARTS; p++) {
            float[] a = xr[(newest + p) % PARTS], b = xi[(newest + p) % PARTS], c = hr[p], d = hi[p];
            for (int k = 0; k < BINS; k++) { re[k] += a[k] * c[k] - b[k] * d[k]; im[k] += a[k] * d[k] + b[k] * c[k]; }
        }
        back();
        for (int i = 0; i < BLOCK; i++) out[i] = mic[i] - re[BLOCK + i];

        java.util.Arrays.fill(re, 0, BLOCK, 0); System.arraycopy(out, 0, re, BLOCK, BLOCK); java.util.Arrays.fill(im, 0);
        fft.forward(re, im);
        System.arraycopy(re, 0, er, 0, BINS); System.arraycopy(im, 0, ei, 0, BINS);
        // How much of what is left is probably still music that the filter has not learned yet.
        java.util.Arrays.fill(left, FLOOR);
        for (int p = 0; p < PARTS; p++) {
            float[] a = xr[(newest + p) % PARTS], b = xi[(newest + p) % PARTS], q = doubt[p];
            for (int k = 0; k < BINS; k++) left[k] += .5f * q[k] * (a[k] * a[k] + b[k] * b[k]);
        }
        for (int k = 0; k < BINS; k++) { near[k] = .8f * near[k] + .2f * (er[k] * er[k] + ei[k] * ei[k]); left[k] += near[k]; }
        // A part with no echo in it so far must stay able to learn one, so each doubts a little of the whole.
        java.util.Arrays.fill(whole, 0);
        for (int p = 0; p < PARTS; p++) for (int k = 0; k < BINS; k++) whole[k] += SHARE * (hr[p][k] * hr[p][k] + hi[p][k] * hi[p][k]);
        for (int p = 0; p < PARTS; p++) {
            float[] a = xr[(newest + p) % PARTS], b = xi[(newest + p) % PARTS], c = hr[p], d = hi[p], q = doubt[p];
            for (int k = 0; k < BINS; k++) {
                float gain = q[k] / left[k], power = a[k] * a[k] + b[k] * b[k];
                c[k] += gain * (a[k] * er[k] + b[k] * ei[k]); d[k] += gain * (a[k] * ei[k] - b[k] * er[k]);
                q[k] = KEEP * KEEP * Math.max(0, 1 - .5f * gain * power) * q[k] + (1 - KEEP * KEEP) * (c[k] * c[k] + d[k] * d[k] + whole[k]) + 1e-9f;
            }
        }
        // Each part may only describe its own stretch of time. Three parts a block is often enough.
        for (int n = 0; n < 3; n++) {
            tidy = (tidy + 1) % PARTS; float[] c = hr[tidy], d = hi[tidy];
            System.arraycopy(c, 0, re, 0, BINS); System.arraycopy(d, 0, im, 0, BINS);
            back(); java.util.Arrays.fill(re, BLOCK, SIZE, 0); java.util.Arrays.fill(im, 0); fft.forward(re, im);
            System.arraycopy(re, 0, c, 0, BINS); System.arraycopy(im, 0, d, 0, BINS);
        }
    }
    /** From half a spectrum in re and im to sound in re. */
    private void back() {
        im[0] = 0; im[BLOCK] = 0;
        for (int k = 1; k < BLOCK; k++) { re[SIZE - k] = re[k]; im[SIZE - k] = -im[k]; }
        fft.inverse(re, im);
    }
}
