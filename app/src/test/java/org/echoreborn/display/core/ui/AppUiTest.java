package org.echoreborn.display.core.ui;

import org.echoreborn.display.core.assistant.LiveSession;
import org.echoreborn.display.core.assistant.VoicePort;
import org.echoreborn.display.core.music.MusicPort;
import org.echoreborn.display.core.music.TrackState;
import org.echoreborn.display.core.music.Lrc;
import org.echoreborn.display.core.home.LightPort;
import org.echoreborn.display.core.settings.Settings;
import org.echoreborn.display.core.shopping.ShoppingList;
import org.echoreborn.display.core.theme.Palette;
import org.echoreborn.display.core.theme.DisplayCare;
import org.echoreborn.display.core.timers.NamedTimer;
import org.echoreborn.display.core.timers.TimerBook;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

import static org.junit.Assert.*;

/** Drives the real UI through a recording painter: taps, navigation, timing. */
public class AppUiTest {

    /** Records text draws; approximates text width. */
    static final class RecordingPainter implements Painter {
        final List<String> texts = new ArrayList<>();
        final List<float[]> textPos = new ArrayList<>();
        final List<Integer> fillColors=new ArrayList<>();
        final List<float[]> transforms=new ArrayList<>();
        float tx,ty;
        @Override public void fillRect(float l, float t, float r, float b, int c) { fillColors.add(c); }
        @Override public void fillRoundRect(float l, float t, float r, float b, float rad, int c) { }
        @Override public void strokeRoundRect(float l, float t, float r, float b, float rad, float w, int c) { }
        @Override public void line(float x1, float y1, float x2, float y2, float w, int c) { }
        @Override public void circle(float cx, float cy, float r, float w, int c) { }
        @Override public void arc(float cx, float cy, float r, float s, float sw, float w, int c) { }
        @Override public void poly(float[] xy, boolean closed, float w, int c) { }
        @Override public void text(String s, float x, float y, float size, Weight w, int c, int align, float tr) {
            texts.add(s);
            textPos.add(new float[]{x+tx, y+ty, size});
        }
        @Override public float measure(String s, float size, Weight w, float tr) { return s.length() * size * 0.52f; }
        @Override public void save() { transforms.add(new float[]{tx,ty}); }
        @Override public void clip(float l, float t, float r, float b) { }
        @Override public void translate(float dx, float dy) { tx+=dx;ty+=dy; }
        @Override public void restore() { float[] last=transforms.remove(transforms.size()-1);tx=last[0];ty=last[1]; }
        boolean has(String s) { return texts.contains(s); }
    }

    static class FakeHost implements AppUi.Host {
        int room = 100;
        @Override public int musicRoom() { return room; }
        long now;
        int timerSaves, shoppingSaves, settingsSaves;
        String nextText;
        int volume=40,brightness=70,changes;
        @Override public int volumePercent(){return volume;}
        @Override public int brightnessPercent(){return brightness;}
        boolean lit;
        @Override public boolean roomLit(){return lit;}
        @Override public java.util.Map<String,Object> volume(String action,int pc){changes++;volume=action.equals("set")?pc:volume+(action.equals("up")?10:-10);return org.echoreborn.display.core.util.Json.o("ok",true);}
        @Override public java.util.Map<String,Object> brightness(String action,int pc){changes++;brightness=action.equals("set")?pc:brightness+(action.equals("up")?10:-10);return org.echoreborn.display.core.util.Json.o("ok",true);}
        @Override public long now() { return now; }
        @Override public void timersChanged() { timerSaves++; }
        @Override public void shoppingChanged() { shoppingSaves++; }
        @Override public void settingsChanged() { settingsSaves++; }
        @Override public void requestText(String t, String h, String i, AppUi.TextCallback cb) {
            if (nextText != null) cb.onText(nextText);
        }
        @Override public void requestRedraw() { }
        @Override public boolean systemUses24h() { return true; }
        @Override public boolean systemSpanish() { return false; }
        String keyStatus = "";
        int keyEdits, phoneClosed;
        AppUi.PhonePage phone;
        String phoneOpened;
        boolean wakeOn;
        org.echoreborn.display.core.weather.WeatherSnapshot weather;
        @Override public org.echoreborn.display.core.weather.WeatherSnapshot weather() { return weather; }
        @Override public void openPhone(String part) { phoneOpened = part; }
        @Override public void closePhone() { phoneClosed++; }
        @Override public AppUi.PhonePage phone() { return phone; }
        @Override public boolean wakeOn() { return wakeOn; }
        @Override public String geminiKeyStatus() { return keyStatus; }
        @Override public void editGeminiKey() { keyEdits++; }
    }

