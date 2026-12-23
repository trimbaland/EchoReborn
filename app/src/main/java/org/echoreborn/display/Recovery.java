package org.echoreborn.display;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Process;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Keeps a wall display alive. After an unexpected failure it notes what
 * happened, privately on the device, and starts the app again; timers and lists
 * are already saved. If failures keep repeating it stops trying, so a permanent
 * fault cannot become an endless loop.
 */
final class Recovery implements Thread.UncaughtExceptionHandler {
    private static final String TAG = "EchoRebornRecovery";
    private static final long WINDOW_MS = 10 * 60_000L;
    private static final int LIMIT = 3;
    /** The display is in front, so it is worth bringing back. */
    static volatile boolean visible;
    private static boolean installed;

    private final Context app;
    private final Thread.UncaughtExceptionHandler system;

    private Recovery(Context app, Thread.UncaughtExceptionHandler system) { this.app = app; this.system = system; }

    static synchronized void install(Context context) {
        if (installed) return;
        installed = true;
        Thread.setDefaultUncaughtExceptionHandler(new Recovery(context.getApplicationContext(), Thread.getDefaultUncaughtExceptionHandler()));
    }
    private static SharedPreferences notes(Context c) { return c.getSharedPreferences("echo_reborn_problems", Context.MODE_PRIVATE); }

    /** Failure text without anything that looks like a key or token. */
    static String describe(Throwable e) {
        String trace = Log.getStackTraceString(e);
        if (trace.isEmpty()) trace = String.valueOf(e);
        trace = trace.replaceAll("(?i)(key|token|secret|password)=[^&\\s]+", "$1=…").replaceAll("AIza[0-9A-Za-z_-]+", "…").replaceAll("(?i)bearer\\s+\\S+", "…");
        return trace.length() > 3000 ? trace.substring(0, 3000) : trace;
    }
    static void note(Context c, String where, Throwable e) {
        Log.e(TAG, where, e);
        try { notes(c).edit().putLong("at", System.currentTimeMillis()).putString("where", where).putString("what", describe(e)).commit(); }
        catch (RuntimeException ignored) { /* never fail while reporting a failure */ }
    }
    /** One or two lines for the device check, or "" when nothing has gone wrong. */
    static String last(Context c) {
        SharedPreferences p = notes(c);
        long at = p.getLong("at", 0);
        if (at == 0) return "";
        String[] lines = p.getString("what", "").split("\n");
        StringBuilder s = new StringBuilder(new SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(new Date(at))).append(" · ").append(p.getString("where", "")).append('\n').append(lines[0].trim());
        // The first line of our own code says where to look.
        for (String l : lines) if (l.contains("at org.echoreborn")) { s.append('\n').append(l.trim()); break; }
        return s.length() > 400 ? s.substring(0, 400) : s.toString();
    }

    /** Starts the app again in a fresh process. Everything worth keeping is already saved. */
    static void restart(Context c) {
        c.startActivity(new Intent(c.getApplicationContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        Process.killProcess(Process.myPid());
        System.exit(0);
    }

    @Override public void uncaughtException(Thread t, Throwable e) {
        boolean again = false;
        try {
            note(app, "Stopped in " + t.getName(), e);
            SharedPreferences p = notes(app);
            long now = System.currentTimeMillis(), first = p.getLong("window", 0);
            int count = now >= first && now - first < WINDOW_MS ? p.getInt("restarts", 0) : 0;
            again = visible && count < LIMIT;
            p.edit().putLong("window", count == 0 ? now : first).putInt("restarts", count + 1).commit();
            if (again) app.startActivity(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        } catch (Throwable worse) { again = false; }
        if (!again && system != null) { system.uncaughtException(t, e); return; }
        Process.killProcess(Process.myPid());
        System.exit(10);
    }
}
