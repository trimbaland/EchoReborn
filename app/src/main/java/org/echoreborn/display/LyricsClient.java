package org.echoreborn.display;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.echoreborn.display.core.music.Lrc;
import org.echoreborn.display.core.music.LyricsMatcher;
import org.echoreborn.display.core.music.TrackState;
import org.echoreborn.display.core.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Fetches lyrics from LRCLIB for the track that is actually playing, whichever player it came from. */
final class LyricsClient {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final Runnable redraw;
    private volatile long generation;
    private volatile boolean active;
    private String signature = "", plain = "";
    private Lrc lines = Lrc.EMPTY;
    private boolean loading, failed, requested, wanted, timed = true;
    private long retryNotBefore;

    LyricsClient(Runnable redraw) { this.redraw = redraw; }

    Lrc lines() { return lines; }
    /** False when the lines come from an edit of another length. */
    boolean timed() { return timed; }
    String plain() { return plain; }
    boolean loading() { return loading; }
    boolean failed() { return failed; }
    void active(boolean value) { active = value; if (!value) { generation++; signature = ""; loading = requested = false; } }
    void wanted(boolean value) { wanted = value; }
    void close() { active = false; generation++; network.shutdownNow(); }
    void retry(TrackState t) {
        if (loading || SystemClock.elapsedRealtime() < retryNotBefore) return;
        requested = failed = false; follow(t, recording);
    }

    /**
     * Call whenever the track may have changed. Looks lyrics up once per track.
     * A song's length changes when the player reports it, so length alone does not count as a new track.
     */
    void follow(TrackState t) { follow(t, ""); }
    private String recording = "";
    /** Two videos of one song share a title but not their timing, so the video counts too. */
    void follow(TrackState t, String id) {
        recording = id;
        String now = id + "\n" + t.title + "\n" + t.artist + "\n" + t.album;
        if (!signature.equals(now)) {
            signature = now; generation++; lines = Lrc.EMPTY; plain = ""; timed = true; loading = failed = requested = false;
        }
        if (!wanted || !active || requested || !t.canLookupLyrics()) return;
        requested = true;
        if (SystemClock.elapsedRealtime() < retryNotBefore) { failed = true; return; }
        loading = true;
        long g = generation; boolean canSync = !id.isEmpty();
        network.execute(() -> lookup(t, g, canSync));
    }

    private static final class Reply { int code; Object data; long cooldown; }
    private Reply get(String endpoint, long g) throws Exception {
        Reply result = new Reply();
        if (!active || g != generation) return result;
        HttpURLConnection c = (HttpURLConnection) new URL(endpoint).openConnection();
        try {
            c.setInstanceFollowRedirects(false); c.setConnectTimeout(7000); c.setReadTimeout(7000);
            c.setRequestProperty("User-Agent", "EchoReborn/0.6 (https://github.com/trimbaland/EchoReborn)");
            result.code = c.getResponseCode();
            if (result.code == 200) {
                try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[4096]; int n;
                    while ((n = in.read(buf)) != -1) {
                        if (!active || g != generation) return result;
                        if (out.size() + n > 768000) throw new IllegalArgumentException("Lyrics response too large");
                        out.write(buf, 0, n);
                    }
                    result.data = Json.parse(new String(out.toByteArray(), StandardCharsets.UTF_8));
                }
            } else if (result.code == 429 || result.code == 503) {
                result.cooldown = 60000;
                try { result.cooldown = Math.min(300000, Math.max(60000, Long.parseLong(c.getHeaderField("Retry-After")) * 1000L)); }
                catch (RuntimeException ignored) { }
            }
            return result;
        } finally { c.disconnect(); }
    }
    /** canSync: a person can line up times that belong to another edit, so those are worth having. */
    private void lookup(TrackState t, long g, boolean canSync) {
        if (!active || g != generation) return;
        Lrc found = Lrc.EMPTY; boolean fits = true; String unsynced = ""; boolean error = false; long cooldown = 0;
        try {
            String base = "https://lrclib.net/api/", query = "track_name=" + enc(t.title) + "&artist_name=" + enc(t.artist);
            Map<String, Object> match = null;
            if (t.durationMs > 0 && !t.album.isEmpty()) {
                Reply exact = get(base + "get?" + query + "&album_name=" + enc(t.album) + "&duration=" + Math.round(t.durationMs / 1000.0), g);
                cooldown = exact.cooldown;
                if (exact.code == 200) match = LyricsMatcher.choose(t, java.util.Collections.singletonList(exact.data));
                else if (exact.code != 404) error = true;
            }
            // Album tags and remaster editions often differ. Only fall back on a verified title and artist.
            if (match == null && !error && cooldown == 0 && active && g == generation) {
                Reply search = get(base + "search?" + query, g); cooldown = search.cooldown;
                if (search.code == 200) {
                    List<Object> all = Json.arr(search.data);
                    match = LyricsMatcher.choose(t, all);
                    // Credited differently there, such as with a guest: look again under the first name alone.
                    if (match == null && LyricsMatcher.otherEdit(t, all) == null && LyricsMatcher.wordsOnly(t, all) == null) {
                        Reply wider = get(base + "search?q=" + enc(t.title + " " + LyricsMatcher.firstArtist(t.artist)), g); cooldown = wider.cooldown;
                        if (wider.code == 200) { all = Json.arr(wider.data); match = LyricsMatcher.choose(t, all); }
                        else if (wider.code != 404) error = true;
                    }
                    // Right song, different edit, such as a video with an intro: the words fit, the timing would not.
                    if (canSync && (match == null || Lrc.parse(Json.str(match.get("syncedLyrics"))).lines.isEmpty())) {
                        Map<String, Object> other = LyricsMatcher.otherEdit(t, all);
                        if (other != null) { match = other; fits = false; }
                    }
                    if (match == null) { String words = LyricsMatcher.wordsOnly(t, all); if (words != null) unsynced = words; }
                } else if (search.code != 404) error = true;
            }
            if (match != null) {
                found = Lrc.parse(Json.str(match.get("syncedLyrics")));
                String text = Json.str(match.get("plainLyrics")); if (text != null) unsynced = text;
            }
        } catch (Exception e) { error = true; }
        Lrc result = found; boolean inTime = fits; String text = unsynced; boolean bad = error; long wait = cooldown;
        main.post(() -> {
            if (wait > 0) retryNotBefore = Math.max(retryNotBefore, SystemClock.elapsedRealtime() + wait);
            if (!active || g != generation) return;
            lines = result; plain = text; timed = inTime; failed = bad; loading = false; redraw.run();
        });
    }
    private static String enc(String s) throws java.io.UnsupportedEncodingException { return URLEncoder.encode(s, "UTF-8"); }
}
