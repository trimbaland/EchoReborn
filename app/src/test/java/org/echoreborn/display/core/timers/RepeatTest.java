package org.echoreborn.display.core.timers;

import org.junit.Test;
import java.time.*;
import java.util.List;
import static java.time.DayOfWeek.*;
import static org.junit.Assert.*;

public class RepeatTest {
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static long at(int y, int mo, int d, int h, int mi) { return LocalDateTime.of(y, mo, d, h, mi).atZone(MADRID).toInstant().toEpochMilli(); }
    private static LocalDateTime when(NamedTimer t) { return Instant.ofEpochMilli(t.endAtMs).atZone(MADRID).toLocalDateTime(); }
    private static TimerBook book() { TimerBook b = new TimerBook(); b.setZone(MADRID); return b; }
    private static final int TUE = Repeat.bit(TUESDAY);

    @Test public void ringsAndComesRoundAgain() {
        TimerBook b = book(); long now = at(2026, 12, 18, 13, 0); // a Friday
        NamedTimer t = b.remind("Bins", at(2026, 12, 22, 8, 0), now, TUE, 1);
        assertTrue(b.completeDue(at(2026, 12, 22, 7, 59)).isEmpty());
        List<NamedTimer> rung = b.completeDue(at(2026, 12, 22, 8, 0));
        assertEquals(1, rung.size()); assertTrue(rung.get(0).isRinging()); assertTrue(rung.get(0).reminder);
        assertEquals(LocalDateTime.of(2026, 12, 29, 8, 0), when(t));
        b.acknowledgeAll(); assertEquals("the reminder itself stays", 1, b.all().size()); assertFalse(b.anyRinging());
    }
    @Test public void ignoringOneDoesNotSilenceTheNext() {
        TimerBook b = book(); b.remind("Up", at(2026, 12, 18, 7, 0), at(2026, 12, 17, 22, 0), Repeat.WEEKDAYS, 1);
        assertEquals(1, b.completeDue(at(2026, 12, 18, 7, 0)).size());
        assertEquals("not at the weekend", 0, b.completeDue(at(2026, 12, 20, 12, 0)).size());
        assertEquals("rings on Monday although Friday's was never stopped", 1, b.completeDue(at(2026, 12, 21, 7, 0)).size());
        assertEquals("replaced, not piled up", 1, b.ringing().size()); assertEquals(2, b.all().size());
    }
    @Test public void tenMoreMinutesLeavesTheSeriesAlone() {
        TimerBook b = book(); NamedTimer t = b.remind("Up", at(2026, 12, 18, 7, 0), at(2026, 12, 17, 22, 0), Repeat.DAILY, 1);
        long seven = at(2026, 12, 18, 7, 0); NamedTimer ring = b.completeDue(seven).get(0); b.extend(ring.id, 600_000, seven);
        assertEquals(LocalDateTime.of(2026, 12, 19, 7, 0), when(t)); assertEquals(1, b.completeDue(seven + 600_000).size());
        b.extend(ring.id, 600_000, seven + 600_000); assertTrue(b.cancel(t.id)); assertTrue("its postponed ring goes too", b.isEmpty());
    }
    @Test public void keepsItsTimeWhenTheClocksChange() {
        TimerBook b = book(); NamedTimer t = b.remind("Up", at(2027, 3, 27, 7, 0), at(2027, 3, 26, 12, 0), Repeat.DAILY, 1);
        b.completeDue(at(2027, 3, 27, 7, 0)); assertEquals(LocalDateTime.of(2027, 3, 28, 7, 0), when(t));
        b = book(); t = b.remind("Night", at(2027, 3, 27, 2, 30), at(2027, 3, 26, 12, 0), Repeat.DAILY, 1);
        b.completeDue(at(2027, 3, 27, 2, 30)); assertEquals("half past two does not exist that night", LocalDateTime.of(2027, 3, 28, 3, 30), when(t));
        b.completeDue(at(2027, 3, 28, 3, 30)); assertEquals(LocalDateTime.of(2027, 3, 29, 2, 30), when(t));
    }
    @Test public void everyOtherWeekKeepsItsWeek() {
        TimerBook b = book(); NamedTimer t = b.remind("Recycling", at(2026, 12, 22, 8, 0), at(2026, 12, 18, 13, 0), TUE, 2);
        b.completeDue(at(2026, 12, 22, 8, 0)); assertEquals(LocalDateTime.of(2027, 1, 5, 8, 0), when(t));
        b.completeDue(at(2027, 1, 20, 9, 0)); assertEquals("still the same alternate weeks after being off", LocalDateTime.of(2027, 2, 2, 8, 0), when(t));
        Repeat two = new Repeat(Repeat.bit(MONDAY) | Repeat.bit(THURSDAY), 2, 480);
        assertEquals(at(2026, 12, 24, 8, 0), two.after(at(2026, 12, 21, 8, 0), MADRID)); assertEquals(at(2027, 1, 4, 8, 0), two.after(at(2026, 12, 24, 8, 0), MADRID));
    }
    @Test public void oneMissedLongAgoWaitsForItsNextTurn() {
        TimerBook b = book(); NamedTimer t = b.remind("Bins", at(2026, 12, 22, 8, 0), at(2026, 12, 18, 13, 0), TUE, 1);
        assertEquals(0, b.completeDue(at(2026, 12, 23, 8, 0)).size()); assertTrue("but its new time must be saved", b.takeMoved()); assertFalse(b.takeMoved());
        assertEquals(LocalDateTime.of(2026, 12, 29, 8, 0), when(t));
        assertEquals("a few hours late still counts", 1, b.completeDue(at(2026, 12, 29, 13, 0)).size());
    }
    @Test public void aClockThatWasFarAheadDoesNotLoseIt() {
        for (int years : new int[]{0, 10}) {
            TimerBook b = book(); NamedTimer t = b.remind("Up", at(2026, 12, 19, 7, 0), at(2026, 12, 18, 13, 0), Repeat.DAILY, 1);
            b.completeDue(at(2027 + years, 6, 1, 12, 0)); b.completeDue(at(2026, 12, 18, 13, 1));
            assertEquals(LocalDateTime.of(2026, 12, 19, 7, 0), when(t));
        }
    }
    @Test public void startsOnTheFirstDayThatSuits() {
        long sat = at(2026, 12, 19, 7, 0), fri = at(2026, 12, 18, 13, 0);
        assertEquals(LocalDateTime.of(2026, 12, 21, 7, 0), when(book().remind("Up", sat, fri, Repeat.WEEKDAYS, 1)));
        assertEquals("already past today", LocalDateTime.of(2026, 12, 21, 8, 0), when(book().remind("Up", at(2026, 12, 18, 8, 0), fri, Repeat.WEEKDAYS, 1)));
        try { book().remind("Up", at(2027, 3, 1, 7, 0), fri, Repeat.DAILY, 1); fail(); } catch (IllegalArgumentException expected) { }
    }
    @Test public void survivesARestartAndLeavesTimersTheirPlaces() {
        TimerBook b = book(); long now = at(2026, 12, 18, 13, 0);
        for (int i = 0; i < TimerBook.MAX_TIMERS; i++) b.remind("R" + i, now + 3600_000, now, TUE, 2);
        try { b.remind("One more", now + 3600_000, now, TUE, 1); fail(); } catch (IllegalStateException expected) { }
        for (int i = 0; i < TimerBook.MAX_TIMERS; i++) b.start("T" + i, 60_000, now);
        b.completeDue(at(2026, 12, 22, 14, 0));
        TimerBook again = TimerBook.decode(b.encode()); assertEquals(b.encode(), again.encode());
        assertEquals("Every 2 weeks · Tue", again.all().get(0).repeat.text(false));
        assertNull("saved by 0.7", TimerBook.decode("v1\t3\n1\tBins\tRUNNING\t1000\t5000\t0\t0\t1").all().get(0).repeat);
        assertNull(TimerBook.decode("v1\t3\n1\tBins\tRUNNING\t1000\t5000\t0\t0\t1\t999,0,x\t0").all().get(0).repeat);
    }
    @Test public void saysWhenItRepeats() {
        assertEquals("Every day", new Repeat(Repeat.DAILY, 1, 0).text(false)); assertEquals("De lunes a viernes", new Repeat(Repeat.WEEKDAYS, 1, 0).text(true));
        assertEquals("Every Mon, Thu", new Repeat(Repeat.bit(MONDAY) | Repeat.bit(THURSDAY), 1, 0).text(false)); assertEquals("Cada mar", new Repeat(TUE, 1, 0).text(true));
    }
}
