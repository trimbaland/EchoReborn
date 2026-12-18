package org.echoreborn.display;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.os.Handler;
import android.os.Looper;

import org.echoreborn.display.core.assistant.AssistantPrompt;
import org.echoreborn.display.core.assistant.HouseholdTools;
import org.echoreborn.display.core.assistant.LiveSession;
import org.echoreborn.display.core.assistant.VoicePort;
import org.echoreborn.display.core.net.WebSocketClient;
import org.echoreborn.display.core.ui.AppUi;

import java.net.URI;
import java.net.URLEncoder;
import java.util.TimeZone;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Connects the microphone and speaker to a Gemini Live session.
 *
 * - Mic: 16 kHz mono PCM from the VOICE_COMMUNICATION source, with the
 *   platform echo canceller and noise suppressor when the device has them.
 *   Without an echo canceller the mic is muted while Gemini speaks, so it
 *   cannot hear itself (you then cannot interrupt by voice, only by tapping).
 * - Speaker: 24 kHz mono PCM on a streaming AudioTrack fed from a queue.
 * - Ducks other audio (Spotify) while a conversation is open.
 * - Ends the conversation after {@link #IDLE_END_MS} of silence, so the
 *   microphone is never left streaming to Google.
 */
final class VoiceController implements VoicePort, LiveSession.Listener {

    interface PermissionAsker {
        /** Request RECORD_AUDIO; call {@link #onPermissionResult} with the outcome. */
        void askForMicrophone();
    }

    private static final int IN_RATE = 16000, OUT_RATE = 24000;
    private static final int CHUNK_BYTES = IN_RATE * 2 / 10; // 100 ms
    private static final long IDLE_END_MS = 20_000;
    private static final long MAX_SESSION_MS = 9 * 60_000;

    private final Context context;
    private final Store store;
    private final AppUi ui;
    private final PermissionAsker permissions;
    private final Runnable redraw;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AudioManager audioManager;

    private LiveSession session;
    private WebSocketClient socket;
    private Thread recorderThread, playerThread;
    private volatile boolean recording;
    private volatile boolean echoCancelled;
    private AudioTrack track;
    private final LinkedBlockingQueue<byte[]> playQueue = new LinkedBlockingQueue<>();
    private AudioFocusRequest focus;
    private long startedAt;
    private String lastError = "";

    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            LiveSession s = session;
            if (s == null || !s.isActive()) return;
            long now = System.currentTimeMillis();
            boolean idle = s.state() == LiveSession.State.LISTENING && now - s.lastActivity() > IDLE_END_MS;
            if (idle || now - startedAt > MAX_SESSION_MS) {
                stop();
                return;
            }
            main.postDelayed(this, 2000);
        }
    };

    VoiceController(Context context, Store store, AppUi ui, PermissionAsker permissions, Runnable redraw) {
        this.context = context.getApplicationContext();
        this.store = store;
        this.ui = ui;
        this.permissions = permissions;
        this.redraw = redraw;
        this.audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
    }

    // ------------------------------------------------------------ VoicePort

    @Override public boolean configured() { return !store.geminiKey().isEmpty(); }

    @Override public LiveSession.State state() {
        if (session == null) return lastError.isEmpty() ? LiveSession.State.OFF : LiveSession.State.ERROR;
        return session.state();
    }

    @Override public String userText() { return session == null ? "" : session.userText(); }

    @Override public String replyText() { return session == null ? "" : session.replyText(); }

    @Override public String error() { return session != null ? session.error() : lastError; }

    @Override public void start() {
        if (!configured() || (session != null && session.isActive())) return;
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissions.askForMicrophone();
            return;
        }
        lastError = "";
        startedAt = System.currentTimeMillis();
        LiveSession s = new LiveSession(store.settings.assistantModelId(),
                AssistantPrompt.build(startedAt, TimeZone.getDefault()),
                new HouseholdTools(ui.household()),
                new LiveSession.AudioOut() {
                    @Override public void play(byte[] pcm) { playQueue.offer(pcm); }
                    @Override public void flush() { flushPlayback(); }
                },
                main::post, this);
        session = s;

        URI uri;
        try {
            uri = new URI(LiveSession.ENDPOINT + "?key=" + URLEncoder.encode(store.geminiKey(), "UTF-8"));
        } catch (Exception e) {
            lastError = "Invalid API key format";
            session = null;
            redraw.run();
            return;
        }
        WebSocketClient ws = new WebSocketClient(uri, new WebSocketClient.Listener() {
            @Override public void onOpen() { s.onOpen(); }
            @Override public void onMessage(String text) { s.onMessage(text, System.currentTimeMillis()); }
            @Override public void onClosed(int code, String reason) { s.onClosed(code, reason); }
            @Override public void onError(Exception e) { s.onError(e); }
        });
        socket = ws;
        s.begin(new LiveSession.Transport() {
            @Override public void send(String json) throws Exception { ws.sendText(json); }
            @Override public void close() { ws.close(1000, "bye"); }
        }, startedAt);

        requestFocus();
        startPlayback();
        startRecording(s);
        ws.connectAsync();
        main.removeCallbacks(watchdog);
        main.postDelayed(watchdog, 2000);
    }

    @Override public void stop() {
        main.removeCallbacks(watchdog);
        LiveSession s = session;
        if (s != null) {
            if (s.state() == LiveSession.State.ERROR) lastError = s.error();
            s.shutdown();
        }
        session = null;
        socket = null;
        stopRecording();
        stopPlayback();
        abandonFocus();
        redraw.run();
    }

    @Override public void sendText(String text) {
        if (session != null) session.sendText(text);
    }

    void onPermissionResult(boolean granted) {
        if (granted) start();
        else {
            lastError = "Microphone permission is needed";
            redraw.run();
        }
    }

    // ------------------------------------------------------------ LiveSession.Listener

    @Override public void onSessionChanged(LiveSession s) {
        if (s != session) return;
        if (s.state() == LiveSession.State.ERROR || s.state() == LiveSession.State.OFF) {
            // Release the microphone straight away on failure or server close.
            stop();
            return;
        }
        redraw.run();
    }

    // ------------------------------------------------------------ microphone

    private void startRecording(LiveSession s) {
        recording = true;
        recorderThread = new Thread(() -> record(s), "mic");
        recorderThread.start();
    }

    private void record(LiveSession s) {
        int min = AudioRecord.getMinBufferSize(IN_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec;
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, IN_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, CHUNK_BYTES * 4));
        } catch (RuntimeException e) {
            main.post(() -> { lastError = "Microphone unavailable"; stop(); });
            return;
        }
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            rec.release();
            main.post(() -> { lastError = "Microphone unavailable"; stop(); });
            return;
        }
        AcousticEchoCanceler aec = null;
        NoiseSuppressor ns = null;
        if (AcousticEchoCanceler.isAvailable()) {
            aec = AcousticEchoCanceler.create(rec.getAudioSessionId());
            if (aec != null) aec.setEnabled(true);
        }
        if (NoiseSuppressor.isAvailable()) {
            ns = NoiseSuppressor.create(rec.getAudioSessionId());
            if (ns != null) ns.setEnabled(true);
        }
        echoCancelled = aec != null && aec.getEnabled();
        byte[] buf = new byte[CHUNK_BYTES];
        try {
            rec.startRecording();
            while (recording) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) continue;
                // Half-duplex fallback: without echo cancellation, don't let Gemini hear itself.
                if (!echoCancelled && s.state() == LiveSession.State.SPEAKING) continue;
                s.sendAudio(buf, n);
            }
        } finally {
            try { rec.stop(); } catch (IllegalStateException ignored) { }
            rec.release();
            if (aec != null) aec.release();
            if (ns != null) ns.release();
        }
    }

    private void stopRecording() {
        recording = false;
        Thread t = recorderThread;
        recorderThread = null;
        if (t != null) {
            try { t.join(500); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
    }

    // ------------------------------------------------------------ speaker

    private void startPlayback() {
        int min = AudioTrack.getMinBufferSize(OUT_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(OUT_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build())
                .setBufferSizeInBytes(Math.max(min, OUT_RATE * 2 / 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        track.play();
        playQueue.clear();
        final AudioTrack t = track;
        playerThread = new Thread(() -> {
            try {
                while (true) {
                    byte[] pcm = playQueue.take();
                    if (pcm.length == 0) break; // poison pill
                    t.write(pcm, 0, pcm.length);
                }
            } catch (InterruptedException | IllegalStateException ignored) { }
        }, "speaker");
        playerThread.start();
    }

    private void flushPlayback() {
        playQueue.clear();
        AudioTrack t = track;
        if (t != null) {
            try {
                t.pause();
                t.flush();
                t.play();
            } catch (IllegalStateException ignored) { }
        }
    }

    private void stopPlayback() {
        playQueue.clear();
        playQueue.offer(new byte[0]);
        Thread pt = playerThread;
        playerThread = null;
        AudioTrack t = track;
        track = null;
        if (t != null) {
            try { t.pause(); t.flush(); } catch (IllegalStateException ignored) { }
        }
        if (pt != null) {
            try { pt.join(300); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        if (t != null) t.release();
    }

    // ------------------------------------------------------------ audio focus

    private void requestFocus() {
        if (audioManager == null) return;
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .build();
        audioManager.requestAudioFocus(focus);
    }

    private void abandonFocus() {
        if (audioManager != null && focus != null) audioManager.abandonAudioFocusRequest(focus);
        focus = null;
    }
}
