package org.echoreborn.display.core.audio;

/**
 * Which of Android's microphone inputs to open. It matters for the speaker: on
 * the Echo Show 5, opening the "voice call" input moves everything being played
 * onto the audio driver's call path, which is quieter, thin and warbling, for as
 * long as the microphone stays open. Pepe listens all day, so that input is
 * only used when chosen or when the others deliver nothing.
 *
 * <p>An input that does not work on a device gives perfect digital silence, and
 * so does a microphone switched off with the button on top. The two look the
 * same until sound returns, so after a spell on another input the chosen one is
 * always tried again before settling for the other.
 */
public final class MicRoute {
    public static final int STANDARD = 0, PLAIN = 1, CALL = 2, COUNT = 3;
    static final long SILENT_MS = 10_000, REST_MS = 10 * 60_000L;

    private int chosen, step, works = -1;
    private long since, restUntil = Long.MIN_VALUE;

    private int at(int step) { return step == 0 ? chosen : step <= chosen ? step - 1 : step; }
    /** @return whether that changed anything */
    public synchronized boolean choose(int route) {
        if (route < 0 || route >= COUNT) route = STANDARD;
        if (route == chosen) return false;
        chosen = route; step = 0; works = -1; restUntil = Long.MIN_VALUE;
        return true;
    }
    public synchronized int current() { return at(step); }
    /** The microphone has just been opened. */
    public synchronized void opened(long now) { since = now; }

    /**
     * Called with everything read.
     * @param silent every sample was exactly zero, which no working microphone gives
     * @return true when the microphone should be opened again, on {@link #current()}
     */
    public synchronized boolean heard(boolean silent, long now) {
        if (!silent) {
            since = now;
            if (step == 0) { works = -1; return false; }
            if (works == step) return false;
            works = step; step = 0;
            return true;
        }
        if (now - since < SILENT_MS) return false;
        if (step == 0 && works > 0) { step = works; return true; }
        if (step == 0 && now < restUntil) return false;
        if (works == step && step > 0) { works = -1; step = 0; return true; }
        if (step == COUNT - 1) { step = 0; restUntil = now + REST_MS; return true; }
        step++;
        return true;
    }
}
