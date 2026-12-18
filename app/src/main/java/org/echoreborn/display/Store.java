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
