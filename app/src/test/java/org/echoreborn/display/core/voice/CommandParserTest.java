package org.echoreborn.display.core.voice;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;

public class CommandParserTest {

    private static final long MIN = 60_000L;

    private static void timer(String in, String name, long ms, Command.Lang lang) {
        Command c = CommandParser.parse(in);
        assertEquals(in, Command.Type.SET_TIMER, c.type);
        assertEquals(in + " (name)", name, c.name);
        assertEquals(in + " (ms)", ms, c.durationMs);
        assertEquals(in + " (lang)", lang, c.lang);
    }

    @Test public void briefExamples() {
        timer("Set a pasta timer for 12 minutes", "Pasta", 12 * MIN, Command.Lang.EN);
        timer("Set an oven timer for 45 minutes", "Oven", 45 * MIN, Command.Lang.EN);
        timer("Pon un temporizador de diez minutos para la pasta", "Pasta", 10 * MIN, Command.Lang.ES);

        Command left = CommandParser.parse("How long is left on the pasta?");
        assertEquals(Command.Type.TIMER_REMAINING, left.type);
        assertEquals("Pasta", left.name);

        Command cancel = CommandParser.parse("Cancel the oven timer");
        assertEquals(Command.Type.CANCEL_TIMER, cancel.type);
        assertEquals("Oven", cancel.name);
    }

    @Test public void englishVariants() {
        timer("set a timer for 5 minutes", "", 5 * MIN, Command.Lang.EN);
        timer("set a timer for twenty five minutes for the rice", "Rice", 25 * MIN, Command.Lang.EN);
        timer("start a timer called eggs for 7 minutes", "Eggs", 7 * MIN, Command.Lang.EN);
        timer("set a timer for an hour and a half", "", 90 * MIN, Command.Lang.EN);
        timer("set a timer for 1 hour 30", "", 90 * MIN, Command.Lang.EN);
        timer("set a timer for half an hour", "", 30 * MIN, Command.Lang.EN);
        timer("set a 3 minute tea timer", "Tea", 3 * MIN, Command.Lang.EN);
        timer("set a timer for 90 seconds", "", 90_000L, Command.Lang.EN);
        timer("set a timer for 2 minutes and 30 seconds", "", 150_000L, Command.Lang.EN);
    }

    @Test public void spanishVariants() {
        timer("pon un temporizador de cinco minutos", "", 5 * MIN, Command.Lang.ES);
        timer("pon un temporizador para el horno de cuarenta y cinco minutos", "Horno", 45 * MIN, Command.Lang.ES);
        timer("ponme un temporizador de media hora para el arroz", "Arroz", 30 * MIN, Command.Lang.ES);
        timer("pon un temporizador de una hora y media", "", 90 * MIN, Command.Lang.ES);
        timer("pon un temporizador de veinticinco minutos para las patatas", "Patatas", 25 * MIN, Command.Lang.ES);
        timer("Pon un temporizador de treinta y cinco minutos para el pollo", "Pollo", 35 * MIN, Command.Lang.ES);
    }

    @Test public void remainingAndCancelSpanish() {
        Command c = CommandParser.parse("¿Cuánto le queda a la pasta?");
        assertEquals(Command.Type.TIMER_REMAINING, c.type);
        assertEquals(Command.Lang.ES, c.lang);
        assertEquals("Pasta", c.name);

        c = CommandParser.parse("cuanto queda");
        assertEquals(Command.Type.TIMER_REMAINING, c.type);
        assertEquals("", c.name);

        c = CommandParser.parse("Cancela el temporizador del horno");
        assertEquals(Command.Type.CANCEL_TIMER, c.type);
        assertEquals("Horno", c.name);
        assertEquals(Command.Lang.ES, c.lang);
    }

    @Test public void remainingWithoutName() {
        Command c = CommandParser.parse("how much time is left");
        assertEquals(Command.Type.TIMER_REMAINING, c.type);
        assertEquals("", c.name);
    }

    @Test public void pauseResume() {
        assertEquals(Command.Type.PAUSE_TIMER, CommandParser.parse("pause the pasta timer").type);
        assertEquals("Pasta", CommandParser.parse("pause the pasta timer").name);
        assertEquals(Command.Type.RESUME_TIMER, CommandParser.parse("resume the timer").type);
        assertEquals(Command.Type.PAUSE_TIMER, CommandParser.parse("pausa el temporizador de la pasta").type);
    }

    @Test public void shoppingEnglish() {
        Command c = CommandParser.parse("Add milk and eggs to the shopping list");
        assertEquals(Command.Type.ADD_ITEMS, c.type);
        assertEquals(Arrays.asList("milk", "eggs"), c.items);
        c = CommandParser.parse("put some bread on the list");
        assertEquals(Arrays.asList("bread"), c.items);
    }

    @Test public void shoppingSpanishKeepsAccents() {
        Command c = CommandParser.parse("Añade plátanos y leche a la lista de la compra");
        assertEquals(Command.Type.ADD_ITEMS, c.type);
        assertEquals(Command.Lang.ES, c.lang);
        assertEquals(Arrays.asList("plátanos", "leche"), c.items);
        c = CommandParser.parse("apunta jamón serrano en la lista");
        assertEquals(Arrays.asList("jamón serrano"), c.items);
    }

    @Test public void unknown() {
        assertEquals(Command.Type.UNKNOWN, CommandParser.parse("what's the capital of Peru").type);
        assertEquals(Command.Type.UNKNOWN, CommandParser.parse("").type);
        assertEquals(Command.Type.UNKNOWN, CommandParser.parse("timer").type);
    }

    private static void song(String in, String title, String artist, Command.Lang lang) {
        Command c = CommandParser.parse(in);
        assertEquals(in, Command.Type.PLAY_SONG, c.type);
        assertEquals(in + " (title)", title, c.name);
        assertEquals(in + " (artist)", artist, c.artist);
        assertEquals(in + " (lang)", lang, c.lang);
    }

    @Test public void playSongs() {
        song("Play Wonderwall by Oasis", "Wonderwall", "Oasis", Command.Lang.EN);
        song("play bohemian rhapsody", "bohemian rhapsody", "", Command.Lang.EN);
        song("Pon Mediterráneo de Joan Manuel Serrat", "Mediterráneo", "Joan Manuel Serrat", Command.Lang.ES);
        song("ponme la canción Corazón partío de Alejandro Sanz", "Corazón partío", "Alejandro Sanz", Command.Lang.ES);
        // Timers and the shopping list still win over "pon".
        assertEquals(Command.Type.SET_TIMER, CommandParser.parse("pon un temporizador de cinco minutos").type);
        assertEquals(Command.Type.ADD_ITEMS, CommandParser.parse("pon leche en la lista").type);
    }

    @Test public void musicControls() {
        assertEquals(Command.MusicAction.PAUSE, CommandParser.parse("pause the music").action);
        assertEquals(Command.MusicAction.NEXT, CommandParser.parse("next song").action);
        assertEquals(Command.MusicAction.NEXT, CommandParser.parse("Siguiente canción").action);
        assertEquals(Command.MusicAction.PAUSE, CommandParser.parse("para la música").action);
        assertEquals(Command.MusicAction.PLAY, CommandParser.parse("play music").action);
        // A timer pause is still a timer command.
        assertEquals(Command.Type.PAUSE_TIMER, CommandParser.parse("pause the pasta timer").type);
    }
}
