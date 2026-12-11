"""A browser at the party's bare address asks to join: both sides show the same two emoji, the host lets it in, and
the page opens the party as if the QR code had been scanned. Turned away, it says why and can ask again.
Usage: python3 tools/webtest/knock_test.py <join url> <CMDS file> <screenshot prefix>
(the demo host writes who's waiting, and their code, to build/demo-lobby.txt)"""
import sys, time, json, os
sys.path.insert(0, __file__.rsplit("/", 1)[0])
from cdp import Browser

url, cmds, shot = sys.argv[1], sys.argv[2], sys.argv[3]
lobby = os.path.join(os.path.dirname(cmds), "demo-lobby.txt")
bare = url.split("#")[0].split("?")[0]
def host(**cmd):
    with open(cmds, "a") as f: f.write(json.dumps(cmd) + "\n")
def ok(cond, what):
    print(("ok   " if cond else "FAIL ") + what)
    if not cond: raise SystemExit(1)
def wait(b, expr, s=15):
    end = time.time() + s
    while time.time() < end:
        if b.js(expr): return True
        time.sleep(0.25)
    return False
def waiting():
    try: return [l.split("\t") for l in open(lobby).read().splitlines() if l]
    except FileNotFoundError: return []

b = Browser(9391, 390, 844, scale=2)
try:
    b.goto(bare); time.sleep(1.5)
    ok(b.js("link") == "knock", "the bare address offers to ask, not a dead end")
    ok(b.js("!!document.querySelector('[data-knock=ask]')"), "Ask to join button")
    b.screenshot(shot + "-ask.png")
    b.js("document.querySelector('[data-knock=ask]').click()"); time.sleep(1)
    if b.js("document.querySelector('#profile-dlg').open"):   # first time here: pick a name first
        b.js("document.querySelector('#pf-save').click()")
    ok(wait(b, "knocking.state === 'code'"), "the host answered with a code")
    code = b.js("knocking.code")
    end = time.time() + 5
    while not waiting() and time.time() < end: time.sleep(0.2)
    w = waiting()
    ok(len(w) == 1 and w[0][1] == code and w[0][2] == "true", f"host sees the same two emoji ({code}), from a browser")
    ok(w[0][0] == b.js("profile.name"), "host sees the guest's name")
    b.screenshot(shot + "-code.png")

    # Turned away first: says so, and can ask again.
    host(lobby="deny")
    ok(wait(b, "knocking.state === 'denied'"), "turned away: told so")
    ok("didn't let you in" in b.js("knocking.reason"), "with the host's reason")
    b.js("document.querySelector('[data-knock=ask]').click()")
    ok(wait(b, "knocking.state === 'code'"), "asked again")
    time.sleep(0.5)
    host(lobby="admit")
    ok(wait(b, "location.search.includes('k=') && typeof link !== 'undefined' && link === 'connected'", 20), "let in: the party opens")
    ok(b.js("invite.k.length") > 20, "with the party key")
    b.screenshot(shot + "-in.png")
finally:
    b.close()
print("failures: 0")
