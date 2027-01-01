package org.echoreborn.display;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import org.echoreborn.display.core.settings.Settings;
import org.echoreborn.display.core.shopping.ShoppingList;
import org.echoreborn.display.core.timers.TimerBook;

import java.util.ArrayList;
import java.util.List;

/**
 * Process-wide source of truth for timers, the shopping list and settings.
 * The activity, alarm receiver and ring service all share this instance, so
 * there is never a second in-memory copy to overwrite. Main thread only.
 */
final class Store {
    interface Listener { void onStoreChanged(); }

    private static Store instance;

    final TimerBook timers;
    final ShoppingList shopping;
    final Settings settings;
    final org.echoreborn.display.core.weather.LocalInfo.HomePreset homePreset;
    private final Context app;
    private final SharedPreferences prefs;
    /** Kept apart from other state; app data is excluded from backup (allowBackup=false). */
    private final SharedPreferences secrets;
    private final List<Listener> listeners = new ArrayList<>();

    static synchronized Store get(Context context) {
        if (instance == null) instance = new Store(context.getApplicationContext());
        return instance;
    }

    /** Wall clock minus time since start-up. It only moves when the clock is corrected. */
    private long clockOffset;

    private Store(Context app) {
        this.app = app;
        Recovery.install(app);
        this.prefs = app.getSharedPreferences("echo_reborn", Context.MODE_PRIVATE);
        this.secrets = app.getSharedPreferences("echo_reborn_secrets", Context.MODE_PRIVATE);
        this.timers = TimerBook.decode(prefs.getString("timers", null));
        this.shopping = ShoppingList.decode(prefs.getString("shopping", null));
        this.settings = Settings.decode(prefs.getString("settings", null));
        org.echoreborn.display.core.weather.LocalInfo.HomePreset preset=null;
        try(java.io.InputStream in=app.getAssets().open("household-home.json");
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
            byte[] buf=new byte[512];int n;
            while((n=in.read(buf))!=-1){if(out.size()+n>4096)throw new java.io.IOException();out.write(buf,0,n);}
            preset=org.echoreborn.display.core.weather.LocalInfo.HomePreset.parse(out.toString("UTF-8"));
        }catch(java.io.IOException ignored){}
        this.homePreset=preset;
        // Once: 3.8 Live was only ever the default, and it cannot use the British and Spanish voices.
        if(!prefs.getBoolean("regional_voices",false)){
            SharedPreferences.Editor once=prefs.edit().putBoolean("regional_voices",true);
            if(settings.assistantModel==0){settings.assistantModel=2;once.putString("settings",settings.encode());}
            once.apply();
        }
        // Do not overwrite an explicitly chosen town, even in a newly personalized update.
        if(preset!=null&&!prefs.getBoolean("household_preset_applied",false)){
            if(settings.homeTown.isEmpty())settings.homeTown=preset.town;
            prefs.edit().putBoolean("household_preset_applied",true).putString("settings",settings.encode()).apply();
        }
        // The app may have been started by the correction itself; compare with what was last known since this boot.
        long offset = System.currentTimeMillis() - SystemClock.elapsedRealtime();
        clockOffset = prefs.getInt("clock_boot", -1) == boot() ? prefs.getLong("clock_offset", offset) : offset;
        prefs.edit().putInt("clock_boot", boot()).putLong("clock_offset", clockOffset).apply();
    }

    private int boot() { return android.provider.Settings.Global.getInt(app.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, 0); }

    /**
     * An Echo has no battery-backed clock, so the time can jump years when the
     * network supplies it. Running countdowns keep the time they had left.
     */
    void checkClock() {
        long up = SystemClock.elapsedRealtime(), offset = System.currentTimeMillis() - up, was = clockOffset;
        if (Math.abs(offset - was) < 1500) return;
        clockOffset = offset;
        prefs.edit().putInt("clock_boot", boot()).putLong("clock_offset", offset).apply();
        if (timers.clockChanged(up + was, up + offset)) saveTimers();
    }

