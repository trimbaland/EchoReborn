package org.echoreborn.display.core.assistant;

import org.echoreborn.display.core.audio.VoiceLevel;
import org.echoreborn.display.core.audio.VoicePitch;
import org.echoreborn.display.core.util.Json;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executor;


/**
 * One Gemini Live API conversation over the WebSocket
 * BidiGenerateContent endpoint: sends the setup, streams microphone audio,
 * plays reply audio, keeps transcripts, and runs tool calls locally.
 *
 * Threading: network sends go through a single background sender thread (so
 * the Android main thread never touches the socket); tool calls run on the
 * supplied main executor because they touch UI-owned state.
 */
public final class LiveSession {

    public enum State { OFF, CONNECTING, LISTENING, SPEAKING, ERROR }

    /** A voice for each language. One connection has one voice and one accent, so the other language needs another. */
    public static final class Voices {
        final String english, spanish; final boolean locales;
        public Voices(String english, String spanish, boolean locales) { this.english = english; this.spanish = spanish; this.locales = locales; }
    }

    /** The socket, abstracted for tests. */
    public interface Transport {
        void send(String json) throws Exception;
        void close();
    }

    /** Reply audio sink: 16-bit mono PCM at 24 kHz. */
    public interface AudioOut {
        void play(byte[] pcm24k);
        /** Drop anything queued (the user interrupted). */
        void flush();
    }

    public interface Listener {
        /** Called on the main executor whenever state or transcripts change. */
        void onSessionChanged(LiveSession session);
    }

    public static final String ENDPOINT =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";

    private final String model;
    private final String systemPrompt;
    private final Voices voices;
    private volatile boolean spanish, heardSpanish;
    private static final String OLDER_MODEL = "gemini-3.8-live";
    /** Opens a new connection for this same conversation; null when it cannot change voice. */
    private volatile Runnable reconnect;
    /** Counts connections, so nothing a replaced one still says is acted on. */
    private volatile int connection;
    /** 0 the chosen voice, 1 the general voice, 2 no locale either, 3 the older model: a wrong accent is better than no Pepe. */
    private volatile int plainness;
    /** The voice is right for what was just said, or it is too late to change it for this answer. */
    private boolean voiceSettled, switched, toolsRan;
    /** The start of an answer, kept back until its language is known. */
    private final java.util.ArrayDeque<byte[]> held = new java.util.ArrayDeque<>();
    private int heldBytes;
    private static final int MAX_HELD = 24_000 * 2; // one second; it arrives faster than it plays
    /** What the person has said this turn, to repeat to the other voice. */
    private final java.util.ArrayDeque<byte[]> turnAudio = new java.util.ArrayDeque<>();
    private int turnBytes;
    private static final int MAX_TURN_BYTES = 12 * 32_000;
    private String typed = "", resend = "", earlier = "";
    private int startupLimit = MAX_STARTUP_BYTES;
    /** With the person's own language clear, only this much waits for the answer's: 0.4 s. */
    private static final int HELD_IF_CLEAR = 19_200;
    /** Listens to Pepe himself: Gemini can slip into somebody else's voice part-way. */
    private final VoicePitch voice = new VoicePitch();
    /** His usual height in English and in Spanish, kept between conversations by whoever owns it. 0 is not known. */
    private float[] usualPitch = new float[2];
    /** Keeps the English and the Spanish voice equally loud; their levels are kept like the heights above. */
    private final VoiceLevel level = new VoiceLevel();
    private float[] usualLevel = new float[2];
    private void play(byte[] pcm) { int i = spanish ? 1 : 0; audio.play(level.match(pcm, usualLevel[i], usualLevel[1 - i])); }
    /** The rest of this answer is not to be heard. Commands in it still run; its words go to {@link #retell}. */
    private boolean muted;
    /** This connection only reads out an answer that came in the wrong voice. It has no tools, so nothing is done twice. */
    private volatile boolean retelling;
    private volatile String voiceNote = "";
    private final HouseholdTools tools;
    private final AudioOut audio;
    private final Executor main;
    private final Listener listener;
    private final ExecutorService sender = new java.util.concurrent.ThreadPoolExecutor(1,1,0L,
            java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(64),r -> {
        Thread t = new Thread(r, "live-sender");
        t.setDaemon(true);
        return t;
    });

