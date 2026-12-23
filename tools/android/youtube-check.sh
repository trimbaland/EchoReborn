#!/usr/bin/env bash
# Plays public, embeddable videos through the real app on a running emulator
# sized like the Echo Show 5, and reports what the player said. Report only:
# YouTube may refuse a data-centre address, which says nothing about a home,
# so the same video is also tried in this machine's own Chrome for comparison.
set -uo pipefail
APP=org.echoreborn.display
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT=youtube-check; mkdir -p "$OUT"
python3 -m pip install -q --break-system-packages pillow websocket-client 2>&1 | tail -1

# The emulator's own screen is 320x640 and allows twice that, so the long side is given as height.
adb shell wm size 480x960; adb shell wm density 195
adb shell pm grant $APP android.permission.RECORD_AUDIO || true
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell dumpsys webviewupdate | grep -i 'current webview' || true
adb logcat -c
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
start() { adb shell am start -n $APP/.MainActivity "$@" > /dev/null 2>&1; }
pss() { for p in $(adb shell ps -A -o PID,NAME | grep -E "$APP|webview" | awk '{print $1":"$2}'); do
  echo "$(adb shell dumpsys meminfo "${p%%:*}" 2>/dev/null | grep -E 'TOTAL( PSS)?:' | head -1 | awk '{print $3}') KB PSS  ${p#*:}"; done; }

start; sleep 6; echo "--- memory before"; pss
start --es screen MUSIC --es youtube M7lc1UVf-VE; sleep 20; shot music
PID=$(adb shell pidof $APP | tr -d '\r')
adb forward tcp:9222 localabstract:webview_devtools_remote_$PID; python3 "$HERE/youtube-inspect.py" 9222 app "$OUT/inside-app.png" || true
start --es screen HOME; sleep 4; shot home
start --es screen TIMERS; sleep 4; shot docked
echo "--- memory with the player open"; pss
for id in aqz-KE-bpKQ jNQXAC9IVRw; do start --es screen MUSIC --es youtube $id; sleep 12; python3 "$HERE/youtube-inspect.py" 9222 "app-$id" || true; done
adb shell input keyevent KEYCODE_HOME; sleep 4
echo "--- what the player reported"
adb logcat -d -s EchoRebornYouTube:V | grep EchoReborn | tail -40 | tee "$OUT/player.txt"
adb logcat -d | grep -E "FATAL EXCEPTION|chromium.*Uncaught" | tail -10

echo "--- the same video in this machine's Chrome"
mkdir -p "$OUT/web"; cat > "$OUT/web/index.html" <<'H'
<!doctype html><meta name=referrer content=strict-origin-when-cross-origin><div id=p></div><script>
var player,said=[];function onYouTubeIframeAPIReady(){player=new YT.Player('p',{width:480,height:270,videoId:'M7lc1UVf-VE',playerVars:{autoplay:1,mute:1,playsinline:1,origin:location.origin},
events:{onStateChange:function(e){said.push('state '+e.data);document.title=said},onError:function(e){said.push('error '+e.data);document.title=said}}})}</script>
<script src=https://www.youtube.com/iframe_api></script>
H
(cd "$OUT/web" && exec python3 -m http.server 8123 >/dev/null 2>&1) & WEB=$!
google-chrome --headless=new --no-sandbox --remote-debugging-port=9333 --remote-allow-origins='*' --user-data-dir="$(mktemp -d)" http://localhost:8123/ >/dev/null 2>&1 & CHROME=$!
sleep 15; curl -s http://127.0.0.1:9333/json | grep '"title"' | head -3
python3 "$HERE/youtube-inspect.py" 9333 chrome "$OUT/inside-chrome.png" || true
kill $WEB $CHROME 2>/dev/null

# Small copies in the log, because artifacts are not reachable from everywhere this project is worked on.
for n in music home docked inside-app inside-chrome; do
  python3 - "$OUT/$n.png" <<'P' || true
import base64, io, sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("RGB"); im.thumbnail((640, 640)); b = io.BytesIO(); im.save(b, "JPEG", quality=60)
print("SHOT", sys.argv[1], im.size, base64.b64encode(b.getvalue()).decode())
P
done
adb shell wm size reset; adb shell wm density reset
grep -q "state 1" "$OUT/player.txt" && echo YOUTUBE_PLAYED
