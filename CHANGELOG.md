# Changelog

## Unreleased — performance and UX acceptance
- Day-one requirements: one-time paired recipe sharing, real Spotify account library and in-app background playback; not yet implemented.
- Lazy Android TTS initialization and teardown when leaving Cook; reduce now-playing progress redraw to 1 second, retain 500 ms for visible lyrics.
- Add read-only ADB performance sampling and parser regression tests; CI guards debug APK size at 5 MiB. Actual 1 GB device metrics remain unverified.

## 0.3.2 — recipe reader POC
- Cook navigation; large step text, ingredients, touch and Gemini recipe tools. Current recipe and progress kept locally.
- Temporary same-network browser recipe drop with PIN and explicit receive window; native shared-text import. No cloud project required.
- Android text-to-speech needs an installed language voice. Physical device and Wi-Fi transfer still need validation.

## 0.3.1 — first phone feedback (unreleased)

- Music shows observed Spotify media-session state rather than the requested song.
- User-granted notification access; no notification contents read. Session-targeted transport controls and line-synced LRCLIB lyrics, with honest unavailable states. No attempted background activity launch. Free Spotify search still requires manual selection/return where Spotify does not autoplay.
- Home Assistant REST lighting connection, explicit on/off, light entities only; configure Tapo and Tuya/Smart Life in HA separately. This is touch control first, not yet Gemini room-light tools.
- Tests added for timestamped lyrics, observed playback, lighting response parsing, and UI. Actual phone/household integration still unverified.

## 0.3.0 — Gemini and Spotify (unreleased)

### Added
- Gemini Live voice assistant: dependency-free WebSocket client, JSON codec,
  session protocol, bilingual system prompt, and tools for timers, shopping
  list, song requests and music controls. Tap-to-talk with transcripts,
  interruption, echo cancellation where available, audio ducking and automatic
  shut-off after silence.
- Spotify Free song requests via Android's play-from-search request, plus
  media-key controls; Music screen; offline "play X by Y" / "pon X de Y".
- Settings: Gemini API key (masked, private storage), Gemini model choice.
- 25 new unit tests (71 total), including a real WebSocket round-trip.

### Verification status
- **Tested (JVM):** protocol, tools, WebSocket client, parser, UI flows.
- **Type-checked only:** Android audio, permissions and Spotify hand-off.
- **Not yet run:** against the live Gemini API, on a phone, or with Spotify.

## 0.2.0 — Local MVP (unreleased)

### Added
- Custom-drawn 960×480 interface with the Jost typeface and line icons.
- Adaptive themes (morning limestone, daytime charcoal, evening tobacco, night)
  with configurable schedule, manual preview and real backlight dimming at night.
- Home: large clock, localised date, active timers, minimal five-item navigation.
- Named cooking timers: presets, custom names, pause/resume, +1 min, cancel;
  exact alarms, foreground alarm sound, full-screen alert; survive app kill and reboot.
- Persistent shopping list with accent-aware duplicate detection.
- Settings: 12/24 h, language (auto/English/Español), theme, schedule, night
  brightness, return-to-clock delay.
- Offline bilingual command parser and a typed-command test screen.
- Honest placeholder screens for music and lights.
- JVM preview renderer, manual emulator screenshot workflow, 46 unit tests.
- Docs: architecture, testing, hardware plan, roadmap, dependencies.

### Changed
- Build: Java 11 source level, release minification, lint report, unit tests in CI.

### Verification status
- **Implemented:** everything above.
- **Tested (JVM):** all `core/` logic and UI behaviour (46 tests pass).
- **Compiled:** core and preview renderer with JDK 21. The Android layer was
  type-checked against API stubs only; first real Android compile is the CI run.
- **Not yet run:** on an emulator or phone.
- **Not verified on hardware:** everything (Echo USB connection is blocked).

## 0.1.0
- Initial native Android bootstrap: fullscreen clock and four colour palettes.
