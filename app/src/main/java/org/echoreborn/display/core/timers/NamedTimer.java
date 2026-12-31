package org.echoreborn.display.core.timers;

import org.echoreborn.display.core.util.Codec;

import java.util.List;

/**
 * A named countdown. Running timers store an absolute wall-clock end time so
 * they survive process death, screen sleep and reboot; paused timers store the
 * remaining duration.
 */
public final class NamedTimer {
    public enum State { RUNNING, PAUSED, DONE }

    public final int id;
    public String name;
    public State state;
    /** Total length as last set (for progress display). */
    public long durationMs;
    /** Wall-clock end when RUNNING; completion time when DONE. */
    public long endAtMs;
    /** Remaining when PAUSED. */
    public long remainingMs;
    /** DONE timers ring until acknowledged. */
    public boolean acknowledged;
    /** Rings at a time of day rather than after a length of time, so a corrected clock does not move it. */
    public boolean reminder;
    /** When a reminder comes round again, or null for one that rings once. */
    public Repeat repeat;
    /** For one ringing (or put off for ten minutes) of a repeating reminder: that reminder's id. Otherwise 0. */
    public int series;

    public NamedTimer(int id, String name, long durationMs, long now) {
        this.id = id;
        this.name = name;
        this.durationMs = durationMs;
        this.state = State.RUNNING;
        this.endAtMs = now + durationMs;
        this.remainingMs = durationMs;
    }

    public long remaining(long now) {
        switch (state) {
            // Never more than its length, even while the clock is wrong after a power cut.
            case RUNNING: return reminder ? Math.max(0, endAtMs - now) : Math.max(0, Math.min(Math.max(durationMs, 0), endAtMs - now));
            case PAUSED: return remainingMs;
            default: return 0;
        }
    }

    /** Remaining whole seconds, rounded up so "0:00" only shows at completion. */
    public long remainingSeconds(long now) {
        return (remaining(now) + 999) / 1000;
    }

    public float progress(long now) {
        if (durationMs <= 0) return 1f;
        return 1f - Math.min(1f, remaining(now) / (float) durationMs);
    }

    public boolean isRinging() {
        return state == State.DONE && !acknowledged;
    }

    String encode() {
        return Codec.join(id, name, state.name(), durationMs, endAtMs, remainingMs, acknowledged ? 1 : 0, reminder ? 1 : 0, repeat == null ? "" : repeat.encode(), series);
    }

    static NamedTimer decode(String line) {
        List<String> f = Codec.fields(line);
        if (f.size() < 7) return null;
        int id = Codec.parseInt(f.get(0), -1);
        if (id < 0) return null;
        NamedTimer t = new NamedTimer(id, f.get(1), Codec.parseLong(f.get(3), 0), 0);
        try {
            t.state = State.valueOf(f.get(2));
        } catch (IllegalArgumentException e) {
            return null;
        }
        t.endAtMs = Codec.parseLong(f.get(4), 0);
        t.remainingMs = Codec.parseLong(f.get(5), 0);
        t.acknowledged = "1".equals(f.get(6));
        t.reminder = f.size() > 7 && "1".equals(f.get(7));
        if (t.reminder && f.size() > 8) t.repeat = Repeat.decode(f.get(8));
        if (t.reminder && f.size() > 9) t.series = Math.max(0, Codec.parseInt(f.get(9), 0));
        return t;
    }
}
