package org.echoreborn.display;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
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
 *   platform noise and echo processing when available. Regardless of AEC,
 *   no mic audio is sent while the assistant answers. Tap × to stop.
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
    private static final long IDLE_END_MS = 20_000, FOLLOWUP_MS=8000, FOLLOWUP_MAX_MS=10000;
    private long followUpStart;
    private volatile long lastFollowUpSound;
    private final org.echoreborn.display.core.weather.LocalInfo localInfo;
    private static final long MAX_SESSION_MS = 9 * 60_000;

    private final Context context;
    private final Store store;
    private final AppUi ui;
    private final PermissionAsker permissions;
    private final Runnable redraw;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AudioManager audioManager;

    private volatile LiveSession session;
    private WakeController wake;
    private boolean foreground, pending, cleaning, resumeAfterPermission;
    private volatile int activation;
    private volatile boolean writing;
    private volatile long writtenFrames;
    /** Half a second, as long as the speaker's buffer. Counted apart from speech, so it never delays the next turn. */
    private static final byte[] SILENCE = new byte[OUT_RATE];
    private volatile long silentFrames, toppedUp = -1;
    private boolean startWhenReleased;
    /** Test servers on this device only; the household's key is never sent to them. */
    private String testServer = "";
    void useTestServer(String url) { if (url.matches("ws://127\\.0\\.0\\.1:\\d+/?")) testServer = url; }
    private final java.util.concurrent.atomic.AtomicLong pendingBytes = new java.util.concurrent.atomic.AtomicLong();
    private static final long MAX_REPLY_BYTES=4L*1024*1024; // 87 s PCM, bounded burst buffer; headlines run longer than other answers
    private long drainedAt;
    private boolean waitingForMicPermission;
    private WebSocketClient socket;
    private Thread recorderThread, playerThread;
    private volatile boolean recording;
    private volatile AudioRecord activeRecorder;
    private volatile AudioTrack track;
    private final LinkedBlockingQueue<byte[]> playQueue = new LinkedBlockingQueue<>(2048);
    private AudioFocusRequest focus;
    private long startedAt;
    private String lastError = "";

    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            LiveSession s = session;
            if (s == null || !s.isActive()) return;
            long now = System.currentTimeMillis();
            long elapsed=android.os.SystemClock.elapsedRealtime();
            // A goodbye closes after a short pause, without sending the rest to be answered.
            s.confirmDismissal(now);
            boolean playback = playbackPending() && !speakerFinished(s, elapsed);
            if (s.stalled(now, playback)) { lastError = "Connection lost"; stop(); return; }
            if (s.turnComplete() && s.state() == LiveSession.State.LISTENING && !playback) {
                if (drainedAt == 0) drainedAt = elapsed;
                if (elapsed - drainedAt >= 400) {
                    if(s.resumeAfterPlayback(now)){
                        followUpStart=elapsed;lastFollowUpSound=0;drainedAt=0;redraw.run();
                    }else{
                        if(!s.error().isEmpty())lastError=s.error();
                        stop(); return;
                    }
                }
            } else drainedAt = 0;
            boolean follow=s.waitingForFollowUp();
            // Small extension for a question that begins just before the window closes.
            boolean followExpired=follow && followUpStart>0 &&
                    (elapsed-followUpStart>=FOLLOWUP_MAX_MS ||
                     (elapsed-followUpStart>=FOLLOWUP_MS && elapsed-lastFollowUpSound>1800));
            boolean idle = !follow && !s.turnComplete() && !s.awaitingTool() && !playback &&
                    s.state() == LiveSession.State.LISTENING && now - s.lastActivity() > IDLE_END_MS;
            if(s.awaitingTool()&&now-s.lastActivity()>30_000){lastError="Connected service took too long";stop();return;}
            if(s.state()==LiveSession.State.CONNECTING&&now-connectingSince>12_000)lastError="Couldn't reach Gemini";
            if (followExpired || idle || (s.state()==LiveSession.State.CONNECTING && now-connectingSince > 12_000) || now - startedAt > MAX_SESSION_MS) {
                stop(); return;
            }
            main.postDelayed(this, s.turnComplete() || s.waitingForFollowUp() || s.dismissPending() ? 150 : 300);
        }
    };

    VoiceController(Context context, Store store, AppUi ui, PermissionAsker permissions, Runnable redraw, org.echoreborn.display.core.weather.LocalInfo localInfo) {
        this.context = context.getApplicationContext();
        this.store = store; readLevels();
        this.localInfo=localInfo;
        this.ui = ui;
        this.permissions = permissions;
        this.redraw = redraw;
        this.audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
    }

    void attachWake(WakeController w) { wake=w; }
    void foreground(boolean value) {
        foreground=value;
        if(!value){ if(wake!=null)wake.disarm();stop(); }else if(resumeAfterPermission){resumeAfterPermission=false;ui.talk();}else refreshWake();
    }
    void refreshWake() {
        if(foreground)chooseVoices();
        if(wake==null)return;
        // Over a ringing alarm the wake word means "stop", which needs no assistant.
        boolean enabled=foreground&&(configured()||store.timers.anyRinging())&&store.wakeEnabled()
                &&context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;
        if(!enabled){wake.disarm();return;}
        // The detector is already paused during the Live session. Retain its initialized
        // model instead of reloading it after every turn or unrelated store notification.
        if(pending||waitingForMicPermission||cleaning||session!=null||wake.enrolling())return;
        wake.arm(store.settings.wakeSensitivity);
    }
    boolean canEnrolWake(){return foreground&&!pending&&!cleaning&&session==null&&!store.timers.anyRinging();}
    private boolean playbackPending() {
        AudioTrack t=track;
        if(writing||pendingBytes.get()>0||!playQueue.isEmpty())return true;
        try{return t!=null&&Integer.toUnsignedLong(t.getPlaybackHeadPosition())<writtenFrames;}
        catch(IllegalStateException e){return writing||pendingBytes.get()>0;}
    }

    /** What Gemini turned out to accept, so each conversation need not find out again. */
    private int plainness;
    private long plainSince;
    private static final long PLAIN_FOR_MS = 30 * 60_000;
    /** How high Pepe usually speaks, in English and in Spanish, learned from his answers. */
    private final float[] usualPitch = new float[2];
    /** And how loud each voice is, kept over restarts so that neither starts out soft. */
    private final float[] usualLevel = new float[2];
    private void readLevels() { for (int i = 0; i < 2; i++) usualLevel[i] = plainness == 0 ? store.voiceLevel(i == 1) : 0; }
    private String voiceNoted = "";
    private void plain(int value) { if (value != plainness) { plainness = value; usualPitch[0] = usualPitch[1] = 0; readLevels(); } }
    private long connectingSince;
    private boolean readingVoices;
    private long voicesTried = -1;
    private long seenHead = -1, seenHeadAt;
    /**
     * Android only starts a stream once its buffer is full, so a very short
     * reply, or the tail of one after a network gap, would wait unheard forever
     * and hold the conversation open. Top it up with silence; if the speaker
     * still does not move, stop waiting for it.
     */
    private boolean speakerFinished(LiveSession s, long elapsed) {
        AudioTrack t = track;
        if (t == null || writing || pendingBytes.get() > 0 || !playQueue.isEmpty()) { seenHead = -1; return false; }
        long head;
        try { head = Integer.toUnsignedLong(t.getPlaybackHeadPosition()); } catch (IllegalStateException e) { return true; }
        if (head != seenHead) { seenHead = head; seenHeadAt = elapsed; return false; }
        if (elapsed - seenHeadAt < 250) return false;
        if (toppedUp != writtenFrames && (s.turnComplete() || elapsed - seenHeadAt >= 900)) { toppedUp = writtenFrames; seenHeadAt = elapsed; playQueue.offer(SILENCE); return false; }
        if (elapsed - seenHeadAt < 1500) return false;
        android.util.Log.w("EchoRebornVoice", "Speaker stopped at " + head + " of " + writtenFrames);
        writtenFrames = head;
        return true;
    }

    // ------------------------------------------------------------ VoicePort

    @Override public boolean configured() { return !store.geminiKey().isEmpty() || !testServer.isEmpty(); }

    @Override public LiveSession.State state() {
        if (pending||waitingForMicPermission||startWhenReleased) return LiveSession.State.CONNECTING;
        if (session == null) return lastError.isEmpty() ? LiveSession.State.OFF : LiveSession.State.ERROR;
        return session.state()==LiveSession.State.LISTENING&&playbackPending()?LiveSession.State.SPEAKING:session.state();
    }

    @Override public boolean followUp() {return session!=null&&session.waitingForFollowUp();}

    @Override public String userText() { return session == null ? "" : session.userText(); }

    @Override public String replyText() { return session == null ? "" : session.replyText(); }

    @Override public String error() { return session != null ? session.error() : lastError; }

    @Override public void start() {
        // Tapped while the last conversation is still letting go of the microphone: begin as soon as it has.
        if (cleaning && configured() && foreground) { startWhenReleased = true; return; }
        if (!configured() || !foreground || pending || store.timers.anyRinging() || (session != null && session.isActive())) return;
        lastError="";pending=true;
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            waitingForMicPermission=true;
            permissions.askForMicrophone();
            return;
        }
        final int id=++activation;
        Runnable begin=()->{if(id==activation&&foreground&&pending&&!store.timers.anyRinging()){pending=false;beginSession();}else if(id==activation){pending=false;refreshWake();}};
        redraw.run();
        if(wake!=null)wake.pauseThen(begin);else begin.run();
    }

    private void beginSession() {
        lastError = "";drainedAt=0;followUpStart=0;lastFollowUpSound=0;
        startedAt = System.currentTimeMillis();voiceNoted = "";
        // One refusal must not cost him his voice until the app is restarted.
        if (plainness > 0 && android.os.SystemClock.elapsedRealtime() - plainSince > PLAIN_FOR_MS) plain(0);
        final int current=activation;
        LiveSession s = new LiveSession(store.settings.assistantModelId(),
                AssistantPrompt.build(startedAt, TimeZone.getDefault(),store.settings.homeTown),
                new LiveSession.Voices(voiceFor(false), voiceFor(true), store.settings.speechLocales()),
                store.spokeSpanish(ui.i18n().spanish),
                new HouseholdTools(ui.household(),localInfo,store.settings.homeTown).local(store.settings.homeStreet,testServer.isEmpty()?store.geminiKey():""),
                new LiveSession.AudioOut() {
                    @Override public void play(byte[] pcm) {
                        if(current!=activation || pcm.length==0)return;
                        long waiting=pendingBytes.addAndGet(pcm.length);
                        if(waiting>MAX_REPLY_BYTES || pcm.length%2!=0){
                            pendingBytes.addAndGet(-pcm.length);
                            main.post(()->{if(current==activation){lastError="Audio response exceeded buffer";stop();}});
                            return;
                        }
                        if(!playQueue.offer(pcm)){
                            pendingBytes.addAndGet(-pcm.length);
                            main.post(()->{if(current==activation){lastError="Audio response exceeded buffer";stop();}});
                        }
                    }
                    @Override public void flush() { if(current==activation)flushPlayback(); }
                },
                main::post, this);
        session = s;

        URI uri;
        try {
            uri = testServer.isEmpty() ? new URI(LiveSession.ENDPOINT + "?key=" + URLEncoder.encode(store.geminiKey(), "UTF-8")) : new URI(testServer);
        } catch (Exception e) {
            lastError = "Invalid API key format";
            session = null;
            refreshWake();redraw.run();
            return;
        }
        s.usualPitch(usualPitch); s.usualLevel(usualLevel);
        s.canReconnect(plainness, () -> {
            if (session != s) return;
            WebSocketClient next = connection(uri, s);
            s.resume(transport(next), System.currentTimeMillis());
            next.connectAsync();
        });
        WebSocketClient ws = connection(uri, s);
        s.begin(transport(ws), startedAt);

        try {
            requestFocus();
            startPlayback();
            startRecording(s);
            ws.connectAsync();
        } catch(RuntimeException e){lastError="Audio unavailable";stop();return;}
        main.removeCallbacks(watchdog);
        main.postDelayed(watchdog, 500);
    }

    private WebSocketClient connection(URI uri, LiveSession s) {
        final int n = s.connection();
        connectingSince = System.currentTimeMillis();
        WebSocketClient ws = new WebSocketClient(uri, new WebSocketClient.Listener() {
            @Override public void onOpen() { if (s.connection() == n) s.onOpen(); }
            @Override public void onMessage(String text) { if (s.connection() == n) s.onMessage(text, System.currentTimeMillis()); }
            @Override public void onClosed(int code, String reason) { if (s.connection() == n) s.onClosed(code, reason); }
            @Override public void onError(Exception e) { if (s.connection() == n) s.onError(e); }
        });
        socket = ws;
        return ws;
    }
    private static LiveSession.Transport transport(WebSocketClient ws) {
        return new LiveSession.Transport() {
            @Override public void send(String json) throws Exception { ws.sendText(json); }
            @Override public void close() { ws.close(1000, "bye"); }
        };
    }

    // ------------------------------------------------------------ voices

    private String voiceFor(boolean spanish) {
        String chosen = store.settings.regionalVoices() ? store.voice(spanish) : "";
        return chosen.isEmpty() ? org.echoreborn.display.core.assistant.VoiceLibrary.GENERAL : chosen;
    }
    /** Chooses a British and a Spanish voice, once, when there is a key to ask with. Tried at most every ten minutes. */
    private void chooseVoices() {
        if (readingVoices || store.geminiKey().isEmpty() || !testServer.isEmpty() || !store.settings.regionalVoices()
                || !store.voice(false).isEmpty() && !store.voice(true).isEmpty()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (voicesTried >= 0 && now - voicesTried < 600_000) return;
        voicesTried = now; readingVoices = true;
        listVoices((spanish, voices) -> {
            readingVoices = !spanish; // English is answered first
            if (voices != null && !voices.isEmpty() && store.voice(spanish).isEmpty()) useVoice(spanish, voices.get(0));
        });
    }
    interface VoicesFound { /** On the main thread, for English then Spanish; null when Google could not be asked. */ void found(boolean spanish, java.util.List<org.echoreborn.display.core.assistant.VoiceLibrary.Voice> voices); }
    void listVoices(VoicesFound then) {
        final String key = store.geminiKey();
        Thread t = new Thread(() -> {
            for (boolean spanish : new boolean[]{false, true}) {
                java.util.List<org.echoreborn.display.core.assistant.VoiceLibrary.Voice> voices = readVoices(key, spanish);
                main.post(() -> then.found(spanish, voices));
            }
        }, "voice-list");
        t.setDaemon(true); t.start();
    }
    private static java.util.List<org.echoreborn.display.core.assistant.VoiceLibrary.Voice> readVoices(String key, boolean spanish) {
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(org.echoreborn.display.core.assistant.VoiceLibrary.LIST + org.echoreborn.display.core.assistant.VoiceLibrary.locale(spanish)).openConnection();
            c.setConnectTimeout(8000); c.setReadTimeout(12000); c.setRequestProperty("x-goog-api-key", key);
            int code = c.getResponseCode();
            if (code != 200) { android.util.Log.w("EchoRebornVoice", "voice list: " + code); return null; }
            try (java.io.InputStream in = c.getInputStream()) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(); byte[] b = new byte[8192]; int n;
                while ((n = in.read(b)) > 0) { out.write(b, 0, n); if (out.size() > 2_000_000) return null; }
                return org.echoreborn.display.core.assistant.VoiceLibrary.parse(out.toString("UTF-8"), spanish);
            }
        } catch (java.io.IOException e) { return null; }
        finally { if (c != null) c.disconnect(); }
    }
    void useVoice(boolean spanish, org.echoreborn.display.core.assistant.VoiceLibrary.Voice v) {
        plainness = 0; usualPitch[spanish ? 1 : 0] = 0; store.saveVoice(spanish, v.id, v.name); readLevels();
        android.util.Log.i("EchoRebornVoice", (spanish ? "Spanish" : "English") + " voice: " + v.id);
        redraw.run();
    }
    boolean voiceRefused() { return plainness > 0; }

    @Override public void stop() {
        ++activation;pending=false;startWhenReleased=false;
        main.removeCallbacks(watchdog);
        LiveSession s = session;
        if (s != null) {
            if (s.state() == LiveSession.State.ERROR) lastError = s.error();
            s.shutdown();
        }
        session = null;
        socket = null;
        // Stop audio asynchronously; do not restart local detection until both threads exit.
        recording=false;
        if(!cleaning && (recorderThread!=null||playerThread!=null||track!=null)){
            cleaning=true;
            new Thread(()->{
                // Stop active hardware reads and speaker writes before joining either thread.
                AudioRecord r=activeRecorder;
                if(r!=null)try{r.stop();}catch(RuntimeException ignored){}
                AudioTrack playing=track;
                if(playing!=null)try{playing.pause();playing.flush();}catch(RuntimeException ignored){}
                stopRecording();stopPlayback();
                main.post(()->{
                    cleaning=false;abandonFocus();
                    boolean again=startWhenReleased;startWhenReleased=false;
                    if(again&&foreground)ui.talk();else refreshWake();
                    redraw.run();
                });
            },"pepe-release").start();
        }else if(!cleaning){abandonFocus();refreshWake();}
        redraw.run();
    }

    @Override public void sendText(String text) {
        if (session != null) session.sendText(text);
    }

    void onPermissionResult(boolean granted) {
        waitingForMicPermission=false;
        pending=false;
        if (granted) {if(foreground)ui.talk();else resumeAfterPermission=true;}
        else {
            lastError = "Microphone permission is needed";
            redraw.run();
        }
    }

    // ------------------------------------------------------------ LiveSession.Listener

    @Override public void onSessionChanged(LiveSession s) {
        if (s != session) return;
        if (s.plainness() > plainness) {
            plainSince = android.os.SystemClock.elapsedRealtime(); plain(s.plainness());
            android.util.Log.w("EchoRebornVoice", "Gemini refused the voice; simpler setup " + plainness);
        }
        if (!s.voiceNote().equals(voiceNoted)) { voiceNoted = s.voiceNote(); android.util.Log.i("EchoRebornVoice", voiceNoted); }
        if (s.turnComplete()) {
            store.saveSpokeSpanish(s.heardSpanish());
            if (plainness == 0) for (int i = 0; i < 2; i++) store.saveVoiceLevel(i == 1, usualLevel[i]);
        }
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

    /** Opens the microphone again on another input when the first turns out to give nothing. */
    private void record(LiveSession s) { while (recordOnce(s)) { } }
    private boolean recordOnce(LiveSession s) {
        Microphone mic;
        try { mic = new Microphone(IN_RATE, CHUNK_BYTES * 4); }
        catch (RuntimeException e) {
            main.post(() -> { if(session==s){lastError = "Microphone unavailable"; stop();} });
            return false;
        }
        AudioRecord rec = mic.record;
        activeRecorder=rec;
        byte[] buf = new byte[CHUNK_BYTES];
        try {
            if(!recording||session!=s)return false;
            mic.start();
            while (recording && session==s) {
                int n = rec.read(buf, 0, buf.length);
                if(n<0){if(recording&&session==s)main.post(()->{if(session==s){lastError="Microphone read failed";stop();}});break;}
                if(n==0)continue;
                if(mic.another(silent(buf,n)))return true;
                // The microphone hears its own speaker, so Gemini must not hear itself.
                // Do not send any mic frames from reply onset until playback/turn ends.
                if (!s.acceptsMicrophone() || playbackPending()) continue;
                if(s.waitingForFollowUp()){
                    long sum=0;for(int i=0;i+1<n;i+=2){int x=(short)((buf[i]&255)|(buf[i+1]<<8));sum+=(long)x*x;}
                    if(n>0&&sum/(n/2+1)>250L*250)lastFollowUpSound=android.os.SystemClock.elapsedRealtime();
                }
                s.sendAudio(buf, n);
            }
        } catch(RuntimeException e){main.post(()->{if(session==s){lastError="Microphone unavailable";stop();}});}
        finally {
            if(activeRecorder==rec)activeRecorder=null;
            mic.close();
        }
        return false;
    }
    private static boolean silent(byte[] b,int n){for(int i=0;i<n;i++)if(b[i]!=0)return false;return true;}

    private void stopRecording() {
        recording = false;
        Thread t = recorderThread;
        recorderThread = null;
        if (t != null) {
            try { t.join(); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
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
        playQueue.clear();pendingBytes.set(0);writtenFrames=0;writing=false;silentFrames=0;toppedUp=-1;seenHead=-1;
        final AudioTrack t = track;
        playerThread = new Thread(() -> {
            try {
                while (true) {
                    byte[] pcm = playQueue.take();
                    if (pcm.length == 0) break; // poison pill
                    if (pcm == SILENCE) { int n = t.write(pcm, 0, pcm.length); if (n > 0) silentFrames += n / 2; continue; }
                    final int sound=dropped;writing=true;
                    writtenFrames += silentFrames; silentFrames = 0;
                    try {
                        int offset=0;
                        while(offset<pcm.length && track==t && sound==dropped && !Thread.currentThread().isInterrupted()){
                            int n=t.write(pcm,offset,pcm.length-offset);
                            // Cut short because this answer is being dropped, which is no fault of the speaker.
                            if(sound!=dropped)break;
                            if(n<=0){
                                main.post(()->{if(track==t){lastError="Speaker playback failed";stop();}});
                                break;
                            }
                            writtenFrames+=n/2;offset+=n;
                        }
                    } finally { if(sound==dropped)pendingBytes.addAndGet(-pcm.length);writing=false; }
                }
            } catch (InterruptedException | IllegalStateException ignored) { }
        }, "speaker");
        playerThread.start();
    }

    /** Counts answers dropped part-way, so the speaker thread abandons the piece it is in the middle of. */
    private volatile int dropped;
    private void flushPlayback() {
        dropped++;
        playQueue.clear();pendingBytes.set(0);
        AudioTrack t = track;
        if (t != null) {
            try {
                t.pause();
                t.flush();
                writtenFrames=Integer.toUnsignedLong(t.getPlaybackHeadPosition());silentFrames=0;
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
            try { pt.interrupt();pt.join(); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        if (t != null) t.release();
        pendingBytes.set(0);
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

