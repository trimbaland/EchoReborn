# Testing and evidence

## Automated

| Suite | What it covers |
|---|---|
| `TimerBookTest` | Countdown rounding, duplicate names, pause/resume, extend, **simultaneous completions**, completion after the device was off, ordering, persistence round-trip, corrupt data |
| `ShoppingListTest` | Add/toggle/remove/clear, accent- and case-insensitive duplicates (ñ kept distinct), ordering, persistence |
| `ThemeTest` | Schedule boundaries, wrap past midnight, schedule validation, **WCAG contrast gate for every palette**, settings round-trip |
| `CommandParserTest` | The brief's example phrases plus English and Castilian Spanish variants, number words, durations, unknown input |
| `AppUiTest` | Drives the real UI by tapping drawn labels: navigation to every screen and back, preset and custom timers, ringing overlay Stop/+1, idle return (except a running countdown), shopping, settings, 12 h clock, typed commands |

Run: `gradle :app:testDebugUnitTest`. CI publishes the HTML report as the
`reports` artifact.

## Visual

- `tools/preview/render.sh` renders every screen at 960×480 through the real
  drawing code (`design-previews-960x480` artifact in CI).
- The **Emulator screenshots** workflow (manual) boots an Android 11 x86_64
  emulator at 960×480/160 dpi, captures every screen, force-stops the app to
  check persistence, completes a timer with the app in the background and the
  screen off, and records `meminfo`, `top` and `gfxinfo`.

## Manual checks on a phone

1. Start Pasta (12 min) and Eggs (7 min). Lock the phone. Eggs must ring on time
   with the screen off; Stop from the notification or the screen.
2. Start two 1-minute timers together: one alert lists both names.
3. Start a timer, swipe the app away, reopen: the countdown is unchanged.
4. Start a 3-minute timer, reboot: it rings (or rings immediately if it ended
   during boot).
5. Settings → Theme → Night: the screen visibly dims. Auto restores brightness.
6. Airplane mode: everything above still works.

## Not yet verified

- Behaviour on the Echo Show 5 itself (display, touch, speaker, brightness).
- Real resource numbers on 1 GB hardware (targets: <20 MB APK, <100 MB idle
  RAM, <2% idle CPU).
