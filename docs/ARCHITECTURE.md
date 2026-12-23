# Architecture

## Principles

- **Native Java, Android views, no runtime dependencies.** The APK contains the
  app and three small font files. JUnit is test-only.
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
│   ├── theme/                 Palette (4 themes + contextual colours), schedule, contrast maths
│   ├── timers/                TimerBook, NamedTimer: wall-clock based, serialisable
│   ├── shopping/              ShoppingList: accent-aware de-duplication
│   ├── settings/              Settings: clock, language, theme override/schedule, brightness, idle
│   ├── voice/                 CommandParser: offline EN/ES intents (timers, shopping, songs)
│   ├── assistant/             Gemini Live: LiveSession protocol, HouseholdTools, prompt, VoicePort
│   ├── music/                 MusicPort; YouTube search rules and YouTubeSession playback logic
│   ├── net/                   WebSocketClient: RFC 6455, TLS with hostname verification
│   ├── ui/                    AppUi (screens, navigation, touch), Painter, Icons, I18n
│   └── util/                  Codec: tab-separated record encoding for persistence
├── MainActivity.java          Hosts DisplayView; immersive; brightness; text entry dialogs
├── DisplayView.java           Single View; scales logical 480-high layout; schedules redraws
├── AndroidPainter.java        Painter on android.graphics.Canvas
├── Store.java                 Process-wide state + SharedPreferences persistence
├── TimerAlarms.java           One AlarmManager.setAlarmClock per running timer
├── TimerAlarmReceiver.java    Alarm, boot, package-replaced and clock-change broadcasts
├── TimerRingService.java      Foreground service: alarm sound + full-screen notification
├── VoiceController.java       Mic 16 kHz → Gemini → speaker 24 kHz; AEC, ducking, idle shut-off
├── YouTubeMusic.java          Default music source: search, pictures, MusicPort
├── YouTubePlayerView.java     YouTube's own player, the only WebView
├── LyricsClient.java          LRCLIB lookup shared by both sources
└── SpotifyMusic.java          Optional source, created only when chosen
tools/preview/                 Java2D Painter + renderer for 960×480 PNG previews
tools/emulator/capture.sh      Emulator screenshot + resource capture (CI)
```

## Responsibilities (as requested in the brief)

| Concern | Where |
|---|---|
| Presentation and theme system | `core/ui`, `core/theme` |
| Local application state | `Store` (Android) over `core` models |
| Timer scheduling | `TimerAlarms`, `TimerAlarmReceiver`, `TimerRingService` |
| Shopping list storage | `core/shopping` + `Store` |
| Voice command routing | `core/voice/CommandParser`, `AppUi.runCommand` |
| External service adapters | *Phase 3*: will live in `integrations/` behind interfaces |
| Device-specific hardware | `MainActivity` brightness; Echo specifics in phase 4 |

## Timers

- A running timer stores an absolute **wall-clock end time**, so it is correct
  after process death, screen sleep or reboot without a ticking service.
- Each running timer has an exact alarm via `setAlarmClock` (Doze-proof, no
  special permission at targetSdk 30). On fire, the receiver marks *every* due
  timer complete, which handles simultaneous completions and timers that ended
  while the device was off.
- While anything is ringing, `TimerRingService` runs in the foreground, plays
  the system alarm sound on the alarm stream (it stops after 5 minutes so an
  empty house is not rung at forever) and posts a full-screen notification.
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
configurable in 30-minute steps. In the night palette, the activity sets
`WindowManager.LayoutParams.screenBrightness` to the chosen night level, so
the backlight dims, not just the colours. The window background is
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
