package org.echoreborn.display.core.theme;
import org.echoreborn.display.core.settings.Settings;
import org.junit.Test;
import static org.junit.Assert.*;
public class DeviceControlsTest {
    @Test public void volumeSteps(){
        assertEquals(9,DeviceControls.volumeStep(7,15,"up",-1,7));
        assertEquals(5,DeviceControls.volumeStep(7,15,"down",-1,7));
        assertEquals(0,DeviceControls.volumeStep(1,15,"down",-1,1));
        assertEquals(15,DeviceControls.volumeStep(14,15,"up",-1,14));
        assertEquals(8,DeviceControls.volumeStep(0,15,"set",50,7));
        assertEquals(7,DeviceControls.volumeStep(0,15,"unmute",-1,7));
    }
    @Test public void displaySafetyAndFallback(){
        assertEquals(70,DeviceControls.adaptive(Palette.DAY,.04f,true,Float.NaN));
        assertEquals(4,DeviceControls.adaptive(Palette.NIGHT,.04f,false,Float.NaN));
        assertTrue(DeviceControls.adaptive(Palette.DAY,.04f,true,600)>DeviceControls.adaptive(Palette.DAY,.04f,true,2));
        assertEquals(3,DeviceControls.brightnessTarget(5,"down",-1));
        assertEquals(.01f,DeviceControls.effective(DisplayCare.Mode.BLANK,70,false,true,false),.001f);
        assertEquals(.25f,DeviceControls.effective(DisplayCare.Mode.DIM,70,false,false,true),.001f);
        assertEquals(.12f,DeviceControls.effective(DisplayCare.Mode.BLANK,3,true,true,false),.001f);
    }
    @Test public void nightFollowsTheRoom(){
        // Lights on, or no sensor to ask: readable, also once idle.
        for(float lux:new float[]{Float.NaN,8,40,300}){
            int b=DeviceControls.adaptive(Palette.NIGHT,.02f,true,lux);
            assertTrue(lux+" lux: "+b,b>=45);
            assertTrue(DeviceControls.effective(DisplayCare.Mode.DIM,b,false,true,true)>=.30f);
        }
        // Lights off: the level chosen in Settings, never halved to nothing.
        assertEquals(4,DeviceControls.adaptive(Palette.NIGHT,.04f,false,0));
        assertEquals(10,DeviceControls.adaptive(Palette.NIGHT,.10f,false,0));
        assertEquals(10,DeviceControls.adaptive(Palette.NIGHT,.04f,false,3));
        assertEquals(.03f,DeviceControls.effective(DisplayCare.Mode.DIM,4,false,true,false),.001f);
        // Someone who sets it lower by hand still gets that.
        assertEquals(.10f,DeviceControls.effective(DisplayCare.Mode.DIM,10,false,true,true),.001f);
    }
    @Test public void persistedBrightness(){
        Settings s=new Settings();
        assertTrue(s.brightnessAuto);
        s.brightnessAuto=false;s.manualBrightness=24;
        Settings r=Settings.decode(s.encode());
        assertFalse(r.brightnessAuto);assertEquals(24,r.manualBrightness);
    }

    @Test public void loudMusicLeavesRoomForTheWakeWord() {
        assertEquals(10, DeviceControls.roomStep(15)); assertEquals(1, DeviceControls.roomStep(1));
        assertEquals("at the room step", 100, DeviceControls.roomLevel(-12, -12)); assertEquals("quieter", 100, DeviceControls.roomLevel(-12, -30));
        assertEquals(50, DeviceControls.roomLevel(-12, -6), 1); assertEquals("never below what a dip would be", 15, DeviceControls.roomLevel(-60, 0));
        assertEquals("a device that cannot say", 100, DeviceControls.roomLevel(Float.NaN, 0));
    }
}
