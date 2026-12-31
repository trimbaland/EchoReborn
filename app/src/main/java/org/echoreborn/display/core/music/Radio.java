package org.echoreborn.display.core.music;

import org.echoreborn.display.core.util.Codec;
import org.echoreborn.display.core.util.Json;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Live radio: free, no account or key, sound only, so far lighter than a video.
 * Stations come from radio-browser.info, a public community directory; the sound
 * comes straight from each broadcaster. No Android types, so every rule is tested.
 * Runs on the main thread except the directory lookups.
 */
public final class Radio {
    /** Plays one address. Implementations report back through the on… methods with the same number they were opened with. */
    public interface Player {
        void open(int number, String url);
        void volume(int percent);
        void close();
    }
    /** Fetches and parses one directory address. */
    public interface Directory { Object get(String url) throws Exception; }

    public enum Problem { NONE, SEARCHING, NOT_FOUND, OFFLINE, SILENT }

    public static final class Station {
        /** Where to find it in the directory, or "" for a suggestion that has not been looked up yet. */
        public final String id, name, country, url;
        public final int popularity;
        public Station(String id, String name, String country, String url, int popularity) {
            this.id = id; this.name = name; this.country = country; this.url = url; this.popularity = popularity;
        }
        Station as(String called) { return new Station(id, called, country, url, popularity); }
        boolean same(Station o) { return o != null && key(name).equals(key(o.name)); }
    }

    static final int RECENT = 12;
    public static final long CONNECT_TIMEOUT = 20_000;
    /** Waits between attempts after a station drops out; the last one repeats. */
    private static final long[] RETRY_MS = {500, 3_000, 10_000, 30_000, 60_000};
    /** A station that has not come back in this long is given up on, so nothing starts playing in an empty house. */
    static final long GIVE_UP_MS = 15 * 60_000;

    /** The most listened-to in Spain (EGM, third wave of 2026), then its two best-known public music stations. */
    private static final String[][] SPAIN = {{"Cadena SER", "ES"}, {"LOS40", "ES"}, {"COPE", "ES"}, {"Onda Cero", "ES"}, {"CADENA 100", "ES"}, {"Cadena Dial", "ES"}, {"Rock FM", "ES"}, {"Kiss FM", "ES"}, {"Radio Nacional", "ES"}, {"Europa FM", "ES"}, {"Radio 3", "ES"}, {"Radio Clásica", "ES"}};
    private static final String[][] UK = {{"BBC Radio 2", "GB"}, {"Classic FM", "GB"}, {"Heart", "GB"}, {"BBC Radio 6 Music", "GB"}, {"Smooth Radio", ""}, {"BBC Radio 4", "GB"}};

    private final Player player;
    private final Directory directory;
    private final Executor io, main;
    private final LongSupplier clock;
    private final Runnable changed;
    private final Consumer<String> save;
    private final List<Station> recent;
    private final Set<String> holds = new HashSet<>();
    private List<Station> results = Collections.emptyList();
    /** Other addresses for the station just chosen, for when the first turns out to be dead. */
    private List<Station> spare = new ArrayList<>();
    private String resultsFor = "";
    private Station station;
    private Problem problem = Problem.NONE;
    private boolean heard, on, sounding, disposed;
    private int level = 100;
    private int number, work, attempts;
    private long openedAt = -1, retryAt = -1, lostAt = -1;
    private volatile String host = "";
    private boolean spainFirst;
    private Runnable starting = () -> {};

    public Radio(Player player, Directory directory, Executor io, Executor main, LongSupplier clock, Runnable changed, String saved, Consumer<String> save) {
        this.player = player; this.directory = directory; this.io = io; this.main = main; this.clock = clock; this.changed = changed; this.save = save;
        recent = decode(saved);
    }

    // ------------------------------------------------------------ what the interface shows

