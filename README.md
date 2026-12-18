# Echo Reborn

A calm, lightweight Android smart display for the kitchen, designed first for
the **Amazon Echo Show 5 (2nd gen, 960×480)** running a custom Android 11 ROM.
It also runs on any Android 8+ phone in landscape for testing.

![Home, evening theme with timers](docs/screenshots/02-home-evening-with-timers.png)

## What works today (local MVP, no accounts)

| Feature | Status |
|---|---|
| Adaptive clock home screen, four timed themes | Implemented, unit-tested |
| Multiple named cooking timers (pause, resume, +1 min, cancel) | Implemented, unit-tested |
| Alarms survive screen-off, app kill and reboot | Implemented; needs device verification |
| Alarm sound + full-screen alert, simultaneous completions | Implemented; needs device verification |
| Persistent shopping list (English/Spanish, accent-aware duplicates) | Implemented, unit-tested |
| Settings: 12/24 h, language, theme preview, schedule, night brightness, idle return | Implemented, unit-tested |
| Night theme dims the real backlight | Implemented; needs device verification |
| Bilingual typed commands (timers, shopping) routed locally | Implemented, unit-tested |
| Gemini voice assistant (EN/ES, can set timers, edit the list, play songs) | Implemented, protocol unit-tested; needs a free API key and a phone test |
| Song requests via Spotify Free | Implemented; needs a phone test |
| Weather, lights, shared list | **Not connected** (phase 3); screens say so plainly |

See [CHANGELOG.md](CHANGELOG.md) for exactly what has been compiled and tested.

## Screens

| | |
|---|---|
| ![](docs/screenshots/01-home-morning.png) | ![](docs/screenshots/01-home-night.png) |
| ![](docs/screenshots/03-timers-evening.png) | ![](docs/screenshots/05-new-timer-day.png) |
| ![](docs/screenshots/06-shopping-morning.png) | ![](docs/screenshots/10-ringing-two-timers-night.png) |

These images are rendered at 960×480 by the app's **own drawing code** on the
JVM (`tools/preview`), with the same bundled font. They are design previews,
not emulator captures. Real emulator screenshots come from the
*Emulator screenshots* workflow.

## Install on a phone

1. Open the latest successful **Android build** run in the Actions tab.
2. Download the `echo-reborn-debug-apk` artifact and unzip it.
3. Install: `adb install -r app-debug.apk`, or copy the APK to the phone and
   open it (allow "install unknown apps" for your file manager).
4. Rotate to landscape. The app keeps the screen on while open.

Optional: to make it the home screen on a dedicated device,
`adb shell pm enable org.echoreborn.display/.HomeAlias`.

## Build

```bash
gradle :app:testDebugUnitTest :app:assembleDebug   # JDK 17, Android SDK 35
tools/preview/render.sh                             # JDK only: renders PNG previews
```

## Docs

- [Set up Gemini and Spotify](docs/SETUP-GEMINI-AND-MUSIC.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Testing and evidence](docs/TESTING.md)
- [Hardware plan (Echo Show 5)](docs/HARDWARE.md)
- [Integrations roadmap](docs/ROADMAP.md)
- [Third-party components](docs/DEPENDENCIES.md)

## Privacy

Everything is stored on the device. The only network use is the optional
Gemini assistant, and the microphone streams only while a conversation is open. Never commit API keys, household details, addresses or device
serial numbers to this public repository.
