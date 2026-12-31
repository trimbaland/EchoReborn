package org.echoreborn.display.core.ui;

import org.echoreborn.display.core.assistant.LiveSession;
import org.echoreborn.display.core.assistant.VoicePort;
import org.echoreborn.display.core.music.Lrc;
import org.echoreborn.display.core.music.MusicPort;
import org.echoreborn.display.core.music.TrackState;
import org.echoreborn.display.core.music.YouTube;
import org.echoreborn.display.core.music.YouTubeSession;
import org.echoreborn.display.core.settings.Settings;
import org.echoreborn.display.core.shopping.ShoppingList;
import org.echoreborn.display.core.timers.TimerBook;
import org.echoreborn.display.core.util.Json;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import static org.junit.Assert.*;

/** YouTube's player must stay visible, at least 200 pixels each way, with nothing drawn over it. */
public class YouTubeScreensTest {
    /** Remembers the box of everything drawn, after clipping. */
    static final class BoxPainter implements Painter {
        static final class Box { float l, t, r, b; String what; int color; }
        final List<Box> boxes = new ArrayList<>(); final List<String> texts = new ArrayList<>();
        final List<float[]> stack = new ArrayList<>(), spots = new ArrayList<>();
        float tx, ty, cl = -1e6f, ct = -1e6f, cr = 1e6f, cb = 1e6f;
        void add(String what, float l, float t, float r, float b, int color) {
            Box x = new Box(); x.l = Math.max(l + tx, cl); x.t = Math.max(t + ty, ct); x.r = Math.min(r + tx, cr); x.b = Math.min(b + ty, cb); x.what = what; x.color = color;
            if (x.l < x.r && x.t < x.b) boxes.add(x);
        }
        @Override public void fillRect(float l, float t, float r, float b, int c) { add("rect", l, t, r, b, c); }
        @Override public void fillRoundRect(float l, float t, float r, float b, float rad, int c) { add("round", l, t, r, b, c); }
        @Override public void strokeRoundRect(float l, float t, float r, float b, float rad, float w, int c) { add("stroke", l, t, r, b, c); }
        @Override public void line(float a, float b, float c, float d, float w, int k) { add("line", Math.min(a, c) - w / 2, Math.min(b, d) - w / 2, Math.max(a, c) + w / 2, Math.max(b, d) + w / 2, k); }
        @Override public void circle(float x, float y, float r, float w, int c) { add("circle", x - r, y - r, x + r, y + r, c); }
        @Override public void arc(float x, float y, float r, float s, float sw, float w, int c) { add("arc", x - r, y - r, x + r, y + r, c); }
        @Override public void poly(float[] xy, boolean closed, float w, int c) {
            float l = 1e6f, t = 1e6f, r = -1e6f, b = -1e6f;
            for (int i = 0; i + 1 < xy.length; i += 2) { l = Math.min(l, xy[i]); r = Math.max(r, xy[i]); t = Math.min(t, xy[i + 1]); b = Math.max(b, xy[i + 1]); }
            add("poly", l, t, r, b, c);
        }
        @Override public void text(String s, float x, float y, float size, Weight w, int c, int align, float tr) {
            float n = measure(s, size, w, tr), l = align == LEFT ? x : align == RIGHT ? x - n : x - n / 2;
            texts.add(s); spots.add(new float[]{l + n / 2 + tx, y - size * .3f + ty}); add(s, l, y - size * .75f, l + n, y + size * .2f, c);
        }
        @Override public float measure(String s, float size, Weight w, float tr) { return s.length() * size * 0.5f; }
        @Override public void save() { stack.add(new float[]{tx, ty, cl, ct, cr, cb}); }
        @Override public void clip(float l, float t, float r, float b) { cl = Math.max(cl, l + tx); ct = Math.max(ct, t + ty); cr = Math.min(cr, r + tx); cb = Math.min(cb, b + ty); }
        @Override public void translate(float dx, float dy) { tx += dx; ty += dy; }
        @Override public void restore() { float[] s = stack.remove(stack.size() - 1); tx = s[0]; ty = s[1]; cl = s[2]; ct = s[3]; cr = s[4]; cb = s[5]; }
        boolean has(String s) { for (String t : texts) if (t.contains(s)) return true; return false; }
    }
    static final class Host extends AppUiTest.FakeHost {
        AppUi.PhonePage phone = new AppUi.PhonePage("http://192.168.1.9:40000/#0123456789AB", "192.168.1.9:40000", "0123-4567-89AB", "The recipe is on the display");
        @Override public AppUi.PhonePage phone() { return phone; }
        float[] player = new float[4]; int setups; List<String> found = new ArrayList<>();
        @Override public void placePlayer(float l, float t, float r, float b) { player = new float[]{l, t, r, b}; }
        @Override public void setupYouTube() { setups++; }
        int linked, managed;
        @Override public int linkedPhones() { return linked; }
        @Override public void managePhones() { managed++; }
    }
    static final class Voice implements VoicePort {
        LiveSession.State state = LiveSession.State.OFF;
        @Override public boolean configured() { return true; }
        @Override public LiveSession.State state() { return state; }
        @Override public String userText() { return "What goes well with roast salmon and new potatoes tonight?"; }
        @Override public String replyText() { return "A sharp green salad with lemon, or some tenderstem broccoli with garlic and a little chilli."; }
        @Override public String error() { return ""; }
        @Override public void start() { state = LiveSession.State.LISTENING; }
        @Override public void stop() { state = LiveSession.State.OFF; }
        @Override public void sendText(String text) { }
    }
    /** A real session with a stand-in player and one reply to every lookup. */
    static final class Music implements MusicPort {
        final List<String> commands = new ArrayList<>(); final YouTubeSession session; boolean wanted; String words = "[00:01.00]First line of the song\n[00:09.00]Second line of the song";
        Music(Host host) {
            session = new YouTubeSession(new YouTubeSession.Player() {
                @Override public void load(String id, double at) { commands.add("load " + id); }
                @Override public void play() { commands.add("play"); }
                @Override public void pause() { commands.add("pause"); }
                @Override public void volume(int v) { commands.add("volume " + v); }
                @Override public void close() { commands.add("close"); }
            }, url -> url.contains("type=playlist") ? Json.o("items", Json.a(Json.o("id", Json.o("playlistId", "PL0123456789"), "snippet", Json.o("title", "Chill House Mix"))))
                    : url.contains("/playlistItems?") ? Json.o("items", Json.a(Json.o("contentDetails", Json.o("videoId", "aaaaaaaaaaa")), Json.o("contentDetails", Json.o("videoId", "bbbbbbbbbbb"))))
                    : url.contains("/search?") ? Json.o("items", Json.a(Json.o("id", Json.o("videoId", "aaaaaaaaaaa")), Json.o("id", Json.o("videoId", "bbbbbbbbbbb")))) : Json.o("items", Json.a(video("aaaaaaaaaaa", "Evening Light"), video("bbbbbbbbbbb", "Morning Coffee"))),
                    Runnable::run, Runnable::run, () -> host.now, () -> { }, "", s -> { });
            session.setKeyed(true);
        }
        static Map<String, Object> video(String id, String title) {
            return Json.o("id", id, "snippet", Json.o("title", title, "channelTitle", "Demo Artist - Topic"), "contentDetails", Json.o("duration", "PT3M40S"), "status", Json.o("embeddable", true, "privacyStatus", "public"));
        }
        @Override public YouTubeSession youtube() { return session; }
        @Override public boolean available() { return session.keyed(); }
        @Override public String appName() { return "YouTube"; }
        @Override public boolean playSong(String t, String a) { return session.playSong(t, a); }
        @Override public boolean playMusic(String q, boolean named) { return session.playMix(q, named); }
        @Override public void play() { session.play(); }
        @Override public void pause() { session.pause(); }
        @Override public void next() { session.next(); }
        @Override public void previous() { session.previous(); }
        @Override public boolean canControl() { return session.canResume(); }
        @Override public String lastRequest() { return session.lastRequest(); }
        @Override public TrackState track() { return session.track(); }
        @Override public void setLyricsVisible(boolean v) { wanted = v; }
        boolean timed = true; int sung = -1;
        @Override public Lrc lyrics() { return Lrc.parse(words); }
        @Override public boolean lyricsTimed() { return timed; }
        @Override public boolean canSyncLyrics() { return true; }
        @Override public void syncLyrics(int line) { sung = line; timed = true; }
        String last() { return commands.isEmpty() ? "" : commands.get(commands.size() - 1); }
    }

