# Set up Gemini and music

All of it is free. Nothing here is stored in this repository.

**The easy way:** Settings → General → **Set up from your phone** (or the welcome
screen on a new display). Scan the code and paste each key there. Every key is
checked with Google before it is saved. The list beside the code shows what is
left. Radio needs no setup.

## Gemini voice assistant

1. Go to **Google AI Studio** (aistudio.google.com) with a Google account.
2. Create an API key (*Get API key → Create API key*). No billing is needed
   for the free tier.
3. Scan the code under **Set up from your phone** and paste it under *Pepe, the
   assistant*. Or type it on the display: **Settings → Pepe → Gemini API key**.
4. Tap the microphone on the home screen and talk. Allow microphone access
   the first time.

**Things to know**

- **Free tier privacy:** Google may use free-tier prompts and audio to improve
  its products. Turning on billing for the key's project stops that; at
  current prices a few minutes a day costs a few pounds a year.
- The microphone only streams while a conversation is open. It closes after
  20 seconds of silence, after 9 minutes, when you tap the mic again, or when
  the app leaves the screen.
- Pepe has a British voice for English and one from Spain for Spanish, taken from
  Google's catalogue with your key. Change either in **Settings → Pepe → Voices**.
  They need the **4 Live** model. Changing language takes about a second longer,
  because he reconnects with the other voice.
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
4. On the Echo: **Music → Any song → Send from phone**. Scan the code and paste
   the key.

**Things to know**

- 100 searches a day, reset at midnight Pacific time (08:00 in the UK).
  Repeating a search within 12 hours is free, and so is anything under
  Recently played.
- Saved playlists cost no searches. To add one from a phone: **Music →
  Playlists → Add a link**. It must be public or unlisted.
- YouTube shows adverts, as it does everywhere without Premium.
- The video is always on screen while music plays. YouTube does not allow
  sound without it, or anything drawn over it.
- A few videos may not be played outside YouTube. Echo Reborn tries the next
  recording of the same song.
- The Echo needs *Android System WebView* 90 or later. **Devices →
  Other options** (or **Manage**) **→ Check this Echo** shows the installed
  version as "Video engine".
- The key is stored in the app's private storage and excluded from backups.

## Radio

**Music → Live radio**, or "Hey Pepe, play Radio 2", "pon Los 40". No key and no
account. Stations are looked up in radio-browser.info, a free public directory
kept by volunteers, and the sound comes straight from the broadcaster. A station
played once is remembered and no longer needs the directory. If one drops out it
is tried again for up to 15 minutes. Some broadcasters limit stations to their own
country.

## Spotify instead

**Settings → Music → Spotify** switches back to the older Spotify connection.
Controlling it from the display needs a Premium account and Spotify's app on
the same device. It is not loaded unless chosen.
