# Integrations roadmap (phase 3)

Each integration lands separately, behind an interface in `integrations/`, so a
failure can be isolated and the app keeps working offline. Nothing below is
implemented yet, and none of it is claimed as working.

| Area | Leading option to evaluate | Open questions before building |
|---|---|---|
| Weather + next-hour rain | A provider with a minute-level precipitation nowcast for the UK and Spain | Coverage at the household locations (UK and Spain), cost, API key handling (runtime config, never in git). If no nowcast is available, show nothing rather than an invented forecast. |
| Shared shopping list | Home Assistant shopping list (to-do entity) | Who hosts Home Assistant; phone access for both household members. Google Keep has no supported public API for this, so it is not planned. |
| Lights by room | Home Assistant as the integration layer | Which bulbs/hubs are used now; what can be migrated from Alexa routines; HA hosting (not on the Echo itself). |
| Bilingual assistant | Thin client on the Echo → external service (e.g. Home Assistant Assist pipeline, or a hosted LLM API) | Wake word on-device vs server, microphone/echo cancellation on cronos, latency, privacy, running cost. Local intents (timers, list) stay offline via `CommandParser`. Gemini/Google Assistant are not assumed to run on a custom ROM. |
| YouTube Music + lyrics | Music Assistant (server) controlling playback; LRCLIB for synced lyrics | YouTube Music support in Music Assistant relies on unofficial access and a Premium account and may break. No unauthorised streaming; no mock player presented as real. |

Decisions that need the household:

- Where to host Home Assistant / Music Assistant (e.g. an existing always-on machine).
- Whether any paid API (weather nowcast, LLM) is acceptable, and the monthly budget.
