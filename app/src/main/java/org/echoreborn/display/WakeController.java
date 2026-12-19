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
        void progress(int count,String feedback);
        void recording(int count,String level);
        void finished(List<float[][]> examples, String error);
    }
    interface WakeTest {
        void feedback(String message);
        void finished(String error);
    }
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"jarvis-wake"));
    private final Runnable activate,redraw;
    private volatile int generation;
    private volatile boolean sampleRequested, capturing;
    private String status="Off";
    private boolean requested,closed,enrolling,testing;
    private int armedSensitivity=-1;
    private WakeTest wakeTest;
    private Enrolment enrolment;

    WakeController(Context context,Runnable activate,Runnable redraw){
        this.context=context.getApplicationContext();this.activate=activate;this.redraw=redraw;
    }
    String status(){return status;}
    boolean enrolling(){return enrolling||testing;}
    private void status(String s){status=s;redraw.run();}
    void arm(List<float[][]> examples,int sensitivity){
        if(closed||examples.isEmpty()||enrolling||testing||(requested&&armedSensitivity==sensitivity))return;
        requested=true;armedSensitivity=sensitivity;int g=++generation;status("Starting…");
        worker.execute(()->listen(g,examples,false,false,sensitivity));
    }
    void enrol(Enrolment callback){
        if(closed||enrolling||testing)return;
        requested=false;enrolling=true;enrolment=callback;sampleRequested=false;capturing=false;
        int g=++generation;status("Training…");
        worker.execute(()->listen(g,new ArrayList<>(),true,false,LocalKeyword.HIGH));
    }
    void test(List<float[][]> examples,int sensitivity,WakeTest callback){
        if(closed||examples.isEmpty()||enrolling||testing)return;
        requested=false;testing=true;wakeTest=callback;
        int g=++generation;status("Testing…");
        worker.execute(()->listen(g,examples,false,true,sensitivity));
    }
    void recordSample(){if(enrolling&&!capturing&&!sampleRequested)sampleRequested=true;}
    private AudioRecord openMicrophone(){
        int min=AudioRecord.getMinBufferSize(LocalKeyword.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(min<=0)throw new IllegalStateException();
        for(int source:new int[]{MediaRecorder.AudioSource.MIC,MediaRecorder.AudioSource.VOICE_RECOGNITION}){
            AudioRecord mic=null;
            try{
                mic=new AudioRecord(source,LocalKeyword.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min,LocalKeyword.FRAME*8));
                if(mic.getState()==AudioRecord.STATE_INITIALIZED){
                    mic.startRecording();
                    if(mic.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING)return mic;
                }
            }catch(RuntimeException ignored){}
            if(mic!=null)mic.release();
        }
        throw new IllegalStateException();
    }
    private void listen(int g,List<float[][]> examples,boolean training,boolean testMode,int sensitivity){
        if(g!=generation)return;
        AudioRecord mic=null;String error=null;
        boolean detected=false;
        try{
            mic=openMicrophone();
            main.post(()->{if(g==generation&&!closed){if(training){if(enrolment!=null)enrolment.progress(0,"");}else if(testMode){if(wakeTest!=null)wakeTest.feedback("ready");}}});
            short[] pcm=new short[LocalKeyword.FRAME];
            LocalKeyword.Segmenter segmenter=new LocalKeyword.Segmenter(sensitivity);
            LocalKeyword.Matcher matcher=new LocalKeyword.Matcher(examples,sensitivity);
            LocalKeyword.Capture capture=null;
            int offset=0,delay=0,frames=0,listenFrames=0;long deadline=SystemClock.elapsedRealtime()+(testMode?60_000:180_000);
            double level=0;
            while(g==generation){
                if((training||testMode)&&SystemClock.elapsedRealtime()>deadline){error="Timed out. Try again.";break;}
                int n=mic.read(pcm,offset,pcm.length-offset);
                if(g!=generation)break;
                if(n<0)throw new IllegalStateException();
                if(n==0){Thread.sleep(8);continue;}
                offset+=n;if(offset!=pcm.length)continue;offset=0;
                if(training){
                    if(sampleRequested&&!capturing){
                        sampleRequested=false;capturing=true;delay=10;capture=new LocalKeyword.Capture();frames=0;level=0;
                        deadline=SystemClock.elapsedRealtime()+180_000;
                    }
                    if(!capturing)continue;
                    if(delay>0){
                        if(--delay==0){int count=examples.size();main.post(()->{if(g==generation&&enrolment!=null)enrolment.recording(count,"");});}
                        continue;
                    }
                    boolean done=capture.accept(pcm);level=Math.max(level,capture.level());
                    if(++frames%15==0&&!done){
                        int count=examples.size();String indication=level>100?"strong":level>28?"low":"quiet";level=0;
                        main.post(()->{if(g==generation&&enrolment!=null)enrolment.recording(count,indication);});
                    }
                    if(!done)continue;
                    float[][] word=capture.finish();capture=null;capturing=false;
                    String feedback="";
                    if(word==null)feedback="no_clear_sample";
                    else{
                        examples.add(word);
                        if(examples.size()==LocalKeyword.PER_VOICE){
                            if(LocalKeyword.consistent(examples))break;
                            examples.remove(examples.size()-1);feedback="mismatch";
                        }
                    }
                    final int count=examples.size();final String message=feedback;
                    main.post(()->{if(g==generation&&enrolment!=null)enrolment.progress(count,message);});
                }else{
                    float[][] word=segmenter.accept(pcm);listenFrames++;
                    if(!testMode&&listenFrames==12)main.post(()->{if(g==generation&&!closed)status("Ready");});
                    if(word!=null){
                        boolean match=matcher.matches(word);
                        if(testMode){String feedback=match?"matched":"missed";main.post(()->{if(g==generation&&wakeTest!=null)wakeTest.feedback(feedback);});}
                        else if(match){detected=true;break;}
                    }
                    // Test-only microphone health indicator, no permanent UI polling.
                    if(testMode&&listenFrames%25==0){
                        double sum=0;for(short x:pcm)sum+=(double)x*x;
                        if(Math.sqrt(sum/pcm.length)>Math.max(20,segmenter.noise()*1.4))
                            main.post(()->{if(g==generation&&wakeTest!=null)wakeTest.feedback("sound");});
                    }
                }
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();error="Cancelled";}
        catch(RuntimeException e){error="Microphone unavailable. Check microphone permission and privacy switch.";}
        finally{if(mic!=null){try{mic.stop();}catch(RuntimeException ignored){}mic.release();}}
        final String problem=error;final boolean hit=detected;
        main.post(()->{
            if(g!=generation||closed)return;
            requested=false;sampleRequested=false;capturing=false;
            if(training){enrolling=false;Enrolment cb=enrolment;enrolment=null;status("Off");
                if(cb!=null)cb.finished(problem==null?examples:new ArrayList<>(),problem);}
            else if(testMode){testing=false;WakeTest cb=wakeTest;wakeTest=null;status("Off");if(cb!=null)cb.finished(problem);}
            else if(hit){activate.run();}
            else status(problem==null?"Off":"Unavailable");
        });
    }
    void pauseThen(Runnable after){
        if(closed)return;
        requested=false;++generation;cancelEnrolment();cancelTest();status("Paused");
        worker.execute(()->main.post(()->{if(!closed)after.run();}));
    }
    private void cancelEnrolment(){
        if(!enrolling)return;
        enrolling=false;sampleRequested=false;capturing=false;Enrolment cb=enrolment;enrolment=null;
        if(cb!=null)cb.finished(new ArrayList<>(),"Cancelled");
    }
    private void cancelTest(){if(!testing)return;testing=false;WakeTest cb=wakeTest;wakeTest=null;if(cb!=null)cb.finished("Cancelled");}
    void disarm(){
        if(closed)return;
        if(!requested&&!enrolling&&!testing&&("Off".equals(status)||"Paused".equals(status)||"Unavailable".equals(status)))return;
        pauseThen(()->{if(!requested&&!enrolling&&!testing)status("Off");});
    }
    void close(){closed=true;requested=false;++generation;cancelEnrolment();cancelTest();worker.shutdown();}
}