    private Host host; private AppUi ui; private Music music; private Voice voice; private BoxPainter p;

    @Before public void setUp() {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC")); c.set(2026, Calendar.DECEMBER, 23, 13, 5, 0); c.set(Calendar.MILLISECOND, 0);
        host = new Host(); host.now = c.getTimeInMillis();
        ui = new AppUi(host, new TimerBook(), new ShoppingList(), new Settings()); ui.setTimeZone(TimeZone.getTimeZone("UTC"));
        music = new Music(host); ui.setMusic(music); voice = new Voice(); ui.setVoice(voice); draw();
    }
    private void draw() { p = new BoxPainter(); ui.tick(); ui.draw(p, 960, 480); }
    private void tap(String label) {
        for (int i = 0; i < p.texts.size(); i++) if (p.texts.get(i).equals(label)) { ui.tap(p.spots.get(i)[0], p.spots.get(i)[1]); draw(); return; }
        fail("no text '" + label + "' in " + p.texts);
    }
    private void playSomething() { assertTrue(music.playSong("Evening Light", "Demo Artist")); draw(); music.session.onState(1); draw(); }
    private void assertPlayerClear(String where) { List<String> covered = new ArrayList<>(); check(where, covered); assertEquals("nothing may cover the player", "", String.join("\n", covered)); }
    private void check(String where, List<String> covered) {
        float l = host.player[0], t = host.player[1], r = host.player[2], b = host.player[3];
        assertTrue(where + ": player is " + (r - l) + " by " + (b - t), r - l >= 200 && b - t >= 200);
        assertTrue(where + ": player leaves the screen", l >= 0 && t >= 0 && r <= 960 && b <= 480);
        for (BoxPainter.Box x : p.boxes) {
            boolean background = x.l <= 0 && x.r >= 960, own = x.what.equals("rect") && x.color == 0xff000000;
            if (!background && !own && x.l < r - 1 && x.r > l + 1 && x.t < b - 1 && x.b > t + 1) covered.add(where + ": '" + x.what + "' at " + x.l + "," + x.t + "," + x.r + "," + x.b);
        }
    }

