package org.echoreborn.display.core.weather;

import org.echoreborn.display.core.util.Json;
import org.junit.Test;
import java.time.Instant;
import java.util.Map;
import static org.junit.Assert.*;

public class WeatherSnapshotTest {
    private final long now=Instant.parse("2026-12-19T15:15:00Z").toEpochMilli();
    private Map<String,Object> example(){
        return Json.o("ok",true,"location","Exampletown, UK","timezone","Europe/London",
          "current",Json.o("temperature_2m",8,"weather_code",3),
          "hourly",Json.o("time",Json.a("2026-12-19T15:00","2026-12-19T16:00","2026-12-19T17:00"),
                       "temperature_2m",Json.a(8,7,6),"precipitation_probability",Json.a(20,80,null)),
          "daily",Json.o("time",Json.a("2026-12-18","2026-12-19","2026-12-20"),
                       "temperature_2m_min",Json.a(0,2,3),"temperature_2m_max",Json.a(7,8,9)),
          "next_hour_rain_intervals",Json.a(Json.o("value",0),Json.o("value",0),Json.o("value",0.2),Json.o("value",0)));
    }
    @Test public void actualFutureAndMissingValues(){
        WeatherSnapshot w=WeatherSnapshot.parse(example(),now);
        assertNotNull(w);
        assertEquals(2,w.hours.size());
        assertEquals(Integer.valueOf(80),w.hours.get(0).chance);
        assertNull(w.hours.get(1).chance);
        assertNull(w.feels);
        assertEquals(2,w.days.size());
        assertTrue(w.rainComplete);
        assertEquals(.2,w.nextHourRain,0.001);
        assertEquals("Exampletown",w.shortTown());
    }
    @Test public void noInventedRain(){
        Map<String,Object> data=example();data.remove("next_hour_rain_intervals");
        WeatherSnapshot w=WeatherSnapshot.parse(data,now);
        assertFalse(w.rainComplete);
        assertNull(w.nextHourRain);
        data.remove("current");assertNull(WeatherSnapshot.parse(data,now));
    }
}
