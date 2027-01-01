# Echo Reborn: day-one acceptance criteria
Owner feedback: 19 December 2026. Supersedes the temporary-per-transfer and Spotify-search handoff architecture. This is a product contract, not a claim that these features already pass.

## A. Pair once, send recipes
- A1. One-time setup on each household Android phone: discover/select Kitchen, authorize a pairing on the display, store a revocable credential securely on each side. Pairing has a short expiration only during initial setup. Subsequent delivery has no PIN/IP entry or manual receiver mode.
- A2. In ChatGPT/browser/notes, Android Share -> Echo Reborn -> Kitchen (remember last destination). Confirm only the recipe; if it is valid, send it. Device acknowledges the accepted recipe with a message identifier; do not say delivered before acknowledgement.
- A3. Use Android NSD/mDNS for discovery on the private network. Device identity is independent of IP. Discovery is not authentication; use authenticated encrypted transport with mutual trust established during one-time pairing (e.g. compare/scan pinned key fingerprint plus explicit approval). Never reuse the current plain HTTP PIN endpoint for permanent delivery. No router port forwarding. Pairing and revocation must work independently for two phones.
- A4. The saved pairing survives app restart, device reboot, IP changes and properly signed upgrades. If the target is offline, show pending/failed clearly, retry only with a bounded policy, and do not duplicate imports. If a recipe is active, queue or show an incoming notification instead of silently replacing the step.
- A5. Local large-text step, ingredients, read/repeat/previous/next, EN/ES and named timers. Current step is not dismissed by idle return or a completed alarm. No cloud account necessary for cooking already delivered. Keep direct sharing separate from optional authenticated off-LAN relay (e.g. Firebase); relay must not be required for same-network use.
- A6. Test two phones, two recipes, reboot, router IP change, expired/revoked credential, invalid/oversized recipe, interrupted transfer, duplicate request, active cook-along, network unavailable. Verify no repeated setup except deliberate revocation/reinstall.

## B. Music remains in Echo Reborn
*Since 23 December 2026 YouTube is the default and section P applies. This section only matters if Spotify is chosen.*
- B1. First connect Spotify once, using an authorized personal developer app/account. Do not store a client secret in the APK; use Spotify OAuth Authorization Code + PKCE where applicable and protect refresh tokens with Android Keystore. Automatically refresh, except revoked/expired authorization.
- B2. Evaluate official Spotify Android App Remote for in-app commands and player state; Spotify runs in the background as the audio engine, not a visible second app during daily use. Connect only while interacting with music, disconnect when idle/no music control is needed. Do not keep Spotify alive indefinitely just because the display is powered.
- B3. Use Web API GET /me/player/recently-played and /me/playlists to populate real account recents and playlists after login. Support search GET /search (currently max 10 per request for new development-mode integrations). Display just 3-4 playable recents and 2-3 playlists per page, plus a search affordance. Up to 30 recent unique track records and 20 playlist metadata entries cached locally; no stale/fake library represented as live. Avoid storing audio or duplicating Spotify's own cache. Respect provider rules on caching, attribution and images.
- B4. Tap a recent song, choose a playlist, or request 'Play Toxic by Britney Spears' in our UI. Resolve the chosen URI and dispatch to the background player. Acknowledge command sent only until real playback state matches; title, artist, album, progress, pause/next/previous and optional lyrics update from actual player state. An external-app launch during ordinary playback fails. Explicitly surface unavailable track/device/auth instead of launching Spotify or silently choosing a different song.
- B5. When searching, distinguish ambiguous results; return only actual provider data. Keep Spotify content out of Gemini inputs (provider restrictions on AI ingestion); interpret the user's request locally or pass only the original user request to the assistant; provider query and playback operate outside the model. No lyrics generated or invented; fetch only when asked and available under the relevant terms.
- B6. Spotify Premium required for new developer access and exact playback via Web API. As of Dec 2026, personal Development Mode is capped (one client ID per developer, up to five authorized users). User plans Premium in January. No purchases/account changes by the agent. Do not claim this integration is verified until authorized end-to-end playback works on phone and Echo.
- B7. If official Android Spotify app is too RAM-heavy or cannot reconnect silently on this ROM, stop and evaluate alternatives. Spotify Soloist is official headless playback for supported Linux/macOS/Windows, not officially Android; binaries expire after 90 days and require official updates. Music Assistant requires a host and is not a free cloud-hosted solution. Do not silently switch to unofficial/authentication-bypassing clients.
- B8. Test cold start after reboot, play from recents, playlists, exact voice request, next/previous and title/lyrics update, Spotify process restart, network loss, token renewal, ambiguous search, Free account restrictions, and no foreground Spotify activity after initial setup.

