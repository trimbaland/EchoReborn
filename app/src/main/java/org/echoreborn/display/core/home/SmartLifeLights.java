package org.echoreborn.display.core.home;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.echoreborn.display.core.util.Json;

/** Standard Tuya status snapshot. Caller supplies one authenticated, bounded device list. */
public final class SmartLifeLights {
    private SmartLifeLights() {}
    private final List<LightPort.Light> lights = new ArrayList<>();
    private final Set<String> ids = new HashSet<>();

    public static SmartLifeLights fromDevices(List<?> devices) {
        if (devices == null || devices.size() > 256) throw new IllegalArgumentException("Invalid device list");
        SmartLifeLights snapshot = new SmartLifeLights();
        for (Object d : devices) {
            String id = Json.str(Json.path(d, "id"));
            if (id==null || !id.matches("[A-Za-z0-9_-]{1,64}")) continue;
            if (!snapshot.ids.add(id)) throw new IllegalArgumentException("Duplicate device");
            String category = Json.str(Json.path(d, "category"));
            if (!"dj".equals(category) && !"dd".equals(category)) continue;
            String name = Json.str(Json.path(d, "name"));
            if(name==null)continue;
            name=name.trim();
            if (name.isEmpty() || name.length() > 100) continue;
            List<Object> status = Json.arr(Json.path(d, "status"));
            Boolean power = null;
            if (status != null && status.size() <= 128) {
                for (Object dp : status) {
                    if (!"switch_led".equals(Json.path(dp, "code"))) continue;
                    Object value = Json.path(dp, "value");
                    if (power != null || !(value instanceof Boolean)) {
                        power = null;
                        break;
                    }
                    power = (Boolean) value;
                }
            }
            boolean online = Boolean.TRUE.equals(Json.path(d, "online"));
            String state = !online || power == null ? "unavailable" : (power ? "on" : "off");
            snapshot.lights.add(new LightPort.Light(id, name, state));
        }
        return snapshot;
    }

    public LightPort.Light find(String name) {
        String wanted=HaProtocol.normalize(name);
        if(wanted.isEmpty())return null;
        LightPort.Light found=null;
        for(LightPort.Light light:lights)if(HaProtocol.normalize(light.name).equals(wanted)){
            if(found!=null)return null;
            found=light;
        }
        return found;
    }
    public boolean confirmed(String id,boolean on){
        for(LightPort.Light light:lights)
            if(light.id.equals(id))return light.available()&&light.on()==on;
        return false;
    }
    public List<LightPort.Light> lights() {
        return Collections.unmodifiableList(lights);
    }

    /** Only construct requests for known, available lights. A request never changes observed state. */
    public String powerBody(String id, boolean on) {
        for (LightPort.Light light : lights) {
            if (light.id.equals(id) && light.available())
                return Json.write(Json.o("commands", Json.a(Json.o("code", "switch_led", "value", on))));
        }
        throw new IllegalArgumentException("Unknown or unavailable light");
    }
}
