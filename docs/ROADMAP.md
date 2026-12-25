# Roadmap

What to do next, in order, is in [HANDOVER.md](HANDOVER.md). This is the state of each
part. "Emulator" means the real app on Android 11 in the cloud.

| Part | State | Still open |
|---|---|---|
| Clock, themes, timers, reminders, alarms | Built; emulator | Loudness and night brightness on the Echo |
| Gemini assistant | Built. The owner confirmed spoken answers on the phone (0.3.4) and the Echo (around 0.3.7) | Changes since 0.5.0 on a real device |
| Wake word, "Oye / Hey / Hola Pepe" | Retrained in 0.5.0; computer voices only | Both household voices, music, false wakes |
| YouTube music and lyrics | Built; a stand-in video on the emulator | **Any real song**; memory and smoothness on the Echo |
| Radio | Built; real broadcasters on the emulator | The Echo; RNE Radio 3 |
| Spotify | Optional, off by default | Premium account; not a priority |
| Lights and plugs: Tapo, Smart Life, Home Assistant | Built, one list; simulated devices | Real bulbs and plugs |
| Weather and rain times | Built, Open-Meteo, no key | Accuracy against the window |
| Recipes | Built: from Pepe, or pasted on a phone | Pairing once, so Share reaches the display directly |
| Shopping list | Built; to and from a phone by code | Staying in step with phones |
| Set up from a phone | Built, encrypted; real browser on a desktop | Real phones |

## Set aside for now

- **Google Home's Android kit** for lights: needs Google Play services, which custom systems usually lack.
- **Google Keep** for shopping: no public way in.
- **A home server** (Home Assistant, Music Assistant) as a requirement. An existing Home Assistant still works.
- **Paid rain radar.** Open-Meteo's quarter-hour figures are free. Revisit only if they disappoint.
