package org.echoreborn.display.core.home;

import java.util.Collections;
import java.util.List;

/** Only explicitly light-domain Home Assistant entities; no arbitrary service calls. */
public interface LightPort {
    final class Light {
        public final String id, name, state;
        public Light(String id,String name,String state) { this.id=id; this.name=name; this.state=state; }
        public boolean on() { return "on".equals(state); }
        public boolean available() { return "on".equals(state) || "off".equals(state); }
    }
    default String provider(){return "Home Assistant";}
    default boolean configured() { return false; }
    default boolean busy() { return false; }
    default String error() { return ""; }
    default List<Light> lights() { return Collections.emptyList(); }
    default void configure() {}
    default void refresh() {}
    default void set(String id, boolean on) {}
    /** Called on the assistant's network worker. Never claim success unless observed. */
    default java.util.Map<String,Object> voiceSet(String name,boolean on){
        return org.echoreborn.display.core.util.Json.o("ok",false,"error","Lights are not connected. Open Lights to check setup.");
    }

    LightPort NONE = new LightPort() {};
}
