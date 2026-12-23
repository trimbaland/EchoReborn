package org.echoreborn.display.core.recipe;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds cooking times written in a recipe step, so that they can become timers
 * with one tap. For a range the shorter time is used, since food can always be
 * given longer.
 */
public final class StepTimes {
    private StepTimes() {}
    private static final String N = "(\\d{1,3}(?:[.,]\\d)?|half an?|an?|one|two|three|four|five|ten|fifteen|twenty|thirty|media|un|una|dos|tres|cuatro|cinco|diez|quince|veinte|treinta)", HALF = "(\\s*½|\\s+and a half|\\s+y media|\\s+y medio)?";
    private static final Pattern TIME = Pattern.compile("(?<![\\p{L}\\d.,/])" + N + HALF
            + "(?:\\s*(?:-|–|—|to|a|or|o|ó)\\s*\\d{1,3})?(?:\\s*more|\\s*further|\\s*unos)?\\s*(hours?|hrs?|horas?|h|minutes?|minutos?|mins?|min|m|seconds?|segundos?|secs?|segs?|s)\\b" + HALF
            + "(?:\\s*(?:,|and|y)?\\s*(\\d{1,2})\\s*(minutes?|minutos?|mins?|min|m)\\b)?", Pattern.CASE_INSENSITIVE);

    /** At most three different times, in seconds, in the order they are written. */
    public static List<Integer> find(String step) {
        List<Integer> out = new ArrayList<>();
        Matcher m = TIME.matcher(step);
        while (m.find() && out.size() < 3) {
            String unit = m.group(3).toLowerCase(Locale.ROOT);
            // A bare letter needs a figure straight before it ("20m", "1 h"), or "a s…" would match ordinary words.
            if (unit.length() == 1 && !Character.isDigit(m.group(1).charAt(0))) continue;
            double n = number(m.group(1).toLowerCase(Locale.ROOT)) + (m.group(2) != null || m.group(4) != null ? .5 : 0);
            double seconds = n * (unit.startsWith("h") ? 3600 : unit.startsWith("s") ? 1 : 60);
            if (m.group(5) != null && unit.startsWith("h")) seconds += Integer.parseInt(m.group(5)) * 60;
            int s = (int) Math.round(seconds);
            // Under half a minute nobody reaches for a timer; over twelve hours it is marinating, not cooking.
            if (s < 30 || s > 12 * 3600 || out.contains(s)) continue;
            out.add(s);
        }
        return out;
    }
    private static double number(String w) {
        if (Character.isDigit(w.charAt(0))) return Double.parseDouble(w.replace(',', '.'));
        switch (w) {
            case "half a": case "half an": case "media": return .5;
            case "two": case "dos": return 2;
            case "three": case "tres": return 3;
            case "four": case "cuatro": return 4;
            case "five": case "cinco": return 5;
            case "ten": case "diez": return 10;
            case "fifteen": case "quince": return 15;
            case "twenty": case "veinte": return 20;
            case "thirty": case "treinta": return 30;
            default: return 1;
        }
    }
    /** "20 min", "1 h 15 min". */
    public static String label(int seconds) {
        int h = seconds / 3600, m = seconds % 3600 / 60, s = seconds % 60;
        if (h > 0) return h + " h" + (m > 0 ? " " + m + " min" : "");
        return m > 0 ? m + (s > 0 ? ":" + (s < 10 ? "0" : "") + s : "") + " min" : s + " s";
    }
}
