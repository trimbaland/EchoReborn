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

    static class FakeHost implements AppUi.Host {
        long now;
        @Override public int volumePercent(){return 47;}
        @Override public int brightnessPercent(){return 70;}
        boolean lit;
        @Override public boolean roomLit(){return lit;}
        boolean spanish;
        WeatherSnapshot forecast;
        AppUi.PhonePage phone;
        boolean wakeOn;
        @Override public boolean wakeOn(){return wakeOn;}
        @Override public AppUi.PhonePage phone(){return phone;}
        @Override public String appVersion(){return "0.9.3";}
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
        @Override public String voicesStatus() { return "Example · Ejemplo"; }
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

    // ---- free music. The video is YouTube's own player on the device; here a labelled stand-in marks its place.

    static final class VideoHost extends FakeHost {int linked;@Override public int linkedPhones(){return linked;}
        float[] player=new float[4];
        VideoHost(long now){super(now);}
        @Override public void placePlayer(float l,float t,float r,float b){player=new float[]{l,t,r,b};}
    }
    static final class FakeTube implements MusicPort {
        final org.echoreborn.display.core.music.YouTubeSession session;
        String plain="";boolean timed=true;
        @Override public boolean lyricsTimed(){return timed;}
        @Override public boolean canSyncLyrics(){return true;}
        FakeTube(FakeHost host,String recent){
            session=new org.echoreborn.display.core.music.YouTubeSession(new org.echoreborn.display.core.music.YouTubeSession.Player(){
                @Override public void load(String id,double at){}
                @Override public void play(){}
                @Override public void pause(){}
                @Override public void volume(int v){}
                @Override public void close(){}
            },url->{
                // One playlist with one song, for the picture of a mix that can be saved.
                java.util.Map<String,Object> song=org.echoreborn.display.core.util.Json.o("id","aaaaaaaaaaa","snippet",org.echoreborn.display.core.util.Json.o("title","Evening Light","channelTitle","Demo artist - Topic"),"contentDetails",org.echoreborn.display.core.util.Json.o("duration","PT3M41S","videoId","aaaaaaaaaaa"));
                if(url.contains("type=playlist"))song=org.echoreborn.display.core.util.Json.o("id",org.echoreborn.display.core.util.Json.o("playlistId","PLexample0009"),"snippet",org.echoreborn.display.core.util.Json.o("title","Chill house"));
                return org.echoreborn.display.core.util.Json.o("items",org.echoreborn.display.core.util.Json.a(song));
            },Runnable::run,Runnable::run,()->host.now,()->{},recent,x->{});
            session.setKeyed(true);
        }
        static org.echoreborn.display.core.music.YouTube.Song song(String id,String title,String artist,int seconds){
            return new org.echoreborn.display.core.music.YouTube.Song(id,title,artist,title,artist,seconds*1000L,true);
        }
        void playing(String title,String artist){session.playItem(song("aaaaaaaaaaa",title,artist,221));session.onState(1);session.onTime(47,221);}
        @Override public org.echoreborn.display.core.music.YouTubeSession youtube(){return session;}
        @Override public boolean available(){return session.keyed();}
        @Override public String appName(){return "YouTube";}
        @Override public boolean playSong(String t,String a){return session.playSong(t,a);}
        @Override public void play(){session.play();}
        @Override public void pause(){session.pause();}
        @Override public void next(){}
        @Override public void previous(){}
        @Override public String lastRequest(){return "";}
        @Override public TrackState track(){return session.track();}
        @Override public String plainLyrics(){return plain;}
        @Override public org.echoreborn.display.core.music.Lrc lyrics(){
            return plain.isEmpty()?org.echoreborn.display.core.music.Lrc.parse("[00:40]An earlier example line\n[00:46]This is the line being sung right now\n[00:52]The next example line follows\n[00:58]Then one more after that\n[01:04]And another short one\n[01:10]Words written for this preview"):org.echoreborn.display.core.music.Lrc.EMPTY;
        }
    }
    void video(String name,AppUi ui,VideoHost host)throws Exception{
        BufferedImage img=new BufferedImage(960,480,BufferedImage.TYPE_INT_RGB);Graphics2D g=img.createGraphics();
        ui.tick();ui.draw(new AwtPainter(g,fontDir),960,480);
        float[] v=host.player;
        if(v[2]>v[0]){
            g.setPaint(new java.awt.GradientPaint(v[0],v[1],new java.awt.Color(0x35506b),v[2],v[3],new java.awt.Color(0xb0714a)));
            g.fillRect(Math.round(v[0]),Math.round(v[1]),Math.round(v[2]-v[0]),Math.round(v[3]-v[1]));
            g.setColor(java.awt.Color.WHITE);g.drawString("YouTube video",v[0]+12,v[3]-12);
        }
        g.dispose();ImageIO.write(img,"png",new File(outDir,name+".png"));System.out.println("wrote "+name+".png");
    }
    void youTube()throws Exception{
        VideoHost h=new VideoHost(at(13,5));h.forecast=example(h.now);
        AppUi u=ui(h,false);FakeTube m=new FakeTube(h,"");u.setMusic(m);
        m.session.setKeyed(false);u.show(AppUi.Screen.MUSIC);video("21-youtube-setup-day",u,h);
        m.session.setKeyed(true);video("21-youtube-empty-day",u,h);
        String[][] songs={{"Evening Light","Demo artist"},{"Morning instrumental","Example quartet"},{"Kitchen playlist song with a rather long name that goes on","Another example artist"},{"Slow Sunday","Demo artist"}};
        for(int i=0;i<songs.length;i++){m.session.playItem(FakeTube.song("aaaaaaaaaa"+i,songs[i][0],songs[i][1],180+i*17));m.session.onState(1);}
        for(int i=0;i<3;i++)m.session.setFavourite(m.session.recent().get(i),true);
        m.session.release();u.show(AppUi.Screen.MUSIC);video("21-youtube-find-day",u,h);
        u.tap(110,130);video("21-youtube-favourites-day",u,h);u.tap(110,130);
        u.tap(300,130);video("21-youtube-playlists-empty-day",u,h);
        String[] lists={"Chill house","Acoustic Spanish","Sunday cooking"};for(int i=0;i<3;i++)m.session.savePlaylist("PLexample000"+i,lists[i],false);
        video("21-youtube-playlists-day",u,h);u.tap(960-48-26,252+76);video("21-youtube-playlists-change-day",u,h);u.tap(300,130);
        h.phone=new AppUi.PhonePage("http://192.168.1.50:40123/#7K3MQ2XA9RTB","192.168.1.50:40123","7K3M-Q2XA-9RTB","");u.showPhone("playlist");video("21-youtube-playlists-phone-day",u,h);u.showPhone("link");video("21-link-phone-day",u,h);h.linked=1;u.show(AppUi.Screen.SETTINGS);video("21-settings-linked-day",u,h);u.show(AppUi.Screen.HOME);h.phone=null;
        m.session.playMix("chill house",false);m.session.onState(1);m.session.onTime(47,221);u.show(AppUi.Screen.MUSIC);u.tick();video("21-youtube-playing-mix-day",u,h);
        m.playing("Evening Light","Demo artist");u.show(AppUi.Screen.MUSIC);u.tick();
        video("21-youtube-playing-day",u,h);
        m.timed=false;video("21-youtube-line-up-day",u,h);m.timed=true;
        u.show(AppUi.Screen.HOME);video("21-youtube-home-day",u,h);
        u.settings.clock=Settings.Clock.H12;long noon=h.now;h.now=at(22,48);u.settings.themeOverride=1;video("21-youtube-home-12h-day",u,h);h.now=noon;u.settings.themeOverride=-1;u.settings.clock=Settings.Clock.SYSTEM;
        u.timers.start("Pasta",12*60_000L,h.now-90_000L);u.timers.start("Garlic bread",20*60_000L,h.now-90_000L);
        video("21-youtube-home-timers-day",u,h);
        u.show(AppUi.Screen.MUSIC);video("21-youtube-playing-timer-day",u,h);u.show(AppUi.Screen.HOME);
        u.settings.clock=Settings.Clock.H12;video("21-youtube-home-timers-12h-day",u,h);u.settings.clock=Settings.Clock.SYSTEM;
        h.phone=new AppUi.PhonePage("http://192.168.1.50:40123/#7K3MQ2XA9RTB","192.168.1.50:40123","7K3M-Q2XA-9RTB","");u.recipes().add(tortilla());u.timers.remind("Take the chicken out",h.now+3600_000L,h.now);for(String s:new String[]{"Milk","Bananas"})u.shopping.add(s,h.now);
        for(AppUi.Screen s:new AppUi.Screen[]{AppUi.Screen.PHONE,AppUi.Screen.RECIPES,AppUi.Screen.TIMERS,AppUi.Screen.NEW_TIMER,AppUi.Screen.KITCHEN,AppUi.Screen.SHOPPING,AppUi.Screen.LIGHTS,AppUi.Screen.WEATHER,AppUi.Screen.SETTINGS,AppUi.Screen.CONTROLS}){
            u.show(s);video("22-docked-"+s.name().toLowerCase().replace('_','-'),u,h);}
        u.importRecipe(org.echoreborn.display.core.recipe.Recipe.parse("ECHO RECIPE 1\nTitle: Lemon pasta\nLanguage: en\nServes: 3\nIngredients:\n- 250 g pasta\n- 1 lemon\n- 2 tbsp olive oil\nSteps:\n1. Bring a large pan of salted water to a boil. Add the pasta and cook until al dente.\n2. Drain the pasta and toss with lemon and olive oil."));
        video("22-docked-recipe",u,h);
        u.recipeAction("ingredients");video("22-docked-ingredients",u,h);
        u.show(AppUi.Screen.HOME);FakeVoice fv=new FakeVoice();fv.state=LiveSession.State.SPEAKING;fv.user="What goes with salmon?";fv.reply="A sharp green salad with lemon, or tenderstem broccoli with garlic.";u.setVoice(fv);
        video("22-docked-pepe",u,h);
        VideoHost e=new VideoHost(at(19,30));e.spanish=true;e.forecast=example(e.now);AppUi es=ui(e,false);FakeTube em=new FakeTube(e,"");es.setMusic(em);
        em.playing("Una canción de ejemplo con un título bastante largo para probar","Artista de ejemplo");em.plain="Letra de ejemplo escrita para esta imagen\nsin tiempos, solo palabras\n\nOtra estrofa de ejemplo\ncon una frase algo más larga que ocupa dos líneas\ny una más\n\nY el final";
        es.show(AppUi.Screen.MUSIC);es.tick();video("23-youtube-playing-spanish",es,e);
        em.session.onError(-1);es.show(AppUi.Screen.MUSIC);video("23-youtube-offline-spanish",es,e);
    }

    static WeatherSnapshot example(long now){
        LocalDateTime time=Instant.ofEpochMilli(now).atZone(ZoneId.of("Europe/London")).toLocalDateTime();
        List<Object> ht=new ArrayList<>(),dt=new ArrayList<>();
        for(int i=1;i<=6;i++)ht.add(time.withMinute(0).withSecond(0).plusHours(i).toString());
        for(int i=0;i<7;i++)dt.add(time.toLocalDate().plusDays(i).toString());
        return exampleRain(now,-1);
    }
    /** Rain starting in this many quarter-hours; -1 for dry until the evening. */
    static WeatherSnapshot exampleRain(long now,int quarters){
        LocalDateTime time=Instant.ofEpochMilli(now).atZone(ZoneId.of("Europe/London")).toLocalDateTime();
        List<Object> ht=new ArrayList<>(),dt=new ArrayList<>(),qt=new ArrayList<>(),q=new ArrayList<>(),amount=new ArrayList<>(),temp=new ArrayList<>(),code=new ArrayList<>(),chance=new ArrayList<>(),day=new ArrayList<>();
        for(int i=1;i<=16;i++){ht.add(time.withMinute(0).withSecond(0).plusHours(i).toString());boolean wet=quarters<0&&i>4&&i<8;amount.add(wet?.9:0.0);temp.add(9-i/3);code.add(wet?61:i%3==0?3:2);chance.add(wet?80:15);day.add(i<3?1:0);}
        for(int i=0;i<7;i++)dt.add(time.toLocalDate().plusDays(i).toString());
        for(int i=1;i<=20;i++){qt.add(time.withMinute(0).withSecond(0).plusMinutes(15*i).toString());q.add(quarters>=0&&i>quarters&&i<quarters+5?.5:0.0);}
        return WeatherSnapshot.parse(Json.o("ok",true,"quarter_hours",Json.o("time",qt,"precipitation",q),"location","Exampletown, UK","timezone","Europe/London",
                "current",Json.o("temperature_2m",8,"apparent_temperature",5,"wind_speed_10m",11,"weather_code",2,"is_day",1),
                "hourly",Json.o("time",ht,"temperature_2m",temp,"weather_code",code,"precipitation",amount,"precipitation_probability",chance,"is_day",day),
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
        FakeHost litHost = new FakeHost(at(23, 48));
        litHost.lit = true;
        render("01-home-night-lights-on", ui(litHost, false), W, H);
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

        youTube();
        everyday();

        // Phone aspect ratio (e.g. 2340x1080 landscape) for testing on a phone.
        AppUi phone = ui(new FakeHost(at(18, 25)), true);
        render("13-phone-2340x1080-home", phone, 2340, 1080);
    }

    // ---- version 0.7: radio, phone page, recipes, reminders, list to go

    static org.echoreborn.display.core.music.Radio radio(FakeHost h,int[] opened,Object found){
        return new org.echoreborn.display.core.music.Radio(new org.echoreborn.display.core.music.Radio.Player(){
            @Override public void open(int n,String url){opened[0]=n;}
            @Override public void volume(int v){}
            @Override public void close(){}
        },u->found,Runnable::run,Runnable::run,()->h.now,()->{},"",x->{});
    }
    static org.echoreborn.display.core.recipe.Recipe tortilla(){
        return org.echoreborn.display.core.recipe.Recipe.of("Tortilla de patatas","en","4",java.util.Arrays.asList("6 large eggs","800 g waxy potatoes","1 large onion","300 ml olive oil","1 tsp fine salt","A few sprigs of flat-leaf parsley, to finish"),
            java.util.Arrays.asList("Peel the potatoes and slice them thinly. Slice the onion.","Cook both gently in the oil for 20 to 25 minutes, until soft but not brown.","Drain well, then fold through the beaten eggs and salt. Leave to stand for 10 minutes.","Cook in a little oil for 3 minutes a side."));
    }
    void everyday()throws Exception{
        for(int k=0;k<2;k++){
            boolean es=k==1;String x=es?"-es":"";FakeHost h=new FakeHost(at(es?19:13,es?30:5));h.spanish=es;h.forecast=exampleRain(h.now,2);h.wakeOn=!es;
            AppUi u=ui(h,false);int[] opened=new int[1];
            FakeTube tube=new FakeTube(h,"");tube.session.setKeyed(false);
            org.echoreborn.display.core.music.Radio r=radio(h,opened,Json.a(Json.o("name","Radio Clásica","countrycode","ES","url_resolved","http://radio.example/1")));r.setSpainFirst(es);
            u.setMusic(new org.echoreborn.display.core.music.WithRadio(tube,r,()->es));
            u.timers.remind(es?"Sacar el pollo del congelador":"Take the chicken out",h.now+(es?90:235)*60_000L,h.now);
            render("30-home-rain-reminder"+x,u,960,480);
            u.timers.start("Pasta",12*60_000L,h.now-90_000L);render("30-home-rain-timer"+x,u,960,480);
            u.timers.remind(es?"Sacar la basura":"Bins out",h.now+20*3600_000L,h.now,org.echoreborn.display.core.timers.Repeat.bit(java.time.DayOfWeek.TUESDAY),2);u.timers.start(es?"Horno":"Oven",55*60_000L,h.now);
            u.show(AppUi.Screen.TIMERS);render("31-timers-reminders"+x,u,960,480);
            u.show(AppUi.Screen.MUSIC);render("32-music-first"+x,u,960,480);
            r.play("Radio Clásica");u.show(AppUi.Screen.MUSIC);r.onPlaying(opened[0]);render("32-radio"+x,u,960,480);
            u.show(AppUi.Screen.HOME);render("32-radio-home"+x,u,960,480);
            u.importRecipe(tortilla());u.shopping.add("1 large onion",h.now);u.shopping.add("6 large eggs",h.now);render("33-recipe-ingredients"+x,u,960,480);
            u.recipeAction("next");render("33-recipe-step"+x,u,960,480);
            u.notice(es?"20 min en marcha":"20 min started",4000);render("33-recipe-notice"+x,u,960,480);h.now+=5000;
            u.show(AppUi.Screen.KITCHEN);render("33-kitchen"+x,u,960,480);
            u.show(AppUi.Screen.RECIPES);render("33-recipes"+x,u,960,480);
            h.phone=new AppUi.PhonePage("http://192.168.1.50:40123/#7K3MQ2XA9RTB","192.168.1.50:40123","7K3M-Q2XA-9RTB","");
            u.settings.homeTown="Exampletown";u.showPhone("");render("34-set-up"+x,u,960,480);u.showPhone("recipe");render("34-phone-recipe"+x,u,960,480);
            for(String s:new String[]{"Milk","Bananas","Sourdough","Jamón serrano","Washing-up liquid"})u.shopping.add(s,h.now);u.shopping.toggle(u.shopping.find("Milk").id);
            u.show(AppUi.Screen.SHOPPING);render("35-shopping"+x,u,960,480);
            u.showListCode();
            render("35-shopping-code"+x,u,960,480);
            u.show(AppUi.Screen.NEW_TIMER);u.draw(new AwtPainter(new BufferedImage(1,1,1).createGraphics(),fontDir),960,480);u.tap(760,52);render("36-remind-at"+x,u,960,480);u.tap(810,340);render("36-remind-daily"+x,u,960,480);for(int i=0;i<3;i++){u.draw(new AwtPainter(new BufferedImage(1,1,1).createGraphics(),fontDir),960,480);u.tap(810,340);}render("36-remind-weekly"+x,u,960,480);
            for(int i=0;i<4;i++){u.show(AppUi.Screen.SETTINGS);u.draw(new AwtPainter(new BufferedImage(1,1,1).createGraphics(),fontDir),960,480);u.tap(new int[][]{{470,570,660,758},{456,555,650,755}}[k][i],52);render("37-settings-"+i+x,u,960,480);}
            FakeVoice v=new FakeVoice();v.state=LiveSession.State.LISTENING;u.setVoice(v);u.show(AppUi.Screen.HOME);render("38-pepe-listening"+x,u,960,480);v.state=LiveSession.State.OFF;
            h.now+=14*60_000L;render("39-alarm"+x,u,960,480);u.timers.acknowledgeAll();for(org.echoreborn.display.core.timers.NamedTimer t:new ArrayList<>(u.timers.all()))if(!t.reminder)u.timers.cancel(t.id);
            h.now+=(es?90:235)*60_000L;render("39-alarm-reminder"+x,u,960,480);
        }
    }

    public static void main(String[] args) throws Exception {
        new RenderPreviews(new File(args[0]), new File(args[1])).run();
    }
}
