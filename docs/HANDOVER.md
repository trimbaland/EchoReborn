# Handover to ChatGPT and Codex

25 December 2026, from Claude. It replaces the handover of 19 December. Read this,
then [AGENTS.md](../AGENTS.md), then the part of
[DAY-ONE-ACCEPTANCE.md](DAY-ONE-ACCEPTANCE.md) for what you are changing.

## Where things stand

- **`main` is current**: 0.7.0, versionCode 21. The owner agreed to bringing it up to date
  on 25 December. It contains every other branch, including `mvp/smart-life`, where
  ChatGPT stopped at 0.4.4. `mvp/0.7-everyday` is the same code.
- **Start new work on a branch from `main`**, named `mvp/…` so the checks run. That
  one-off yes does not cover later merges: ask before changing `main` again.
- **Nothing is published.** No releases, tags or pull requests.
- **0.5.0 and later have never been reported running on a real device**, neither the
  Echo nor the phone. Everything since 0.4.4 is proven on emulators and by unit tests only.
- The app has run on the Echo before: sections J and K of DAY-ONE-ACCEPTANCE record the
  owner's feedback from it around 0.3.7. The feedback on 0.4.1 and 0.4.2 does not say
  which device. Nor is it written down which system the Echo runs, or which version of
  the app is on it now. Ask.

## 1. Settle the signing key before anything is installed

Android only updates an app signed with the same key. Get this wrong and the owner
must remove the app and lose its settings.

- The notes say ChatGPT's builds used a permanent private key from 0.3.6 on (CHANGELOG
  0.3.7, DAY-ONE I4). **It is not in the repository and Claude never had it.**
- On 24 December Claude made a **new** key without noticing that. The owner has the
  file. Its fingerprint is `HOUSEHOLD_CERTIFICATE` in `.github/workflows/android.yml`.
  On 24 December it was not yet in GitHub, and nothing has been published with it.

**If the original key can be found, use it** and drop Claude's:

1. Compare it with an app already delivered: `apksigner verify --print-certs old.apk`.
2. Convert it. The build expects PKCS12, with alias and password both `echo-reborn`:

   ```bash
   # from a keystore
   keytool -importkeystore -srckeystore OLD -srcalias ALIAS -destkeystore household.p12 \
     -deststoretype PKCS12 -destalias echo-reborn -deststorepass echo-reborn
   # from a key and certificate in PEM
   openssl pkcs12 -export -inkey key.pem -in cert.pem -name echo-reborn \
     -out household.p12 -passout pass:echo-reborn
   keytool -list -v -keystore household.p12 -storepass echo-reborn | grep SHA256
   base64 -w0 household.p12    # the value of the secret
   ```

3. Put the new fingerprint in `HOUSEHOLD_CERTIFICATE`, lower case without colons.
4. The owner adds the base64 line as the repository secret `ECHO_SIGNING_KEY`.

**If it is lost**, use Claude's: the owner adds it as `ECHO_SIGNING_KEY`, removes the old
app once, and enters the settings again from a phone.

Settings, timers and shopping saved by 0.4.4's code were read back correctly by 0.7's on
a desktop. A real update over 0.4.4 has not been tried. Do it on an emulator first.

The password is public because the key file is the secret. Never commit the file or its
base64 text, and never print either in a log.

## 2. Get 0.7.0 onto the Echo and find out what is true

The owner agreed on 24 December to publishing 0.7.0 on the public Releases page. It did
not happen, because of the key. Check with him again, then push a branch called
`release/v0.7.0`: it builds, tests, checks the certificate and version, and publishes with
the notes in `docs/releases/v0.7.0.md`. This is public, so never push such a branch to try
things out.

`adb shell getprop ro.product.cpu.abi` says which file the Echo needs. Then, in this order:

| Try | Why first | Checks |
|---|---|---|
| Devices → Other options → Check this Echo | Video engine must be 90 or later; shows free memory | P0 |
| Music → Try a video first | **The biggest unknown.** Needs no key | P0 to P3 |
| Radio, one British and one Spanish station | Light on memory, no key | R1 |
| "Hey Pepe" ten times, quiet and with music | New wake word, only ever tested on computer voices | O1 |
| A timer ringing, stopped by touch and by "Hey Pepe" | New alarm sound and hands-free stop | R5, R6 |
| Set up from a phone, then lights | Tapo has only met a simulated device, and Smart Life only sample replies | R3, O3 |

