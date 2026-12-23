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
import org.echoreborn.display.core.music.LyricsMatcher;
import org.echoreborn.display.core.music.MusicPort;
import org.echoreborn.display.core.music.TrackState;
import org.echoreborn.display.core.music.SpotifyProtocol;

import java.util.List;
import java.util.Locale;

/** Uses Spotify's actual Android media session. Free requests stay in the background. */
final class SpotifyMusic implements MusicPort {
    static final String PACKAGE = "com.spotify.music";
    private final Context context;
    final SpotifyAccount account;
    private final Runnable accountSetup,playerSetup;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable redraw;
    private final ComponentName listener;
    private final MediaSessionManager manager;
    private final LyricsClient lyrics;
    private volatile boolean active;
    private boolean granted;
    private boolean observing;
    private String lastRequest = "", requestStatus="", requestedTitle="", requestedArtist="";
    private long requestDeadline;
    private String volumeStatus="";
    private final Runnable clearVolume = this::resetVolumeLabel;
    private void resetVolumeLabel() { volumeStatus = ""; redraw.run(); }
    private final Runnable requestTimeout=()->changed();
    private MediaController controller;

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { changed(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { changed(); }
        @Override public void onSessionDestroyed() { refresh(); }
    };
    private final MediaSessionManager.OnActiveSessionsChangedListener sessions = this::select;

    SpotifyMusic(Context context, Runnable redraw,Runnable accountSetup,Runnable playerSetup) {
        this.context = context.getApplicationContext();
        this.redraw = redraw;
        lyrics = new LyricsClient(redraw);
        this.accountSetup=accountSetup;this.playerSetup=playerSetup;account=new SpotifyAccount(context,redraw);
        manager = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
        listener = new ComponentName(context, MediaMonitorService.class);
    }

    void start() {
        active = true;
        lyrics.active(true);
        refresh();
        if (!granted) main.postDelayed(this::refresh, 800);
    }

    void stop() {
        active = false;
        if (observing && manager != null) manager.removeOnActiveSessionsChangedListener(sessions);
        observing = false;
        main.removeCallbacks(clearVolume);
        volumeStatus="";
        attach(null);
        lyrics.active(false);
        main.removeCallbacks(requestTimeout);
    }

    void destroy() { stop(); lyrics.close();account.close(); }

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
    @Override public boolean canControl() { return account.connected()?account.selected()&&!account.busy():cookieControl(); }
    private boolean cookieControl(){return controller != null && controller.getPlaybackState() != null;}
    @Override public boolean accountConnected(){return account.connected();}
    @Override public boolean accountBusy(){return account.busy();}
    @Override public String accountStatus(){return account.status();}
    @Override public String playerName(){return account.deviceName();}
    @Override public List<SpotifyProtocol.Item> recent(){return account.recent();}
    @Override public List<SpotifyProtocol.Item> playlists(){return account.playlists();}
    @Override public List<SpotifyProtocol.Item> searchResults(){return account.search();}
    @Override public void refreshLibrary(boolean force){account.loadLibrary(force);}
    @Override public boolean searchLibrary(String query){return account.search(query);}
    @Override public boolean playItem(SpotifyProtocol.Item item){if(!available())return false;return account.playItem(item);}
    @Override public void connectAccount(){accountSetup.run();}
    @Override public void selectPlayer(){playerSetup.run();}
    @Override public void requestMediaAccess() {
        try {
            context.startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) { }
    }

    @Override public boolean drawCover(org.echoreborn.display.core.ui.Painter p, float x, float y, float size) {
        MediaMetadata m = controller == null ? null : controller.getMetadata();
        if (m == null || !(p instanceof AndroidPainter)) return false;
        android.graphics.Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        if (b == null || b.isRecycled()) return false;
        ((AndroidPainter)p).cover(b, x, y, size);
        return true;
    }

    @Override public boolean volumeAvailable() { return true; }
    @Override public void adjustVolume(boolean up) {
        android.media.AudioManager audio = context.getSystemService(android.media.AudioManager.class);
        if (audio == null || audio.isVolumeFixed()) return;
        int stream = android.media.AudioManager.STREAM_MUSIC;
        try {
            audio.adjustStreamVolume(stream, up ? android.media.AudioManager.ADJUST_RAISE
                    : android.media.AudioManager.ADJUST_LOWER, 0);
            volumeStatus = "♪  " + audio.getStreamVolume(stream) + " / " + audio.getStreamMaxVolume(stream);
        } catch (SecurityException e) { volumeStatus = "—"; }
        main.removeCallbacks(clearVolume);
        main.postDelayed(clearVolume, 1800);
        redraw.run();
    }

    private boolean supports(long mask) {
        if (account.connected()) return canControl();
        PlaybackState state = controller == null ? null : controller.getPlaybackState();
        return state != null && (state.getActions() & mask) != 0;
    }
    @Override public boolean canSkip(boolean forward) {
        return supports(forward ? PlaybackState.ACTION_SKIP_TO_NEXT : PlaybackState.ACTION_SKIP_TO_PREVIOUS);
    }
    @Override public boolean canToggle(boolean playing) {
        return supports(PlaybackState.ACTION_PLAY_PAUSE | (playing ? PlaybackState.ACTION_PAUSE : PlaybackState.ACTION_PLAY));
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

    @Override public boolean supportsSongRequest(){
        if(account.connected())return account.selected()&&!account.busy()&&available();
        PlaybackState state=controller==null?null:controller.getPlaybackState();
        return state!=null&&(state.getActions()&PlaybackState.ACTION_PLAY_FROM_SEARCH)!=0;
    }
    @Override public String requestStatus(){return !volumeStatus.isEmpty()?volumeStatus:!account.status().isEmpty()?account.status():requestStatus;}
    /** Explicit onboarding only. Never called from normal requests, voice or skip. */
    @Override public void openProviderSetup(){
        try{
            Intent intent=context.getPackageManager().getLaunchIntentForPackage(PACKAGE);
            if(intent!=null)context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }catch(RuntimeException ignored){}
    }
    @Override public boolean installProvider(){
        if(available()){openProviderSetup();return true;}
        try{
            Intent store=new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("market://details?id="+PACKAGE))
                .setPackage("com.android.vending").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(store);return true;
        }catch(RuntimeException e){return false;}
    }
    @Override public boolean playSong(String title, String artist) {
        if(account.connected()){
            if(!available()||!account.playSong(title,artist))return false;
            lastRequest=artist.isEmpty()?title:title+" — "+artist;
            requestedTitle=title;requestedArtist=artist;requestDeadline=SystemClock.elapsedRealtime()+15_000;
            main.removeCallbacks(requestTimeout);main.postDelayed(requestTimeout,15_100);
            return true;
        }
        if(!supportsSongRequest()){
            requestStatus="Direct song requests unavailable on this Spotify session";
            redraw.run();return false;
        }
        String query=artist.isEmpty()?title:title+" "+artist;
        android.os.Bundle extras=new android.os.Bundle();
        extras.putString(MediaStore.EXTRA_MEDIA_FOCUS,"vnd.android.cursor.item/audio");
        extras.putString(MediaStore.EXTRA_MEDIA_TITLE,title);
        extras.putString(SearchManager.QUERY,query);
        if(!artist.isEmpty())extras.putString(MediaStore.EXTRA_MEDIA_ARTIST,artist);
        try{controller.getTransportControls().playFromSearch(query,extras);}
        catch(RuntimeException e){requestStatus="Spotify rejected the request";redraw.run();return false;}
        lastRequest=artist.isEmpty()?title:title+" — "+artist;
        requestedTitle=title;requestedArtist=artist;
        requestDeadline=SystemClock.elapsedRealtime()+8000;
        requestStatus="Waiting for Spotify to confirm";
        main.removeCallbacks(requestTimeout);main.postDelayed(requestTimeout,8200);redraw.run();
        return true;
    }

    @Override public boolean playMusic(String query,boolean namedPlaylist){
        if(query==null || query.trim().isEmpty() || query.length()>150 || !available())return false;
        query=query.trim();
        if(!account.connected()){
            // Android reports playback, but cannot attest to playlist identity.
            // Do not open a search activity or assume the first track is a match.
            if(!supportsSongRequest() || controller==null){
                requestStatus="Spotify search unavailable";
                redraw.run();
                return false;
            }
            android.os.Bundle extras=new android.os.Bundle();
            extras.putString(SearchManager.QUERY,query);
            extras.putString(MediaStore.EXTRA_MEDIA_FOCUS,namedPlaylist
                    ? "vnd.android.cursor.item/playlist" : "vnd.android.cursor.item/*");
            if(namedPlaylist)extras.putString(MediaStore.EXTRA_MEDIA_PLAYLIST,query);
            try { controller.getTransportControls().playFromSearch(query,extras); }
            catch(RuntimeException ex){
                requestStatus="Spotify rejected the search";
                redraw.run();
                return false;
            }
            lastRequest=query;
            main.removeCallbacks(requestTimeout);
            requestDeadline=0;
            requestStatus="Search sent · Check what Spotify plays";
            redraw.run();
            return true;
        }
        if(!account.playMusic(query,namedPlaylist))return false;
        requestDeadline=0;main.removeCallbacks(requestTimeout);requestStatus="";
        lastRequest=query;
        return true;
    }

    private MediaController.TransportControls transport() {
        return controller == null ? null : controller.getTransportControls();
    }
    @Override public void play() { if(account.connected()){account.control("play");return;} if (transport()!=null) transport().play(); }
    @Override public void pause() { if(account.connected()){account.control("pause");return;} if (transport()!=null) transport().pause(); }
    @Override public void next() { if(account.connected()){account.control("next");return;} if (transport()!=null) transport().skipToNext(); }
    @Override public void previous() { if(account.connected()){account.control("previous");return;} if (transport()!=null) transport().skipToPrevious(); }

    @Override public void setLyricsVisible(boolean visible) {
        lyrics.wanted(visible);
        if (visible) changed();
    }
    @Override public Lrc lyrics() { return lyrics.lines(); }
    @Override public String plainLyrics() { return lyrics.plain(); }
    @Override public boolean lyricsLoading() { return lyrics.loading(); }
    @Override public boolean lyricsFailed() { return lyrics.failed(); }
    @Override public void retryLyrics(){lyrics.retry(track());redraw.run();}

    private void changed() {
        TrackState t = track();
        if(requestDeadline>0){
            if(t.playing&&LyricsMatcher.same(requestedTitle,t.title)&&(requestedArtist.isEmpty()||LyricsMatcher.same(requestedArtist,t.artist))){
                requestStatus="";requestDeadline=0;if(account.connected())account.confirmPlayback();
            }else if(SystemClock.elapsedRealtime()>=requestDeadline){
                requestStatus="Spotify did not confirm the requested song";requestDeadline=0;
            }
        }
        lyrics.follow(t);
        redraw.run();
    }
}