## C. Performance budget: actual 1 GB Echo Show 5
These initial numeric targets are engineering goals; tune only with measured physical-device evidence and explicitly explain changes. They are not current measured values. Measure on the target ROM; 1 GB is total device RAM, not app heap. Reserved/OS memory and zRAM matter. Report PSS (proportional set size, KiB), swap PSS, available RAM, CPU, frame durations separately for display and Spotify. Include Google services/voice/TTS overhead in total system headroom. Do not sum RSS.

| Metric | Initial target / gate |
|---|---|
| Debug APK storage budget | <= 5 MiB (CI gate; not a RAM measurement) |
| Echo Reborn idle PSS | <= 60 MiB after 10 min at clock |
| Echo Reborn active UI PSS | <= 100 MiB on music browsing, lyrics, cook or timer; measure Gemini separately |
| Echo Reborn + Spotify total PSS | <= 250 MiB while playing; provisional feasibility gate, verify background app/ROM |
| Available memory while playing + timers | >= 100 MiB sustained, no low-memory kill or swap growth trend |
| Idle CPU of Echo Reborn | <= 2% (Android dumpsys cpuinfo sample, one-core convention) |
| UI tap feedback | p95 <= 100 ms; warm local navigation p95 <= 300 ms (measure visible response, not network time) |
| Frames during actual touch navigation | p95 <= 33.3 ms; report refresh rate and jank, no continuous render loop |
| Cold launch to usable clock | <= 2 s target, measure separately from account/cloud responses |
| Media artwork | Maximum 128x128 decoded cover; max 12 small bitmaps (about 768 KiB RGBA pixels), no full-resolution caching |
| Network and background | No periodic catalog fetch at clock; refresh on music entry if stale; events for player; only visible progress tick; bounded retry/backoff |
| Stability | 8-hour real-device soak: no crash, low-memory kill, or sustained unexplained memory creep; no lost timers or cooking progress |

Command on Windows/Linux/macOS, from the repo, with connected target and its screen in selected scenario:

    python tools/perf/echo_perf.py --adb adb --scenario idle-home --samples 5 --interval 10 --out idle-home.json
    python tools/perf/echo_perf.py --adb adb --scenario music-playing --samples 5 --interval 10 --out music-playing.json

Use --serial only if multiple devices are connected; it is not stored in the report. The tool is read-only and gathers bounded snapshots. It does not press buttons, force-stop an app, delete data, or prove end-to-end latency. For local UI latency and cold launch, use recorded visible interaction (at least 20 repeated taps per transition), and optionally Android startup profiling/adb am start -W with a controlled cold start. Do not erase user's app data. Use identical device/ROM, test conditions, brightness, and content when comparing versions; compare to stock Alexa only when measurements on the stock device are possible, not by inference.

Physical scenarios: idle home after 10 minutes; music-browse; music-playing; lyrics; recipe; timer; voice; playing + recipe + running timer; soak start/end. Run offline/local controls and then realistic network. Phone and emulator reports are useful for regression but cannot pass physical hardware memory gates. Review actual Spotify background process output; a missing reading is unknown, not zero.

