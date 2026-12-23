package org.echoreborn.display;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.echoreborn.display.core.weather.LocalInfo;
import org.echoreborn.display.core.weather.WeatherSnapshot;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Foreground-only, shared-cache weather fetcher. No continuous polling or GPS. */
final class WeatherController {
    /** Kept recent enough to answer "is it about to rain?" at a glance; opening the forecast asks for newer still. */
    private static final long REFRESH=15*60_000L, LOOKING=5*60_000L, RETRY=5*60_000L;
    private int failures;
    /** Sooner at first, since after a power cut the display is usually up before the Wi-Fi. */
    private long nextIn(){return error.isEmpty()?REFRESH:Math.min(RETRY,20_000L<<Math.min(failures,5));}
    private final LocalInfo service;
    private final Runnable redraw;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"local-weather"));
    private WeatherSnapshot snapshot;
    private String town="",error="";
    private boolean active,loading,closed;
    private long lastAttempt=-1;
    private int generation;
    private final Runnable scheduled=()->refresh(false);
    WeatherController(LocalInfo service,Runnable redraw){this.service=service;this.redraw=redraw;}
    WeatherSnapshot snapshot(){return snapshot;}
    String status(){return loading?"Loading":town.isEmpty()?"Set home town":error;}
    void foreground(boolean value,String home){
        active=value;setTown(home);
        if(!value)main.removeCallbacks(scheduled);
        else refresh(false);
    }
    void setTown(String value){
        String clean=LocalInfo.cleanTown(value);
        if(clean.equals(town))return;
        town=clean;snapshot=null;error="";failures=0;loading=false;lastAttempt=-1;++generation;
        main.removeCallbacks(scheduled);
        if(active)refresh(false);
    }
    /** The forecast has been opened. */
    void look(){refresh(lastAttempt<0||SystemClock.elapsedRealtime()-lastAttempt>=LOOKING);}
    void refresh(boolean force){
        if(!active||closed||loading||town.isEmpty())return;
        long elapsed=SystemClock.elapsedRealtime(),interval=nextIn();
        if(!force&&lastAttempt>=0&&elapsed-lastAttempt<interval){
            main.removeCallbacks(scheduled);main.postDelayed(scheduled,interval-(elapsed-lastAttempt));return;
        }
        lastAttempt=elapsed;loading=true;int g=++generation;String place=town;redraw.run();
        worker.execute(()->{
            long now=System.currentTimeMillis();
            WeatherSnapshot found=null;
            try{Map<String,Object> data=service.lookup("get_weather_display","",place,now);found=WeatherSnapshot.parse(data,now);}
            catch(RuntimeException odd){/* an unexpected reply counts as unavailable */}
            final WeatherSnapshot next=found;
            main.post(()->{
                if(closed||g!=generation)return;
                loading=false;
                if(next!=null){snapshot=next;error="";failures=0;}
                else{error="Weather unavailable";failures++;}
                redraw.run();
                if(active){main.removeCallbacks(scheduled);main.postDelayed(scheduled,nextIn());}
            });
        });
    }
    void close(){closed=true;active=false;++generation;main.removeCallbacks(scheduled);worker.shutdownNow();}
}
