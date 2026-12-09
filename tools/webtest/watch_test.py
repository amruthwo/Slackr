# SPDX-License-Identifier: GPL-3.0-or-later
"""
Joins a running party (a real phone, say) with a phone-sized and a laptop-sized headless Chromium that only
watch: they tap "Tap to watch" but never play, pause or seek. Prints how far apart they play, their own sync
error against the host's clock, and the host's roster. Saves screenshots.
  python3 tools/webtest/watch_test.py http://<host>:47642/ <out dir> [seconds]
"""
import json, os, statistics, sys, time
sys.path.insert(0, os.path.dirname(__file__))
from cdp import Browser

url, out = sys.argv[1], sys.argv[2]
secs = int(sys.argv[3]) if len(sys.argv) > 3 else 30
os.makedirs(out, exist_ok=True)
phone = Browser(9311, 390, 844, mobile=True, scale=2)
laptop = Browser(9312, 1280, 800)
try:
    for b in (phone, laptop):
        b.goto(url)
    time.sleep(2)
    for b in (phone, laptop):
        if b.js("document.querySelector('#profile-dlg').open"):
            b.js("document.querySelector('#pf-save').click()")
    time.sleep(3)
    for b in (phone, laptop):
        if not b.js("started"):
            b.js("document.querySelector('#start-btn').click()")
    print("link:", phone.js("link"), laptop.js("link"), "| party:", phone.js("mesh && mesh.name"))
    print("playlist:", phone.js("playlist.items.map(i => i.title + ' (' + i.videoCodec + ', ' + i.width + 'x' + i.height + ')')"))
    print("state:", phone.js("JSON.stringify(state)"))
    script = ("JSON.stringify({wall: performance.timeOrigin + performance.now(), pos: video.currentTime * 1000, err: syncErr, "
              "rate: video.playbackRate, rs: video.readyState, playing: !video.paused, rtt: clock.bestRtt / 1e6, buf: bufferAheadMs()})")
    t0 = time.time(); diffs = []; errs = {"phone": [], "laptop": []}
    while time.time() - t0 < secs:
        a = json.loads(phone.js(script)); b = json.loads(laptop.js(script))
        d = (a["pos"] + (b["wall"] - a["wall"]) * a["rate"]) - b["pos"]
        if a["playing"] and b["playing"] and time.time() - t0 > 8:
            diffs.append(d); errs["phone"].append(a["err"]); errs["laptop"].append(b["err"])
        print(f"t={time.time() - t0:5.1f}s phone pos={a['pos']:8.0f} err={a['err']:6.1f} rate={a['rate']} rtt={a['rtt']:.1f} buf={a['buf']} | "
              f"laptop pos={b['pos']:8.0f} err={b['err']:6.1f} rate={b['rate']} | apart {d:6.1f} ms")
        time.sleep(1)
    if diffs:
        print(f"\nbrowser vs browser (after 8 s): median {statistics.median(diffs):.1f} ms, max |d| {max(abs(x) for x in diffs):.1f} ms")
        print(f"error vs host clock, median |err|: phone {statistics.median(abs(x) for x in errs['phone']):.1f} ms, "
              f"laptop {statistics.median(abs(x) for x in errs['laptop']):.1f} ms")
    print("roster:")
    for m in json.loads(phone.js("JSON.stringify(roster)")):
        print("  ", m["profile"]["name"], "host" if m.get("isHost") else "", m.get("stats"))
    phone.screenshot(f"{out}/phone.png")
    phone.js("document.querySelector('.tab[data-tab=people]').click()")
    time.sleep(0.5)
    phone.screenshot(f"{out}/phone-people.png")
    laptop.screenshot(f"{out}/laptop.png")
finally:
    phone.close(); laptop.close()