## D. API and device feasibility references (checked 19 Dec 2026)
- Spotify Android SDK: https://developer.spotify.com/personal/documentation/android
- Playback example: https://developer.spotify.com/personal/documentation/android/tutorials/getting-started
- SDK lifecycle: https://developer.spotify.com/personal/documentation/android/tutorials/application-lifecycle
- PKCE: https://developer.spotify.com/personal/documentation/web-api/concepts/authorization-code-pkce-flow
- Recently played: https://developer.spotify.com/personal/documentation/web-api/reference/get-recently-played
- Playlists: https://developer.spotify.com/personal/documentation/web-api/reference/get-a-list-of-current-users-playlists
- API changes: https://developer.spotify.com/personal/documentation/web-api/references/changes/february-2026
- Developer access: https://developer.spotify.com/blog/2026-02-06-update-on-developer-access-and-platform-security
- Soloist: https://developer.spotify.com/personal/documentation/soloist
- Android NSD: https://developer.android.com/reference/android/net/nsd/NsdManager
- Android Keystore: https://developer.android.com/privacy-and-security/keystore
- Android memory diagnostics: https://developer.android.com/tools/dumpsys

## E. Release evidence
A successful Gradle build and unit tests mean compile/logic evidence only. No third-party service or actual Echo claim without the account/device test. Current v0.3.2 telephone feedback: browser IP + repeated code and Spotify activity handoff fail A1/A2 and B4; account recents absent. Do not release a 'complete' replacement until these failings are fixed. Stable app signing and update-data retention need resolving before a permanent household install.

## F. Jarvis voice acceptance (P0)
- F1: local "Jarvis" detection after one-time Picovoice AccessKey setup; no cloud mic stream until wake. Enable/disable from settings. Default off. No microphone competition with Gemini; only foreground display. A valid key and SDK licence terms are needed.
- F2: overlay above current screen; immediately indicate activation, display input and output transcription, distinct listening/speaking/error, automatically dismiss after audible speech drains. Preserve underlying screen and controls; block tap-through; alarms take priority.
- F3: answer English and Spanish questions with natural Gemini Charon voice; recipe steps, timers and existing tools. Check tool results honestly. Verify the current Gemini model supports the speech configuration.
- F4: test wake + immediate sentence with/without music, on actual Echo; handoff gap may lose first syllable, so wait for listening indication if needed. Report latency, missed wake and false triggers. No claims until both account and device tests. Verify detector RAM, idle CPU, 5 MiB APK gate, and far-field mic/AEC on this ROM. No periodic animation.

## G. S24 field feedback (0.3.3)
- G1: spoken response cuts out after ~1s. Regression: single-turn NO_INTERRUPTION, mic gated on first answer, preserve PCM through close/GoAway, partial writes continue; test long English/Spanish answers with speaker at usual volume and music active. Manual stop remains immediate.
- G2: Picovoice requires unavailable enterprise email for owner; removed. Experimental enrolled local keyword matcher (3 samples per person, pause after Jarvis) is only an interim evaluation. No external wake account, no raw recording persistence; delete features in settings. Measure missed/false activations, especially during music and kitchen sounds. Do not claim reliable wake until field validation.
- G3: ordinary Spotify launch is a failure. No implicit external activity in normal requests. Background MediaSession playFromSearch only when explicitly advertised; neither dispatch nor search is confirmed playback. Spotify Premium OAuth/catalog/Connect remains release-blocking. Lyrics match verified title, artist and duration (album when duration absent); exact then bounded search, explicit failure and retry; test Toxic and multiple skips after access grant. Respect rights and provider terms.

