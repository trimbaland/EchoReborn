package org.echoreborn.display.core.music;

/**
 * Music playback seen from the UI and the assistant. The Android
 * implementation uses the observed local media session; unsupported requests
 * must fail openly and never cause an external activity handoff.
 */
public interface MusicPort {
    /** True when a supported music app is installed. */
    boolean available();

    /** Name of the music app, for display ("Spotify"). */
    String appName();

    /**
     * Asks the music app to play a specific song. Title is required; artist
     * may be empty. Returns false if no music app could take the request.
     */
    boolean playSong(String title, String artist);

    void play();

    void pause();

    void next();

    void previous();

    /** Last song requested ("Mediterráneo — Serrat"), or empty. */
    String lastRequest();

    /** Actual observed playback, never the last request. */
    default TrackState track() { return TrackState.EMPTY; }
    default boolean canControl() { return available(); }
    default boolean hasMediaAccess() { return false; }
    default boolean supportsSongRequest() {return available();}
    default String requestStatus(){return "";}
    default void openProviderSetup() {}
    /** One-time user-initiated opening of the official app store listing. */
    default boolean installProvider(){return false;}
    default void retryLyrics() {}
    default void requestMediaAccess() {}
    default void setLyricsVisible(boolean visible) {}
    default Lrc lyrics() { return Lrc.EMPTY; }
    default String plainLyrics() { return ""; }
    default boolean lyricsLoading() { return false; }
    default boolean lyricsFailed() { return false; }

    /** No-op implementation for previews and devices without a music app. */
    MusicPort NONE = new MusicPort() {
        @Override public boolean available() { return false; }
        @Override public String appName() { return "Spotify"; }
        @Override public boolean playSong(String title, String artist) { return false; }
        @Override public void play() { }
        @Override public void pause() { }
        @Override public void next() { }
        @Override public void previous() { }
        @Override public String lastRequest() { return ""; }
    };
}
