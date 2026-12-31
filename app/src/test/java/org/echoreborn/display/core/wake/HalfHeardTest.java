package org.echoreborn.display.core.wake;

import org.junit.Test;
import static org.junit.Assert.*;

public class HalfHeardTest {
    @Test public void quietBrieflyThenLessAndLessOften() {
        HalfHeard h = new HalfHeard(); long now = 1_000_000;
        assertFalse(h.noticed(now, false)); assertFalse(h.quiet(now));
        assertTrue(h.noticed(now, true)); assertTrue(h.quiet(now + 3_999)); assertFalse(h.quiet(now + 4_000));
        int times = 0;
        for (long t = now; t < now + 3_600_000; t += 80) if (h.noticed(t, true)) times++;
        assertTrue("in an hour of songs that sound like it: " + times, times >= 10 && times <= 15);
        h.woken(); assertTrue(h.noticed(now + 3_600_000, true));
    }
    @Test public void aClockSetBackDoesNotLeaveMusicQuiet() {
        HalfHeard h = new HalfHeard(); assertTrue(h.noticed(10_000_000, true));
        assertFalse(h.quiet(1_000)); assertEquals(0, h.left(1_000)); assertTrue(h.noticed(1_000, true));
    }
}
