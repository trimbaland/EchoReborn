package org.echoreborn.display.core.theme;

/**
 * Whether the lights are on in the room, from the light sensor. Coming on counts
 * at once; going off counts after a few seconds, so a passing hand changes nothing.
 * Until the sensor has shown light at least once, a dark reading may only mean that
 * it does not work here, and the room counts as lit: too bright beats unreadable.
 */
public final class RoomLight {
    public static final float LIT_LUX=8, DARK_LUX=3;
    public static final long DARK_AFTER_MS=4000, STEP_MS=1000;

    private float raw=Float.NaN, level=Float.NaN;
    private boolean proven, lit;
    private long lowSince=-1;

    /** @param proven the sensor has shown light on this device before */
    public RoomLight(boolean proven){this.proven=proven;lit=!proven;}

    /** A new reading. Android sends one only when the light changes, so {@link #settle} has to finish the job. */
    public void read(float lux,long now){
        if(!Float.isFinite(lux)||lux<0)return;
        boolean first=!Float.isFinite(raw);
        raw=lux;
        if(first)level=lux;
        if(lux>=LIT_LUX){proven=true;lit=true;lowSince=-1;}
        else if(lux>DARK_LUX||!lit)lowSince=-1;
        else if(lowSince<0)lowSince=first?now-DARK_AFTER_MS:now;
        settle(now);
    }

    /** Moves towards the latest reading. Returns the time until the next call is needed, or -1 when there is nothing left to do. */
    public long settle(long now){
        if(!Float.isFinite(raw))return -1;
        level+=(raw-level)*.5f;
        if(Math.abs(raw-level)<=Math.max(.5f,raw*.05f))level=raw;
        if(lowSince>=0&&proven&&now-lowSince>=DARK_AFTER_MS){lit=false;lowSince=-1;}
        return level!=raw||lowSince>=0&&proven?STEP_MS:-1;
    }

    /** The app is leaving the screen. What the room was like is kept until the next reading. */
    public void pause(){raw=level=Float.NaN;lowSince=-1;}
    /** There is no sensor to ask. */
    public void unavailable(){pause();lit=true;}

    public boolean lit(){return lit;}
    public boolean proven(){return proven;}
    /** The smoothed light level, or NaN when there is none to be trusted. */
    public float lux(){return proven?level:Float.NaN;}
    /** What the sensor last said, trusted or not; NaN for nothing. */
    public float raw(){return raw;}
}