    @Test public void nothingEverCoversTheVideoOnAnyScreen() {
        playSomething();
        ui.importRecipe(org.echoreborn.display.core.recipe.Recipe.parse("ECHO RECIPE 1\nTitle: Lemon pasta\nLanguage: en\nServes: 3\nIngredients:\n- 250 g pasta\n- 1 lemon\nSteps:\n1. Bring a large pan of salted water to a boil. Add the pasta and cook until al dente.\n2. Toss."));
        List<String> covered = new ArrayList<>();
        for (int timers = 0; timers < 3; timers++) {
            ui.shopping.add("Milk " + timers, host.now); ui.timers.remind("Take the chicken out of the freezer " + timers, host.now + 3600_000L, host.now);
            if (timers > 0) ui.timers.start(timers == 1 ? "Pasta" : "Garlic bread with extra cheese", 12 * 60_000L * timers, host.now);
            for (AppUi.Screen s : AppUi.Screen.values()) for (int spoken = 0; spoken < 2; spoken++) {
                voice.state = spoken == 1 ? LiveSession.State.SPEAKING : LiveSession.State.OFF;
                ui.show(s); draw();
                check(s + (spoken == 1 ? " with Pepe" : "") + " and " + timers + " timers", covered);
            }
            voice.state = LiveSession.State.OFF;
        }
        assertEquals("nothing may cover the player", "", String.join("\n", covered));
    }
    @Test public void homeStaysClearWhileTheScreenShiftsToPreventBurnIn() {
        playSomething(); ui.show(AppUi.Screen.HOME);
        for (int i = 0; i < 12; i++) { host.now += 5 * 60_000L; music.session.onTime(10, 220); draw(); assertPlayerClear("home after " + i * 5 + " min"); assertNotEquals(DisplayCareBlank, ui.displayMode()); }
    }
    private static final org.echoreborn.display.core.theme.DisplayCare.Mode DisplayCareBlank = org.echoreborn.display.core.theme.DisplayCare.Mode.BLANK;

