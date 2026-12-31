package org.echoreborn.display;

import android.content.Context;
import android.database.ContentObserver;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import org.echoreborn.display.core.audio.SoundShape;

import java.util.function.IntSupplier;

/**
 * Shapes everything the display plays with Android's own audio effects. They
 * sit on the device's output (session 0), like a system equalizer, because the
 * sound of YouTube's player belongs to the browser engine and is never touched
 * separately. "Original" creates no effect at all.
 */
final class SoundShaper {
    private static final String TAG = "EchoRebornSound";
    private static final int BANDS = 24;
    /** The audio service can restart by itself and takes the effect with it. */
    private static final long CHECK_MS = 60_000;

    private final Context context;
    private final IntSupplier volume;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AudioEffect effect;
    private int shape, tunedFor = Integer.MIN_VALUE;
    private boolean active, failed;

    /** Volume changes by any route are saved in the system settings, so one observer sees them all. */
    private final ContentObserver volumeChanges = new ContentObserver(main) { @Override public void onChange(boolean self) { tune(false); } };
    private final Runnable check = new Runnable() { @Override public void run() { tune(false); main.postDelayed(this, CHECK_MS); } };

    SoundShaper(Context context, IntSupplier volume, Runnable changed) { this.context = context; this.volume = volume; this.changed = changed; }

    void choose(int wanted) { if (wanted == shape) return; shape = wanted; if (active) { stop(); start(); } }
    void start() {
        active = true; failed = false;
        if (shape == SoundShape.ORIGINAL) { changed.run(); return; }
        context.getContentResolver().registerContentObserver(Settings.System.CONTENT_URI, true, volumeChanges);
        tune(true); main.postDelayed(check, CHECK_MS);
    }
    /** Other apps keep their own sound. */
    void stop() {
        active = false; main.removeCallbacks(check);
        context.getContentResolver().unregisterContentObserver(volumeChanges);
        release();
    }
    /** A shape was chosen but this device would not apply it. */
    boolean failed() { return failed; }

    private void release() {
        AudioEffect e = effect; effect = null; tunedFor = Integer.MIN_VALUE;
        if (e != null) try { e.release(); } catch (RuntimeException ignored) { }
    }
    private void tune(boolean first) {
        if (!active || shape == SoundShape.ORIGINAL) return;
        int now = volume.getAsInt();
        if (effect != null) try {
            if (alive() && now == tunedFor) return;
            write(effect, now); tunedFor = now; return;
        } catch (RuntimeException e) { Log.w(TAG, "effect lost, starting again"); release(); }
        boolean was = failed;
        failed = !(Build.VERSION.SDK_INT >= 28 && open(true, now)) && !open(false, now);
        if (first || was != failed) changed.run();
    }
    /** Reading anything back fails once the audio service has gone. */
    private boolean alive() {
        if (effect instanceof Equalizer) ((Equalizer) effect).getBandLevel((short) 0);
        else if (Build.VERSION.SDK_INT >= 28) ((DynamicsProcessing) effect).getInputGainByChannelIndex(0);
        return true;
    }
    private boolean open(boolean dynamics, int now) {
        try {
            effect = dynamics ? Fine.create() : new Equalizer(0, 0);
            write(effect, now);
            if (effect.setEnabled(true) != AudioEffect.SUCCESS || !effect.getEnabled()) throw new IllegalStateException("not enabled");
            tunedFor = now;
            Log.i(TAG, "on: shape " + shape + " volume " + now + " with " + (dynamics ? "dynamics" : "equalizer"));
            return true;
        } catch (RuntimeException e) { Log.w(TAG, (dynamics ? "dynamics" : "equalizer") + " refused: " + e.getMessage()); release(); return false; }
    }
    private void write(AudioEffect e, int now) {
        if (e instanceof Equalizer) {
            // No limiter here, so nothing is raised above its original level: the rest is lowered instead.
            Equalizer q = (Equalizer) e; short n = q.getNumberOfBands(); short[] range = q.getBandLevelRange();
            float most = 0;
            for (short b = 0; b < n; b++) most = Math.max(most, SoundShape.gain(shape, q.getCenterFreq(b) / 1000f, now));
            for (short b = 0; b < n; b++) {
                int level = Math.round(100 * (SoundShape.gain(shape, q.getCenterFreq(b) / 1000f, now) - most));
                q.setBandLevel(b, (short) Math.max(range[0], Math.min(range[1], level)));
            }
        } else if (Build.VERSION.SDK_INT >= 28) Fine.write((DynamicsProcessing) e, shape, now);
    }

    /** Apart, because older systems than Android 9 do not have these classes. */
    @android.annotation.TargetApi(28)
    private static final class Fine {
        static DynamicsProcessing create() {
            DynamicsProcessing.Config c = new DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, true, BANDS, false, 0, false, 0, true)
                    .setPreferredFrameDuration(20).build();
            return new DynamicsProcessing(0, 0, c);
        }
        static void write(DynamicsProcessing d, int shape, int now) {
            float[] edges = SoundShape.edges(BANDS);
            DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, BANDS);
            for (int b = 0; b < BANDS; b++) eq.setBand(b, new DynamicsProcessing.EqBand(true, edges[b], SoundShape.gain(shape, SoundShape.middle(edges, b), now)));
            d.setPreEqAllChannelsTo(eq);
            // Holds the loudest moments just under the point where they would crackle.
            d.setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true, true, 0, 1, 60, 10, -1, 0));
        }
    }
}
