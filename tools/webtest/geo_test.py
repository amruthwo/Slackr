"""The two geography games in the browser, against the demo host: Pinpointless (spin the globe, drop a pin, lock in,
see how far off everyone was) and Red Flags (a flag, four countries), with Mint Okapi playing by command.
Usage: python3 tools/webtest/geo_test.py <join url> <CMDS file> <screenshot prefix>"""
import sys, time, json
sys.path.insert(0, __file__.rsplit("/", 1)[0])
from cdp import Browser

url, cmds, shot = sys.argv[1], sys.argv[2], sys.argv[3]
fails = 0
def ok(cond, what):
    global fails
    print(("ok   " if cond else "FAIL ") + what)
    if not cond: fails += 1
    return cond
def as_(who, **cmd):
    m = {"t": "playCmd", **cmd}
    if who == "okapi": m["by"] = "okapi"
    with open(cmds, "a") as f: f.write(json.dumps(m, separators=(",", ":")) + "\n")
def wait(b, expr, s=12):
    end = time.time() + s
    while time.time() < end:
        try:
            if b.js(expr): return True
        except RuntimeError: pass
        time.sleep(0.2)
    return False

b = Browser(9397, 390, 844, scale=2)
try:
    b.goto(url)
    wait(b, "!!document.querySelector('#pf-save')", 30)  # a busy computer takes a while
    b.js("document.querySelector('#pf-save') && document.querySelector('#pf-save').click()"); time.sleep(0.5)
    wait(b, "(showTab('games'), document.querySelectorAll('.p-game').length > 0)", 30)
    wait(b, "(document.querySelector('[data-pview=pin]') || { click() {} }).click(), !!document.querySelector('[data-plen]')", 30)  # connected: its start screen has the lengths
    b.js("document.querySelector('[data-pview=list]').click()"); time.sleep(0.4)
    ok(b.js("document.querySelectorAll('.p-game').length") == 10, "ten games on the list")
    me = b.js("nodeId")

    # ---------------------------------------------------------------- Pinpointless
    b.js("document.querySelector('[data-pview=pin]').click()"); time.sleep(0.5)
    ok(b.js("document.querySelectorAll('[data-plen]').length") == 3, "Pinpointless: 3, 5 or 9 cities")
    b.screenshot(shot + "-pin-lobby.png")
    b.js("document.querySelector('[data-plen=\"0\"]').click()"); time.sleep(0.2)
    b.js("document.querySelector('#p-start').click()")
    ok(wait(b, "Play.state().kind === 'pin' && Play.state().phase === 'JOIN'"), "who's playing?")
    as_("okapi", action="JOIN"); as_("host", action="JOIN")
    ok(wait(b, "Play.state().phase === 'PICK' && !!document.querySelector('#p-globe')"), "a city to find, and the globe")
    ok(b.js("Play.state().rounds") == 3, "three cities")
    ok(b.js("Play.state().phaseMs") == 20000, "20 seconds")
    ok(wait(b, "Globe.earth().base", 10), "the earth's picture is here and drawn")
    ok(b.js("(() => { const g = document.querySelector('#p-globe').getBoundingClientRect(), e = document.querySelector('#p-lock').getBoundingClientRect(); return g.width >= g.height && e.bottom <= innerHeight; })()"), "the globe's panel fits, with Lock in below it")
    ok(b.js("document.querySelector('#p-lock').disabled"), "nothing to lock in before a pin")
    # Spin it a little with a drag, then tap the middle.
    b.js("""(() => { const c = document.querySelector('#p-globe'), r = c.getBoundingClientRect();
      const ev = (t, x, y) => c.dispatchEvent(new PointerEvent(t, { pointerId: 1, clientX: x, clientY: y, bubbles: true }));
      ev('pointerdown', r.left + 100, r.top + 100); ev('pointermove', r.left + 160, r.top + 120); ev('pointerup', r.left + 160, r.top + 120); })()""")
    time.sleep(0.3)
    ok(b.js("!document.querySelector('#p-lock').disabled") is False, "a drag isn't a pin")
    b.js("""(() => { const c = document.querySelector('#p-globe'), r = c.getBoundingClientRect();
      const ev = (t) => c.dispatchEvent(new PointerEvent(t, { pointerId: 2, clientX: r.left + r.width * 0.55, clientY: r.top + r.height * 0.45, bubbles: true }));
      ev('pointerdown'); ev('pointerup'); })()""")
    ok(wait(b, "!document.querySelector('#p-lock').disabled", 3), "a tap drops a pin")
    b.screenshot(shot + "-pin-pick.png")
    b.js("Globe.view.lat = 36; Globe.view.lon = -5; document.querySelector('#p-globe').dispatchEvent(new WheelEvent('wheel', { deltaY: -800, cancelable: true }))")
    ok(wait(b, "Globe.earth().sharp.length > 0", 8), "close up, the sharper pictures come")
    b.screenshot(shot + "-pin-close.png")
    as_("okapi", action="DONE", at=[0, 0])
    as_("host", action="DONE", at=[48.86, 2.35])
    b.js("document.querySelector('#p-lock').click()")
    ok(wait(b, "Play.state().phase === 'REVEAL'"), "everyone locked in: the reveal")
    time.sleep(1.3)
    ok(b.js(f"Play.state().km['{me}'] != null && document.querySelectorAll('.p-dist').length === 3"), "how far off each of us was")
    ok(b.js("Play.state().spot.length === 2"), "where it really is")
    b.screenshot(shot + "-pin-reveal.png")
    as_("host", action="END"); ok(wait(b, "Play.state().phase === 'OVER'"), "ended")
    time.sleep(1.5)
    b.screenshot(shot + "-pin-over.png")

    # ---------------------------------------------------------------- Red Flags
    b.js("document.querySelector('[data-pview=list]').click()"); time.sleep(0.3)
    b.js("document.querySelector('[data-pview=flags]').click()"); time.sleep(0.4)
    ok(b.js("[...document.querySelectorAll('[data-plen]')].map(x => x.textContent).join()") == "5 flags,10 flags,15 flags", "Red Flags: 5, 10 or 15")
    b.js("document.querySelector('#p-start').click()")
    ok(wait(b, "Play.state().kind === 'flags' && Play.state().phase === 'JOIN'"), "who's playing?")
    as_("okapi", action="JOIN"); as_("host", action="JOIN")
    ok(wait(b, "Play.state().phase === 'PICK' && document.querySelectorAll('[data-ppick]').length === 4"), "a flag and four countries")
    ok(b.js("Play.state().phaseMs") == 10000, "10 seconds")
    ok(wait(b, "document.querySelector('.p-flag').complete && document.querySelector('.p-flag').naturalWidth > 0", 5), "the flag is drawn")
    b.screenshot(shot + "-flags-pick.png")
    as_("okapi", action="PICK", pick=0); as_("host", action="PICK", pick=1)
    b.js("document.querySelector('[data-ppick=\"2\"]').click()")
    ok(wait(b, "Play.state().phase === 'REVEAL'"), "everyone answered: the reveal")
    time.sleep(1)
    ok(b.js("!!document.querySelector('.g-choice.right')"), "the right answer stands out")
    b.screenshot(shot + "-flags-reveal.png")
    as_("host", action="END"); ok(wait(b, "Play.state().phase === 'OVER'"), "ended")
    time.sleep(1.5)
    b.screenshot(shot + "-flags-over.png")
finally:
    b.close()
print(f"failures: {fails}")
sys.exit(1 if fails else 0)
