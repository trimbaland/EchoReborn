# Set up Gemini and music

All of it is free. Nothing here is stored in this repository.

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

## Music from YouTube

Playing needs nothing. Finding a song by name uses Google's free search
service, which needs its own key. A Gemini key does not work for this, because
Google limits those to Gemini.

1. On a phone or computer open **console.cloud.google.com** and create a
   project (any name). No card or billing is needed.
2. **APIs & Services → Library**, search for **YouTube Data API v3**, then
   **Enable**.
3. **APIs & Services → Credentials → Create credentials → API key**. When
   asked, restrict it to **YouTube Data API v3**. Leave application
   restrictions at *None*. Copy the key.
4. On the Echo: **Music → Set up → Send from phone**. Open the address shown,
   enter the one-time code and paste the key. It is checked before it is saved.

**Things to know**

- 100 searches a day, reset at midnight Pacific time (08:00 in the UK).
  Repeating a search within 12 hours is free, and so is anything under
  Recently played.
- YouTube shows adverts, as it does everywhere without Premium.
- The video is always on screen while music plays. YouTube does not allow
  sound without it, or anything drawn over it.
- A few videos may not be played outside YouTube. Echo Reborn tries the next
  recording of the same song.
- The Echo needs a reasonably recent *Android System WebView*. **Devices →
  Other options** (or **Manage**) **→ Check this Echo** shows the installed
  version as "Video engine".
- The key is stored in the app's private storage and excluded from backups.

## Spotify instead

**Settings → Music → Spotify** switches back to the older Spotify connection.
Controlling it from the display needs a Premium account and Spotify's app on
the same device. It is not loaded unless chosen.
