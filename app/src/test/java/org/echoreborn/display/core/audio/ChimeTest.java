package org.echoreborn.display.core.audio;

import static org.junit.Assert.*;

import org.junit.Test;

public class ChimeTest {
    private static final short[] PCM = Chime.pcm();

    /** Strength of one pitch over the tune. */
    private static double at(double hz) {
        double re = 0, im = 0;
        for (int i = 0; i < PCM.length; i++) { double a = 2 * Math.PI * hz * i / Chime.RATE; re += PCM[i] * Math.cos(a); im += PCM[i] * Math.sin(a); }
        return Math.hypot(re, im) / PCM.length;
    }

    @Test public void isLoudEnoughWithoutClipping() {
        int top = 0;
        for (short s : PCM) top = Math.max(top, Math.abs(s));
        assertTrue("peak " + top, top > 24000 && top < 28000);
    }

    @Test public void restsLongEnoughForSomebodyToSpeak() {
        int quiet = 0;
        for (int i = PCM.length - 1; i >= 0 && Math.abs(PCM[i]) < 30; i--) quiet++;
        assertTrue("rest " + quiet / (double) Chime.RATE, quiet >= Chime.RATE * 2);
    }

    @Test public void repeatsWithoutAClick() {
        assertEquals(0, PCM[0]); assertEquals(0, PCM[PCM.length - 1]);
        for (int i = 1; i < PCM.length; i++) assertTrue("jump at " + i, Math.abs(PCM[i] - PCM[i - 1]) < 9000);
    }

    @Test public void hasNoShrillNotes() {
        double tune = at(523.3);
        for (double hz : new double[]{880, 1108.7, 1318.5, 2000, 2637, 3000}) assertTrue(hz + " Hz", at(hz) < tune * .2);
    }

    @Test public void startsGentlyAndReachesFullStrength() {
        assertEquals(.4f, Chime.volume(0), .001f);
        for (int i = 1; i < 4; i++) assertTrue(Chime.volume(i) > Chime.volume(i - 1));
        assertEquals(1f, Chime.volume(3), .001f); assertEquals(1f, Chime.volume(60), 0);
    }
}
