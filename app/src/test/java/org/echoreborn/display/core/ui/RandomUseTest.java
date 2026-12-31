package org.echoreborn.display.core.ui;

import org.echoreborn.display.core.assistant.HouseholdTools;
import org.echoreborn.display.core.assistant.LiveSession;
import org.echoreborn.display.core.home.LightPort;
import org.echoreborn.display.core.recipe.Recipe;
import org.echoreborn.display.core.settings.Settings;
import org.echoreborn.display.core.shopping.ShoppingList;
import org.echoreborn.display.core.timers.NamedTimer;
import org.echoreborn.display.core.timers.TimerBook;
import org.echoreborn.display.core.util.Json;
import org.echoreborn.display.core.weather.WeatherSnapshot;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;

import static org.junit.Assert.*;

/**
 * A wall display runs for months, touched by wet hands and small children.
 * Random use must never throw, draw nonsense, cover the video or lose a timer.
 * A failure names its seed, so it can be replayed exactly.
 */
public class RandomUseTest {
    private static final String[] TEXTS = {"", " ", "Pasta", "arroz con leche", "a", "🍝🍝🍝🍝🍝🍝🍝🍝🍝🍝🍝🍝🍝", "\t\n", "0", "-5", "99999999999999", "Llanfairpwllgwyngyllgogerychwyrndrobwllllantysiliogogoch and a very long tail of words that never seems to stop",
            "שלום", "x\u0000y", "|;,\\", "Bread, milk; eggs", "‘quoted’", "%s %d", "<b>bold</b>"};
    private static final String[] SAID = {"set a pasta timer for 12 minutes", "set a timer for 0 minutes", "pon un temporizador de arroz de 18 minutos", "cancel the pasta timer", "cancel everything", "pause pasta", "resume pasta", "add 5 minutes to pasta",
            "how long is left", "stop", "add milk to the list", "añade leche a la lista", "remove milk", "play wonderwall by oasis", "pause the music", "next song", "open recipe", "show weather", "go home", "", "?", "set a timer for 999999 hours", "timer", "add  to the list"};

    static final class Devices implements LightPort {
        List<Light> all = new ArrayList<>(); boolean on = true, busy; String error = "";
        @Override public boolean configured() { return on; }
        @Override public boolean busy() { return busy; }
        @Override public String error() { return error; }
        @Override public List<Light> lights() { return all; }
    }
    static final class Host extends AppUiTest.FakeHost {
        AppUi.PhonePage phone;
        @Override public AppUi.PhonePage phone() { return phone; }
        @Override public void openPhone(String part) { phone = r.nextInt(5) == 0 ? new AppUi.PhonePage("", "", "", "") : new AppUi.PhonePage("http://192.168.1.9:40000/#0123456789AB." + part, "192.168.1.9:40000", "0123-4567-89AB", r.nextBoolean() ? "" : TEXTS[r.nextInt(TEXTS.length)]); }
        @Override public void closePhone() { phone = null; }
        float[] player = new float[4]; WeatherSnapshot weather; String weatherStatus = ""; Random r;
        @Override public void placePlayer(float l, float t, float right, float b) { player = new float[]{l, t, right, b}; }
        @Override public WeatherSnapshot weather() { return weather; }
        @Override public String weatherStatus() { return weatherStatus; }
        @Override public void requestText(String t, String h, String i, AppUi.TextCallback cb) { if (r.nextInt(3) > 0) cb.onText(TEXTS[r.nextInt(TEXTS.length)]); }
    }

