package org.echoreborn.display.core.home;
import org.junit.Test;
import static org.junit.Assert.*;
public class HaProtocolTest {
    @Test public void filtersOnlyLightEntitiesAndPreservesUnknown() {
        String json="[{\"entity_id\":\"lock.front\",\"state\":\"locked\"},{\"entity_id\":\"light.kitchen\",\"state\":\"on\",\"attributes\":{\"friendly_name\":\"Kitchen\"}},{\"entity_id\":\"light.hall\",\"state\":\"unavailable\"}]";
        java.util.List<LightPort.Light> ls=HaProtocol.parseLights(json);
        assertEquals(2,ls.size());assertFalse(ls.get(0).available());assertTrue(ls.get(1).on());
        assertEquals("{\"entity_id\":\"light.kitchen\"}",HaProtocol.body("light.kitchen"));
    }
    @Test public void voiceOnlyMatchesUniqueNamedLight(){
        java.util.List<LightPort.Light> ls=java.util.Arrays.asList(new LightPort.Light("light.cocina","Cocína","on"),new LightPort.Light("light.hall","Hall","off"));
        assertEquals("light.cocina",HaProtocol.match(ls,"COCINA").id);
        assertNull(HaProtocol.match(ls,"all"));
        assertNull(HaProtocol.match(ls,"hallway"));
        assertNull(HaProtocol.match(java.util.Arrays.asList(new LightPort.Light("light.a","Kitchen","on"),new LightPort.Light("light.b","Kitchen","off")),"kitchen"));
    }
    @Test(expected=IllegalArgumentException.class) public void neverControlsNonLight() { HaProtocol.body("lock.front"); }
    @Test public void localAndHttpsAddresses() {
        assertEquals("http://192.168.1.2:8123",HaProtocol.validateBase("http://192.168.1.2:8123/"));
        assertEquals("https://example.com",HaProtocol.validateBase("https://example.com"));
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsPublicCleartext() { HaProtocol.validateBase("http://example.com"); }
    @Test(expected=IllegalArgumentException.class) public void rejectsEmbeddedCredentials() { HaProtocol.validateBase("https://u:p@example.com"); }
}