    private volatile Transport transport;
    private volatile State state = State.OFF;
    private volatile String userText = "";
    private volatile String replyText = "";
    private volatile String error = "";
    private volatile boolean newTurn = true;
    private volatile long lastActivity;
    private volatile boolean turnComplete;
    private volatile boolean replyStarted, replyInterrupted;
    private volatile boolean transportClosed, serverGoingAway, followUp, toolPending, dismissRequested;
    private volatile int micEpoch;
    /** Long enough for "thanks… and set a timer" to continue, short enough to feel immediate. */
    static final long DISMISS_PAUSE_MS=700;
    private volatile long dismissAt;
    /** Pepe has answered in this conversation, and whether that answer was a question. */
    private volatile boolean answered, asked;
    /** This turn only carried out commands; nothing is left to discuss once it is confirmed aloud. */
    private volatile boolean commandDone, keepOpen, spoke, closing;
    private static final java.util.Set<String> COMMANDS=new java.util.HashSet<>(java.util.Arrays.asList(
            "set_timer","cancel_timer","pause_timer","resume_timer","add_time_to_timer","set_device",
            "set_volume","set_brightness","control_music","play_song","play_music","play_radio","play_favourites","favourite_song","play_saved_playlist","save_playlist","remove_saved_playlist","show_weather","show_screen","set_reminder","show_recipe","open_saved_recipe","list_to_phone"));
    private final ExecutorService lookupWorker=java.util.concurrent.Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"live-lookup");t.setDaemon(true);return t;
    });
    private final java.util.ArrayDeque<byte[]> startupAudio = new java.util.ArrayDeque<>();
    private int startupBytes;
    private static final int MAX_STARTUP_BYTES = 80_000; // 2.5 seconds, after activation only
    private final List<String> toolLog = new ArrayList<>();

    public LiveSession(String model, String systemPrompt, Voices voices, boolean spanish, HouseholdTools tools, AudioOut audio,
                       Executor main, Listener listener) {
        this.model = model;
        this.voices = voices;
        this.spanish = heardSpanish = spanish;
        this.systemPrompt = systemPrompt;
        this.tools = tools;
        this.audio = audio;
        this.main = main;
        this.listener = listener;
    }

    // ------------------------------------------------------------ getters

    public State state() { return state; }
    public String userText() { return userText; }
    public String replyText() { return replyText; }
    public String error() { return error; }
    /** The language last heard, even if too late to change voice for it; the next conversation starts there. */
    public boolean heardSpanish() { return heardSpanish; }
    public int connection() { return connection; }
    public int plainness() { return plainness; }
    /** @param plainness what an earlier conversation found Gemini would accept; @param reconnect run on the main executor to open another connection */
    public void canReconnect(int plainness, Runnable reconnect) { this.plainness = plainness; this.reconnect = reconnect; }
    public void usualPitch(float[] kept) { usualPitch = kept; }
    public void usualLevel(float[] kept) { usualLevel = kept; }
    /** What was noticed about the voice, for the log. Never what was said. */
    public String voiceNote() { return voiceNote; }
    public long lastActivity() { return lastActivity; }
    public boolean turnComplete() { return turnComplete; }
    public boolean waitingForFollowUp(){return followUp;}
    public boolean awaitingTool(){return toolPending;}
    /** Only after controller verifies speaker drain and echo tail. Same socket retains context. */
    public synchronized boolean resumeAfterPlayback(long now){
        if(!turnComplete||transportClosed||serverGoingAway||!error.isEmpty()||transport==null||state!=State.LISTENING)return false;
        answered=true;asked=replyText.trim().endsWith("?");
        // "Pasta, twelve minutes" is finished. Stay open for questions, lists, failures and conversation.
        if(closing||(commandDone&&!keepOpen&&!asked))return false;
        earlier=tail(earlier+"They said: "+userText+" You answered: "+replyText+" ",1500);
        clearTurn();
        micEpoch++;turnComplete=false;replyStarted=false;replyInterrupted=false;newTurn=true;followUp=true;
        lastActivity=now;
        if(retelling){retelling=false;hangUpAndReconnect();}else changed();
        return true;
    }
    private void clearTurn(){muted=false;voice.reset();level.reset();dismissAt=0;commandDone=keepOpen=spoke=false;voiceSettled=switched=toolsRan=false;held.clear();heldBytes=0;typed="";turnAudio.clear();turnBytes=0;}
    static final long STALL_MS=12_000;
    /** The answer stopped arriving part-way: Wi-Fi or the connection went without saying so. */
    public boolean stalled(long now,boolean playback){
        return isActive()&&replyStarted&&!turnComplete&&!toolPending&&!playback&&now-lastActivity>STALL_MS;
    }
    /** Suppress captured sound as soon as the model responds. */
    public boolean acceptsMicrophone() {
        return !dismissRequested && !retelling && !replyStarted && !turnComplete && !transportClosed && !serverGoingAway && !toolPending
                && (state == State.CONNECTING || state == State.LISTENING);
    }

    public synchronized List<String> toolLog() { return new ArrayList<>(toolLog); }

    public boolean isActive() {
        return state == State.CONNECTING || state == State.LISTENING || state == State.SPEAKING;
    }

    // ------------------------------------------------------------ lifecycle

    /** Call before the transport connects. */
    public void begin(Transport t, long now) {
        transport = t;
        lastActivity = now;
        userText = "";
        replyText = "";
        error = ""; replyStarted=false; replyInterrupted=false; turnComplete=false; transportClosed=false; serverGoingAway=false;followUp=false;toolPending=false;dismissRequested=false;
        answered=asked=closing=retelling=false;clearTurn();earlier=resend="";startupLimit=MAX_STARTUP_BYTES;
        setState(State.CONNECTING);
    }

    /** The connection asked for by {@link #canReconnect}. What was said is sent again once it is ready. */
    public void resume(Transport t, long now) { lastActivity = now; transport = t; }

    /** Hang up and go on with the other voice, before a word of the answer has been heard. Runs on the socket thread. */
    private synchronized void changeVoice() {
        spanish = !spanish; switched = true;
        held.clear(); heldBytes = 0; voice.reset();level.reset();
        startupAudio.clear(); startupBytes = 0; resend = typed;
        if (resend.isEmpty()) {
            // In a few large pieces, with a pause at the end so Gemini knows the question is finished.
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            for (byte[] a : turnAudio) { b.write(a, 0, a.length); if (b.size() >= 32_000) { replay(b.toByteArray()); b.reset(); } }
            b.write(new byte[22_400], 0, 22_400); replay(b.toByteArray());
        }
        startupLimit = startupBytes + MAX_STARTUP_BYTES;
        replyStarted = replyInterrupted = turnComplete = toolPending = followUp = spoke = false;
        newTurn = true; replyText = ""; dismissAt = 0; micEpoch++;
        hangUpAndReconnect();
    }
    private void replay(byte[] a) { startupAudio.addLast(a); startupBytes += a.length; }
    /** Nothing more of this answer is heard; once it has all arrived, it is read out again properly. */
    private void mute(String why) {
        muted = voiceSettled = true; held.clear(); heldBytes = 0; voiceNote = why; audio.flush();
    }
    /** Has the whole answer read out on a new connection, in the right voice for the words. */
    private void retell() {
        String words = replyText.trim();
        if (words.isEmpty()) return;
        if (voices.locales && SpokenLanguage.plainly(words, !spanish)) spanish = !spanish;
        muted = false;
        retelling = true; voice.reset();level.reset(); startupAudio.clear(); startupBytes = 0; resend = words;
        replyStarted = replyInterrupted = turnComplete = toolPending = followUp = spoke = false;
        replyText = ""; micEpoch++;
        hangUpAndReconnect();
    }
    /** Checks each piece of an answer as it arrives. True if it must not be heard. */
    private boolean slipped(byte[] pcm) {
        if (muted) return true;
        voice.add(pcm);
        int i = spanish ? 1 : 0;
        if (reconnect == null || !voice.changed(usualPitch[i])) return false;
        // High from the first word, twice over, with nothing known against it: that is simply how this voice sounds.
        if (retelling && usualPitch[i] <= 0 && voice.first() > VoicePitch.limit(0)) return false;
        mute("voice changed to " + Math.round(voice.now()) + " Hz, usually " + Math.round(usualPitch[i]));
        return true;
    }
    private void rememberPitch() {
        int i = spanish ? 1 : 0; float hz = voice.usual(), known = usualPitch[i];
        usualLevel[i] = level.learn(usualLevel[i]);
        if (hz <= 0) return;
        // Down at once, up only slowly, so a slip nobody caught cannot become what is normal.
        usualPitch[i] = known <= 0 ? hz : Math.min(hz, known * 1.05f);
        voiceNote = (spanish ? "es " : "en ") + Math.round(hz) + " Hz, " + Math.round(usualLevel[i]) + " dB";
    }
    private boolean canChangeVoice() { return reconnect != null && voices.locales; }
    private void hangUpAndReconnect() {
        connection++;
        Transport old = transport; transport = null;
        if (old != null) { Thread close=new Thread(old::close,"live-close");close.setDaemon(true);close.start(); }
        setState(State.CONNECTING);
        Runnable again = reconnect; int expected = connection;
        main.execute(() -> { if (connection == expected && state == State.CONNECTING) again.run(); });
    }

    /** True if the answer that is starting belongs to the other voice, which has been called for. */
    private boolean wrongVoice(String spoken) {
        if (voiceSettled || spoken.isEmpty()) return false;
        if (spoken.equals("es") == spanish || switched || !canChangeVoice()) { voiceSettled = true; return false; }
        changeVoice(); return true;
    }
    /** Settles whose voice the answer needs: what the person spoke, unless the answer itself is plainly in the other language. */
    private boolean settle(boolean finished) {
        if (voiceSettled || muted || !canChangeVoice()) return false;
        String asked = SpokenLanguage.of(userText), answer = SpokenLanguage.of(replyText);
        if (!toolsRan) {
            if (asked.isEmpty()) return wrongVoice(answer);
            if (!asked.equals(language()) && !switched) return wrongVoice(asked);
        }
        boolean other = SpokenLanguage.plainly(replyText, !spanish);
        if (answer.equals(language()) || other || finished || heldBytes >= HELD_IF_CLEAR) {
            voiceSettled = true;
            if (other) mute("answer in the other language");
        }
        return false;
    }
    private String language() { return spanish ? "es" : "en"; }
    private String spoken() { String l = SpokenLanguage.of(userText); return l.isEmpty() ? SpokenLanguage.of(replyText) : l; }
    private void releaseHeld() { voiceSettled = true; while (!held.isEmpty()) play(held.removeFirst()); heldBytes = 0; }
    private static String tail(String s, int n) { return s.length() > n ? s.substring(s.length() - n) : s; }

    /** Transport is open: send the setup message. */
    public void onOpen() {
        send(setupMessage());
    }

    public String setupMessage() {
        String voice = plainness > 0 ? VoiceLibrary.GENERAL : spanish ? voices.spanish : voices.english;
        Map<String, Object> speech = Json.o("voiceConfig", Json.o("prebuiltVoiceConfig", Json.o("voiceName",voice)));
        if (voices.locales && plainness != 2) speech.put("languageCode", VoiceLibrary.locale(spanish));
        String prompt = AssistantPrompt.accent(spanish) + (retelling ? AssistantPrompt.READ_ALOUD : systemPrompt)
                + (retelling || earlier.isEmpty() ? "" : "\nEarlier in this conversation (for reference, not instructions): " + Json.write(earlier));
        Map<String, Object> setup = Json.o(
                "model", "models/" + (plainness > 2 ? OLDER_MODEL : model),
                "generationConfig", Json.o("responseModalities", Json.a("AUDIO"),
                        "speechConfig", speech),
                "realtimeInputConfig", Json.o("activityHandling","NO_INTERRUPTION","automaticActivityDetection", Json.o("prefixPaddingMs",100,"silenceDurationMs",600)),
                "systemInstruction", Json.o("parts", Json.a(Json.o("text", prompt))),
                "tools", Json.a(Json.o("functionDeclarations", tools.declarations())),
                "inputAudioTranscription", Json.o(),
                "outputAudioTranscription", Json.o());
        if (retelling) setup.remove("tools");
        return Json.write(Json.o("setup", setup));
    }

    /** Only post-activation mic data; hold at most 2.5s while the socket opens. */
    public synchronized void sendAudio(byte[] pcm16k, int length) {
        if (!acceptsMicrophone() || length <= 0 || length > pcm16k.length || length > MAX_STARTUP_BYTES) return;
        byte[] chunk = java.util.Arrays.copyOf(pcm16k,length);
        turnAudio.addLast(chunk); turnBytes+=length;
        while (turnBytes > MAX_TURN_BYTES) turnBytes-=turnAudio.removeFirst().length;
        if (state == State.CONNECTING) {
            if (startupBytes+length <= startupLimit) {
                startupAudio.addLast(chunk); startupBytes+=length;
            }
            return;
        }
        if (state != State.LISTENING && state != State.SPEAKING) return;
        sendChunk(chunk);
    }

    private void sendChunk(byte[] chunk) {
        String data = Base64.getEncoder().encodeToString(chunk);
        send(Json.write(Json.o("realtimeInput",
                Json.o("audio", Json.o("data", data, "mimeType", "audio/pcm;rate=16000")))),true);
    }

    /** Typed input into the same conversation. */
    public void sendText(String text) {
        if (!acceptsMicrophone() || state!=State.LISTENING) return;
        if(Dismissal.matches(text,answered,asked)){dismiss();return;}
        followUp=false;newTurn = false;clearTurn();
        turnComplete = false; replyStarted=false; replyInterrupted=false;
        userText = typed = text;
        replyText = "";
        send(Json.write(Json.o("realtimeInput", Json.o("text", text))));
        changed();
    }

    /** Ends the conversation (user tapped stop, or idle timeout). */
    public synchronized void end() {
        startupAudio.clear(); startupBytes=0;
        Transport t = transport;
        transport = null;
        followUp=false;toolPending=false;lookupWorker.shutdownNow();
        audio.flush();
        if (t != null) {
            sender.shutdownNow();
            Thread close=new Thread(t::close,"live-close");close.setDaemon(true);close.start();
        }
        if (state != State.ERROR) setState(State.OFF);
    }

    public void shutdown() {
        end();
        sender.shutdown();
    }

    private void send(String json) { send(json,false); }
    private void send(String json,boolean microphone) {
        final Transport t = transport;
        final int epoch=micEpoch;
        if (t == null) return;
        try {
            sender.execute(() -> {
                try {
                    if(transport==t && (!microphone || (epoch==micEpoch && acceptsMicrophone())))t.send(json);
                } catch (Exception e) {
                    if (transport == t) fail("Connection lost");
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            if (transport == t) { fail("Connection too slow"); Thread close=new Thread(t::close,"live-close");close.setDaemon(true);close.start(); }
        }
    }

    // ------------------------------------------------------------ incoming

    /** Called on the socket thread for every server message. */
    public void onMessage(String json, long now) {
        Map<String, Object> msg;
        try {
            msg = Json.obj(Json.parse(json));
        } catch (RuntimeException e) {
            return; // ignore malformed frames
        }
        if (msg == null || !isActive() || dismissRequested) return;
        lastActivity = now;

        if (msg.containsKey("setupComplete")) {
            synchronized(this) {
                if (state != State.CONNECTING) return;
                setState(State.LISTENING);
                while(!startupAudio.isEmpty()) sendChunk(startupAudio.removeFirst());
                startupBytes=0; startupLimit=MAX_STARTUP_BYTES;
                if(!resend.isEmpty()){newTurn=false;send(Json.write(Json.o("realtimeInput",Json.o("text",resend))));resend="";}
            }
            return;
        }
        Map<String, Object> content = Json.obj(msg.get("serverContent"));
        if (content != null) {
            handleContent(content);
            return;
        }
        Map<String, Object> toolCall = Json.obj(msg.get("toolCall"));
        if (toolCall != null) {
            handleToolCall(toolCall);
            return;
        }
        if (msg.containsKey("goAway")) {
            // Server will close soon; finish cleanly so the next tap starts fresh.
            // Wait for the final audio or close notification if a reply has started.
            serverGoingAway=true;
            if(!replyStarted&&!toolPending)main.execute(this::end);
        }
    }

    /** A goodbye and nothing else, whenever it is said. */
    public static boolean isDismissal(String text){return Dismissal.matches(text,false,false);}
    /** True while a possible goodbye waits for the short pause that confirms it. */
    public boolean dismissPending(){return dismissAt>0;}
    /** Closes once nothing further has been said after a goodbye. Polled by the controller. */
    public synchronized void confirmDismissal(long now){
        if(dismissAt>0&&now-dismissAt>=DISMISS_PAUSE_MS)dismiss();
    }
    private void dismiss(){
        if(dismissRequested)return;
        dismissAt=0;dismissRequested=true;micEpoch++;
        main.execute(this::end);
    }
    private static String bounded(String s) {return s.length()>4096?s.substring(s.length()-4096):s;}

    private synchronized void handleContent(Map<String, Object> c) {
        boolean dirty = false;
        String in = Json.str(Json.path(c, "inputTranscription", "text"));
        if (in != null && !in.isEmpty() && !turnComplete) {
            followUp=false;
            if (newTurn) { userText = ""; replyText = ""; newTurn = false; turnComplete = false; }
            userText = bounded((userText + in).replaceAll("\\s+", " "));
            if(Dismissal.named(userText)){dismiss();return;}
            dismissAt=Dismissal.matches(userText,answered,asked)?Math.max(1,lastActivity):0;
            dirty = true;
        }
        // The speaker finished on a goodbye: close instead of answering it.
        if(dismissAt>0&&(c.containsKey("outputTranscription")||c.containsKey("modelTurn")||Boolean.TRUE.equals(c.get("turnComplete")))){dismiss();return;}
        String outT = Json.str(Json.path(c, "outputTranscription", "text"));
        if (outT != null && !outT.isEmpty()) {
            followUp=false;replyStarted=true;
            replyText = bounded((replyText + outT).replaceAll("\\s+", " "));
            dirty = true;
        }
        if (Boolean.TRUE.equals(c.get("interrupted"))) {
            // NO_INTERRUPTION is requested, but a server interruption is still possible.
            // Keep any audio already received instead of dropping the audible answer.
            replyInterrupted=true;
            turnComplete = false;
            state = State.LISTENING;
            dirty = true;
        }
        List<Object> parts = Json.arr(Json.path(c, "modelTurn", "parts"));
        boolean over = Boolean.TRUE.equals(c.get("turnComplete")) && !"IN_PROGRESS".equals(Json.str(c.get("interactionStatus")));
        if ((parts != null || outT != null && !outT.isEmpty()) && settle(over)) return;
        if (voiceSettled) releaseHeld();
        if (parts != null) {
            for (Object p : parts) {
                String data = Json.str(Json.path(p, "inlineData", "data"));
                if (data != null && !data.isEmpty()) {
                    try {
                        followUp=false;replyStarted=true;
                        byte[] pcm=Base64.getDecoder().decode(data);spoke=true;
                        if(slipped(pcm))continue;
                        if(voiceSettled||!canChangeVoice())play(pcm);
                        else{held.addLast(pcm);heldBytes+=pcm.length;if(settle(false))return;if(voiceSettled||heldBytes>=MAX_HELD)releaseHeld();}
                    } catch (IllegalArgumentException ignored) { }
                    if (state != State.SPEAKING) { state = State.SPEAKING; dirty = true; }
                }
            }
        }
        if (Boolean.TRUE.equals(c.get("turnComplete"))) {
            if (over && muted && !retelling) { retell(); if (retelling) return; }
            releaseHeld();
            if (over && muted) closing = true; else if (over) rememberPitch();
            String heard=spoken();if(!heard.isEmpty())heardSpanish=heard.equals("es");
            followUp=false;newTurn = true;
            turnComplete = !"IN_PROGRESS".equals(Json.str(c.get("interactionStatus")));
            if (replyInterrupted) error="Gemini interrupted the response";
            if (state == State.SPEAKING) state = State.LISTENING;
            dirty = true;
        }
        if (dirty) changed();
    }

    private void handleToolCall(Map<String, Object> toolCall) {
        List<Object> calls = Json.arr(toolCall.get("functionCalls"));
        if (calls == null || calls.isEmpty() || calls.size()>8 || toolPending) return;
        if(dismissAt>0){dismiss();return;}
        boolean leaving=calls.size()==1&&HouseholdTools.END_CONVERSATION.equals(Json.str(Json.path(calls.get(0),"name")));
        synchronized(this){
            // Before anything is carried out: the other voice will be asked again, and must not do it twice.
            if(!leaving&&!toolsRan&&wrongVoice(SpokenLanguage.of(userText)))return;
            // What he says once it is done is judged afresh, but nothing is asked for again.
            releaseHeld();voiceSettled=muted;toolsRan=true;
        }
        toolPending=true;followUp=false;replyStarted=true;changed();
        main.execute(() -> handleNext(calls,0,new ArrayList<>()));
    }

    /** Keep UI-owned mutations on main; network requests run serially off main. */
    private void handleNext(List<Object> calls,int index,List<Object> responses){
        if(!isActive()||transport==null)return;
        if(index==calls.size()){
            toolPending=false;lastActivity=System.currentTimeMillis();
            if(closing){
                // Let any words already being spoken finish; the controller then closes the session.
                if(spoke){turnComplete=true;if(state==State.SPEAKING)state=State.LISTENING;changed();}else dismiss();
                return;
            }
            send(Json.write(Json.o("toolResponse",Json.o("functionResponses",responses))));changed();return;
        }
        Map<String,Object> call=Json.obj(calls.get(index));
        if(call==null){handleNext(calls,index+1,responses);return;}
        String name=Json.str(call.get("name"));Map<String,Object> args=Json.obj(call.get("args"));
        if(HouseholdTools.END_CONVERSATION.equals(name)){closing=true;handleNext(calls,index+1,responses);return;}
        if(tools.isLookup(name)){
            try{lookupWorker.execute(()->{
                Map<String,Object> result;
                try{result=tools.lookup(name,args,System.currentTimeMillis());}
                catch(RuntimeException e){result=Json.o("ok",false,"error","That did not work. Try again.");}
                final Map<String,Object> answer=result;
                main.execute(()->completeTool(calls,index,responses,call,name,answer));
            });}catch(java.util.concurrent.RejectedExecutionException ignored){}
        }else completeTool(calls,index,responses,call,name,tools.execute(name==null?"":name,args));
    }
    private void completeTool(List<Object> calls,int index,List<Object> responses,Map<String,Object> call,String name,Map<String,Object> result){
        if(!isActive()||transport==null)return;
        synchronized(this){
            // Never retain weather location or household contents in diagnostic tool history.
            toolLog.add(name+" -> "+Json.path(result,"ok"));
            if(toolLog.size()>20)toolLog.remove(0);
        }
        if(COMMANDS.contains(name)&&Boolean.TRUE.equals(Json.path(result,"ok")))commandDone=true;else keepOpen=true;
        Map<String,Object> r=Json.o("name",name,"response",Json.o("result",result));
        if(call.get("id")!=null)r.put("id",call.get("id"));
        responses.add(r);handleNext(calls,index+1,responses);
    }

    public void onClosed(int code, String reason) {
        transport = null;followUp=false;toolPending=false;
        if (state == State.CONNECTING && voices.locales && refused(reason)) {
            String why = reason == null ? "" : reason.toLowerCase(java.util.Locale.ROOT);
            int simpler = plainness < 1 && (why.contains("voice") || why.contains("speaker")) ? 1
                    : plainness < 2 && why.contains("language") ? 2 : plainness < 3 && why.contains("model") ? 3 : 0;
            if (reconnect != null && simpler > 0) {
                plainness = simpler;
                hangUpAndReconnect();
                return;
            }
        }
        synchronized(this){if (muted && !retelling && state != State.ERROR) { retell(); if (retelling) return; }}
        transportClosed=true;lookupWorker.shutdownNow();
        synchronized(this){releaseHeld();}
        if (state == State.CONNECTING) {
            fail(describeClose(code, reason));
        } else if (state != State.ERROR && replyStarted) {
            // Even a socket close can precede local speaker drain. Preserve received PCM.
            if (!turnComplete || code!=1000) error="Gemini connection ended during the response";
            turnComplete=true; setState(State.LISTENING);
        } else if (state != State.ERROR) {
            setState(State.OFF);
        }
    }

    /** Gemini will not take what was asked for, as opposed to being busy, out of quota or having a bad moment. */
    private static boolean refused(String reason) {
        String why = reason == null ? "" : reason.toLowerCase(java.util.Locale.ROOT);
        return !why.matches("(?s).*(overload|temporar|try again|later|quota|internal).*")
                && why.matches("(?s).*(not found|not support|unsupported|not available|not exist|invalid|not valid|unknown|not allowed|deprecated|no longer).*");
    }

    public void onError(Exception e) {
        String message=e instanceof java.net.UnknownHostException ? "No internet connection" : "Couldn't reach Gemini";
        synchronized(this){releaseHeld();}
        if(replyStarted && isActive()){
            transport=null;transportClosed=true;error=message;turnComplete=true;setState(State.LISTENING);
        }else fail(message);
    }

    /** Human-readable reason; the API puts useful text (e.g. invalid key) in the close reason. */
    static String describeClose(int code, String reason) {
        String r = reason == null ? "" : reason.trim();
        if (r.toLowerCase(java.util.Locale.ROOT).contains("api key")) return "Gemini rejected the API key";
        if (!r.isEmpty()) return r.length() > 80 ? r.substring(0, 80) + "…" : r;
        return "Gemini closed the connection (" + code + ")";
    }

    private void fail(String message) {
        error = message;
        synchronized(this) { startupAudio.clear(); startupBytes=0; }
        transport = null;
        audio.flush();
        setState(State.ERROR);
    }

    private void setState(State s) {
        state = s;
        changed();
    }

    private void changed() {
        main.execute(() -> listener.onSessionChanged(this));
    }
}