## H. S24 field feedback (0.3.4)
- H1: owner's test confirms the full spoken answer now plays, but needs follow-ups. Keep the same Gemini socket for 8 seconds after real playback drain + echo tail, preserve context, show follow-up state, support serial questions and close on silence, alarm, background, manual stop, server close or hard session limit. Bound an extension for speech starting near the deadline. Test English/Spanish, speaker echo, a question begun near timeout, multiple turns, and no further speech.
- H2: automatic training stalled at first sample. Explicit per-sample capture window with actual mic level feedback, retry and cancellation; raw audio never persisted. No account. Target phone must confirm 3 samples, actual wake recognition and false positives; synthetic audio alone is not evidence of success.
- H3: saved town (not street address or GPS) editable in Settings. Current weather, 15-minute rain forecast, hourly precipitation probability, sunrise/sunset and current city time via bounded on-demand Open-Meteo HTTPS calls; no repeated fetches at clock. Do not guess the weather or city when ambiguous; rain forecast is not live radar. Test a configured UK town, Spanish questions, local defaults, another city (Brazil has multiple zones), network off, midnight/DST and ambiguous names. Mocked API tests do not prove provider reachability on phone.

## I. S24 field feedback (0.3.5)
- I1: Local time must work with no town or network, using the system clock and timezone, including DST. Country name aliases in English/Spanish use the offline IANA country-zone index; only ask for a city if current offsets differ or geocoding is ambiguous. UK includes England, Scotland, Wales, Northern Ireland (Europe/London); overseas territories separate. Test winter/summer and UK/Brazil.
- I2: Optional household-only packaging injects a town-centre profile offline, never in public Git, never a street/GPS fix. Persist it once; edits must survive correctly signed updates. Use it directly for weather queries here and matching aliases. Weather network reachability remains physical acceptance.
- I3: Wake misses after successful enrolment. Shared noise-corrected extraction with pre-roll, adaptive gate, two-example matching and adjustable sensitivity. Test-only feedback does not stream to Gemini. New feature format requires retraining once. Synthetic bench covers 12 controlled level/rate/noise variations and five negative phrases, not a measure of actual far-field recall. Real S24 and 1 GB Echo positives/false positives remain release gates.
- I4: Owner approves a private stable key. Generic APK builds/test artifacts contain neither key nor private profile. Use official zipalign before apksigner; verify and record public certificate fingerprint. Future personalized APKs must use the same key and increasing versionCode. First transition from old debug signer requires reinstall; subsequent correctly signed versions retain setup. Private recovery material must not be committed or logged.

## J. Echo display feedback (0.3.7)
- J1: photo shows a faint padlock on a pale background. No padlock is drawn by AppUi; capture native Android screenshot vs photo, and try power-off/rest. This is a possible LCD retention/driver issue, not diagnosed by the photo alone. No firmware modification.
- J2: idle home shifts the whole content by up to 3 logical px each axis every five minutes using monotonic time and existing redraws; backgrounds stay opaque, touch targets shift with content, gesture freezes offset. No animation, no new runtime dependencies or polling. Display care enabled by default, can be turned off.
- J3: after 5 minutes idle home, request window-local cap on brightness (day: <= 25%, half the saved system setting; night: half configured night brightness, bounded by 1%). Active/paused timers, alarms, cooking, other screens and a live conversation are exempt. Actual auto-brightness/backlight behavior varies by ROM. Optional Night screen Blank after 10 min while night theme active; no Android suspend, minimum requested brightness 1% and opaque black. Wake by touch (first gesture consumed), accepted Jarvis activation, alarms, or morning theme. Default Clock. A real successful hotword remains a field gate.
- J4: verify physical brightness and visibility, touch after blank and alarms with/without music, 8h care soak; no claim to repair existing LCD retention. If low brightness suspends backlight on specific ROM, verify touch and wake separately. Spotify missing-player screen has explicit official Play Store install action and accurate failure when store absent; no bundled third-party APK or implicit external playback.

## K. Echo feedback (0.3.8 — Pepe)
- K1: owner confirmed Ask hears and answers on the Echo, but Jarvis almost never heard. Replace the enrolled matcher and use the same VOICE_COMMUNICATION input as Ask. No enrollment; local wake detection only.
- K2: initial model gate 49/54 synthetic held-out positives, 8/162 held-out negatives triggered at balanced threshold. These are clip results, not measured real household recall or false wakes/hour.
- K3: test both household voices, five attempts each at normal distances, quiet and music; record actual detection count, RMS, threshold and false trigger frequency. Validate hands-free handoff, latency and test session isolation.
- K4: per-ABI packages below 5 MiB; measure actual Echo PSS/CPU/soak before readiness. Preserve private stable signing and established settings, reset new engine sensitivity to Balanced.

