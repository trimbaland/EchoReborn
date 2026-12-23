#!/usr/bin/env python3
"""Prints what YouTube's player shows, read through a browser's debugging port.
Usage: youtube-inspect.py PORT LABEL [PICTURE]"""
import base64, json, sys, time, urllib.request
import websocket

port, label = sys.argv[1], sys.argv[2]
targets = json.load(urllib.request.urlopen(f"http://127.0.0.1:{port}/json", timeout=10))
SCRIPT = """(function(){var v=document.querySelector('video');return JSON.stringify({at:location.origin+location.pathname,
text:(document.body?document.body.innerText:'').replace(/\\s+/g,' ').slice(0,300),
video:v?{ready:v.readyState,time:v.currentTime,size:v.videoWidth+'x'+v.videoHeight,error:v.error&&v.error.message}:null,
page:innerWidth+'x'+innerHeight,ref:document.referrer,message:(function(){var e=document.querySelector('.ytp-error,.ytp-error-content,yt-player-error-message-renderer');if(!e)return null;var r=e.getBoundingClientRect(),c=getComputedStyle(e);return[e.className||e.tagName,Math.round(r.width)+'x'+Math.round(r.height),c.color,c.display,c.visibility,c.opacity]})(),h264:!!(window.MediaSource&&MediaSource.isTypeSupported('video/mp4; codecs="avc1.4d401e"'))})})()"""
for t in targets:
    if not t.get("webSocketDebuggerUrl") or t.get("type") not in ("page", "iframe"): continue
    ws = websocket.create_connection(t["webSocketDebuggerUrl"], timeout=5, suppress_origin=True)
    ws.send(json.dumps({"id": 1, "method": "Runtime.enable"}))
    contexts, end = [], time.time() + 2
    ws.settimeout(0.5)
    while time.time() < end:
        try: m = json.loads(ws.recv())
        except websocket.WebSocketTimeoutException: continue
        if m.get("method") == "Runtime.executionContextCreated": contexts.append(m["params"]["context"]["id"])
    ws.settimeout(5)
    for n, c in enumerate(contexts):
        ws.send(json.dumps({"id": 10 + n, "method": "Runtime.evaluate", "params": {"expression": SCRIPT, "contextId": c}}))
        while True:
            m = json.loads(ws.recv())
            if m.get("id") == 10 + n: break
        print("INSPECT", label, m.get("result", {}).get("result", {}).get("value", str(m)[:300]))
    if t["type"] == "page" and len(sys.argv) > 3:
        ws.settimeout(15)
        ws.send(json.dumps({"id": 99, "method": "Page.captureScreenshot", "params": {"format": "png"}}))
        while True:
            m = json.loads(ws.recv())
            if m.get("id") == 99: break
        data = m.get("result", {}).get("data")
        if data and "youtube" not in t["url"][:24]:
            with open(sys.argv[3], "wb") as f: f.write(base64.b64decode(data))
    ws.close()
