#!/usr/bin/env python3
"""Puts the real app through a rough few weeks in a few minutes, on a running
Android 11 emulator sized like the Echo Show 5. Exits 1 if anything breaks.

Usage: stability_check.py [random touches, default 5000]
"""
import base64, hashlib, http.server, json, os, re, socket, struct, subprocess, sys, threading, time

APP = "org.echoreborn.display"
OUT = "stability-check"
# Started by hand, the run is a long soak with fresh random touches each time.
LONG = os.environ.get("GITHUB_EVENT_NAME") == "workflow_dispatch"
EVENTS = int(sys.argv[1]) if len(sys.argv) > 1 else 40000 if LONG else 5000
SEED = int(time.time()) if LONG else 20261223
os.makedirs(OUT, exist_ok=True)
results = []


def adb(*args, timeout=60, binary=False):
    r = subprocess.run(["adb", *args], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL if binary else subprocess.STDOUT, timeout=timeout)
    return r.stdout if binary else r.stdout.decode("utf-8", "replace").replace("\r", "")


def sh(cmd, **k): return adb("shell", cmd, **k)
def start(extras="", flags=""): return sh(f"am start {flags} -n {APP}/.MainActivity --ez trace true {extras}")
def pid(): return sh(f"pidof {APP}").strip().split(" ")[0]
def shot(name): open(f"{OUT}/{name}.png", "wb").write(adb("exec-out", "screencap", "-p", binary=True))
def tap(x, y): sh(f"input tap {x} {y}")


def check(name, ok, detail=""):
    results.append((name, bool(ok), detail))
    print(("PASS  " if ok else "FAIL  ") + name + (f"   [{detail}]" if detail else ""), flush=True)
    if not ok:
        wanted = re.compile("EchoReborn|AndroidRuntime|ANR in| am_|STANDIN|Force finishing|has died|Killing .*echoreborn|Start proc .*echoreborn")
        for l in [l for l in recent() if wanted.search(l)][-25:]: print("      ", l[:260], flush=True)


cursor, marks = {}, [0]


def mark():
    """Everything before this no longer counts."""
    # Clearing the log is not reliable, so a numbered line says where to begin.
    marks[0] += 1; sh(f"log -t EchoRebornMark number-{marks[0]}-"); cursor.clear()


def recent(*filters):
    lines = adb("logcat", "-d", *filters).splitlines()
    for n in range(len(lines) - 1, -1, -1):
        if f"number-{marks[0]}-" in lines[n]: return lines[n + 1:]
    return lines


def log(tag): return [l for l in recent("-s", f"{tag}:V", "EchoRebornMark:V") if tag in l]


def at(line):
    m = re.search(r"(\d\d):(\d\d):(\d\d\.\d+)", line); return int(m.group(1)) * 3600 + int(m.group(2)) * 60 + float(m.group(3))


def wait(pattern, seconds, tag="EchoRebornTrace"):
    """The next line that matches, never one before the last match, and the seconds between the two by the device's own clock."""
    begun = time.time()
    while True:
        lines = log(tag); seen, since = cursor.get(tag, (0, None))
        for n in range(seen, len(lines)):
            if re.search(pattern, lines[n]):
                cursor[tag] = (n + 1, at(lines[n]))
                return lines[n].split(": ", 1)[-1], at(lines[n]) - since if since else time.time() - begun
        if time.time() - begun > seconds: return None, seconds
        time.sleep(0.4)


def now_state(): return (log("EchoRebornTrace") or ["(no trace)"])[-1].split(": ", 1)[-1]


def numbers():
    p, mem = pid(), sh(f"dumpsys meminfo {APP}", timeout=90)
    def n(pat):
        m = re.search(pat, mem); return int(m.group(1)) if m else -1
    return {"pss_mb": n(r"TOTAL(?: PSS)?:\s+(\d+)") // 1024, "java_mb": n(r"Dalvik Heap\s+(\d+)") // 1024, "activities": n(r"Activities:\s+(\d+)"), "views": n(r"Views:\s+(\d+)"),
            "webviews": n(r"WebViews:\s+(\d+)"), "threads": int(sh(f"ls /proc/{p}/task | wc -l").strip() or 0), "files": int(sh(f"ls /proc/{p}/fd | wc -l").strip() or 0)}


def threads():
    names = {}
    for n in sh(f"cat /proc/{pid()}/task/*/comm").split("\n"):
        n = re.sub(r"[\d:_#-]+\w?$", "", n.strip()); names[n] = names.get(n, 0) + 1
    return names


def grown(a, b): return {k: b[k] - a.get(k, 0) for k in b if b[k] > a.get(k, 0)}


def cpu(seconds):
    """Share of one core the app uses while left alone."""
    p = pid()
    def ticks():
        f = sh(f"cat /proc/{p}/stat").rsplit(")", 1)[-1].split(); return int(f[11]) + int(f[12])
    a = ticks(); time.sleep(seconds); return (ticks() - a) / seconds  # 100 ticks a second


# ---------------------------------------------------------------- a stand-in for Gemini

