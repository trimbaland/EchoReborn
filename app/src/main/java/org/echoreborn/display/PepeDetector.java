package org.echoreborn.display;

import android.content.Context;
import org.echoreborn.display.core.wake.WakeHead;
import org.tensorflow.lite.Interpreter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Local wake detector: pretrained openWakeWord speech embeddings, then a small head trained for "Oye/Hey/Hola Pepe". */
final class PepeDetector implements AutoCloseable {
    static final int RATE=16000, FRAME=1280;
    private final Interpreter mel,embed;
    private final ByteBuffer audio=buffer(1760), mels=buffer(8*32), window=buffer(76*32), embedding=buffer(96);
    private final float[] previous=new float[480], history=new float[76*32], latest=new float[WakeHead.SIZE];
    private final WakeHead head;
    private final float threshold;
    private int frames, consecutive;
    private float[] warmHistory, warmFeatures;
    private float score;
    private static ByteBuffer buffer(int n){return ByteBuffer.allocateDirect(n*4).order(ByteOrder.nativeOrder());}
    private static ByteBuffer asset(Context c,String name) throws IOException {
        try(InputStream in=c.getAssets().open("pepe/"+name)){
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            byte[] part=new byte[8192];int n;
            while((n=in.read(part))!=-1)out.write(part,0,n);
            byte[] bytes=out.toByteArray();ByteBuffer result=ByteBuffer.allocateDirect(bytes.length).order(ByteOrder.nativeOrder());
            result.put(bytes).rewind();return result;
        }
    }
    PepeDetector(Context c,int sensitivity) throws IOException {
        ByteBuffer file=asset(c,"head.bin");byte[] raw=new byte[file.remaining()];file.get(raw);
        head=new WakeHead(raw);threshold=head.threshold(sensitivity);
        Interpreter.Options options=new Interpreter.Options().setNumThreads(1);
        Interpreter a=null,b=null;
        try{
            a=new Interpreter(asset(c,"melspectrogram.tflite"),new Interpreter.Options().setNumThreads(1).setUseXNNPACK(false));
            // The packaged mel graph starts at [1,1760]: Java allocates inside the
            // Interpreter constructor, so resizing an invalid default afterwards cannot work.
            if(!Arrays.equals(a.getInputTensor(0).shape(),new int[]{1,1760}))
                throw new IOException("Incorrect mel input shape");
            // Materialize dynamic output shape with a real inference before checking size.
            audio.rewind();a.run(audio,null);audio.rewind();
            b=new Interpreter(asset(c,"embedding_model.tflite"),options);
            window.rewind();b.run(window,null);window.rewind();
            if(a.getOutputTensor(0).numElements()!=8*32||b.getOutputTensor(0).numElements()!=96)
                throw new IOException("Unexpected wake model shape");
        }catch(IOException|RuntimeException|LinkageError error){
            if(a!=null)a.close();if(b!=null)b.close();throw error;
        }
        mel=a;embed=b;Arrays.fill(history,1f);
    }
    boolean accept(short[] pcm){
        audio.clear();for(float x:previous)audio.putFloat(x);
        for(short x:pcm)audio.putFloat(x);
        for(int i=0;i<480;i++)previous[i]=pcm[FRAME-480+i];
        audio.rewind();mels.clear();mel.run(audio,mels);mels.rewind();
        System.arraycopy(history,8*32,history,0,68*32);
        for(int i=68*32;i<history.length;i++)history[i]=mels.getFloat()/10+2;
        window.clear();for(float x:history)window.putFloat(x);
        window.rewind();embedding.clear();embed.run(window,embedding);embedding.rewind();
        for(int i=0;i<latest.length;i++)latest[i]=embedding.getFloat();
        score=head.accept(latest);
        if(++frames<head.frames+2){consecutive=0;return false;}
        if(score>=threshold)consecutive++;else consecutive=0;
        return consecutive==2;
    }
    /** Precompute neutral history once, then reset without a cold 800ms recognition gap. */
    void resetForWake(){
        if(warmHistory==null){
            Arrays.fill(previous,0);Arrays.fill(history,1);frames=consecutive=0;
            short[] silence=new short[FRAME];
            for(int i=0;i<head.frames+10;i++)accept(silence);
            warmHistory=history.clone();warmFeatures=head.snapshot();
        }
        Arrays.fill(previous,0);System.arraycopy(warmHistory,0,history,0,history.length);
        head.restore(warmFeatures);
        frames=head.frames+2;consecutive=0;score=0;
    }
    float score(){return score;}
    float threshold(){return threshold;}
    @Override public void close(){mel.close();embed.close();}
}