    private FakeHost host;
    private AppUi ui;
    private RecordingPainter p;

    @Before public void setUp() {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.set(2026, Calendar.DECEMBER, 18, 13, 5, 0);
        c.set(Calendar.MILLISECOND, 0);
        host = new FakeHost();
        host.now = c.getTimeInMillis();
        ui = new AppUi(host, new TimerBook(), new ShoppingList(), new Settings());
        ui.setTimeZone(TimeZone.getTimeZone("UTC"));
        draw();
    }

    private void draw() {
        p = new RecordingPainter();
        ui.tick();
        ui.draw(p, 960, 480);
    }

    /** Taps the centre of the first drawn text equal to label. */
    private void tapText(String label) {
        for (int i = 0; i < p.texts.size(); i++) {
            if (p.texts.get(i).equals(label)) {
                float[] pos = p.textPos.get(i);
                ui.tap(pos[0], pos[1] - pos[2] * 0.3f);
                draw();
                return;
            }
        }
        fail("no text '" + label + "' on screen " + ui.screen() + ": " + p.texts);
    }

    @Test public void homeShowsClockDateAndNav() {
        assertTrue(p.has("13:05"));
        assertTrue(p.has("Friday 18 December"));
        for (String s : new String[]{"Music", "Devices", "Ask", "Timers", "Kitchen"}) assertTrue(s, p.has(s));
        // Five destinations and one shortcut; everything else is one step further in.
        for (String s : new String[]{"Lights", "Weather forecast", "List", "Cook", "Controls"}) assertFalse(s, p.has(s));
    }

    @Test public void navigateToEachDestinationAndBack() {
        String[] labels = {"Music", "Devices", "Ask", "Timers", "Kitchen"};
        AppUi.Screen[] screens = {AppUi.Screen.MUSIC, AppUi.Screen.LIGHTS, AppUi.Screen.VOICE,
                AppUi.Screen.TIMERS, AppUi.Screen.KITCHEN};
        for (int i = 0; i < labels.length; i++) {
            tapText(labels[i]);
            assertEquals(screens[i], ui.screen());
            ui.tap(48, 54); // back chevron
            draw();
            assertEquals(AppUi.Screen.HOME, ui.screen());
        }
    }

    @Test public void presetStartsTimerAndCountdownTicksPerSecond() {
        tapText("Timers");
        assertTrue(p.has("No timers running"));
        assertEquals("only the clock: next redraw at the minute", 60_020, ui.nextRedrawDelay());
        tapText("Pasta · 12 min");
        assertEquals(1, ui.timers.all().size());
        assertEquals("Pasta", ui.timers.all().get(0).name);
        assertTrue(host.timerSaves > 0);
        assertTrue(ui.nextRedrawDelay() <= 1010);
        // Note the countdown text drawn digit by digit (tabular), so check pieces.
        assertTrue(p.has("Pasta  ·  ready at 13:17"));
    }

    @Test public void newTimerFlow() {
        tapText("Timers");
        tapText("New");
        assertEquals(AppUi.Screen.NEW_TIMER, ui.screen());
        tapText("Rice");
        tapText("+5");
        tapText("Start");
        assertEquals(AppUi.Screen.TIMERS, ui.screen());
        NamedTimer t = ui.timers.all().get(0);
        assertEquals("Rice", t.name);
        assertEquals((18 + 5) * 60_000L, t.durationMs);
    }

    @Test public void customTimerName() {
        ui.show(AppUi.Screen.NEW_TIMER);
        draw();
        host.nextText = "Garlic bread";
        tapText("Custom…");
        tapText("+10");
        tapText("Start");
        assertEquals("Garlic bread", ui.timers.all().get(0).name);
    }

    @Test public void ringingOverlayTakesOverAndStopClears() {
        ui.timers.start("Pasta", 60_000, host.now);
        ui.timers.start("Eggs", 60_000, host.now);
        host.now += 60_000;
        draw();
        assertTrue(p.has("Pasta · Eggs"));
        assertTrue(p.has("Time's up"));
        // Navigation is unavailable while ringing.
        assertFalse(p.has("Music"));
        tapText("Stop");
        assertFalse(ui.timers.anyRinging());
        assertTrue(ui.timers.isEmpty());
        assertTrue(p.has("Music"));
    }