class Gemini(threading.Thread):
    """One scripted conversation per connection. Never contacts Google."""
    def __init__(self):
        super().__init__(daemon=True)
        self.s = socket.socket(); self.s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); self.s.bind(("127.0.0.1", 8765)); self.s.listen(8)
        self.play = None; self.heard = []; self.setups = []; self.closed = threading.Event(); Gemini.now = self

    def run(self):
        while True:
            c, _ = self.s.accept(); threading.Thread(target=self.serve, args=(c,), daemon=True).start()

    @staticmethod
    def send(c, obj):
        b = json.dumps(obj).encode(); n = len(b)
        c.sendall(bytes([0x81]) + (bytes([n]) if n < 126 else bytes([126]) + struct.pack(">H", n) if n < 65536 else bytes([127]) + struct.pack(">Q", n)) + b)

    @staticmethod
    def first(c):
        """The opening message, which names the voice and its accent."""
        def read(n):
            b = b""
            while len(b) < n:
                part = c.recv(n - len(b))
                if not part: raise OSError("closed")
                b += part
            return b
        n = read(2)[1] & 127
        if n == 126: n = struct.unpack(">H", read(2))[0]
        elif n == 127: n = struct.unpack(">Q", read(8))[0]
        mask = read(4); body = read(n)
        return json.loads(bytes(x ^ mask[i % 4] for i, x in enumerate(body)))["setup"]

    @staticmethod
    def speech(seconds):
        import math
        pcm = struct.pack(f"<{int(24000 * seconds)}h", *[int(6000 * math.sin(i / 9)) for i in range(int(24000 * seconds))])
        return {"serverContent": {"modelTurn": {"parts": [{"inlineData": {"mimeType": "audio/pcm;rate=24000", "data": base64.b64encode(pcm).decode()}}]}}}

    @staticmethod
    def voice(hz, seconds):
        """A buzz with the height of a voice, for the check that Pepe is still himself."""
        import math
        pcm = struct.pack(f"<{int(24000 * seconds)}h", *[int(sum(4000 / h * math.sin(2 * math.pi * hz * h * i / 24000) for h in range(1, 5))) for i in range(int(24000 * seconds))])
        return {"serverContent": {"modelTurn": {"parts": [{"inlineData": {"mimeType": "audio/pcm;rate=24000", "data": base64.b64encode(pcm).decode()}}]}}}

    def serve(self, c):
        self.closed.clear()
        try:
            if self.play == "refuse": c.close(); return
            head = b""
            while b"\r\n\r\n" not in head:
                part = c.recv(4096)
                if not part: return
                head += part
            if self.play == "mute":  # accepts, then never says a word
                while c.recv(4096): pass
                return
            key = re.search(rb"Sec-WebSocket-Key: (\S+)", head).group(1)
            token = base64.b64encode(hashlib.sha1(key + b"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").digest()).decode()
            c.sendall(f"HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: {token}\r\n\r\n".encode())
            self.setups.append(self.first(c))
            threading.Thread(target=self.script, args=(c, self.play), daemon=True).start()
            while True:
                b = c.recv(65536)
                if not b: break
                self.heard.append(len(b))
        except OSError: pass
        finally: self.closed.set()

    def script(self, c, play):
        try:
            time.sleep(.3)
            if play == "silent": return
            self.send(c, {"setupComplete": {}}); time.sleep(.6)
            if play in ("short", "long", "cut", "timer"):
                self.send(c, {"serverContent": {"inputTranscription": {"text": "test question"}}}); time.sleep(.3)
            if play == "spanish":
                self.send(c, {"serverContent": {"inputTranscription": {"text": "\u00bfQu\u00e9 tiempo hace hoy?"}}}); time.sleep(.3)
                self.send(c, self.speech(.5)); self.send(c, {"serverContent": {"outputTranscription": {"text": "Hoy hace sol."}}}); self.send(c, {"serverContent": {"turnComplete": True}})
            if play == "slip":
                again = "tools" not in self.setups[-1]
                if not again and any("tools" not in x for x in self.setups): return  # listening again after it was read out
                if not again: self.send(c, {"serverContent": {"inputTranscription": {"text": "What is the weather like today?"}}}); time.sleep(.3)
                self.send(c, {"serverContent": {"outputTranscription": {"text": "It is nine degrees and the sun is out."}}})
                for hz in (110, 110, 110) if again else (110, 210, 210, 210): self.send(c, self.voice(hz, .8))
                self.send(c, {"serverContent": {"turnComplete": True}})
            if play == "timer":
                self.send(c, {"toolCall": {"functionCalls": [{"id": "1", "name": "set_timer", "args": {"name": "Pasta", "duration_seconds": 720}}]}}); time.sleep(.5)
            calls = {"recipe": ("show_recipe", {"title": "Tortilla", "language": "es", "serves": "4", "ingredients": ["6 huevos", "1 kg de patatas"], "steps": ["Pela las patatas.", "Cuaja la tortilla 3 minutos por cada lado."]}),
                     "remind": ("set_reminder", {"text": "take the chicken out", "at": sh("date -d @$(( $(date +%s) + 7200 )) +%Y-%m-%dT%H:%M").strip()}), "radio": ("play_radio", {"station": "Test station"})}
            if play in calls:
                self.send(c, {"toolCall": {"functionCalls": [{"id": "1", "name": calls[play][0], "args": calls[play][1]}]}}); time.sleep(.5); play = "timer"
            if play in ("short", "long", "cut", "timer"):
                self.send(c, {"serverContent": {"outputTranscription": {"text": "A test answer."}}})
                for _ in range(8 if play == "long" else 1): self.send(c, self.speech(.5 if play == "long" else .3))
            if play in ("short", "long", "timer"): self.send(c, {"serverContent": {"turnComplete": True}})
            if play == "drop":
                time.sleep(.5); c.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0)); c.close()
        except OSError: pass


# ---------------------------------------------------------------- the checks

def prepare():
    adb("root"); time.sleep(3); adb("wait-for-device")
    sh("wm size 480x960; wm density 195; settings put secure immersive_mode_confirmations confirmed; settings put global auto_time 0; settings put global window_animation_scale 0")
    sh(f"pm grant {APP} android.permission.RECORD_AUDIO")
    adb("logcat", "-G", "8M"); mark()


def opening():
    sh(f"am force-stop {APP}")
    took = re.search(r"TotalTime: (\d+)", start("--ez reset true", "-W"))
    ok, _ = wait("screen=HOME", 15)
    check("opens to the clock", ok, f"{took.group(1) if took else '?'} ms on the emulator")


def alarms():
    def volume():
        m = re.search(r"- STREAM_ALARM:.*?(?:Current:.*?\(speaker\): |streamVolume:)(\d+)", sh("dumpsys audio"), re.S); return int(m.group(1)) if m else -1
    mark(); start("--ei ringIn 3"); ringing, _ = wait("ringing=true", 12)
    sound, _ = wait("ringing with", 5, "EchoRebornAlarm"); time.sleep(1)
    playing = re.search(r"usage=USAGE_ALARM[^\n]*", "\n".join(l for l in sh("dumpsys audio").splitlines() if "state:started" in l))
    shot("ringing"); check("a timer rings aloud", ringing and sound and playing, sound or "no sound started")
    mark(); tap(338, 363); quiet, took = wait("ringing=false", 5); time.sleep(1)
    left = "ServiceRecord" in sh(f"dumpsys activity services {APP}/.TimerRingService")
    check("Stop silences it", quiet and not left, f"{took:.1f} s")
    # A device with no alarm sound and the alarm level at nothing.
    old = sh("settings get system alarm_alert").strip(); sh("settings delete system alarm_alert")
    start("--ei alarmLevel 1"); time.sleep(1)
    before = volume()
    mark(); start("--ei ringIn 3"); sound, _ = wait("ringing with the built-in tone", 12, "EchoRebornAlarm"); time.sleep(1); after = volume()
    playing = [l for l in sh("dumpsys audio").splitlines() if "state:started" in l and "USAGE_ALARM" in l]
    check("still rings with no alarm sound set and the level near zero", sound and playing and before == 1 and after > 1, f"level {before} -> {after}; {sound}")
    tap(338, 363); time.sleep(1)
    if old and old != "null": sh(f"settings put system alarm_alert '{old}'")
    # With a pop-up open.
    mark(); start("--ei ringIn 6 --es screen MUSIC"); time.sleep(2); tap(700, 230); opened, _ = wait("dialogs=1", 4)
    cleared, _ = wait("ringing=true.*dialogs=0", 12); shot("ringing-over-dialog"); check("an open pop-up never hides the alarm", opened and cleared, now_state()[-70:]); tap(338, 363)


def away():
    mark(); start("--ei ringIn 14"); time.sleep(1.5); sh("input keyevent KEYCODE_HOME"); time.sleep(2); sh(f"am kill {APP}"); time.sleep(1)
    gone = not pid(); rang, took = wait("ringing with", 25, "EchoRebornAlarm")
    check("a timer rings after Android has closed the app", gone and rang, "closed: %s, rang: %s" % (gone, bool(rang)))
    time.sleep(2); shot("ringing-while-away"); mark(); start(); on, _ = wait("ringing=true", 10); tap(338, 363); off, _ = wait("ringing=false", 6)
    check("opening the app then shows and stops it", on and off)


