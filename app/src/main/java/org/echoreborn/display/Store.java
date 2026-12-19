package org.echoreborn.display;

import android.content.Context;
import android.content.SharedPreferences;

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

    private Store(Context app) {
        this.app = app;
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
        // Do not overwrite an explicitly chosen town, even in a newly personalized update.
        if(preset!=null&&!prefs.getBoolean("household_preset_applied",false)){
            if(settings.homeTown.isEmpty())settings.homeTown=preset.town;
            prefs.edit().putBoolean("household_preset_applied",true).putString("settings",settings.encode()).apply();
        }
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

    String geminiKey() {
        return secrets.getString("gemini_key", "");
    }

    void setGeminiKey(String key) {
        secrets.edit().putString("gemini_key", key == null ? "" : key.trim()).apply();
        notifyListeners();
    }

    // Local keyword feature templates only (no recordings). Encrypted at rest using Keystore.
    private List<float[][]> cachedTemplates;
    List<float[][]> wakeTemplates() {
        if(cachedTemplates==null){
            try{
                String encoded=secrets.getString("wake_templates","");
                if(encoded.isEmpty()){cachedTemplates=new ArrayList<>();return new ArrayList<>();}
                byte[] bytes=android.util.Base64.decode(encoded,android.util.Base64.NO_WRAP);
                javax.crypto.Cipher c=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
                c.init(javax.crypto.Cipher.DECRYPT_MODE,wakeSecret(),new javax.crypto.spec.GCMParameterSpec(128,bytes,0,12));
                cachedTemplates=org.echoreborn.display.core.wake.LocalKeyword.decode(c.doFinal(bytes,12,bytes.length-12));
            }catch(Exception e){cachedTemplates=new ArrayList<>();}
        }
        return new ArrayList<>(cachedTemplates);
    }
    boolean wakeEnabled(){return prefs.getBoolean("wake_enabled",false)&&!wakeTemplates().isEmpty();}
    void setWakeEnabled(boolean value){prefs.edit().putBoolean("wake_enabled",value).apply();}
    private javax.crypto.SecretKey wakeSecret() throws Exception {
        java.security.KeyStore ks=java.security.KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(!ks.containsAlias("echo_jarvis_wake")){
            javax.crypto.KeyGenerator g=javax.crypto.KeyGenerator.getInstance("AES","AndroidKeyStore");
            g.init(new android.security.keystore.KeyGenParameterSpec.Builder("echo_jarvis_wake",
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT|android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE).build());
            g.generateKey();
        }
        return (javax.crypto.SecretKey)ks.getKey("echo_jarvis_wake",null);
    }
    boolean saveWakeTemplates(List<float[][]> samples) {
        try{
            if(samples.isEmpty()){secrets.edit().remove("wake_templates").remove("wake_key_enc").apply();cachedTemplates=new ArrayList<>();setWakeEnabled(false);return true;}
            byte[] data=org.echoreborn.display.core.wake.LocalKeyword.encode(samples);
            javax.crypto.Cipher c=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");c.init(javax.crypto.Cipher.ENCRYPT_MODE,wakeSecret());
            byte[] encrypted=c.doFinal(data),iv=c.getIV();if(iv.length!=12)return false;
            byte[] blob=new byte[12+encrypted.length];System.arraycopy(iv,0,blob,0,12);System.arraycopy(encrypted,0,blob,12,encrypted.length);
            secrets.edit().putString("wake_templates",android.util.Base64.encodeToString(blob,android.util.Base64.NO_WRAP)).remove("wake_key_enc").apply();
            cachedTemplates=new ArrayList<>(samples);setWakeEnabled(true);return true;
        }catch(Exception e){return false;}
    }

    /** Masked hint for the settings screen; never the key itself. */
    String geminiKeyHint() {
        String k = geminiKey();
        if (k.isEmpty()) return "";
        return "••••" + (k.length() > 8 ? k.substring(k.length() - 4) : "");
    }

    /** Marks due timers as finished; used by the alarm and boot receivers. */
    void completeDueAndSync() {
        timers.completeDue(System.currentTimeMillis());
        saveTimers();
    }

    private void notifyListeners() {
        for (Listener l : new ArrayList<>(listeners)) l.onStoreChanged();
    }
}
