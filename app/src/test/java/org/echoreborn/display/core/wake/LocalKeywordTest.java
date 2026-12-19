package org.echoreborn.display.core.wake;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class LocalKeywordTest {
    private float[][] sample(int length,int band){
        float[][] a=new float[length][LocalKeyword.DIM];
        for(int i=0;i<length;i++)a[i][(band+i/8)%LocalKeyword.DIM]=1f;
        return a;
    }
    @Test public void sameTemplateAndDifferentTemplate(){
        float[][] a=sample(30,1),b=sample(30,7);
        assertEquals(0,LocalKeyword.distance(a,a),0.00001);
        assertTrue(LocalKeyword.distance(a,b)>0.4);
        List<float[][]> profile=Arrays.asList(a,a,a);
        assertTrue(LocalKeyword.consistent(profile));
        assertTrue(LocalKeyword.matches(a,profile));
        assertFalse(LocalKeyword.matches(b,profile));
        assertFalse(LocalKeyword.matches(sample(80,1),profile));
        assertEquals(3,LocalKeyword.decode(LocalKeyword.encode(profile)).size());
    }
    @Test public void segmenterRequiresSpeechAndPause(){
        LocalKeyword.Segmenter segment=new LocalKeyword.Segmenter();
        short[] quiet=new short[LocalKeyword.FRAME],tone=new short[LocalKeyword.FRAME];
        for(int i=0;i<tone.length;i++)tone[i]=(short)(3000*Math.sin(i*0.2));
        for(int i=0;i<20;i++)assertNull(segment.accept(quiet));
        for(int i=0;i<25;i++)assertNull(segment.accept(tone));
        for(int i=0;i<14;i++)assertNull(segment.accept(quiet));
        float[][] sample=segment.accept(quiet);
        assertNotNull(sample);assertEquals(25,sample.length);
        for(int i=0;i<100;i++)assertNull(segment.accept(tone));
        for(int i=0;i<15;i++)assertNull(segment.accept(quiet));
    }
    @Test public void explicitSampleAcceptsQuietSpeechAndRejectsSilence(){
        LocalKeyword.Capture capture=new LocalKeyword.Capture(),silent=new LocalKeyword.Capture(),longNoise=new LocalKeyword.Capture();
        short[] quiet=new short[LocalKeyword.FRAME],soft=new short[LocalKeyword.FRAME],background=new short[LocalKeyword.FRAME];
        for(int i=0;i<soft.length;i++){soft[i]=(short)(85*Math.sin(i*0.2));background[i]=(short)(10*Math.sin(i*0.7));}
        for(int i=0;i<LocalKeyword.Capture.FRAMES;i++){
            boolean complete=capture.accept(i>=30&&i<65?soft:background);
            assertEquals(i==LocalKeyword.Capture.FRAMES-1,complete);
            silent.accept(quiet);longNoise.accept(soft);
        }
        assertNotNull(capture.finish());assertEquals(35,capture.finish().length);
        assertNull(silent.finish());assertNull(longNoise.finish());
    }
    @Test public void malformedProfilesRejected(){
        assertTrue(LocalKeyword.decode(new byte[]{127,0,0,0}).isEmpty());
        assertFalse(LocalKeyword.consistent(Arrays.asList(sample(30,1),sample(30,7),sample(30,3))));
    }
}
