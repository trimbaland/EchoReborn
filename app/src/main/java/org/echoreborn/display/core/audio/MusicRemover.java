package org.echoreborn.display.core.audio;

/**
 * Keeps a copy of what the speaker plays in step with the microphone and hands
 * both to {@link EchoCanceller}. The two arrive from different parts of
 * Android, each with its own delay, and either may skip; so the delay is
 * measured from the sound itself, about once a second, and followed.
 */
public final class MusicRemover {
    private static final int RATE = 16000, B = EchoCanceller.BLOCK, WINDOW = 16384, RING = 1 << 17, LEAD = 160, WAIT = RATE * 3 / 10;
    /** Sound below this, out of 32768, is not worth removing. */
    private static final float QUIET = 20;
    private final EchoCanceller canceller = new EchoCanceller();
    private final Fourier fft = new Fourier(2 * WINDOW);
    private final float[] music = new float[RING], mic = new float[RING];
    private final float[] ar = new float[2 * WINDOW], ai = new float[2 * WINDOW], br = new float[2 * WINDOW], bi = new float[2 * WINDOW];
    private final float[] x = new float[B], d = new float[B], out = new float[B];
    /** Samples so far: music copied, heard by the microphone, and cleaned. */
    private long copied, heard;
    private long measured, opened;
    /** The echo of copied sample n is heard at n + lag. */
    private int lag, candidate;
    /** How far behind the microphone this works, when the copy of the music comes later than its echo. */
    private int hold;
    private boolean known, learned;
    private double before, after;

    /** The microphone has been opened again: its delay may differ, what was learned about the kitchen does not. */
    public synchronized void opened() { opened = measured = heard; known = false; hold = 0; before = after = 0; }
    /** What the speaker is being given: 16 kHz, one channel. From any thread. */
    public synchronized void playing(short[] pcm, int n) {
        for (int i = 0; i < n; i++) music[(int) (copied++ & RING - 1)] = pcm[i];
    }
    /** How the music was last lined up, in samples, or null while that is not known. */
    public synchronized Integer lag() { return known ? lag : null; }
    /** Decibels taken off lately. */
    public synchronized double removed() { return after <= 0 || before <= 0 ? 0 : 10 * Math.log10(before / after); }

    /**
     * Cleans the microphone's samples in place. Length a multiple of 256.
     * They come out up to 0.3 s late if the copy of the music does.
     */
    public synchronized void clean(short[] pcm) {
        for (short v : pcm) mic[(int) (heard++ & RING - 1)] = v;
        if (heard - measured >= (known && removed() > 4 ? 4 * RATE : RATE / 2) && heard - opened >= WINDOW && copied >= WINDOW) { measured = heard; lineUp(); }
        if (known) {
            long missing = heard - hold - lag + LEAD - copied;
            if (missing > 0 && hold + missing <= WAIT) hold += (int) ((missing + B) / B) * B;
        }
        for (int at = 0; at < pcm.length; at += B) {
            long now = heard - pcm.length + at - hold, from = now - lag + LEAD;
            boolean have = known && from >= 0 && from + B <= copied && copied - from < RING;
            for (int i = 0; i < B; i++) {
                d[i] = now < 0 ? 0 : mic[(int) (now + i & RING - 1)]; x[i] = have ? music[(int) (from + i & RING - 1)] : 0;
                pcm[at + i] = (short) d[i];
            }
            if (!known) continue;
            canceller.clean(x, d, out);
            double in = 0, rest = 0;
            for (int i = 0; i < B; i++) { in += d[i] * d[i]; rest += out[i] * out[i]; }
            before = .98 * before + in; after = .98 * after + rest;
            // A filter that makes things worse has lost the music; the plain microphone is better.
            if (rest > 2 * in && in > 0) { canceller.forget(); continue; }
            for (int i = 0; i < B; i++) pcm[at + i] = (short) Math.max(-32768, Math.min(32767, Math.round(out[i])));
        }
    }

    /** Finds the delay at which the music best explains what the microphone hears. */
    private void lineUp() {
        double power = 0;
        java.util.Arrays.fill(ar, 0); java.util.Arrays.fill(ai, 0); java.util.Arrays.fill(br, 0); java.util.Arrays.fill(bi, 0);
        for (int i = 0; i < WINDOW; i++) {
            float m = music[(int) (copied - WINDOW + i & RING - 1)], h = mic[(int) (heard - WINDOW + i & RING - 1)], w = (float) Math.sin(Math.PI * (i + .5) / WINDOW);
            power += m * m; ar[i] = m * w; br[i] = h * w;
        }
        if (Math.sqrt(power / WINDOW) < QUIET) return;
        fft.forward(ar, ai); fft.forward(br, bi);
        for (int k = 0; k < ar.length; k++) { // both even out, so that the sharpest match wins and not the loudest note
            float r = br[k] * ar[k] + bi[k] * ai[k], i = bi[k] * ar[k] - br[k] * ai[k], size = (float) Math.sqrt(r * r + i * i) + 1e-3f;
            int f = Math.min(k, ar.length - k); boolean useful = f > ar.length / 80 && f < ar.length * 7 / 16; // 200 Hz to 7 kHz
            ar[k] = useful ? r / size : 0; ai[k] = useful ? i / size : 0;
        }
        fft.inverse(ar, ai);
        int best = 0, reach = RATE * 8 / 10; float top = 0; double mean = 0;
        for (int s = -reach; s <= reach; s++) { float v = Math.abs(ar[s & ar.length - 1]); mean += v * (double) v; if (v > top) { top = v; best = s; } }
        if (top < 7 * Math.sqrt(mean / (2 * reach + 1))) return;
        int found = (int) (best + heard - copied);
        if (known && Math.abs(found - lag) < 32) { candidate = found; return; } // the filter itself follows small drift
        if (!known || Math.abs(found - candidate) < 8) { if (!learned) canceller.forget(); else if (known) canceller.doubt(); known = learned = true; lag = found; }
        candidate = found;
    }
}
