package org.echoreborn.display.core.audio;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;

public class HearingCheckTest {
    private static final int N = 16000 * 3;
    private static float[] noise(int seed, float level) { Random r = new Random(seed); float[] x = new float[N]; for (int i = 0; i < N; i++) x[i] = (float) r.nextGaussian() * level; return x; }
    private static short[] mix(float[]... channels) {
        short[] a = new short[N * channels.length];
        for (int i = 0; i < N; i++) for (int c = 0; c < channels.length; c++) a[i * channels.length + c] = (short) Math.max(-32768, Math.min(32767, channels[c][i]));
        return a;
    }
    @Test public void theSameSoundOnAnotherPathCanBeRemoved() {
        float[] music = noise(1, 3000), mic = noise(2, 30);
        for (int i = 60; i < N; i++) mic[i] += .6f * music[i - 7] - .3f * music[i - 60];
        assertTrue("" + HearingCheck.removable(mic, music), HearingCheck.removable(mic, music) > 20);
        float[] early = noise(2, 30); for (int i = 0; i + 9 < N; i++) early[i] += .6f * music[i + 9];
        assertTrue("a reference that arrives a little late", HearingCheck.removable(early, music) > 20);
    }
    @Test public void unrelatedSoundCannot() { assertEquals(0, HearingCheck.removable(noise(1, 3000), noise(2, 3000)), 2); }
    @Test public void saysWhatItFound() {
        float[] a = noise(1, 1000);
        assertTrue(HearingCheck.describe("plain", mix(a, a), 2 * N, 2).matches("plain: ch0 \\d+ \\| ch1 \\d+ same"));
        assertTrue(HearingCheck.describe("plain", mix(noise(1, 40000)), N, 1).contains("cut off"));
        assertEquals("plain: ch0 0", HearingCheck.describe("plain", new short[N], N, 1));
        assertTrue(HearingCheck.describe("plain", new short[4 * N], 4 * N, 4).endsWith("ch3 0 same"));
    }
}
