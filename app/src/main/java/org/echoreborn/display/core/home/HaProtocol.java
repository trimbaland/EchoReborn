package org.echoreborn.display.core.home;

import org.echoreborn.display.core.util.Json;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Decode the HA REST contract and constrain control requests to light entities. */
public final class HaProtocol {
    private HaProtocol() {}
    public static boolean lightId(String id) {
        return id != null && id.matches("light\\.[a-z0-9_]+");
    }
    public static List<LightPort.Light> parseLights(String json) {
        List<Object> rows=Json.arr(Json.parse(json));
        if(rows==null) throw new IllegalArgumentException("Expected states array");
        List<LightPort.Light> out=new ArrayList<>();
        for(Object row:rows){
            String id=Json.str(Json.path(row,"entity_id"));
            if(!lightId(id)) continue;
            String state=Json.str(Json.path(row,"state"));
            String name=Json.str(Json.path(row,"attributes","friendly_name"));
            if(name==null || name.trim().isEmpty()) name=id.substring(6).replace('_',' ');
            out.add(new LightPort.Light(id,name,state==null?"unknown":state));
        }
        out.sort(Comparator.comparing(l->l.name,String.CASE_INSENSITIVE_ORDER));
        return Collections.unmodifiableList(out);
    }
    public static LightPort.Light match(List<LightPort.Light> lights,String name){
        String sought=normalize(name);
        if(sought.isEmpty())return null;
        LightPort.Light found=null;
        for(LightPort.Light light:lights)if(normalize(light.name).equals(sought)||normalize(light.id.substring(6).replace('_',' ')).equals(sought)){
            if(found!=null&&!found.id.equals(light.id))return null;
            found=light;
        }
        return found;
    }
    private static String normalize(String value){
        if(value==null)return "";
        return java.text.Normalizer.normalize(value,java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}+","").toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+"," ").trim();
    }
    public static String body(String id) {
        if(!lightId(id)) throw new IllegalArgumentException("Only light entities can be controlled");
        return Json.write(Json.o("entity_id",id));
    }
    /** HTTPS is preferred; unencrypted HTTP is permitted only to the explicit LAN host forms. */
    public static String validateBase(String raw) {
        URI u=URI.create(raw.trim());
        String host=u.getHost();
        String path=u.getPath();
        if(host==null || u.getUserInfo()!=null || u.getQuery()!=null || u.getFragment()!=null
                || (path!=null&&!path.isEmpty()&&!path.equals("/"))) throw new IllegalArgumentException("Use a base URL");
        if("https".equalsIgnoreCase(u.getScheme())) return raw.trim().replaceAll("/$","");
        if("http".equalsIgnoreCase(u.getScheme()) && localHost(host)) return raw.trim().replaceAll("/$","");
        throw new IllegalArgumentException("Use HTTPS or a private LAN address");
    }
    private static boolean localHost(String host) {
        if("homeassistant.local".equalsIgnoreCase(host)) return true;
        String[] parts=host.split("\\.");
        if(parts.length!=4) return false;
        try {
            int[] ip=new int[4];
            for(int i=0;i<4;i++){
                if(!parts[i].matches("0|[1-9][0-9]{0,2}")) return false;
                ip[i]=Integer.parseInt(parts[i]); if(ip[i]>255) return false;
            }
            return ip[0]==10 || (ip[0]==192&&ip[1]==168) || (ip[0]==172&&ip[1]>=16&&ip[1]<=31);
        } catch(NumberFormatException e){ return false; }
    }
}
