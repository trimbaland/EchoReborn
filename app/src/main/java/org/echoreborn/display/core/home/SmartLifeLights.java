package org.echoreborn.display.core.home;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.echoreborn.display.core.util.Json;

/** Standard Tuya status snapshot of lights, plugs and switches. Caller supplies one authenticated, bounded device list. */
public final class SmartLifeLights {
    private SmartLifeLights() {}
    private final List<LightPort.Light> lights = new ArrayList<>();
    private final Set<String> ids = new HashSet<>();
    /** Bulbs, strips, string lights, ceiling lights and spotlights. */
    private static final Set<String> LAMPS = new HashSet<>(java.util.Arrays.asList("dj","dd","dc","xdd","fwd","tyndj"));
    /** Sockets, power strips and wall switches. */
    private static final Set<String> SOCKETS = new HashSet<>(java.util.Arrays.asList("cz","pc","kg"));
    private final Map<String,String[]> controls = new java.util.HashMap<>();
    private void put(String key, String device, String code, String name, String state, boolean plug) {
        lights.add(new LightPort.Light(key, name, state, plug, "Smart Life"));
        controls.put(key, new String[]{device, code});
    }
    /** The provider's device id behind a listed output. */
    public String device(String key) { String[] c = controls.get(key); return c == null ? null : c[0]; }

    public static SmartLifeLights fromDevices(List<?> devices) {
        if (devices == null || devices.size() > 256) throw new IllegalArgumentException("Invalid device list");
        SmartLifeLights snapshot = new SmartLifeLights();
        for (Object d : devices) {
            String id = Json.str(Json.path(d, "id"));
            if (id==null || !id.matches("[A-Za-z0-9_-]{1,64}")) continue;
            if (!snapshot.ids.add(id)) throw new IllegalArgumentException("Duplicate device");
            String category = Json.str(Json.path(d, "category"));
            boolean lamp = LAMPS.contains(category), socket = SOCKETS.contains(category);
            if (!lamp && !socket) continue;
            String name = Json.str(Json.path(d, "name"));
            if(name==null)continue;
            name=name.trim();
            if (name.isEmpty() || name.length() > 100) continue;
            boolean online = Boolean.TRUE.equals(Json.path(d, "online"));
            List<Object> status = Json.arr(Json.path(d, "status"));
            // Each switchable output and its reported value; null marks a value we cannot trust.
            Map<String,Boolean> outputs = new LinkedHashMap<>();
            if (status != null && status.size() <= 128) for (Object dp : status) {
                String code = Json.str(Json.path(dp, "code"));
                if (code == null || !(lamp ? code.equals("switch_led") : code.matches("switch(_[1-9])?"))) continue;
                Object value = Json.path(dp, "value");
                outputs.put(code, outputs.containsKey(code) || !(value instanceof Boolean) ? null : (Boolean) value);
            }
            if (outputs.isEmpty()) {
                if (lamp) snapshot.put(id, id, "switch_led", name, "unavailable", false);
                continue; // a switch category without a plain on/off output, such as a scene remote
            }
            int n = 0;
            for (Map.Entry<String,Boolean> o : outputs.entrySet()) {
                n++;
                boolean several = outputs.size() > 1;
                String state = !online || o.getValue() == null ? "unavailable" : (o.getValue() ? "on" : "off");
                snapshot.put(several ? id + "~" + o.getKey() : id, id, o.getKey(), several ? name + " " + n : name, state, socket);
            }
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
                return Json.write(Json.o("commands", Json.a(Json.o("code", controls.get(id)[1], "value", on))));
        }
        throw new IllegalArgumentException("Unknown or unavailable light");
    }
}
