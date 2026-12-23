package org.echoreborn.preview;

import org.echoreborn.display.core.assistant.LiveSession;
import org.echoreborn.display.core.assistant.VoicePort;
import org.echoreborn.display.core.music.MusicPort;
import org.echoreborn.display.core.music.TrackState;
import org.echoreborn.display.core.music.SpotifyProtocol;
import org.echoreborn.display.core.home.LightPort;
import org.echoreborn.display.core.settings.Settings;
import org.echoreborn.display.core.shopping.ShoppingList;
import org.echoreborn.display.core.timers.TimerBook;
import org.echoreborn.display.core.ui.AppUi;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Calendar;
import org.echoreborn.display.core.weather.WeatherSnapshot;
import org.echoreborn.display.core.util.Json;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/**
 * Renders every screen through the real {@link AppUi} drawing code at the
 * Echo Show 5's 960x480, plus a phone aspect ratio, into PNGs.
 *
 * These are design previews, not emulator screenshots: fonts are the same
 * bundled Jost files, but text rasterisation differs slightly from Android.
 *
 * Usage: RenderPreviews <fontDir> <outDir>
 */
public final class RenderPreviews {

    static final class FakeHost implements AppUi.Host {
        long now;
        @Override public int volumePercent(){return 47;}
        @Override public int brightnessPercent(){return 70;}
        boolean spanish;
        WeatherSnapshot forecast;
        @Override public WeatherSnapshot weather(){return forecast;}
        FakeHost(long now) { this.now = now; }
        @Override public long now() { return now; }
        @Override public void timersChanged() { }
        @Override public void shoppingChanged() { }
        @Override public void settingsChanged() { }
        @Override public void requestText(String title, String hint, String initial, AppUi.TextCallback cb) { }
        @Override public void requestRedraw() { }
        @Override public boolean systemUses24h() { return true; }
        @Override public boolean systemSpanish() { return spanish; }
        @Override public String geminiKeyStatus() { return "••••x7Qa"; }
        @Override public void editGeminiKey() { }
    }

    /** Static voice state for previews. */
    static final class FakeVoice implements VoicePort {
        LiveSession.State state = LiveSession.State.OFF;
        String user = "", reply = "", error = "";
        boolean configured = true;
        @Override public boolean configured() { return configured; }
        @Override public LiveSession.State state() { return state; }
        @Override public String userText() { return user; }
        @Override public String replyText() { return reply; }
        @Override public String error() { return error; }
        @Override public void start() { }
        @Override public void stop() { }
        @Override public void sendText(String text) { }
    }

    static class FakeMusic implements MusicPort {
        @Override public boolean volumeAvailable(){return true;}
        String last = "";
        @Override public TrackState track(){return new TrackState("Evening Light","Demo artist","Demo album",220000,76000,true,false);}
        @Override public boolean available() { return true; }
        @Override public String appName() { return "Spotify"; }
        @Override public boolean playSong(String title, String artist) { last = artist.isEmpty() ? title : title + " — " + artist; return true; }
        @Override public void play() { }
        @Override public void pause() { }
        @Override public void next() { }
        @Override public void previous() { }
        @Override public String lastRequest() { return last; }
    }

    private final File fontDir, outDir;

    RenderPreviews(File fontDir, File outDir) {
        this.fontDir = fontDir;
        this.outDir = outDir;
    }

