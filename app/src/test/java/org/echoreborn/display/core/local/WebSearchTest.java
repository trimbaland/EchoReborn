package org.echoreborn.display.core.local;

import org.echoreborn.display.core.util.Json;
import org.junit.Test;

import java.io.IOException;
import java.util.Map;

import static org.junit.Assert.*;

public class WebSearchTest {
    private static final String GOOD = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"hmm\",\"thought\":true},{\"text\":\"At 18:10 \"},{\"text\":\"and 20:45.\"}]},\"groundingMetadata\":{\"groundingChunks\":[{\"web\":{\"title\":\"odeon.co.uk\"}},{\"web\":{\"title\":\"odeon.co.uk\"}}]}}]}";
    private int status = 200; private String body = GOOD, sent; private int asked;
    private final WebSearch web = new WebSearch((url, key, b) -> { asked++; sent = b; if (body == null) throw new IOException(); return new WebSearch.Answer(status, body); });
    private Map<String, Object> ask(long now) { return web.ask("When is Dune on?", "key", "Guildford, UK", "Thursday 31 December 2026 12:00", now); }

    @Test public void answersFromPagesAndNamesThem() {
        Map<String, Object> r = ask(0);
        assertEquals("At 18:10 and 20:45.", r.get("answer"));
        assertEquals(Json.a("odeon.co.uk"), r.get("sources"));
        assertNotNull(Json.path(Json.arr(Json.path(Json.parse(sent), "tools")).get(0), "googleSearch"));
        assertTrue(sent.contains("Guildford") && sent.contains("31 December 2026"));
        assertFalse(sent.contains("\"key\""));
    }

    @Test public void aFreeKeyIsExplained() {
        status = 429; body = "";
        assertTrue(String.valueOf(ask(0).get("error")).contains("billing"));
    }

    @Test public void neverPassesOffMemoryOrNoiseAsAnAnswer() {
        for (String odd : new String[]{"", "{}", "[1]", "{\"candidates\":[]}", "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Probably 8.\"}]}}]}", null}) {
            body = odd; assertEquals(String.valueOf(odd), false, ask(0).get("ok"));
        }
        assertEquals(false, web.ask("x", "", "", "", 0).get("ok"));
    }

    @Test public void stopsWellBeforeGoogleCharges() {
        for (int i = 0; i < WebSearch.MOST_A_DAY + 5; i++) ask(0);
        assertEquals(WebSearch.MOST_A_DAY, asked); assertEquals(false, ask(0).get("ok"));
        assertEquals(true, ask(86_400_000L).get("ok"));
    }
}
