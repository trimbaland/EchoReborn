package org.echoreborn.display.core.music;

import org.echoreborn.display.core.util.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * How much later each video sings its lyrics than the published times say, as told
 * by someone tapping the line they heard. Kept, so a song needs it only once.
 */
public final class LyricTiming {
    private static final int KEPT = 200;
    /** A person taps a moment after the line begins. */
    static final long REACTION_MS = 300;

    private final Map<String, Long> later = new LinkedHashMap<String, Long>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Long> e) { return size() > KEPT; }
    };
    private final Consumer<String> save;
    /** Asked for on every frame, so the moved lines are kept until something changes. */
    private Lrc from = Lrc.EMPTY, moved = Lrc.EMPTY;
    private String movedFor = "";

    public LyricTiming(String saved, Consumer<String> save) {
        this.save = save;
        try {
            List<Object> all = saved == null || saved.isEmpty() ? null : Json.arr(Json.parse(saved));
            if (all != null) for (Object o : all) {
                String id = Json.str(Json.path(o, "id")); Object ms = Json.path(o, "ms");
                if (YouTube.videoId(id) && ms instanceof Number) later.put(id, ((Number) ms).longValue());
            }
        } catch (RuntimeException e) { later.clear(); }
    }
    public boolean knows(String id) { return later.containsKey(id); }
    /** The published lines at the times this video sings them. */
    public Lrc apply(String id, Lrc published) {
        if (published != from || !movedFor.equals(id)) {
            Long ms = later.get(id);
            from = published; movedFor = id; moved = ms == null ? published : published.shifted(ms);
        }
        return moved;
    }
    /** This line of the published lyrics was heard with the video at this position. */
    public void sung(String id, Lrc published, int line, long positionMs) {
        if (!YouTube.videoId(id) || line < 0 || line >= published.lines.size()) return;
        later.put(id, positionMs - REACTION_MS - published.lines.get(line).timeMs);
        movedFor = "";
        List<Object> out = new ArrayList<>();
        for (Map.Entry<String, Long> e : later.entrySet()) out.add(Json.o("id", e.getKey(), "ms", e.getValue()));
        save.accept(Json.write(out));
    }
}
