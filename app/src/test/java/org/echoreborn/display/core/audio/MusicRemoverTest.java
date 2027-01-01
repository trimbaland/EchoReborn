package org.echoreborn.display.core.audio;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;

public class MusicRemoverTest {
    private static final int FRAME = 1280;
    private final Random random = new Random(4);
    /** Something like music: noise whose colour and strength keep changing. */
    private short[] music(int seconds) {
        short[] m = new short[seconds * 16000]; double low = 0;
        for (int i = 0; i < m.length; i++) { low = .8 * low + random.nextGaussian(); m[i] = (short) (1500 * low * (.6 + .4 * Math.sin(i / 3000.0))); }
        return m;
    }
    /** What a microphone hears of it: late, and with the room's own echo. */
    private static double[] kitchen(short[] m, int late) {
        double[] e = new double[m.length]; int[] at = {0, 7, 190, 700, 1500}; double[] how = {.5, -.2, .15, .1, -.05};
        for (int i = 0; i < e.length; i++) for (int k = 0; k < at.length; k++) { int j = i - late - at[k]; if (j >= 0) e[i] += how[k] * m[j]; }
        return e;
    }
    private static double strength(double[] x, int from, int to) { double s = 0; for (int i = from; i < to; i++) s += x[i] * x[i]; return Math.sqrt(s / (to - from)); }
    private static double[] run(MusicRemover r, short[] copy, double[] mic) {
        double[] out = new double[mic.length]; short[] frame = new short[FRAME];
        for (int at = 0; at + FRAME <= mic.length; at += FRAME) {
            r.playing(java.util.Arrays.copyOfRange(copy, at, at + FRAME), FRAME);
            for (int i = 0; i < FRAME; i++) frame[i] = (short) Math.max(-32768, Math.min(32767, Math.round(mic[at + i])));
            r.clean(frame);
            for (int i = 0; i < FRAME; i++) out[at + i] = frame[i];
        }
        return out;
    }
    private static double decibels(double a, double b) { return 20 * Math.log10(a / b); }

    @Test public void theMusicGoes() {
        short[] m = music(10); double[] mic = kitchen(m, 2000); MusicRemover r = new MusicRemover(); double[] out = run(r, m, mic);
        assertEquals(2000, r.lag(), 3);
        double less = decibels(strength(mic, 128000, 156000), strength(out, 128000, 156000));
        assertTrue("only " + less + " dB", less > 18); assertTrue(r.removed() > 15);
    }
    @Test public void aVoiceStays() {
        short[] m = music(10); double[] mic = kitchen(m, 2000), voice = new double[mic.length];
        for (int i = 130000; i < 145000; i++) voice[i] = 1500 * Math.sin(i * .2) * Math.sin((i - 130000) * Math.PI / 15000) + 800 * Math.sin(i * .55);
        for (int i = 0; i < mic.length; i++) mic[i] += voice[i];
        double[] out = run(new MusicRemover(), m, mic); double off = 0, all = 0;
        for (int i = 130000; i < 145000; i++) { off += Math.pow(out[i] - voice[i], 2); all += voice[i] * voice[i]; }
        assertTrue("kept within " + 10 * Math.log10(off / all) + " dB", off < all / 15);
    }
    @Test public void nothingPlayingChangesNothing() {
        double[] mic = new double[16000 * 5]; for (int i = 0; i < mic.length; i++) mic[i] = Math.round(300 * random.nextGaussian());
        assertArrayEquals(java.util.Arrays.copyOf(mic, mic.length / FRAME * FRAME), java.util.Arrays.copyOf(run(new MusicRemover(), new short[mic.length], mic), mic.length / FRAME * FRAME), 0);
    }
    @Test public void aCopyThatComesLateIsWaitedFor() {
        short[] m = music(10), late = new short[m.length]; System.arraycopy(m, 0, late, 2400, m.length - 2400);
        double[] mic = kitchen(m, 0); double[] out = run(new MusicRemover(), late, mic);
        assertTrue(decibels(strength(mic, 128000, 156000), strength(out, 128000, 156000)) > 15);
    }
    @Test public void aSkipIsFollowed() {
        short[] m = music(24); double[] mic = kitchen(m, 1500), other = kitchen(m, 2700); System.arraycopy(other, 128000, mic, 128000, mic.length - 128000);
        MusicRemover r = new MusicRemover(); double[] out = run(r, m, mic);
        assertEquals(2700, r.lag(), 3);
        double less = decibels(strength(mic, 340000, 380000), strength(out, 340000, 380000)); assertTrue("only " + less, less > 15);
    }
    @Test public void afterPepeHasTalkedItIsSoonBack() {
        short[] m = music(8), n = music(4); MusicRemover r = new MusicRemover(); run(r, m, kitchen(m, 1500));
        r.opened(); assertNull(r.lag());
        double[] mic = kitchen(n, 1800), out = run(r, n, mic);
        assertEquals(1800, r.lag(), 3);
        assertTrue(decibels(strength(mic, 40000, 60000), strength(out, 40000, 60000)) > 12);
    }
    @Test public void soundTheCopyDoesNotHoldIsLeftAlone() {
        short[] m = music(10); double[] mic = kitchen(music(10), 0); double[] out = run(new MusicRemover(), m, mic);
        assertEquals(0, decibels(strength(mic, 80000, 156000), strength(out, 80000, 156000)), .5);
    }
}
