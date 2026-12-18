# Set up Gemini and Spotify

Both are free. Nothing here is stored in this repository.

## Gemini voice assistant

1. Go to **Google AI Studio** (aistudio.google.com) with a Google account.
2. Create an API key (*Get API key → Create API key*). No billing is needed
   for the free tier.
3. In Echo Reborn: **Settings → Gemini API key → Add**, paste the key.
4. Tap the microphone on the home screen and talk. Allow microphone access
   the first time.

**Things to know**

- **Free tier privacy:** Google may use free-tier prompts and audio to improve
  its products. Turning on billing for the key's project stops that; at
  current prices a few minutes a day costs a few pounds a year.
- The microphone only streams while a conversation is open. It closes after
  20 seconds of silence, after 9 minutes, when you tap the mic again, or when
  the app leaves the screen.
- If replies fail, try **Settings → Gemini model → 2.5 Flash audio**. Live
  models change often.
- The key is stored in the app's private storage on the device and excluded
  from backups. It is never shown in full.

## Spotify (free account)

1. Install Spotify and sign in with a free account.
2. Ask: *"play Wonderwall by Oasis"* / *"pon Mediterráneo de Serrat"*, or use
   **Music → Request a song**.

Echo Reborn hands the request to Spotify using Android's standard
"play from search" request. Spotify Free plays specific songs on mobile, with
adverts and a daily on-demand allowance. Pause/next/previous are sent as
media keys.

**Not yet verified:** whether Spotify Free plays the exact song from this
request or starts a radio based on it, and whether Spotify runs on the Echo's
custom ROM.
