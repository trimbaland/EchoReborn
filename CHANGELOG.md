# Changelog

## 0.9.6 — says when he can't hear over music (unreleased)
**Fixed**
- **The music was not taken out at all on the Echo in 0.9.5, and nothing said so.** "Own sound: no copy" in the measurement means that Android had not allowed it. When a song plays and that is the case, the app now offers to turn it on: Turn on, then Start now. It asks once each time the app starts, unless told not to ask again, or never once allowed over adb.
- Settings → Pepe shows "Ready · poor over music" while the music is not being taken out, and the measurement gives the reason.
- If Android ends the copy, it starts again by itself.

## 0.9.5 — Pepe hears you over music (unreleased)
**New**
- **The music is taken out of what Pepe hears.** The display keeps a copy of the sound it is playing, learns how the kitchen changes it on the way to the microphone, and subtracts it, as Alexa did. It works for YouTube and the radio; not for Spotify, which plays in its own app. In simulation "Hey Pepe" was heard 89% of the time over loud songs instead of 24%, and 80% over songs twice as loud instead of 9%, with no more false wakes. Not measured on the Echo.
- **It needs one permission.** Android treats copying the app's own sound as recording the screen. Allowed once over adb (`appops set org.echoreborn.display PROJECT_MEDIA allow`), it starts by itself. Otherwise Settings → Pepe → Set up → Take music out of what he hears asks, and must be tapped again whenever the app restarts. Only the app's own sound is copied, never the picture, and nothing is kept.
- **Measure hearing over music** also shows how much of the music was taken out.

**Fixed**
- **The Spanish voice is as loud as the English one.** The display measures how loud each voice is as he answers, turns the softer one up by as much as 10 dB and remembers the level. Nothing is turned down. In Spanish he is also told to speak firmly rather than softly. Tried on synthetic voices only.

## 0.9.4 — shouting, and music that dims by itself (unreleased)
**Fixed**
- **The music no longer dims when nobody has spoken.** Since 0.8.7 it went quiet for four seconds when "Hey Pepe" was half heard. Singing and kitchen talk set that off too. It is gone: the music now only dims once Pepe has really woken.
- **A shouted "Hey Pepe" is heard more often.** The wake word had only learned from ordinary voices, and a shout close to the display can also overload the microphone. It has now learned from raised voices as well. In simulation, shouts that overload the microphone are heard 85% of the time instead of 74%, shouts over music 81% instead of 71%, and ordinary voices slightly more often, with about as many false wakes. Real shouts on the Echo have not been measured.
- **Changing radio station quickly** no longer leaves the old station's connection open.

**New**
- When "Hey Pepe" nearly wakes him, the device's log notes how sure it was, how loud the sound was and whether it overloaded the microphone. Numbers only: no sound and no words.

## 0.9.3 — Pepe keeps his own voice (unreleased)
**Fixed**
- **Pepe no longer carries on in somebody else's voice.** After three hours in the kitchen he was heard reading out songs as a Mexican woman. The likeliest cause is Gemini, whose live voices can slip part-way through a conversation. The display now listens to how high he is speaking, and when his voice jumps to a woman's it stops and has the answer read again in the right voice, without doing anything twice. A second or two of the wrong voice may be heard first. A change of accent alone, still in a man's voice, cannot be detected this way.
- **He ignores song lyrics.** He is told that singing he hears is the display's own music, and never to answer it, repeat it or copy its voice.
- **An answer in the other language gets that language's voice**, also after a command has been carried out.
- **One refusal from Gemini no longer changes his voice until the app restarts.** Being busy is no longer taken for a refusal, and his own voice is tried again after half an hour.
- **Reading a recipe aloud** never uses a Latin American voice, or an American one. Without a voice from Spain or Britain on the device it says so.

The check was tried on synthetic voices: six men and five women, English and Spanish. It caught every woman within about two seconds of speech and stopped none of the men. Going from a man to a woman part-way through an answer, it caught 263 of 270 changes; the seven missed were all between the highest man and the lowest woman. Not tried against real Gemini or on the Echo.

