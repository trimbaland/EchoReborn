#!/usr/bin/env python3
"""Install the current app over 0.4.4 on an emulator and check that nothing saved is lost.

    update_check.py old.apk new.apk

Both must carry the same certificate. The saved data is made up; it is in the form 0.4.4
writes. Sign-ins encrypted by the device (Spotify, Smart Life) are not covered.
"""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET
APP = "org.echoreborn.display"; OUT = "update-check"; os.makedirs(OUT, exist_ok=True); failed = []

def adb(*a, data=None, timeout=180):
    return subprocess.run(["adb", *a], input=data, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout).stdout
def sh(cmd, **k): return adb("shell", cmd, **k).decode("utf-8", "replace").replace("\r", "")
def shot(name):
    with open(f"{OUT}/{name}.png", "wb") as f: f.write(adb("exec-out", "screencap", "-p"))
def check(name, ok, detail=""):
    print(("PASS  " if ok else "FAIL  ") + name + (f"   [{detail}]" if detail else ""), flush=True)
    if not ok: failed.append(name)
def prefs(name):
    text = adb("exec-out", f"run-as {APP} cat shared_prefs/{name}.xml").decode("utf-8", "replace")
    try: return {e.get("name"): e.text if e.tag == "string" else e.get("value") for e in ET.fromstring(text)}
    except ET.ParseError: return {}
def save(name, values):
    root = ET.Element("map")
    for k, v in values.items():
        if isinstance(v, bool): ET.SubElement(root, "boolean", name=k, value=str(v).lower())
        elif isinstance(v, int): ET.SubElement(root, "int", name=k, value=str(v))
        else: ET.SubElement(root, "string", name=k).text = v
    # As Android does it: a plain line break in an attribute-free element is kept, tabs too.
    adb("shell", f"run-as {APP} sh -c 'mkdir -p shared_prefs; cat > shared_prefs/{name}.xml'", data=ET.tostring(root, encoding="utf-8", xml_declaration=True))
def version(): return re.search(r"versionName=(\S+)", sh(f"dumpsys package {APP}")).group(1)
def alive(): return bool(sh(f"pidof {APP}").strip())

old, new = sys.argv[1:]
print(adb("install", old).decode()); before = version(); check("starts from 0.4.4", before == "0.4.4", before)
sh(f"am start -n {APP}/.MainActivity"); time.sleep(6); sh(f"am force-stop {APP}"); time.sleep(1)
now = int(sh("date +%s")) * 1000; hour = 3_600_000
settings = "v1\tH24\tES\t-1\t390\t600\t1020\t1320\t0.08\t120\t1\tSampletown\t0\tfalse\ttrue\tfalse\t45"
save("echo_reborn", {"settings": settings, "pepe_migrated": True, "wake_enabled": False,
     "timers": f"v1\t3\n1\tPasta\tRUNNING\t{hour}\t{now + hour}\t{hour}\t0\n2\tHorno\tPAUSED\t{hour}\t{now + hour}\t3540000\t0",
     "shopping": "v1\t3\n1\tLeche\t1\t1\n2\tPiñones\t0\t2"})
save("echo_reborn_secrets", {"gemini_key": "not-a-real-key-1234"})
sh(f"am start -n {APP}/.MainActivity"); time.sleep(6); shot("1-old"); was, key = prefs("echo_reborn"), prefs("echo_reborn_secrets")
check("0.4.4 opens with the saved data", alive() and was.get("settings") == settings and "Pasta" in was.get("timers", "") and "Piñones" in was.get("shopping", ""), str(was)[:300])

out = adb("install", "-r", new).decode().strip(); after = version(); check("installs over it without removing it", "Success" in out and after != before, f"{before} -> {after}")
# Android tells the new version it was installed, and it saves the timers again so they ring on time. Newer versions
# add fields at the end of each line; everything 0.4.4 wrote must still be there. How soon that happens varies.
def kept(old, new):
    a, b = [[l.split("\t") for l in x.split("\n")] for x in (old, new)]
    return len(a) == len(b) and all(y[:len(x)] == x for x, y in zip(a, b))
time.sleep(3); got, now_key = prefs("echo_reborn"), prefs("echo_reborn_secrets")
lost = [k for k in ("settings", "shopping") if got.get(k) != was.get(k)] + ([] if kept(was.get("timers", ""), got.get("timers", "")) else ["timers"]) + ([] if now_key == key else ["key"])
check("the install itself loses nothing", not lost, f"changed: {lost} {got}"[:400] if lost else "")
sh("logcat -c"); sh(f"am start -n {APP}/.MainActivity --ez trace true"); time.sleep(8); shot("2-new")
trace = [l for l in sh("logcat -d -s EchoRebornTrace:V").splitlines() if "screen=" in l]; last = trace[-1].split(": ", 1)[-1] if trace else "(no trace)"
check("the new version opens on the clock", alive() and "screen=HOME" in last, last[:160])
check("both timers are there, one running and one paused", re.search(r"RUNNING:3[45]\d\d", last) and "PAUSED:3540" in last)
check("one item is still to buy", "list=1" in last)
got = prefs("echo_reborn"); check("every setting has its old value", got.get("settings", "").split("\t")[:17] == settings.split("\t"), got.get("settings", "").replace("\t", " "))
check("the assistant key is still there", prefs("echo_reborn_secrets").get("gemini_key") == "not-a-real-key-1234")
crashes = sh("logcat -d -s AndroidRuntime:E EchoRebornRecovery:V"); check("nothing failed on the way", APP not in crashes and "EchoRebornRecovery:" not in crashes, crashes[-300:])
sys.exit(1 if failed else 0)
