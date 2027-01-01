package org.echoreborn.display.core.timers;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.Locale;

/**
 * Days of the week on which a reminder comes round, at a time on the clock, so
 * that eight o'clock stays eight o'clock when the clocks change. Immutable.
 */
public final class Repeat {
    public static final int DAILY = 127, WEEKDAYS = 31, WEEKEND = 96, MAX_WEEKS = 4;

    /** One bit a day, Monday first. */
    public final int days;
    /** 1 for every week, 2 for every other week, and so on. */
    public final int weeks;
    /** Minutes after midnight. */
    public final int minute;

    public Repeat(int days, int weeks, int minute) {
        if (days < 1 || days > DAILY) throw new IllegalArgumentException("Choose at least one day of the week.");
        if (weeks < 1 || weeks > MAX_WEEKS) throw new IllegalArgumentException("Reminders can repeat every one to four weeks.");
        if (minute < 0 || minute >= 24 * 60) throw new IllegalArgumentException("Give a time of day.");
        this.days = days; this.weeks = weeks; this.minute = minute;
    }
    public static int bit(DayOfWeek d) { return 1 << (d.getValue() - 1); }
    /** At this moment's time of day. */
    public static Repeat at(int days, int weeks, long moment, ZoneId zone) {
        ZonedDateTime z = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(moment), zone);
        return new Repeat(days, weeks, z.getHour() * 60 + z.getMinute());
    }

    private static LocalDate date(long moment, ZoneId zone) { return java.time.Instant.ofEpochMilli(moment).atZone(zone).toLocalDate(); }
    private long moment(LocalDate d, ZoneId zone) { return d.atTime(LocalTime.of(minute / 60, minute % 60)).atZone(zone).toInstant().toEpochMilli(); }
    private boolean on(LocalDate d) { return (days & bit(d.getDayOfWeek())) != 0; }

    /** The first time at or after this moment, in whichever week that is. */
    public long first(long from, ZoneId zone) {
        LocalDate d = date(from, zone);
        // The moment itself was cut to a whole minute.
        while (!on(d) || moment(d, zone) + 59_999 < from) d = d.plusDays(1);
        return moment(d, zone);
    }
    /** The time after this one, passing over the weeks in between. */
    public long after(long last, ZoneId zone) {
        LocalDate d = date(last, zone);
        do {
            d = d.plusDays(1);
            if (d.getDayOfWeek() == DayOfWeek.MONDAY) d = d.plusWeeks(weeks - 1);
        } while (!on(d));
        return moment(d, zone);
    }
    /** The time before this one. */
    long before(long moment, ZoneId zone) {
        LocalDate d = date(moment, zone);
        do {
            d = d.minusDays(1);
            if (d.getDayOfWeek() == DayOfWeek.SUNDAY) d = d.minusWeeks(weeks - 1);
        } while (!on(d));
        return moment(d, zone);
    }

    /** "Every day", "Mon to Fri", "Every Tue, Thu", "Every 2 weeks · Tue". */
    public String text(boolean spanish) {
        String said;
        if (days == DAILY) said = spanish ? "Cada día" : "Every day";
        else if (days == WEEKDAYS) said = spanish ? "De lunes a viernes" : "Mon to Fri";
        else if (days == WEEKEND) said = spanish ? "Fines de semana" : "Weekends";
        else {
            StringBuilder b = new StringBuilder();
            for (DayOfWeek d : DayOfWeek.values()) if ((days & bit(d)) != 0) b.append(b.length() == 0 ? "" : ", ").append(name(d, spanish));
            if (weeks == 1) return (spanish ? "Cada " : "Every ") + b;
            said = b.toString();
        }
        return weeks == 1 ? said : (spanish ? "Cada " + weeks + " semanas · " : "Every " + weeks + " weeks · ") + said;
    }
    private static String name(DayOfWeek d, boolean spanish) {
        return d.getDisplayName(TextStyle.SHORT, spanish ? new Locale("es", "ES") : Locale.UK).replace(".", "");
    }

    String encode() { return days + "," + weeks + "," + minute; }
    static Repeat decode(String s) {
        try { String[] f = s.split(","); return f.length == 3 ? new Repeat(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2])) : null; }
        catch (IllegalArgumentException e) { return null; }
    }
}
