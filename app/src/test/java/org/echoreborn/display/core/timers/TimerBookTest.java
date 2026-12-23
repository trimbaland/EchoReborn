package org.echoreborn.display.core.timers;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class TimerBookTest {
    private static final long MIN = 60_000L;
    private static final long T0 = 1_700_000_000_000L;

    @Test public void startAndCountDown() {
        TimerBook b = new TimerBook();
        NamedTimer t = b.start("pasta", 12 * MIN, T0);
        assertEquals("Pasta", t.name);
        assertEquals(12 * 60, t.remainingSeconds(T0));
        assertEquals(11 * 60 + 30, t.remainingSeconds(T0 + 30_000));
        // Rounds up: 0.4 s left still shows 1 s.
        assertEquals(1, t.remainingSeconds(T0 + 12 * MIN - 400));
    }

    @Test public void duplicateNamesAreNumbered() {
        TimerBook b = new TimerBook();
        b.start("Pasta", MIN, T0);
        assertEquals("Pasta 2", b.start("pasta", MIN, T0).name);
        assertEquals("Pa", b.start("pa", MIN, T0).name);
        assertEquals("Timer", b.start("  ", MIN, T0).name);
    }

    @Test public void pauseResumePreservesRemaining() {
        TimerBook b = new TimerBook();
        NamedTimer t = b.start("Oven", 45 * MIN, T0);
        assertTrue(b.pause(t.id, T0 + 5 * MIN));
        // Time passes while paused.
        assertEquals(40 * MIN, t.remaining(T0 + 30 * MIN));
        assertTrue(b.resume(t.id, T0 + 30 * MIN));
        assertEquals(40 * MIN, t.remaining(T0 + 30 * MIN));
        assertEquals(T0 + 70 * MIN, t.endAtMs);
        assertFalse(b.resume(t.id, T0));
    }

    @Test public void extendRunningPausedAndDone() {
        TimerBook b = new TimerBook();
        NamedTimer t = b.start("Rice", 10 * MIN, T0);
        b.extend(t.id, MIN, T0);
        assertEquals(11 * MIN, t.remaining(T0));
        b.completeDue(T0 + 11 * MIN);
        assertTrue(t.isRinging());
        b.extend(t.id, MIN, T0 + 11 * MIN);
        assertEquals(NamedTimer.State.RUNNING, t.state);
        assertEquals(MIN, t.remaining(T0 + 11 * MIN));
    }

    @Test public void simultaneousCompletions() {
        TimerBook b = new TimerBook();
        NamedTimer a = b.start("Eggs", 7 * MIN, T0);
        NamedTimer c = b.start("Toast", 7 * MIN, T0);
        NamedTimer later = b.start("Oven", 45 * MIN, T0);
        List<NamedTimer> done = b.completeDue(T0 + 7 * MIN);
        assertEquals(2, done.size());
        assertTrue(a.isRinging() && c.isRinging());
        assertFalse(later.isRinging());
        assertEquals(2, b.ringing().size());
        // Calling again completes nothing new.
        assertEquals(0, b.completeDue(T0 + 7 * MIN + 1).size());
        assertEquals(2, b.acknowledgeAll());
        assertFalse(b.anyRinging());
        assertEquals(1, b.all().size());
    }

    @Test public void completesTimersMissedWhileAsleep() {
        TimerBook b = new TimerBook();
        b.start("Bread", 30 * MIN, T0);
        // Device was off for 2 hours.
        assertEquals(1, b.completeDue(T0 + 120 * MIN).size());
    }

    @Test public void sortedPutsRingingFirstThenSoonest() {
        TimerBook b = new TimerBook();
        b.start("Long", 60 * MIN, T0);
        b.start("Short", 5 * MIN, T0);
        NamedTimer done = b.start("Done", MIN, T0);
        b.completeDue(T0 + MIN);
        List<NamedTimer> s = b.sorted(T0 + MIN);
        assertSame(done, s.get(0));
        assertEquals("Short", s.get(1).name);
        assertEquals("Long", s.get(2).name);
    }

    @Test public void findByNameAndPrefix() {
        TimerBook b = new TimerBook();
        b.start("Pasta", MIN, T0);
        b.start("Oven", MIN, T0);
        assertEquals("Pasta", b.findActive("pasta").name);
        assertEquals("Oven", b.findActive("ov").name);
        assertNull(b.findActive("rice"));
        assertNull(b.onlyActive());
    }

    @Test public void persistenceRoundTrip() {
        TimerBook b = new TimerBook();
        NamedTimer r = b.start("Pasta\twith\ttabs", 12 * MIN, T0);
        NamedTimer p = b.start("Oven", 45 * MIN, T0);
        b.pause(p.id, T0 + MIN);
        NamedTimer d = b.start("Eggs", MIN, T0);
        b.completeDue(T0 + MIN);

        TimerBook copy = TimerBook.decode(b.encode());
        assertEquals(3, copy.all().size());
        assertEquals(r.endAtMs, copy.byId(r.id).endAtMs);
        assertEquals(r.name, copy.byId(r.id).name);
        assertEquals(NamedTimer.State.PAUSED, copy.byId(p.id).state);
        assertEquals(44 * MIN, copy.byId(p.id).remainingMs);
        assertTrue(copy.byId(d.id).isRinging());
        // New ids never collide with restored ones.
        assertTrue(copy.start("New", MIN, T0).id > d.id);
    }

    @Test public void corruptDataIsIgnored() {
        assertTrue(TimerBook.decode("garbage").isEmpty());
        assertTrue(TimerBook.decode(null).isEmpty());
        TimerBook b = TimerBook.decode("v1\t5\nnot\ta\ttimer\n1\tOk\tRUNNING\t60000\t99\t0\t0");
        assertEquals(1, b.all().size());
    }

    @Test public void nextEnd() {
        TimerBook b = new TimerBook();
        assertEquals(-1, b.nextEnd());
        b.start("A", 10 * MIN, T0);
        b.start("B", 5 * MIN, T0);
        assertEquals(T0 + 5 * MIN, b.nextEnd());
    }

    @Test public void formatting() {
        assertEquals("0:00", Durations.clock(0));
        assertEquals("4:05", Durations.clock(245));
        assertEquals("12:00", Durations.clock(720));
        assertEquals("1:02:03", Durations.clock(3723));
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsZeroDuration() {
        new TimerBook().start("x", 0, T0);
    }

    @Test public void correctingTheClockDoesNotChangeACountdown() {
        TimerBook b = new TimerBook(); long wrong = 1_000_000L, right = 1_798_000_000_000L;
        NamedTimer pasta = b.start("Pasta", 600_000, wrong), rice = b.start("Rice", 300_000, wrong); b.pause(rice.id, wrong + 1000);
        assertTrue(b.clockChanged(wrong + 60_000, right));
        assertEquals(540_000, pasta.remaining(right)); assertEquals(299_000, rice.remaining(right));
        assertTrue("nothing rings early", b.completeDue(right).isEmpty());
        assertTrue(b.clockChanged(right, right - 3_600_000)); assertEquals(540_000, pasta.remaining(right - 3_600_000));
    }
    @Test public void aTimerFromBeforeAPowerCutWaitsForTheRightClock() {
        long set = 1_798_000_000_000L, booted = 1_000_000L;
        TimerBook b = new TimerBook(); NamedTimer oven = b.start("Oven", 600_000, set);
        assertEquals("never shows years", 600_000, oven.remaining(booted));
        assertFalse("its end time was already right", b.clockChanged(booted, set + 700_000));
        assertEquals("rings once the time is known", 1, b.completeDue(set + 700_000).size());
    }
}
