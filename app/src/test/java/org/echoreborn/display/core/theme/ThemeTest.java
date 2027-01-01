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
     * That includes night: the backlight does the dimming, so the colours must not do it as well.
     */
    @Test public void paletteContrast() {
        assertTrue(Colors.contrast(Palette.NIGHT_LIT.text, Palette.NIGHT_LIT.background) >= 10);
        java.util.List<Palette> all = new java.util.ArrayList<>(java.util.Arrays.asList(Palette.ALL)); all.add(Palette.NIGHT_LIT);
        for (Palette p : all) {
            double primary = Colors.contrast(p.text, p.background);
            assertTrue(p.key + " text " + primary, primary >= 4.5);
            assertTrue(p.key + " muted", Colors.contrast(p.muted, p.background) >= 3.0);
            for (int c : new int[]{p.sage, p.champagne, p.amber, p.terracotta}) {
                assertTrue(p.key + " contextual " + Integer.toHexString(c) + " " + Colors.contrast(c, p.background),
                        Colors.contrast(c, p.background) >= 3.0);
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

    /** Written by 0.4.4's own code, which is what the Echo has. */
    @Test public void settingsSavedBy044AreKept() {
        Settings s = Settings.decode("v1\tH24\tES\t-1\t390\t600\t1020\t1320\t0.08\t120\t1\tSampletown\t0\tfalse\ttrue\tfalse\t45");
        assertEquals(Settings.Clock.H24, s.clock); assertEquals(Settings.Language.ES, s.language);
        assertEquals(390, s.themeStarts[0]); assertEquals(0.08f, s.nightBrightness, 0.0001); assertEquals(120, s.idleReturnSeconds);
        assertEquals(1, s.assistantModel); assertEquals("Sampletown", s.homeTown); assertEquals(0, s.wakeSensitivity);
        assertFalse(s.displayCare); assertTrue(s.blankNight); assertFalse(s.brightnessAuto); assertEquals(45, s.manualBrightness);
        assertTrue("no first-time checklist after an update", s.welcomed);
    }

    @Test public void whereWalksStartIsKept() {
        Settings s = new Settings(); assertEquals("", Settings.decode(s.encode()).homeStreet);
        s.homeStreet = "AB1 2CD"; assertEquals("AB1 2CD", Settings.decode(s.encode()).homeStreet);
        assertEquals("saved by an older version", "", Settings.decode(s.encode().replaceAll("(\t[^\t]*){3}$", "")).homeStreet);
    }

    @Test public void theMicrophoneInputIsKept() {
        Settings s = new Settings(); s.microphone = 2; s.sound = 1;
        Settings c = Settings.decode(s.encode()); assertEquals(2, c.microphone); assertEquals(1, c.sound);
        c = Settings.decode(s.encode().replaceAll("(\t[^\t]*){4}$", "")); assertEquals("saved by an older version", 0, c.microphone); assertEquals(1, c.sound);
        assertEquals("a value from a newer version", 0, Settings.decode(s.encode().replaceAll("(\t[^\t]*){4}$", "\t9\t\ttrue\ttrue")).microphone);
    }

    @Test public void displayCareSettingsAreBackwardCompatible(){
        Settings s=Settings.decode("v1\tSYSTEM\tAUTO\t-1\t360\t600\t1020\t1320\t0.04\t60\t0\t\t2");
        assertTrue(s.displayCare);assertFalse(s.blankNight);
        s.displayCare=false;s.blankNight=true;
        Settings copy=Settings.decode(s.encode());
        assertFalse(copy.displayCare);assertTrue(copy.blankNight);
    }
    @Test public void brightnessRequestsAndOffSwitch(){
        assertEquals(DisplayCare.Mode.NORMAL,DisplayCare.mode(true,false,false,true,9999999));
        assertEquals(DisplayCare.Mode.NORMAL,DisplayCare.mode(false,true,true,true,9999999));
        assertEquals(-1f,DisplayCare.brightness(DisplayCare.Mode.NORMAL,false,.04f,.8f,false),0.001f);
        assertEquals(.1f,DisplayCare.brightness(DisplayCare.Mode.DIM,false,.04f,.2f,false),0.001f);
        assertEquals(.02f,DisplayCare.brightness(DisplayCare.Mode.DIM,true,.04f,.8f,false),0.001f);
        assertEquals(.01f,DisplayCare.brightness(DisplayCare.Mode.BLANK,true,.04f,.8f,false),0.001f);
        assertEquals(.12f,DisplayCare.brightness(DisplayCare.Mode.BLANK,true,.04f,.8f,true),0.001f);
        for(int i=0;i<100;i++){int n=DisplayCare.offsetIndex(i*DisplayCare.SHIFT_EVERY_MS);
            assertTrue(Math.abs(DisplayCare.x(n))<=3);assertTrue(Math.abs(DisplayCare.y(n))<=3);}
    }
}
