package org.echoreborn.display;

import android.app.SearchManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;

import org.echoreborn.display.core.music.Lrc;
import org.echoreborn.display.core.music.MusicPort;
import org.echoreborn.display.core.music.TrackState;
import org.echoreborn.display.core.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Uses Spotify's actual Android media session. Free account search remains a hand-off. */
final class SpotifyMusic implements MusicPort {
    static final String PACKAGE = "com.spotify.music";
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable redraw;
    private final ComponentName listener;
    private final MediaSessionManager manager;
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private volatile boolean active;
    private boolean granted, lyricsVisible, loading, failed;
    private boolean observing;
    private String lastRequest = "", signature = "", plain = "";
    private volatile long generation;
    private long retryNotBefore;
    private Lrc lines = Lrc.EMPTY;
    private MediaController controller;

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { changed(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { changed(); }
        @Override public void onSessionDestroyed() { refresh(); }
    };
    private final MediaSessionManager.OnActiveSessionsChangedListener sessions = this::select;

    SpotifyMusic(Context context, Runnable redraw) {
        this.context = context.getApplicationContext();
        this.redraw = redraw;
        manager = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
        listener = new ComponentName(context, MediaMonitorService.class);
    }

    void start() {
        active = true;
        refresh();
        if (!granted) main.postDelayed(this::refresh, 800);
    }

    void stop() {
        active = false;
        if (observing && manager != null) manager.removeOnActiveSessionsChangedListener(sessions);
        observing = false;
        attach(null);
        generation++;
        signature = "";
        loading = false;
    }

    void destroy() { stop(); network.shutdownNow(); }

    private void refresh() {
        if (!active || manager == null) return;
        try {
            List<MediaController> list = manager.getActiveSessions(listener);
            granted = true;
            if (!observing) {
                manager.addOnActiveSessionsChangedListener(sessions, listener, main);
                observing = true;
            }
            select(list);
        } catch (SecurityException e) {
            granted = false;
            attach(null);
            changed();
        }
    }

    private void select(List<MediaController> list) {
        if (!active) return;
        MediaController selected = null;
        if (list != null) for (MediaController c : list) {
            if (!PACKAGE.equals(c.getPackageName())) continue;
            if (selected == null) selected = c;
            PlaybackState ps = c.getPlaybackState();
            if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) { selected = c; break; }
        }
        if (controller != null && selected != null
                && controller.getSessionToken().equals(selected.getSessionToken())) {
            changed(); return;
        }
        attach(selected);
        changed();
    }

    private void attach(MediaController next) {
        if (controller != null) controller.unregisterCallback(callback);
        controller = next;
        if (controller != null) controller.registerCallback(callback, main);
    }

    @Override public boolean available() {
        try { context.getPackageManager().getPackageInfo(PACKAGE, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }
    @Override public String appName() { return "Spotify"; }
    @Override public String lastRequest() { return lastRequest; }
    @Override public boolean hasMediaAccess() { return granted; }
    @Override public boolean canControl() { return controller != null && controller.getPlaybackState() != null; }
    @Override public void requestMediaAccess() {
        try {
            context.startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) { }
    }

    @Override public TrackState track() {
        if (controller == null) return TrackState.EMPTY;
        MediaMetadata m = controller.getMetadata();
        PlaybackState state = controller.getPlaybackState();
        if (m == null || state == null) return TrackState.EMPTY;
        String title = m.getString(MediaMetadata.METADATA_KEY_TITLE);
        String artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        String album = m.getString(MediaMetadata.METADATA_KEY_ALBUM);
        long duration = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        long pos = Math.max(0, state.getPosition());
        boolean playing = state.getState() == PlaybackState.STATE_PLAYING;
        if (playing && state.getLastPositionUpdateTime() > 0) {
            pos += Math.max(0, Math.round((SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime())
                    * state.getPlaybackSpeed()));
        }
        String lower = title == null ? "" : title.toLowerCase(Locale.ROOT);
        boolean ad = lower.equals("advertisement") || lower.equals("spotify ad") || lower.equals("anuncio")
                || lower.equals("publicidad") || lower.equals("ad");
        return new TrackState(title, artist, album, duration, pos, playing, ad);
    }

    @Override public boolean playSong(String title, String artist) {
        String query = artist.isEmpty() ? title : title + " " + artist;
        Intent i = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .setPackage(PACKAGE)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Media.ENTRY_CONTENT_TYPE)
                .putExtra(MediaStore.EXTRA_MEDIA_TITLE, title)
                .putExtra(SearchManager.QUERY, query)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!artist.isEmpty()) i.putExtra(MediaStore.EXTRA_MEDIA_ARTIST, artist);
        try { context.startActivity(i); }
        catch (RuntimeException e) { return false; }
        lastRequest = artist.isEmpty() ? title : title + " — " + artist;
        return true; // Only the intent was accepted; playback has not been verified.
    }

