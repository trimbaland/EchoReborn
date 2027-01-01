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

    /**
     * Listens to the music for a few seconds on each input and says, in numbers
     * only, what the microphones hear. Nothing recorded is kept. Off the main
     * thread, with the microphone free.
     */
    static String check() {
        StringBuilder report = new StringBuilder();
        for (int[] way : new int[][]{{MicRoute.STANDARD, 1}, {MicRoute.STANDARD, 2}, {MicRoute.PLAIN, 2}, {MicRoute.PLAIN, 4}}) {
            String name = NAMES[way[0]] + " x" + way[1], line;
            try { line = listen(name, SOURCES[way[0]], way[1]); }
            catch (RuntimeException e) { line = name + ": not available"; }
            Log.i("EchoRebornMic", "check " + line);
            report.append(line).append('\n');
        }
        String line;
        try { line = "own sound: " + cleaned(); } catch (RuntimeException e) { line = "own sound: not available"; }
        Log.i("EchoRebornMic", "check " + line);
        return report.append(line).toString();
    }
    /** How much of the music {@link SpeakerCopy} takes out, after ten seconds of learning. */
    private static String cleaned() {
        org.echoreborn.display.core.audio.MusicRemover music = SpeakerCopy.remover();
        if (music == null) return "no copy, " + (SpeakerCopy.problem().isEmpty() ? "not allowed yet" : SpeakerCopy.problem());
        Microphone mic = new Microphone(16000, 16000);
        try {
            mic.start(); music.opened(); short[] pcm = new short[1280]; int at = 0;
            for (long end = SystemClock.elapsedRealtime() + 10_000; SystemClock.elapsedRealtime() < end; ) {
                int n = mic.record.read(pcm, at, pcm.length - at); if (n <= 0) throw new IllegalStateException();
                if ((at += n) == pcm.length) { at = 0; music.clean(pcm); }
            }
            Integer lag = music.lag();
            return lag == null ? "not lined up" : String.format(java.util.Locale.ROOT, "removes %.0f dB, delay %d ms", music.removed(), lag / 16);
        } finally { mic.close(); }
    }
    private static String listen(String name, int source, int channels) {
        int rate = 16000; short[] all = new short[rate * 4 * channels];
        // Beyond two there is no layout with a name: the channels are asked for by number.
        AudioFormat.Builder f = new AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT);
        if (channels > 2) f.setChannelIndexMask((1 << channels) - 1); else f.setChannelMask(channels == 2 ? AudioFormat.CHANNEL_IN_STEREO : AudioFormat.CHANNEL_IN_MONO);
        AudioRecord r = new AudioRecord.Builder().setAudioSource(source).setAudioFormat(f.build()).setBufferSizeInBytes(rate * channels).build();
        try {
            r.startRecording();
            int at = 0, skip = rate / 2 * channels; // the first moments are still settling
            while (skip > 0) { int n = r.read(all, 0, Math.min(skip, all.length)); if (n <= 0) throw new IllegalStateException(); skip -= n; }
            while (at < all.length) { int n = r.read(all, at, all.length - at); if (n <= 0) throw new IllegalStateException(); at += n; }
            r.stop();
        } finally { r.release(); }
        return org.echoreborn.display.core.audio.HearingCheck.describe(name, all, all.length, channels);
    }
}
