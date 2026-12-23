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
        // A socket reporting only a lamp code has no output we can trust.
        for (String id : new String[]{"plug", "invalid", "offline", "missing"})
            assertThrows(IllegalArgumentException.class, () -> s.powerBody(id, true));
    }

    @Test public void rejectsAmbiguousIds() {
        Object lamp = device("lamp", "dj", true, true);
        assertThrows(IllegalArgumentException.class, () -> SmartLifeLights.fromDevices(Json.a(lamp, lamp)));
    }

    @Test public void plugsAndMultiSocketsAreListedSeparately() {
        Object single=Json.o("id","kettle","name","Kettle","category","cz","online",true,"status",Json.a(Json.o("code","switch_1","value",false),Json.o("code","countdown_1","value",0)));
        Object strip=Json.o("id","strip","name","TV","category","pc","online",true,"status",Json.a(Json.o("code","switch_1","value",true),Json.o("code","switch_2","value",false)));
        Object lock=Json.o("id","door","name","Front door","category","ms","online",true,"status",Json.a(Json.o("code","switch_1","value",true)));
        SmartLifeLights s=SmartLifeLights.fromDevices(Json.a(single,strip,lock));
        assertEquals(3,s.lights().size());
        LightPort.Light kettle=s.lights().get(0);
        assertTrue(kettle.plug);assertFalse(kettle.on());assertEquals("Kettle",kettle.name);
        assertEquals("TV 1",s.lights().get(1).name);assertEquals("TV 2",s.lights().get(2).name);
        assertEquals("strip",s.device(s.lights().get(2).id));
        assertEquals(Json.o("commands",Json.a(Json.o("code","switch_2","value",true))),Json.parse(s.powerBody(s.lights().get(2).id,true)));
        assertEquals(Json.o("commands",Json.a(Json.o("code","switch_1","value",true))),Json.parse(s.powerBody("kettle",true)));
    }
}
