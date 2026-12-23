package org.echoreborn.display.core.voice;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rule-based, offline parser for basic household commands in British English
 * and Castilian Spanish. It is the local fast path that a future speech
 * recogniser will feed; open-ended questions go to the external assistant.
 *
 * Input is expected to be a transcript (no punctuation guarantees).
 */
public final class CommandParser {

    private CommandParser() {}

    // ---------------------------------------------------------------- numbers

    private static final Map<String, Integer> NUM = new HashMap<>();
    private static final Map<String, Integer> TENS = new HashMap<>();

    static {
        String[] en = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
                "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"};
        for (int i = 0; i < en.length; i++) NUM.put(en[i], i);
        String[] es = {"cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez",
                "once", "doce", "trece", "catorce", "quince", "dieciseis", "diecisiete", "dieciocho", "diecinueve", "veinte",
                "veintiuno", "veintidos", "veintitres", "veinticuatro", "veinticinco", "veintiseis", "veintisiete",
                "veintiocho", "veintinueve"};
        for (int i = 0; i < es.length; i++) NUM.put(es[i], i);
        NUM.put("un", 1); NUM.put("una", 1); NUM.put("a", 1); NUM.put("an", 1);
        NUM.put("veintiun", 21);
        String[] enT = {"twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};
        String[] esT = {"veinte", "treinta", "cuarenta", "cincuenta", "sesenta", "setenta", "ochenta", "noventa"};
        for (int i = 0; i < enT.length; i++) { TENS.put(enT[i], 20 + i * 10); TENS.put(esT[i], 20 + i * 10); }
    }

    private static final Set<String> ES_HINTS = new HashSet<>(Arrays.asList(
            "pon", "ponme", "poner", "temporizador", "alarma", "minutos", "minuto", "segundos", "hora", "horas",
            "cuanto", "queda", "falta", "cancela", "cancelar", "quita", "borra", "anade", "anadir", "agrega",
            "apunta", "lista", "compra", "para", "de", "del", "la", "el", "y", "pausa", "reanuda", "sigue"));

    // ---------------------------------------------------------------- public

    public static Command parse(String input) {
        String raw = input == null ? "" : input.trim();
        String n = normalise(raw);
        Command.Lang lang = detect(n);
        if (n.isEmpty()) return Command.unknown(lang);

        Command c;
        if ((c = addItems(raw, n, lang)) != null) return c;
        if ((c = remaining(n, lang)) != null) return c;
        if ((c = cancel(n, lang)) != null) return c;
        if ((c = pauseResume(n, lang)) != null) return c;
        if ((c = setTimer(n, lang)) != null) return c;
        if ((c = musicControl(n)) != null) return c;
        if ((c = playSong(raw, n)) != null) return c;
        return Command.unknown(lang);
    }

    /** Lowercase, strip accents and punctuation, collapse spaces, spell out hyphenated numbers. */
    static String normalise(String s) {
        String t = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('-', ' ')
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return t;
    }

    static Command.Lang detect(String n) {
        int es = 0, en = 0;
        for (String w : n.split(" ")) {
            if (ES_HINTS.contains(w)) es++;
            if (w.equals("timer") || w.equals("minutes") || w.equals("minute") || w.equals("the")
                    || w.equals("add") || w.equals("set") || w.equals("how") || w.equals("left")
                    || w.equals("cancel") || w.equals("list") || w.equals("for") || w.equals("hour")
                    || w.equals("seconds") || w.equals("shopping") || w.equals("on") || w.equals("to")) en++;
        }
        return es > en ? Command.Lang.ES : Command.Lang.EN;
    }

    // ---------------------------------------------------------------- durations

    private static final Pattern UNIT = Pattern.compile(
            "\\b(hours?|hrs?|horas?|minutes?|mins?|minutos?|seconds?|secs?|segundos?)\\b");