    @Test public void plusOneMinuteRestartsRingingTimers() {
        ui.timers.start("Pasta", 60_000, host.now);
        host.now += 60_000;
        draw();
        tapText("+1 min");
        assertFalse(ui.timers.anyRinging());
        assertEquals(60_000, ui.timers.all().get(0).remaining(host.now));
    }

    @Test public void idleReturnsToClockExceptTimersWithRunningCountdown() {
        ui.show(AppUi.Screen.SHOPPING);
        host.now += 61_000;
        draw();
        assertEquals(AppUi.Screen.HOME, ui.screen());

        ui.timers.start("Oven", 45 * 60_000L, host.now);
        ui.show(AppUi.Screen.TIMERS);
        host.now += 5 * 60_000;
        draw();
        assertEquals("running countdown stays visible", AppUi.Screen.TIMERS, ui.screen());
    }

    @Test public void shoppingAddToggleClear() {
        tapText("Kitchen");
        assertTrue(p.has("The list is empty"));
        tapText("Shopping list");
        assertEquals(AppUi.Screen.SHOPPING, ui.screen());
        host.nextText = "Leche, plátanos";
        tapText("Add");
        assertEquals(2, ui.shopping.all().size());
        tapText("Leche");
        assertTrue(ui.shopping.find("leche").purchased);
        tapText("Clear");
        assertEquals(1, ui.shopping.all().size());
        assertEquals("Plátanos", ui.shopping.all().get(0).text);
        ui.tap(48, 54); draw();
        assertEquals("back goes to the kitchen, not the clock", AppUi.Screen.KITCHEN, ui.screen());
        assertTrue(p.has("Plátanos"));
    }

    @Test public void settingsChangeThemeAndLanguage() {
        ui.show(AppUi.Screen.SETTINGS);
        draw();
        tapText("Screen");
        tapText("Night");
        assertEquals(Palette.NIGHT, ui.palette().id);
        tapText("General");
        tapText("Español");
        assertTrue(ui.i18n().spanish);
        assertTrue(p.has("Ajustes"));
        assertTrue(host.settingsSaves >= 2);
    }

    @Test public void automaticThemeFollowsClock() {
        assertEquals(Palette.DAY, ui.palette().id);
        host.now += 10 * 3600_000L; // 23:05
        assertEquals(Palette.NIGHT, ui.palette().id);
    }

    @Test public void typedCommandsRouteLocally() {
        assertEquals("Pasta timer set for 12 min", ui.runCommand("Set a pasta timer for 12 minutes"));
        assertEquals("Pasta has 12 min left", ui.runCommand("How long is left on the pasta?"));
        assertEquals("Añadido a la compra: Leche", ui.runCommand("añade leche a la lista de la compra"));
        assertEquals("Pasta cancelado", ui.runCommand("cancela el temporizador de la pasta"));
        assertTrue(ui.timers.isEmpty());
        assertEquals("I can't find that timer", ui.runCommand("cancel the oven timer"));
    }

    @Test public void twelveHourClock() {
        ui.settings.clock = Settings.Clock.H12;
        host.now += 6 * 3600_000L; // 19:05
        draw();
        assertTrue(p.has("7:05"));
        assertTrue(p.has("pm"));
    }

    static final class FakeVoice implements VoicePort {
        boolean configured = true;
        LiveSession.State state = LiveSession.State.OFF;
        int starts, stops;
        @Override public boolean configured() { return configured; }
        @Override public LiveSession.State state() { return state; }
        @Override public String userText() { return ""; }
        @Override public String replyText() { return ""; }
        @Override public String error() { return ""; }
        @Override public void start() { starts++; state = LiveSession.State.LISTENING; }
        @Override public void stop() { stops++; state = LiveSession.State.OFF; }
        @Override public void sendText(String text) { }
    }

