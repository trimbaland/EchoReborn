package org.echoreborn.display;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Single-owner local microphone worker, identical primary audio route to the working Ask button. */
final class WakeController {
    interface WakeTest { void feedback(String message); void finished(String error); }
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"pepe-wake"));
    private final Runnable activate,redraw;
    private volatile int generation;
    private String lastError="";
    private String status="Off";
    private boolean requested,closed,testing;
    private int armedSensitivity=-1;
    private WakeTest wakeTest;
    WakeController(Context c,Runnable activate,Runnable redraw){
        context=c.getApplicationContext();this.activate=activate;this.redraw=redraw;
    }
    String status(){return status;}
    String lastError(){return lastError;}
    boolean enrolling(){return testing;}
    private void status(String s){status=s;redraw.run();}
    void arm(int sensitivity){
        if(closed||testing||(requested&&armedSensitivity==sensitivity))return;
        requested=true;lastError="";armedSensitivity=sensitivity;int g=++generation;status("Starting…");
        worker.execute(()->listen(g,false,sensitivity));
    }
    void test(int sensitivity,WakeTest cb){
        if(closed||testing)return;
        requested=false;lastError="";testing=true;wakeTest=cb;int g=++generation;status("Testing…");
        worker.execute(()->listen(g,true,sensitivity));
    }
    private AudioRecord openMicrophone(){
        int min=AudioRecord.getMinBufferSize(PepeDetector.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(min<=0)throw new IllegalStateException("Audio format unavailable");
        AudioRecord mic=new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,PepeDetector.RATE,
            AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min,PepeDetector.RATE*8/10));
        if(mic.getState()!=AudioRecord.STATE_INITIALIZED){mic.release();throw new IllegalStateException("Mic initialization");}
        return mic;
    }
    private void listen(int g,boolean testMode,int sensitivity){
        if(g!=generation)return;
        AudioRecord mic=null;AcousticEchoCanceler aec=null;NoiseSuppressor ns=null;
        String error=null;boolean detected=false;String stage="model startup";
        try(PepeDetector detector=new PepeDetector(context,sensitivity)){
            if(g!=generation)return;
            stage="microphone opening";mic=openMicrophone();
            try{if(AcousticEchoCanceler.isAvailable()){aec=AcousticEchoCanceler.create(mic.getAudioSessionId());if(aec!=null)aec.setEnabled(true);}}catch(RuntimeException ignored){}
            try{if(NoiseSuppressor.isAvailable()){ns=NoiseSuppressor.create(mic.getAudioSessionId());if(ns!=null)ns.setEnabled(true);}}catch(RuntimeException ignored){}
            stage="microphone start";mic.startRecording();
            if(mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException("Mic not recording");
            main.post(()->{if(g==generation&&!closed&&!testMode)status("Ready");});
            short[] pcm=new short[PepeDetector.FRAME];
            int offset=0,frames=0,hits=0;
            double loudest=0;float best=0;
            long until=SystemClock.elapsedRealtime()+60000;
            while(g==generation){
                if(testMode&&SystemClock.elapsedRealtime()>until){error="Test finished. Reopen to test again.";break;}
                stage="microphone read";int n=mic.read(pcm,offset,pcm.length-offset);
                if(g!=generation)break;
                if(n<0)throw new IllegalStateException("Audio read failed ("+n+")");
                if(n==0){Thread.sleep(8);continue;}
                offset+=n;if(offset!=pcm.length)continue;offset=0;
                stage="keyword inference";boolean match=detector.accept(pcm);
                if(!testMode){if(match){detected=true;break;}continue;}
                double sum=0;for(short x:pcm)sum+=(double)x*x;
                loudest=Math.max(loudest,Math.sqrt(sum/pcm.length));
                best=Math.max(best,detector.score());
                if(match)hits++;
                if(++frames%6==0||match){
                    final int count=hits, level=(int)loudest, score=Math.round(best*100), threshold=Math.round(detector.threshold()*100);
                    final String info="Detected: "+count+"   |   Mic: "+level+" RMS\nPepe score: "+score+" / 100   |   Target: "+threshold;
                    main.post(()->{if(g==generation&&wakeTest!=null)wakeTest.feedback(info);});
                    loudest=0;best=0;
                }
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();error="Cancelled";}
        catch(java.io.IOException|RuntimeException|LinkageError e){
            android.util.Log.e("EchoRebornPepe","Failure at "+stage,e);
            String detail=e.getMessage();
            if(detail==null||detail.isEmpty())detail=e.getClass().getSimpleName();
            detail=detail.replace('\n',' ').replace('\r',' ');
            if(detail.length()>220)detail=detail.substring(0,220)+"…";
            error="Pepe: "+stage+" failed.\n"+detail;
        }
        finally{
            if(mic!=null){try{mic.stop();}catch(RuntimeException ignored){}}
            if(ns!=null){try{ns.release();}catch(RuntimeException ignored){}}
            if(aec!=null){try{aec.release();}catch(RuntimeException ignored){}}
            if(mic!=null){try{mic.release();}catch(RuntimeException ignored){}}
        }
        final String problem=error;final boolean hit=detected;
        main.post(()->{
            if(g!=generation||closed)return;
            requested=false;lastError=problem==null?"":problem;
            if(testMode){testing=false;WakeTest cb=wakeTest;wakeTest=null;status("Off");if(cb!=null)cb.finished(problem);}
            else if(hit)activate.run();
            else status(problem==null?"Off":"Unavailable");
        });
    }
    void pauseThen(Runnable after){
        if(closed)return;
        requested=false;++generation;cancelTest();status("Paused");
        worker.execute(()->main.post(()->{if(!closed)after.run();}));
    }
    private void cancelTest(){if(!testing)return;testing=false;WakeTest cb=wakeTest;wakeTest=null;if(cb!=null)cb.finished("Cancelled");}
    void disarm(){
        if(closed)return;
        if(!requested&&!testing&&("Off".equals(status)||"Paused".equals(status)||"Unavailable".equals(status)))return;
        pauseThen(()->{if(!requested&&!testing)status("Off");});
    }
    void close(){closed=true;requested=false;++generation;cancelTest();worker.shutdown();}
}
