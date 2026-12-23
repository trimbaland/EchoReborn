package org.echoreborn.display.core.wake;

import org.junit.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import static org.junit.Assert.*;

public class WakeHeadTest {
    private static final int FRAMES=4;
    /** A hand-made head: one summary value per frame (the first input), and one unit that wants 1 then 2 in the last two frames. */
    private static byte[] file(int magic,int extra){
        int floats=2*96+96+1+FRAMES+1+1+1;
        ByteBuffer b=ByteBuffer.allocate(28+4*floats+extra).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(magic).putInt(FRAMES).putInt(1).putInt(1).putFloat(.9f).putFloat(.7f).putFloat(.5f);
        for(int i=0;i<96;i++)b.putFloat(i==0?10:0);           // mean
        for(int i=0;i<96;i++)b.putFloat(.5f);                  // scale
        for(int i=0;i<96;i++)b.putFloat(i==0?1:0);            // frame weights
        b.putFloat(0);
        b.putFloat(0).putFloat(0).putFloat(1).putFloat(2);     // oldest … newest
        b.putFloat(-4);b.putFloat(3);b.putFloat(-1);
        return b.array();
    }
    private static float[] input(float first){float[] e=new float[96];Arrays.fill(e,7);e[0]=first;return e;}
    private static float sigmoid(double z){return (float)(1/(1+Math.exp(-z)));}

    @Test public void readsFramesInOrder()throws Exception{
        WakeHead h=new WakeHead(file(0x32504550,0));
        assertEquals(sigmoid(-1),h.accept(input(10)),1e-6f);
        assertEquals(sigmoid(-1),h.accept(input(12)),1e-6f);          // 2*1 - 4 stays below zero
        assertEquals(sigmoid(3*(1+2*2-4)-1),h.accept(input(14)),1e-6f); // 1 then 2: 1 + 4 - 4
        assertEquals("the reverse order is not a match",sigmoid(-1),h.accept(input(8)),1e-6f);
    }
    @Test public void restoringAQuietStateRepeatsExactly()throws Exception{
        WakeHead h=new WakeHead(file(0x32504550,0));
        for(int i=0;i<7;i++)h.accept(input(12));
        float[] quiet=h.snapshot();float first=h.accept(input(14));
        for(int i=0;i<3;i++)h.accept(input(30+i));
        h.restore(quiet);assertEquals(first,h.accept(input(14)),0);
    }
    @Test public void sensitivityPicksItsOwnMeasuredThreshold()throws Exception{
        WakeHead h=new WakeHead(file(0x32504550,0));
        assertEquals(.9f,h.threshold(0),0);assertEquals(.7f,h.threshold(1),0);assertEquals(.5f,h.threshold(2),0);assertEquals(.5f,h.threshold(9),0);
    }
    @Test public void rejectsTheOldOrDamagedModel(){
        assertThrows(IOException.class,()->new WakeHead(file(0x31504550,0)));
        assertThrows(IOException.class,()->new WakeHead(file(0x32504550,4)));
        assertThrows(IOException.class,()->new WakeHead(new byte[10]));
    }
}
