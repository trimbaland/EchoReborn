package org.echoreborn.display.core.assistant;

/** The voice assistant as the UI sees it. Implemented on Android by VoiceController. */
public interface VoicePort {
    /** True once a Gemini API key has been entered. */
    boolean configured();

    LiveSession.State state();

    default boolean followUp(){return false;}
    String userText();

    String replyText();

    String error();

    /** Starts a conversation (asks for microphone permission if needed). */
    void start();

    void stop();

    /** Typed input into the current conversation. */
    void sendText(String text);

    VoicePort NONE = new VoicePort() {
        @Override public boolean configured() { return false; }
        @Override public LiveSession.State state() { return LiveSession.State.OFF; }
        @Override public String userText() { return ""; }
        @Override public String replyText() { return ""; }
        @Override public String error() { return ""; }
        @Override public void start() { }
        @Override public void stop() { }
        @Override public void sendText(String text) { }
    };
}
