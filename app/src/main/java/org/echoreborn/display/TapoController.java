package org.echoreborn.display;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.echoreborn.display.core.home.LightPort;
import org.echoreborn.display.core.home.TapoDiscovery;
import org.echoreborn.display.core.home.TapoKlap;
import org.echoreborn.display.core.util.Json;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tapo bulbs and plugs, reached directly over the home Wi-Fi. Nothing runs at
 * startup or on the clock: devices are read only while the Devices screen is
 * open or a request needs them. The password is hashed once and discarded.
 */
final class TapoController implements LightPort {
    private static final long POLL_MS=10_000, SEARCH_AGAIN_MS=5*60_000;
    private static final class Slot {
        final String id; volatile String ip; volatile int port; volatile TapoKlap link; volatile Light light; volatile boolean busy;
        Slot(String id,String ip,int port,TapoKlap link,Light light){this.id=id;this.ip=ip;this.port=port;this.link=link;this.light=light;}
    }
    /** What happened when connecting, for one clear message to the person. */
    static final class Outcome { int connected,needSwitch,oldFirmware,refused,unreachable; boolean failed; }

    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newFixedThreadPool(3,r->{Thread t=new Thread(r,"tapo");t.setDaemon(true);return t;});
    private final AtomicBoolean polling=new AtomicBoolean(), searching=new AtomicBoolean();
    private final SharedPreferences prefs;
    private final PrivateTokenVault vault=new PrivateTokenVault("echo_tapo_v1");
    private final Runnable redraw;
    private final Map<String,Slot> slots=Collections.synchronizedMap(new LinkedHashMap<>());
    private volatile List<byte[]> accounts;
    private volatile boolean closed,loaded;
    private volatile int account;
    private volatile long polledAt=-POLL_MS, searchedAt=-SEARCH_AGAIN_MS;
    private volatile String error="";

    TapoController(Context c,Runnable redraw){prefs=c.getSharedPreferences("tapo",Context.MODE_PRIVATE);this.redraw=redraw;}

    @Override public String provider(){return "Tapo";}
    @Override public boolean configured(){return prefs.contains("home");}
    @Override public boolean busy(){return searching.get();}
    @Override public boolean busy(String id){Slot s=slots.get(id);return s==null||s.busy;}
    @Override public String error(){return error;}
    @Override public List<Light> lights(){
        List<Light> out=new ArrayList<>();
        synchronized(slots){for(Slot s:slots.values())out.add(s.light);}
        return out;
    }
    private void changed(){main.post(()->{if(!closed)redraw.run();});}

    // ------------------------------------------------------------ storage

    private synchronized void load() throws Exception {
        if(loaded)return;
        Object saved=Json.parse(vault.decrypt(prefs.getString("home","")));
        List<byte[]> a=new ArrayList<>();
        for(Object o:Json.arr(Json.path(saved,"accounts")))a.add(Base64.getDecoder().decode((String)o));
        accounts=a;
        for(Object d:Json.arr(Json.path(saved,"devices"))){
            String id=Json.str(Json.path(d,"id")),ip=Json.str(Json.path(d,"ip")),name=Json.str(Json.path(d,"name"));
            int port=((Number)Json.path(d,"port")).intValue();
            slots.put(id,new Slot(id,ip,port,new TapoKlap(ip,port,a),new Light(id,name,"checking",Boolean.TRUE.equals(Json.path(d,"plug")),"Tapo")));
        }
        loaded=true;
    }
    private void save() throws Exception {
        List<Object> a=new ArrayList<>(),d=new ArrayList<>();
        for(byte[] h:accounts)a.add(Base64.getEncoder().encodeToString(h));
        synchronized(slots){for(Slot s:slots.values())d.add(Json.o("id",s.id,"ip",s.ip,"port",s.port,"name",s.light.name,"plug",s.light.plug));}
        if(!prefs.edit().putString("home",vault.encrypt(Json.write(Json.o("accounts",a,"devices",d)))).commit())throw new IOException("Cannot save");
    }
    void forget(){++account;prefs.edit().clear().commit();slots.clear();accounts=null;loaded=false;error="";polledAt=-POLL_MS;searchedAt=-SEARCH_AGAIN_MS;}
    void close(){closed=true;io.shutdownNow();}

    // ------------------------------------------------------------ connecting

