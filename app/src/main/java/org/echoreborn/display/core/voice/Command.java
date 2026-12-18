package org.echoreborn.display.core.voice;

import java.util.Collections;
import java.util.List;

/** A parsed household command. Produced by {@link CommandParser}. */
public final class Command {
    public enum Type { SET_TIMER, TIMER_REMAINING, CANCEL_TIMER, PAUSE_TIMER, RESUME_TIMER, ADD_ITEMS, UNKNOWN }
    public enum Lang { EN, ES }

    public final Type type;
    public final Lang lang;
    /** Timer name, may be empty ("set a timer for 5 minutes"). */
    public final String name;
    public final long durationMs;
    public final List<String> items;

    Command(Type type, Lang lang, String name, long durationMs, List<String> items) {
        this.type = type;
        this.lang = lang;
        this.name = name == null ? "" : name;
        this.durationMs = durationMs;
        this.items = items == null ? Collections.<String>emptyList() : items;
    }

    static Command unknown(Lang lang) {
        return new Command(Type.UNKNOWN, lang, "", 0, null);
    }

    @Override
    public String toString() {
        return type + "/" + lang + " name='" + name + "' ms=" + durationMs + " items=" + items;
    }
}