## 0.9.2 — hearing "Hey Pepe" over music (unreleased)
**Changed**
- **Music leaves room for Pepe.** Above about 70% volume (10 steps of 15), the app's own music stops getting louder while the wake word is listening. **Settings → Music → Loud music** turns the limit off. Alarms and Pepe's voice are not limited, nor is Spotify, which plays in its own app.

**New**
- **Settings → Pepe → Set up → Measure hearing over music** listens to a song for 20 seconds and shows, in numbers, what the microphones hear. It tells whether the music could be taken out of what Pepe hears. Nothing recorded is kept.

In simulation, "Hey Pepe" was heard 25% of the time over loud songs and 59% with the music at a little under half that strength. Retraining the wake word on loud music was tried and barely helped, so it is unchanged. Not measured on the Echo.

## 0.9.1 — a softer alarm (unreleased)
**Changed**
- **Timers and reminders ring with a few seconds of gentle flamenco guitar** instead of the shrill beeps. The notes are lower and die away by themselves. The first round plays at 40%, the second at 70% and the third, after about 14 seconds, at full strength, so that it still carries.
- The tune is original and the app makes the guitar sound itself, so there is no recording to license. Each round has as much rest as tune, for "Hey Pepe" to be heard in. With synthetic voices it was heard slightly less often than over the old beeps at full strength, too small a difference to be sure of (see TESTING). The tune never set the wake word off.

Not heard on the Echo's own speaker yet. See DAY-ONE-ACCEPTANCE R5 and R6.

## 0.9.0 — your own playlists (unreleased)
**New**
- **Save a playlist and ask for it by name.** While a style or playlist plays, say "Hey Pepe, save this playlist as acoustic Spanish", or tap Save playlist. Then "play my acoustic Spanish playlist" or "pon mi lista de…" plays that one every time, shuffled, without using a daily search. Pepe matches names across both languages, and asks when two could fit.
- **Add one found on a phone.** Music → Playlists → Add a link shows a code to scan; paste the link from YouTube's Share button and name it. It must be public or unlisted. Private playlists and the mixes YouTube makes for one account are refused with the reason.
- **Share straight from YouTube on an Android phone.** Link the phone once: Settings → Share from your phone → Link a phone. After that, Share in YouTube → Kitchen display → Save, with nothing open on the Echo but the app and no code. The name is suggested from the playlist's title. A single song can be shared too: play it now, or add it to favourites. Recipes and shopping can be shared the same way; a recipe somebody is cooking from is not replaced. Needs Echo Reborn on the phone too. Up to eight phones, each unlinked separately; a linked phone can never send keys or logins.
- **Music → Playlists** lists them, to play, rename or delete. Up to 50.
- From a long playlist, each play picks 50 songs out of the first 200. Songs added on YouTube later are included.

Only the household's name for a playlist and its YouTube id are stored. If YouTube removes a playlist, the display says so. Checked with unit tests and drawn previews; not on the Echo yet.
## 0.8.9 — local knowledge (unreleased)
**New**
- **Ask Pepe about places near home or in another town**, in English or Spanish: "what time does Tesco close?", "is there a pharmacy nearby?", "¿cuánto se tarda andando a la estación?". He gives the usual opening hours and the walking time. They come from OpenStreetMap, free and with no key. Volunteers write it, so some places have no hours and holiday hours can differ; he says so instead of guessing.
- **Settings → General → Walks start from** takes a postcode or street. Without one, walks are measured from the middle of town. It is sent to OpenStreetMap only, never to Gemini.
- **Web search for the rest**: cinema times, today's hours, events, trains. Google does not allow this with a free Gemini key, so it only works once billing is turned on for the key. Pepe says so if it is refused. At most 40 questions a day, to stay within the 5,000 searches a month Google includes.

Place lookups were tried against the real services. Web search has only been tested with made-up answers, and neither has been tried on the Echo or with real Gemini yet.

## 0.8.8 — the video in a frame of its own (unreleased)
**Changed**
- **The lyrics lead on the music screen.** The line being sung is larger and has the whole height. The video is smaller and sits in one card with the song, its heart, the buttons and the volume. Find music moved to the top.
- **On the clock, the video and its bar are one card.**
- On both screens the video now has YouTube's own 16:9 shape, so there are no black bars at the sides on the clock. The frame goes around it, never over it, as YouTube requires. Beside a recipe and the other screens it is still a square.