    /** Called just before a station starts, so that whatever else is playing can give way. */
    void whenStarting(Runnable r) { starting = r; }
    /** A station is chosen and playing, connecting, or waiting to be played again. */
    public boolean active() { return station != null; }
    public boolean on() { return on; }
    /** Sound is really coming out. */
    public boolean playing() { return on && sounding && holds.isEmpty(); }
    public Station station() { return station; }
    public Problem problem() { return problem; }
    public List<Station> results() { return results; }
    public String resultsFor() { return resultsFor; }
    public void setSpainFirst(boolean value) { spainFirst = value; }
    /** Stations already enjoyed, then well-known ones to start with. */
    public List<Station> stations() {
        List<Station> out = new ArrayList<>(recent);
        List<String[]> more = new ArrayList<>(Arrays.asList(spainFirst ? SPAIN : UK));
        more.addAll(Arrays.asList(spainFirst ? UK : SPAIN));
        for (String[] s : more) {
            Station x = new Station("", s[0], s[1], "", 0);
            if (out.stream().noneMatch(x::same)) out.add(x);
        }
        return out;
    }
    public boolean known(Station s) { return recent.stream().anyMatch(s::same); }
    public TrackState track(boolean spanish) {
        if (station == null) return TrackState.EMPTY;
        return new TrackState(station.name, spanish ? "Radio en directo" : "Live radio", "", 0, 0, on, false);
    }

    // ------------------------------------------------------------ requests

    public void play(Station s) {
        if (s.url.isEmpty()) { find(s.name, s.country, true); return; }
        begin(s);
    }
    /** From the assistant: play the station that best matches what was said. */
    public boolean play(String name) {
        if (key(name).isEmpty()) return false;
        for (Station s : recent) if (key(s.name).equals(key(name))) { begin(s); return true; }
        // What people call them here: "Radio 2" is the BBC's, and "Radio 3" depends on which country the kitchen is in.
        java.util.regex.Matcher bbc = java.util.regex.Pattern.compile("radio([1-6])(?:extra|music)?").matcher(key(name));
        if (bbc.matches() && !(bbc.group(1).equals("3") && spainFirst)) { find("BBC Radio " + bbc.group(1) + (bbc.group(1).equals("6") ? " Music" : ""), "GB", true); return true; }
        for (String[][] list : new String[][][]{SPAIN, UK}) for (String[] s : list) if (key(s[0]).equals(key(name))) { find(s[0], s[1], true); return true; }
        find(name, "", true);
        return true;
    }
    public void search(String name) { if (!key(name).isEmpty()) find(name, "", false); }
    public void clearResults() { ++work; results = Collections.emptyList(); resultsFor = ""; if (problem == Problem.SEARCHING || problem == Problem.NOT_FOUND) problem = Problem.NONE; changed.run(); }
    public void resume() { if (station != null) begin(station); }
    public void pause() { ++work; on = false; shut(); problem = Problem.NONE; changed.run(); }
    /** Forgets the station, so that another kind of music can take its place. */
    public void stop() { if (station == null && problem == Problem.NONE) return; station = null; pause(); }
    public boolean canStep() { return recent.size() > 1 && station != null; }
    public void step(int by) {
        if (!canStep()) return;
        int at = 0;
        for (int i = 0; i < recent.size(); i++) if (recent.get(i).same(station)) at = i;
        Station next = recent.get(Math.floorMod(at + by, recent.size()));
        open(next); // in place, so stepping back and forth visits every station
    }
    public void forget(Station s) { recent.removeIf(s::same); save.accept(encode()); changed.run(); }
    /** Silences it while something else needs to be heard. A live broadcast is not worth buffering, so it reconnects after. */
    public void hold(String why, boolean value) {
        boolean before = holds.isEmpty();
        if (value) holds.add(why); else holds.remove(why);
        if (before == holds.isEmpty() || !on) return;
        // Not open(): that would throw away a search under way.
        if (value) shut(); else { attempts = 0; lostAt = -1; connect(); }
        changed.run();
    }
    /** Like {@link YouTubeSession#level}. */
    public void level(int percent) { if (percent == level) return; level = percent; if (sounding) player.volume(level); }
    public void dispose() { disposed = true; ++work; on = false; shut(); }