def recovery():
    start("--ez reset true --ei ringIn 900"); time.sleep(1.5)
    for kind in ("crash", "thread"):
        old = pid(); mark(); start(f"--es fault {kind}"); time.sleep(5); new = pid()
        start(); state, _ = wait("RUNNING", 10)
        check(f"comes back by itself after a {kind} failure, timer intact", new and new != old and state, f"{old} -> {new}")
    old = pid(); mark(); start("--es screen TIMERS --es fault draw"); time.sleep(3); shot("after-draw-fault")
    check("a screen that cannot be drawn returns to the clock", pid() == old and "screen=HOME" in now_state(), now_state()[:40])
    # A fault that keeps happening must not become an endless loop.
    seen = []
    for _ in range(3): start("--es fault crash"); time.sleep(5); seen.append(pid() or "-")
    sh("am force-stop " + APP); time.sleep(1); sh(f"rm -f /data/data/{APP}/shared_prefs/echo_reborn_problems.xml"); mark(); start("--ez reset true"); ok, _ = wait("screen=HOME", 12)
    check("stops retrying a repeating failure, and opens normally later", "-" in seen and ok, f"processes after each: {seen}")


def clock():
    start("--ez reset true --ei ringIn 600"); time.sleep(2)
    move = lambda s: sh(f"date @{int(sh('date +%s').strip()) + s}")
    for label, s in (("two days on", 172800), ("two days back", -172800), ("56 years back", -56 * 31557600), ("56 years on", 56 * 31557600)):
        mark(); move(s); time.sleep(3); start(); time.sleep(1.5); state = now_state(); left = re.search(r"RUNNING:(\d+)", state)
        check(f"clock corrected {label}: countdown unchanged", left and 480 <= int(left.group(1)) <= 600 and "ringing=false" in state, state[40:140])
    start("--ez reset true"); time.sleep(1); mark(); begun = time.time(); start("--ei ringIn 15"); time.sleep(3); move(86400); early, _ = wait("ringing=true", 6); rang, _ = wait("ringing=true", 16)
    check("a timer rings at the right moment across a clock change", not early and rang, f"after {time.time() - begun:.0f} s of 15"); tap(338, 363); move(-86400); time.sleep(1)


MEDIA = os.path.join(os.path.dirname(os.path.abspath(__file__)), "media")


class Clips(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **k): super().__init__(*a, directory=MEDIA, **k)
    def end_headers(self):
        self.send_header("Access-Control-Allow-Origin", "*"); self.send_header("Access-Control-Allow-Private-Network", "true"); super().end_headers()
    def do_OPTIONS(self): self.send_response(204); self.end_headers()
    def log_message(self, *a): pass


def available(): return int(re.search(r"MemAvailable:\s+(\d+)", sh("cat /proc/meminfo")).group(1)) // 1024


def frames():
    """What the clip itself says: frames shown, dropped and stalls since the mark."""
    out = {"seconds": 0.0, "frames": 0, "dropped": 0, "stalls": 0, "last": ""}
    for l in recent("-s", "chromium:V", "EchoRebornMark:V"):
        m = re.search(r"STANDIN seconds ([\d.]+) frames (-?\d+) dropped (-?\d+) stalls (\d+) (.*?)\"", l)
        if m: out["seconds"] += float(m.group(1)); out["frames"] += max(0, int(m.group(2))); out["dropped"] += max(0, int(m.group(3))); out["stalls"] = int(m.group(4)); out["last"] = m.group(5)
    return out


def pillow():
    """Installed on demand; a folder pip has just made is not yet on this program's path."""
    import importlib, site
    try: from PIL import Image
    except ImportError:
        subprocess.run([sys.executable, "-m", "pip", "install", "-q", "--break-system-packages", "pillow"], check=False)
        site.addsitedir(site.getusersitepackages()); importlib.invalidate_caches()
        from PIL import Image
    return Image


def picture(name):
    """How many different colours the player area shows: a blank one has almost none."""
    shot(name)
    try: return pillow().open(f"{OUT}/{name}.png").convert("RGB")
    except Exception as e: print("INFO  no picture:", repr(e)[:160]); return None


def colours(im, box): return len(im.crop(box).resize((64, 36)).getcolors(4096)) if im else -1


def songs(minutes):
    """A real stream with sound through the app's own player, with the Echo's memory to spare and no more."""
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 8124), Clips); threading.Thread(target=server.serve_forever, daemon=True).start()
    adb("reverse", "tcp:8124", "tcp:8124"); sh("am force-stop " + APP); start("--ez reset true --es screen HOME"); time.sleep(4)
    # Owners of this Echo report about 405 MB free with a browser-based display running, so leave that much before the video starts.
    sh("mkdir -p /data/local/tmp/ballast; mount -t tmpfs -o size=95% tmpfs /data/local/tmp/ballast"); free = available(); take = max(0, free - 405)
    for n in range(6):
        if take < 15: break
        sh(f"dd if=/dev/urandom of=/data/local/tmp/ballast/fill{n} bs=1048576 count={take}", timeout=240); time.sleep(3); take = available() - 405
    print(f"INFO  memory available {free} MB, after ballast {available()} MB", flush=True)
    app = pid()
    for kind in ("vp9", "h264"):
        mark(); start(f"--es screen MUSIC --es player http://127.0.0.1:8124/stand_in_player.js --es youtube clip_{kind}{'_' * (6 - len(kind))}"); on, took = wait("state 1", 30, "EchoRebornYouTube"); time.sleep(8)
        a = picture(f"music-{kind}"); time.sleep(1.2); b = picture("again"); f = frames(); sound = [l for l in sh("dumpsys audio").splitlines() if "state:started" in l and "USAGE_MEDIA" in l]
        box = (48, 104, 432, 320); moving = a and b and a.crop(box).tobytes() != b.crop(box).tobytes()
        corners = [colours(a, c) for c in ((52, 108, 92, 148), (388, 108, 428, 148), (52, 276, 92, 316), (388, 276, 428, 316))]; later = [colours(b, c) for c in ((52, 108, 92, 148), (388, 108, 428, 148), (52, 276, 92, 316), (388, 276, 428, 316))]
        check(f"{kind}: the picture fills its frame", all(max(n, m) > 3 for n, m in zip(corners, later)), f"colours in the corners {corners} and {later}")
        check(f"{kind}: the clip plays, is seen and moves", on and colours(a, box) > 200 and moving, f"starts in {took:.1f} s, {colours(a, box)} colours, {f}")
        check(f"{kind}: its sound is playing", sound and "muted false" in f["last"], (sound or ["none"])[0].strip()[:120])
        print(f"INFO  {kind}: available {available()} MB, app {numbers()['pss_mb']} MB", flush=True)
    sound_choice("video"); copied()
    mark(); start("--es screen HOME"); time.sleep(3); a = picture("home-video"); start("--es screen RECIPE"); time.sleep(3); b = picture("docked-video")
    check("and carries on beside the clock and a recipe", colours(a, (548, 86, 904, 286)) > 200 and colours(b, (744, 104, 946, 306)) > 200 and frames()["frames"] > 30, f"{colours(a, (548, 86, 904, 286))} and {colours(b, (744, 104, 946, 306))} colours")
    mark(); start("--ei ringIn 3"); rang, _ = wait("ringing=true", 10); time.sleep(3); hushed = frames(); tap(338, 363); time.sleep(4); back = frames()
    check("a timer pauses the song and it carries on afterwards", rang and "paused true" in hushed["last"] and "paused false" in back["last"], f"{hushed['last'][-60:]} -> {back['last'][-60:]}")
    Gemini.now.play = "long"; adb("reverse", "tcp:8765", "tcp:8765"); mark(); start("--es live ws://127.0.0.1:8765/"); wait("voice=LISTENING", 10); time.sleep(2.2); low = frames(); wait("voice=OFF", 25); time.sleep(3); high = frames()
    check("it turns down while Pepe talks and up again after", "volume 15" in low["last"] and "volume 100" in high["last"], f"{low['last'][:12]} -> {high['last'][:12]}")
    sh("input keyevent KEYCODE_HOME"); time.sleep(4); mark(); time.sleep(5); gone = frames(); start(); time.sleep(4); again = frames()
    if pid() == app: check("leaving the app stops it, returning carries on", gone["frames"] == 0 and again["frames"] > 20, f"{gone['frames']} then {again['frames']} frames")
    else:
        # Short of memory, Android may close any app that is not in front. The song is then in Recently played.
        check("leaving the app stops it, and Android may close it", gone["frames"] == 0 and pid(), f"process {app} -> {pid()}"); app = pid()
        start("--es screen MUSIC --es player http://127.0.0.1:8124/stand_in_player.js --es youtube clip_vp9___"); time.sleep(6)
    mark(); start("--es screen MUSIC"); begun = time.time(); lows = []
    while time.time() - begun < minutes * 60: time.sleep(10); lows.append(available())
    f = frames(); died = log("EchoRebornRecovery") + [l for l in recent() if re.search("Renderer gone|lowmemorykiller.*(echoreborn|webview)|lmkd.*(echoreborn|webview)", l)]
    check(f"{minutes} minutes without a break", pid() == app and not died and "paused false" in f["last"], f"{f['frames'] / max(1, f['seconds']):.0f} frames a second shown, {f['dropped']} dropped, {f['stalls']} stalls, least memory {min(lows)} MB" + (f"; {died[0][:120]}" if died else ""))
    if LONG or minutes == 3: squeeze(app)
    sh("rm -f /data/local/tmp/ballast/*; umount /data/local/tmp/ballast"); sh("am force-stop " + APP); start("--ez reset true --es screen HOME"); time.sleep(2)


