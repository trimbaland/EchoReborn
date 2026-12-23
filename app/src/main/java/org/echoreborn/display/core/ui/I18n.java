package org.echoreborn.display.core.ui;

import java.util.Locale;

/** UI strings in British English and Castilian Spanish. */
public final class I18n {
    public final Locale locale;
    public final boolean spanish;

    public final String kitchen, devices, manage, weather, music, lights, ask, timers, list, settings;
    public final String back, newTimer, newTimerTitle, shoppingTitle, minutesCaption, genericTimer, add, start, clearBought;
    public final String noTimers, noTimersHint, paused, done, timesUp, stop, plusMinute, minus1, plus1, plus5, plus10, reset;
    public final String custom, timerNameTitle, addItemTitle, addItemHint;
    public final String shoppingEmpty, shoppingEmptyHint, toBuy;
    public final String musicTitle, musicBody, musicNext;
    public final String lightsTitle, lightsBody, lightsNext;
    public final String voiceTitle, voiceBody, typeCommand, commandTitle, commandHint, voiceExamples;
    public final String clock, auto, h24, h12, language, theme, morning, day, evening, night;
    public final String schedule, starts, nightBrightness, veryLow, low, medium, returnToClock, about;
    public final String[] presetNames;
    public final String geminiOffTitle, geminiOffBody, openSettings, tapToTalk, connecting, listening, speaking, tapToStop, typeInstead;
    public final String spotifyMissingTitle, spotifyMissingBody, requestSong, requestSongTitle, requestSongHint, musicSubtitle, musicAskHint, nothingRequested;
    public final String geminiKey, geminiModel, notSet, setKey, changeKey, music2;

    private I18n(boolean es) {
        spanish = es;
        locale = es ? Locale.forLanguageTag("es-ES") : Locale.UK;
        music = es ? "Música" : "Music";
        lights = es ? "Luces" : "Lights";
        kitchen = es ? "Cocina" : "Kitchen";
        devices = es ? "Dispositivos" : "Devices";
        manage = es ? "Gestionar" : "Manage";
        weather = es ? "Tiempo" : "Weather";
        ask = es ? "Hablar" : "Ask";
        timers = es ? "Temporizadores" : "Timers";
        list = es ? "Compra" : "List";
        settings = es ? "Ajustes" : "Settings";
        back = es ? "Atrás" : "Back";
        newTimer = es ? "Nuevo" : "New";
        newTimerTitle = es ? "Nuevo temporizador" : "New timer";
        shoppingTitle = es ? "Lista de la compra" : "Shopping list";
        minutesCaption = es ? "minutos" : "minutes";
        genericTimer = es ? "Temporizador" : "Timer";
        add = es ? "Añadir" : "Add";
        start = es ? "Empezar" : "Start";
        clearBought = es ? "Quitar comprados" : "Clear bought";
        noTimers = es ? "Sin temporizadores" : "No timers running";
        noTimersHint = es ? "Empieza uno rápido:" : "Start one quickly:";
        paused = es ? "En pausa" : "Paused";
        done = es ? "Listo" : "Done";
        timesUp = es ? "¡Tiempo!" : "Time's up";
        stop = es ? "Parar" : "Stop";
        plusMinute = es ? "+1 min" : "+1 min";
        minus1 = "−1";
        plus1 = "+1";
        plus5 = "+5";
        plus10 = "+10";
        reset = es ? "Borrar" : "Reset";
        custom = es ? "Otro…" : "Custom…";
        timerNameTitle = es ? "Nombre del temporizador" : "Timer name";
        addItemTitle = es ? "Añadir a la compra" : "Add to the list";
        addItemHint = es ? "p. ej. leche" : "e.g. milk";
        shoppingEmpty = es ? "La lista está vacía" : "The list is empty";
        shoppingEmptyHint = es ? "Toca Añadir para apuntar algo." : "Tap Add to put something on it.";
        toBuy = es ? "por comprar" : "to buy";
        musicTitle = es ? "Música" : "Music";
        musicBody = es ? "YouTube Music aún no está conectado." : "YouTube Music isn't connected yet.";
        musicNext = es ? "Llegará con Music Assistant en la fase 3." : "Planned via Music Assistant in phase 3.";
        lightsTitle = es ? "Luces" : "Lights";
        lightsBody = es ? "La casa inteligente aún no está conectada." : "Smart home isn't connected yet.";
        lightsNext = es ? "Llegará con Home Assistant en la fase 3." : "Planned via Home Assistant in phase 3.";
        voiceTitle = es ? "Asistente" : "Assistant";
        voiceBody = es ? "La voz aún no está conectada. Prueba las órdenes escribiendo:"
                : "Voice isn't connected yet. Test the commands by typing:";
        typeCommand = es ? "Escribir una orden" : "Type a command";
        commandTitle = es ? "Orden" : "Command";
        commandHint = es ? "pon un temporizador de 10 minutos para la pasta" : "set a pasta timer for 12 minutes";
        voiceExamples = es ? "«Añade leche a la lista» · «¿Cuánto le queda a la pasta?»"
                : "“Add milk to the list” · “How long is left on the pasta?”";
        clock = es ? "Reloj" : "Clock";
        auto = es ? "Auto" : "Auto";
        h24 = "24 h";
        h12 = "12 h";
        language = es ? "Idioma" : "Language";
        theme = es ? "Tema" : "Theme";
        morning = es ? "Mañana" : "Morning";
        day = es ? "Día" : "Day";
        evening = es ? "Tarde" : "Evening";
        night = es ? "Noche" : "Night";
        schedule = es ? "Horario" : "Schedule";
        starts = es ? "empieza" : "starts";
        nightBrightness = es ? "Brillo nocturno" : "Night brightness";
        veryLow = es ? "Mínimo" : "Very low";
        low = es ? "Bajo" : "Low";
        medium = es ? "Medio" : "Medium";
        returnToClock = es ? "Volver al reloj" : "Return to clock";
        about = es ? "Echo Reborn · los datos se quedan en este dispositivo" : "Echo Reborn · data stays on this device";
        geminiOffTitle = es ? "Gemini aún no está configurado" : "Gemini isn't set up yet";
        geminiOffBody = es ? "Añade una clave gratuita de Google AI Studio en Ajustes." : "Add a free Google AI Studio API key in Settings.";
        openSettings = es ? "Abrir ajustes" : "Open settings";
        tapToTalk = es ? "Toca para hablar" : "Tap to talk";
        connecting = es ? "Conectando…" : "Connecting…";
        listening = es ? "Escuchando…" : "Listening…";
        speaking = es ? "Hablando" : "Speaking";
        tapToStop = es ? "Toca para terminar" : "Tap to finish";
        typeInstead = es ? "Escribir" : "Type instead";
        spotifyMissingTitle = es ? "Spotify no está instalado" : "Spotify isn't installed";
        spotifyMissingBody = es ? "Instala Spotify (gratis) e inicia sesión para pedir canciones." : "Install the free Spotify app and sign in to request songs.";
        requestSong = es ? "Pedir una canción" : "Request a song";
        requestSongTitle = es ? "Canción (y artista)" : "Song (and artist)";
        requestSongHint = es ? "Mediterráneo de Serrat" : "Wonderwall by Oasis";
        musicSubtitle = es ? "Spotify · cuenta gratuita" : "Spotify · free account";
        musicAskHint = es ? "O pídeselo a Gemini: «pon Mediterráneo de Serrat»" : "Or ask Gemini: “play Wonderwall by Oasis”";
        nothingRequested = es ? "Nada pedido todavía" : "Nothing requested yet";
        geminiKey = es ? "Clave de Gemini" : "Gemini API key";
        geminiModel = es ? "Modelo de Gemini" : "Gemini model";
        notSet = es ? "Sin configurar" : "Not set";
        setKey = es ? "Añadir" : "Add";
        changeKey = es ? "Cambiar" : "Change";
        music2 = es ? "Música" : "Music";
        presetNames = es
                ? new String[]{"Pasta", "Arroz", "Huevos", "Horno", "Té", "Pan"}
                : new String[]{"Pasta", "Rice", "Eggs", "Oven", "Tea", "Bread"};
    }