    @Test public void aRingingTimerHidesAndPausesTheVideoThenItCarriesOn() {
        ui.timers.start("Egg", 60_000, host.now); playSomething(); music.session.onTime(30, 220);
        host.now += 61_000; draw();
        assertEquals("pause", music.last()); assertEquals(0, host.player[2], 0);
        ui.timers.acknowledgeAll(); draw();
        assertEquals("play", music.last()); assertPlayerClear("after the timer");
    }
    @Test public void aSongThatArrivesDuringAnAlarmWaitsForIt() {
        ui.timers.start("Egg", 60_000, host.now); host.now += 61_000; draw();
        music.playSong("Evening Light", "Demo Artist"); draw();
        assertFalse(music.commands.toString(), music.commands.contains("load aaaaaaaaaaa"));
        ui.timers.acknowledgeAll(); draw();
        assertEquals("load aaaaaaaaaaa", music.last());
    }
    @Test public void musicIsQuietWhilePepeListens() {
        playSomething(); voice.state = LiveSession.State.LISTENING; draw(); assertEquals("volume 15", music.last());
        draw(); voice.state = LiveSession.State.OFF; draw(); assertEquals("volume 100", music.last());
    }
    @Test public void withoutAKeyThereIsOneClearStep() {
        music.session.setKeyed(false); ui.show(AppUi.Screen.MUSIC); draw();
        assertTrue(p.has("Any song you ask for, free")); tap("Set up"); assertEquals(1, host.setups);
        assertEquals("no player without a song", 0, host.player[2], 0);
    }
    @Test public void searchThenChooseThenSeeTheWords() {
        ui.show(AppUi.Screen.MUSIC); draw();
        assertTrue(p.has("Hey Pepe, play")); host.nextText = "evening"; tap("Search");
        assertTrue(p.has("Results for “evening”")); tap("Evening Light");
        assertEquals("load aaaaaaaaaaa", music.last()); music.session.onState(1); music.session.onTime(3, 220); draw();
        assertPlayerClear("music"); assertEquals("no black bars", 16 / 9.0, (host.player[2] - host.player[0]) / (host.player[3] - host.player[1]), .01);
        assertTrue(p.has("First line of")); assertTrue(p.has("Demo Artist")); assertTrue(music.wanted);
        tap("Find music"); assertPlayerClear("choosing the next song"); assertTrue(p.has("Results for"));
        assertTrue("back returns to the video", ui.onBack()); draw(); assertTrue(p.has("Find music"));
        ui.show(AppUi.Screen.HOME); assertFalse("lyrics are only fetched where they show", music.wanted);
    }
    @Test public void aVideoOfAnotherLengthIsLinedUpByTappingALine() {
        music.words = "[00:01.00]Alpha\n[00:09.00]Bravo\n[00:12.00]\n[00:15.00]Charlie"; music.timed = false;
        playSomething(); ui.show(AppUi.Screen.MUSIC); music.session.onTime(3, 220); draw();
        assertTrue(p.has("Tap the line you hear now")); assertPlayerClear("choosing a line");
        tap("Bravo"); assertEquals(1, music.sung);
        assertFalse(p.has("Tap the line you hear now")); assertTrue(p.has("Out of time?")); assertPlayerClear("lined up");
    }
    @Test public void wordsOutOfTimeCanBeCorrectedOrLeftAlone() {
        music.words = "[00:01.00]Alpha\n[00:09.00]Bravo\n[00:15.00]Charlie";
        playSomething(); ui.show(AppUi.Screen.MUSIC); music.session.onTime(10, 220); draw();
        assertFalse(p.has("Alpha")); tap("Charlie"); assertEquals("the first tap only opens the list", -1, music.sung);
        assertTrue(p.has("Alpha")); host.now += 31_000; draw(); assertFalse("closes by itself", p.has("Tap the line"));
        tap("Out of time? Tap the words"); tap("Alpha"); assertEquals(0, music.sung);
    }
    private Map<String, Object> ask(String tool, Object... args) { return new org.echoreborn.display.core.assistant.HouseholdTools(ui.household()).execute(tool, Json.o(args)); }
    @Test public void askingForASongFillsTheScreenWithIt() {
        assertEquals(true, ask("play_song", "title", "Evening Light", "artist", "Demo Artist").get("ok")); draw();
        assertEquals(AppUi.Screen.MUSIC, ui.screen());
        // An advert can last longer than the time after which the clock comes back.
        host.now += 80_000; music.session.onState(3); draw(); assertEquals(AppUi.Screen.MUSIC, ui.screen()); assertTrue(ui.nextRedrawDelay() >= 1000);
        music.session.onState(1); music.session.onTime(3, 220); draw();
        assertTrue(p.has("First line of")); assertTrue(music.wanted); assertPlayerClear("music");
        host.now += 30 * 60_000L; music.session.onTime(4, 220); draw(); assertEquals("music keeps the screen", AppUi.Screen.MUSIC, ui.screen());
        tap("Clock"); assertEquals(AppUi.Screen.HOME, ui.screen()); assertPlayerClear("clock"); assertEquals("no black bars", 16 / 9.0, (host.player[2] - host.player[0]) / (host.player[3] - host.player[1]), .01); assertTrue(p.has("Evening Light")); assertFalse(p.has("First line of"));
        music.session.next(); music.session.onState(1); draw(); assertEquals("the next song leaves the clock alone", AppUi.Screen.HOME, ui.screen());
        tap("Show the lyrics"); assertEquals(AppUi.Screen.MUSIC, ui.screen()); assertTrue(p.has("First line of"));
        tap("13:36"); assertEquals("the time is a way back too", AppUi.Screen.HOME, ui.screen());
    }
    @Test public void aPlaylistIsSavedAndPlayedByVoice() {
        assertEquals(false, ask("play_saved_playlist", "name", "chill house").get("ok")); assertEquals("nothing playing", false, ask("save_playlist", "name", "chill house").get("ok"));
        ask("play_song", "title", "Evening Light", "artist", "Demo Artist"); assertEquals("a song is not a playlist", false, ask("save_playlist", "name", "chill house").get("ok"));
        ask("play_music", "query", "chill house", "kind", "mix"); assertEquals("Chill house", ask("save_playlist", "name", "Chill house").get("saved_as"));
        music.session.release(); ui.show(AppUi.Screen.HOME); music.commands.clear();
        assertEquals("Chill house", ask("play_saved_playlist", "name", "my chill house playlist").get("playlist")); assertEquals(AppUi.Screen.MUSIC, ui.screen()); assertTrue(music.last().startsWith("load "));
        assertEquals("the saved one, not a new search", "Chill house", ask("play_music", "query", "chill house", "kind", "mix").get("playlist"));
        Map<String, Object> no = ask("play_saved_playlist", "name", "guitarra"); assertEquals(false, no.get("ok")); assertEquals("offers the real names", Json.a("Chill house"), no.get("saved"));
        music.session.savePlaylist("PLaaaaaaaaaa", "Deep house", false); assertEquals("asks which", 2, Json.arr(ask("play_saved_playlist", "name", "house").get("saved")).size());
        assertEquals("never deletes on a guess", false, ask("remove_saved_playlist", "name", "deep").get("ok")); assertEquals(true, ask("remove_saved_playlist", "name", "deep house").get("ok"));
        assertEquals(Json.a("Chill house"), ask("list_saved_playlists").get("playlists"));
    }
    @Test public void aPlaylistIsSavedPlayedRenamedAndDeletedByTouch() {
        ask("play_music", "query", "chill house", "kind", "mix"); music.session.onState(1); draw();
        host.nextText = "Sunday"; tap("Save playlist"); assertPlayerClear("saved"); assertEquals("Sunday", music.session.playlists().get(0).name);
        host.now += 10_000; draw(); assertFalse("already saved", p.has("Save playlist"));
        tap("Find music"); tap("Playlists"); assertPlayerClear("playlists"); music.commands.clear(); tap("Sunday"); assertTrue(music.last().startsWith("load ")); assertTrue("shows the song", p.has("Find music"));
        music.session.release(); ui.show(AppUi.Screen.MUSIC); draw(); ui.tap(960 - 48 - 26, 252); draw(); host.nextText = "Monday"; tap("Rename"); assertEquals("Monday", music.session.playlists().get(0).name);
        ui.tap(960 - 48 - 26, 252); draw(); tap("Delete"); assertTrue(music.session.playlists().isEmpty()); assertTrue(p.has("save this playlist as"));
        tap("Add a link"); assertEquals(AppUi.Screen.PHONE, ui.screen()); assertTrue(p.has("Paste the link"));
    }
    @Test public void phonesAreLinkedFromSettings() {
        host.phone = new AppUi.PhonePage("http://192.168.1.9:40000/#0123456789AB.link", "192.168.1.9:40000", "0123-4567-89AB", "");
        ui.show(AppUi.Screen.SETTINGS); draw(); assertFalse(p.has("linked")); tap("Link a phone"); assertEquals(AppUi.Screen.PHONE, ui.screen()); assertTrue(p.has("Tap “Link this phone”")); assertTrue(p.has("straight here"));
        ui.show(AppUi.Screen.SETTINGS); host.linked = 2; draw(); tap("2 linked"); assertEquals(1, host.managed);
        ui.onDown(300, 440); for (int y = 420; y > -2000; y -= 40) ui.onMove(300, y); ui.onUp(300, -2000); draw();
        for (BoxPainter.Box b : p.boxes) if (b.what.startsWith("Echo Reborn · data")) { assertTrue("the last line can be read", b.b <= 480 && b.b - b.t > 10); return; }
        fail("the last line cannot be reached");
    }
    @Test public void aRecipeFromAnotherRoomDoesNotInterruptTheCook() {
        String recipe = "ECHO RECIPE 1\nTitle: %s\nLanguage: en\nServes: 3\nIngredients:\n- 1 lemon\nSteps:\n1. Boil.\n2. Toss.\n3. Serve.";
        assertTrue(ui.deliverRecipe(org.echoreborn.display.core.recipe.Recipe.parse(String.format(recipe, "Lemon pasta")))); assertEquals(AppUi.Screen.RECIPE, ui.screen()); ui.recipeAction("next");
        assertFalse(ui.deliverRecipe(org.echoreborn.display.core.recipe.Recipe.parse(String.format(recipe, "Soup")))); draw(); assertTrue(p.has("Soup")); assertTrue("still on the pasta", p.has("Toss")); assertNotNull(ui.recipes().find("Soup"));
    }
    @Test public void theClockCanPauseTheSong() {
        playSomething(); ui.show(AppUi.Screen.HOME); draw(); ui.tap(880, 318); assertEquals("pause", music.last()); draw(); ui.tap(880, 318); assertEquals("play", music.last());
        assertEquals(AppUi.Screen.HOME, ui.screen());
    }
    @Test public void screensCanBeAskedForAloud() {
        playSomething(); assertEquals(true, ask("show_screen", "screen", "music").get("ok")); draw(); assertTrue(p.has("First line of"));
        assertEquals(true, ask("show_screen", "screen", "clock").get("ok")); assertEquals(AppUi.Screen.HOME, ui.screen());
        assertEquals(false, ask("show_screen", "screen", "garden").get("ok"));
        ask("control_music", "action", "pause"); ask("control_music", "action", "next"); assertEquals("only asking for music brings it up", AppUi.Screen.HOME, ui.screen());
        ask("control_music", "action", "play"); assertEquals(AppUi.Screen.MUSIC, ui.screen());
    }
    @Test public void aRecipeKeepsTheScreenWhenMusicIsAskedFor() {
        ui.importRecipe(org.echoreborn.display.core.recipe.Recipe.parse("ECHO RECIPE 1\nTitle: Lemon pasta\nLanguage: en\nServes: 3\nIngredients:\n- 1 lemon\nSteps:\n1. Boil.\n2. Toss."));
        ask("play_song", "title", "Evening Light", "artist", "Demo Artist"); draw();
        assertEquals(AppUi.Screen.RECIPE, ui.screen()); assertPlayerClear("beside the recipe");
    }
    @Test public void aTimerStaysInViewOverTheMusic() {
        ui.timers.start("Pasta", 12 * 60_000L, host.now); playSomething(); ui.show(AppUi.Screen.MUSIC); draw();
        assertTrue(p.has("Pasta")); assertTrue(ui.nextRedrawDelay() <= 1010); assertPlayerClear("music with a timer");
        tap("Pasta"); assertEquals(AppUi.Screen.TIMERS, ui.screen());
    }
    @Test public void aSongThatCannotBeFoundSaysSoThenTheClockReturns() {
        assertEquals(true, ask("play_song", "title", "Nothing like it", "artist", "Nobody").get("ok")); draw();
        assertTrue(p.texts.toString(), p.has("Couldn't find that song")); host.now += 61_000; draw(); assertEquals(AppUi.Screen.HOME, ui.screen());
    }
    @Test public void wordsChangeOnTheirBeat() {
        music.words = "[00:01.00]Alpha\n[00:09.00]Bravo";
        playSomething(); ui.show(AppUi.Screen.MUSIC); music.session.onTime(8.8, 220); draw();
        assertEquals(210, ui.nextRedrawDelay());
    }
    @Test public void aLongPauseFreesThePlayerAndTheSongCanCarryOn() {
        playSomething(); ui.show(AppUi.Screen.MUSIC); music.session.onTime(42, 220); music.pause(); draw(); assertPlayerClear("paused");
        host.now += 11 * 60_000L; draw(); draw();
        assertEquals("close", music.last()); assertEquals(0, host.player[2], 0);
        ui.show(AppUi.Screen.MUSIC); draw(); tap("Carry on with Evening Light");
        assertEquals("load aaaaaaaaaaa", music.last()); assertPlayerClear("resumed");
    }
    @Test public void problemsAreSaidInPlainWords() {
        ui.show(AppUi.Screen.MUSIC); playSomething();
        music.session.onAutoplayBlocked(); draw(); assertFalse("already playing", p.has("Tap play on the video"));
        music.session.onError(-1); draw(); draw(); assertTrue(p.texts.toString(), p.has("Can't reach YouTube"));
        assertEquals("nothing is left on screen", 0, host.player[2], 0);
        music.play(); assertEquals("load aaaaaaaaaaa", music.last());
        host.now += 26_000; draw(); assertTrue(p.has("stopped responding"));
        int before = music.commands.size(); music.play(); assertEquals("tapping play loads it afresh", before + 1, music.commands.size()); assertEquals("load aaaaaaaaaaa", music.last());
    }
    @Test public void sourceIsAChoiceInSettings() {
        assertEquals("YouTube is the default", 0, ui.settings.musicSource);
        ui.show(AppUi.Screen.SETTINGS); draw(); int saves = host.settingsSaves;
        tap("Music"); tap("Spotify");
        assertEquals(1, ui.settings.musicSource); assertEquals(saves + 1, host.settingsSaves);
        assertEquals(1, Settings.decode(ui.settings.encode()).musicSource);
        assertEquals("settings saved by older versions", 0, Settings.decode(ui.settings.encode().replaceAll("(\t[^\t]*){6}$", "")).musicSource);
    }
    @Test public void soundIsAChoiceInSettings() {
        ui.show(AppUi.Screen.SETTINGS); draw(); int saves = host.settingsSaves;
        tap("Music"); tap("Clearer");
        assertEquals(2, ui.settings.sound); assertEquals(saves + 1, host.settingsSaves);
        assertEquals(2, Settings.decode(ui.settings.encode()).sound);
        assertEquals("settings saved by older versions", 0, Settings.decode(ui.settings.encode().replaceAll("(\t[^\t]*){4}$", "")).sound);
        assertEquals("a value from a newer version", 0, Settings.decode(ui.settings.encode().replaceAll("(\t[^\t]*){4}$", "\t9\t0\t\ttrue")).sound);
    }
    @Test public void loudMusicStopsWherePepeWouldGoDeaf() {
        playSomething(); draw(); host.room = 40; draw(); assertEquals("volume 40", music.last());
        int before = music.commands.size(); draw(); assertEquals("told once", before, music.commands.size());
        voice.state = LiveSession.State.LISTENING; draw(); assertEquals("volume 15", music.last());
        voice.state = LiveSession.State.OFF; draw(); assertEquals("back to the limit, not to full", "volume 40", music.last());
        ui.show(AppUi.Screen.SETTINGS); draw(); tap("Music"); tap("No limit"); draw(); assertEquals("volume 100", music.last());
        assertFalse(Settings.decode(ui.settings.encode()).roomForPepe);
        assertTrue("settings saved by older versions", Settings.decode(ui.settings.encode().replaceAll("\t[^\t]*$", "")).roomForPepe);
    }
    @Test public void musicMakesRoomWhenPepeIsHalfHeard() {
        ui.halfHeard(); draw(); assertFalse("nothing to turn down", music.commands.contains("volume 15"));
        playSomething(); draw(); ui.halfHeard(); draw();
        assertEquals("volume 15", music.last()); assertTrue(ui.nextRedrawDelay() <= 4010);
        host.now += 4_010; draw(); assertEquals("volume 100", music.last());
        ui.halfHeard(); draw(); assertEquals("a song that sounds like it is not turned down again and again", "volume 100", music.last());
        ui.wakeWord(); host.now += 100; ui.halfHeard(); draw(); assertEquals("volume 15", music.last());
    }
}