def copied():
    """Pepe's copy of what the player plays, which is what the music is taken out with. Android asks once; over adb it can be allowed for good."""
    def listening():
        """The wake word needs an assistant to wake, so a short talk with the stand-in comes first."""
        Gemini.now.play = "short"; adb("reverse", "tcp:8765", "tcp:8765"); mark(); start("--es screen MUSIC --es live ws://127.0.0.1:8765/"); wait("voice=SPEAKING", 15); start("--ez wake true")
        ready, _ = wait("voice=OFF.*wake=Ready", 40); start("--es screen MUSIC"); return bool(ready)
    mark(); ready = listening()
    check("the app's sound is not copied without permission", not log("EchoRebornCopy"), f"wake word on: {ready}; {log('EchoRebornCopy')}"[:160])
    offered, took = wait("dialogs=1", 40); shot("copy-offer")
    start("--es command 'pause the music'"); time.sleep(2)  # the words of a dialog cannot be read over a moving picture
    pressed = offered and button("Turn on", 25); asked = pressed and button("Start now", 20); shot("copy-question" if not asked else "copy-asked"); by_hand, _ = wait("copying", 15, "EchoRebornCopy")
    check("without it the app says so, and two taps start it", by_hand, f"offered {bool(offered)} after {took:.0f} s, pressed {pressed}, asked {asked}")
    sh("am force-stop " + APP); start("--es screen MUSIC --es player http://127.0.0.1:8124/stand_in_player.js --es youtube clip_vp9___"); time.sleep(6)
    sh(f"appops set {APP} PROJECT_MEDIA allow"); sh("input keyevent KEYCODE_HOME"); time.sleep(2); mark(); start("--es screen MUSIC"); on, took = wait("copying", 15, "EchoRebornCopy"); shot("copying")
    check("once allowed, the copy starts without a question", on, f"{took:.1f} s; {sh('dumpsys activity services ' + APP).count('SpeakerCopy')} service")
    time.sleep(3); mark(); said, _ = wait(r"music \d", 50, "EchoRebornCopy"); level = float(re.search(r"music (\d+)", said).group(1)) if said else 0
    f = frames(); check("the copy holds the video player's sound", level > 50 and "muted false" in f["last"], f"{said}; {f['last'][-60:]}")
    ready = listening(); time.sleep(3); used = cpu(10); start("--ez wake false"); time.sleep(3); rest = cpu(10); gone = "SpeakerCopy" not in sh(f"dumpsys activity services {APP}"); check("switching Pepe off ends it", gone, f"{used:.0f}% of a core with the copy and the wake word, {rest:.0f}% without, wake word on: {ready}")


def squeeze(app):
    """Takes memory away while a song plays, to learn where the player gives out and that the clock does not."""
    mark(); least = available(); gone = None
    for n in range(12):
        sh(f"dd if=/dev/urandom of=/data/local/tmp/ballast/more{n} bs=1048576 count=40", timeout=120); time.sleep(12); least = min(least, available())
        gone = next((l for l in recent() if "Renderer gone" in l), None)
        if gone or pid() != app: break
    f = frames(); print(f"INFO  memory squeezed to {least} MB: player {'lost' if gone else 'still playing' if 'paused false' in f['last'] else 'stopped'}, {f['frames'] / max(1, f['seconds']):.0f} frames a second, {f['dropped']} dropped, {f['stalls']} stalls", flush=True)
    check("the clock outlives the player when memory runs out", pid() == app, now_state()[:60])


def video():
    mark(); start("--es screen MUSIC --es youtube M7lc1UVf-VE"); up, _ = wait("started|ready|error", 40, "EchoRebornYouTube"); time.sleep(2)
    app, page = pid(), sh("pidof com.android.webview:sandboxed_process0:org.chromium.content.app.SandboxedProcessService0:0").strip()
    if not page: page = next((l.split()[0] for l in sh("ps -A -o PID,NAME").splitlines() if "sandboxed_process" in l), "")
    sh(f"kill -9 {page}"); gone, _ = wait("Renderer gone", 8, "EchoRebornYouTube"); time.sleep(1)
    check("losing the video player to low memory leaves the clock running", page and gone and pid() == app, now_state()[-40:])
    start("--es youtube M7lc1UVf-VE"); time.sleep(6); before = numbers()["webviews"]; sh(f"am send-trim-memory {APP} RUNNING_CRITICAL"); start("--ez reset true --es screen HOME"); time.sleep(1)
    check("survives a low-memory warning", pid() == app, f"web views {before}")


