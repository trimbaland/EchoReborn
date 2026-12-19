#!/usr/bin/env python3
"""Prepare unsigned APK with an optional *private* town profile. 
Run locally outside public Git; align and sign with official Android tools after.
Never put the personalized APK, keys or profile into public CI artifacts.
"""
import argparse
import json
from pathlib import Path
import zipfile

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument("apk",type=Path)
    ap.add_argument("profile",type=Path)
    ap.add_argument("output",type=Path)
    ns=ap.parse_args()
    raw=ns.profile.read_bytes()
    if len(raw)>4096:
        raise ValueError("Household profile exceeds 4 KiB")
    d=json.loads(raw)
    if not (isinstance(d.get("town"),str) and d["town"].strip() and isinstance(d.get("timezone"),str)
            and -90<=float(d["latitude"])<=90 and -180<=float(d["longitude"])<=180):
        raise ValueError("Invalid town profile")
    asset="assets/household-home.json"
    with zipfile.ZipFile(ns.apk) as src,zipfile.ZipFile(ns.output,"w") as dst:
        for info in src.infolist():
            upper=info.filename.upper()
            if info.filename==asset or (upper.startswith("META-INF/") and
                (upper.endswith((".SF",".DSA",".RSA",".EC","MANIFEST.MF")) or upper.startswith("META-INF/SIG-"))):
                continue
            dst.writestr(info,src.read(info.filename))
        dst.writestr(asset,raw,compress_type=zipfile.ZIP_DEFLATED)
    with zipfile.ZipFile(ns.output) as apk:
        assert apk.testzip() is None and apk.read(asset)==raw
if __name__=="__main__":
    main()