    public static final I18n EN = new I18n(false);
    public static final I18n ES = new I18n(true);

    public String[] themeNames() {
        return new String[]{morning, day, evening, night};
    }

    // ---- command responses

    public String timerSet(String name, String duration) {
        if (spanish) return name.isEmpty() ? "Temporizador de " + duration + " en marcha" : name + ": " + duration + " en marcha";
        return name.isEmpty() ? duration + " timer started" : name + " timer set for " + duration;
    }

    public String timeLeft(String name, String duration) {
        return spanish ? "A " + name + " le queda " + duration : name + " has " + duration + " left";
    }

    public String cancelled(String name) {
        return spanish ? name + " cancelado" : name + " timer cancelled";
    }

    public String pausedMsg(String name) {
        return spanish ? name + " en pausa" : name + " paused";
    }

    public String resumedMsg(String name) {
        return spanish ? name + " continúa" : name + " resumed";
    }

    public String added(String items) {
        return spanish ? "Añadido a la compra: " + items : "Added to the list: " + items;
    }

    public String playing(String what) {
        return spanish ? "Pidiendo a Spotify: " + what : "Asking Spotify for " + what;
    }

    public String noMusicApp() {
        return spanish ? "Instala Spotify (gratis) para pedir canciones" : "Install Spotify (free) to request songs";
    }

    public String musicDone() {
        return spanish ? "Hecho" : "Done";
    }

    public String tooManyTimers() {
        return spanish ? "Ya hay 12 temporizadores. Cancela uno primero" : "There are already 12 timers. Cancel one first";
    }

    public String noSuchTimer() {
        return spanish ? "No encuentro ese temporizador" : "I can't find that timer";
    }

    public String whichTimer() {
        return spanish ? "¿Qué temporizador?" : "Which timer?";
    }

    public String notUnderstood() {
        return spanish ? "No lo he entendido. El asistente completo llegará en la fase 3."
                : "Sorry, I didn't catch that. The full assistant arrives in phase 3.";
    }

    public String spokenDuration(long ms) {
        long s = Math.round(ms / 1000.0);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        StringBuilder b = new StringBuilder();
        if (h > 0) b.append(h).append(spanish ? (h == 1 ? " hora" : " horas") : (h == 1 ? " hour" : " hours"));
        if (m > 0) {
            if (b.length() > 0) b.append(spanish ? " y " : " ");
            b.append(m).append(spanish ? " min" : " min");
        }
        if (sec > 0 && h == 0) {
            if (b.length() > 0) b.append(spanish ? " y " : " ");
            b.append(sec).append(spanish ? " s" : " s");
        }
        return b.length() == 0 ? "0 s" : b.toString();
    }
}