def talking(server):
    live = "--es live ws://127.0.0.1:8765/"; adb("reverse", "tcp:8765", "tcp:8765")
    start("--ez reset true"); time.sleep(1)
    def talk(play): server.play = play; server.heard.clear(); mark(); start(live)
    talk("short"); a, _ = wait("voice=SPEAKING", 10); b, took = wait("follow=true", 8); shot("pepe"); c, idle = wait("voice=OFF", 16)
    check("a reply shorter than the speaker's buffer finishes", a and b and c, f"listening again after {took:.1f} s, closed after {idle:.0f} s more")
    check("the microphone reaches the assistant", sum(server.heard) > 20000, f"{sum(server.heard) // 1024} KB")
    talk("long"); a, _ = wait("voice=SPEAKING", 10); b, took = wait("follow=true", 12); check("a four second reply is heard to the end", a and b and took > 2.5, f"{took:.1f} s"); wait("voice=OFF", 16)
    talk("timer"); a, _ = wait("voice=(LISTENING|SPEAKING).*timers=.RUNNING:7", 10); c, took = wait("voice=OFF.*RUNNING:7", 10); check("a spoken timer is set and the conversation closes", a and c, f"{took:.1f} s after it was set"); start("--ez reset true")
    server.setups.clear(); talk("spanish"); a, _ = wait("voice=SPEAKING", 12); b, _ = wait("follow=true", 8); wait("voice=OFF", 16)
    accents = [x["generationConfig"]["speechConfig"].get("languageCode") for x in server.setups]
    check("Spanish on an English display is answered by the Spanish voice", a and b and accents == ["en-GB", "es-ES"], str(accents))
    server.setups.clear(); talk("spanish"); wait("voice=SPEAKING", 12); wait("voice=OFF", 20)
    accents = [x["generationConfig"]["speechConfig"].get("languageCode") for x in server.setups]
    check("and straight away the next time", accents == ["es-ES"], str(accents))
    server.setups.clear(); talk("slip"); a, _ = wait("voice=SPEAKING", 12); b, _ = wait("follow=true", 16); noted = [l.split(": ", 1)[-1] for l in log("EchoRebornVoice") if "voice changed" in l]; wait("voice=OFF", 16)
    tools = ["tools" in x for x in server.setups]
    check("an answer that slips into another voice is stopped and read again", a and b and noted and tools.count(False) == 1 and tools[-2:] == [False, True], f"{noted}; tools {tools}")
    talk("cut"); a, _ = wait("voice=SPEAKING", 10); b, took = wait(r"error=\[Connection lost", 22); check("losing Wi-Fi mid-answer is noticed", a and b and took < 20, f"{took:.0f} s"); wait("voice=OFF error=..", 8)
    for play, limit in (("silent", 18), ("mute", 18), ("refuse", 14), ("drop", 14)):
        talk(play); a, _ = wait("voice=CONNECTING", 6); b, took = wait(r"voice=(ERROR|OFF)", limit); why = re.search(r"error=\[(.*?)\]", b or "")
        check(f"assistant {play}: closes and says why", b and why and why.group(1), f"{took:.0f} s, {why.group(1) if why else ''!r}"); time.sleep(5)
    # Impatient use: open and close many times, then make sure it still answers.
    server.play = "long"; mark(); start(live); time.sleep(1.2)
    for _ in range(12): tap(480, 60); time.sleep(.15); tap(480, 392); time.sleep(.35)
    time.sleep(1); tap(480, 60); wait("voice=OFF", 6); time.sleep(1.5); talk("short"); a, _ = wait("voice=SPEAKING", 12)
    check("opening and closing a dozen times leaves it working", a); wait("voice=OFF", 20)
    # Wake word on the emulator's silent microphone.
    mark(); start("--ez wake true"); a, took = wait("wake=Ready", 20); used = cpu(15) if a else -1; check("the wake word listener starts", a, f"{took:.1f} s; {used:.0f}% of one emulator core")
    talk("short"); wait("voice=SPEAKING", 10); mark(); b, _ = wait("wake=Ready", 25); check("and listens again after a conversation", b); start("--ez wake false")


class Broadcast(http.server.BaseHTTPRequestHandler):
    """A radio station: one endless MP3 stream and one in the segmented form the BBC uses. `off` is a dropped connection."""
    off, listeners = False, 0
    protocol_version = "HTTP/1.0"
    def log_message(self, *a): pass
    def do_GET(self):
        if Broadcast.off: self.send_error(503); return
        if self.path.endswith(".ts"):
            b = open(os.path.join(MEDIA, f"radio-{int(re.search(r'(\d+)', self.path).group(1)) % 5}.ts"), "rb").read(); self.answer("video/mp2t", b); return
        if self.path.endswith(".m3u8"):
            n = int(time.time() / 4); self.answer("application/vnd.apple.mpegurl", ("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n#EXT-X-MEDIA-SEQUENCE:%d\n" % n + "".join("#EXT-X-DISCONTINUITY\n" * (k % 5 == 0) + f"#EXTINF:4.0,\nseg{k}.ts\n" for k in range(n, n + 4))).encode()); return
        self.send_response(200); self.send_header("Content-Type", "audio/mpeg"); self.send_header("icy-name", "Test"); self.end_headers()
        data = open(os.path.join(MEDIA, "radio.mp3"), "rb").read(); rate, begun, sent = 8000, time.time(), 0; Broadcast.listeners += 1
        try:
            while not Broadcast.off:
                if sent < (time.time() - begun + 8) * rate: self.wfile.write((data + data)[sent % len(data):][:4096]); sent += 4096
                else: time.sleep(.1)
        except OSError: pass
        finally: Broadcast.listeners -= 1
    def answer(self, kind, b): self.send_response(200); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)


def shaped():
    """What Android's mixer says: the outputs that are playing now, and which of them the chosen sound is working on."""
    playing = [t for t in re.split(r"\n(?=Output thread )", sh("dumpsys media.audio_flinger")) if t.startswith("Output thread") and re.search(r"Standby: no", t)]
    return playing, [t for t in playing if re.search(r"(?s)Effect Chains.*(Dynamics|Equalizer)", t)]


def sound_choice(where):
    """The chosen sound has to land on the output the music uses, and go completely when Original is chosen."""
    mark(); start("--ei sound 1"); on, _ = wait("on: shape 1", 8, "EchoRebornSound"); time.sleep(2); playing, on_it = shaped()
    open(f"{OUT}/mixer-{where}.txt", "w").write("\n=====\n".join(playing))
    check(f"the Fuller sound works on the {where}", on and playing and len(on_it) == len(playing), f"{on}; {len(on_it)} of {len(playing)} playing outputs")
    level = sh("media volume --stream 3 --get"); now = re.search(r"volume is (\d+)", level); before = int(now.group(1)) if now else 5
    mark(); start("--ei sound 2"); other, _ = wait("on: shape 2", 8, "EchoRebornSound"); sh(f"media volume --stream 3 --set {before + 3}"); time.sleep(2); still = bool(shaped()[1]); sh(f"media volume --stream 3 --set {before}")
    start("--ei sound 0"); time.sleep(2); left = shaped()[1]
    check(f"changing the sound and the volume on the {where}, then back to Original", other and still and not left and not log("AndroidRuntime"), f"{len(left)} effects left")


def sounding(usage="USAGE_MEDIA"): return [l for l in sh("dumpsys audio").splitlines() if "state:started" in l and usage in l]