    static long at(int hour, int minute) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Europe/London"));
        c.set(2026, Calendar.DECEMBER, 18, hour, minute, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    void render(String name, AppUi ui, int w, int h) throws Exception {
        // Logical height is always 480; scale to the pixel size.
        float u = h / 480f;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.scale(u, u);
        ui.tick();
        ui.draw(new AwtPainter(g, fontDir), w / u, 480);
        g.dispose();
        ImageIO.write(img, "png", new File(outDir, name + ".png"));
        System.out.println("wrote " + name + ".png (" + w + "x" + h + ")");
    }

    AppUi ui(FakeHost host, boolean demo) {
        TimerBook t = new TimerBook();
        ShoppingList s = new ShoppingList();
        if (demo) AppUi.seedDemo(t, s, host.now);
        AppUi ui = new AppUi(host, t, s, new Settings());
        ui.setTimeZone(TimeZone.getTimeZone("Europe/London"));
        return ui;
    }

    static WeatherSnapshot example(long now){
        LocalDateTime time=Instant.ofEpochMilli(now).atZone(ZoneId.of("Europe/London")).toLocalDateTime();
        List<Object> ht=new ArrayList<>(),dt=new ArrayList<>();
        for(int i=1;i<=6;i++)ht.add(time.withMinute(0).withSecond(0).plusHours(i).toString());
        for(int i=0;i<7;i++)dt.add(time.toLocalDate().plusDays(i).toString());
        return WeatherSnapshot.parse(Json.o("ok",true,"location","Exampletown, UK","timezone","Europe/London",
                "current",Json.o("temperature_2m",8,"apparent_temperature",5,"wind_speed_10m",11,"weather_code",2,"is_day",1),
                "hourly",Json.o("time",ht,"temperature_2m",Json.a(8,7,6,5,5,4),"weather_code",Json.a(2,3,61,61,3,0),"precipitation_probability",Json.a(15,35,80,75,20,10),"is_day",Json.a(1,1,0,0,0,0)),
                "daily",Json.o("time",dt,"temperature_2m_min",Json.a(4,3,2,1,2,5,6),"temperature_2m_max",Json.a(9,8,7,7,8,10,11),"weather_code",Json.a(2,61,3,0,3,80,61),"precipitation_probability_max",Json.a(80,90,20,5,30,65,80)),
                "next_hour_rain_intervals",Json.a(Json.o("value",0),Json.o("value",0),Json.o("value",0),Json.o("value",0))),now);
    }
    void run() throws Exception {
        outDir.mkdirs();
        int W = 960, H = 480;

        FakeHost wh=new FakeHost(at(13,5));wh.forecast=example(wh.now);
        AppUi forecast=ui(wh,false);
        render("16-weather-example-home",forecast,W,H);
        forecast.show(AppUi.Screen.WEATHER);
        render("16-weather-example-day",forecast,W,H);
        wh.spanish=true;
        render("16-weather-example-spanish",forecast,W,H);

        AppUi library=ui(new FakeHost(at(13,5)),false);
        library.setMusic(new FakeMusic(){
            @Override public TrackState track(){return TrackState.EMPTY;}
            @Override public boolean accountConnected(){return true;}
            @Override public String playerName(){return "Kitchen display";}
            @Override public List<SpotifyProtocol.Item> recent(){
                return SpotifyProtocol.items(Json.o("items",Json.a(
                    Json.o("track",Json.o("uri","spotify:track:AAAAAAAAAAAAAAAAAAAAAA","name","Example track","artists",Json.a(Json.o("name","Demo artist")))),
                    Json.o("track",Json.o("uri","spotify:track:BBBBBBBBBBBBBBBBBBBBBB","name","Morning instrumental","artists",Json.a(Json.o("name","Demo artist")))),
                    Json.o("track",Json.o("uri","spotify:track:CCCCCCCCCCCCCCCCCCCCCC","name","Kitchen playlist song","artists",Json.a(Json.o("name","Demo artist")))))),"recent",3);
            }
        });
        library.show(AppUi.Screen.MUSIC);
        render("17-music-library-example",library,W,H);
        AppUi connect=ui(new FakeHost(at(13,5)),false);
        connect.show(AppUi.Screen.LIGHTS);
        render("17-devices-connect",connect,W,H);

        // Home while music plays, alone and with a timer; example weather and demo track.
        FakeHost ph=new FakeHost(at(13,5));ph.forecast=example(ph.now);
        AppUi playing=ui(ph,false);playing.setMusic(new FakeMusic());
        render("19-home-music-day",playing,W,H);
        playing.timers.start("Pasta",12*60_000L,ph.now-90_000L);
        render("19-home-music-and-timer-day",playing,W,H);

        AppUi kitchen=ui(new FakeHost(at(18,25)),true);
        kitchen.show(AppUi.Screen.KITCHEN);
        render("20-kitchen-evening",kitchen,W,H);
        AppUi bare=ui(new FakeHost(at(13,5)),false);
        bare.show(AppUi.Screen.KITCHEN);
        render("20-kitchen-empty-day",bare,W,H);

        AppUi controls=ui(new FakeHost(at(13,5)),false);
        controls.show(AppUi.Screen.CONTROLS);
        render("18-quick-controls",controls,W,H);

        // Home in each automatic theme, at times inside each schedule band.
        int[][] times = {{7, 42}, {13, 5}, {19, 30}, {23, 48}};
        String[] keys = {"morning", "day", "evening", "night"};
        for (int i = 0; i < 4; i++) {
            FakeHost host = new FakeHost(at(times[i][0], times[i][1]));
            render("01-home-" + keys[i], ui(host, false), W, H);
        }
        FakeHost careHost=new FakeHost(at(13,5));
        AppUi care=ui(careHost,false);
        careHost.now+=5*60_000;
        render("15-home-idle-shifted-day",care,W,H);
        FakeHost blankHost=new FakeHost(at(23,20));AppUi blank=ui(blankHost,false);
        blank.settings.blankNight=true;blankHost.now+=10*60_000;
        render("15-home-blank-night",blank,W,H);
        AppUi careSettings=ui(new FakeHost(at(13,5)),false);
        careSettings.show(AppUi.Screen.SETTINGS);
        render("15-display-settings-top",careSettings,W,H);
        careSettings.onDown(470,453);careSettings.onMove(470,370);careSettings.onMove(470,140);careSettings.onUp(470,140);
        for(int i=0;i<4;i++){render("15-display-settings-scroll",careSettings,W,H);
            careSettings.onDown(470,453);careSettings.onMove(470,370);careSettings.onMove(470,140);careSettings.onUp(470,140);}
        render("15-display-settings-bottom",careSettings,W,H);
        FakeHost host = new FakeHost(at(18, 25));
        AppUi ui = ui(host, true);
        render("02-home-evening-with-timers", ui, W, H);

        ui.show(AppUi.Screen.TIMERS);
        render("03-timers-evening", ui, W, H);
        ui.settings.themeOverride = 1;
        render("03-timers-day", ui, W, H);
        ui.settings.themeOverride = 3;
        render("03-timers-night", ui, W, H);
        ui.settings.themeOverride = -1;

        AppUi empty = ui(new FakeHost(at(13, 5)), false);
        empty.show(AppUi.Screen.TIMERS);
        render("04-timers-empty-day", empty, W, H);

        // New timer: choose Pasta, then +1.
        AppUi nt = ui(new FakeHost(at(13, 5)), false);
        nt.show(AppUi.Screen.TIMERS);
        nt.draw(new AwtPainter(new BufferedImage(1, 1, 1).createGraphics(), fontDir), W, H);
        nt.tap(W - 56 - 24 - 32 - 60, 52); // "New" pill sits left of the header clock
        if (nt.screen() != AppUi.Screen.NEW_TIMER) nt.show(AppUi.Screen.NEW_TIMER);
        nt.draw(new AwtPainter(new BufferedImage(1, 1, 1).createGraphics(), fontDir), W, H);
        nt.tap(56 + 90, 116 + 29); // first chip: Pasta
        render("05-new-timer-day", nt, W, H);

        ui.show(AppUi.Screen.SHOPPING);
        render("06-shopping-evening", ui, W, H);
        ui.settings.themeOverride = 0;
        render("06-shopping-morning", ui, W, H);
        ui.settings.themeOverride = -1;

        AppUi settingsUi = ui(new FakeHost(at(13, 5)), false);
        settingsUi.show(AppUi.Screen.SETTINGS);
        render("07-settings-day", settingsUi, W, H);

        AppUi voice = ui(new FakeHost(at(13, 5)), false);
        FakeVoice off = new FakeVoice();
        off.configured = false;
        voice.setVoice(off);
        voice.show(AppUi.Screen.VOICE);
        render("08-voice-not-set-up-day", voice, W, H);

        AppUi live = ui(new FakeHost(at(19, 30)), false);
        FakeVoice fv = new FakeVoice();
        fv.state = LiveSession.State.SPEAKING;
        fv.user = "¿Cuánto tiempo hay que cocer un huevo pasado por agua?";
        fv.reply = "Unos seis minutos en agua hirviendo, y luego pásalo un momento por agua fría. ¿Te pongo un temporizador de seis minutos?";
        live.setVoice(fv);
        live.show(AppUi.Screen.HOME);
        render("08-voice-speaking-evening", live, W, H);
        fv.state = LiveSession.State.LISTENING;
        fv.user = "";
        fv.reply = "";
        live.settings.themeOverride = 1;
        render("08-voice-listening-day", live, W, H);

        AppUi music = ui(new FakeHost(at(13, 5)), false);
        music.show(AppUi.Screen.MUSIC);
        render("09-music-no-spotify-day", music, W, H);
        music.tap(W/2,334);
        render("09-music-no-play-store-day",music,W,H);
        FakeMusic fm = new FakeMusic();
        fm.playSong("Mediterráneo", "Joan Manuel Serrat");
        AppUi music2 = ui(new FakeHost(at(19, 30)), false);
        music2.setMusic(fm);
        music2.show(AppUi.Screen.MUSIC);
        render("09-music-spotify-evening", music2, W, H);

        AppUi recipeUi=ui(new FakeHost(at(19,30)),false);
        recipeUi.importRecipe(org.echoreborn.display.core.recipe.Recipe.parse("ECHO RECIPE 1\nTitle: Lemon pasta\nLanguage: en\nServes: 3\nIngredients:\n- 250 g pasta\n- 1 lemon\n- 2 tbsp olive oil\nSteps:\n1. Bring a large pan of salted water to a boil. Add the pasta and cook until al dente.\n2. Drain the pasta and toss with lemon and olive oil."));
        render("14-cook-step-evening",recipeUi,W,H);
        recipeUi.recipeAction("ingredients");
        render("14-cook-ingredients-evening",recipeUi,W,H);
        render("14-cook-ingredients-day",recipeUi,W,H);
        AppUi lightPreview = ui(new FakeHost(at(13,5)), false);
        lightPreview.setLights(new LightPort() {
            @Override public boolean configured(){return true;}
            @Override public Boolean requested(String id){return id.equals("tp:lamp")?Boolean.TRUE:null;}
            @Override public java.util.List<Light> lights(){return java.util.Arrays.asList(
                new Light("sl:hall","Hallway","off",false,"Smart Life"),new Light("sl:kitchen","Kitchen ceiling","on",false,"Smart Life"),
                new Light("tp:lounge","Living room","on",false,"Tapo"),new Light("tp:lamp","Reading lamp","off",false,"Tapo"),
                new Light("sl:bed","Bedroom","unavailable",false,"Smart Life"),new Light("tp:tree","Christmas tree","on",true,"Tapo"),
                new Light("tp:coffee","Coffee machine","off",true,"Tapo"));}
        });
        lightPreview.show(AppUi.Screen.LIGHTS);
        render("11-devices-demo-day",lightPreview,W,H);

        // Ringing: two timers finish together, at night.
        FakeHost nightHost = new FakeHost(at(23, 10));
        AppUi ring = ui(nightHost, false);
        ring.timers.start("Pasta", 60_000, nightHost.now - 60_000);
        ring.timers.start("Garlic bread", 60_000, nightHost.now - 60_000);
        render("10-ringing-two-timers-night", ring, W, H);
        FakeHost dayRingHost = new FakeHost(at(13, 5));
        AppUi ringDay = ui(dayRingHost, false);
        ringDay.timers.start("Pasta", 60_000, dayRingHost.now - 60_000);
        render("10-ringing-day", ringDay, W, H);

        // Spanish UI.
        FakeHost esHost = new FakeHost(at(18, 25));
        esHost.spanish = true;
        AppUi es = ui(esHost, true);
        render("11-home-spanish-evening", es, W, H);
        es.show(AppUi.Screen.TIMERS);
        render("11-timers-spanish-evening", es, W, H);
        es.show(AppUi.Screen.SETTINGS);
        render("11-settings-spanish-evening", es, W, H);

        // 12-hour clock.
        AppUi h12 = ui(new FakeHost(at(19, 30)), false);
        h12.settings.clock = Settings.Clock.H12;
        render("12-home-12h-evening", h12, W, H);

        // Phone aspect ratio (e.g. 2340x1080 landscape) for testing on a phone.
        AppUi phone = ui(new FakeHost(at(18, 25)), true);
        render("13-phone-2340x1080-home", phone, 2340, 1080);
    }

    public static void main(String[] args) throws Exception {
        new RenderPreviews(new File(args[0]), new File(args[1])).run();
    }
}
