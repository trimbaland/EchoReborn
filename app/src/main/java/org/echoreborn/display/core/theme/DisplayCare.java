package org.echoreborn.display.core.theme;

/** Event-driven home-screen protection. Durations use elapsed time, not wall time. */
public final class DisplayCare {
    public enum Mode { NORMAL, DIM, BLANK }
    public static final long DIM_AFTER_MS=5*60_000L, BLANK_AFTER_MS=10*60_000L, SHIFT_EVERY_MS=5*60_000L;
    // 3 logical pixels on a 960x480 panel, all content stays inside the safe margin.
    private static final int[] X={0,3,3,0,-3,-3,-3,0,3}, Y={0,0,3,3,3,0,-3,-3,-3};
    private DisplayCare(){}
    public static Mode mode(boolean eligible, boolean care, boolean blankNight, boolean night, long idleMs) {
        if(!eligible) return Mode.NORMAL;
        if(blankNight && night && idleMs>=BLANK_AFTER_MS) return Mode.BLANK;
        if(care && idleMs>=DIM_AFTER_MS) return Mode.DIM;
        return Mode.NORMAL;
    }
    public static long nextTransition(boolean eligible, boolean care, boolean blankNight, boolean night, long idleMs) {
        if(!eligible) return Long.MAX_VALUE;
        long next=Long.MAX_VALUE;
        if(care && idleMs<DIM_AFTER_MS) next=DIM_AFTER_MS-idleMs;
        if(blankNight && night && idleMs<BLANK_AFTER_MS) next=Math.min(next, BLANK_AFTER_MS-idleMs);
        return next;
    }
    public static int offsetIndex(long elapsedSinceStart) {
        return (int)((Math.max(0,elapsedSinceStart)/SHIFT_EVERY_MS)%X.length);
    }
    public static int x(int index){return X[index];}
    public static int y(int index){return Y[index];}
    /** Window-local request. -1 restores system policy. Blank is not suspend/off. */
    public static float brightness(Mode mode, boolean night, float nightBrightness, float systemSetting, boolean ringing) {
        if(ringing) return night ? Math.max(nightBrightness,0.12f) : -1f;
        if(mode==Mode.BLANK) return 0.01f;
        if(mode==Mode.DIM) {
            float base=night ? nightBrightness : Math.max(0.01f,Math.min(1f,systemSetting));
            return Math.max(0.01f,Math.min(0.25f,base*0.5f));
        }
        return night ? nightBrightness : -1f;
    }
}
