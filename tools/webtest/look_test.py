# SPDX-License-Identifier: GPL-3.0-or-later
"""
0.1.6 browser fixes, against the demo host: a real touch tap on a phone shows the controls while a video plays (and
another hides them); the theme choice overrides the device's; reduce motion; Loop and Shuffle as icons; the counts
say videos and tracks; Crimes Against Productivity's title shows in dark mode.
  python3 tools/webtest/look_test.py <JOIN url> <out dir>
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
def tap(b, x, y):
    for t in ("touchStart", "touchEnd"):
        b.call("Input.dispatchTouchEvent", type=t, touchPoints=[] if t == "touchEnd" else [{"x": x, "y": y}])
        time.sleep(0.05)

phone = Browser(9391, 390, 844, mobile=True, scale=2)
try:
    phone.call("Emulation.setTouchEmulationEnabled", enabled=True, maxTouchPoints=5)
    phone.call("Emulation.setEmulatedMedia", features=[{"name": "prefers-color-scheme", "value": "dark"}])
    phone.goto(url); time.sleep(1.5)
    if phone.js("document.querySelector('#profile-dlg').open"): phone.js("document.querySelector('#pf-save').click()")
    ok(wait(phone, "link === 'connected' && playlist.items.length > 0"), "joined")
    if not phone.js("started"): phone.js("document.querySelector('#start-btn').click()")

    # Controls: play a video, let them fade, then tap the picture like a finger would.
    first = phone.js("playlist.items.find((i) => !isAudio(i)).itemId")
    phone.js(f"cmd('PLAY_NOW', {{ itemId: '{first}' }})")
    ok(wait(phone, "state && state.playing && !audioNow()"), "a video plays")
    ok(wait(phone, "document.querySelector('#controls').classList.contains('faded')", 8), "the controls fade by themselves once it plays")
    box = phone.js("(() => { const r = document.querySelector('#stage').getBoundingClientRect(); return [r.x + r.width / 2, r.y + r.height / 3]; })()")
    tap(phone, *box); time.sleep(0.4)
    ok(not phone.js("document.querySelector('#controls').classList.contains('faded')"), "a tap on the picture shows them")
    tap(phone, *box); time.sleep(0.4)
    ok(phone.js("document.querySelector('#controls').classList.contains('faded')"), "another tap hides them")
    phone.js("cmd('PAUSE')")

    # Theme: the device says dark; light and dark can be chosen here.
    bg = lambda: phone.js("getComputedStyle(document.documentElement).getPropertyValue('--bg').trim()")
    ok(bg() == "#0f1417", "follows the device (dark) at first")
    phone.js("document.querySelector('#pf-theme').value = 'light'; document.querySelector('#pf-theme').dispatchEvent(new Event('change'))")
    ok(bg() == "#f6fafe", "light, chosen here, wins over the device")
    ok(phone.js("store.get('theme', '')") == "light", "and is remembered")
    phone.js("document.querySelector('#pf-theme').value = 'dark'; document.querySelector('#pf-theme').dispatchEvent(new Event('change'))")
    ok(bg() == "#0f1417", "dark, chosen here")
    phone.js("document.querySelector('#pf-motion').checked = true; document.querySelector('#pf-motion').dispatchEvent(new Event('change'))")
    ok(phone.js("document.documentElement.classList.contains('reduce-motion')"), "reduce motion, switched on here")
    ok(phone.js("getComputedStyle(document.querySelector('.tab')).transitionDuration") in ("0s", "0s, 0s"), "and transitions stop")

    # Up next: icons only, and videos and tracks counted apart.
    phone.js("document.querySelector('.tab[data-tab=next]').click()")
    ok(phone.js("(() => { const b = document.querySelector('[data-act=loop]'); return !!b.querySelector('svg') && b.textContent.trim() === '' && b.getAttribute('aria-label') === 'Loop Up next'; })()"), "Loop is an icon with a label for screen readers")
    ok(phone.js("!!document.querySelector('[data-act=shuffle] svg')"), "Shuffle is an icon")
    ok(phone.js("/\\d+ videos?, \\d+ tracks?/.test(document.querySelector('.list-head .title').textContent)"), "the count says videos and tracks")

    # The Crimes Against Productivity title in dark mode: its first part uses the text color, not near-black.
    phone.js("document.querySelector('.tab[data-tab=games]').click()")
    time.sleep(0.5)
    col = phone.js("(() => { const l = [...document.querySelectorAll('.td-logo')].find((e) => e.textContent.startsWith('Crimes Against')); return l ? getComputedStyle(l).color : ''; })()")
    ok(col not in ("", "rgb(29, 28, 29)"), f"Crimes Against shows in dark mode ({col})")
    phone.screenshot(os.path.join(out, "look-dark.png"))
    # Music on a tall stage: the cover on top, the name and buttons under it, all on screen.
    song = phone.js("playlist.items.find((i) => isAudio(i)).itemId")
    phone.js(f"cmd('PLAY_NOW', {{ itemId: '{song}' }})")
    ok(wait(phone, "audioNow()"), "a song plays")
    phone.js("document.querySelector('#stage').style.cssText += ';height: 640px; flex: none; max-height: none'")
    time.sleep(0.6)
    fits = phone.js("""(() => { const st = document.querySelector('#stage').getBoundingClientRect();
      return ['.as-cover', '.as-title', '.as-btns'].map((q) => document.querySelector(q).getBoundingClientRect())
        .every((r) => r.width > 0 && r.left >= st.left - 1 && r.right <= st.right + 1 && r.bottom <= st.bottom + 1); })()""")
    ok(fits, "on a tall stage the cover, name and buttons all fit")
    ok(phone.js("getComputedStyle(document.querySelector('.as-row')).flexDirection") == "column", "stacked under the cover")
    phone.screenshot(os.path.join(out, "music-tall.png"))
    phone.js("document.querySelector('#stage').style.cssText = ''")
    time.sleep(0.4)
    ok(phone.js("getComputedStyle(document.querySelector('.as-row')).flexDirection") == "row", "side by side on a wide stage")
    phone.js("cmd('PAUSE')")
    phone.js("store.set('theme', ''); store.set('motion', false)")
finally:
    phone.close()
print("FAILS", fails)
sys.exit(1 if fails else 0)
