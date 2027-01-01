package org.echoreborn.display.core.wake;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class NearMissTest {
    private final List<String> lines = new ArrayList<>(); private final NearMiss n = new NearMiss(lines::add);
    private void hear(int level, float score, int frames) { short[] pcm = new short[1280]; Arrays.fill(pcm, (short) level); for (int i = 0; i < frames; i++) n.frame(pcm, score); }

    @Test public void ordinarySoundSaysNothing() { hear(3000, .1f, 2000); assertTrue(lines.isEmpty()); }
    @Test public void aMissedShoutIsExplained() {
        hear(100, 0, 20); hear(-32768, .05f, 6); hear(100, .3f, 1); hear(100, 0, 40);
        assertEquals(Collections.singletonList("missed: score 30, peak 32768, cut off 100%"), lines);
    }
    @Test public void nonStopNoiseDoesNotFillTheLog() { hear(30000, 0, 750); assertTrue("" + lines.size(), lines.size() <= 16); } // a minute
    @Test public void aWakeIsNotedAtOnce() { hear(5000, .9f, 1); n.woken(); assertEquals("woke: score 90, peak 5000, cut off 0%", lines.get(0)); }
}
