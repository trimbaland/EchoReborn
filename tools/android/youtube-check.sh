#!/usr/bin/env bash
# Plays one public, embeddable video through the real app on a running emulator
# sized like the Echo Show 5, and reports what the player said. Report only:
# YouTube may refuse a data-centre address, which says nothing about a home.
set -uo pipefail
APP=org.echoreborn.display
OUT=youtube-check; mkdir -p "$OUT"
python3 -c 'import PIL' 2>/dev/null || python3 -m pip install -q pillow

adb shell wm size 960x480; adb shell wm density 160
adb shell pm grant $APP android.permission.RECORD_AUDIO || true
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell dumpsys webviewupdate | grep -i 'current webview' || true
adb logcat -c
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
start() { adb shell am start -n $APP/.MainActivity "$@" > /dev/null; }

start; sleep 6; adb shell dumpsys meminfo $APP | grep -E 'TOTAL( PSS)?:' | head -1
start --es screen MUSIC --es youtube M7lc1UVf-VE; sleep 25; shot music
start --es screen HOME; sleep 4; shot home
start --es screen TIMERS; sleep 4; shot docked
echo "--- memory with the player open (the page runs in a second process)"
adb shell dumpsys meminfo $APP | grep -E 'TOTAL( PSS)?:' | head -1
adb shell dumpsys meminfo | grep -iE "$APP|webview|sandboxed" | head -8
echo "--- leaving the app must pause the video"
adb shell input keyevent KEYCODE_HOME; sleep 4
echo "--- what the player reported"
adb logcat -d -s EchoRebornYouTube:V | tail -40 | tee "$OUT/player.txt"
adb logcat -d | grep -E "FATAL EXCEPTION|chromium.*(ERROR|Uncaught)" | tail -10
# Small copies in the log, because artifacts are not reachable from everywhere this project is worked on.
for n in music home docked; do
  python3 - "$OUT/$n.png" <<'P' || true
import base64, io, sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("RGB"); im.thumbnail((640, 640)); b = io.BytesIO(); im.save(b, "JPEG", quality=60)
print("SHOT", sys.argv[1], im.size, base64.b64encode(b.getvalue()).decode())
P
done
adb shell wm size reset; adb shell wm density reset
grep -q "state 1" "$OUT/player.txt" && echo YOUTUBE_PLAYED
