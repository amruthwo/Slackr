# SPDX-License-Identifier: GPL-3.0-or-later
"""
Web client test against a running host (./gradlew :core:demoHost): a phone-sized and a laptop-sized headless
Chromium join, one presses play, and we measure how far apart the two videos are, using the shared wall clock
of this machine. Screenshots go to the output folder.
  python3 tools/webtest/sync_test.py <join url> <output dir> [seconds] [laptop's join url, e.g. through a bridge]
"""
import json, os, statistics, sys, time
sys.path.insert(0, os.path.dirname(__file__))
from cdp import Browser

url, out = sys.argv[1], sys.argv[2]
secs = int(sys.argv[3]) if len(sys.argv) > 3 else 20
os.makedirs(out, exist_ok=True)

phone = Browser(9301, 390, 844, mobile=True, scale=2)
laptop = Browser(9302, 1280, 800)
try:
    phone.goto(url)
    laptop.goto(sys.argv[4] if len(sys.argv) > 4 else url)
    time.sleep(1.5)
    phone.screenshot(f"{out}/1-phone-join.png")
    # Accept the suggested name: the "Let's go" button.
    for b in (phone, laptop):
        assert b.js("document.querySelector('#profile-dlg').open"), "profile sheet should open on first visit"
        b.js("document.querySelector('#pf-save').click()")
    time.sleep(3)
    print("phone name:", phone.js("profile.name"), "| laptop name:", laptop.js("profile.name"))
    print("link:", phone.js("link"), laptop.js("link"), "| clock ready:", phone.js("clock.ready"), laptop.js("clock.ready"))
    print("playlist:", phone.js("playlist.items.map(i => i.title)"))
    phone.screenshot(f"{out}/2-phone-loaded.png")

    # Play from the phone.
    phone.js("document.querySelector('#play-btn').click()")
    t_play = time.time()
    time.sleep(0.5)
    print("after play: waiting =", phone.js("state && state.waiting"), "playing =", phone.js("state && state.playing"))

    script = "JSON.stringify({wall: performance.timeOrigin + performance.now(), pos: video.currentTime * 1000, err: syncErr, rate: video.playbackRate, rs: video.readyState, playing: !video.paused})"
    diffs, errs = [], {"phone": [], "laptop": []}
    while time.time() - t_play < secs:
        a = json.loads(phone.js(script)); b = json.loads(laptop.js(script))
        # Position each would have at the same wall-clock instant (both play at 1x, near enough).
        d = (a["pos"] + (b["wall"] - a["wall"]) * a["rate"]) - b["pos"]
        if a["playing"] and b["playing"] and time.time() - t_play > 4:
            diffs.append(d); errs["phone"].append(a["err"]); errs["laptop"].append(b["err"])
        print(f"t={time.time() - t_play:5.1f}s phone pos={a['pos']:8.0f} err={a['err']:6.1f} rate={a['rate']} | "
              f"laptop pos={b['pos']:8.0f} err={b['err']:6.1f} rate={b['rate']} | phone-laptop={d:6.1f} ms")
        time.sleep(1)
    if diffs:
        late = diffs[len(diffs) // 2:]
        print(f"\nphone vs laptop, second half: median {statistics.median(late):.1f} ms, max |d| {max(abs(x) for x in late):.1f} ms")
        print(f"self-reported err (median of |err|): phone {statistics.median(abs(x) for x in errs['phone']):.1f} ms, "
              f"laptop {statistics.median(abs(x) for x in errs['laptop']):.1f} ms")

    # Screens: stats overlay, Up next, People, laptop side by side.
    phone.js("setStats(true)")
    time.sleep(1.2)
    phone.screenshot(f"{out}/3-phone-stats.png")
    phone.js("setStats(true)")
    phone.js("document.querySelector('.tab[data-tab=people]').click()")
    time.sleep(0.3)
    phone.screenshot(f"{out}/4-phone-people.png")
    laptop.screenshot(f"{out}/5-laptop.png")

    # Seek from the laptop: both land at 30 s together.
    laptop.js("cmd('SEEK', {positionMs: 30000})")
    time.sleep(4)
    a = json.loads(phone.js(script)); b = json.loads(laptop.js(script))
    print(f"after seek to 30 s: phone {a['pos']:.0f} ms, laptop {b['pos']:.0f} ms, apart {(a['pos'] + (b['wall'] - a['wall'])) - b['pos']:.1f} ms")
    # Pause from the phone.
    phone.js("document.querySelector('#play-btn').click()")
    time.sleep(1.5)
    print("after pause: phone paused =", phone.js("video.paused"), "laptop paused =", laptop.js("video.paused"),
          "| positions", round(phone.js("video.currentTime*1000")), round(laptop.js("video.currentTime*1000")))
    # Profile edit.
    phone.js("document.querySelector('#me-btn').click()")
    time.sleep(0.8)
    phone.screenshot(f"{out}/6-phone-profile.png")
finally:
    phone.close()
    laptop.close()