## L. 0.3.9 Android initialization repair
- L1: v0.3.8 user reports an IllegalStateException before wake recognition. Upstream mel TFLite defaults to [1,1]; Java eagerly allocates before resize. Patch the exact checksum-verified model to [1,1760], verify same values as the original resized graph.
- L2: pin delivered head and run 48 frames through Android native TFLite with Python reference scores; reopen and close. Emulator is not a physical microphone/hardware validation.
- L3: distinguish startup, recording and inference error stages. Physical device must reach Ready and show live RMS + Pepe score; verify both users and background music.

## M. 0.4.1 household feedback
- M1: Keep the working Pepe binary/head and immediate rearm. Field-test "Pepe", "Hey Pepe", "Hi Pepe", "Hola Pepe", "Oye Pepe" at usual distance; name remains acoustic trigger. Extended greetings are not separate tested wake-word models.
- M2: Explicit named thank-you, farewell, that's-all, stop-listening variants EN/ES dismiss ONLY during active listening. Never interpret stop music, cancel timer, or a full unrelated request as dismissal. Test streamed and typed input, 10 repeat cycles.
- M3: Spotify personal developer app, PKCE custom-scheme redirect, random state, encrypted token/verifier at rest, no client secret. Select the Echo's Connect player explicitly; no sending commands to unspecified active device. Recents, playlists and searches metadata bounded; account/API records never sent to AI. One-time player setup is allowed, ordinary playback must stay in UI. Test Premium authorized account on Echo and S24; token renewal, logout, unavailable player, wrong track search, playback, skips, lyrics, memory. No auth test credentials in repository.
- M4: Owner needs standalone, no separate always-on bridge. Google Home SDK requires working Google Play Services, compatible OS, SDK access, private OAuth client and test user. Verify GMS/Play Store/Home/browser packages on physical Echo and Google account sign-in, link Tapo and Smart Life in Google Home on phone and individually test controls. Installed packages do not prove functional GMS. If GMS is incompatible, assess direct vendor support by exact bulb models without assuming a host. Existing optional HA named-light voice calls only report confirmed state; no claim they control user's lights without setup.

## N. 0.4.2 household feedback
- N1: explicit voice tool for playlist, genre, mood and occasion requests; real Spotify playlist search and context playback on selected player, own playlist match first. Require meaningful title tokens, do not guess unrelated playlists. Touch library search shows tracks plus playlists. No external playback activity; Spotify Premium/API authorization/player remain prerequisites. Test Spanish guitar, chill house, Christmas, named personal playlist and song on Echo.
- N2: Quick Controls on home and bilingual assistant tools for relative, absolute and read-only local media volume; mute/unmute. Report measured Android stream steps, not a fictitious exact percentage. No alteration of alarm stream. Test with music and voice at physical device, including low/zero and maximum.
- N3: persistent manual backlight and adaptive brightness. Use actual Android light sensor when it provides readings; otherwise schedule fallback. Debounced/quantized requests, no new polling or dependencies. Preserve idle display care and ringing visibility. Test sensor covered/exposed or no sensor, manual override, re-enable Auto, restart, night, alarm and both languages. ROM may not honor window brightness requests.
- N4: household Google Home device linking is useful but separate from granting the custom app OAuth permissions. Check hardware and account compatibility before introducing the SDK on 1 GB device. No additional always-on host assumed, no claim light control is already implemented for Tapo/Smart Life.

