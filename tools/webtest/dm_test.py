# Two browsers send each other private messages through a demo host (./gradlew :core:demoHost):
#   python3 tools/webtest/dm_test.py <JOIN url> <screenshot.png>
import sys, time, json
sys.path.insert(0, __file__.rsplit("/", 1)[0])
from cdp import Browser
url, shot = sys.argv[1], sys.argv[2]
a = Browser(9361, 390, 844, mobile=False, scale=2)
b = Browser(9362, 390, 844, mobile=False, scale=2)
ok = lambda c, what: print(("ok   " if c else "FAIL ") + what)
try:
    for x, name in ((a, "Ana"), (b, "Ben")):
        x.goto(url); time.sleep(1.5)
        x.js(f"document.querySelector('#pf-name').value = '{name}'"); x.js("document.querySelector('#pf-save').click()")
    time.sleep(3)
    ben = a.js("(roster.find(m => m.profile.name.startsWith('Ben'))||{profile:{}}).profile.nodeId")
    ok(bool(ben), "Ana sees Ben in the roster")
    ok(a.js("!!dmKeyBook[%s]" % json.dumps(ben)), "Ana has Ben's DM key")
    a.js("document.querySelector('.tab[data-tab=people]').click()")
    ok(a.js("!!document.querySelector('[data-dm=%s]')" % json.dumps(ben)), "message button on Ben's row")
    a.js("document.querySelector('[data-dm=%s]').click()" % json.dumps(ben))
    a.js("document.querySelector('#dm-input').value = 'popcorn? 🍿'"); a.js("document.querySelector('#dm-form').requestSubmit()")
    time.sleep(1)
    got = b.js("JSON.stringify([...dms.values()].map(d => [d.text, d.mine]))")
    ok(json.loads(got) == [["popcorn? 🍿", False]], f"Ben got it: {got}")
    ok(b.js("document.querySelector('#dm-unread').textContent") == "1", "Ben's People tab shows 1 unread")
    ana = b.js("(roster.find(m => m.profile.name.startsWith('Ana'))||{profile:{}}).profile.nodeId")
    b.js("openDm(%s)" % json.dumps(ana)); b.js("document.querySelector('#dm-input').value='yes!'"); b.js("document.querySelector('#dm-form').requestSubmit()")
    time.sleep(1)
    ok(a.js("[...dms.values()].some(d => d.text === 'yes!' && !d.mine)"), "Ana got the reply")
    a.js("document.querySelector('#dm-check').click()"); b.js("document.querySelector('#dm-check').click()")
    ca = a.js("document.querySelector('#dm-code .code').textContent"); cb = b.js("document.querySelector('#dm-code .code').textContent")
    ok(ca == cb and len(ca) == 14, f"same safety code on both: {ca} / {cb}")
    a.screenshot(shot)
finally:
    a.close(); b.close()
