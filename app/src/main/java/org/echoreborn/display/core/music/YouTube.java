package org.echoreborn.display.core.music;

import org.echoreborn.display.core.util.Json;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** YouTube Data API requests and replies, and choosing the right recording for a request. Pure Java. */
public final class YouTube {
    private YouTube() {}

    public static final class Song {
        /** Title and artist tidied for display and lyrics; heading is YouTube's own unmodified title. */
        public final String id, title, artist, heading, channel;
        public final long durationMs;
        /** Published by YouTube for the label: the studio recording, with the album cover as its picture. */
        public final boolean studio;
        public Song(String id, String title, String artist, String heading, String channel, long durationMs, boolean studio) {
            this.id = id; this.title = title; this.artist = artist; this.heading = heading; this.channel = channel;
            this.durationMs = durationMs; this.studio = studio;
        }
    }

    private static final String API = "https://www.googleapis.com/youtube/v3/";
    private static final String BRACKETS = "[(\\[{][^)\\]}]*\\b(?:official|oficial|video|v[ií]deo|audio|lyrics?|letra|visuali[sz]er|remaster(?:ed|izado)?|hd|hq|4k|mv|m/v|explicit|clip|topic|full)\\b[^)\\]}]*[)\\]}]";
    private static final Pattern NOISE = Pattern.compile("(?i)" + BRACKETS + "|\\s+[|•].*$|\\s+-\\s+(?:\\d{4}\\s+)?remaster(?:ed)?(?:\\s+\\d{4})?\\s*$|\\b(?:official|oficial)\\s+(?:music\\s+|lyric\\s+)?(?:video|audio|v[ií]deo)(?:\\s+(?:hd|4k))?\\s*$");
    private static final Pattern GUESTS = Pattern.compile("(?i)\\s*[(\\[]?\\b(?:ft\\.?|feat\\.?|featuring|con la colaboraci[oó]n de)\\s+[^)\\]]*[)\\]]?");
    private static final Pattern DASH = Pattern.compile("\\s+[-–—]\\s+");
    /** Other versions people rarely mean unless they say so. */
    private static final List<String> VERSIONS = Arrays.asList("live", "cover", "karaoke", "instrumental", "remix", "acoustic", "reaction", "tutorial", "lesson",
            "8d", "sped up", "slowed", "nightcore", "loop", "hour", "hours", "mashup", "parody", "tribute", "medley", "rehearsal", "drum", "bass boosted", "demo",
            "en vivo", "en directo", "acustico", "acustica", "directo", "version", "how to play", "teaser", "trailer", "interview", "type beat");

    // ------------------------------------------------------------ requests

