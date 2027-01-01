package org.echoreborn.display.core.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small line-synced LRC parser; multiple timestamps, optional fractions and offset supported. */
public final class Lrc {
    private static final Pattern TIME = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern OFFSET = Pattern.compile("(?i)\\[offset:([+-]?\\d+)\\]");
    public static final Lrc EMPTY = new Lrc(Collections.emptyList());
    public static final class Line {
        public final long timeMs;
        public final String text;
        Line(long timeMs, String text) { this.timeMs = timeMs; this.text = text; }
    }
    public final List<Line> lines;
    private Lrc(List<Line> lines) { this.lines = Collections.unmodifiableList(lines); }
    public static Lrc parse(String input) {
        if (input == null || input.length() > 500_000) return EMPTY;
        List<Line> lines = new ArrayList<>();
        long offset = 0;
        Matcher om = OFFSET.matcher(input);
        if (om.find()) try { offset = Math.max(-60000, Math.min(60000, Long.parseLong(om.group(1)))); }
        catch (NumberFormatException ignored) {}
        for (String row : input.split("\\R")) {
            Matcher m = TIME.matcher(row);
            List<Long> times = new ArrayList<>();
            int end = 0;
            while (m.find() && m.start() == end) {
                end = m.end();
                int sec = Integer.parseInt(m.group(2));
                if (sec >= 60) continue;
                String f = m.group(3);
                int ms = f == null ? 0 : Integer.parseInt((f + "000").substring(0, 3));
                times.add(Math.max(0, (Integer.parseInt(m.group(1)) * 60L + sec) * 1000 + ms - offset)); // a positive offset means sooner
            }
            String lyric = row.substring(end).trim();
            for (long time : times) {
                lines.add(new Line(time, lyric));
                if (lines.size() >= 5000) break;
            }
            if (lines.size() >= 5000) break;
        }
        lines.sort(Comparator.comparingLong(l -> l.timeMs));
        return new Lrc(lines);
    }
    /** The same lines, each later by this much; negative is sooner. */
    public Lrc shifted(long ms) {
        if (ms == 0 || lines.isEmpty()) return this;
        List<Line> moved = new ArrayList<>(lines.size());
        for (Line l : lines) moved.add(new Line(l.timeMs + ms, l.text));
        return new Lrc(moved);
    }
    /** Milliseconds until the line after this moment, or -1 when there is none. */
    public long untilNext(long positionMs) {
        int next = current(positionMs) + 1;
        return next < lines.size() ? lines.get(next).timeMs - positionMs : -1;
    }
    public int current(long positionMs) {
        int lo = 0, hi = lines.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).timeMs <= positionMs) lo = mid + 1; else hi = mid;
        }
        return lo - 1;
    }
    public String textAt(int index) { return index >= 0 && index < lines.size() ? lines.get(index).text : ""; }
}
