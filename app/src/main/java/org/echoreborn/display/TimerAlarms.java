package org.echoreborn.display;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.echoreborn.display.core.timers.NamedTimer;
import org.echoreborn.display.core.timers.TimerBook;

/**
 * Schedules one exact alarm per running timer using
 * {@link AlarmManager#setAlarmClock}, which fires on time through Doze and
 * needs no special permission at targetSdk 30. Timers therefore complete even
 * if the screen is off or the app process has been killed.
 */
final class TimerAlarms {
    private TimerAlarms() {}

    static void sync(Context ctx, TimerBook book) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        SharedPreferences prefs = ctx.getSharedPreferences("echo_reborn_alarms", Context.MODE_PRIVATE);

        // Cancel everything we scheduled previously.
        String previous = prefs.getString("ids", "");
        if (!previous.isEmpty()) {
            for (String s : previous.split(",")) {
                try {
                    am.cancel(operation(ctx, Integer.parseInt(s)));
                } catch (NumberFormatException ignored) { }
            }
        }

        StringBuilder ids = new StringBuilder();
        PendingIntent show = PendingIntent.getActivity(ctx, 0,
                new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        for (NamedTimer t : book.all()) {
            if (t.state != NamedTimer.State.RUNNING) continue;
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(t.endAtMs, show), operation(ctx, t.id));
            if (ids.length() > 0) ids.append(',');
            ids.append(t.id);
        }
        prefs.edit().putString("ids", ids.toString()).apply();
    }

    private static PendingIntent operation(Context ctx, int timerId) {
        Intent i = new Intent(ctx, TimerAlarmReceiver.class)
                .setAction(TimerAlarmReceiver.ACTION_TIMER_DUE)
                .putExtra("id", timerId);
        return PendingIntent.getBroadcast(ctx, timerId, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