Checked with unit tests and drawn previews; not on the Echo yet.

## 0.8.7 — music that is not spoiled by listening (unreleased)
**Fixed**
- **Thin, quiet or scratchy music while Pepe listens.** The app opened the microphone as if for a phone call. On this Echo's Android, that is reported to move everything playing onto the audio driver's call path: quieter, without bass and warbling, for as long as the microphone is open, which with the wake word on is always. The microphone now opens the way voice assistants do. If that input delivers only silence, another is tried by itself. **Settings → Pepe → Set up → Microphone input** has Standard, Plain and Call (the old way).
- **A new song could start at the turned-down volume.** YouTube's player can remember its last volume, including the 15% used while Pepe talks. Every video is now told its volume when it starts.

**New**
- **"Hey Pepe" over music.** When it is half heard, the music goes quiet for four seconds so that saying it again works. If nobody does, the next time waits longer. Very loud music can still drown it out.

The cause comes from another project's findings on the same model, not from measurements on this Echo. See DAY-ONE-ACCEPTANCE section U.

## 0.8.6 — music takes over the screen (unreleased)
**Changed**
- **Asking Pepe for music brings it up**, video on the left and the words, larger than before, on the right. It stays until somebody leaves it, adverts included. If the song cannot be found, the screen says so and the clock comes back after a minute. Later songs leave the screen alone. While cooking from a recipe, the recipe stays and the player sits beside it.
- **One tap back to the clock**: the Clock button at the top left, or the time itself at the top right. A running timer shows between them. "Hey Pepe, show me the clock" and "show the lyrics" work too.
- **On the clock, a bar under the video** shows the song, opens the lyrics and pauses. The video itself stays because YouTube only lets its player run while it can be seen.

Checked with unit tests and drawn previews; not on the Echo yet.

## 0.8.5 — news headlines (unreleased)
**New**
- **Ask Pepe for the news**, in English or Spanish: "what's in the news?", "dime las noticias". He gives the four most important stories, a sentence each. English gets the UK's front pages (BBC News and Sky News), Spanish gets Spain's (El País and El Mundo). Either country can be asked for in either language, such as "what's the news in Spain?". Ask for more on a story and he uses the newsroom's own summary.
- The feeds are free and need no key or account. They are read only when somebody asks, and kept for five minutes. If one newsroom cannot be reached the other is used; if neither can, he says so instead of guessing.

Changed: a spoken answer can now be up to 87 seconds long before it is cut off (was 43), because headlines take longer to say.

## 0.8.4 — night follows the lights in the room (unreleased)
**Changed**
- **Night is readable with the lights on.** Until now night began at 22:00 whatever the room was like: dark brown letters on black, and a backlight cut in half again after five minutes. The light sensor now decides. With the lights on, night has bright letters and at least 45% brightness (30% once idle). With them off, it goes down to the Night brightness chosen in Settings. Lights on counts at once, lights off after about four seconds.
- The dark version has lighter letters than before too, and no longer halves an already low brightness.
- A black night screen (Settings → Night screen → Blank) comes back when the lights are on.
- If there is no light sensor, or it has never shown any light, night stays readable instead of going dark.
- Devices → Other options → Check this Echo shows what the sensor reads.

Fixed: Android reports light only when it changes, and the app moved less than half way to each new reading, so switching the lights off or on could leave the brightness stuck in between.

Checked with unit tests and an emulator with a simulated sensor. The levels that count as on (8 lux) and off (3 lux) are estimates until read on the Echo.

## 0.8.3 — a voice for each language (unreleased)
**Changed**
- **Pepe is a well-spoken British man in English and a man from Spain in Spanish**, whatever language the display is in. One Gemini connection has one voice and accent, so Spanish asked of an English-language display was spoken by a voice set up for English. He now reconnects with the other voice before a word is heard, and repeats the question to it; nothing is carried out twice.
- The voices come from Google's catalogue of British and Spanish men, instead of Charon. They are chosen once and kept. **Settings → Pepe → Voices** offers up to twelve of each.
- The Gemini model is now 4 Live, which these voices need. Displays on 3.8 Live move to it once; it can be changed back. If Google refuses a voice, accent or the model, Pepe carries on with a plainer one.

