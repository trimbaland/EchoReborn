package org.echoreborn.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.FrameLayout;

import org.echoreborn.display.core.music.Lrc;
import org.echoreborn.display.core.music.LyricTiming;
import org.echoreborn.display.core.music.MusicPort;
import org.echoreborn.display.core.music.TrackState;
import org.echoreborn.display.core.music.YouTube;
import org.echoreborn.display.core.music.YouTubeSession;
import org.echoreborn.display.core.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.HttpsURLConnection;

/** Free music through YouTube's official player and search. No account, subscription or second app. */
final class YouTubeMusic implements MusicPort {
    private static final int THUMBS = 12, THUMB_W = 160;

    private final Context context;
    private final Store store;
    private final Runnable redraw;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> new Thread(r, "youtube")), pictures = Executors.newSingleThreadExecutor(r -> new Thread(r, "youtube-art"));
    private final YouTubePlayerView player;
    private final YouTubeSession session;
    private final LyricsClient lyrics;
    private final LyricTiming timing;
    private final Map<String, Bitmap> art = new LinkedHashMap<String, Bitmap>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) { return size() > THUMBS; }
    };
    private final Set<String> fetching = new HashSet<>();
    private volatile boolean closed;

    YouTubeMusic(Context context, FrameLayout root, Store store, Runnable redraw) {
        this.context = context.getApplicationContext(); this.store = store; this.redraw = redraw;
        lyrics = new LyricsClient(redraw); timing = new LyricTiming(store.lyricTiming(), store::saveLyricTiming);
        player = new YouTubePlayerView(context, root);
        session = new YouTubeSession(player, this::api, io, main::post, System::currentTimeMillis, this::changed, store.youTubeRecent(), store::saveYouTubeRecent);
        player.bind(session);
        session.restoreFavourites(store.youTubeFavourites(), store::saveYouTubeFavourites);
        session.restorePlaylists(store.youTubePlaylists(), store::saveYouTubePlaylists);
        session.setRegion(Locale.getDefault().getCountry());
        session.setKeyed(!store.youTubeKey().isEmpty());
    }
    void place(int l, int t, int w, int h) { player.place(l, t, w, h); }
    boolean exitFullscreen() { return player.exitFullscreen(); }
    /** Nothing is drawn while another app is in front, so the long pause is watched for here. */
    private final Runnable idle = this::idle;
    private void idle() { if (!closed) session.tick(); }
    /** The device is short of memory: give back what can be fetched again. */
    void trim() { art.clear(); if (session.alive() && (away || !session.wanted())) session.release(); }
    private boolean away;
    void start() { away = false; main.removeCallbacks(idle); lyrics.active(true); player.background(false); session.hold("background", false); follow(); }
    /** YouTube may not play in the background, so leaving the app always pauses it. */
    void stop() { away = true; player.exitFullscreen(); session.hold("background", true); player.background(true); lyrics.active(false); main.postDelayed(idle, 10 * 60_000L + 1000); }
    void destroy() { closed = true; main.removeCallbacks(idle); session.dispose(); lyrics.close(); io.shutdownNow(); pictures.shutdownNow(); art.clear(); }
    void keyChanged() { session.setKeyed(!store.youTubeKey().isEmpty()); }
    /** Emulator check of the real player without a search key; debug builds only. */
    void playForTest(String id) { android.webkit.WebView.setWebContentsDebuggingEnabled(true); if (YouTube.videoId(id)) session.playTest(id, "Player test"); }
    /** Blender's own upload of Big Buck Bunny: free to embed, with music, ten minutes long. */
    void test(boolean es) { session.playTest("aqz-KE-bpKQ", es ? "Vídeo de prueba" : "Test video"); }

    private void changed() { if (closed) return; follow(); redraw.run(); }
    private String playingId() { YouTube.Song s = session.current(); return s == null ? "" : s.id; }
    private void follow() { lyrics.follow(track(), playingId()); }

    // ------------------------------------------------------------ search

    private Object api(String url) throws Exception { return api(url, store.youTubeKey()); }
    /** The key travels in a header, so it never appears in an address or a log. */
    private static Object api(String url, String key) throws Exception {
        HttpsURLConnection c = (HttpsURLConnection) new URL(url).openConnection();
        try {
            c.setInstanceFollowRedirects(false); c.setConnectTimeout(6000); c.setReadTimeout(8000);
            c.setRequestProperty("X-Goog-Api-Key", key); c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            try (InputStream in = code == 200 ? c.getInputStream() : c.getErrorStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] b = new byte[8192]; int n;
                while (in != null && (n = in.read(b)) != -1) { if (out.size() + n > 1_500_000) throw new java.io.IOException("Reply too large"); out.write(b, 0, n); }
                Object reply = null;
                try { reply = Json.parse(new String(out.toByteArray(), StandardCharsets.UTF_8)); } catch (RuntimeException e) { if (code == 200) throw new java.io.IOException("Unreadable reply"); }
                if (code != 200) throw new YouTubeSession.ApiException(code, YouTube.reason(reply));
                return reply;
            }
        } finally { c.disconnect(); }
    }
    /** Checks a new key with a lookup that does not use one of the daily searches. Result: "" or Google's reason. */
    void checkKey(String key, java.util.function.Consumer<String> done) {
        io.execute(() -> { final String r = checkNow(key); main.post(() -> { if (!closed) done.accept(r); }); });
    }
    /** The same, waiting for the answer. Not for the main thread. */
    static String checkNow(String key) {
        try { api(YouTube.details(java.util.Collections.singletonList("M7lc1UVf-VE")), key); return ""; }
        catch (YouTubeSession.ApiException e) { return e.getMessage() == null ? "refused" : e.getMessage(); }
        catch (Exception e) { return "offline"; }
    }

    // ------------------------------------------------------------ pictures

    @Override public boolean drawPicture(org.echoreborn.display.core.ui.Painter p, String id, float x, float y, float w, float h) {
        Bitmap b = art.get(id);
        if (b == null) { fetch(id); return false; }
        if (!(p instanceof AndroidPainter)) return false;
        ((AndroidPainter) p).picture(b, x, y, w, h);
        return true;
    }
    private void fetch(String id) {
        if (closed || !YouTube.videoId(id) || fetching.size() > 8 || !fetching.add(id)) return;
        try {
            pictures.execute(() -> {
                Bitmap result = null;
                try {
                    HttpsURLConnection c = (HttpsURLConnection) new URL("https://i.ytimg.com/vi/" + id + "/mqdefault.jpg").openConnection();
                    try {
                        c.setConnectTimeout(5000); c.setReadTimeout(5000);
                        if (c.getResponseCode() == 200) try (InputStream in = c.getInputStream()) {
                            BitmapFactory.Options o = new BitmapFactory.Options(); o.inPreferredConfig = Bitmap.Config.RGB_565;
                            Bitmap full = BitmapFactory.decodeStream(in, null, o);
                            if (full != null) { result = Bitmap.createScaledBitmap(full, THUMB_W, THUMB_W * full.getHeight() / full.getWidth(), true); if (result != full) full.recycle(); }
                        }
                    } finally { c.disconnect(); }
                } catch (Exception ignored) { /* the placeholder stays */ }
                final Bitmap b = result;
                main.post(() -> { if (closed) return; if (b != null) { fetching.remove(id); art.put(id, b); redraw.run(); } else main.postDelayed(() -> fetching.remove(id), 60_000); });
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) { fetching.remove(id); }
    }

    // ------------------------------------------------------------ MusicPort

    @Override public YouTubeSession youtube() { return session; }
    @Override public String appName() { return "YouTube"; }
    @Override public String deviceProblem(boolean es) {
        if (!YouTubePlayerView.engineOld(context)) return "";
        return es ? "El motor de vídeo de este Echo es antiguo; puede que YouTube no funcione bien." : "This Echo's video engine is old, so YouTube may not work properly.";
    }
    @Override public boolean available() { return session.keyed(); }
    @Override public String setupHint() { return "Music needs one free setup step. Open Music on the display."; }
    @Override public boolean playSong(String title, String artist) { return session.playSong(title, artist); }
    @Override public boolean playMusic(String query, boolean named) { return session.playMix(query, named); }
    @Override public boolean supportsSongRequest() { return session.keyed(); }
    @Override public String lastRequest() { return session.lastRequest(); }
    @Override public TrackState track() { return session.track(); }
    @Override public boolean canControl() { return session.canResume(); }
    @Override public boolean canToggle(boolean playing) { return session.canResume(); }
    @Override public boolean canSkip(boolean forward) { return session.hasNext(); }
    @Override public void play() { session.play(); }
    @Override public void pause() { session.pause(); }
    @Override public void next() { session.next(); }
    @Override public void previous() { session.previous(); }
    @Override public void setLyricsVisible(boolean visible) { lyrics.wanted(visible); if (visible) follow(); }
    @Override public Lrc lyrics() { return timing.apply(playingId(), lyrics.lines()); }
    @Override public boolean lyricsTimed() { return lyrics.timed() || timing.knows(playingId()); }
    @Override public boolean canSyncLyrics() { return true; }
    @Override public void syncLyrics(int line) { timing.sung(playingId(), lyrics.lines(), line, track().positionMs); redraw.run(); }
    @Override public String plainLyrics() { return lyrics.plain(); }
    @Override public boolean lyricsLoading() { return lyrics.loading(); }
    @Override public boolean lyricsFailed() { return lyrics.failed(); }
    @Override public void retryLyrics() { lyrics.retry(track()); redraw.run(); }
    @Override public boolean volumeAvailable() { return true; }
    @Override public void adjustVolume(boolean up) {
        AudioManager a = context.getSystemService(AudioManager.class);
        if (a != null && !a.isVolumeFixed()) try { a.adjustStreamVolume(AudioManager.STREAM_MUSIC, up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0); } catch (SecurityException ignored) { }
        redraw.run();
    }
}
