package org.echoreborn.display.core.audio;

import static org.junit.Assert.*;

import org.junit.Test;

public class ChimeTest {
    private static final short[] PCM = Chime.pcm();

    /** Strength of one pitch over the tune. */
    private static double at(double hz) { return at(hz, 0, 3.6); }
    private static double at(double hz, double from, double to) {
        double re = 0, im = 0;
        for (int i = (int) (from * Chime.RATE); i < to * Chime.RATE; i++) { double a = 2 * Math.PI * hz * i / Chime.RATE; re += PCM[i] * Math.cos(a); im += PCM[i] * Math.sin(a); }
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
        assertTrue("rest " + quiet / (double) Chime.RATE, quiet >= Chime.RATE * 3.5);
    }

    @Test public void repeatsWithoutAClick() {
        assertEquals(0, PCM[0]); assertEquals(0, PCM[PCM.length - 1]);
        for (int i = 1; i < PCM.length; i++) assertTrue("jump at " + i, Math.abs(PCM[i] - PCM[i - 1]) < 9000);
    }

    /** Less than a fiftieth of the sound is above 1500 Hz; the old alarm's notes reached 1319 Hz, with overtones to 2637. */
    @Test public void isNotShrill() {
        double low = 0, high = 0;
        for (double hz = 100; hz < 5000; hz += 5) { double p = Math.pow(at(hz), 2); if (hz < 1500) low += p; else high += p; }
        assertTrue("share above 1500 Hz " + high / (low + high), high < .02 * (low + high));
    }

    @Test public void endsOnAChordThatIsInTune() {
        for (double hz : new double[]{164.8, 246.9, 329.6, 415.3, 493.9}) {
            double[] close = new double[3];
            for (int k = 0; k < 3; k++) close[k] = at(hz * Math.pow(2, (k - 1) / 24.0), 2.4, 3.4);
            assertTrue(hz + " Hz", close[1] > close[0] && close[1] > close[2]);
        }
    }

    @Test public void startsGentlyAndReachesFullStrength() {
        assertEquals(.4f, Chime.volume(0), .001f);
        for (int i = 1; i < 3; i++) assertTrue(Chime.volume(i) > Chime.volume(i - 1));
        assertEquals(1f, Chime.volume(2), .001f); assertEquals(1f, Chime.volume(60), 0);
    }
}
