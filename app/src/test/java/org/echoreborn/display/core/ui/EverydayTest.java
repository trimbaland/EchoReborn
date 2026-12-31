package org.echoreborn.display.core.ui;

import org.echoreborn.display.core.assistant.HouseholdTools;
import org.echoreborn.display.core.home.LightPort;
import org.echoreborn.display.core.music.*;
import org.echoreborn.display.core.recipe.*;
import org.echoreborn.display.core.settings.Settings;
import org.echoreborn.display.core.shopping.ShoppingList;
import org.echoreborn.display.core.timers.*;
import org.echoreborn.display.core.util.Json;
import org.echoreborn.display.core.weather.WeatherSnapshot;
import org.junit.Before;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** The 0.7 changes as someone in the kitchen meets them: by touch, by voice and with nobody touching anything. */
public class EverydayTest {
    private static final long DAY = 24 * 3600_000L;
    private AppUiTest.FakeHost host;
    private AppUi ui;
    private AppUiTest.RecordingPainter p;
    private final List<String> player = new ArrayList<>();
    private final List<String> asked = new ArrayList<>();
    private Object directory = Json.a();
    private boolean offline;
    private Radio radio;
    private String saved = "";
    private final TimeZone madrid = TimeZone.getTimeZone("Europe/Madrid");

    @Before public void setUp() {
        host = new AppUiTest.FakeHost();
        host.now = java.time.LocalDateTime.of(2026, 12, 18, 13, 5).atZone(madrid.toZoneId()).toInstant().toEpochMilli();
        fresh();
    }
    private void fresh() {
        ui = new AppUi(host, new TimerBook(), new ShoppingList(), new Settings()); ui.settings.welcomed = true;
        ui.setTimeZone(madrid);
        radio = new Radio(new Radio.Player() {
            @Override public void open(int n, String url) { player.add("open " + n + " " + url); }
            @Override public void volume(int v) { player.add("volume " + v); }
            @Override public void close() { player.add("close"); }
        }, url -> { asked.add(url); if (offline) throw new java.io.IOException(); return url.contains("/servers") ? Json.a(Json.o("name", "xx1.api.radio-browser.info"), Json.o("name", "evil.example")) : directory; },
                Runnable::run, Runnable::run, () -> host.now, () -> {}, saved, x -> saved = x);
        ui.setMusic(new WithRadio(MusicPort.NONE, radio, () -> false));
        draw();
    }
    private void draw() { p = new AppUiTest.RecordingPainter(); ui.tick(); ui.draw(p, 960, 480); }
    private String said() { return String.join(" | ", p.texts); }
    private void tap(String label) {
        draw(); int i = p.texts.indexOf(label);
        assertTrue("no '" + label + "' in " + said(), i >= 0);
        ui.tap(p.textPos.get(i)[0] + 1, p.textPos.get(i)[1] - 5); draw();
    }
    private void sees(String s) { assertTrue("no '" + s + "' in " + said(), said().contains(s)); }
    private void sleep(long ms) { host.now += ms; draw(); }
    private Map<String, Object> call(String tool, Object... args) { Map<String, Object> r = new HouseholdTools(ui.household()).execute(tool, Json.o(args)); draw(); return r; }
    private static Object station(String name, String country, String url, int clicks, Object... more) {
        Map<String, Object> m = Json.o("stationuuid", "id-" + name, "name", name, "countrycode", country, "url_resolved", url, "codec", "MP3", "lastcheckok", 1, "clickcount", clicks);
        for (int i = 0; i < more.length; i += 2) m.put((String) more[i], more[i + 1]);
        return m;
    }
    private int number() { for (int i = player.size() - 1; i >= 0; i--) if (player.get(i).startsWith("open")) return Integer.parseInt(player.get(i).split(" ")[1]); throw new AssertionError("nothing opened"); }
    private String last() { return player.get(player.size() - 1); }

    // ------------------------------------------------------------ radio