    private static WeatherSnapshot weather(Random r, long now) {
        List<Object> times = Json.a(), days = Json.a(), odd = Json.a();
        for (int i = 0; i < r.nextInt(30); i++) { times.add(java.time.Instant.ofEpochMilli(now + (i - 2) * 3600_000L).atZone(java.time.ZoneOffset.UTC).toLocalDateTime().withMinute(0).withSecond(0).withNano(0).toString()); odd.add(r.nextInt(4) == 0 ? null : r.nextInt(5) == 0 ? (Object) "?" : (Object) (r.nextDouble() * 140 - 30)); }
        for (int i = 0; i < r.nextInt(9); i++) days.add(java.time.Instant.ofEpochMilli(now + i * 86400_000L).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString());
        return WeatherSnapshot.parse(Json.o("ok", true, "timezone", "UTC", "location", TEXTS[r.nextInt(TEXTS.length)],
                "current", Json.o("temperature_2m", r.nextDouble() * 60 - 20, "weather_code", r.nextInt(110), "is_day", r.nextInt(2)),
                "hourly", Json.o("time", times, "temperature_2m", odd, "weather_code", odd, "precipitation_probability", odd),
                "daily", Json.o("time", days, "temperature_2m_min", odd, "temperature_2m_max", odd, "weather_code", odd)), now);
    }

