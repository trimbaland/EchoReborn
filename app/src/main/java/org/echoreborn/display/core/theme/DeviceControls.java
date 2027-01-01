package org.echoreborn.display.core.theme;

/** Pure device-control policy. Percentages are requested brightness / actual stream steps. */
public final class DeviceControls {
    private DeviceControls(){}
    public static int clamp(int value,int min,int max){return Math.max(min,Math.min(max,value));}
    public static int percent(int step,int max){return max<=0?0:Math.round(100f*step/max);}
    public static int volumeStep(int current,int max,String action,int percent,int lastAudible){
        switch(action){
            case "up":return clamp(current+Math.max(1,Math.round(max*.15f)),0,max);
            case "down":return clamp(current-Math.max(1,Math.round(max*.15f)),0,max);
            case "set":return clamp(Math.round(max*percent/100f),0,max);
            case "mute":return 0;
            case "unmute":return current>0?current:clamp(lastAudible,1,max);
            default:return current;
        }
    }
    /**
     * The loudest step at which the wake word still has a chance over music from
     * the same speaker. Another project found 10 of 15 right for this Echo.
     */
    public static int roomStep(int max){return Math.max(1,max*7/10);}
    /** What to play at, out of 100, to sound like the room step instead: the difference between two levels in decibels. */
    public static int roomLevel(float roomDb,float nowDb){
        if(!Float.isFinite(roomDb)||!Float.isFinite(nowDb)||nowDb<=roomDb)return 100;
        return clamp((int)Math.round(100*Math.pow(10,(roomDb-nowDb)/20)),15,100);
    }
    /** Least brightness for a readable night screen with the lights on, in use and once idle. */
    public static final int LIT_NIGHT=45, LIT_NIGHT_IDLE=30;
    /** @param lit the lights are on, or nothing can say; @param lux NaN when there is no reading to trust */
    public static int adaptive(int phase,float night,boolean lit,float lux){
        boolean known=Float.isFinite(lux)&&lux>=0;
        // Log-scale response to typical indoor illumination, bounded & quantized.
        int value=known?clamp(Math.round((3+Math.round(97f*(float)(Math.log10(1+lux)/3.7)))/5f)*5,3,100):0;
        if(phase==Palette.NIGHT){
            if(lit)return Math.max(LIT_NIGHT,value);
            // The chosen night level in the dark, a little more by the light of a hallway.
            return clamp(Math.round(100*night)+(known?Math.round(Math.min(lux,RoomLight.LIT_LUX)*2):0),3,LIT_NIGHT);
        }
        return known?value:phase==Palette.EVENING?30:phase==Palette.MORNING?45:70;
    }
    public static int brightnessTarget(int current,String action,int percent){
        return clamp(action.equals("up")?current+10:action.equals("down")?current-10:percent,3,100);
    }
    /** @param night the night colours are showing */
    public static float effective(DisplayCare.Mode mode,int requested,boolean ringing,boolean night,boolean lit){
        float normal=clamp(requested,3,100)/100f;
        if(ringing)return Math.max(.12f,normal);
        if(mode==DisplayCare.Mode.BLANK)return .01f;
        if(mode==DisplayCare.Mode.DIM){
            float idle=Math.max(.01f,Math.min(.25f,normal*.5f));
            // Night starts from so little that halving it again leaves nothing to see.
            return night?Math.max(idle,Math.min(normal,lit?LIT_NIGHT_IDLE/100f:.03f)):idle;
        }
        return normal;
    }
}
