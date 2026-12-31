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
| YouTube IFrame player and Data API v3 | Default music source, loaded from YouTube in the system WebView | YouTube API Services Terms: adverts, visible player, 100 searches a day; nothing bundled |
| Spotify app (optional) | Music, via Android's play-from-search request | Spotify's terms; ads and on-demand limits apply |
| LRCLIB API | On-demand lyric lookup after selecting Lyrics; title, artist, album and duration only | Public API; identify app, observe rate limits and Retry-After; lyrics availability/rights vary |
| BBC News, Sky News, El País and El Mundo RSS feeds | Headlines when somebody asks Pepe for the news; no key, nothing sent but the request | Each publisher's feed terms; personal use, name the newsroom |
| Home Assistant REST API | Read lights and explicitly turn a light on/off | User-configured instance; no third-party account credentials in repo |

Experimental Pepe wake detection adds TensorFlow Lite 2.14.0 (Apache 2.0) and openWakeWord v0.5.1 speech features. See tools/wake/README.md for the training benchmark and runtime rationale. A single ABI per APK protects the 5 MiB storage cap. Physical PSS and idle CPU are unmeasured.
