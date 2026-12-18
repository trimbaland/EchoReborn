# Changelog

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
