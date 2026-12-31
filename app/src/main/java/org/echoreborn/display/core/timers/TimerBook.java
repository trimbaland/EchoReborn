package org.echoreborn.display.core.timers;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * All cooking timers. Pure logic: callers pass the current wall-clock time so
 * behaviour is deterministic and testable. Not thread-safe; the Android layer
 * accesses it from the main thread only.
 */
public final class TimerBook {
    public static final long MAX_DURATION_MS = 24L * 60 * 60 * 1000;
    public static final int MAX_TIMERS = 12;

    private final List<NamedTimer> timers = new ArrayList<>();
    private int nextId = 1;
    /** Where the display is; null means wherever the device says. */
    private ZoneId zone;

    public void setZone(ZoneId z) { zone = z; }
    private ZoneId zone() { return zone == null ? ZoneId.systemDefault() : zone; }

    public List<NamedTimer> all() {
        return Collections.unmodifiableList(timers);
    }

    public boolean isEmpty() {
        return timers.isEmpty();
    }

    /** Ringing first, then running/paused by soonest end, so the most urgent is on top. */
    public List<NamedTimer> sorted(long now) {
        List<NamedTimer> out = new ArrayList<>(timers);
        out.sort((a, b) -> {
            int ra = rank(a), rb = rank(b);
            if (ra != rb) return Integer.compare(ra, rb);
            return Long.compare(a.remaining(now), b.remaining(now));
        });
        return out;
    }

    private static int rank(NamedTimer t) {
        if (t.isRinging()) return 0;
        if (t.state == NamedTimer.State.RUNNING) return 1;
        if (t.state == NamedTimer.State.PAUSED) return 2;
        return 3;
    }

    /**
     * Starts a timer. If a timer with the same name (case-insensitive) is not
     * finished, a numbered name is used ("Pasta 2") rather than replacing it.
     */
    public NamedTimer start(String name, long durationMs, long now) {
        if (durationMs <= 0) throw new IllegalArgumentException("duration must be positive");
        durationMs = Math.min(durationMs, MAX_DURATION_MS);
        if (single() >= MAX_TIMERS) removeOldestFinished();
        if (single() >= MAX_TIMERS) throw new IllegalStateException(MAX_TIMERS + " timers are already set. Cancel one first.");
        String clean = cleanName(name);
        NamedTimer t = new NamedTimer(nextId++, uniqueName(clean), durationMs, now);
        timers.add(t);
        return t;
    }

    public static final long MAX_AHEAD_MS = 14L * 24 * 60 * 60 * 1000;
    /** Rings once at a time of day, up to two weeks ahead, and says what it was for. */
    public NamedTimer remind(String text, long at, long now) {
        if (at <= now) throw new IllegalArgumentException("That time has already passed.");
        if (at - now > MAX_AHEAD_MS) throw new IllegalArgumentException("Reminders can be at most two weeks ahead.");
        if (single() >= MAX_TIMERS) removeOldestFinished();
        if (single() >= MAX_TIMERS) throw new IllegalStateException(MAX_TIMERS + " timers and reminders are already set. Cancel one first.");
        return reminder(text, at, now);
    }
    private NamedTimer reminder(String text, long at, long now) {
        String clean = text == null ? "" : text.trim().replaceAll("\\s+", " ");
        if (clean.length() > 80) clean = clean.substring(0, 79).trim() + "…";
        if (clean.isEmpty()) clean = "Reminder";
        NamedTimer t = new NamedTimer(nextId++, clean.substring(0, 1).toUpperCase(Locale.ROOT) + clean.substring(1), at - now, now);
        t.reminder = true;
        timers.add(t);
        return t;
    }

    /** Rings on these days of the week, first at the given time or as soon after it as one of the days comes round. */
    public NamedTimer remind(String text, long at, long now, int days, int weeks) {
        Repeat repeat = Repeat.at(days, weeks, at, zone());
        long first = repeat.first(at, zone());
        while (first <= now) first = repeat.after(first, zone());
        if (at - now > MAX_AHEAD_MS) throw new IllegalArgumentException("Reminders can start at most two weeks ahead.");
        if (repeating() >= MAX_TIMERS) throw new IllegalStateException(MAX_TIMERS + " repeating reminders are already set. Cancel one first.");
        NamedTimer t = reminder(text, first, now);
        t.repeat = repeat;
        return t;
    }

    /** Repeating reminders stay for good, so they have twelve places of their own and leave the timers theirs. */
    private int single() { int n = 0; for (NamedTimer t : timers) if (t.repeat == null && t.series == 0) n++; return n; }
    private int repeating() { int n = 0; for (NamedTimer t : timers) if (t.repeat != null) n++; return n; }

