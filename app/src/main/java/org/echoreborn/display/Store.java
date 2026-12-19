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

    // Use the Android Keystore for the optional wake credential, never a repository secret.
    private String cachedWakeKey;
    String wakeKey() {
        if(cachedWakeKey==null)cachedWakeKey=readWakeKey();
        return cachedWakeKey;
    }
    private String readWakeKey() {
        try {
            String blob=secrets.getString("wake_key_enc","");
            if(blob.isEmpty())return "";
            byte[] bytes=android.util.Base64.decode(blob,android.util.Base64.NO_WRAP);
            javax.crypto.Cipher c=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            c.init(javax.crypto.Cipher.DECRYPT_MODE,wakeSecret(),new javax.crypto.spec.GCMParameterSpec(128,bytes,0,12));
            return new String(c.doFinal(bytes,12,bytes.length-12),java.nio.charset.StandardCharsets.UTF_8);
        } catch(Exception ignored){return "";}
    }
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
    boolean setWakeKey(String raw) {
        try {
            String key=raw.trim();
            if(key.isEmpty()){secrets.edit().remove("wake_key_enc").apply();cachedWakeKey="";return true;}
            javax.crypto.Cipher c=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            c.init(javax.crypto.Cipher.ENCRYPT_MODE,wakeSecret());
            byte[] encrypted=c.doFinal(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)),iv=c.getIV();
            if(iv.length!=12)return false;
            byte[] blob=new byte[iv.length+encrypted.length];
            System.arraycopy(iv,0,blob,0,iv.length);System.arraycopy(encrypted,0,blob,iv.length,encrypted.length);
            secrets.edit().putString("wake_key_enc",android.util.Base64.encodeToString(blob,android.util.Base64.NO_WRAP)).apply();
            cachedWakeKey=key;return true;
        }catch(Exception ignored){return false;}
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