## O. 0.5.0 field checks (all open until done on the Echo)
- O1: Wake. Both household voices, ten tries each of "Oye Pepe" and "Hey Pepe" at the usual distance: quiet, music playing, tap running. Then an evening of normal use, counting false wakes. Record sensitivity and the installed version from Settings.
- O2: Dismissal. "Thanks", "gracias", "that's all", "ya está" close it; "thanks, and set a timer" does not. Two people talking in the follow-up window should end it, not start a conversation. A finished timer or light command closes by itself.
- O3: Devices. Connect Tapo and Smart Life; both appear together. Switch one bulb and one plug from each by touch and voice in both languages; change one in its own app and see it update. Unplug one and see "Offline" without losing the rest.
- O4: Home. Pause music from the clock; weather still opens; shopping list and recipe reached through Kitchen and back.

## P. 0.6.0 YouTube (all open until done on the Echo)
- P-1, before installing anything: in the Echo's own browser play a music video on youtube.com for three minutes. It normally uses the same video engine as the app. Note stutter and sound.
- P0: Check this Echo must show a video engine of 90 or later. Then, before any setup, Music → Try a video first. Let it play for two minutes with sound, then open a recipe and set a timer. Note stutter, and the free memory shown in Check this Echo while it plays.
- P1: Plays at all. Note the "Video engine" version from Devices → Other options → Check this Echo. Ask for five songs, two of them Spanish. Each must be the right song and recording, with sound, within about 8 seconds.
- P2: Memory. With a video playing, open a recipe and a timer and talk to Pepe. The clock must not restart and the video must not vanish. Record app and WebView memory with tools/perf/echo_perf.py; the 1 GB device may be short.
- P3: Smoothness. Watch for stutter while lyrics scroll. If the video struggles, note whether sound also breaks up.
- P4: A timer rings during a song: music stops, the alarm is clear, the video is hidden; dismiss it and the song carries on. Also during an advert.
- P5: Wake word while a song plays at normal volume, ten tries.
- P6: Pause for more than ten minutes, then "Carry on"; Wi-Fi off and on; key removed; the daily search limit message.
- P7: Adverts are left alone and can be skipped by touch at each size.

## Q. 0.6.1 stability (all open until done on the Echo)
- Q1: Set a timer and unplug the Echo for a minute. After it starts, the timer rings, late but once.
- Q2: Timer sound is loud enough from the next room with media volume at zero.
- Q3: Ask Pepe something long and switch the router off mid-answer. It gives up within about 15 seconds and the wake word works again once Wi-Fi is back.
- Q4: Leave it running for a week. Note free memory each morning and anything under "Last problem" in Check this Echo.

## R. 0.7.0 everyday use (all open until done on the Echo)
- R1: Radio, before any key is set up: Music → Live radio, one Spanish and one British station, five minutes each. Sound throughout, clock and timers still quick. Then an hour while cooking.
- R2: Pull the router's plug for a minute while the radio plays. It comes back by itself.
- R3: Set up from your phone, from both household phones. The camera reads the code at arm's length in daylight and at night. Both list codes too, with a long list.
- R4: Paste three recipes from sites you use. Nothing missing or in the wrong place. Ask Pepe for two, one in each language, and check them before cooking.
- R5: Let a timer ring with wet hands. "Hey Pepe" stops it from across the kitchen, ten tries; note how many needed repeating. It must never stop by itself.
- R6: The chime is pleasant close by, starts gently, and by its third round (14 seconds) is loud enough from the next room.
- R7: "Rain in about…" against the window for a week, in the UK and in Spain. The quarter-hour forecast is finer in the UK than in south-east Spain.
- R8: A reminder for tomorrow survives a night and a power cut.

## S. 0.8.1 sound choice (all open until done on the Echo)
- S1: With a familiar song playing, Settings → Music → Sound. Compare Original, Fuller and Clearer at 30%, 60% and 100% volume. Each must differ, with no crackle, pumping or lag behind the picture. Record which is preferred.
- S2: While it plays, `adb shell dumpsys media.audio_flinger` shows the effect on the output in use, and processor use with it on and off.
- S3: Ten tries of the wake word and one timer alarm with the preferred sound on. No worse than with Original.

