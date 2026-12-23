package org.echoreborn.display.core.weather;

import org.echoreborn.display.core.util.Json;
import java.time.*;
import java.util.*;

/** Compact immutable town forecast. Unknown numeric results remain null, never zero. */
public final class WeatherSnapshot {
    public final String town,zone;
    public final long fetchedAt;
    public final Double temperature,feels,wind;
    public final Integer code,isDay;
    public final List<Hour> hours;
    public final List<Day> days;
    public final Double nextHourRain;
    public final boolean rainComplete;
    private List<RainOutlook.Slot> quarters=Collections.emptyList(),amounts=Collections.emptyList();
    /** Worked out afresh each time, so "in about 20 min" counts down between forecasts. Nothing once the forecast is old. */
    public RainOutlook rain(long now){return now-fetchedAt>90*60_000L||now<fetchedAt-60_000L?RainOutlook.NONE:RainOutlook.of(quarters,amounts,now);}
    public static final class Hour {
        public final LocalDateTime time;
        public final Double temperature;
        public final Integer code,chance,isDay;
        Hour(LocalDateTime time,Double temperature,Integer code,Integer chance,Integer isDay){
            this.time=time;this.temperature=temperature;this.code=code;this.chance=chance;this.isDay=isDay;
        }
    }
    public static final class Day {
        public final LocalDate date;
        public final Double low,high;
        public final Integer code,chance;
        Day(LocalDate date,Double low,Double high,Integer code,Integer chance){
            this.date=date;this.low=low;this.high=high;this.code=code;this.chance=chance;
        }
    }
    private WeatherSnapshot(String town,String zone,long fetchedAt,Double temperature,Double feels,Double wind,Integer code,Integer isDay,
                            List<Hour> hours,List<Day> days,Double nextHourRain,boolean rainComplete){
        this.town=town;this.zone=zone;this.fetchedAt=fetchedAt;this.temperature=temperature;this.feels=feels;this.wind=wind;
        this.code=code;this.isDay=isDay;this.hours=Collections.unmodifiableList(hours);this.days=Collections.unmodifiableList(days);
        this.nextHourRain=nextHourRain;this.rainComplete=rainComplete;
    }
    public static WeatherSnapshot parse(Map<String,Object> data,long now){
        if(data==null||!Boolean.TRUE.equals(data.get("ok")))return null;
        try{
            String zone=String.valueOf(data.get("timezone")),town=String.valueOf(data.get("location"));
            ZonedDateTime z=Instant.ofEpochMilli(now).atZone(ZoneId.of(zone));
            Object current=data.get("current");Double temp=num(Json.path(current,"temperature_2m"));
            if(temp==null)return null;
            List<Hour> hours=new ArrayList<>();Object h=data.get("hourly");
            List<Object> ht=Json.arr(Json.path(h,"time"));
            if(ht!=null)for(int i=0;i<ht.size()&&hours.size()<6;i++)try{
                LocalDateTime time=LocalDateTime.parse(String.valueOf(ht.get(i)));
                if(!time.isAfter(z.toLocalDateTime()))continue;
                hours.add(new Hour(time,num(at(h,"temperature_2m",i)),integer(at(h,"weather_code",i)),chance(at(h,"precipitation_probability",i)),integer(at(h,"is_day",i))));
            }catch(RuntimeException ignored){}
            List<Day> days=new ArrayList<>();Object d=data.get("daily");
            List<Object> dt=Json.arr(Json.path(d,"time"));
            if(dt!=null)for(int i=0;i<dt.size()&&days.size()<7;i++)try{
                LocalDate date=LocalDate.parse(String.valueOf(dt.get(i)));if(date.isBefore(z.toLocalDate()))continue;
                days.add(new Day(date,num(at(d,"temperature_2m_min",i)),num(at(d,"temperature_2m_max",i)),integer(at(d,"weather_code",i)),chance(at(d,"precipitation_probability_max",i))));
            }catch(RuntimeException ignored){}
            List<Object> rain=Json.arr(data.get("next_hour_rain_intervals"));double max=0;boolean complete=rain!=null&&rain.size()>=4;
            if(rain!=null)for(Object item:rain){Double v=num(Json.path(item,"value"));if(v==null||v<0)complete=false;else max=Math.max(max,v);}
            long fetched=data.get("fetched_at") instanceof Number?((Number)data.get("fetched_at")).longValue():now;
            WeatherSnapshot w=new WeatherSnapshot(town,zone,fetched,temp,num(Json.path(current,"apparent_temperature")),num(Json.path(current,"wind_speed_10m")),
                integer(Json.path(current,"weather_code")),integer(Json.path(current,"is_day")),hours,days,complete?max:null,complete);
            long until=now+20*3600_000L;
            w.quarters=soon(RainOutlook.slots(data.get("quarter_hours"),15*60_000L,ZoneId.of(zone)),now,until);w.amounts=soon(RainOutlook.slots(h,60*60_000L,ZoneId.of(zone)),now,until);
            return w;
        }catch(RuntimeException e){return null;}
    }
    private static List<RainOutlook.Slot> soon(List<RainOutlook.Slot> all,long from,long to){List<RainOutlook.Slot> out=new ArrayList<>();for(RainOutlook.Slot s:all)if(s.to>from&&s.from<to)out.add(s);return out;}
    private static Object at(Object v,String key,int i){List<Object> a=Json.arr(Json.path(v,key));return a!=null&&i<a.size()?a.get(i):null;}
    private static Double num(Object v){return v instanceof Number&&Double.isFinite(((Number)v).doubleValue())?((Number)v).doubleValue():null;}
    private static Integer integer(Object v){Double n=num(v);return n==null?null:n.intValue();}
    private static Integer chance(Object v){Integer n=integer(v);return n!=null&&n>=0&&n<=100?n:null;}
    public String shortTown(){int comma=town.indexOf(',');return comma<0?town:town.substring(0,comma);}
    public static String degrees(Double n){return n==null?"—":Math.round(n)+"°";}
    public static String percent(Integer n){return n==null?"—":n+"%";}
    public static String condition(Integer n,boolean es){
        if(n==null)return es?"Sin datos":"Unavailable";
        int c=n;
        if(c==0)return es?"Despejado":"Clear";
        if(c==1||c==2)return es?"Parcialmente nuboso":"Partly cloudy";
        if(c==3)return es?"Nublado":"Cloudy";
        if(c==45||c==48)return es?"Niebla":"Fog";
        if(c>=51&&c<=57)return es?"Llovizna":"Drizzle";
        if(c>=61&&c<=67)return es?"Lluvia":"Rain";
        if(c>=71&&c<=77||c==85||c==86)return es?"Nieve":"Snow";
        if(c>=80&&c<=82)return es?"Chubascos":"Showers";
        if(c>=95&&c<=99)return es?"Tormenta":"Thunder";
        return es?"Sin datos":"Unavailable";
    }
}
