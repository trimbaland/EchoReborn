package org.echoreborn.display.core.local;

import org.echoreborn.display.core.util.Json;
import org.junit.Test;

import java.io.IOException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class NearbyTest {
    private static final long NOW = java.time.Instant.parse("2026-12-31T12:00:00Z").toEpochMilli();
    private static final double[] TOWN = {51.5, -0.1};
    private final List<String> asked = new ArrayList<>();
    private String shops = "[" + place("Far Shop", 51.52, "Mo-Su 09:00-17:00") + "," + place("Near Shop", 51.501, "Mo-Sa 08:00-22:00; PH off") + "," + place("No Hours", 51.51, "") + "]";
    private String street = "[" + place("High Street", 51.5005, "") + "]", walks = "{\"durations\":[[0,95.0,700,1500.4]],\"distances\":[[0,120.2,900,1900]]}";
    private long paused;

    private static String place(String name, double lat, String hours) {
        return "{\"name\":\"" + name + "\",\"lat\":\"" + lat + "\",\"lon\":\"-0.1\",\"type\":\"shop\",\"display_name\":\"" + name + ", 4, Mill Lane, Old Town, Somewhere, AB1 2CD, UK\",\"extratags\":" + (hours.isEmpty() ? "null" : "{\"opening_hours\":\"" + hours + "\"}") + "}";
    }
    private final Nearby near = new Nearby(url -> {
        asked.add(url);
        String answer = url.contains("/table/") ? walks : url.contains("High+Street") ? street : shops;
        if (answer == null) throw new IOException();
        return Json.parse(answer);
    }, ms -> paused += ms);
    private Map<String, Object> find(String street) { return near.find("shop", "", street, "Guildford, UK", TOWN, ZoneId.of("Europe/London"), NOW); }

    @Test public void nearestFirstWithHoursAndTheWalkFromHome() {
        Map<String, Object> r = find("High Street");
        List<Object> p = Json.arr(r.get("places"));
        assertEquals("Near Shop", Json.path(p.get(0), "name"));
        assertEquals("4, Mill Lane, Old Town", Json.path(p.get(0), "address"));
        assertEquals("Mo-Sa 08:00-22:00; PH off", Json.path(p.get(0), "usual_opening_hours"));
        assertEquals(2L, Json.path(p.get(0), "walk_minutes")); assertEquals(25L, Json.path(p.get(2), "walk_minutes"));
        assertEquals("not known", Json.path(p.get(1), "usual_opening_hours"));
        assertEquals("home", r.get("walk_starts_from"));
        assertTrue(String.valueOf(r.get("local_time_now")).startsWith("Thursday 31 December 2026 12:00"));
        assertTrue("the walk starts at the street", asked.get(2).contains("/foot/-0.10000,51.50050;"));
        assertTrue("one request a second at most", paused >= 1000);
        find("High Street"); assertEquals("the street is looked up once", 5, asked.size());
    }

    @Test public void withoutAStreetItSaysWhereTheWalkStarts() {
        assertTrue(String.valueOf(find("").get("walk_starts_from")).startsWith("the middle of Guildford"));
        street = "[]";
        assertTrue(String.valueOf(find("High Street").get("walk_starts_from")).contains("was not found"));
        street = "[" + place("High Street", 53.4, "") + "]"; // another town's
        assertTrue(String.valueOf(find("High Street").get("walk_starts_from")).contains("was not found"));
    }

    @Test public void placesAreStillGivenWithoutWalkingTimes() {
        walks = null;
        Object first = Json.arr(find("").get("places")).get(0);
        assertNull(Json.path(first, "walk_minutes")); assertEquals(2L, Json.path(first, "rough_walk_minutes"));
        walks = "{\"durations\":[[0]]}"; assertEquals(true, find("").get("ok"));
    }

    @Test public void aShopMappedTwiceIsGivenOnceWithItsHours() {
        shops = "[" + place("Tesco", 51.51, "") + "," + place("Tesco", 51.5105, "Mo-Su 07:00-23:00") + "," + place("Tesco", 51.53, "") + "]";
        List<Object> p = Json.arr(find("").get("places"));
        assertEquals(2, p.size()); assertEquals("Mo-Su 07:00-23:00", Json.path(p.get(0), "usual_opening_hours"));
    }

    @Test public void aShopInAnotherTownIsLookedForThere() {
        shops = "[" + place("Savers", 51.14, "") + "," + place("Bottle bank", 51.14, "").replace("\"shop\"", "\"recycling\"") + "," + place("Savers", 51.1401, "Mo-Su 06:00-23:00").replace("\"shop\"", "\"fuel\"") + "]";
        Map<String, Object> r = near.find("Savers", "Cranleigh", "", "Guildford, UK", TOWN, ZoneId.of("Europe/London"), NOW);
        assertTrue(asked.get(0).endsWith("q=Savers%2C+Cranleigh")); assertFalse(asked.get(0).contains("bounded"));
        List<Object> p = Json.arr(r.get("places"));
        assertEquals("the petrol station has hours of its own", 2, p.size());
        assertEquals("not known", Json.path(p.get(p.get(0).toString().contains("fuel") ? 1 : 0), "usual_opening_hours"));
        assertEquals(40L, Json.path(p.get(0), "kilometres_away")); assertNull(Json.path(p.get(0), "walk_minutes"));
        near.find("Savers", "guildford", "", "Guildford, UK", TOWN, ZoneId.of("Europe/London"), NOW);
        assertTrue("home by name is still home", asked.get(asked.size() - 1).contains("bounded") || asked.get(asked.size() - 2).contains("bounded"));
    }

    @Test public void nothingFoundOrNoAnswerIsAnErrorNotAGuess() {
        shops = "[]"; assertEquals(false, find("").get("ok"));
        assertEquals("looked further away as well", 2, asked.size());
        shops = null; assertEquals(false, find("").get("ok"));
        shops = "{\"error\":\"busy\"}"; assertEquals(false, find("").get("ok"));
        shops = "[{\"lat\":\"x\"},{},3]"; assertEquals(false, find("").get("ok"));
        assertEquals(false, near.find(" ", "", "", "X", TOWN, ZoneId.of("UTC"), NOW).get("ok"));
    }
}
