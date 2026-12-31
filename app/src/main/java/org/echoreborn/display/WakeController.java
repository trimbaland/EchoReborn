package org.echoreborn.display;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.echoreborn.display.core.wake.HalfHeard;

/** Single-owner local microphone worker, on the same {@link Microphone} input as Ask. */
final class WakeController {
    interface WakeTest { void feedback(String message); void finished(String error); }
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"pepe-wake"));
    private final Runnable activate,almost,redraw;
    private volatile int generation;
    private String lastError="";
    private String status="Off";
    private boolean requested,closed,testing;
    private int armedSensitivity=-1;
    private WakeTest wakeTest;
    // Only the serialized worker owns this model. Keep it warm while Gemini owns the mic.
    private PepeDetector warmDetector;
    private int warmSensitivity=-1;
    /** @param almost something like the wake word was heard, too faintly to be sure */
    WakeController(Context c,Runnable activate,Runnable almost,Runnable redraw){
        context=c.getApplicationContext();this.activate=activate;this.almost=almost;this.redraw=redraw;
    }
    String status(){return status;}
    String lastError(){return lastError;}
    boolean enrolling(){return testing;}
    private void status(String s){status=s;redraw.run();}
    void arm(int sensitivity){
        if(closed||testing||(requested&&armedSensitivity==sensitivity))return;
        requested=true;lastError="";armedSensitivity=sensitivity;int g=++generation;status("Starting…");
        worker.execute(()->listen(g,false,sensitivity,0));
    }
    void test(int sensitivity,WakeTest cb){
        if(closed||testing)return;
        requested=false;lastError="";testing=true;wakeTest=cb;int g=++generation;status("Testing…");
        worker.execute(()->listen(g,true,sensitivity,0));
    }
    private static boolean silent(short[] pcm){for(short x:pcm)if(x!=0)return false;return true;}
    private void disposeModel(){
        if(warmDetector!=null){try{warmDetector.close();}catch(RuntimeException ignored){}}
        warmDetector=null;warmSensitivity=-1;
    }
    private PepeDetector warmed(int sensitivity) throws java.io.IOException{
        if(warmDetector==null||warmSensitivity!=sensitivity){
            disposeModel();warmDetector=new PepeDetector(context,sensitivity);warmSensitivity=sensitivity;
        }
        warmDetector.resetForWake();
        return warmDetector;
    }
    private void listen(int g,boolean testMode,int sensitivity,int attempt){
        if(g!=generation)return;
        Microphone mic=null;
        String error=null;boolean detected=false,reopen=false;String stage="model startup";
        try{
            PepeDetector detector=warmed(sensitivity);
            if(g!=generation)return;
            stage="microphone opening";mic=new Microphone(PepeDetector.RATE,PepeDetector.RATE*8/10);
            stage="microphone start";mic.start();
            main.post(()->{if(g==generation&&!closed&&!testMode){status("Ready");android.util.Log.i("EchoRebornPepe","Wake detector rearmed");}});
            short[] pcm=new short[PepeDetector.FRAME];
            int offset=0,frames=0,hits=0;
            double loudest=0;float best=0;
            while(g==generation){
                stage="microphone read";int n=mic.record.read(pcm,offset,pcm.length-offset);
                if(g!=generation)break;
                if(n<0)throw new IllegalStateException("Audio read failed ("+n+")");
                if(n==0){Thread.sleep(8);continue;}
                offset+=n;if(offset!=pcm.length)continue;offset=0;
                if(mic.another(silent(pcm))){reopen=true;break;}
                stage="keyword inference";boolean match=detector.accept(pcm);
                if(!testMode){
                    if(match){detected=true;break;}
                    if(detector.score()>=HalfHeard.SCORE)main.post(()->{if(g==generation&&!closed)almost.run();});
                    continue;
                }
                double sum=0;for(short x:pcm)sum+=(double)x*x;
                loudest=Math.max(loudest,Math.sqrt(sum/pcm.length));
                best=Math.max(best,detector.score());
                if(match)hits++;
                if(++frames%6==0||match){
                    final int count=hits, level=(int)loudest, score=Math.round(best*100), threshold=Math.round(detector.threshold()*100);
                    final String info="Detected: "+count+"   |   Mic: "+level+" RMS ("+mic.name()+")\nPepe score: "+score+" / 100   |   Target: "+threshold;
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
            if(stage.equals("model startup")||stage.equals("keyword inference"))disposeModel();
        }
        finally{
            if(mic!=null)mic.close();
        }
        // Already on the worker, so the next input opens as soon as this one is let go.
        if(reopen){if(g==generation)worker.execute(()->listen(g,testMode,sensitivity,0));return;}
        final String problem=error;final boolean hit=detected;
        final boolean micFailure=stage.startsWith("microphone");
        main.post(()->{
            if(g!=generation||closed)return;
            // Retry only temporary recorder failures, not ordinary successful handoffs.
            // No fixed cooldown between conversations; retry is cancelled on disable/close.
            if(!testMode&&problem!=null&&micFailure&&attempt<3&&requested){
                status("Reconnecting…");
                main.postDelayed(()->{if(g==generation&&!closed&&requested)worker.execute(()->listen(g,false,sensitivity,attempt+1));},150L<<attempt);
                return;
            }
            requested=false;lastError=problem==null?"":problem;
            if(testMode){testing=false;WakeTest cb=wakeTest;wakeTest=null;status("Off");if(cb!=null)cb.finished(problem);}
            else if(hit)activate.run();
            else{
                status(problem==null?"Off":"Unavailable");
                // Left alone for weeks, it must come back by itself once the microphone does.
                if(problem!=null)main.postDelayed(()->{if(g==generation&&!closed&&!requested)arm(sensitivity);},micFailure?30_000L:5*60_000L);
            }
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
        if(!requested&&!testing&&"Off".equals(status))return;
        requested=false;++generation;cancelTest();status("Off");
        worker.execute(this::disposeModel);
    }
    void close(){closed=true;requested=false;++generation;cancelTest();worker.execute(this::disposeModel);worker.shutdown();}
}