    /**
     * Parses durations such as "12 minutes", "an hour and a half", "1 hour 30",
     * "diez minutos", "una hora y media", "media hora", "half an hour".
     * Returns -1 if none found.
     */
    static long parseDuration(String n) {
        return Math.min(duration(n), org.echoreborn.display.core.timers.TimerBook.MAX_DURATION_MS);
    }
    /** However many digits were heard. */
    private static long number(String digits) { return digits.length() > 9 ? 1_000_000_000L : Long.parseLong(digits); }
    private static long duration(String n) {
        String p = (" " + n + " ")
             .replace(" half an hour ", " 30 minutes ")
             .replace(" half hour ", " 30 minutes ")
             .replace(" media hora ", " 30 minutos ")
             .replace(" un cuarto de hora ", " 15 minutos ")
             .replace(" a quarter of an hour ", " 15 minutes ")
             .replace(" quarter of an hour ", " 15 minutes ");
        String t = " " + wordsToDigits(p.trim()) + " ";
        long total = 0;
        boolean found = false;
        Matcher m = Pattern.compile("(\\d+)\\s*(hours?|hrs?|horas?|minutes?|mins?|minutos?|seconds?|secs?|segundos?)"
                + "(\\s+(and a half|y media))?").matcher(t);
        long lastUnit = 0;
        int lastEnd = -1;
        while (m.find()) {
            long v = number(m.group(1));
            long unit = unitMs(m.group(2));
            total += v * unit;
            if (m.group(3) != null) total += unit / 2;
            lastUnit = unit;
            lastEnd = m.end();
            found = true;
        }
        if (found) {
            // "1 hour 30" -> trailing bare number after hours means minutes.
            String tail = t.substring(lastEnd);
            Matcher bare = Pattern.compile("^\\s*(and |y )?(\\d+)\\s*$").matcher(tail);
            if (lastUnit == 3_600_000L && bare.find()) total += number(bare.group(2)) * 60_000L;
            Matcher half = Pattern.compile("^\\s*(and a half|y media)\\b").matcher(tail);
            if (half.find()) total += lastUnit / 2;
        }
        return found && total > 0 ? total : -1;
    }

    private static long unitMs(String u) {
        if (u.startsWith("h")) return 3_600_000L;
        if (u.startsWith("m")) return 60_000L;
        return 1_000L;
    }