Checked against a stand-in for Gemini. The voices themselves have not been heard yet.

## 0.8.2 — easier to read, and set-up that gets out of the way (unreleased)
**Changed**
- **Easier to read from across the kitchen.** A timer on its own fills the space beside the clock, and timers there have a bar showing how far along they are (not while a video is beside them). The five buttons, Pepe's answers, recipe steps, the line being sung and the forecast are larger. Today's high and low are on the clock.
- **Volume and brightness slide**, or go straight to where they are tapped.
- The Kitchen screen shows five things to buy instead of four, and buttons show more clearly when they are pressed.
- **Set-up gets out of the way.** After sending the YouTube key, Tapo or Smart Life from a phone, the code on the screen makes way for Music or Devices by itself. It used to stay for up to ten minutes.

Fixed: the hours on the forecast now follow the 12 or 24 hour setting.

Checked with unit tests and drawn previews; not on the Echo yet.

## 0.8.1 — a choice of sound (unreleased)
**New**
- **Settings → Music → Sound: Original, Fuller or Clearer.** Fuller adds warmth and a little sparkle; Clearer thins the muddy middle and brings voices forward. Both take out the deepest notes, which this speaker cannot play, raise things less when the volume is high, and hold the loudest moments just short of crackling. They work through Android's own audio effects on everything the display plays, alarms and Pepe included, so YouTube's player itself is untouched. Original, the default, adds nothing. If the device refuses, the setting says so.

The curves come from the speaker's size and published reviews, not from measuring or hearing an Echo.

## 0.8.0 — reminders that repeat, and favourites (unreleased)
**New**
- **Reminders that repeat.** "Every Tuesday at 8, put the bins out", "wake me at 7 on weekdays", every other week up to every four, by voice; every day, Monday to Friday, weekends or one day a week from Timers → New → At a time. They keep their time when the clocks change. Ignoring one never silences the next, and one missed by more than 12 hours, with the display off, waits for its next turn. They have twelve places of their own.
- **Favourites.** A heart beside the song that is playing and on every row of search results and recent songs. "Play my favourites" shuffles them, "add this to my favourites" keeps the song that is playing. Up to 200. Their details are checked with YouTube weekly, as its terms require; this uses no searches.
- "Next day" when setting a reminder by touch, instead of tapping "+1 h" twenty-four times.

Not possible yet: monthly reminders, or favourites with Spotify as the music source.

## 0.7.0 — everyday use (unreleased)
**New**
- **Live radio.** Free, no key or account, sound only. "Play Radio 2", "pon Los 40", or Music → Live radio, with buttons for the twelve best-known Spanish stations and six British ones. Stations played are remembered and work without the directory. A dropped station is retried for 15 minutes; alarms silence it and Pepe turns it down. A song replaces the radio and the other way round, so only one uses memory.
- **Set up from your phone.** Scan a code, then paste keys, logins, the home town, recipes or shopping there instead of typing on the display. Google checks each key before it is saved. What is sent is encrypted with the code on the screen, and the page closes with the screen. A new display opens on a list of what is left to set up.
- **Recipes.** Ask Pepe for one, or paste any recipe from a phone, in English or Spanish; the strict format is no longer needed. Ingredients come first and go on the shopping list with a tap. Times in a step start a timer with a tap, and running timers stay in view. Steps are shown as large as they fit. The last 24 recipes are kept.
- **Rain with a time.** "Rain in about 25 min", "Dry until about 17:00" on the clock and forecast, and Pepe answers whether the washing can go out. Showers are now counted; only steady rain was before.
- **Reminders** for a time of day, by voice or Timers → New → At a time, up to two weeks ahead. They survive restarts and a corrected clock.
- **Hands-free alarms.** Tap anywhere, or say "Hey Pepe", to stop one; never in its first moments. The alarm says how long ago the timer ended and offers five more minutes. The app now plays its own chime, with rests in it so the wake word can be heard.
- **Shopping list to go.** A code puts the list into WhatsApp or plain text on a phone.
- Lights off (never plugs), when each long timer will be ready, and an idea of what to say each time Pepe listens.