    void link(String email,String password,java.util.function.Consumer<Outcome> done){
        List<byte[]> a=new ArrayList<>();
        a.add(TapoKlap.accountHash(email,password));
        String lower=email.trim().toLowerCase(java.util.Locale.ROOT);
        if(!lower.equals(email))a.add(TapoKlap.accountHash(lower,password));
        find(a,done);
    }
    void searchAgain(java.util.function.Consumer<Outcome> done){find(null,done);}
    private void find(List<byte[]> fresh,java.util.function.Consumer<Outcome> done){
        if(closed||!searching.compareAndSet(false,true))return;
        changed();
        try{io.execute(()->{
            Outcome o=new Outcome();
            try{
                if(fresh==null)load();
                search(fresh==null?accounts:fresh,fresh!=null,o);
            }catch(Exception e){o.failed=true;}
            searching.set(false);
            main.post(()->{if(!closed){redraw.run();done.accept(o);}});
        });}catch(RejectedExecutionException e){searching.set(false);}
    }
    private void search(List<byte[]> a,boolean replace,Outcome o) throws Exception {
        final int started=account;
        List<TapoDiscovery.Found> seen=TapoDiscovery.search(3200);
        Map<String,Slot> next=new LinkedHashMap<>();
        for(TapoDiscovery.Found f:seen){
            if(f.status==TapoDiscovery.Status.NEEDS_SWITCH){o.needSwitch++;continue;}
            if(f.status==TapoDiscovery.Status.OLD_FIRMWARE){o.oldFirmware++;continue;}
            if(f.status!=TapoDiscovery.Status.READY)continue;
            TapoKlap link=new TapoKlap(f.ip,f.port,a);
            try{
                Light l=link.read();
                if(l!=null){next.put(l.id,new Slot(l.id,f.ip,f.port,link,l));o.connected++;}
            }catch(TapoKlap.LoginException e){o.refused++;}
            catch(TapoKlap.BlockedException e){o.needSwitch++;}
            catch(IOException|RuntimeException e){o.unreachable++;}
        }
        searchedAt=SystemClock.elapsedRealtime();
        // Disconnected while searching: do not bring the account back.
        if(started!=account)return;
        if(next.isEmpty()&&(replace||slots.isEmpty()))return;
        // Keep known devices that did not answer; they may only be switched off at the wall.
        if(replace)slots.clear();
        slots.putAll(next);accounts=a;loaded=true;
        error=o.needSwitch>0?o.needSwitch+(o.needSwitch==1?" device needs":" devices need")+" Third-Party Compatibility on":"";
        save();
    }

    // ------------------------------------------------------------ reading and switching

    @Override public void refresh(){
        if(closed||!configured()||searching.get()||SystemClock.elapsedRealtime()-polledAt<POLL_MS||!polling.compareAndSet(false,true))return;
        try{io.execute(()->{try{pollAll();}finally{polling.set(false);changed();}});}
        catch(RejectedExecutionException e){polling.set(false);}
    }
    private void pollAll(){
        try{load();}catch(Exception e){error="Reconnect Tapo in Devices";return;}
        List<Slot> all;synchronized(slots){all=new ArrayList<>(slots.values());}
        List<Thread> readers=new ArrayList<>();
        for(Slot s:all){
            if(s.busy)continue;
            Thread t=new Thread(()->poll(s),"tapo-read");t.setDaemon(true);t.start();readers.add(t);
            if(readers.size()%6==0)join(readers);
        }
        join(readers);
        polledAt=SystemClock.elapsedRealtime();
        boolean missing=false;for(Slot s:all)if(!s.light.available())missing=true;
        // The router may have given a device a new address: look once, not on every poll.
        if(missing&&!closed&&SystemClock.elapsedRealtime()-searchedAt>SEARCH_AGAIN_MS)
            try{search(accounts,false,new Outcome());}catch(Exception ignored){/* devices stay marked offline */}
    }
    private static void join(List<Thread> threads){
        for(Thread t:threads)try{t.join(9000);}catch(InterruptedException e){Thread.currentThread().interrupt();return;}
    }
    private void poll(Slot s){
        try{Light l=s.link.read();if(l!=null&&l.id.equals(s.id)&&!s.busy)s.light=l;else if(l==null||!l.id.equals(s.id))offline(s);}
        catch(TapoKlap.BlockedException e){offline(s);error="Turn on Third-Party Compatibility for "+s.light.name;}
        catch(IOException|RuntimeException e){offline(s);} // an odd reply from one device must not stop the display
    }
    private static void offline(Slot s){s.light=new Light(s.id,s.light.name,"unavailable",s.light.plug,"Tapo");}

    @Override public void set(String id,boolean on){
        Slot s=slots.get(id);
        if(closed||s==null||s.busy)return;
        s.busy=true;
        try{io.execute(()->{change(s,on);changed();});}catch(RejectedExecutionException e){s.busy=false;}
    }
    private boolean change(Slot s,boolean on){
        s.busy=true;
        try{
            Light l=s.link.set(on);
            if(l==null||!l.id.equals(s.id)){offline(s);return false;}
            s.light=l;error="";return l.on()==on;
        }catch(IOException|RuntimeException e){offline(s);error=s.light.name+" did not respond";return false;}
        finally{s.busy=false;}
    }
    @Override public List<Light> readNow(){
        if(closed||!configured())return lights();
        if(polling.compareAndSet(false,true)){try{pollAll();}finally{polling.set(false);changed();}}
        else for(int i=0;i<140&&polling.get();i++)try{Thread.sleep(50);}catch(InterruptedException e){Thread.currentThread().interrupt();break;}
        return lights();
    }
    @Override public Map<String,Object> switchNow(String id,String name,boolean on){
        Slot s=slots.get(id);
        if(closed||s==null)return Json.o("ok",false,"error",name+" is not connected.");
        boolean done;
        try{Future<Boolean> job=io.submit(()->change(s,on));done=job.get(15,TimeUnit.SECONDS);}
        catch(Exception e){done=false;}
        changed();
        return done?Json.o("ok",true,"device",name,"state",on?"on":"off"):Json.o("ok",false,"error",name+" did not confirm the change. Check its power and Wi-Fi.");
    }
}