    /** "twenty five" -> "25", "treinta y cinco" -> "35", "a" before a unit -> "1". */
    static String wordsToDigits(String n) {
        String[] w = n.split(" ");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < w.length; i++) {
            String word = w[i];
            Integer tens = TENS.get(word);
            if (tens != null) {
                int value = tens;
                if (i + 2 < w.length && w[i + 1].equals("y") && NUM.containsKey(w[i + 2]) && NUM.get(w[i + 2]) < 10) {
                    value += NUM.get(w[i + 2]);
                    i += 2;
                } else if (i + 1 < w.length && NUM.containsKey(w[i + 1]) && NUM.get(w[i + 1]) > 0
                        && NUM.get(w[i + 1]) < 10 && !isArticle(w[i + 1])) {
                    value += NUM.get(w[i + 1]);
                    i += 1;
                }
                out.add(String.valueOf(value));
                continue;
            }
            Integer v = NUM.get(word);
            if (v != null) {
                // Articles only count as "1" directly before a unit ("an hour", "a minute").
                if (isArticle(word)) {
                    boolean beforeUnit = i + 1 < w.length && UNIT.matcher(w[i + 1]).matches();
                    out.add(beforeUnit ? "1" : word);
                } else {
                    out.add(String.valueOf(v));
                }
                continue;
            }
            out.add(word);
        }
        return String.join(" ", out);
    }

    private static boolean isArticle(String w) {
        return w.equals("a") || w.equals("an") || w.equals("un") || w.equals("una");
    }

    // ---------------------------------------------------------------- intents

    private static final String DUR_WORDS =
            "(\\d+|hours?|hrs?|horas?|minutes?|mins?|minutos?|seconds?|secs?|segundos?|and|y|a|an|half|media|un|una|cuarto|quarter|of)";

    private static Command setTimer(String n, Command.Lang lang) {
        boolean timerWord = n.matches(".*\\b(timer|temporizador|alarma|cuenta atras)\\b.*");
        long ms = parseDuration(n);
        if (ms <= 0) return null;
        boolean verb = n.matches("^(please |por favor )?(set|start|make|create|pon|ponme|poner|programa|inicia|empieza|activa)\\b.*")
                || n.matches("^\\S+ (timer|minutes?|hours?|temporizador)\\b.*");
        if (!timerWord && !verb) return null;
        return new Command(Command.Type.SET_TIMER, lang, timerName(n), ms, null);
    }

    /** Extracts a timer name using the common English and Spanish phrasings. */
    static String timerName(String n) {
        String d = wordsToDigits(n);
        Matcher m;
        // ES: "... para la pasta", "... para el horno de 10 minutos"
        m = Pattern.compile("\\bpara (el |la |los |las |mi |)(.+?)( de \\d.*| durante .*| en \\d.*|$)").matcher(d);
        if (m.find()) return cleanName(m.group(2));
        // ES: "temporizador del horno / de la pasta" (not "de 10 minutos")
        m = Pattern.compile("\\btemporizador (del |de la |de los |de las |de )(?!\\d)(.+?)( de \\d.*| para .*|$)").matcher(d);
        if (m.find()) return cleanName(m.group(2));
        // EN: "timer for the pasta" / "timer called pasta" / "timer named pasta"
        m = Pattern.compile("\\btimer (called|named|for the|for my|for) (?!\\d)(?!a \\d)(.+?)( for \\d.*| \\d.*|$)").matcher(d);
        if (m.find() && !isDurationOnly(m.group(2))) return cleanName(m.group(2));
        // EN: "... minutes for the pasta"
        m = Pattern.compile("\\b(hours?|minutes?|mins?|seconds?)( and a half)? for (the |my )?(.+)$").matcher(d);
        if (m.find()) return cleanName(m.group(4));
        // EN: "set a pasta timer", "set an oven timer", "12 minute pasta timer"
        m = Pattern.compile("^(?:please )?(?:set|start|make|create)?\\s*(?:a |an |the |my )?(?:\\d+ (?:hour|minute|second)s? )?(.+?) timer\\b").matcher(d);
        if (m.find() && !isDurationOnly(m.group(1))) return cleanName(m.group(1));
        return "";
    }

    private static boolean isDurationOnly(String s) {
        for (String w : s.trim().split(" ")) {
            if (!w.matches(DUR_WORDS)) return false;
        }
        return true;
    }

    private static String cleanName(String s) {
        String t = s.trim()
                .replaceAll("^(the|my|a|an|el|la|los|las|mi) ", "")
                .replaceAll(" (timer|temporizador|please|por favor)$", "")
                .trim();
        if (t.isEmpty() || isDurationOnly(t)) return "";
        if (t.split(" ").length > 3) return "";
        return t.substring(0, 1).toUpperCase(Locale.ROOT) + t.substring(1);
    }

    private static Command remaining(String n, Command.Lang lang) {
        Matcher m = Pattern.compile("\\b(how (long|much time)( is| s)? (left|remaining)|time left|how long until)"
                + "( on| for| in)?( the| my)?( (.+?))?( timer)?$").matcher(n);
        if (m.find()) {
            String name = m.group(8) == null ? "" : cleanName(m.group(8));
            return new Command(Command.Type.TIMER_REMAINING, Command.Lang.EN, name, 0, null);
        }
        m = Pattern.compile("\\bcuanto( tiempo)?( le)? (queda|falta)( al| a la| a los| a las| a| para el| para la| para| del| de la| de)?"
                + "( temporizador)?( del| de la| de)?( (.+?))?$").matcher(n);
        if (m.find()) {
            String name = m.group(8) == null ? "" : cleanName(m.group(8));
            return new Command(Command.Type.TIMER_REMAINING, Command.Lang.ES, name, 0, null);
        }
        return null;
    }

    private static Command cancel(String n, Command.Lang lang) {
        Matcher m = Pattern.compile("^(please )?(cancel|stop|delete|remove|clear)( the| my)?( (.+?))? timer( for( the)? (.+))?$").matcher(n);
        if (m.find()) {
            String name = m.group(8) != null ? m.group(8) : (m.group(5) != null ? m.group(5) : "");
            return new Command(Command.Type.CANCEL_TIMER, Command.Lang.EN, cleanName(name), 0, null);
        }
        m = Pattern.compile("^(please )?(cancel|stop|delete|remove) (the |my )?timer$").matcher(n);
        if (m.find()) return new Command(Command.Type.CANCEL_TIMER, Command.Lang.EN, "", 0, null);
        m = Pattern.compile("^(por favor )?(cancela|cancelar|quita|quitar|borra|borrar|para|parar|apaga|elimina)( el| la)? (temporizador|alarma)"
                + "( del| de la| de los| de las| de| para el| para la| para)?( (.+))?$").matcher(n);
        if (m.find()) {
            String name = m.group(7) == null ? "" : m.group(7);
            return new Command(Command.Type.CANCEL_TIMER, Command.Lang.ES, cleanName(name), 0, null);
        }
        return null;
    }

    private static Command pauseResume(String n, Command.Lang lang) {
        Matcher m = Pattern.compile("^(please )?(pause|resume|continue|restart)( the| my)?( (.+?))? timer$").matcher(n);
        if (m.find()) {
            Command.Type t = m.group(2).equals("pause") ? Command.Type.PAUSE_TIMER : Command.Type.RESUME_TIMER;
            return new Command(t, Command.Lang.EN, m.group(5) == null ? "" : cleanName(m.group(5)), 0, null);
        }
        m = Pattern.compile("^(pausa|reanuda|continua|sigue)( el| la)? (temporizador)( del| de la| de)?( (.+))?$").matcher(n);
        if (m.find()) {
            Command.Type t = m.group(1).equals("pausa") ? Command.Type.PAUSE_TIMER : Command.Type.RESUME_TIMER;
            return new Command(t, Command.Lang.ES, m.group(6) == null ? "" : cleanName(m.group(6)), 0, null);
        }
        return null;
    }

    /**
     * "add milk and eggs to the shopping list", "put bread on the list",
     * "añade leche a la lista de la compra", "apunta huevos en la lista".
     * Item text is taken from the original input so accents (plátanos) survive.
     */
    private static Command addItems(String raw, String n, Command.Lang lang) {
        Pattern en = Pattern.compile("^(please )?(add|put) (.+?) (to|on|onto) (the |my |our )?(shopping )?list( please)?$");
        Pattern es = Pattern.compile("^(por favor )?(anade|anadir|agrega|agregar|apunta|apuntar|pon|ponme|mete) (.+?) (a|en) (la |mi |nuestra )?lista( de la compra| de compras| de la compra por favor)?( por favor)?$");
        Matcher m = en.matcher(n);
        Command.Lang l = Command.Lang.EN;
        if (!m.find()) {
            m = es.matcher(n);
            l = Command.Lang.ES;
            if (!m.find()) return null;
        }
        String itemsNorm = m.group(3);
        String itemsRaw = recoverOriginal(raw, itemsNorm);
        List<String> items = new ArrayList<>();
        for (String part : itemsRaw.split("\\s*,\\s*|\\s+and\\s+|\\s+y\\s+|\\s+e\\s+")) {
            String p = part.trim().replaceAll("^(some|a|an|the|un|una|unos|unas|el|la|los|las)\\s+", "").trim();
            if (!p.isEmpty()) items.add(p);
        }
        if (items.isEmpty()) return null;
        return new Command(Command.Type.ADD_ITEMS, l, "", 0, items);
    }

    /** "pause the music", "next song", "para la música", "siguiente canción". */
    private static Command musicControl(String n) {
        String t = n.replaceAll("^(please |por favor )", "");
        if (t.matches("^(pause|stop)( the)?( music| song)?$")) return music(Command.MusicAction.PAUSE, Command.Lang.EN);
        if (t.matches("^(resume|continue)( the)? (music|song)$") || t.equals("play music")) return music(Command.MusicAction.PLAY, Command.Lang.EN);
        if (t.matches("^(next|skip)( the)?( song| track)?$")) return music(Command.MusicAction.NEXT, Command.Lang.EN);
        if (t.matches("^(previous|last|go back)( song| track)?$")) return music(Command.MusicAction.PREVIOUS, Command.Lang.EN);
        if (t.matches("^(pausa|para|parar|deten|quita)( la)? (musica|cancion)$") || t.equals("pausa")) return music(Command.MusicAction.PAUSE, Command.Lang.ES);
        if (t.matches("^(continua|sigue|reanuda)( la)? (musica|cancion)$")) return music(Command.MusicAction.PLAY, Command.Lang.ES);
        if (t.matches("^(siguiente|la siguiente|pasa)( cancion)?$") || t.equals("siguiente cancion")) return music(Command.MusicAction.NEXT, Command.Lang.ES);
        if (t.matches("^(anterior|la anterior)( cancion)?$")) return music(Command.MusicAction.PREVIOUS, Command.Lang.ES);
        return null;
    }

    private static Command music(Command.MusicAction a, Command.Lang lang) {
        return new Command(Command.Type.MUSIC_CONTROL, lang, "", "", a, 0, null);
    }

    /**
     * "play Mediterráneo by Serrat", "play Wonderwall", "pon Mediterráneo de Serrat",
     * "ponme la canción Despacito". Title and artist keep their original accents.
     */
    private static Command playSong(String raw, String n) {
        Matcher m = Pattern.compile("^(?:please )?play (?:the song |some )?(.+?)(?: by (.+?))?(?: on spotify)?$").matcher(n);
        Command.Lang lang = Command.Lang.EN;
        if (!m.find()) {
            m = Pattern.compile("^(?:por favor )?(?:pon|ponme|reproduce|toca) (?:la cancion |el tema |algo de )?(.+?)(?: de (.+?))?(?: en spotify)?$").matcher(n);
            lang = Command.Lang.ES;
            if (!m.find()) return null;
        }
        String titleNorm = m.group(1).trim();
        if (titleNorm.isEmpty() || titleNorm.matches("^(music|musica|something|algo|la radio|the radio)$")) return null;
        String artistNorm = m.group(2) == null ? "" : m.group(2).trim();
        String title = recoverOriginal(raw, titleNorm).replaceAll("[.!?¿¡\"“”«»]", "").trim();
        String artist = artistNorm.isEmpty() ? "" : recoverOriginal(raw, artistNorm).replaceAll("[.!?¿¡\"“”«»]", "").trim();
        return new Command(Command.Type.PLAY_SONG, lang, title, artist, null, 0, null);
    }

    /**
     * Finds the span of the original (accented, cased) text corresponding to a
     * normalised substring. Falls back to the normalised text.
     */
    private static String recoverOriginal(String raw, String normPart) {
        String[] rawWords = raw.trim().split("\\s+");
        String[] target = normPart.split(" ");
        for (int i = 0; i + target.length <= rawWords.length; i++) {
            boolean ok = true;
            for (int k = 0; k < target.length; k++) {
                if (!normalise(rawWords[i + k]).equals(target[k])) { ok = false; break; }
            }
            if (ok) {
                StringBuilder b = new StringBuilder();
                for (int k = 0; k < target.length; k++) {
                    if (k > 0) b.append(' ');
                    b.append(rawWords[i + k]);
                }
                return b.toString().replaceAll("[.!?¿¡]+$", "");
            }
        }
        return normPart;
    }
}
