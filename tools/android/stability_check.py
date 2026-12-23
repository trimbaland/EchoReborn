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
        self.play = None; self.heard = []; self.closed = threading.Event(); Gemini.now = self

    def run(self):
        while True:
            c, _ = self.s.accept(); threading.Thread(target=self.serve, args=(c,), daemon=True).start()

    @staticmethod
    def send(c, obj):
        b = json.dumps(obj).encode(); n = len(b)
        c.sendall(bytes([0x81]) + (bytes([n]) if n < 126 else bytes([126]) + struct.pack(">H", n) if n < 65536 else bytes([127]) + struct.pack(">Q", n)) + b)

    @staticmethod
    def speech(seconds):
        import math
        pcm = struct.pack(f"<{int(24000 * seconds)}h", *[int(6000 * math.sin(i / 9)) for i in range(int(24000 * seconds))])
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
            if play == "timer":
                self.send(c, {"toolCall": {"functionCalls": [{"id": "1", "name": "set_timer", "args": {"name": "Pasta", "duration_seconds": 720}}]}}); time.sleep(.5)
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
    mark(); start("--ei ringIn 6 --es screen MUSIC"); time.sleep(2); tap(612, 341); opened, _ = wait("dialogs=1", 4)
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
        box = (40, 96, 520, 366); moving = a and b and a.crop(box).tobytes() != b.crop(box).tobytes()
        corners = [colours(a, c) for c in ((44, 100, 84, 140), (476, 100, 516, 140), (44, 322, 84, 362), (476, 322, 516, 362))]
        check(f"{kind}: the picture fills its frame", all(n > 5 for n in corners), f"colours in the corners {corners}")
        check(f"{kind}: the clip plays, is seen and moves", on and colours(a, box) > 200 and moving, f"starts in {took:.1f} s, {colours(a, box)} colours, {f}")
        check(f"{kind}: its sound is playing", sound and "muted false" in f["last"], (sound or ["none"])[0].strip()[:120])
        print(f"INFO  {kind}: available {available()} MB, app {numbers()['pss_mb']} MB", flush=True)
    mark(); start("--es screen HOME"); time.sleep(3); a = picture("home-video"); start("--es screen RECIPE"); time.sleep(3); b = picture("docked-video")
    check("and carries on beside the clock and a recipe", colours(a, (600, 104, 912, 306)) > 200 and colours(b, (744, 104, 946, 306)) > 200 and frames()["frames"] > 30, f"{colours(a, (600, 104, 912, 306))} and {colours(b, (744, 104, 946, 306))} colours")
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


def coming_and_going(_):
    start("--es screen HOME"); time.sleep(2); base, names = numbers(), threads()
    for _ in range(25): sh("input keyevent KEYCODE_HOME"); start(); time.sleep(.15)
    for s in ("TIMERS", "MUSIC", "LIGHTS", "WEATHER", "SETTINGS", "RECIPE", "SHOPPING", "KITCHEN", "VOICE", "CONTROLS", "HOME") * 2: start(f"--es screen {s}")
    time.sleep(2); n = numbers(); check("leaving and returning 25 times leaks nothing", n["activities"] <= 1 and n["threads"] <= base["threads"] + 8 and n["files"] <= base["files"] + 25 and n["pss_mb"] <= base["pss_mb"] + 15, f"{base} -> {n}")
    print("INFO  new threads", grown(names, threads()))


def offline():
    sh("svc wifi disable; svc data disable"); time.sleep(2); mark(); start("--es screen WEATHER"); time.sleep(2); start("--es screen MUSIC"); time.sleep(1); start("--es screen LIGHTS"); time.sleep(2)
    server_free = not log("EchoRebornRecovery"); check("no network: every screen still opens", pid() and server_free, now_state()[:50]); sh("svc wifi enable; svc data enable")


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
    if only == "songs": steps = (lambda: songs(3),)
    else: steps = (alarms, away, recovery, clock, video, lambda: talking(server), offline, lambda: coming_and_going(base), lambda: songs(15 if LONG else 1), lambda: random_touches(0), lambda: random_touches(1), overnight)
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
