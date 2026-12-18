package org.echoreborn.display.core.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Tiny dependency-free record codec: one record per line, fields separated by
 * tabs, with backslash escaping. Used for SharedPreferences persistence so the
 * app needs no JSON or database library.
 */
public final class Codec {
    private Codec() {}

    public static String escape(String s) {
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': b.append("\\\\"); break;
                case '\t': b.append("\\t"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                default: b.append(c);
            }
        }
        return b.toString();
    }

    /** Splits one encoded line into unescaped fields. */
    public static List<String> fields(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\' && i + 1 < line.length()) {
                char n = line.charAt(++i);
                switch (n) {
                    case 't': cur.append('\t'); break;
                    case 'n': cur.append('\n'); break;
                    case 'r': cur.append('\r'); break;
                    default: cur.append(n);
                }
            } else if (c == '\t') {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString());
        return out;
    }

    public static String join(Object... parts) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) b.append('\t');
            b.append(escape(String.valueOf(parts[i])));
        }
        return b.toString();
    }

    public static long parseLong(String s, long fallback) {
        try { return Long.parseLong(s.trim()); } catch (RuntimeException e) { return fallback; }
    }

    public static int parseInt(String s, int fallback) {
        try { return Integer.parseInt(s.trim()); } catch (RuntimeException e) { return fallback; }
    }
}
