package org.echoreborn.display.core.settings;

import org.echoreborn.display.core.theme.ThemeSchedule;
import org.echoreborn.display.core.util.Codec;

import java.util.List;

/** User preferences. Serialised as one line; unknown/invalid values fall back to defaults. */
public final class Settings {
    public enum Clock { SYSTEM, H24, H12 }
    public enum Language { AUTO, EN, ES }

    public Clock clock = Clock.SYSTEM;
    public Language language = Language.AUTO;
    /** -1 = automatic schedule, otherwise a fixed palette id (preview). */
    public int themeOverride = -1;
    public int[] themeStarts = ThemeSchedule.DEFAULT_STARTS.clone();
    /** Window brightness used in the night theme, 0.01-1. */
    public float nightBrightness = 0.04f;
    /** Return to the clock after this many seconds of inactivity. */
    public int idleReturnSeconds = 60;
    /** Index into {@link #ASSISTANT_MODELS}. */
    public int assistantModel = 2;
    /** Fixed display location; town/region only, never GPS. */
    public String homeTown = "";
    /** Optional postcode or street that walking times start from. Sent to OpenStreetMap only. */
    public String homeStreet = "";
    /** 0 low, 1 balanced, 2 high. User can reduce false activations. */
    public int wakeSensitivity=2;
    /** Idle clock pixel shift and backlight dimming. */
    public boolean displayCare=true;
    /** Opt-in blank night screen. The app remains in the foreground. */
    public boolean blankNight=false;
    public boolean brightnessAuto=true;
    public int manualBrightness=60;
    /** 0 YouTube (free, no account), 1 Spotify. */
    public int musicSource=0;
    /** One of the {@link org.echoreborn.display.core.audio.SoundShape} choices. */
    public int sound=0;
    /** One of the {@link org.echoreborn.display.core.audio.MicRoute} choices. */
    public int microphone=0;
    /** Music stops getting louder where the wake word would no longer be heard over it. */
    public boolean roomForPepe=true;
    /** Take the display's own music out of what the wake word hears. */
    public boolean cancelMusic=true;
    /** The first-time checklist has been seen. */
    public boolean welcomed=false;

    /**
     * Gemini Live models offered in Settings, saved by position: add new ones at
     * the end. 4 Live is the default because only it has voices from Britain and
     * Spain; the others are fallbacks, as Live models change often.
     */
    public static final String[] ASSISTANT_MODELS = {"gemini-3.8-live", "gemini-2.5-flash-native-audio-latest", "gemini-4-live"};
    public static final String[] ASSISTANT_MODEL_LABELS = {"3.8 Live", "2.5 Flash audio", "4 Live"};

    public String assistantModelId() {
        return ASSISTANT_MODELS[Math.max(0, Math.min(ASSISTANT_MODELS.length - 1, assistantModel))];
    }

    /** Whether Gemini can be told the accent. Left out, its voices lean to American whatever the prompt says. */
    public boolean speechLocales() { return !assistantModelId().startsWith("gemini-2.5"); }
    /** Whether Google's catalogue of regional voices can be used, beyond the thirty general ones. */
    public boolean regionalVoices() { return assistantModelId().equals("gemini-4-live"); }

    public static final int[] IDLE_CHOICES = {30, 60, 120, 300};
    public static final float[] NIGHT_BRIGHTNESS_CHOICES = {0.02f, 0.04f, 0.10f};

    public String encode() {
        return Codec.join("v1", clock.name(), language.name(), themeOverride,
                themeStarts[0], themeStarts[1], themeStarts[2], themeStarts[3],
                nightBrightness, idleReturnSeconds, assistantModel, homeTown, wakeSensitivity, displayCare, blankNight, brightnessAuto, manualBrightness, musicSource, welcomed, sound, microphone, homeStreet, roomForPepe, cancelMusic);
    }

    public static Settings decode(String data) {
        Settings s = new Settings();
        if (data == null || !data.startsWith("v1\t")) return s;
        List<String> f = Codec.fields(data);
        if (f.size() < 10) return s;
        try { s.clock = Clock.valueOf(f.get(1)); } catch (IllegalArgumentException ignored) { }
        try { s.language = Language.valueOf(f.get(2)); } catch (IllegalArgumentException ignored) { }
        int o = Codec.parseInt(f.get(3), -1);
        s.themeOverride = (o >= -1 && o <= 3) ? o : -1;
        int[] starts = {
            Codec.parseInt(f.get(4), -1), Codec.parseInt(f.get(5), -1),
            Codec.parseInt(f.get(6), -1), Codec.parseInt(f.get(7), -1)
        };
        if (ThemeSchedule.isValid(starts)) s.themeStarts = starts;
        try {
            float nb = Float.parseFloat(f.get(8));
            if (nb >= 0.01f && nb <= 1f) s.nightBrightness = nb;
        } catch (NumberFormatException ignored) { }
        int idle = Codec.parseInt(f.get(9), 60);
        if (idle >= 10 && idle <= 3600) s.idleReturnSeconds = idle;
        if (f.size() >= 11) {
            int m = Codec.parseInt(f.get(10), 0);
            if (m >= 0 && m < ASSISTANT_MODELS.length) s.assistantModel = m;
        }
        if (f.size() >= 12) s.homeTown = org.echoreborn.display.core.weather.LocalInfo.cleanTown(f.get(11));
        if (f.size() >= 13) s.wakeSensitivity = Math.max(0,Math.min(2,Codec.parseInt(f.get(12),2)));
        if (f.size() >= 14 && "false".equals(f.get(13))) s.displayCare=false;
        if (f.size() >= 15 && "true".equals(f.get(14))) s.blankNight=true;
        if(f.size()>=16 && "false".equals(f.get(15))) s.brightnessAuto=false;
        if(f.size()>=17) s.manualBrightness=Math.max(3,Math.min(100,Codec.parseInt(f.get(16),60)));
        if(f.size()>=18) s.musicSource="1".equals(f.get(17))?1:0;
        // Anyone updating from a version without the checklist has already found their way round.
        s.welcomed=f.size()<19||"true".equals(f.get(18));
        if(f.size()>=20){int n=Codec.parseInt(f.get(19),0);if(n>=0&&n<org.echoreborn.display.core.audio.SoundShape.COUNT)s.sound=n;}
        if(f.size()>=21){int n=Codec.parseInt(f.get(20),0);if(n>=0&&n<org.echoreborn.display.core.audio.MicRoute.COUNT)s.microphone=n;}
        if(f.size()>=22)s.homeStreet=org.echoreborn.display.core.weather.LocalInfo.cleanTown(f.get(21));
        if(f.size()>=23)s.roomForPepe=!"false".equals(f.get(22));
        if(f.size()>=24)s.cancelMusic=!"false".equals(f.get(23));
        return s;
    }

    /**
     * Moves one schedule boundary by deltaMinutes while keeping the order valid.
     * Returns false if the move would collide with a neighbour.
     */
    public boolean shiftStart(int index, int deltaMinutes) {
        int[] next = themeStarts.clone();
        next[index] = next[index] + deltaMinutes;
        if (!ThemeSchedule.isValid(next)) return false;
        themeStarts = next;
        return true;
    }
}
