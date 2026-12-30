package org.echoreborn.display.core.assistant;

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
    /** Speech locale such as en-GB; empty leaves it to Gemini, which then leans to American. */
    private final String speechLocale;
    private volatile boolean localeRefused;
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
            "set_volume","set_brightness","control_music","play_song","play_music","play_radio","play_favourites","favourite_song","show_weather","set_reminder","show_recipe","open_saved_recipe","list_to_phone"));
    private final ExecutorService lookupWorker=java.util.concurrent.Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"live-lookup");t.setDaemon(true);return t;
    });
    private final java.util.ArrayDeque<byte[]> startupAudio = new java.util.ArrayDeque<>();
    private int startupBytes;
    private static final int MAX_STARTUP_BYTES = 80_000; // 2.5 seconds, after activation only
    private final List<String> toolLog = new ArrayList<>();

    public LiveSession(String model, String systemPrompt, String speechLocale, HouseholdTools tools, AudioOut audio,
                       Executor main, Listener listener) {
        this.model = model;
        this.speechLocale = speechLocale;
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
    /** Gemini would not start with this speech locale; the next conversation should leave it out. */
    public boolean localeRefused() { return localeRefused; }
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
        clearTurn();
        micEpoch++;turnComplete=false;replyStarted=false;replyInterrupted=false;newTurn=true;followUp=true;
        lastActivity=now;changed();return true;
    }
    private void clearTurn(){dismissAt=0;commandDone=keepOpen=spoke=false;}
    static final long STALL_MS=12_000;
    /** The answer stopped arriving part-way: Wi-Fi or the connection went without saying so. */
    public boolean stalled(long now,boolean playback){
        return isActive()&&replyStarted&&!turnComplete&&!toolPending&&!playback&&now-lastActivity>STALL_MS;
    }
    /** Suppress captured sound as soon as the model responds. */
    public boolean acceptsMicrophone() {
        return !dismissRequested && !replyStarted && !turnComplete && !transportClosed && !serverGoingAway && !toolPending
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
        answered=asked=closing=false;clearTurn();
        setState(State.CONNECTING);
    }

    /** Transport is open: send the setup message. */
    public void onOpen() {
        send(setupMessage());
    }

    public String setupMessage() {
        Map<String, Object> speech = Json.o("voiceConfig", Json.o("prebuiltVoiceConfig", Json.o("voiceName","Charon")));
        if (!speechLocale.isEmpty()) speech.put("languageCode", speechLocale);
        Map<String, Object> setup = Json.o(
                "model", "models/" + model,
                "generationConfig", Json.o("responseModalities", Json.a("AUDIO"),
                        "speechConfig", speech),
                "realtimeInputConfig", Json.o("activityHandling","NO_INTERRUPTION","automaticActivityDetection", Json.o("prefixPaddingMs",100,"silenceDurationMs",600)),
                "systemInstruction", Json.o("parts", Json.a(Json.o("text", systemPrompt))),
                "tools", Json.a(Json.o("functionDeclarations", tools.declarations())),
                "inputAudioTranscription", Json.o(),
                "outputAudioTranscription", Json.o());
        return Json.write(Json.o("setup", setup));
    }

    /** Only post-activation mic data; hold at most 2.5s while the socket opens. */
    public synchronized void sendAudio(byte[] pcm16k, int length) {
        if (!acceptsMicrophone() || length <= 0 || length > pcm16k.length || length > MAX_STARTUP_BYTES) return;
        if (state == State.CONNECTING) {
            if (startupBytes+length <= MAX_STARTUP_BYTES) {
                startupAudio.addLast(java.util.Arrays.copyOf(pcm16k,length)); startupBytes+=length;
            }
            return;
        }
        if (state != State.LISTENING && state != State.SPEAKING) return;
        sendChunk(length == pcm16k.length ? pcm16k : java.util.Arrays.copyOf(pcm16k,length));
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
        userText = text;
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
                startupBytes=0;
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
        if (parts != null) {
            for (Object p : parts) {
                String data = Json.str(Json.path(p, "inlineData", "data"));
                if (data != null && !data.isEmpty()) {
                    try {
                        followUp=false;replyStarted=true;
                        audio.play(Base64.getDecoder().decode(data));spoke=true;
                    } catch (IllegalArgumentException ignored) { }
                    if (state != State.SPEAKING) { state = State.SPEAKING; dirty = true; }
                }
            }
        }
        if (Boolean.TRUE.equals(c.get("turnComplete"))) {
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
        transport = null; transportClosed=true;followUp=false;toolPending=false;lookupWorker.shutdownNow();
        if (state == State.CONNECTING) {
            localeRefused = !speechLocale.isEmpty() && reason != null && reason.toLowerCase(java.util.Locale.ROOT).contains("language");
            fail(describeClose(code, reason));
        } else if (state != State.ERROR && replyStarted) {
            // Even a socket close can precede local speaker drain. Preserve received PCM.
            if (!turnComplete || code!=1000) error="Gemini connection ended during the response";
            turnComplete=true; setState(State.LISTENING);
        } else if (state != State.ERROR) {
            setState(State.OFF);
        }
    }

    public void onError(Exception e) {
        String message=e instanceof java.net.UnknownHostException ? "No internet connection" : "Couldn't reach Gemini";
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
