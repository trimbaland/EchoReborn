package org.echoreborn.display.core.ui;

import org.echoreborn.display.core.settings.Settings;
import org.echoreborn.display.core.shopping.ShoppingList;
import org.echoreborn.display.core.theme.Palette;
import org.echoreborn.display.core.timers.NamedTimer;
import org.echoreborn.display.core.timers.TimerBook;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

import static org.junit.Assert.*;

/** Drives the real UI through a recording painter: taps, navigation, timing. */
public class AppUiTest {

    /** Records text draws; approximates text width. */
    static final class RecordingPainter implements Painter {
        final List<String> texts = new ArrayList<>();
        final List<float[]> textPos = new ArrayList<>();
        @Override public void fillRect(float l, float t, float r, float b, int c) { }
        @Override public void fillRoundRect(float l, float t, float r, float b, float rad, int c) { }
        @Override public void strokeRoundRect(float l, float t, float r, float b, float rad, float w, int c) { }
        @Override public void line(float x1, float y1, float x2, float y2, float w, int c) { }
        @Override public void circle(float cx, float cy, float r, float w, int c) { }
        @Override public void arc(float cx, float cy, float r, float s, float sw, float w, int c) { }
        @Override public void poly(float[] xy, boolean closed, float w, int c) { }
        @Override public void text(String s, float x, float y, float size, Weight w, int c, int align, float tr) {
            texts.add(s);
            textPos.add(new float[]{x, y, size});
        }
        @Override public float measure(String s, float size, Weight w, float tr) { return s.length() * size * 0.52f; }
        @Override public void save() { }
        @Override public void clip(float l, float t, float r, float b) { }
        @Override public void translate(float dx, float dy) { }
        @Override public void restore() { }
        boolean has(String s) { return texts.contains(s); }
    }

    static final class FakeHost implements AppUi.Host {
        long now;
        int timerSaves, shoppingSaves, settingsSaves;
        String nextText;
        @Override public long now() { return now; }
        @Override public void timersChanged() { timerSaves++; }
        @Override public void shoppingChanged() { shoppingSaves++; }
        @Override public void settingsChanged() { settingsSaves++; }
        @Override public void requestText(String t, String h, String i, AppUi.TextCallback cb) {
            if (nextText != null) cb.onText(nextText);
        }
        @Override public void requestRedraw() { }
        @Override public boolean systemUses24h() { return true; }
        @Override public boolean systemSpanish() { return false; }
    }

    private FakeHost host;
    private AppUi ui;
    private RecordingPainter p;

    @Before public void setUp() {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.set(2026, Calendar.DECEMBER, 18, 13, 5, 0);
        c.set(Calendar.MILLISECOND, 0);
        host = new FakeHost();
        host.now = c.getTimeInMillis();
        ui = new AppUi(host, new TimerBook(), new ShoppingList(), new Settings());
        ui.setTimeZone(TimeZone.getTimeZone("UTC"));
        draw();
    }

    private void draw() {
        p = new RecordingPainter();
        ui.tick();
        ui.draw(p, 960, 480);
    }

    /** Taps the centre of the first drawn text equal to label. */
    private void tapText(String label) {
        for (int i = 0; i < p.texts.size(); i++) {
            if (p.texts.get(i).equals(label)) {
                float[] pos = p.textPos.get(i);
                ui.tap(pos[0], pos[1] - pos[2] * 0.3f);
                draw();
                return;
            }
        }
        fail("no text '" + label + "' on screen " + ui.screen() + ": " + p.texts);
    }

    @Test public void homeShowsClockDateAndNav() {
        assertTrue(p.has("13:05"));
        assertTrue(p.has("Friday 18 December"));
        for (String s : new String[]{"Music", "Lights", "Ask", "Timers", "List"}) assertTrue(s, p.has(s));
    }

    @Test public void navigateToEachDestinationAndBack() {
        String[] labels = {"Music", "Lights", "Ask", "Timers", "List"};
        AppUi.Screen[] screens = {AppUi.Screen.MUSIC, AppUi.Screen.LIGHTS, AppUi.Screen.VOICE,
                AppUi.Screen.TIMERS, AppUi.Screen.SHOPPING};
        for (int i = 0; i < labels.length; i++) {
            tapText(labels[i]);
            assertEquals(screens[i], ui.screen());
            ui.tap(48, 54); // back chevron
            draw();
            assertEquals(AppUi.Screen.HOME, ui.screen());
        }
    }