    private void begin(Station s) {
        recent.removeIf(s::same); recent.add(0, s);
        while (recent.size() > RECENT) recent.remove(recent.size() - 1);
        save.accept(encode());
        open(s);
    }
    private void open(Station s) {
        ++work;
        if (!s.same(station)) spare = new ArrayList<>();
        starting.run();
        station = s; on = true; heard = false; problem = Problem.NONE; attempts = 0; lostAt = -1;
        if (holds.isEmpty()) connect(); else shut();
        changed.run();
    }
    private void connect() { sounding = false; retryAt = -1; openedAt = clock.getAsLong(); player.open(++number, station.url); }
    private void shut() { ++number; sounding = false; retryAt = openedAt = -1; player.close(); }

    // ------------------------------------------------------------ what the player reports

    public void onPlaying(int n) {
        if (n != number || !on) return;
        sounding = heard = true; attempts = 0; openedAt = lostAt = -1; problem = Problem.NONE;
        player.volume(level);
        changed.run();
    }
    /** It failed, or the stream ended. Live radio has no end, so either way it is tried again. */
    public void onLost(int n) {
        if (n != number || !on) return;
        shut();
        long now = clock.getAsLong();
        // Never heard since it was chosen: the directory often has the same station at another address.
        if (!heard && !spare.isEmpty()) {
            Station next = spare.remove(0);
            final Station dead = station;
            recent.removeIf(x -> x.same(dead) || x.same(next)); recent.add(0, next);
            station = next; save.accept(encode()); connect(); changed.run(); return;
        }
        if (lostAt < 0) lostAt = now;
        if (now - lostAt >= GIVE_UP_MS) { on = false; problem = Problem.SILENT; }
        else { retryAt = now + RETRY_MS[Math.min(attempts++, RETRY_MS.length - 1)]; if (attempts > 2) problem = Problem.SILENT; }
        changed.run();
    }
    /** Less of it while there is another address to try. */
    private long patience() { return !heard && !spare.isEmpty() ? 10_000 : CONNECT_TIMEOUT; }
    /** Called with each frame, and whenever {@link #due} says something is due. */
    public void tick() {
        if (!on || !holds.isEmpty()) return;
        long now = clock.getAsLong();
        if (retryAt >= 0 && now >= retryAt) connect();
        else if (openedAt >= 0 && now - openedAt >= patience()) onLost(number);
    }
    /** Milliseconds until {@link #tick} has something to do, or -1. */
    public long due(long now) {
        if (!on || !holds.isEmpty()) return -1;
        if (retryAt >= 0) return Math.max(0, retryAt - now);
        return openedAt >= 0 ? Math.max(0, openedAt + patience() - now) : -1;
    }

    // ------------------------------------------------------------ the directory

