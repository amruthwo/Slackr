# SPDX-License-Identifier: GPL-3.0-or-later
"""
Nothing playing, against the demo host: once the last item ends, the stage folds into a slim bar and chat and games
get the whole screen (portrait and landscape); Bingeo says it's for watching; the bar's Play button starts Up next
again and the stage comes back.
  python3 tools/webtest/idle_test.py http://127.0.0.1:47642/#... <out dir>
"""
import os, sys, time
sys.path.insert(0, os.path.dirname(__file__))
from cdp import Browser

url, out = sys.argv[1], sys.argv[2]
os.makedirs(out, exist_ok=True)
fails = 0
def ok(cond, what):
    global fails
    print(("ok   " if cond else "FAIL ") + what)
    if not cond: fails += 1
def wait(b, expr, secs=10):
    end = time.time() + secs
    while time.time() < end:
        if b.js(expr): return True
        time.sleep(0.2)
    return False

phone = Browser(9351, 390, 844, mobile=True, scale=2)
laptop = Browser(9352, 1280, 800)
try:
    for b in (phone, laptop):
        b.goto(url)
    time.sleep(2)
    for b in (phone, laptop):
        if b.js("document.querySelector('#profile-dlg').open"): b.js("document.querySelector('#pf-save').click()")
    ok(wait(phone, "link === 'connected' && playlist.items.length > 0"), "joined, with a playlist")
    for b in (phone, laptop):
        if not b.js("started"): b.js("document.querySelector('#start-btn').click()")
    ok(not phone.js("document.body.classList.contains('idle')"), "something is cued: the stage is there")

    # Play the last item from just before its end: the party stops by itself, with Up next still full.
    last = phone.js("playlist.items.at(-1)")
    phone.js(f"cmd('PLAY_NOW', {{ itemId: '{last['itemId']}', positionMs: {last['durationMs'] - 1500} }})")
    ok(wait(laptop, "!!state && isFinished(state)", 15), "the last item plays to its end")
    for name, b in (("phone", phone), ("laptop", laptop)):
        ok(wait(b, "document.body.classList.contains('idle')"), f"{name}: the stage folds away")
        ok(b.js("document.querySelector('#stage').offsetHeight") == 0, f"{name}: no black box left")
        ok("Up next" in b.js("document.querySelector('#idle-bar').textContent"), f"{name}: the bar shows instead")
    ok("end of Up next" in phone.js("document.querySelector('#idle-bar').textContent"), "it says Up next is done")
    ok("Start over" in phone.js("document.querySelector('#idle-play').textContent"), "and offers to start over")
    ok(laptop.js("document.querySelector('#panel').offsetWidth") > 1200, "laptop: chat gets the full width")
    phone.screenshot(f"{out}/idle-phone-chat.png")
    laptop.screenshot(f"{out}/idle-laptop.png")

    # Games with nothing playing: the whole screen, and Bingeo explains itself.
    phone.js("document.querySelector('.tab[data-tab=games]').click()")
    time.sleep(0.5)
    ok(phone.js("document.querySelector('#panel').offsetHeight") > 700, "phone: the games list gets the whole height")
    phone.screenshot(f"{out}/idle-phone-games.png")
    phone.js("document.querySelector('[data-pview=bingeo]').click()")
    ok(wait(phone, "document.querySelector('#tab-games').textContent.includes(\"Nothing's playing yet\")"), "Bingeo says it's for watching")
    phone.js("document.querySelector('[data-pview=list]').click()")

    # Play from the bar: Up next starts again and the stage comes back.
    phone.js("document.querySelector('#idle-play').click()")
    first = phone.js("playlist.items[0].itemId")
    ok(wait(laptop, f"!!state && state.itemId === '{first}' && !isIdle(state)"), "Start over plays Up next from the top")
    for name, b in (("phone", phone), ("laptop", laptop)):
        ok(wait(b, "!document.body.classList.contains('idle') && document.querySelector('#stage').offsetHeight > 0"), f"{name}: the stage is back")
    phone.js("document.querySelector('[data-pview=bingeo]') && document.querySelector('[data-pview=bingeo]').click()")
    ok(wait(phone, "!document.querySelector('#tab-games').textContent.includes(\"Nothing's playing yet\")"), "and Bingeo's note goes with it")
    phone.js("cmd('PAUSE')")
finally:
    phone.close(); laptop.close()
print("failures:", fails)
sys.exit(1 if fails else 0)
