package org.echoreborn.display.core.home;

import org.echoreborn.display.core.util.Json;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One list of every connected light and plug, whichever app it came from.
 * Each device keeps its provider's own id behind a short prefix, so a tap or a
 * voice request always goes back to the provider that owns it. A provider that
 * is offline never hides the others.
 */
public final class CombinedDevices implements LightPort {
    private static final long REQUEST_MS=8000;
    /** Words people add or leave out when naming a device. */
    private static final Set<String> GENERIC=new HashSet<>(Arrays.asList("the","a","my","light","lights","lamp","bulb","plug","socket","switch",
            "la","el","los","las","de","del","mi","luz","luces","lampara","bombilla","enchufe","interruptor","s"));
    private static final Set<String> LAMP=new HashSet<>(Arrays.asList("light","lights","lamp","bulb","luz","luces","lampara","bombilla"));
    private static final Set<String> SOCKET=new HashSet<>(Arrays.asList("plug","socket","enchufe"));
    private static boolean says(String name,Set<String> kind){for(String w:HaProtocol.normalize(name).split(" "))if(kind.contains(w))return true;return false;}
    private static final class Request { final boolean on; final long at; Request(boolean on,long at){this.on=on;this.at=at;} }

    private final Map<String,LightPort> sources=new LinkedHashMap<>();
    private final Map<String,Request> requests=new ConcurrentHashMap<>();
    private final Runnable manage;
    private final java.util.function.LongSupplier clock;

    public CombinedDevices(Runnable manage,java.util.function.LongSupplier clock){this.manage=manage;this.clock=clock;}
    public CombinedDevices add(String prefix,LightPort source){sources.put(prefix,source);return this;}

    private List<Map.Entry<String,LightPort>> active(){
        List<Map.Entry<String,LightPort>> out=new ArrayList<>();
        for(Map.Entry<String,LightPort> e:sources.entrySet())if(e.getValue().configured())out.add(e);
        return out;
    }
    private LightPort owner(String id){int i=id==null?-1:id.indexOf(':');return i<0?null:sources.get(id.substring(0,i));}
    private static String raw(String id){return id.substring(id.indexOf(':')+1);}

    @Override public String provider(){
        StringBuilder s=new StringBuilder();
        for(Map.Entry<String,LightPort> e:active()){if(s.length()>0)s.append(" + ");s.append(e.getValue().provider());}
        return s.toString();
    }
    @Override public boolean configured(){return !active().isEmpty();}
    @Override public boolean busy(){for(Map.Entry<String,LightPort> e:active())if(e.getValue().busy())return true;return false;}
    @Override public boolean busy(String id){LightPort p=owner(id);return p==null||p.busy(raw(id));}
    @Override public String error(){
        StringBuilder s=new StringBuilder();
        for(Map.Entry<String,LightPort> e:active()){
            String m=e.getValue().error();
            if(m!=null&&!m.isEmpty()){if(s.length()>0)s.append("  ·  ");s.append(e.getValue().provider()).append(": ").append(m);}
        }
        return s.toString();
    }
    @Override public void configure(){manage.run();}
    @Override public void refresh(){for(Map.Entry<String,LightPort> e:active())e.getValue().refresh();}

    @Override public List<Light> lights(){
        List<Light> all=new ArrayList<>();
        Map<String,Integer> names=new java.util.HashMap<>();
        for(Map.Entry<String,LightPort> e:active())for(Light l:e.getValue().lights()){
            all.add(new Light(e.getKey()+":"+l.id,l.name,l.state,l.plug,e.getValue().provider()));
            names.merge(HaProtocol.normalize(l.name),1,Integer::sum);
        }
        // Two "Kitchen"s: say which app each one belongs to.
        List<Light> out=new ArrayList<>();
        for(Light l:all)out.add(names.get(HaProtocol.normalize(l.name))>1?new Light(l.id,l.name+" ("+l.provider+")",l.state,l.plug,l.provider):l);
        out.sort(Comparator.comparing((Light l)->l.plug).thenComparing(l->HaProtocol.normalize(l.name)).thenComparing(l->l.id));
        for(Light l:out){Request r=requests.get(l.id);if(r!=null&&l.available()&&l.on()==r.on)requests.remove(l.id);}
        return Collections.unmodifiableList(out);
    }
    @Override public Boolean requested(String id){
        Request r=requests.get(id);
        if(r==null)return null;
        if(clock.getAsLong()-r.at>REQUEST_MS){requests.remove(id);return null;}
        return r.on;
    }
    @Override public void set(String id,boolean on){
        LightPort p=owner(id);
        if(p==null||!p.configured()||p.busy(raw(id)))return;
        requests.put(id,new Request(on,clock.getAsLong()));
        p.set(raw(id),on);
    }