def radio():
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 8126), Broadcast); threading.Thread(target=server.serve_forever, daemon=True).start(); adb("reverse", "tcp:8126", "tcp:8126"); on = "--es radio http://127.0.0.1:8126/live"
    start("--ez reset true --es screen MUSIC"); time.sleep(1); before = numbers(); app = pid()
    for kind in ("mp3", "m3u8"):
        mark(); start(f"{on}.{kind}"); a, took = wait("radio=true/NONE", 25); time.sleep(6)
        check(f"radio plays ({kind})", a and sounding() and "radio=true/NONE" in now_state(), f"after {took:.1f} s; {log('EchoRebornRadio')[-1].split(': ', 1)[-1] if log('EchoRebornRadio') else ''}")
    mark(); start(on + ".mp3"); wait("radio=true/NONE", 25); start("--es screen MUSIC"); time.sleep(2); shot("radio"); start("--es screen HOME"); time.sleep(1.5); shot("radio-home"); n = numbers()
    print(f"INFO  radio adds {n['pss_mb'] - before['pss_mb']} MB to the app; media service {sh('dumpsys meminfo media.extractor 2>/dev/null | grep TOTAL | head -1').split()[1:2]}", flush=True)
    sound_choice("radio")
    mark(); Broadcast.off = True; lost, _ = wait("radio=false", 40); time.sleep(5); Broadcast.off = False; back, took = wait("radio=true/NONE", 45); check("a dropped station comes back by itself", lost and back, f"{took:.0f} s after it was lost")
    mark(); start("--ei ringIn 3"); rang, _ = wait("ringing=true radio=false|ringing=true.*radio=false", 12); time.sleep(3.5); quiet = not sounding(); start("--ez wakeWord true"); off, took = wait("ringing=false", 6)
    # The radio can be back within the same tenth of a second, and then one line says both.
    again = off if off and "radio=true/NONE" in off else None
    if not again: again, took = wait("radio=true/NONE", 20)
    check("an alarm silences the radio; “Hey Pepe” stops it and the radio returns", rang and quiet and off and again, f"{took:.1f} s later")
    sh("input keyevent KEYCODE_HOME"); time.sleep(3); hushed = not sounding(); mark(); start(); again, _ = wait("radio=true/NONE", 20); check("leaving the app stops the radio, returning brings it back", hushed and again and pid() == app)
    mark(); start("--es radio http://127.0.0.1:9/none"); time.sleep(5); start("--es screen TIMERS"); moved, _ = wait("screen=TIMERS", 5); check("a dead station leaves the display usable", moved and pid() == app, now_state()[:120])
    for _ in range(15): start(on + ".mp3"); start("--es radio http://127.0.0.1:9/none")
    mark(); start(on + ".mp3"); a, _ = wait("radio=true/NONE", 30); time.sleep(3)
    for _ in range(12):  # this side only learns that a listener has gone when it next writes to it
        if Broadcast.listeners > 1: time.sleep(2)
    # Host and device can disagree: adb, between them, may keep a connection the player has closed. Say what the device itself holds (01 is open; 1FBE is 8126).
    held = [l.split() for l in sh("cat /proc/net/tcp /proc/net/tcp6").splitlines() if re.search(r":1FBE 0", l) and len(l.split()) > 7]; held = [f"{'open' if l[3] == '01' else 'state ' + l[3]} by {l[7]}" for l in held if l[2].endswith(":1FBE")]
    check("changing station thirty times leaves one stream open", a and Broadcast.listeners <= 1 and len(sounding()) == 1, f"{Broadcast.listeners} listening, {len(sounding())} sounding; on the device: {held}"); start("--ez reset true --es screen HOME")
    # Real broadcasters and the real station directory. Reported, not required: a build must not fail because a station is off the air.
    heard = []
    for name in ("Cadena SER", "LOS40", "COPE", "Onda Cero", "CADENA 100", "Cadena Dial", "Rock FM", "Kiss FM", "Radio Nacional", "Europa FM", "Radio 3", "Radio Clásica", "BBC Radio 2", "BBC Radio 4", "BBC Radio 6 Music", "Classic FM", "Heart", "Smooth Radio"):
        start("--ez reset true"); time.sleep(2); silent = not sounding(); mark(); start(f"--es tune '{name}'"); playing, took = wait(r"playing \d+", 60, "EchoRebornRadio"); time.sleep(6)
        lines = "\n".join(log("EchoRebornRadio")); number = re.search(r"playing (\d+)", playing or ""); source = re.search(rf"opening {number.group(1)} (\S+)", lines) if number else None
        ok = silent and source and "127.0.0.1" not in source.group(1) and sounding() and "radio=true/NONE" in now_state(); heard.append(bool(ok))
        print(f"INFO  station {name}: {'plays within %.0f s from %s' % (took, source.group(1)) if ok else 'no; ' + (now_state()[-60:] + ' ' + ' / '.join(l.split(': ', 1)[-1] for l in lines.splitlines()[:9])).replace(chr(10), ' ')}", flush=True)
        if name in ("LOS40", "BBC Radio 2"): start("--es screen MUSIC"); time.sleep(1); shot("radio-real-" + name.replace(" ", "-").lower())
    print(f"INFO  station {sum(heard)} of {len(heard)} real stations played", flush=True)
    for name in ("Radio Nacional", "Rock FM", "COPE", "Onda Cero", "Radio 3"):
        mark(); start(f"--es stations '{name}'"); time.sleep(8)
        for l in log("EchoRebornStations")[:7]: print("INFO  station list", l.split(": ", 1)[-1][:170], flush=True)
    start("--ez reset true")


