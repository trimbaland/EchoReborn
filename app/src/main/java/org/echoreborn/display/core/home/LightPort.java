package org.echoreborn.display.core.home;

import org.echoreborn.display.core.util.Json;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Lights and smart plugs from one provider, or several combined. On/off only; no arbitrary service calls. */
public interface LightPort {
    final class Light {
        public final String id, name, state, provider;
        /** A socket or wall switch rather than a lamp. */
        public final boolean plug;
        public Light(String id,String name,String state) { this(id,name,state,false,""); }
        public Light(String id,String name,String state,boolean plug,String provider) {
            this.id=id; this.name=name; this.state=state; this.plug=plug; this.provider=provider;
        }
        public boolean on() { return "on".equals(state); }
        public boolean available() { return "on".equals(state) || "off".equals(state); }
    }
    default String provider(){return "Home Assistant";}
    default boolean configured() { return false; }
    default boolean busy() { return false; }
    /** Whether this particular device is waiting on its provider. */
    default boolean busy(String id) { return busy(); }
    /** The state asked for but not yet confirmed, or null. Shown as "Turning on…", never as done. */
    default Boolean requested(String id) { return null; }
    default String error() { return ""; }
    default List<Light> lights() { return Collections.emptyList(); }
    default void configure() {}
    default void refresh() {}
    default void set(String id, boolean on) {}
    /** Blocking read on a worker thread. */
    default List<Light> readNow() throws Exception { return lights(); }
    /** Blocking switch by exact id on a worker thread. Never claims success unless the new state is read back. */
    default Map<String,Object> switchNow(String id,String name,boolean on){return voiceSet(name,on);}
    /** Called on the assistant's network worker. Never claim success unless observed. */
    default Map<String,Object> voiceSet(String name,boolean on){
        return Json.o("ok",false,"error","No lights or plugs are connected. Open Devices to connect Smart Life or Tapo.");
    }
    /** Real names and states for the assistant. */
    default Map<String,Object> describe(){
        return Json.o("ok",false,"error","No lights or plugs are connected. Open Devices to connect Smart Life or Tapo.");
    }

    LightPort NONE = new LightPort() {};
}
