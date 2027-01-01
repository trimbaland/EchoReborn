package org.echoreborn.display.core.assistant;

import org.echoreborn.display.core.music.MusicPort;
import org.echoreborn.display.core.shopping.ShoppingList;
import org.echoreborn.display.core.timers.TimerBook;
import org.echoreborn.display.core.util.Json;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Feeds recorded-style Live API server messages to the session; no network. */
public class LiveSessionTest {

    static final class FakeMusic implements MusicPort {
        boolean installed = true;
        String last = "";
        final List<String> actions = new ArrayList<>();
        @Override public boolean available() { return installed; }
        @Override public String appName() { return "Spotify"; }
        @Override public boolean playSong(String title, String artist) {
            last = artist.isEmpty() ? title : title + " — " + artist;
            actions.add("song:" + last);
            return true;
        }
        @Override public void play() { actions.add("play"); }
        @Override public void pause() { actions.add("pause"); }
        @Override public void next() { actions.add("next"); }
        @Override public void previous() { actions.add("previous"); }
        @Override public String lastRequest() { return last; }
    }

    static final class FakeHousehold implements HouseholdTools.Household {
        final TimerBook timers = new TimerBook();
        final ShoppingList shopping = new ShoppingList();
        final FakeMusic music = new FakeMusic();
        long now = 1_700_000_000_000L;
        int timerSaves, shoppingSaves;
        @Override public TimerBook timers() { return timers; }
        @Override public ShoppingList shopping() { return shopping; }
        @Override public MusicPort music() { return music; }
        @Override public long now() { return now; }
        @Override public void timersChanged() { timerSaves++; }
        @Override public void shoppingChanged() { shoppingSaves++; }
    }

    private final List<String> sent = new CopyOnWriteArrayList<>();
    private final List<byte[]> played = new CopyOnWriteArrayList<>();
    private int flushes;
    private FakeHousehold home;
    private LiveSession session;

    @Before public void setUp() {
        home = new FakeHousehold();
        session = new LiveSession("gemini-3.8-live", AssistantPrompt.build(home.now, TimeZone.getTimeZone("Europe/London")), new LiveSession.Voices("Brit","Madrid",true), false,
                new HouseholdTools(home),
                new LiveSession.AudioOut() {
                    @Override public void play(byte[] pcm) { played.add(pcm); }
                    @Override public void flush() { flushes++; }
                },
                Runnable::run, s -> { });
        session.begin(new LiveSession.Transport() {
            @Override public void send(String json) { sent.add(json); }
            @Override public void close() { }
        }, home.now);
    }

