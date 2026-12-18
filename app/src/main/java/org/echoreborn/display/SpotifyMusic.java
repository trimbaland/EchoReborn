package org.echoreborn.display;

import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.KeyEvent;

import org.echoreborn.display.core.music.MusicPort;

/**
 * Hands song requests to the Spotify app with Android's standard
 * "play from search" intent, the same mechanism voice assistants use.
 * Works with a free Spotify account (ads and a daily on-demand allowance
 * apply). No Spotify Web API, developer account or Premium is involved.
 *
 * Playback controls are sent as media key events to whichever app holds the
 * active media session (Spotify while it plays).
 */
final class SpotifyMusic implements MusicPort {
    static final String PACKAGE = "com.spotify.music";
    private static final long RETURN_DELAY_MS = 2500;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String lastRequest = "";

    SpotifyMusic(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override public boolean available() {
        try {
            context.getPackageManager().getPackageInfo(PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    @Override public String appName() { return "Spotify"; }

    @Override public String lastRequest() { return lastRequest; }

    @Override public boolean playSong(String title, String artist) {
        String query = artist.isEmpty() ? title : title + " " + artist;
        Intent i = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .setPackage(PACKAGE)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Media.ENTRY_CONTENT_TYPE)
                .putExtra(MediaStore.EXTRA_MEDIA_TITLE, title)
                .putExtra(SearchManager.QUERY, query)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!artist.isEmpty()) i.putExtra(MediaStore.EXTRA_MEDIA_ARTIST, artist);
        try {
            context.startActivity(i);
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
        lastRequest = artist.isEmpty() ? title : title + " — " + artist;
        // Spotify comes to the front to start playback; bring the display back.
        // (Android may ignore this on some versions; untested on the Echo ROM.)
        main.postDelayed(() -> {
            Intent back = new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            try {
                context.startActivity(back);
            } catch (RuntimeException ignored) { }
        }, RETURN_DELAY_MS);
        return true;
    }

    @Override public void play() { key(KeyEvent.KEYCODE_MEDIA_PLAY); }

    @Override public void pause() { key(KeyEvent.KEYCODE_MEDIA_PAUSE); }

    @Override public void next() { key(KeyEvent.KEYCODE_MEDIA_NEXT); }

    @Override public void previous() { key(KeyEvent.KEYCODE_MEDIA_PREVIOUS); }

    private void key(int code) {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        long t = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
    }
}
