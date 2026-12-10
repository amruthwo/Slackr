"""An iPhone home-screen app starts from the saved address without its #fragment: the page must still find its
party, and be the same person. Usage: python3 tools/webtest/homescreen_test.py <join url>"""
import sys, time
sys.path.insert(0, __file__.rsplit("/", 1)[0])
from cdp import Browser

url = sys.argv[1]
def ok(cond, what):
    print(("ok   " if cond else "FAIL ") + what)
    if not cond: raise SystemExit(1)

a = Browser(9361, 390, 844, scale=2)
b = Browser(9362, 390, 844, scale=2)  # a separate profile: the home-screen app's own storage
try:
    a.goto(url); time.sleep(1.5)
    a.js("document.querySelector('#pf-save').click()"); time.sleep(1.5)
    ok(a.js("link") == "connected", "joins from the QR code's address")
    ok(not a.js("!!document.querySelector('link[rel=manifest]')"), "no web manifest to replace the address")
    saved = a.js("location.href")
    ok("?" in saved and "k=" in saved.split("#")[0], "the party key is in the query as well as the fragment")
    me, name = a.js("nodeId"), a.js("profile.name")
    # What the home screen opens: the saved address minus the fragment, with empty storage.
    b.goto(saved.split("#")[0])
    for _ in range(40):
        if b.js("link") == "connected": break
        time.sleep(0.25)
    ok(b.js("link") == "connected", "joins without the fragment")
    ok(b.js("nodeId") == me and b.js("profile && profile.name") == name, "as the same person")
    ok(b.js("typeof updateWake") == "function", "wake lock helper present")
finally:
    a.close(); b.close()
print("failures: 0")
