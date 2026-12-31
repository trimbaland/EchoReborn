package org.echoreborn.display.core.ui;

import org.echoreborn.display.core.assistant.HouseholdTools;
import org.echoreborn.display.core.assistant.LiveSession;
import org.echoreborn.display.core.assistant.VoicePort;
import org.echoreborn.display.core.music.MusicPort;
import org.echoreborn.display.core.music.TrackState;
import org.echoreborn.display.core.music.SpotifyProtocol;
import org.echoreborn.display.core.music.Lrc;
import org.echoreborn.display.core.music.YouTube;
import org.echoreborn.display.core.music.YouTubeSession;
import org.echoreborn.display.core.home.LightPort;
import org.echoreborn.display.core.recipe.Recipe;
import org.echoreborn.display.core.recipe.CookSession;
import org.echoreborn.display.core.recipe.RecipeBook;
import org.echoreborn.display.core.recipe.StepTimes;
import org.echoreborn.display.core.music.Radio;
import org.echoreborn.display.core.setup.Qr;
import org.echoreborn.display.core.weather.RainOutlook;
import org.echoreborn.display.core.util.Json;
import org.echoreborn.display.core.wake.HalfHeard;
import org.echoreborn.display.core.weather.WeatherSnapshot;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.echoreborn.display.core.settings.Settings;
import org.echoreborn.display.core.shopping.ShoppingList;
import org.echoreborn.display.core.theme.Colors;
import org.echoreborn.display.core.theme.DisplayCare;
import org.echoreborn.display.core.theme.Palette;
import org.echoreborn.display.core.theme.ThemeSchedule;
import org.echoreborn.display.core.timers.Durations;
import org.echoreborn.display.core.timers.NamedTimer;
import org.echoreborn.display.core.timers.Repeat;
import org.echoreborn.display.core.timers.TimerBook;
import org.echoreborn.display.core.voice.Command;
import org.echoreborn.display.core.voice.CommandParser;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.IntConsumer;

/**
 * The whole interface: state, navigation, drawing and touch handling. Pure
 * Java; the Android layer supplies a {@link Painter}, touch events and a
 * {@link Host} for persistence, alarms and text entry.
 *
 * Layout is in logical pixels: 480 tall, width = screen aspect x 480
 * (960 on the Echo Show 5).
 */
public final class AppUi {

    public interface Host {
        long now();
        /** Monotonic clock for display inactivity; test hosts may use their fake clock. */
        default long elapsed() { return now(); }
        /** Persist timers, reschedule alarms, start/stop the alarm sound as needed. */
        void timersChanged();
        void shoppingChanged();
        /** Persist settings and re-apply brightness. */
        void settingsChanged();
        void requestText(String title, String hint, String initial, TextCallback cb);
        void requestRedraw();
        boolean systemUses24h();
        boolean systemSpanish();
        /** "Not set" or a masked hint such as "••••a1b2". Never the key itself. */
        String geminiKeyStatus();
        /** Opens secure entry for the Gemini API key. */
        void editGeminiKey();
        default String wakeStatus() { return "Off"; }
        default WeatherSnapshot weather(){return null;}
        default String weatherStatus(){return "";}
        default void refreshWeather(boolean force){}
        default void configureWake() {}
        /** Pepe's voices as "British, Spanish", or why they are not in use. */
        default String voicesStatus() { return ""; }
        default void chooseVoice() {}
        default void setupSmartLife() {}
        default void setupTapo() {}
        default void setupYouTube() {}
        /** Plays a known video without a key, to see how this device copes. */
        default void testVideo() {}
        /** Where the visible YouTube player sits, in logical pixels; all zero hides it. Nothing is ever drawn over it. */
        default void placePlayer(float l,float t,float r,float b) {}
        /** Installed version, so a field test always names the build it ran on. */
        default String appVersion(){return "";}
        /** The chosen sound could not be applied here. */
        default boolean soundFailed(){return false;}
        default int volumePercent(){return -1;}
        /** How loud our own music may play, out of 100 under the device volume, for the wake word to be heard over it. */
        default int musicRoom(){return 100;}
        default int brightnessPercent(){return 60;}
        default boolean ambientBrightness(){return false;}
        /** The lights are on in the room, or nothing can say. Only night looks at this. */
        default boolean roomLit(){return false;}
        default String controlsError(){return "";}
        default Map<String,Object> volume(String action,int percent){return Json.o("ok",false,"error","Unavailable");}
        default Map<String,Object> brightness(String action,int percent){return Json.o("ok",false,"error","Unavailable");}
        /** Opens the page for phones at one of its parts ("recipe"), or the whole of it (""). */
        default void openPhone(String part) {}
        default void closePhone() {}
        /** How many phones can share here without a code. */
        default int linkedPhones() { return 0; }
        default void managePhones() {}
        /** What the open page is, or null while it is closed. */
        default PhonePage phone() { return null; }
        default void recipesChanged() {}
        /** The wake word is being listened for right now, or would be with an alarm ringing. */
        default boolean wakeOn() { return false; }
        default void recipeChanged(Recipe r,int index) {}
        default void readRecipe(String text,String language) {}
        default void stopRecipeSpeech() {}
        default void releaseRecipeSpeech() { stopRecipeSpeech(); }
    }

    /** The page a phone can open while its code is on the screen. */
    public static final class PhonePage {
        public final String link, address, code, said;
        /** @param link everything for the camera, or "" when the display is not on Wi-Fi; @param said the latest thing it received */
        public PhonePage(String link, String address, String code, String said) { this.link = link; this.address = address; this.code = code; this.said = said; }
    }

    public interface TextCallback { void onText(String text); }

    public enum Screen { HOME, TIMERS, NEW_TIMER, SHOPPING, SETTINGS, MUSIC, LIGHTS, VOICE, RECIPE, WEATHER, CONTROLS, KITCHEN, RECIPES, PHONE }

    // ------------------------------------------------------------------ state

    public final TimerBook timers;
    public final ShoppingList shopping;
    public final Settings settings;
    private final Host host;

    private Screen screen = Screen.HOME;
    private boolean libraryMode;
    private int libraryTab,libraryPage;
    private float W = 960, H = 480;
    private TimeZone timeZone = TimeZone.getDefault();

    private final List<Hit> hits = new ArrayList<>();
    private Hit pressed;
    private float downX, downY;
    private boolean dragging;
    private final float[] scroll = new float[Screen.values().length];
    private final float[] maxScroll = new float[Screen.values().length];
    private long lastInteraction;
    private final long displayStartedAt;
    private long lastDisplayActivity;
    private DisplayCare.Mode displayMode=DisplayCare.Mode.NORMAL;
    private boolean consumeWakeTouch, gestureActive;
    private int homeShiftIndex;
    private float hitOffsetX,hitOffsetY;

    private String draftName = "";
    private long draftSeconds = 0;
    private String voiceResult = "";
    private boolean voiceOk;
    private boolean overlayVisible;
    private long overlayErrorAt = -1;
    private VoicePort voice = VoicePort.NONE;
    private MusicPort music = MusicPort.NONE;
    private LightPort lights = LightPort.NONE;
    private final CookSession cook = new CookSession();
    private boolean ingredientsMode;
    private boolean lyricsMode;
    private String lyricsTrack = "";
    /** Spotify's words are wanted as soon as it reports a song. */
    private boolean lyricsAsked;
    private boolean musicInstallFailed, musicSetup, mixMenu;
    /** Keeps a paused song on the clock for a while, then gives the space back to the weather. */
    private static final long PAUSED_ON_HOME_MS=10*60_000;
    private long lastPlayingAt=-1;
    /** Width kept free on the right of other screens while a video is loaded; the player itself is 200 square. */
    static final float DOCK=224;
    private boolean browse, docked, hadVideo;
    private final HalfHeard halfHeard = new HalfHeard();
    private boolean radioMode;
    private int settingsTab;
    private RecipeBook book = new RecipeBook();
    private Recipe deleting;
    private String phonePart = "";
    private boolean phoneOpened, readyBefore;
    /** When what the page was opened for was finished, or -1. */
    private long phoneDoneAt = -1;
    /** Long enough to read "Songs are ready" before the songs take its place. */
    private static final long PHONE_DONE_MS = 5000;
    /** The shopping list as a code to scan, and the last one drawn. */
    private boolean listCode, listAsText;
    private String qrText = "";
    private Qr qr;
    private int qrItems;
    private String notice = "";
    private long noticeFrom, noticeUntil;
    /** Anywhere but on the clock it would be in the way of the buttons along the top, so there it is brief. */
    private boolean noticed(long now) { return now >= noticeFrom && now < (screen == Screen.HOME ? noticeUntil : Math.min(noticeUntil, noticeFrom + 5000)); }
    private long ringingSince = -1;
    private boolean draftAtTime;
    private long draftAt;

    static final float PAD = 56;
    static final float HEADER = 100;
    static final float MIN_TARGET = 64;

    private static final int[] PRESET_MINUTES = {12, 18, 7, 45, 4, 30};

    public AppUi(Host host, TimerBook timers, ShoppingList shopping, Settings settings) {
        this.host = host;
        this.timers = timers;
        this.shopping = shopping;
        this.settings = settings;
        this.lastInteraction = host.now();
        this.displayStartedAt=this.lastDisplayActivity=host.elapsed();
    }

    public Screen screen() { return screen; }

    /** Foreground resume and real interactions restart the care countdown. */
    public void displayActivity(){lastDisplayActivity=host.elapsed();}
    public DisplayCare.Mode displayMode(){return displayMode;}
    /** A YouTube video is loaded and must stay visible. */
    private boolean video(){YouTubeSession y=music.youtube();return y!=null&&y.alive();}
    /** Milliseconds since anyone used the display. */
    public long sinceTouched(){return displayIdle();}
    private long displayIdle(){return Math.max(0,host.elapsed()-lastDisplayActivity);}
    private boolean careEligible(){
        if(screen!=Screen.HOME || overlayVisible || voiceActive() || timers.anyRinging() || gestureActive || video()) return false;
        // Preserve every running or paused cooking timer; finished acknowledged timers do not block care.
        for(NamedTimer t:timers.all()) if(t.state!=NamedTimer.State.DONE&&!t.reminder)return false;
        return true;
    }

    public void setVoice(VoicePort v) { voice = v == null ? VoicePort.NONE : v; }

    public void setMusic(MusicPort m) { music = m == null ? MusicPort.NONE : m; }

    public void setLights(LightPort value) { lights = value == null ? LightPort.NONE : value; }

    public MusicPort music() { return music; }
    public void restoreRecipe(Recipe r,int index) { cook.load(r,index); }
    public void importRecipe(Recipe r) { voice.stop(); openRecipe(r); }
    private void openRecipe(Recipe r) {
        host.stopRecipeSpeech();cook.load(r,0);ingredientsMode=true;
        book.add(r);host.recipesChanged();
        host.recipeChanged(r,0);show(Screen.RECIPE);
    }
    /** From a linked phone, which may be in another room: a recipe somebody is cooking from stays. True if the new one is on the screen. */
    public boolean deliverRecipe(Recipe r) {
        if (cook.recipe() == null || cook.index() == 0 || cook.index() >= cook.recipe().steps.size() - 1 || cook.recipe().title.equals(r.title)) { importRecipe(r); return true; }
        book.add(r); host.recipesChanged(); notice(r.title, 8000);
        return false;
    }
    public void restoreRecipes(RecipeBook saved) { book = saved; }
    public RecipeBook recipes() { return book; }
    /** A line at the top of the screen that goes away by itself. */
    public void notice(String text, long forMs) { notice = text; noticeFrom = host.now(); noticeUntil = noticeFrom + forMs; host.requestRedraw(); }
    /** "Hey Pepe" was heard. Over a ringing alarm it means "stop"; hands in a kitchen are often wet or full. */
    public void wakeWord() {
        halfHeard.woken();
        if (!timers.anyRinging()) talk();
        // Not in its first moments: an alarm must always be heard before anything can silence it.
        else if (ringingSince >= 0 && host.now() - ringingSince >= 2500) stopAlarm(true);
    }
    /** Something like "Hey Pepe" came through, too faintly to be sure: the music makes room for it to be said again. */
    public void halfHeard() {
        boolean playing = music.youtube() != null && music.youtube().playing() || music.radio() != null && music.radio().playing();
        if (!voiceActive() && !timers.anyRinging() && halfHeard.noticed(host.now(), playing)) host.requestRedraw();
    }
    private void stopAlarm(boolean byVoice) {
        List<NamedTimer> ringing = timers.ringing();
        if (ringing.isEmpty()) return;
        String name = ringing.get(0).name;
        timers.acknowledgeAll();
        // Said aloud, it might have been misheard, so what was stopped stays in view for a while.
        if (byVoice) notice(name + (i18n().spanish ? " · parado" : " · stopped"), 60_000);
        host.timersChanged(); displayActivity(); host.requestRedraw();
    }
    private void moveRecipe(boolean next) {
        host.stopRecipeSpeech();
        if(next) cook.next(); else cook.previous();
        ingredientsMode=false;scroll[Screen.RECIPE.ordinal()]=0;
        host.recipeChanged(cook.recipe(),cook.index());host.requestRedraw();
    }
    public Map<String,Object> recipeAction(String action) {
        Recipe r=cook.recipe();
        if(r==null)return Json.o("ok",false,"error","No recipe loaded");
        if(action.equals("next")&&cook.index()==r.steps.size()-1)return Json.o("ok",false,"error","Already at last step");
        if(action.equals("previous")&&cook.index()==0)return Json.o("ok",false,"error","Already at first step");
        if(action.equals("next"))moveRecipe(true);
        else if(action.equals("previous"))moveRecipe(false);
        else if(!action.equals("current")&&!action.equals("ingredients"))return Json.o("ok",false,"error","Unknown recipe action");
        ingredientsMode=action.equals("ingredients");show(Screen.RECIPE);
        if(ingredientsMode)return Json.o("ok",true,"title",r.title,"ingredients",r.ingredients,"language",r.language);
        return Json.o("ok",true,"title",r.title,"step",cook.index()+1,"total",r.steps.size(),"instruction",cook.current(),"language",r.language);
    }

    /** State the assistant's tools act on. */
    public HouseholdTools.Household household() {
        return new HouseholdTools.Household() {
            @Override public TimerBook timers() { return timers; }
            @Override public ShoppingList shopping() { return shopping; }
            @Override public MusicPort music() { return music; }
            @Override public LightPort lights(){return lights;}
            @Override public Map<String,Object> volume(String action,int percent){return host.volume(action,percent);}
            @Override public Map<String,Object> brightness(String action,int percent){return host.brightness(action,percent);}
            @Override public Map<String,Object> showWeather(){show(Screen.WEATHER);return Json.o("ok",true);}
            @Override public void musicAsked() {
                // A recipe being cooked from, or a code being scanned, keeps the screen; the player sits beside it.
                if (screen != Screen.RECIPE && screen != Screen.PHONE) { openSong(); radioMode = false; }
            }
            @Override public Map<String,Object> showScreen(String name) {
                if (name.equals("clock")) show(Screen.HOME);
                else if (name.equals("music")) openSong();
                else return Json.o("ok", false, "error", "Unknown screen");
                return Json.o("ok", true);
            }
            @Override public Map<String,Object> recipeAction(String action) { return AppUi.this.recipeAction(action); }
            @Override public Map<String,Object> listToPhone() { return showListCode() ? Json.o("ok", true, "note", "A code is on the display to scan with a phone camera.") : Json.o("ok", false, "error", "The shopping list is empty."); }
            @Override public ZoneId zone() { return timeZone.toZoneId(); }
            @Override public Map<String,Object> showRecipe(Recipe r, boolean replace) {
                Recipe now = cook.recipe();
                if (now != null && !replace && screen == Screen.RECIPE && cook.index() > 0 && cook.index() < now.steps.size() - 1)
                    return Json.o("ok", false, "error", "They are at step " + (cook.index() + 1) + " of " + now.steps.size() + " of " + now.title + ". Ask whether to replace it, then call again with replace true.");
                AppUi.this.openRecipe(r);
                return Json.o("ok", true, "title", r.title, "steps", r.steps.size(), "note", "On the display now, ingredients first.");
            }
            @Override public Map<String,Object> openRecipe(String name) {
                Recipe r = book.find(name);
                List<Object> titles = new ArrayList<>();
                for (Recipe x : book.all()) titles.add(x.title);
                if (r == null) return Json.o("ok", false, "error", "Not saved on this display.", "saved_recipes", titles);
                AppUi.this.openRecipe(r);
                return Json.o("ok", true, "title", r.title);
            }
            @Override public long now() { return host.now(); }
            @Override public void timersChanged() { host.timersChanged(); host.requestRedraw(); }
            @Override public void shoppingChanged() { host.shoppingChanged(); host.requestRedraw(); }
        };
    }

    private boolean voiceActive() {
        LiveSession.State st = voice.state();
        return st == LiveSession.State.CONNECTING || st == LiveSession.State.LISTENING || st == LiveSession.State.SPEAKING;
    }

    /** Home mic button / wake action: open the assistant and start listening. */
    public void talk() {
        if (timers.anyRinging()) return;
        displayActivity();
        if (!voice.configured()) { show(Screen.VOICE); return; }
        host.releaseRecipeSpeech();
        overlayVisible = true;
        overlayErrorAt = -1;
        if (!voiceActive()) voice.start();
        host.requestRedraw();
    }

    public void setTimeZone(TimeZone tz) { this.timeZone = tz; timers.setZone(tz.toZoneId()); }

    public void show(Screen s) {
        if (s == Screen.RECIPE && cook.recipe() == null) s = Screen.RECIPES;
        if (screen == Screen.PHONE && s != Screen.PHONE) { phoneOpened = false; host.closePhone(); if (!settings.welcomed) { settings.welcomed = true; host.settingsChanged(); } }
        if (s != Screen.SHOPPING || screen == Screen.SHOPPING) listCode = false;
        deleting = null;
        radioMode = s == Screen.MUSIC && music.radio() != null && music.radio().active();
        if (s != Screen.RECIPE && screen==Screen.RECIPE) { host.releaseRecipeSpeech(); voice.stop(); }
        mixMenu=false; musicSetup=false; lyricsAsked=false;
        if (music.youtube() != null) { browse = !video(); music.setLyricsVisible(s == Screen.MUSIC); }
        else if (s != Screen.MUSIC) { lyricsMode = false; libraryMode=false; music.setLyricsVisible(false); }
        if(s==Screen.MUSIC&&music.accountConnected()){libraryMode=!music.track().hasTrack();music.refreshLibrary(false);}
        screen = s;
        if (s == Screen.PHONE) { phoneOpened = true; phoneDoneAt = -1; readyBefore = phoneReady(); host.openPhone(phonePart); }
        if (s == Screen.LIGHTS) lights.refresh();
        if (s == Screen.WEATHER) host.refreshWeather(false);
        scroll[s.ordinal()] = 0;
        lastInteraction = host.now();
        displayActivity();
        host.requestRedraw();
    }

    /** The song with its words, filling the screen. */
    private void openSong() { show(Screen.MUSIC); libraryMode = false; lyricsAsked = music.youtube() == null && !radioMode; }
    /** A song that is playing, or on its way, keeps the screen until somebody leaves it. */
    private boolean musicStays() {
        if (screen != Screen.MUSIC || radioMode) return false;
        YouTubeSession y = music.youtube();
        if (y == null) return music.track().playing;
        // An advert or a slow start can outlast the time after which the clock comes back.
        return y.problem() == YouTubeSession.Problem.SEARCHING
                || !browse && y.alive() && (y.playing() || y.wanted() && y.problem() == YouTubeSession.Problem.NONE);
    }

    /** The shopping list as a code for a phone's camera. */
    public boolean showListCode() { if (shopping.remainingCount() == 0) return false; show(Screen.SHOPPING); listCode = true; return true; }
    /** Opens the page for phones; "" shows what is left to set up beside it. */
    public void showPhone(String part) { phonePart = part; if (screen == Screen.PHONE) host.closePhone(); show(Screen.PHONE); }

    private boolean songsReady() { return music.youtube() != null ? music.youtube().keyed() : music.accountConnected(); }
    /** Home town, Pepe, "Hey Pepe", songs, devices: the checklist beside the code. */
    private boolean[] setUp() { return new boolean[]{!settings.homeTown.isEmpty(), voice.configured(), host.wakeOn(), songsReady(), lights.configured()}; }
    /** Whether the one thing this page was opened for, or with none all of them, is set up. */
    private boolean phoneReady() {
        switch (phonePart) {
            case "youtube": return songsReady();
            case "tapo": return lights.provider().contains("Tapo");
            case "smartlife": return lights.provider().contains("Smart Life");
            case "": for (boolean done : setUp()) if (!done) return false; return true;
            default: return false;
        }
    }
    /** Set up just now: it was not before, or the phone has sent a replacement. Never while devices are still being looked for. */
    private boolean phoneFinished() {
        PhonePage page = host.phone();
        boolean sent = !phonePart.isEmpty() && page != null && !page.said.isEmpty();
        return (sent || !readyBefore) && phoneReady() && (phonePart.equals("youtube") || !lights.busy());
    }

    // ------------------------------------------------------------------ theme & locale

    public Palette palette() {
        int phase = settings.themeOverride >= 0 ? settings.themeOverride : ThemeSchedule.phaseAt(minuteOfDay(host.now()), settings.themeStarts);
        return phase == Palette.NIGHT && host.roomLit() ? Palette.NIGHT_LIT : Palette.get(phase);
    }
    /** Night with the lights off, the only time the screen may go black. */
    private boolean darkNight() { return palette().id == Palette.NIGHT && !host.roomLit(); }

    public I18n i18n() {
        switch (settings.language) {
            case ES: return I18n.ES;
            case EN: return I18n.EN;
            default: return host.systemSpanish() ? I18n.ES : I18n.EN;
        }
    }

    private boolean use24h() {
        switch (settings.clock) {
            case H24: return true;
            case H12: return false;
            default: return host.systemUses24h();
        }
    }

