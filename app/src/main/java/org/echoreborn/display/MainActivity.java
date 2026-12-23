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
import org.echoreborn.display.core.timers.NamedTimer;
import org.echoreborn.display.core.ui.AppUi;

import java.util.ArrayList;
import java.util.Locale;
import java.util.TimeZone;

public final class MainActivity extends Activity implements AppUi.Host, Store.Listener, DisplayView.FrameListener,
        VoiceController.PermissionAsker {

    private static final int REQUEST_MIC = 7, REQUEST_WAKE_MIC=8;

    private Store store;
    private AppUi ui;
    private DisplayView view;
    private float appliedBrightness = Float.NaN;
    private SensorManager sensors;
    private Sensor lightSensor;
    private boolean sensorRegistered;
    private float ambientLux=Float.NaN;
    private int lastAudibleStep=1;
    private String controlError="";
    private final SensorEventListener ambientListener=new SensorEventListener(){
        @Override public void onAccuracyChanged(Sensor sensor,int accuracy){}
        @Override public void onSensorChanged(SensorEvent e){
            if(e.values.length==0||!Float.isFinite(e.values[0])||e.values[0]<0)return;
            int before=brightnessPercent();
            boolean first=!Float.isFinite(ambientLux);
            ambientLux=Float.isNaN(ambientLux)?e.values[0]:ambientLux*.6f+e.values[0]*.4f;
            if(first||Math.abs(before-brightnessPercent())>=5||Float.isNaN(appliedBrightness))requestRedraw();
        }
    };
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
    private RecipeReceiver receiver;
    private AlertDialog receiveDialog;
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
        sensors=(SensorManager)getSystemService(SENSOR_SERVICE);
        lightSensor=sensors==null?null:sensors.getDefaultSensor(Sensor.TYPE_LIGHT);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        ui = new AppUi(this, store.timers, store.shopping, store.settings);
        recipePrefs=getSharedPreferences("cook_recipe",MODE_PRIVATE);
        try{ui.restoreRecipe(Recipe.parse(recipePrefs.getString("recipe","")),recipePrefs.getInt("step",0));}
        catch(IllegalArgumentException ignored){}
        view = new DisplayView(this);
        view.bind(ui, this);
        root = new FrameLayout(this);
        root.addView(view, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        applyMusicSource();
        lights = new HomeAssistantLights(this, this::requestRedraw, this::configureLights);
        smartLife=new SmartLifeController(this,this::requestRedraw,this::setupSmartLife);
        tapo=new TapoController(this,this::requestRedraw);
        // Every connected app feeds one list; none replaces another.
        devices=new CombinedDevices(this::manageDevices,android.os.SystemClock::elapsedRealtime).add("sl",smartLife).add("tp",tapo).add("ha",lights);
        ui.setLights(devices);
        org.echoreborn.display.core.weather.LocalInfo localInfo=new org.echoreborn.display.core.weather.LocalInfo(store.homePreset);
        weather=new WeatherController(localInfo,this::requestRedraw);
        voice = new VoiceController(this, store, ui, this, this::requestRedraw,localInfo);
        ui.setVoice(voice);
        store.migrateWake();
        wake=new WakeController(this,ui::talk,this::requestRedraw);
        voice.attachWake(wake);
        setContentView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // After Android has ended the app, the old intent comes back; acting on it again would repeat an old share.
        if(savedInstanceState!=null)return;
        handleDebugExtras(getIntent());
        if(music==null||!music.account.callback(getIntent().getData()))handleRecipeShare(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDebugExtras(intent);
        if(music==null||!music.account.callback(intent.getData()))handleRecipeShare(intent);
    }

    @Override protected void onStart(){super.onStart();Recovery.visible=true;}
    @Override protected void onStop(){Recovery.visible=false;super.onStop();}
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
        ambientLux=Float.NaN;
        syncAmbientSensor();
        // Catch anything that finished while we were away, then re-sync alarms.
        store.completeDueAndSync();
        resumed=true;
        if(youtube!=null)youtube.start();
        if(music!=null)music.start();
        view.setActive(true);
        voice.foreground(true);
        weather.foreground(true,store.settings.homeTown);
    }

    @Override
    protected void onPause() {
        stopAmbientSensor();
        // Never leave the microphone streaming when the display is not in front.
        voice.foreground(false);
        weather.foreground(false,store.settings.homeTown);
        releaseRecipeSpeech();
        closeReceiver();
        resumed=false;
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
        float target=DeviceControls.effective(mode,brightnessPercent(),store.timers.anyRinging());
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
        boolean busy=!resumed||ui.screen()!=AppUi.Screen.HOME||!store.timers.isEmpty()||voice.state()!=org.echoreborn.display.core.assistant.LiveSession.State.OFF
            ||wake.enrolling()||open.stream().anyMatch(AlertDialog::isShowing)||receiver!=null||(youtube!=null&&youtube.youtube().alive())
            ||(music!=null&&music.track().playing)||ui.sinceTouched()<10*60_000L&&!now;
        if(!busy)Recovery.restart(this);
    }

    private void stopAmbientSensor(){
        if(sensorRegistered){sensors.unregisterListener(ambientListener);sensorRegistered=false;}
        ambientLux=Float.NaN;
    }
    private void syncAmbientSensor(){
        if(!store.settings.brightnessAuto){stopAmbientSensor();return;}
        if(lightSensor!=null&&!sensorRegistered){
            try{sensorRegistered=sensors.registerListener(ambientListener,lightSensor,1_000_000);}
            catch(RuntimeException ignored){sensorRegistered=false;}
        }
    }
    @Override public int brightnessPercent(){
        return store.settings.brightnessAuto?DeviceControls.adaptive(ui.palette().id,store.settings.nightBrightness,ambientLux):store.settings.manualBrightness;
    }
    @Override public boolean ambientBrightness(){return sensorRegistered&&Float.isFinite(ambientLux);}
    private AudioManager audio(){return (AudioManager)getSystemService(AUDIO_SERVICE);}
    @Override public int volumePercent(){
        try{AudioManager a=audio();return DeviceControls.percent(a.getStreamVolume(AudioManager.STREAM_MUSIC),a.getStreamMaxVolume(AudioManager.STREAM_MUSIC));}
        catch(RuntimeException e){return -1;}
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
            ui.setMusic(music);if(resumed)music.start();
        }else if(!spotify&&youtube==null){
            if(music!=null){music.destroy();music=null;}
            youtube=new YouTubeMusic(this,root,store,this::requestRedraw);
            ui.setMusic(youtube);if(resumed)youtube.start();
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
            .setPositiveButton(es?"Enviar desde el móvil":"Send from phone",(x,w)->receiveYouTubeKey())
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
    private void receiveYouTubeKey(){
        boolean es=ui.i18n().spanish;
        closeReceiver();
        try{
            InetAddress ip=RecipeReceiver.localAddress();
            if(ip==null)throw new IllegalStateException();
            final RecipeReceiver[] ref=new RecipeReceiver[1];
            RecipeReceiver r=RecipeReceiver.forKey(ip,text->{
                String key=text.trim();
                if(!org.echoreborn.display.core.music.YouTube.plausibleKey(key))throw new IllegalArgumentException("That does not look like a key. Copy the whole key and try again.");
                return ()->runOnUiThread(()->{if(receiver==ref[0])closeReceiver();tryYouTubeKey(key);});
            },()->runOnUiThread(()->{if(receiver==ref[0])closeReceiver();}));
            showReceiver(r,ref,es?"Enviar la clave":"Send the key",es);
        }catch(Exception e){closeReceiver();dialogs().setMessage(es?"Conecta primero el Echo a tu Wi-Fi.":"Connect this Echo to your home Wi-Fi first.").setPositiveButton("OK",null).show();}
    }
    private void tryYouTubeKey(String text){
        boolean es=ui.i18n().spanish;String key=text.trim();
        if(youtube==null)return;
        if(!org.echoreborn.display.core.music.YouTube.plausibleKey(key)){dialogs().setMessage(es?"No parece una clave. Cópiala entera.":"That does not look like a key. Copy the whole key.").setPositiveButton("OK",null).show();return;}
        android.widget.Toast.makeText(this,es?"Comprobando la clave…":"Checking the key…",android.widget.Toast.LENGTH_SHORT).show();
        youtube.checkKey(key,problem->{
            if(isFinishing()||isDestroyed()||youtube==null)return;
            if(problem.isEmpty()){store.setYouTubeKey(key);youtube.keyChanged();requestRedraw();return;}
            String why=problem.equals("offline")?(es?"No hay conexión con Google. Inténtalo otra vez.":"Could not reach Google. Try again.")
                :problem.contains("accessNotConfigured")||problem.contains("SERVICE_DISABLED")?(es?"La clave es válida, pero falta habilitar YouTube Data API v3 en ese proyecto. Tarda unos minutos en activarse.":"The key is real, but YouTube Data API v3 is not enabled for its project yet. It can take a few minutes after enabling.")
                :problem.contains("BLOCKED")?(es?"La clave está limitada a otro servicio. Permite YouTube Data API v3 en sus restricciones.":"The key is limited to something else. Allow YouTube Data API v3 in its restrictions.")
                :(es?"Google no aceptó la clave.":"Google did not accept the key.")+"\n\n"+problem;
            dialogs().setTitle("YouTube").setMessage(why).setPositiveButton("OK",null).show();
        });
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
        if(!ui.i18n().spanish)return status;
        switch(status){case "Ready":return "Listo";case "Off":return "Desactivado";case "Unavailable":return "No disponible";case "Paused":return "Pausado";default:return "Iniciando…";}
    }

    @Override public void configureWake(){
        boolean es=ui.i18n().spanish;
        dialogs().setTitle("Pepe")
            .setItems(new String[]{es?"Probar micrófono y Pepe":"Test microphone and Pepe",
                store.wakeEnabled()?(es?"Desactivar":"Turn off"):(es?"Activar":"Enable")},(d,i)->{
                if(i==0)testWake();
                else if(store.wakeEnabled()){store.setWakeEnabled(false);voice.refreshWake();requestRedraw();}
                else enablePepe();
            }).setNegativeButton(es?"Cerrar":"Close",null).show();
    }
    private void enablePepe(){
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},REQUEST_WAKE_MIC);return;
        }
        store.setWakeEnabled(true);voice.refreshWake();requestRedraw();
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
        if(result>=0&&recipeSpeech.speak(text,TextToSpeech.QUEUE_FLUSH,null,"cook-step")==TextToSpeech.SUCCESS)return;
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
            Recipe r=Recipe.parse(raw.toString());
            dialogs().setTitle(r.title).setMessage("Open this recipe on the display?")
                    .setPositiveButton("Open",(d,w)->ui.importRecipe(r)).setNegativeButton("Cancel",null).show();
        }catch(IllegalArgumentException e){dialogs().setMessage("Share a recipe in ECHO RECIPE 1 format.").setPositiveButton("OK",null).show();}
    }
    @Override public void receiveRecipe(){
        closeReceiver();
        try{
            InetAddress ip=RecipeReceiver.localAddress();
            if(ip==null)throw new IllegalStateException("Connect to your home Wi-Fi first.");
            final RecipeReceiver[] ref=new RecipeReceiver[1];
            RecipeReceiver r=new RecipeReceiver(ip,recipe->runOnUiThread(()->{
                if(receiver==ref[0]){closeReceiver();ui.importRecipe(recipe);}
            }),()->runOnUiThread(()->{if(receiver==ref[0])closeReceiver();}));
            showReceiver(r,ref,ui.i18n().spanish?"Recibir receta":"Receive recipe",ui.i18n().spanish);
        }catch(Exception e){closeReceiver();dialogs().setMessage("Unable to open recipe transfer. Check your Wi-Fi.").setPositiveButton("OK",null).show();}
    }
    private void showReceiver(RecipeReceiver r,RecipeReceiver[] ref,String title,boolean es){
        ref[0]=r;receiver=r;
        AlertDialog d=dialogs().setTitle(title)
              .setMessage((es?"Abre en tu móvil:":"Open on your phone:")+"\n"+r.address()+"\n\n"+(es?"Código: ":"One-time code: ")+r.pin()
                +"\n\n"+(es?"Solo Wi-Fi privado. Caduca en 5 minutos.":"Trusted home Wi-Fi only. Expires in 5 minutes."))
              .setNegativeButton(es?"Cancelar":"Cancel",null).create();
        receiveDialog=d;d.setOnDismissListener(di->{if(receiver==r)closeReceiver();});d.show();
        r.start();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->{if(receiver==r)closeReceiver();},300000);
    }
    private void closeReceiver(){
        RecipeReceiver r=receiver;receiver=null;if(r!=null)r.close();
        AlertDialog d=receiveDialog;receiveDialog=null;if(d!=null)d.dismiss();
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
            .setPositiveButton(es?"Centro de datos":"Choose region",(di,w)->chooseRegion(es));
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
            .setMessage(es?"Antes, en la app Tapo del móvil: Yo → Servicios de terceros → activa «Compatibilidad con terceros».\n\nDespués introduce aquí el correo y la contraseña de Tapo. La contraseña no se guarda; el Echo habla con las bombillas y enchufes por tu Wi-Fi."
                :"First, in the Tapo app on your phone: Me → Third-Party Services → turn on Third-Party Compatibility.\n\nThen enter your Tapo e-mail and password here. The password isn't kept, and this display talks to your bulbs and plugs over your own Wi-Fi.")
            .setPositiveButton(es?"Continuar":"Continue",(d,w)->tapoAccount(es))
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
        StringBuilder m=new StringBuilder();
        if(o.connected>0)m.append(es?"Conectados: ":"Connected: ").append(o.connected).append(".\n\n");
        if(o.needSwitch>0)m.append(es?o.needSwitch+" sin acceso local. Activa «Compatibilidad con terceros» en la app Tapo (si ya está activa, desactívala y vuelve a activarla) y busca otra vez.\n\n"
            :o.needSwitch+" found but locked. Turn on Third-Party Compatibility in the Tapo app (if it is already on, turn it off and on again), then look again.\n\n");
        if(o.refused>0)m.append(es?o.refused+" no aceptaron el correo o la contraseña. Revisa mayúsculas y minúsculas.\n\n":o.refused+" did not accept the e-mail or password. Check capital letters.\n\n");
        if(o.oldFirmware>0)m.append(es?o.oldFirmware+" necesitan actualizar el firmware en la app Tapo.\n\n":o.oldFirmware+" need a firmware update in the Tapo app first.\n\n");
        if(o.unreachable>0)m.append(es?o.unreachable+" no respondieron. Inténtalo otra vez.\n\n":o.unreachable+" did not respond. Try again.\n\n");
        if(m.length()==0)m.append(es?"No se encontró ningún dispositivo Tapo. Comprueba que están encendidos y en la misma red Wi-Fi que el Echo."
            :"No Tapo devices were found. Check they are powered on and use the same Wi-Fi network as this Echo.");
        requestRedraw();
        dialogs().setTitle("Tapo").setMessage(m.toString().trim()).setPositiveButton("OK",null).show();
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
                String now = "screen=" + ui.screen() + " voice=" + voice.state() + " error=[" + voice.error() + "] follow=" + voice.followUp() + " ringing=" + store.timers.anyRinging()
                        + " timers=[" + left + "] wake=" + wake.status() + " dialogs=" + open.stream().filter(AlertDialog::isShowing).count() + " music=" + (youtube == null ? "off" : youtube.youtube().alive() + "/" + youtube.youtube().problem());
                if (!now.equals(traced)) android.util.Log.i("EchoRebornTrace", now);
                traced = now;
                view.postDelayed(this, 100);
            }
        });
    }
    private String traced;

    private void handleDebugExtras(Intent intent) {
        boolean debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (!debuggable || intent == null || intent.getExtras() == null) return;
        if (intent.getBooleanExtra("reset", false)) {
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
        String video = intent.getStringExtra("youtube");
        String player = intent.getStringExtra("player");
        if (player != null) YouTubePlayerView.standIn(player);
        if (video != null && youtube != null) youtube.playForTest(video);
        String test = intent.getStringExtra("fault");
        if ("crash".equals(test)) view.postDelayed(() -> { throw new IllegalStateException("Test crash"); }, 300);
        if ("thread".equals(test)) new Thread(() -> { throw new IllegalStateException("Test crash"); }, "test").start();
        if ("draw".equals(test)) { view.fault = true; requestRedraw(); }
        if (intent.hasExtra("alarmLevel")) try { audio().setStreamVolume(AudioManager.STREAM_ALARM, intent.getIntExtra("alarmLevel", 1), 0); } catch (RuntimeException ignored) { }
        if (intent.getBooleanExtra("refresh", false)) view.postDelayed(() -> refreshOvernight(true), 500);
        if (intent.getBooleanExtra("trace", false)) trace();
        if (intent.hasExtra("wake")) { store.setWakeEnabled(intent.getBooleanExtra("wake", false)); }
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
