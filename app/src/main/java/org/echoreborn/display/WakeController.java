package org.echoreborn.display;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.echoreborn.display.core.wake.LocalKeyword;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Experimental enrolled keyword; one microphone worker, no network/third party key. */
final class WakeController {
    interface Enrolment {
        void progress(int count);
        void finished(List<float[][]> examples, String error);
    }
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"jarvis-wake"));
    private final Runnable activate,redraw;
    private volatile int generation;
    private String status="Off";
    private boolean requested,closed,enrolling;
    private Enrolment enrolment;

    WakeController(Context context,Runnable activate,Runnable redraw){
        this.context=context.getApplicationContext();this.activate=activate;this.redraw=redraw;
    }
    String status(){return status;}
    boolean enrolling(){return enrolling;}
    private void status(String s){status=s;redraw.run();}
    void arm(List<float[][]> examples){
        if(closed||examples.isEmpty()||requested||enrolling)return;
        requested=true;int g=++generation;status("Starting…");
        worker.execute(()->listen(g,examples,false));
    }
    void enrol(Enrolment callback){
        if(closed||enrolling)return;
        requested=false;enrolling=true;enrolment=callback;
        int g=++generation;status("Training…");
        worker.execute(()->listen(g,new ArrayList<>(),true));
    }
    private void listen(int g,List<float[][]> examples,boolean training){
        if(g!=generation)return;
        AudioRecord mic=null;String error=null;
        boolean detected=false;
        try{
            int min=AudioRecord.getMinBufferSize(LocalKeyword.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0)throw new IllegalStateException();
            mic=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,LocalKeyword.RATE,
                    AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min,LocalKeyword.FRAME*8));
            if(mic.getState()!=AudioRecord.STATE_INITIALIZED)throw new IllegalStateException();
            mic.startRecording();
            main.post(()->{if(g==generation&&!closed){if(training){if(enrolment!=null)enrolment.progress(0);}else status("Ready");}});
            short[] pcm=new short[LocalKeyword.FRAME];
            LocalKeyword.Segmenter segmenter=new LocalKeyword.Segmenter();
            int offset=0;long deadline=SystemClock.elapsedRealtime()+40_000;
            while(g==generation){
                if(training&&SystemClock.elapsedRealtime()>deadline){error="Timed out";break;}
                int n=mic.read(pcm,offset,pcm.length-offset);
                if(n<=0)throw new IllegalStateException();
                offset+=n;if(offset!=pcm.length)continue;offset=0;
                float[][] word=segmenter.accept(pcm);
                if(word==null)continue;
                if(training){
                    examples.add(word);
                    int count=examples.size();
                    if(count==LocalKeyword.PER_VOICE){
                        if(!LocalKeyword.consistent(examples))error="Samples did not match. Try again in a quiet room.";
                        break;
                    }
                    main.post(()->{if(g==generation&&enrolment!=null)enrolment.progress(count);});
                }else if(LocalKeyword.matches(word,examples)){detected=true;break;}
            }
        }catch(RuntimeException e){error="Microphone unavailable";}
        finally{if(mic!=null){try{mic.stop();}catch(RuntimeException ignored){}mic.release();}}
        final String problem=error;final boolean hit=detected;
        main.post(()->{
            if(g!=generation||closed)return;
            requested=false;
            if(training){enrolling=false;Enrolment cb=enrolment;enrolment=null;status("Off");
                if(cb!=null)cb.finished(problem==null?examples:new ArrayList<>(),problem);}
            else if(hit){activate.run();}
            else status(problem==null?"Off":"Unavailable");
        });
    }
    void pauseThen(Runnable after){
        if(closed)return;
        requested=false;++generation;cancelEnrolment();status("Paused");
        worker.execute(()->main.post(()->{if(!closed)after.run();}));
    }
    private void cancelEnrolment(){
        if(!enrolling)return;
        enrolling=false;Enrolment cb=enrolment;enrolment=null;
        if(cb!=null)cb.finished(new ArrayList<>(),"Cancelled");
    }
    void disarm(){
        if(closed)return;
        if(!requested&&!enrolling&&("Off".equals(status)||"Paused".equals(status)||"Unavailable".equals(status)))return;
        pauseThen(()->{if(!requested&&!enrolling)status("Off");});
    }
    void close(){closed=true;requested=false;++generation;cancelEnrolment();worker.shutdown();}
}
