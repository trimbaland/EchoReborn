package org.echoreborn.display.core.local;

import org.echoreborn.display.core.util.Json;
import org.echoreborn.display.core.weather.LocalInfo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Shops and other places near home, their usual opening hours, and how long the
 * walk is. From OpenStreetMap's public servers: free, no key, no account. They
 * allow one request a second and no more than occasional use, so this only runs
 * when somebody asks. Volunteers write the map, so hours can be missing or old.
 */
public final class Nearby {
    public interface Fetch { Object get(String url) throws IOException; }
    public interface Pause { void ms(long ms) throws InterruptedException; }

    static final int MOST = 5;
    private static final int MAX_BYTES = 256 * 1024;
    /** About seven kilometres each way. */
    private static final double AROUND = 0.063;
    /** No new request is begun after this, so Pepe is never left waiting for a slow server. */
    private static final long ENOUGH_MS = 8_000;
    private static final long GAP_MS = 1100;

    private final Fetch fetch;
    private final Pause pause;
    private long lastSearch;
    private String homeKey = "";
    private double[] home;

    public Nearby() { this(Nearby::download, Thread::sleep); }
    public Nearby(Fetch fetch, Pause pause) { this.fetch = fetch; this.pause = pause; }

    private static final class Place {
        String name, kind, address, hours; double lat, lon; long metres; long walkMetres = -1, walkMinutes = -1;
    }

    /** Where a postcode or street is, or null. Blocks on the network. */
    public synchronized double[] locate(String street, String town, double[] townAt) throws IOException {
        String key = street + "\n" + town;
        if (key.equals(homeKey)) return home;
        for (Place p : search(street + ", " + town, townAt, false)) {
            // The same street name in another town is worse than not knowing.
            if (metres(townAt, p) > 30_000) continue;
            home = new double[]{p.lat, p.lon}; homeKey = key;
            return home;
        }
        return null;
    }

    /**
     * Blocks on the network.
     * @param what a name ("Tesco") or a kind of place in English ("pharmacy")
     * @param elsewhere another town to look in, or empty for around home
     * @param street postcode or street the walk starts from; empty for the middle of town
     */
    public synchronized Map<String, Object> find(String what, String elsewhere, String street, String town, double[] townAt, ZoneId zone, long now) {
        String wanted = LocalInfo.cleanTown(what);
        String other = LocalInfo.cleanTown(elsewhere);
        if (other.equalsIgnoreCase(town.split(",")[0].trim())) other = "";
        if (wanted.length() < 2) return error("Say which place, or what kind of place.");
        long began = System.nanoTime();
        double[] from = townAt; boolean exact = false;
        List<Place> found;
        try {
            if (!street.isEmpty()) {
                double[] at = locate(street, town, townAt);
                if (at != null) { from = at; exact = true; }
            }
            found = other.isEmpty() ? search(wanted, from, true) : search(wanted + ", " + other, from, false);
            if (found.isEmpty() && other.isEmpty() && !late(began)) found = search(wanted + ", " + town, from, false);
        } catch (IOException | RuntimeException e) {
            return error("The map service can't be reached right now. Do not guess; try search_web instead.");
        }
        if (found.isEmpty()) return error("Not on the map in or near " + (other.isEmpty() ? town : other) + ". Do not guess; try search_web instead.");
        final double[] start = from;
        for (Place p : found) p.metres = metres(start, p);
        found.sort((a, b) -> Long.compare(a.metres, b.metres));
        found = once(found);
        if (found.size() > MOST) found = new ArrayList<>(found.subList(0, MOST));
        if (!late(began)) walk(from, found.subList(0, Math.min(3, found.size()))); // more takes the server much longer

        List<Object> places = new ArrayList<>();
        for (Place p : found) {
            Map<String, Object> o = Json.o("name", p.name, "kind", p.kind, "address", p.address);
            o.put("usual_opening_hours", p.hours.isEmpty() ? "not known" : p.hours);
            if (p.metres > 15_000) o.put("kilometres_away", Math.round(p.metres / 1000.0)); // nobody is walking there
            else if (p.walkMinutes >= 0) { o.put("walk_minutes", p.walkMinutes); o.put("walk_metres", p.walkMetres); }
            else { // Streets are seldom straight: a third further, at an ordinary pace.
                o.put("rough_walk_minutes", Math.max(1, Math.round(p.metres * 1.33 / 75)));
            }
            places.add(o);
        }
        return Json.o("ok", true, "places", places,
                "walk_starts_from", exact ? "home" : "the middle of " + town + (street.isEmpty() ? ", because no street or postcode is saved" : ", because the saved street or postcode was not found"),
                "local_time_now", Instant.ofEpochMilli(now).atZone(zone).format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy HH:mm", Locale.UK)),
                "source", "OpenStreetMap, written by volunteers",
                "note", "Nearest first. Hours are in OpenStreetMap form (Mo-Su are days, PH is public holidays) and are the usual ones: they can be out of date and may differ on or around public holidays. Where not known, use search_web. rough_walk_minutes is only an estimate: say roughly.");
    }

    /** The map often has a shop twice, as a point and as a building. Keeps the one that has its hours. */
    private static List<Place> once(List<Place> nearestFirst) {
        List<Place> out = new ArrayList<>();
        for (Place p : nearestFirst) {
            Place twin = null;
            for (Place o : out) if (o.name.equalsIgnoreCase(p.name) && o.kind.equals(p.kind) && metres(new double[]{o.lat, o.lon}, p) < 300) { twin = o; break; }
            if (twin == null) out.add(p);
            else if (twin.hours.isEmpty()) twin.hours = p.hours;
        }
        return out;
    }

