package org.echoreborn.display;

import android.app.Activity;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import org.echoreborn.display.core.theme.DeviceControls;
import org.echoreborn.display.core.util.Json;
import java.util.Map;
import android.speech.tts.TextToSpeech;
import org.echoreborn.display.core.recipe.Recipe;
import org.echoreborn.display.core.recipe.RecipeBook;
import org.echoreborn.display.core.recipe.RecipeText;
import org.echoreborn.display.core.music.YouTubeSession;
import org.echoreborn.display.core.setup.HomeDoor;
import org.echoreborn.display.core.setup.PhoneLink;
import android.content.SharedPreferences;
import java.net.InetAddress;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import org.echoreborn.display.core.home.CombinedDevices;
import org.echoreborn.display.core.home.HaProtocol;

import org.echoreborn.display.core.settings.Settings;
import org.echoreborn.display.core.shopping.ShoppingList;
import org.echoreborn.display.core.theme.Palette;
import org.echoreborn.display.core.theme.RoomLight;
import org.echoreborn.display.core.timers.NamedTimer;
import org.echoreborn.display.core.ui.AppUi;

import java.util.ArrayList;
import java.util.Locale;
import java.util.TimeZone;

public final class MainActivity extends Activity implements AppUi.Host, Store.Listener, DisplayView.FrameListener,
        VoiceController.PermissionAsker {

    private static final int REQUEST_MIC = 7, REQUEST_WAKE_MIC=8, REQUEST_COPY=9;
    private long copyAsked;
    private boolean copyOffered;
    /** The copy can end by itself on a display left alone for weeks. Also where its absence is told. */
    private final Runnable copyCheck=new Runnable(){@Override public void run(){if(!resumed)return;hearOverMusic(false);offerCopy();view.postDelayed(this,20_000);}};

    private Store store;
    private AppUi ui;
    private DisplayView view;
    private float appliedBrightness = Float.NaN;
    private SensorManager sensors;
    private Sensor lightSensor;
    private boolean sensorRegistered;
    private RoomLight room;
    private int lastAudibleStep=1;
    private String controlError="";
    private final SensorEventListener ambientListener=new SensorEventListener(){
        @Override public void onAccuracyChanged(Sensor sensor,int accuracy){}
        @Override public void onSensorChanged(SensorEvent e){
            if(e.values.length==0||!Float.isFinite(e.values[0])||e.values[0]<0)return;
            room.read(e.values[0],elapsed());
            settleRoom();
        }
    };
    /** Follows the last reading until colours and brightness have caught up, then rests until the light changes. */
    private final Runnable settle=this::settleRoom;
    private void settleRoom(){
        long again=room.settle(elapsed());
        if(room.proven()&&!store.lightSeen())store.setLightSeen();
        view.removeCallbacks(settle);
        if(again>=0)view.postDelayed(settle,again);
        if(room.lit()!=shownLit||Math.abs(shownPercent-brightnessPercent())>=3||Float.isNaN(appliedBrightness))requestRedraw();
    }
    private boolean shownLit;
    private int shownPercent;
    private int appliedBackground;
    private boolean wasRinging;

    private AlertDialog dialog;
    private VoiceController voice;
    private WakeController wake;
    private WeatherController weather;
    private FrameLayout root;
    private YouTubeMusic youtube;
    /** Only created when chosen in Settings; otherwise it costs nothing. */
    private SpotifyMusic music;
    private boolean resumed;
    private HomeAssistantLights lights;
    private SmartLifeController smartLife;
    private TapoController tapo;
    private CombinedDevices devices;
    private TextToSpeech recipeSpeech;
    private boolean recipeSpeechReady;
    private int recipeSpeechGeneration;
    private String pendingRecipeText, pendingRecipeLanguage;
    private RadioPlayer radio;
    private org.echoreborn.display.core.weather.LocalInfo localInfo;
    private PhoneLink link;
    private LinkedPhones phones;
    private AppUi.PhonePage phonePage;
    private boolean greeted;
    private SoundShaper sound;
    private SharedPreferences recipePrefs;

    private final BroadcastReceiver clockChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            ui.setTimeZone(TimeZone.getDefault());
            requestRedraw();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);

        store = Store.get(this);
        room=new RoomLight(store.lightSeen());
        sensors=(SensorManager)getSystemService(SENSOR_SERVICE);
        lightSensor=sensors==null?null:sensors.getDefaultSensor(Sensor.TYPE_LIGHT);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        ui = new AppUi(this, store.timers, store.shopping, store.settings);
        recipePrefs=getSharedPreferences("cook_recipe",MODE_PRIVATE);
        try{ui.restoreRecipe(Recipe.parse(recipePrefs.getString("recipe","")),recipePrefs.getInt("step",0));}
        catch(IllegalArgumentException ignored){}
        ui.restoreRecipes(RecipeBook.decode(recipePrefs.getString("book","")));
        phones=new LinkedPhones(this,this::shared);
        view = new DisplayView(this);
        view.bind(ui, this);
        root = new FrameLayout(this);
        root.addView(view, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        radio=new RadioPlayer(this,store.radioStations(),store::saveRadioStations,this::requestRedraw);
        sound=new SoundShaper(this,this::volumePercent,this::requestRedraw);
        sound.choose(store.settings.sound);
        applyMusicSource();
        lights = new HomeAssistantLights(this, this::requestRedraw, this::configureLights);
        smartLife=new SmartLifeController(this,this::requestRedraw,this::setupSmartLife);
        tapo=new TapoController(this,this::requestRedraw);
        // Every connected app feeds one list; none replaces another.
        devices=new CombinedDevices(this::manageDevices,android.os.SystemClock::elapsedRealtime).add("sl",smartLife).add("tp",tapo).add("ha",lights);
        ui.setLights(devices);
        localInfo=new org.echoreborn.display.core.weather.LocalInfo(store.homePreset);
        weather=new WeatherController(localInfo,this::requestRedraw);
        voice = new VoiceController(this, store, ui, this, this::requestRedraw,localInfo);
        ui.setVoice(voice);
        store.migrateWake();
        Microphone.choose(store.settings.microphone);
        wake=new WakeController(this,()->{ui.wakeWord();voice.refreshWake();},this::requestRedraw);
        voice.attachWake(wake);
        setContentView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // After Android has ended the app, the old intent comes back; acting on it again would repeat an old share.
        if(savedInstanceState!=null)return;
        handleDebugExtras(getIntent());
        greet();
        if(music==null||!music.account.callback(getIntent().getData()))handleRecipeShare(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDebugExtras(intent);
        if(music==null||!music.account.callback(intent.getData()))handleRecipeShare(intent);
    }

    @Override protected void onStart(){super.onStart();Recovery.visible=true;phones.open(true);}
    @Override protected void onStop(){Recovery.visible=false;closePhone();phones.open(false);super.onStop();}
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(level==TRIM_MEMORY_UI_HIDDEN)return; // only means another app came to the front
        if(youtube!=null)youtube.trim();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
        store.addListener(this);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_LOCALE_CHANGED);
        registerReceiver(clockChanges, f);
        ui.setTimeZone(TimeZone.getDefault());
        ui.displayActivity();
        ui.onCancel();
        appliedBrightness=Float.NaN;
        syncAmbientSensor();
        // Catch anything that finished while we were away, then re-sync alarms.
        store.completeDueAndSync();
        resumed=true;
        sound.start();
        radio.radio().hold("background",false);
        if(youtube!=null)youtube.start();
        if(music!=null)music.start();
        view.setActive(true);
        voice.foreground(true);
        view.removeCallbacks(copyCheck);view.postDelayed(copyCheck,500);
        weather.foreground(true,store.settings.homeTown);
    }

    @Override
    protected void onPause() {
        stopAmbientSensor();
        // Never leave the microphone streaming when the display is not in front.
        voice.foreground(false);
        weather.foreground(false,store.settings.homeTown);
        releaseRecipeSpeech();
        resumed=false;
        SpeakerCopy.foreground(false);
        sound.stop();
        radio.radio().hold("background",true);
        if(youtube!=null)youtube.stop();
        if(music!=null)music.stop();
        view.setActive(false);
        store.removeListener(this);
        unregisterReceiver(clockChanges);
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        super.onPause();
    }

    @Override protected void onDestroy() {
        releaseRecipeSpeech();
        if(youtube!=null)youtube.destroy();
        if(music!=null)music.destroy();
        radio.destroy();
        lights.close();
        smartLife.close();
        tapo.close();
        wake.close();
        weather.close();
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemUi() {
        // Immersive sticky; the WindowInsetsController API needs API 30+.
        view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN);
    }

    @Override
    public void onBackPressed() {
        if (youtube != null && youtube.exitFullscreen()) return;
        // Leaves the app without tearing it down; as the home screen, back simply does nothing.
        if (!ui.onBack()) moveTaskToBack(true);
    }

    // ------------------------------------------------------------ brightness

    /** Night theme dims the actual backlight, not just the colours. */
    @Override
    public void onFrameDrawn() {
        Palette p = ui.palette();
        org.echoreborn.display.core.theme.DisplayCare.Mode mode=ui.displayMode();
        boolean ringing=store.timers.anyRinging();
        if(ringing&&!wasRinging)view.post(this::clearTheWayForAlarm);
        wasRinging=ringing;
        view.post(()->refreshOvernight(false));
        shownLit=room.lit();shownPercent=brightnessPercent();
        float target=DeviceControls.effective(mode,shownPercent,ringing,p.id==Palette.NIGHT,shownLit);
        if (target != appliedBrightness) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = target;
            getWindow().setAttributes(lp);
            appliedBrightness = target;
        }
        int background=mode==org.echoreborn.display.core.theme.DisplayCare.Mode.BLANK?0xff000000:p.background;
        if(appliedBackground!=background){
            getWindow().getDecorView().setBackgroundColor(background);appliedBackground=background;
        }
    }

    /**
     * Once a night, when nobody could notice, the app starts afresh. A display
     * that runs for months otherwise keeps every scrap of memory it ever needed,
     * the browser engine behind the video above all.
     */
    private void refreshOvernight(boolean now){
        if(!now){
            if(android.os.SystemClock.elapsedRealtime()-android.os.Process.getStartElapsedRealtime()<12*3600_000L)return;
            if(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)!=4)return;
        }
        boolean busy=!resumed||ui.screen()!=AppUi.Screen.HOME||timersNeedUs()||voice.state()!=org.echoreborn.display.core.assistant.LiveSession.State.OFF
            ||wake.enrolling()||open.stream().anyMatch(AlertDialog::isShowing)||link!=null||radio.radio().on()||(youtube!=null&&youtube.youtube().alive())
            ||(music!=null&&music.track().playing)||ui.sinceTouched()<10*60_000L&&!now;
        if(!busy)Recovery.restart(this);
    }

    /** Android wakes the app for a reminder, so only one that is nearly due needs it to stay as it is. */
    private boolean timersNeedUs(){
        for(NamedTimer t:store.timers.all())if(!t.reminder||t.state!=NamedTimer.State.RUNNING||t.endAtMs-now()<10*60_000L)return true;
        return false;
    }
    private void stopAmbientSensor(){
        if(sensorRegistered){sensors.unregisterListener(ambientListener);sensorRegistered=false;}
        view.removeCallbacks(settle);
        room.pause();
    }
    private void syncAmbientSensor(){
        if(lightSensor!=null&&!sensorRegistered){
            try{sensorRegistered=sensors.registerListener(ambientListener,lightSensor,1_000_000);}
            catch(RuntimeException ignored){sensorRegistered=false;}
        }
        if(!sensorRegistered)room.unavailable();
    }
    @Override public int brightnessPercent(){
        return store.settings.brightnessAuto?DeviceControls.adaptive(ui.palette().id,store.settings.nightBrightness,room.lit(),room.lux()):store.settings.manualBrightness;
    }
    @Override public boolean ambientBrightness(){return sensorRegistered&&Float.isFinite(room.lux());}
    @Override public boolean roomLit(){return room.lit();}
    private AudioManager audio(){return (AudioManager)getSystemService(AUDIO_SERVICE);}
    @Override public boolean soundFailed(){return sound!=null&&sound.failed();}
    @Override public int volumePercent(){
        try{AudioManager a=audio();return DeviceControls.percent(a.getStreamVolume(AudioManager.STREAM_MUSIC),a.getStreamMaxVolume(AudioManager.STREAM_MUSIC));}
        catch(RuntimeException e){return -1;}
    }
    @Override public int musicRoom(){
        if(!store.wakeEnabled()||voice==null||!voice.configured()||android.os.Build.VERSION.SDK_INT<28)return 100;
        try{
            AudioManager a=audio();int s=AudioManager.STREAM_MUSIC,now=a.getStreamVolume(s),room=DeviceControls.roomStep(a.getStreamMaxVolume(s));
            if(now<=room)return 100;
            int speaker=android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
            return DeviceControls.roomLevel(a.getStreamVolumeDb(s,room,speaker),a.getStreamVolumeDb(s,now,speaker));
        }catch(RuntimeException e){return 100;}
    }
    /** The buttons on top change the volume without the app being told; what the music plays at follows. */
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e){
        int k=e.getKeyCode();
        if((k==android.view.KeyEvent.KEYCODE_VOLUME_UP||k==android.view.KeyEvent.KEYCODE_VOLUME_DOWN)&&view!=null)view.postDelayed(this::requestRedraw,150);
        return super.dispatchKeyEvent(e);
    }
    @Override public Map<String,Object> volume(String action,int percent){
        try{
            AudioManager a=audio();int stream=AudioManager.STREAM_MUSIC,max=a.getStreamMaxVolume(stream),current=a.getStreamVolume(stream);
            if(max<=0||a.isVolumeFixed())return controlsError("Media volume is fixed on this device.");
            if(current>0)lastAudibleStep=current;
            if(!action.equals("get")){
                int wanted=DeviceControls.volumeStep(current,max,action,percent,lastAudibleStep);
                a.setStreamVolume(stream,wanted,0);
                current=a.getStreamVolume(stream);
                if(current!=wanted)return controlsError("Device did not accept the requested volume.");
            }
            controlError="";requestRedraw();
            return Json.o("ok",true,"percent",DeviceControls.percent(current,max),"stream","media");
        }catch(RuntimeException e){return controlsError("Media volume unavailable on this device.");}
    }
    private Map<String,Object> controlsError(String message){
        controlError=message;requestRedraw();return Json.o("ok",false,"error",message);
    }
    @Override public String controlsError(){return controlError;}
    @Override public Map<String,Object> brightness(String action,int percent){
        if(!action.equals("get")){
            if(action.equals("auto")){store.settings.brightnessAuto=true;}
            else {
                store.settings.manualBrightness=DeviceControls.brightnessTarget(brightnessPercent(),action,percent);
                store.settings.brightnessAuto=false;
            }
            store.saveSettings();syncAmbientSensor();appliedBrightness=Float.NaN;
            ui.displayActivity();requestRedraw();
        }
        controlError="";
        return Json.o("ok",true,"requested_percent",brightnessPercent(),"mode",store.settings.brightnessAuto?(ambientBrightness()?"ambient light":"time of day"):"manual",
            "note","Window backlight request; hardware response may vary.");
    }

    // ------------------------------------------------------------ AppUi.Host

    @Override public long now() { store.checkClock(); return System.currentTimeMillis(); }
    @Override public long elapsed() { return android.os.SystemClock.elapsedRealtime(); }

    @Override public void timersChanged() { store.saveTimers();voice.refreshWake(); }

    @Override public void shoppingChanged() { store.saveShopping(); }

    @Override public void settingsChanged() {
        store.saveSettings();
        sound.choose(store.settings.sound);
        if(Microphone.choose(store.settings.microphone)&&wake!=null&&!wake.enrolling())wake.pauseThen(voice::refreshWake);
        hearOverMusic(false);
        applyMusicSource();
        if(weather!=null)weather.setTown(store.settings.homeTown);
        voice.refreshWake();
        appliedBrightness = Float.NaN;
    }

    @Override public void requestRedraw() { view.invalidate(); }
    @Override public org.echoreborn.display.core.weather.WeatherSnapshot weather(){return weather==null?null:weather.snapshot();}
    @Override public String weatherStatus(){return weather==null?"":weather.status();}
    @Override public void refreshWeather(boolean force){if(weather!=null){weather.setTown(store.settings.homeTown);if(force)weather.refresh(true);else weather.look();}}

    @Override public boolean systemUses24h() { return android.text.format.DateFormat.is24HourFormat(this); }

    @Override public boolean systemSpanish() { return "es".equals(Locale.getDefault().getLanguage()); }

    @Override
    public void requestText(String title, String hint, String initial, AppUi.TextCallback cb) {
        showTextDialog(title, hint, initial, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, cb);
    }

    /** One source at a time, so the other uses no memory. */
    private void applyMusicSource(){
        boolean spotify=store.settings.musicSource==1;
        if(spotify&&music==null){
            if(youtube!=null){youtube.destroy();youtube=null;}
            music=new SpotifyMusic(this,this::requestRedraw,this::configureSpotify,this::chooseSpotifyPlayer);
            ui.setMusic(new org.echoreborn.display.core.music.WithRadio(music,radio.radio(),()->ui.i18n().spanish));if(resumed)music.start();
        }else if(!spotify&&youtube==null){
            if(music!=null){music.destroy();music=null;}
            youtube=new YouTubeMusic(this,root,store,this::requestRedraw);
            ui.setMusic(new org.echoreborn.display.core.music.WithRadio(youtube,radio.radio(),()->ui.i18n().spanish));if(resumed)youtube.start();
        }
    }
    @Override public void placePlayer(float l,float t,float r,float b){
        if(youtube==null)return;
        float u=view.getHeight()/480f;
        youtube.place(Math.round(l*u),Math.round(t*u),Math.round((r-l)*u),Math.round((b-t)*u));
    }
    @Override public void setupYouTube(){
        boolean es=ui.i18n().spanish,set=!store.youTubeKey().isEmpty();
        AlertDialog.Builder d=dialogs().setTitle(es?"Música gratis con YouTube":"Free music from YouTube")
            .setMessage(es?"Para buscar canciones hace falta una clave gratuita de Google (100 búsquedas al día, sin tarjeta).\n\nEn el móvil o el ordenador, abre console.cloud.google.com:\n1. Biblioteca → YouTube Data API v3 → Habilitar\n2. Credenciales → Crear credenciales → Clave de API\n3. Limítala a YouTube Data API v3\n\nDespués envíala aquí."
                :"Finding songs needs a free Google key (100 searches a day, no card).\n\nOn your phone or computer, open console.cloud.google.com:\n1. Library → YouTube Data API v3 → Enable\n2. Credentials → Create credentials → API key\n3. Restrict it to YouTube Data API v3\n\nThen send it here.")
            .setPositiveButton(es?"Enviar desde el móvil":"Send from phone",(x,w)->ui.showPhone("youtube"))
            .setNeutralButton(es?"Escribirla aquí":"Type it here",(x,w)->showTextDialog(es?"Clave de YouTube":"YouTube key","AIza…","",
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,this::tryYouTubeKey));
        if(set)d.setNegativeButton(es?"Quitar la clave":"Remove key",(x,w)->{store.setYouTubeKey("");if(youtube!=null)youtube.keyChanged();requestRedraw();});
        else d.setNegativeButton(es?"Cancelar":"Cancel",null);
        d.show();
    }
    @Override public void testVideo(){
        if(youtube==null)return;
        ui.show(AppUi.Screen.MUSIC);youtube.test(ui.i18n().spanish);requestRedraw();
    }
    /** Read while a video plays, this says whether the Echo has room for it. */
    private String memory(){
        android.app.ActivityManager.MemoryInfo m=new android.app.ActivityManager.MemoryInfo();
        try{((android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(m);}catch(RuntimeException e){return "unknown";}
        return m.availMem/1048576+" MB free of "+m.totalMem/1048576+" MB"+(m.lowMemory?" (running low)":"");
    }
    private void tryYouTubeKey(String text){
        boolean es=ui.i18n().spanish;String key=text.trim();
        if(youtube==null)return;
        if(!org.echoreborn.display.core.music.YouTube.plausibleKey(key)){dialogs().setMessage(es?"No parece una clave. Cópiala entera.":"That does not look like a key. Copy the whole key.").setPositiveButton("OK",null).show();return;}
        android.widget.Toast.makeText(this,es?"Comprobando la clave…":"Checking the key…",android.widget.Toast.LENGTH_SHORT).show();
        youtube.checkKey(key,problem->{
            if(isFinishing()||isDestroyed()||youtube==null)return;
            if(problem.isEmpty()){store.setYouTubeKey(key);youtube.keyChanged();requestRedraw();return;}
            dialogs().setTitle("YouTube").setMessage(youTubeProblem(problem,es)).setPositiveButton("OK",null).show();
        });
    }
    private static String youTubeProblem(String problem,boolean es){
        return problem.equals("offline")?(es?"No hay conexión con Google. Inténtalo otra vez.":"Could not reach Google. Try again.")
                :problem.contains("accessNotConfigured")||problem.contains("SERVICE_DISABLED")?(es?"La clave es válida, pero falta habilitar YouTube Data API v3 en ese proyecto. Tarda unos minutos en activarse.":"The key is real, but YouTube Data API v3 is not enabled for its project yet. It can take a few minutes after enabling.")
                :problem.contains("BLOCKED")?(es?"La clave está limitada a otro servicio. Permite YouTube Data API v3 en sus restricciones.":"The key is limited to something else. Allow YouTube Data API v3 in its restrictions.")
                :(es?"Google no aceptó la clave.":"Google did not accept the key.")+"\n\n"+problem;
    }

    private void configureSpotify(){
        boolean es=ui.i18n().spanish;
        if(music.account.connected()){
            dialogs().setTitle("Spotify")
                .setItems(new String[]{es?"Elegir reproductor":"Choose player",es?"Actualizar biblioteca":"Refresh library",es?"Desconectar cuenta":"Disconnect account"},
                    (d,which)->{if(which==0)chooseSpotifyPlayer();else if(which==1)music.account.loadLibrary(true);else music.account.disconnect();}).show();
            return;
        }
        dialogs().setTitle(es?"Conectar Spotify":"Connect Spotify")
            .setMessage(es?"Necesitas Premium y un Client ID de Spotify Developer. Añade esta URI de redirección:\n"+org.echoreborn.display.core.music.SpotifyProtocol.REDIRECT:
                "One-time setup: use a Spotify Premium developer account, create a Web API app, register this redirect URI, then enter its Client ID. No password or client secret needed.\n"+org.echoreborn.display.core.music.SpotifyProtocol.REDIRECT)
            .setPositiveButton(es?"Introducir ID":"Enter Client ID",(d,w)->showTextDialog("Spotify Client ID","32-character Client ID",music.account.clientId(),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,music.account::authorize))
            .setNegativeButton(es?"Cancelar":"Cancel",null).show();
    }
    private void chooseSpotifyPlayer(){
        music.account.findDevices(error->{
            if(isFinishing()||isDestroyed())return;
            if(!error.isEmpty()){dialogs().setMessage(error).setPositiveButton("OK",null).show();return;}
            java.util.List<org.echoreborn.display.core.music.SpotifyProtocol.Device> players=music.account.devices();
            String[] labels=new String[players.size()];
            for(int i=0;i<labels.length;i++)labels[i]=players.get(i).name+" · "+players.get(i).type;
            dialogs().setTitle("Select this Echo's Spotify player").setItems(labels,(d,i)->music.account.selectDevice(players.get(i))).setNegativeButton("Cancel",null).show();
        });
    }
    private boolean installed(String packageName){
        try{return getPackageManager().getApplicationInfo(packageName,0).enabled;}
        catch(android.content.pm.PackageManager.NameNotFoundException e){return false;}
    }
    @Override public String appVersion(){
        try{return getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
        catch(android.content.pm.PackageManager.NameNotFoundException e){return "";}
    }
    private void checkHomeCompatibility(){
        boolean services=installed("com.google.android.gms"),store=installed("com.android.vending"),home=installed("com.google.android.apps.chromecast.app");
        boolean browser=new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://accounts.google.com/")).resolveActivity(getPackageManager())!=null;
        String msg="Android "+android.os.Build.VERSION.RELEASE+" (API "+android.os.Build.VERSION.SDK_INT+")\nGoogle Play services: "+(services?"installed":"not detected")+"\nGoogle Play Store: "+(store?"installed":"not detected")+"\nGoogle Home: "+(home?"installed":"not detected")+"\nBrowser: "+(browser?"available":"not detected")+"\nSpotify: "+(installed(SpotifyMusic.PACKAGE)?"installed":"not detected")+"\nVideo engine: "+YouTubePlayerView.engine(this)+(YouTubePlayerView.engineOld(this)?" (old: YouTube may not work properly)":"")+"\nMemory: "+memory()+"\nEcho Reborn "+appVersion()+"\nLast problem: "+(Recovery.last(this).isEmpty()?"none":Recovery.last(this))+"\n\n"+(services?"Google services are present; Google Home authorization and supported lights must still be tested.":"Direct Google Home SDK needs working Google Play services. Simply installing the Google Home APK is not enough.");
        dialogs().setTitle("Echo compatibility").setMessage(msg).setPositiveButton("OK",null)
            .setNeutralButton(ui.i18n().spanish?"Vídeo de prueba":"Test video",(d,w)->testVideo()).show();
    }

    @Override public String geminiKeyStatus() { return store.geminiKeyHint(); }

    @Override
    public void editGeminiKey() {
        boolean es = ui.i18n().spanish;
        showTextDialog(es ? "Clave de la API de Gemini" : "Gemini API key",
                es ? "Pega la clave de Google AI Studio" : "Paste your Google AI Studio key", "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                text -> {
                    voice.stop();
                    store.setGeminiKey(text);
                    voice.refreshWake();
                });
    }

    @Override public String wakeStatus() {
        String status=!store.wakeEnabled()&&!wake.enrolling()?"Off":wake.status();
        if(status.equals("Ready")&&copyMissing())return ui.i18n().spanish?"Listo · con música oye peor":"Ready · poor over music";
        if(!ui.i18n().spanish)return status;
        switch(status){case "Ready":return "Listo";case "Off":return "Desactivado";case "Unavailable":return "No disponible";case "Paused":return "Pausado";default:return "Iniciando…";}
    }

    @Override public void configureWake(){
        boolean es=ui.i18n().spanish;
        dialogs().setTitle("Pepe")
            .setItems(new String[]{es?"Probar micrófono y Pepe":"Test microphone and Pepe",
                store.wakeEnabled()?(es?"Desactivar":"Turn off"):(es?"Activar":"Enable"),
                (es?"Entrada del micrófono: ":"Microphone input: ")+microphones(es)[store.settings.microphone],es?"Medir qué oye con música":"Measure hearing over music",
                (es?"Quitar la música de lo que oye: ":"Take music out of what he hears: ")+copyState(es)},(d,i)->{
                if(i==0)testWake();
                else if(i==2)chooseMicrophone();
                else if(i==3)measureHearing();
                else if(i==4)toggleCopy();
                else if(store.wakeEnabled()){store.setWakeEnabled(false);voice.refreshWake();requestRedraw();}
                else enablePepe();
            }).setNegativeButton(es?"Cerrar":"Close",null).show();
    }
    private static String[] microphones(boolean es){return es?new String[]{"Normal","Sencilla","Llamada"}:new String[]{"Standard","Plain","Call"};}
    /** Numbers for working out how to hear the wake word over music on this device; see docs/DAY-ONE-ACCEPTANCE.md, X. */
    private void measureHearing(){
        boolean es=ui.i18n().spanish;
        if(!voice.canEnrolWake()||checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return;
        boolean playing=youtube!=null&&youtube.track().playing||music!=null&&music.track().playing||radio.radio().playing();
        if(!playing){dialogs().setMessage(es?"Pon primero una canción, al volumen de siempre.":"Play a song first, as loud as you usually have it.").setPositiveButton("OK",null).show();return;}
        AlertDialog wait=dialogs().setMessage(es?"Escuchando la música unos 30 segundos. No habléis, por favor.":"Listening to the music for about 30 seconds. Please don't talk.").setCancelable(false).show();
        wake.pauseThen(()->{
            Thread t=new Thread(()->{
                String numbers="volume "+volumePercent()+"%, sound "+store.settings.sound+"\n"+Microphone.check();
                android.util.Log.i("EchoRebornMic","check done, "+numbers.substring(0,numbers.indexOf('\n')));
                view.post(()->{
                    voice.refreshWake();
                    if(isFinishing()||isDestroyed())return;
                    wait.dismiss();dialogs().setTitle(es?"Qué oye Pepe":"What Pepe hears").setMessage(numbers).setPositiveButton("OK",null).show();
                });
            },"hearing-check");
            t.setDaemon(true);t.start();
        });
    }
    /** Only for when music sounds wrong or Pepe is deaf; see core.audio.MicRoute. */
    private void chooseMicrophone(){
        boolean es=ui.i18n().spanish;
        dialogs().setTitle(es?"Entrada del micrófono":"Microphone input")
            .setSingleChoiceItems(microphones(es),store.settings.microphone,(d,i)->{store.settings.microphone=i;settingsChanged();d.dismiss();})
            .setNegativeButton(es?"Cerrar":"Close",null).show();
    }
    @Override public String voicesStatus(){
        boolean es=ui.i18n().spanish;
        if(!store.settings.regionalVoices())return es?"Solo con 4 Live":"Only with 4 Live";
        if(voice.voiceRefused())return es?"Gemini no las aceptó":"Gemini did not accept them";
        String en=store.voiceName(false),sp=store.voiceName(true);
        return en.isEmpty()&&sp.isEmpty()?(es?"Voz general":"General voice"):(en.isEmpty()?"–":en)+" · "+(sp.isEmpty()?"–":sp);
    }
    @Override public void chooseVoice(){
        boolean es=ui.i18n().spanish;
        if(store.geminiKey().isEmpty()){editGeminiKey();return;}
        dialogs().setTitle(es?"Voces de Pepe":"Pepe's voices")
            .setItems(new String[]{es?"Inglés británico":"British English",es?"Español de España":"Spanish from Spain"},(d,i)->pickVoice(i==1))
            .setNegativeButton(es?"Cerrar":"Close",null).show();
    }
    private void pickVoice(boolean spanish){
        boolean es=ui.i18n().spanish;
        AlertDialog wait=dialogs().setMessage(es?"Buscando voces…":"Looking for voices…").setNegativeButton(es?"Cancelar":"Cancel",null).show();
        voice.listVoices((language,found)->{
            if(language!=spanish||!wait.isShowing()||isFinishing()||isDestroyed())return;
            wait.dismiss();
            if(found==null||found.isEmpty()){
                dialogs().setMessage(found==null?(es?"Google no responde ahora mismo. Inténtalo más tarde.":"Google isn't answering right now. Try again later.")
                    :(es?"Google no ofrece voces así con esta clave.":"Google offers no such voices with this key.")).setPositiveButton("OK",null).show();
                return;
            }
            String[] names=new String[found.size()];int now=-1;
            for(int i=0;i<names.length;i++){names[i]=found.get(i).name+(found.get(i).about.isEmpty()?"":" · "+found.get(i).about);if(found.get(i).id.equals(store.voice(spanish)))now=i;}
            dialogs().setTitle(es?"Elige y pregúntale algo a Pepe":"Choose, then ask Pepe something")
                .setSingleChoiceItems(names,now,(d,i)->{voice.useVoice(spanish,found.get(i));d.dismiss();})
                .setNegativeButton(es?"Cerrar":"Close",null).show();
        });
    }
    /** Starts copying the display's own sound for the wake word. Android asks each time it starts, unless allowed once over adb; only {@code ask} may bring that question up. */
    private void hearOverMusic(boolean ask){
        if(!resumed||isFinishing()||!SpeakerCopy.possible())return;
        boolean on=store.settings.cancelMusic&&store.wakeEnabled()&&checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED;
        if(!on){SpeakerCopy.stop(this);return;}
        SpeakerCopy.foreground(true);
        long now=android.os.SystemClock.elapsedRealtime();
        if(SpeakerCopy.running()||!ask&&(!SpeakerCopy.granted(this)||copyAsked!=0&&now-copyAsked<10*60_000))return;
        copyAsked=now;
        try{startActivityForResult(SpeakerCopy.question(this),REQUEST_COPY);}
        catch(RuntimeException e){SpeakerCopy.failed(e);}
    }
    private boolean copyMissing(){return SpeakerCopy.possible()&&store.settings.cancelMusic&&store.wakeEnabled()&&!SpeakerCopy.running();}
    /** Once each time the app starts, when a song is on and Pepe is listening without the music taken out. */
    private void offerCopy(){
        if(copyOffered||!copyMissing()||SpeakerCopy.granted(this)&&SpeakerCopy.problem().isEmpty()||!"Ready".equals(wake.status())||open.stream().anyMatch(AlertDialog::isShowing))return;
        if(!(youtube!=null&&youtube.track().playing||radio.radio().playing()))return;
        copyOffered=true;boolean es=ui.i18n().spanish;
        dialogs().setTitle(es?"A Pepe le cuesta oírte con música":"Pepe struggles to hear you over music")
            .setMessage(es?"Puede quitar la música de lo que oye. Android lo llama grabar la pantalla; la app solo copia su propio sonido y no lo guarda. Toca Activar y luego “Empezar ahora”."
                :"He can take the music out of what he hears. Android calls that recording the screen; the app only copies its own sound and keeps none of it. Tap Turn on, then “Start now”.")
            .setPositiveButton(es?"Activar":"Turn on",(d,w)->hearOverMusic(true))
            .setNegativeButton(es?"Ahora no":"Not now",null)
            .setNeutralButton(es?"No preguntar más":"Don't ask again",(d,w)->{store.settings.cancelMusic=false;settingsChanged();}).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==REQUEST_COPY){
            SpeakerCopy.answered(this,result,data);
            if(result!=RESULT_OK)android.widget.Toast.makeText(this,ui.i18n().spanish?"No se ha permitido: Pepe seguirá oyendo la música":"Not allowed: Pepe will still hear the music",android.widget.Toast.LENGTH_LONG).show();
        }
    }
    private String copyState(boolean es){
        return !store.settings.cancelMusic?(es?"no":"off"):SpeakerCopy.running()?(es?"sí":"on"):es?"toca para permitirlo":"tap to allow";
    }
    private void toggleCopy(){
        boolean es=ui.i18n().spanish;
        if(!SpeakerCopy.possible()){dialogs().setMessage(es?"Hace falta Android 10 o posterior.":"This needs Android 10 or later.").setPositiveButton("OK",null).show();return;}
        if(store.settings.cancelMusic&&SpeakerCopy.running()){store.settings.cancelMusic=false;settingsChanged();return;}
        store.settings.cancelMusic=true;settingsChanged();
        if(SpeakerCopy.running())return;
        if(SpeakerCopy.granted(this)){hearOverMusic(true);return;}
        dialogs().setMessage(es?"Pepe necesita una copia de lo que suena aquí para quitarlo de lo que oye. Android lo llama grabar la pantalla; la app solo copia su propio sonido y no lo guarda. Toca “Empezar ahora”."
                :"Pepe needs a copy of what is playing here, to take it out of what he hears. Android calls that recording the screen; the app only copies its own sound and keeps none of it. Tap “Start now”.")
            .setPositiveButton(es?"Seguir":"Continue",(d,w)->hearOverMusic(true)).setNegativeButton(es?"Cancelar":"Cancel",null).show();
    }
    private void enablePepe(){
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},REQUEST_WAKE_MIC);return;
        }
        store.setWakeEnabled(true);voice.refreshWake();hearOverMusic(false);requestRedraw();
    }
    private void testWake(){
        if(!voice.canEnrolWake())return;
        boolean es=ui.i18n().spanish;
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},REQUEST_WAKE_MIC);return;
        }
        String instruction=es?"Di “Oye Pepe”, “Hola Pepe” o “Hey Pepe” desde tu distancia habitual. “Pepe” solo ya no lo activa.":"Say “Hey Pepe”, “Oye Pepe” or “Hola Pepe” from your usual distance. “Pepe” on its own no longer wakes it.";
        AlertDialog test=dialogs().setTitle(es?"Probar Pepe":"Test Pepe")
            .setMessage(instruction+"\n\n"+(es?"Preparando…":"Preparing…"))
            .setNegativeButton(es?"Cerrar":"Close",(d,w)->wake.disarm()).create();
        test.setOnCancelListener(d->wake.disarm());test.show();
        wake.test(store.settings.wakeSensitivity,new WakeController.WakeTest(){
            public void feedback(String message){if(test.isShowing())test.setMessage(instruction+"\n\n"+message);}
            public void finished(String error){
                if(test.isShowing())test.dismiss();
                if(error!=null&&!error.equals("Cancelled")&&!isFinishing()&&!isDestroyed())
                    dialogs().setMessage(error).setPositiveButton("OK",null).show();
                view.post(()->{voice.refreshWake();requestRedraw();});
            }
        });
    }

    @Override public void recipeChanged(Recipe r,int index) {
        if(r!=null)recipePrefs.edit().putString("recipe",r.source).putInt("step",index).apply();
    }
    @Override public void stopRecipeSpeech(){
        pendingRecipeText=null;
        pendingRecipeLanguage=null;
        if(recipeSpeech!=null&&recipeSpeechReady)recipeSpeech.stop();
    }
    @Override public void releaseRecipeSpeech(){
        stopRecipeSpeech();
        recipeSpeechGeneration++;
        TextToSpeech engine=recipeSpeech;
        recipeSpeech=null;recipeSpeechReady=false;
        if(engine!=null)engine.shutdown();
    }
    @Override public void readRecipe(String text,String language){
        if(recipeSpeechReady&&recipeSpeech!=null){speakRecipe(text,language);return;}
        pendingRecipeText=text;pendingRecipeLanguage=language;
        if(recipeSpeech!=null)return; // retain only the most recent request while starting
        final int generation=++recipeSpeechGeneration;
        // Do not start the OS TTS engine at clock launch. It can be a separate
        // process with substantial RAM; construct only when the user taps Read.
        recipeSpeech=new TextToSpeech(this,status->new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
            if(generation!=recipeSpeechGeneration||recipeSpeech==null)return;
            String desired=pendingRecipeText,lang=pendingRecipeLanguage;
            pendingRecipeText=null;pendingRecipeLanguage=null;
            if(status==TextToSpeech.SUCCESS){
                recipeSpeechReady=true;
                if(desired!=null)speakRecipe(desired,lang);
            }else{
                releaseRecipeSpeech();
                if(desired!=null)showRecipeSpeechUnavailable(lang);
            }
        }));
    }
    private void speakRecipe(String text,String language){
        boolean es="es".equals(language);
        int result=recipeSpeech.setLanguage(es?new Locale("es","ES"):Locale.UK);
        // Anything less is that language from some other country, such as Mexico.
        if(result>=TextToSpeech.LANG_COUNTRY_AVAILABLE&&recipeSpeech.speak(text,TextToSpeech.QUEUE_FLUSH,null,"cook-step")==TextToSpeech.SUCCESS)return;
        releaseRecipeSpeech();
        showRecipeSpeechUnavailable(language);
    }
    private void showRecipeSpeechUnavailable(String language){
        boolean es="es".equals(language);
        dialogs().setMessage(es?"No hay una voz española disponible. Instala la voz de texto a voz o usa Gemini.":"No English text-to-speech voice is available. Install a TTS voice or use Gemini.").setPositiveButton("OK",null).show();
    }
    private void handleRecipeShare(Intent intent){
        if(intent==null||!Intent.ACTION_SEND.equals(intent.getAction()))return;
        CharSequence raw=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if(raw==null)return;
        try{
            Recipe r=RecipeText.read(raw.toString());
            dialogs().setTitle(r.title).setMessage("Open this recipe on the display?")
                    .setPositiveButton("Open",(d,w)->ui.importRecipe(r)).setNegativeButton("Cancel",null).show();
        }catch(IllegalArgumentException e){dialogs().setMessage(ui.i18n().spanish?"No se ven los ingredientes y los pasos. Comparte el texto de la receta, no un enlace.":"No ingredients and steps could be found. Share the recipe's text, not a link.").setPositiveButton("OK",null).show();}
    }
    @Override public void recipesChanged(){recipePrefs.edit().putString("book",ui.recipes().encode()).apply();}
    @Override public boolean wakeOn(){
        return store.wakeEnabled()&&checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    // ------------------------------------------------------------ setting up and sending from a phone

    /** The first time, or with nothing set up yet, start with what there is to do rather than a bare clock. */
    private void greet(){
        if(greeted||store.settings.welcomed)return;
        greeted=true;
        if(!store.geminiKey().isEmpty()||!store.youTubeKey().isEmpty()){store.settings.welcomed=true;store.saveSettings();return;}
        view.post(()->{if(!store.timers.anyRinging())ui.showPhone("");});
    }
    @Override public AppUi.PhonePage phone(){return phonePage;}
    @Override public void openPhone(String part){
        closePhone();
        phonePage=new AppUi.PhonePage("","","","");
        try{
            InetAddress ip=PhoneLink.homeAddress();
            if(ip!=null){
                final PhoneLink[] mine=new PhoneLink[1];
                PhoneLink l=new PhoneLink(ip,ui.i18n().spanish,android.os.SystemClock::elapsedRealtime,this::received,()->runOnUiThread(()->{if(link==mine[0])closePhone();}));
                mine[0]=link=l;
                phonePage=new AppUi.PhonePage(l.link(part),l.address(),l.code(),"");
                l.start();
            }
        }catch(java.io.IOException e){android.util.Log.w("EchoRebornPhone","page unavailable",e);}
        // Wi-Fi is often still joining when someone gets here first.
        if(link==null)view.postDelayed(()->{if(link==null&&phonePage!=null&&ui.screen()==AppUi.Screen.PHONE)openPhone(part);},3000);
        requestRedraw();
    }
    @Override public void closePhone(){
        PhoneLink l=link;link=null;phonePage=null;
        if(l!=null)l.close();
        requestRedraw();
    }
    private void phoneSays(String text){
        if(phonePage!=null)phonePage=new AppUi.PhonePage(phonePage.link,phonePage.address,phonePage.code,text);
        requestRedraw();
    }
    private static String field(Map<String,Object> f,String name){Object v=f.get(name);return v instanceof String?((String)v).trim():"";}
    /** From a linked phone, with no code on the screen. Never keys or logins: those need somebody at the display. */
    private String shared(HomeDoor.Phone from,String kind,Map<String,Object> f){
        boolean es=ui.i18n().spanish;
        switch(kind){
            case "hello":return "";
            case "playlist-name":return received(kind,f);
            case "song-name":{
                org.echoreborn.display.core.music.YouTube.Song song=songFrom(youTubeForPhones(es),field(f,"text"),es);
                return song.artist.isEmpty()?song.title:song.title+" · "+song.artist;
            }
            case "song-play":case "song-keep":{
                YouTubeSession songs=youTubeForPhones(es);
                org.echoreborn.display.core.music.YouTube.Song song=songFrom(songs,field(f,"text"),es);
                boolean play=kind.equals("song-play");
                Boolean done=await(answer->{
                    boolean ok=true;
                    if(play){songs.playItem(song);ui.household().musicAsked();}
                    else{ok=songs.setFavourite(song,true);if(ok)ui.notice((es?"En favoritas: ":"In favourites: ")+song.title,8000);}
                    requestRedraw();answer.accept(ok);
                });
                if(done==null)throw new IllegalArgumentException(es?"La pantalla no responde. Inténtalo otra vez.":"The display isn't answering. Try again.");
                if(!done)throw new IllegalArgumentException(es?"No caben más favoritas. Quita alguna en la pantalla.":"Favourites are full. Take one out on the display.");
                return play?(es?"«"+song.title+"» empieza en la pantalla.":"“"+song.title+"” is starting on the display."):(es?"«"+song.title+"» está en tus favoritas.":"“"+song.title+"” is in your favourites.");
            }
            case "playlist":case "shopping":{
                String said=received(kind,f);
                runOnUiThread(()->ui.notice(kind.equals("playlist")?(es?"Lista guardada: ":"Playlist saved: ")+field(f,"name"):said,8000));
                return said;
            }
            case "recipe":{
                Recipe r;
                try{r=RecipeText.read(field(f,"text"));}
                catch(IllegalArgumentException e){throw new IllegalArgumentException(es?"No veo los ingredientes y los pasos. Comparte el texto de la receta, no un enlace.":"I can't find the ingredients and the steps. Share the recipe's text, not a link.");}
                Boolean shown=await(done->done.accept(ui.deliverRecipe(r)));
                return "“"+r.title+"” "+(Boolean.TRUE.equals(shown)?(es?"está en la pantalla.":"is on the display."):(es?"está guardada en Recetas; hay otra en marcha.":"is saved in Recipes; someone is cooking another one."));
            }
            default:throw new IllegalArgumentException(es?"Actualiza Echo Reborn en la pantalla.":"Update Echo Reborn on the display.");
        }
    }
    @Override public int linkedPhones(){return phones.all().size();}
    @Override public void managePhones(){
        boolean es=ui.i18n().spanish;
        java.util.List<HomeDoor.Phone> all=phones.all();String[] names=new String[all.size()];
        for(int i=0;i<names.length;i++)names[i]=all.get(i).name;
        dialogs().setTitle(es?"Toca un móvil para desvincularlo":"Tap a phone to unlink it").setItems(names,(d,i)->
            dialogs().setMessage(es?"¿Desvincular "+names[i]+"?":"Unlink "+names[i]+"?").setPositiveButton(es?"Desvincular":"Unlink",(x,w)->{phones.remove(all.get(i).id);requestRedraw();})
                .setNegativeButton(es?"Cancelar":"Cancel",null).show()).setNegativeButton(es?"Cerrar":"Close",null).show();
    }
    /** One delivery from the phone page, on a background thread. Whatever it returns or throws is shown on the phone. */
    private String received(String kind,Map<String,Object> f){
        boolean es=ui.i18n().spanish;
        String text=field(f,"text");
        switch(kind){
            case "recipe":{
                Recipe r;
                try{r=RecipeText.read(text);}
                catch(IllegalArgumentException e){throw new IllegalArgumentException(text.matches("https?://\\S+")?(es?"Eso es un enlace. Abre la receta y copia su texto.":"That's a link. Open the recipe and copy its text.")
                    :es?"No veo los ingredientes y los pasos. Pega la receta completa.":"I can't find the ingredients and the steps. Paste the whole recipe.");}
                runOnUiThread(()->ui.importRecipe(r));
                return es?"«"+r.title+"» está en la pantalla.":"“"+r.title+"” is on the display.";
            }
            case "shopping":{
                java.util.List<String> items=new ArrayList<>();
                for(String part:text.split("[\\n,;]+")){String item=part.replaceAll("^[\\s\\-*•·✓☐\\[\\]]+","").trim();if(!item.isEmpty()&&items.size()<100)items.add(item);}
                if(items.isEmpty())throw new IllegalArgumentException(es?"No hay nada que añadir.":"There's nothing to add.");
                String said=es?items.size()+" en la lista de la compra":items.size()+" on the shopping list";
                runOnUiThread(()->{for(String i:items)store.shopping.add(i,now());store.saveShopping();phoneSays(said);});
                return said+".";
            }
            case "playlist":{
                YouTubeSession songs=youTubeForPhones(es);
                String id=playlistFrom(songs,text,es);
                YouTubeSession.Kept kept=await(done->done.accept(songs.savePlaylist(id,field(f,"name"),false)));
                if(kept==null)throw new IllegalArgumentException(es?"La pantalla no responde. Inténtalo otra vez.":"The display isn't answering. Try again.");
                if(kept==YouTubeSession.Kept.NAME_TAKEN)throw new IllegalArgumentException(es?"Ya hay una lista con ese nombre. Elige otro.":"Another playlist has that name. Choose a different one.");
                if(kept==YouTubeSession.Kept.FULL)throw new IllegalArgumentException(es?"No caben más listas. Borra alguna en la pantalla.":"There's no room for more playlists. Delete one on the display.");
                if(kept==YouTubeSession.Kept.BAD_NAME)throw new IllegalArgumentException(es?"Elige otro nombre.":"Choose another name.");
                String said=es?"Di «Oye Pepe, pon mi lista "+field(f,"name")+"»":"Say “Hey Pepe, play my "+field(f,"name")+" playlist”";
                runOnUiThread(()->phoneSays(said));
                return (es?"Guardada. ":"Saved. ")+said+".";
            }
            case "playlist-name":{
                // Asked by a linked phone before it saves: is it playable, and what might it be called?
                YouTubeSession songs=youTubeForPhones(es);
                String id=playlistFrom(songs,text,es);
                YouTubeSession.Playlist known=await(done->done.accept(songs.saved(id)));
                return known==null?songs.suggestName(id):known.name;
            }
            case "link":{
                HomeDoor.Phone p;
                try{p=new HomeDoor.Phone(field(f,"id"),field(f,"name"),HomeDoor.key(field(f,"key")));}
                catch(IllegalArgumentException e){throw new IllegalArgumentException(es?"No ha funcionado. Actualiza Echo Reborn en el móvil.":"That didn't work. Update Echo Reborn on the phone.");}
                if(!phones.add(p))throw new IllegalArgumentException(es?"No se pudo guardar el móvil en esta pantalla.":"This display couldn't store the phone.");
                String said=p.name+(es?" está vinculado":" is linked");
                runOnUiThread(()->phoneSays(said));
                return said+".";
            }
            case "town":{
                String town=org.echoreborn.display.core.weather.LocalInfo.cleanTown(field(f,"town"));
                Map<String,Object> found=localInfo.lookup("get_weather_display","",town,System.currentTimeMillis());
                if(!Boolean.TRUE.equals(found.get("ok"))){
                    java.util.List<Object> choices=Json.arr(found.get("choices"));
                    if(choices!=null&&!choices.isEmpty()){StringBuilder b=new StringBuilder(es?"¿Cuál? Escribe una de estas: ":"Which one? Enter one of these: ");for(int i=0;i<choices.size();i++)b.append(i==0?"":"; ").append(choices.get(i));throw new IllegalArgumentException(b.toString());}
                    if(String.valueOf(found.get("error")).startsWith("Town not found"))throw new IllegalArgumentException(es?"No encuentro esa localidad. Añade la región y el país.":"I can't find that town. Add the region and country.");
                    throw new IllegalArgumentException(es?"No se puede consultar el tiempo ahora mismo. Inténtalo otra vez.":"The weather service isn't answering. Try again.");
                }
                String place=String.valueOf(found.get("location"));
                runOnUiThread(()->{store.settings.homeTown=town;settingsChanged();phoneSays(place);});
                return place+(es?". Listo.":". All set.");
            }
            case "gemini":{
                String key=field(f,"key");
                if(!key.matches("[\\w.\\-]{20,200}"))throw new IllegalArgumentException(es?"No parece una clave. Cópiala entera.":"That doesn't look like a key. Copy the whole key.");
                String problem=checkGemini(key,es);
                if(!problem.isEmpty())throw new IllegalArgumentException(problem);
                String said=es?"Pepe está listo":"Pepe is ready";
                runOnUiThread(()->{voice.stop();store.setGeminiKey(key);voice.refreshWake();phoneSays(said);});
                return said+".";
            }
            case "youtube":{
                String key=field(f,"key");
                if(!org.echoreborn.display.core.music.YouTube.plausibleKey(key))throw new IllegalArgumentException(es?"No parece una clave. Cópiala entera.":"That doesn't look like a key. Copy the whole key.");
                String problem=YouTubeMusic.checkNow(key);
                if(!problem.isEmpty())throw new IllegalArgumentException(youTubeProblem(problem,es));
                String said=es?"Las canciones están listas":"Songs are ready";
                runOnUiThread(()->{store.setYouTubeKey(key);if(youtube!=null)youtube.keyChanged();phoneSays(said);});
                return said+".";
            }
            case "tapo":{
                String email=field(f,"email");Object password=f.get("password");
                if(!email.contains("@")||!(password instanceof String)||((String)password).isEmpty())throw new IllegalArgumentException(es?"Faltan el correo o la contraseña.":"The e-mail or password is missing.");
                TapoController.Outcome o=await(done->{if(tapo.busy())done.accept(null);else{phoneSays(es?"Buscando dispositivos Tapo…":"Looking for Tapo devices…");tapo.link(email,(String)password,done);}});
                String said=o==null?(es?"Tapo está ocupado. Inténtalo dentro de un minuto.":"Tapo is busy. Try again in a minute."):tapoText(o,es);
                runOnUiThread(()->phoneSays(o!=null&&o.connected>0?(es?"Tapo: "+o.connected+" conectados":"Tapo: "+o.connected+" connected"):""));
                if(o==null||o.connected==0)throw new IllegalArgumentException(said);
                return said;
            }
            case "smartlife":{
                String region=field(f,"region").equals("west")?org.echoreborn.display.core.home.TuyaCloud.WEST:org.echoreborn.display.core.home.TuyaCloud.CENTRAL;
                Boolean ok=await(done->{if(smartLife.busy())done.accept(null);else smartLife.link(region,field(f,"id"),field(f,"secret"),field(f,"uid"),done);});
                if(ok==null||!ok)throw new IllegalArgumentException(es?"No se pudo conectar. Revisa el centro de datos, los tres códigos y los permisos del proyecto en Tuya.":"Couldn't connect. Check the data centre, the three codes and the project's permissions at Tuya.");
                String said=es?"Smart Life está conectado":"Smart Life is connected";
                runOnUiThread(()->phoneSays(said));
                return said+".";
            }
            default:throw new IllegalArgumentException(es?"No sé qué es eso.":"I don't know what that is.");
        }
    }
    /** The player to add to, or the reason there is none. */
    private YouTubeSession youTubeForPhones(boolean es){
        if(youtube==null)throw new IllegalArgumentException(es?"Elige YouTube como música en los ajustes de la pantalla.":"Choose YouTube as the music in the display's Settings.");
        YouTubeSession songs=youtube.youtube();
        if(!songs.keyed())throw new IllegalArgumentException(es?"Primero añade la clave de YouTube a la pantalla.":"Add the YouTube key to the display first.");
        return songs;
    }
    /** The playlist in what a phone sent, once YouTube has agreed to play it here. */
    private static String playlistFrom(YouTubeSession songs,String text,boolean es){
        String id=org.echoreborn.display.core.music.YouTube.playlistIn(text);
        if(id.isEmpty())throw new IllegalArgumentException(es?"Eso no es el enlace de una lista de YouTube. Abre la lista entera y cópialo desde Compartir.":"That isn't a YouTube playlist link. Open the whole playlist and copy it from Share.");
        YouTubeSession.Problem problem=songs.checkPlaylist(id);
        if(problem==YouTubeSession.Problem.NO_LIST)throw new IllegalArgumentException(es?"YouTube no deja usar esa lista. Puede ser privada o una mezcla hecha solo para tu cuenta. Elige una pública o no listada.":"YouTube won't share that one. It may be private, or a mix made just for your account. Choose a public or unlisted playlist.");
        refuse(problem,es);
        return id;
    }
    /** The song in what a phone sent, if YouTube lets it play here. */
    private static org.echoreborn.display.core.music.YouTube.Song songFrom(YouTubeSession songs,String text,boolean es){
        String id=org.echoreborn.display.core.music.YouTube.songIn(text);
        if(id.isEmpty())throw new IllegalArgumentException(es?"Eso no es el enlace de una canción de YouTube.":"That isn't a link to a song on YouTube.");
        YouTubeSession.Found found=songs.lookUp(id);
        if(found.problem==YouTubeSession.Problem.BLOCKED)throw new IllegalArgumentException(es?"YouTube no deja reproducir ese vídeo fuera de su aplicación.":"YouTube doesn't let that one play outside its own app.");
        refuse(found.problem,es);
        return found.song;
    }
    /** Says why YouTube could not be asked, if it could not. */
    private static void refuse(YouTubeSession.Problem problem,boolean es){
        if(problem==YouTubeSession.Problem.LIMIT)throw new IllegalArgumentException(es?"Se ha acabado el uso gratuito de YouTube por hoy. Inténtalo mañana.":"Today's free use of YouTube is spent. Try again tomorrow.");
        if(problem==YouTubeSession.Problem.KEY)throw new IllegalArgumentException(es?"Google no aceptó la clave de YouTube de la pantalla.":"Google didn't accept the display's YouTube key.");
        if(problem!=YouTubeSession.Problem.NONE)throw new IllegalArgumentException(es?"La pantalla no puede conectar con YouTube. Inténtalo otra vez.":"The display can't reach YouTube. Try again.");
    }
    /** Starts something on the main thread and waits for its answer; null if it takes too long. */
    private <T> T await(java.util.function.Consumer<java.util.function.Consumer<T>> start){
        java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<T> answer=new java.util.concurrent.atomic.AtomicReference<>();
        runOnUiThread(()->start.accept(x->{answer.set(x);done.countDown();}));
        try{done.await(45,java.util.concurrent.TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        return answer.get();
    }
    /** Asks Google whether a key works, without using any of its allowance. "" means it does. */
    private static String checkGemini(String key,boolean es){
        javax.net.ssl.HttpsURLConnection c=null;
        try{
            c=(javax.net.ssl.HttpsURLConnection)new java.net.URL("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1").openConnection();
            c.setConnectTimeout(6000);c.setReadTimeout(8000);c.setRequestProperty("x-goog-api-key",key);
            int code=c.getResponseCode();
            if(code==200||code==429)return "";
            return code==400||code==401||code==403?(es?"Google no aceptó esa clave. Cópiala otra vez desde aistudio.google.com.":"Google didn't accept that key. Copy it again from aistudio.google.com."):(es?"Google no responde bien ahora mismo. Inténtalo más tarde.":"Google isn't answering properly right now. Try again later.");
        }catch(java.io.IOException e){return es?"La pantalla no puede conectar con Google. Comprueba su Wi-Fi.":"The display can't reach Google. Check its Wi-Fi.";}
        finally{if(c!=null)c.disconnect();}
    }

    @Override public void setupSmartLife(){
        boolean es=ui.i18n().spanish;
        if(smartLife.busy()){
            android.widget.Toast.makeText(this,es?"Espera un momento":"Please wait for Smart Life",android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        AlertDialog.Builder b=dialogs().setTitle("Smart Life · Tuya")
            .setMessage(es?"En Tuya Developer, enlaza Smart Life con el código QR del proyecto. Necesitas el centro de datos, ID, UID y secreto del proyecto. No uses tu contraseña."
                :"Link Smart Life by scanning your project's QR code on Tuya Developer. Have the data centre, Access ID, linked UID and Access Secret ready. Do not enter your Smart Life password.")
            .setNegativeButton(es?"Cancelar":"Cancel",null)
            .setPositiveButton(es?"Desde el móvil":"From my phone",(di,w)->ui.showPhone("smartlife"));
        if(!smartLife.configured())b.setNeutralButton(es?"Escribirlo aquí":"Type it here",(di,w)->chooseRegion(es));
        if(smartLife.configured())b.setNeutralButton(es?"Desconectar":"Disconnect",(di,w)->
            dialogs().setTitle(es?"¿Desconectar Smart Life?":"Disconnect Smart Life?")
                .setMessage(es?"Se borrará la conexión local. Revoca el acceso al proyecto en Tuya.":"Remove credentials from this display? Revoke project access separately in Tuya.")
                .setNegativeButton(es?"Cancelar":"Cancel",null)
                .setPositiveButton(es?"Desconectar":"Disconnect",(d,i)->{
                    smartLife.forget();requestRedraw();
                }).show());
        b.show();
    }
    private void chooseRegion(boolean es){
        dialogs().setTitle(es?"Centro de datos del proyecto":"Project data centre")
            .setItems(new String[]{"Central Europe","Western Europe"},(d,i)->{
                String region=i==0?org.echoreborn.display.core.home.TuyaCloud.CENTRAL:org.echoreborn.display.core.home.TuyaCloud.WEST;
                int type=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
                showTextDialog("Tuya · Access ID","Client ID","",type,id->
                    showTextDialog("Smart Life · UID",es?"UID de la cuenta enlazada":"Linked account UID","",type,uid->
                        showTextDialog("Tuya · Access Secret","Client Secret","",type|InputType.TYPE_TEXT_VARIATION_PASSWORD,secret->{
                            android.widget.Toast.makeText(this,es?"Verificando…":"Checking Smart Life…",android.widget.Toast.LENGTH_SHORT).show();
                            smartLife.link(region,id,secret,uid,ok->{
                                if(ok)requestRedraw();
                                else dialogs().setTitle("Smart Life")
                                    .setMessage(es?"No se pudo verificar. Revisa la región, UID, claves y permisos de Tuya.":"Could not verify the connection. Check the region, linked UID, project keys, network and Tuya API permissions.")
                                    .setPositiveButton("OK",null).show();
                            });
                        })));
            }).show();
    }

    /** Every way to add or remove devices, in one place. */
    private void manageDevices(){
        boolean es=ui.i18n().spanish;
        String on=es?"  ·  conectado":"  ·  connected";
        dialogs().setTitle(es?"Tus dispositivos":"Your devices")
            .setItems(new String[]{"Smart Life"+(smartLife.configured()?on:""),"Tapo"+(tapo.configured()?on:""),
                "Home Assistant"+(lights.configured()?on:""),es?"Compatibilidad del Echo":"Check this Echo's compatibility"},(d,i)->{
                if(i==0)setupSmartLife();else if(i==1)setupTapo();else if(i==2)setupHomeAssistant();else checkHomeCompatibility();
            }).setNegativeButton(es?"Cerrar":"Close",null).show();
    }
    private void setupHomeAssistant(){
        if(!lights.configured()){configureLights();return;}
        boolean es=ui.i18n().spanish;
        dialogs().setTitle("Home Assistant")
            .setItems(new String[]{es?"Cambiar la conexión":"Change connection",es?"Desconectar":"Disconnect"},(d,i)->{
                if(i==0)configureLights();else{lights.forget();requestRedraw();}
            }).setNegativeButton(es?"Cancelar":"Cancel",null).show();
    }
    @Override public void setupTapo(){
        boolean es=ui.i18n().spanish;
        if(tapo.busy()){android.widget.Toast.makeText(this,es?"Buscando dispositivos Tapo…":"Already looking for Tapo devices…",android.widget.Toast.LENGTH_SHORT).show();return;}
        if(tapo.configured()){
            dialogs().setTitle("Tapo")
                .setItems(new String[]{es?"Buscar dispositivos nuevos":"Look for new devices",es?"Cambiar de cuenta":"Change account",es?"Desconectar":"Disconnect"},(d,i)->{
                    if(i==0){lookingForTapo(es);tapo.searchAgain(o->tapoResult(o,es));}
                    else if(i==1)tapoAccount(es);
                    else{tapo.forget();requestRedraw();}
                }).setNegativeButton(es?"Cancelar":"Cancel",null).show();
            return;
        }
        dialogs().setTitle("Tapo")
            .setMessage(es?"Antes, en la app Tapo del móvil: Yo → Servicios de terceros → activa «Compatibilidad con terceros».\n\nDespués envía o escribe el correo y la contraseña de Tapo. La contraseña no se guarda; el Echo habla con las bombillas y enchufes por tu Wi-Fi."
                :"First, in the Tapo app on your phone: Me → Third-Party Services → turn on Third-Party Compatibility.\n\nThen send or type your Tapo e-mail and password. The password isn't kept, and this display talks to your bulbs and plugs over your own Wi-Fi.")
            .setPositiveButton(es?"Desde el móvil":"From my phone",(d,w)->ui.showPhone("tapo"))
            .setNeutralButton(es?"Escribirlo aquí":"Type it here",(d,w)->tapoAccount(es))
            .setNegativeButton(es?"Cancelar":"Cancel",null).show();
    }
    private void tapoAccount(boolean es){
        showTextDialog(es?"Correo de Tapo":"Tapo e-mail",es?"nombre@ejemplo.com":"name@example.com","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,email->
            showTextDialog(es?"Contraseña de Tapo":"Tapo password",es?"Distingue mayúsculas":"Capital letters matter","",
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,password->{
                    lookingForTapo(es);tapo.link(email,password,o->tapoResult(o,es));
                }));
    }
    private void lookingForTapo(boolean es){
        android.widget.Toast.makeText(this,es?"Buscando dispositivos Tapo…":"Looking for Tapo devices…",android.widget.Toast.LENGTH_LONG).show();
    }
    private void tapoResult(TapoController.Outcome o,boolean es){
        if(isFinishing()||isDestroyed())return;
        requestRedraw();
        dialogs().setTitle("Tapo").setMessage(tapoText(o,es)).setPositiveButton("OK",null).show();
    }
    private static String tapoText(TapoController.Outcome o,boolean es){
        StringBuilder m=new StringBuilder();
        if(o.connected>0)m.append(es?"Conectados: ":"Connected: ").append(o.connected).append(".\n\n");
        if(o.needSwitch>0)m.append(es?o.needSwitch+" sin acceso local. Activa «Compatibilidad con terceros» en la app Tapo (si ya está activa, desactívala y vuelve a activarla) y busca otra vez.\n\n"
            :o.needSwitch+" found but locked. Turn on Third-Party Compatibility in the Tapo app (if it is already on, turn it off and on again), then look again.\n\n");
        if(o.refused>0)m.append(es?o.refused+" no aceptaron el correo o la contraseña. Revisa mayúsculas y minúsculas.\n\n":o.refused+" did not accept the e-mail or password. Check capital letters.\n\n");
        if(o.oldFirmware>0)m.append(es?o.oldFirmware+" necesitan actualizar el firmware en la app Tapo.\n\n":o.oldFirmware+" need a firmware update in the Tapo app first.\n\n");
        if(o.unreachable>0)m.append(es?o.unreachable+" no respondieron. Inténtalo otra vez.\n\n":o.unreachable+" did not respond. Try again.\n\n");
        if(m.length()==0)m.append(es?"No se encontró ningún dispositivo Tapo. Comprueba que están encendidos y en la misma red Wi-Fi que el Echo."
            :"No Tapo devices were found. Check they are powered on and use the same Wi-Fi network as this Echo.");
        return m.toString().trim();
    }

    private void configureLights() {
        boolean es=ui.i18n().spanish;
        showTextDialog(es?"Dirección de Home Assistant":"Home Assistant address",
                "http://homeassistant.local:8123",lights.base(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
                value -> {
                    final String url;
                    try { url=HaProtocol.validateBase(value); }
                    catch (IllegalArgumentException e) {
                        dialogs().setMessage(es?"Usa HTTPS o una dirección local privada.":"Use HTTPS or a private local network address.").setPositiveButton("OK",null).show();
                        return;
                    }
                    Runnable tokenEntry=()->showTextDialog(es?"Token de acceso de Home Assistant":"Home Assistant access token",
                            es?"Crea el token en tu perfil de HA":"Create a long-lived token in your HA profile","",
                            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                            secret->lights.connect(url,secret));
                    if(url.toLowerCase(Locale.ROOT).startsWith("http:")) {
                        dialogs().setTitle(es?"Red local sin cifrar":"Unencrypted local connection")
                                .setMessage(es?"El token se transmite sin cifrar. Usa solo tu Wi-Fi privado o configura HTTPS.":"The token travels unencrypted. Only use a trusted private home network, or configure HTTPS instead.")
                                .setNegativeButton(es?"Cancelar":"Cancel",null)
                                .setPositiveButton(es?"Continuar":"Continue",(d,w)->tokenEntry.run()).show();
                    }else tokenEntry.run();
                });
    }

    @Override public void askForMicrophone() {
        requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQUEST_MIC);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_MIC) {
            voice.onPermissionResult(results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED);
        } else if(requestCode==REQUEST_WAKE_MIC) {
            if(results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)view.post(this::enablePepe);
            else requestRedraw();
        }
    }

    /** Every pop-up, so that none is left covering a ringing timer or shown after the screen has gone. */
    private final class Dialogs extends AlertDialog.Builder {
        Dialogs(int theme){super(MainActivity.this,theme);}
        @Override public AlertDialog create(){
            AlertDialog d=super.create();
            open.removeIf(x->!x.isShowing());open.add(d);
            return d;
        }
        @Override public AlertDialog show(){
            if(isFinishing()||isDestroyed())return create();
            return super.show();
        }
    }
    private final java.util.List<AlertDialog> open=new ArrayList<>();
    private AlertDialog.Builder dialogs(){return new Dialogs(0);}
    private AlertDialog.Builder dialogs(int theme){return new Dialogs(theme);}
    private void clearTheWayForAlarm(){
        for(AlertDialog d:new ArrayList<>(open))if(d.isShowing())d.dismiss();
        open.clear();dialog=null;
        if(youtube!=null)youtube.exitFullscreen();
    }

    private void showTextDialog(String title, String hint, String initial, int inputType, AppUi.TextCallback cb) {
        if (dialog != null) dialog.dismiss();
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(hint);
        input.setText(initial);
        input.setSelection(input.getText().length());
        input.setInputType(inputType);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setTextSize(22);
        FrameLayout box = new FrameLayout(this);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input);
        String ok = ui.i18n().spanish ? "Aceptar" : "OK";
        String cancel = ui.i18n().spanish ? "Cancelar" : "Cancel";
        AlertDialog d = dialogs(android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setView(box)
                .setPositiveButton(ok, (di, which) -> submit(input, cb))
                .setNegativeButton(cancel, null)
                .create();
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit(input, cb);
                d.dismiss();
                return true;
            }
            return false;
        });
        if ((inputType & InputType.TYPE_MASK_VARIATION)==InputType.TYPE_TEXT_VARIATION_PASSWORD && d.getWindow()!=null) {
            d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            input.setSaveEnabled(false);
            input.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        }
        d.setOnShowListener(di -> {
            input.requestFocus();
            if (d.getWindow() != null) {
                d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            }
        });
        d.setOnDismissListener(di -> hideSystemUi());
        dialog = d;
        d.show();
    }

    private static void submit(EditText input, AppUi.TextCallback cb) {
        String text = input.getText().toString().trim();
        if (!text.isEmpty()) cb.onText(text);
    }

    // ------------------------------------------------------------ Store.Listener

    @Override public void onStoreChanged() { view.invalidate(); if(voice!=null)voice.refreshWake(); }

    // ------------------------------------------------------------ debug automation

    /**
     * Debug builds only: lets CI/emulator scripts open a screen with sample data,
     * e.g. adb shell am start -n org.echoreborn.display/.MainActivity
     *      --es screen TIMERS --ei theme 2 --ez demo true --es lang ES
     */
    /** Lets the emulator check follow what the app believes, without disturbing it. Contains no keys or spoken words. */
    private void trace() {
        if (traced != null) { traced = ""; return; } // say where things stand again
        traced = "";
        view.post(new Runnable() {
            @Override public void run() {
                if (isDestroyed()) return;
                StringBuilder left = new StringBuilder();
                for (NamedTimer t : store.timers.all()) left.append(left.length() == 0 ? "" : ",").append(t.state).append(':').append(t.remainingSeconds(System.currentTimeMillis()) / 5 * 5);
                String now = "screen=" + ui.screen() + " voice=" + voice.state() + " error=[" + voice.error() + "] follow=" + voice.followUp() + " ringing=" + store.timers.anyRinging() + " room=" + (room.lit() ? "lit" : "dark") + " bright=" + Math.round(100 * appliedBrightness)
                        + " timers=[" + left + "] wake=" + wake.status() + " radio=" + (radio.radio().station() == null ? "off" : radio.radio().playing() + "/" + radio.radio().problem()) + " recipe=" + ui.recipes().all().size() + " list=" + store.shopping.remainingCount() + " dialogs=" + open.stream().filter(AlertDialog::isShowing).count() + " music=" + (youtube == null ? "off" : youtube.youtube().alive() + "/" + youtube.youtube().problem());
                if (!now.equals(traced)) android.util.Log.i("EchoRebornTrace", now);
                traced = now;
                view.postDelayed(this, 100);
            }
        });
    }
    private String traced;

    /**
     * Used by the emulator checks only. The app that people install is a debug
     * build too, and there any other app on the device could send these.
     */
    private void handleDebugExtras(Intent intent) {
        boolean debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        boolean emulator = "ranchu".equals(android.os.Build.HARDWARE) || "goldfish".equals(android.os.Build.HARDWARE);
        if (!debuggable || !emulator || intent == null || intent.getExtras() == null) return;
        if (!intent.getBooleanExtra("welcome", false)) greeted = true; else { greeted = false; store.settings.welcomed = false; }
        if (greeted && !store.settings.welcomed) { store.settings.welcomed = true; store.saveSettings(); }
        if (intent.getBooleanExtra("reset", false)) {
            radio.radio().stop();
            for (NamedTimer t : new ArrayList<>(store.timers.all())) store.timers.cancel(t.id);
            for (ShoppingList.Item i : new ArrayList<>(store.shopping.all())) store.shopping.remove(i.id);
            store.saveTimers();
            store.saveShopping();
        }
        if (intent.getBooleanExtra("demo", false) && store.timers.isEmpty() && store.shopping.all().isEmpty()) {
            AppUi.seedDemo(store.timers, store.shopping, now());
            store.saveTimers();
            store.saveShopping();
        }
        if (intent.hasExtra("theme")) {
            store.settings.themeOverride = Math.max(-1, Math.min(3, intent.getIntExtra("theme", -1)));
            settingsChanged();
        }
        String lang = intent.getStringExtra("lang");
        if (lang != null) {
            try {
                store.settings.language = Settings.Language.valueOf(lang);
                settingsChanged();
            } catch (IllegalArgumentException ignored) { }
        }
        if (intent.getBooleanExtra("autoBrightness", false)) brightness("auto", -1);
        if (intent.hasExtra("microphone")) { store.settings.microphone = intent.getIntExtra("microphone", 0); settingsChanged(); }
        if (intent.hasExtra("sound")) { store.settings.sound = intent.getIntExtra("sound", 0); settingsChanged(); }
        String video = intent.getStringExtra("youtube");
        String player = intent.getStringExtra("player");
        if (player != null) YouTubePlayerView.standIn(player);
        if (video != null && youtube != null) youtube.playForTest(video);
        String station = intent.getStringExtra("radio");
        if (station != null) ui.music().playStation(new org.echoreborn.display.core.music.Radio.Station("", "Test station", "GB", station, 0));
        String tuned = intent.getStringExtra("tune");
        if (tuned != null) ui.music().playRadio(tuned);
        String stations = intent.getStringExtra("stations");
        if (stations != null) {
            radio.radio().search(stations);
            view.postDelayed(() -> { for (org.echoreborn.display.core.music.Radio.Station x : radio.radio().results()) android.util.Log.i("EchoRebornStations", stations + ": " + x.name + " | " + x.country + " | " + x.popularity + " | " + x.url); }, 6000);
        }
        String phone = intent.getStringExtra("phone");
        // The code would normally be scanned; only a debug build says it aloud.
        if (phone != null) { ui.showPhone(phone); android.util.Log.i("EchoRebornPhone", phonePage == null ? "closed" : phonePage.link); }
        if (intent.getBooleanExtra("wakeWord", false)) ui.wakeWord();
        String test = intent.getStringExtra("fault");
        if ("crash".equals(test)) view.postDelayed(() -> { throw new IllegalStateException("Test crash"); }, 300);
        if ("thread".equals(test)) new Thread(() -> { throw new IllegalStateException("Test crash"); }, "test").start();
        if ("draw".equals(test)) { view.fault = true; requestRedraw(); }
        if (intent.hasExtra("alarmLevel")) try { audio().setStreamVolume(AudioManager.STREAM_ALARM, intent.getIntExtra("alarmLevel", 1), 0); } catch (RuntimeException ignored) { }
        if (intent.getBooleanExtra("refresh", false)) view.postDelayed(() -> refreshOvernight(true), 500);
        if (intent.getBooleanExtra("trace", false)) trace();
        if (intent.hasExtra("wake")) { store.setWakeEnabled(intent.getBooleanExtra("wake", false)); view.post(() -> hearOverMusic(false)); }
        String live = intent.getStringExtra("live");
        if (live != null) { voice.useTestServer(live); view.postDelayed(ui::talk, 700); }
        String command = intent.getStringExtra("command");
        if (command != null) ui.runCommand(command);
        String screen = intent.getStringExtra("screen");
        if (screen != null) {
            try {
                ui.show(AppUi.Screen.valueOf(screen));
            } catch (IllegalArgumentException ignored) { }
        }
        if (intent.hasExtra("ringIn")) {
            store.timers.start("Pasta", Math.max(1, intent.getIntExtra("ringIn", 3)) * 1000L, now());
            store.saveTimers();
        }
    }
}
