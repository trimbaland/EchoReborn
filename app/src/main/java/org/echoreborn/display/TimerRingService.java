package org.echoreborn.display;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import org.echoreborn.display.core.timers.NamedTimer;
import org.echoreborn.display.core.timers.TimerBook;

/**
 * Plays the alarm while any timer is ringing. Runs as a foreground service so
 * the sound continues with the screen off or another app in front, and posts
 * a full-screen notification that brings the display forward.
 *
 * Sound uses the alarm stream and stops by itself after {@link #MAX_RING_MS}
 * so an unattended kitchen does not ring forever; the on-screen alert stays
 * until dismissed. The app makes its own sound, with rests in it, so that "Hey
 * Pepe" can be heard over it; the device's alarm sound is the fallback.
 */
public final class TimerRingService extends Service {
    static final String ACTION_START = "org.echoreborn.display.RING_START";
    static final String ACTION_STOP = "org.echoreborn.display.RING_STOP";
    private static final String TAG = "EchoRebornAlarm";
    private static final String CHANNEL = "timers", CHANNEL_QUIET = "timers_on_screen";
    private static final int NOTIFICATION_ID = 1;
    private static final long MAX_RING_MS = 5 * 60_000L;

    private static TimerRingService instance;

    private MediaPlayer player;
    private AudioTrack tone;
    private PowerManager.WakeLock awake;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable silence = this::stopSound;

    /** Starts or stops the service to match whether anything is ringing. Main thread only. */
    static void sync(Context ctx, TimerBook book) {
        if (book.anyRinging()) {
            // Once running it only needs new names. Starting it again and stopping it before
            // Android delivers that start would end the whole app.
            if (instance != null) instance.show(book);
            else ctx.startForegroundService(new Intent(ctx, TimerRingService.class).setAction(ACTION_START));
        } else if (instance != null) instance.finish();
        // Not running yet: a start still on its way finds nothing ringing and ends by itself.
    }
    private void show(TimerBook book) { startForeground(NOTIFICATION_ID, buildNotification(book)); startSound(); }
    private void finish() { stopSound(); stopForeground(true); stopSelf(); instance = null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Store store = Store.get(this);
        // Always first: required whenever the service was started in the foreground.
        startForeground(NOTIFICATION_ID, buildNotification(store.timers));
        instance = this;
        if (intent != null && ACTION_STOP.equals(intent.getAction())) { store.timers.acknowledgeAll(); store.saveTimers(); }
        if (store.timers.anyRinging()) startSound();
        else if (instance != null) finish();
        return START_NOT_STICKY;
    }

    private void channel(NotificationManager nm, String id, String name, int importance) {
        if (nm.getNotificationChannel(id) != null) return;
        NotificationChannel ch = new NotificationChannel(id, name, importance);
        ch.setSound(null, null); // the service plays the sound itself
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }
    private Notification buildNotification(TimerBook timers) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        channel(nm, CHANNEL, getString(R.string.channel_timers), NotificationManager.IMPORTANCE_HIGH);
        channel(nm, CHANNEL_QUIET, getString(R.string.channel_timers) + " ·", NotificationManager.IMPORTANCE_LOW);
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
        // With the display already in front, its own full screen says it; a banner would only cover the Stop button.
        boolean inFront = Recovery.visible;
        Notification.Builder b = new Notification.Builder(this, inFront ? CHANNEL_QUIET : CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_timer)
                .setContentTitle(names.length() > 0 ? names.toString() : getString(R.string.app_name))
                .setContentText(getString(R.string.times_up))
                .setCategory(Notification.CATEGORY_ALARM)
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, getString(R.string.stop), stop).build());
        if (!inFront) b.setFullScreenIntent(open, true);
        return b.build();
    }

    // ------------------------------------------------------------ sound

    private static final AudioAttributes ALARM = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();

    private void startSound() {
        if (player != null || tone != null) return;
        audible();
        handler.removeCallbacks(silence);
        handler.postDelayed(silence, MAX_RING_MS);
        try {
            PowerManager pm = getSystemService(PowerManager.class);
            awake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "echoreborn:alarm");
            awake.acquire(MAX_RING_MS + 1000);
        } catch (RuntimeException ignored) { /* the screen is normally on anyway */ }
        startTone();
        if (tone == null) startDeviceSound();
    }
    private void startDeviceSound() {
        MediaPlayer mp = new MediaPlayer();
        try {
            Uri uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM);
            if (uri == null) throw new java.io.IOException("No alarm sound is set");
            mp.setAudioAttributes(ALARM);
            mp.setDataSource(this, uri);
            mp.setLooping(true);
            mp.setOnErrorListener((m, what, extra) -> { Log.w(TAG, "Alarm sound failed " + what); releasePlayer(); return true; });
            mp.prepare();
            mp.start();
            player = mp;
            Log.i(TAG, "ringing with the device's alarm sound");
        } catch (Exception e) {
            mp.release();
            Log.e(TAG, "No sound available", e); // the visual alert still shows
        }
    }
    /**
     * Three rising notes, twice, then a rest of a second and a half. In
     * tools/wake/train/alarm_test.py the wake word was heard over this 78 to 94%
     * of the time and never set off by it; over ordinary digital beeps, 16 to 87%.
     */
    private void startTone() {
        if (tone != null) return;
        int rate = 22050, length = rate * 32 / 10;
        short[] pcm = new short[length];
        double[] notes = {880, 1108.7, 1318.5};
        for (int again = 0; again < 2; again++) for (int n = 0; n < notes.length; n++) for (int i = 0; i < rate / 5; i++) {
            double t = i / (double) rate, fade = Math.min(1, Math.min(t / .008, (.2 - t) / .05));
            pcm[again * rate * 8 / 10 + n * rate / 4 + i] = (short) (Short.MAX_VALUE * .85 * fade * (Math.sin(2 * Math.PI * notes[n] * t) * .8 + Math.sin(4 * Math.PI * notes[n] * t) * .2));
        }
        try {
            AudioTrack a = new AudioTrack.Builder().setAudioAttributes(ALARM)
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(length * 2).build();
            a.write(pcm, 0, length);
            a.setLoopPoints(0, length, -1);
            a.play();
            tone = a;
            Log.i(TAG, "ringing with the built-in tone");
        } catch (RuntimeException e) { Log.w(TAG, "The built-in tone failed", e); }
    }
    /** The display has no alarm volume control of its own, so an alarm level left near zero would silence every timer. */
    private void audible() {
        try {
            AudioManager a = getSystemService(AudioManager.class);
            int max = a.getStreamMaxVolume(AudioManager.STREAM_ALARM), now = a.getStreamVolume(AudioManager.STREAM_ALARM);
            if (now * 5 <= max) a.setStreamVolume(AudioManager.STREAM_ALARM, Math.max(1, max * 3 / 5), 0);
        } catch (RuntimeException ignored) { /* not permitted on this device */ }
    }
    private void releasePlayer() {
        MediaPlayer mp = player;
        player = null;
        if (mp == null) return;
        try { mp.stop(); } catch (IllegalStateException ignored) { }
        mp.release();
    }
    private void stopSound() {
        handler.removeCallbacks(silence);
        releasePlayer();
        AudioTrack a = tone;
        tone = null;
        if (a != null) { try { a.stop(); } catch (IllegalStateException ignored) { } a.release(); }
        if (awake != null) { try { if (awake.isHeld()) awake.release(); } catch (RuntimeException ignored) { } awake = null; }
    }

    @Override
    public void onDestroy() {
        stopSound();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
