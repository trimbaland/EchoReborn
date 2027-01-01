# Testing and evidence

## Automated

| Suite | What it covers |
|---|---|
| `TimerBookTest` | Countdown rounding, duplicate names, pause/resume, extend, **simultaneous completions**, completion after the device was off, ordering, persistence round-trip, corrupt data |
| `ShoppingListTest` | Add/toggle/remove/clear, accent- and case-insensitive duplicates (ñ kept distinct), ordering, persistence |
| `ThemeTest` | Schedule boundaries, wrap past midnight, schedule validation, **WCAG contrast gate for every palette**, settings round-trip |
| `CommandParserTest` | The brief's example phrases plus English and Castilian Spanish variants, number words, durations, unknown input |
| `AppUiTest` | Drives the real UI by tapping drawn labels: navigation to every screen and back, preset and custom timers, ringing overlay Stop/+1, idle return (except a running countdown), shopping, settings, 12 h clock, typed commands |

| `RandomUseTest` | 60 seeded runs of 1,500 random taps, drags, phrases, clock jumps, devices, weather and player events. Nothing may throw, cover the video or miss a due timer. A failure names its seed |
| `EverydayTest` | Radio, reminders, hands-free alarms, recipes, rain on the clock, the list code, lights off and every setting, by touch and by voice |
| `RecipeTextTest` | Pasted recipes: websites, chats, notes, no headings, both languages, things that are not recipes; times in steps |
| `RainOutlookTest` | When rain starts and stops, gaps, traces, high odds without amounts, missing figures |
| `PhoneLinkTest`, `QrTest` | Encryption, wrong codes, replays, tampering, junk requests, idle connections, expiry; codes read back with zxing-cpp |
| `OddInputTest` | 60,000 jumbled phrases, 20,000 spoiled service replies, 40,000 damaged save files |
| `YouTubeTest`, `YouTubeScreensTest` | Song choice, playback rules, problems in plain words, the video never covered |
| `JsonTest` | Parsing/writing, escapes, Unicode, ordering |
| `WebSocketClientTest` | Real round-trip against an in-process server: handshake, 16-bit lengths, binary frames, ping/pong, fragmentation, close; refused upgrade does not leak the URL/key |
| `LiveSessionTest` | Gemini setup message shape, audio gating until set-up completes, transcripts, interruption flush, tool calls answered with ids, goAway, bad-key close reason |
| `HouseholdToolsTest` | Every assistant tool, ambiguous timer handling, Spotify missing, bad input |

Run: `tools/test/core-tests.sh` (JDK only) or `gradle :app:testDebugUnitTest`. CI publishes the HTML report as the
`reports` artifact.

## Rough treatment of the real app

`tools/android/stability_check.py` runs in every cloud build on an Android 11
emulator at 960x480, and fails the build if anything breaks. A script on the
build machine stands in for Gemini, so no key or account is involved.

Results of 23 December 2026, on the emulator's current build:

| Treated to | What must happen |
|---|---|
| Timer rings; Stop; no alarm sound set and level near zero; a pop-up open; app closed by Android | Heard every time, stopped by one tap, never hidden |
| Unexpected failures on the main and background threads, and while drawing | Back within seconds, timers intact, no endless loop |
| Clock moved two days and 56 years, both ways | Countdowns unchanged; a 15 second timer rang at 15 seconds |
| Video player killed for memory; low-memory warning | Clock carries on |
| Gemini: very short, long and cut-off answers, silence, refusal, dropped connection, a dozen quick opens and closes | Heard to the end or explained; microphone freed; wake word listening again |
| No network; leaving and returning 25 times; thousands of random touches with and without a video | No failure, nothing piling up |
| Overnight refresh | 99 MB back to 30 MB; skipped while a timer runs |

Idle on the clock used 0.2% of one emulator core, and the wake word listener 2 to
4%. An emulator on a fast computer says nothing about speed on the Echo.

**Actions → Android build → Run workflow** repeats it with 80,000 fresh random
touches and also tries YouTube.

## The phone page in a real browser

`tools/setup/phone-page.mjs` opens the page in Chromium as a phone would, on an
address the browser treats as insecure, and sends every form in both languages,
by scanned and by typed code, right and wrong.

## Saying "Hey Pepe" over the alarm

`tools/wake/train/alarm_test.py`, 56 synthetic voices speaking over the full-strength
chime in a simulated room, at Balanced:

| Chime, compared with the voice | Heard, 0.9.1 tune | Heard, old beeps | Set off by either alone, 15 min |
|---|---|---|---|
| Quieter | 89% | 91% | 0 |
| Louder | 62% | 75% | 0 |
| Four times louder | 57% | 64% | 0 |

With 56 tries, a gap of up to about 17 points can be chance, but the new tune was lower
in all three rows. The first two rounds ring quieter than this. A shorter rest, 2.2
seconds instead of 3.6, was heard 46% of the time in the last row. Measured on 31 December 2026 with two
voice models and the wake word model in the app. Earlier figures for the old beeps (78
to 94%) came from more voice models and a different test script.

