# Third-party components

| Component | Use | Licence |
|---|---|---|
| Jost (Light, Regular, Medium), via `@fontsource/jost`, converted to TTF | Interface typeface, bundled in `assets/fonts` | SIL Open Font License 1.1 (`assets/fonts/OFL.txt`) |
| JUnit 4.13.2 | Unit tests only, not shipped | EPL 1.0 |
| actions/checkout, setup-java, upload-artifact; gradle/actions/setup-gradle | CI | MIT |
| ReactiveCircus/android-emulator-runner | Manual emulator screenshot workflow | Apache 2.0 |

External services (runtime, opt-in, configured on the device):

| Service | Use | Terms |
|---|---|---|
| Google Gemini API (Live) | Voice assistant | Google's Gemini API terms; free tier may use data to improve Google products |
| Spotify app (free account) | Music, via Android's play-from-search request | Spotify's terms; ads and on-demand limits apply |
| LRCLIB API | On-demand lyric lookup after selecting Lyrics; title, artist, album and duration only | Public API; identify app, observe rate limits and Retry-After; lyrics availability/rights vary |
| Home Assistant REST API | Read lights and explicitly turn a light on/off | User-configured instance; no third-party account credentials in repo |

The shipped APK has no third-party code dependencies.
