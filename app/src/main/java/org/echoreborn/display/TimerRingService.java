package org.echoreborn.display;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import org.echoreborn.display.core.timers.NamedTimer;
import org.echoreborn.display.core.timers.TimerBook;

/**
 * Plays the alarm while any timer is ringing. Runs as a foreground service so
 * the sound continues with the screen off or another app in front, and posts
 * a full-screen notification that brings the display forward.
 *
 * Sound uses the alarm stream and stops by itself after {@link #MAX_RING_MS}
 * so an unattended kitchen does not ring forever; the on-screen alert stays
 * until dismissed.
 */
public final class TimerRingService extends Service {
    static final String ACTION_START = "org.echoreborn.display.RING_START";
    static final String ACTION_STOP = "org.echoreborn.display.RING_STOP";
    private static final String CHANNEL = "timers";
    private static final int NOTIFICATION_ID = 1;
    private static final long MAX_RING_MS = 5 * 60_000L;

    private static boolean running;

    private MediaPlayer player;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable silence = this::stopSound;

    /** Starts or stops the service to match whether anything is ringing. */
    static void sync(Context ctx, TimerBook book) {
        if (book.anyRinging()) {
            Intent i = new Intent(ctx, TimerRingService.class).setAction(ACTION_START);
            ctx.startForegroundService(i);
        } else if (running) {
            ctx.stopService(new Intent(ctx, TimerRingService.class));
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        running = true;
        String action = intent == null ? ACTION_START : intent.getAction();
        Store store = Store.get(this);
        if (ACTION_STOP.equals(action)) {
            // Must call startForeground before stopping when started via startForegroundService.
            startForeground(NOTIFICATION_ID, buildNotification(store.timers));
            store.timers.acknowledgeAll();
            store.saveTimers();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!store.timers.anyRinging()) {
            startForeground(NOTIFICATION_ID, buildNotification(store.timers));
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIFICATION_ID, buildNotification(store.timers));
        startSound();
        return START_NOT_STICKY;
    }

    private Notification buildNotification(TimerBook timers) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, getString(R.string.channel_timers),
                    NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null, null); // the service plays the sound itself
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        StringBuilder names = new StringBuilder();
        for (NamedTimer t : timers.ringing()) {
            if (names.length() > 0) names.append(" · ");
            names.append(t.name);
        }
        PendingIntent open = PendingIntent.getActivity(this, 1,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 2,
                new Intent(this, TimerRingService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_timer)
                .setContentTitle(names.length() > 0 ? names.toString() : getString(R.string.app_name))
                .setContentText(getString(R.string.times_up))
                .setCategory(Notification.CATEGORY_ALARM)
                .setOngoing(true)
                .setContentIntent(open)
                .setFullScreenIntent(open, true)
                .addAction(new Notification.Action.Builder(null, getString(R.string.stop), stop).build())
                .build();
    }

    private void startSound() {
        if (player != null) return;
        Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        if (uri == null) return;
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            mp.setDataSource(this, uri);
            mp.setLooping(true);
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            mp.prepare();
            mp.start();
            player = mp;
            handler.postDelayed(silence, MAX_RING_MS);
        } catch (Exception e) {
            // No usable alarm sound on this device: the visual alert still shows.
            player = null;
        }
    }

    private void stopSound() {
        handler.removeCallbacks(silence);
        if (player != null) {
            try {
                player.stop();
            } catch (IllegalStateException ignored) { }
            player.release();
            player = null;
        }
    }

    @Override
    public void onDestroy() {
        stopSound();
        running = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
