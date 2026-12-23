package org.echoreborn.display.core.weather;

import org.echoreborn.display.core.util.Json;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Answers "can the washing go out?": is it raining, when will that change, and
 * how sure is it. Built from the forecast's quarter-hours for the next two
 * hours and its hourly amounts and chances after that. It is a forecast, so
 * times are rounded and always "about".
 */
public final class RainOutlook {
    public enum Kind { UNKNOWN, RAINING, SOON, POSSIBLE, LATER, DRY }
    public static final RainOutlook NONE = new RainOutlook(Kind.UNKNOWN, 0, false);

    /** Below this in a quarter of an hour the ground stays dry. */
    private static final double WET = .1;
    private static final long QUARTER = 15 * 60_000L, HOUR = 60 * 60_000L, NEAR = 2 * HOUR, FAR = 12 * HOUR;

    public final Kind kind;
    /** When the rain starts, or stops if it is raining. 0 if the forecast does not say. */
    public final long at;
    public final boolean snow;
    private RainOutlook(Kind kind, long at, boolean snow) { this.kind = kind; this.at = at; this.snow = snow; }

    /** One stretch of the forecast; the provider stamps each with its end. */
    static final class Slot {
        final long from, to; final Double amount, chance; final boolean snow;
        Slot(long to, long length, Double amount, Double chance, boolean snow) { this.to = to; from = to - length; this.amount = amount; this.chance = chance; this.snow = snow; }
        boolean wet() { return amount != null && amount >= WET; }
    }
    static List<Slot> slots(Object series, long length, ZoneId zone) {
        List<Slot> out = new ArrayList<>();
        List<Object> times = Json.arr(Json.path(series, "time"));
        if (times != null) for (int i = 0; i < times.size() && out.size() < 800; i++) try {
            long to = LocalDateTime.parse(String.valueOf(times.get(i))).atZone(zone).toInstant().toEpochMilli();
            Double code = at(series, "weather_code", i);
            out.add(new Slot(to, length, at(series, "precipitation", i), at(series, "precipitation_probability", i), code != null && (code >= 71 && code <= 77 || code == 85 || code == 86)));
        } catch (RuntimeException odd) { /* one unreadable entry */ }
        return out;
    }
    private static Double at(Object series, String field, int i) {
        List<Object> a = Json.arr(Json.path(series, field));
        Object v = a != null && i < a.size() ? a.get(i) : null;
        return v instanceof Number && Double.isFinite(((Number) v).doubleValue()) ? ((Number) v).doubleValue() : null;
    }

    static RainOutlook of(List<Slot> quarters, List<Slot> hours, long now) {
        List<Slot> near = new ArrayList<>(), later = new ArrayList<>();
        for (Slot s : quarters) if (s.to > now && s.from < now + NEAR) { if (s.amount == null) return NONE; near.add(s); }
        for (Slot s : hours) if (s.to > now && s.from < now + FAR) later.add(s);
        if (near.size() < 6) return NONE;
        boolean raining = near.get(0).from <= now && near.get(0).wet();
        long nearEnd = near.get(near.size() - 1).to;
        if (raining) {
            for (int i = 1; i < near.size(); i++) if (!near.get(i).wet() && (i + 1 >= near.size() || !near.get(i + 1).wet())) return new RainOutlook(Kind.RAINING, near.get(i).from, snow(later, now));
            for (Slot h : later) if (h.from >= nearEnd - HOUR && h.to > nearEnd && h.amount != null && h.amount < 2 * WET) return new RainOutlook(Kind.RAINING, Math.max(nearEnd, h.from), snow(later, now));
            return new RainOutlook(Kind.RAINING, 0, snow(later, now));
        }
        for (Slot s : near) if (s.wet()) return new RainOutlook(Kind.SOON, Math.max(now, s.from), snow(later, s.from));
        for (Slot h : later) {
            boolean likely = h.chance != null && h.chance >= 60 || h.amount != null && h.amount >= 2 * WET && (h.chance == null || h.chance >= 35);
            if (!likely) continue;
            // The amounts say dry but the odds do not: worth knowing before hanging anything out.
            if (h.from < nearEnd - QUARTER) return new RainOutlook(Kind.POSSIBLE, Math.max(now, h.from), h.snow);
            return new RainOutlook(Kind.LATER, h.from, h.snow);
        }
        return later.size() < 10 ? NONE : new RainOutlook(Kind.DRY, 0, false);
    }
    private static boolean snow(List<Slot> hours, long when) { for (Slot h : hours) if (h.to > when) return h.snow; return false; }

    /** Worth a brighter colour: it affects what someone does in the next couple of hours. */
    public boolean pressing() { return kind == Kind.RAINING || kind == Kind.SOON || kind == Kind.POSSIBLE; }

    /** One short line, or "" when the forecast cannot say. */
    public String text(long now, ZoneId zone, boolean es, boolean use24h) {
        String what = snow ? (es ? "Nieve" : "Snow") : es ? "Lluvia" : "Rain";
        switch (kind) {
            case RAINING:
                if (at <= 0) return es ? what + " durante horas" : what + " for a few hours";
                return es ? what + " hasta " + about(now, zone, true, use24h) : what + " until " + about(now, zone, false, use24h);
            case SOON:
                long m = (at - now) / 60_000;
                if (m < 8) return es ? what + " en breve" : what + " any minute";
                long r = Math.round(m / 5.0) * 5;
                return r > 90 ? (es ? "Seco hasta " : "Dry until ") + about(now, zone, es, use24h) : es ? what + " en unos " + r + " min" : what + " in about " + r + " min";
            case POSSIBLE: return es ? "Puede llover pronto" : "Might rain soon";
            case LATER: return (es ? "Seco hasta " : "Dry until ") + about(now, zone, es, use24h);
            case DRY: return es ? "Sin lluvia en 12 horas" : "Dry for 12 hours";
            default: return "";
        }
    }
    /** For the corner of the screen, only when it is pressing. */
    public String brief(long now, boolean es) {
        long m = (at - now) / 60_000;
        if (kind != Kind.SOON || m > 90) return "";
        String what = snow ? (es ? "Nieve" : "Snow") : es ? "Lluvia" : "Rain";
        return m < 8 ? what : what + " " + Math.round(m / 5.0) * 5 + " min";
    }
    private String about(long now, ZoneId zone, boolean es, boolean use24h) {
        long step = at - now < NEAR ? QUARTER : HOUR, when = Math.round(at / (double) step) * step;
        java.time.ZonedDateTime t = Instant.ofEpochMilli(when).atZone(zone);
        if (use24h || es) return (es ? "las " : "about ") + t.format(DateTimeFormatter.ofPattern("H:mm"));
        return "about " + t.format(DateTimeFormatter.ofPattern(t.getMinute() == 0 ? "h a" : "h:mm a", Locale.UK)).toLowerCase(Locale.UK).replace(" ", "");
    }
}
