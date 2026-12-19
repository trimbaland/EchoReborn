package org.echoreborn.display;

import android.content.Context;
import org.tensorflow.lite.Interpreter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Local experimental keyword classifier; pretrained openWakeWord speech embeddings. */
final class PepeDetector implements AutoCloseable {
    static final int RATE=16000, FRAME=1280;
    private final Interpreter mel,embed;
    private final ByteBuffer audio=buffer(1760), mels=buffer(8*32), window=buffer(76*32), embedding=buffer(96);
    private final float[] previous=new float[480], history=new float[76*32], features=new float[8*96], weights=new float[8*96];
    private final float intercept, threshold;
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
        ByteBuffer head=asset(c,"head.bin").order(ByteOrder.LITTLE_ENDIAN);
        if(head.remaining()!=12+weights.length*4||head.get()!='P'||head.get()!='E'||head.get()!='P'||head.get()!='1')
            throw new IOException("Invalid wake model");
        float calibrated=head.getFloat();intercept=head.getFloat();for(int i=0;i<weights.length;i++)weights[i]=head.getFloat();
        threshold=Math.max(.25f,Math.min(.995f,calibrated+(sensitivity==0?.10f:sensitivity==2?-.12f:0)));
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
        System.arraycopy(features,96,features,0,features.length-96);
        for(int i=features.length-96;i<features.length;i++)features[i]=embedding.getFloat();
        double z=intercept;for(int i=0;i<features.length;i++)z+=features[i]*weights[i];
        score=(float)(1/(1+Math.exp(-z)));
        if(++frames<10){consecutive=0;return false;}
        if(score>=threshold)consecutive++;else consecutive=0;
        return consecutive==2;
    }
    /** Precompute neutral history once, then reset without a cold 800ms recognition gap. */
    void resetForWake(){
        if(warmHistory==null){
            Arrays.fill(previous,0);Arrays.fill(history,1);Arrays.fill(features,0);frames=consecutive=0;
            short[] silence=new short[FRAME];
            for(int i=0;i<24;i++)accept(silence);
            warmHistory=history.clone();warmFeatures=features.clone();
        }
        Arrays.fill(previous,0);System.arraycopy(warmHistory,0,history,0,history.length);
        System.arraycopy(warmFeatures,0,features,0,features.length);
        frames=10;consecutive=0;score=0;
    }
    float score(){return score;}
    float threshold(){return threshold;}
    @Override public void close(){mel.close();embed.close();}
}
