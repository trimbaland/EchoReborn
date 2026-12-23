package org.echoreborn.display.core.home;

import org.echoreborn.display.core.home.LightPort.Light;
import org.echoreborn.display.core.util.Json;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class CombinedDevicesTest {
    static final class Fake implements LightPort {
        final String name; boolean configured=true,busy,fail; String error=""; List<Light> lights; final List<String> sent=new ArrayList<>(); int reads;
        Fake(String name,Light... l){this.name=name;lights=new ArrayList<>(Arrays.asList(l));}
        @Override public String provider(){return name;}
        @Override public boolean configured(){return configured;}
        @Override public boolean busy(){return busy;}
        @Override public String error(){return error;}
        @Override public List<Light> lights(){return lights;}
        @Override public void set(String id,boolean on){sent.add(id+":"+on);}
        @Override public List<Light> readNow() throws Exception {reads++;if(fail)throw new java.io.IOException();return lights;}
        @Override public Map<String,Object> switchNow(String id,String n,boolean on){sent.add(id+"="+on);return Json.o("ok",true,"device",n);}
    }
    private static Light lamp(String id,String name,String state){return new Light(id,name,state,false,"");}
    private static Light plug(String id,String name,String state){return new Light(id,name,state,true,"");}
    private long now;
    private Fake tuya,tapo;
    private CombinedDevices all;

    @Before public void setUp(){
        tuya=new Fake("Smart Life",lamp("a","Salón","off"),lamp("b","Kitchen","on"));
        tapo=new Fake("Tapo",plug("a","Coffee machine","off"),lamp("k","Kitchen","off"),plug("f","Garage fridge","on"));
        all=new CombinedDevices(()->{},()->now).add("sl",tuya).add("tp",tapo);
    }
    @Test public void oneListLampsFirstWithClashingNamesExplained(){
        List<String> names=new ArrayList<>();for(Light l:all.lights())names.add(l.name);
        assertEquals(Arrays.asList("Kitchen (Smart Life)","Kitchen (Tapo)","Salón","Coffee machine","Garage fridge"),names);
        assertEquals("Smart Life + Tapo",all.provider());
    }
    @Test public void aTapGoesOnlyToTheOwner(){
        all.set("tp:a",true);
        assertEquals(Arrays.asList("a:true"),tapo.sent);assertTrue(tuya.sent.isEmpty());
        assertEquals(Boolean.TRUE,all.requested("tp:a"));assertNull(all.requested("sl:a"));
        all.set("zz:a",true);all.set("a",true);all.set(null,true);
        assertEquals(1,tapo.sent.size());
    }
    @Test public void pendingEndsWhenConfirmedOrTooOld(){
        all.set("tp:a",true);all.lights();assertNotNull(all.requested("tp:a"));
        tapo.lights.set(0,plug("a","Coffee machine","on"));all.lights();assertNull(all.requested("tp:a"));
        all.set("tp:f",false);now+=8001;assertNull(all.requested("tp:f"));
    }
    @Test public void oneProviderFailingDoesNotHideTheOther(){
        tuya.fail=true;tuya.lights=new ArrayList<>();tuya.error="Check the connection";
        assertEquals(true,all.voiceSet("coffee machine",true).get("ok"));
        assertEquals("Smart Life: Check the connection",all.error());
        assertEquals(3,all.lights().size());
    }
    @Test public void voiceFindsNamesWithoutGuessing(){
        assertEquals(true,all.voiceSet("the coffee machine plug",true).get("ok"));assertEquals("a=true",tapo.sent.get(0));
        assertEquals(true,all.voiceSet("luz del salon",true).get("ok"));assertEquals("a=true",tuya.sent.get(0));
        Map<String,Object> two=all.voiceSet("kitchen light",true);
        assertEquals(false,two.get("ok"));assertTrue(two.get("device_names").toString().contains("Kitchen (Tapo)"));
        assertEquals(true,all.voiceSet("Kitchen (Tapo)",true).get("ok"));assertEquals("k=true",tapo.sent.get(1));
        assertEquals(false,all.voiceSet("lights",false).get("ok"));assertEquals(false,all.voiceSet("",false).get("ok"));
    }
    @Test public void askingForALightNeverCutsPowerToAPlug(){
        assertEquals(false,all.voiceSet("garage light",false).get("ok"));
        assertEquals(false,all.voiceSet("salon plug",false).get("ok"));
        assertTrue(tapo.sent.isEmpty());assertTrue(tuya.sent.isEmpty());
        assertEquals(true,all.voiceSet("garage fridge",false).get("ok"));
    }
    @Test public void offlineDevicesAreReadAgainThenReported(){
        tapo.lights.set(0,plug("a","Coffee machine","unavailable"));
        Map<String,Object> r=all.voiceSet("coffee machine",true);
        assertEquals(false,r.get("ok"));assertTrue(r.get("error").toString().contains("offline"));assertEquals(1,tapo.reads);assertTrue(tapo.sent.isEmpty());
    }
    @Test public void nothingConnectedSaysSo(){
        tuya.configured=tapo.configured=false;
        assertFalse(all.configured());assertTrue(all.lights().isEmpty());assertEquals(false,all.describe().get("ok"));
        assertTrue(all.voiceSet("kitchen",true).get("error").toString().contains("Open Devices"));
    }
}