- **Lyrics in time with the video.** A music video longer or shorter than the album version now gets timed words too: tap the line you hear and the rest follow. It is remembered for that video, and the same tap corrects any song that runs early or late. Guests, remasters, "The" and duplicate entries no longer stop a match, lines change as they are sung rather than up to half a second later, and a second video of the same song no longer keeps the first one's timing.

**Changed**
- Pepe asks Gemini for British speech (`en-GB`), or Castilian (`es-ES`) when the display is in Spanish, instead of falling back to American; the accent now leads the instructions. Gemini 4 Live can be chosen in Settings. Not yet heard with a real key.
- Settings are in four tabs.
- The test hooks behind the emulator checks no longer work on a real device. Until now another app on the same device could have used them to change settings, clear the lists, or listen through Pepe by posing as Gemini.
- The one-recipe-only, unencrypted phone page of earlier versions is gone.

**Checked by** 267 unit tests including 90,000 random interface steps, a real browser against the phone page, a barcode reader against every size of code, and the app itself on an Android 11 emulator. The alarm chime was tested against the wake word with synthetic voices only. Seventeen of the eighteen stations with buttons were heard from the real broadcasters there; asked for by name, "Radio 3" reached the BBC's, so RNE Radio 3 has not been heard yet. Not on the Echo. See docs/TESTING.md.

**Known**
- COPE took 40 seconds to start the first time, because the directory lists dead addresses before a working one. The address that works is remembered.
- On Android 15, thirty station changes in quick succession left two old connections open. This does not happen on Android 11, which the Echo uses.

## 0.6.1 — stability (unreleased)
**Fixed**
- If Wi-Fi or Gemini went quiet in the middle of an answer, Pepe could sit "speaking", with the wake word off, for up to nine minutes. It now says "Connection lost" within about 12 seconds.
- Answers shorter than half a second, or the end of one after a network gap, might never be heard and held the conversation open.
- A thirteenth timer, or an absurdly long spoken number, stopped the app. A damaged saved list or timer file would have stopped it at every start.
- Timers rang silently if the device had no alarm sound or its alarm level was at zero. The app now makes its own sound and raises a level near zero.
- A clock corrected after a power cut could make a new timer ring at once. Countdowns now keep the time they had left.
- An open pop-up could hide a ringing timer. It is now closed.
- The wake word gave up for good after a few microphone failures. It keeps trying.
- Starting and stopping an alarm in quick succession could end the app.
- Switching music source during a search could start a second, hidden player. Music no longer resumes by itself after more than ten minutes in another app.
- Disconnecting Tapo during a search could bring the account back.
- Connections abandoned while opening were never closed.
- Music would have stopped after each song if YouTube's player says "paused" just before "ended". It now moves on.
- A video that only ever buffered was never reported. It now says so after 90 seconds, long enough for adverts, and mentions the video engine if that is old.
- Text could run under the video in Spanish and on narrower screens.

**New**
- After an unexpected failure the app comes back by itself, with timers and lists intact, up to three times in ten minutes. A screen that cannot be drawn returns to the clock instead.
- Devices → Other options (or Manage) → Check this Echo shows free memory, the video engine version and the last problem, and has a **Test video** button. Music offers the same test before any key is set up.
- Once a night, around four, an idle display starts afresh to give memory back. Never while a timer, music or conversation is running.
- Weather refreshes every 15 minutes instead of 30, and again on opening the forecast. A temperature more than three hours old is not shown on the clock.

**Checked by** a real video stream with sound played through the app's own player with the Echo's memory (YouTube itself refuses build machines), the unit tests, 90,000 random interface steps, damaged input, and a rough-treatment run of the real app on an Android 11 emulator with a stand-in for Gemini. Not on the Echo. See docs/TESTING.md.

