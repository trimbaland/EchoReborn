package org.echoreborn.display.core;

import org.echoreborn.display.core.home.HaProtocol;
import org.echoreborn.display.core.music.Lrc;
import org.echoreborn.display.core.music.LyricsMatcher;
import org.echoreborn.display.core.music.TrackState;
import org.echoreborn.display.core.music.YouTube;
import org.echoreborn.display.core.settings.Settings;
import org.echoreborn.display.core.shopping.ShoppingList;
import org.echoreborn.display.core.timers.TimerBook;
import org.echoreborn.display.core.util.Json;
import org.echoreborn.display.core.voice.CommandParser;
import org.echoreborn.display.core.weather.WeatherSnapshot;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.*;

/** Speech is misheard, services change their replies and storage can be cut short. None of it may stop the display. */
public class OddInputTest {
    private static final String[] WORDS = ("set a the timer for minutes minute hours hour seconds and half pasta 12 0 -3 1.5 9999999999999999999 twelve veinte pon un temporizador de para y media minutos horas segundos arroz cancel stop pause resume quita cancela "
            + "add to my shopping list añade a la lista leche milk, eggs; remove borra play by pon de música how long left cuánto queda , . ? ! : ' \" 5m 10:30 1h30 🍝").split(" ");

    @Test public void anyWordsInAnyOrder() {
        Random r = new Random(7);
        for (int n = 0; n < 60_000; n++) {
            StringBuilder s = new StringBuilder(); int k = r.nextInt(12);
            for (int i = 0; i < k; i++) s.append(WORDS[r.nextInt(WORDS.length)]).append(r.nextInt(9) == 0 ? "" : " ");
            try { org.echoreborn.display.core.voice.Command c = CommandParser.parse(s.toString()); assertNotNull(c); if (c.type == org.echoreborn.display.core.voice.Command.Type.SET_TIMER) assertTrue(s + " -> " + c.durationMs, c.durationMs > 0); }
            catch (RuntimeException e) { throw new AssertionError("'" + s + "': " + e, e); }
        }
    }

    private static Object spoil(Object v, Random r) {
        if (r.nextInt(12) == 0) return new Object[]{null, "", "x", -1, 1e300, Double.NaN, true, Json.o(), Json.a(), Json.a(1, "2", null)}[r.nextInt(10)];
        if (v instanceof Map) { Map<String, Object> out = Json.o(); for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) if (r.nextInt(15) > 0) out.put((String) e.getKey(), spoil(e.getValue(), r)); return out; }
        if (v instanceof List) { List<Object> out = new ArrayList<>(); for (Object o : (List<?>) v) if (r.nextInt(15) > 0) out.add(spoil(o, r)); return out; }
        return v;
    }
    @Test public void repliesWithMissingOrWrongParts() {
        Random r = new Random(11);
        Object songs = Json.o("items", Json.a(Json.o("id", "aaaaaaaaaaa", "snippet", Json.o("title", "Artist - Song", "channelTitle", "Artist - Topic"), "contentDetails", Json.o("duration", "PT3M4S", "regionRestriction", Json.o("blocked", Json.a("GB"))), "status", Json.o("embeddable", true, "privacyStatus", "public"))));
        Object search = Json.o("items", Json.a(Json.o("id", Json.o("videoId", "aaaaaaaaaaa"), "snippet", Json.o("title", "Chill house"))));
        Object lights = Json.a(Json.o("entity_id", "light.kitchen", "state", "on", "attributes", Json.o("friendly_name", "Kitchen")));
        Object lyrics = Json.a(Json.o("trackName", "Song", "artistName", "Artist", "duration", 184, "syncedLyrics", "[00:01.0]Line", "plainLyrics", "Line"));
        Map<String, Object> weather = Json.o("ok", true, "timezone", "Europe/London", "location", "Guildford", "current", Json.o("temperature_2m", 7.1, "weather_code", 3), "hourly", Json.o("time", Json.a("2026-12-23T15:00"), "temperature_2m", Json.a(7)), "daily", Json.o("time", Json.a("2026-12-24"), "temperature_2m_min", Json.a(1)), "next_hour_rain_intervals", Json.a(Json.o("value", 0)));
        TrackState track = new TrackState("Song", "Artist", "", 184_000, 0, true, false);
        String[] step = {""};
        for (int n = 0; n < 20_000; n++) try {
            step[0] = "songs"; YouTube.songs(spoil(songs, r), Arrays.asList("aaaaaaaaaaa"), "GB");
            step[0] = "ids"; YouTube.videoIds(spoil(search, r)); YouTube.playlists(spoil(search, r), "chill", false);
            step[0] = "reason"; YouTube.reason(spoil(songs, r));
            step[0] = "lights"; HaProtocol.parseLights(Json.write(spoil(lights, r)));
            step[0] = "lyrics"; Object l = spoil(lyrics, r); if (l instanceof List) { LyricsMatcher.choose(track, Json.arr(l)); LyricsMatcher.wordsOnly(track, Json.arr(l)); }
            step[0] = "weather"; Object w = spoil(weather, r); if (w instanceof Map) WeatherSnapshot.parse(Json.obj(w), 1_798_000_000_000L);
        } catch (IllegalArgumentException refused) { /* a refusal is handled by every caller */ }
        catch (RuntimeException e) { throw new AssertionError(step[0] + " round " + n + ": " + e, e); }
    }

    @Test public void storageCutShortOrScrambled() {
        Random r = new Random(5);
        TimerBook t = new TimerBook(); t.start("Pasta", 720_000, 1000); t.start("Rice\tand\nbeans", 60_000, 1000);
        ShoppingList s = new ShoppingList(); s.add("Milk", 1); s.add("Bread \\ butter", 2);
        String[] saved = {t.encode(), s.encode(), new Settings().encode(), "[00:12.30]Words\n[bad]more\n[99:99.99]"};
        for (int n = 0; n < 40_000; n++) {
            StringBuilder x = new StringBuilder(saved[n % 4]);
            for (int k = r.nextInt(4); k >= 0 && x.length() > 0; k--) { int at = r.nextInt(x.length()); if (r.nextBoolean()) x.setLength(at); else x.setCharAt(at, (char) r.nextInt(300)); }
            String text = x.toString();
            try { TimerBook b = TimerBook.decode(text); b.sorted(5000); b.completeDue(5000); ShoppingList.decode(text).ordered(); Settings.decode(text).encode(); Lrc.parse(text).current(5000); }
            catch (RuntimeException e) { throw new AssertionError(Json.write(text) + ": " + e, e); }
        }
    }
}
