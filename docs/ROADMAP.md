# Integrations roadmap (phase 3)

Each integration lands separately, behind an interface in `integrations/`, so a
failure can be isolated and the app keeps working offline. Nothing below is
implemented yet, and none of it is claimed as working.

| Area | Leading option to evaluate | Open questions before building |
|---|---|---|
| Weather + next-hour rain | A provider with a minute-level precipitation nowcast for the UK and Spain | Coverage at the household locations (UK and Spain), cost, API key handling (runtime config, never in git). If no nowcast is available, show nothing rather than an invented forecast. |
| Shared shopping list | Home Assistant shopping list (to-do entity) | Who hosts Home Assistant; phone access for both household members. Google Keep has no supported public API for this, so it is not planned. |
| Lights by room | Home Assistant as the integration layer | Which bulbs/hubs are used now; what can be migrated from Alexa routines; HA hosting (not on the Echo itself). |
| Bilingual assistant | **Chosen: Gemini Live API, called directly from the app** (client built, see below) | Wake word (on-device, later); microphone and echo cancellation on cronos; free-tier reliability and privacy. The Gemini app itself needs Google Play Services, which custom ROMs lack. |
| Music | **Chosen: Spotify Free via Android "play from search"** (hand-off built) | The household has no paid music account. YouTube Music in Music Assistant needs Premium plus fragile workarounds; the free community provider breaks YouTube's terms. Spotify Free allows picking specific songs on mobile with ads and a daily limit. Spotify's Web API now needs Premium, so it is not used. |
| Lyrics | LRCLIB (free, synced lyrics) | Needs the currently playing track; Spotify's now-playing info requires notification access. |

## Status of the voice and music work

| | Status |
|---|---|
| Gemini Live client (WebSocket, setup, audio in/out, tool calls) | Implemented; protocol unit-tested against recorded-style messages; **not yet run against Google** |
| Gemini tools: timers, shopping list, play song, music controls | Implemented, unit-tested |
| Mic/speaker, echo cancellation, ducking, idle shut-off | Implemented; needs a phone test |
| Spotify hand-off and media keys | Implemented; needs a phone test |
| Wake word ("hands-free") | Not started; tap the mic for now |

Decisions that need the household:

- Where to host Home Assistant / Music Assistant (e.g. an existing always-on machine).
- Whether any paid API (weather nowcast, LLM) is acceptable, and the monthly budget.

## First phone feedback — revised day-one gate

Music and light control are P0, not phase 3. Spotify Free remains the test provider; the household may choose Premium later. Build a provider-independent display against observed player state now, then evaluate Music Assistant with Spotify Premium for fully integrated playback. Do not create or pay for an account. Tapo and Smart Life (Tuya) are confirmed ecosystem inputs. Home Assistant is the intended host; confirm host, exact devices and room groups with the owner. See docs/SETUP-LIGHTS.md.

0.3.1 implements the initial Spotify session and LRCLIB display, and the first HA touch light controls. Voice lighting, automatic exact-song play, album artwork, hardware wake word, shared list and weather remain gates for a later build.

## 19 Dec 2026: second phone feedback and superseding decision

See [day-one acceptance criteria](DAY-ONE-ACCEPTANCE.md), the authoritative
P0 contract. The previous Spotify Free search hand-off and temporary recipe
receive window are proofs of concept, **not acceptable final experiences**.
Do not add more user-visible shortcuts. Use the official Spotify Android SDK
+ Web API first (pending Premium/developer authorization and measured Echo
RAM); keep the player hidden in ordinary use, fill the real account library,
and require end-to-end tests. Evaluate a permanent authenticated companion
pairing with local discovery and optional cloud relay, not another temporary
IP/PIN. Google Home Android APIs are the preferred next investigation for
Tapo/Smart Life lights without an always-on host, conditional on Google
services/ROM support; keep HA as an option, not an assumption.