## 0.6.0 — free music from YouTube (unreleased)
- **Music now uses YouTube's own player** inside Echo Reborn. No account, subscription or second app. "Hey Pepe, play Toxic by Britney Spears" finds the studio recording, or says it could not find the song; it never substitutes a different one. Styles, moods and named playlists work too. When a song ends, more by the same artist follows.
- The Music screen shows the video or album cover, synchronised lyrics (LRCLIB), play, skip and volume. Find music lists search results and recently played songs with pictures.
- YouTube requires its player to stay visible and uncovered, so it sits beside the clock on Home and in a column beside every other screen, including recipes, timers and Pepe. A test draws every screen and fails if anything covers it.
- A ringing timer pauses the music and hides the video, then it carries on. Volume drops while Pepe listens. Leaving the app pauses it.
- The player is created with the first song and freed after ten minutes paused, keeping the place in the song.
- **Needs one free key**, sent from a phone or typed once: docs/SETUP-GEMINI-AND-MUSIC.md. Google allows 100 searches a day; repeats within 12 hours cost nothing.
- Spotify remains as a choice in Settings and is not loaded unless chosen.
- Lyrics fall back to unsynchronised words when no timed version exists.
- No new dependency. The player loads in the app on an Android 11 emulator, but YouTube refuses data-centre addresses, so **no song has been heard yet**. The player adds about 170 MB while open on the emulator; the Echo has 1 GB in all. Evidence in docs/TESTING.md.

## 0.5.0 — simpler, one device list, polite exits (unreleased)
- **Dismissal:** ordinary goodbyes close Pepe in English and Spanish ("thanks", "vale, gracias", "that's all", "déjalo"), after a 0.7 s pause so "thanks, and set a timer" is still heard. "Stop", "ok" and "no" count once Pepe has answered. Gemini can close the conversation itself with a new `end_conversation` tool, including when the speech it hears is not meant for it.
- Finished commands (timers, devices, music, volume, brightness) close after the spoken confirmation instead of holding an 8-second microphone. Questions, lists, lookups and failed commands still get the follow-up window, now capped at 10 seconds.
- Tapping anywhere closes the overlay; nothing underneath is pressed.
- **Devices:** Smart Life, Tapo and Home Assistant appear together. Previously connecting Smart Life replaced everything else. Smart plugs, power strips and wall switches are listed as well as lights.
- New direct Tapo connection over home Wi-Fi (KLAP v2) with discovery; no hub, server, cloud call or dependency. Stores a one-way account hash, never the password. Verified against a simulated device using python-kasa's own encryption; not yet against a real bulb or plug.
- Voice: `set_device` and `list_devices`; an unknown name returns the real names so Gemini can match across languages. A request for a light never switches an unrelated plug.
- **Wake word:** retrained from scratch, and now wakes on "Oye Pepe", "Hey Pepe" or "Hola Pepe" rather than "Pepe" alone. On held-out synthetic voices across a simulated kitchen it was heard 92% (English) and 97% (Spanish) of the time, up from 43% and 54%; false wakes fell from over 300 to about 3 per hour of non-stop speech. No real household or Echo-microphone recording has been tested. Details in tools/wake/README.md.
- **Home:** five destinations (Music, Devices, Ask, Timers, Kitchen) instead of nine buttons. What is playing appears on the clock with pause and skip; weather stays one tap away. The shopping list and recipe share Kitchen. Volume, brightness and settings sit behind one icon.
- Settings shows the installed version; it had said 0.3.7 since that release.
- Build: optional permanent signing through one repository secret, and publishing only from a `release/v…` branch. Both inactive until the owner adds the secret.
## 0.4.1 and 0.4.2
- Voice playlists, genre and mood playback; library search includes playlists.
- Quick Controls: local media volume and persistent automatic/manual brightness; bilingual voice tools.
- Light-sensor feedback when reported, schedule fallback otherwise; no new runtime dependencies.

- Add named bilingual farewells and explicit stop-listening commands without matching stop-music/timer requests. Preserve working wake model and warm rearm; test natural greetings containing Pepe in the field.
- Spotify official Web API PKCE onboarding, encrypted per-install tokens, selected Connect player, real recent tracks and playlists, search, exact requests and background API playback/control. Local media session remains source of Now Playing/lyrics. Premium, developer authorization, official player and actual playback on Echo still unverified.
- Lights device compatibility check for Google Play services/Home/browser, plus confirmed named-light voice actions in the optional existing Home Assistant adapter. Direct Google Home SDK remains blocked on Echo GMS and OAuth/SDK setup; no extra host is required by this release.
- Preserve stable signing and 5 MiB per ABI budget.