    static class FakeMusic implements MusicPort {
        String title = "", artist = "";
        int pauses;
        TrackState observed=TrackState.EMPTY;
        boolean lyricsVisible;
        @Override public TrackState track(){return observed;}
        @Override public void setLyricsVisible(boolean v){lyricsVisible=v;}
        @Override public Lrc lyrics(){return Lrc.parse("[00:01]A demonstration line");}
        @Override public boolean available() { return true; }
        @Override public String appName() { return "Spotify"; }
        @Override public boolean playSong(String t, String a) { title = t; artist = a; return true; }
        @Override public void play() { }
        @Override public void pause() { pauses++; }
        @Override public void next() { }
        @Override public void previous() { }
        @Override public String lastRequest() { return artist.isEmpty() ? title : title + " — " + artist; }
    }

    @Test public void homeMicStartsGeminiAndConversationKeepsScreenOpen() {
        FakeVoice v = new FakeVoice();
        ui.setVoice(v);
        draw();
        tapText("Ask");
        assertEquals(AppUi.Screen.HOME, ui.screen());
        assertEquals(1, v.starts);
        assertTrue(p.has("Listening…"));
        host.now += 5 * 60_000; // idle, but a live conversation keeps the screen
        draw();
        assertEquals(AppUi.Screen.HOME, ui.screen());
        assertTrue(p.has("Pepe"));
        ui.tap(788, 150);
        draw();
        assertTrue(v.stops >= 1);
    }

    @Test public void jarvisOverlayReturnsToMusicAndBlocksUnderlyingTouches(){
        FakeVoice v=new FakeVoice(); ui.setVoice(v);
        ui.show(AppUi.Screen.MUSIC);draw();
        ui.talk();draw();assertTrue(p.has("Pepe"));assertEquals(AppUi.Screen.MUSIC,ui.screen());
        ui.tap(70,48);draw();assertEquals(AppUi.Screen.MUSIC,ui.screen());
        v.state=LiveSession.State.SPEAKING;draw();assertTrue(p.has("Speaking"));
        v.state=LiveSession.State.OFF;draw();assertFalse(p.has("Pepe"));assertEquals(AppUi.Screen.MUSIC,ui.screen());
    }

    @Test public void unconfiguredVoiceLeadsToSettingsAndKeyEntry() {
        FakeVoice v = new FakeVoice();
        v.configured = false;
        ui.setVoice(v);
        draw();
        tapText("Ask");
        assertEquals(0, v.starts);
        assertTrue(p.has("Gemini isn't set up yet"));
        host.phone = new AppUi.PhonePage("http://192.168.1.9:40000/#0123456789AB", "192.168.1.9:40000", "0123-4567-89AB", "");
        tapText("Set up");
        assertEquals(AppUi.Screen.PHONE, ui.screen());
        assertEquals("", host.phoneOpened);
        assertTrue(p.has("0123-4567-89AB"));
        tapText("Pepe, the assistant");
        assertEquals("the keyboard on the display still works", 1, host.keyEdits);
        host.now += 5 * 60_000; draw();
        assertEquals("stays while the phone is being used", AppUi.Screen.PHONE, ui.screen());
        host.phone = null; draw();
        assertEquals("closes with the page", AppUi.Screen.HOME, ui.screen());
        assertTrue(ui.settings.welcomed);
    }

    @Test public void backgroundControlsStayInMusicAndSetupIsExplicit() {
        int[] counts = new int[3];
        FakeMusic m=new FakeMusic() {
            @Override public void openProviderSetup(){ counts[0]++; }
            @Override public void play(){ counts[1]++; }
            @Override public boolean volumeAvailable(){return true;}
            @Override public void adjustVolume(boolean up){counts[2]+=up?1:-1;}
        };
        ui.setMusic(m); ui.show(AppUi.Screen.MUSIC); draw();
        assertFalse(p.has("Sign in to Spotify"));
        tapText("Play");
        assertEquals(1,counts[1]);
        m.observed=new TrackState("Real title","Artist","",120000,20000,true,false);
        draw(); tapText("+"); assertEquals(1,counts[2]);
        tapText("−"); assertEquals(0,counts[2]);
        ui.tap(480,314);draw();assertEquals(1,m.pauses);
        tapText("Setup");assertTrue(p.has("Sign in to Spotify"));
        tapText("Back to music");assertTrue(p.has("Real title"));
        assertEquals(0,counts[0]);assertEquals(AppUi.Screen.MUSIC,ui.screen());
    }