    void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }

    void removeListener(Listener l) { listeners.remove(l); }

    /**
     * Persists timers synchronously (a lost timer is worse than a few ms of
     * disk I/O), reschedules alarms and starts/stops the alarm sound.
     */
    void saveTimers() {
        prefs.edit().putString("timers", timers.encode()).commit();
        TimerAlarms.sync(app, timers);
        TimerRingService.sync(app, timers);
        notifyListeners();
    }

    void saveShopping() {
        prefs.edit().putString("shopping", shopping.encode()).apply();
        notifyListeners();
    }

    void saveSettings() {
        prefs.edit().putString("settings", settings.encode()).apply();
        notifyListeners();
    }

    /** Pepe's voice for a language, "" until one is chosen. Kept, so he never changes by himself. */
    String voice(boolean spanish) { return prefs.getString(spanish ? "voice_es" : "voice_en", ""); }
    String voiceName(boolean spanish) { return prefs.getString(spanish ? "voice_es_name" : "voice_en_name", ""); }
    void saveVoice(boolean spanish, String id, String name) {
        String k = spanish ? "voice_es" : "voice_en";
        prefs.edit().putString(k, id).putString(k + "_name", name).remove(k + "_level").apply();
    }
    /** How loud this voice usually is, in decibels; 0 until he has been heard. */
    float voiceLevel(boolean spanish) { return prefs.getFloat(spanish ? "voice_es_level" : "voice_en_level", 0); }
    void saveVoiceLevel(boolean spanish, float db) {
        if (Math.abs(db - voiceLevel(spanish)) >= .5f) prefs.edit().putFloat(spanish ? "voice_es_level" : "voice_en_level", db).apply();
    }
    /** The language last spoken with Pepe: a good guess for the next conversation. */
    boolean spokeSpanish(boolean otherwise) { return prefs.getBoolean("spoke_spanish", otherwise); }
    void saveSpokeSpanish(boolean spanish) { if (!prefs.contains("spoke_spanish") || prefs.getBoolean("spoke_spanish", false) != spanish) prefs.edit().putBoolean("spoke_spanish", spanish).apply(); }

    String geminiKey() {
        return secrets.getString("gemini_key", "");
    }

    void setGeminiKey(String key) {
        secrets.edit().putString("gemini_key", key == null ? "" : key.trim()).apply();
        notifyListeners();
    }

    /** A search-only key for YouTube; kept with the other secrets and never shown. */
    String youTubeKey() { return secrets.getString("youtube_key", ""); }
    void setYouTubeKey(String key) { secrets.edit().putString("youtube_key", key == null ? "" : key.trim()).apply(); }
    String radioStations() { return prefs.getString("radio_stations", ""); }
    void saveRadioStations(String value) { prefs.edit().putString("radio_stations", value).apply(); }
    String youTubeRecent() { return prefs.getString("youtube_recent", ""); }
    void saveYouTubeRecent(String value) { prefs.edit().putString("youtube_recent", value).apply(); }

    String youTubePlaylists() { return prefs.getString("youtube_playlists", ""); }
    void saveYouTubePlaylists(String value) { prefs.edit().putString("youtube_playlists", value).apply(); }
    String youTubeFavourites() { return prefs.getString("youtube_favourites", ""); }
    void saveYouTubeFavourites(String value) { prefs.edit().putString("youtube_favourites", value).apply(); }

    String lyricTiming() { return prefs.getString("lyric_timing", ""); }
    void saveLyricTiming(String value) { prefs.edit().putString("lyric_timing", value).apply(); }

    // Preserve the opt-in, but erase obsolete Jarvis voice templates on migration.
    boolean wakeEnabled(){return prefs.getBoolean("wake_enabled",false);}
    void setWakeEnabled(boolean value){prefs.edit().putBoolean("wake_enabled",value).apply();}
    /** The light sensor has shown light on this device, so a dark reading can be believed. */
    boolean lightSeen(){return prefs.getBoolean("light_seen",false);}
    void setLightSeen(){prefs.edit().putBoolean("light_seen",true).apply();}
    void migrateWake(){
        if(prefs.getBoolean("pepe_migrated",false))return;
        secrets.edit().remove("wake_templates").remove("wake_key_enc").apply();
        try{
            java.security.KeyStore ks=java.security.KeyStore.getInstance("AndroidKeyStore");ks.load(null);
            if(ks.containsAlias("echo_jarvis_wake"))ks.deleteEntry("echo_jarvis_wake");
        }catch(Exception ignored){}
        settings.wakeSensitivity=1; // New classifier starts at the validated threshold.
        saveSettings();
        prefs.edit().putBoolean("pepe_migrated",true).apply();
    }

    /** Masked hint for the settings screen; never the key itself. */
    String geminiKeyHint() {
        String k = geminiKey();
        if (k.isEmpty()) return "";
        return "••••" + (k.length() > 8 ? k.substring(k.length() - 4) : "");
    }

    /** Marks due timers as finished; used by the alarm and boot receivers. */
    void completeDueAndSync() {
        checkClock();
        timers.completeDue(System.currentTimeMillis());
        saveTimers();
    }

    private void notifyListeners() {
        for (Listener l : new ArrayList<>(listeners)) l.onStoreChanged();
    }
}