## 0.4.0
- Keep Pepe's local detector warm between voice sessions; rearm as soon as microphone ownership returns, with no fixed cooldown. Retries are bounded on hardware errors.
- Voice dismissal in English and Spanish while listening; retain follow-up conversation.
- Dedicated native weather panel with current conditions, next six hours, seven days and next-hour modelled rain, using shared cached Open-Meteo data. Timers retain home-screen priority.
- Charon with explicit male British English / Castilian Spanish voice instructions (accent remains model-dependent).
- Added repeated native warm-reset and bilingual dismissal regression tests. Device microphone reliability remains a physical acceptance gate.

## 0.3.9 — Android wake model allocation repair
- Fix the upstream mel model default input dimensions before Java's eager tensor allocation; no changes to pretrained weights, framing or the 0.3.8 classifier.
- Pin the exact previous validated head to avoid stochastic drift between builds. Verify preprocessing parity and run Java inference on Android 11 in CI.
- Report model startup, microphone opening/start/read, and keyword inference failures separately, with a bounded native error detail and local diagnostic log.
- Maintain the ARM APK size cap, one inference thread, same private key, and existing household settings.

## 0.3.8 — Pepe wake-word experiment
- Replaced the enrolled Jarvis matcher with a local pretrained speech embedding classifier, trained for Spanish Pepe and English approximations.
- Use the same VOICE_COMMUNICATION recording route as the working Ask button, with available platform echo cancellation and noise suppression.
- No personal recordings required; migrate the wake opt-in and discard obsolete feature templates.
- Settings show microphone RMS, keyword score and recognition count in test mode. Physical Echo recall, false activation, RAM and CPU require measurement.
- TensorFlow Lite CPU runtime (one thread, ARM ABIs only); 5 MiB package gate retained. openWakeWord feature models and training sources described in tools/wake/README.md.

# Changelog

## 0.3.6 — reliable local context and wake test
- Device clock and offline country timezone index; local time no longer asks where the user lives. Country aliases in English/Spanish; clarify only actual multi-zone cases.
- Optional private town preset via offline APK packaging; home weather bypasses geocoding. No personal location or signing key in public source.
- Shared enrollment/runtime extraction, longer consonant pre-roll, adaptive noise floor and two-template score; three sensitivity settings and local Test wake word screen. New feature version requires one re-enrollment.
- Synthetic benchmark and clock/forecast/preset regression tests; true household microphone and provider testing remain outstanding.


## 0.3.5 — conversational voice field test
- Keep Gemini session context for an eight-second follow-up window after verified audio drain; microphone stays muted during answers.
- Replace automatic enrollment segmentation with explicit timed samples and microphone-level/retry feedback; local wake matcher remains experimental.
- Saved home-town setting, actual town-level forecasts/time/sunset through on-demand Open-Meteo data; no new account, GPS, continuous polling or dependency.
- New tests for repeated turns, quiet capture and weather/time parsing. Physical acceptance still open.


## 0.3.2 — recipe reader POC
- Cook navigation; large step text, ingredients, touch and Gemini recipe tools. Current recipe and progress kept locally.
- Temporary same-network browser recipe drop with PIN and explicit receive window; native shared-text import. No cloud project required.
- Android text-to-speech needs an installed language voice. Physical device and Wi-Fi transfer still need validation.

## 0.3.1 — first phone feedback (unreleased)

- Music shows observed Spotify media-session state rather than the requested song.
- User-granted notification access; no notification contents read. Session-targeted transport controls and line-synced LRCLIB lyrics, with honest unavailable states. No attempted background activity launch. Free Spotify search still requires manual selection/return where Spotify does not autoplay.
- Home Assistant REST lighting connection, explicit on/off, light entities only; configure Tapo and Tuya/Smart Life in HA separately. This is touch control first, not yet Gemini room-light tools.
- Tests added for timestamped lyrics, observed playback, lighting response parsing, and UI. Actual phone/household integration still unverified.

