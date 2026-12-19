#!/usr/bin/env python3
"""Read-only bounded ADB performance samples. No dependencies beyond Python 3 and adb."""
import argparse
import json
import math
import pathlib
import re
import statistics
import subprocess
import time

PACKAGES = ("org.echoreborn.display", "com.spotify.music")
SCENARIOS = ("idle-home", "music-browse", "music-playing", "lyrics", "recipe",
             "timer", "voice", "music-recipe-timer", "soak-start", "soak-end")

def parse_mem(text):
    # Android versions format totals differently; preferred app summary is
    # per-process TOTAL PSS. Do not count its preceding table's TOTAL twice.
    sections = re.split(r"(?=\*\* MEMINFO in pid )", text)
    pss, swap = [], []
    for section in sections:
        if not re.search(r"\*\* MEMINFO in pid ", section):
            continue
        m = re.search(r"\bTOTAL PSS:\s*(\d+)", section)
        if not m:
            m = re.search(r"^\s*TOTAL\s+(\d+)\s+\d+\s+\d+", section, re.M)
        if m:
            pss.append(int(m.group(1)))
        sw = re.search(r"\bTOTAL SWAP PSS:\s*(\d+)", section)
        if sw:
            swap.append(int(sw.group(1)))
    return {"pss_kib": sum(pss) if pss else None,
            "swap_pss_kib": sum(swap) if swap and len(swap)==len(pss) else None,
            "process_count": len(pss)}

def parse_system(text):
    values = {name: int(v) for name, v in re.findall(
        r"^(MemTotal|MemAvailable|SwapTotal|SwapFree):\s*(\d+)\s+kB", text, re.M)}
    return {k: values.get(k) for k in ("MemTotal", "MemAvailable", "SwapTotal", "SwapFree")}

def parse_cpu(text, package):
    # CPU percentages already averaged by dumpsys over its reported time slice.
    # Aggregate exact package and process suffixes only, never unrelated packages.
    matches = re.findall(r"^\s*(\d+(?:\.\d+)?)%\s+\d+/"+re.escape(package)
                         +r"(?::[^\s:]+)?\s*:\s*", text, re.M)
    return sum(map(float, matches)) if matches else None

def parse_frames(text):
    # The platform's recent frame ring buffer has multiple window sections.
    # FrameCompleted - IntendedVsync is end-to-end frame duration (not tap latency).
    durations = []
    header = None
    for line in text.splitlines():
        line = line.strip()
        if line == "---PROFILEDATA---":
            header = None
        elif line.startswith("Flags,"):
            header = line.split(",")
        elif header is not None:
            cols = line.split(",")
            try:
                flag = int(cols[header.index("Flags")])
                start = int(cols[header.index("IntendedVsync")])
                end = int(cols[header.index("FrameCompleted")])
                if flag == 0 and 0 < start <= end < 9223372036854775807:
                    durations.append((end - start) / 1_000_000)
            except (ValueError, IndexError):
                continue
    durations.sort()
    return {"count": len(durations),
            "p95_ms": round(durations[math.ceil(.95*len(durations))-1], 2) if durations else None,
            "over_33_3_ms": sum(x>33.3 for x in durations)}

def adb_runner(adb, serial):
    prefix = [adb] + (["-s", serial] if serial else [])
    def run(*args):
        try:
            result = subprocess.run(prefix + list(args), capture_output=True,
                                    text=True, timeout=25, check=False)
        except (OSError, subprocess.TimeoutExpired):
            return None
        if result.returncode != 0:
            return None
        return result.stdout
    return run

def collect(run):
    mem = run("shell", "cat", "/proc/meminfo") or ""
    cpu = run("shell", "dumpsys", "cpuinfo") or ""
    out = {"system_kib": parse_system(mem), "apps": {}}
    for pkg in PACKAGES:
        reading = parse_mem(run("shell", "dumpsys", "meminfo", pkg) or "")
        reading["cpu_pct"] = parse_cpu(cpu, pkg)
        out["apps"][pkg] = reading
    out["display_recent_frames"] = parse_frames(
        run("shell", "dumpsys", "gfxinfo", PACKAGES[0], "framestats") or "")
    return out

def stats(values):
    known = [x for x in values if x is not None]
    return {"known": len(known), "median": statistics.median(known) if known else None,
            "max": max(known) if known else None, "min": min(known) if known else None}

def summarize(samples):
    result = {"display_pss_kib": stats([s["apps"][PACKAGES[0]]["pss_kib"] for s in samples]),
              "spotify_pss_kib": stats([s["apps"][PACKAGES[1]]["pss_kib"] for s in samples]),
              "available_kib": stats([s["system_kib"]["MemAvailable"] for s in samples]),
              "display_cpu_pct": stats([s["apps"][PACKAGES[0]]["cpu_pct"] for s in samples])}
    combined = []
    for s in samples:
        p = [s["apps"][pkg]["pss_kib"] for pkg in PACKAGES]
        combined.append(sum(p) if all(v is not None for v in p) else None)
    result["combined_pss_kib"] = stats(combined)
    return result

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--adb", default="adb")
    p.add_argument("--serial", help="Select connected device; not stored in report.")
    p.add_argument("--scenario", required=True, choices=SCENARIOS)
    p.add_argument("--samples", type=int, default=5)
    p.add_argument("--interval", type=float, default=10)
    p.add_argument("--out", type=pathlib.Path, required=True)
    a = p.parse_args()
    if not 1 <= a.samples <= 60 or not 1 <= a.interval <= 300:
        p.error("samples 1-60, interval 1-300 seconds")
    run = adb_runner(a.adb, a.serial)
    if (run("get-state") or "").strip() != "device":
        p.error("No accessible selected adb device. Connect/authorize it; use --serial if needed.")
    info = {prop: (run("shell", "getprop", prop) or "").strip() or None
            for prop in ("ro.product.model", "ro.build.version.sdk", "ro.config.low_ram")}
    samples = []
    for n in range(a.samples):
        samples.append(collect(run))
        print(f"Sample {n+1}/{a.samples}", flush=True)
        if n+1 < a.samples:
            time.sleep(a.interval)
    report = {"scenario": a.scenario, "device": info, "samples": samples,
              "summary": summarize(samples),
              "note": "Missing readings are unknown, not zero. Frame snapshots may overlap; not a tap latency measurement. Physical-device status must be verified separately."}
    # Exclusive creation avoids accidental overwrites of prior measurements.
    with a.out.open("x", encoding="utf-8") as out:
        json.dump(report, out, indent=2)
        out.write("\n")
    print(json.dumps(report["summary"], indent=2))
    print(f"Report: {a.out}")
if __name__ == "__main__":
    main()