    @Test public void unavailableFreeSessionStaysInDisplay() {
        ui.setMusic(new FakeMusic(){
            @Override public boolean supportsSongRequest(){return false;}
            @Override public boolean canControl(){return false;}
            @Override public void openProviderSetup(){fail("Unexpected handoff");}
        });
        ui.show(AppUi.Screen.MUSIC); draw();
        assertFalse(p.has("Request a song"));
        assertFalse(p.has("Play"));
        assertTrue(p.has("Spotify is not accepting song requests"));
        assertEquals(AppUi.Screen.MUSIC,ui.screen());
    }

    @Test public void musicScreenAndTypedSongRequests() {
        FakeMusic m = new FakeMusic();
        ui.setMusic(m);
        draw();
        tapText("Music");
        assertTrue(p.has("Nothing requested yet"));
        host.nextText = "Mediterráneo de Joan Manuel Serrat";
        tapText("Request a song");
        assertEquals("Mediterráneo", m.title);
        assertEquals("Joan Manuel Serrat", m.artist);
        assertTrue(p.has("Mediterráneo — Joan Manuel Serrat"));

        assertEquals("Asking Spotify for Wonderwall — Oasis", ui.runCommand("play Wonderwall by Oasis"));
        assertEquals("Hecho", ui.runCommand("para la música"));
        assertEquals(1, m.pauses);
    }

    @Test public void rendersObservedTrackAndKeepsLyricsWhilePlaying() {
        FakeMusic m=new FakeMusic();m.playSong("Requested title","Requested artist");
        m.observed=new TrackState("Observed song","Observed artist","Album",180000,2000,true,false);
        ui.setMusic(m);ui.show(AppUi.Screen.MUSIC);draw();
        assertTrue(p.has("Observed song"));assertFalse(p.has("Requested title"));
        assertEquals(1000L,ui.nextRedrawDelay());
        tapText("Lyrics");assertTrue(m.lyricsVisible);assertEquals(500L,ui.nextRedrawDelay());
        assertTrue(p.has("A demonstration line"));
        host.now+=120000;draw();assertEquals(AppUi.Screen.MUSIC,ui.screen());
        m.observed=new TrackState("Next song","Next artist","Album",160000,1000,true,false);
        draw();assertTrue(p.has("Next song — Next artist"));
    }

    @Test public void lightsUseObservedStatesAndSendExplicitDesiredState() {
        final String[] requested={""};
        ui.setLights(new LightPort(){
            @Override public boolean configured(){return true;}
            @Override public java.util.List<Light> lights(){return java.util.Collections.singletonList(new Light("light.kitchen","Kitchen","on"));}
            @Override public void set(String id,boolean on){requested[0]=id+":"+on;}
        });
        ui.show(AppUi.Screen.LIGHTS);draw();
        assertTrue(p.has("Kitchen"));assertTrue(p.has("On"));
        ui.tap(150,220);draw();assertEquals("light.kitchen:false",requested[0]);assertTrue(p.has("On"));
    }

    @Test public void songRequestsWithoutSpotifySayWhatIsNeeded() {
        assertEquals("Install Spotify (free) to request songs", ui.runCommand("play Wonderwall by Oasis"));
        tapText("Music");
        assertTrue(p.has("Spotify isn't installed"));
    }
    @Test public void cookingRetainsStepAndUpdatesFromVoiceTool(){
        ui.importRecipe(org.echoreborn.display.core.recipe.Recipe.parse(
            org.echoreborn.display.core.recipe.RecipeTest.SAMPLE));
        draw();assertTrue("what is needed comes first",p.has("3 huevos"));
        tapText("Start cooking");assertTrue(p.has("Pela las patatas."));assertTrue(p.has("Step 1 / 2"));
        host.now+=300000;draw();assertEquals(AppUi.Screen.RECIPE,ui.screen());
        assertEquals(true,ui.recipeAction("next").get("ok"));draw();
        assertTrue(p.has("Bate los huevos."));assertTrue(p.has("Step 2 / 2"));
        assertEquals(false,ui.recipeAction("next").get("ok"));
        ui.recipeAction("ingredients");draw();assertTrue(p.has("3 huevos"));
    }

