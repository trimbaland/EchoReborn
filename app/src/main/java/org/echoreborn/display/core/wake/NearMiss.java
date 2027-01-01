package org.echoreborn.display.core.wake;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * Notes, in numbers only, each time the wake word was nearly heard, was heard,
 * or something loud went by, so that a missed "Hey Pepe" can be explained
 * afterwards: too faint, over the top of the microphone's scale, or not
 * recognised. Kept in the device's own log; no sound or words are.
 */
public final class NearMiss {
    private static final float NEAR = .2f;
    private static final int LOUD = 20000, GATHER = 19, REST = 38; // frames of 80 ms
    private final Consumer<String> log;
    private final int[] peaks = new int[GATHER], cut = new int[GATHER];
    private final float[] scores = new float[GATHER];
    private int at, due = -1, rest;

    public NearMiss(Consumer<String> log) { this.log = log; }

    public void frame(short[] pcm, float score) {
        int peak = 0, over = 0;
        for (short v : pcm) { int a = Math.abs((int) v); if (a > peak) peak = a; if (a >= 32700) over++; }
        at = (at + 1) % GATHER; peaks[at] = peak; cut[at] = over * 100 / Math.max(1, pcm.length); scores[at] = score;
        if (rest > 0) { rest--; return; }
        // Written a little later, so that the whole phrase and its score are in it.
        if (due < 0 && (score >= NEAR || peak >= LOUD)) due = GATHER / 2;
        else if (due >= 0 && due-- == 0) { write("missed"); rest = REST; }
    }
    public void woken() { write("woke"); }
    private void write(String what) {
        int peak = 0, over = 0; float best = 0;
        for (int i = 0; i < GATHER; i++) { peak = Math.max(peak, peaks[i]); over = Math.max(over, cut[i]); best = Math.max(best, scores[i]); }
        due = -1;
        log.accept(String.format(Locale.ROOT, "%s: score %d, peak %d, cut off %d%%", what, Math.round(best * 100), peak, over));
    }
}
