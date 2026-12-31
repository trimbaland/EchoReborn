package org.echoreborn.display.core.weather;

import org.echoreborn.display.core.util.Json;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Town-level weather/time with bounded shared cache. No GPS, API key or location history. */
public final class LocalInfo {
    public interface Fetch { Object get(String url) throws IOException; }
    private static final int MAX_BYTES=128*1024;
    private static final long PLACE_TTL=7*24*60*60*1000L, WEATHER_TTL=5*60*1000L;
    private final Fetch fetch;
    private final HomePreset preset;
    /** Optional private household profile, packaged offline rather than in public source. */
    public static final class HomePreset {
        public final String town,zone;
        public final double lat,lon;
        private final List<String> names;
        private HomePreset(String town,String zone,double lat,double lon,List<String> names){
            this.town=town;this.zone=zone;this.lat=lat;this.lon=lon;this.names=names;
        }
        public static HomePreset parse(String json){
            try {
                Object v=Json.parse(json);
                String town=cleanTown(str(Json.path(v,"town"))),zone=str(Json.path(v,"timezone"));
                double lat=((Number)Json.path(v,"latitude")).doubleValue(),lon=((Number)Json.path(v,"longitude")).doubleValue();
                if(town.isEmpty()||!ZoneId.getAvailableZoneIds().contains(zone)||!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)return null;
                List<String> names=new ArrayList<>();names.add(norm(town));
                List<Object> a=Json.arr(Json.path(v,"aliases"));
                if(a!=null)for(Object item:a){if(names.size()>=8)break;String name=cleanTown(str(item));if(!name.isEmpty())names.add(norm(name));}
                return new HomePreset(town,zone,lat,lon,names);
            }catch(RuntimeException ignored){return null;}
        }
        boolean matches(String town){return names.contains(norm(town));}
    }
    private final Map<String,Cached<Place>> places=lru();
    private final Map<String,Cached<Object>> forecasts=lru();
    private static <T> Map<String,Cached<T>> lru() {
        return new LinkedHashMap<String,Cached<T>>(8,0.75f,true){
            @Override protected boolean removeEldestEntry(Map.Entry<String,Cached<T>> e){return size()>8;}
        };
    }
    private static final class Cached<T>{
        final long when;final T value;
        Cached(long when,T value){this.when=when;this.value=value;}
        boolean fresh(long now,long ttl){return now>=when&&now-when<ttl;}
    }
    private static final class Place {
        final String label,zone;final double lat,lon;
        Place(String label,String zone,double lat,double lon){this.label=label;this.zone=zone;this.lat=lat;this.lon=lon;}
    }
    private static final class LocationProblem extends Exception {
        final Map<String,Object> response;
        LocationProblem(Map<String,Object> response){this.response=response;}
    }
    public LocalInfo(){this(LocalInfo::download,null);}
    public LocalInfo(HomePreset preset){this(LocalInfo::download,preset);}
    public LocalInfo(Fetch fetch){this(fetch,null);}
    public LocalInfo(Fetch fetch,HomePreset preset){this.fetch=fetch;this.preset=preset;}
    public static String cleanTown(String text){
        if(text==null)return "";
        String s=text.trim().replaceAll("[\\p{Cntrl}]+"," ").replaceAll("\\s+"," ");
        return s.length()>100?s.substring(0,100).trim():s;
    }
    private static String norm(String s){
        return Normalizer.normalize(s,Normalizer.Form.NFD).replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT).trim();
    }
    private static String str(Object v){return v instanceof String?(String)v:"";}
    private static String enc(String s){try{return URLEncoder.encode(s,"UTF-8");}catch(UnsupportedEncodingException e){throw new AssertionError(e);}}
    private static Map<String,Object> error(String text){return Json.o("ok",false,"error",text);}
    private static Object download(String url) throws IOException {
        HttpsURLConnection c=(HttpsURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(3500);c.setReadTimeout(4500);c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept","application/json");
        try{
            if(c.getResponseCode()!=200)throw new IOException("Provider unavailable");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[4096];int n;
                long started=System.nanoTime();
                while((n=in.read(buf))!=-1){
                    if(Thread.currentThread().isInterrupted()||out.size()+n>MAX_BYTES||System.nanoTime()-started>6_000_000_000L)
                        throw new IOException("Response exceeded limits");
                    out.write(buf,0,n);
                }
                return Json.parse(new String(out.toByteArray(),StandardCharsets.UTF_8));
            }
        }finally{c.disconnect();}
    }
    private static boolean qualifierMatches(String qualifier,Object item){
        String q=norm(qualifier);
        if(q.equals("uk")||q.equals("gb")||q.equals("great britain"))q="united kingdom";
        if(q.equals("usa")||q.equals("us"))q="united states";
        for(String k:new String[]{"country","country_code","admin1","admin2","admin3","admin4"}){
            if(q.equals(norm(str(Json.path(item,k)))))return true;
        }
        return false;
    }
    private static Place place(Object v){
        try{
            String name=str(Json.path(v,"name")),region=str(Json.path(v,"admin1")),country=str(Json.path(v,"country"));
            String zone=str(Json.path(v,"timezone"));
            if(name.isEmpty()||!ZoneId.getAvailableZoneIds().contains(zone))return null;
            double lat=((Number)Json.path(v,"latitude")).doubleValue(),lon=((Number)Json.path(v,"longitude")).doubleValue();
            if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)return null;
            String label=name+(region.isEmpty()||region.equals(name)?"":", "+region)+(country.isEmpty()||country.equals(region)?"":", "+country);
            return new Place(label,zone,lat,lon);
        }catch(RuntimeException e){return null;}
    }
    private Place resolve(String town,long now) throws IOException,LocationProblem {
        if(preset!=null&&preset.matches(town))return new Place(preset.town,preset.zone,preset.lat,preset.lon);
        String key=norm(town);
        synchronized(places){Cached<Place> p=places.get(key);if(p!=null&&p.fresh(now,PLACE_TTL))return p.value;}
        String[] pieces=town.split(",");
        String name=pieces[0].trim();
        if(name.length()<2)throw new LocationProblem(error("Please specify a town or city."));
        Object data=fetch.get("https://geocoding-api.open-meteo.com/v1/search?name="+enc(name)+"&count=10&language=en&format=json");
        List<Object> results=Json.arr(Json.path(data,"results"));
        List<Place> exact=new ArrayList<>(),other=new ArrayList<>();
        if(results!=null)for(Object item:results){
            boolean matches=true;
            for(int i=1;i<pieces.length;i++)if(!pieces[i].trim().isEmpty()&&!qualifierMatches(pieces[i],item))matches=false;
            if(!matches)continue;
            // Geocoding can return countries or administrative units. Require a populated place.
            if(!str(Json.path(item,"feature_code")).startsWith("PPL"))continue;
            Place p=place(item);if(p==null)continue;
            List<Place> into=norm(str(Json.path(item,"name"))).equals(norm(name))?exact:other;
            boolean duplicate=false;for(Place prev:into)if(prev.label.equals(p.label)&&Math.abs(prev.lat-p.lat)<0.05&&Math.abs(prev.lon-p.lon)<0.05)duplicate=true;
            if(!duplicate)into.add(p);
        }
        List<Place> choices=exact.isEmpty()?other:exact;
        if(choices.size()!=1||exact.isEmpty()){
            List<Object> labels=new ArrayList<>();
            for(Place p:choices){if(labels.size()==4)break;labels.add(p.label);}
            throw new LocationProblem(Json.o("ok",false,"error",choices.isEmpty()?"Town not found. Ask for city and country.":"Please confirm the town/city and region or country.","choices",labels));
        }
        Place p=choices.get(0);synchronized(places){places.put(key,new Cached<>(now,p));}return p;
    }
    /** The middle of a town as latitude and longitude, or null if it is not known or cannot be looked up now. */
    public double[] middleOf(String town,long now){
        try{Place p=resolve(cleanTown(town),now);return new double[]{p.lat,p.lon};}catch(LocationProblem|IOException|RuntimeException e){return null;}
    }
    /** The display clock needs no geocoding or town for local time. */
    public Map<String,Object> lookup(String action,String requested,String home,long now){
        return lookup(action,requested,home,now,ZoneId.systemDefault().getId());
    }
    public Map<String,Object> lookup(String action,String requested,String home,long now,String deviceZone){
        String town=cleanTown(requested);
        if("get_local_time".equals(action)){
            if(CountryClock.localAlias(town))return CountryClock.at(cleanTown(home).isEmpty()?"Local device":cleanTown(home),deviceZone,now);
            Map<String,Object> country=CountryClock.country(town,now);
            if(country!=null)return country;
        }
        if(CountryClock.localAlias(town))town=cleanTown(home);
        if(town.isEmpty())return error("Home town not set. Set Home town in Settings for local weather, or specify a place for this forecast.");
        try{
            Place p=resolve(town,now);
            ZonedDateTime local=Instant.ofEpochMilli(now).atZone(ZoneId.of(p.zone));
            Map<String,Object> result=Json.o("ok",true,"location",p.label,"timezone",p.zone,
                    "local_time",local.format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss XXX")));
            if("get_local_time".equals(action))return result;
            String key=p.lat+","+p.lon;
            Object data=null;long fetchedAt=now;
            synchronized(forecasts){Cached<Object> c=forecasts.get(key);if(c!=null&&c.fresh(now,WEATHER_TTL)){data=c.value;fetchedAt=c.when;}}
            if(data==null){
                data=fetch.get("https://api.open-meteo.com/v1/forecast?latitude="+p.lat+"&longitude="+p.lon
                        +"&current=temperature_2m,apparent_temperature,weather_code,precipitation,wind_speed_10m,is_day"
                        +"&hourly=precipitation_probability,precipitation,temperature_2m,weather_code,is_day"
                        +"&minutely_15=precipitation&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_probability_max"
                        +"&timezone="+enc(p.zone)+"&wind_speed_unit=mph&forecast_days=7&temperature_unit=celsius");
                if(Json.obj(Json.path(data,"current"))==null||Json.path(data,"current","temperature_2m")==null)
                    return error("Weather provider returned no current forecast.");
                synchronized(forecasts){forecasts.put(key,new Cached<>(now,data));}
            }
            result.put("source","Open-Meteo model forecast (not a live observation or rain radar)");
            result.put("current",Json.path(data,"current"));result.put("current_units",Json.path(data,"current_units"));
            result.put("daily",Json.path(data,"daily"));
            if("get_weather_display".equals(action)){result.put("hourly",Json.path(data,"hourly"));result.put("fetched_at",fetchedAt);}result.put("daily_units",Json.path(data,"daily_units"));
            RainOutlook outlook=RainOutlook.of(RainOutlook.slots(Json.path(data,"minutely_15"),15*60_000L,ZoneId.of(p.zone)),RainOutlook.slots(Json.path(data,"hourly"),60*60_000L,ZoneId.of(p.zone)),now);
            if("get_weather_display".equals(action))result.put("quarter_hours",Json.path(data,"minutely_15"));
            else if(outlook.kind!=RainOutlook.Kind.UNKNOWN)result.put("rain_outlook",outlook.text(now,ZoneId.of(p.zone),false,true)+" (local time). Use this for when rain starts or stops, and whether washing can go out.");
            // Rain is a preceding 15-minute accumulation, not a guarantee of rain.
            result.put("next_hour_rain_intervals",intervals(data,"minutely_15","precipitation",local,60));
            result.put("next_6h_precipitation_probability_intervals",intervals(data,"hourly","precipitation_probability",local,360));
            result.put("interval_note","Values describe intervals ending at the given local time. Null/empty means unavailable, not zero. Rain in mm, precipitation probability in percent. 15-minute rain may be interpolated.");
            result.put("weather_codes","WMO: 0 clear; 1-3 cloud; 45/48 fog; 51-57 drizzle; 61-67 rain; 71-77 snow; 80-82 showers; 85-86 snow showers; 95-99 thunder.");
            return result;
        }catch(LocationProblem e){return e.response;}
        catch(IOException|RuntimeException e){return error("Could not reach the location or weather service right now. Try again.");}
    }
    private static List<Object> intervals(Object data,String series,String field,ZonedDateTime now,int minutes){
        List<Object> times=Json.arr(Json.path(data,series,"time")),values=Json.arr(Json.path(data,series,field)),out=new ArrayList<>();
        if(times==null||values==null)return out;
        LocalDateTime from=now.toLocalDateTime(),to=from.plusMinutes(minutes);
        // Include overlapping buckets through the end of the requested period.
        int width=series.equals("minutely_15")?15:60;
        for(int i=0;i<Math.min(times.size(),values.size())&&out.size()<8;i++){
            try{
                LocalDateTime end=LocalDateTime.parse(str(times.get(i)));
                if(end.isAfter(from)&&end.minusMinutes(width).isBefore(to))
                    out.add(Json.o("ends_at",times.get(i),"value",values.get(i)));
            }catch(RuntimeException ignored){}
        }
        return out;
    }
}
