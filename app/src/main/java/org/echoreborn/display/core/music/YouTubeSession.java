package org.echoreborn.display.core.music;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * What is playing, what comes next and what to do when a video refuses to play.
 * Holds no Android types, so every rule here is unit-tested. All methods run on
 * the main thread except the network calls, which go through the supplied worker.
 *
 * YouTube only allows its player to run while it is visible. {@link #alive()}
 * tells the interface to keep a place for it, and {@link #hold} pauses it
 * whenever that place is unavailable (a ringing timer, or the app in the background).
 */
public final class YouTubeSession {
    /** The visible official player. Implementations create it on the first load. */
    public interface Player {
        void load(String videoId, double fromSeconds);
        void play();
        void pause();
        void volume(int percent);
        /** Frees the player's memory. */
        void close();
    }
    public static final class ApiException extends IOException {
        final int code; final String reason;
        public ApiException(int code, String reason) { super("YouTube " + code + " " + reason); this.code = code; this.reason = reason; }
    }
    /** Fetches and parses one API address with the household's key. */
    public interface Api { Object get(String url) throws Exception; }

    public enum Problem { NONE, NO_KEY, SEARCHING, NOT_FOUND, LIMIT, OFFLINE, KEY, BLOCKED, STUCK, TAP_PLAY }

    static final long PAUSED_KEEP_MS = 10 * 60_000, STUCK_MS = 25_000, ADVERT_MS = 90_000, END_MS = 3_000;
    private static final int RECENT = 24;
    private static final long SEARCH_CACHE_MS = 12 * 3600_000L;

    private final Player player;
    private final Api api;
    private final Executor io, main;
    private final LongSupplier clock;
    private final Runnable changed;
    private final Consumer<String> save;
    private String region = "";

    private List<YouTube.Song> queue = new ArrayList<>(), spare = Collections.emptyList(), results = Collections.emptyList();
    private final List<YouTube.Song> recent;
    private final Map<String, Long> playedAt = new HashMap<>();
    private final Map<String, Object[]> searches = new LinkedHashMap<String, Object[]>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Object[]> e) { return size() > 40; }
    };
    private final Set<String> holds = new HashSet<>();
    private int index = -1, failures, work;
    private String more = "", resultsFor = "", lastRequest = "";
    private boolean want, playing, keyed, extending, ducked, disposed;
    /** The player has said something since the last load, so a long wait is more likely adverts than a hang. */
    private boolean heard;
    /** When the player, rather than this app, last said it had paused. */
    private long playerPausedAt = -1;
    private long heldAt, pausedAt, loadedAt = -1, positionAt, durationMs;
    private double position;
    private Problem problem = Problem.NONE;
    /** Where to carry on after the player was closed to free memory. */
    private double resumeAt;
    private boolean closed = true;

    public YouTubeSession(Player player, Api api, Executor io, Executor main, LongSupplier clock, Runnable changed, String savedRecent, Consumer<String> save) {
        this.player = player; this.api = api; this.io = io; this.main = main; this.clock = clock; this.changed = changed; this.save = save;
        recent = new ArrayList<>(YouTube.decodeRecent(savedRecent, clock.getAsLong(), playedAt));
    }

    // ------------------------------------------------------------ what the interface shows

    public void setKeyed(boolean value) { keyed = value; if (value && (problem == Problem.NO_KEY || problem == Problem.KEY)) problem = Problem.NONE; changed.run(); if (value) checkFavourites(); }
    // ------------------------------------------------------------ favourites

    private static final int FAVOURITES = 200;
    /** Google's details may be kept for 30 days, so they are asked for again well before that. */
    private static final long CHECK_AGAIN_MS = 7L * 24 * 3600_000;
    private static final class Favourite {
        final String id; YouTube.Song song; long at;
        Favourite(String id, YouTube.Song song, long at) { this.id = id; this.song = song; this.at = at; }
    }
    /** Newest first. The song is null while its details are too old to show or YouTube no longer has it here. */
    private final List<Favourite> favourites = new ArrayList<>();
    private Consumer<String> saveFavourites = x -> { };
    private boolean checking;

    /** Loads what was kept before. Call once, before the key is set. */
    public void restoreFavourites(String saved, Consumer<String> save) {
        saveFavourites = save; favourites.clear();
        for (Object[] f : YouTube.decodeFavourites(saved, clock.getAsLong())) favourites.add(new Favourite((String) f[0], (YouTube.Song) f[1], (Long) f[2]));
    }
    private void keepFavourites() {
        List<Object[]> out = new ArrayList<>();
        for (Favourite f : favourites) out.add(new Object[]{f.id, f.song, f.at});
        saveFavourites.accept(YouTube.encodeFavourites(out));
    }
    public List<YouTube.Song> favourites() { List<YouTube.Song> out = new ArrayList<>(); for (Favourite f : favourites) if (f.song != null) out.add(f.song); return out; }
    /** Including any that cannot be shown at the moment. */
    public int favouriteCount() { return favourites.size(); }
    private Favourite favourite(String id) { for (Favourite f : favourites) if (f.id.equals(id)) return f; return null; }
    public boolean isFavourite(YouTube.Song s) { return s != null && favourite(s.id) != null; }
    /** The song in the player, or null when there is none worth keeping. */
    public YouTube.Song favouritable() { YouTube.Song s = alive() ? current() : null; return s == null || s.id.equals(testing) ? null : s; }
    /** False only when there is no room for another. */
    public boolean setFavourite(YouTube.Song s, boolean on) {
        Favourite f = favourite(s.id);
        if (on == (f != null)) return true;
        if (on && favourites.size() >= FAVOURITES) return false;
        // A song from the recent list may have been looked up weeks ago, so each new one is due to be checked next time.
        if (on) favourites.add(0, new Favourite(s.id, s, clock.getAsLong() - CHECK_AGAIN_MS - 1));
        else favourites.remove(f);
        keepFavourites(); changed.run();
        return true;
    }
    /** Asks YouTube again about favourites last checked over a week ago. Uses no searches. */
    public void checkFavourites() { checkFavourites(() -> { }); }
    private void checkFavourites(Runnable then) {
        final List<String> old = new ArrayList<>();
        for (Favourite f : favourites) if (clock.getAsLong() - f.at > CHECK_AGAIN_MS || f.at > clock.getAsLong() + 86_400_000L) old.add(f.id);
        if (old.isEmpty() || !keyed || checking || disposed) { then.run(); return; }
        checking = true;
        io.execute(() -> {
            final Map<String, YouTube.Song> found = new HashMap<>(); final Set<String> asked = new HashSet<>();
            try {
                for (int i = 0; i < old.size(); i += 50) {
                    List<String> some = old.subList(i, Math.min(old.size(), i + 50));
                    for (YouTube.Song s : details(some)) found.put(s.id, s);
                    asked.addAll(some);
                }
            } catch (Exception e) { /* what was learned so far still counts; the rest is asked about next time */ }
            main.execute(() -> {
                checking = false;
                if (disposed) return;
                for (Favourite f : favourites) if (asked.contains(f.id)) { f.song = found.get(f.id); f.at = clock.getAsLong(); }
                if (!asked.isEmpty()) keepFavourites();
                then.run(); changed.run();
            });
        });
    }
    /** All of them, in a new order each time. False if there is nothing to play. */
    public boolean playFavourites() {
        if (disposed || favourites.isEmpty()) return false;
        List<YouTube.Song> songs = favourites();
        if (!songs.isEmpty()) { Collections.shuffle(songs); ++work; begin(songs, 0, Collections.emptyList(), ""); checkFavourites(); return true; }
        // Every one is waiting to be looked up again, after a month switched off.
        if (!ready()) return false;
        final int job = start();
        checkFavourites(() -> finish(job, () -> { if (favourites().isEmpty()) fail(Problem.OFFLINE); else playFavourites(); }));
        return true;
    }
    /** This one, then the rest in the order shown. */
    public void playFavourite(YouTube.Song s) {
        List<YouTube.Song> songs = favourites();
        for (int i = 0; i < songs.size(); i++) if (!disposed && songs.get(i).id.equals(s.id)) { ++work; begin(songs, i, Collections.emptyList(), ""); return; }
    }
    /** "my favourites", "our favourite songs", "mis canciones favoritas"; not a song called Favourite. */
    public static boolean meansFavourites(String words) {
        return LyricsMatcher.normalized(words).matches("(?:(?:play|pon|ponme|put on) )?(?:(?:my|our|the|mis|nuestras|nuestros|las|los) )?(?:favou?rites|favou?rite (?:songs|music|tunes)|favorit[ao]s|(?:canciones|temas|musica) favorit[ao]s?)(?: (?:songs|playlist|canciones))?");
    }

    public void setRegion(String country) { region = country == null ? "" : country; }
    public boolean keyed() { return keyed; }
    public YouTube.Song current() { return index >= 0 && index < queue.size() ? queue.get(index) : null; }
    /** The player needs a visible place on the screen. */
    public boolean alive() { return !closed && current() != null; }
    /** Playing, or about to: loading and buffering count, so controls do not flicker. */
    public boolean wanted() { return want; }
    public boolean playing() { return playing && holds.isEmpty(); }
    public boolean canResume() { return current() != null; }
    public boolean hasNext() { return current() != null; }
    public Problem problem() { return problem; }
    public List<YouTube.Song> recent() { return Collections.unmodifiableList(recent); }
    public List<YouTube.Song> results() { return results; }
    public String resultsFor() { return resultsFor; }
    public String lastRequest() { return lastRequest; }
    public void clearResults() { results = Collections.emptyList(); resultsFor = ""; if (problem == Problem.NOT_FOUND) problem = Problem.NONE; changed.run(); }

    public TrackState track() {
        YouTube.Song s = current();
        if (s == null || closed) return TrackState.EMPTY;
        double at = position + (playing() ? (clock.getAsLong() - positionAt) / 1000.0 : 0);
        return new TrackState(s.title, s.artist, "", durationMs > 0 ? durationMs : s.durationMs, Math.round(at * 1000), playing(), false);
    }

    // ------------------------------------------------------------ requests

    /** A particular song. The best recording plays; others wait in case it cannot be embedded. */
    public boolean playSong(String title, String artist) {
        lastRequest = artist.isEmpty() ? title : title + " — " + artist;
        return find((title + " " + artist).trim(), found -> {
            List<YouTube.Song> best = YouTube.choose(found, title, artist);
            if (best.isEmpty()) { results = found; resultsFor = lastRequest; fail(Problem.NOT_FOUND); return; }
            begin(Collections.singletonList(best.get(0)), 0, best.subList(1, Math.min(6, best.size())), best.get(0).artist);
        });
    }
    /** A style, mood or named playlist. */
    public boolean playMix(String query, boolean named) {
        if (!ready()) return false;
        lastRequest = query;
        final int job = start();
        io.execute(() -> {
            try {
                List<YouTube.Song> songs = new ArrayList<>();
                int tries = 0;
                for (String id : YouTube.playlists(cached(YouTube.searchPlaylists(query, region)), query, named)) {
                    if (++tries > 3) break;
                    List<YouTube.Song> list = details(YouTube.videoIds(api.get(YouTube.playlistItems(id))));
                    list.removeIf(s -> s.durationMs < 45_000);
                    if (list.size() > songs.size()) songs = list;
                    if (songs.size() >= 5) break;
                }
                if (songs.isEmpty() && !named) songs = details(YouTube.videoIds(cached(YouTube.searchSongs(query, region))));
                if (!named) Collections.shuffle(songs);
                final List<YouTube.Song> ready = songs;
                finish(job, () -> { if (ready.isEmpty()) fail(Problem.NOT_FOUND); else begin(ready, 0, Collections.emptyList(), ""); });
            } catch (Exception e) { finish(job, () -> fail(explain(e))); }
        });
        return true;
    }
    /** Lists matches to choose from, without interrupting what is playing. */
    public boolean search(String query) {
        return find(query.trim(), found -> { results = found; resultsFor = query.trim(); problem = found.isEmpty() ? Problem.NOT_FOUND : Problem.NONE; changed.run(); });
    }
    /** Plays one from a list the person can see, then more by the same artist. */
    public void playItem(YouTube.Song s) { if (s == null || disposed) return; ++work; lastRequest = s.title; begin(Collections.singletonList(s), 0, Collections.emptyList(), s.artist); }

    /** Shows whether this device can play YouTube at all, before anyone sets up a key. Not kept in the history. */
    public void playTest(String id, String title) { if (disposed) return; ++work; begin(Collections.singletonList(new YouTube.Song(id, title, "", title, "", 0, false)), 0, Collections.emptyList(), ""); testing = id; }
    private String testing = "";
    private boolean ready() { if (disposed) return false; if (keyed) return true; fail(Problem.NO_KEY); return false; }
    private int start() { problem = Problem.SEARCHING; changed.run(); return ++work; }
    /** The source was switched or the app closed: nothing still on its way may start a player again. */
    public void dispose() { ++work; release(); disposed = true; }
    private void finish(int job, Runnable then) { main.execute(() -> { if (job == work && !disposed) { if (problem == Problem.SEARCHING) problem = Problem.NONE; then.run(); } }); }
    private void fail(Problem p) { problem = p; changed.run(); }

    private boolean find(String query, Consumer<List<YouTube.Song>> then) {
        if (query.isEmpty() || query.length() > 150 || !ready()) return false;
        final int job = start();
        io.execute(() -> {
            try {
                List<YouTube.Song> found = details(YouTube.videoIds(cached(YouTube.searchSongs(query, region))));
                finish(job, () -> then.accept(found));
            } catch (Exception e) { finish(job, () -> fail(explain(e))); }
        });
        return true;
    }
    /** Repeating a request within half a day costs nothing from the daily 100. Worker thread only. */
    private Object cached(String url) throws Exception {
        synchronized (searches) { Object[] hit = searches.get(url); if (hit != null && clock.getAsLong() - (Long) hit[0] < SEARCH_CACHE_MS) return hit[1]; }
        Object reply = api.get(url);
        synchronized (searches) { searches.put(url, new Object[]{clock.getAsLong(), reply}); }
        return reply;
    }
    private List<YouTube.Song> details(List<String> ids) throws Exception {
        return ids.isEmpty() ? new ArrayList<>() : YouTube.songs(api.get(YouTube.details(ids)), ids, region.isEmpty() ? null : region);
    }
    private static Problem explain(Exception e) {
        if (!(e instanceof ApiException)) return Problem.OFFLINE;
        String r = ((ApiException) e).reason.toLowerCase(java.util.Locale.ROOT);
        if (r.contains("quota") || r.contains("ratelimit") || r.contains("rate_limit") || ((ApiException) e).code == 429) return Problem.LIMIT;
        return ((ApiException) e).code >= 500 ? Problem.OFFLINE : Problem.KEY;
    }

    // ------------------------------------------------------------ playback

    private void begin(List<YouTube.Song> songs, int from, List<YouTube.Song> fallbacks, String artist) {
        queue = new ArrayList<>(songs); spare = new ArrayList<>(fallbacks); more = artist; failures = 0; extending = false;
        load(from, 0);
    }
    private void load(int i, double at) {
        if (disposed) return;
        index = i; want = true; playing = false; closed = false; heard = false; playerPausedAt = -1; position = at; positionAt = loadedAt = clock.getAsLong(); durationMs = 0; resumeAt = at;
        if (problem != Problem.SEARCHING) problem = Problem.NONE;
        // The player starts once the interface has given it a visible place.
        if (holds.isEmpty()) { player.load(queue.get(i).id, at); if (ducked) player.volume(15); }
        changed.run();
    }
    public void play() {
        if (current() == null) return;
        if (closed || problem == Problem.STUCK) { load(index, closed ? resumeAt : position); return; }
        want = true; if (problem == Problem.TAP_PLAY) problem = Problem.NONE;
        if (holds.isEmpty()) player.play();
        changed.run();
    }
    public void pause() {
        if (closed) return;
        want = false; pausedAt = clock.getAsLong(); playerPausedAt = -1; settle(); player.pause(); changed.run();
    }
    private void settle() { if (playing) { position += (clock.getAsLong() - positionAt) / 1000.0; positionAt = clock.getAsLong(); } playing = false; }
    public void next() {
        if (current() == null) return;
        if (index + 1 < queue.size()) { spare = Collections.emptyList(); load(index + 1, 0); }
        else extend();
    }
    public void previous() {
        if (current() == null) return;
        load(index > 0 && track().positionMs < 5000 ? index - 1 : index, 0);
    }
    /** Keeps the music going with more by the same artist; costs one search, only when it is needed. */
    private void extend() {
        if (extending) return;
        if (more.isEmpty() || !keyed) {
            if (queue.size() > 1) load(0, 0); else stopped();
            return;
        }
        extending = true;
        final String artist = more; final Set<String> heard = new HashSet<>();
        for (YouTube.Song s : queue) heard.add(LyricsMatcher.normalized(s.title));
        final int job = work;
        io.execute(() -> {
            List<YouTube.Song> found;
            try { found = YouTube.more(details(YouTube.videoIds(cached(YouTube.searchSongs(artist + " songs", region)))), artist, heard); }
            catch (Exception e) { found = Collections.emptyList(); }
            final List<YouTube.Song> add = found;
            main.execute(() -> {
                extending = false;
                if (job != work) return;
                if (add.isEmpty()) { if (queue.size() > 1) load(0, 0); else stopped(); return; }
                queue.addAll(add); load(index + 1, 0);
            });
        });
    }
    private void stopped() { want = false; playing = false; pausedAt = clock.getAsLong(); position = 0; changed.run(); }

    /** Pauses for a reason other than the person's choice, and carries on when every reason has gone. */
    public void hold(String reason, boolean on) {
        boolean before = holds.isEmpty();
        long now = clock.getAsLong();
        if (on) { if (before) { settle(); heldAt = now; } holds.add(reason); } else holds.remove(reason);
        // Coming back after a long time away, music should not burst into life by itself.
        if (!before && holds.isEmpty() && want && now - heldAt >= PAUSED_KEEP_MS) { want = false; pausedAt = now; }
        if (before == holds.isEmpty() || closed) return;
        if (!holds.isEmpty()) player.pause();
        else if (want) { if (playing || positionMoved()) player.play(); else player.load(queue.get(index).id, position); loadedAt = clock.getAsLong(); }
        changed.run();
    }
    private boolean positionMoved() { return position > resumeAt + 0.5; }
    /** Quieter while Pepe listens and speaks. */
    public void duck(boolean on) { ducked = on; if (!closed) player.volume(on ? 15 : 100); }

    /** Called with every frame: lets go of the player's memory after a long pause and notices when it hangs. */
    public void tick() {
        if (closed) return;
        long now = clock.getAsLong();
        if (!want && now - pausedAt >= PAUSED_KEEP_MS || !holds.isEmpty() && now - heldAt >= PAUSED_KEEP_MS) release();
        else if (want && !playing && holds.isEmpty() && problem == Problem.NONE && now - loadedAt >= (heard ? ADVERT_MS : STUCK_MS)) fail(Problem.STUCK);
    }
    /** Closes the player but remembers the song and place. */
    /** Something else is about to play: stop, and forget any search still on its way. */
    public void giveWay() { ++work; if (problem == Problem.SEARCHING) problem = Problem.NONE; release(); }
    public void release() { if (closed) return; settle(); resumeAt = position; closed = true; want = false; player.close(); changed.run(); }

    // ------------------------------------------------------------ reports from the player

    /** YouTube's own numbers: -1 unstarted, 0 ended, 1 playing, 2 paused, 3 buffering, 5 cued. */
    public void onState(int state) {
        if (closed || current() == null) return;
        long now = clock.getAsLong();
        heard = true;
        // A video that was still starting when the alarm rang.
        if (state == 1 && !holds.isEmpty()) { player.pause(); return; }
        if (state == 1) {
            // Someone may have pressed play on the YouTube player itself.
            want = true; playing = true; positionAt = now; loadedAt = now; failures = 0;
            if (problem == Problem.STUCK || problem == Problem.TAP_PLAY) problem = Problem.NONE;
            remember(current());
        } else if (state == 0) {
            settle();
            // At the end of a song the player can say "paused" a moment before "ended". Nobody pressed pause.
            if (want || playerPausedAt >= 0 && now - playerPausedAt <= END_MS) next();
        }
        else if (state == 2) { settle(); if (holds.isEmpty() && want) { want = false; pausedAt = playerPausedAt = now; } }
        // Only a song that was really playing earns fresh patience; one that never starts can buffer on and off for ever.
        else if (state == 3) { if (playing) loadedAt = now; settle(); }
        changed.run();
    }
    public void onTime(double seconds, double duration) {
        if (closed || current() == null || !(seconds >= 0)) return;
        position = seconds; positionAt = clock.getAsLong();
        if (duration > 0 && duration < 1e6) durationMs = Math.round(duration * 1000);
    }
    /** 100 removed, 101 and 150 not allowed in other apps, 5 cannot play here. Try another recording, then the next song. */
    public void onError(int code) {
        if (closed || current() == null) return;
        playing = false;
        // The player page itself never loaded: start afresh when play is tapped.
        if (code < 0) { release(); fail(Problem.OFFLINE); return; }
        if (++failures > 6) { want = false; pausedAt = clock.getAsLong(); fail(Problem.BLOCKED); return; }
        if (!spare.isEmpty()) { queue.set(index, spare.remove(0)); load(index, 0); return; }
        if (index + 1 < queue.size()) { load(index + 1, 0); return; }
        want = false; pausedAt = clock.getAsLong(); fail(Problem.BLOCKED);
    }
    public void onAutoplayBlocked() { if (!closed && !playing && want) fail(Problem.TAP_PLAY); }
    /** The browser component stopped, usually because the device ran short of memory. */
    public void onPlayerGone() { if (closed) return; settle(); resumeAt = position; closed = true; want = false; fail(Problem.STUCK); }

    private void remember(YouTube.Song s) {
        if (s.id.equals(testing)) return;
        if (!recent.isEmpty() && recent.get(0).id.equals(s.id)) return;
        recent.removeIf(x -> x.id.equals(s.id) || LyricsMatcher.same(x.title, s.title) && LyricsMatcher.same(x.artist, s.artist));
        recent.add(0, s); playedAt.put(s.id, clock.getAsLong());
        while (recent.size() > RECENT) playedAt.remove(recent.remove(recent.size() - 1).id);
        save.accept(YouTube.encodeRecent(recent, playedAt));
    }
    public void clearRecent() { recent.clear(); playedAt.clear(); save.accept(""); changed.run(); }
}
