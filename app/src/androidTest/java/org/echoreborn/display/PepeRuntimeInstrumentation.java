package org.echoreborn.display;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Runs against the actual Android native TFLite library and packaged model assets. */
public final class PepeRuntimeInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(InputStream in=getContext().getAssets().open("pepe-reference.bin")){
                byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)bytes.write(buf,0,n);
            }
            ByteBuffer ref=ByteBuffer.wrap(bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
            int frames=ref.getInt();
            if(frames!=48)throw new AssertionError("reference frame count");
            short[] pcm=new short[PepeDetector.FRAME];
            float maxDiff=0;
            try(PepeDetector detector=new PepeDetector(getTargetContext(),1)){
                for(int frame=0;frame<frames;frame++){
                    for(int i=0;i<pcm.length;i++) pcm[i]=ref.getShort();
                    detector.accept(pcm);
                    float expected=ref.getFloat(4+frames*PepeDetector.FRAME*2+4*frame);
                    float score=detector.score();
                    if(!Float.isFinite(score)||Math.abs(score-expected)>.03f)
                        throw new AssertionError("frame "+frame+": Java "+score+" vs Python "+expected);
                    maxDiff=Math.max(maxDiff,Math.abs(score-expected));
                }
            }
            // Reopen to catch native resource leaks/invalid model lifetime on repeat setup.
            try(PepeDetector detector=new PepeDetector(getTargetContext(),2)){
                short[] silence=new short[PepeDetector.FRAME];
                float baseline=Float.NaN;
                for(int cycle=0;cycle<12;cycle++){
                    detector.resetForWake();
                    for(int i=0;i<12;i++){
                        if(detector.accept(silence))throw new AssertionError("false wake on silence cycle "+cycle);
                    }
                    if(!Float.isFinite(detector.score()))throw new AssertionError("warm reset score");
                    if(cycle==0)baseline=detector.score();
                    else if(Math.abs(baseline-detector.score())>.0001f)throw new AssertionError("inconsistent reset");
                }
            }
            result.putString("stream","PEPE_RUNTIME_PASS: "+frames+" PCM frames; max score drift "+maxDiff+"; reopen and 12 warm resets passed");
            finish(Activity.RESULT_OK,result);
        }catch(Throwable e){
            android.util.Log.e("PepeRuntimeTest","Runtime failure",e);
            result.putString("stream","PEPE_RUNTIME_FAIL: "+android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
