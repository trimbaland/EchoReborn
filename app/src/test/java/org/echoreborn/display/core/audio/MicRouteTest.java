package org.echoreborn.display.core.audio;

import org.junit.Test;
import java.util.function.IntPredicate;
import static org.junit.Assert.*;

public class MicRouteTest {
    private long now = 1000; private int opened;
    /** Listens for a while on a device where only some inputs give any sound. */
    private void listen(MicRoute r, long ms, IntPredicate alive) {
        for (long end = now + ms; now < end; now += 80) if (r.heard(!alive.test(r.current()), now)) { opened++; r.opened(now); }
    }
    private MicRoute fresh() { MicRoute r = new MicRoute(); r.opened(now); opened = 0; return r; }

    @Test public void theStandardInputIsUsedAndKept() {
        MicRoute r = fresh(); assertEquals(MicRoute.STANDARD, r.current());
        listen(r, 60_000, x -> true); assertEquals(0, opened);
        listen(r, 9_000, x -> false); listen(r, 1_000, x -> true); assertEquals("a short silence", 0, opened);
    }
    @Test public void aDeadInputIsReplacedByOneThatWorks() {
        for (int only : new int[]{MicRoute.PLAIN, MicRoute.CALL}) {
            MicRoute r = fresh(); listen(r, 60_000, x -> x == only);
            assertEquals(only, r.current()); int before = opened;
            listen(r, 3_600_000, x -> x == only); assertEquals("and stays", before, opened);
        }
    }
    @Test public void theMuteButtonNeverLeavesItOnAnotherInput() {
        for (long muted = 5_000; muted < 100_000; muted += 1_700) {
            MicRoute r = fresh(); listen(r, muted, x -> false); listen(r, 1_000, x -> true);
            assertEquals("muted for " + muted, MicRoute.STANDARD, r.current());
        }
    }
    @Test public void mutedAllNightItRests() {
        MicRoute r = fresh(); listen(r, 8 * 3_600_000L, x -> false); assertTrue("" + opened, opened < 200);
        listen(r, 1_000, x -> true); assertEquals(MicRoute.STANDARD, r.current());
    }
    @Test public void aChoiceIsTriedFirst() {
        MicRoute r = fresh(); assertFalse(r.choose(0)); assertTrue(r.choose(MicRoute.CALL)); assertEquals(MicRoute.CALL, r.current());
        r.opened(now); listen(r, 11_000, x -> false); assertEquals(MicRoute.STANDARD, r.current());
        assertTrue(r.choose(99)); assertEquals(MicRoute.STANDARD, r.current());
    }
}
