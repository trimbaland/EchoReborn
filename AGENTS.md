# Echo Reborn engineering instructions

## Product contract (owner feedback, 19 December 2026)
- This is a day-to-day bilingual kitchen display on a 1 GB Echo Show 5, not a launcher for other apps. The 960x480 screen and actual device are the baseline; an S24 test is not evidence of Echo performance.
- One-time setup is a P0 requirement. After pairing, both household phones should be able to share a recipe to the display without IP addresses, repeated codes, or opening a temporary receiver. Protect/revoke paired devices; do not trade security for convenience.
- Music P0: real connected-account recent tracks, playlists, search, now playing, play/pause/skip, and available lyrics in our own interface. Switching to a provider's app for *ordinary playback* is a failing acceptance test, not a finished feature. One-time provider authorization is acceptable.
- Local timers, recipes and basic controls remain useful with no internet. Lights (Tapo and Smart Life) and bilingual English/Spanish Gemini questions are also P0.
- Never present fake player state, fixture music, placeholder controls, simulated devices or guessed lyrics as real. Demo/preview data must be explicitly marked and never shipped as an authenticated household library.
- Keep the original restrained visual design, large tap targets and time of day themes. Limit the amount of content visible on each screen.

## Architecture and performance
- Keep native Java, one custom-drawn View, Android-free core models, no WebView or heavy framework on the display. Add a runtime dependency only when necessary, documented with size and measured impact; an official small provider SDK may qualify. Do not duplicate the audio decoder/cache.
- Lazy-initialize voice, TTS, music and recipe network integrations. Disconnect/close on inactivity or when no longer needed. No perpetual high-frequency polling or background animation. TTL and bound all lists, network responses, artwork decode size, memory cache and disk cache. No speculative prefetch of entire provider libraries.
- Measure the app **and provider processes** plus system available RAM/swap and frame timing. APK bytes do not measure RAM. The performance targets and scenarios in docs/DAY-ONE-ACCEPTANCE.md are release gates, not achieved claims. Use tools/perf/echo_perf.py and record device/ROM and test scenario.
- Do not report readiness on build/unit tests alone. Test the actual Echo, idle/playing/cook/timers/voice, with a continuous soak. If only phone or emulator measurements exist, clearly label them and keep hardware gates open.
- Keep credentials, pairing keys and signing keys out of public Git, screenshots, test fixtures and logs. Use PKCE and protected token storage as applicable. Do not purchase services, create accounts or publish releases without the owner. Stable signing is required before expecting configuration to survive APK updates. The owner has approved a permanent private signing key; use the same certificate in each subsequent delivered household APK, never put private material or personalized APKs in public Git.

## Working procedure
- Preserve existing work and branch boundaries. Make small reviewable changes. Do not merge main or publish a release unless asked.
- Read docs/DAY-ONE-ACCEPTANCE.md before changing music, recipe transfer or runtime resources; add relevant regression tests, rerender the 960x480 design and report actual evidence.
- Do not label an integration complete until its user-facing acceptance tests pass; distinguish implementation, mocked tests, physical testing and provider/account blockers.

## Pepe (P0)
- One local wake word "Pepe" (Spanish peh-peh), no cloud audio before activation; opt in once, no household voice enrollment or enterprise account. Mic-level and detection feedback; easy off switch. The experimental pretrained-feature classifier must pass the held-out synthetic-voice/negative test before distribution, then physical-device testing before readiness. Delete obsolete Jarvis samples. Arm only while the display is foreground/available. One microphone owner; pause local detection before Gemini starts and rearm only after audio release. Do not continuously stream to Gemini.
- State overlay on current screen, including recipe/music/timers; live heard and spoken captions from Gemini, no background navigation; wait for actual PCM playback drain and echo tail; hold an 8-second follow-up opportunity with same session context, then close and restore screen on silence. Timer alarm takes priority; stop button and privacy mute must remain effective. Natural Charon voice, bilingual EN/ES without changing a setting. Do not emulate an actor.
- Measure wake-to-visible-listening (goal <300ms), wake-to-first spoken response (goal <2s for simple question on good Wi-Fi), missed activations and false positives with music running, bilingual/child/household voices, idle detector RAM/CPU and playback. These are goals, not measured claims. Test real Echo mic and audio drivers, permission revocation, screen/background lifecycle, no network, rapid repeat activations.
