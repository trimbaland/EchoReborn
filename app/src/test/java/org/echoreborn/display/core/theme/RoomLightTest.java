package org.echoreborn.display.core.theme;
import org.junit.Test;
import static org.junit.Assert.*;
public class RoomLightTest {
    private static long settle(RoomLight r,long now){
        for(int i=0;i<60;i++){long again=r.settle(now);if(again<0)return now;now+=again;}
        throw new AssertionError("never settles");
    }
    @Test public void lightsOffIsNoticedFromASingleReading(){
        // Android's light sensor speaks only when the light changes: one reading has to be enough.
        RoomLight r=new RoomLight(false);
        r.read(150,0);assertTrue(r.lit());
        r.read(0,1000);assertTrue("not at once",r.lit());
        long now=settle(r,1000);assertFalse(r.lit());assertEquals(0,r.lux(),0);assertTrue(now<=12_000);
        r.read(150,now);assertTrue("lights on counts at once",r.lit());
        settle(r,now);assertEquals(150,r.lux(),0);
    }
    @Test public void passingHandAndTwilightDoNotFlicker(){
        RoomLight r=new RoomLight(true);
        r.read(40,0);r.read(0,1000);r.settle(2000);r.read(40,3000);settle(r,3000);assertTrue(r.lit());
        r.read(5,20_000);settle(r,20_000);assertTrue("between the two levels nothing changes",r.lit());
        r.read(1,40_000);settle(r,40_000);assertFalse(r.lit());
        r.read(5,60_000);settle(r,60_000);assertFalse(r.lit());
    }
    @Test public void sensorThatHasNeverShownLightIsNotBelieved(){
        RoomLight r=new RoomLight(false);
        assertTrue(r.lit());
        r.read(0,0);settle(r,0);assertTrue(r.lit());assertTrue(Float.isNaN(r.lux()));assertEquals(0,r.raw(),0);
        r.read(200,50_000);settle(r,50_000);assertTrue(r.proven());
        r.read(0,60_000);settle(r,60_000);assertFalse(r.lit());
    }
    @Test public void startsAndReturnsWithoutAFlash(){
        RoomLight r=new RoomLight(true);
        assertFalse("a restart at four in the morning",r.lit());
        r.read(0,0);assertFalse(r.lit());
        r.pause();assertFalse(r.lit());assertTrue(Float.isNaN(r.lux()));assertEquals(-1,r.settle(5000));
        r.read(90,6000);assertTrue(r.lit());
        r.pause();assertTrue(r.lit());
        r.read(0,9000);assertFalse("the first reading back needs no wait",r.lit());
        r.unavailable();assertTrue(r.lit());
        r.read(Float.NaN,1);r.read(-1,1);assertTrue(Float.isNaN(r.raw()));
    }
}
