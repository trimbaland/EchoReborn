package org.echoreborn.display.core.voice;

import java.util.Collections;
import java.util.List;

/** A parsed household command. Produced by {@link CommandParser}. */
public final class Command {
    public enum Type { SET_TIMER, TIMER_REMAINING, CANCEL_TIMER, PAUSE_TIMER, RESUME_TIMER, ADD_ITEMS, PLAY_SONG, MUSIC_CONTROL, UNKNOWN }
    public enum MusicAction { PLAY, PAUSE, NEXT, PREVIOUS }
    public enum Lang { EN, ES }

    public final Type type;
    public final Lang lang;
    /** Timer name or song title; may be empty ("set a timer for 5 minutes"). */
    public final String name;
    /** Artist for PLAY_SONG; may be empty. */
    public final String artist;
    /** For MUSIC_CONTROL. */
    public final MusicAction action;
    public final long durationMs;
    public final List<String> items;

    Command(Type type, Lang lang, String name, long durationMs, List<String> items) {
        this(type, lang, name, "", null, durationMs, items);
    }

    Command(Type type, Lang lang, String name, String artist, MusicAction action, long durationMs, List<String> items) {
        this.type = type;
        this.lang = lang;
        this.name = name == null ? "" : name;
        this.artist = artist == null ? "" : artist;
        this.action = action;
        this.durationMs = durationMs;
        this.items = items == null ? Collections.<String>emptyList() : items;
    }

    static Command unknown(Lang lang) {
        return new Command(Type.UNKNOWN, lang, "", 0, null);
    }

    @Override
    public String toString() {
        return type + "/" + lang + " name='" + name + "' artist='" + artist + "' action=" + action
                + " ms=" + durationMs + " items=" + items;
    }
}
