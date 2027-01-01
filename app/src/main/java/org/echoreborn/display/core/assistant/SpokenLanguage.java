package org.echoreborn.display.core.assistant;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Tells English from Spanish in a transcribed sentence, or says it cannot.
 * The words that ask for something count most, so "play Vivir mi vida de Marc
 * Anthony" is English and "pon Shape of You" is Spanish.
 */
public final class SpokenLanguage {
    private SpokenLanguage() {}

    private static Set<String> words(String s) { return new HashSet<>(Arrays.asList(s.split(" "))); }

    private static final Set<String> EN_ASKS = words("what whats when where who how why which is are can could would will do does did play set turn put add tell show give remind start switch make find open pause skip resume cancel please thanks thank hello hi good");
    private static final Set<String> ES_ASKS = words("que cual cuales cuando donde quien como cuanto cuanta cuantos cuantas pon ponme ponga poner sube baja apaga enciende anade agrega dime dame muestra ensena recuerdame quita para cancela busca abre hay puedes puede quiero necesito gracias hola buenos buenas tengo esta estan hace haz vale");
    private static final Set<String> EN = words("the an of to in on for and my your you it its this that with at from i im me we minutes minute hour hours timer weather today tomorrow light lights list music song some up down off not have has be was there about need want like rain time");
    private static final Set<String> ES = words("el la los las un una unos unas de del al en y por con mi tu su es son lo se te le minutos minuto hora horas temporizador tiempo hoy manana luz luces lista musica cancion mas no muy si pero lluvia llover va voy soy eres estoy porque tambien compra cocina");

    /** "es", "en", or "" when the words do not say. */
    public static String of(String text) {
        int[] n = count(text);
        return n[0] - n[1] >= 2 ? "en" : n[1] - n[0] >= 2 ? "es" : "";
    }
    /** A whole sentence in that language, not just a song's title in a sentence of the other. */
    public static boolean plainly(String text, boolean spanish) {
        if (text == null || text.trim().split("\\s+").length < 5) return false;
        int[] n = count(text); int its = n[spanish ? 1 : 0], others = n[spanish ? 0 : 1];
        return others <= 1 && its - others >= 4;
    }
    private static int[] count(String text) {
        if (text == null) return new int[2];
        int en = 0, es = 0, asks = 0;
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.indexOf('¿') >= 0 || lower.indexOf('¡') >= 0) es += 3;
        if (lower.indexOf('ñ') >= 0) es += 1;
        // "Hola Pepe, what's the time?" is English: the greeting only wakes him.
        String said = Dismissal.normalise(text), asked = said.replaceFirst("^(?:(?:oye|hey|hola|hi|hello|ok) )+(?:pepe|peppe|pepey|pepeh|peppy|pepper|pepa|peppa) ", "");
        for (String w : asked.split(" ")) {
            // Only the first request word decides heavily; later ones may belong to a song's title.
            if (EN_ASKS.contains(w)) en += asks++ == 0 ? 4 : 1;
            else if (ES_ASKS.contains(w)) es += asks++ == 0 ? 4 : 1;
            else if (EN.contains(w)) en++;
            else if (ES.contains(w)) es++;
        }
        return new int[]{en, es};
    }
}