No real song from YouTube has ever been heard through this app. YouTube refuses build
machines, so the player was proven with a stand-in video. If it struggles on the Echo's
1 GB, radio is the fallback that already works.

## 3. Then, in rough order of value

1. **Pair once** (DAY-ONE A1 to A6): Share on a phone reaches the display with nothing open
   on it. Not started. Today each transfer needs a code scanned from the screen.
2. **Radio connections on Android 15.** Thirty quick station changes leave two open. Not
   seen on Android 11.
3. **COPE takes 40 seconds the first time**, because dead addresses come first in the directory.
4. **A shared shopping list.** A phone can add to the list and take it away, but it does not sync.
5. **A release build.** What people install is the debug build. The `release` type in
   `app/build.gradle` shrinks the code and has never been built or run.
6. `AppUi.java` holds every screen in 2,700 lines. Split it if it starts to slow you down.

## How to test

| | Command | Needs |
|---|---|---|
| All 267 unit tests, 15 seconds | `tools/test/core-tests.sh` | A JDK (11 or later) |
| One class | `tools/test/core-tests.sh core.ui.EverydayTest` | same |
| 900,000 random steps | `SEEDS=600 tools/test/core-tests.sh core.ui.RandomUseTest` | same |
| Pictures of every screen | `tools/preview/render.sh`, then look in `tools/preview/out` | same |
| The app itself | `gradle :app:testDebugUnitTest :app:assembleDebug` | JDK 17, Gradle 8.9, Android SDK 35 |
| The app on Android 11, 73 checks | Push to `mvp/**`; about 21 minutes | GitHub Actions |
| Long soak, Android 15, YouTube | Actions → Android build → Run workflow; about 50 minutes | GitHub Actions |

- There is no Gradle wrapper in the repository.
- Codex runs setup with internet access and, by default, works without it afterwards.
  Fetch the SDK, Gradle's dependencies and JUnit during setup. Claude's workspace could
  not reach Google's or Gradle's servers, so no setup script here has been tested; it
  relied on the first four rows and GitHub Actions.
- The hand-started run is **expected to be red**: the Android 15 job fails one check of
  twenty, the radio connections above. The Android 11 job must be green.
- Whether YouTube played, and which real radio stations did, is reported but never fails a build.
- Pushes that change only Markdown or `docs/` do not build.

## Easy to get wrong

- `core/` must not import `android.*`; the build checks.
- YouTube's terms decide the layout: at least 200×200, nothing over it, never sound
  without the picture. `YouTubeScreensTest` checks every screen.
- Test hooks (`am start --es …`) work on emulators only, on purpose. Do not loosen that.
- The wake model is pinned by `HEAD_SHA` in `tools/wake/prepare_pepe.py`. It was trained partly
  on ESC-50, which is licensed for non-commercial use only.
- Raise `versionCode` and add `docs/releases/vX.Y.Z.md` for each release.
- The repository is public. Keep household names, places, keys and serial numbers out,
  including in tests. Earlier commits do contain place names.
- DAY-ONE section B was written for Spotify. Since 23 December YouTube is the default and
  section P applies; B only matters if Spotify is chosen.

## What the owner has decided

- YouTube for music, free, with no account: "I don't want to rely on Spotify."
- Nothing that needs a subscription or an always-on computer at home.
- Lights and plugs from Tapo and Smart Life in one list.
- "Oye / Hey / Hola Pepe" rather than "Pepe" alone.
- Simple and intuitive comes first. Popular Spanish radio stations matter.
- He tests by using it. Give him finished files and short steps.

## Changed in AGENTS.md by Claude

YouTube as the default source, one WebView allowed for it, YouTube's layout terms, the
greeting before "Pepe", closing after a finished command, keeping `stability_check.py`
green, and the pointer to this file.