    private void find(String name, String country, boolean play) {
        final int job = ++work;
        problem = Problem.SEARCHING; changed.run();
        io.execute(() -> {
            List<Station> found; Problem trouble = Problem.NONE;
            try { found = lookup(name, country); if (found.isEmpty()) trouble = Problem.NOT_FOUND; }
            catch (Exception e) { found = Collections.emptyList(); trouble = Problem.OFFLINE; }
            final List<Station> list = found; final Problem p = trouble;
            main.execute(() -> {
                if (job != work || disposed) return;
                problem = p;
                List<Station> ranked = once(list);
                if (p == Problem.NONE && play) {
                    Station best = best(ranked, name);
                    if (best != null) {
                        String called = tidy(best.name, name);
                        List<Station> others = new ArrayList<>();
                        // The very same station first, then its regional or sister versions under their own names; never "Heart 80s" for "Heart".
                        for (int pass = 0; pass < 2; pass++) for (Station x : list) {
                            boolean twin = x.same(best), kin = closeness(x.name, name) <= 1 && digits(x.name).equals(digits(name)) && !x.name.contains("+");
                            if (x == best || home(x, true) == 0 != (home(best, true) == 0) || x.url.equals(best.url) || others.size() >= 5 || (pass == 0 ? !twin : twin || !kin)) continue;
                            others.add(twin ? x.as(called) : x);
                        }
                        begin(best.as(called)); spare = others; return;
                    }
                    problem = Problem.NOT_FOUND;
                }
                if (p != Problem.OFFLINE) { results = ranked; resultsFor = name.trim(); }
                changed.run();
            });
        });
    }
    private List<Station> lookup(String name, String country) throws Exception {
        List<Station> all = new ArrayList<>();
        // The directory's names have spacing of their own ("LOS40", "RockFM"), so try the usual spellings until one is found.
        String said = name.trim();
        Set<String> spellings = new java.util.LinkedHashSet<>(Arrays.asList(said, said.replaceAll("(?<=\\p{L})(?=\\d)", " "), said.replaceAll("(?<=\\p{L})\\s+(?=\\d)", ""), said.replaceAll("\\s+(?=(?i:fm)$)", ""), plain(said)));
        for (String s : spellings) { all.addAll(query(s, country)); if (!country.isEmpty()) all.removeIf(x -> !x.country.equalsIgnoreCase(country)); if (best(all, name) != null) break; }
        // A common name can have more than a page of stations worldwide; make sure the two countries that matter are among them.
        if (country.isEmpty() && all.size() >= PAGE) { all = new ArrayList<>(all); all.addAll(query(name.trim(), "ES")); all.addAll(query(name.trim(), "GB")); }
        return rank(all, name, spainFirst);
    }
    private static final int PAGE = 60;
    private List<Station> query(String name, String country) throws Exception {
        return parse(ask("/json/stations/search?name=" + enc(name) + (country.isEmpty() ? "" : "&countrycode=" + country) + "&hidebroken=true&order=clickcount&reverse=true&limit=" + PAGE));
    }
    /** The directory is a set of volunteer servers; use one it recommends and move on if that one is down. */
    private Object ask(String path) throws Exception {
        List<String> hosts = new ArrayList<>();
        if (host.isEmpty()) try {
            List<Object> list = Json.arr(directory.get("https://all.api.radio-browser.info/json/servers"));
            if (list != null) for (Object o : list) {
                String h = String.valueOf(Json.path(o, "name"));
                if (h.matches("[a-z0-9-]+\\.api\\.radio-browser\\.info") && !hosts.contains(h)) hosts.add(h);
            }
            Collections.shuffle(hosts);
        } catch (Exception e) { /* the well-known names below still work */ }
        else hosts.add(host);
        for (String h : new String[]{"de1.api.radio-browser.info", "fi1.api.radio-browser.info", "all.api.radio-browser.info"}) if (!hosts.contains(h)) hosts.add(h);
        Exception last = null;
        for (int i = 0; i < Math.min(3, hosts.size()); i++) try { Object reply = directory.get("https://" + hosts.get(i) + path); host = hosts.get(i); return reply; } catch (Exception e) { last = e; host = ""; }
        throw last;
    }
    private static String enc(String s) { try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (UnsupportedEncodingException e) { throw new AssertionError(e); } }

    public static List<Station> parse(Object reply) {
        List<Station> out = new ArrayList<>();
        List<Object> list = Json.arr(reply);
        if (list != null) for (Object o : list) {
            String name = text(o, "name").replaceAll("[\\p{Cntrl}\\s]+", " ").trim(), url = text(o, "url_resolved"), codec = text(o, "codec").toUpperCase(Locale.ROOT);
            if (name.isEmpty() || !url.matches("https?://[^\\s\"<>]{3,600}")) continue;
            // Android plays these; anything else would only sit there silent.
            if (!codec.isEmpty() && !codec.equals("UNKNOWN") && !codec.startsWith("MP3") && !codec.startsWith("AAC") && !codec.startsWith("OGG")) continue;
            Object ok = Json.path(o, "lastcheckok"), clicks = Json.path(o, "clickcount");
            if (ok instanceof Number && ((Number) ok).intValue() == 0) continue;
            out.add(new Station(text(o, "stationuuid"), name.length() > 60 ? name.substring(0, 60).trim() : name, text(o, "countrycode"), url, clicks instanceof Number ? ((Number) clicks).intValue() : 0));
        }
        return out;
    }
    private static String text(Object o, String field) { Object v = Json.path(o, field); return v instanceof String ? ((String) v).trim() : ""; }

