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
        assertEquals(70,DeviceControls.adaptive(Palette.DAY,.04f,Float.NaN));
        assertEquals(4,DeviceControls.adaptive(Palette.NIGHT,.04f,Float.NaN));
        assertTrue(DeviceControls.adaptive(Palette.DAY,.04f,600)>DeviceControls.adaptive(Palette.DAY,.04f,2));
        assertEquals(3,DeviceControls.brightnessTarget(5,"down",-1));
        assertEquals(.01f,DeviceControls.effective(DisplayCare.Mode.BLANK,70,false),.001f);
        assertEquals(.25f,DeviceControls.effective(DisplayCare.Mode.DIM,70,false),.001f);
        assertEquals(.12f,DeviceControls.effective(DisplayCare.Mode.BLANK,3,true),.001f);
    }
    @Test public void persistedBrightness(){
        Settings s=new Settings();
        assertTrue(s.brightnessAuto);
        s.brightnessAuto=false;s.manualBrightness=24;
        Settings r=Settings.decode(s.encode());
        assertFalse(r.brightnessAuto);assertEquals(24,r.manualBrightness);
    }
}
