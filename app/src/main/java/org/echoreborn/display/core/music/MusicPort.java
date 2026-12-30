package org.echoreborn.display.core.music;

/**
 * Music playback seen from the UI and the assistant. The Android
 * implementation uses the observed local media session; unsupported requests
 * must fail openly and never cause an external activity handoff.
 */
public interface MusicPort {
    /** The visible YouTube player and its library, or null for a source that plays elsewhere. */
    default YouTubeSession youtube(){return null;}
    /** Live radio, which works beside either source, or null. */
    default Radio radio(){return null;}
    default boolean playRadio(String station){return false;}
    default void playStation(Radio.Station station){}
    default void stopRadio(){}
    /** What the assistant says when nothing can play yet. */
    default String setupHint(){return "Install "+appName()+" on the display and connect it in Music first.";}
    /** A video's own thumbnail, unaltered. False while it loads. */
    default boolean drawPicture(org.echoreborn.display.core.ui.Painter p,String id,float x,float y,float w,float h){return false;}
    default boolean accountConnected(){return false;}
    default boolean accountBusy(){return false;}
    default String accountStatus(){return "";}
    default String playerName(){return "";}
    default java.util.List<SpotifyProtocol.Item> recent(){return java.util.Collections.emptyList();}
    default java.util.List<SpotifyProtocol.Item> playlists(){return java.util.Collections.emptyList();}
    default java.util.List<SpotifyProtocol.Item> searchResults(){return java.util.Collections.emptyList();}
    default void refreshLibrary(boolean force){}
    default boolean searchLibrary(String query){return false;}
    default boolean playItem(SpotifyProtocol.Item item){return false;}
    default void connectAccount(){}
    default void selectPlayer(){}

    /** True when a supported music app is installed. */
    boolean available();

    /** Name of the music app, for display ("Spotify"). */
    String appName();

    /**
     * Asks the music app to play a specific song. Title is required; artist
     * may be empty. Returns false if no music app could take the request.
     */
    boolean playSong(String title, String artist);

    /** Draw only art provided by the local player. Never fetch or persist it. */
    default boolean drawCover(org.echoreborn.display.core.ui.Painter p, float x, float y, float size) { return false; }
    default boolean volumeAvailable() { return false; }
    default void adjustVolume(boolean up) {}
    default boolean canSkip(boolean forward) { return canControl(); }
    default boolean canToggle(boolean playing) { return canControl(); }
    default boolean playMusic(String query, boolean namedPlaylist){return false;}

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
    /** False when {@link #lyrics()} came from a recording of another length, so its times are not this one's. */
    default boolean lyricsTimed() { return true; }
    /** Whether a person can say which line is being sung. */
    default boolean canSyncLyrics() { return false; }
    /** This line of {@link #lyrics()} is being sung now. */
    default void syncLyrics(int line) {}
    default boolean lyricsLoading() { return false; }
    default boolean lyricsFailed() { return false; }

    /** No-op implementation for previews and devices without a music app. */
    /** Something about this device that would explain playback trouble, or "". */
    default String deviceProblem(boolean es) { return ""; }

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