    public static boolean videoId(String id) { return id != null && id.matches("[A-Za-z0-9_-]{11}"); }
    static boolean playlistId(String id) { return id != null && id.matches("[A-Za-z0-9_-]{10,64}"); }
    public static boolean plausibleKey(String key) { return key != null && key.matches("[A-Za-z0-9_.-]{30,120}"); }
    private static String enc(String s) { try { return URLEncoder.encode(s, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { throw new AssertionError(e); } }

    /** One of the 100 free daily searches. Only videos that may be embedded are returned. */
    public static String searchSongs(String query, String region) {
        return API + "search?part=snippet&maxResults=20&type=video&videoEmbeddable=true&videoSyndicated=true&videoCategoryId=10"
                + region(region) + "&q=" + enc(query);
    }
    public static String searchPlaylists(String query, String region) {
        return API + "search?part=snippet&maxResults=8&type=playlist" + region(region) + "&q=" + enc(query);
    }
    private static String region(String r) { return r != null && r.matches("[A-Z]{2}") ? "&regionCode=" + r : ""; }
    /** Costs one of 10,000 daily units, not a search. */
    public static String details(List<String> ids) {
        return API + "videos?part=snippet,contentDetails,status&id=" + String.join(",", ids.subList(0, Math.min(50, ids.size())));
    }
    public static String playlistItems(String id) { return playlistItems(id, ""); }
    /** Fifty at a time; page is the reply's own nextPageToken, or "" for the first. */
    static String playlistItems(String id, String page) {
        if (!playlistId(id)) throw new IllegalArgumentException("Invalid playlist");
        return API + "playlistItems?part=contentDetails&maxResults=50&playlistId=" + id + (page.isEmpty() ? "" : "&pageToken=" + enc(page));
    }
    /** Costs one of 10,000 daily units. */
    static String playlistDetails(String id) {
        if (!playlistId(id)) throw new IllegalArgumentException("Invalid playlist");
        return API + "playlists?part=snippet&id=" + id;
    }
    /** Something to say aloud: "Chill House Mix 2026 🌴 | Summer Vibes" suggests "Chill House Mix 2026". */
    static String shortName(String title) {
        if (title == null) return "";
        for (String part : title.split("\\s*[|•·(\\[{:/]\\s*|\\s+[-–—]\\s+")) {
            String name = part.replaceAll("[^\\p{L}\\p{N}\\p{M}&'’\\s-]+", " ").replaceAll("\\s+", " ").trim();
            if (name.length() > 40) name = name.substring(0, 40).replaceAll("\\s+\\S*$", "");
            if (name.matches(".*\\p{L}.*")) return name;
        }
        return "";
    }
    static String nextPage(Object reply) { String t = Json.str(Json.path(reply, "nextPageToken")); return t == null ? "" : t; }
    /** The one song in a link shared from YouTube or YouTube Music, or "" if there is none. */
    public static String songIn(String shared) {
        Matcher m = Pattern.compile("(?i)\\b(?:(?:www|m|music)\\.)?(?:youtu\\.be/|youtube\\.com/(?:shorts/|live/|watch\\?(?:[^\\s#]*&)?v=))([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])").matcher(shared == null ? "" : shared);
        return m.find() ? m.group(1) : "";
    }
    /** The playlist in a link shared from YouTube or YouTube Music, or "" if there is none. */
    public static String playlistIn(String shared) {
        Matcher m = Pattern.compile("(?i)\\b(?:(?:www|m|music)\\.)?(?:youtube\\.com|youtu\\.be)/[^\\s#]*[?&]list=([A-Za-z0-9_-]+)").matcher(shared == null ? "" : shared);
        return m.find() && playlistId(m.group(1)) ? m.group(1) : "";
    }

    // ------------------------------------------------------------ replies

    public static List<String> videoIds(Object reply) {
        List<String> out = new ArrayList<>();
        List<Object> items = Json.arr(Json.path(reply, "items"));
        if (items != null) for (Object i : items) {
            String id = Json.str(Json.path(i, "id", "videoId"));
            if (id == null) id = Json.str(Json.path(i, "contentDetails", "videoId"));
            if (videoId(id) && !out.contains(id)) out.add(id);
        }
        return out;
    }
    /** Playlist ids whose title contains every meaningful word first, then YouTube's own order. */
    public static List<String> playlists(Object reply, String query, boolean named) {
        List<String> matching = new ArrayList<>(), others = new ArrayList<>();
        Set<String> wanted = meaningful(query);
        List<Object> items = Json.arr(Json.path(reply, "items"));
        if (items != null) for (Object i : items) {
            String id = Json.str(Json.path(i, "id", "playlistId")), title = Json.str(Json.path(i, "snippet", "title"));
            if (!playlistId(id) || title == null) continue;
            (words(title).containsAll(wanted) ? matching : others).add(id);
        }
        if (!named) matching.addAll(others);
        return matching;
    }
    /** Playable songs in the order asked for. Drops private, blocked, age-restricted and non-embeddable videos. */
    public static List<Song> songs(Object reply, List<String> order, String region) {
        Map<String, Song> found = new LinkedHashMap<>();
        List<Object> items = Json.arr(Json.path(reply, "items"));
        if (items != null) for (Object i : items) {
            String id = Json.str(Json.path(i, "id")), heading = Json.str(Json.path(i, "snippet", "title")), channel = Json.str(Json.path(i, "snippet", "channelTitle"));
            if (!videoId(id) || heading == null || heading.trim().isEmpty()) continue;
            if (Boolean.FALSE.equals(Json.path(i, "status", "embeddable")) || "private".equals(Json.path(i, "status", "privacyStatus"))) continue;
            if ("ytAgeRestricted".equals(Json.path(i, "contentDetails", "contentRating", "ytRating"))) continue;
            List<Object> blocked = Json.arr(Json.path(i, "contentDetails", "regionRestriction", "blocked")), allowed = Json.arr(Json.path(i, "contentDetails", "regionRestriction", "allowed"));
            if (region != null && (blocked != null && blocked.contains(region) || allowed != null && !allowed.contains(region))) continue;
            long ms = duration(Json.str(Json.path(i, "contentDetails", "duration")));
            if (ms <= 0) continue; // live streams and premieres
            found.put(id, song(id, heading, channel == null ? "" : channel, ms));
        }
        List<Song> out = new ArrayList<>();
        for (String id : order) if (found.containsKey(id)) out.add(found.get(id));
        return out;
    }
    static long duration(String iso) {
        if (iso == null) return 0;
        Matcher m = Pattern.compile("P(?:(\\d{1,3})D)?(?:T(?:(\\d{1,4})H)?(?:(\\d{1,5})M)?(?:(\\d{1,6})S)?)?").matcher(iso);
        if (!m.matches()) return 0;
        long s = 0; int[] unit = {86400, 3600, 60, 1};
        for (int i = 0; i < 4; i++) if (m.group(i + 1) != null) s += Long.parseLong(m.group(i + 1)) * unit[i];
        return s * 1000;
    }

    /** "Britney Spears - Toxic (Official HD Video)" becomes Toxic, Britney Spears. */
    static Song song(String id, String heading, String channel, long ms) {
        String text = heading.replaceAll("\\s+", " ").trim();
        boolean studio = channel.endsWith(" - Topic");
        String owner = channel.replaceAll("(?i)\\s*-\\s*topic$|vevo$|\\s+(?:official|oficial)$", "").trim();
        if (!owner.contains(" ")) owner = owner.replaceAll("(?<=[a-zà-ÿ])(?=[A-ZÀ-Þ])", " ");
        String clean = tidy(text), title = clean, artist = owner;
        if (!studio) {
            String[] halves = DASH.split(clean, 2);
            if (halves.length == 2 && !halves[0].trim().isEmpty() && !halves[1].trim().isEmpty()) {
                artist = halves[0].trim(); title = halves[1].trim();
                // Some uploads write "Title - Artist"; the channel usually says which half is the artist.
                String o = LyricsMatcher.normalized(owner);
                if (!o.isEmpty() && LyricsMatcher.normalized(title).equals(o) && !LyricsMatcher.normalized(artist).equals(o)) { String t = artist; artist = title; title = t; }
            }
        }
        title = GUESTS.matcher(title).replaceAll("").replaceAll("^[\"“'‘]+|[\"”'’]+$", "").trim();
        artist = GUESTS.matcher(artist).replaceAll("").trim();
        return new Song(id, title.isEmpty() ? text : title, artist, text, channel, ms, studio);
    }
    /** A song's name without guests, "Official Video" or "Remastered 2011". A live version or a remix keeps its label. */
    static String plainTitle(String s) { return s == null ? "" : GUESTS.matcher(tidy(s)).replaceAll("").trim(); }
    private static String tidy(String s) {
        String before;
        do { before = s; s = NOISE.matcher(s).replaceAll("").trim(); } while (!s.equals(before) && !s.isEmpty());
        return s.isEmpty() ? before : s;
    }

    // ------------------------------------------------------------ choosing

    private static Set<String> words(String s) { Set<String> w = new HashSet<>(Arrays.asList(LyricsMatcher.normalized(s).split(" "))); w.remove(""); return w; }
    private static Set<String> meaningful(String s) {
        Set<String> w = words(s); w.removeAll(Arrays.asList("music", "musica", "playlist", "lista", "the", "a", "de", "para", "for", "la", "el", "songs", "canciones"));
        return w;
    }
    private static boolean says(String text, String phrase) { return (" " + LyricsMatcher.normalized(text) + " ").contains(" " + phrase + " "); }

    /**
     * Best recordings of a requested song, best first; the rest are fallbacks if
     * one refuses to play here. Empty when nothing really has that title: a
     * different song is never substituted.
     */
    public static List<Song> choose(List<Song> songs, String title, String artist) {
        Set<String> wanted = words(title), by = words(artist);
        by.removeAll(Arrays.asList("the", "and", "los", "las", "y"));
        final Map<Song, Integer> score = new LinkedHashMap<>();
        int position = 0;
        for (Song s : songs) {
            position++;
            if (wanted.isEmpty() || !words(s.title + " " + s.heading).containsAll(wanted)) continue;
            boolean right = words(s.artist + " " + s.channel + " " + s.heading).containsAll(by);
            int n = -2 * position;
            if (LyricsMatcher.same(s.title, title)) n += 50;
            if (!by.isEmpty()) n += right ? 40 : -60;
            if (s.studio) n += 25;
            else if (LyricsMatcher.normalized(s.channel).contains(LyricsMatcher.normalized(s.artist)) || s.channel.toLowerCase(Locale.ROOT).endsWith("vevo")) n += 12;
            if (says(s.heading, "official") || says(s.heading, "oficial")) n += 5;
            for (String v : VERSIONS) if (says(s.heading, v) && !says(title + " " + artist, v)) { n -= 60; break; }
            if (s.durationMs < 60_000 || s.durationMs > 11 * 60_000) n -= 40;
            score.put(s, n);
        }
        List<Song> out = new ArrayList<>(score.keySet());
        out.removeIf(s -> !by.isEmpty() && !words(s.artist + " " + s.channel + " " + s.heading).containsAll(by));
        out.sort((a, b) -> score.get(b) - score.get(a));
        return out;
    }

    /** What to play after a requested song: other songs by the same artist, one recording of each. */
    public static List<Song> more(List<Song> songs, String artist, Set<String> heard) {
        Map<String, Song> byTitle = new LinkedHashMap<>();
        for (Song s : songs) {
            String key = LyricsMatcher.normalized(s.title);
            if (key.isEmpty() || heard.contains(key) || !LyricsMatcher.normalized(s.artist).contains(LyricsMatcher.normalized(artist))) continue;
            if (s.durationMs < 60_000 || s.durationMs > 11 * 60_000) continue;
            boolean version = false; for (String v : VERSIONS) if (says(s.heading, v)) version = true;
            if (version) continue;
            Song kept = byTitle.get(key);
            if (kept == null || s.studio && !kept.studio) byTitle.put(key, s);
        }
        return new ArrayList<>(byTitle.values());
    }

    /** Google's machine-readable reason, such as quotaExceeded or accessNotConfigured. */
    public static String reason(Object errorReply) {
        List<Object> errors = Json.arr(Json.path(errorReply, "error", "errors"));
        String r = errors == null || errors.isEmpty() ? null : Json.str(Json.path(errors.get(0), "reason"));
        List<Object> details = Json.arr(Json.path(errorReply, "error", "details"));
        if (details != null) for (Object d : details) { String x = Json.str(Json.path(d, "reason")); if (x != null) return x; }
        return r == null ? "" : r;
    }

    // ------------------------------------------------------------ saved history

    /** API data may be kept for at most 30 days, so older plays are dropped. */
    static final long KEEP_MS = 28L * 24 * 3600_000;
    /** Each is an id, the song or null, and when YouTube was last asked about it. The id is the household's own choice and is kept. */
    static String encodeFavourites(List<Object[]> favourites) {
        List<Object> out = new ArrayList<>();
        for (Object[] f : favourites) {
            Song s = (Song) f[1];
            out.add(s == null ? Json.o("id", f[0], "at", f[2]) : Json.o("id", f[0], "at", f[2], "heading", s.heading, "channel", s.channel, "ms", s.durationMs));
        }
        return Json.write(out);
    }
    static List<Object[]> decodeFavourites(String saved, long now) {
        List<Object[]> out = new ArrayList<>(); Set<String> seen = new HashSet<>();
        if (saved == null || saved.isEmpty()) return out;
        List<Object> all;
        try { all = Json.arr(Json.parse(saved)); } catch (RuntimeException e) { return out; }
        if (all != null) for (Object o : all) {
            String id = Json.str(Json.path(o, "id")), heading = Json.str(Json.path(o, "heading")), channel = Json.str(Json.path(o, "channel"));
            Object at = Json.path(o, "at"), ms = Json.path(o, "ms");
            if (!videoId(id) || !seen.add(id)) continue;
            long when = at instanceof Number ? ((Number) at).longValue() : 0;
            boolean show = heading != null && channel != null && ms instanceof Number && now - when <= KEEP_MS;
            // Nothing to show and never checked: due to be asked about at once.
            out.add(new Object[]{id, show ? song(id, heading, channel, ((Number) ms).longValue()) : null, show || heading == null ? when : 0L});
        }
        return out;
    }
    /** Each is the household's own name for a playlist and its id. Nothing Google supplied is kept, so nothing goes out of date. */
    static String encodePlaylists(List<YouTubeSession.Playlist> playlists) {
        List<Object> out = new ArrayList<>();
        for (YouTubeSession.Playlist p : playlists) out.add(Json.o("id", p.id, "name", p.name));
        return Json.write(out);
    }
    static List<YouTubeSession.Playlist> decodePlaylists(String saved) {
        List<YouTubeSession.Playlist> out = new ArrayList<>(); Set<String> seen = new HashSet<>();
        if (saved == null || saved.isEmpty()) return out;
        List<Object> all;
        try { all = Json.arr(Json.parse(saved)); } catch (RuntimeException e) { return out; }
        if (all != null) for (Object o : all) {
            String id = Json.str(Json.path(o, "id")), name = Json.str(Json.path(o, "name"));
            if (playlistId(id) && name != null && !name.trim().isEmpty() && seen.add(id)) out.add(new YouTubeSession.Playlist(id, name));
        }
        return out;
    }
    static String encodeRecent(List<Song> songs, Map<String, Long> playedAt) {
        List<Object> out = new ArrayList<>();
        for (Song s : songs) out.add(Json.o("id", s.id, "heading", s.heading, "channel", s.channel, "ms", s.durationMs, "at", playedAt.getOrDefault(s.id, 0L)));
        return Json.write(out);
    }
    static List<Song> decodeRecent(String saved, long now, Map<String, Long> playedAt) {
        List<Song> out = new ArrayList<>();
        if (saved == null || saved.isEmpty()) return out;
        try {
            for (Object o : Json.arr(Json.parse(saved))) {
                String id = Json.str(Json.path(o, "id")), heading = Json.str(Json.path(o, "heading")), channel = Json.str(Json.path(o, "channel"));
                long at = ((Number) Json.path(o, "at")).longValue(), ms = ((Number) Json.path(o, "ms")).longValue();
                if (!videoId(id) || heading == null || channel == null || now - at > KEEP_MS || at > now + 86_400_000L) continue;
                out.add(song(id, heading, channel, ms)); playedAt.put(id, at);
            }
        } catch (RuntimeException e) { return Collections.emptyList(); }
        return out;
    }
}
