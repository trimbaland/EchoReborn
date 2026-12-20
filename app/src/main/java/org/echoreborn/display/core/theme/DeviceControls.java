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
    public static int adaptive(int phase,float night,float lux){
        if(Float.isFinite(lux)&&lux>=0){
            // Log-scale response to typical indoor illumination, bounded & quantized.
            int value=3+Math.round(97f*(float)(Math.log10(1+lux)/3.7));
            return clamp(Math.round(value/5f)*5,3,100);
        }
        return phase==Palette.NIGHT?clamp(Math.round(100*night),3,100):
            phase==Palette.EVENING?30:phase==Palette.MORNING?45:70;
    }
    public static int brightnessTarget(int current,String action,int percent){
        return clamp(action.equals("up")?current+10:action.equals("down")?current-10:percent,3,100);
    }
    public static float effective(DisplayCare.Mode mode,int requested,boolean ringing){
        float normal=clamp(requested,3,100)/100f;
        if(ringing)return Math.max(.12f,normal);
        if(mode==DisplayCare.Mode.BLANK)return .01f;
        if(mode==DisplayCare.Mode.DIM)return Math.max(.01f,Math.min(.25f,normal*.5f));
        return normal;
    }
}