    private void use(long seed, int steps) {
        Random r = new Random(seed);
        Host host = new Host(); host.r = r; host.now = 1_798_000_000_000L + r.nextInt(86_400_000);
        TimerBook timers = new TimerBook(); ShoppingList list = new ShoppingList(); Settings settings = new Settings();
        AppUi ui = new AppUi(host, timers, list, settings); ui.setTimeZone(TimeZone.getTimeZone(r.nextBoolean() ? "UTC" : "Europe/Madrid"));
        YouTubeScreensTest.Host unused = new YouTubeScreensTest.Host(); unused.now = host.now;
        YouTubeScreensTest.Music music = new YouTubeScreensTest.Music(unused); int[] opened = {0};
        org.echoreborn.display.core.music.Radio radio = new org.echoreborn.display.core.music.Radio(new org.echoreborn.display.core.music.Radio.Player() {
            @Override public void open(int n, String url) { opened[0] = n; }
            @Override public void volume(int v) { }
            @Override public void close() { }
        }, url -> { if (r.nextInt(3) == 0) throw new java.io.IOException("offline"); List<Object> found = new ArrayList<>(); for (int i = 0; i < r.nextInt(30); i++) found.add(Json.o("name", TEXTS[r.nextInt(TEXTS.length)] + (r.nextBoolean() ? "" : i), "url_resolved", "http://radio.example/" + i, "countrycode", r.nextBoolean() ? "ES" : "GB")); return found; },
                Runnable::run, Runnable::run, () -> host.now, () -> {}, "", x -> {});
        if (r.nextInt(3) > 0) ui.setMusic(new org.echoreborn.display.core.music.WithRadio(music, radio, () -> ui.i18n().spanish));
        YouTubeScreensTest.Voice voice = new YouTubeScreensTest.Voice(); ui.setVoice(voice);
        Devices devices = new Devices(); ui.setLights(devices);
        HouseholdTools tools = new HouseholdTools(ui.household());
        float width = new float[]{960, 853, 1040}[r.nextInt(3)];
        String step = "start";
        try {
            for (int n = 0; n < steps; n++) {
                float x = r.nextFloat() * (width + 40) - 20, y = r.nextFloat() * 520 - 20;
                switch (r.nextInt(28)) {
                    default: step = "tap " + x + "," + y; ui.tap(x, y); break;
                    case 0: step = "drag"; ui.onDown(x, y); for (int i = 0; i < r.nextInt(6); i++) ui.onMove(x + r.nextInt(300) - 150, y - r.nextInt(400) + 150); if (r.nextBoolean()) ui.onUp(x, y - 200); else ui.onCancel(); break;
                    case 1: step = "back"; ui.onBack(); break;
                    case 2: step = "command"; ui.runCommand(SAID[r.nextInt(SAID.length)]); break;
                    case 3: step = "wait"; host.now += r.nextInt(120_000); break;
                    case 4: step = "long wait"; host.now += r.nextInt(3600_000 * 5); break;
                    case 5: step = "clock step"; host.now += (r.nextBoolean() ? 1 : -1) * r.nextInt(7200_000); break;
                    case 6: step = "voice"; voice.state = LiveSession.State.values()[r.nextInt(LiveSession.State.values().length)]; break;
                    case 7: step = "show"; ui.show(AppUi.Screen.values()[r.nextInt(AppUi.Screen.values().length)]); break;
                    case 8: step = "weather"; host.weather = r.nextInt(4) == 0 ? null : weather(r, host.now - r.nextInt(86_400_000)); host.weatherStatus = r.nextBoolean() ? "" : "Weather unavailable"; break;
                    case 9: step = "devices"; devices.on = r.nextInt(5) > 0; devices.busy = r.nextBoolean(); devices.error = r.nextBoolean() ? "" : TEXTS[r.nextInt(TEXTS.length)]; devices.all = new ArrayList<>();
                        for (int i = 0; i < r.nextInt(40); i++) devices.all.add(new LightPort.Light("sl:" + i, TEXTS[r.nextInt(TEXTS.length)], new String[]{"on", "off", "unavailable", "checking"}[r.nextInt(4)], r.nextBoolean(), "Tapo")); break;
                    case 10: step = "song"; unused.now = host.now; music.playSong("Evening Light", "Demo Artist"); if (r.nextBoolean()) music.session.onState(r.nextInt(6) - 1); music.session.onTime(r.nextInt(300), r.nextInt(300)); break;
                    case 11: step = "player"; music.session.onState(r.nextInt(6) - 1); if (r.nextInt(6) == 0) music.session.onError(new int[]{-1, 2, 5, 100, 150}[r.nextInt(5)]); if (r.nextInt(9) == 0) music.session.onPlayerGone(); break;
                    case 12: step = "recipe"; try { ui.importRecipe(Recipe.parse("ECHO RECIPE 1\nTitle: " + TEXTS[r.nextInt(TEXTS.length)] + "\nLanguage: " + (r.nextBoolean() ? "es" : "en") + "\nServes: 3\nIngredients:\n- " + TEXTS[r.nextInt(TEXTS.length)] + "\n- 1 lemon\nSteps:\n1. " + TEXTS[r.nextInt(TEXTS.length)] + "\n2. Stir.")); } catch (IllegalArgumentException invalid) { /* refused, as intended */ } break;
                    case 13: step = "settings"; settings.language = Settings.Language.values()[r.nextInt(3)]; settings.clock = Settings.Clock.values()[r.nextInt(3)]; settings.themeOverride = r.nextInt(5) - 1; settings.blankNight = r.nextBoolean(); break;
                    case 14: step = "tool"; tools.execute(new String[]{"set_timer", "add_time_to_timer", "add_to_shopping_list", "recipe_step", "control_music", "play_song", "set_volume", "cancel_timer"}[r.nextInt(8)],
                            Json.o("name", TEXTS[r.nextInt(TEXTS.length)], "duration_seconds", r.nextInt(4000) - 100, "seconds", r.nextInt(900), "items", r.nextBoolean() ? Json.a(TEXTS[r.nextInt(TEXTS.length)], null, 5) : (Object) "milk", "action", new String[]{"next", "play", "current", "up", ""}[r.nextInt(5)], "title", TEXTS[r.nextInt(TEXTS.length)])); break;
                    case 16: step = "radio"; if (r.nextBoolean()) radio.onPlaying(opened[0]); else radio.onLost(opened[0] - r.nextInt(2)); break;
                    case 17: step = "station"; ui.show(AppUi.Screen.MUSIC); ui.music().playStation(radio.stations().get(r.nextInt(radio.stations().size()))); break;
                    case 18: step = "phone page"; if (r.nextInt(3) == 0) host.phone = null; else ui.showPhone(new String[]{"", "recipe", "playlist", "link"}[r.nextInt(4)]); break;
                    case 19: step = "wake word"; ui.wakeWord(); break;
                    case 20: step = "new tool"; tools.execute(new String[]{"show_recipe", "set_reminder", "play_radio", "open_saved_recipe", "list_timers", "favourite_song", "play_favourites", "save_playlist", "play_saved_playlist", "remove_saved_playlist", "play_music"}[r.nextInt(11)],
                            Json.o("action", r.nextBoolean() ? "add" : "remove", "repeat_days", r.nextBoolean() ? null : Json.a("MON", r.nextBoolean() ? "SAT" : "?"), "every_weeks", r.nextBoolean() ? null : r.nextInt(6),
                                    "query", TEXTS[r.nextInt(TEXTS.length)], "kind", "mix", "title", TEXTS[r.nextInt(TEXTS.length)], "language", "es", "serves", r.nextBoolean() ? "4" : null, "ingredients", many(r), "steps", many(r), "replace", r.nextBoolean(), "text", TEXTS[r.nextInt(TEXTS.length)], "name", TEXTS[r.nextInt(TEXTS.length)], "station", TEXTS[r.nextInt(TEXTS.length)],
                                    "at", java.time.Instant.ofEpochMilli(host.now + r.nextInt(400_000_000) - 3600_000).atZone(java.time.ZoneId.of("UTC")).toLocalDateTime().toString())); break;
                    case 15: step = "timer"; try { timers.start(TEXTS[r.nextInt(TEXTS.length)], 1 + r.nextInt(3600_000), host.now); } catch (IllegalStateException full) { assertTrue(TimerBook.MAX_TIMERS <= timers.all().size()); } break;
                }
                unused.now = host.now;
                step += " then draw " + ui.screen();
                YouTubeScreensTest.BoxPainter p = new YouTubeScreensTest.BoxPainter();
                ui.tick(); ui.draw(p, width, 480);
                assertEquals("unbalanced save", 0, p.stack.size());
                for (YouTubeScreensTest.BoxPainter.Box b : p.boxes) assertTrue("not a number: " + b.what, b.l == b.l && b.t == b.t && b.r == b.r && b.b == b.b);
                assertFalse("something must be drawn", p.boxes.isEmpty());
                assertTrue(ui.nextRedrawDelay() >= 10);
                assertTrue("sleeps past the minute", ui.nextRedrawDelay() <= 60_100);
                if (host.player[2] > host.player[0]) covered(p, host.player, width);
                for (NamedTimer t : timers.all()) assertFalse("an overdue timer went unnoticed", t.state == NamedTimer.State.RUNNING && t.endAtMs <= host.now);
                TimerBook again = TimerBook.decode(timers.encode()); assertEquals(timers.encode(), again.encode());
                assertEquals(settings.encode(), Settings.decode(settings.encode()).encode());
                assertEquals(list.encode(), ShoppingList.decode(list.encode()).encode());
            }
        } catch (Throwable e) { throw new AssertionError("seed " + seed + ", " + step + ": " + e, e); }
    }
    private static List<Object> many(Random r) { List<Object> out = new ArrayList<>(); for (int i = 0; i < r.nextInt(45); i++) out.add(TEXTS[r.nextInt(TEXTS.length)] + (r.nextBoolean() ? " for 20 minutes" : "")); return out; }
    private static void covered(YouTubeScreensTest.BoxPainter p, float[] v, float width) {
        assertTrue("player too small", v[2] - v[0] >= 200 && v[3] - v[1] >= 200);
        assertTrue("player off the screen", v[0] >= 0 && v[1] >= 0 && v[2] <= width && v[3] <= 480);
        for (YouTubeScreensTest.BoxPainter.Box x : p.boxes) {
            if (x.l <= 0 && x.r >= width || x.what.equals("rect") && x.color == 0xff000000) continue;
            assertFalse("'" + x.what + "' covers the player at " + x.l + "," + x.t + "," + x.r + "," + x.b, x.l < v[2] - 1 && x.r > v[0] + 1 && x.t < v[3] - 1 && x.b > v[1] + 1);
        }
    }

    @Test public void randomUseNeverBreaksTheDisplay() {
        StringBuilder all = new StringBuilder(); Throwable first = null;
        for (long seed = 1; seed <= Integer.getInteger("seeds", 60); seed++) try { use(seed, 1500); } catch (AssertionError e) { all.append('\n').append(e.getMessage()); if (first == null) first = e; }
        if (first != null) throw new AssertionError(all.toString(), first);
    }
}
