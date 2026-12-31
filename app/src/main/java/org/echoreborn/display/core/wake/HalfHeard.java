package org.echoreborn.display.core.wake;

/**
 * "Hey Pepe" said over loud music often reaches the detector too faintly to
 * wake it, yet clearly enough to notice. Music is then turned down for a few
 * seconds, so that saying it again is heard. Words in songs can cause this
 * too, so each time nobody follows it up the next one has to wait longer.
 */
public final class HalfHeard {
    /** Under half of what the least strict setting needs. Measured with tools/wake/train/loud_music.py. */
    public static final float SCORE = 0.2f;
    static final long QUIET_MS = 4_000, FIRST_WAIT_MS = 20_000, LONGEST_WAIT_MS = 5 * 60_000;

    private long until = Long.MIN_VALUE, nextAt = Long.MIN_VALUE, wait = FIRST_WAIT_MS;

    /** @return true when the music should go quiet now */
    public boolean noticed(long now, boolean music) {
        if (!music || now < nextAt && nextAt - now <= QUIET_MS + LONGEST_WAIT_MS) return false;
        until = now + QUIET_MS; nextAt = until + wait;
        wait = Math.min(LONGEST_WAIT_MS, wait * 3);
        return true;
    }
    public boolean quiet(long now) { return left(now) > 0; }
    public long left(long now) { return until - now > QUIET_MS ? 0 : Math.max(0, until - now); } // the clock may be set back
    /** Somebody really was calling. */
    public void woken() { wait = FIRST_WAIT_MS; nextAt = Long.MIN_VALUE; }
}
