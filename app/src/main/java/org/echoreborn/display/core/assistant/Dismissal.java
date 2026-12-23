package org.echoreborn.display.core.assistant;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Recognises an utterance that is nothing but a goodbye, in English or Spanish.
 * Every word has to belong to one, so "thanks Pepe, play Toxic", "stop the music"
 * and "cancel the timer" are never treated as a dismissal.
 */
public final class Dismissal {
    private Dismissal() {}

    /** Spellings speech recognition commonly returns for "Pepe". */
    private static final String NAME = "pepe|pepes|peppe|pepey|pepeh|pepa|peppa|pepi|peppy|peppi|pepper|papay|pep";
    /** Words that may surround a goodbye without changing its meaning. */
    private static final String FILLER = "ok|okay|vale|great|perfect|perfecto|genial|cool|lovely|brilliant|alright|all right|right"
            + "|well|bueno|pues|muy bien|bien|good|fine|oh|ah|um|eh|and|y|so|no|nope|just|please|por favor|then|now|for now|por ahora"
            + "|a ti|entonces|estupendo|fantastic|excellent|excelente|de acuerdo|im|i m|we re|for today|por hoy";
    /** A goodbye whenever it is said. */
    private static final String CLOSER = "thank you so much|thank you very much|thanks very much|thanks a lot|many thanks|thank you|thanks|cheers"
            + "|muchas gracias|muchisimas gracias|mil gracias|gracias"
            + "|bye bye|bye|goodbye|good bye|see you later|see you soon|see you|see ya"
            + "|adios|hasta luego|hasta pronto|hasta manana|chao|ciao"
            + "|that s all|thats all|that is all|that s it|thats it|that is it|that ll be all|that will be all|all done|done"
            + "|eso es todo|es todo|eso es|nada mas|ya esta|listo"
            + "|nothing else|nothing|nada"
            + "|stop listening|stop talking|deja de escuchar|deja de hablar"
            + "|never mind|nevermind|forget it|forget about it|don t worry|dont worry|no importa|da igual|dejalo|olvidalo|no te preocupes"
            + "|go away|be quiet|shut up|callate|silencio|vete|dismiss|cierra|close";
    /** Only a goodbye once Pepe has answered; before that they may refer to music or a timer. */
    private static final String AFTER_REPLY = "stop|stop it|cancel|cancela|para|basta|enough|calla|ya|good night|buenas noches";

    private static final Pattern NAMED = Pattern.compile(
            "(?:(?:thanks|thank you|gracias|muchas gracias|bye|goodbye|see you|see you later|that s all|thats all|that is all|all done"
            + "|no thanks|no thank you|no gracias|adios|hasta luego|hasta pronto|ya esta|eso es todo|listo|deja de escuchar|stop listening) (?:pepe))"
            + "|(?:pepe (?:gracias|thank you|thanks|stop listening|deja de escuchar))|stop listening|deja de escuchar");
    private static final Pattern ALWAYS = whole(CLOSER), LATER = whole(CLOSER + "|" + AFTER_REPLY);
    private static final Pattern ONLY_FILLER = Pattern.compile("(?:(?:" + FILLER + "|" + NAME + ") )+");
    private static final Pattern YES = Pattern.compile("(?:^| )(?:ok|okay|vale|great|perfect|perfecto|genial|good|bien|muy bien|please|por favor|alright|all right|de acuerdo|right|fine) ");

    private static final Pattern NO = Pattern.compile("(?:^| )(?:no|nope|nothing|nada) ");

    private static Pattern whole(String closers) {
        String any = "(?:(?:" + FILLER + "|" + NAME + ") )*";
        return Pattern.compile(any + "(?:(?:" + closers + ") " + any + ")+");
    }

    static String normalise(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** An explicit, named goodbye: safe to act on the moment it is heard. */
    public static boolean named(String text) {
        return text != null && NAMED.matcher(normalise(text)).matches();
    }

    /**
     * A whole-utterance goodbye. Callers should wait for a short pause, because
     * "thanks" may be the start of "thanks, and set a timer".
     *
     * @param afterReply Pepe has already answered in this conversation
     * @param asked      that answer ended in a question, so "ok" or "vale" means yes
     */
    public static boolean matches(String text, boolean afterReply, boolean asked) {
        if (text == null || text.length() > 80) return false;
        String words = normalise(text) + " ";
        if (words.trim().isEmpty()) return false;
        if (!afterReply) return ALWAYS.matcher(words).matches();
        if (LATER.matcher(words).matches()) return !(asked && YES.matcher(words).find() && !NO.matcher(words).find());
        // "Okay, great" after an answer needs no reply. A bare "Pepe" is someone calling again.
        return !asked ? ONLY_FILLER.matcher(words).matches() && !words.trim().matches("(?:" + NAME + "| )+")
                : words.trim().matches("no|nope|no no");
    }
}
