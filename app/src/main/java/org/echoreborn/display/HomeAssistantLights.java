package org.echoreborn.display;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.echoreborn.display.core.home.HaProtocol;
import org.echoreborn.display.core.home.LightPort;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** REST connection; requests off the UI thread, observed state only. Credentials never leave private prefs except to configured HA. */
final class HomeAssistantLights implements LightPort {
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Runnable redraw, setup;
    private volatile String base, token;
    private String error="";
    private List<Light> lights=Collections.emptyList();
    private volatile boolean busy, closed;
    private long lastRequest=-10000;
    private volatile long generation=0;
    HomeAssistantLights(Context c,Runnable redraw,Runnable setup) {
        prefs=c.getSharedPreferences("echo_reborn_home_private",Context.MODE_PRIVATE);
        base=prefs.getString("base","");
        token=prefs.getString("token","");
        this.redraw=redraw; this.setup=setup;
    }
    @Override public boolean configured(){return !base.isEmpty()&&!token.isEmpty();}
    @Override public boolean busy(){return busy;}
    @Override public String error(){return error;}
    @Override public List<Light> lights(){return lights;}
    @Override public void configure(){setup.run();}
    String base(){return base;}
    void connect(String url,String secret){
        base=HaProtocol.validateBase(url); token=secret.trim();
        if(token.isEmpty()) throw new IllegalArgumentException("Token required");
        prefs.edit().putString("base",base).putString("token",token).apply();
        generation++; lights=Collections.emptyList(); busy=false; error="";
        lastRequest=-10000; refresh();
    }
    void close(){closed=true;generation++;io.shutdownNow();}
    @Override public void refresh(){
        if(!configured()||closed||busy||SystemClock.elapsedRealtime()-lastRequest<5000)return;
        run(null,false);
    }
    @Override public void set(String id,boolean on){
        if(!configured()||closed||busy||!HaProtocol.lightId(id))return;
        boolean found=false;
        for(Light l:lights) if(l.id.equals(id)&&l.available()){found=true;break;}
        if(found)run(id,on);
    }
    private void run(String id,boolean on){
        busy=true; error=""; redraw.run();
        long g=generation;
        String host=base,key=token;
        io.execute(()->{
            List<Light> result=Collections.emptyList();
            String failure="";
            try{
                if(id!=null) request(host,key,"/api/services/light/turn_"+(on?"on":"off"),HaProtocol.body(id));
                result=HaProtocol.parseLights(request(host,key,"/api/states",null));
                if(id!=null){
                    boolean confirmed=false;
                    for(Light l:result)if(l.id.equals(id)&&l.available()&&l.on()==on)confirmed=true;
                    if(!confirmed)failure="Unconfirmed state — refreshing";
                }
            }catch(Exception e){failure="Connection or authentication failed";}
            List<Light> ready=result;String message=failure;
            main.post(()->{
                if(closed||g!=generation)return;
                lights=ready;error=message;busy=false;lastRequest=SystemClock.elapsedRealtime();redraw.run();
            });
        });
    }
    @Override public java.util.Map<String,Object> voiceSet(String name,boolean on){
        if(!configured()||closed)return LightPort.super.voiceSet(name,on);
        if(busy)return org.echoreborn.display.core.util.Json.o("ok",false,"error","Light update in progress; try again.");
        if(name==null||name.trim().isEmpty()||name.length()>120)return org.echoreborn.display.core.util.Json.o("ok",false,"error","Name a configured light or room group.");
        String host=base,key=token;long g=generation;
        java.util.concurrent.Future<java.util.Map<String,Object>> job=null;
        try{
            job=io.submit(()->{
                if(closed||g!=generation)return org.echoreborn.display.core.util.Json.o("ok",false,"error","Lights disconnected");
                List<Light> before=HaProtocol.parseLights(request(host,key,"/api/states",null));
                Light found=HaProtocol.match(before,name);
                if(found==null||!found.available())return org.echoreborn.display.core.util.Json.o("ok",false,"error","No unique available light or room group with that name. Check Lights.");
                if(Thread.currentThread().isInterrupted()||g!=generation)return org.echoreborn.display.core.util.Json.o("ok",false,"error","Light request cancelled");
                if(found.on()!=on)request(host,key,"/api/services/light/turn_"+(on?"on":"off"),HaProtocol.body(found.id));
                List<Light> after=HaProtocol.parseLights(request(host,key,"/api/states",null));
                boolean confirmed=false;for(Light l:after)if(l.id.equals(found.id)&&l.available()&&l.on()==on)confirmed=true;
                main.post(()->{if(!closed&&g==generation){lights=after;redraw.run();}});
                return org.echoreborn.display.core.util.Json.o("ok",confirmed,"light",found.name,"state",confirmed?(on?"on":"off"):"unconfirmed",
                    "error",confirmed?"":"Could not confirm the new state");
            });
            return job.get(22,java.util.concurrent.TimeUnit.SECONDS);
        }catch(Exception e){if(job!=null)job.cancel(true);return org.echoreborn.display.core.util.Json.o("ok",false,"error","Light command or verification failed. Check the actual light.");}
    }
    private static String request(String base,String key,String path,String body)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(HaProtocol.validateBase(base)+path).openConnection();
        try{
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(5000);c.setReadTimeout(7000);
            c.setRequestProperty("Authorization","Bearer "+key);
            c.setRequestProperty("Accept","application/json");
            if(body!=null){
                byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
                c.setRequestMethod("POST");c.setDoOutput(true);
                c.setRequestProperty("Content-Type","application/json");
                c.setFixedLengthStreamingMode(bytes.length);
                try(OutputStream out=c.getOutputStream()){out.write(bytes);}
            }
            if(c.getResponseCode()/100!=2)throw new IllegalStateException("Home Assistant request failed");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[8192];int n;
                while((n=in.read(b))!=-1){if(out.size()+n>2_000_000)throw new IllegalArgumentException("Response too large");out.write(b,0,n);}
                return new String(out.toByteArray(),StandardCharsets.UTF_8);
            }
        }finally{c.disconnect();}
    }
}