    @Test public void radioByVoiceFindsTheRightStation() {
        directory = Json.a(station("BBC Radio 2 Extra Fans", "US", "http://a/1", 9000), station("BBC Radio 2", "GB", "http://a/2", 500), station("BBC Radio 20", "GB", "http://a/3", 99999));
        assertEquals(true, call("play_radio", "station", "bbc radio 2").get("ok"));
        assertEquals("open " + number() + " http://a/2", last());
        assertTrue("only servers in the directory's own domain", asked.stream().noneMatch(u -> u.contains("evil")));
        assertTrue(asked.get(1).startsWith("https://xx1.api.radio-browser.info/json/stations/search?name=BBC%20Radio%202&countrycode=GB&"));
        ui.show(AppUi.Screen.HOME); draw(); sees("BBC Radio 2"); sees("Live radio");
        ui.show(AppUi.Screen.MUSIC); draw(); sees("Connecting…");
        radio.onPlaying(number()); draw(); sees("Live"); assertEquals("volume 100", last());
        assertEquals(true, call("control_music", "action", "pause").get("ok"));
        assertEquals("close", last()); sees("Paused");
        assertEquals(true, call("control_music", "action", "play").get("ok"));
        assertTrue(last().startsWith("open"));
    }
    @Test public void nothingUnaskedForStarts() {
        directory = Json.a(station("Radio Other", "GB", "http://a/1", 10));
        ui.show(AppUi.Screen.MUSIC); tap("Radio");
        host.nextText = "Radio Purple Monkey"; tap("Search");
        sees("Results for “Radio Purple Monkey”"); sees("Radio Other");
        call("play_radio", "station", "Radio Purple Monkey");
        assertTrue(player.stream().noneMatch(x -> x.startsWith("open"))); sees("Couldn't find “Radio Purple Monkey”");
        tap("Clear"); sees("LOS40");
        offline = true; tap("LOS40"); sees("Can't reach the station directory");
        assertEquals("tries more than one server", true, asked.stream().filter(u -> u.contains("LOS40")).count() >= 2);
    }
    @Test public void aDeadAddressGivesWayToAnotherForTheSameStation() {
        directory = Json.a(station("heart", "GB", "http://dead/1", 900), station("Heart", "GB", "http://dead/2", 800), station("HEART", "US", "http://other/1", 700), station("Heart", "GB", "http://good/1", 10), station("Heart 80s", "GB", "http://wrong/1", 9999));
        call("play_radio", "station", "Heart"); assertTrue(last().endsWith("dead/1")); assertEquals("the name on the button, not the directory's", "Heart", radio.station().name);
        radio.onLost(number()); draw(); assertTrue(last().endsWith("dead/2")); radio.onLost(number()); draw(); assertTrue(last().endsWith("good/1")); radio.onPlaying(number());
        radio.onLost(number()); sleep(600); assertTrue("once heard, it is worth waiting for", last().endsWith("good/1"));
        offline = true; fresh(); radio.play(radio.stations().get(0)); assertTrue("and the good address is what is remembered", last().endsWith("good/1"));
    }
    private static String first(String asked, Object... entries) {
        List<Object> all = new ArrayList<>(); for (Object o : entries) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o; m.put("url_resolved", "http://x/" + m.get("url_resolved")); all.add(m); }
        return Radio.rank(Radio.parse(all), asked, false).get(0).url.substring(9);
    }
    /** Real entries from the directory, December 2026, where the closest name is somebody else's station. */
    @Test public void theFamiliarStationBeatsANamesakeAbroad() {
        directory = Json.a(station("Radio 3", "LT", "http://lt/1", 10), station("radio 3 | rbb", "DE", "http://de/1", 23), station("RNE Radio 3", "ES", "http://es/1", 120), station("BBC Radio 3", "GB", "http://gb/1", 400));
        radio.setSpainFirst(true); call("play_radio", "station", "Radio 3"); assertTrue(asked.get(asked.size() - 1).contains("name=Radio%203&countrycode=ES")); assertTrue(last(), last().endsWith("es/1")); assertEquals("Radio 3", radio.station().name);
        fresh(); saved = ""; fresh(); radio.setSpainFirst(false); call("play_radio", "station", "Radio 3"); assertTrue(last(), last().endsWith("gb/1"));
        call("play_radio", "station", "Radio 6"); assertTrue(asked.stream().anyMatch(u -> u.contains("BBC%20Radio%206%20Music&countrycode=GB")));
        directory = Json.a(station("Smooth Radio", "UG", "http://ug/1", 8), station("Smooth Radio (London, UK) 48k aac+", "GB", "http://gb/2", 145), station("Smooth Radio UK", "", "http://uk/1", 15), station("Smooth Radio Canada", "CA", "http://ca/1", 0));
        assertEquals("http://uk/1", Radio.rank(Radio.parse(directory), "Smooth Radio", false).get(0).url);
        assertEquals("rne1", first("Radio Nacional", station("Radio Nacional de España - Radio 5 Todo noticias", "ES", "rne5", 517), station("RNE Radio Nacional", "ES", "rne1", 614), station("Radio Nacional Canarias", "ES", "can", 7)));
        assertEquals("madrid", first("Onda Cero", station("Onda Cero Malaga", "ES", "malaga", 188), station("Onda Cero Madrid", "ES", "madrid", 115), station("Onda Cero Sevilla", "ES", "sevilla", 66)));
        assertEquals("madrid", first("COPE", station("COPE + Sevilla", "ES", "plus", 426), station("Cope Madrid FM", "ES", "madrid", 728), station("COPE Málaga", "ES", "malaga", 114)));
        assertEquals("uk", first("Heart", station("Heart", "GB", "lancs", 206), station("Heart 80s", "GB", "80s", 1162), station("Heart Xmas", "GB", "xmas", 397), station("Heart London 106.2 [AAC]", "GB", "london", 152), station("Heart UK", "GB", "uk", 107)));
        assertEquals("rock", first("Rock FM", station("ROCK FM Classic Rock", "US", "us", 558), station("Rock FM", "ES", "rock", 183), station("Rock FM 96.9", "GR", "gr", 62)));
        directory = Json.a(station("Radio Paradise", "US", "http://us/1", 4000), station("Radio Paradise Ibiza", "ES", "http://es/2", 12));
        call("play_radio", "station", "Radio Paradise"); assertTrue("a famous one abroad still wins", last().endsWith("us/1"));
        directory = Json.a(station("Kiss Fm Ro", "RO", "http://ro/1", 231), station("Kiss FM España", "ES", "http://es/3", 252), station("KISS FM", "ES", "http://es/4", 77), station("Kiss FM Ukrainian", "UA", "http://ua/1", 208));
        host.nextText = "Kiss"; ui.show(AppUi.Screen.MUSIC); tap("Search"); assertEquals("ES", radio.results().get(0).country); sees("| RO"); 
    }
    @Test public void otherSpellingsAreTried() {
        directory = Json.a(); radio.setSpainFirst(true); radio.play(radio.stations().get(6)); // Rock FM
        assertTrue(asked.stream().anyMatch(u -> u.contains("name=Rock%20FM&"))); assertTrue(asked.stream().anyMatch(u -> u.contains("name=Rock&") || u.contains("name=RockFM&")));
        directory = Json.a(station("RockFM", "ES", "http://r/1", 90), station("Rock FM Suomi", "FI", "http://f/1", 9000)); call("play_radio", "station", "rock fm"); assertTrue(last().endsWith("r/1")); assertEquals("Rock FM", radio.station().name);
    }
    @Test public void aRegionalVersionWillDoButNotADifferentStation() {
        directory = Json.a(station("Heart North Lancs", "GB", "http://dead/1", 900), station("Heart 80s", "GB", "http://wrong/1", 800), station("Heart London", "GB", "http://good/1", 10), station("Heart", "GB", "http://dead/0", 206));
        call("play_radio", "station", "Heart"); assertTrue(last().endsWith("dead/0")); sleep(10_100); assertTrue("does not wait long with others to try", last().endsWith("dead/1")); radio.onLost(number()); draw();
        assertTrue(last().endsWith("good/1")); assertEquals("under its own name", "Heart London", radio.station().name); assertEquals(1, radio.stations().stream().filter(x -> x.name.startsWith("Heart ")).count());
    }
    @Test public void anAlarmDoesNotLoseASearch() {
        directory = Json.a(station("Kiss FM", "ES", "http://k/1", 5)); call("play_radio", "station", "Kiss FM"); radio.onPlaying(number());
        List<Runnable> later = new ArrayList<>(); boolean[] slow = {false};
        Radio r = new Radio(new Radio.Player() { public void open(int n, String u) { } public void volume(int v) { } public void close() { } }, u -> directory, x -> { if (slow[0]) later.add(x); else x.run(); }, Runnable::run, () -> host.now, () -> {}, "", x -> {});
        r.play("Kiss FM"); slow[0] = true; r.search("Kiss"); r.hold("alarm", true); r.hold("alarm", false); later.forEach(Runnable::run); assertEquals(1, r.results().size());
    }
    @Test public void unusableEntriesAreDropped() {
        List<Radio.Station> s = Radio.parse(Json.a(station("Good", "ES", "https://a/x", 1), station("Bad codec", "ES", "https://a/y", 1, "codec", "FLV"), station("Down", "ES", "https://a/z", 1, "lastcheckok", 0),
                station("Odd address", "ES", "javascript:alert(1)", 1), station("", "ES", "https://a/q", 1), station("  Spaced \n name ", "ES", "https://a/w", 1, "codec", "AAC+"), "junk", null));
        assertEquals(2, s.size()); assertEquals("Spaced name", s.get(1).name);
        assertEquals(0, Radio.parse(null).size()); assertEquals(0, Radio.parse(Json.o("a", 1)).size());
    }
    @Test public void favouritesComeFirstAndSurviveARestart() {
        directory = Json.a(station("Los 40", "MX", "http://m/1", 99999), station("LOS40", "ES", "http://e/1", 50));
        radio.setSpainFirst(true); ui.show(AppUi.Screen.MUSIC); tap("Radio"); tap("LOS40");
        assertTrue(asked.get(asked.size() - 1).contains("countrycode=ES")); assertTrue(last().endsWith("http://e/1"));
        directory = Json.a(station("Classic FM", "GB", "http://c/1", 50));
        call("play_radio", "station", "Classic FM"); assertTrue(last().endsWith("http://c/1"));
        ((WithRadio) uiMusic()).next(); assertTrue("back to the other one", last().endsWith("http://e/1"));
        offline = true; fresh();
        assertEquals("Classic FM", radio.stations().get(0).name); assertEquals("twelve Spanish and six British", 18, radio.stations().size());
        call("play_radio", "station", "los 40"); assertTrue("a known station needs no directory", last().endsWith("http://e/1"));
        assertEquals(true, call("play_radio", "station", "").get("ok"));
    }
    private MusicPort uiMusic() { return ui.music(); }
    @Test public void aDroppedStationComesBackByItself() {
        directory = Json.a(station("Kiss FM", "ES", "http://k/1", 5)); call("play_radio", "station", "Kiss FM"); radio.onPlaying(number());
        int first = number(); radio.onLost(first);
        assertEquals("close", last()); radio.onLost(first); // a late second report changes nothing
        assertTrue(ui.nextRedrawDelay() <= 520); sleep(600); assertEquals(first + 2, number());
        radio.onLost(number()); sleep(3100); radio.onLost(number()); draw(); ui.show(AppUi.Screen.MUSIC); draw(); sees("No sound. Trying again…");
        sleep(10_100); radio.onPlaying(number()); draw(); sees("Live");
        // Connecting for ever counts as a failure too.
        radio.onLost(number()); sleep(600); int n = number(); sleep(Radio.CONNECT_TIMEOUT + 100); assertEquals("close", last()); sleep(3100); assertTrue(number() > n);
        // Off for a long time: give up rather than start up in an empty house.
        for (int i = 0; i < 60; i++) { radio.onLost(number()); sleep(61_000); }
        assertFalse(radio.on()); ui.show(AppUi.Screen.MUSIC); draw(); sees("This station isn't answering"); int quiet = player.size(); sleep(DAY); assertEquals(quiet, player.size());
        }
    @Test public void alarmsAndPepeAreHeardOverTheRadio() {
        directory = Json.a(station("Kiss FM", "ES", "http://k/1", 5)); call("play_radio", "station", "Kiss FM"); radio.onPlaying(number());
        AppUiTest.FakeVoice v = new AppUiTest.FakeVoice(); ui.setVoice(v);
        v.state = org.echoreborn.display.core.assistant.LiveSession.State.LISTENING; draw(); assertEquals("volume 15", last());
        v.state = org.echoreborn.display.core.assistant.LiveSession.State.OFF; draw(); assertEquals("volume 100", last());
        ui.timers.start("Eggs", 60_000, host.now); sleep(60_500); assertEquals("close", last()); assertTrue(radio.on());
        sleep(2000); ui.tap(480, 60); draw(); assertTrue("carries on after the alarm", last().startsWith("open"));
    }
    @Test public void oneKindOfMusicAtATime() {
        List<String> tube = new ArrayList<>();
        YouTubeSession y = new YouTubeSession(new YouTubeSession.Player() {
            public void load(String id, double at) { tube.add("load"); } public void play() { tube.add("play"); } public void pause() { tube.add("pause"); } public void volume(int v) { } public void close() { tube.add("close"); }
        }, u -> null, Runnable::run, Runnable::run, () -> host.now, () -> {}, "", x -> {});
        ui.setMusic(new WithRadio(new MusicPort() {
            public YouTubeSession youtube() { return y; } public boolean available() { return true; } public String appName() { return "YouTube"; } public boolean playSong(String t, String a) { return true; }
            public void play() { y.play(); } public void pause() { y.pause(); } public void next() { } public void previous() { } public String lastRequest() { return ""; } public TrackState track() { return y.track(); }
        }, radio, () -> false));
        ui.show(AppUi.Screen.MUSIC); draw(); sees("Live radio"); sees("Any song");
        directory = Json.a(station("Heart", "GB", "http://h/1", 5));
        YouTube.Song song = new YouTube.Song("aaaaaaaaaaa", "Song", "Artist", "Song", "Artist", 200_000, true);
        y.playItem(song); y.onState(1); draw(); assertEquals("Song", ui.music().track().title);
        call("play_radio", "station", "Heart"); assertEquals("the video gives its memory back", "close", tube.get(tube.size() - 1)); assertFalse(y.alive());
        assertEquals("Heart", ui.music().track().title);
        y.playItem(song); draw(); assertFalse("a song replaces the radio", radio.active()); assertEquals("close", last());
    }

    // ------------------------------------------------------------ alarms and reminders

    @Test public void anywhereStopsAnAlarmButNotAFingerAlreadyOnItsWay() {
        ui.timers.start("Pasta", 60_000, host.now); sleep(60_100); sees("Pasta"); sees("Tap anywhere to stop");
        ui.tap(30, 30); draw(); assertTrue("too soon to be meant", ui.timers.anyRinging());
        sleep(2000); ui.tap(30, 30); draw(); assertFalse(ui.timers.anyRinging());
    }
    @Test public void heyPepeStopsAnAlarmAndLeavesATrace() {
        AppUiTest.FakeVoice v = new AppUiTest.FakeVoice(); ui.setVoice(v); host.wakeOn = true;
        ui.timers.start("Pasta", 60_000, host.now); sleep(5 * 60_000 + 60_000); sees("Time's up  ·  5 min ago"); sees("say “Hey Pepe” to stop");
        ui.wakeWord(); assertTrue("always heard first", ui.timers.anyRinging()); sleep(3000);
        ui.wakeWord(); draw(); assertFalse(ui.timers.anyRinging()); assertEquals("stops, and starts no conversation", 0, v.starts);
        sees("Pasta · stopped"); sleep(20_000); sees("Pasta · stopped"); ui.show(AppUi.Screen.MUSIC); draw(); assertFalse("not over other screens' buttons", said().contains("stopped"));
        ui.show(AppUi.Screen.HOME); draw(); sees("Pasta · stopped"); sleep(61_000); assertFalse(said().contains("stopped"));
        ui.wakeWord(); assertEquals(1, v.starts);
    }
    @Test public void moreTimeFromTheAlarm() {
        ui.timers.start("Oven", 60_000, host.now); sleep(60_100); tap("+5 min");
        assertFalse(ui.timers.anyRinging()); assertEquals(300, ui.timers.all().get(0).remainingSeconds(host.now));
    }
    @Test public void remindersByVoice() {
        Map<String, Object> r = call("set_reminder", "text", "take the chicken out", "at", "2026-12-18T17:00");
        assertEquals(true, r.get("ok")); assertEquals("Friday 18 December 2026 17:00", r.get("rings_at"));
        ui.show(AppUi.Screen.HOME); draw(); sees("17:00  Take the chicken out"); assertTrue("no ticking clock for hours", ui.nextRedrawDelay() > 5000);
        assertEquals(true, call("set_reminder", "text", "sacar la basura", "at", "2026-12-19T09:30:00").get("ok"));
        ui.show(AppUi.Screen.TIMERS); draw(); sees("Tomorrow 09:30"); sees("Take the chicken out");
        call("set_timer", "name", "rice", "duration_seconds", 600); assertEquals("'how long left' means the rice", "Rice", ui.timers.onlyActive().name);
        assertEquals(false, call("set_reminder", "text", "x", "at", "2026-12-18T12:00").get("ok"));
        assertEquals(false, call("set_reminder", "text", "x", "at", "2027-12-18T12:00").get("ok"));
        assertEquals(false, call("set_reminder", "text", "x", "at", "at five").get("ok"));
        assertTrue(Json.write(call("list_timers")).contains("reminder"));
        host.now = java.time.LocalDateTime.of(2026, 12, 18, 17, 0).atZone(madrid.toZoneId()).toInstant().toEpochMilli() + 200; ui.timers.cancel(ui.timers.onlyActive().id); draw();
        sees("Take the chicken out"); sees("17:00"); tap("In 10 min"); assertFalse(ui.timers.anyRinging());
        sleep(10 * 60_000 + 200); sees("Take the chicken out"); sleep(1600); tap("OK"); assertEquals(1, ui.timers.all().size());
    }
    @Test public void remindersSurviveRestartsAndClockCorrections() {
        long at = host.now + 5 * 3600_000L; NamedTimer t = ui.timers.remind("Bins\tout", at, host.now), c = ui.timers.start("Pasta", 600_000, host.now);
        ui.timers.clockChanged(host.now, host.now + 3600_000); assertEquals("a time of day stays put", at, t.endAtMs); assertEquals(host.now + 3600_000 + 600_000, c.endAtMs);
        TimerBook again = TimerBook.decode(ui.timers.encode()); assertTrue(again.all().get(0).reminder); assertEquals("Bins out", again.all().get(0).name); assertFalse(again.all().get(1).reminder);
        assertFalse(again.pause(again.all().get(0).id, host.now));
        assertFalse("saved by 0.6", TimerBook.decode("v1\t3\n1\tEggs\tRUNNING\t1000\t5000\t0\t0").all().get(0).reminder);
    }
    @Test public void remindersByTouch() {
        ui.show(AppUi.Screen.NEW_TIMER); tap("At a time"); sees("13:30"); sees("Today"); tap("+1 h"); tap("−5"); sees("14:25");
        tap("−1 h"); sees("13:25"); tap("−1 h"); sees("12:25"); sees("Tomorrow"); tap("Oven"); tap("Remind me");
        assertEquals(AppUi.Screen.TIMERS, ui.screen()); sees("Oven"); sees("Tomorrow 12:25");
    }
    @Test public void aReminderDaysAwayDoesNotKeepTheScreenBright() {
        ui.timers.remind("Bins", host.now + 3 * DAY, host.now); ui.show(AppUi.Screen.HOME);
        sleep(6 * 60_000); assertEquals(org.echoreborn.display.core.theme.DisplayCare.Mode.DIM, ui.displayMode()); assertFalse(said().contains("Bins"));
    }

    // ------------------------------------------------------------ recipes

    private static final Object[] TORTILLA = {"title", "Tortilla", "language", "es", "serves", "4", "ingredients", Json.a("6 huevos", "1 kg de patatas", "Sal"), "steps", Json.a("Pela las patatas.", "Fríelas 20 minutos.", "Cuaja la tortilla.")};
    @Test public void pepePutsARecipeOnTheScreen() {
        assertEquals(true, call("show_recipe", TORTILLA).get("ok")); assertEquals(AppUi.Screen.RECIPE, ui.screen()); sees("Tortilla"); sees("6 huevos");
        ui.shopping.add("Sal", host.now);
        tap("1 kg de patatas"); assertEquals(2, ui.shopping.remainingCount()); tap("1 kg de patatas"); assertEquals(1, ui.shopping.remainingCount());
        tap("Add all"); sees("2 added to the shopping list"); assertEquals(3, ui.shopping.remainingCount()); tap("Add all"); sees("All on the list already");
        tap("Start cooking"); sees("Step 1 / 3"); assertFalse("nothing to go back to", p.has("Previous")); tap("Next"); sees("20 min");
        tap("20 min"); assertEquals(1200, ui.timers.all().get(0).remainingSeconds(host.now)); assertEquals("Step 2", ui.timers.all().get(0).name); sees("20 min started"); assertTrue(ui.nextRedrawDelay() <= 1010);
        Map<String, Object> r = call("show_recipe", "title", "Soup", "language", "en", "serves", "2", "ingredients", Json.a("water"), "steps", Json.a("Boil."));
        assertEquals("not while cooking something else", false, r.get("ok")); assertTrue(String.valueOf(r.get("error")).contains("step 2 of 3 of Tortilla"));
        assertEquals(true, call("show_recipe", "title", "Soup", "language", "en", "serves", "2", "ingredients", Json.a("water"), "steps", Json.a("Boil."), "replace", true).get("ok")); sees("Soup");
        assertEquals(false, call("show_recipe", "title", "Bad", "language", "en", "serves", "2", "ingredients", Json.a(), "steps", "x").get("ok"));
        assertEquals(true, call("open_saved_recipe", "name", "tortilla").get("ok")); sees("6 huevos");
        assertTrue(Json.write(call("open_saved_recipe", "name", "lasagne")).contains("Soup"));
    }
    @Test public void savedRecipesOpenAndGo() {
        ui.show(AppUi.Screen.RECIPES); draw(); sees("Say “Hey Pepe, show me a recipe for…”");
        for (int i = 0; i < 9; i++) ui.importRecipe(Recipe.of("Dish " + i, "en", "2", Collections.singletonList("x"), Arrays.asList("One.", "Two.", "Three.")));
        ui.show(AppUi.Screen.KITCHEN); tap("All"); sees("Dish 8"); sees("3 steps  ·  serves 2");
        tap("Dish 6"); assertEquals(AppUi.Screen.RECIPE, ui.screen()); tap("Start cooking"); tap("Next"); ui.onBack(); draw(); tap("All"); sees("You are at step 2 of 3");
        int before = ui.recipes().all().size(); draw();
        int i = p.texts.indexOf("Dish 8"); ui.tap(960 - 56 - 26, p.textPos.get(i)[1]); draw(); assertEquals("asks first", before, ui.recipes().all().size()); tap("Delete"); assertEquals(before - 1, ui.recipes().all().size()); assertFalse(said().contains("Dish 8"));
        tap("Dish 6"); sees("Step 2 / 3"); tap("Next"); tap("Finish"); assertEquals(AppUi.Screen.HOME, ui.screen());
        ui.show(AppUi.Screen.RECIPE); draw(); sees("Step 1 / 3");
    }

    // ------------------------------------------------------------ weather, list, lights, settings

    @Test public void homeSaysWhenItWillRain() {
        List<Object> qt = new ArrayList<>(), q = new ArrayList<>(), ht = new ArrayList<>(), h = new ArrayList<>(), c = new ArrayList<>();
        java.time.LocalDateTime t = java.time.LocalDateTime.of(2026, 12, 18, 13, 0);
        for (int i = 1; i < 30; i++) { qt.add(t.plusMinutes(15 * i).toString()); q.add(i > 2 && i < 6 ? .4 : 0.0); ht.add(t.plusHours(i).toString()); h.add(0.0); c.add(5); }
        Map<String, Object> data = Json.o("ok", true, "location", "Murcia", "timezone", "Europe/Madrid", "current", Json.o("temperature_2m", 14, "apparent_temperature", 12), "hourly", Json.o("time", ht, "precipitation", h, "precipitation_probability", c), "quarter_hours", Json.o("time", qt, "precipitation", q));
        host.weather = WeatherSnapshot.parse(data, host.now); draw(); sees("Rain in about 25 min"); assertFalse(said().contains("Feels like"));
        ui.show(AppUi.Screen.WEATHER); draw(); sees("Rain in about 25 min");
        ui.show(AppUi.Screen.HOME); ui.timers.start("Pasta", 3600_000, host.now); sleep(10 * 60_000); sees("Rain 15 min");
        sleep(100 * 60_000); assertFalse("an old forecast says nothing", said().contains("Rain")); 
    }
    @Test public void theListGoesToAPhone() {
        for (int i = 0; i < 6; i++) ui.shopping.add("Item " + i, host.now); ui.shopping.toggle(ui.shopping.find("Item 3").id);
        ui.show(AppUi.Screen.SHOPPING); draw(); sees("5 to buy"); int at = p.texts.indexOf("Add"); ui.tap(p.textPos.get(at)[0] - 100, 52); draw();
        sees("Take the list with you"); sees("WhatsApp opens with the"); assertTrue("a code is drawn", p.fillColors.size() > 200);
        tap("Plain text"); sees("copy the"); sleep(3 * 60_000); assertEquals("stays while someone finds their phone", AppUi.Screen.SHOPPING, ui.screen());
        ui.onBack(); draw(); sees("Item 0"); assertFalse(said().contains("Take the list"));
        for (int i = 0; i < 150; i++) ui.shopping.add("Something rather long number " + i, host.now); assertEquals(true, call("list_to_phone").get("ok")); sees("Only the first ");
    }
    @Test public void lightsOffLeavesPlugsAlone() {
        List<String> set = new ArrayList<>();
        ui.setLights(new LightPort() {
            @Override public boolean configured() { return true; }
            @Override public List<Light> lights() { return Arrays.asList(new Light("a", "Hall", "on", false, "Tapo"), new Light("b", "Fridge", "on", true, "Tapo"), new Light("c", "Bed", "off", false, "Tapo"), new Light("d", "Lamp", "on", false, "Tapo")); }
            @Override public void set(String id, boolean on) { set.add(id + on); }
        });
        ui.show(AppUi.Screen.LIGHTS); tap("Lights off"); assertEquals(Arrays.asList("afalse", "dfalse"), set);
    }
    @Test public void everySettingIsStillThere() {
        ui.show(AppUi.Screen.SETTINGS); Set<String> all = new HashSet<>();
        for (String tab : new String[]{"General", "Pepe", "Music", "Screen"}) { tap(tab); for (int i = 0; i < 6; i++) { all.addAll(p.texts); ui.onDown(300, 440); ui.onMove(300, 400); ui.onMove(300, 250); ui.onUp(300, 250); draw(); } all.addAll(p.texts); }
        for (String s : new String[]{"Clock", "Language", "Home town", "Gemini API key", "Gemini model", "Theme", "YouTube", "Spotify", "YouTube key", "Wake sensitivity", "Morning starts", "Night starts", "Night brightness", "Return to clock", "Display care", "Night screen"}) assertTrue(s + " missing from " + all, all.contains(s));
        host.phone = new AppUi.PhonePage("http://192.168.1.9:40000/#0123456789AB", "192.168.1.9:40000", "0123-4567-89AB", "");
        ui.onDown(300, 200); ui.onMove(300, 260); ui.onMove(300, 470); ui.onUp(300, 470); tap("General"); tap("Set up from your phone"); assertEquals(AppUi.Screen.PHONE, ui.screen());
    }
    @Test public void theChecklistShowsWhatIsLeft() {
        host.phone = new AppUi.PhonePage("http://192.168.1.9:40000/#0123456789AB", "192.168.1.9:40000", "0123-4567-89AB", "");
        ui.settings.homeTown = "Murcia"; ui.showPhone(""); draw(); sees("Ready"); sees("a free Gemini key"); sees("or open 192.168.1.9:40000");
        host.phone = new AppUi.PhonePage(host.phone.link, host.phone.address, host.phone.code, "Pepe is ready"); draw(); sees("Pepe is ready");
        host.phone = new AppUi.PhonePage("", "", "", ""); draw(); sees("Connect this Echo"); ui.show(AppUi.Screen.HOME); assertEquals(1, host.phoneClosed);
    }
    /** Songs and lights that start out not set up, with a phone page to set them up from. */
    private boolean busy; private final List<String> linked = new ArrayList<>(); private YouTubeSession songs;
    private final class YouTubeOnly implements MusicPort {
        @Override public YouTubeSession youtube() { return songs; }
        @Override public TrackState track() { return songs.track(); }
        @Override public boolean available() { return songs.keyed(); }
        @Override public String appName() { return "YouTube"; }
        @Override public boolean playSong(String title, String artist) { return false; }
        @Override public void play() { }
        @Override public void pause() { }
        @Override public void next() { }
        @Override public void previous() { }
        @Override public String lastRequest() { return ""; }
    }
    private void nothingSetUp() {
        songs = new YouTubeSession(new YouTubeSession.Player() {
            @Override public void load(String id, double at) { }
            @Override public void play() { }
            @Override public void pause() { }
            @Override public void volume(int v) { }
            @Override public void close() { }
        }, u -> { throw new java.io.IOException(); }, Runnable::run, Runnable::run, () -> host.now, () -> {}, "", x -> {});
        ui.setMusic(new WithRadio(new YouTubeOnly(), radio, () -> false));
        ui.setLights(new LightPort() {
            @Override public boolean configured() { return !linked.isEmpty(); }
            @Override public String provider() { return String.join(" + ", linked); }
            @Override public boolean busy() { return busy; }
            @Override public List<Light> lights() { return linked.isEmpty() ? Collections.emptyList() : Arrays.asList(new Light("tp:a", "Hall", "on", false, "Tapo")); }
        });
        phoneSays("");
    }
    private void phoneSays(String s) { host.phone = new AppUi.PhonePage("http://192.168.1.9:40000/#0123456789AB", "192.168.1.9:40000", "0123-4567-89AB", s); }
    @Test public void musicSetUpGivesWayToMusic() {
        nothingSetUp();
        ui.show(AppUi.Screen.MUSIC); draw(); sees("It needs a");
        ui.showPhone("youtube"); draw(); sleep(60_000); assertEquals("waits for the key", AppUi.Screen.PHONE, ui.screen());
        songs.setKeyed(true); phoneSays("Songs are ready"); draw(); sees("Songs are ready");
        assertTrue("wakes itself to move on", ui.nextRedrawDelay() <= 5010);
        sleep(5000); assertEquals(AppUi.Screen.MUSIC, ui.screen()); sees("Search"); assertFalse(said().contains("search key"));
        ui.show(AppUi.Screen.HOME); ui.show(AppUi.Screen.MUSIC); draw(); assertFalse("and stays away", said().contains("search key"));
    }
    @Test public void deviceSetUpGivesWayToTheDevices() {
        nothingSetUp();
        ui.show(AppUi.Screen.LIGHTS); draw(); sees("Connect Tapo");
        ui.showPhone("tapo"); busy = true; linked.add("Tapo"); phoneSays("Looking for Tapo devices…"); draw(); sleep(20_000);
        assertEquals("not before they are found", AppUi.Screen.PHONE, ui.screen());
        busy = false; phoneSays("Tapo: 1 connected"); draw(); sleep(5000);
        assertEquals(AppUi.Screen.LIGHTS, ui.screen()); sees("Hall"); assertFalse(said().contains("Connect Tapo"));
        phoneSays(""); ui.showPhone("smartlife"); draw(); sleep(60_000); assertEquals("a second app is still to come", AppUi.Screen.PHONE, ui.screen());
    }
    @Test public void theChecklistStaysForWhatIsLeftOrToBeLookedAt() {
        nothingSetUp(); ui.showPhone(""); draw(); songs.setKeyed(true); phoneSays("Songs are ready"); draw(); sleep(60_000);
        assertEquals("other things are left to do", AppUi.Screen.PHONE, ui.screen());
        ui.showPhone("youtube"); phoneSays(""); draw(); sleep(60_000);
        assertEquals("opened to change a key that works", AppUi.Screen.PHONE, ui.screen());
        phoneSays("Songs are ready"); draw(); sleep(5000); assertEquals(AppUi.Screen.MUSIC, ui.screen());
    }
    @Test public void repeatingRemindersByVoiceAndTouch() {
        Map<String, Object> r = call("set_reminder", "text", "put the bins out", "at", "2026-12-22T08:00", "repeat_days", Json.a("TUE"));
        assertEquals(true, r.get("ok")); assertEquals("Tuesday 22 December 2026 08:00", r.get("first_rings_at")); assertEquals("Every Tue", r.get("repeats"));
        ui.show(AppUi.Screen.TIMERS); draw(); sees("Put the bins out"); sees("Every Tue");
        assertTrue(Json.write(call("list_timers")).contains("repeating reminder"));
        assertEquals(false, call("set_reminder", "text", "x", "at", "2026-12-22T08:00", "repeat_days", Json.a("Tuesday-ish")).get("ok"));
        assertEquals(false, call("set_reminder", "text", "x", "at", "2026-12-22T08:00", "every_weeks", 2).get("ok"));
        assertEquals(false, call("set_reminder", "text", "x", "at", "2026-12-22T08:00", "repeat_days", Json.a("TUE"), "every_weeks", 9).get("ok"));
        ui.show(AppUi.Screen.NEW_TIMER); tap("At a time"); tap("Once"); sees("Every day"); tap("Every day"); sees("Mon to Fri");
        tap("Next day"); sees("Once"); tap("Once"); tap("Every day"); tap("Mon to Fri"); tap("Weekends"); sees("Every Sat"); tap("Next day"); sees("Every Sun"); tap("Remind me");
        sees("Every Sun"); assertEquals(2, ui.timers.all().size());
        host.now = ui.timers.all().get(0).endAtMs + 100; draw(); sees("Put the bins out"); sleep(2000); ui.tap(30, 30); draw();
        assertFalse(ui.timers.anyRinging()); assertEquals(2, ui.timers.all().size());
    }
}
