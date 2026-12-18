package org.echoreborn.display;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Receives timer alarms, plus boot / app-update / clock-change broadcasts.
 * In every case: complete anything now due (so timers that finished while
 * the device was off ring on boot) and reschedule the rest.
 */
public final class TimerAlarmReceiver extends BroadcastReceiver {
    static final String ACTION_TIMER_DUE = "org.echoreborn.display.TIMER_DUE";

    @Override
    public void onReceive(Context context, Intent intent) {
        Store.get(context).completeDueAndSync();
    }
}