    private static boolean late(long began) { return (System.nanoTime() - began) / 1_000_000 > ENOUGH_MS; }

    private List<Place> search(String q, double[] near, boolean onlyNear) throws IOException {
        long wait = lastSearch + GAP_MS - System.nanoTime() / 1_000_000;
        if (lastSearch != 0 && wait > 0) try { pause.ms(wait); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Stopped"); }
        double wide = AROUND / Math.max(0.2, Math.cos(Math.toRadians(near[0])));
        String box = String.format(Locale.ROOT, "%.4f,%.4f,%.4f,%.4f", near[1] - wide, near[0] + AROUND, near[1] + wide, near[0] - AROUND);
        Object answer;
        try {
            answer = fetch.get("https://nominatim.openstreetmap.org/search?format=jsonv2&extratags=1&limit=" + (onlyNear ? 20 : 5)
                    + "&accept-language=en&viewbox=" + box + (onlyNear ? "&bounded=1" : "") + "&q=" + URLEncoder.encode(q, "UTF-8"));
        } finally { lastSearch = System.nanoTime() / 1_000_000; }
        List<Place> out = new ArrayList<>();
        List<Object> all = Json.arr(answer);
        if (all != null) for (Object o : all) {
            Place p = new Place();
            try { p.lat = Double.parseDouble(String.valueOf(Json.path(o, "lat"))); p.lon = Double.parseDouble(String.valueOf(Json.path(o, "lon"))); }
            catch (NumberFormatException e) { continue; }
            if (!(Math.abs(p.lat) <= 90 && Math.abs(p.lon) <= 180)) continue;
            p.kind = text(Json.path(o, "type"), 40).replace('_', ' ');
            if (p.kind.equals("recycling")) continue; // bottle banks carry the name of the shop they stand at
            String full = text(Json.path(o, "display_name"), 200);
            p.name = text(Json.path(o, "name"), 80);
            if (p.name.isEmpty()) p.name = p.kind;
            p.address = shortAddress(full, p.name);
            p.hours = text(Json.path(o, "extratags", "opening_hours"), 200);
            out.add(p);
        }
        return out;
    }

    /** The first parts say where in town it is; county, postcode and country are of no use aloud. */
    private static String shortAddress(String full, String name) {
        StringBuilder b = new StringBuilder(); int n = 0;
        for (String part : full.split(",")) {
            String s = part.trim();
            if (s.isEmpty() || s.equals(name)) continue;
            b.append(b.length() == 0 ? "" : ", ").append(s);
            if (++n == 3) break;
        }
        return b.toString();
    }

    /** One request for all of them. Without an answer the straight-line distance is given instead. */
    private void walk(double[] from, List<Place> places) {
        StringBuilder u = new StringBuilder("https://routing.openstreetmap.de/routed-foot/table/v1/foot/").append(point(from[0], from[1]));
        for (Place p : places) u.append(';').append(point(p.lat, p.lon));
        try {
            Object answer = fetch.get(u.append("?sources=0&annotations=duration,distance").toString());
            List<Object> seconds = Json.arr(first(Json.path(answer, "durations"))), metres = Json.arr(first(Json.path(answer, "distances")));
            for (int i = 0; seconds != null && metres != null && i < places.size(); i++) {
                Object s = seconds.get(i + 1), m = metres.get(i + 1);
                if (!(s instanceof Number) || !(m instanceof Number)) continue;
                places.get(i).walkMinutes = Math.max(1, Math.round(((Number) s).doubleValue() / 60));
                places.get(i).walkMetres = Math.round(((Number) m).doubleValue());
            }
        } catch (IOException | RuntimeException unavailable) { /* the places are still worth having */ }
    }
    private static Object first(Object list) { List<Object> a = Json.arr(list); return a == null || a.isEmpty() ? null : a.get(0); }
    private static String point(double lat, double lon) { return String.format(Locale.ROOT, "%.5f,%.5f", lon, lat); }
    private static long metres(double[] a, Place b) {
        double y = Math.toRadians(b.lat - a[0]), x = Math.toRadians(b.lon - a[1]) * Math.cos(Math.toRadians((a[0] + b.lat) / 2));
        return Math.round(Math.sqrt(x * x + y * y) * 6_371_000);
    }
    private static String text(Object v, int most) {
        String s = v instanceof String ? ((String) v).replaceAll("[\\s\\p{Cntrl}]+", " ").trim() : "";
        return s.length() > most ? s.substring(0, most) : s;
    }
    private static Map<String, Object> error(String text) { return Json.o("ok", false, "error", text); }

    private static Object download(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(3500); c.setReadTimeout(url.contains("/table/") ? 4000 : 5000);
        c.setRequestProperty("Accept", "application/json");
        // Both services ask for a name of the app's own.
        c.setRequestProperty("User-Agent", "EchoReborn/1.0 (kitchen display)");
        try {
            if (c.getResponseCode() != 200) throw new IOException("Provider unavailable");
            return Json.parse(new String(read(c.getInputStream(), MAX_BYTES, 8), StandardCharsets.UTF_8));
        } finally { c.disconnect(); }
    }
    static byte[] read(InputStream stream, int most, int seconds) throws IOException {
        try (InputStream in = stream) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n; long started = System.nanoTime();
            while ((n = in.read(buf)) != -1) {
                if (out.size() + n > most || System.nanoTime() - started > seconds * 1_000_000_000L) throw new IOException("Response exceeded limits");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
