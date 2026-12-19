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
    default boolean configured() { return false; }
    default boolean busy() { return false; }
    default String error() { return ""; }
    default List<Light> lights() { return Collections.emptyList(); }
    default void configure() {}
    default void refresh() {}
    default void set(String id, boolean on) {}
    LightPort NONE = new LightPort() {};
}
