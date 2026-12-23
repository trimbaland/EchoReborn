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
import org.echoreborn.display.core.util.Json;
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
        default void setupSmartLife() {}
        default void setupTapo() {}
        default void setupYouTube() {}
        /** Plays a known video without a key, to see how this device copes. */
        default void testVideo() {}
        /** Where the visible YouTube player sits, in logical pixels; all zero hides it. Nothing is ever drawn over it. */
        default void placePlayer(float l,float t,float r,float b) {}
        /** Installed version, so a field test always names the build it ran on. */
        default String appVersion(){return "";}
        default int volumePercent(){return -1;}
        default int brightnessPercent(){return 60;}
        default boolean ambientBrightness(){return false;}
        default String controlsError(){return "";}
        default Map<String,Object> volume(String action,int percent){return Json.o("ok",false,"error","Unavailable");}
        default Map<String,Object> brightness(String action,int percent){return Json.o("ok",false,"error","Unavailable");}
        default void receiveRecipe() {}
        default void recipeChanged(Recipe r,int index) {}
        default void readRecipe(String text,String language) {}
        default void stopRecipeSpeech() {}
        default void releaseRecipeSpeech() { stopRecipeSpeech(); }
    }

    public interface TextCallback { void onText(String text); }

    public enum Screen { HOME, TIMERS, NEW_TIMER, SHOPPING, SETTINGS, MUSIC, LIGHTS, VOICE, RECIPE, WEATHER, CONTROLS, KITCHEN }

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
    private boolean musicInstallFailed, musicSetup, mixMenu;
    /** Keeps a paused song on the clock for a while, then gives the space back to the weather. */
    private static final long PAUSED_ON_HOME_MS=10*60_000;
    private long lastPlayingAt=-1;
    /** Width kept free on the right of other screens while a video is loaded; the player itself is 200 square. */
    static final float DOCK=224;
    private boolean browse, docked, hadVideo, ducked;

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
        for(NamedTimer t:timers.all()) if(t.state!=NamedTimer.State.DONE)return false;
        return true;
    }

    public void setVoice(VoicePort v) { voice = v == null ? VoicePort.NONE : v; }

    public void setMusic(MusicPort m) { music = m == null ? MusicPort.NONE : m; }

    public void setLights(LightPort value) { lights = value == null ? LightPort.NONE : value; }

    public MusicPort music() { return music; }
    public void restoreRecipe(Recipe r,int index) { cook.load(r,index); }
    public void importRecipe(Recipe r) {
        voice.stop();host.stopRecipeSpeech();cook.load(r,0);ingredientsMode=false;
        host.recipeChanged(r,0);show(Screen.RECIPE);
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
            @Override public Map<String,Object> recipeAction(String action) { return AppUi.this.recipeAction(action); }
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

    public void setTimeZone(TimeZone tz) { this.timeZone = tz; }

    public void show(Screen s) {
        if (s != Screen.RECIPE && screen==Screen.RECIPE) { host.releaseRecipeSpeech(); voice.stop(); }
        mixMenu=false; musicSetup=false;
        if (music.youtube() != null) { browse = !video(); music.setLyricsVisible(s == Screen.MUSIC); }
        else if (s != Screen.MUSIC) { lyricsMode = false; libraryMode=false; music.setLyricsVisible(false); }
        if(s==Screen.MUSIC&&music.accountConnected()){libraryMode=!music.track().hasTrack();music.refreshLibrary(false);}
        screen = s;
        if (s == Screen.LIGHTS) lights.refresh();
        if (s == Screen.WEATHER) host.refreshWeather(false);
        scroll[s.ordinal()] = 0;
        lastInteraction = host.now();
        displayActivity();
        host.requestRedraw();
    }

    // ------------------------------------------------------------------ theme & locale

    public Palette palette() {
        if (settings.themeOverride >= 0) return Palette.get(settings.themeOverride);
        return Palette.get(ThemeSchedule.phaseAt(minuteOfDay(host.now()), settings.themeStarts));
    }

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
        if (!timers.completeDue(now).isEmpty()) host.timersChanged();
        if (music.track().playing) lastPlayingAt = now;
        YouTubeSession yt = music.youtube();
        if (yt != null) {
            yt.tick();
            yt.hold("alarm", timers.anyRinging());
            if (voiceActive() != ducked) { ducked = !ducked; yt.duck(ducked); }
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
                    || (screen == Screen.MUSIC && music.track().playing && !(browse && video())) || screen == Screen.RECIPE;
            if (!persistent && now - lastInteraction >= settings.idleReturnSeconds * 1000L) {
                show(Screen.HOME);
            }
        }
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
                && (screen == Screen.HOME || screen == Screen.TIMERS);
        if (screen == Screen.LIGHTS && lights.configured()) delay = Math.min(delay, 5000);
        if (screen == Screen.MUSIC && music.track().playing) delay = Math.min(delay, music.youtube() != null
                ? (browse || music.lyrics().lines.isEmpty() ? 5000 : 500) : lyricsMode ? 500 : 1000);
        if (secondsVisible) delay = Math.min(delay, 1000 - (now % 1000) + 10);
        // A video that is loading, or has hung, is checked every few seconds.
        if (video() && music.youtube().wanted() && !music.youtube().playing()) delay = Math.min(delay, 5000);
        long next = timers.nextEnd();
        if (next > 0) delay = Math.min(delay, Math.max(10, next - now + 10));
        if (screen != Screen.RECIPE && screen != Screen.HOME && !(screen == Screen.MUSIC && music.track().playing)
                && !(screen == Screen.TIMERS && timers.anyRunning()) && !overlayVisible) {
            long idle = lastInteraction + settings.idleReturnSeconds * 1000L - now;
            delay = Math.min(delay, Math.max(50, idle + 20));
        }
        if (overlayVisible && overlayErrorAt >= 0)
            delay = Math.min(delay, Math.max(10, overlayErrorAt + 4000 - now));
        // Schedule just the two inactivity thresholds, not an additional polling loop.
        delay=Math.min(delay,DisplayCare.nextTransition(careEligible(),settings.displayCare,settings.blankNight,
                palette().id==Palette.NIGHT,displayIdle()));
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
        host.requestRedraw();
    }

    public void onMove(float x, float y) {
        if(consumeWakeTouch)return;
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
        consumeWakeTouch=false;gestureActive=false;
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
        if (screen == Screen.MUSIC && browse && video()) { browse = false; host.requestRedraw(); return true; }
        if (screen == Screen.MUSIC && (musicSetup || mixMenu)) { mixMenu=false; musicSetup=false; host.requestRedraw(); return true; }
        if (screen == Screen.NEW_TIMER) { show(Screen.TIMERS); return true; }
        if (screen == Screen.SHOPPING || screen == Screen.RECIPE) { if(screen==Screen.RECIPE) voice.stop(); show(Screen.KITCHEN); return true; }
        if (screen != Screen.HOME) { if(screen==Screen.RECIPE) voice.stop(); show(Screen.HOME); return true; }
        return false;
    }

    // ------------------------------------------------------------------ drawing

    public void draw(Painter p, float width, float height) {
        W = width;
        H = height;
        hits.clear();
        Palette c = palette();
        hitOffsetX=hitOffsetY=0;
        displayMode=DisplayCare.mode(careEligible(),settings.displayCare,settings.blankNight,c.id==Palette.NIGHT,displayIdle());
        // Opaque black; no active hit targets while hidden. Do not suspend Android or the mic.
        p.fillRect(0, 0, W, H, displayMode==DisplayCare.Mode.BLANK ? 0xff000000 : c.background);
        docked=false;
        if(displayMode==DisplayCare.Mode.BLANK){host.placePlayer(0,0,0,0);return;}
        if (timers.anyRinging()) {
            host.placePlayer(0,0,0,0);
            drawRinging(p, c);
        } else {
            boolean overlay=overlayVisible||voiceActive();
            docked=video()&&(overlay||!(screen==Screen.HOME||screen==Screen.MUSIC&&!browse));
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
            }
            if (overlay) drawPepe(p);
            W=width;
            if(docked)drawDock(p,c,!overlay);
        }
    }

    /** A single event-driven layer; underlying navigation and timers keep their state. */
    private void drawPepe(Painter p) {
        hits.clear();
        p.fillRect(0,0,W,H,0x9e12110f);
        // Anywhere closes it: hands are often wet or full in a kitchen. Nothing underneath is pressed.
        Runnable close=()->{voice.stop();overlayVisible=false;host.requestRedraw();};
        hitPlain(0,0,W,H,close);
        float cx = W/2, l = Math.max(38,cx-350), r = W-l;
        int ink=0xfff2ece0, muted=0xffc8c0af, panel=0xff292824;
        LiveSession.State st = voice.state();
        I18n t=i18n();
        int signal=st==LiveSession.State.ERROR?0xffe6a996:st==LiveSession.State.SPEAKING?0xffbfd4b8:0xffe7d5ad;
        String label=st==LiveSession.State.ERROR?voice.error():st==LiveSession.State.SPEAKING?t.speaking:st==LiveSession.State.LISTENING?(voice.followUp()?(t.spanish?"¿Algo más?":"Listening for a follow-up"):t.listening):t.connecting;
        p.fillRoundRect(l,111,r,399,32,panel);
        p.strokeRoundRect(l,111,r,399,32,1,0xff625c50);
        // Static state indicator: no animation or polling on the idle clock.
        for(int i=0;i<5;i++){
            float height=st==LiveSession.State.SPEAKING?(i==2?27:(i==1||i==3?19:10)):(i==2?18:10);
            float x=l+39+i*8;
            p.line(x,150-height/2,x,150+height/2,3,signal);
        }
        p.text("Pepe",l+91,159,29,Painter.Weight.MEDIUM,ink,Painter.LEFT,0);
        p.text(Draw.fit(p,label,21,Painter.Weight.REGULAR,0,r-l-140),l+40,197,21,Painter.Weight.REGULAR,signal,Painter.LEFT,0);
        float x=r-42;
        p.line(x-9,141,x+9,159,2,muted);p.line(x-9,159,x+9,141,2,muted);
        hit(x-32,118,x+32,182,20,close);
        String heard=voice.userText(), reply=voice.replyText();
        if(!heard.isEmpty())p.text(tail(p,"“"+heard+"”",22,r-l-80),cx,237,22,Painter.Weight.REGULAR,muted,Painter.CENTER,0);
        if(!reply.isEmpty()){
            float y=276;
            for(String line:wrapTail(p,reply,29,r-l-80,3)){
                p.text(line,cx,y,29,Painter.Weight.REGULAR,ink,Painter.CENTER,0);
                y+=36;
            }
        }else if(st==LiveSession.State.LISTENING&&heard.isEmpty()){
            p.text(t.spanish?"Dime, ¿en qué puedo ayudarte?":"What can I help with?",cx,299,30,Painter.Weight.LIGHT,ink,Painter.CENTER,0);
        }
        p.text(t.spanish?"Toca en cualquier sitio para cerrar":"Tap anywhere to close",cx,380,17,Painter.Weight.REGULAR,muted,Painter.CENTER,0);
    }

    /** Draws pressed state for a target if it is the one under the finger. */
    private void pressedBg(Painter p, Palette c, float l, float t, float r, float b, float radius) {
        if (isPressed(l, t, r, b)) p.fillRoundRect(l, t, r, b, radius, c.surface);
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
        for (NamedTimer tm : timers.sorted(now)) if (tm.state != NamedTimer.State.DONE) active.add(tm);
        boolean video = video(), below = video && !active.isEmpty();
        p.text(dateText(now), PAD + 4, below ? 96 : 108, 27, Painter.Weight.REGULAR, c.accent, Painter.LEFT, 0.02f);
        String[] tp = timeParts(now);
        float maxClockW = W * (docked ? 0.72f : 0.53f);
        if (video && !docked) maxClockW = W - 2 * PAD - 336 - (tp[1].isEmpty() ? 0 : p.measure(tp[1], 34, Painter.Weight.REGULAR, 0.02f) + 12);
        float size = Draw.shrinkToFit(p, tp[0], below ? 158 : 212, Painter.Weight.LIGHT, -0.01f, maxClockW, 100);
        float clockBaseline = below ? 232 : 296;
        p.text(tp[0], PAD - size * 0.04f, clockBaseline, size, Painter.Weight.LIGHT, c.text, Painter.LEFT, -0.01f);
        if (!tp[1].isEmpty()) {
            float cw = p.measure(tp[0], size, Painter.Weight.LIGHT, -0.01f);
            p.text(tp[1], PAD + cw + 8, clockBaseline, 34, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0.02f);
        }
        hitPlain(0, 120, W * 0.6f, 320, () -> { /* tapping the clock just wakes */ });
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
            float x = W * 0.66f, y = 150;
            int shown = Math.min(song ? 1 : 2, active.size());
            for (int i = 0; i < shown; i++) {
                NamedTimer tm = active.get(i);
                boolean paused = tm.state == NamedTimer.State.PAUSED;
                String label = paused ? tm.name + " · " + t.paused : tm.name;
                p.text(Draw.fit(p, label, 23, Painter.Weight.REGULAR, 0.02f, W - PAD - x - (active.size() > shown ? 44 : 0)), x, y, 23,
                        Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0.02f);
                Draw.tabular(p, Durations.clock(tm.remainingSeconds(now)), x - 2, y + 58, 58,
                        Painter.Weight.LIGHT, paused ? c.muted : c.text, Painter.LEFT);
                y += 104;
            }
            if (active.size() > shown) {
                // Overflow count sits on the last name line, right-aligned.
                p.text("+" + (active.size() - shown), W - PAD, y - 104, 23, Painter.Weight.MEDIUM, c.accent, Painter.RIGHT, 0.02f);
            }
            hitPlain(x - 24, 110, W, song ? 222 : 330, () -> show(Screen.TIMERS));
            if (song) drawHomeSong(p, c, x, 276, true);
        } else if (song) drawHomeSong(p, c, W * 0.63f, 150, false);
        else drawHomeWeather(p,c);
        if (song || !active.isEmpty()) drawSmallWeather(p, c);

        drawNav(p, c);
    }

    private void drawNav(Painter p, Palette c) {
        I18n t = i18n();
        String[] labels = {t.music, t.devices, t.ask, t.timers, t.kitchen};
        Icons.Icon[] icons = {Icons.Icon.MUSIC, Icons.Icon.BULB, Icons.Icon.MIC, Icons.Icon.TIMER, Icons.Icon.POT};
        Screen[] dest = {Screen.MUSIC, Screen.LIGHTS, Screen.VOICE, Screen.TIMERS, Screen.KITCHEN};
        float span = W - 2 * (PAD - 16), cell = span / labels.length;
        float iconY = 392, labelY = 446;
        for (int i = 0; i < labels.length; i++) {
            float cx = PAD - 16 + cell * (i + 0.5f);
            float l = cx - cell / 2 + 6, r = cx + cell / 2 - 6;
            pressedBg(p, c, l, 346, r, 468, 24);
            boolean mic = dest[i] == Screen.VOICE;
            int iconColor = c.text;
            if (mic) {
                p.circle(cx, iconY, 33, 1.6f, c.accent);
                Icons.draw(p, icons[i], cx, iconY, 32, 2.2f, iconColor);
            } else {
                boolean live = dest[i] == Screen.TIMERS && timers.anyRunning();
                Icons.draw(p, icons[i], cx, iconY, 34, 2.1f, live ? c.amber : iconColor);
            }
            String label = Draw.fit(p, labels[i], 20, Painter.Weight.REGULAR, 0.03f, cell - 12);
            p.text(label, cx, labelY, 20, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0.03f);
            final Screen d = dest[i];
            hitPlain(l, 346, r, 468, mic ? this::talk : () -> show(d));
        }
    }

    /** At least 200 pixels each way, as YouTube requires, with the song named underneath. */
    private void drawHomeVideo(Painter p, Palette c) {
        TrackState track = music.track();
        float r = W - PAD + 8, l = r - 312, t = 104, b = 306;
        host.placePlayer(l + hitOffsetX, t + hitOffsetY, r + hitOffsetX, b + hitOffsetY);
        p.fillRect(l, t, r, b, 0xff000000);
        String line = track.artist.isEmpty() ? track.title : track.title + "  ·  " + track.artist;
        p.text(Draw.fit(p, line, 20, Painter.Weight.REGULAR, 0, r - l), l, 332, 20, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
        hitPlain(l, 308, r, 345, () -> show(Screen.MUSIC));
    }
    private void drawTimersBelow(Painter p, Palette c, List<NamedTimer> active, long now) {
        // Room beside the video, less on narrower screens, keeping a place for "+2".
        float x = PAD + 4, room = (docked ? W : W - PAD - 304) - x - 20;
        float step = Math.min(224, (room - (active.size() > 2 ? 34 : 0)) / Math.min(2, active.size()));
        int shown = Math.min(2, active.size());
        for (int i = 0; i < shown; i++, x += step) {
            NamedTimer tm = active.get(i);
            boolean paused = tm.state == NamedTimer.State.PAUSED;
            p.text(Draw.fit(p, tm.name, 21, Painter.Weight.REGULAR, 0, step - 24), x, 276, 21, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0);
            Draw.tabular(p, Durations.clock(tm.remainingSeconds(now)), x - 2, 324, 46, Painter.Weight.LIGHT, paused ? c.muted : c.text, Painter.LEFT);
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
        if (touch) hitPlain(l, 308, r, 378, () -> show(Screen.MUSIC));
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
            hitPlain(x - 24, 224, r - 66, 332, () -> show(Screen.MUSIC));
            if (music.canToggle(track.playing)) iconButton(p, c, r - 30, y + 4, track.playing ? Icons.Icon.PAUSE : Icons.Icon.PLAY,
                    24, c.text, true, track.playing ? music::pause : music::play);
            return;
        }
        float art = 84, tx = x + art + 18, width = r - tx;
        if (!music.drawCover(p, x, y - 34, art)) {
            p.fillRoundRect(x, y - 34, x + art, y - 34 + art, 16, Colors.withAlpha(c.accent, 0.10f));
            Icons.draw(p, Icons.Icon.MUSIC, x + art / 2, y - 34 + art / 2, 32, 2, c.accent);
        }
        p.text(Draw.fit(p, track.title, 26, Painter.Weight.REGULAR, 0, width), tx, y, 26, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
        p.text(Draw.fit(p, track.artist, 21, Painter.Weight.REGULAR, 0, width), tx, y + 32, 21, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0);
        hitPlain(x - 12, 108, W, 210, () -> show(Screen.MUSIC));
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
            int shown = Math.min(open.size() > 4 ? 3 : 4, open.size());
            for (int i = 0; i < shown; i++)
                p.text(Draw.fit(p, open.get(i), 26, Painter.Weight.REGULAR, 0, w - 56), l + 28, top + 128 + i * 42, 26,
                        Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
            if (open.size() > shown) p.text("+" + (open.size() - shown) + (es ? " más" : " more"), l + 28, top + 128 + shown * 42, 22,
                    Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0);
        }
        l = r + gap; r = l + w;
        card(p, c, l, top, r, bottom, Icons.Icon.BOOK, es ? "Receta" : "Recipe", () -> show(Screen.RECIPE));
        Recipe recipe = cook.recipe();
        List<String> lines = recipeWrap(p, recipe == null ? (es ? "Envía una desde tu móvil" : "Send one from your phone") : recipe.title, 28, w - 56);
        for (int i = 0; i < Math.min(3, lines.size()); i++)
            p.text(lines.get(i), l + 28, top + 128 + i * 38, 28, Painter.Weight.LIGHT, c.text, Painter.LEFT, 0);
        if (recipe != null) p.text((es ? "Paso " : "Step ") + (cook.index() + 1) + (es ? " de " : " of ") + recipe.steps.size(),
                l + 28, bottom - 30, 22, Painter.Weight.REGULAR, c.accent, Painter.LEFT, 0);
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
        p.text(Draw.fit(p,w.shortTown(),23,Painter.Weight.REGULAR,0,r-x),x,145,23,Painter.Weight.REGULAR,c.accent,Painter.LEFT,0);
        WeatherIcons.draw(p,w.code,Integer.valueOf(0).equals(w.isDay),r-28,195,56,c.muted,c.amber);
        p.text(WeatherSnapshot.degrees(w.temperature),x,229,76,Painter.Weight.LIGHT,c.text,Painter.LEFT,-0.02f);
        p.text(Draw.fit(p,WeatherSnapshot.condition(w.code,es),24,Painter.Weight.REGULAR,0,r-x),x,263,24,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
        String sub=host.now()-w.fetchedAt>60*60_000L?(es?"Datos antiguos":"Last forecast"):(w.feels==null?"":(es?"Sensación ":"Feels like ")+WeatherSnapshot.degrees(w.feels));
        p.text(sub,x,292,19,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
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
        p.text(Draw.fit(p,rain,20,Painter.Weight.MEDIUM,0,lr-l),l,290,20,Painter.Weight.MEDIUM,c.accent,Painter.LEFT,0);
        p.line(l,306,lr,306,1,c.hairline);
        p.text(es?"PRÓXIMAS HORAS · PRECIP. %":"NEXT HOURS · PRECIP. %",l,331,17,Painter.Weight.MEDIUM,c.accent,Painter.LEFT,.04f);
        float cell=(lr-l)/6;
        if(w.hours.isEmpty())p.text(es?"Sin previsión por hora":"Hourly forecast unavailable",l,385,22,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
        for(int i=0;i<w.hours.size();i++){
            WeatherSnapshot.Hour h=w.hours.get(i);float cx=l+cell*(i+.5f);
            String time=h.time.format(DateTimeFormatter.ofPattern(host.systemUses24h()?"HH:mm":"h a",es?new Locale("es","ES"):Locale.UK)).toLowerCase(es?new Locale("es","ES"):Locale.UK);
            p.text(Draw.fit(p,time,17,Painter.Weight.REGULAR,0,cell-3),cx,359,17,Painter.Weight.REGULAR,c.muted,Painter.CENTER,0);
            WeatherIcons.draw(p,h.code,Integer.valueOf(0).equals(h.isDay),cx,382,34,c.muted,c.amber);
            p.text(WeatherSnapshot.degrees(h.temperature),cx,418,23,Painter.Weight.MEDIUM,c.text,Painter.CENTER,0);
            p.text(WeatherSnapshot.percent(h.chance),cx,441,16,Painter.Weight.REGULAR,c.accent,Painter.CENTER,0);
        }
        p.line(split,104,split,446,1,c.hairline);
        // Seven-day forecast, with comparable temperature ranges and chance of precipitation.
        float dx=split+20;float span=r-dx;
        p.text(es?"7 DÍAS":"7 DAYS",dx,110,18,Painter.Weight.MEDIUM,c.accent,Painter.LEFT,.06f);
        p.text(es?"Mín / Máx":"Low / High",r-72,110,15,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
        p.text("Prec. %",r,110,15,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
        if(w.days.isEmpty())p.text(Draw.fit(p,es?"Sin previsión diaria":"Daily forecast unavailable",22,Painter.Weight.REGULAR,0,W-dx-8),dx,163,22,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
        for(int i=0;i<w.days.size();i++){
            WeatherSnapshot.Day d=w.days.get(i);float y=151+i*42;
            boolean today=d.date.equals(Instant.ofEpochMilli(host.now()).atZone(ZoneId.of(w.zone)).toLocalDate());
            String day=today?(es?"Hoy":"Today"):d.date.format(DateTimeFormatter.ofPattern("EEE",es?new Locale("es","ES"):Locale.UK));
            p.text(day,dx,y,22,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
            WeatherIcons.draw(p,d.code,false,dx+span*.34f,y-7,31,c.muted,c.amber);
            p.text(WeatherSnapshot.degrees(d.low),dx+span*.60f,y,22,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
            p.text(WeatherSnapshot.degrees(d.high),dx+span*.78f,y,22,Painter.Weight.MEDIUM,c.text,Painter.RIGHT,0);
            p.text(WeatherSnapshot.percent(d.chance),r,y,18,Painter.Weight.REGULAR,c.accent,Painter.RIGHT,0);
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
        String label = paused ? tm.name + " · " + t.paused : tm.name;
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
        show(Screen.NEW_TIMER);
    }

    private void drawNewTimer(Painter p, Palette c) {
        I18n t = i18n();
        header(p, c, t.newTimerTitle, null, Screen.TIMERS);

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
                    sel ? c.text : c.muted, Painter.CENTER, 0.01f);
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
        int remaining = shopping.remainingCount();
        String sub = shopping.all().isEmpty() ? null : remaining + " " + t.toBuy;
        float right = header(p, c, t.shoppingTitle, sub, Screen.KITCHEN);
        float l = pillRight(p, c, right, 52, t.add, Icons.Icon.PLUS, PillStyle.OUTLINE, c.accent, () ->
                host.requestText(t.addItemTitle, t.addItemHint, "", text -> {
                    for (String part : text.split("\\s*,\\s*")) shopping.add(part, host.now());
                    host.shoppingChanged();
                    host.requestRedraw();
                }));
        if (shopping.purchasedCount() > 0) {
            pillRight(p, c, l - 12, 52, t.clearBought, null, PillStyle.QUIET, c.hairline, () -> {
                shopping.clearPurchased();
                host.shoppingChanged();
            });
        }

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
        p.text(es?"Volumen":"Volume",PAD,156,30,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
        p.text(es?"Altavoz multimedia":"Media speaker",PAD,189,20,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
        controlRow(p,c,r,168,v,()->host.volume("down",-1),()->host.volume("up",-1));
        p.line(PAD,224,r,224,1,c.hairline);
        p.text(es?"Brillo":"Brightness",PAD,285,30,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
        String mode=settings.brightnessAuto?(host.ambientBrightness()?(es?"Luz ambiental":"Ambient light"):(es?"Según la hora":"Time of day")):(es?"Manual":"Manual");
        p.text(mode,PAD,320,20,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
        controlRow(p,c,r,292,b,()->host.brightness("down",-1),()->host.brightness("up",-1));
        segmented(p,c,r,398,new String[]{es?"Automático":"Auto",es?"Manual":"Manual"},settings.brightnessAuto?0:1,
                i->host.brightness(i==0?"auto":"set",host.brightnessPercent()));
        pill(p,c,PAD,370,PAD+250,426,es?"Todos los ajustes":"All settings",Icons.Icon.SLIDERS,PillStyle.OUTLINE,c.hairline,()->show(Screen.SETTINGS));
        String error=host.controlsError();
        if(!error.isEmpty())p.text(Draw.fit(p,error,18,Painter.Weight.REGULAR,0,W-2*PAD),PAD,455,18,Painter.Weight.REGULAR,c.terracotta,Painter.LEFT,0);
    }
    private void controlRow(Painter p,Palette c,float r,float cy,int value,Runnable down,Runnable up){
        iconButton(p,c,r-272,cy,Icons.Icon.MINUS,26,c.text,true,down);
        p.text(value<0?"—":value+"%",r-145,cy+12,34,Painter.Weight.LIGHT,c.text,Painter.CENTER,0);
        iconButton(p,c,r-30,cy,Icons.Icon.PLUS,26,c.text,true,up);
    }

    // ---- settings

    private void drawSettings(Painter p, Palette c) {
        I18n t = i18n();
        header(p, c, t.settings, null, Screen.CONTROLS);
        int si = Screen.SETTINGS.ordinal();
        float top = HEADER + 4, rowH = 80;
        String[] themes = t.themeNames();
        int rows = 18;
        maxScroll[si] = Math.max(0, rows * rowH + 40 - (H - top));
        scroll[si] = Math.min(scroll[si], maxScroll[si]);
        p.save();
        p.clip(0, top, W, H);
        float y = top - scroll[si];
        float r = W - PAD;

        y = settingRow(p, c, y, rowH, top, t.clock, (cy) -> segmented(p, c, r, cy,
                new String[]{t.auto, t.h24, t.h12}, settings.clock.ordinal(), i -> {
                    settings.clock = Settings.Clock.values()[i];
                    host.settingsChanged();
                }));
        y = settingRow(p, c, y, rowH, top, t.language, (cy) -> segmented(p, c, r, cy,
                new String[]{t.auto, "English", "Español"}, settings.language.ordinal(), i -> {
                    settings.language = Settings.Language.values()[i];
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
        y = settingRow(p, c, y, rowH, top, t.geminiKey, (cy) -> {
            String status = host.geminiKeyStatus();
            boolean set = status != null && !status.isEmpty();
            float l = pillRight(p, c, r, cy, set ? t.changeKey : t.setKey, null, PillStyle.OUTLINE,
                    set ? c.hairline : c.accent, host::editGeminiKey);
            p.text(set ? status : t.notSet, l - 20, cy + 8, 22, Painter.Weight.REGULAR, c.muted, Painter.RIGHT, 0.02f);
        });
        y = settingRow(p, c, y, rowH, top, t.theme, (cy) -> segmented(p, c, r, cy,
                new String[]{t.auto, themes[0], themes[1], themes[2], themes[3]}, settings.themeOverride + 1, i -> {
                    settings.themeOverride = i - 1;
                    host.settingsChanged();
                }));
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
        y = settingRow(p, c, y, rowH, top, t.geminiModel, (cy) -> segmented(p, c, r, cy,
                Settings.ASSISTANT_MODEL_LABELS, settings.assistantModel, i -> {
                    settings.assistantModel = i;
                    host.settingsChanged();
                }));
        y = settingRow(p,c,y,rowH,top,"Pepe",cy->{
            float left=pillRight(p,c,r,cy,t.spanish?"Configurar":"Set up",null,PillStyle.OUTLINE,c.accent,host::configureWake);
            p.text(Draw.fit(p,host.wakeStatus(),21,Painter.Weight.REGULAR,0,left-PAD-160),left-20,cy+8,21,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
        });
        y = settingRow(p,c,y,rowH,top,t.spanish?"Sensibilidad":"Wake sensitivity",cy->segmented(p,c,r,cy,
                t.spanish?new String[]{"Baja","Media","Alta"}:new String[]{"Low","Balanced","High"},settings.wakeSensitivity,i->{
                    settings.wakeSensitivity=i;host.settingsChanged();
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
        y = settingRow(p,c,y,rowH,top,t.spanish?"Cuidado de pantalla":"Display care",cy->segmented(p,c,r,cy,
                t.spanish?new String[]{"No","Sí"}:new String[]{"Off","On"},settings.displayCare?1:0,i->{
                    settings.displayCare=i==1;host.settingsChanged();
                }));
        y = settingRow(p,c,y,rowH,top,t.spanish?"Pantalla nocturna":"Night screen",cy->segmented(p,c,r,cy,
                t.spanish?new String[]{"Reloj","Negra"}:new String[]{"Clock","Blank"},settings.blankNight?1:0,i->{
                    settings.blankNight=i==1;host.settingsChanged();
                }));
        p.text(t.about + (host.appVersion().isEmpty() ? "" : " · v" + host.appVersion()), PAD, y + 34, 20, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0.02f);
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
        pillRight(p,c,right,52,t.manage,null,PillStyle.OUTLINE,c.hairline,lights::configure);
        List<LightPort.Light> ls=lights.lights();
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
            Icons.draw(p, Icons.Icon.MIC, W / 2, 168, 52, 2f, c.accent);
            centred(p, t.geminiOffTitle, W / 2, 248, 30, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0.005f);
            centred(p, t.geminiOffBody, W / 2, 284, 22, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0.02f);
            float w1 = 240, w2 = 260, gap = 20, x = W / 2 - (w1 + w2 + gap) / 2;
            pill(p, c, x, 318, x + w1, 378, t.openSettings, null, PillStyle.OUTLINE, c.accent, () -> show(Screen.SETTINGS));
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
        boolean es=i18n().spanish;
        Recipe r=cook.recipe();
        header(p,c,es?"Receta":"Recipe",null,Screen.KITCHEN);
        if(r==null) {
            Icons.draw(p,Icons.Icon.BOOK,W/2,164,50,2,c.accent);
            centred(p, es?"Envía una receta desde tu móvil":"Send a recipe from your phone",W/2,242,32,Painter.Weight.LIGHT,c.text,Painter.CENTER,0);
            pill(p,c,W/2-170,282,W/2+170,354,es?"Recibir receta":"Receive recipe",null,PillStyle.OUTLINE,c.accent,host::receiveRecipe);
            return;
        }
        float ctl=(W-2*PAD)/4f;
        p.text(Draw.fit(p,r.title,27,Painter.Weight.REGULAR,0,W-2*PAD-250),PAD,117,27,Painter.Weight.REGULAR,c.muted,Painter.LEFT,0);
        pill(p,c,W-PAD-180,82,W-PAD,138,es?"Recibir":"Receive",null,PillStyle.QUIET,c.hairline,host::receiveRecipe);
        String section=ingredientsMode?(es?"Ingredientes":"Ingredients")+" · "+(es?"Raciones: ":"Serves ")+r.serves:
                (es?"Paso ":"Step ")+(cook.index()+1)+" / "+r.steps.size();
        p.text(section,PAD,158,24,Painter.Weight.MEDIUM,c.accent,Painter.LEFT,0);
        String status=voiceActive()?(voice.state()==LiveSession.State.SPEAKING?(es?"Hablando":"Speaking"):(es?"Escuchando":"Listening")):"";
        p.text(status,W-PAD,158,22,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
        float fs=ingredientsMode?27:34, lineH=ingredientsMode?38:45;
        List<String> lines=new ArrayList<>();
        if(ingredientsMode)for(String item:r.ingredients)lines.addAll(recipeWrap(p,"• "+item,fs,W-2*PAD));
        else lines.addAll(recipeWrap(p,cook.current(),fs,W-2*PAD));
        float top=174,bottom=352;
        int si=Screen.RECIPE.ordinal();
        maxScroll[si]=Math.max(0,lines.size()*lineH-(bottom-top));
        scroll[si]=Math.min(scroll[si],maxScroll[si]);
        p.save();p.clip(PAD,top,W-PAD,bottom);
        for(int i=0;i<lines.size();i++){
            float y=top+fs+i*lineH-scroll[si];
            if(y>=top&&y<bottom+fs)p.text(lines.get(i),PAD,y,fs,Painter.Weight.REGULAR,c.text,Painter.LEFT,0);
        }
        p.restore();
        if(maxScroll[si]>0)p.text(es?"Desliza para leer más":"Swipe for more",W-PAD,367,18,Painter.Weight.REGULAR,c.muted,Painter.RIGHT,0);
        String[] labels={es?"Anterior":"Previous", es?"Leer":"Read", ingredientsMode?(es?"Paso":"Step"):(es?"Ingredientes":"Ingredients"), (ingredientsMode?(es?"Continuar":"Continue"):(cook.index()==r.steps.size()-1?(es?"Terminar":"Finish"):(es?"Siguiente":"Next")))};
        Runnable[] actions={()->moveRecipe(false),()->{if(voiceActive())voice.stop();host.readRecipe(ingredientsMode?String.join(". ",r.ingredients):cook.current(),r.language);},()->{ingredientsMode=!ingredientsMode;scroll[si]=0;host.requestRedraw();},()->{if(ingredientsMode){ingredientsMode=false;scroll[si]=0;host.requestRedraw();}else if(cook.index()==r.steps.size()-1)show(Screen.HOME);else moveRecipe(true);}};
        for(int i=0;i<4;i++)pill(p,c,PAD+i*ctl+4,377,PAD+(i+1)*ctl-4,438,labels[i],null,i==3?PillStyle.FILLED:PillStyle.OUTLINE,c.accent,actions[i]);
        // Independent voice session stays on this screen.
        pill(p,c,W/2-92,14,W/2+92,76,voiceActive()?(es?"Parar voz":"Stop voice"):(es?"Hablar":"Talk"),Icons.Icon.MIC,PillStyle.OUTLINE,c.accent,()->{
            host.releaseRecipeSpeech();
            if(voiceActive())voice.stop();
            else talk();
        });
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
            default: return "";
        }
    }
    private void drawYouTube(Painter p, Palette c, YouTubeSession y) {
        I18n t = i18n(); boolean es = t.spanish;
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
    private void drawVideo(Painter p, Palette c, YouTubeSession y) {
        I18n t = i18n(); boolean es = t.spanish;
        TrackState track = music.track();
        header(p, c, t.music2, "YouTube", Screen.HOME);
        float l = 40, top = 96, r = l + 480, b = top + 270, x = r + 32, right = W - PAD + 8, w = right - x;
        host.placePlayer(l, top, r, b);
        p.fillRect(l, top, r, b, 0xff000000);
        List<String> title = recipeWrap(p, track.title, 29, w);
        float at = top + 24;
        for (int i = 0; i < Math.min(2, title.size()); i++, at += 34)
            p.text(i == 1 && title.size() > 2 ? Draw.fit(p, title.get(1) + "…", 29, Painter.Weight.REGULAR, 0, w) : title.get(i), x, at, 29, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
        p.text(Draw.fit(p, track.artist, 21, Painter.Weight.REGULAR, 0, w), x, at, 21, Painter.Weight.REGULAR, c.accent, Painter.LEFT, 0);
        if (!lyricsTrack.equals(track.title + track.artist)) { lyricsTrack = track.title + track.artist; scroll[Screen.MUSIC.ordinal()] = 0; }
        maxScroll[Screen.MUSIC.ordinal()] = 0;
        String problem = problemText(y.problem());
        float words = at + 24;
        if (!problem.isEmpty()) {
            boolean searching = y.problem() == YouTubeSession.Problem.SEARCHING;
            float after = paragraph(p, problem, x, words + 24, w, 23, 4, searching ? c.muted : c.terracotta);
            String device = searching ? "" : music.deviceProblem(es);
            if (!device.isEmpty()) paragraph(p, device, x, after + 8, w, 20, 4, c.muted);
        }
        else drawWords(p, c, track, x, words, w, b);

        boolean on = y.wanted();
        iconButton(p, c, l + 30, 420, Icons.Icon.SKIP_PREV, 23, c.text, true, music::previous);
        iconButton(p, c, l + 112, 420, on ? Icons.Icon.PAUSE : Icons.Icon.PLAY, 26, c.text, true, on ? music::pause : music::play);
        iconButton(p, c, l + 194, 420, Icons.Icon.SKIP_NEXT, 23, c.text, true, music::next);
        int volume = host.volumePercent();
        iconButton(p, c, l + 316, 420, Icons.Icon.MINUS, 22, c.muted, true, () -> music.adjustVolume(false));
        p.text(volume < 0 ? "—" : volume + "%", l + 383, 429, 23, Painter.Weight.REGULAR, c.muted, Painter.CENTER, 0);
        iconButton(p, c, l + 450, 420, Icons.Icon.PLUS, 22, c.muted, true, () -> music.adjustVolume(true));
        pill(p, c, right - 220, 390, right, 450, es ? "Buscar música" : "Find music", null, PillStyle.OUTLINE, c.accent, () -> { browse = true; scroll[Screen.MUSIC.ordinal()] = 0; host.requestRedraw(); });
    }
    private float paragraph(Painter p, String text, float x, float y, float w, float size, int most, int color) {
        List<String> lines = recipeWrap(p, text, size, w);
        for (int i = 0; i < Math.min(most, lines.size()); i++, y += size * 1.3f) p.text(lines.get(i), x, y, size, Painter.Weight.REGULAR, color, Painter.LEFT, 0);
        return y;
    }
    /** The line being sung and what follows, or the full words to scroll when only those exist. */
    private void drawWords(Painter p, Palette c, TrackState track, float x, float top, float w, float bottom) {
        boolean es = i18n().spanish;
        Lrc lrc = music.lyrics();
        p.save(); p.clip(x - 4, top - 6, x + w + 4, bottom + 4);
        if (!lrc.lines.isEmpty()) {
            int i = lrc.current(track.positionMs);
            float y = top + 24;
            String line = lrc.textAt(i);
            if (i >= 0) y = paragraph(p, line.isEmpty() ? "♪" : line, x, y, w, 27, 3, c.text) + 6;
            for (int k = Math.max(0, i + 1); k < lrc.lines.size() && y < bottom; k++)
                if (!lrc.textAt(k).isEmpty()) y = paragraph(p, lrc.textAt(k), x, y, w, 21, 2, c.muted) + 5;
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
    private void drawFindMusic(Painter p, Palette c, YouTubeSession y) {
        I18n t = i18n(); boolean es = t.spanish;
        float right = header(p, c, t.music2, "YouTube", Screen.HOME), edge = W - PAD;
        pillRight(p, c, right, 52, es ? "Buscar" : "Search", null, PillStyle.FILLED, c.accent, () -> host.requestText(es ? "Buscar en YouTube" : "Search YouTube",
                es ? "Canción o artista" : "Song or artist", "", q -> { y.search(q); host.requestRedraw(); }));
        float x = PAD;
        for (String mix : es ? MIXES_ES : MIXES_EN) {
            float w = p.measure(mix, 22, Painter.Weight.MEDIUM, 0.02f) + 44;
            if (x + w > edge + 1) break;
            pill(p, c, x, 104, x + w, 156, mix, null, PillStyle.OUTLINE, c.hairline, () -> { y.playMix(mix, false); host.requestRedraw(); });
            x += w + 12;
        }
        boolean searched = !y.resultsFor().isEmpty();
        List<YouTube.Song> songs = searched ? y.results() : y.recent();
        String problem = problemText(y.problem());
        String heading = !problem.isEmpty() ? problem : searched ? (es ? "Resultados de “" : "Results for “") + y.resultsFor() + "”" : songs.isEmpty() ? "" : es ? "Escuchado hace poco" : "Recently played";
        boolean trouble = !problem.isEmpty() && y.problem() != YouTubeSession.Problem.SEARCHING;
        p.text(Draw.fit(p, heading, 21, Painter.Weight.REGULAR, 0, edge - PAD - (searched ? 120 : 0)), PAD, 194, 21, Painter.Weight.REGULAR, trouble ? c.terracotta : c.muted, Painter.LEFT, 0);
        if (!searched && !y.alive() && y.current() != null) pillRight(p, c, edge, 189, Draw.fit(p, (es ? "Seguir con " : "Carry on with ") + y.current().title, 22, Painter.Weight.MEDIUM, 0.02f, 400),
                null, PillStyle.QUIET, c.accent, () -> { browse = false; y.play(); });
        if (searched) pill(p, c, edge - 100, 166, edge, 212, es ? "Borrar" : "Clear", null, PillStyle.QUIET, c.hairline, () -> { scroll[Screen.MUSIC.ordinal()] = 0; y.clearResults(); });
        int si = Screen.MUSIC.ordinal();
        if (songs.isEmpty()) {
            maxScroll[si] = 0;
            if (problem.isEmpty()) {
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
            float tx = PAD + 132, tw = edge - tx - 70;
            p.text(Draw.fit(p, song.title, 24, Painter.Weight.REGULAR, 0, tw), tx, ry + 33, 24, Painter.Weight.REGULAR, c.text, Painter.LEFT, 0);
            p.text(Draw.fit(p, song.artist, 19, Painter.Weight.REGULAR, 0, tw), tx, ry + 59, 19, Painter.Weight.REGULAR, c.muted, Painter.LEFT, 0);
            p.text(timeLabel(song.durationMs), edge, ry + 45, 18, Painter.Weight.REGULAR, c.muted, Painter.RIGHT, 0);
            hitPlain(PAD - 8, Math.max(top, ry), edge + 8, Math.min(H, ry + rowH - 4), () -> { y.playItem(song); browse = false; host.requestRedraw(); });
        }
        p.restore();
        drawScrollbar(p, c, si, top);
    }

    private void drawMusic(Painter p, Palette c) {
        I18n t = i18n();
        if(music.youtube()!=null){drawYouTube(p,c,music.youtube());return;}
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
                if (!music.available()) {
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
        Icons.draw(p, Icons.Icon.TIMER, W / 2, 94, 44, 2f, c.terracotta);
        centred(p, Draw.fit(p, title, size, Painter.Weight.REGULAR, 0, W - 2 * PAD), W / 2, 222, size, Painter.Weight.REGULAR, c.terracotta, Painter.CENTER, 0);
        centred(p, t.timesUp, W / 2, 272, 30, Painter.Weight.LIGHT, c.text, Painter.CENTER, 0.02f);
        float bw = 260, gap = 24, top = 316, bottom = 410;
        pill(p, c, W / 2 - gap / 2 - bw, top, W / 2 - gap / 2, bottom, t.stop, null, PillStyle.FILLED, c.terracotta, () -> {
            timers.acknowledgeAll();
            host.timersChanged();
        });
        pill(p, c, W / 2 + gap / 2, top, W / 2 + gap / 2 + bw, bottom, t.plusMinute, null, PillStyle.OUTLINE, c.muted, () -> {
            long now = host.now();
            for (NamedTimer tm : timers.ringing()) timers.extend(tm.id, 60_000L, now);
            host.timersChanged();
        });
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