    @Test public void displayCareShiftsClockAndNavAndDimsWithoutExtraPolling(){
        float initialX=p.textPos.get(p.texts.indexOf("Ask"))[0];
        host.now+=DisplayCare.DIM_AFTER_MS-500;
        draw();assertEquals(DisplayCare.Mode.NORMAL,ui.displayMode());
        assertEquals(500,ui.nextRedrawDelay());
        host.now+=500;draw();
        assertEquals(DisplayCare.Mode.DIM,ui.displayMode());
        assertEquals(initialX+3,p.textPos.get(p.texts.indexOf("Ask"))[0],0.01f);
        assertTrue(ui.nextRedrawDelay()>59_000);
        tapText("Kitchen");
        assertEquals(AppUi.Screen.KITCHEN,ui.screen());
        assertEquals(DisplayCare.Mode.NORMAL,ui.displayMode());
    }
    @Test public void blankNightTakesOneWakeTapWithoutNavigating(){
        ui.settings.themeOverride=Palette.NIGHT;ui.settings.blankNight=true;
        host.now+=DisplayCare.BLANK_AFTER_MS;draw();
        assertEquals(DisplayCare.Mode.BLANK,ui.displayMode());
        assertTrue(p.texts.isEmpty());assertEquals(Integer.valueOf(0xff000000),p.fillColors.get(0));
        ui.onDown(810,400);draw();assertEquals(DisplayCare.Mode.NORMAL,ui.displayMode());
        ui.onUp(810,400);draw();assertEquals(AppUi.Screen.HOME,ui.screen());
        tapText("Kitchen");assertEquals(AppUi.Screen.KITCHEN,ui.screen());
    }
    @Test public void lightsOnMakesNightReadableAndNeverBlank(){
        ui.settings.themeOverride=Palette.NIGHT;ui.settings.blankNight=true;host.lit=true;
        assertSame(Palette.NIGHT_LIT,ui.palette());
        host.now+=2*DisplayCare.BLANK_AFTER_MS;draw();assertEquals(DisplayCare.Mode.DIM,ui.displayMode());assertFalse(p.texts.isEmpty());
        host.lit=false;draw();assertEquals(DisplayCare.Mode.BLANK,ui.displayMode());
        host.lit=true;draw();assertEquals(DisplayCare.Mode.DIM,ui.displayMode());
        ui.settings.themeOverride=Palette.DAY;assertSame(Palette.get(Palette.DAY),ui.palette());
    }
    @Test public void detectedWakeWordAndTimerAlarmRevealBlankScreen(){
        ui.settings.themeOverride=Palette.NIGHT;ui.settings.blankNight=true;
        FakeVoice v=new FakeVoice();ui.setVoice(v);
        host.now+=DisplayCare.BLANK_AFTER_MS;draw();assertEquals(DisplayCare.Mode.BLANK,ui.displayMode());
        ui.talk();draw();assertTrue(p.has("Pepe"));assertEquals(DisplayCare.Mode.NORMAL,ui.displayMode());assertEquals(1,v.starts);
        v.stop();draw();host.now+=DisplayCare.BLANK_AFTER_MS;draw();
        assertEquals(DisplayCare.Mode.BLANK,ui.displayMode());
        ui.timers.start("Chicken",60_000,host.now-60_000);draw();
        assertEquals(DisplayCare.Mode.NORMAL,ui.displayMode());assertTrue(p.has("Time's up"));
    }
    @Test public void timerOrRecipeAndDayDoNotBlank(){
        ui.settings.blankNight=true;
        host.now+=DisplayCare.BLANK_AFTER_MS;draw();assertEquals(DisplayCare.Mode.DIM,ui.displayMode());
        ui.settings.themeOverride=Palette.NIGHT;
        NamedTimer t=ui.timers.start("Oven",60*60_000,host.now);draw();
        host.now+=DisplayCare.BLANK_AFTER_MS;draw();assertEquals(DisplayCare.Mode.NORMAL,ui.displayMode());
        ui.timers.pause(t.id,host.now);host.now+=DisplayCare.BLANK_AFTER_MS;draw();
        assertEquals(DisplayCare.Mode.NORMAL,ui.displayMode());
        ui.show(AppUi.Screen.RECIPE);host.now+=DisplayCare.BLANK_AFTER_MS;draw();assertEquals(DisplayCare.Mode.NORMAL,ui.displayMode());
    }
    @Test public void missingSpotifyOffersExplicitInstallAndHonestFailure(){
        ui.show(AppUi.Screen.MUSIC);draw();
        assertTrue(p.has("Spotify isn't installed"));
        tapText("Install Spotify");
        assertTrue(p.has("Google Play is unavailable on this device."));
        assertEquals(AppUi.Screen.MUSIC,ui.screen());
    }

