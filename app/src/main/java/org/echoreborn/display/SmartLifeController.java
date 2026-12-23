package org.echoreborn.display;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.echoreborn.display.core.home.*;
import org.echoreborn.display.core.util.Json;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Owns the Smart Life connection. No requests at startup or on the clock. */
final class SmartLifeController implements LightPort {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final AtomicBoolean working=new AtomicBoolean();
    private final SharedPreferences prefs;
    private final PrivateTokenVault vault=new PrivateTokenVault("echo_tuya_v1");
    private final Runnable redraw,setup;
    private volatile boolean closed;
    private volatile long last=-60000;
    private volatile String error="";
    private volatile SmartLifeLights snapshot;
    private TuyaCloud cloud;
    SmartLifeController(Context c,Runnable draw,Runnable configure){
        prefs=c.getSharedPreferences("smart_life",Context.MODE_PRIVATE);
        redraw=draw;setup=configure;
    }
    @Override public String provider(){return "Smart Life";}
    @Override public boolean configured(){return prefs.contains("project");}
    @Override public boolean busy(){return working.get();}
    @Override public String error(){return error;}
    @Override public void configure(){setup.run();}
    @Override public List<Light> lights(){
        SmartLifeLights s=snapshot;
        return s==null?Collections.emptyList():s.lights();
    }
    private void finish(){
        last=SystemClock.elapsedRealtime();working.set(false);
        main.post(()->{if(!closed)redraw.run();});
    }
    void link(String region,String id,String secret,String uid,java.util.function.Consumer<Boolean> done){
        if(closed||!working.compareAndSet(false,true))return;
        io.execute(()->{
            boolean ok=false;
            try {
                TuyaCloud candidate=new TuyaCloud(region,id,secret,uid);
                SmartLifeLights result=candidate.read();
                String encrypted=vault.encrypt(Json.write(Json.a(region,id,secret,uid)));
                if(!closed && prefs.edit().putString("project",encrypted).commit()){
                    cloud=candidate;snapshot=result;error="";ok=true;
                }
            }catch(Exception ignored){ /* Never retain provider responses in logs. */ }
            finally {
                boolean success=ok;
                finish();
                main.post(()->{if(!closed)done.accept(success);});
            }
        });
    }
    void forget(){
        if(busy())return;
        prefs.edit().clear().apply();cloud=null;snapshot=null;error="";last=-60000;
    }
    void close(){closed=true;io.shutdownNow();}
    private TuyaCloud client()throws Exception{
        if(cloud==null){
            List<Object> a=Json.arr(Json.parse(vault.decrypt(prefs.getString("project",""))));
            cloud=new TuyaCloud((String)a.get(0),(String)a.get(1),(String)a.get(2),(String)a.get(3));
        }
        return cloud;
    }
    @Override public void refresh(){
        if(SystemClock.elapsedRealtime()-last>30000)run(null,false);
    }
    @Override public void set(String id,boolean on){
        SmartLifeLights s=snapshot;
        if(s!=null && id!=null && s.confirmed(id,!on))run(id,on);
    }
    private void run(String id,boolean on){
        if(closed||!configured()||!working.compareAndSet(false,true))return;
        redraw.run();
        io.execute(()->{
            try{
                SmartLifeLights before=client().read();
                snapshot=before;
                if(id!=null&&!before.confirmed(id,on)&&!closed)
                    snapshot=client().switchPower(before,id,on);
                error=id!=null&&!snapshot.confirmed(id,on)?"Change not confirmed":"";
            }catch(Exception ignored){snapshot=null;error="Check the connection and Tuya access";}
            finally{finish();}
        });
    }
    /** Waits for a refresh already in progress rather than failing the request. */
    private boolean claim(long ms)throws InterruptedException{
        long end=SystemClock.elapsedRealtime()+ms;
        while(!working.compareAndSet(false,true)){
            if(closed||SystemClock.elapsedRealtime()>end)return false;
            Thread.sleep(60);
        }
        return true;
    }
    @Override public List<Light> readNow()throws Exception{
        if(closed||!configured()||!claim(8000))return lights();
        try{
            Future<?> job=io.submit(()->{
                try{snapshot=client().read();error="";}
                catch(Exception ignored){snapshot=null;error="Check the connection and Tuya access";}
                finally{finish();}
            });
            job.get(20,TimeUnit.SECONDS);
        }catch(RejectedExecutionException e){working.set(false);}
        return lights();
    }
    @Override public Map<String,Object> switchNow(String id,String name,boolean on){
        try{
            if(closed||!configured()||!claim(6000))return Json.o("ok",false,"error","Smart Life is busy; try again.");
            final long deadline=SystemClock.elapsedRealtime()+15000;
            Future<Map<String,Object>> job=io.submit(()->{
                try{
                    SmartLifeLights before=client().read();
                    snapshot=before;error="";
                    if(before.confirmed(id,on))return Json.o("ok",true,"device",name,"state",on?"on":"off");
                    if(!before.confirmed(id,!on))return Json.o("ok",false,"error",name+" is offline.");
                    if(closed||SystemClock.elapsedRealtime()>deadline)return Json.o("ok",false,"error","Timed out");
                    snapshot=client().switchPower(before,id,on);
                    if(!snapshot.confirmed(id,on)){
                        error="Change not confirmed";
                        return Json.o("ok",false,"error",error);
                    }
                    return Json.o("ok",true,"device",name,"state",on?"on":"off");
                }catch(Exception ignored){snapshot=null;error="Check the connection and Tuya access";return Json.o("ok",false,"error",error);}
                finally{finish();}
            });
            return job.get(22,TimeUnit.SECONDS);
        }catch(Exception ignored){return Json.o("ok",false,"error","Unable to verify the new state. Check the device.");}
    }
}
