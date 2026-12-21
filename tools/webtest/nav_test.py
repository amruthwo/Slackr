"""The browser's Back goes back within the party, against the demo host: through tabs and games screens, an in-app
back button steps back rather than adding to the history, and the party's address (with its key) never changes.
Usage: python3 tools/webtest/nav_test.py <join url> <screenshot prefix>"""
import sys, time
sys.path.insert(0, __file__.rsplit("/", 1)[0])
from cdp import Browser

url, shot = sys.argv[1], sys.argv[2]
fails = 0
def ok(cond, what):
    global fails
    print(("ok   " if cond else "FAIL ") + what)
    if not cond: fails += 1
def back(b): b.js("history.back()"); time.sleep(0.5)
where = lambda b: b.js("[tab, Play.view()].join('/')")

b = Browser(9398, 390, 844, scale=2)
try:
    b.goto(url); time.sleep(1.5)
    b.js("document.querySelector('#pf-save') && document.querySelector('#pf-save').click()"); time.sleep(1.5)
    start, addr = where(b), b.js("location.href")
    ok(start.startswith("chat") or start.startswith("next"), f"opens on chat or up next ({start})")
    b.js("document.querySelector('.tab[data-tab=games]').click()"); time.sleep(0.4)
    b.js("document.querySelector('[data-pview=pin]').click()"); time.sleep(0.4)
    ok(where(b) == "games/pin", "games, Pinpointless's start screen")
    back(b); ok(where(b) == "games/list", "Back: the list of games")
    back(b); ok(where(b) == start, f"Back: the tab before ({where(b)})")
    ok(b.js("location.href") == addr, "the address (and the party key) never changed")
    # An in-app back button steps back instead of piling up entries.
    b.js("document.querySelector('.tab[data-tab=games]').click()"); time.sleep(0.3)
    b.js("document.querySelector('[data-pview=flags]').click()"); time.sleep(0.3)
    n = b.js("history.length")
    b.js("document.querySelector('.p-back').click()"); time.sleep(0.5)
    ok(where(b) == "games/list" and b.js("history.length") == n, "‹ All games goes back, not forward")
    b.js("document.querySelector('#people-strip').click()"); time.sleep(0.3)
    ok(where(b).startswith("people"), "People")
    back(b); ok(where(b) == "games/list", "Back from People: where we were")
    ok(b.js("!!document.querySelector('#tab-games:not(.hidden) .p-game')"), "and the games list is showing")
finally:
    b.close()
print(f"failures: {fails}")
sys.exit(1 if fails else 0)
