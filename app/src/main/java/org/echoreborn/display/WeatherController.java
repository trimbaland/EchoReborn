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
    private static final long REFRESH=30*60_000L, RETRY=5*60_000L;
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
        town=clean;snapshot=null;error="";loading=false;lastAttempt=-1;++generation;
        main.removeCallbacks(scheduled);
        if(active)refresh(false);
    }
    void refresh(boolean force){
        if(!active||closed||loading||town.isEmpty())return;
        long elapsed=SystemClock.elapsedRealtime(),interval=error.isEmpty()?REFRESH:RETRY;
        if(!force&&lastAttempt>=0&&elapsed-lastAttempt<interval){
            main.removeCallbacks(scheduled);main.postDelayed(scheduled,interval-(elapsed-lastAttempt));return;
        }
        lastAttempt=elapsed;loading=true;int g=++generation;String place=town;redraw.run();
        worker.execute(()->{
            long now=System.currentTimeMillis();
            Map<String,Object> data=service.lookup("get_weather_display","",place,now);
            WeatherSnapshot next=WeatherSnapshot.parse(data,now);
            main.post(()->{
                if(closed||g!=generation)return;
                loading=false;
                if(next!=null){snapshot=next;error="";}
                else error="Weather unavailable";
                redraw.run();
                if(active){main.removeCallbacks(scheduled);main.postDelayed(scheduled,error.isEmpty()?REFRESH:RETRY);}
            });
        });
    }
    void close(){closed=true;active=false;++generation;main.removeCallbacks(scheduled);worker.shutdownNow();}
}