    private MediaController.TransportControls transport() {
        return controller == null ? null : controller.getTransportControls();
    }
    @Override public void play() { if (transport()!=null) transport().play(); }
    @Override public void pause() { if (transport()!=null) transport().pause(); }
    @Override public void next() { if (transport()!=null) transport().skipToNext(); }
    @Override public void previous() { if (transport()!=null) transport().skipToPrevious(); }

    @Override public void setLyricsVisible(boolean visible) {
        lyricsVisible = visible;
        if (visible) changed();
    }
    @Override public Lrc lyrics() { return lines; }
    @Override public String plainLyrics() { return plain; }
    @Override public boolean lyricsLoading() { return loading; }
    @Override public boolean lyricsFailed() { return failed; }

    private void changed() {
        TrackState t = track();
        if (!signature.equals(t.signature())) {
            signature = t.signature(); generation++; lines = Lrc.EMPTY;
            plain = ""; loading = false; failed = false; requestedLyrics = false;
        }
        if (lyricsVisible && active && t.canLookupLyrics() && !requestedLyrics) {
            requestedLyrics = true;
            if (SystemClock.elapsedRealtime() < retryNotBefore) { failed = true; }
            else {
                loading = true;
                long g = generation;
                network.execute(() -> lookup(t, g));
            }
        }
        redraw.run();
    }
    private boolean requestedLyrics;

    private void lookup(TrackState t, long g) {
        if (!active || g != generation) return;
        Lrc found = Lrc.EMPTY;
        String unsynced = "";
        boolean error = false;
        long cooldown = 0;
        HttpURLConnection c = null;
        try {
            String endpoint = "https://lrclib.net/api/get?track_name=" + enc(t.title)
                    + "&artist_name=" + enc(t.artist) + "&album_name=" + enc(t.album)
                    + "&duration=" + Math.round(t.durationMs / 1000.0);
            c = (HttpURLConnection) new URL(endpoint).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(7000); c.setReadTimeout(7000);
            c.setRequestProperty("User-Agent", "EchoReborn/0.3.1 (https://github.com/trimbaland/EchoReborn)");
            int code = c.getResponseCode();
            if (code == 200) {
                try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[4096]; int n;
                    while ((n = in.read(buf)) != -1) {
                        if (out.size() + n > 512000) throw new IllegalArgumentException("Lyrics response too large");
                        out.write(buf, 0, n);
                    }
                    Object json = Json.parse(new String(out.toByteArray(), StandardCharsets.UTF_8));
                    found = Lrc.parse(Json.str(Json.path(json, "syncedLyrics")));
                    String p = Json.str(Json.path(json, "plainLyrics"));
                    if (p != null) unsynced = p;
                }
            } else if (code != 404) {
                error = true;
                if (code == 429 || code == 503) {
                    cooldown = 60000;
                    try { cooldown = Math.max(60000, Long.parseLong(c.getHeaderField("Retry-After")) * 1000L); }
                    catch (RuntimeException ignored) {}
                }
            }
        } catch (Exception e) { error = true; }
        finally { if (c != null) c.disconnect(); }
        Lrc result = found; String text = unsynced; boolean bad = error; long wait = cooldown;
        main.post(() -> {
            if (wait > 0) retryNotBefore = Math.max(retryNotBefore, SystemClock.elapsedRealtime() + wait);
            if (!active || g != generation || !signature.equals(t.signature())) return;
            lines = result; plain = text; failed = bad; loading = false;
            redraw.run();
        });
    }
    private static String enc(String s) throws java.io.UnsupportedEncodingException {
        return URLEncoder.encode(s, "UTF-8");
    }
}
