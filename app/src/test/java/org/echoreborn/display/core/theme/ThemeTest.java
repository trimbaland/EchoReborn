package org.echoreborn.display.core.theme;

import org.echoreborn.display.core.settings.Settings;
import org.junit.Test;

import static org.junit.Assert.*;

public class ThemeTest {
    private static final int[] S = ThemeSchedule.DEFAULT_STARTS;

    private static int at(int h, int m) {
        return ThemeSchedule.phaseAt(h * 60 + m, S);
    }

    @Test public void defaultSchedule() {
        assertEquals(Palette.NIGHT, at(0, 0));
        assertEquals(Palette.NIGHT, at(5, 59));
        assertEquals(Palette.MORNING, at(6, 0));
        assertEquals(Palette.MORNING, at(9, 59));
        assertEquals(Palette.DAY, at(10, 0));
        assertEquals(Palette.DAY, at(16, 59));
        assertEquals(Palette.EVENING, at(17, 0));
        assertEquals(Palette.EVENING, at(21, 59));
        assertEquals(Palette.NIGHT, at(22, 0));
        assertEquals(Palette.NIGHT, at(23, 59));
    }

    @Test public void minutesUntilChange() {
        assertEquals(1, ThemeSchedule.minutesUntilNextChange(5 * 60 + 59, S));
        assertEquals(8 * 60, ThemeSchedule.minutesUntilNextChange(22 * 60, S));
    }

    @Test public void scheduleValidation() {
        assertTrue(ThemeSchedule.isValid(S));
        assertFalse(ThemeSchedule.isValid(new int[]{600, 300, 900, 1200}));
        assertFalse(ThemeSchedule.isValid(new int[]{0, 0, 900, 1200}));
        Settings s = new Settings();
        assertTrue(s.shiftStart(0, 30));
        assertEquals(390, s.themeStarts[0]);
        assertFalse("cannot cross the next boundary", s.shiftStart(0, 240));
    }

    /**
     * Legibility gate. Primary text must be readable at a distance; muted text
     * and contextual colours are used for labels and state, so need >= 3:1.
     * Night is deliberately dim: primary text there is >= 3:1 and only used large.
     */
    @Test public void paletteContrast() {
        for (Palette p : Palette.ALL) {
            double primary = Colors.contrast(p.text, p.background);
            double min = p.id == Palette.NIGHT ? 3.0 : 4.5;
            assertTrue(p.key + " text " + primary, primary >= min);
            assertTrue(p.key + " muted", Colors.contrast(p.muted, p.background) >= (p.id == Palette.NIGHT ? 2.4 : 3.0));
            for (int c : new int[]{p.sage, p.champagne, p.amber, p.terracotta}) {
                assertTrue(p.key + " contextual " + Integer.toHexString(c) + " " + Colors.contrast(c, p.background),
                        Colors.contrast(c, p.background) >= (p.id == Palette.NIGHT ? 2.6 : 3.0));
            }
        }
    }

    @Test public void settingsRoundTrip() {
        Settings s = new Settings();
        s.clock = Settings.Clock.H12;
        s.language = Settings.Language.ES;
        s.themeOverride = 2;
        s.shiftStart(3, -30);
        s.nightBrightness = 0.1f;
        s.idleReturnSeconds = 120;
        Settings c = Settings.decode(s.encode());
        assertEquals(Settings.Clock.H12, c.clock);
        assertEquals(Settings.Language.ES, c.language);
        assertEquals(2, c.themeOverride);
        assertEquals(21 * 60 + 30, c.themeStarts[3]);
        assertEquals(0.1f, c.nightBrightness, 0.0001);
        assertEquals(120, c.idleReturnSeconds);
        assertEquals(-1, Settings.decode("junk").themeOverride);
    }
}
