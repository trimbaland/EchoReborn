# Architecture

## Principles

- **Native Java, one runtime dependency.** TensorFlow Lite runs the wake word. The APK
  otherwise holds only the app, its models and three small font files. JUnit is test-only.
- **One custom-drawn view.** The entire interface is drawn by a single `View`.
  That gives exact control of typography and spacing at 960×480, avoids deep
  view hierarchies on a 1 GB device, and lets the same code render previews off-device.
- **Redraw only when something visible changes.** Once a minute for the clock;
  once a second only while a countdown is on screen. No persistent animation.
- **Android-free core.** Everything in `core/` is plain Java and fully unit-tested
  on the JVM. CI fails if `core/` imports `android.*`.

## Layout

```
app/src/main/java/org/echoreborn/display/
├── core/                      Pure Java, no Android imports
│   ├── ui/                    AppUi (every screen, navigation, touch), Painter, Icons, I18n
│   ├── assistant/             Gemini Live: LiveSession, HouseholdTools, prompt, Dismissal
│   ├── voice/                 CommandParser: offline English and Spanish commands
│   ├── wake/                  WakeHead: the trained part of the wake word
│   ├── music/                 MusicPort; YouTube and YouTubeSession; Radio; WithRadio joins them; lyrics
│   ├── home/                  LightPort; CombinedDevices; Tapo, Smart Life, Home Assistant
│   ├── recipe/                RecipeText (pasted recipes), StepTimes, RecipeBook, CookSession
│   ├── news/                  Headlines
│   ├── weather/               LocalInfo, WeatherSnapshot, RainOutlook, CountryClock
│   ├── setup/                 PhoneLink (the page for phones), Qr
│   ├── timers/ shopping/ settings/ theme/
│   └── net/ util/             WebSocketClient; Json, Codec
├── MainActivity.java          Hosts DisplayView; wires everything; dialogs; brightness
├── DisplayView.java           Single View; scales the 480-high layout; schedules redraws
├── AndroidPainter.java        Painter on android.graphics.Canvas
├── Store.java                 Process-wide state and saving; keys kept apart from settings
├── Recovery.java              Brings the app back after a failure
├── TimerAlarms, TimerAlarmReceiver, TimerRingService   Exact alarms, boot, the chime
├── VoiceController.java       Mic 16 kHz → Gemini → speaker 24 kHz
├── WakeController, PepeDetector   Local wake word; one microphone owner at a time
├── YouTubeMusic, YouTubePlayerView   Default music; the only WebView
├── RadioPlayer.java           Android's own MediaPlayer
├── TapoController, SmartLifeController, HomeAssistantLights
├── WeatherController, LyricsClient
└── Spotify…, MediaMonitorService, PrivateTokenVault   Optional Spotify; encrypted logins
app/src/main/resources/…/core/setup/phone.html   The page phones see, both languages
tools/test/core-tests.sh       Unit tests with only a JDK
tools/android/                 Rough treatment and YouTube checks on an emulator (CI)
tools/preview/                 Draws every screen to PNG with the app's own code
tools/wake/                    Wake word model, training and tests
tools/setup/                   Drives the phone page in a real browser
```

## Responsibilities (as requested in the brief)

| Concern | Where |
|---|---|
| Presentation and theme system | `core/ui`, `core/theme` |
| Local application state | `Store` (Android) over `core` models |
| Timer scheduling | `TimerAlarms`, `TimerAlarmReceiver`, `TimerRingService` |
| Shopping list storage | `core/shopping` + `Store` |
| Voice command routing | `core/voice/CommandParser`, `AppUi.runCommand` |
| External services | A pure Java protocol in `core/`, an Android class that connects it |
| Set up from a phone | `core/setup`, `MainActivity` |
| Echo specifics | Brightness in `MainActivity`; the rest is in docs/HARDWARE.md |

## Timers

- A running timer stores an absolute **wall-clock end time**, so it is correct
  after process death, screen sleep or reboot without a ticking service.
- Each running timer has an exact alarm via `setAlarmClock` (Doze-proof, no
  special permission at targetSdk 30). On fire, the receiver marks *every* due
  timer complete, which handles simultaneous completions and timers that ended
  while the device was off.
- While anything is ringing, `TimerRingService` runs in the foreground, plays
  the app's own tune (`core/audio/Chime`) on the alarm stream, or the system alarm
  sound if that fails (it stops after 5 minutes so an empty house is not rung at
  forever), and posts a full-screen notification.
  The on-screen alert stays until Stop or +1 min.
- The UI also completes due timers on every frame, in case an alarm is late.

## Voice assistant (Gemini Live)

```
mic ─16 kHz PCM─▶ LiveSession ─WebSocket (wss, API key)─▶ Gemini Live API
speaker ◀─24 kHz PCM── LiveSession ◀─ audio, transcripts, tool calls ─┘
                          │
                          └─ tool calls ─▶ HouseholdTools (main thread) ─▶ timers / list / music
```

- No SDK: a small WebSocket client and JSON codec keep the APK dependency-free.
- Network sends run on one background thread; tool calls run on the main
  thread, then their results are sent back with the call ids.
- Typed commands and the offline parser still work with no key or no internet.

## Theme and brightness

`ThemeSchedule.phaseAt(minuteOfDay, starts)` picks the palette; starts are
configurable in 30-minute steps. `RoomLight` turns the light sensor's readings
into lights on or off. Night uses `Palette.NIGHT_LIT` and a readable backlight
with the lights on, and `Palette.NIGHT` with the chosen night level when they are
off. `DeviceControls` holds the brightness rules; the activity applies them
through `WindowManager.LayoutParams.screenBrightness`. A sensor that is missing
or has never shown light counts as lights on. The window background is
near-black, so launching never flashes a bright screen.

## Why targetSdk 30

It matches the Android 11 target ROM and avoids API 31–34 behaviour changes
(exact-alarm permission, notification permission prompt, foreground service
types) that add runtime prompts to a wall display. This is not a Play Store app.
Revisit if the app is ever distributed more widely.

## Known gaps

- The custom-drawn view is not yet exposed to TalkBack (accessibility nodes).
- Text entry uses the system dialog and keyboard: functional, not yet styled.
- Theme changes switch instantly; a gentle cross-fade is a phase 5 polish item.


## 19 Dec 2026: product and memory guardrails
The prior Spotify hand-off and ephemeral recipe receiver are experimental.
See [day-one acceptance criteria](DAY-ONE-ACCEPTANCE.md) for one-time pairing,
background playback and actual account library requirements. Native Java,
single-drawn View and Android-free core remain mandatory; small official
provider SDKs can be considered after documenting dependencies and actual
process memory. Do not preload an engine on clock startup, and do not leave
audio, voice or discovery work alive unnecessarily. Assess overall device RAM
in addition to the display's own PSS; APK size is only a storage metric.
