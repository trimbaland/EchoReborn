package org.echoreborn.display.core.music;

/** Actual player metadata. A request is never itself a track. */
public final class TrackState {
    public static final TrackState EMPTY = new TrackState("", "", "", 0, 0, false, false);
    public final String title, artist, album;
    public final long durationMs, positionMs;
    public final boolean playing, advertisement;
    public TrackState(String title, String artist, String album, long durationMs,
                      long positionMs, boolean playing, boolean advertisement) {
        this.title = title == null ? "" : title;
        this.artist = artist == null ? "" : artist;
        this.album = album == null ? "" : album;
        this.durationMs = Math.max(0, durationMs);
        this.positionMs = Math.max(0, this.durationMs > 0 ? Math.min(positionMs, this.durationMs) : positionMs);
        this.playing = playing;
        this.advertisement = advertisement;
    }
    public boolean hasTrack() { return !title.isEmpty(); }
    public boolean canLookupLyrics() { return hasTrack() && !advertisement && !artist.isEmpty()
            && (durationMs >= 1000 && durationMs <= 3600000 || durationMs == 0 && !album.isEmpty()); }
    public String signature() { return title + "\n" + artist + "\n" + album + "\n" + durationMs; }
}
