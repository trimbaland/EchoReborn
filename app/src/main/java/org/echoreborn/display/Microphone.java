package org.echoreborn.display;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.os.SystemClock;
import android.util.Log;

import org.echoreborn.display.core.audio.MicRoute;

/** The one way the app opens the microphone, for the wake word and for Gemini alike. See {@link MicRoute}. */
final class Microphone {
    private static final MicRoute ROUTE = new MicRoute();
    private static final int[] SOURCES = {MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_COMMUNICATION};
    private static final String[] NAMES = {"standard", "plain", "call"};

    final AudioRecord record;
    private final int route;
    private AcousticEchoCanceler echo;
    private NoiseSuppressor noise;

    /** @return whether an open microphone needs opening again */
    static boolean choose(int route) { return ROUTE.choose(route); }

    /** Throws when it cannot be opened. */
    Microphone(int rate, int bufferBytes) {
        int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) throw new IllegalStateException("Audio format unavailable");
        route = ROUTE.current();
        record = new AudioRecord(SOURCES[route], rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, bufferBytes));
        if (record.getState() != AudioRecord.STATE_INITIALIZED) { record.release(); throw new IllegalStateException("Mic initialization"); }
        // Android's own voice effects belong to the call path; asking for them elsewhere can bring that path back.
        if (route == MicRoute.CALL) {
            try { if (AcousticEchoCanceler.isAvailable()) { echo = AcousticEchoCanceler.create(record.getAudioSessionId()); if (echo != null) echo.setEnabled(true); } } catch (RuntimeException ignored) { }
            try { if (NoiseSuppressor.isAvailable()) { noise = NoiseSuppressor.create(record.getAudioSessionId()); if (noise != null) noise.setEnabled(true); } } catch (RuntimeException ignored) { }
        }
    }
    void start() {
        record.startRecording();
        if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IllegalStateException("Mic not recording");
        ROUTE.opened(SystemClock.elapsedRealtime());
        Log.i("EchoRebornMic", "open: " + name());
    }
    String name() { return NAMES[route]; }

    /** @return true when this input gives nothing and another should be opened instead */
    boolean another(boolean silent) {
        boolean change = ROUTE.heard(silent, SystemClock.elapsedRealtime());
        if (change) Log.w("EchoRebornMic", name() + (silent ? " is silent" : " works") + "; trying " + NAMES[ROUTE.current()]);
        return change;
    }
    void close() {
        try { record.stop(); } catch (RuntimeException ignored) { }
        try { if (noise != null) noise.release(); } catch (RuntimeException ignored) { }
        try { if (echo != null) echo.release(); } catch (RuntimeException ignored) { }
        try { record.release(); } catch (RuntimeException ignored) { }
    }
}