## 0.3.0 — Gemini and Spotify (unreleased)

### Added
- Gemini Live voice assistant: dependency-free WebSocket client, JSON codec,
  session protocol, bilingual system prompt, and tools for timers, shopping
  list, song requests and music controls. Tap-to-talk with transcripts,
  interruption, echo cancellation where available, audio ducking and automatic
  shut-off after silence.
- Spotify Free song requests via Android's play-from-search request, plus
  media-key controls; Music screen; offline "play X by Y" / "pon X de Y".
- Settings: Gemini API key (masked, private storage), Gemini model choice.
- 25 new unit tests (71 total), including a real WebSocket round-trip.

### Verification status
- **Tested (JVM):** protocol, tools, WebSocket client, parser, UI flows.
- **Type-checked only:** Android audio, permissions and Spotify hand-off.
- **Not yet run:** against the live Gemini API, on a phone, or with Spotify.

## 0.2.0 — Local MVP (unreleased)

### Added
- Custom-drawn 960×480 interface with the Jost typeface and line icons.
- Adaptive themes (morning limestone, daytime charcoal, evening tobacco, night)
  with configurable schedule, manual preview and real backlight dimming at night.
- Home: large clock, localised date, active timers, minimal five-item navigation.
- Named cooking timers: presets, custom names, pause/resume, +1 min, cancel;
  exact alarms, foreground alarm sound, full-screen alert; survive app kill and reboot.
- Persistent shopping list with accent-aware duplicate detection.
- Settings: 12/24 h, language (auto/English/Español), theme, schedule, night
  brightness, return-to-clock delay.
- Offline bilingual command parser and a typed-command test screen.
- Honest placeholder screens for music and lights.
- JVM preview renderer, manual emulator screenshot workflow, 46 unit tests.
- Docs: architecture, testing, hardware plan, roadmap, dependencies.

### Changed
- Build: Java 11 source level, release minification, lint report, unit tests in CI.

### Verification status
- **Implemented:** everything above.
- **Tested (JVM):** all `core/` logic and UI behaviour (46 tests pass).
- **Compiled:** core and preview renderer with JDK 21. The Android layer was
  type-checked against API stubs only; first real Android compile is the CI run.
- **Not yet run:** on an emulator or phone.
- **Not verified on hardware:** everything (Echo USB connection is blocked).

## 0.1.0
- Initial native Android bootstrap: fullscreen clock and four colour palettes.

## 0.3.3 — Jarvis voice proof of concept
- Native overlay on the current screen, bilingual live captions, automatic dismissal after playback, timer alarm priority.
- Gemini Charon voice; bounded post-activation startup audio buffer.
- Opt-in Picovoice Jarvis wake detection; private Keystore-protected key, exclusive mic handoff, no idle Gemini socket. Account/device testing pending.

## 0.3.4 — field-test corrections
- S24 user reports reply cuts out; request Gemini NO_INTERRUPTION and mute microphone transmission at first answer token/audio, preserve queued PCM on socket close, loop partial AudioTrack writes.
- Remove unusable Picovoice account dependency. Experimental key-free, enrolled short-word matcher; three samples per person, pause after Jarvis. Local encrypted features only, not a pretrained recognizer or voice authentication.
- Remove automatic Spotify activity handoff. Attempt only explicitly supported background media-session song requests; show pending/unavailable until actual playback is observed. Full Premium account/catalog integration remains open.
- Lyrics: exact match first, conservative title/artist/duration search fallback, retry and optional album/duration handling. No fabricated lyrics. Physical verification pending.

## 0.3.7 — Display care and Spotify setup
- Clock/home pixel displacement (up to 3 pixels, every five minutes), corresponding hit targets, idle backlight dim; optional night blank mode preserves foreground wake/alarms. No firmware change or added dependency.
- One-time Spotify install action opens its official Play Store listing if available; explicit missing-store guidance otherwise.
- Keep 0.3.6 signing certificate; no household credentials in source or generic CI artifacts. Existing wake recognition remains experimental, not changed in this release.