def sealed(code, kind, **fields):
    """What the phone page's script makes of a form."""
    import hmac
    mac = lambda k, *p: hmac.new(k, b"".join(p), hashlib.sha256).digest()
    key = hashlib.sha256(f"echo-reborn/1/{code}".encode()).digest(); n = os.urandom(16); data = bytearray(json.dumps({"kind": kind, "fields": fields}).encode())
    for i in range(0, len(data), 32):
        for j, b in enumerate(mac(mac(key, b"encrypt"), n, struct.pack(">I", i // 32))[:len(data) - i]): data[i + j] ^= b
    e = lambda b: base64.b64encode(bytes(b)).decode(); return json.dumps({"n": e(n), "c": e(data), "t": e(mac(mac(key, b"verify"), n, bytes(data)))})


RECIPE = "Lemon pasta\nServes 2\nIngredients\n- 250 g pasta\n- 1 lemon\nMethod\n1. Boil the pasta for 10 minutes.\n2. Toss with the lemon.\n"


def web(link, request):
    """One request to the page, over the emulator's own network address as a phone would reach it. Android 11 has no curl."""
    open("/tmp/request.txt", "wb").write(request.encode()); adb("push", "/tmp/request.txt", "/data/local/tmp/request.txt")
    host, port = link.split("//")[1].split("/")[0].split(":"); return sh(f"nc -w 5 {host} {port} < /data/local/tmp/request.txt", timeout=90)


def phone():
    def post(link, body):
        r = web(link, f"POST /send HTTP/1.1\r\nHost: display\r\nContent-Type: application/json\r\nContent-Length: {len(body)}\r\n\r\n{body}").split("\n\n", 1)[-1]
        return json.loads(r) if r.strip().startswith("{") else {"ok": None, "message": r.strip()[:120]}
    start("--ez reset true"); mark(); start("--es phone ''"); link, _ = wait("http", 8, "EchoRebornPhone"); link = (re.search(r"http://\S+", link or "") or [""])[0]
    if not link: check("the phone page opens", False, now_state()[:80]); return
    code = link.split("#")[1].split(".")[0]; time.sleep(1); shot("set-up")
    page = web(link, "GET / HTTP/1.1\r\nHost: display\r\n\r\n"); check("the phone page opens", "Kitchen display" in page and code not in page, f"{len(page) // 1024} KB")
    r = post(link, sealed(code, "shopping", text="milk\n- eggs, bread")); a, _ = wait("list=3", 6); check("shopping sent from a phone arrives", r["ok"] and a, r["message"])
    r = post(link, sealed("000000000000", "shopping", text="junk")); check("a wrong code is refused", r["ok"] is False and "list=3" in now_state(), r["message"])
    for kind, fields in (("town", {"town": "Murcia, Spain"}), ("town", {"town": "Qwxzy"}), ("gemini", {"key": "AIza" + "x" * 35}), ("youtube", {"key": "AIza" + "x" * 35}), ("tapo", {"email": "a@example.com", "password": "x"})):
        begun = time.time(); r = post(link, sealed(code, kind, **fields)); print(f"INFO  phone {kind} {list(fields.values())[0][:12]}: {r['ok']} {r['message'][:150]!r} in {time.time() - begun:.0f} s", flush=True)
        if kind in ("gemini", "youtube"): check(f"a made-up {kind} key is not accepted", r["ok"] is False, r["message"][:90])
    shot("set-up-after"); r = post(link, sealed(code, "recipe", text=RECIPE)); a, _ = wait("screen=RECIPE.*recipe=1", 6); time.sleep(1); shot("recipe-ingredients"); check("a recipe pasted on a phone opens on the display", r["ok"] and a, r["message"])
    closed = "HTTP/1.1" not in web(link, "GET / HTTP/1.1\r\nHost: display\r\n\r\n"); check("and the page closes behind it", closed)
    tap(700, 412); time.sleep(1); shot("recipe-step"); mark(); tap(120, 332); a, _ = wait("RUNNING:(600|595)", 5); check("the time in a step starts a timer with one tap", a, now_state()[40:150])
    old = pid(); sh("am force-stop " + APP); mark(); start("--es screen RECIPES"); a, _ = wait("screen=RECIPES.*recipe=1", 10); time.sleep(1); shot("recipes"); check("recipes are still there after a restart", a and pid() != old)
    mark(); start("--es phone recipe"); wait("http", 8, "EchoRebornPhone"); sh("input keyevent KEYCODE_HOME"); time.sleep(2); start(); a, _ = wait("screen=HOME", 8); check("leaving the app closes the page", a)
    start("--ez reset true --es screen HOME")


def button(text, seconds=12):
    """Taps a button of Android's own dialogs, found by its words."""
    until = time.time() + seconds
    while time.time() < until:
        sh("uiautomator dump /data/local/tmp/ui.xml"); xml = sh("cat /data/local/tmp/ui.xml")
        m = re.search(r'text="' + re.escape(text) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml, re.I)
        if m: a, b, c, d = map(int, m.groups()); tap((a + c) // 2, (b + d) // 2); return True
        time.sleep(1)
    print("INFO  on the screen instead of", text, "->", re.findall(r'text="([^"]+)"', xml)[:12], flush=True); return False


def sharing():
    """This one device plays both parts: the display with its code up, and the phone that links to it and shares."""
    share = f"{APP}/.ShareActivity"
    def send(text): sh(f"am start -a android.intent.action.SEND -t text/plain -n {share} --es android.intent.extra.TEXT '{text}'")
    start("--ez reset true"); mark(); start("--es phone link"); link, _ = wait("http", 8, "EchoRebornPhone"); link = (re.search(r"http://\S+", link or "") or [""])[0]
    if not link: check("a phone can be linked", False, now_state()[:80]); return
    at, code = link.split("//")[1].split("/")[0], link.split("#")[1].split(".")[0]
    sh(f"am start -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d 'echoreborn://link?at={at}&code={code}'"); time.sleep(2); shot("share-link")
    asked = button("Link"); said = asked and button("OK", 25); shot("share-linked"); check("a phone is linked with one tap", said)
    start("--es screen HOME"); time.sleep(1); mark(); send("milk, eggs"); asked = button("Shopping list"); a, _ = wait("list=2", 15); shot("share-shopping"); check("then shares with no code", asked and a, now_state()[:120]); button("OK", 6)
    send("https://youtube.com/playlist?list=PL0123456789"); time.sleep(4); shot("share-playlist"); xml_ok = button("OK", 12); check("a playlist without a YouTube key gets an answer from the display", xml_ok)
    send("https://youtu.be/M7lc1UVf-VE"); time.sleep(4); shot("share-song"); check("and so does a single song", button("OK", 12))
    old = pid(); sh("am force-stop " + APP); start("--es screen HOME"); time.sleep(3); mark(); send("bread"); asked = button("Shopping list"); a, _ = wait("list=3", 15); check("and still after a restart", asked and a and pid() != old, now_state()[:120]); button("OK", 6)
    start("--ez reset true --es screen HOME")


def hands_free():
    mark(); start("--ez wake true"); start("--ei ringIn 3"); rang, _ = wait("ringing=true.*wake=Ready|wake=Ready.*ringing=true", 15); time.sleep(1); shot("alarm"); check("the wake word is listened for while an alarm rings", rang, now_state()[-90:])
    start("--ez wakeWord true"); time.sleep(.5); mark(); time.sleep(3); start("--ez wakeWord true"); off, _ = wait("ringing=false", 6); time.sleep(1); shot("alarm-stopped"); check("and stops it", off and "voice=OFF" in now_state()); start("--ez wake false")
    mark(); start("--ei ringIn 3"); wait("ringing=true", 10); time.sleep(3); tap(60, 60); off, _ = wait("ringing=false", 5); check("a tap anywhere stops an alarm", off)
    adb("reverse", "tcp:8765", "tcp:8765"); live = "--es live ws://127.0.0.1:8765/"
    Gemini.now.play = "recipe"; mark(); start(live); a, _ = wait("screen=RECIPE", 12); wait("voice=OFF", 15); shot("recipe-from-pepe"); check("Pepe puts a recipe on the display", a)
    Gemini.now.play = "remind"; mark(); start(live + " --es screen HOME"); a, _ = wait("timers=.RUNNING:7", 12); wait("voice=OFF", 15); start("--es screen HOME"); time.sleep(1); shot("home-reminder"); check("Pepe sets a reminder for a time of day", a, now_state()[40:150])
    move = lambda s: sh(f"date @{int(sh('date +%s').strip()) + s}"); mark(); move(3600); time.sleep(2); start(); a, _ = wait("timers=.RUNNING:3[56]", 6); check("a corrected clock leaves the reminder at its hour", a, now_state()[40:150]); move(-3600); start("--ez reset true")
    sh(f"pm clear {APP}"); sh(f"pm grant {APP} android.permission.RECORD_AUDIO"); mark(); start("--ez welcome true"); a, _ = wait("screen=PHONE", 12); time.sleep(1.5); shot("welcome"); check("a new display starts with what there is to set up", a)
    mark(); start("--ez reset true --es screen HOME"); wait("screen=HOME", 6); time.sleep(1)


def coming_and_going(_):
    start("--es screen HOME"); time.sleep(2); base, names = numbers(), threads()
    for _ in range(25): sh("input keyevent KEYCODE_HOME"); start(); time.sleep(.15)
    for s in ("TIMERS", "MUSIC", "LIGHTS", "WEATHER", "SETTINGS", "PHONE", "RECIPES", "RECIPE", "SHOPPING", "KITCHEN", "VOICE", "CONTROLS", "HOME") * 2: start(f"--es screen {s}")
    time.sleep(2); n = numbers(); check("leaving and returning 25 times leaks nothing", n["activities"] <= 1 and n["threads"] <= base["threads"] + 8 and n["files"] <= base["files"] + 25 and n["pss_mb"] <= base["pss_mb"] + 15, f"{base} -> {n}")
    print("INFO  new threads", grown(names, threads()))


def offline():
    sh("svc wifi disable; svc data disable"); time.sleep(2); mark(); start("--es screen WEATHER"); time.sleep(2); start("--es screen MUSIC"); time.sleep(1); start("--es screen LIGHTS"); time.sleep(2)
    server_free = not log("EchoRebornRecovery"); check("no network: every screen still opens", pid() and server_free, now_state()[:50]); sh("svc wifi enable; svc data enable")


def room_light():
    """Night colours and brightness follow the light in the room. Android's sensor speaks once per change."""
    said = []
    def light(lux): said.append(f"{time.strftime('%H:%M:%S')} set {lux}: {adb('emu', 'sensor', 'set', 'light', str(lux)).strip()}")
    def seen(pattern, seconds):
        found, took = wait(pattern, seconds); return found and int(re.search(r"bright=(\d+)", found).group(1)), took
    # 45% is also what night shows before any reading, so only 65%, what 200 lux gives, proves that one arrived.
    light(50); mark(); start("--ez reset true --ez autoBrightness true --ei theme 3 --es screen HOME"); time.sleep(3); light(200); bright, _ = seen("room=lit bright=65", 15); shot("night-lights-on")
    light(0); dark, took = seen(r"room=dark bright=\d\b", 20); time.sleep(1); shot("night-lights-off")
    light(200); again, back = seen("room=lit bright=65", 15)
    check("night follows the lights in the room", bright and dark and again and dark <= 10, f"{bright}% lit, {dark}% dark after {took:.0f} s, {again}% again after {back:.0f} s")
    if not (bright and dark and again):  # whether the emulator, Android or the app lost the change
        events = sh("dumpsys sensorservice").splitlines(); first = next((n for n, l in enumerate(events) if re.search(r"light.*last \d+ events", l, re.I)), None)
        print("\n".join(["INFO  light " + l.strip() for l in said + (events[first:first + 12] if first is not None else ["no light events listed"])]), flush=True)
    start("--ei theme -1 --ez reset true")


def overnight():
    start("--ez reset true --es screen HOME"); time.sleep(2); before, old = numbers(), pid(); start("--ez refresh true"); time.sleep(5); new = pid(); mark(); start(); ok, _ = wait("screen=HOME", 8); time.sleep(2)
    check("the overnight refresh gives memory back", new and new != old and ok and numbers()["pss_mb"] < before["pss_mb"], f"{before['pss_mb']} MB -> {numbers()['pss_mb']} MB")
    start("--ei ringIn 600"); time.sleep(1); old = pid(); start("--ez refresh true"); time.sleep(3); check("and never happens while a timer runs", pid() == old); start("--ez reset true")


def random_touches(video):
    start("--ez reset true --ez demo true --es screen HOME"); time.sleep(1); base = numbers(); mark(); old = pid()
    if video: start("--es screen MUSIC --es youtube M7lc1UVf-VE"); time.sleep(6)
    out = sh(f"monkey -p {APP} -s {SEED + video} --throttle 25 --pct-touch 62 --pct-motion 26 --pct-majornav 4 --pct-nav 0 --pct-syskeys 0 --pct-appswitch 4 --pct-anyevent 4 --ignore-crashes --ignore-timeouts {EVENTS}", timeout=2400)
    problems = [l for l in recent() if re.search(f"EchoRebornRecovery|Process: {APP}|ANR in {APP}", l)]  # other apps on the emulator have faults of their own
    open(f"{OUT}/monkey.txt", "w").write(out + "\n" + "\n".join(problems))
    check(f"{EVENTS} random touches" + (" with a video loaded" if video else ""), f"Events injected: {EVENTS}" in out and not problems and pid() == old, f"process {old} -> {pid()}")
    if results[-1][1] is False: print("\n".join("       " + l for l in problems[:40] + [l for l in out.strip().splitlines() if "Injection Failed" not in l][-12:]))
    shot("after-random-touches"); sh("input keyevent KEYCODE_BACK; input keyevent KEYCODE_BACK"); start("--ez reset true --es screen HOME"); sh(f"am send-trim-memory {APP} RUNNING_CRITICAL"); time.sleep(5)
    n = numbers(); check("memory settles afterwards", n["activities"] <= 1 and n["java_mb"] <= base["java_mb"] + 24, f"{base} -> {n}")
    print("INFO  idle on the clock uses %.1f%% of one emulator core" % cpu(30))


def main():
    server = Gemini(); server.start()
    prepare(); opening(); time.sleep(3); base = numbers(); print("INFO  at start", base, flush=True)
    only = sys.argv[2] if len(sys.argv) > 2 else ""
    if only == "songs": steps = (radio, lambda: songs(3),)
    else: steps = (alarms, away, recovery, clock, video, lambda: talking(server), radio, phone, sharing, hands_free, offline, lambda: coming_and_going(base), lambda: songs(15 if LONG else 1), lambda: random_touches(0), lambda: random_touches(1), room_light, overnight)
    for step in steps:
        try: print("INFO  seed", SEED) if step is overnight else None; step()
        except Exception as e: check(getattr(step, "__name__", "step"), False, f"the check itself failed: {e!r}")
        try: print("INFO  now", numbers(), flush=True)
        except Exception: pass
    bad = [r for r in results if not r[1]]
    sh("wm size reset; wm density reset")
    small()
    print(f"STABILITY {len(results) - len(bad)} of {len(results)} passed")
    sys.exit(1 if bad else 0)


def small():
    """Small pictures in the log, for reviewers who cannot download build files."""
    try: Image = pillow()
    except ImportError: return
    import io
    for f in sorted(os.listdir(OUT)):
        if not f.endswith(".png"): continue
        try:
            im = Image.open(f"{OUT}/{f}").convert("RGB"); im.thumbnail((560, 560)); b = io.BytesIO(); im.save(b, "JPEG", quality=55)
            print("SHOT", f[:-4], im.size, base64.b64encode(b.getvalue()).decode())
        except OSError: pass


if __name__ == "__main__": main()