The Echo's own microphone and speaker, a few centimetres apart, are the real test.

## Radio, with real broadcasters

On 23 December 2026 all eighteen names played something, on Android 11 and Android 15.
"Radio 3" reached BBC Radio 3, because the emulator is not on Spanish time, so RNE
Radio 3 is unproven. The stations were asked for by name rather than tapped.

Radio is the one kind of music the build machine can truly play. Each emulator
run looks up eighteen well-known stations in the real directory and plays them, and
says which address the sound came from. Broadcasters come and go, so this is
reported rather than required. The required checks use a station the machine
broadcasts itself, in MP3 and in the segmented form the BBC uses: dropped
connections, alarms, Pepe, thirty quick changes, and one stream open at a time.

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
5. Settings → Theme → Night: bright letters with the lights on, a dark screen a few seconds after they go off.
6. Airplane mode: everything above still works.

## Voice and music checks on a phone

1. Add a Gemini key in Settings. Tap the mic: "Set a pasta timer for 12 minutes"
   → a Pasta timer appears. "¿Cuánto le queda a la pasta?" → Spanish reply.
2. Interrupt Gemini mid-sentence by speaking: it stops and listens.
3. Stay silent for 20 s: the conversation closes and the mic indicator goes.
4. Enter a wrong key: the Ask screen says Gemini rejected it.
5. With Spotify Free installed: "play Wonderwall by Oasis". Note whether
   Spotify plays that exact song or a radio, and whether the display comes back.

## Not yet verified

- 0.5.0 and later on any real device. Recorded feedback names the Echo only up to about 0.3.7.
- Real resource numbers on 1 GB hardware.


## 19 Dec 2026: release gates for 1 GB hardware
Follow [day-one acceptance criteria](DAY-ONE-ACCEPTANCE.md). Previous broad
memory targets are replaced by the scenario-specific budgets there. Capture
read-only ADB memory (display **and** Spotify), system memory/swap, CPU and
frame snapshots with tools/perf/echo_perf.py, and use real-device repeated
interaction/soak tests for latency and stability. Run the parser fixture tests
with: cd tools/perf && python -m unittest -v. Missing data cannot pass a gate.
No physical hardware results exist for this update.

## YouTube player evidence (0.6.0, 23 December 2026)

Cloud emulator, Android 11, 960x480, system WebView 83 (from 2020). Run it again
with **Actions → Android build → Run workflow**; ordinary builds skip it.

| Checked | Result |
|---|---|
| YouTube's player loads in the app, is ready, and is the right size | Yes, 480x270 |
| The app identifies itself to YouTube as required (referrer) | Yes |
| A video plays | **Not shown.** YouTube answered "Sign in to confirm you're not a bot" |
| Same video in the build machine's current Chrome | Same refusal, so it is the data-centre address, not the app |
| YouTube's own message is visible in WebView 83 | No, the area stays black; current Chrome shows it |
| Memory (PSS), app and browser processes together | about 62 MB before, 232 MB with the player open, no video decoding |

A second attempt on another build machine the same day was not refused, but the
video only buffered, in the app and in Chrome alike. There, WebView 83 also drew
the player's spinner and progress dot in the wrong places, so an engine that old
is not good enough. The app now says so, from version 89 down.

### A real stream without YouTube

YouTube refuses build machines everywhere: Google's own player demo page answers
"error 150" from one too. So the check also swaps YouTube's script for a stand-in
(`tools/android/media/`) that feeds a 360p clip with sound through the same page,
player and controls, in the two formats YouTube uses, with memory filled until
about 405 MB is free. That is what owners of this Echo report with a
browser-based display running.

| Checked | Android 11, engine 83 | Android 15, engine 124 |
|---|---|---|
| VP9 and H.264 play with sound, seen on Music, Home and beside a recipe | 30 frames a second | 30 frames a second |
| Playing on with about 400 MB free | 15 minutes, 2 frames dropped | 3 minutes, none dropped |
| Timer pauses it and it carries on; quieter while Pepe talks; stops when the app is left | Yes | Yes |
| Memory squeezed further while playing | Still 30 frames a second with 98 MB free | Still 30 frames a second with 70 MB free |

This proves the app's side. It does not prove YouTube's own script, which uses more
memory than the stand-in, adverts, or the Echo's slower processor and its video
decoder.

An owner of the same Echo on LineageOS 18.1 v0.6 lists WebView 146 and density 195
([note.com](https://note.com/yuu17343294600/n/n93e13cd3edc2)). The checks use that density.

Playback, sound and smoothness on the Echo are therefore still unproven. The memory
figure is from a 64-bit emulator; the Echo's own must be measured (P1 to P3 in
[DAY-ONE-ACCEPTANCE.md](DAY-ONE-ACCEPTANCE.md)).
