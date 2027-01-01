package org.echoreborn.display;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.IBinder;
import android.os.Process;
import android.util.Log;

import org.echoreborn.display.core.audio.MusicRemover;

/**
 * Copies what this app itself plays, YouTube's player included, so that the
 * music can be taken out of what the microphone hears. Android counts that as
 * recording the screen's sound: it wants permission and a running service.
 * Only sound is asked for, only this app's, and it never leaves memory: it
 * goes into {@link MusicRemover} and is overwritten within seconds.
 */
@TargetApi(29)
public final class SpeakerCopy extends Service {
    private static final String TAG = "EchoRebornCopy", CHANNEL = "hearing", CODE = "code", DATA = "data";
    private static final int ID = 7301, RATE = 16000;
    private static final MusicRemover REMOVER = new MusicRemover();
    private static volatile SpeakerCopy running;
    private static volatile boolean wanted = true;
    private static volatile String problem = "";
    private MediaProjection projection;
    private volatile boolean closed;

    static boolean possible() { return Build.VERSION.SDK_INT >= 29; }
    static boolean running() { return running != null; }
    static String problem() { return problem; }
    /** What takes the music out, or null while there is no copy to do it with. */
    static MusicRemover remover() { return running == null ? null : REMOVER; }
    /** Whether Android will grant it without asking: docs/DAY-ONE-ACCEPTANCE.md, AA. */
    static boolean granted(Context c) {
        if (!possible()) return false;
        try { return c.getSystemService(AppOpsManager.class).unsafeCheckOpNoThrow("android:project_media", Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED; }
        catch (RuntimeException e) { return false; }
    }
    static void failed(RuntimeException e) { problem = "cannot ask: " + e.getClass().getSimpleName(); Log.w(TAG, problem, e); }
    static Intent question(Context c) { return c.getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(); }
    /** The answer to {@link #question}. */
    static void answered(Context c, int code, Intent data) {
        if (code != Activity.RESULT_OK || data == null) { problem = "refused"; Log.w(TAG, problem); return; }
        try { c.startForegroundService(new Intent(c, SpeakerCopy.class).putExtra(CODE, code).putExtra(DATA, data)); } catch (RuntimeException e) { problem = "cannot start: " + e.getClass().getSimpleName(); Log.w(TAG, problem, e); }
    }
    /** Copies only while the display is in front, when Pepe can be listening. */
    static void foreground(boolean front) { SpeakerCopy s = running; wanted = front; if (s != null) synchronized (s) { s.notifyAll(); } }
    static void stop(Context c) { if (running != null) c.stopService(new Intent(c, SpeakerCopy.class)); }

    @Override public IBinder onBind(Intent i) { return null; }
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager n = getSystemService(NotificationManager.class);
        boolean es = "es".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
        n.createNotificationChannel(new NotificationChannel(CHANNEL, es ? "Oír a Pepe con música" : "Hearing over music", NotificationManager.IMPORTANCE_MIN));
        startForeground(ID, new Notification.Builder(this, CHANNEL).setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(es ? "Pepe te oye con la música puesta" : "Pepe can hear you over music").build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        if (running != null) return START_NOT_STICKY;
        try {
            projection = getSystemService(MediaProjectionManager.class).getMediaProjection(intent.getIntExtra(CODE, 0), intent.getParcelableExtra(DATA));
            if (projection == null) throw new IllegalStateException("No projection");
            projection.registerCallback(new MediaProjection.Callback() { @Override public void onStop() { if (!closed) { problem = "ended by Android"; Log.w(TAG, problem); } stopSelf(); } }, null);
        } catch (RuntimeException e) { problem = String.valueOf(e.getMessage()); Log.w(TAG, "not started", e); stopSelf(); return START_NOT_STICKY; }
        problem = ""; running = this;
        Thread t = new Thread(this::copy, "speaker-copy"); t.setDaemon(true); t.start();
        return START_NOT_STICKY;
    }
    @Override public void onDestroy() {
        closed = true; if (running == this) running = null;
        synchronized (this) { notifyAll(); }
        if (projection != null) try { projection.stop(); } catch (RuntimeException ignored) { }
        super.onDestroy();
    }

    private void copy() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        short[] pcm = new short[RATE / 50];
        for (int failures = 0; !closed; ) {
            AudioRecord r = null;
            try {
                synchronized (this) { while (!wanted && !closed) wait(); }
                if (closed) return;
                r = new AudioRecord.Builder()
                        .setAudioPlaybackCaptureConfig(new AudioPlaybackCaptureConfiguration.Builder(projection).addMatchingUid(Process.myUid()).build())
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                        .setBufferSizeInBytes(RATE * 2).build(); // a second, for when the other thread is busy lining up
                r.startRecording();
                if (r.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IllegalStateException("Not recording");
                Log.i(TAG, "copying"); long samples = 0; double sum = 0;
                while (!closed && wanted) {
                    int n = r.read(pcm, 0, pcm.length);
                    if (n < 0) throw new IllegalStateException("Read failed (" + n + ")");
                    if (n == 0) { Thread.sleep(5); continue; }
                    REMOVER.playing(pcm, n); failures = 0; problem = "";
                    for (int i = 0; i < n; i++) sum += pcm[i] * (double) pcm[i];
                    // Now and then, in numbers only, whether there is anything in the copy and how much it helps.
                    if ((samples += n) >= RATE * 20L) {
                        if (sum > 0) { Integer lag = REMOVER.lag(); Log.i(TAG, String.format(java.util.Locale.ROOT, "music %.0f, %s, takes off %.0f dB", Math.sqrt(sum / samples), lag == null ? "not lined up" : "delay " + lag / 16 + " ms", REMOVER.removed())); }
                        samples = 0; sum = 0;
                    }
                }
            } catch (InterruptedException e) { return; }
            catch (RuntimeException e) {
                if (closed) return;
                problem = String.valueOf(e.getMessage()); Log.w(TAG, "interrupted: " + problem);
                if (++failures > 6) { stopSelf(); return; }
                try { Thread.sleep(500L << failures); } catch (InterruptedException stop) { return; }
            } finally { if (r != null) { try { r.stop(); } catch (RuntimeException ignored) { } r.release(); } }
        }
    }
}
