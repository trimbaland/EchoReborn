package org.echoreborn.display.core.home;

import org.echoreborn.display.core.util.Json;
import org.junit.Test;
import static org.junit.Assert.*;

public class SmartLifeLightsTest {
    private Object device(String id, String category, boolean online, Object power) {
        return Json.o("id", id, "name", "Test lamp", "category", category, "online", online,
                "status", Json.a(Json.o("code", "switch_led", "value", power)));
    }

    @Test public void restrictsPowerAndWaitsForReadback() {
        SmartLifeLights s = SmartLifeLights.fromDevices(Json.a(
                device("lamp", "dj", true, false), device("strip", "dd", true, true),
                device("plug", "cz", true, true), device("offline", "dj", false, true),
                device("invalid", "dd", true, "false")));
        assertEquals(4, s.lights().size());
        assertTrue(s.lights().get(1).on());
        assertEquals(Json.o("commands", Json.a(Json.o("code", "switch_led", "value", true))),
                Json.parse(s.powerBody("lamp", true)));
        assertFalse(s.lights().get(0).on());
        for (String id : new String[]{"plug", "invalid", "offline", "missing"})
            assertThrows(IllegalArgumentException.class, () -> s.powerBody(id, true));
    }

    @Test public void rejectsAmbiguousIds() {
        Object lamp = device("lamp", "dj", true, true);
        assertThrows(IllegalArgumentException.class, () -> SmartLifeLights.fromDevices(Json.a(lamp, lamp)));
    }
}
