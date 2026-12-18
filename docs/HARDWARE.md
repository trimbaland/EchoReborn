# Echo Show 5 (2nd gen) hardware plan

| | |
|---|---|
| Model / codename | C76N8S / `cronos` |
| Display | 5.5", 960×480, touchscreen |
| RAM | 1 GB |
| Stock | Fire OS, reported firmware 6575.1, build NS65751/8892 |
| Target | Custom Android 11, **only if compatibility is confirmed** |

## Status

- Fastboot screen reachable (hold all three buttons).
- **Blocked:** Windows does not enumerate the device over USB. Current cable
  runs through a USB-C hub; a direct USB-C to micro-USB data cable is on order.

## Next read-only steps (after the cable arrives)

```powershell
cd $env:USERPROFILE\EchoReborn\platform-tools
.\fastboot.exe devices
.\fastboot.exe getvar product
.\fastboot.exe getvar lk_build_desc
```

These only read information. Record the output (without serial numbers) in a
private note, not in this public repository.

If `fastboot devices` is still empty: try a different USB port directly on the
PC (not a hub), check Device Manager for an unknown "Android" device, and check
whether a USB driver is needed.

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
