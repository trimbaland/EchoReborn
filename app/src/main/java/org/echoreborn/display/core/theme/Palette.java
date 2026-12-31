package org.echoreborn.display.core.theme;

/**
 * One adaptive colour theme. Base colours come from the agreed design brief;
 * contextual colours (sage, champagne, amber, terracotta) are tuned per theme
 * so they stay legible on that background (see PaletteTest for the contrast
 * checks).
 */
public final class Palette {
    public static final int MORNING = 0, DAY = 1, EVENING = 2, NIGHT = 3;

    public final int id;
    public final String key;
    public final int background, text, accent;
    /** Secondary text: labels, hints. Still legible (>= 3:1). */
    public final int muted;
    /** Hairline dividers and inactive outlines. Decorative only. */
    public final int hairline;
    /** Subtle filled surface for pressed/selected states. */
    public final int surface;
    public final int sage, champagne, amber, terracotta;
    public final boolean dark;

    private Palette(int id, String key, int background, int text, int accent, int muted,
                    int sage, int champagne, int amber, int terracotta) {
        this.id = id;
        this.key = key;
        this.background = background;
        this.text = text;
        this.accent = accent;
        this.muted = muted;
        this.sage = sage;
        this.champagne = champagne;
        this.amber = amber;
        this.terracotta = terracotta;
        this.dark = Colors.luminance(background) < 0.2;
        this.hairline = Colors.mix(background, text, dark ? 0.16f : 0.18f);
        this.surface = Colors.mix(background, text, dark ? 0.07f : 0.08f);
    }

    public static final Palette[] ALL = {
        // Morning limestone
        new Palette(MORNING, "morning", 0xFFDED6C8, 0xFF48443B, 0xFF837C68, 0xFF6B6555,
                0xFF56653F, 0xFF7A6232, 0xFF8A5410, 0xFF96432A),
        // Daytime organic charcoal
        new Palette(DAY, "day", 0xFF242622, 0xFFEBE5D9, 0xFFAFB99E, 0xFFA8A396,
                0xFFAFB99E, 0xFFDCCBA4, 0xFFE3A552, 0xFFD9836A),
        // Evening tobacco
        new Palette(EVENING, "evening", 0xFF29231E, 0xFFE1C5A2, 0xFFB69C7D, 0xFFA8957C,
                0xFFAAB496, 0xFFE6CFA8, 0xFFE2A456, 0xFFD5866A),
        // Night in a dark room: low-luminance, but never below what a dimmed backlight can show.
        new Palette(NIGHT, "night", 0xFF080808, 0xFF9A8369, 0xFF6E5E4E, 0xFF7D6B57,
                0xFF7F8969, 0xFF978466, 0xFFA3763A, 0xFFAD6650),
    };

    /** Night with the lights on: the same black, with the evening's lettering. */
    public static final Palette NIGHT_LIT = new Palette(NIGHT, "night-lit", 0xFF080808, 0xFFE1C5A2, 0xFFB69C7D, 0xFFA8957C,
            0xFFAAB496, 0xFFE6CFA8, 0xFFE2A456, 0xFFD5866A);

    public static Palette get(int id) {
        return ALL[Math.max(0, Math.min(ALL.length - 1, id))];
    }
}