    /**
     * Best first, weighing how close the name is, whether it is Spanish or
     * British, and how many people listen. A little-known foreign station with
     * exactly the name asked for must not beat the one everybody here means;
     * a famous one should.
     */
    private static final double[] DISTANCE = {0, 1.6, 2.2, 4};
    public static List<Station> rank(List<Station> found, String asked, boolean spainFirst) {
        List<Station> out = new ArrayList<>();
        for (Station s : found) if (out.stream().noneMatch(x -> x.url.equals(s.url))) out.add(s);
        out.sort(java.util.Comparator.comparingDouble(s -> DISTANCE[closeness(s.name, asked)] - reach(s.name, asked) - home(s, spainFirst) - .6 * Math.log10(1 + Math.max(0, s.popularity))));
        return out;
    }
    /**
     * The whole country's version rather than one town's ("Heart UK", "Kiss FM
     * España"), or failing that the capital's. A number or a plus nobody asked for
     * means a different programme: Radio 5 is not Radio Nacional, nor COPE+ COPE.
     */
    private static double reach(String name, String asked) {
        String n = key(name), a = key(asked), rest = n.startsWith(a) ? n.substring(a.length()) : "";
        double other = !digits(name).equals(digits(asked)) || name.contains("+") && !asked.contains("+") ? .9 : 0;
        return (rest.matches("(fm|radio)?(uk|espana|spain|nacional|national)") ? 1.9 : rest.matches("(madrid|london).*") ? .6 : 0) - other;
    }
    private static List<Station> once(List<Station> all) {
        List<Station> once = new ArrayList<>();
        for (Station s : all) if (once.size() < 20 && once.stream().noneMatch(s::same)) once.add(s);
        return once;
    }
    /** The directory's own spelling varies ("cadena ser"); a well-known station keeps the name on its button. */
    private static String tidy(String found, String asked) {
        for (String[][] list : new String[][][]{SPAIN, UK}) for (String[] s : list) if (key(s[0]).equals(key(found)) || key(s[0]).equals(key(asked)) && closeness(found, asked) <= 2) return s[0];
        return found;
    }
    /** Something is only started unasked when every word asked for is in its name. */
    static Station best(List<Station> ranked, String asked) { for (Station s : ranked) if (closeness(s.name, asked) <= 2) return s; return null; }
    private static double home(Station s, boolean spainFirst) {
        String c = !s.country.isEmpty() ? s.country : key(s.name).endsWith("uk") ? "GB" : key(s.name).endsWith("espana") ? "ES" : "";
        return c.equals(spainFirst ? "ES" : "GB") ? 2.4 : c.equals("ES") || c.equals("GB") ? 2.2 : 0;
    }
    private static int closeness(String name, String asked) {
        String n = key(name), a = key(asked);
        if (n.equals(a)) return 0;
        // "Classic FM UK", "Los 40 España": the name asked for, then something short.
        if (n.startsWith(a) && !(Character.isDigit(a.charAt(a.length() - 1)) && Character.isDigit(n.charAt(a.length())))) return 1;
        Set<String> words = new HashSet<>(Arrays.asList(words(name)));
        for (String w : words(asked)) if (!words.contains(w)) return 3;
        return 2;
    }
    private static String digits(String s) { return s.replaceAll("\\D", ""); }
    private static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT); }
    private static String[] words(String s) { return plain(s).replaceAll("(?<=\\p{L})(?=\\d)", " ").replaceAll("[^\\p{L}\\d]+", " ").trim().split(" "); }
    static String key(String s) { return plain(s).replaceAll("[^\\p{L}\\d]+", ""); }

    // ------------------------------------------------------------ saved stations

    String encode() {
        StringBuilder b = new StringBuilder("v1");
        for (Station s : recent) b.append('\n').append(Codec.join(s.id, s.name, s.country, s.url));
        return b.toString();
    }
    private static List<Station> decode(String saved) {
        List<Station> out = new ArrayList<>();
        String[] lines = saved == null ? new String[0] : saved.split("\n");
        for (int i = 1; i < lines.length && lines[0].equals("v1") && out.size() < RECENT; i++) {
            List<String> f = Codec.fields(lines[i]);
            if (f.size() >= 4 && !f.get(1).isEmpty() && f.get(3).matches("https?://\\S+")) out.add(new Station(f.get(0), f.get(1), f.get(2), f.get(3), 0));
        }
        return out;
    }
}
