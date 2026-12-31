package org.echoreborn.display.core.assistant;

import org.echoreborn.display.core.util.Json;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class HouseholdToolsTest {

    private final LiveSessionTest.FakeHousehold home = new LiveSessionTest.FakeHousehold();
    private final HouseholdTools tools = new HouseholdTools(home);

    private Map<String, Object> call(String name, Object... kv) {
        return tools.execute(name, Json.o(kv));
    }

    @Test public void timerLifecycle() {
        assertEquals(true, call("set_timer", "name", "oven", "duration_seconds", 2700L).get("ok"));
        assertEquals(true, call("pause_timer", "name", "oven").get("ok"));
        assertEquals(false, call("pause_timer", "name", "oven").get("ok"));
        assertEquals(true, call("resume_timer").get("ok")); // only one timer: name optional
        assertEquals(true, call("add_time_to_timer", "name", "ov", "seconds", 60L).get("ok"));
        List<Object> ts = Json.arr(call("list_timers").get("timers"));
        assertEquals(2760L, Json.path(ts.get(0), "remaining_seconds"));
        assertEquals(true, call("cancel_timer", "name", "oven").get("ok"));
        assertTrue(home.timers.isEmpty());
    }

    @Test public void ambiguousTimerAsksWhichOne() {
        call("set_timer", "name", "pasta", "duration_seconds", 600L);
        call("set_timer", "name", "rice", "duration_seconds", 900L);
        Map<String, Object> r = call("cancel_timer");
        assertEquals(false, r.get("ok"));
        assertTrue(((String) r.get("error")).contains("which"));
        assertEquals(2, Json.arr(r.get("timers")).size());
    }

    @Test public void shoppingTools() {
        call("add_to_shopping_list", "items", Json.a("leche", "Plátanos", "leche"));
        assertEquals(2, home.shopping.all().size());
        assertEquals(true, call("mark_bought", "item", "platanos").get("ok"));
        Map<String, Object> list = call("get_shopping_list");
        assertEquals(Json.a("Leche"), list.get("to_buy"));
        assertEquals(Json.a("Plátanos"), list.get("bought"));
        assertEquals(true, call("remove_from_shopping_list", "item", "LECHE").get("ok"));
        assertEquals(false, call("remove_from_shopping_list", "item", "caviar").get("ok"));
    }

    @Test public void musicNeedsAnInstalledApp() {
        home.music.installed = false;
        assertEquals(false, call("play_song", "title", "Wonderwall").get("ok"));
        home.music.installed = true;
        assertEquals(true, call("play_song", "title", "Wonderwall", "artist", "Oasis").get("ok"));
        assertEquals(true, call("control_music", "action", "pause").get("ok"));
        assertEquals(false, call("control_music", "action", "dance").get("ok"));
    }

    @Test public void badInputIsAnErrorNotACrash() {
        assertEquals(false, call("set_timer", "duration_seconds", "soon").get("ok"));
        assertEquals(false, call("nonexistent").get("ok"));
        assertEquals(false, tools.execute("set_timer", null).get("ok"));
    }

    /** On the main thread it would freeze the display, so it must count as a lookup. */
    @Test public void newsIsOfferedInBothEditionsAndFetchedOffTheMainThread() {
        assertTrue(tools.isLookup("get_news"));
        Object news = tools.declarations().stream().filter(d -> "get_news".equals(Json.path(d, "name"))).findFirst().get();
        assertEquals(Json.a("uk", "spain"), Json.path(news, "parameters", "properties", "edition", "enum"));
        assertTrue(AssistantPrompt.build(0, java.util.TimeZone.getTimeZone("UTC")).contains("get_news"));
    }

    @Test public void localQuestionsHaveToolsThatRunOffTheMainThread() {
        for (String name : new String[]{"find_places", "search_web"}) {
            assertTrue(tools.isLookup(name));
            assertTrue(tools.declarations().stream().anyMatch(d -> name.equals(Json.path(d, "name"))));
            assertTrue(AssistantPrompt.build(0, java.util.TimeZone.getTimeZone("UTC")).contains(name));
            assertEquals("nothing is set up", false, tools.lookup(name, Json.o("what", "Tesco", "question", "x"), 0).get("ok"));
        }
    }
}
