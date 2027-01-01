# Echo Reborn

A calm, lightweight Android smart display for the kitchen, designed first for
the **Amazon Echo Show 5 (2nd gen, 960×480)** running a custom Android 11 ROM.
It also runs on any Android 8+ phone in landscape for testing.

![Home, evening theme with timers](docs/screenshots/02-home-evening-with-timers.png)

## What works today

Built and tested on emulators. Nothing from 0.5.0 on has been reported working on the Echo yet. Picking this up? Start with [docs/HANDOVER.md](docs/HANDOVER.md).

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
| Gemini voice assistant (EN/ES, can set timers, edit the list, play songs) | Implemented; earlier versions answered aloud on the owner's phone and Echo. Needs a free API key |
| Music | Any song by voice or search through YouTube's official player, with synchronised lyrics; free, needs one search key ([setup](docs/SETUP-GEMINI-AND-MUSIC.md)). Unit-tested; needs the real Echo. Spotify optional |
| Radio | Free live stations by name, no key or account; plays, reconnects and gives way to alarms and Pepe on an Android 11 emulator; needs the real Echo |
| Reminders | At a time of day, once or repeating (daily, chosen days, every other week); unit-tested |
| Favourites | A heart on any YouTube song; "play my favourites"; unit-tested |
| Playlists | Save the YouTube playlist that is playing, or a link from a phone, under a name; "play my chill house playlist"; unit-tested |
| Recipes | From Pepe, or any recipe pasted on a phone; step timers and ingredients to the shopping list ([how](docs/RECIPES.md)). |
| Share from a phone | Link an Android phone once, then Share in YouTube, a browser or notes sends songs, playlists, recipes and shopping straight to the display; tested over a local socket, needs real phones |
| Set up from a phone | Scan a code, paste keys and logins; encrypted with the code on the screen |
| Lights and plugs | Smart Life and Tapo in one list, by touch and voice, no hub; protocol-tested, needs real devices ([setup](docs/SETUP-LIGHTS.md)) |
| News | Ask Pepe for the headlines, from the UK or Spain; no key |
| Weather | Forecast, and when rain starts or stops, from Open-Meteo; no key |
| Shopping list on phones | Add to it or take a copy by scanning a code; it does not stay in step |

See [CHANGELOG.md](CHANGELOG.md) for exactly what has been compiled and tested.

## Current product contract

[Day-one acceptance criteria](docs/DAY-ONE-ACCEPTANCE.md) define the one-time pairing, in-app music, physical 1 GB memory and latency requirements. Successful Android CI is not hardware validation. See [AGENTS.md](AGENTS.md) for persistent engineering instructions.

## Screens

| | |
|---|---|
| ![](docs/screenshots/01-home-morning.png) | ![](docs/screenshots/01-home-night.png) |
| ![](docs/screenshots/21-youtube-home-day.png) | ![](docs/screenshots/11-devices-demo-day.png) |
| ![](docs/screenshots/30-home-rain-reminder.png) | ![](docs/screenshots/34-set-up.png) |
| ![](docs/screenshots/33-recipe-ingredients.png) | ![](docs/screenshots/33-recipe-step.png) |
| ![](docs/screenshots/32-radio.png) | ![](docs/screenshots/35-shopping-code.png) |
| ![](docs/screenshots/21-youtube-playing-day.png) | ![](docs/screenshots/22-docked-recipe.png) |
| ![](docs/screenshots/03-timers-evening.png) | ![](docs/screenshots/05-new-timer-day.png) |
| ![](docs/screenshots/06-shopping-morning.png) | ![](docs/screenshots/10-ringing-two-timers-night.png) |

These images are rendered at 960×480 by the app's **own drawing code** on the
JVM (`tools/preview`), with the same bundled font. They are design previews,
not emulator captures; the coloured block marks where YouTube's player sits. Real emulator screenshots come from the
*Emulator screenshots* workflow.

## Install on a phone

1. Open the [Releases page](https://github.com/trimbaland/EchoReborn/releases) on
   the phone and download the file ending in `64bit.apk`.
2. Open it, and allow your browser to install apps when Android asks.
3. It installs over household versions from 0.3.6 on and keeps their settings. If
   Android reports a conflict, the old one is a test build signed with another key;
   removing it erases its settings.
4. Rotate to landscape. The app keeps the screen on while open.

Optional: to make it the home screen on a dedicated device,
`adb shell pm enable org.echoreborn.display/.HomeAlias`.

## Build

```bash
tools/test/core-tests.sh                            # JDK only: all unit tests
gradle :app:testDebugUnitTest :app:assembleDebug   # JDK 17, Android SDK 35
tools/preview/render.sh                             # JDK only: renders PNG previews
```

## Docs

- [Handover: current state and next steps](docs/HANDOVER.md)
- [Set up Gemini and music](docs/SETUP-GEMINI-AND-MUSIC.md)
- [Connect lights and plugs](docs/SETUP-LIGHTS.md)
- [Day-one acceptance and performance budgets](docs/DAY-ONE-ACCEPTANCE.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Testing and evidence](docs/TESTING.md)
- [Hardware plan (Echo Show 5)](docs/HARDWARE.md)
- [Integrations roadmap](docs/ROADMAP.md)
- [Third-party components](docs/DEPENDENCIES.md)

## Privacy

Local timers, shopping data and recipe progress are stored on the device. Optional network features include Gemini voice, YouTube search and playback, lyrics lookup (LRCLIB), Spotify if chosen, configured Home Assistant and explicitly opened recipe transfer. The microphone streams only while a conversation is open. The page for phones is open only while its code is on the screen, and what is sent to it is encrypted with that code. Radio looks stations up in the public radio-browser.info directory. Never commit API keys, household details, addresses or device
serial numbers to this public repository.