    @Test public void displayCareSettingsCanBeReachedAndChanged(){
        ui.show(AppUi.Screen.SETTINGS);draw();tapText("Screen");
        ui.onDown(470,453);ui.onMove(470,420);ui.onMove(470,380);ui.onUp(470,380);draw();
        assertTrue(p.has("Display care"));assertTrue(p.has("Night screen"));
        tapText("Off");assertFalse(ui.settings.displayCare);
        tapText("Blank");assertTrue(ui.settings.blankNight);
        assertTrue(host.settingsSaves>=2);
    }
    @Test public void pepeAndTouchUseMusicAndDeviceTools(){
        String[] sent={""};
        ui.setMusic(new FakeMusic(){
            @Override public boolean playMusic(String query,boolean named){sent[0]=(named?"list:":"mix:")+query;return true;}
            @Override public void openProviderSetup(){fail("External activity");}
        });
        ui.show(AppUi.Screen.MUSIC);draw();
        for(String label:new String[]{"Spanish guitar","Chill house","Christmas"}){
            tapText("Mixes & playlists");tapText(label);
            assertEquals("mix:"+label,sent[0]);
            assertEquals(AppUi.Screen.MUSIC,ui.screen());
        }
        tapText("Mixes & playlists");host.nextText="Kitchen";tapText("Named playlist");
        assertEquals("list:Kitchen",sent[0]);
        org.echoreborn.display.core.assistant.HouseholdTools tools=
            new org.echoreborn.display.core.assistant.HouseholdTools(ui.household());
        tools.execute("play_music",java.util.Map.of("query","Spanish guitar","kind","mix"));
        assertEquals("mix:Spanish guitar",sent[0]);
        tools.execute("set_volume",java.util.Map.of("action","up"));
        assertEquals(50,host.volume);
        tools.execute("set_brightness",java.util.Map.of("action","down"));
        assertEquals(60,host.brightness);
        assertEquals(false,tools.execute("set_volume",java.util.Map.of("action","set")).get("ok"));
        assertEquals(50,host.volume);
    }

    @Test public void quickControlsReachableAndWork(){
        ui.tap(910,50);draw();assertEquals(AppUi.Screen.CONTROLS,ui.screen());
        draw();assertTrue(p.has("40%"));assertTrue(p.has("70%  ·  Time of day"));
        ui.tap(882,168);draw();assertTrue(p.has("50%"));
        ui.tap(960*.38f+30,292);draw();assertTrue(p.has("60%  ·  Time of day"));
        tapText("All settings");assertEquals(AppUi.Screen.SETTINGS,ui.screen());
        ui.tap(48,54);draw();assertEquals(AppUi.Screen.CONTROLS,ui.screen());
        ui.onBack();draw();assertEquals(AppUi.Screen.HOME,ui.screen());
    }

    @Test public void levelsSlideAndTapWithoutFloodingTheDevice(){
        float from=960*.38f+92,to=960-56-92;
        ui.show(AppUi.Screen.CONTROLS);draw();
        ui.tap(to,168);draw();assertEquals("a tap goes straight there",100,host.volume);
        host.changes=0;
        ui.onDown(to,168);for(float x=to;x>=from-60;x-=2){ui.onMove(x,168);draw();}ui.onUp(from-60,168);draw();
        assertEquals("sliding off the end is silence",0,host.volume);
        assertTrue("one change for each tenth, not for each movement: "+host.changes,host.changes<=11);
        ui.tap(from,292);draw();assertEquals("never slid down to a black screen",10,host.brightness);
        ui.onMove(to,292);assertEquals("nothing moves once the finger is lifted",10,host.brightness);
        FakeVoice v=new FakeVoice();ui.setVoice(v);v.state=LiveSession.State.SPEAKING;draw();
        ui.tap(to,168);assertEquals("not through Pepe",0,host.volume);
    }

    @Test public void aTimerOnItsOwnIsLargeAndKeepsItsSize(){
        ui.timers.start("Pasta",12*60_000,host.now);draw();
        float one=size("12:00");assertTrue("readable across a kitchen: "+one,one>=80);
        host.now+=61_000;draw();assertEquals(one,size("10:59"),0);
        ui.timers.start("Roast",3*3600_000,host.now);draw();
        assertTrue(size("10:59")<one);
    }
    /** Countdowns are drawn a digit at a time; the size of the first digit after the timer's name. */
    private float size(String clock){
        for(int i=0;i+clock.length()<=p.texts.size();i++){
            StringBuilder b=new StringBuilder();
            for(int k=0;k<clock.length();k++)b.append(p.texts.get(i+k));
            if(b.toString().equals(clock))return p.textPos.get(i)[2];
        }
        fail("no countdown "+clock+": "+p.texts);return 0;
    }

