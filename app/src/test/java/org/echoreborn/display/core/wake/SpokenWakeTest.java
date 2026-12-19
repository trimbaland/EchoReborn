package org.echoreborn.display.core.wake;

import org.junit.Test;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;
import static org.junit.Assert.*;

/** Synthetic speech regression, not a claim about real microphones or users. */
public class SpokenWakeTest {
    private final Map<String,short[]> speech=new HashMap<>();
    public SpokenWakeTest()throws Exception{
        try(BufferedReader r=new BufferedReader(new InputStreamReader(Objects.requireNonNull(getClass().getResourceAsStream("/wake-fixture.txt")),StandardCharsets.UTF_8))){
            String line;while((line=r.readLine())!=null){
                if(line.startsWith("#")||line.isEmpty())continue;
                String[] split=line.split("=",2);byte[] data=Base64.getDecoder().decode(split[1]);
                try(GZIPInputStream in=new GZIPInputStream(new ByteArrayInputStream(data));ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
                    byte[] bytes=out.toByteArray();short[] samples=new short[bytes.length/2];ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);speech.put(split[0],samples);
                }
            }
        }
    }
    private short[][] frames(String word,double gain,double rate,double noise,int seed){
        short[] a=speech.get(word);short[][] f=new short[130][320];Random r=new Random(seed);int offset=9600;
        for(int i=0;i<f.length*320;i++){
            int pos=(int)((i-offset)*rate);
            double v=i>=offset&&pos<a.length?a[pos]*gain:0;
            f[i/320][i%320]=(short)Math.max(-32768,Math.min(32767,Math.round(v+r.nextGaussian()*noise)));
        }
        return f;
    }
    private float[][] capture(short[][] f){
        LocalKeyword.Capture c=new LocalKeyword.Capture();for(short[] b:f)c.accept(b);return c.finish();
    }
    private boolean detected(short[][] f,LocalKeyword.Matcher m){
        LocalKeyword.Segmenter s=new LocalKeyword.Segmenter(LocalKeyword.HIGH);
        for(short[] b:f){float[][] w=s.accept(b);if(w!=null&&m.matches(w))return true;}return false;
    }
    @Test public void voiceAtDifferentLevelsAndSimilarWords(){
        List<float[][]> p=Arrays.asList(capture(frames("Jarvis",1,.97,20,1)),capture(frames("Jarvis",.85,1.02,20,2)),capture(frames("Jarvis",.7,1.06,20,3)));
        assertTrue(LocalKeyword.consistent(p));
        LocalKeyword.Matcher m=new LocalKeyword.Matcher(p,LocalKeyword.HIGH);
        int hits=0;
        for(double gain:new double[]{1,.30,.10})for(double rate:new double[]{.97,1.00,1.02,1.06})
            if(detected(frames("Jarvis",gain,rate,gain==.1?10:45,42),m))hits++;
        assertTrue("moderate perturbations: "+hits+"/12",hits>=11);
        for(String word:new String[]{"Paris","service","James","weather","turn_the_lights_on"})
            assertFalse("confusable: "+word,detected(frames(word,.3,1,45,4),m));
    }
}
