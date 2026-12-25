# Echo Show 5 (2nd gen) hardware plan

| | |
|---|---|
| Model / codename | C76N8S / `cronos` |
| Display | 5.5", 960×480, touchscreen |
| RAM | 1 GB |
| Stock | Fire OS, reported firmware 6575.1, build NS65751/8892 |
| Target | Custom Android 11 |

## Status

The app has run on the Echo: DAY-ONE-ACCEPTANCE sections J and K record the owner's
feedback from it on 19 December 2026, around version 0.3.7. This file was written the
day before and had not caught up.

Still to be written down, with the owner's help and without serial numbers:

- The system it now runs, its Android version and how it was installed
- `adb shell getprop ro.product.cpu.abi`, which decides between the 32-bit and 64-bit file
- The video engine version: Devices → Other options → Check this Echo
- Which version of Echo Reborn is on it (Settings shows it) and who signed it

The gate below applies to any further change to the Echo's own software.

## Gate before anything destructive

Do not run any unlock, flash, erase or exploit command until all of these are
confirmed from current upstream sources:

1. The exact bootloader / firmware versions the unlock method supports, compared
   with the `getvar` output.
2. A tested recovery path if the process fails (how to get back to a booting device).
3. Integrity of the specific release files (checksums, signatures, source).
4. That the Android 11 build supports this unit's touchscreen, Wi-Fi, speaker,
   microphones and backlight control.

Research leads only (not verified instructions): Kiosk Satellite,
LineageOS-based Android 11 builds for cronos, Amonet, TWRP, Firebreak.
Firmware build 8892 does **not** by itself guarantee unlocking is possible.

## Deployment checklist (phase 4)

- [ ] Install Echo Reborn APK; enable `HomeAlias` as the home screen
- [ ] Display scaling at 960×480 (expected density ~160)
- [ ] Touch accuracy on small targets (minimum target is 64 logical px)
- [ ] Alarm sound volume and speaker quality
- [ ] Night brightness: is the lowest level readable but not glaring?
- [ ] Measure RAM, CPU and frame time at idle and while timers run
