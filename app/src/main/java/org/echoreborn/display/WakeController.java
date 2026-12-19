package org.echoreborn.display;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import ai.picovoice.porcupine.Porcupine;
import ai.picovoice.porcupine.PorcupineManager;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Local keyword detection only. The worker owns the SDK and microphone handoff. */
final class WakeController {
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r,"jarvis-wake"));
    private final Runnable activate, redraw;
    private PorcupineManager detector; // worker only
    private String detectorKey = "";
    private volatile int generation;
    private String status = "Off";
    private String requestedKey = "";
    private boolean requested, closed;

    WakeController(Context context, Runnable activate, Runnable redraw) {
        this.context=context.getApplicationContext(); this.activate=activate; this.redraw=redraw;
    }
    String status() { return status; }
    private void status(String s) { status=s; redraw.run(); }
    void arm(String key) {
        if (closed || key.isEmpty() || (requested && key.equals(requestedKey))) return;
        requested=true; requestedKey=key;
        final int g=++generation;
        status("Starting…");
        worker.execute(()->{
            try {
                if (g!=generation) return;
                if (detector!=null && !detectorKey.equals(key)) release();
                if (detector==null) {
                    detector = new PorcupineManager.Builder()
                            .setAccessKey(key).setKeyword(Porcupine.BuiltInKeyword.JARVIS)
                            .setErrorCallback(e -> main.post(()->fault(g)))
                            .build(context,index->main.post(()->{
                                if (g==generation && requested && !closed) { requested=false; activate.run(); }
                            }));
                    detectorKey=key;
                } else {
                    // The callback captures this arm generation: rebuild after a pause.
                    release();
                    detector = new PorcupineManager.Builder()
                            .setAccessKey(key).setKeyword(Porcupine.BuiltInKeyword.JARVIS)
                            .setErrorCallback(e -> main.post(()->fault(g)))
                            .build(context,index->main.post(()->{
                                if(g==generation && requested && !closed){requested=false;activate.run();}
                            }));
                    detectorKey=key;
                }
                if (g!=generation) { release(); return; }
                detector.start();
                main.post(()->{if(g==generation&&!closed)status("Ready");});
            } catch(Exception | LinkageError e) { release(); main.post(()->fault(g)); }
        });
    }
    private void fault(int g){
        if(g!=generation||closed)return;
        requested=false; ++generation;status("Unavailable");
        worker.execute(this::release);
    }
    /** The continuation runs only once the detector's microphone has been released. */
    void pauseThen(Runnable after) {
        if(closed)return;
        requested=false; ++generation;status("Paused");
        worker.execute(()->{release();main.post(()->{if(!closed)after.run();});});
    }
    void disarm() {
        if(closed)return;
        if(!requested && ("Off".equals(status)||"Paused".equals(status)||"Unavailable".equals(status)))return;
        pauseThen(()->{if(!requested)status("Off");});
    }
    private void release() {
        if(detector==null)return;
        try{detector.stop();}catch(Exception ignored){}
        try{detector.delete();}catch(Exception ignored){}
        detector=null;detectorKey="";
    }
    void close() { closed=true; requested=false; ++generation;worker.execute(this::release);worker.shutdown(); }
}
