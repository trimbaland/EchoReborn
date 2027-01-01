package org.echoreborn.display.core.news;

import org.echoreborn.display.core.util.Json;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class HeadlinesTest {
    private static final long NOW = java.time.Instant.parse("2026-12-30T12:00:00Z").toEpochMilli();

    private static String item(String title, String description, String date) {
        return "<item><title>" + title + "</title><description>" + description + "</description><pubDate>" + date + "</pubDate></item>";
    }
    private static String feed(String... items) { return "<?xml version=\"1.0\"?><rss><channel><title>Outlet</title>" + String.join("", items) + "</channel></rss>"; }
    private static final String TODAY = "Wed, 30 Dec 2026 09:30:00 GMT";

    @Test public void readsPlainWordsInTheNewsroomsOrder() {
        List<Object> s = Headlines.parse(feed(
                item("<![CDATA[Rates cut to 3% & more]]>", "<![CDATA[The Bank's decision]]>", TODAY),
                item("Storm &amp; floods", "&lt;p&gt;Trains &lt;b&gt;stopped&lt;/b&gt;&lt;/p&gt; &#8216;all day&#8217; &lt;a href=&quot;x&quot;&gt;Leer&lt;/a&gt;", "Wed, 30 Dec 2026 12:50:00 +0100")), NOW);
        assertEquals(2, s.size());
        assertEquals("Rates cut to 3% & more", Json.path(s.get(0), "headline"));
        assertEquals("The Bank's decision", Json.path(s.get(0), "summary"));
        assertEquals(2L, Json.path(s.get(0), "hours_ago"));
        assertEquals("Storm & floods", Json.path(s.get(1), "headline"));
        assertEquals("Trains stopped ‘all day’", Json.path(s.get(1), "summary"));
        assertEquals(0L, Json.path(s.get(1), "hours_ago"));
    }

    @Test public void leavesOutOldRepeatedAndHalfReceivedStories() {
        String xml = feed(item("Old feature", "", "Mon, 21 Dec 2026 09:00:00 GMT"), item("New", "", TODAY), item("New", "", TODAY), item("No date", "", ""));
        List<Object> s = Headlines.parse(xml.replace("</channel></rss>", "<item><title>Cut off</title><descr"), NOW);
        assertEquals(2, s.size());
        assertEquals("New", Json.path(s.get(0), "headline"));
        assertEquals("No date", Json.path(s.get(1), "headline"));
    }

    @Test public void oddFeedsNeverThrow() {
        for (String odd : new String[]{"", "<html>Sorry</html>", "<item>", "<item></item>", "<item><title>&#9999999; &#x; &zzz;</title></item>"}) Headlines.parse(odd, NOW);
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 100; i++) many.append(item("Story " + i, "word ".repeat(200), TODAY));
        List<Object> s = Headlines.parse(many.toString(), NOW);
        assertEquals(Headlines.PER_SOURCE, s.size());
        assertTrue(((String) Json.path(s.get(0), "summary")).length() <= 281);
    }

    @Test public void eachEditionReadsItsOwnCountryAndIsKeptBriefly() {
        AtomicInteger asked = new AtomicInteger();
        Headlines news = new Headlines(url -> { asked.incrementAndGet(); return feed(item(url.contains("elpais") || url.contains("elmundo") ? "España" : "Britain", "", TODAY)); });
        Map<String, Object> es = news.top("spain", NOW), uk = news.top("uk", NOW);
        assertEquals("España", Json.path(Json.arr(Json.path(Json.arr(es.get("front_pages")).get(1), "stories")).get(0), "headline"));
        assertEquals("Britain", Json.path(Json.arr(Json.path(Json.arr(uk.get("front_pages")).get(0), "stories")).get(0), "headline"));
        assertEquals(4, asked.get());
        news.top("spain", NOW + 60_000); assertEquals(4, asked.get());
        news.top("spain", NOW + 6 * 60_000); assertEquals(6, asked.get());
    }

    @Test public void oneNewsroomIsEnoughAndNoneSaysSo() {
        AtomicInteger asked = new AtomicInteger();
        Headlines half = new Headlines(url -> { asked.incrementAndGet(); if (url.contains("bbci")) throw new IOException(); return feed(item("A", "", TODAY)); });
        assertEquals(1, Json.arr(half.top("uk", NOW).get("front_pages")).size());
        half.top("uk", NOW); assertEquals("half an answer is not kept", 4, asked.get());
        assertEquals(false, new Headlines(url -> { throw new IOException(); }).top("uk", NOW).get("ok"));
        assertEquals(false, new Headlines(url -> "<html>").top("spain", NOW).get("ok"));
    }

    @Test public void accentsSurviveEitherEncoding() {
        assertTrue(Headlines.decode("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>año".getBytes(StandardCharsets.ISO_8859_1)).endsWith("año"));
        assertTrue(Headlines.decode("<?xml version=\"1.0\"?>año".getBytes(StandardCharsets.UTF_8)).endsWith("año"));
    }
}