## T. 0.8.4 night and the light sensor (all open until done on the Echo)
- T1: Devices → Other options → Check this Echo shows a light sensor. Note the lux with the kitchen lights on, with only a lamp or a hallway light, and with everything off. If "on" is under 8 or "off" over 3, change the two levels in `RoomLight`.
- T2: After 22:00 (or Settings → Theme → Night) with the lights on, the clock is readable from across the kitchen, also after five minutes untouched.
- T3: Lights off: it goes dark within about ten seconds and does not light up the room, yet can be read close to. Lights on: readable at once. No flicker in between, or when someone walks past.

## U. 0.8.7 music while Pepe listens (all open until done on the Echo)
Background: [LineageOS for the Echo Show 5, 2026.10.4](https://github.com/jxlarrea/lineageos-echo-kiosk-satellite/releases/tag/cronos-2026.10.4) describes music going tinny, warbling and quieter whenever the microphone opens as a voice call. [techo5 issue 304](https://github.com/HuskerMinion/techo5/issues/304) describes scratchy speech after the amplifier's gain was changed while running, cured by a restart. The second would not be cured by this change.
- U1: Restart the Echo first. Play a familiar song at 60% with Pepe on. Settings → Pepe → Set up → Microphone input: Standard, Plain, then Call, ten seconds each. Note which sound full and which thin or quiet. `adb logcat -s EchoRebornMic` says which input is really open.
- U2: With Standard, the owner's own case: ask for a song, raise the volume with the button on top, say "Hey Pepe, turn it down", then "turn it up". No scratching during or after. Ten times.
- U3: "Hey Pepe" ten times each at 50%, 70% and 100% volume, from the usual distance, with Standard and then Plain. Count the tries heard. The music must never dip unless Pepe is really listening.
- U4: Ask Pepe a question in both languages, in the quiet and over music: he understands as well as before.
- U5: The microphone button on top, off for a minute and on again: Pepe hears at once, and the log ends on the chosen input.
- U6: If it ever sounds scratchy, before restarting anything save: `adb shell dumpsys audio`, `adb shell dumpsys media.audio_flinger`, `adb logcat -d`, and as root `adb shell tinymix`. Then try, in this order, and note what cures it: turn Pepe off in Settings; stop the music for ten seconds; restart the Echo.

## V. 0.8.9 local knowledge (all open until done on the Echo)
- V1: Set Walks start from. Ask in both languages when three shops you know close, and how long the walk to two places you know takes. Compare with the doors and your own walk. Note the seconds from the question to the answer (goal under 6).
- V2: Ask about a shop whose hours are not on the map, and about today when it is a holiday: Pepe says what he does not know.
- V3: "What's on at the cinema tonight?" With a free key he explains that Google needs billing; with billing on, compare two film times with the cinema's own page.
- V4: Weather, timers and music still answer as before.

## W. 0.9.0 saved playlists (all open until done on the Echo)
- W1: "Hey Pepe, play some chill house", then "save this playlist as chill house". Restart the app. "Play my chill house playlist" plays songs from the same playlist, in another order.
- W2: The same in Spanish, and a playlist saved in one language asked for in the other.
- W3: Add a public playlist from a phone with Music → Playlists → Add a link. A private one, and a "My Mix", are refused with a clear reason.
- W4: Ask to save while a single song plays, and while the radio plays: Pepe explains, and nothing is saved.
- W5: Note how long a saved playlist of 200 songs takes to start.
- W6: Install the arm64 build on an Android phone, link it once from Settings, then share a playlist from the YouTube app. Time it from Share to Saved. Share single songs from YouTube and YouTube Music: Play now and Add to favourites. Then do A6: two phones, restart the Echo, give it another address in the router, unlink one phone and check that only the other still works.

## X. 0.9.2 hearing over music (all open until done on the Echo)
- X1: Play a song at the usual volume. Settings → Pepe → Set up → Measure hearing over music, and nobody talks for 20 seconds. Keep the numbers shown (also `adb logcat -d -s EchoRebornMic`). Repeat one step from the loudest. How to read them: "ch0" is how loud the music is at the microphone, out of 32767; "cut off" above 1% means it is overloaded, so quieter music or another input is needed; "removes" is how much of the music a second microphone, or the speaker's own signal if x4 offers it, could take away. 10 dB or more there would justify building a canceller. "same" means Android gives one microphone twice.
- X2: "Hey Pepe" ten times each at 40%, 60%, 80% and 100% volume, in an ordinary voice from the usual distance, with Settings → Music → Loud music on Pepe can hear me. Count the tries heard.
- X3: An evening of songs with singing, in both languages: count wakes nobody asked for. The music must not dip by itself at all since 0.9.4; if it does, note the time and the song.
- X5: Above 70% the music stays as loud as at 70%, using the buttons on top, the screen and Pepe; No limit brings it back at once. Alarms are as loud as before.
- X4: Ten tries in the quiet and ten with the tap running: no worse than before.

## Y. 0.9.3 Pepe keeps his own voice (all open until done on the Echo)
- Y1: Ten questions in each language, and five commands. He answers all of them as the same man, and none is cut off and read again for no reason (`adb logcat -d -s EchoRebornVoice` shows the height of each answer in Hz; "voice changed" marks one that was stopped).
- Y2: An evening with songs playing, in both languages. He never reads out or sings lyrics, and never speaks as anybody else. If he does, note the time and keep that log: it says whether the change was noticed. It holds no words.
- Y3: "How do you say good morning, where is the station, in Spanish?" The Spanish is said by the Spanish voice or the English one, never a third.
- Y4: Read a recipe aloud in Spanish from the recipe screen: a voice from Spain, or a message that there is none.
- Y5 (0.9.5): Ask one question in English and one in Spanish, twice. From the second time on, both voices are equally loud from the first word, with no crackle on loud syllables. `EchoRebornVoice` shows each voice's own level in dB before it is raised; -30 or lower means it needs more than the 10 dB allowed.

## Z. 0.9.4 shouting, and music that dims by itself (all open until done on the Echo)
- Z1: "Hey Pepe" ten times in an ordinary voice and ten times shouted, from the usual distance, first in the quiet and then over music. Count each. Then save `adb logcat -d -s EchoRebornPepe EchoRebornMic`. "missed" lines give the score, the loudest sample out of 32768 and how much was cut off: a high "cut off" means the shout overloads the microphone; a low peak means the microphone is being turned down by something else.
- Z2: Two hours of music and ordinary kitchen talk. Count wakes nobody asked for, and compare with 0.9.2.
- Z3: Change radio station twenty times quickly: each one plays, and only the last is heard.

## AA. 0.9.5 the music taken out of what Pepe hears (all open until done on the Echo)
- AA1: Once: `adb shell appops set org.echoreborn.display PROJECT_MEDIA allow`, then open the app. Settings → Pepe → Set up shows "Take music out of what he hears: on", also after a restart of the Echo, and no question appears.
- AA2: Play a song for half a minute, then Measure hearing over music. Keep the numbers. "own sound: removes N dB": 10 or more is good; under 5, or "not lined up", means it is not working and the log is needed: `adb logcat -d -s EchoRebornCopy EchoRebornMic EchoRebornPepe`.
- AA3: "Hey Pepe" ten times in an ordinary voice at 40%, 60% and 80% volume, with the setting on and then off. Count each.
- AA4: The music sounds the same with the setting on and off: no scratching, gaps or change of loudness. If it does not, leave it off and keep `adb shell dumpsys media.audio_flinger`.
- AA5: An hour of music: no stutter in the video, and `adb shell top -n 1 -m 5` with the setting on and off.
- AA6: 0.9.6: without the permission, a song brings up "Pepe struggles to hear you over music" within half a minute. Turn on, Start now; Settings → Pepe then shows Ready.