    private void removeOldestFinished() {
        for (int i = 0; i < timers.size(); i++) {
            NamedTimer t = timers.get(i);
            if (t.state == NamedTimer.State.DONE && t.acknowledged) { timers.remove(i); return; }
        }
    }

    static String cleanName(String name) {
        String n = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (n.length() > 24) n = n.substring(0, 24).trim();
        if (n.isEmpty()) return "";
        return n.substring(0, 1).toUpperCase(Locale.ROOT) + n.substring(1);
    }

    private String uniqueName(String base) {
        if (base.isEmpty()) base = "Timer";
        if (!nameInUse(base)) return base;
        for (int i = 2; i < 100; i++) {
            String candidate = base + " " + i;
            if (!nameInUse(candidate)) return candidate;
        }
        return base;
    }

    private boolean nameInUse(String name) {
        for (NamedTimer t : timers) {
            if (!isFinished(t) && t.name.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    public NamedTimer byId(int id) {
        for (NamedTimer t : timers) if (t.id == id) return t;
        return null;
    }

    /** Active (not acknowledged-done) timer by name; prefix match as a fallback. */
    public NamedTimer findActive(String name) {
        if (name == null) return null;
        String n = name.trim().toLowerCase(Locale.ROOT);
        if (n.isEmpty()) return null;
        for (NamedTimer t : timers) {
            if (!isFinished(t) && t.name.toLowerCase(Locale.ROOT).equals(n)) return t;
        }
        for (NamedTimer t : timers) {
            if (!isFinished(t) && t.name.toLowerCase(Locale.ROOT).startsWith(n)) return t;
        }
        return null;
    }

    private static boolean isFinished(NamedTimer t) {
        return t.state == NamedTimer.State.DONE && t.acknowledged;
    }

    /** The only unfinished timer, if exactly one exists (for "how long is left?"). */
    public NamedTimer onlyActive() {
        NamedTimer found = null;
        for (int pass = 0; pass < 2 && found == null; pass++) for (NamedTimer t : timers) {
            // "How long is left?" is about the pasta, not about tomorrow's bins.
            if (t.state == NamedTimer.State.DONE || t.reminder != (pass == 1)) continue;
            if (found != null) return null;
            found = t;
        }
        return found;
    }

    public boolean pause(int id, long now) {
        NamedTimer t = byId(id);
        if (t == null || t.reminder || t.state != NamedTimer.State.RUNNING) return false;
        t.remainingMs = Math.max(0, t.endAtMs - now);
        t.state = NamedTimer.State.PAUSED;
        return true;
    }

    public boolean resume(int id, long now) {
        NamedTimer t = byId(id);
        if (t == null || t.state != NamedTimer.State.PAUSED) return false;
        t.endAtMs = now + t.remainingMs;
        t.state = NamedTimer.State.RUNNING;
        return true;
    }

    /** Adds time. Extending a finished timer restarts it with the extra time. */
    public boolean extend(int id, long extraMs, long now) {
        NamedTimer t = byId(id);
        if (t == null || extraMs <= 0) return false;
        switch (t.state) {
            case RUNNING:
                t.endAtMs = Math.min(t.endAtMs + extraMs, now + (t.reminder ? MAX_AHEAD_MS : MAX_DURATION_MS));
                t.durationMs += extraMs;
                break;
            case PAUSED:
                t.remainingMs = Math.min(t.remainingMs + extraMs, MAX_DURATION_MS);
                t.durationMs += extraMs;
                break;
            case DONE:
                t.state = NamedTimer.State.RUNNING;
                t.acknowledged = false;
                t.durationMs = extraMs;
                t.endAtMs = now + extraMs;
                break;
        }
        return true;
    }

    public boolean cancel(int id) {
        for (int i = 0; i < timers.size(); i++) {
            if (timers.get(i).id != id) continue;
            // A repeating reminder takes with it one that was put off for ten minutes.
            timers.removeIf(t -> t.id == id || t.series == id);
            return true;
        }
        return false;
    }

    private boolean moved;
    /** Whether a repeating reminder has a new time since this was last asked, so it needs saving even if nothing rings. */
    public boolean takeMoved() { boolean m = moved; moved = false; return m; }

    /** A repeating reminder missed by longer than this, because the display was off, waits for its next turn. */
    static final long LATE_MS = 12 * 3600_000L;
    /** Rings one turn of a repeating reminder and sets the next, so that ignoring today's cannot silence tomorrow's. */
    private NamedTimer turn(NamedTimer t, long now) {
        moved = true;
        long due = t.endAtMs, next = t.repeat.after(due, zone());
        // Off for years only if the clock was wrong; then the first day that suits will do.
        if (now - next > 366L * 24 * 3600_000) { next = t.repeat.first(now, zone()); due = 0; }
        while (next <= now) { due = next; next = t.repeat.after(due, zone()); }
        t.durationMs = next - now; t.endAtMs = next;
        if (now - due > LATE_MS) return null;
        // One left ringing since last time is replaced, not joined.
        timers.removeIf(x -> x.series == t.id);
        NamedTimer ring = new NamedTimer(nextId++, t.name, 0, now);
        ring.reminder = true; ring.series = t.id; ring.endAtMs = due; ring.state = NamedTimer.State.DONE;
        timers.add(ring);
        return ring;
    }
    /** Turns that were counted off while the clock was wrongly far ahead are given back. */
    private void bringBack(NamedTimer t, long now) {
        long most = MAX_AHEAD_MS + (t.repeat.weeks * 7L + 1) * 24 * 3600_000;
        if (t.endAtMs - now <= most) return;
        moved = true;
        if (t.endAtMs - now > 366L * 24 * 3600_000) { t.endAtMs = t.repeat.first(now, zone()); if (t.endAtMs <= now) t.endAtMs = t.repeat.after(t.endAtMs, zone()); return; }
        for (long before; (before = t.repeat.before(t.endAtMs, zone())) > now; ) t.endAtMs = before;
    }

    /**
     * Marks every running timer whose end has passed as DONE. Handles several
     * timers completing together (or while the device was asleep/off).
     * @return the timers that just completed, in completion order.
     */
    public List<NamedTimer> completeDue(long now) {
        List<NamedTimer> done = new ArrayList<>();
        for (NamedTimer t : new ArrayList<>(timers)) {
            if (t.repeat != null) {
                bringBack(t, now);
                if (t.endAtMs <= now) { NamedTimer ring = turn(t, now); if (ring != null) done.add(ring); }
                continue;
            }
            if (t.state == NamedTimer.State.RUNNING && t.endAtMs <= now) {
                t.state = NamedTimer.State.DONE;
                t.acknowledged = false;
                done.add(t);
            }
        }
        done.sort((a, b) -> Long.compare(a.endAtMs, b.endAtMs));
        return done;
    }

    /**
     * The device clock was corrected from one time to another. A countdown is a
     * length of time, so it carries on unchanged. Timers that never matched the
     * old time were set before a restart, against a right clock, and stay as they are.
     */
    public boolean clockChanged(long from, long to) {
        boolean moved = false;
        for (NamedTimer t : timers) {
            if (t.state != NamedTimer.State.RUNNING || t.reminder) continue;
            long left = t.endAtMs - from;
            if (left < 0 || left > t.durationMs + 1000) continue;
            t.endAtMs = to + left;
            moved = true;
        }
        return moved;
    }

    public List<NamedTimer> ringing() {
        List<NamedTimer> out = new ArrayList<>();
        for (NamedTimer t : timers) if (t.isRinging()) out.add(t);
        return out;
    }

    public boolean anyRinging() {
        for (NamedTimer t : timers) if (t.isRinging()) return true;
        return false;
    }

    /** A countdown is under way. Reminders do not count: they may be days off. */
    public boolean anyRunning() {
        for (NamedTimer t : timers) if (t.state == NamedTimer.State.RUNNING && !t.reminder) return true;
        return false;
    }

    /** Stops the alarm for all ringing timers and removes them from the list. */
    public int acknowledgeAll() {
        int n = 0;
        for (int i = timers.size() - 1; i >= 0; i--) {
            NamedTimer t = timers.get(i);
            if (t.state == NamedTimer.State.DONE) { timers.remove(i); n++; }
        }
        return n;
    }

    /** Next wall-clock end among running timers, or -1. */
    public long nextEnd() {
        long best = -1;
        for (NamedTimer t : timers) {
            if (t.state == NamedTimer.State.RUNNING && (best < 0 || t.endAtMs < best)) best = t.endAtMs;
        }
        return best;
    }

    public String encode() {
        StringBuilder b = new StringBuilder("v1\t").append(nextId);
        for (NamedTimer t : timers) b.append('\n').append(t.encode());
        return b.toString();
    }

    public static TimerBook decode(String data) {
        TimerBook book = new TimerBook();
        if (data == null || data.isEmpty()) return book;
        String[] lines = data.split("\n", -1);
        if (!lines[0].startsWith("v1\t")) return book;
        int maxId = 0;
        for (int i = 1; i < lines.length; i++) {
            NamedTimer t = NamedTimer.decode(lines[i]);
            if (t != null && book.byId(t.id) == null) {
                book.timers.add(t);
                maxId = Math.max(maxId, t.id);
            }
        }
        int stored = org.echoreborn.display.core.util.Codec.parseInt(lines[0].substring(3), 1);
        book.nextId = Math.max(stored, maxId + 1);
        return book;
    }
}
