package org.echoreborn.display.core.audio;

import static org.junit.Assert.*;
import org.junit.Test;

public class SoundShapeTest {
    @Test public void originalChangesNothing() {
        for (int hz = 20; hz < 20000; hz += 50) for (int v = -1; v <= 100; v += 10) assertEquals(0, SoundShape.gain(SoundShape.ORIGINAL, hz, v), 0);
        assertEquals("an unknown choice is the original", 0, SoundShape.gain(9, 150, 50), 0);
    }
    @Test public void shapesDoWhatTheyAreCalled() {
        assertTrue(SoundShape.gain(SoundShape.FULLER, 160, 40) > 4);
        assertEquals(0, SoundShape.gain(SoundShape.FULLER, 1000, 40), 0.01f);
        assertTrue(SoundShape.gain(SoundShape.CLEARER, 3000, 40) > 3);
        assertTrue(SoundShape.gain(SoundShape.CLEARER, 300, 40) < -2);
        for (int s = 1; s < SoundShape.COUNT; s++) assertTrue("deepest bass comes out", SoundShape.gain(s, 40, 40) <= -9);
    }
    @Test public void boostsShrinkWhenLoudAndCutsStay() {
        assertEquals(1.35f, SoundShape.gain(SoundShape.FULLER, 200, 100), 0.01f);
        assertEquals("unknown volume is treated as loud", SoundShape.gain(SoundShape.FULLER, 200, 100), SoundShape.gain(SoundShape.FULLER, 200, -1), 0);
        assertEquals(SoundShape.gain(SoundShape.CLEARER, 300, 20), SoundShape.gain(SoundShape.CLEARER, 300, 100), 0);
        for (int s = 1; s < SoundShape.COUNT; s++) for (int hz = 20; hz < 20000; hz += 20) for (int v = 10; v <= 100; v += 10)
            assertTrue(SoundShape.gain(s, hz, v) <= SoundShape.gain(s, hz, v - 10) + 1e-6);
    }
    @Test public void bandsRiseAndStepGently() {
        float[] e = SoundShape.edges(24);
        assertEquals(50, e[0], 0.01f); assertEquals(20000, e[23], 1);
        for (int s = 1; s < SoundShape.COUNT; s++) for (int b = 1; b < e.length; b++) {
            assertTrue(e[b] > e[b - 1]);
            assertTrue(Math.abs(SoundShape.gain(s, SoundShape.middle(e, b), 40) - SoundShape.gain(s, SoundShape.middle(e, b - 1), 40)) < 5);
        }
    }
}