    /** Sends run on a background thread; wait for them. */
    private String lastSent(int expectedCount) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (sent.size() < expectedCount && System.nanoTime() < deadline) Thread.sleep(5);
        assertTrue("expected " + expectedCount + " sends, got " + sent.size(), sent.size() >= expectedCount);
        return sent.get(expectedCount - 1);
    }

    @Test public void setupMessageShape() throws Exception {
        session.onOpen();
        Object setup = Json.path(Json.parse(lastSent(1)), "setup");
        assertEquals("models/gemini-3.8-live", Json.path(setup, "model"));
        assertEquals(Json.a("AUDIO"), Json.path(setup, "generationConfig", "responseModalities"));
        assertEquals("Brit",Json.path(setup,"generationConfig","speechConfig","voiceConfig","prebuiltVoiceConfig","voiceName"));
        assertEquals("en-GB",Json.path(setup,"generationConfig","speechConfig","languageCode"));
        assertNotNull(Json.path(setup, "inputAudioTranscription"));
        assertNotNull(Json.path(setup, "outputAudioTranscription"));
        String prompt = Json.str(((Map<?, ?>) Json.arr(Json.path(setup, "systemInstruction", "parts")).get(0)).get("text"));
        assertTrue("the accent leads the prompt", prompt.startsWith("ACCENT:")&&prompt.indexOf("Received Pronunciation")<200);
        List<Object> fns = Json.arr(Json.path(Json.arr(Json.path(setup, "tools")).get(0), "functionDeclarations"));
        List<String> names = new ArrayList<>();
        for (Object f : fns) names.add(Json.str(Json.path(f, "name")));
        assertTrue(names.containsAll(java.util.Arrays.asList("set_timer", "add_to_shopping_list", "play_song", "control_music")));
        assertEquals("NO_INTERRUPTION",Json.path(setup,"realtimeInputConfig","activityHandling"));
        assertEquals(LiveSession.State.CONNECTING, session.state());
    }

    // ------------------------------------------------------------ a voice for each language

    private int reconnects;
    private void listening() {
        session.canReconnect(0, () -> { reconnects++; session.resume(new LiveSession.Transport() {
            @Override public void send(String json) { sent.add(json); }
            @Override public void close() { }
        }, home.now); });
        session.onMessage("{\"setupComplete\":{}}", home.now);
    }
    private void hears(String text) { session.onMessage(Json.write(Json.o("serverContent", Json.o("inputTranscription", Json.o("text", text)))), home.now); }
    private void says(String text) { session.onMessage(Json.write(Json.o("serverContent", Json.o("outputTranscription", Json.o("text", text)))), home.now); }
    private void speaks(int bytes) {
        String data = java.util.Base64.getEncoder().encodeToString(new byte[bytes]);
        session.onMessage(Json.write(Json.o("serverContent", Json.o("modelTurn", Json.o("parts", Json.a(Json.o("inlineData", Json.o("data", data))))))), home.now);
    }
    private Object speech() { return Json.path(Json.parse(session.setupMessage()), "setup", "generationConfig", "speechConfig"); }
    private void voiceIs(String locale, String name) {
        assertEquals(locale, Json.path(speech(), "languageCode")); assertEquals(name, Json.path(speech(), "voiceConfig", "prebuiltVoiceConfig", "voiceName"));
    }

    @Test public void spanishOnAnEnglishDisplayGetsTheSpanishVoiceBeforeAnythingIsHeard() throws Exception {
        listening(); session.sendAudio(new byte[3200], 3200); lastSent(1);
        hears("¿Qué tiempo hace hoy?"); speaks(960);
        assertEquals(1, reconnects); assertTrue("not a word in the wrong voice", played.isEmpty());
        assertEquals(LiveSession.State.CONNECTING, session.state()); voiceIs("es-ES", "Madrid");
        assertTrue(session.setupMessage().contains("ACENTO: Eres un hombre español"));
        session.onOpen(); lastSent(2); session.onMessage("{\"setupComplete\":{}}", home.now);
        String again = lastSent(3); assertTrue("the question is asked again", again.contains("audio/pcm;rate=16000"));
        assertTrue("what was said, then a pause", java.util.Base64.getDecoder().decode(Json.str(Json.path(Json.parse(again), "realtimeInput", "audio", "data"))).length == 3200 + 22_400);
        hears("¿Qué tiempo hace hoy?"); says("Hace sol en casa."); speaks(960); assertEquals(1, played.size()); assertEquals(1, reconnects); 
        session.onMessage("{\"serverContent\":{\"turnComplete\":true}}", home.now); assertTrue(session.heardSpanish());
    }
    @Test public void englishStaysOnTheEnglishVoice() {
        listening(); hears("What's the weather like today?"); speaks(960); assertTrue("a moment for the answer's language", played.isEmpty()); speaks(19200);
        assertEquals(0, reconnects); assertEquals(2, played.size()); voiceIs("en-GB", "Brit");
    }
    @Test public void aCommandInTheOtherLanguageIsCarriedOutOnce() {
        listening(); int before = home.timers.all().size(); hears("Pon un temporizador de diez minutos");
        String call = "{\"toolCall\":{\"functionCalls\":[{\"id\":\"1\",\"name\":\"set_timer\",\"args\":{\"name\":\"Pasta\",\"duration_seconds\":600}}]}}";
        session.onMessage(call, home.now); assertEquals(1, reconnects); assertEquals("not yet", before, home.timers.all().size());
        session.onMessage("{\"setupComplete\":{}}", home.now); hears("Pon un temporizador de diez minutos"); session.onMessage(call, home.now);
        assertEquals(before + 1, home.timers.all().size()); assertEquals(1, reconnects);
    }
    @Test public void anUnclearQuestionWaitsForTheAnswersLanguage() {
        listening(); hears("Bizum"); speaks(960); assertTrue("held back", played.isEmpty());
        says("Es una forma de pagar con el móvil."); assertEquals(1, reconnects); assertTrue(played.isEmpty());
    }
    @Test public void anUnclearAnswerIsNeverLost() {
        listening(); hears("Hmm"); speaks(960); assertTrue(played.isEmpty());
        session.onMessage("{\"serverContent\":{\"turnComplete\":true}}", home.now); assertEquals(1, played.size()); assertEquals(0, reconnects);
        assertTrue(session.resumeAfterPlayback(home.now + 1000)); speaks(960); for (int i = 0; i < 5; i++) speaks(9600);
        assertTrue("a long one starts within a second", played.size() > 1);
    }
    @Test public void theOtherLanguageLaterOnKeepsTheThread() {
        listening(); hears("What is the capital of France?"); says("Paris."); session.onMessage("{\"serverContent\":{\"turnComplete\":true}}", home.now);
        assertTrue(session.resumeAfterPlayback(home.now + 1000)); hears("¿Y cuántos habitantes tiene?"); speaks(960);
        assertEquals(1, reconnects); assertTrue(session.setupMessage().contains("capital of France"));
    }
    @Test public void refusedVoicesFallBackWithoutLosingPepe() {
        session.canReconnect(0, () -> reconnects++);
        session.onClosed(1007, "Requested voice api_name 'Brit' is not available for model"); assertEquals(1, reconnects); voiceIs("en-GB", "Charon");
        session.onClosed(1007, "Unsupported language code 'en-GB' for model"); assertEquals(2, reconnects); voiceIs(null, "Charon");
        session.onClosed(1008, "models/gemini-4-live is not found"); assertEquals(3, reconnects); voiceIs("en-GB", "Charon");
        session.onClosed(1008, "model not found"); assertEquals(3, reconnects); assertEquals(LiveSession.State.ERROR, session.state());
    }
    @Test public void otherRefusalsAreShown() {
        session.canReconnect(0, () -> reconnects++); session.onClosed(1007, "API key not valid");
        assertEquals(0, reconnects); assertEquals(0, session.plainness()); assertEquals("Gemini rejected the API key", session.error());
    }
    @Test public void languagesAreToldApart() {
        for (String s : new String[]{"What's the weather like today?", "Set a timer for ten minutes", "Play Vivir mi vida de Marc Anthony", "Hola Pepe, what time is it?", "Turn off the kitchen lights", "Play the radio", "How do you make a tortilla de patatas?"}) assertEquals(s, "en", SpokenLanguage.of(s));
        for (String s : new String[]{"¿Qué tiempo hace hoy?", "Pon un temporizador de diez minutos", "Pon Shape of You", "Hey Pepe, qué hora es", "Apaga la luz de la cocina", "Añade leche a la lista", "Cuánto queda", "Hoy hace sol y no va a llover."}) assertEquals(s, "es", SpokenLanguage.of(s));
        for (String s : new String[]{"", "Pepe", "Bizum", "no", "test question"}) assertEquals(s, "", SpokenLanguage.of(s));
    }
    @Test public void voicesComeFromTheRightCountryAndTheSmartOnesLead() {
        String gb = "{\"voices\":[{\"type\":\"prebuilt\",\"id\":\"Geezer\",\"language_code\":\"en-GB\",\"region_code\":\"GB\",\"gender\":\"male\",\"accent\":\"British\",\"description\":\"Gruff cockney\"},"
            + "{\"id\":\"Plain\",\"language_code\":\"en-GB\",\"gender\":\"male\",\"accent\":\"British\",\"description\":\"Warm\"},{\"id\":\"Posh\",\"display_name\":\"Hugo\",\"language_code\":\"en-GB\",\"gender\":\"Male\",\"accent\":\"British\",\"description\":\"Polished and refined\"},"
            + "{\"id\":\"Glasgow\",\"language_code\":\"en-GB\",\"gender\":\"male\",\"accent\":\"Scottish\"},{\"id\":\"Her\",\"language_code\":\"en-GB\",\"gender\":\"female\"}]}";
        List<VoiceLibrary.Voice> v = VoiceLibrary.parse(gb, false); assertEquals(2, v.size()); assertEquals("Posh", v.get(0).id); assertEquals("Hugo", v.get(0).name);
        String es = "{\"voices\":[{\"id\":\"Mex\",\"language_code\":\"es-MX\",\"gender\":\"male\"},{\"id\":\"Odd\",\"language_code\":\"es-ES\",\"gender\":\"male\",\"accent\":\"Mexican\"},{\"id\":\"Iker\",\"language_code\":\"es-ES\",\"region_code\":\"ES\",\"gender\":\"male\",\"accent\":\"Castilian\"}]}";
        v = VoiceLibrary.parse(es, true); assertEquals(1, v.size()); assertEquals("Iker", v.get(0).id);
        for (String bad : new String[]{"", "[]", "{}", "{\"voices\":[1,null,{}]}"}) assertTrue(VoiceLibrary.parse(bad, true).isEmpty());
    }

    // ------------------------------------------------------------ keeping his own voice

    /** A buzz at this height, like a voice: 24 kHz, in pieces of a tenth of a second. */
    private void speaksAt(int hz, int tenths) {
        for (int k = 0; k < tenths; k++) {
            byte[] b = new byte[4800];
            for (int i = 0; i < 2400; i++) { double t = (k * 2400 + i) / 24000.0; int v = 0; for (int h = 1; h < 6; h++) v += 4000 / h * Math.sin(2 * Math.PI * hz * h * t); b[2 * i] = (byte) v; b[2 * i + 1] = (byte) (v >> 8); }
            session.onMessage(Json.write(Json.o("serverContent", Json.o("modelTurn", Json.o("parts", Json.a(Json.o("inlineData", Json.o("data", Base64.getEncoder().encodeToString(b)))))))), home.now);
        }
    }
    private void finishes() { session.onMessage("{\"serverContent\":{\"turnComplete\":true}}", home.now); }
    private boolean hasTools() { return Json.path(Json.parse(session.setupMessage()), "setup", "tools") != null; }

    @Test public void anotherVoicePartWayIsStoppedAndTheAnswerReadAgain() throws Exception {
        float[] usual = new float[2]; session.usualPitch(usual); listening();
        hears("What's the weather like today?"); says("It is nine degrees and the rain"); speaksAt(110, 20); assertEquals(20, played.size());
        speaksAt(210, 30); int heard = played.size(); assertTrue("caught within about a second: " + heard, heard < 32); assertEquals(1, flushes);
        says(" will stop at three."); assertEquals("waits for all the words", 0, reconnects); finishes();
        assertEquals(1, reconnects); assertFalse(session.turnComplete()); assertFalse("nothing can be done twice", hasTools()); voiceIs("en-GB", "Brit");
        assertFalse(session.acceptsMicrophone()); assertEquals("a bad answer teaches nothing", 0, usual[0], 0);
        session.onMessage("{\"setupComplete\":{}}", home.now); assertTrue(lastSent(1).contains("It is nine degrees and the rain will stop at three."));
        says("It is nine degrees and the rain will stop at three."); speaksAt(110, 20); finishes();
        assertEquals(heard + 20, played.size()); assertEquals(110, usual[0], 4); assertTrue(session.turnComplete());
        assertTrue("then it listens as usual", session.resumeAfterPlayback(home.now + 1000)); assertEquals(2, reconnects); assertTrue(hasTools()); assertTrue(session.acceptsMicrophone());
    }
    @Test public void aVoiceThatSlipsTwiceIsNotHeardOut() {
        session.usualPitch(new float[]{110, 0}); listening();
        hears("What's the weather like today?"); says("It is nine degrees."); speaksAt(210, 20); finishes(); assertEquals(1, reconnects);
        session.onMessage("{\"setupComplete\":{}}", home.now); int before = played.size(); says("It is nine degrees."); speaksAt(210, 40); finishes();
        assertTrue(played.size() - before < 12); assertEquals(1, reconnects); assertFalse(session.resumeAfterPlayback(home.now + 1000));
    }
    @Test public void aNaturallyHighVoiceIsAcceptedAndRemembered() {
        float[] usual = new float[2]; session.usualPitch(usual); listening();
        hears("What's the weather like today?"); says("It is nine degrees."); speaksAt(200, 20); finishes(); assertEquals(1, reconnects);
        session.onMessage("{\"setupComplete\":{}}", home.now); int before = played.size(); says("It is nine degrees."); speaksAt(200, 20); finishes();
        assertEquals(20, played.size() - before); assertEquals(200, usual[0], 8);
    }
    @Test public void commandsInAStoppedAnswerStillHappenOnce() {
        session.usualPitch(new float[]{110, 0}); listening(); int before = home.timers.all().size();
        hears("Set a timer for ten minutes"); says("Of course."); speaksAt(210, 20);
        call("set_timer", Json.o("name", "Pasta", "duration_seconds", 600), home.now); says(" Pasta, ten minutes."); finishes();
        assertEquals(1, reconnects); session.onMessage("{\"setupComplete\":{}}", home.now); says("Of course. Pasta, ten minutes."); speaksAt(110, 15); finishes();
        assertEquals(before + 1, home.timers.all().size()); assertFalse("a finished command closes", session.resumeAfterPlayback(home.now + 1000));
    }
    @Test public void anAnswerInTheOtherLanguageAfterACommandGetsItsVoiceWithoutRepeatingIt() {
        listening(); int before = home.timers.all().size(); hears("Set a timer for ten minutes");
        call("set_timer", Json.o("name", "Pasta", "duration_seconds", 600), home.now); speaks(960); assertTrue(played.isEmpty());
        says("He puesto el temporizador de la pasta en diez minutos."); speaks(960); finishes();
        assertTrue("nothing in the English voice", played.isEmpty()); assertEquals(1, reconnects); voiceIs("es-ES", "Madrid"); assertFalse(hasTools());
        assertEquals(before + 1, home.timers.all().size());
    }
    @Test public void aSpanishTitleDoesNotMakeAnEnglishAnswerSpanish() {
        listening(); hears("Play some Spanish music please"); says("Playing Vivir mi vida de Marc Anthony now."); speaks(19200);
        assertEquals(0, reconnects); assertEquals(1, played.size()); voiceIs("en-GB", "Brit");
    }
    @Test public void aBusyModelIsNotARefusedVoice() {
        session.canReconnect(0, () -> reconnects++); session.onClosed(1011, "The model is overloaded. Please try again later.");
        assertEquals(0, reconnects); assertEquals(0, session.plainness());
    }

    @Test public void naturalDismissalsDoNotMatchOtherCommands(){
        for(String phrase:new String[]{"Bye Pepe","Goodbye, Pepe!","That's all Pepe","Stop listening","¡Adiós, Pepe!","Hasta luego Pepe","Ya está, Pepe","Pepe, deja de escuchar"})
            assertTrue(phrase, LiveSession.isDismissal(phrase));
        for(String phrase:new String[]{"Stop music","Stop the timer","Pepe","Hey Pepe","Hola Pepe","Thanks Pepe can you play Toxic","Pepe stop the music","Say goodbye Pepe"})
            assertFalse(phrase, LiveSession.isDismissal(phrase));
    }
    @Test public void englishDismissalClosesWithoutReply(){
        session.onMessage("{\"setupComplete\":{}}",home.now);
        session.onMessage(Json.write(Json.o("serverContent",Json.o("inputTranscription",Json.o("text","Thanks ")))),home.now);
        session.onMessage(Json.write(Json.o("serverContent",Json.o("inputTranscription",Json.o("text","Pepe.")))),home.now);
        assertEquals(LiveSession.State.OFF,session.state());
        assertTrue(played.isEmpty());
    }

    @Test public void spanishDismissalClosesWithoutReply(){
        session.onMessage("{\"setupComplete\":{}}",home.now);
        session.onMessage(Json.write(Json.o("serverContent",Json.o("inputTranscription",Json.o("text","¡Gracias, Pepe!")))),home.now);
        assertEquals(LiveSession.State.OFF,session.state());
        assertTrue(played.isEmpty());
    }

    private void hear(String text,long at){session.onMessage(Json.write(Json.o("serverContent",Json.o("inputTranscription",Json.o("text",text)))),at);}
    private void answer(String text,long at){session.onMessage(Json.write(Json.o("serverContent",Json.o("outputTranscription",Json.o("text",text),"turnComplete",true))),at);}
    private void call(String name,Object args,long at){session.onMessage(Json.write(Json.o("toolCall",Json.o("functionCalls",Json.a(Json.o("id","c1","name",name,"args",args))))),at);}

    @Test public void plainThanksClosesAfterAPauseButNotMidSentence(){
        session.onMessage("{\"setupComplete\":{}}",home.now);
        hear("Thanks",home.now);
        assertTrue(session.dismissPending());assertTrue(session.isActive());
        session.confirmDismissal(home.now+300);assertTrue("still within the pause",session.isActive());
        hear(", and set a timer",home.now+400);
        assertFalse(session.dismissPending());
        session.confirmDismissal(home.now+5000);assertTrue("it was a request",session.isActive());
    }
    @Test public void confirmedThanksCloses(){
        session.onMessage("{\"setupComplete\":{}}",home.now);
        hear("Vale, gracias",home.now);session.confirmDismissal(home.now+LiveSession.DISMISS_PAUSE_MS);
        assertEquals(LiveSession.State.OFF,session.state());assertTrue(played.isEmpty());
    }
    @Test public void goodbyeIsNotAnsweredAloud(){
        session.onMessage("{\"setupComplete\":{}}",home.now);
        hear("That's all",home.now);
        session.onMessage("{\"serverContent\":{\"modelTurn\":{\"parts\":[{\"inlineData\":{\"data\":\"AAAAAA==\"}}]}}}",home.now+200);
        assertEquals(LiveSession.State.OFF,session.state());assertTrue(played.isEmpty());
    }
    @Test public void geminiCanEndTheConversationInItsOwnJudgement(){
        session.onMessage("{\"setupComplete\":{}}",home.now);
        hear("mm we should paint this wall some time",home.now);
        call(HouseholdTools.END_CONVERSATION,Json.o(),home.now);
        assertEquals(LiveSession.State.OFF,session.state());assertTrue(played.isEmpty());
    }
    @Test public void endingAfterSpeechLetsItFinish(){
        session.onMessage("{\"setupComplete\":{}}",home.now);
        session.onMessage("{\"serverContent\":{\"modelTurn\":{\"parts\":[{\"inlineData\":{\"data\":\"AAAAAA==\"}}]}}}",home.now);
        call(HouseholdTools.END_CONVERSATION,Json.o(),home.now);
        assertTrue(session.isActive());assertTrue(session.turnComplete());assertEquals(0,flushes);
        assertFalse("then the controller closes it",session.resumeAfterPlayback(home.now+900));
    }
    @Test public void finishedCommandDoesNotKeepListening(){
        session.onMessage("{\"setupComplete\":{}}",home.now);
        call("set_timer",Json.o("name","pasta","duration_seconds",720),home.now);
        answer("Pasta, twelve minutes.",home.now);
        assertFalse(session.resumeAfterPlayback(home.now+900));assertEquals("",session.error());
    }
    @Test public void failedCommandsQuestionsAndListsStayOpen(){
        session.onMessage("{\"setupComplete\":{}}",home.now);
        call("cancel_timer",Json.o("name","oven"),home.now);answer("There is no oven timer.",home.now);
        assertTrue("failed, so let them try again",session.resumeAfterPlayback(home.now+900));
        call("set_timer",Json.o("name","rice","duration_seconds",600),home.now+1000);answer("Done. Shall I add one for the pasta?",home.now+1000);
        assertTrue("Pepe asked something",session.resumeAfterPlayback(home.now+2000));
        call("add_to_shopping_list",Json.o("items",Json.a("milk")),home.now+3000);answer("Added milk.",home.now+3000);
        assertTrue("shopping usually comes in several goes",session.resumeAfterPlayback(home.now+4000));
    }

    @Test public void audioFlowsOnlyAfterSetupComplete() throws Exception {
        session.sendAudio(new byte[320], 320);
        Thread.sleep(50);
        assertTrue(sent.isEmpty());
        session.onMessage("{\"setupComplete\":{}}", home.now);
        assertEquals(LiveSession.State.LISTENING, session.state());
        byte[] pcm = new byte[3200];
        pcm[0] = 7;
        session.sendAudio(pcm, 3200);
        assertEquals(320,Base64.getDecoder().decode(Json.str(Json.path(Json.parse(lastSent(1)),"realtimeInput","audio","data"))).length);
        Object input = Json.path(Json.parse(lastSent(2)), "realtimeInput", "audio");
        assertEquals("audio/pcm;rate=16000", Json.path(input, "mimeType"));
        assertEquals(7, Base64.getDecoder().decode(Json.str(Json.path(input, "data")))[0]);
    }

    @Test public void replyAudioTranscriptsAndInterruption() {
        session.onMessage("{\"setupComplete\":{}}", home.now);
        String audio = Base64.getEncoder().encodeToString("pcm!".getBytes(StandardCharsets.US_ASCII));
        session.onMessage("{\"serverContent\":{\"inputTranscription\":{\"text\":\"¿Cuánto falta\"}}}", home.now);
        session.onMessage("{\"serverContent\":{\"inputTranscription\":{\"text\":\" para la pasta?\"}}}", home.now);
        session.onMessage("{\"serverContent\":{\"modelTurn\":{\"parts\":[{\"inlineData\":{\"mimeType\":\"audio/pcm;rate=24000\",\"data\":\""
                + audio + "\"}}]},\"outputTranscription\":{\"text\":\"Quedan cinco minutos.\"}}}", home.now);
        assertEquals(LiveSession.State.SPEAKING, session.state());
        assertEquals("¿Cuánto falta para la pasta?", session.userText());
        assertEquals("Quedan cinco minutos.", session.replyText());
        assertEquals("pcm!", new String(played.get(0), StandardCharsets.US_ASCII));

        session.onMessage("{\"serverContent\":{\"interrupted\":true}}", home.now);
        assertEquals(LiveSession.State.LISTENING, session.state());
        assertEquals(0,flushes);
        assertFalse(session.acceptsMicrophone());

        session.onMessage("{\"serverContent\":{\"turnComplete\":true}}", home.now);
        // A server-interrupted answer is not reopened, protecting the remaining audio.
        assertFalse(session.resumeAfterPlayback(home.now+1000));
        assertFalse(session.acceptsMicrophone());
        assertTrue(session.turnComplete());
        // Late transcription cannot reopen the microphone.
        session.onMessage("{\"serverContent\":{\"inputTranscription\":{\"text\":\"Thanks\"}}}", home.now);
        assertEquals("¿Cuánto falta para la pasta?", session.userText());
        assertEquals("Quedan cinco minutos.", session.replyText());
    }

    @Test public void followUpReusesSocketOnlyAfterSpeakerDrain() throws Exception {
        session.onMessage("{\"setupComplete\":{}}",home.now);
        session.onMessage("{\"serverContent\":{\"outputTranscription\":{\"text\":\"It is 9am.\"},\"turnComplete\":true}}",home.now);
        assertFalse(session.acceptsMicrophone());assertFalse(session.waitingForFollowUp());
        session.sendAudio(new byte[320],320);
        assertTrue(session.resumeAfterPlayback(home.now+2000));
        assertTrue(session.acceptsMicrophone());assertTrue(session.waitingForFollowUp());
        assertEquals("It is 9am.",session.replyText());
        session.sendAudio(new byte[320],320);lastSent(1);
        session.onMessage("{\"serverContent\":{\"inputTranscription\":{\"text\":\"And sunset?\"}}}",home.now+3000);
        assertFalse(session.waitingForFollowUp());assertEquals("And sunset?",session.userText());assertEquals("",session.replyText());
        session.onMessage("{\"serverContent\":{\"outputTranscription\":{\"text\":\"At 6pm.\"},\"turnComplete\":true}}",home.now+4000);
        assertFalse(session.acceptsMicrophone());assertTrue(session.resumeAfterPlayback(home.now+5000));
        session.onClosed(1000,"");
        assertFalse(session.resumeAfterPlayback(home.now+6000));assertFalse(session.acceptsMicrophone());
    }

    @Test public void microphoneStopsAtFirstReplyAndSocketCloseKeepsAudio() throws Exception {
        session.onMessage("{\"setupComplete\":{}}",home.now);
        assertTrue(session.acceptsMicrophone());
        session.onMessage("{\"serverContent\":{\"outputTranscription\":{\"text\":\"Answer\"}}}",home.now);
        assertFalse(session.acceptsMicrophone());
        session.sendAudio(new byte[320],320);
        Thread.sleep(25);assertTrue(sent.isEmpty());
        session.onMessage("{\"serverContent\":{\"modelTurn\":{\"parts\":[{\"inlineData\":{\"data\":\"AAAAAA==\"}}]}}}",home.now);
        assertEquals(1,played.size());
        session.onMessage("{\"goAway\":{}}",home.now);
        assertTrue(session.isActive());assertEquals(0,flushes);
        session.onClosed(1000,"");
        assertTrue(session.turnComplete());assertTrue(session.isActive());assertEquals(0,flushes);
    }

    @Test public void toolCallsRunLocallyAndRespondWithIds() throws Exception {
        session.onMessage("{\"setupComplete\":{}}", home.now);
        session.onMessage("{\"toolCall\":{\"functionCalls\":["
                + "{\"id\":\"c1\",\"name\":\"set_timer\",\"args\":{\"name\":\"pasta\",\"duration_seconds\":720}},"
                + "{\"id\":\"c2\",\"name\":\"add_to_shopping_list\",\"args\":{\"items\":[\"leche\",\"eggs\"]}},"
                + "{\"id\":\"c3\",\"name\":\"play_song\",\"args\":{\"title\":\"Mediterráneo\",\"artist\":\"Joan Manuel Serrat\"}}"
                + "]}}", home.now);
        assertEquals("Pasta", home.timers.all().get(0).name);
        assertEquals(720_000L, home.timers.all().get(0).durationMs);
        assertEquals(2, home.shopping.all().size());
        assertEquals("song:Mediterráneo — Joan Manuel Serrat", home.music.actions.get(0));
        assertEquals(1, home.timerSaves);

        Object resp = Json.parse(lastSent(1));
        List<Object> rs = Json.arr(Json.path(resp, "toolResponse", "functionResponses"));
        assertEquals(3, rs.size());
        assertEquals("c1", Json.path(rs.get(0), "id"));
        assertEquals("set_timer", Json.path(rs.get(0), "name"));
        assertEquals(Boolean.TRUE, Json.path(rs.get(0), "response", "result", "ok"));
        assertEquals(Json.a("Leche", "Eggs"), Json.path(rs.get(1), "response", "result", "added"));
    }

    @Test public void goAwayEndsCleanlyAndSetupErrorsAreReadable() {
        session.onMessage("{\"setupComplete\":{}}", home.now);
        session.onMessage("{\"goAway\":{\"timeLeft\":\"50s\"}}", home.now);
        assertEquals(LiveSession.State.OFF, session.state());

        assertEquals("Gemini rejected the API key", LiveSession.describeClose(1007, "API key not valid. Please pass a valid API key."));
        assertEquals("Gemini closed the connection (1011)", LiveSession.describeClose(1011, ""));
    }

    @Test public void closeDuringConnectIsAnError() {
        session.onClosed(1007, "API key not valid.");
        assertEquals(LiveSession.State.ERROR, session.state());
        assertEquals("Gemini rejected the API key", session.error());
    }

    @Test public void malformedMessagesAreIgnored() {
        session.onMessage("not json", home.now);
        session.onMessage("[]", home.now);
        assertEquals(LiveSession.State.CONNECTING, session.state());
    }

    @Test public void anAnswerCutOffByLostWifiIsNoticed() {
        long t=home.now;
        session.onOpen();session.onMessage("{\"setupComplete\":{}}",t);
        assertFalse("listening is not a stall",session.stalled(t+60_000,false));
        session.onMessage(Json.write(Json.o("serverContent",Json.o("outputTranscription",Json.o("text","The capital of")))),t+1000);
        assertFalse(session.stalled(t+5000,false));
        assertFalse("still speaking what arrived",session.stalled(t+60_000,true));
        assertTrue(session.stalled(t+1000+LiveSession.STALL_MS+1,false));
        session.onMessage(Json.write(Json.o("serverContent",Json.o("turnComplete",true))),t+2000);
        assertFalse("a finished answer is not a stall",session.stalled(t+60_000,false));
    }
    @Test public void aFailingLookupIsReportedInsteadOfStoppingTheApp() throws Exception {
        LiveSession broken=new LiveSession("m","p",new LiveSession.Voices("Charon","Charon",false),false,new HouseholdTools(new FakeHouseholdWithBrokenLights()),new LiveSession.AudioOut(){
            @Override public void play(byte[] pcm){}
            @Override public void flush(){}
        },Runnable::run,s->{});
        broken.begin(new LiveSession.Transport(){@Override public void send(String json){sent.add(json);}@Override public void close(){}},home.now);
        broken.onOpen();broken.onMessage("{\"setupComplete\":{}}",home.now);
        broken.onMessage(Json.write(Json.o("toolCall",Json.o("functionCalls",Json.a(Json.o("id","c1","name","list_devices","args",Json.o()))))),home.now);
        assertTrue(lastSent(2).contains("\"ok\":false"));
    }
    private static final class FakeHouseholdWithBrokenLights implements HouseholdTools.Household {
        @Override public TimerBook timers(){return new TimerBook();}
        @Override public ShoppingList shopping(){return new ShoppingList();}
        @Override public MusicPort music(){return MusicPort.NONE;}
        @Override public long now(){return 0;}
        @Override public void timersChanged(){}
        @Override public void shoppingChanged(){}
        @Override public org.echoreborn.display.core.home.LightPort lights(){return new org.echoreborn.display.core.home.LightPort(){
            @Override public Map<String,Object> describe(){throw new IllegalStateException("odd reply");}
        };}
    }
}
