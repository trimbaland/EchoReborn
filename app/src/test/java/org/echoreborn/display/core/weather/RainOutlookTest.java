package org.echoreborn.display.core.weather;

import org.echoreborn.display.core.util.Json;
import org.junit.Test;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class RainOutlookTest {
    private static final ZoneId UK = ZoneId.of("Europe/London");
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 18, 13, 5);
    private static long ms(LocalDateTime t) { return t.atZone(UK).toInstant().toEpochMilli(); }
    /** Quarter-hours from 13:00, then hourly amounts and chances from 13:00. */
    private static RainOutlook read(double[] quarters, double[] amounts, double[] chances, int minutesLater) {
        List<Object> qt = new ArrayList<>(), q = new ArrayList<>(), ht = new ArrayList<>(), h = new ArrayList<>(), c = new ArrayList<>();
        for (int i = 0; i < 40; i++) { qt.add(AT.withMinute(0).plusMinutes(15 * (i + 1)).toString()); q.add(i < quarters.length ? quarters[i] : 0.0); }
        for (int i = 0; i < 16; i++) { ht.add(AT.withMinute(0).plusHours(i + 1).toString()); h.add(i < amounts.length ? amounts[i] : 0.0); c.add(i < chances.length ? chances[i] : 5.0); }
        long now = ms(AT.plusMinutes(minutesLater));
        return RainOutlook.of(RainOutlook.slots(Json.o("time", qt, "precipitation", q), 15 * 60_000, UK), RainOutlook.slots(Json.o("time", ht, "precipitation", h, "precipitation_probability", c), 3600_000, UK), now);
    }
    private static String say(RainOutlook r, int later) { return r.text(ms(AT.plusMinutes(later)), UK, false, true) + " / " + r.text(ms(AT.plusMinutes(later)), UK, true, true); }
    private static final double[] NO = {};

    @Test public void dryAllDay() { RainOutlook r = read(NO, NO, NO, 0); assertEquals("Dry for 12 hours / Sin lluvia en 12 horas", say(r, 0)); assertFalse(r.pressing()); }
    @Test public void rainComingCountsDown() {
        double[] q = {0, 0, .3, .4, .2};
        assertEquals("Rain in about 25 min / Lluvia en unos 25 min", say(read(q, NO, NO, 0), 0));
        assertEquals("Rain in about 15 min / Lluvia en unos 15 min", say(read(q, NO, NO, 10), 10));
        assertEquals("Rain any minute / Lluvia en breve", say(read(q, NO, NO, 20), 20));
        assertEquals("Rain until about 14:15 / Lluvia hasta las 14:15", say(read(q, NO, NO, 30), 30));
        assertEquals("Rain 25 min", read(q, NO, NO, 0).brief(ms(AT), false));
        assertEquals("", read(NO, NO, NO, 0).brief(ms(AT), false));
    }
    @Test public void aTraceIsNotRain() { assertEquals(RainOutlook.Kind.DRY, read(new double[]{0, .05, .05}, NO, NO, 0).kind); }
    @Test public void aShortGapDoesNotEndIt() { assertEquals("Rain until about 14:30 / Lluvia hasta las 14:30", say(read(new double[]{.3, .3, 0, .3, .3, .3}, NO, NO, 0), 0)); }
    @Test public void dryUntilLater() {
        RainOutlook r = read(NO, new double[]{0, 0, 0, 0, .8}, new double[]{5, 5, 10, 20, 70}, 0);
        assertEquals("Dry until about 17:00 / Seco hasta las 17:00", say(r, 0));
        assertEquals("Dry until about 5pm", r.text(ms(AT), UK, false, false));
        assertFalse(r.pressing());
    }
    @Test public void highOddsWithoutAmountsAreMentioned() { assertEquals("Might rain soon / Puede llover pronto", say(read(NO, NO, new double[]{10, 75}, 0), 0)); }
    @Test public void nearlyTwoHoursAwayReadsAsAClockTime() { assertEquals("Dry until about 14:45 / Seco hasta las 14:45", say(read(new double[]{0, 0, 0, 0, 0, 0, 0, .4, .4}, NO, NO, 0), 0)); }
    @Test public void rainAllAfternoon() {
        double[] wet = new double[12]; java.util.Arrays.fill(wet, .5);
        double[] h = new double[16], c = new double[16]; java.util.Arrays.fill(h, 1); java.util.Arrays.fill(c, 90);
        assertEquals("Rain for a few hours / Lluvia durante horas", say(read(wet, h, c, 0), 0));
        for (int i = 4; i < 16; i++) h[i] = 0;
        assertEquals("Rain until about 17:00 / Lluvia hasta las 17:00", say(read(wet, h, c, 0), 0));
    }
    @Test public void missingFiguresSayNothing() {
        assertEquals("", RainOutlook.NONE.text(0, UK, false, true));
        assertEquals(RainOutlook.Kind.UNKNOWN, RainOutlook.of(RainOutlook.slots(null, 1, UK), RainOutlook.slots(Json.o("time", "x"), 1, UK), 0).kind);
        List<Object> t = new ArrayList<>(), v = new ArrayList<>();
        for (int i = 1; i < 12; i++) { t.add(AT.withMinute(0).plusMinutes(15 * i).toString()); v.add(i == 4 ? null : 0.0); }
        assertEquals(RainOutlook.Kind.UNKNOWN, RainOutlook.of(RainOutlook.slots(Json.o("time", t, "precipitation", v), 15 * 60_000, UK), RainOutlook.slots(null, 1, UK), ms(AT)).kind);
    }
}
