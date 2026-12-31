package org.echoreborn.display.core.assistant;

import org.echoreborn.display.core.util.Json;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Google's catalogue of ready-made Gemini voices: men from Britain and from
 * Spain, the most suitable first. The general voices, such as Charon, are
 * American underneath and drift towards American and Latin American accents.
 */
public final class VoiceLibrary {
    private VoiceLibrary() {}

    public static final String LIST = "https://generativelanguage.googleapis.com/v1beta/voices?type=prebuilt&gender=male&page_size=1000&language_code=";
    /** Used until the catalogue has been read, and by models that cannot use it. */
    public static final String GENERAL = "Charon";

    public static String locale(boolean spanish) { return spanish ? "es-ES" : "en-GB"; }

    public static final class Voice {
        public final String id, name, about;
        final int score;
        Voice(String id, String name, String about, int score) { this.id = id; this.name = name; this.about = about; this.score = score; }
    }

    private static final String[] NOT_BRITISH = {"scot", "irish", "welsh", "cockney", "estuary", "northern", "yorkshire", "geordie", "scouse", "liverpool", "manc", "brummie", "birmingham", "west country", "australia", "american", "indian"};
    private static final String[] NOT_CASTILIAN = {"mexic", "latin", "argentin", "colombia", "chile", "peru", "venezuel", "cuba", "caribbean", "american", "andalus", "canar"};
    private static final String[] SMART = {"received pronunciation", "posh", "refined", "aristocrat", "upper class", "polished", "sophisticated", "elegant", "distinguished", "cultured", "articulate", "eloquent"};
    private static final String[] ROUGH = {"gruff", "gritty", "rough", "rasp", "gravel", "streetwise", "villain", "monster", "elderly", "old man", "child", "teen", "boy", "whisper", "shout", "cartoon"};
    private static final String[] EASY = {"conversation", "assistant", "warm", "friendly", "natural", "clear", "professional", "calm"};

    private static int hits(String text, String[] words) { int n = 0; for (String w : words) if (text.contains(w)) n++; return n; }
    private static String field(Map<String, Object> v, String name) { String s = Json.str(v.get(name)); return s == null ? "" : s.trim(); }

    /** Suitable voices, best first, always in the same order for the same catalogue. Empty when the answer has none. */
    public static List<Voice> parse(String json, boolean spanish) {
        List<Voice> found = new ArrayList<>();
        Map<String, Object> root;
        try { root = Json.obj(Json.parse(json)); } catch (RuntimeException e) { return found; }
        List<Object> all = root == null ? null : Json.arr(root.get("voices"));
        if (all == null) return found;
        String region = spanish ? "ES" : "GB";
        for (Object o : all) {
            Map<String, Object> v = Json.obj(o);
            if (v == null) continue;
            String id = field(v, "id"), where = field(v, "region_code"), gender = field(v, "gender");
            if (!id.matches("[\\w .\\-]{1,80}") || !locale(spanish).equalsIgnoreCase(field(v, "language_code"))) continue;
            if (!where.isEmpty() && !where.equalsIgnoreCase(region) || !gender.isEmpty() && !gender.equalsIgnoreCase("male")) continue;
            String accent = plain(field(v, "accent")), about = plain(field(v, "description") + " " + field(v, "persona") + " " + field(v, "context"));
            if (hits(accent, spanish ? NOT_CASTILIAN : NOT_BRITISH) > 0 || !spanish && about.contains("cockney")) continue;
            int score = 2 * hits(about, EASY) - 6 * hits(about, ROUGH);
            if (spanish) score += 5 * hits(accent, new String[]{"castil", "peninsular"});
            else score += 5 * hits(accent + " " + about, SMART);
            String name = field(v, "display_name"), says = field(v, "description");
            found.add(new Voice(id, name.isEmpty() ? id : name, says.length() > 90 ? says.substring(0, 89) + "…" : says, score));
        }
        found.sort((a, b) -> a.score != b.score ? Integer.compare(b.score, a.score) : a.id.compareTo(b.id));
        return found.size() > 12 ? new ArrayList<>(found.subList(0, 12)) : found;
    }

    private static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT); }
}
