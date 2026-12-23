package org.echoreborn.display.core.weather;
import org.echoreborn.display.core.util.Json;
import org.echoreborn.display.core.settings.Settings;
import org.junit.Test;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import static org.junit.Assert.*;

public class LocalInfoTest {
    private static final long NOW=Instant.parse("2026-12-19T11:08:00Z").toEpochMilli();
    private static Map<String,Object> town(String name,String region,String country,String zone,double lat,double lon){
        return Json.o("name",name,"admin1",region,"admin2","Surrey","country",country,
                "timezone",zone,"latitude",lat,"longitude",lon,"feature_code","PPL");
    }
    @Test public void homeTownRoundTrip(){
        Settings settings=new Settings();settings.homeTown="Cranleigh, Surrey";
        assertEquals(settings.homeTown,Settings.decode(settings.encode()).homeTown);
        assertEquals("",Settings.decode("v1\tSYSTEM\tAUTO\t-1\t360\t600\t1080\t1320\t0.04\t60\t0").homeTown);
    }
    @Test public void weatherUsesSavedLocationAndCachesBoundedForecast(){
        List<String> urls=new ArrayList<>();
        LocalInfo service=new LocalInfo(url->{
            urls.add(url);
            if(url.contains("geocoding"))return Json.o("results",Json.a(town("Cranleigh","England","United Kingdom","Europe/London",51.14,-0.48)));
            return Json.o("current",Json.o("temperature_2m",5.3,"weather_code",61),
                "minutely_15",Json.o("time",Json.a("2026-12-19T11:00","2026-12-19T11:15","2026-12-19T11:30","2026-12-19T11:45","2026-12-19T12:00","2026-12-19T12:15","2026-12-19T12:30"),"precipitation",Json.a(0.0,0.1,0.0,0.3,null,0.1,0.5)),
                "daily",Json.o("sunset",Json.a("2026-12-19T15:55")));
        });
        Map<String,Object> result=service.lookup("get_weather","","Cranleigh, Surrey",NOW);
        assertEquals(true,result.get("ok"));assertEquals(5.3,Json.path(result,"current","temperature_2m"));
        assertEquals(5,Json.arr(result.get("next_hour_rain_intervals")).size());
        assertTrue(urls.get(0).contains("name=Cranleigh"));assertTrue(urls.get(1).contains("minutely_15=precipitation"));
        assertTrue(service.lookup("get_weather","","Cranleigh, Surrey",NOW+60_000).get("ok").equals(true));
        assertEquals(2,urls.size());
    }
    @Test public void cityTimeAndAmbiguousLocations(){
        LocalInfo service=new LocalInfo(url->Json.o("results",Json.a(
            town("Springfield","Illinois","United States","America/Chicago",39.8,-89.6),
            town("Springfield","Massachusetts","United States","America/New_York",42.1,-72.6))));
        assertEquals(false,service.lookup("get_local_time","Springfield","",NOW).get("ok"));
        Map<String,Object> time=service.lookup("get_local_time","Springfield, Illinois","",NOW);
        assertEquals("2026-12-19 05:08:00 -06:00",time.get("local_time"));
    }
    @Test public void clockAndSingleZoneCountriesDoNotNeedNetwork(){
        LocalInfo service=new LocalInfo(url->{throw new AssertionError("network called");});
        assertEquals("2026-12-19 11:08:00 Z",service.lookup("get_local_time","","",NOW,"Europe/London").get("local_time"));
        assertEquals("Europe/London",service.lookup("get_local_time","UK","",NOW).get("timezone"));
        assertEquals("Europe/London",service.lookup("get_local_time","Reino Unido","",NOW).get("timezone"));
        assertEquals("2026-07-01 13:00:00 +01:00",service.lookup("get_local_time","United Kingdom","",
                Instant.parse("2026-07-01T12:00:00Z").toEpochMilli()).get("local_time"));
        assertEquals("Europe/Paris",service.lookup("get_local_time","France","",NOW).get("timezone"));
        assertEquals(false,service.lookup("get_local_time","Brazil","",NOW).get("ok"));
    }
    @Test public void privatePresetAvoidsGeocodingAndDoesNotOverrideOtherTown(){
        LocalInfo.HomePreset p=LocalInfo.HomePreset.parse(Json.write(Json.o("town","Exampletown, UK","timezone","Europe/London","latitude",51.5,"longitude",-0.1,"aliases",Json.a("Exampletown","Example town"))));
        List<String> urls=new ArrayList<>();
        LocalInfo service=new LocalInfo(url->{urls.add(url);return Json.o("current",Json.o("temperature_2m",12.0));},p);
        assertEquals(true,service.lookup("get_weather","","Exampletown, UK",NOW).get("ok"));
        assertEquals(1,urls.size());assertTrue(urls.get(0).contains("latitude=51.5"));
        assertEquals(true,service.lookup("get_weather","Example town","",NOW).get("ok"));
        assertEquals(1,urls.size());
        assertEquals(false,service.lookup("get_weather","","Other Town",NOW).get("ok"));
        assertTrue(urls.get(1).contains("geocoding"));
    }
    @Test public void missingAndNetworkFailureNeverFabricate(){
        LocalInfo service=new LocalInfo(url->{throw new IOException();});
        assertEquals(false,service.lookup("get_weather","","",NOW).get("ok"));
        assertEquals(false,service.lookup("get_weather","Cranleigh","",NOW).get("ok"));
    }
}
