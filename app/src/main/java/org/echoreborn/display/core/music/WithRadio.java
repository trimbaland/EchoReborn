package org.echoreborn.display.core.music;

import org.echoreborn.display.core.ui.Painter;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The household's music and the radio behind one set of controls, so that
 * "pause", the buttons on the clock and the assistant act on whichever is on.
 */
public final class WithRadio implements MusicPort {
    private final MusicPort music;
    private final Radio radio;
    private final BooleanSupplier spanish;
    public WithRadio(MusicPort music, Radio radio, BooleanSupplier spanish) { this.music = music; this.radio = radio; this.spanish = spanish; radio.whenStarting(this::clear); }

    @Override public Radio radio() { return radio; }
    private boolean tuned() { return radio.active(); }
    /** Whatever was playing gives way, and gives its memory back. */
    private void clear() { YouTubeSession y = music.youtube(); if (y != null) y.giveWay(); else if (music.track().playing) music.pause(); }
    /** A song from YouTube has yet to be found, so the radio plays on until it starts; {@link org.echoreborn.display.core.ui.AppUi} sees to that. */
    private boolean replaced(boolean accepted) { if (accepted && music.youtube() == null) radio.stop(); return accepted; }
    @Override public boolean playRadio(String station) { return radio.play(station); }
    @Override public void playStation(Radio.Station s) { radio.play(s); }
    @Override public void stopRadio() { radio.stop(); }

    @Override public TrackState track() { return tuned() ? radio.track(spanish.getAsBoolean()) : music.track(); }
    @Override public void play() { if (tuned()) radio.resume(); else music.play(); }
    @Override public void pause() { if (tuned()) radio.pause(); else music.pause(); }
    @Override public void next() { if (tuned()) radio.step(1); else music.next(); }
    @Override public void previous() { if (tuned()) radio.step(-1); else music.previous(); }
    @Override public boolean canControl() { return tuned() || music.canControl(); }
    @Override public boolean canSkip(boolean forward) { return tuned() ? radio.canStep() : music.canSkip(forward); }
    @Override public boolean canToggle(boolean playing) { return tuned() || music.canToggle(playing); }
    @Override public boolean playSong(String title, String artist) { return replaced(music.playSong(title, artist)); }
    @Override public boolean playMusic(String query, boolean named) { return replaced(music.playMusic(query, named)); }
    @Override public boolean playItem(SpotifyProtocol.Item item) { return replaced(music.playItem(item)); }
    @Override public boolean drawCover(Painter p, float x, float y, float size) { return !tuned() && music.drawCover(p, x, y, size); }
    @Override public Lrc lyrics() { return tuned() ? Lrc.EMPTY : music.lyrics(); }
    @Override public String plainLyrics() { return tuned() ? "" : music.plainLyrics(); }

    @Override public YouTubeSession youtube() { return music.youtube(); }
    @Override public String setupHint() { return music.setupHint(); }
    @Override public boolean drawPicture(Painter p, String id, float x, float y, float w, float h) { return music.drawPicture(p, id, x, y, w, h); }
    @Override public boolean accountConnected() { return music.accountConnected(); }
    @Override public boolean accountBusy() { return music.accountBusy(); }
    @Override public String accountStatus() { return music.accountStatus(); }
    @Override public String playerName() { return music.playerName(); }
    @Override public List<SpotifyProtocol.Item> recent() { return music.recent(); }
    @Override public List<SpotifyProtocol.Item> playlists() { return music.playlists(); }
    @Override public List<SpotifyProtocol.Item> searchResults() { return music.searchResults(); }
    @Override public void refreshLibrary(boolean force) { music.refreshLibrary(force); }
    @Override public boolean searchLibrary(String query) { return music.searchLibrary(query); }
    @Override public void connectAccount() { music.connectAccount(); }
    @Override public void selectPlayer() { music.selectPlayer(); }
    @Override public boolean available() { return music.available(); }
    @Override public String appName() { return music.appName(); }
    @Override public boolean volumeAvailable() { return music.volumeAvailable(); }
    @Override public void adjustVolume(boolean up) { music.adjustVolume(up); }
    @Override public String lastRequest() { return music.lastRequest(); }
    @Override public boolean hasMediaAccess() { return music.hasMediaAccess(); }
    @Override public boolean supportsSongRequest() { return music.supportsSongRequest(); }
    @Override public String requestStatus() { return music.requestStatus(); }
    @Override public void openProviderSetup() { music.openProviderSetup(); }
    @Override public boolean installProvider() { return music.installProvider(); }
    @Override public void retryLyrics() { music.retryLyrics(); }
    @Override public void requestMediaAccess() { music.requestMediaAccess(); }
    @Override public void setLyricsVisible(boolean visible) { music.setLyricsVisible(visible); }
    @Override public boolean lyricsTimed() { return music.lyricsTimed(); }
    @Override public boolean canSyncLyrics() { return !tuned() && music.canSyncLyrics(); }
    @Override public void syncLyrics(int line) { if (!tuned()) music.syncLyrics(line); }
    @Override public boolean lyricsLoading() { return !tuned() && music.lyricsLoading(); }
    @Override public boolean lyricsFailed() { return !tuned() && music.lyricsFailed(); }
    @Override public String deviceProblem(boolean es) { return music.deviceProblem(es); }
}