    @Test public void presetStartsTimerAndCountdownTicksPerSecond() {
        tapText("Timers");
        assertTrue(p.has("No timers running"));
        assertEquals("only the clock: next redraw at the minute", 60_020, ui.nextRedrawDelay());
        tapText("Pasta · 12 min");
        assertEquals(1, ui.timers.all().size());
        assertEquals("Pasta", ui.timers.all().get(0).name);
        assertTrue(host.timerSaves > 0);
        assertTrue(ui.nextRedrawDelay() <= 1010);
        // Note the countdown text drawn digit by digit (tabular), so check pieces.
        assertTrue(p.has("Pasta"));
    }

    @Test public void newTimerFlow() {
        tapText("Timers");
        tapText("New");
        assertEquals(AppUi.Screen.NEW_TIMER, ui.screen());
        tapText("Rice");
        tapText("+5");
        tapText("Start");
        assertEquals(AppUi.Screen.TIMERS, ui.screen());
        NamedTimer t = ui.timers.all().get(0);
        assertEquals("Rice", t.name);
        assertEquals((18 + 5) * 60_000L, t.durationMs);
    }

    @Test public void customTimerName() {
        ui.show(AppUi.Screen.NEW_TIMER);
        draw();
        host.nextText = "Garlic bread";
        tapText("Custom…");
        tapText("+10");
        tapText("Start");
        assertEquals("Garlic bread", ui.timers.all().get(0).name);
    }

    @Test public void ringingOverlayTakesOverAndStopClears() {
        ui.timers.start("Pasta", 60_000, host.now);
        ui.timers.start("Eggs", 60_000, host.now);
        host.now += 60_000;
        draw();
        assertTrue(p.has("Pasta · Eggs"));
        assertTrue(p.has("Time's up"));
        // Navigation is unavailable while ringing.
        assertFalse(p.has("Music"));
        tapText("Stop");
        assertFalse(ui.timers.anyRinging());
        assertTrue(ui.timers.isEmpty());
        assertTrue(p.has("Music"));
    }

    @Test public void plusOneMinuteRestartsRingingTimers() {
        ui.timers.start("Pasta", 60_000, host.now);
        host.now += 60_000;
        draw();
        tapText("+1 min");
        assertFalse(ui.timers.anyRinging());
        assertEquals(60_000, ui.timers.all().get(0).remaining(host.now));
    }

    @Test public void idleReturnsToClockExceptTimersWithRunningCountdown() {
        ui.show(AppUi.Screen.SHOPPING);
        host.now += 61_000;
        draw();
        assertEquals(AppUi.Screen.HOME, ui.screen());

        ui.timers.start("Oven", 45 * 60_000L, host.now);
        ui.show(AppUi.Screen.TIMERS);
        host.now += 5 * 60_000;
        draw();
        assertEquals("running countdown stays visible", AppUi.Screen.TIMERS, ui.screen());
    }

    @Test public void shoppingAddToggleClear() {
        tapText("List");
        host.nextText = "Leche, plátanos";
        tapText("Add");
        assertEquals(2, ui.shopping.all().size());
        tapText("Leche");
        assertTrue(ui.shopping.find("leche").purchased);
        tapText("Clear bought");
        assertEquals(1, ui.shopping.all().size());
        assertEquals("Plátanos", ui.shopping.all().get(0).text);
    }

    @Test public void settingsChangeThemeAndLanguage() {
        ui.show(AppUi.Screen.SETTINGS);
        draw();
        tapText("Night");
        assertEquals(Palette.NIGHT, ui.palette().id);
        tapText("Español");
        assertTrue(ui.i18n().spanish);
        assertTrue(p.has("Ajustes"));
        assertTrue(host.settingsSaves >= 2);
    }

    @Test public void automaticThemeFollowsClock() {
        assertEquals(Palette.DAY, ui.palette().id);
        host.now += 10 * 3600_000L; // 23:05
        assertEquals(Palette.NIGHT, ui.palette().id);
    }

    @Test public void typedCommandsRouteLocally() {
        assertEquals("Pasta timer set for 12 min", ui.runCommand("Set a pasta timer for 12 minutes"));
        assertEquals("Pasta has 12 min left", ui.runCommand("How long is left on the pasta?"));
        assertEquals("Añadido a la compra: Leche", ui.runCommand("añade leche a la lista de la compra"));
        assertEquals("Pasta cancelado", ui.runCommand("cancela el temporizador de la pasta"));
        assertTrue(ui.timers.isEmpty());
        assertEquals("I can't find that timer", ui.runCommand("cancel the oven timer"));
    }

    @Test public void twelveHourClock() {
        ui.settings.clock = Settings.Clock.H12;
        host.now += 6 * 3600_000L; // 19:05
        draw();
        assertTrue(p.has("7:05"));
        assertTrue(p.has("pm"));
    }
}