    @Test public void tapAnywhereClosesPepeWithoutPressingWhatIsUnderneath(){
        for(float[] at:new float[][]{{120,400},{480,260},{900,60}}){
            FakeVoice v=new FakeVoice();ui.setVoice(v);ui.show(AppUi.Screen.HOME);draw();
            ui.talk();v.state=LiveSession.State.SPEAKING;draw();
            assertTrue(p.has("Tap anywhere to close"));
            ui.tap(at[0],at[1]);draw();
            assertEquals(1,v.stops);assertFalse(p.has("Pepe"));
            assertEquals(AppUi.Screen.HOME,ui.screen());
        }
    }

    @Test public void homeShowsWhatIsPlayingThenReturnsToWeather(){
        FakeMusic m=new FakeMusic();ui.setMusic(m);
        m.observed=new TrackState("Observed song","Observed artist","Album",180000,2000,true,false);
        draw();
        assertTrue(p.has("Observed song"));assertTrue(p.has("Observed artist"));
        assertTrue("weather is still one tap away",p.has("Weather"));
        ui.tap(960*.63f+30+82,262);draw();assertEquals("pause from the clock",1,m.pauses);
        tapText("Observed song");assertEquals(AppUi.Screen.MUSIC,ui.screen());
        m.observed=new TrackState("Observed song","Observed artist","Album",180000,2000,false,false);
        ui.show(AppUi.Screen.HOME);host.now+=5*60_000;draw();assertTrue(p.has("Observed song"));
        host.now+=6*60_000;draw();assertFalse("a long-paused song gives the space back",p.has("Observed song"));
        tapText("Weather");assertEquals(AppUi.Screen.WEATHER,ui.screen());
    }

    @Test public void timersKeepPriorityOverMusicOnHome(){
        FakeMusic m=new FakeMusic();ui.setMusic(m);
        m.observed=new TrackState("Observed song","Observed artist","Album",180000,2000,true,false);
        ui.timers.start("Pasta",12*60_000,host.now);ui.timers.start("Eggs",7*60_000,host.now);draw();
        assertTrue(p.has("Eggs"));assertTrue(p.has("Observed song"));assertTrue("the second timer is counted",p.has("+1"));
        tapText("Eggs");assertEquals(AppUi.Screen.TIMERS,ui.screen());
    }

    @Test public void devicesShowPlugsOfflineAndPendingHonestly(){
        final String[] requested={""};final boolean[] waiting={false};
        ui.setLights(new LightPort(){
            @Override public boolean configured(){return true;}
            @Override public Boolean requested(String id){return waiting[0]&&id.equals("tp:plug")?Boolean.TRUE:null;}
            @Override public java.util.List<Light> lights(){return java.util.Arrays.asList(
                new Light("sl:lamp","Lamp","on",false,"Smart Life"),new Light("tp:plug","Coffee machine","off",true,"Tapo"),
                new Light("tp:gone","Garden","unavailable",false,"Tapo"));}
            @Override public void set(String id,boolean on){requested[0]=id+":"+on;waiting[0]=true;}
        });
        tapText("Devices");
        assertTrue(p.has("Lamp"));assertTrue(p.has("Coffee machine"));assertTrue(p.has("Offline"));
        tapText("Coffee machine");
        assertEquals("tp:plug:true",requested[0]);
        assertTrue("asked for, not claimed as done",p.has("Turning on…"));
        requested[0]="";tapText("Coffee machine");tapText("Garden");
        assertEquals("no repeat while waiting, nothing sent to an offline device","",requested[0]);
    }

    @Test public void unconnectedDevicesOfferBothApps(){
        int[] taps=new int[2];
        FakeHost h=new FakeHost(){
            @Override public void setupSmartLife(){taps[0]++;}
            @Override public void setupTapo(){taps[1]++;}
        };
        h.now=host.now;host=h;ui=new AppUi(h,new TimerBook(),new ShoppingList(),new Settings());draw();
        tapText("Devices");tapText("Connect Smart Life");tapText("Connect Tapo");
        assertArrayEquals(new int[]{1,1},taps);
    }
}
