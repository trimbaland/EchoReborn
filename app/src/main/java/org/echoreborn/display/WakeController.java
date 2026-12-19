package org.echoreborn.display;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import ai.picovoice.porcupine.Porcupine;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Local keyword detection. The existing platform mic APIs avoid a second audio framework. */
final class WakeController {
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r,"jarvis-wake"));
    private final Runnable activate, redraw;
    private volatile int generation;
    private String status = "Off";
    private String requestedKey = "";
    private boolean requested, closed;

    WakeController(Context context, Runnable activate, Runnable redraw) {
        this.context=context.getApplicationContext();this.activate=activate;this.redraw=redraw;
    }
    String status(){return status;}
    private void status(String s){status=s;redraw.run();}
    void arm(String key){
        if(closed||key.isEmpty()||(requested&&key.equals(requestedKey)))return;
        requested=true;requestedKey=key;
        final int g=++generation;
        status("Starting…");
        worker.execute(()->listen(g,key));
    }
    private void listen(int g,String key){
        if(g!=generation)return;
        Porcupine engine=null;
        AudioRecord mic=null;
        try{
            engine=new Porcupine.Builder().setAccessKey(key).setKeyword(Porcupine.BuiltInKeyword.JARVIS).build(context);
            if(g!=generation)return;
            int rate=engine.getSampleRate(),frames=engine.getFrameLength();
            int min=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0||frames<=0||frames>8192)throw new IllegalStateException();
            mic=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,rate,
                    AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min,frames*8));
            if(mic.getState()!=AudioRecord.STATE_INITIALIZED)throw new IllegalStateException();
            mic.startRecording();
            main.post(()->{if(g==generation&&!closed)status("Ready");});
            short[] pcm=new short[frames];
            int offset=0;
            while(g==generation){
                int n=mic.read(pcm,offset,frames-offset);
                if(n<=0)throw new IllegalStateException();
                offset+=n;
                if(offset!=frames)continue;
                offset=0;
                if(engine.process(pcm)>=0){
                    main.post(()->{
                        if(g==generation&&requested&&!closed){
                            requested=false;activate.run();
                        }
                    });
                    break;
                }
            }
        }catch(Exception|LinkageError e){
            main.post(()->{if(g==generation&&!closed){requested=false;status("Unavailable");}});
        }finally{
            if(mic!=null){try{mic.stop();}catch(RuntimeException ignored){}mic.release();}
            if(engine!=null)engine.delete();
        }
    }
    /** Invalidate the detection loop; the continuation runs after microphone release. */
    void pauseThen(Runnable after){
        if(closed)return;
        requested=false;++generation;status("Paused");
        worker.execute(()->main.post(()->{if(!closed)after.run();}));
    }
    void disarm(){
        if(closed)return;
        if(!requested&&("Off".equals(status)||"Paused".equals(status)||"Unavailable".equals(status)))return;
        pauseThen(()->{if(!requested)status("Off");});
    }
    void close(){closed=true;requested=false;++generation;worker.shutdown();}
}
