package org.echoreborn.display;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;

import org.echoreborn.display.core.music.Radio;
import org.echoreborn.display.core.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.HttpsURLConnection;

/**
 * Plays radio with Android's own player, which already understands every format
 * broadcasters use. It lives on a thread of its own, because opening or closing
 * a network stream can take seconds and the clock must not stop meanwhile.
 */
final class RadioPlayer implements Radio.Player {
    private static final String TAG = "EchoRebornRadio";
    /** A stream that has run dry for this long is not coming back by itself. */
    private static final long DRY_MS = 15_000;

    private final Context context;
    private final HandlerThread thread = new HandlerThread("radio");
    private final Handler player, main = new Handler(Looper.getMainLooper());
    private final ExecutorService lookups = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "radio-directory"); t.setDaemon(true); return t; });
    private final Radio radio;
    private MediaPlayer current;
    /** Whether it is still connecting; see {@link #release}. */
    private boolean preparing;
    private static final long LET_GO_MS = 20_000;
    private volatile float level = 1;
    /** The newest request; anything older still queued is skipped. */
    private volatile int wanted;

    RadioPlayer(Context context, String saved, java.util.function.Consumer<String> save, Runnable redraw) {
        this.context = context.getApplicationContext();
        thread.start(); player = new Handler(thread.getLooper());
        radio = new Radio(this, this::directory, lookups, main::post, System::currentTimeMillis, redraw, saved, save);
        radio.setSpainFirst(java.util.TimeZone.getDefault().getID().equals("Europe/Madrid") || java.util.Locale.getDefault().getLanguage().equals("es"));
    }
    Radio radio() { return radio; }
    void destroy() { radio.dispose(); lookups.shutdownNow(); player.post(() -> { MediaPlayer m = current; current = null; if (m != null) { m.setOnCompletionListener(null); m.setOnInfoListener(null); letGo(m); } thread.quitSafely(); }); }

    @Override public void open(int number, String url) {
        wanted = number;
        player.post(() -> {
            release();
            if (number != wanted) return;
            Log.i(TAG, "opening " + number + " " + Uri.parse(url).getHost() + " " + Uri.parse(url).getPath());
            MediaPlayer m = new MediaPlayer();
            current = m;
            Runnable dry = () -> lost(m, number, "ran dry");
            try {
                m.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                m.setDataSource(context, Uri.parse(url), Collections.singletonMap("User-Agent", AGENT));
                m.setOnPreparedListener(x -> {
                    if (current != m) return;
                    preparing = false;
                    try { m.setVolume(level, level); m.start(); } catch (IllegalStateException e) { lost(m, number, "would not start"); return; }
                    Log.i(TAG, "playing " + number);
                    main.post(() -> radio.onPlaying(number));
                });
                m.setOnErrorListener((x, what, extra) -> { preparing = preparing && current != m; lost(m, number, "error " + what + "/" + extra); return true; });
                m.setOnCompletionListener(x -> lost(m, number, "ended"));
                m.setOnInfoListener((x, what, extra) -> {
                    if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) { player.removeCallbacks(dry, m); player.postAtTime(dry, m, android.os.SystemClock.uptimeMillis() + DRY_MS); }
                    if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) player.removeCallbacks(dry, m);
                    return false;
                });
                m.prepareAsync(); preparing = true;
            } catch (IOException | RuntimeException e) { lost(m, number, String.valueOf(e.getMessage())); }
        });
    }
    private void lost(MediaPlayer m, int number, String why) {
        if (current != m) return;
        Log.i(TAG, "lost " + number + ": " + why);
        release();
        main.post(() -> radio.onLost(number));
    }
    @Override public void volume(int percent) {
        level = percent / 100f;
        player.post(() -> { if (current != null) try { current.setVolume(level, level); } catch (IllegalStateException ignored) { /* still opening; set again when it starts */ } });
    }
    @Override public void close() { wanted = -1; player.post(this::release); }
    /**
     * Android forgets to hang up when a player is let go while it is still
     * connecting: the connection is made a moment later and stays open, still
     * downloading, until memory is next tidied. So a player in that state is
     * first left to finish connecting, in silence, and let go then.
     */
    private void release() {
        MediaPlayer m = current; boolean connecting = preparing; current = null; preparing = false;
        if (m == null) return;
        player.removeCallbacksAndMessages(m);
        m.setOnCompletionListener(null); m.setOnInfoListener(null);
        if (!connecting) { letGo(m); return; }
        Runnable later = () -> letGo(m);
        m.setOnPreparedListener(x -> { player.removeCallbacks(later); letGo(m); });
        m.setOnErrorListener((x, what, extra) -> { player.removeCallbacks(later); letGo(m); return true; });
        player.postDelayed(later, LET_GO_MS);
    }
    private static void letGo(MediaPlayer m) {
        m.setOnErrorListener(null); m.setOnPreparedListener(null);
        try { m.release(); } catch (RuntimeException e) { Log.w(TAG, "release", e); }
    }

    // ------------------------------------------------------------ the station directory

    private static final String AGENT = "EchoReborn/0.7 (home kitchen display; github.com/trimbaland/EchoReborn)";
    private Object directory(String url) throws IOException {
        HttpsURLConnection c = (HttpsURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(5000); c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", AGENT); c.setRequestProperty("Accept", "application/json");
            if (c.getResponseCode() != 200) throw new IOException("Directory " + c.getResponseCode());
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] b = new byte[8192]; int n;
                while ((n = in.read(b)) != -1) { if (out.size() + n > 1_000_000) throw new IOException("Reply too large"); out.write(b, 0, n); }
                try { return Json.parse(new String(out.toByteArray(), StandardCharsets.UTF_8)); } catch (RuntimeException e) { throw new IOException("Unreadable reply"); }
            }
        } finally { c.disconnect(); }
    }
}
