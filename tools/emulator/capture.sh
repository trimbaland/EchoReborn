#!/usr/bin/env bash
# Runs inside a booted emulator (see .github/workflows/emulator-screenshots.yml).
# Installs the debug APK at the Echo Show 5 resolution, captures every screen,
# exercises a timer completion, and records memory/CPU/frame stats.
set -uo pipefail
APK=app/build/outputs/apk/debug/app-debug.apk
PKG=org.echoreborn.display
ACT=$PKG/.MainActivity
OUT=emulator-out
mkdir -p "$OUT"

adb shell wm size 960x480
adb shell wm density 160
adb shell settings put system screen_off_timeout 1800000
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb install -r -g "$APK"
# Landscape: 960x480 is already landscape, but lock rotation to be sure.
adb shell settings put system accelerometer_rotation 0

shot() {
  sleep "${2:-2}"
  adb exec-out screencap -p > "$OUT/$1.png"
  echo "captured $1"
}

launch() {
  adb shell am start -W -n "$ACT" "$@" > /dev/null
}

# Clean state, then each automatic theme via override.
launch --ez reset true --es screen HOME --ei theme -1
shot 01-home-auto 3
for t in 0 1 2 3; do
  launch --es screen HOME --ei theme $t
  shot "02-home-theme-$t"
done

launch --ez demo true --es screen HOME --ei theme 2
shot 03-home-with-timers
launch --es screen TIMERS
shot 04-timers
launch --es screen SHOPPING
shot 05-shopping
launch --es screen SETTINGS
shot 06-settings
launch --es screen NEW_TIMER
shot 07-new-timer
launch --es screen VOICE --es command "Pon un temporizador de diez minutos para la pasta"
shot 08-voice
launch --es screen MUSIC
shot 09-music
launch --es lang ES --es screen HOME
shot 10-home-spanish
launch --es lang AUTO --ei theme 3 --es screen HOME
shot 11-home-night

# Persistence across process death: kill the app and relaunch; timers must survive.
adb shell am force-stop $PKG
launch --es screen TIMERS --ei theme 1
shot 12-timers-after-force-stop 3

# Timer completion with the app in the background and the screen off.
adb shell input keyevent KEYCODE_HOME
launch --ei ringIn 8 --es screen HOME
adb shell input keyevent KEYCODE_HOME
adb shell input keyevent KEYCODE_SLEEP
sleep 14
adb shell dumpsys activity services $PKG | grep -i "TimerRingService" > "$OUT/ring-service.txt" || true
adb shell input keyevent KEYCODE_WAKEUP
shot 13-ringing-from-background 3

# Resource measurements at idle on the home screen (emulator, not real hardware).
launch --es screen HOME --ei theme -1
sleep 20
{
  echo "== meminfo"; adb shell dumpsys meminfo $PKG | head -40
  echo "== cpu (top, 3 samples)"; adb shell top -b -n 3 -d 5 -p "$(adb shell pidof $PKG)" | grep -E "PID|$PKG"
  echo "== gfxinfo"; adb shell dumpsys gfxinfo $PKG | head -30
} > "$OUT/resources.txt" 2>&1
ls -l "$APK" >> "$OUT/resources.txt"
echo "done"