    private int minuteOfDay(long now) {
        Calendar c = Calendar.getInstance(timeZone);
        c.setTimeInMillis(now);
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    private String[] timeParts(long now) {
        Calendar c = Calendar.getInstance(timeZone);
        c.setTimeInMillis(now);
        int h = c.get(Calendar.HOUR_OF_DAY), m = c.get(Calendar.MINUTE);
        String mm = (m < 10 ? "0" : "") + m;
        if (use24h()) return new String[]{(h < 10 ? "0" : "") + h + ":" + mm, ""};
        int h12 = h % 12 == 0 ? 12 : h % 12;
        String suffix = i18n().spanish ? (h < 12 ? "a. m." : "p. m.") : (h < 12 ? "am" : "pm");
        return new String[]{h12 + ":" + mm, suffix};
    }

    private String dateText(long now) {
        I18n t = i18n();
        SimpleDateFormat f = new SimpleDateFormat(t.spanish ? "EEEE, d 'de' MMMM" : "EEEE d MMMM", t.locale);
        f.setTimeZone(timeZone);
        String s = f.format(new Date(now));
        return s.substring(0, 1).toUpperCase(t.locale) + s.substring(1);
    }

    private static String fmtMinutes(int minuteOfDay) {
        int h = minuteOfDay / 60, m = minuteOfDay % 60;
        return (h < 10 ? "0" : "") + h + ":" + (m < 10 ? "0" : "") + m;
    }

    // ------------------------------------------------------------------ timing

    /**
     * Advances state: completes due timers (in case an alarm was delayed) and
     * returns to the clock after inactivity. Call before each frame.
     */
    public void tick() {
        long now = host.now();
        if (!timers.completeDue(now).isEmpty() | timers.takeMoved()) host.timersChanged();
        if (music.track().playing) lastPlayingAt = now;
        ringingSince = timers.anyRinging() ? (ringingSince < 0 ? now : ringingSince) : -1;
        int level = settings.roomForPepe ? host.musicRoom() : 100;
        if (voiceActive() || halfHeard.quiet(now)) level = Math.min(level, 15);
        Radio radio = music.radio();
        if (radio != null) {
            radio.tick();
            radio.hold("alarm", timers.anyRinging());
            radio.level(level);
        }
        if (screen == Screen.PHONE && phoneOpened && host.phone() == null) show(Screen.HOME);
        if (screen == Screen.PHONE && !overlayVisible) {
            if (phoneDoneAt < 0 && phoneFinished()) phoneDoneAt = now;
            if (phoneDoneAt >= 0 && now - phoneDoneAt >= PHONE_DONE_MS) show(phonePart.equals("youtube") ? Screen.MUSIC : phonePart.isEmpty() ? Screen.HOME : Screen.LIGHTS);
        }
        if (lyricsAsked && music.track().hasTrack()) { lyricsAsked = false; lyricsMode = true; music.setLyricsVisible(true); }
        YouTubeSession yt = music.youtube();
        if (yt != null) {
            yt.tick();
            // A song has been found and is starting, so the radio gives way; a search is shown where its result will be.
            if (radio != null && radio.active() && yt.wanted()) { radio.stop(); radioMode = false; }
            if (yt.problem() == YouTubeSession.Problem.SEARCHING) radioMode = false;
            yt.hold("alarm", timers.anyRinging());
            yt.level(level);
            // A song asked for from the list opens beside its lyrics; later songs leave the screen alone.
            if (yt.alive() != hadVideo) { hadVideo = yt.alive(); browse = !hadVideo; }
        }
        if (timers.anyRinging() && (overlayVisible || voiceActive())) {
            voice.stop(); overlayVisible = false;
        }
        if (voiceActive()) overlayVisible = true;
        if (overlayVisible && voice.state() == LiveSession.State.ERROR) {
            if (overlayErrorAt < 0) overlayErrorAt = now;
            if (now - overlayErrorAt >= 4000) { voice.stop(); overlayVisible = false; }
        } else if (overlayVisible && voice.state() == LiveSession.State.OFF) {
            overlayVisible = false;
        }
        if (overlayVisible) lastInteraction = now;
        if (!careEligible()) displayActivity();
        if (screen == Screen.LIGHTS) lights.refresh();
        if (screen != Screen.HOME && !timers.anyRinging()) {
            boolean persistent = (screen == Screen.TIMERS && timers.anyRunning())
                    || overlayVisible
                    || musicStays() || screen == Screen.RECIPE || screen == Screen.PHONE
                    || screen == Screen.SHOPPING && listCode && now - lastInteraction < 5 * 60_000;
            if (!persistent && now - lastInteraction >= settings.idleReturnSeconds * 1000L) {
                show(Screen.HOME);
            }
        }
    }

    /** Redrawn as each line begins, rather than up to half a second after it. */
    private long untilNextLine() {
        long wait = music.lyrics().untilNext(music.track().positionMs);
        return wait < 0 ? 5000 : Math.max(20, Math.min(1000, wait + 10));
    }
    /**
     * Milliseconds until something visible changes. Countdowns tick per second
     * only while a timer is running and visible; otherwise the clock needs one
     * redraw per minute. No persistent animation.
     */
    public long nextRedrawDelay() {
        long now = host.now();
        long toMinute = 60_000 - (now % 60_000) + 20;
        long delay = toMinute;
        boolean secondsVisible = timers.anyRunning()
                && (screen == Screen.HOME || screen == Screen.TIMERS || screen == Screen.RECIPE || screen == Screen.MUSIC && !browse && !radioMode && video());
        if (screen == Screen.LIGHTS && lights.configured()) delay = Math.min(delay, 5000);
        if (music.radio() != null) { long due = music.radio().due(now); if (due >= 0) delay = Math.min(delay, due + 20); }
        if (halfHeard.quiet(now)) delay = Math.min(delay, halfHeard.left(now) + 10);
        if (noticed(now)) delay = Math.min(delay, (screen == Screen.HOME ? noticeUntil : Math.min(noticeUntil, noticeFrom + 5000)) - now + 10);
        if (screen == Screen.MUSIC && music.track().playing && !radioMode) delay = Math.min(delay, music.youtube() != null
                ? (browse || music.lyrics().lines.isEmpty() || !music.lyricsTimed() ? 5000 : untilNextLine()) : lyricsMode ? 500 : 1000);
        if (screen == Screen.PHONE && phoneDoneAt >= 0) delay = Math.min(delay, Math.max(10, phoneDoneAt + PHONE_DONE_MS - now + 10));
        if (secondsVisible) delay = Math.min(delay, 1000 - (now % 1000) + 10);
        // A video that is loading, or has hung, is checked every few seconds.
        if (video() && music.youtube().wanted() && !music.youtube().playing()) delay = Math.min(delay, 5000);
        long next = timers.nextEnd();
        if (next > 0) delay = Math.min(delay, Math.max(10, next - now + 10));
        if (screen != Screen.RECIPE && screen != Screen.HOME && screen != Screen.PHONE && !musicStays()
                && !(screen == Screen.TIMERS && timers.anyRunning()) && !overlayVisible) {
            long idle = lastInteraction + settings.idleReturnSeconds * 1000L - now;
            delay = Math.min(delay, Math.max(50, idle + 20));
        }
        if (overlayVisible && overlayErrorAt >= 0)
            delay = Math.min(delay, Math.max(10, overlayErrorAt + 4000 - now));
        // Schedule just the two inactivity thresholds, not an additional polling loop.
        delay=Math.min(delay,DisplayCare.nextTransition(careEligible(),settings.displayCare,settings.blankNight,
                darkNight(),displayIdle()));
        return Math.max(10, delay);
    }

    // ------------------------------------------------------------------ touch

    private static final class Hit {
        final float l, t, r, b, radius;
        final Runnable action;
        final boolean highlight;

        Hit(float l, float t, float r, float b, float radius, boolean highlight, Runnable action) {
            this.l = l; this.t = t; this.r = r; this.b = b;
            this.radius = radius; this.highlight = highlight; this.action = action;
        }

        boolean contains(float x, float y) {
            return x >= l && x <= r && y >= t && y <= b;
        }
    }

    /** A level set by sliding or tapping, in tenths, so a slide makes at most ten changes. */
    private static final class Slider {
        final float l, r, t, b;
        final int least;
        final IntConsumer set;
        int sent = -1;
        Slider(float l, float r, float t, float b, int least, IntConsumer set) { this.l = l; this.r = r; this.t = t; this.b = b; this.least = least; this.set = set; }
        boolean contains(float x, float y) { return x >= l - 28 && x <= r + 28 && y >= t && y <= b; }
        void to(float x) {
            int value = Math.max(least, Math.min(100, Math.round((x - l) / (r - l) * 10) * 10));
            if (value != sent) { sent = value; set.accept(value); }
        }
    }
    private final List<Slider> sliders = new ArrayList<>();
    private Slider sliding;

    /** Registers a touch target, expanded to the minimum target size. */
    private void hit(float l, float t, float r, float b, float radius, Runnable action) {
        float cx = (l + r) / 2, cy = (t + b) / 2;
        float hw = Math.max((r - l) / 2, MIN_TARGET / 2), hh = Math.max((b - t) / 2, MIN_TARGET / 2);
        hits.add(new Hit(cx - hw + hitOffsetX, cy - hh + hitOffsetY, cx + hw + hitOffsetX, cy + hh + hitOffsetY, radius, true, action));
    }

    private void hitPlain(float l, float t, float r, float b, Runnable action) {
        hits.add(new Hit(l+hitOffsetX, t+hitOffsetY, r+hitOffsetX, b+hitOffsetY, 0, false, action));
    }

    private Hit find(float x, float y) {
        for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).contains(x, y)) return hits.get(i);
        return null;
    }

    public void onDown(float x, float y) {
        lastInteraction = host.now();
        consumeWakeTouch=displayMode==DisplayCare.Mode.BLANK;
        gestureActive=true;
        displayActivity();
        downX = x;
        downY = y;
        dragging = false;
        pressed = consumeWakeTouch ? null : find(x, y);
        sliding = null;
        if (!consumeWakeTouch && pressed == null) for (Slider s : sliders) if (s.contains(x, y)) { sliding = s; s.to(x); }
        host.requestRedraw();
    }

    public void onMove(float x, float y) {
        if(consumeWakeTouch)return;
        if (sliding != null) { sliding.to(x); displayActivity(); host.requestRedraw(); return; }
        if (overlayVisible) { if (pressed != null && !pressed.contains(x,y)) pressed = null; return; }
        if (!dragging && Math.abs(y - downY) > 14) {
            dragging = maxScroll[screen.ordinal()] > 0;
            if (dragging) { pressed = null; downY = y; }
        }
        if (dragging) {
            int i = screen.ordinal();
            scroll[i] = Math.max(0, Math.min(maxScroll[i], scroll[i] - (y - downY)));
            downY = y;
            host.requestRedraw();
        }
        if (pressed != null && !pressed.contains(x, y)) { pressed = null; host.requestRedraw(); }
    }

    public void onUp(float x, float y) {
        lastInteraction = host.now();
        displayActivity();
        gestureActive=false;
        if(consumeWakeTouch){consumeWakeTouch=false;pressed=null;dragging=false;host.requestRedraw();return;}
        Hit h = pressed;
        pressed = null;
        sliding = null;
        if (!dragging && h != null && h.contains(x, y)) h.action.run();
        dragging = false;
        host.requestRedraw();
    }

    /** After a failure: back to the clock with nothing half open. Timers and lists are untouched. */
    public void recover() {
        hits.clear(); onCancel(); overlayVisible = false; docked = false; W = 960;
        screen = Screen.HOME; lastInteraction = host.now();
        try { voice.stop(); } catch (RuntimeException ignored) { /* already stopping */ }
    }

    public void onCancel() {
        consumeWakeTouch=false;gestureActive=false;sliding=null;
        displayActivity();
        pressed = null;
        dragging = false;
        host.requestRedraw();
    }

    /** Convenience for tests and automation: a complete tap. */
    public void tap(float x, float y) {
        onDown(x, y);
        onUp(x, y);
    }

    /** Hardware/gesture back. Returns false when already home. */
    public boolean onBack() {
        lastInteraction = host.now();
        displayActivity();
        if (timers.anyRinging()) return true;
        if(displayMode==DisplayCare.Mode.BLANK){host.requestRedraw();return true;}
        if (overlayVisible || voiceActive()) { voice.stop(); overlayVisible = false; host.requestRedraw(); return true; }
        if (screen == Screen.SHOPPING && listCode) { listCode = false; host.requestRedraw(); return true; }
        if (screen == Screen.MUSIC && browse && video()) { browse = false; host.requestRedraw(); return true; }
        if (screen == Screen.MUSIC && (musicSetup || mixMenu)) { mixMenu=false; musicSetup=false; host.requestRedraw(); return true; }
        if (screen == Screen.NEW_TIMER) { show(Screen.TIMERS); return true; }
        if (screen == Screen.SHOPPING || screen == Screen.RECIPE || screen == Screen.RECIPES) { if(screen==Screen.RECIPE) voice.stop(); show(Screen.KITCHEN); return true; }
        if (screen != Screen.HOME) { if(screen==Screen.RECIPE) voice.stop(); show(Screen.HOME); return true; }
        return false;
    }

    // ------------------------------------------------------------------ drawing

    public void draw(Painter p, float width, float height) {
        W = width;
        H = height;
        hits.clear();
        sliders.clear();
        Palette c = palette();
        hitOffsetX=hitOffsetY=0;
        displayMode=DisplayCare.mode(careEligible(),settings.displayCare,settings.blankNight,darkNight(),displayIdle());
        // Opaque black; no active hit targets while hidden. Do not suspend Android or the mic.
        p.fillRect(0, 0, W, H, displayMode==DisplayCare.Mode.BLANK ? 0xff000000 : c.background);
        docked=false;
        if(displayMode==DisplayCare.Mode.BLANK){host.placePlayer(0,0,0,0);return;}
        if (timers.anyRinging()) {
            host.placePlayer(0,0,0,0);
            drawRinging(p, c);
        } else {
            boolean overlay=overlayVisible||voiceActive();
            docked=video()&&(overlay||!(screen==Screen.HOME||screen==Screen.MUSIC&&!browse&&!radioMode));
            if(docked)W=width-DOCK;
            else if(!video())host.placePlayer(0,0,0,0);
            switch (screen) {
                case HOME:
                    // Freeze the displacement throughout a touch gesture. Translate both paint and hit targets.
                    if(!gestureActive)homeShiftIndex=settings.displayCare?DisplayCare.offsetIndex(host.elapsed()-displayStartedAt):0;
                    hitOffsetX=DisplayCare.x(homeShiftIndex);hitOffsetY=DisplayCare.y(homeShiftIndex);
                    p.save();p.translate(hitOffsetX,hitOffsetY);drawHome(p,c);p.restore();
                    hitOffsetX=hitOffsetY=0;break;
                case TIMERS: drawTimers(p, c); break;
                case NEW_TIMER: drawNewTimer(p, c); break;
                case SHOPPING: drawShopping(p, c); break;
                case SETTINGS: drawSettings(p, c); break;
                case MUSIC: drawMusic(p, c); break;
                case LIGHTS: drawLights(p, c); break;
                case VOICE: drawVoice(p, c); break;
                case RECIPE: drawRecipe(p,c); break;
                case WEATHER: drawWeather(p,c); break;
                case CONTROLS: drawControls(p,c); break;
                case KITCHEN: drawKitchen(p,c); break;
                case RECIPES: drawRecipes(p,c); break;
                case PHONE: drawPhone(p,c); break;
            }
            if (!overlay && noticed(host.now())) drawNotice(p, c);
            if (overlay) drawPepe(p);
            W=width;
            if(docked)drawDock(p,c,!overlay);
        }
    }

    /** Along the top edge, where YouTube's player never is. */
    private void drawNotice(Painter p, Palette c) {
        String text = Draw.fit(p, notice, 23, Painter.Weight.REGULAR, 0, W * .5f);
        float w = p.measure(text, 23, Painter.Weight.REGULAR, 0) + 72, l = W / 2 - w / 2;
        p.fillRoundRect(l, 12, l + w, 66, 27, c.background);
        p.fillRoundRect(l, 12, l + w, 66, 27, c.surface);
        p.strokeRoundRect(l, 12, l + w, 66, 27, 1.4f, c.accent);
        Icons.draw(p, Icons.Icon.CHECK, l + 30, 39, 20, 2.2f, c.accent);
        p.text(text, l + 50, 47, 23, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
    }

    /** A single event-driven layer; underlying navigation and timers keep their state. */
    private void drawPepe(Painter p) {
        hits.clear();
        sliders.clear();
        p.fillRect(0,0,W,H,0x9e12110f);
        // Anywhere closes it: hands are often wet or full in a kitchen. Nothing underneath is pressed.
        Runnable close=()->{voice.stop();overlayVisible=false;host.requestRedraw();};
        hitPlain(0,0,W,H,close);
        float l = Math.max(24,W/2-420), r = W-l, x = l+40, w = r-l-80;
        int ink=0xfff2ece0, muted=0xffc8c0af, panel=0xff292824;
        LiveSession.State st = voice.state();
        I18n t=i18n();
        int signal=st==LiveSession.State.ERROR?0xffe6a996:st==LiveSession.State.SPEAKING?0xffbfd4b8:0xffe7d5ad;
        String label=st==LiveSession.State.ERROR?voice.error():st==LiveSession.State.SPEAKING?t.speaking:st==LiveSession.State.LISTENING?(voice.followUp()?(t.spanish?"¿Algo más?":"Listening for a follow-up"):t.listening):t.connecting;
        p.fillRoundRect(l,40,r,460,32,panel);
        p.strokeRoundRect(l,40,r,460,32,1,0xff625c50);
        // Static state indicator: no animation or polling on the idle clock.
        for(int i=0;i<5;i++){
            float height=st==LiveSession.State.SPEAKING?(i==2?30:(i==1||i==3?21:11)):(i==2?20:11);
            p.line(x+i*9,98-height/2,x+i*9,98+height/2,3.4f,signal);
        }
        p.text("Pepe",x+56,108,31,Painter.Weight.MEDIUM,ink,Painter.LEFT,0);
        float after=x+56+p.measure("Pepe",31,Painter.Weight.MEDIUM,0)+20;
        p.text(Draw.fit(p,label,24,Painter.Weight.REGULAR,0,r-90-after),after,107,24,Painter.Weight.REGULAR,signal,Painter.LEFT,0);
        float close0=r-46;
        p.line(close0-10,88,close0+10,108,2.4f,muted);p.line(close0-10,108,close0+10,88,2.4f,muted);
        hit(close0-32,66,close0+32,130,20,close);
        String heard=voice.userText(), reply=voice.replyText();
        if(!heard.isEmpty())p.text(tail(p,"“"+heard+"”",25,w),x,166,25,Painter.Weight.REGULAR,muted,Painter.LEFT,0);
        // Read from the worktop, so as large as four lines allow. The size is fixed: words arrive as they are spoken.
        if(!reply.isEmpty()){
            float y=222;
            for(String line:wrapTail(p,reply,35,w,4)){
                p.text(line,x,y,35,Painter.Weight.REGULAR,ink,Painter.LEFT,0);
                y+=45;
            }
        }else if(st==LiveSession.State.LISTENING&&heard.isEmpty()){
            String ask=t.spanish?"Dime, ¿en qué puedo ayudarte?":"What can I help with?",idea=suggestion(t.spanish);
            p.text(ask,x,230,Draw.shrinkToFit(p,ask,42,Painter.Weight.LIGHT,0,w,28),Painter.Weight.LIGHT,ink,Painter.LEFT,0);
            float fs=Draw.shrinkToFit(p,idea,27,Painter.Weight.REGULAR,0,w,20);
            p.text(Draw.fit(p,idea,fs,Painter.Weight.REGULAR,0,w),x,282,fs,Painter.Weight.REGULAR,muted,Painter.LEFT,0);
        }
        p.text(t.spanish?"Toca en cualquier sitio para cerrar":"Tap anywhere to close",x,430,19,Painter.Weight.REGULAR,muted,Painter.LEFT,0);
    }

    private static final String[] SAY_EN = {"“Remind me at five to take the chicken out”", "“Show me a recipe for tortilla”", "“Will it rain in the next hour?”", "“Play Radio 2”", "“Set a pasta timer for twelve minutes”", "“Add milk and eggs to the list”", "“How many grams in a cup of flour?”"};
    private static final String[] SAY_ES = {"«Recuérdame a las cinco sacar el pollo»", "«Enséñame una receta de tortilla»", "«¿Va a llover en la próxima hora?»", "«Pon Los 40»", "«Pon un temporizador de doce minutos para la pasta»", "«Añade leche y huevos a la lista»", "«¿Cuántos gramos hay en una taza de harina?»"};
    /** A different idea every few minutes, so that what it can do is found without a manual. */
    private String suggestion(boolean es) { String[] all = es ? SAY_ES : SAY_EN; return all[(int) (host.now() / 180_000 % all.length)]; }

    /** Draws pressed state for a target if it is the one under the finger. */
    private void pressedBg(Painter p, Palette c, float l, float t, float r, float b, float radius) {
        if (isPressed(l, t, r, b)) p.fillRoundRect(l, t, r, b, radius, c.hairline);
    }

    /** True if the finger is down on the target whose visual bounds are given (centres match). */
    private boolean isPressed(float l, float t, float r, float b) {
        if (pressed == null) return false;
        float cx = (l + r) / 2 + hitOffsetX, cy = (t + b) / 2 + hitOffsetY;
        return Math.abs((pressed.l + pressed.r) / 2 - cx) < 2 && Math.abs((pressed.t + pressed.b) / 2 - cy) < 2;
    }

    // ---- shared components

    private float header(Painter p, Palette c, String title, String subtitle, Screen backTo) {
        long now = host.now();
        I18n t = i18n();
        // Back
        pressedBg(p, c, 12, 18, 84, 90, 36);
        Icons.draw(p, Icons.Icon.BACK, 48, 54, 30, 2.4f, c.text);
        final Screen dest = backTo;
        hit(12, 18, 84, 90, 36, () -> show(dest));
        // Title
        float tx = 100;
        p.text(title, tx, 66, 32, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0.005f);
        if (subtitle != null && !subtitle.isEmpty()) {
            float tw = p.measure(title, 32, Painter.Weight.REGULAR, 0.005f);
            p.text(subtitle, tx + tw + 16, 66, 22, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0.02f);
        }
        // Small clock top-right so the time is always visible in the kitchen.
        String[] tp = timeParts(now);
        String time = tp[1].isEmpty() ? tp[0] : tp[0] + " " + tp[1];
        p.text(time, W - PAD, 64, 24, Painter.Weight.REGULAR, c.muted, Painter.RIGHT, 0.02f);
        return W - PAD - p.measure(time, 24, Painter.Weight.REGULAR, 0.02f) - 32;
    }

    enum PillStyle { OUTLINE, FILLED, QUIET }

    /** Pill button whose right edge is at r. Returns its left edge. */
    private float pillRight(Painter p, Palette c, float r, float cy, String label, Icons.Icon icon,
                            PillStyle style, int tint, Runnable action) {
        float size = 22, h = 52;
        float tw = p.measure(label, size, Painter.Weight.MEDIUM, 0.02f);
        float iw = icon == null ? 0 : 30;
        float w = Math.max(96, tw + iw + 48);
        float l = r - w;
        pill(p, c, l, cy - h / 2, r, cy + h / 2, label, icon, style, tint, action);
        return l;
    }

    private void pill(Painter p, Palette c, float l, float t, float r, float b, String label, Icons.Icon icon,
                      PillStyle style, int tint, Runnable action) {
        float h = b - t, rad = h / 2;
        float size = h >= 80 ? 32 : 22;
        int fg;
        if (style == PillStyle.FILLED) {
            p.fillRoundRect(l, t, r, b, rad, tint);
            fg = c.background;
            if (isPressed(l, t, r, b)) {
                p.fillRoundRect(l, t, r, b, rad, Colors.withAlpha(c.background, 0.18f));
            }
        } else {
            pressedBg(p, c, l, t, r, b, rad);
            if (style == PillStyle.OUTLINE) p.strokeRoundRect(l, t, r, b, rad, 1.6f, tint);
            fg = style == PillStyle.QUIET ? c.muted : c.text;
        }
        float tw = p.measure(label, size, Painter.Weight.MEDIUM, 0.02f);
        float iw = icon == null ? 0 : size + 8;
        float x0 = (l + r) / 2 - (tw + iw) / 2;
        float baseline = (t + b) / 2 + size * 0.36f;
        if (icon != null) Icons.draw(p, icon, x0 + size / 2, (t + b) / 2, size, 2.2f, fg);
        p.text(label, x0 + iw, baseline, size, Painter.Weight.MEDIUM, fg, Painter.LEFT, 0.02f);
        hit(l, t, r, b, rad, action);
    }

    /** Segmented control right-aligned at r. */
    private void segmented(Painter p, Palette c, float r, float cy, String[] options, int selected, IntConsumer onSelect) {
        float size = 21, h = 54, padX = 20;
        float[] widths = new float[options.length];
        float total = 0;
        for (int i = 0; i < options.length; i++) {
            widths[i] = Math.max(MIN_TARGET, p.measure(options[i], size, Painter.Weight.REGULAR, 0.01f) + padX * 2);
            total += widths[i];
        }
        float x = r - total, t = cy - h / 2, b = cy + h / 2;
        p.strokeRoundRect(x, t, r, b, h / 2, 1.2f, c.hairline);
        for (int i = 0; i < options.length; i++) {
            float l = x, rr = x + widths[i];
            boolean sel = i == selected;
            if (sel) {
                p.fillRoundRect(l + 3, t + 3, rr - 3, b - 3, (h - 6) / 2, c.surface);
                p.strokeRoundRect(l + 3, t + 3, rr - 3, b - 3, (h - 6) / 2, 1.4f, c.accent);
            } else {
                pressedBg(p, c, l + 3, t + 3, rr - 3, b - 3, (h - 6) / 2);
            }
            p.text(options[i], (l + rr) / 2, cy + size * 0.36f, size,
                    sel ? Painter.Weight.MEDIUM : Painter.Weight.REGULAR, sel ? c.text : c.muted, Painter.CENTER, 0.01f);
            final int idx = i;
            hit(l + 3, t + 3, rr - 3, b - 3, (h - 6) / 2, () -> onSelect.accept(idx));
            x = rr;
        }
    }

    private void iconButton(Painter p, Palette c, float cx, float cy, Icons.Icon icon, float size, int color,
                            boolean ring, Runnable action) {
        float r = 30;
        pressedBg(p, c, cx - r, cy - r, cx + r, cy + r, r);
        if (ring) p.circle(cx, cy, r, 1.4f, c.hairline);
        Icons.draw(p, icon, cx, cy, size, 2.2f, color);
        hit(cx - r, cy - r, cx + r, cy + r, r, action);
    }

    // ---- home

    private void drawHome(Painter p, Palette c) {
        long now = host.now();
        I18n t = i18n();

        // One discreet shortcut: volume and brightness, with all settings behind it.
        iconButton(p, c, W - 50, 50, Icons.Icon.SLIDERS, 28, c.muted, false, () -> show(Screen.CONTROLS));

        // Date and clock, left. A video beside them moves the timers underneath.
        List<NamedTimer> active = new ArrayList<>();
        for (NamedTimer tm : timers.sorted(now)) if (tm.state != NamedTimer.State.DONE && !tm.reminder) active.add(tm);
        boolean video = video(), below = video && !active.isEmpty();
        p.text(dateText(now), PAD + 4, below ? 96 : 108, 27, Painter.Weight.REGULAR, c.accent, Painter.LEFT, 0.02f);
        String[] tp = timeParts(now);
        float maxClockW = W * (docked ? 0.72f : 0.53f);
        if (video && !docked) maxClockW = W - 2 * PAD - 388 - (tp[1].isEmpty() ? 0 : p.measure(tp[1], 34, Painter.Weight.REGULAR, 0.02f) + 12);
        float size = Draw.shrinkToFit(p, tp[0], below ? 158 : 212, Painter.Weight.LIGHT, -0.01f, maxClockW, 100);
        float clockBaseline = below ? 232 : 296;
        p.text(tp[0], PAD - size * 0.04f, clockBaseline, size, Painter.Weight.LIGHT, c.text, Painter.LEFT, -0.01f);
        if (!tp[1].isEmpty()) {
            float cw = p.measure(tp[0], size, Painter.Weight.LIGHT, -0.01f);
            p.text(tp[1], PAD + cw + 8, clockBaseline, 34, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0.02f);
        }
        hitPlain(0, 120, W * 0.6f, 320, () -> { /* tapping the clock just wakes */ });
        NamedTimer next = nextReminder(now);
        if (next != null && !below) {
            Icons.draw(p, Icons.Icon.BELL, PAD + 12, 324, 21, 1.8f, c.accent);
            p.text(Draw.fit(p, clockText(next.endAtMs) + "  " + next.name, 24, Painter.Weight.REGULAR, 0, W * .5f - 60), PAD + 34, 332, 24, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
            hitPlain(PAD - 16, 302, W * .55f, 344, () -> show(Screen.TIMERS));
        }
        if (video) {
            if (below) drawTimersBelow(p, c, active, now);
            if (!docked) drawHomeVideo(p, c);
            drawSmallWeather(p, c);
            drawNav(p, c);
            return;
        }

        // Right column, most urgent first: timers, then what is playing, then the weather.
        boolean song = songOnHome(now);
        if (!active.isEmpty()) {
            float x = W * 0.66f, r = W - PAD;
            int shown = Math.min(song ? 1 : 2, active.size());
            // One timer on its own is large enough to read from the other side of the kitchen.
            boolean alone = active.size() == 1 && !song;
            float y = alone ? 146 : 140, name = alone ? 27 : 24, digits = alone ? 104 : 68, drop = alone ? 100 : 62;
            for (int i = 0; i < shown; i++) {
                NamedTimer tm = active.get(i);
                boolean paused = tm.state == NamedTimer.State.PAUSED;
                String label = paused ? tm.name + " · " + t.paused : tm.name;
                boolean more = i == shown - 1 && active.size() > shown;
                p.text(Draw.fit(p, label, name, Painter.Weight.REGULAR, 0.02f, r - x - (more ? 44 : 0)), x, y, name,
                        Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0.02f);
                if (more) p.text("+" + (active.size() - shown), r, y, 24, Painter.Weight.MEDIUM, c.accent, Painter.RIGHT, 0.02f);
                countdown(p, c, tm, now, x, y + drop, digits, r - x);
                timerBar(p, c, tm, now, x, r, y + drop + (alone ? 26 : 13));
                y += 104;
            }
            hitPlain(x - 24, 110, W, song ? 222 : 330, () -> show(Screen.TIMERS));
            if (song) drawHomeSong(p, c, x, 276, true);
        } else if (song) drawHomeSong(p, c, W * 0.63f, 150, false);
        else drawHomeWeather(p,c);
        if (song || !active.isEmpty()) drawSmallWeather(p, c);

        drawNav(p, c);
    }

    private void countdown(Painter p, Palette c, NamedTimer tm, long now, float x, float baseline, float size, float room) {
        String left = Durations.clock(tm.remainingSeconds(now));
        // Measured with the widest digits it could show, so it never changes size from one second to the next.
        size = Draw.shrinkToFit(p, left.replaceAll("[0-9]", "0"), size, Painter.Weight.LIGHT, 0, room - 8, 30);
        Draw.tabular(p, left, x - 2, baseline, size, Painter.Weight.LIGHT, tm.state == NamedTimer.State.PAUSED ? c.muted : c.text, Painter.LEFT);
    }
    /** How far along a timer is, seen without reading the numbers. */
    private void timerBar(Painter p, Palette c, NamedTimer tm, long now, float l, float r, float y) {
        p.line(l, y, r, y, 4, c.hairline);
        float done = tm.progress(now);
        if (done > 0) p.line(l, y, l + (r - l) * Math.min(1, done), y, 4, tm.state == NamedTimer.State.PAUSED ? c.muted : c.amber);
    }

    /** The next reminder still to come today, or before breakfast tomorrow. */
    private NamedTimer nextReminder(long now) {
        NamedTimer best = null;
        for (NamedTimer t : timers.all()) if (t.reminder && t.state == NamedTimer.State.RUNNING && t.endAtMs - now < 16 * 3600_000L && (best == null || t.endAtMs < best.endAtMs)) best = t;
        return best;
    }
    private String clockText(long at) { String[] tp = timeParts(at); return tp[1].isEmpty() ? tp[0] : tp[0] + " " + tp[1]; }
    /** "17:00", "Tomorrow 9:00", "Fri 9:00". */
    private String whenText(long at, long now) {
        java.time.LocalDate d = Instant.ofEpochMilli(at).atZone(timeZone.toZoneId()).toLocalDate(), today = Instant.ofEpochMilli(now).atZone(timeZone.toZoneId()).toLocalDate();
        if (d.equals(today)) return clockText(at);
        String day = d.equals(today.plusDays(1)) ? (i18n().spanish ? "Mañana" : "Tomorrow") : d.format(DateTimeFormatter.ofPattern("EEE d", i18n().locale));
        return day + " " + clockText(at);
    }

    private void drawNav(Painter p, Palette c) {
        I18n t = i18n();
        String[] labels = {t.music, t.devices, t.ask, t.timers, t.kitchen};
        Icons.Icon[] icons = {Icons.Icon.MUSIC, Icons.Icon.BULB, Icons.Icon.MIC, Icons.Icon.TIMER, Icons.Icon.POT};
        Screen[] dest = {Screen.MUSIC, Screen.LIGHTS, Screen.VOICE, Screen.TIMERS, Screen.KITCHEN};
        float span = W - 2 * (PAD - 16), cell = span / labels.length;
        float iconY = 390, labelY = 451, size = 23;
        // One size for all five, small enough for the longest word beside a video.
        for (String label : labels) size = Draw.shrinkToFit(p, label, size, Painter.Weight.REGULAR, 0.02f, cell - 10, 17);
        for (int i = 0; i < labels.length; i++) {
            float cx = PAD - 16 + cell * (i + 0.5f);
            float l = cx - cell / 2 + 6, r = cx + cell / 2 - 6;
            pressedBg(p, c, l, 346, r, 468, 24);
            boolean mic = dest[i] == Screen.VOICE;
            int iconColor = c.text;
            if (mic) {
                p.circle(cx, iconY, 36, 1.8f, c.accent);
                Icons.draw(p, icons[i], cx, iconY, 38, 2.2f, iconColor);
            } else {
                boolean live = dest[i] == Screen.TIMERS && timers.anyRunning();
                Icons.draw(p, icons[i], cx, iconY, 42, 2.4f, live ? c.amber : iconColor);
            }
            p.text(Draw.fit(p, labels[i], size, Painter.Weight.REGULAR, 0.02f, cell - 8), cx, labelY, size, Painter.Weight.REGULAR, c.text, Painter.CENTER, 0.02f);
            final Screen d = dest[i];
            hitPlain(l, 346, r, 468, mic ? this::talk : () -> show(d));
        }
    }

    /** A card with the video set into it, painted only around the video: nothing may be drawn where the player is. */
    private void frame(Painter p, Palette c, float l, float t, float r, float b, float vl, float vt, float vr, float vb) {
        for (float[] side : new float[][]{{l, t, r, vt}, {l, vt, vl, vb}, {vr, vt, r, vb}, {l, vb, r, b}}) {
            p.save(); p.clip(side[0], side[1], side[2], side[3]); p.fillRoundRect(l, t, r, b, 20, c.surface); p.restore();
        }
    }
    /** At least 200 pixels each way, as YouTube requires, with a bar underneath that opens the words. */
    private void drawHomeVideo(Painter p, Palette c) {
        TrackState track = music.track();
        // The video keeps its own 16:9 shape, so YouTube adds no black bars; the card goes around it, never over it.
        float edge = 8, right = W - PAD + 8, r = right - edge, l = r - 356, t = 86, b = t + 200, top = b, bottom = 343;
        frame(p, c, l - edge, t - edge, right, bottom, l, t, r, b);
        host.placePlayer(l + hitOffsetX, t + hitOffsetY, r + hitOffsetX, b + hitOffsetY);
        p.fillRect(l, t, r, b, 0xff000000);
        if (isPressed(l, top, r - 60, bottom)) p.fillRoundRect(l, top + 3, r - 60, bottom - 3, 12, c.hairline);
        p.text(Draw.fit(p, track.title, 21, Painter.Weight.REGULAR, 0, r - l - 76), l + 6, top + 25, 21, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
        p.text(i18n().spanish ? "Ver la letra" : "Show the lyrics", l + 6, top + 47, 18, Painter.Weight.MEDIUM, c.accent, Painter.LEFT, 0);
        hitPlain(l, top, r - 60, bottom, this::openSong);
        boolean on = music.youtube().wanted();
        Icons.draw(p, on ? Icons.Icon.PAUSE : Icons.Icon.PLAY, r - 32, (top + bottom) / 2, 26, 2.2f, c.text);
        hitPlain(r - 60, top, r, bottom, on ? music::pause : music::play);
    }
    private void drawTimersBelow(Painter p, Palette c, List<NamedTimer> active, long now) {
        // Room beside the video, less on narrower screens, keeping a place for "+2".
        float x = PAD + 4, room = (docked ? W : W - PAD - 364) - x - 20;
        float step = Math.min(224, (room - (active.size() > 2 ? 34 : 0)) / Math.min(2, active.size()));
        int shown = Math.min(2, active.size());
        for (int i = 0; i < shown; i++, x += step) {
            NamedTimer tm = active.get(i);
            p.text(Draw.fit(p, tm.name, 22, Painter.Weight.REGULAR, 0, step - 24), x, 274, 22, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0);
            countdown(p, c, tm, now, x, 326, 56, step - 18);
        }
        if (active.size() > shown) p.text("+" + (active.size() - shown), x - 10, 322, 23, Painter.Weight.MEDIUM, c.accent, Painter.LEFT, 0);
        hitPlain(PAD - 20, 250, W * 0.6f, 340, () -> show(Screen.TIMERS));
    }
    /** The player beside any other screen, so music carries on through a recipe or a timer. */
    private void drawDock(Painter p, Palette c, boolean touch) {
        TrackState track = music.track();
        YouTubeSession y = music.youtube();
        float l = W - DOCK + 8, r = l + 202, mid = (l + r) / 2;
        host.placePlayer(l, 104, r, 306);
        p.fillRect(l, 104, r, 306, 0xff000000);
        p.text(Draw.fit(p, track.title, 21, Painter.Weight.REGULAR, 0, r - l), l, 338, 21, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
        p.text(Draw.fit(p, track.artist, 18, Painter.Weight.REGULAR, 0, r - l), l, 363, 18, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0);
        boolean on = y.wanted();
        int before = hits.size();
        iconButton(p, c, mid - 44, 416, on ? Icons.Icon.PAUSE : Icons.Icon.PLAY, 25, c.text, true, on ? music::pause : music::play);
        iconButton(p, c, mid + 44, 416, Icons.Icon.SKIP_NEXT, 23, c.text, true, music::next);
        if (touch) hitPlain(l, 308, r, 378, this::openSong);
        else while (hits.size() > before) hits.remove(hits.size() - 1);
    }

    private boolean songOnHome(long now) {
        TrackState track = music.track();
        return track.hasTrack() && (track.playing || lastPlayingAt >= 0 && now - lastPlayingAt < PAUSED_ON_HOME_MS);
    }

    /** What the player really reports, with the two controls people reach for. */
    private void drawHomeSong(Painter p, Palette c, float x, float y, boolean compact) {
        TrackState track = music.track();
        float r = W - PAD + 6;
        if (compact) {
            float text = r - 72 - x;
            p.text(Draw.fit(p, track.title, 23, Painter.Weight.REGULAR, 0, text), x, y, 23, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
            p.text(Draw.fit(p, track.artist, 19, Painter.Weight.REGULAR, 0, text), x, y + 28, 19, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0);
            hitPlain(x - 24, 224, r - 66, 332, this::openSong);
            if (music.canToggle(track.playing)) iconButton(p, c, r - 30, y + 4, track.playing ? Icons.Icon.PAUSE : Icons.Icon.PLAY,
                    24, c.text, true, track.playing ? music::pause : music::play);
            return;
        }
        float art = 84, tx = x + art + 18, width = r - tx;
        if (!music.drawCover(p, x, y - 34, art)) {
            p.fillRoundRect(x, y - 34, x + art, y - 34 + art, 16, Colors.withAlpha(c.accent, 0.10f));
            Icons.draw(p, music.radio() != null && music.radio().active() ? Icons.Icon.RADIO : Icons.Icon.MUSIC, x + art / 2, y - 34 + art / 2, 32, 2, c.accent);
        }
        p.text(Draw.fit(p, track.title, 26, Painter.Weight.REGULAR, 0, width), tx, y, 26, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
        p.text(Draw.fit(p, track.artist, 21, Painter.Weight.REGULAR, 0, width), tx, y + 32, 21, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0);
        hitPlain(x - 12, 108, W, 210, this::openSong);
        float cy = 262, cx = x + 30;
        if (music.canSkip(false)) { iconButton(p, c, cx, cy, Icons.Icon.SKIP_PREV, 23, c.text, true, music::previous); cx += 82; }
        if (music.canToggle(track.playing)) { iconButton(p, c, cx, cy, track.playing ? Icons.Icon.PAUSE : Icons.Icon.PLAY, 25, c.text, true,
                track.playing ? music::pause : music::play); cx += 82; }
        if (music.canSkip(true)) iconButton(p, c, cx, cy, Icons.Icon.SKIP_NEXT, 23, c.text, true, music::next);
    }

    /** The weather stays one tap away when the tile is showing something else. */
    private void drawSmallWeather(Painter p, Palette c) {
        WeatherSnapshot w = host.weather();
        float r = W - 104, cy = 50;
        // An old temperature is worse than none.
        if (w != null && host.now() - w.fetchedAt > 3 * 3600_000L) w = null;
        String text = w == null ? i18n().weather : WeatherSnapshot.degrees(w.temperature);
        float tw = p.measure(text, 25, Painter.Weight.REGULAR, 0);
        String rain = w == null ? "" : w.rain(host.now()).brief(host.now(), i18n().spanish);
        if (!rain.isEmpty()) p.text(rain, r - tw - 54, cy + 8, 21, Painter.Weight.REGULAR, c.accent, Painter.RIGHT, 0);
        p.text(text, r, cy + 9, 25, Painter.Weight.REGULAR, c.text, Painter.RIGHT, 0);
        if (w == null) Icons.draw(p, Icons.Icon.SUN, r - tw - 26, cy, 25, 2, c.accent);
        else WeatherIcons.draw(p, w.code, Integer.valueOf(0).equals(w.isDay), r - tw - 28, cy, 32, c.muted, c.amber);
        hit(r - tw - 50, 20, r + 8, 80, 24, () -> show(Screen.WEATHER));
    }

    // ---- kitchen: the shopping list and the recipe, side by side

    private void drawKitchen(Painter p, Palette c) {
        I18n t = i18n();
        boolean es = t.spanish;
        header(p, c, t.kitchen, null, Screen.HOME);
        float gap = 20, w = (W - 2 * PAD - gap) / 2, top = 116, bottom = 436;
        float l = PAD, r = PAD + w;
        card(p, c, l, top, r, bottom, Icons.Icon.LIST, t.shoppingTitle, () -> show(Screen.SHOPPING));
        List<String> open = new ArrayList<>();
        for (ShoppingList.Item item : shopping.ordered()) if (!item.purchased) open.add(item.text);
        if (open.isEmpty()) {
            p.text(t.shoppingEmpty, l + 28, top + 128, 25, Painter.Weight.LIGHT, c.text, Painter.LEFT, 0);
        } else {
            int shown = Math.min(open.size() > 5 ? 4 : 5, open.size());
            for (int i = 0; i < shown; i++)
                p.text(Draw.fit(p, open.get(i), 28, Painter.Weight.REGULAR, 0, w - 56), l + 28, top + 124 + i * 43, 28,
                        Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
            if (open.size() > shown) p.text("+" + (open.size() - shown) + (es ? " más" : " more"), l + 28, top + 124 + shown * 43, 24,
                    Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0);
        }
        l = r + gap; r = l + w;
        card(p, c, l, top, r, bottom, Icons.Icon.BOOK, es ? "Receta" : "Recipe", () -> show(Screen.RECIPE));
        Recipe recipe = cook.recipe();
        if (!book.all().isEmpty()) pillRight(p, c, r - 16, top + 50, es ? "Todas" : "All", null, PillStyle.OUTLINE, c.hairline, () -> show(Screen.RECIPES));
        String about = recipe == null ? (es ? "Di «Oye Pepe, enséñame una receta de…» o envía una desde el móvil" : "Say “Hey Pepe, show me a recipe for…” or send one from your phone") : recipe.title;
        // Smaller only when a long title, or the narrow card beside a video, needs it.
        float fs = 34; List<String> lines;
        do { fs -= 2; lines = recipeWrap(p, about, fs, w - 56); } while (fs > 24 && lines.size() > 4);
        for (int i = 0; i < Math.min(4, lines.size()); i++)
            p.text(lines.get(i), l + 28, top + 128 + i * fs * 1.3f, fs, Painter.Weight.LIGHT, c.text, Painter.LEFT, 0);
        if (recipe != null) p.text((es ? "Paso " : "Step ") + (cook.index() + 1) + (es ? " de " : " of ") + recipe.steps.size(),
                l + 28, bottom - 28, 25, Painter.Weight.REGULAR, c.accent, Painter.LEFT, 0);
    }
    private void card(Painter p, Palette c, float l, float t, float r, float b, Icons.Icon icon, String title, Runnable action) {
        p.fillRoundRect(l, t, r, b, 24, c.surface);
        if (isPressed(l, t, r, b)) p.fillRoundRect(l, t, r, b, 24, Colors.withAlpha(c.accent, 0.10f));
        Icons.draw(p, icon, l + 44, t + 50, 30, 2.1f, c.accent);
        p.text(title, l + 74, t + 59, 25, Painter.Weight.REGULAR, c.accent, Painter.LEFT, 0);
        hitPlain(l, t, r, b, action);
    }

    // ---- local weather (home tile + dedicated landscape forecast)
    private String weatherStatusText(){
        boolean es=i18n().spanish;String s=host.weatherStatus();
        if("Loading".equals(s))return es?"Actualizando…":"Updating…";
        if("Set home town".equals(s))return es?"Elige tu localidad":"Set home town";
        if("Weather unavailable".equals(s))return es?"Sin conexión":"Weather unavailable";
        return s.isEmpty()?(es?"Sin datos":"No forecast yet"):s;
    }
    private void drawHomeWeather(Painter p,Palette c){
        WeatherSnapshot w=host.weather();boolean es=i18n().spanish;
        float x=W*.69f,r=W-PAD;
        hitPlain(x-12,112,W,330,()->show(Screen.WEATHER));
        if(w==null){
            Icons.draw(p,Icons.Icon.SUN,x+20,159,37,2,c.accent);
            p.text(es?"Tiempo":"Weather",x,216,25,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
            p.text(Draw.fit(p,weatherStatusText(),19,Painter.Weight.REGULAR,0,r-x),x,248,19,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);return;
        }
        // The household knows where it lives; today's range is what decides the coat. The town is on the forecast.
        String top=w.shortTown();java.time.LocalDate today=Instant.ofEpochMilli(host.now()).atZone(ZoneId.of(w.zone)).toLocalDate();
        for(WeatherSnapshot.Day d:w.days)if(d.date.equals(today)&&d.high!=null&&d.low!=null)
            top=(es?"Máx ":"High ")+WeatherSnapshot.degrees(d.high)+(es?"   Mín ":"   Low ")+WeatherSnapshot.degrees(d.low);
        p.text(Draw.fit(p,top,23,Painter.Weight.REGULAR,0,r-x),x,145,23,Painter.Weight.REGULAR,c.accent,Painter.LEFT,0);
        WeatherIcons.draw(p,w.code,Integer.valueOf(0).equals(w.isDay),r-28,195,56,c.muted,c.amber);
        p.text(WeatherSnapshot.degrees(w.temperature),x,229,76,Painter.Weight.LIGHT,c.text,Painter.LEFT,-0.02f);
        p.text(Draw.fit(p,WeatherSnapshot.condition(w.code,es),24,Painter.Weight.REGULAR,0,r-x),x,263,24,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
        String sub=host.now()-w.fetchedAt>60*60_000L?(es?"Datos antiguos":"Last forecast"):(w.feels==null?"":(es?"Sensación ":"Feels like ")+WeatherSnapshot.degrees(w.feels));
        // When it will rain, or stop, matters more than what it feels like.
        RainOutlook rain=w.rain(host.now());
        String when=rain.text(host.now(),ZoneId.of(w.zone),es,use24h());
        String line=when.isEmpty()?sub:when;float fs=Draw.shrinkToFit(p,line,when.isEmpty()?21:24,Painter.Weight.REGULAR,0,r-x+14,18);
        p.text(Draw.fit(p,line,fs,Painter.Weight.REGULAR,0,r-x+14),x,295,fs,Painter.Weight.REGULAR,rain.pressing()?c.amber:when.isEmpty()?c.muted:c.accent,Painter.LEFT,0);
    }
    private void drawWeather(Painter p,Palette c){
        boolean es=i18n().spanish;WeatherSnapshot w=host.weather();
        float right=header(p,c,es?"Tiempo":"Weather",null,Screen.HOME);
        String place=w!=null?w.shortTown():settings.homeTown;
        if(!place.isEmpty()){
            int comma=place.indexOf(',');if(comma>=0)place=place.substring(0,comma);
            p.text(Draw.fit(p,place,23,Painter.Weight.REGULAR,0,Math.max(100,right-320)),es?225:245,66,23,Painter.Weight.REGULAR,c.accent,Painter.LEFT,0);
        }
        if(w==null){
            Icons.draw(p,Icons.Icon.SUN,W/2,185,62,2,c.accent);
            centred(p, weatherStatusText(),W/2,253,31,Painter.Weight.REGULAR,c.text,Painter.CENTER,0);
            if(settings.homeTown.isEmpty())pill(p,c,W/2-142,285,W/2+142,348,es?"Configurar localidad":"Set home town",null,PillStyle.OUTLINE,c.accent,()->show(Screen.SETTINGS));
            else pill(p,c,W/2-90,285,W/2+90,348,es?"Actualizar":"Refresh",null,PillStyle.OUTLINE,c.accent,()->host.refreshWeather(true));
            return;
        }
        float l=PAD-5,split=W*.53f,r=W-PAD+6,lr=split-24;
        // Current conditions; compact but large enough for a 5-inch landscape display.
        p.text(es?"AHORA":"NOW",l,110,18,Painter.Weight.MEDIUM,c.accent,Painter.LEFT,.06f);
        p.text(WeatherSnapshot.degrees(w.temperature),l-3,192,93,Painter.Weight.LIGHT,c.text,Painter.LEFT,-.025f);
        WeatherIcons.draw(p,w.code,Integer.valueOf(0).equals(w.isDay),lr-51,154,94,c.muted,c.amber);
        p.text(Draw.fit(p,WeatherSnapshot.condition(w.code,es),27,Painter.Weight.REGULAR,0,lr-l),l,227,27,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
        String details=(es?"Sensación ":"Feels like ")+WeatherSnapshot.degrees(w.feels)
                +(w.wind==null?"":("  ·  "+Math.round(w.wind)+" mph"));
        p.text(Draw.fit(p,details,21,Painter.Weight.REGULAR,0,lr-l),l,258,21,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
        String rain=!w.rainComplete?(es?"Lluvia próxima hora: sin datos":"Next hour rain: unavailable"):
                w.nextHourRain>0?(es?"Posible lluvia en la próxima hora":"Rain possible in the next hour"):(es?"Sin lluvia prevista próxima hora":"No rain forecast next hour");
        RainOutlook ahead=w.rain(host.now());
        String when=ahead.text(host.now(),ZoneId.of(w.zone),es,use24h());
        if(!when.isEmpty())rain=when;
        p.text(Draw.fit(p,rain,23,Painter.Weight.MEDIUM,0,lr-l),l,291,23,Painter.Weight.MEDIUM,ahead.pressing()?c.amber:c.accent,Painter.LEFT,0);
        p.line(l,306,lr,306,1,c.hairline);
        p.text(es?"PRÓXIMAS HORAS · LLUVIA":"NEXT HOURS · RAIN",l,332,19,Painter.Weight.MEDIUM,c.accent,Painter.LEFT,.02f);
        float cell=(lr-l)/6,hour=Draw.shrinkToFit(p,use24h()?"00:00":"12 pm",20,Painter.Weight.REGULAR,0,cell-6,15);
        if(w.hours.isEmpty())p.text(es?"Sin previsión por hora":"Hourly forecast unavailable",l,385,22,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
        for(int i=0;i<w.hours.size();i++){
            WeatherSnapshot.Hour h=w.hours.get(i);float cx=l+cell*(i+.5f);
            String time=h.time.format(DateTimeFormatter.ofPattern(use24h()?"HH:mm":"h a",es?new Locale("es","ES"):Locale.UK)).toLowerCase(es?new Locale("es","ES"):Locale.UK);
            p.text(Draw.fit(p,time,hour,Painter.Weight.REGULAR,0,cell-3),cx,361,hour,Painter.Weight.REGULAR,c.muted,Painter.CENTER,0);
            WeatherIcons.draw(p,h.code,Integer.valueOf(0).equals(h.isDay),cx,386,36,c.muted,c.amber);
            p.text(WeatherSnapshot.degrees(h.temperature),cx,427,25,Painter.Weight.MEDIUM,c.text,Painter.CENTER,0);
            p.text(WeatherSnapshot.percent(h.chance),cx,454,20,Painter.Weight.REGULAR,c.accent,Painter.CENTER,0);
        }
        p.line(split,104,split,456,1,c.hairline);
        // Seven-day forecast, with comparable temperature ranges and chance of precipitation.
        float dx=split+20;float span=r-dx;
        p.text(es?"7 DÍAS":"7 DAYS",dx,110,18,Painter.Weight.MEDIUM,c.accent,Painter.LEFT,.06f);
        p.text(es?"Mín / Máx":"Low / High",r-76,110,18,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
        p.text(es?"Lluvia":"Rain",r,110,18,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
        if(w.days.isEmpty())p.text(Draw.fit(p,es?"Sin previsión diaria":"Daily forecast unavailable",22,Painter.Weight.REGULAR,0,W-dx-8),dx,163,22,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
        for(int i=0;i<w.days.size();i++){
            WeatherSnapshot.Day d=w.days.get(i);float y=151+i*42;
            boolean today=d.date.equals(Instant.ofEpochMilli(host.now()).atZone(ZoneId.of(w.zone)).toLocalDate());
            String day=today?(es?"Hoy":"Today"):d.date.format(DateTimeFormatter.ofPattern("EEE",es?new Locale("es","ES"):Locale.UK));
            p.text(day,dx,y,25,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
            WeatherIcons.draw(p,d.code,false,dx+span*.34f,y-7,31,c.muted,c.amber);
            p.text(WeatherSnapshot.degrees(d.low),dx+span*.60f,y,25,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
            p.text(WeatherSnapshot.degrees(d.high),dx+span*.78f,y,25,Painter.Weight.MEDIUM,c.text,Painter.RIGHT,0);
            p.text(WeatherSnapshot.percent(d.chance),r,y,21,Painter.Weight.REGULAR,c.accent,Painter.RIGHT,0);
            if(i<w.days.size()-1)p.line(dx,y+14,r,y+14,.8f,c.hairline);
        }
        String clock=Instant.ofEpochMilli(w.fetchedAt).atZone(ZoneId.of(w.zone)).format(DateTimeFormatter.ofPattern("HH:mm"));
        boolean old=host.now()-w.fetchedAt>60*60_000L||"Weather unavailable".equals(host.weatherStatus());
        String updated=(old?(es?"Última previsión ":"Last forecast "):(es?"Actualizado ":"Updated "))+clock+" · Open-Meteo";
        p.text(Draw.fit(p,updated,15,Painter.Weight.REGULAR,0,r-dx),dx,464,15,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
        hitPlain(dx,446,r,480,()->host.refreshWeather(true));
    }

    // ---- timers

    private void drawTimers(Painter p, Palette c) {
        long now = host.now();
        I18n t = i18n();
        float right = header(p, c, t.timers, null, Screen.HOME);
        pillRight(p, c, right, 52, t.newTimer, Icons.Icon.PLUS, PillStyle.OUTLINE, c.accent, this::openNewTimer);

        List<NamedTimer> list = timers.sorted(now);
        if (list.isEmpty()) {
            maxScroll[Screen.TIMERS.ordinal()] = 0;
            centred(p, t.noTimers, W / 2, 210, 32, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0.01f);
            centred(p, t.noTimersHint, W / 2, 256, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0.02f);
            // Quick-start presets.
            int n = 4;
            String[] labels = new String[n];
            float[] widths = new float[n];
            float total = 0, gap = 16;
            for (int i = 0; i < n; i++) {
                labels[i] = t.presetNames[i] + " · " + PRESET_MINUTES[i] + " min";
                widths[i] = p.measure(labels[i], 22, Painter.Weight.MEDIUM, 0.02f) + 52;
                float grown = total + widths[i] + (i > 0 ? gap : 0);
                if (grown > W - 2 * PAD + 8) { n = i; break; }
                total = grown;
            }
            float x = W / 2 - total / 2;
            for (int i = 0; i < n; i++) {
                final int idx = i;
                pill(p, c, x, 300, x + widths[i], 364, labels[i], null, PillStyle.OUTLINE, c.hairline, () -> {
                    startTimer(t.presetNames[idx], PRESET_MINUTES[idx] * 60_000L);
                });
                x += widths[i] + gap;
            }
            return;
        }

        float top = HEADER + 4, rowH = 118;
        int si = Screen.TIMERS.ordinal();
        maxScroll[si] = Math.max(0, list.size() * rowH - (H - top));
        scroll[si] = Math.min(scroll[si], maxScroll[si]);
        p.save();
        p.clip(0, top, W, H);
        for (int i = 0; i < list.size(); i++) {
            float y0 = top + i * rowH - scroll[si];
            if (y0 > H || y0 + rowH < top) continue;
            drawTimerRow(p, c, list.get(i), y0, rowH, now, top);
        }
        p.restore();
        drawScrollbar(p, c, si, top);
    }

    private void drawTimerRow(Painter p, Palette c, NamedTimer tm, float y0, float rowH, long now, float clipTop) {
        I18n t = i18n();
        boolean ringing = tm.isRinging();
        boolean paused = tm.state == NamedTimer.State.PAUSED;
        if (tm.reminder && !ringing) {
            Icons.draw(p, Icons.Icon.BELL, PAD + 11, y0 + 25, 22, 1.9f, c.accent);
            String often = tm.repeat == null ? "" : tm.repeat.text(t.spanish);
            if (!often.isEmpty()) p.text(Draw.fit(p, often, 21, Painter.Weight.REGULAR, 0, W - 2 * PAD - 100 - p.measure(whenText(tm.endAtMs, now), 50, Painter.Weight.LIGHT, 0)), W - PAD - 72, y0 + 90, 21, Painter.Weight.REGULAR, c.accent, Painter.RIGHT, 0);
            p.text(Draw.fit(p, tm.name, 23, Painter.Weight.REGULAR, 0.02f, W - 2 * PAD - 100), PAD + 34, y0 + 32, 23, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0.02f);
            p.text(whenText(tm.endAtMs, now), PAD - 2, y0 + 90, 50, Painter.Weight.LIGHT, c.text, Painter.LEFT, 0);
            p.line(PAD, y0 + rowH - 6, W - PAD, y0 + rowH - 6, 2f, c.hairline);
            final int rid = tm.id;
            if (y0 + 30 >= clipTop) iconButton(p, c, W - PAD - 26, y0 + 62, Icons.Icon.CLOSE, 24, c.muted, false, () -> { timers.cancel(rid); host.timersChanged(); });
            return;
        }
        // "Ready at 19:05" helps when planning the rest of the meal.
        String label = paused ? tm.name + " · " + t.paused : ringing || tm.remaining(now) < 10 * 60_000L ? tm.name : tm.name + (t.spanish ? "  ·  listo a las " : "  ·  ready at ") + clockText(tm.endAtMs + 59_999);
        p.text(Draw.fit(p, label, 23, Painter.Weight.REGULAR, 0.02f, W * 0.45f), PAD, y0 + 32, 23,
                Painter.Weight.REGULAR, ringing ? c.terracotta : c.muted, Painter.LEFT, 0.02f);
        if (ringing) {
            p.text(t.done, PAD - 3, y0 + 94, 62, Painter.Weight.LIGHT, c.terracotta, Painter.LEFT, 0);
        } else {
            Draw.tabular(p, Durations.clock(tm.remainingSeconds(now)), PAD - 3, y0 + 94, 62,
                    Painter.Weight.LIGHT, paused ? c.muted : c.text, Painter.LEFT);
        }
        // Progress doubles as the row divider.
        float ly = y0 + rowH - 6;
        p.line(PAD, ly, W - PAD, ly, 2f, c.hairline);
        float prog = tm.progress(now);
        if (prog > 0) p.line(PAD, ly, PAD + (W - 2 * PAD) * prog, ly, 2f, ringing ? c.terracotta : c.accent);

        // Controls, right to left. Only register targets fully inside the list area.
        float cy = y0 + 62;
        boolean visible = cy - 32 >= clipTop;
        float cx = W - PAD - 26;
        final int id = tm.id;
        if (visible) {
            iconButton(p, c, cx, cy, Icons.Icon.CLOSE, 24, c.muted, false, () -> {
                timers.cancel(id);
                host.timersChanged();
            });
            float l = pillRight(p, c, cx - 46, cy, t.plusMinute, null, PillStyle.OUTLINE, c.hairline, () -> {
                timers.extend(id, 60_000L, host.now());
                host.timersChanged();
            });
            if (!ringing) {
                iconButton(p, c, l - 50, cy, paused ? Icons.Icon.PLAY : Icons.Icon.PAUSE, 24, c.text, true, () -> {
                    if (timers.byId(id).state == NamedTimer.State.PAUSED) timers.resume(id, host.now());
                    else timers.pause(id, host.now());
                    host.timersChanged();
                });
            }
        }
    }

    private void drawScrollbar(Painter p, Palette c, int si, float top) {
        if (maxScroll[si] <= 0) return;
        float viewH = H - top - 16, contentH = viewH + maxScroll[si];
        float barH = Math.max(40, viewH * viewH / contentH);
        float y = top + 8 + (viewH - barH) * (scroll[si] / maxScroll[si]);
        p.line(W - 14, y, W - 14, y + barH, 4, c.hairline);
    }

    private void openNewTimer() {
        draftName = "";
        draftSeconds = 0;
        draftAtTime = false;
        draftRepeat = 0;
        show(Screen.NEW_TIMER);
    }

    private void drawNewTimer(Painter p, Palette c) {
        I18n t = i18n();
        float headerRight = header(p, c, t.newTimerTitle, null, Screen.TIMERS);
        segmented(p, c, headerRight, 52, t.spanish ? new String[]{"Duración", "A una hora"} : new String[]{"For a while", "At a time"}, draftAtTime ? 1 : 0, i -> {
            draftAtTime = i == 1;
            draftAt = (host.now() / 1800_000 + 1) * 1800_000; // the next half hour
            draftRepeat = 0;
            host.requestRedraw();
        });

        // Left: name choices.
        float colL = PAD, colR = W * 0.47f, gap = 14, chipH = 58;
        float chipW = (colR - colL - gap) / 2;
        String[] names = new String[t.presetNames.length + 1];
        System.arraycopy(t.presetNames, 0, names, 0, t.presetNames.length);
        boolean customSelected = !draftName.isEmpty() && indexOf(t.presetNames, draftName) < 0;
        names[names.length - 1] = customSelected ? draftName : t.custom;
        for (int i = 0; i < names.length; i++) {
            int col = i % 2, row = i / 2;
            float l = colL + col * (chipW + gap), top = 116 + row * (chipH + gap);
            boolean custom = i == names.length - 1;
            boolean sel = custom ? customSelected : names[i].equals(draftName);
            if (sel) {
                p.fillRoundRect(l, top, l + chipW, top + chipH, chipH / 2, c.surface);
                p.strokeRoundRect(l, top, l + chipW, top + chipH, chipH / 2, 1.6f, c.accent);
            } else {
                pressedBg(p, c, l, top, l + chipW, top + chipH, chipH / 2);
                p.strokeRoundRect(l, top, l + chipW, top + chipH, chipH / 2, 1.2f, c.hairline);
            }
            String label = Draw.fit(p, names[i], 23, Painter.Weight.REGULAR, 0.01f, chipW - 28);
            centred(p, label, l + chipW / 2, top + chipH / 2 + 8, 23, sel ? Painter.Weight.MEDIUM : Painter.Weight.REGULAR,
                    c.text, Painter.CENTER, 0.01f);
            final int idx = i;
            hit(l, top, l + chipW, top + chipH, chipH / 2, () -> {
                if (idx == names.length - 1) {
                    host.requestText(t.timerNameTitle, t.genericTimer, customSelected ? draftName : "", text -> {
                        draftName = text.trim();
                        host.requestRedraw();
                    });
                } else {
                    draftName = t.presetNames[idx];
                    if (draftSeconds == 0 || isPresetDuration(draftSeconds)) draftSeconds = PRESET_MINUTES[idx] * 60L;
                    host.requestRedraw();
                }
            });
        }

        // Right: duration.
        float rx = (W * 0.53f + W - PAD) / 2;
        if (draftAtTime) { drawDraftTime(p, c, t, rx); return; }
        Draw.tabular(p, Durations.clock(draftSeconds), rx, 214, 108, Painter.Weight.LIGHT,
                draftSeconds == 0 ? c.muted : c.text, Painter.CENTER);
        p.text(t.minutesCaption, rx, 250, 20, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0.06f);
        String[] steps = {t.minus1, t.plus1, t.plus5, t.plus10};
        final int[] deltas = {-1, 1, 5, 10};
        float bw = 76, bg = 12, total = bw * 4 + bg * 3, x = rx - total / 2;
        for (int i = 0; i < 4; i++) {
            final int d = deltas[i];
            pill(p, c, x, 274, x + bw, 330, steps[i], null, PillStyle.OUTLINE, c.hairline, () -> {
                draftSeconds = Math.max(0, Math.min(23 * 3600 + 59 * 60, draftSeconds + d * 60L));
                host.requestRedraw();
            });
            x += bw + bg;
        }
        boolean ready = draftSeconds > 0;
        float sw = 248;
        pill(p, c, rx - sw / 2, 360, rx + sw / 2, 428, t.start, Icons.Icon.PLAY,
                ready ? PillStyle.FILLED : PillStyle.OUTLINE, ready ? c.accent : c.hairline, () -> {
                    if (draftSeconds <= 0) return;
                    // When twelve are already running, the list itself shows why.
                    startTimer(draftName.isEmpty() ? t.genericTimer : draftName, draftSeconds * 1000L);
                    show(Screen.TIMERS);
                });
    }

    /** 0 once, 1 every day, 2 Monday to Friday, 3 weekends, 4 every week on the day shown. */
    private int draftRepeat;
    private int draftDays() {
        switch (draftRepeat) {
            case 1: return Repeat.DAILY;
            case 2: return Repeat.WEEKDAYS;
            case 3: return Repeat.WEEKEND;
            case 4: return Repeat.bit(Instant.ofEpochMilli(draftAt).atZone(timeZone.toZoneId()).getDayOfWeek());
            default: return 0;
        }
    }
    private void drawDraftTime(Painter p, Palette c, I18n t, float rx) {
        long now = host.now();
        while (draftAt <= now) draftAt += 300_000 - draftAt % 300_000;
        // "Mon to Fri" picked on a Saturday starts on Monday, and the screen says so.
        int days = draftDays();
        java.time.ZoneId zone = timeZone.toZoneId();
        final long at = days == 0 ? draftAt : Repeat.at(days, 1, draftAt, zone).first(draftAt, zone);
        String[] tp = timeParts(at);
        p.text(tp[0], rx, 196, 96, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0);
        String when = whenText(at, now), day = when.equals(clockText(at)) ? (t.spanish ? "Hoy" : "Today") : when.substring(0, when.length() - clockText(at).length()).trim();
        p.text(tp[1].isEmpty() ? day : tp[1] + "  ·  " + day, rx, 230, 20, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0.03f);
        String[] steps = {"−1 h", "+1 h", "−5", "+5"};
        final long[] by = {-3600_000L, 3600_000L, -300_000L, 300_000L};
        float bw = 76, bg = 12, x = rx - (bw * 4 + bg * 3) / 2;
        for (int i = 0; i < 4; i++, x += bw + bg) {
            final long d = by[i];
            pill(p, c, x, 250, x + bw, 304, steps[i], null, PillStyle.OUTLINE, c.hairline, () -> {
                long next = draftAt + d;
                // Going back past now means the same time tomorrow.
                if (next <= host.now()) next += 24 * 3600_000L;
                draftAt = Math.min(next, host.now() + 7 * 24 * 3600_000L);
                host.requestRedraw();
            });
        }
        float half = (bw * 4 + bg * 3 - bg) / 2, l = rx - half - bg / 2;
        pill(p, c, l, 316, l + half, 370, t.spanish ? "Otro día" : "Next day", null, PillStyle.OUTLINE, c.hairline, () -> {
            java.time.ZonedDateTime z = Instant.ofEpochMilli(draftAt).atZone(zone);
            // "Every Tue" moves on with the day; "Every day" and the like would only move back.
            if (draftRepeat > 0 && draftRepeat < 4) draftRepeat = 0;
            z = z.plusDays(1);
            // After a week it is back at the first day.
            if (z.toInstant().toEpochMilli() - host.now() > 7 * 24 * 3600_000L) z = z.minusWeeks(1);
            if (z.toInstant().toEpochMilli() <= host.now()) z = z.plusDays(1);
            draftAt = z.toInstant().toEpochMilli();
            host.requestRedraw();
        });
        boolean again = draftRepeat != 0;
        String often = again ? new Repeat(days, 1, 0).text(t.spanish) : t.spanish ? "Una vez" : "Once";
        float ol = l + half + bg;
        pill(p, c, ol, 316, ol + half, 370, Draw.fit(p, often, 22, Painter.Weight.MEDIUM, 0.02f, half - 16), null, PillStyle.OUTLINE, again ? c.accent : c.hairline, () -> {
            draftRepeat = (draftRepeat + 1) % 5;
            host.requestRedraw();
        });
        pill(p, c, rx - 124, 386, rx + 124, 450, t.spanish ? "Avísame" : "Remind me", Icons.Icon.BELL, PillStyle.FILLED, c.accent, () -> {
            try {
                String what = draftName.isEmpty() ? (t.spanish ? "Recordatorio" : "Reminder") : draftName;
                if (days == 0) timers.remind(what, at, host.now()); else timers.remind(what, at, host.now(), days, 1);
            }
            catch (IllegalArgumentException | IllegalStateException full) { notice(full.getMessage(), 5000); return; }
            host.timersChanged();
            show(Screen.TIMERS);
        });
    }

    /** False when the list is already full; the caller says so rather than failing. */
    private boolean startTimer(String name, long durationMs) {
        try { timers.start(name, durationMs, host.now()); }
        catch (IllegalStateException full) { return false; }
        host.timersChanged();
        return true;
    }

    /** Centred text made to fit: beside a video a screen has only three quarters of its width. */
    private void centred(Painter p, String s, float x, float y, float size, Painter.Weight w, int color, int align, float tracking) {
        float room = 2 * Math.min(x, W - x) - 40;
        float fitted = Draw.shrinkToFit(p, s, size, w, tracking, room, Math.min(size, 15));
        p.text(Draw.fit(p, s, fitted, w, tracking, room), x, y, fitted, w, color, align, tracking);
    }

    private static boolean isPresetDuration(long seconds) {
        for (int m : PRESET_MINUTES) if (m * 60L == seconds) return true;
        return false;
    }

    private static int indexOf(String[] a, String s) {
        for (int i = 0; i < a.length; i++) if (a[i].equals(s)) return i;
        return -1;
    }

    // ---- shopping

    private void drawShopping(Painter p, Palette c) {
        I18n t = i18n();
        if (listCode && shopping.remainingCount() > 0) { drawListCode(p, c, t); return; }
        int remaining = shopping.remainingCount();
        float right = header(p, c, t.shoppingTitle, null, Screen.KITCHEN);
        float l = pillRight(p, c, right, 52, t.add, Icons.Icon.PLUS, PillStyle.OUTLINE, c.accent, () ->
                host.requestText(t.addItemTitle, t.addItemHint, "", text -> {
                    for (String part : text.split("\\s*,\\s*")) shopping.add(part, host.now());
                    host.shoppingChanged();
                    host.requestRedraw();
                }));
        if (remaining > 0) { iconButton(p, c, l - 46, 52, Icons.Icon.PHONE, 25, c.accent, true, this::showListCode); l -= 78; }
        // The tick on the button is the tick on the items it removes.
        if (shopping.purchasedCount() > 0) l = pillRight(p, c, l - 8, 52, t.clearBought, Icons.Icon.CHECK, PillStyle.QUIET, c.hairline, () -> {
            shopping.clearPurchased();
            host.shoppingChanged();
        });
        // How many are left, where there is room for it.
        float from = 116 + p.measure(t.shoppingTitle, 32, Painter.Weight.REGULAR, 0.005f);
        String sub = shopping.all().isEmpty() ? "" : remaining + " " + t.toBuy;
        if (from + p.measure(sub, 22, Painter.Weight.REGULAR, 0.02f) < l) p.text(sub, from, 66, 22, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0.02f);

        List<ShoppingList.Item> items = shopping.ordered();
        int si = Screen.SHOPPING.ordinal();
        if (items.isEmpty()) {
            maxScroll[si] = 0;
            Icons.draw(p, Icons.Icon.LIST, W / 2, 210, 48, 2f, c.accent);
            centred(p, t.shoppingEmpty, W / 2, 292, 30, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0.01f);
            centred(p, t.shoppingEmptyHint, W / 2, 334, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0.02f);
            return;
        }
        float top = HEADER + 6, rowH = 68, colGap = 40;
        float colW = (W - 2 * PAD - colGap) / 2;
        int visibleRows = (int) ((H - top - 8) / rowH);
        int perCol = Math.max(visibleRows, (items.size() + 1) / 2);
        maxScroll[si] = Math.max(0, perCol * rowH - (H - top - 8));
        scroll[si] = Math.min(scroll[si], maxScroll[si]);
        p.save();
        p.clip(0, top, W, H);
        for (int i = 0; i < items.size(); i++) {
            int col = i / perCol, row = i % perCol;
            float x = PAD + col * (colW + colGap);
            float y = top + row * rowH - scroll[si];
            if (y + rowH < top || y > H) continue;
            drawItem(p, c, items.get(i), x, y, colW, rowH, top);
        }
        p.restore();
        drawScrollbar(p, c, si, top);
    }

    /** What is still to buy, for a phone to scan on the way out. Nothing leaves the display except through the camera. */
    private void drawListCode(Painter p, Palette c, I18n t) {
        boolean es = t.spanish;
        header(p, c, es ? "Llévate la lista" : "Take the list with you", null, Screen.SHOPPING);
        List<String> names = new ArrayList<>();
        for (ShoppingList.Item i : shopping.ordered()) if (!i.purchased) names.add(i.text);
        String key = listAsText + "\n" + String.join("\n", names);
        if (!key.equals(qrText)) {
            qrText = key; qr = null;
            for (qrItems = names.size(); qrItems > 0 && qr == null; ) {
                String text = t.shoppingTitle + "\n- " + String.join("\n- ", names.subList(0, qrItems));
                try { qr = Qr.of(listAsText ? text : "https://wa.me/?text=" + java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")); } catch (java.io.UnsupportedEncodingException e) { throw new AssertionError(e); }
                if (qr == null) qrItems--;
            }
        }
        float size = 332, left = W - PAD - size, w = left - PAD - 36;
        drawQr(p, left, 112, size);
        float y = paragraph(p, listAsText ? (es ? "Escanea el código con la cámara y copia el texto." : "Scan this with your phone's camera and copy the text.")
                : es ? "Escanea el código con la cámara. Se abre WhatsApp con la lista: envíatela a ti o a quien vaya a comprar." : "Scan this with your phone's camera. WhatsApp opens with the list: send it to yourself, or to whoever is shopping.", PAD, 148, w, 27, 5, c.text);
        if (qrItems < names.size()) paragraph(p, es ? "Solo caben los primeros " + qrItems + " de " + names.size() + "." : "Only the first " + qrItems + " of " + names.size() + " fit.", PAD, y + 8, w, 21, 2, c.terracotta);
        float at = PAD;
        String[] ways = {"WhatsApp", es ? "Texto" : "Plain text"};
        for (int i = 0; i < 2; i++) {
            final boolean plain = i == 1; float pw = p.measure(ways[i], 22, Painter.Weight.MEDIUM, 0.02f) + 52;
            pill(p, c, at, 384, at + pw, 440, ways[i], null, plain == listAsText ? PillStyle.FILLED : PillStyle.OUTLINE, plain == listAsText ? c.accent : c.hairline, () -> { listAsText = plain; });
            at += pw + 14;
        }
    }
    /** Always dark on light, whatever the theme, because that is what cameras expect. */
    private void drawQr(Painter p, float x, float y, float size) {
        p.fillRoundRect(x, y, x + size, y + size, 18, 0xfff4efe6);
        if (qr == null) return;
        // Whole pixels keep the edges sharp; the border of four squares is part of the standard.
        float unit = (float) Math.floor(size / (qr.size + 8)), ox = Math.round(x + (size - unit * qr.size) / 2), oy = Math.round(y + (size - unit * qr.size) / 2);
        for (int r = 0; r < qr.size; r++) for (int a = 0; a < qr.size; a++) {
            if (!qr.dark(a, r)) continue;
            int b = a; while (b < qr.size && qr.dark(b, r)) b++;
            p.fillRect(ox + a * unit, oy + r * unit, ox + b * unit, oy + (r + 1) * unit, 0xff15140f);
            a = b;
        }
    }

    private void drawItem(Painter p, Palette c, ShoppingList.Item item, float x, float y, float w, float h, float clipTop) {
        float cy = y + h / 2;
        boolean visible = y >= clipTop - 1;
        if (visible) pressedBg(p, c, x - 12, y + 4, x + w - 64, y + h - 4, 14);
        if (item.purchased) {
            p.circle(x + 16, cy, 14, 0, c.sage);
            Icons.draw(p, Icons.Icon.CHECK, x + 16, cy, 20, 2.4f, c.background);
        } else {
            p.circle(x + 16, cy, 14, 1.6f, c.muted);
        }
        float tx = x + 48, maxW = w - 48 - 64;
        String text = Draw.fit(p, item.text, 26, Painter.Weight.REGULAR, 0.005f, maxW);
        p.text(text, tx, cy + 9, 26, Painter.Weight.REGULAR, item.purchased ? c.muted : c.text, Painter.LEFT, 0.005f);
        if (item.purchased) {
            float tw = p.measure(text, 26, Painter.Weight.REGULAR, 0.005f);
            p.line(tx, cy + 1, tx + tw, cy + 1, 1.6f, c.muted);
        }
        if (!visible) return;
        final int id = item.id;
        hitPlain(x - 12, y, x + w - 64, y + h, () -> {
            shopping.toggle(id);
            host.shoppingChanged();
        });
        iconButton(p, c, x + w - 26, cy, Icons.Icon.CLOSE, 20, c.muted, false, () -> {
            shopping.remove(id);
            host.shoppingChanged();
        });
    }

    // ---- local media and display controls
    private void drawControls(Painter p,Palette c){
        boolean es=i18n().spanish;
        header(p,c,es?"Controles":"Controls",null,Screen.HOME);
        float r=W-PAD;
        int v=host.volumePercent(),b=host.brightnessPercent();
        controlRow(p,c,es?"Volumen":"Volume",v<0?"—":v+"%",168,v,0,()->host.volume("down",-1),()->host.volume("up",-1),x->host.volume("set",x));
        p.line(PAD,230,r,230,1,c.hairline);
        String mode=settings.brightnessAuto?(host.ambientBrightness()?(es?"Luz ambiental":"Ambient light"):(es?"Según la hora":"Time of day")):(es?"Manual":"Manual");
        controlRow(p,c,es?"Brillo":"Brightness",b+"%  ·  "+mode,292,b,10,()->host.brightness("down",-1),()->host.brightness("up",-1),x->host.brightness("set",x));
        segmented(p,c,r,398,new String[]{es?"Automático":"Auto",es?"Manual":"Manual"},settings.brightnessAuto?0:1,
                i->host.brightness(i==0?"auto":"set",host.brightnessPercent()));
        pill(p,c,PAD,370,PAD+250,426,es?"Todos los ajustes":"All settings",Icons.Icon.SLIDERS,PillStyle.OUTLINE,c.hairline,()->show(Screen.SETTINGS));
        String error=host.controlsError();
        if(!error.isEmpty())p.text(Draw.fit(p,error,18,Painter.Weight.REGULAR,0,W-2*PAD),PAD,455,18,Painter.Weight.REGULAR,c.terracotta,Painter.LEFT,0);
    }
    /** A level to slide or tap along, with a step either way at its ends. */
    private void controlRow(Painter p,Palette c,String name,String detail,float cy,int value,int least,Runnable down,Runnable up,IntConsumer set){
        float r=W-PAD,l=W*.38f;
        p.text(Draw.fit(p,name,30,Painter.Weight.REGULAR,0,l-PAD-16),PAD,cy-6,30,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
        fitted(p,detail,PAD,cy+28,23,l-PAD-16,c.muted);
        iconButton(p,c,l+30,cy,Icons.Icon.MINUS,26,c.text,true,down);
        iconButton(p,c,r-30,cy,Icons.Icon.PLUS,26,c.text,true,up);
        float from=l+92,to=r-92;
        p.line(from,cy,to,cy,14,c.hairline);
        if(value>0)p.line(from,cy,from+(to-from)*Math.min(100,value)/100f,cy,14,c.accent);
        if(value>=0){
            p.circle(from+(to-from)*Math.min(100,value)/100f,cy,16,0,c.text);
            sliders.add(new Slider(from,to,cy-40,cy+40,least,set));
        }
    }

    // ---- settings

    private static final int[] SETTING_ROWS = {7, 4, 3, 8};
    private void drawSettings(Painter p, Palette c) {
        I18n t = i18n(); boolean es = t.spanish;
        float right = header(p, c, t.settings, null, Screen.CONTROLS);
        int si = Screen.SETTINGS.ordinal();
        String[] tabs = {es ? "General" : "General", "Pepe", t.music2, es ? "Pantalla" : "Screen"};
        // In the header where it fits, otherwise on a line of its own.
        float room = 0; for (String s : tabs) room += Math.max(MIN_TARGET, p.measure(s, 21, Painter.Weight.REGULAR, 0.01f) + 40);
        boolean beside = right - room > 124 + p.measure(t.settings, 32, Painter.Weight.REGULAR, 0.005f);
        segmented(p, c, beside ? right : W - PAD, beside ? 52 : 126, tabs, settingsTab, i -> { settingsTab = i; scroll[si] = 0; host.requestRedraw(); });
        float top = beside ? HEADER + 4 : HEADER + 64, rowH = 80;
        String[] themes = t.themeNames();
        int rows = SETTING_ROWS[settingsTab];
        maxScroll[si] = Math.max(0, rows * rowH + (settingsTab == 0 ? 56 : 8) - (H - top));
        scroll[si] = Math.min(scroll[si], maxScroll[si]);
        p.save();
        p.clip(0, top, W, H);
        float y = top - scroll[si];
        float r = W - PAD;

        if (settingsTab == 0) {
            y = settingRow(p, c, y, rowH, top, es ? "Claves y conexiones" : "Keys and connections", (cy) ->
                    pillRight(p, c, r, cy, es ? "Configurar desde el móvil" : "Set up from your phone", Icons.Icon.PHONE, PillStyle.OUTLINE, c.accent, () -> showPhone("")));
            y = settingRow(p, c, y, rowH, top, es ? "Compartir desde el móvil" : "Share from your phone", (cy) -> {
                int linked = host.linkedPhones();
                float left = pillRight(p, c, r, cy, es ? "Vincular un móvil" : "Link a phone", Icons.Icon.PHONE, PillStyle.OUTLINE, c.accent, () -> showPhone("link"));
                if (linked > 0) pillRight(p, c, left - 12, cy, linked + (es ? linked == 1 ? " vinculado" : " vinculados" : " linked"), null, PillStyle.OUTLINE, c.hairline, host::managePhones);
            });
            y = settingRow(p, c, y, rowH, top, t.language, (cy) -> segmented(p, c, r, cy,
                    new String[]{t.auto, "English", "Español"}, settings.language.ordinal(), i -> {
                        settings.language = Settings.Language.values()[i];
                        host.settingsChanged();
                    }));
            y = settingRow(p, c, y, rowH, top, t.clock, (cy) -> segmented(p, c, r, cy,
                    new String[]{t.auto, t.h24, t.h12}, settings.clock.ordinal(), i -> {
                        settings.clock = Settings.Clock.values()[i];
                        host.settingsChanged();
                    }));
            y = settingRow(p,c,y,rowH,top,t.spanish?"Ciudad de casa":"Home town",cy->{
                float left=pillRight(p,c,r,cy,t.spanish?"Editar":"Edit",null,PillStyle.OUTLINE,c.accent,()->host.requestText(
                        t.spanish?"Ciudad de casa":"Home town",t.spanish?"Ciudad, región, país":"Town, region, country",settings.homeTown,text->{
                            settings.homeTown=org.echoreborn.display.core.weather.LocalInfo.cleanTown(text);host.settingsChanged();host.requestRedraw();
                        }));
                p.text(Draw.fit(p,settings.homeTown.isEmpty()?t.notSet:settings.homeTown,21,Painter.Weight.REGULAR,0,left-PAD-240),
                        left-20,cy+8,21,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
            });
            y = settingRow(p,c,y,rowH,top,t.spanish?"Paseos desde":"Walks start from",cy->{
                float left=pillRight(p,c,r,cy,t.spanish?"Editar":"Edit",null,PillStyle.OUTLINE,c.accent,()->host.requestText(
                        t.spanish?"Tu calle o código postal":"Your postcode or street",t.spanish?"Para que Pepe calcule cuánto se tarda andando":"So Pepe can work out walking times",settings.homeStreet,text->{
                            settings.homeStreet=org.echoreborn.display.core.weather.LocalInfo.cleanTown(text);host.settingsChanged();host.requestRedraw();
                        }));
                p.text(Draw.fit(p,settings.homeStreet.isEmpty()?(t.spanish?"Centro · © OpenStreetMap":"Town centre · © OpenStreetMap"):settings.homeStreet,21,Painter.Weight.REGULAR,0,left-PAD-240),
                        left-20,cy+8,21,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
            });
            int idleSel = 1;
            for (int i = 0; i < Settings.IDLE_CHOICES.length; i++) {
                if (Settings.IDLE_CHOICES[i] == settings.idleReturnSeconds) idleSel = i;
            }
            final int idle = idleSel;
            y = settingRow(p, c, y, rowH, top, t.returnToClock, (cy) -> segmented(p, c, r, cy,
                    new String[]{"30 s", "1 min", "2 min", "5 min"}, idle, i -> {
                        settings.idleReturnSeconds = Settings.IDLE_CHOICES[i];
                        host.settingsChanged();
                    }));
            p.text(Draw.fit(p, t.about + (host.appVersion().isEmpty() ? "" : " · v" + host.appVersion()), 20, Painter.Weight.REGULAR, 0.02f, W - 2 * PAD), PAD, y + 34, 20, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0.02f);
        } else if (settingsTab == 1) {
            y = settingRow(p, c, y, rowH, top, t.geminiKey, (cy) -> {
                String status = host.geminiKeyStatus();
                boolean set = status != null && !status.isEmpty();
                float l = pillRight(p, c, r, cy, set ? t.changeKey : t.setKey, null, PillStyle.OUTLINE,
                        set ? c.hairline : c.accent, host::editGeminiKey);
                p.text(set ? status : t.notSet, l - 20, cy + 8, 22, Painter.Weight.REGULAR, c.muted, Painter.RIGHT, 0.02f);
            });
            y = settingRow(p,c,y,rowH,top,"Pepe",cy->{
                float left=pillRight(p,c,r,cy,t.spanish?"Configurar":"Set up",null,PillStyle.OUTLINE,c.accent,host::configureWake);
                p.text(Draw.fit(p,host.wakeStatus(),21,Painter.Weight.REGULAR,0,left-PAD-160),left-20,cy+8,21,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
            });
            y = settingRow(p,c,y,rowH,top,t.spanish?"Sensibilidad":"Wake sensitivity",cy->segmented(p,c,r,cy,
                    t.spanish?new String[]{"Baja","Media","Alta"}:new String[]{"Low","Balanced","High"},settings.wakeSensitivity,i->{
                        settings.wakeSensitivity=i;host.settingsChanged();
                    }));
            y = settingRow(p,c,y,rowH,top,t.spanish?"Voces":"Voices",cy->{
                float left=pillRight(p,c,r,cy,t.spanish?"Elegir":"Choose",null,PillStyle.OUTLINE,c.hairline,host::chooseVoice);
                p.text(Draw.fit(p,host.voicesStatus(),21,Painter.Weight.REGULAR,0,left-PAD-180),left-20,cy+8,21,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
            });
            y = settingRow(p, c, y, rowH, top, t.geminiModel, (cy) -> segmented(p, c, r, cy,
                    Settings.ASSISTANT_MODEL_LABELS, settings.assistantModel, i -> {
                        settings.assistantModel = i;
                        host.settingsChanged();
                    }));
        } else if (settingsTab == 2) {
            y = settingRow(p, c, y, rowH, top, t.music2, (cy) -> segmented(p, c, r, cy,
                    new String[]{"YouTube", "Spotify"}, settings.musicSource, i -> {
                        settings.musicSource = i;
                        host.settingsChanged();
                    }));
            y = settingRow(p, c, y, rowH, top, t.spanish ? "Clave de YouTube" : "YouTube key", (cy) -> {
                boolean set = music.youtube() != null && music.youtube().keyed();
                float l = pillRight(p, c, r, cy, set ? t.changeKey : t.setKey, null, PillStyle.OUTLINE, set ? c.hairline : c.accent, host::setupYouTube);
                p.text(set ? (t.spanish ? "Lista" : "Ready") : t.notSet, l - 20, cy + 8, 22, Painter.Weight.REGULAR, c.muted, Painter.RIGHT, 0.02f);
            });
            y = settingRow(p, c, y, rowH, top, es ? "Música alta" : "Loud music", (cy) -> segmented(p, c, r, cy,
                    es ? new String[]{"Que Pepe me oiga", "Sin límite"} : new String[]{"Pepe can hear me", "No limit"}, settings.roomForPepe ? 0 : 1, i -> {
                        settings.roomForPepe = i == 0;
                        host.settingsChanged();
                    }));
            boolean refused = settings.sound != 0 && host.soundFailed();
            y = settingRow(p, c, y, rowH, top, refused ? (es ? "Sonido: no disponible" : "Sound: unavailable") : es ? "Sonido" : "Sound", (cy) -> segmented(p, c, r, cy,
                    es ? new String[]{"Original", "Con cuerpo", "Más claro"} : new String[]{"Original", "Fuller", "Clearer"}, settings.sound, i -> {
                        settings.sound = i;
                        host.settingsChanged();
                    }));
        } else {
            y = settingRow(p, c, y, rowH, top, t.theme, (cy) -> segmented(p, c, r, cy,
                    new String[]{t.auto, themes[0], themes[1], themes[2], themes[3]}, settings.themeOverride + 1, i -> {
                        settings.themeOverride = i - 1;
                        host.settingsChanged();
                    }));
            int nb = 0;
            for (int i = 0; i < Settings.NIGHT_BRIGHTNESS_CHOICES.length; i++) {
                if (Math.abs(Settings.NIGHT_BRIGHTNESS_CHOICES[i] - settings.nightBrightness) < 0.001f) nb = i;
            }
            final int nbSel = nb;
            y = settingRow(p, c, y, rowH, top, t.nightBrightness, (cy) -> segmented(p, c, r, cy,
                    new String[]{t.veryLow, t.low, t.medium}, nbSel, i -> {
                        settings.nightBrightness = Settings.NIGHT_BRIGHTNESS_CHOICES[i];
                        host.settingsChanged();
                    }));
            y = settingRow(p,c,y,rowH,top,t.spanish?"Pantalla nocturna":"Night screen",cy->segmented(p,c,r,cy,
                    t.spanish?new String[]{"Reloj","Negra"}:new String[]{"Clock","Blank"},settings.blankNight?1:0,i->{
                        settings.blankNight=i==1;host.settingsChanged();
                    }));
            y = settingRow(p,c,y,rowH,top,t.spanish?"Cuidado de pantalla":"Display care",cy->segmented(p,c,r,cy,
                    t.spanish?new String[]{"No","Sí"}:new String[]{"Off","On"},settings.displayCare?1:0,i->{
                        settings.displayCare=i==1;host.settingsChanged();
                    }));
            for (int k = 0; k < 4; k++) {
                final int idx = k;
                y = settingRow(p, c, y, rowH, top, themes[k] + " " + t.starts, (cy) -> {
                    float cx = r - 30;
                    iconButton(p, c, cx, cy, Icons.Icon.PLUS, 22, c.text, true, () -> {
                        if (settings.shiftStart(idx, 30)) host.settingsChanged();
                    });
                    Draw.tabular(p, fmtMinutes(settings.themeStarts[idx]), cx - 54, cy + 9, 26,
                            Painter.Weight.REGULAR, c.text, Painter.RIGHT);
                    iconButton(p, c, cx - 54 - 72 - 40, cy, Icons.Icon.MINUS, 22, c.text, true, () -> {
                        if (settings.shiftStart(idx, -30)) host.settingsChanged();
                    });
                });
            }
        }
        p.restore();
        drawScrollbar(p, c, si, top);
    }

    private interface RowContent { void draw(float cy); }

    private float settingRow(Painter p, Palette c, float y, float rowH, float clipTop, String label, RowContent content) {
        float cy = y + rowH / 2;
        if (y + rowH >= clipTop && y <= H) {
            p.text(label, PAD, cy + 9, 25, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0.005f);
            int before = hits.size();
            content.draw(cy);
            // Drop targets that are scrolled under the header.
            if (cy - 27 < clipTop) {
                while (hits.size() > before) hits.remove(hits.size() - 1);
            }
        }
        return y + rowH;
    }

    // ---- every light and plug in one list (confirmed states only)
    private void drawLights(Painter p, Palette c) {
        I18n t=i18n();boolean es=t.spanish;
        float right=header(p,c,t.devices,null,Screen.HOME);
        if (!lights.configured()) {
            Icons.draw(p,Icons.Icon.BULB,W/2,152,50,2f,c.accent);
            centred(p, es?"Conecta tu casa":"Connect your home",W/2,226,32,Painter.Weight.LIGHT,c.text,Painter.CENTER,0);
            centred(p, es?"Las luces y los enchufes de ambas apps aparecen juntos aquí":"Lights and plugs from both apps appear together here",
                    W/2,263,22,Painter.Weight.REGULAR,c.muted,Painter.CENTER,0);
            pill(p,c,W/2-290,296,W/2-10,362,es?"Conectar Smart Life":"Connect Smart Life",null,PillStyle.FILLED,c.accent,host::setupSmartLife);
            pill(p,c,W/2+10,296,W/2+290,362,es?"Conectar Tapo":"Connect Tapo",null,PillStyle.FILLED,c.accent,host::setupTapo);
            pill(p,c,W/2-120,384,W/2+120,440,es?"Otras opciones":"Other options",null,PillStyle.QUIET,c.hairline,lights::configure);
            return;
        }
        List<LightPort.Light> ls=lights.lights();
        float edge=pillRight(p,c,right,52,t.manage,null,PillStyle.OUTLINE,c.hairline,lights::configure);
        List<String> lit2=new ArrayList<>();
        // Lights only: a plug may be keeping a fridge or a freezer going.
        for(LightPort.Light x:ls)if(!x.plug&&x.available()&&x.on()&&lights.requested(x.id)==null)lit2.add(x.id);
        if(!lit2.isEmpty())pillRight(p,c,edge-12,52,es?"Apagar luces":"Lights off",null,PillStyle.OUTLINE,c.amber,()->{for(String id:lit2)lights.set(id,false);host.requestRedraw();});
        String error=lights.error();
        if(ls.isEmpty()){
            centred(p, lights.busy()?(es?"Buscando dispositivos…":"Finding devices…"):(es?"No hay dispositivos disponibles":"No devices available"),
                    W/2,235,30,Painter.Weight.LIGHT,c.text,Painter.CENTER,0);
            centred(p, Draw.fit(p,!error.isEmpty()?error:(es?"Comprueba las apps en Gestionar":"Check your apps in Manage"),22,Painter.Weight.REGULAR,0,W-2*PAD),
                    W/2,276,22,Painter.Weight.REGULAR,c.muted,Painter.CENTER,0);
            return;
        }
        if(!error.isEmpty())p.text(Draw.fit(p,error,20,Painter.Weight.REGULAR,0,W-2*PAD),PAD,122,20,Painter.Weight.REGULAR,c.terracotta,Painter.LEFT,0);
        int si=Screen.LIGHTS.ordinal(),cols=ls.size()>6?3:2,rows=(ls.size()+cols-1)/cols;
        float top=error.isEmpty()?118:138,rowH=118,gap=16,w=(W-2*PAD-gap*(cols-1))/cols;
        maxScroll[si]=Math.max(0,rows*rowH+8-(H-top));
        scroll[si]=Math.min(scroll[si],maxScroll[si]);
        p.save();p.clip(0,top,W,H);
        for(int i=0;i<ls.size();i++){
            LightPort.Light light=ls.get(i);
            float x=PAD+(i%cols)*(w+gap),y=top+(i/cols)*rowH-scroll[si],b=y+rowH-gap;
            if(b<top||y>=H)continue;
            Boolean asked=lights.requested(light.id);
            boolean lit=light.on();
            p.fillRoundRect(x,y,x+w,b,20,c.surface);
            if(lit)p.fillRoundRect(x,y,x+w,b,20,Colors.withAlpha(c.amber,0.10f));
            Icons.draw(p,light.plug?Icons.Icon.PLUG:Icons.Icon.BULB,x+38,(y+b)/2,31,2f,lit?c.amber:c.muted);
            p.text(Draw.fit(p,light.name,26,Painter.Weight.REGULAR,0,w-88),x+72,y+45,26,Painter.Weight.REGULAR,light.available()?c.text:c.muted,Painter.LEFT,0);
            String label=asked!=null&&(!light.available()||asked!=lit)?(asked?(es?"Encendiendo…":"Turning on…"):(es?"Apagando…":"Turning off…"))
                    :light.available()?(light.plug?(lit?(es?"Encendido":"On"):(es?"Apagado":"Off")):(lit?(es?"Encendida":"On"):(es?"Apagada":"Off")))
                    :"checking".equals(light.state)?(es?"Comprobando…":"Checking…"):(es?"Sin conexión":"Offline");
            p.text(label,x+72,y+77,21,Painter.Weight.REGULAR,lit&&asked==null?c.amber:c.muted,Painter.LEFT,0);
            if(light.available()&&asked==null&&!lights.busy(light.id)&&y>=top-rowH/2)
                hitPlain(x,Math.max(top,y),x+w,Math.min(H,b),()->{lights.set(light.id,!light.on());host.requestRedraw();});
        }
        p.restore();drawScrollbar(p,c,si,top);
    }

    // ---- placeholders & voice

    private void drawPlaceholder(Painter p, Palette c, Icons.Icon icon, String title, String body, String next) {
        header(p, c, title, null, Screen.HOME);
        Icons.draw(p, icon, W / 2, 200, 60, 2f, c.accent);
        centred(p, body, W / 2, 290, 28, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0.005f);
        centred(p, next, W / 2, 330, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0.02f);
    }

    private void drawVoice(Painter p, Palette c) {
        I18n t = i18n();
        header(p, c, t.voiceTitle, voice.configured() ? "Gemini" : null, Screen.HOME);

        if (!voice.configured()) {
            boolean es = t.spanish;
            Icons.draw(p, Icons.Icon.MIC, W / 2, 168, 52, 2f, c.accent);
            centred(p, t.geminiOffTitle, W / 2, 248, 30, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0.005f);
            centred(p, t.geminiOffBody, W / 2, 284, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0.02f);
            float w1 = 240, w2 = 260, gap = 20, x = W / 2 - (w1 + w2 + gap) / 2;
            pill(p, c, x, 318, x + w1, 378, es ? "Configurar" : "Set up", null, PillStyle.FILLED, c.accent, () -> showPhone(""));
            pill(p, c, x + w1 + gap, 318, x + w1 + gap + w2, 378, t.typeCommand, null, PillStyle.QUIET, c.hairline, this::typeLocalCommand);
            if (!voiceResult.isEmpty()) {
                centred(p, Draw.fit(p, voiceResult, 24, Painter.Weight.REGULAR, 0.005f, W - 2 * PAD), W / 2, 432, 24,
                        Painter.Weight.REGULAR, voiceOk ? c.sage : c.terracotta, Painter.CENTER, 0.005f);
            }
            return;
        }

        LiveSession.State st = voice.state();
        boolean active = voiceActive();
        int ring;
        String label;
        switch (st) {
            case CONNECTING: ring = c.champagne; label = t.connecting; break;
            case LISTENING: ring = c.champagne; label = t.listening; break;
            case SPEAKING: ring = c.sage; label = t.speaking; break;
            case ERROR: ring = c.terracotta; label = voice.error(); break;
            default: ring = c.accent; label = t.tapToTalk;
        }
        float cx = W / 2, cy = 176, r = 58;
        pressedBg(p, c, cx - r, cy - r, cx + r, cy + r, r);
        if (st == LiveSession.State.LISTENING || st == LiveSession.State.SPEAKING) {
            p.circle(cx, cy, r, 0, Colors.withAlpha(ring, 0.16f));
        }
        p.circle(cx, cy, r, active ? 3f : 1.6f, ring);
        Icons.draw(p, Icons.Icon.MIC, cx, cy, 46, 2.3f,
                active ? ring : c.text);
        hit(cx - r, cy - r, cx + r, cy + r, r, () -> {
            if (voiceActive()) voice.stop(); else voice.start();
        });
        p.text(Draw.fit(p, label, 24, Painter.Weight.REGULAR, 0.02f, W - 2 * PAD), cx, cy + r + 40, 24,
                Painter.Weight.REGULAR, st == LiveSession.State.ERROR ? c.terracotta : c.muted, Painter.CENTER, 0.02f);

        // Transcript: what was heard (muted), then the reply (two lines max, most recent words).
        String heard = voice.userText();
        String reply = voice.replyText();
        if (!heard.isEmpty()) {
            p.text(tail(p, "“" + heard + "”", 22, W - 2 * PAD), cx, 316, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0.01f);
        }
        if (!reply.isEmpty()) {
            List<String> lines = wrapTail(p, reply, 27, W - 2 * PAD, 2);
            float y = 358;
            for (String line : lines) {
                p.text(line, cx, y, 27, Painter.Weight.REGULAR, c.text, Painter.CENTER, 0.005f);
                y += 36;
            }
        } else if (!voiceResult.isEmpty() && !active) {
            p.text(Draw.fit(p, voiceResult, 24, Painter.Weight.REGULAR, 0.005f, W - 2 * PAD), cx, 374, 24,
                    Painter.Weight.REGULAR, voiceOk ? c.sage : c.terracotta, Painter.CENTER, 0.005f);
        }
        pillRight(p, c, W - PAD, 448, t.typeInstead, null, PillStyle.QUIET, c.hairline, () -> {
            if (voiceActive()) {
                host.requestText(t.commandTitle, t.commandHint, "", text -> voice.sendText(text));
            } else {
                typeLocalCommand();
            }
        });
    }

    private void typeLocalCommand() {
        I18n t = i18n();
        host.requestText(t.commandTitle, t.commandHint, "", text -> {
            runCommand(text);
            host.requestRedraw();
        });
    }

    /** Keeps the end of a string that does not fit (latest words matter most). */
    private static String tail(Painter p, String s, float size, float maxW) {
        if (p.measure(s, size, Painter.Weight.REGULAR, 0.01f) <= maxW) return s;
        int start = 0;
        while (start < s.length() && p.measure("…" + s.substring(start), size, Painter.Weight.REGULAR, 0.01f) > maxW) start++;
        return "…" + s.substring(start).trim();
    }

    /** Word-wraps and returns at most maxLines, keeping the most recent text. */
    private static List<String> wrapTail(Painter p, String s, float size, float maxW, int maxLines) {
        List<String> lines = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : s.trim().split("\\s+")) {
            String cand = cur.length() == 0 ? word : cur + " " + word;
            if (p.measure(cand, size, Painter.Weight.REGULAR, 0.005f) > maxW && cur.length() > 0) {
                lines.add(cur.toString());
                cur = new StringBuilder(word);
            } else {
                cur = new StringBuilder(cand);
            }
        }
        if (cur.length() > 0) lines.add(cur.toString());
        if (lines.size() <= maxLines) return lines;
        List<String> out = new ArrayList<>(lines.subList(lines.size() - maxLines, lines.size()));
        out.set(0, "…" + out.get(0));
        return out;
    }

    // ---- music

    // ---- cook-along: never returns to the clock during a recipe.
    private void drawRecipe(Painter p,Palette c) {
        boolean es=i18n().spanish; long now=host.now();
        Recipe r=cook.recipe();
        if(r==null){drawRecipes(p,c);return;}
        String time=clockText(now);
        float right=W-PAD-p.measure(time,24,Painter.Weight.REGULAR,.02f)-32;
        String talk=voiceActive()?(es?"Parar":"Stop"):(es?"Hablar":"Ask");
        float room=right-Math.max(96,p.measure(talk,22,Painter.Weight.MEDIUM,.02f)+78)-116;
        header(p,c,Draw.fit(p,r.title,32,Painter.Weight.REGULAR,.005f,room),null,Screen.KITCHEN);
        // An independent conversation stays on this screen.
        pillRight(p,c,right,52,talk,Icons.Icon.MIC,PillStyle.OUTLINE,c.accent,()->{
            host.releaseRecipeSpeech();
            if(voiceActive())voice.stop();else talk();
        });
        boolean last=cook.index()==r.steps.size()-1;
        String section=ingredientsMode?(es?"Ingredientes":"Ingredients")+(r.serves.equals("—")?"":" · "+(es?"Raciones: ":"Serves ")+r.serves):
                (es?"Paso ":"Step ")+(cook.index()+1)+" / "+r.steps.size();
        p.text(section,PAD,124,24,Painter.Weight.MEDIUM,c.accent,Painter.LEFT,0);
        // Countdowns stay in view while the hands are busy with the next step.
        List<NamedTimer> running=new ArrayList<>();
        for(NamedTimer tm:timers.sorted(now))if(!tm.reminder&&tm.state!=NamedTimer.State.DONE)running.add(tm);
        float tx=W-PAD;
        for(int i=0;i<Math.min(2,running.size());i++){
            NamedTimer tm=running.get(i);
            String left=Durations.clock(tm.remainingSeconds(now)),name=Draw.fit(p,tm.name,20,Painter.Weight.REGULAR,0,150);
            float tw=p.measure("00:00",28,Painter.Weight.REGULAR,0)+(left.length()>5?30:0);
            p.text(left,tx,125,28,Painter.Weight.REGULAR,tm.state==NamedTimer.State.PAUSED?c.muted:c.amber,Painter.RIGHT,0);
            p.text(name,tx-tw-10,124,20,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
            tx-=tw+p.measure(name,20,Painter.Weight.REGULAR,0)+34;
        }
        if(!running.isEmpty())hitPlain(tx,94,W,138,()->show(Screen.TIMERS));
        int si=Screen.RECIPE.ordinal();
        float top=144,bottom=362;
        if(ingredientsMode)drawIngredients(p,c,r,top,bottom,si);
        else{
            List<Integer> times=StepTimes.find(cook.current());
            if(!times.isEmpty()){
                bottom=292;float x=PAD;
                String step=(es?"Paso ":"Step ")+(cook.index()+1);
                for(int seconds:times){
                    String label=StepTimes.label(seconds);
                    float pw=p.measure(label,22,Painter.Weight.MEDIUM,.02f)+82;
                    pill(p,c,x,304,x+pw,360,label,Icons.Icon.TIMER,PillStyle.OUTLINE,c.amber,()->notice(startTimer(step,seconds*1000L)?label+(es?" en marcha":" started"):es?"Ya hay demasiados temporizadores":"Too many timers already",4000));
                    x+=pw+14;
                }
            }
            // As large as the step allows, so it can be read from the hob.
            float fs=56;List<String> lines;
            do{fs-=2;lines=recipeWrap(p,cook.current(),fs,W-2*PAD);}while(fs>28&&lines.size()*fs*1.3f>bottom-top);
            float lineH=fs*1.3f;
            maxScroll[si]=Math.max(0,lines.size()*lineH-(bottom-top));
            scroll[si]=Math.min(scroll[si],maxScroll[si]);
            p.save();p.clip(PAD-4,top,W-PAD+4,bottom);
            for(int i=0;i<lines.size();i++){
                float y=top+fs+i*lineH-scroll[si];
                if(y>=top&&y<bottom+fs)p.text(lines.get(i),PAD,y,fs,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
            }
            p.restore();
        }
        drawScrollbar(p,c,si,top);
        float gap=12,cell=(W-2*PAD-3*gap)/4,y0=380,y1=444;
        Runnable read=()->{if(voiceActive())voice.stop();host.readRecipe(ingredientsMode?String.join(". ",r.ingredients):cook.current(),r.language);};
        String readLabel=es?"Leer":"Read";
        if(ingredientsMode){
            pill(p,c,PAD,y0,PAD+cell,y1,es?"Añadir todo":"Add all",Icons.Icon.LIST,PillStyle.OUTLINE,c.hairline,()->{
                int before=shopping.remainingCount();
                for(String item:r.ingredients)if(!item.endsWith(":"))shopping.add(item,host.now());
                host.shoppingChanged();int n=shopping.remainingCount()-before;
                notice(n==0?(es?"Ya estaba todo en la lista":"All on the list already"):es?n+" en la lista de la compra":n+" added to the shopping list",4000);
            });
            pill(p,c,PAD+cell+gap,y0,PAD+2*cell+gap,y1,readLabel,null,PillStyle.OUTLINE,c.hairline,read);
            pill(p,c,PAD+2*(cell+gap),y0,W-PAD,y1,cook.index()==0?(es?"Empezar a cocinar":"Start cooking"):(es?"Volver al paso ":"Back to step ")+(cook.index()+1),null,PillStyle.FILLED,c.accent,()->{ingredientsMode=false;scroll[si]=0;});
        }else{
            if(cook.index()>0)pill(p,c,PAD,y0,PAD+cell,y1,es?"Anterior":"Previous",null,PillStyle.OUTLINE,c.hairline,()->moveRecipe(false));
            pill(p,c,PAD+cell+gap,y0,PAD+2*cell+gap,y1,readLabel,null,PillStyle.OUTLINE,c.hairline,read);
            pill(p,c,PAD+2*(cell+gap),y0,PAD+3*cell+2*gap,y1,es?"Ingredientes":"Ingredients",null,PillStyle.OUTLINE,c.hairline,()->{ingredientsMode=true;scroll[si]=0;});
            pill(p,c,PAD+3*(cell+gap),y0,W-PAD,y1,last?(es?"Terminar":"Finish"):(es?"Siguiente":"Next"),null,PillStyle.FILLED,c.accent,()->{
                if(!last){moveRecipe(true);return;}
                cook.restart();host.recipeChanged(r,0);show(Screen.HOME);
            });
        }
    }
    /** Tap what is missing at home and it goes on the shopping list; tap again to take it off. */
    private void drawIngredients(Painter p,Palette c,Recipe r,float top,float bottom,int si){
        int cols=r.ingredients.size()>4&&W>800?2:1,rows=(r.ingredients.size()+cols-1)/cols;
        float rowH=54,gap=28,w=(W-2*PAD-gap*(cols-1))/cols;
        maxScroll[si]=Math.max(0,rows*rowH-(bottom-top));
        scroll[si]=Math.min(scroll[si],maxScroll[si]);
        p.save();p.clip(0,top,W,bottom);
        for(int i=0;i<r.ingredients.size();i++){
            float x=PAD+(i/rows)*(w+gap),y=top+(i%rows)*rowH-scroll[si];
            if(y+rowH<=top||y>=bottom)continue;
            String item=r.ingredients.get(i);
            ShoppingList.Item on=shopping.find(item);
            boolean listed=on!=null&&!on.purchased;
            if(isPressed(x-10,Math.max(top,y),x+w,Math.min(bottom,y+rowH)))p.fillRoundRect(x-10,y+2,x+w,y+rowH-2,12,c.surface);
            if(listed){p.circle(x+13,y+rowH/2,13,0,c.sage);Icons.draw(p,Icons.Icon.CHECK,x+13,y+rowH/2,18,2.4f,c.background);}
            else{p.circle(x+13,y+rowH/2,13,1.4f,c.hairline);Icons.draw(p,Icons.Icon.PLUS,x+13,y+rowH/2,14,1.8f,c.muted);}
            float fs=Draw.shrinkToFit(p,item,26,Painter.Weight.REGULAR,0,w-46,19);
            p.text(Draw.fit(p,item,fs,Painter.Weight.REGULAR,0,w-46),x+40,y+rowH/2+fs*.35f,fs,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
            hitPlain(x-10,Math.max(top,y),x+w,Math.min(bottom,y+rowH),()->{
                if(listed)shopping.remove(on.id);else shopping.add(item,host.now());
                host.shoppingChanged();
            });
        }
        p.restore();
    }
    /** Everything that has been on the display, the latest first. */
    private void drawRecipes(Painter p,Palette c){
        boolean es=i18n().spanish;
        float right=header(p,c,es?"Recetas":"Recipes",null,Screen.KITCHEN);
        pillRight(p,c,right,52,es?"Desde el móvil":"From phone",Icons.Icon.PHONE,PillStyle.OUTLINE,c.accent,()->showPhone("recipe"));
        int si=Screen.RECIPES.ordinal();
        List<Recipe> all=book.all();
        if(all.isEmpty()){
            maxScroll[si]=0;
            Icons.draw(p,Icons.Icon.BOOK,W/2,178,50,2,c.accent);
            centred(p,es?"Di «Oye Pepe, enséñame una receta de…»":"Say “Hey Pepe, show me a recipe for…”",W/2,262,32,Painter.Weight.LIGHT,c.text,Painter.CENTER,0);
            centred(p,es?"o envía cualquiera desde el móvil":"or send any recipe from your phone",W/2,302,22,Painter.Weight.REGULAR,c.muted,Painter.CENTER,0);
            return;
        }
        float top=HEADER+6,rowH=78;
        maxScroll[si]=Math.max(0,all.size()*rowH+8-(H-top));
        scroll[si]=Math.min(scroll[si],maxScroll[si]);
        p.save();p.clip(0,top,W,H);
        for(int i=0;i<all.size();i++){
            Recipe r=all.get(i);float y=top+i*rowH-scroll[si],cy=y+rowH/2;
            if(y+rowH<top||y>=H)continue;
            boolean asked=r==deleting,current=cook.recipe()!=null&&cook.recipe().title.equals(r.title);
            if(isPressed(PAD-12,Math.max(top,y),W-PAD-150,Math.min(H,y+rowH)))p.fillRoundRect(PAD-12,y+3,W-PAD-150,y+rowH-3,14,c.surface);
            p.text(Draw.fit(p,r.title,28,Painter.Weight.REGULAR,0,W-2*PAD-170),PAD,y+35,28,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
            String about=current&&cook.index()>0?(es?"Vas por el paso ":"You are at step ")+(cook.index()+1)+(es?" de ":" of ")+r.steps.size():r.steps.size()+(es?" pasos":" steps")+(r.serves.equals("—")?"":es?"  ·  para "+r.serves:"  ·  serves "+r.serves);
            p.text(about,PAD,y+62,20,Painter.Weight.REGULAR,current&&cook.index()>0?c.accent:c.muted,Painter.LEFT,0);
            p.line(PAD,y+rowH-1,W-PAD,y+rowH-1,1,c.hairline);
            hitPlain(PAD-12,Math.max(top,y),W-PAD-150,Math.min(H,y+rowH),()->{if(current)show(Screen.RECIPE);else openRecipe(r);});
            if(cy-26<top)continue;
            if(asked)pillRight(p,c,W-PAD,cy,es?"Borrar":"Delete",null,PillStyle.OUTLINE,c.terracotta,()->{book.remove(r);if(current)cook.load(null,0);deleting=null;host.recipesChanged();host.recipeChanged(cook.recipe(),0);});
            else iconButton(p,c,W-PAD-26,cy,Icons.Icon.CLOSE,20,c.muted,false,()->{deleting=r;});
        }
        p.restore();drawScrollbar(p,c,si,top);
    }

    // ---- the page for phones, with what is left to set up beside it
    private void drawPhone(Painter p,Palette c){
        I18n t=i18n();boolean es=t.spanish,list=phonePart.equals("playlist"),share=phonePart.equals("link"),setup=!list&&!share&&!phonePart.equals("recipe");
        header(p,c,setup?(settings.welcomed?(es?"Configurar":"Set up"):es?"Hola":"Welcome"):es?"Desde el móvil":"From your phone",null,setup?Screen.HOME:list?Screen.MUSIC:share?Screen.SETTINGS:Screen.RECIPES);
        PhonePage page=host.phone();
        float size=300,left=W-PAD-size,w=left-PAD-36;
        String link=page==null?"":page.link;
        if(!link.equals(qrText)){qrText=link;qr=link.isEmpty()?null:Qr.of(link);}
        drawQr(p,left,106,size);
        if(link.isEmpty())paragraph(p,es?"Conecta primero el Echo a tu Wi-Fi.":"Connect this Echo to your Wi-Fi first.",left+28,236,size-56,25,3,0xff15140f);
        else{
            p.text((es?"o abre ":"or open ")+page.address,left+size/2,428,19,Painter.Weight.REGULAR,c.muted,Painter.CENTER,0);
            p.text(page.code,left+size/2,456,22,Painter.Weight.MEDIUM,c.text,Painter.CENTER,.04f);
        }
        String said=page==null?"":page.said;
        if(!setup){
            String[] lines=share?es?new String[]{"Instala Echo Reborn en tu móvil Android","Escanea este código con su cámara","Toca «Vincular este móvil»"}:new String[]{"Have Echo Reborn on your Android phone","Scan this with the phone's camera","Tap “Link this phone”"}
                    :list?es?new String[]{"En YouTube, abre la lista, toca Compartir y copia el enlace","Escanea este código con la cámara del móvil","Pega el enlace y ponle nombre"}:new String[]{"In YouTube, open the playlist, tap Share and copy the link","Scan this with your phone's camera","Paste the link and give it a name"}
                    :es?new String[]{"Escanea el código con la cámara del móvil","Pega la receta, tal como venga","Toca Enviar"}:new String[]{"Scan this with your phone's camera","Paste the recipe, just as it comes","Tap Send"};
            float y=150;
            for(int i=0;i<lines.length;i++){
                p.circle(PAD+18,y-9,18,1.5f,c.accent);p.text(String.valueOf(i+1),PAD+18,y-1,22,Painter.Weight.MEDIUM,c.accent,Painter.CENTER,0);
                y=paragraph(p,lines[i],PAD+54,y,w-54,28,3,c.text)+26;
            }
            if(!said.isEmpty())paragraph(p,said,PAD,y+6,w,23,3,c.sage);
            else if(share)paragraph(p,es?"Después, Compartir en YouTube envía canciones y listas aquí directamente.":"After that, Share in YouTube sends songs and playlists straight here.",PAD,y+6,w,23,3,c.muted);
            else if(list&&host.linkedPhones()==0)paragraph(p,es?"¿Tienes Android? Vincula el móvil una vez en Ajustes y bastará con Compartir.":"On Android? Link the phone once in Settings, and Share is all it takes.",PAD,y+6,w,20,3,c.muted);
            return;
        }
        fitted(p,es?"Escanea el código y rellena lo que falte.":"Scan the code and fill in what's missing.",PAD,122,23,w+20,c.text);
        boolean[] done=setUp();
        String[] what=es?new String[]{"Tu localidad","Pepe, el asistente","Despertar con «Oye Pepe»","Canciones","Luces y enchufes"}:new String[]{"Home town","Pepe, the assistant","Wake with “Hey Pepe”","Songs","Lights and plugs"};
        String[] why=es?new String[]{"para el tiempo y la lluvia","clave gratuita de Gemini","se activa aquí, no en el móvil","clave gratuita de YouTube; la radio ya funciona","Tapo y Smart Life"}:new String[]{"for the weather and rain","a free Gemini key","turned on here, not on the phone","a free YouTube key; radio already works","Tapo and Smart Life"};
        Runnable[] here={()->host.requestText(es?"Tu localidad":"Home town",es?"Ciudad, región, país":"Town, region, country",settings.homeTown,text->{settings.homeTown=org.echoreborn.display.core.weather.LocalInfo.cleanTown(text);host.settingsChanged();host.requestRedraw();}),
                host::editGeminiKey,host::configureWake,host::setupYouTube,()->show(Screen.LIGHTS)};
        float y=138,rowH=57;
        for(int i=0;i<5;i++,y+=rowH){
            if(isPressed(PAD-12,y,PAD+w,y+rowH))p.fillRoundRect(PAD-12,y+2,PAD+w,y+rowH-2,14,c.surface);
            if(done[i]){p.circle(PAD+14,y+rowH/2,14,0,c.sage);Icons.draw(p,Icons.Icon.CHECK,PAD+14,y+rowH/2,19,2.4f,c.background);}
            else p.circle(PAD+14,y+rowH/2,14,1.5f,c.muted);
            fitted(p,what[i],PAD+46,y+27,25,w-50,done[i]?c.muted:c.text);
            fitted(p,done[i]?(es?"Listo":"Ready"):why[i],PAD+46,y+48,18,w-46,done[i]?c.sage:c.muted);
            hitPlain(PAD-12,y,PAD+w,y+rowH,here[i]);
        }
        if(!said.isEmpty())fitted(p,said,PAD,456,21,w+20,c.sage);
        else fitted(p,es?"También puedes tocar cada línea y escribirlo aquí.":"You can also tap a line and type it here.",PAD,456,19,w+20,c.muted);
    }
    /** One line, made smaller before anything is cut off. */
    private static void fitted(Painter p,String text,float x,float y,float size,float w,int color){
        float s=Draw.shrinkToFit(p,text,size,Painter.Weight.REGULAR,0,w,Math.min(size,15));
        p.text(Draw.fit(p,text,s,Painter.Weight.REGULAR,0,w),x,y,s,Painter.Weight.REGULAR,color,Painter.LEFT,0);
    }
    private static List<String> recipeWrap(Painter p,String text,float size,float maxW) {
        List<String> out=new ArrayList<>();String line="";
        for(String word:text.split("\\s+")){
            String attempt=line.isEmpty()?word:line+" "+word;
            if(!line.isEmpty()&&p.measure(attempt,size,Painter.Weight.REGULAR,0)>maxW){out.add(line);line=word;}else line=attempt;
            while(p.measure(line,size,Painter.Weight.REGULAR,0)>maxW&&line.length()>1){
                int n=line.length()-1;
                while(n>1&&p.measure(line.substring(0,n),size,Painter.Weight.REGULAR,0)>maxW)n--;
                out.add(line.substring(0,n));line=line.substring(n);
            }
        }
        if(!line.isEmpty())out.add(line);return out;
    }

    private void drawMusicLibrary(Painter p,Palette c){
        boolean es=i18n().spanish;
        header(p,c,es?"Biblioteca":"Music library","Spotify",Screen.HOME);
        float r=W-PAD;
        pill(p,c,PAD,88,PAD+166,144,es?"Recientes":"Recent",null,libraryTab==0?PillStyle.FILLED:PillStyle.OUTLINE,c.accent,()->{libraryTab=0;libraryPage=0;});
        pill(p,c,PAD+178,88,PAD+350,144,es?"Listas":"Playlists",null,libraryTab==1?PillStyle.FILLED:PillStyle.OUTLINE,c.accent,()->{libraryTab=1;libraryPage=0;});
        pill(p,c,PAD+362,88,PAD+530,144,es?"Buscar":"Search",null,libraryTab==2?PillStyle.FILLED:PillStyle.OUTLINE,c.accent,()->{
            libraryTab=2;libraryPage=0;host.requestText(es?"Buscar en Spotify":"Search Spotify",es?"Canción, artista o lista":"Song, artist or playlist","",v->{music.searchLibrary(v);host.requestRedraw();});
        });
        String device=music.playerName();
        // Only ask for the player while none is chosen; afterwards it lives in Setup.
        if(device.isEmpty())pill(p,c,r-290,88,r,144,es?"Elegir reproductor":"Choose this player",null,PillStyle.OUTLINE,c.accent,music::selectPlayer);
        p.text(Draw.fit(p,device.isEmpty()?(es?"Falta elegir el reproductor de este Echo":"No player chosen for this Echo yet"):(es?"Suena en ":"Plays on ")+device,20,Painter.Weight.REGULAR,0,W-2*PAD),PAD,176,20,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
        List<SpotifyProtocol.Item> items=libraryTab==0?music.recent():libraryTab==1?music.playlists():music.searchResults();
        int maxPage=Math.max(0,(items.size()-1)/3);libraryPage=Math.min(maxPage,libraryPage);
        if(items.isEmpty())centred(p, music.accountBusy()?(es?"Cargando…":"Loading…"):(es?"Sin resultados":"No items yet"),W/2,272,28,Painter.Weight.REGULAR,c.muted,Painter.CENTER,0);
        for(int i=0;i<3&&libraryPage*3+i<items.size();i++){
            SpotifyProtocol.Item item=items.get(libraryPage*3+i);float y=205+i*62;
            p.fillRoundRect(PAD,y,r,y+56,15,c.surface);
            p.text(Draw.fit(p,item.title,25,Painter.Weight.MEDIUM,0,r-PAD-64),PAD+16,y+24,25,Painter.Weight.MEDIUM,c.text,Painter.LEFT,0);
            p.text(Draw.fit(p,item.artist,18,Painter.Weight.REGULAR,0,r-PAD-64),PAD+16,y+46,18,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
            Icons.draw(p,Icons.Icon.PLAY,r-28,y+28,24,2,c.accent);
            if(!music.accountBusy())hit(PAD,y,r,y+56,15,()->{music.playItem(item);host.requestRedraw();});
        }
        if(!music.accountStatus().isEmpty())p.text(Draw.fit(p,music.accountStatus(),17,Painter.Weight.REGULAR,0,W-2*PAD),PAD,411,17,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
        pill(p,c,PAD,425,PAD+234,474,es?"Reproducción":"Now playing",null,PillStyle.OUTLINE,c.accent,()->{libraryMode=false;host.requestRedraw();});
        if(libraryPage>0)pill(p,c,r-180,425,r-98,474,"‹",null,PillStyle.OUTLINE,c.accent,()->{libraryPage--;});
        if(libraryPage<maxPage)pill(p,c,r-82,425,r,474,"›",null,PillStyle.OUTLINE,c.accent,()->{libraryPage++;});
    }

    // ---- free music: YouTube's own player, with the words beside it

    private static final String[] MIXES_EN = {"Spanish guitar", "Chill house", "Jazz", "80s hits"}, MIXES_ES = {"Guitarra española", "Chill house", "Jazz", "Éxitos de los 80"};

    private String noMusic(I18n t) { return music.youtube() != null ? (t.spanish ? "Abre Música para configurarla" : "Open Music to set it up") : t.noMusicApp(); }
    private String problemText(YouTubeSession.Problem problem) {
        boolean es = i18n().spanish;
        switch (problem) {
            case SEARCHING: return es ? "Buscando…" : "Searching…";
            case NOT_FOUND: return es ? "No he encontrado esa canción" : "Couldn't find that song";
            case LIMIT: return es ? "Se han acabado las búsquedas gratuitas de hoy" : "Today's free searches are used up";
            case OFFLINE: return es ? "Sin conexión con YouTube" : "Can't reach YouTube";
            case KEY: return es ? "Google no aceptó la clave de YouTube" : "Google didn't accept the YouTube key";
            case BLOCKED: return es ? "YouTube no permite este vídeo aquí" : "YouTube doesn't allow this video here";
            case STUCK: return es ? "El reproductor no responde. Toca reproducir" : "The player stopped responding. Tap play";
            case TAP_PLAY: return es ? "Toca reproducir en el vídeo" : "Tap play on the video";
            case NO_LIST: return es ? "YouTube ya no ofrece esa lista aquí" : "YouTube no longer offers that playlist here";
            default: return "";
        }
    }
    private void drawYouTube(Painter p, Palette c, YouTubeSession y) {
        I18n t = i18n(); boolean es = t.spanish;
        if (!y.keyed() && !y.alive() && music.radio() != null) {
            header(p, c, t.music2, null, Screen.HOME);
            float mid = W / 2, gap = 24, w = (W - 2 * PAD - gap) / 2;
            card(p, c, PAD, 116, PAD + w, 340, Icons.Icon.RADIO, es ? "Radio en directo" : "Live radio", () -> { radioMode = true; });
            paragraph(p, es ? "Gratis y lista para usar. Los 40, Radio Clásica, BBC Radio 2 y miles más." : "Free and ready to use. Radio 2, Classic FM, LOS40 and thousands more.", PAD + 28, 226, w - 56, 26, 4, c.text);
            card(p, c, mid + gap / 2, 116, W - PAD, 340, Icons.Icon.MUSIC, es ? "Cualquier canción" : "Any song", host::setupYouTube);
            paragraph(p, es ? "Gratis desde YouTube, sin cuenta. Necesita una clave de búsqueda, una sola vez." : "Free from YouTube, with no account. It needs a search key, once.", mid + gap / 2 + 28, 226, w - 56, 26, 4, c.text);
            pill(p, c, mid + gap / 2, 368, W - PAD, 428, es ? "Probar un vídeo antes" : "Try a video first", null, PillStyle.OUTLINE, c.hairline, host::testVideo);
            return;
        }
        if (!y.keyed() && !y.alive()) {
            header(p, c, t.music2, "YouTube", Screen.HOME);
            Icons.draw(p, Icons.Icon.MUSIC, W / 2, 160, 50, 2f, c.accent);
            centred(p, es ? "Pide cualquier canción, gratis" : "Any song you ask for, free", W / 2, 236, 32, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0);
            centred(p, es ? "Sin cuenta ni suscripción. Solo hay que añadir una clave de búsqueda gratuita." : "No account or subscription. It just needs a free search key, once.",
                    W / 2, 274, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0);
            pill(p, c, W / 2 - 252, 308, W / 2 - 12, 374, es ? "Probar un vídeo" : "Try a video first", null, PillStyle.OUTLINE, c.accent, host::testVideo);
            pill(p, c, W / 2 + 12, 308, W / 2 + 252, 374, es ? "Configurar" : "Set up", null, PillStyle.FILLED, c.accent, host::setupYouTube);
            return;
        }
        if (browse || !y.alive()) drawFindMusic(p, c, y); else drawVideo(p, c, y);
    }
    /** The way back to the clock, other music, the next timer and the time, in one row along the top. */
    private void musicTop(Painter p, Palette c) {
        long now = host.now();
        String clock = i18n().spanish ? "Reloj" : "Clock";
        float l = 40, r = l + p.measure(clock, 22, Painter.Weight.MEDIUM, 0.02f) + 78;
        pill(p, c, l, 20, r, 76, clock, Icons.Icon.BACK, PillStyle.OUTLINE, c.accent, () -> show(Screen.HOME));
        String[] tp = timeParts(now);
        float right = W - PAD + 8;
        if (!tp[1].isEmpty()) { p.text(tp[1], right, 66, 20, Painter.Weight.REGULAR, c.muted, Painter.RIGHT, 0); right -= p.measure(tp[1], 20, Painter.Weight.REGULAR, 0) + 6; }
        p.text(tp[0], right, 66, 48, Painter.Weight.LIGHT, c.text, Painter.RIGHT, 0);
        float edge = right - p.measure(tp[0], 48, Painter.Weight.LIGHT, 0) - 28;
        hitPlain(edge, 8, W, 88, () -> show(Screen.HOME));
        for (NamedTimer tm : timers.sorted(now)) if (tm.state != NamedTimer.State.DONE && !tm.reminder) {
            float x = edge - 130;
            p.text(Draw.fit(p, tm.name, 18, Painter.Weight.REGULAR, 0, 122), x, 38, 18, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0);
            countdown(p, c, tm, now, x, 72, 34, 130);
            hitPlain(x - 8, 8, edge, 88, () -> show(Screen.TIMERS));
            edge = x - 24; break;
        }
        String find = i18n().spanish ? "Buscar música" : "Find music";
        float x = r + 14, w = p.measure(find, 22, Painter.Weight.MEDIUM, 0.02f) + 48;
        if (x + w <= edge) pill(p, c, x, 20, x + w, 76, find, null, PillStyle.OUTLINE, c.hairline, () -> { browse = true; scroll[Screen.MUSIC.ordinal()] = 0; host.requestRedraw(); });
        YouTubeSession y = music.youtube();
        String list = y.playingList();
        if (list.isEmpty() || y.saved(list) != null) return;
        x += w + 14; String save = i18n().spanish ? "Guardar lista" : "Save playlist"; w = p.measure(save, 22, Painter.Weight.MEDIUM, 0.02f) + 48;
        if (x + w <= edge) pill(p, c, x, 20, x + w, 76, save, null, PillStyle.OUTLINE, c.hairline, () -> namePlaylist(list, y.lastRequest()));
    }
    /** Asks what to call a playlist, then saves it or changes its name. */
    private void namePlaylist(String id, String suggested) {
        boolean es = i18n().spanish; YouTubeSession y = music.youtube();
        host.requestText(es ? "Nombre de la lista" : "Playlist name", es ? "Guitarra tranquila" : "Chill house", suggested, name -> {
            YouTubeSession.Kept kept = y.savePlaylist(id, name, false);
            notice(kept == YouTubeSession.Kept.SAVED ? (es ? "Di “Oye Pepe, pon mi lista " : "Say “Hey Pepe, play my ") + y.saved(id).name + (es ? "”" : " playlist”")
                    : kept == YouTubeSession.Kept.NAME_TAKEN ? (es ? "Ya hay una lista con ese nombre" : "Another playlist has that name")
                    : kept == YouTubeSession.Kept.FULL ? (es ? "No caben más listas" : "There's no room for more playlists") : es ? "Elige otro nombre" : "Choose another name", 6000);
            host.requestRedraw();
        });
    }
    private void drawVideo(Painter p, Palette c, YouTubeSession y) {
        boolean es = i18n().spanish;
        TrackState track = music.track();
        musicTop(p, c);
        // One card holds the video, in its own 16:9 shape so YouTube adds no black bars, and everything about the song. The words get the rest.
        float cl = 40, ct = 96, cr = cl + 400, cb = 452;
        float l = cl + 8, top = ct + 8, r = cr - 8, b = top + 216, x = cr + 36, right = W - PAD + 8, w = right - x;
        frame(p, c, cl, ct, cr, cb, l, top, r, b);
        host.placePlayer(l, top, r, b);
        p.fillRect(l, top, r, b, 0xff000000);
        String playing = (y.current() == null ? "" : y.current().id) + track.title + track.artist;
        if (!lyricsTrack.equals(playing)) { lyricsTrack = playing; choosingLine = false; scroll[Screen.MUSIC.ordinal()] = 0; }
        maxScroll[Screen.MUSIC.ordinal()] = 0;
        String problem = problemText(y.problem());
        float words = ct + 6;
        if (!problem.isEmpty()) {
            boolean searching = y.problem() == YouTubeSession.Problem.SEARCHING;
            float after = paragraph(p, problem, x, words + 24, w, 23, 4, searching ? c.muted : c.terracotta);
            String device = searching ? "" : music.deviceProblem(es);
            if (!device.isEmpty()) paragraph(p, device, x, after + 8, w, 20, 4, c.muted);
        }
        else drawWords(p, c, track, x, words, w, cb - 24);

        boolean on = y.wanted();
        YouTube.Song keep = y.favouritable();
        float name = r - l - 12 - (keep == null ? 0 : 58);
        p.text(Draw.fit(p, track.title, 25, Painter.Weight.REGULAR, 0, name), l + 6, 353, 25, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
        p.text(Draw.fit(p, track.artist, 19, Painter.Weight.REGULAR, 0, name), l + 6, 379, 19, Painter.Weight.REGULAR, c.accent, Painter.LEFT, 0);
        if (keep != null) heart(p, c, y, keep, r - 28, 354, false);
        iconButton(p, c, l + 30, 418, Icons.Icon.SKIP_PREV, 23, c.text, false, music::previous);
        iconButton(p, c, l + 98, 418, on ? Icons.Icon.PAUSE : Icons.Icon.PLAY, 28, c.text, false, on ? music::pause : music::play);
        iconButton(p, c, l + 166, 418, Icons.Icon.SKIP_NEXT, 23, c.text, false, music::next);
        int volume = host.volumePercent();
        iconButton(p, c, r - 146, 418, Icons.Icon.MINUS, 22, c.muted, false, () -> music.adjustVolume(false));
        p.text(volume < 0 ? "—" : volume + "%", r - 87, 426, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0);
        iconButton(p, c, r - 28, 418, Icons.Icon.PLUS, 22, c.muted, false, () -> music.adjustVolume(true));
    }
    private float paragraph(Painter p, String text, float x, float y, float w, float size, int most, int color) {
        List<String> lines = recipeWrap(p, text, size, w);
        for (int i = 0; i < Math.min(most, lines.size()); i++, y += size * 1.3f) p.text(lines.get(i), x, y, size, Painter.Weight.REGULAR, color, Painter.LEFT, 0);
        return y;
    }
    /** The person has opened the whole list to say which line is being sung. */
    private boolean choosingLine;
    private static final long CHOOSING_MS = 30_000;
    /** The line being sung and what follows, or the full words to scroll when only those exist. */
    private void drawWords(Painter p, Palette c, TrackState track, float x, float top, float w, float bottom) {
        boolean es = i18n().spanish;
        Lrc lrc = music.lyrics();
        if (choosingLine && !dragging && host.now() - lastInteraction > CHOOSING_MS) { choosingLine = false; scroll[Screen.MUSIC.ordinal()] = 0; }
        if (!lrc.lines.isEmpty() && music.canSyncLyrics()) {
            if (choosingLine || !music.lyricsTimed()) { chooseLine(p, c, lrc, track, x, top, w, bottom); return; }
            hitPlain(x - 4, top - 6, x + w + 4, bottom + 20, () -> { choosingLine = true; scroll[Screen.MUSIC.ordinal()] = Float.MAX_VALUE; host.requestRedraw(); });
            fitted(p, es ? "¿A destiempo? Toca la letra" : "Out of time? Tap the words", x, bottom + 11, 18, w, c.muted);
            bottom -= 14;
        }
        p.save(); p.clip(x - 4, top - 6, x + w + 4, bottom + 4);
        if (!lrc.lines.isEmpty()) {
            int i = lrc.current(track.positionMs);
            float y = top + 24;
            String line = lrc.textAt(i);
            if (i >= 0) y = paragraph(p, line.isEmpty() ? "♪" : line, x, y + 14, w, 44, 4, c.text) + 6;
            for (int k = Math.max(0, i + 1); k < lrc.lines.size() && y < bottom; k++)
                if (!lrc.textAt(k).isEmpty()) y = paragraph(p, lrc.textAt(k), x, y, w, 28, 2, c.muted) + 9;
        } else if (!music.plainLyrics().isEmpty()) {
            int si = Screen.MUSIC.ordinal();
            List<String> lines = new ArrayList<>();
            for (String row : music.plainLyrics().split("\\R")) { if (row.trim().isEmpty()) lines.add(""); else lines.addAll(recipeWrap(p, row, 21, w)); if (lines.size() > 400) break; }
            maxScroll[si] = Math.max(0, lines.size() * 28 - (bottom - top));
            scroll[si] = Math.min(scroll[si], maxScroll[si]);
            for (int k = 0; k < lines.size(); k++) {
                float y = top + 20 + k * 28 - scroll[si];
                if (y > top - 10 && y < bottom + 24) p.text(lines.get(k), x, y, 21, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
            }
        } else p.text(music.lyricsLoading() ? (es ? "Buscando la letra…" : "Finding the lyrics…") : (es ? "Sin letra para esta canción" : "No lyrics for this one"),
                x, top + 24, 21, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0);
        p.restore();
    }
    /** Every line to scroll through; the one tapped is the one being sung now. */
    private void chooseLine(Painter p, Palette c, Lrc lrc, TrackState track, float x, float top, float w, float bottom) {
        boolean es = i18n().spanish, timed = music.lyricsTimed();
        fitted(p, es ? "Toca el verso que oyes ahora" : "Tap the line you hear now", x, top + 14, 19, w, c.accent);
        float list = top + 26, size = 22, step = size * 1.3f, gap = 18;
        int si = Screen.MUSIC.ordinal(), now = timed ? lrc.current(track.positionMs) : -1;
        List<List<String>> rows = new ArrayList<>();
        float height = 0, nowAt = 0;
        for (int i = 0; i < lrc.lines.size() && i < 400; i++) {
            List<String> row = recipeWrap(p, lrc.textAt(i), size, w);
            if (i == now) nowAt = height;
            rows.add(row); if (!lrc.textAt(i).isEmpty()) height += row.size() * step + gap;
        }
        maxScroll[si] = Math.max(0, height - (bottom + 20 - list));
        // Opened from the moving words: start a line before the one it thinks is being sung.
        if (scroll[si] == Float.MAX_VALUE) scroll[si] = nowAt - step - gap;
        scroll[si] = Math.max(0, Math.min(scroll[si], maxScroll[si]));
        p.save(); p.clip(x - 4, list, x + w + 4, bottom + 20);
        float y = list - scroll[si];
        for (int i = 0; i < rows.size(); i++) {
            if (lrc.textAt(i).isEmpty()) continue;
            float end = y + rows.get(i).size() * step + gap;
            if (end > list && y < bottom + 20) {
                paragraph(p, lrc.textAt(i), x, y + gap / 2 + size * .85f, w, size, rows.get(i).size(), i == now ? c.accent : c.text);
                final int line = i;
                hitPlain(x - 4, Math.max(list, y), x + w + 4, Math.min(bottom + 20, end), () -> { music.syncLyrics(line); choosingLine = false; scroll[si] = 0; host.requestRedraw(); });
            }
            y = end;
        }
        p.restore();
    }
    /** Which list the music screen shows when nothing has been searched for. */
    private boolean favouritesOpen, playlistsOpen;
    private YouTubeSession.Playlist changing;
    private void drawPlaylists(Painter p, Palette c, YouTubeSession y) {
        boolean es = i18n().spanish; float edge = W - PAD, top = 214, rowH = 76; int si = Screen.MUSIC.ordinal();
        List<YouTubeSession.Playlist> all = y.playlists();
        String problem = problemText(y.problem());
        String heading = !problem.isEmpty() ? problem : all.isEmpty() ? "" : es ? "Tus listas" : "Your playlists";
        p.text(Draw.fit(p, heading, 21, Painter.Weight.REGULAR, 0, edge - PAD - 260), PAD, 194, 21, Painter.Weight.REGULAR,
                problem.isEmpty() || y.problem() == YouTubeSession.Problem.SEARCHING ? c.muted : c.terracotta, Painter.LEFT, 0);
        pillRight(p, c, edge, 187, es ? "Añadir un enlace" : "Add a link", Icons.Icon.PHONE, PillStyle.QUIET, c.accent, () -> showPhone("playlist"));
        if (all.isEmpty()) {
            maxScroll[si] = 0;
            centred(p, es ? "Pide un estilo y, si te gusta, guárdalo" : "Ask for a style, and keep it if you like it", W / 2, 292, 30, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0);
            centred(p, es ? "Di “Oye Pepe, guarda esta lista como…” mientras suena" : "Say “Hey Pepe, save this playlist as…” while it plays", W / 2, 330, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0);
            return;
        }
        maxScroll[si] = Math.max(0, all.size() * rowH + 6 - (H - top));
        scroll[si] = Math.min(scroll[si], maxScroll[si]);
        p.save(); p.clip(0, top, W, H);
        for (int i = 0; i < all.size(); i++) {
            YouTubeSession.Playlist list = all.get(i);
            float ry = top + i * rowH - scroll[si], cy = ry + rowH / 2;
            if (ry + rowH < top || ry >= H) continue;
            boolean asked = changing != null && changing.id.equals(list.id), on = y.alive() && y.playingList().equals(list.id);
            float stop = edge - (asked ? 330 : 80);
            if (isPressed(PAD - 12, Math.max(top, ry), stop, Math.min(H, ry + rowH))) p.fillRoundRect(PAD - 12, ry + 3, stop, ry + rowH - 3, 14, c.surface);
            Icons.draw(p, on ? Icons.Icon.MUSIC : Icons.Icon.PLAY, PAD + 16, cy, 26, 2, c.accent);
            p.text(Draw.fit(p, list.name, 28, Painter.Weight.REGULAR, 0, stop - PAD - 64), PAD + 52, cy + 10, 28, Painter.Weight.REGULAR, on ? c.accent : c.text, Painter.LEFT, 0);
            p.line(PAD, ry + rowH - 1, edge, ry + rowH - 1, 1, c.hairline);
            hitPlain(PAD - 12, Math.max(top, ry), stop, Math.min(H, ry + rowH), () -> { changing = null; if (y.playPlaylist(list)) browse = false; host.requestRedraw(); });
            if (cy - 26 < top) continue;
            if (asked) {
                float left = pillRight(p, c, edge, cy, es ? "Borrar" : "Delete", null, PillStyle.OUTLINE, c.terracotta, () -> { changing = null; y.removePlaylist(list); });
                pillRight(p, c, left - 12, cy, es ? "Renombrar" : "Rename", null, PillStyle.OUTLINE, c.hairline, () -> { changing = null; namePlaylist(list.id, list.name); });
            } else iconButton(p, c, edge - 26, cy, Icons.Icon.SLIDERS, 22, c.muted, false, () -> { changing = list; host.requestRedraw(); });
        }
        p.restore();
        drawScrollbar(p, c, si, top);
    }
    private void heart(Painter p, Palette c, YouTubeSession y, YouTube.Song song, float cx, float cy, boolean ring) {
        boolean kept = y.isFavourite(song);
        iconButton(p, c, cx, cy, kept ? Icons.Icon.HEART_FULL : Icons.Icon.HEART, 25, kept ? c.terracotta : c.muted, ring, () -> {
            if (!y.setFavourite(song, !kept)) notice(i18n().spanish ? "No caben más favoritas" : "Favourites are full", 4000);
            host.requestRedraw();
        });
    }
    private void drawFindMusic(Painter p, Palette c, YouTubeSession y) {
        I18n t = i18n(); boolean es = t.spanish;
        float right = header(p, c, t.music2, "YouTube", Screen.HOME), edge = W - PAD;
        pillRight(p, c, right, 52, es ? "Buscar" : "Search", null, PillStyle.FILLED, c.accent, () -> host.requestText(es ? "Buscar en YouTube" : "Search YouTube",
                es ? "Canción o artista" : "Song or artist", "", q -> { y.search(q); host.requestRedraw(); }));
        float x = PAD;
        String kept = es ? "Favoritas" : "Favourites";
        float kw = p.measure(kept, 22, Painter.Weight.MEDIUM, 0.02f) + 74;
        pill(p, c, x, 104, x + kw, 156, kept, Icons.Icon.HEART, favouritesOpen ? PillStyle.FILLED : PillStyle.OUTLINE, c.accent, () -> {
            favouritesOpen = !favouritesOpen; playlistsOpen = false; scroll[Screen.MUSIC.ordinal()] = 0; y.clearResults();
            if (favouritesOpen) y.checkFavourites();
        });
        x += kw + 12;
        String lists = es ? "Listas" : "Playlists";
        float lw = p.measure(lists, 22, Painter.Weight.MEDIUM, 0.02f) + 74;
        pill(p, c, x, 104, x + lw, 156, lists, Icons.Icon.LIST, playlistsOpen ? PillStyle.FILLED : PillStyle.OUTLINE, c.accent, () -> {
            playlistsOpen = !playlistsOpen; favouritesOpen = false; changing = null; scroll[Screen.MUSIC.ordinal()] = 0; y.clearResults();
        });
        x += lw + 12;
        if (music.radio() != null) {
            float w = p.measure("Radio", 22, Painter.Weight.MEDIUM, 0.02f) + 74;
            pill(p, c, x, 104, x + w, 156, "Radio", Icons.Icon.RADIO, PillStyle.OUTLINE, c.accent, () -> { radioMode = true; scroll[Screen.MUSIC.ordinal()] = 0; });
            x += w + 12;
        }
        for (String mix : es ? MIXES_ES : MIXES_EN) {
            float w = p.measure(mix, 22, Painter.Weight.MEDIUM, 0.02f) + 44;
            if (x + w > edge + 1) break;
            pill(p, c, x, 104, x + w, 156, mix, null, PillStyle.OUTLINE, c.hairline, () -> { y.playMix(mix, false); host.requestRedraw(); });
            x += w + 12;
        }
        boolean searched = !y.resultsFor().isEmpty();
        if (playlistsOpen && !searched) { drawPlaylists(p, c, y); return; }
        boolean mine = favouritesOpen && !searched;
        List<YouTube.Song> songs = searched ? y.results() : mine ? y.favourites() : y.recent();
        int missing = mine ? y.favouriteCount() - songs.size() : 0;
        String problem = problemText(y.problem());
        String heading = !problem.isEmpty() ? problem : searched ? (es ? "Resultados de “" : "Results for “") + y.resultsFor() + "”"
                : mine ? (songs.isEmpty() && missing == 0 ? "" : (es ? "Tus favoritas" : "Your favourites") + (missing == 0 ? "" : "  ·  " + missing + (es ? " no disponibles ahora" : " not available now")))
                : songs.isEmpty() ? "" : es ? "Escuchado hace poco" : "Recently played";
        boolean trouble = !problem.isEmpty() && y.problem() != YouTubeSession.Problem.SEARCHING;
        p.text(Draw.fit(p, heading, 21, Painter.Weight.REGULAR, 0, edge - PAD - (searched ? 120 : 0)), PAD, 194, 21, Painter.Weight.REGULAR, trouble ? c.terracotta : c.muted, Painter.LEFT, 0);
        if (mine && !songs.isEmpty()) pillRight(p, c, edge, 187, es ? "Mezclar todas" : "Shuffle all", Icons.Icon.PLAY, PillStyle.QUIET, c.accent, () -> { if (y.playFavourites()) browse = false; host.requestRedraw(); });
        else if (!searched && !y.alive() && y.current() != null) pillRight(p, c, edge, 189, Draw.fit(p, (es ? "Seguir con " : "Carry on with ") + y.current().title, 22, Painter.Weight.MEDIUM, 0.02f, 400),
                null, PillStyle.QUIET, c.accent, () -> { browse = false; y.play(); });
        if (searched) pill(p, c, edge - 100, 166, edge, 212, es ? "Borrar" : "Clear", null, PillStyle.QUIET, c.hairline, () -> { scroll[Screen.MUSIC.ordinal()] = 0; y.clearResults(); });
        int si = Screen.MUSIC.ordinal();
        if (songs.isEmpty()) {
            maxScroll[si] = 0;
            if (problem.isEmpty() && mine) {
                centred(p, missing > 0 ? (es ? "Tus favoritas no se pueden consultar ahora" : "Your favourites can't be looked up right now") : es ? "Toca el corazón de una canción para guardarla aquí" : "Tap a song's heart to keep it here", W / 2, 292, 30, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0);
                centred(p, es ? "o di “Oye Pepe, guarda esta canción” mientras suena" : "or say “Hey Pepe, add this to my favourites” while it plays", W / 2, 330, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0);
            } else if (problem.isEmpty()) {
                centred(p, es ? "Di “Oye Pepe, pon…” y una canción" : "Say “Hey Pepe, play…” and a song", W / 2, 292, 30, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0);
                centred(p, es ? "o toca Buscar, o un estilo de arriba" : "or tap Search, or a style above", W / 2, 330, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0);
            }
            return;
        }
        float top = 214, rowH = 76;
        maxScroll[si] = Math.max(0, songs.size() * rowH + 6 - (H - top));
        scroll[si] = Math.min(scroll[si], maxScroll[si]);
        p.save(); p.clip(0, top, W, H);
        for (int i = 0; i < songs.size(); i++) {
            YouTube.Song song = songs.get(i);
            float ry = top + i * rowH - scroll[si];
            if (ry + rowH < top || ry >= H) continue;
            if (isPressed(PAD - 8, Math.max(top, ry), edge + 8, Math.min(H, ry + rowH - 4))) p.fillRoundRect(PAD - 8, ry, edge + 8, ry + rowH - 4, 14, c.surface);
            if (!music.drawPicture(p, song.id, PAD, ry + 4, 114, 64)) {
                p.fillRect(PAD, ry + 4, PAD + 114, ry + 68, c.surface);
                Icons.draw(p, Icons.Icon.MUSIC, PAD + 57, ry + 36, 26, 2, c.muted);
            }
            float tx = PAD + 132, tw = edge - tx - 126;
            p.text(Draw.fit(p, song.title, 24, Painter.Weight.REGULAR, 0, tw), tx, ry + 33, 24, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
            p.text(Draw.fit(p, song.artist, 19, Painter.Weight.REGULAR, 0, tw), tx, ry + 59, 19, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0);
            p.text(timeLabel(song.durationMs), edge - 58, ry + 45, 18, Painter.Weight.REGULAR, c.muted, Painter.RIGHT, 0);
            hitPlain(PAD - 8, Math.max(top, ry), edge + 8, Math.min(H, ry + rowH - 4), () -> { if (mine) y.playFavourite(song); else y.playItem(song); browse = false; host.requestRedraw(); });
            if (ry + 6 >= top && ry + 66 <= H) heart(p, c, y, song, edge - 22, ry + 36, false);
        }
        p.restore();
        drawScrollbar(p, c, si, top);
    }

    // ---- live radio
    private void drawRadio(Painter p, Palette c, Radio radio) {
        I18n t = i18n(); boolean es = t.spanish;
        float right = header(p, c, "Radio", null, Screen.HOME);
        float l = pillRight(p, c, right, 52, es ? "Buscar" : "Search", null, PillStyle.FILLED, c.accent, () -> host.requestText(es ? "Buscar una emisora" : "Find a station",
                es ? "Nombre de la emisora" : "Station name", "", q -> { radio.search(q); scroll[Screen.MUSIC.ordinal()] = 0; host.requestRedraw(); }));
        pillRight(p, c, l - 12, 52, es ? "Canciones" : "Songs", Icons.Icon.MUSIC, PillStyle.OUTLINE, c.hairline, () -> { radioMode = false; browse = !video(); });
        Radio.Station now = radio.station();
        Radio.Problem problem = radio.problem();
        float top = 112, edge = W - PAD;
        if (now != null) {
            p.fillRoundRect(PAD - 12, 104, edge + 12, 198, 20, c.surface);
            float bx = edge - 30;
            iconButton(p, c, bx, 151, Icons.Icon.PLUS, 22, c.muted, true, () -> music.adjustVolume(true));
            int volume = host.volumePercent();
            p.text(volume < 0 ? "—" : volume + "%", bx - 67, 159, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0);
            iconButton(p, c, bx - 134, 151, Icons.Icon.MINUS, 22, c.muted, true, () -> music.adjustVolume(false));
            bx -= 134 + 88;
            if (radio.canStep()) { iconButton(p, c, bx, 151, Icons.Icon.SKIP_NEXT, 22, c.text, true, music::next); bx -= 76; }
            iconButton(p, c, bx, 151, radio.on() ? Icons.Icon.PAUSE : Icons.Icon.PLAY, 26, c.text, true, radio.on() ? music::pause : music::play);
            float w = bx - 52 - PAD - 8;
            p.text(Draw.fit(p, now.name, 30, Painter.Weight.REGULAR, 0, w), PAD + 8, 147, 30, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
            boolean silent = problem == Radio.Problem.SILENT;
            String state = silent ? (radio.on() ? (es ? "Sin sonido. Reintentando…" : "No sound. Trying again…") : es ? "Esta emisora no responde" : "This station isn't answering")
                    : radio.playing() ? (es ? "En directo" : "Live") : radio.on() ? (es ? "Conectando…" : "Connecting…") : es ? "En pausa" : "Paused";
            p.text(Draw.fit(p, state, 21, Painter.Weight.REGULAR, 0, w), PAD + 8, 178, 21, Painter.Weight.REGULAR, silent ? c.terracotta : radio.playing() ? c.sage : c.muted, Painter.LEFT, 0);
            top = 214;
        }
        boolean searched = !radio.resultsFor().isEmpty();
        List<Radio.Station> list = searched ? radio.results() : radio.stations();
        String heading = problem == Radio.Problem.SEARCHING ? (es ? "Buscando…" : "Searching…") : problem == Radio.Problem.OFFLINE ? (es ? "No se puede consultar el directorio de emisoras" : "Can't reach the station directory")
                : problem == Radio.Problem.NOT_FOUND ? (es ? "No encuentro «" : "Couldn't find “") + radio.resultsFor() + (es ? "»" : "”") : searched ? (es ? "Resultados de «" : "Results for “") + radio.resultsFor() + (es ? "»" : "”") : "";
        if (!heading.isEmpty()) {
            boolean trouble = problem == Radio.Problem.OFFLINE || problem == Radio.Problem.NOT_FOUND;
            p.text(Draw.fit(p, heading, 21, Painter.Weight.REGULAR, 0, edge - PAD - 130), PAD, top + 28, 21, Painter.Weight.REGULAR, trouble ? c.terracotta : c.muted, Painter.LEFT, 0);
            if (searched) pill(p, c, edge - 110, top, edge, top + 42, es ? "Borrar" : "Clear", null, PillStyle.QUIET, c.hairline, () -> { scroll[Screen.MUSIC.ordinal()] = 0; radio.clearResults(); });
            top += 48;
        }
        int si = Screen.MUSIC.ordinal(), cols = W > 800 ? 3 : 2, rows = (list.size() + cols - 1) / cols;
        float rowH = 82, gap = 14, w = (W - 2 * PAD - gap * (cols - 1)) / cols;
        maxScroll[si] = Math.max(0, rows * rowH + 6 - (H - top));
        scroll[si] = Math.min(scroll[si], maxScroll[si]);
        p.save(); p.clip(0, top, W, H);
        for (int i = 0; i < list.size(); i++) {
            Radio.Station s = list.get(i);
            float x = PAD + i % cols * (w + gap), y = top + i / cols * rowH - scroll[si], b = y + rowH - gap;
            if (b < top || y >= H) continue;
            boolean on = now != null && now.name.equals(s.name);
            p.fillRoundRect(x, y, x + w, b, 18, c.surface);
            if (on || isPressed(x, Math.max(top, y), x + w, Math.min(H, b))) p.fillRoundRect(x, y, x + w, b, 18, Colors.withAlpha(c.amber, 0.12f));
            Icons.draw(p, Icons.Icon.RADIO, x + 32, (y + b) / 2, 25, 1.9f, on ? c.amber : radio.known(s) ? c.accent : c.muted);
            // Different stations share names, so a search says where each one is from.
            float room = w - 76 - (searched && !s.country.isEmpty() ? 34 : 0);
            if (room < w - 76) p.text(s.country, x + w - 14, (y + b) / 2 + 6, 16, Painter.Weight.REGULAR, c.muted, Painter.RIGHT, 0.03f);
            float size = Draw.shrinkToFit(p, s.name, 24, Painter.Weight.REGULAR, 0, room, 19);
            p.text(Draw.fit(p, s.name, size, Painter.Weight.REGULAR, 0, room), x + 60, (y + b) / 2 + size * .35f, size, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
            hitPlain(x, Math.max(top, y), x + w, Math.min(H, b), () -> music.playStation(s));
        }
        p.restore();
        drawScrollbar(p, c, si, top);
    }

    private void drawMusic(Painter p, Palette c) {
        I18n t = i18n();
        if(radioMode&&music.radio()!=null){drawRadio(p,c,music.radio());return;}
        if(music.youtube()!=null){drawYouTube(p,c,music.youtube());return;}
        if(music.radio()!=null)pill(p,c,W-PAD-250,26,W-PAD-120,78,"Radio",Icons.Icon.RADIO,PillStyle.OUTLINE,c.accent,()->{radioMode=true;});
        if(music.available()&&music.accountConnected()&&libraryMode){drawMusicLibrary(p,c);return;}
        header(p, c, t.music2, music.available() ? music.appName() : null, Screen.HOME);
        if (!music.available()) {
            Icons.draw(p,Icons.Icon.MUSIC,W/2,165,46,2f,c.accent);
            centred(p, t.spotifyMissingTitle,W/2,232,32,Painter.Weight.LIGHT,c.text,Painter.CENTER,0);
            centred(p, t.spanish?"Instala la app oficial y conecta tu cuenta.":"Install the official player and connect your account.",
                W/2,272,22,Painter.Weight.REGULAR,c.muted,Painter.CENTER,0);
            pill(p,c,W/2-166,300,W/2+166,368,t.spanish?"Instalar Spotify":"Install Spotify",
                null,PillStyle.FILLED,c.accent,()->{musicInstallFailed=!music.installProvider();host.requestRedraw();});
            if(musicInstallFailed){
                centred(p, t.spanish?"Google Play no está disponible en este dispositivo.":"Google Play is unavailable on this device.",
                        W/2,406,22,Painter.Weight.REGULAR,c.muted,Painter.CENTER,0);
                centred(p, t.spanish?"Usa la guía de instalación en tu ordenador.":"Use the computer setup guide to check compatibility.",
                        W/2,437,21,Painter.Weight.REGULAR,c.muted,Painter.CENTER,0);
            }
            return;
        }
        musicInstallFailed=false;
        TrackState playing = music.track();
        boolean es=t.spanish;
        if (mixMenu) {
            lyricLine(p,c,es?"Pide música a Spotify":"Request music from Spotify",140,32,true);
            String[] labels=es?new String[]{"Guitarra española","Chill house","Navidad"}
                    :new String[]{"Spanish guitar","Chill house","Christmas"};
            float width=(W-2*PAD-28)/3f;
            for(int i=0;i<labels.length;i++){
                String label=labels[i];
                float x=PAD+i*(width+14);
                pill(p,c,x,174,x+width,251,label,null,PillStyle.OUTLINE,c.accent,()->requestMix(label,false));
            }
            pill(p,c,PAD,279,W/2-8,347,es?"Otro estilo":"Other style or mood",null,PillStyle.FILLED,c.accent,
                    ()->host.requestText(es?"Estilo o ambiente":"Genre or mood",es?"Jazz tranquilo":"Sunday jazz","",q->requestMix(q,false)));
            pill(p,c,W/2+8,279,W-PAD,347,es?"Nombre de la lista":"Named playlist",null,PillStyle.FILLED,c.accent,
                    ()->host.requestText(es?"Nombre de la lista":"Playlist name",es?"Mi lista":"My playlist","",q->requestMix(q,true)));
            pill(p,c,W/2-155,377,W/2+155,443,es?"Volver a música":"Back to music",null,
                    PillStyle.QUIET,c.accent,()->{mixMenu=false;host.requestRedraw();});
            return;
        }
        if (musicSetup) {
            lyricLine(p,c,es?"Configuración de Spotify":"Spotify setup",135,32,true);
            lyricLine(p,c,es?"Estos ajustes abren Spotify o Android.":"These one-time steps open Spotify or Android.",174,22,false);
            pill(p,c,PAD,205,W/2-10,272,es?"Iniciar sesión":"Sign in to Spotify",null,
                    PillStyle.OUTLINE,c.accent,music::openProviderSetup);
            pill(p,c,W/2+10,205,W-PAD,272,es?"Acceso multimedia":"Music access",null,
                    PillStyle.OUTLINE,c.accent,music::requestMediaAccess);
            pill(p,c,W/2-195,289,W/2+195,352,music.accountConnected()?(es?"Cuenta y reproductor":"Account and player"):(es?"Cuenta Premium":"Premium account"),null,
                    PillStyle.QUIET,c.accent,music::connectAccount);
            pill(p,c,W/2-155,380,W/2+155,444,es?"Volver a música":"Back to music",null,
                    PillStyle.FILLED,c.accent,()->{musicSetup=false;host.requestRedraw();});
            return;
        }
        if(!playing.hasTrack()) lyricsMode=false;
        if(!lyricsMode) {
            if(music.supportsSongRequest())
                pill(p,c,W-PAD-368,94,W-PAD-155,158,es?"Listas y estilos":"Mixes & playlists",null,
                        PillStyle.OUTLINE,c.accent,()->{mixMenu=true;host.requestRedraw();});
            pill(p,c,W-PAD-150,94,W-PAD,158,es?"Ajustes":"Setup",null,PillStyle.QUIET,c.accent,
                    ()->{musicSetup=true;host.requestRedraw();});
            if(music.accountConnected())
                pill(p,c,PAD,94,PAD+155,158,es?"Biblioteca":"Library",null,PillStyle.OUTLINE,c.accent,
                        ()->{libraryMode=true;music.refreshLibrary(false);host.requestRedraw();});
        }
        if (!lyricsTrack.equals(playing.signature())) {
            lyricsTrack = playing.signature();
            scroll[Screen.MUSIC.ordinal()] = 0;
        }
        maxScroll[Screen.MUSIC.ordinal()] = 0;
        if (!playing.hasTrack()) {
            String last = music.lastRequest();
            Icons.draw(p, Icons.Icon.MUSIC, W / 2, 145, 38, 2f, c.accent);
            centred(p, last.isEmpty() ? t.nothingRequested : (t.spanish ? "Solicitud enviada" : "Search requested"),
                    W / 2, 203, 30, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0);
            if (!last.isEmpty()) centred(p, Draw.fit(p, last, 24, Painter.Weight.REGULAR, 0, W - 2 * PAD),
                    W / 2, 234, 24, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0);
            if (!music.hasMediaAccess() && !music.supportsSongRequest()) {
                lyricLine(p,c,es?"Activa el acceso multimedia en Ajustes.":"Enable music access in Setup.",290,24,false);
            } else if (music.canToggle(false)) {
                pill(p,c,W/2-145,254,W/2+145,318,es?"Reproducir":"Play",Icons.Icon.PLAY,
                        PillStyle.OUTLINE,c.accent,music::play);
            } else {
                lyricLine(p,c,es?"Esperando al reproductor de Spotify":"Waiting for the Spotify player",290,24,false);
            }
            if(music.supportsSongRequest())pill(p,c,W/2-160,344,W/2+160,408,t.requestSong,Icons.Icon.PLUS,
                    PillStyle.OUTLINE,c.accent,()->host.requestText(t.requestSongTitle,t.requestSongHint,"",this::requestSongText));
            else centred(p, es?"Spotify no admite peticiones ahora":"Spotify is not accepting song requests",
                    W/2,379,23,Painter.Weight.REGULAR,c.muted,Painter.CENTER,0);
            if(!music.requestStatus().isEmpty())lyricLine(p,c,music.requestStatus(),446,20,false);
            return;
        }
        if (lyricsMode) {
            Lrc lrc = music.lyrics();
            centred(p, Draw.fit(p, playing.title + " — " + playing.artist, 24, Painter.Weight.REGULAR, 0, W - 2 * PAD),
                    W/2, 114, 24, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0);
            if (!lrc.lines.isEmpty()) {
                int i = lrc.current(playing.positionMs);
                lyricLine(p, c, lrc.textAt(i-1), 178, 25, false);
                lyricLine(p, c, lrc.textAt(i), 236, 38, true);
                lyricLine(p, c, lrc.textAt(i+1), 295, 25, false);
            } else if (!music.plainLyrics().isEmpty()) {
                String[] rows = music.plainLyrics().split("\\R");
                float top=128, bottom=350;
                int si = Screen.MUSIC.ordinal();
                maxScroll[si] = Math.max(0, rows.length * 34 - (bottom-top));
                scroll[si] = Math.min(scroll[si], maxScroll[si]);
                p.save(); p.clip(PAD, top, W-PAD, bottom);
                for (int i=0; i<rows.length; i++) {
                    float y = top + 28 + i*34 - scroll[si];
                    if (y >= top && y < bottom+25) lyricLine(p,c,rows[i],y,25,false);
                }
                p.restore();
            } else {
                String status = music.lyricsLoading() ? (t.spanish ? "Buscando letra…" : "Finding lyrics…")
                        : music.lyricsFailed() ? (t.spanish ? "No se pudo obtener la letra" : "Lyrics service unavailable")
                        : (t.spanish ? "Letra no disponible" : "Lyrics unavailable");
                if(!playing.canLookupLyrics())status=t.spanish?"Faltan datos de la canción":"Waiting for complete track metadata";
                lyricLine(p,c,status,240,30,true);
                if(!music.lyricsLoading()&&playing.canLookupLyrics())
                    pill(p,c,W/2-110,278,W/2+110,338,t.spanish?"Reintentar":"Retry",null,PillStyle.OUTLINE,c.accent,music::retryLyrics);
            }
            pill(p,c,PAD,384,PAD+210,448,t.spanish ? "Reproducción" : "Now playing",null,
                    PillStyle.OUTLINE,c.accent, () -> {lyricsMode=false; music.setLyricsVisible(false);});
            if (music.canControl()) musicButtons(p,c,W/2+110,416,78,playing);
            return;
        }
        if(!music.drawCover(p,PAD,164,112)){
            p.fillRoundRect(PAD,164,PAD+112,276,18,Colors.withAlpha(c.accent,0.10f));
            Icons.draw(p,Icons.Icon.MUSIC,PAD+56,220,38,2,c.accent);
        }
        float left=PAD+138, right=W-PAD, width=right-left;
        p.text(Draw.fit(p,playing.title,36,Painter.Weight.REGULAR,0,width),left,197,36,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
        p.text(Draw.fit(p,playing.artist,24,Painter.Weight.REGULAR,0,width),left,230,24,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
        if (playing.durationMs > 0) {
            p.fillRoundRect(left,245,right,250,3,c.hairline);
            p.fillRoundRect(left,245,left+width*playing.positionMs/playing.durationMs,250,3,c.accent);
            p.text(timeLabel(playing.positionMs),left,273,18,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
            p.text(timeLabel(playing.durationMs),right,273,18,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
        }
        if (music.canControl()) musicButtons(p,c,W/2,314,90,playing);
        if (music.volumeAvailable()) {
            pill(p,c,PAD,282,PAD+76,346,"−",null,PillStyle.OUTLINE,c.accent,()->music.adjustVolume(false));
            p.text(es?"Volumen":"Volume",PAD+91,322,21,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
            pill(p,c,W-PAD-76,282,W-PAD,346,"+",null,PillStyle.OUTLINE,c.accent,()->music.adjustVolume(true));
        }
        pill(p,c,PAD,386,PAD+230,450,t.spanish ? "Letra" : "Lyrics",null,
                PillStyle.OUTLINE,c.accent, () -> {lyricsMode=true; music.setLyricsVisible(true);});
        if(music.supportsSongRequest())pill(p,c,W-PAD-300,386,W-PAD,450,t.requestSong,Icons.Icon.PLUS,PillStyle.OUTLINE,c.accent,
                () -> host.requestText(t.requestSongTitle,t.requestSongHint,"",this::requestSongText));
        else p.text(t.spanish?"Solicitudes directas no disponibles":"Direct song requests unavailable",W-PAD,424,20,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
        if(!music.requestStatus().isEmpty())lyricLine(p,c,music.requestStatus(),364,20,false);
    }

    private void lyricLine(Painter p, Palette c, String line, float y, float size, boolean main) {
        float fs=Draw.shrinkToFit(p,line,size,Painter.Weight.REGULAR,0,W-2*PAD,22);
        centred(p, Draw.fit(p,line,fs,Painter.Weight.REGULAR,0,W-2*PAD),
                W/2,y,fs,Painter.Weight.REGULAR,main?c.text:c.muted,Painter.CENTER,0);
    }

    private void musicButtons(Painter p,Palette c,float cx,float cy,float gap,TrackState state) {
        if(music.canSkip(false)) iconButton(p,c,cx-gap,cy,Icons.Icon.SKIP_PREV,24,c.text,true,music::previous);
        if(music.canToggle(state.playing)) iconButton(p,c,cx,cy,state.playing?Icons.Icon.PAUSE:Icons.Icon.PLAY,26,c.text,true,
                state.playing?music::pause:music::play);
        if(music.canSkip(true)) iconButton(p,c,cx+gap,cy,Icons.Icon.SKIP_NEXT,24,c.text,true,music::next);
    }
    private static String timeLabel(long millis) {
        long seconds=millis/1000;
        return String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60);
    }

    /** Typed song request: "Title by Artist", "Title de Artista", "Title - Artist" or just a title. */
    private void requestMix(String query,boolean named) {
        if(query==null || query.trim().isEmpty())return;
        mixMenu=false;
        music.playMusic(query.trim(),named);
        host.requestRedraw();
    }

    void requestSongText(String text) {
        String s = text.trim();
        String title = s, artist = "";
        String[] seps = {" - ", " – ", " — ", " by ", " de "};
        for (String sep : seps) {
            int i = s.toLowerCase(Locale.ROOT).lastIndexOf(sep);
            if (i > 0) {
                title = s.substring(0, i).trim();
                artist = s.substring(i + sep.length()).trim();
                break;
            }
        }
        if (!title.isEmpty()) music.playSong(title, artist);
        host.requestRedraw();
    }

    private void drawPlaceholderBody(Painter p, Palette c, Icons.Icon icon, String body, String next) {
        Icons.draw(p, icon, W / 2, 200, 60, 2f, c.accent);
        centred(p, body, W / 2, 290, 28, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0.005f);
        centred(p, next, W / 2, 330, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0.02f);
    }

    /**
     * Executes a typed (later: spoken) command locally and returns the reply
     * in the language it was given in.
     */
    public String runCommand(String text) {
        Command cmd = CommandParser.parse(text);
        I18n t = cmd.lang == Command.Lang.ES ? I18n.ES : I18n.EN;
        long now = host.now();
        voiceOk = true;
        switch (cmd.type) {
            case SET_TIMER: {
                String name = cmd.name.isEmpty() ? t.genericTimer : cmd.name;
                voiceOk = startTimer(name, cmd.durationMs);
                voiceResult = voiceOk ? t.timerSet(cmd.name, t.spokenDuration(cmd.durationMs)) : t.tooManyTimers();
                break;
            }
            case TIMER_REMAINING: {
                NamedTimer tm = cmd.name.isEmpty() ? timers.onlyActive() : timers.findActive(cmd.name);
                if (tm == null) {
                    voiceOk = false;
                    voiceResult = cmd.name.isEmpty() && !timers.isEmpty() ? t.whichTimer() : t.noSuchTimer();
                } else {
                    voiceResult = t.timeLeft(tm.name, t.spokenDuration(tm.remainingSeconds(now) * 1000));
                }
                break;
            }
            case CANCEL_TIMER:
            case PAUSE_TIMER:
            case RESUME_TIMER: {
                NamedTimer tm = cmd.name.isEmpty() ? timers.onlyActive() : timers.findActive(cmd.name);
                if (tm == null) {
                    voiceOk = false;
                    voiceResult = cmd.name.isEmpty() && !timers.isEmpty() ? t.whichTimer() : t.noSuchTimer();
                    break;
                }
                if (cmd.type == Command.Type.CANCEL_TIMER) {
                    timers.cancel(tm.id);
                    voiceResult = t.cancelled(tm.name);
                } else if (cmd.type == Command.Type.PAUSE_TIMER) {
                    timers.pause(tm.id, now);
                    voiceResult = t.pausedMsg(tm.name);
                } else {
                    timers.resume(tm.id, now);
                    voiceResult = t.resumedMsg(tm.name);
                }
                host.timersChanged();
                break;
            }
            case ADD_ITEMS: {
                List<String> added = new ArrayList<>();
                for (String it : cmd.items) {
                    ShoppingList.Item item = shopping.add(it, now);
                    if (item != null) added.add(item.text);
                }
                host.shoppingChanged();
                voiceResult = t.added(String.join(", ", added));
                break;
            }
            case PLAY_SONG: {
                if (music.youtube() != null && cmd.artist.isEmpty() && YouTubeSession.meansFavourites(cmd.name)) {
                    voiceOk = music.youtube().playFavourites();
                    voiceResult = voiceOk ? (t.spanish ? "Pongo tus favoritas" : "Playing your favourites") : (t.spanish ? "Todavía no hay favoritas" : "No favourites to play yet");
                } else if (music.youtube() != null && music.youtube().named(cmd.name + " " + cmd.artist) != null) {
                    // The Spanish "mi lista de cena" arrives as a title and an artist.
                    YouTubeSession.Playlist list = music.youtube().named(cmd.name + " " + cmd.artist);
                    voiceOk = music.youtube().playPlaylist(list);
                    voiceResult = voiceOk ? (t.spanish ? "Pongo tu lista " : "Playing your playlist ") + list.name : noMusic(t);
                } else if (!music.available()) {
                    voiceOk = false;
                    voiceResult = noMusic(t);
                } else {
                    voiceOk = music.playSong(cmd.name, cmd.artist);
                    voiceResult = voiceOk ? music.youtube() != null ? (t.spanish ? "Buscando " : "Looking for ") + music.lastRequest() : t.playing(music.lastRequest()) : (t.spanish ? "Solicitud directa no disponible" : "Direct song request unavailable");
                }
                break;
            }
            case MUSIC_CONTROL: {
                if (!music.available()) {
                    voiceOk = false;
                    voiceResult = noMusic(t);
                    break;
                }
                if (!music.canControl()) { voiceOk = false; voiceResult = t.spanish ? "No hay sesión musical activa" : "No active music session"; break; }
                boolean supported;
                switch(cmd.action) {
                    case PLAY: supported=music.canToggle(false); break;
                    case PAUSE: supported=music.canToggle(true); break;
                    case NEXT: supported=music.canSkip(true); break;
                    default: supported=music.canSkip(false);
                }
                if(!supported) {
                    voiceOk=false;
                    voiceResult=t.spanish?"Spotify no permite esta acción":"Spotify does not allow this action";
                    break;
                }
                switch (cmd.action) {
                    case PLAY: music.play(); break;
                    case PAUSE: music.pause(); break;
                    case NEXT: music.next(); break;
                    default: music.previous();
                }
                voiceResult = t.musicDone();
                break;
            }
            default:
                voiceOk = false;
                voiceResult = t.notUnderstood();
        }
        return voiceResult;
    }

    // ---- ringing

    private void drawRinging(Painter p, Palette c) {
        I18n t = i18n();
        List<NamedTimer> ringing = timers.ringing();
        StringBuilder names = new StringBuilder();
        for (NamedTimer tm : ringing) {
            if (names.length() > 0) names.append(" · ");
            names.append(tm.name);
        }
        String title = names.toString();
        float size = Draw.shrinkToFit(p, title, 92, Painter.Weight.REGULAR, 0, W - 2 * PAD, 44);
        Icons.draw(p, ringing.stream().allMatch(x -> x.reminder) ? Icons.Icon.BELL : Icons.Icon.TIMER, W / 2, 94, 44, 2f, c.terracotta);
        centred(p, Draw.fit(p, title, size, Painter.Weight.REGULAR, 0, W - 2 * PAD), W / 2, 222, size, Painter.Weight.REGULAR, c.terracotta, Painter.CENTER, 0);
        boolean only = true; long since = Long.MAX_VALUE;
        for (NamedTimer tm : ringing) { only &= tm.reminder; since = Math.min(since, tm.endAtMs); }
        long now = host.now(), ago = (now - since) / 60_000;
        String said = only ? clockText(since) : t.timesUp;
        if (ago >= 1) said += "  ·  " + (t.spanish ? "hace " + ago + " min" : ago + " min ago");
        centred(p, said, W / 2, 272, 30, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0.02f);
        // Anywhere stops it, once it has been seen: a finger already on its way to something else does not.
        hitPlain(0, 0, W, H, () -> { if (ringingSince >= 0 && host.now() - ringingSince >= 1500) stopAlarm(false); });
        int[] more = only ? new int[]{10} : new int[]{1, 5};
        float gap = 20, stop = 280, each = only ? 220 : 160, top = 316, bottom = 410, x = W / 2 - (stop + more.length * (each + gap)) / 2;
        pill(p, c, x, top, x + stop, bottom, only ? (t.spanish ? "Vale" : "OK") : t.stop, null, PillStyle.FILLED, c.terracotta, () -> stopAlarm(false));
        x += stop + gap;
        for (int m : more) {
            pill(p, c, x, top, x + each, bottom, only ? (t.spanish ? "En 10 min" : "In 10 min") : "+" + m + " min", null, PillStyle.OUTLINE, c.muted, () -> {
                for (NamedTimer tm : timers.ringing()) timers.extend(tm.id, m * 60_000L, host.now());
                host.timersChanged();
            });
            x += each + gap;
        }
        centred(p, host.wakeOn() ? (t.spanish ? "Toca en cualquier sitio o di «Oye Pepe» para parar" : "Tap anywhere or say “Hey Pepe” to stop")
                : t.spanish ? "Toca en cualquier sitio para parar" : "Tap anywhere to stop", W / 2, 452, 20, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0);
    }

    // ------------------------------------------------------------------ demo

    /** Sample data for previews and emulator screenshots. Never used in normal runs. */
    public static void seedDemo(TimerBook timers, ShoppingList shopping, long now) {
        timers.start("Pasta", 12 * 60_000L, now - (3 * 60_000L + 25_000L));
        NamedTimer oven = timers.start("Oven", 45 * 60_000L, now - 6 * 60_000L);
        timers.start("Eggs", 7 * 60_000L, now - 5 * 60_000L);
        timers.pause(oven.id, now);
        String[] items = {"Leche", "Eggs", "Plátanos", "Sourdough bread", "Aceite de oliva", "Tomatoes", "Jamón serrano", "Coffee beans"};
        for (int i = 0; i < items.length; i++) shopping.add(items[i], now - (items.length - i) * 1000L);
        shopping.toggle(shopping.find("Coffee beans").id);
        shopping.toggle(shopping.find("Tomatoes").id);
    }
}
