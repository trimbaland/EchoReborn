package org.echoreborn.display;

import android.app.Activity;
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
    private float systemBrightnessHint=0.5f;
    private int appliedBackground;
    private org.echoreborn.display.core.theme.DisplayCare.Mode appliedCareMode;
    private AlertDialog dialog;
    private VoiceController voice;
    private WakeController wake;
    private SpotifyMusic music;
    private HomeAssistantLights lights;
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
        ui = new AppUi(this, store.timers, store.shopping, store.settings);
        recipePrefs=getSharedPreferences("cook_recipe",MODE_PRIVATE);
        try{ui.restoreRecipe(Recipe.parse(recipePrefs.getString("recipe","")),recipePrefs.getInt("step",0));}
        catch(IllegalArgumentException ignored){}
        view = new DisplayView(this);
        view.bind(ui, this);
        music = new SpotifyMusic(this, this::requestRedraw);
        ui.setMusic(music);
        lights = new HomeAssistantLights(this, this::requestRedraw, this::configureLights);
        ui.setLights(lights);
        voice = new VoiceController(this, store, ui, this, this::requestRedraw);
        ui.setVoice(voice);
        wake=new WakeController(this,ui::talk,this::requestRedraw);
        voice.attachWake(wake);
        setContentView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        handleDebugExtras(getIntent());
        handleRecipeShare(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDebugExtras(intent);
        handleRecipeShare(intent);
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
        // Catch anything that finished while we were away, then re-sync alarms.
        store.completeDueAndSync();
        music.start();
        view.setActive(true);
        voice.foreground(true);
    }

    @Override
    protected void onPause() {
        // Never leave the microphone streaming when the display is not in front.
        voice.foreground(false);
        releaseRecipeSpeech();
        closeReceiver();
        music.stop();
        view.setActive(false);
        store.removeListener(this);
        unregisterReceiver(clockChanges);
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        super.onPause();
    }

    @Override protected void onDestroy() {
        releaseRecipeSpeech();
        music.destroy();
        lights.close();
        wake.close();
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
        if (!ui.onBack()) super.onBackPressed();
    }

    // ------------------------------------------------------------ brightness

    /** Night theme dims the actual backlight, not just the colours. */
    @Override
    public void onFrameDrawn() {
        Palette p = ui.palette();
        org.echoreborn.display.core.theme.DisplayCare.Mode mode=ui.displayMode();
        // Read a system setting only on entry into dim mode, not once per clock/timer frame.
        if(mode==org.echoreborn.display.core.theme.DisplayCare.Mode.DIM && (mode!=appliedCareMode || Float.isNaN(appliedBrightness))){
            try{systemBrightnessHint=android.provider.Settings.System.getInt(getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS,128)/255f;}
            catch(RuntimeException ignored){systemBrightnessHint=0.5f;}
        }
        float target=org.echoreborn.display.core.theme.DisplayCare.brightness(mode,p.id==Palette.NIGHT,
                store.settings.nightBrightness,systemBrightnessHint,store.timers.anyRinging());
        appliedCareMode=mode;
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

    // ------------------------------------------------------------ AppUi.Host

    @Override public long now() { return System.currentTimeMillis(); }
    @Override public long elapsed() { return android.os.SystemClock.elapsedRealtime(); }

    @Override public void timersChanged() { store.saveTimers();voice.refreshWake(); }

    @Override public void shoppingChanged() { store.saveShopping(); }

    @Override public void settingsChanged() {
        store.saveSettings();
        voice.refreshWake();
        appliedBrightness = Float.NaN;
    }

    @Override public void requestRedraw() { view.invalidate(); }

    @Override public boolean systemUses24h() { return android.text.format.DateFormat.is24HourFormat(this); }

    @Override public boolean systemSpanish() { return "es".equals(Locale.getDefault().getLanguage()); }

    @Override
    public void requestText(String title, String hint, String initial, AppUi.TextCallback cb) {
        showTextDialog(title, hint, initial, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, cb);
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
        boolean trained=!store.wakeTemplates().isEmpty();
        String[] options=trained?new String[]{es?"Probar Jarvis":"Test wake word",es?"Añadir voz":"Add voice",
                    store.wakeEnabled()?(es?"Desactivar":"Turn off"):(es?"Activar":"Enable"),es?"Borrar voces":"Forget voices"}
                :new String[]{es?"Entrenar Jarvis":"Teach Jarvis"};
        new AlertDialog.Builder(this).setTitle("Jarvis")
            .setItems(options,(d,i)->{
                if(!trained||i==1)trainWake();
                else if(i==0)testWake();
                else if(i==2){store.setWakeEnabled(!store.wakeEnabled());voice.refreshWake();requestRedraw();}
                else new AlertDialog.Builder(this).setTitle(es?"Borrar voces guardadas?":"Forget saved voices?")
                    .setPositiveButton(es?"Borrar":"Forget",(dd,w)->{wake.disarm();store.saveWakeTemplates(new java.util.ArrayList<>());requestRedraw();})
                    .setNegativeButton(es?"Cancelar":"Cancel",null).show();
            }).setNegativeButton(es?"Cerrar":"Close",null).show();
    }
    private void testWake(){
        if(!voice.canEnrolWake())return;
        boolean es=ui.i18n().spanish;
        AlertDialog test=new AlertDialog.Builder(this).setTitle(es?"Probar Jarvis":"Test wake word")
            .setMessage(es?"Preparando micrófono…":"Preparing microphone…")
            .setNegativeButton(es?"Cerrar":"Close",(d,w)->wake.disarm()).create();
        test.setOnCancelListener(d->wake.disarm());
        test.show();
        wake.test(store.wakeTemplates(),store.settings.wakeSensitivity,new WakeController.WakeTest(){
            long lastResult;
            public void feedback(String message){
                if(!test.isShowing())return;
                String text;
                switch(message){
                    case "matched":lastResult=android.os.SystemClock.elapsedRealtime();text=es?"✓ Jarvis reconocido.":"✓ Jarvis recognised.";break;
                    case "missed":lastResult=android.os.SystemClock.elapsedRealtime();text=es?"Voz detectada, pero no coincidió.":"Speech detected, but the word didn't match.";break;
                    case "sound":if(android.os.SystemClock.elapsedRealtime()-lastResult<3000)return;text=es?"Micrófono: sonido detectado.":"Microphone: sound detected.";break;
                    default:text=es?"Micrófono listo.":"Microphone ready.";
                }
                test.setMessage(text+"\n\n"+(es?"Di Jarvis desde tu distancia habitual y haz una pausa.":"Say Jarvis from your usual distance, then pause."));
            }
            public void finished(String error){
                if(test.isShowing())test.dismiss();
                if(error!=null&&!error.equals("Cancelled")&&!isFinishing()&&!isDestroyed())
                    new AlertDialog.Builder(MainActivity.this).setMessage(error).setPositiveButton("OK",null).show();
                voice.refreshWake();requestRedraw();
            }
        });
    }
    private void trainWake(){
        boolean es=ui.i18n().spanish;
        if(!voice.canEnrolWake()){
            new AlertDialog.Builder(this).setMessage(es?"Espera a que termine Jarvis.":"Wait until Jarvis has finished speaking.").setPositiveButton("OK",null).show();return;
        }
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},REQUEST_WAKE_MIC);return;
        }
        if(store.wakeTemplates().size()>=org.echoreborn.display.core.wake.LocalKeyword.MAX_TEMPLATES){
            new AlertDialog.Builder(this).setMessage(es?"Límite de voces alcanzado. Borra las voces para empezar de nuevo.":"Three voice profiles saved. Forget voices to start again.").setPositiveButton("OK",null).show();return;
        }
        AlertDialog progress=new AlertDialog.Builder(this).setTitle("Jarvis")
            .setMessage(es?"Preparando micrófono…":"Preparing microphone…")
            .setPositiveButton(es?"Grabar muestra":"Record sample",null)
            .setNegativeButton(es?"Cancelar":"Cancel",(d,w)->wake.disarm()).create();
        progress.setOnCancelListener(d->wake.disarm());
        progress.show();
        android.widget.Button record=progress.getButton(AlertDialog.BUTTON_POSITIVE);
        record.setEnabled(false);
        record.setOnClickListener(v->{record.setEnabled(false);progress.setMessage(es?"Preparando…":"Get ready…");wake.recordSample();});
        wake.enrol(new WakeController.Enrolment(){
            @Override public void progress(int count,String feedback){
                if(!progress.isShowing())return;
                String prefix="";
                if("no_clear_sample".equals(feedback))prefix=es?"No se detectó una palabra clara. Acércate al micrófono.\n":"No clear word detected. Try closer to the microphone.\n";
                else if("mismatch".equals(feedback))prefix=es?"La muestra no coincide. Repite el mismo sonido.\n":"That sample didn't match. Say Jarvis the same way.\n";
                else if(count>0)prefix=es?"Guardado.\n":"Sample accepted.\n";
                progress.setMessage(prefix+(es?"Pulsa Grabar muestra. Di Jarvis una vez cuando aparezca el aviso. ":"Tap Record sample. Say Jarvis once when prompted. ")+(count+1)+" / 3");
                record.setEnabled(true);
            }
            @Override public void recording(int count,String level){
                if(!progress.isShowing())return;
                String indicator=level.isEmpty()?"":("\n"+(es?"Micrófono: ":"Microphone: ")+(level.equals("strong")?(es?"voz detectada":"voice detected"):level.equals("low")?(es?"bajo":"low"):(es?"silencio":"quiet")));
                progress.setMessage((es?"Di Jarvis ahora. ":"Say Jarvis now. ")+(count+1)+" / 3"+indicator);
            }
            @Override public void finished(java.util.List<float[][]> examples,String error){
                if(progress.isShowing())progress.dismiss();
                if(isFinishing()||isDestroyed())return;
                if(error==null){
                    java.util.List<float[][]> saved=store.wakeTemplates();saved.addAll(examples);
                    if(!store.saveWakeTemplates(saved))error="Could not save voice profiles";
                }
                if(error!=null&&!"Cancelled".equals(error))new AlertDialog.Builder(MainActivity.this).setMessage(error).setPositiveButton("OK",null).show();
                voice.refreshWake();requestRedraw();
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
        new AlertDialog.Builder(this).setMessage(es?"No hay una voz española disponible. Instala la voz de texto a voz o usa Gemini.":"No English text-to-speech voice is available. Install a TTS voice or use Gemini.").setPositiveButton("OK",null).show();
    }
    private void handleRecipeShare(Intent intent){
        if(intent==null||!Intent.ACTION_SEND.equals(intent.getAction()))return;
        CharSequence raw=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if(raw==null)return;
        try{
            Recipe r=Recipe.parse(raw.toString());
            new AlertDialog.Builder(this).setTitle(r.title).setMessage("Open this recipe on the display?")
                    .setPositiveButton("Open",(d,w)->ui.importRecipe(r)).setNegativeButton("Cancel",null).show();
        }catch(IllegalArgumentException e){new AlertDialog.Builder(this).setMessage("Share a recipe in ECHO RECIPE 1 format.").setPositiveButton("OK",null).show();}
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
            ref[0]=r;receiver=r;
            boolean es=ui.i18n().spanish;
            AlertDialog d=new AlertDialog.Builder(this).setTitle(es?"Recibir receta":"Receive recipe")
                  .setMessage((es?"Abre en tu móvil:":"Open on your phone:")+"\n"+r.address()+"\n\n"+(es?"Código: ":"One-time code: ")+r.pin()
                    +"\n\n"+(es?"Solo Wi-Fi privado. Caduca en 5 minutos.":"Trusted home Wi-Fi only. Expires in 5 minutes."))
                  .setNegativeButton(es?"Cancelar":"Cancel",null).create();
            receiveDialog=d;d.setOnDismissListener(di->{if(receiver==r)closeReceiver();});d.show();
            r.start();
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->{if(receiver==r)closeReceiver();},300000);
        }catch(Exception e){closeReceiver();new AlertDialog.Builder(this).setMessage("Unable to open recipe transfer. Check your Wi-Fi.").setPositiveButton("OK",null).show();}
    }
    private void closeReceiver(){
        RecipeReceiver r=receiver;receiver=null;if(r!=null)r.close();
        AlertDialog d=receiveDialog;receiveDialog=null;if(d!=null)d.dismiss();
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
                        new AlertDialog.Builder(this).setMessage(es?"Usa HTTPS o una dirección local privada.":"Use HTTPS or a private local network address.").setPositiveButton("OK",null).show();
                        return;
                    }
                    Runnable tokenEntry=()->showTextDialog(es?"Token de acceso de Home Assistant":"Home Assistant access token",
                            es?"Crea el token en tu perfil de HA":"Create a long-lived token in your HA profile","",
                            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                            secret->lights.connect(url,secret));
                    if(url.toLowerCase(Locale.ROOT).startsWith("http:")) {
                        new AlertDialog.Builder(this).setTitle(es?"Red local sin cifrar":"Unencrypted local connection")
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
            if(results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)view.post(this::trainWake);
            else requestRedraw();
        }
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
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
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