    private static Set<String> words(String name){
        Set<String> w=new HashSet<>(Arrays.asList(HaProtocol.normalize(name).split(" ")));w.remove("");
        Set<String> meaning=new HashSet<>(w);meaning.removeAll(GENERIC);
        return meaning.isEmpty()?w:meaning;
    }
    /** Exact name first, then the only device containing every meaningful word. Never a guess between two. */
    static Light match(List<Light> lights,String name){
        String sought=HaProtocol.normalize(name);
        if(sought.isEmpty())return null;
        Light found=null;
        for(Light l:lights)if(HaProtocol.normalize(l.name).equals(sought)){if(found!=null)return null;found=l;}
        if(found!=null)return found;
        Set<String> wanted=words(name);
        for(Light l:lights)if(words(l.name).containsAll(wanted)){if(found!=null)return null;found=l;}
        // "Kitchen light" must not switch off a plug called "Kitchen fridge", nor "kitchen plug" a lamp.
        if(found!=null&&found.plug&&says(name,LAMP)&&!says(found.name,LAMP))return null;
        if(found!=null&&!found.plug&&says(name,SOCKET))return null;
        return found;
    }

    /** Reads every provider, keeping what the others return if one is unreachable. */
    @Override public List<Light> readNow(){
        List<Thread> readers=new ArrayList<>();
        for(Map.Entry<String,LightPort> e:active()){
            Thread t=new Thread(()->{try{e.getValue().readNow();}catch(Exception ignored){/* reported by error() */}},"devices-read");
            t.setDaemon(true);t.start();readers.add(t);
        }
        long end=System.nanoTime()+9_000_000_000L;
        for(Thread t:readers)try{t.join(Math.max(1,(end-System.nanoTime())/1_000_000));}catch(InterruptedException e){Thread.currentThread().interrupt();break;}
        return lights();
    }
    @Override public Map<String,Object> voiceSet(String name,boolean on){
        if(!configured())return LightPort.super.voiceSet(name,on);
        if(name==null||name.trim().isEmpty()||name.length()>120)return Json.o("ok",false,"error","Name one light or plug.","device_names",names(lights()));
        List<Light> known=lights();
        Light light=match(known,name);
        if(light==null){known=readNow();light=match(known,name);}
        if(light==null)return Json.o("ok",false,"error",known.isEmpty()?"The devices could not be reached. Check Devices.":"No single device has that name.","device_names",names(known));
        if(!light.available()){known=readNow();for(Light l:known)if(l.id.equals(light.id))light=l;}
        if(!light.available())return Json.o("ok",false,"error",light.name+" is offline. Check its power and Wi-Fi.");
        return owner(light.id).switchNow(raw(light.id),light.name,on);
    }
    @Override public Map<String,Object> describe(){
        if(!configured())return LightPort.super.describe();
        List<Object> out=new ArrayList<>();
        for(Light l:readNow()){
            if(out.size()==60)break;
            out.add(Json.o("name",l.name,"type",l.plug?"plug":"light","state",l.available()?l.state:"offline"));
        }
        return out.isEmpty()?Json.o("ok",false,"error","The devices could not be reached. Check Devices."):Json.o("ok",true,"devices",out);
    }
    private static List<Object> names(List<Light> lights){
        List<Object> out=new ArrayList<>();
        for(Light l:lights)if(out.size()<60)out.add(l.name);
        return out;
    }
}
