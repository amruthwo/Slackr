# SPDX-License-Identifier: GPL-3.0-or-later
# Trivia night in the browser, against a demo host (./gradlew :core:demoHost), which takes host moves from a file:
#   python3 tools/webtest/games_test.py <JOIN url> <CMDS file> <screenshot prefix>
# Saves <prefix>-start.png, -vote.png, -question.png, -reveal.png and -over.png.
import sys, time, json
sys.path.insert(0, __file__.rsplit("/", 1)[0])
from cdp import Browser
url, cmds, shot = sys.argv[1], sys.argv[2], sys.argv[3]
def host(**cmd):
    with open(cmds, "a") as f: f.write(json.dumps(dict(cmd, g=1)) + "\n")
    time.sleep(0.8)
a = Browser(9381, 390, 844, mobile=False, scale=2)
b = Browser(9382, 390, 844, mobile=False, scale=2)
fails = 0
def ok(c, what):
    global fails
    print(("ok   " if c else "FAIL ") + what); fails += 0 if c else 1
def wait(x, expr, s=15):
    end = time.time() + s
    while time.time() < end:
        if x.js(expr): return True
        time.sleep(0.2)
    return False
try:
    host(action="END")  # a game left over from an earlier run
    for x, name in ((a, "Ana"), (b, "Ben")):
        x.goto(url); time.sleep(1.5)
        x.js(f"document.querySelector('#pf-name').value = '{name}'"); x.js("document.querySelector('#pf-save').click()")
    time.sleep(3)
    for x in (a, b): x.js("document.querySelector('.tab[data-tab=games]').click()")
    ok(a.js("document.querySelectorAll('.p-game').length") == 8, "the Games tab lists the games")
    for x in (a, b): x.js("document.querySelector('[data-pview=trivia]').click()")
    ok(a.js("!!document.querySelector('#g-start')"), "Trivial Dispute's start screen")
    ok("Open Trivia Database" in a.js("document.querySelector('#tab-games').textContent"), "with the questions' credit")
    a.screenshot(shot + "-start.png")

    a.js("document.querySelector('[data-glen=\"0\"]').click()")  # Quick
    a.js("document.querySelector('#g-start').click()")
    ok(wait(b, "Games.state().phase === 'VOTING'"), "Ben sees the vote")
    ok(b.js("document.querySelectorAll('[data-gvote]').length") == 4, "three categories and a bit of everything")
    cat = a.js("Games.state().categories[0]")
    a.js("document.querySelectorAll('[data-gvote]')[0].click()")
    ok(wait(b, "Object.keys(Games.state().votes).length === 1"), "votes are counted")
    b.screenshot(shot + "-vote.png")
    b.js("document.querySelectorAll('[data-gvote]')[0].click()")
    host(action="VOTE", category=cat)
    # The demo's bridge phone is in the party too and never votes, so the round starts when the vote's time is up.
    ok(wait(a, "Games.state().phase === 'QUESTION'", 15), "the round starts")
    ok(a.js("Games.state().category") == cat, f"in {cat}")
    left_a, left_b = a.js("Games.leftMs()"), b.js("Games.leftMs()")
    ok(abs(left_a - left_b) < 300, f"the same countdown on both ({left_a} and {left_b} ms)")
    ok(a.js("document.querySelectorAll('[data-gpick]').length") >= 2, "the choices show")

    a.js("document.querySelectorAll('[data-gpick]')[0].click()")
    ok(wait(b, "Games.state().answered.length === 1"), "Ben sees Ana has answered (not what)")
    ok(a.js("document.querySelector('[data-gpick]').disabled"), "Ana can't change her answer")
    a.screenshot(shot + "-question.png")
    b.js("document.querySelectorAll('[data-gpick]')[1].click()")
    host(action="ANSWER", questionId=a.js("Games.state().question.id"), pick=0)
    ok(wait(a, "Games.state().phase === 'REVEAL'", 3), "everyone playing answered: the answer shows at once")
    ok(a.js("!!document.querySelector('.g-choice.right')"), "the right answer is marked")
    ok(b.js("JSON.stringify(Games.state().scores)") == a.js("JSON.stringify(Games.state().scores)"), "the same scores on both")
    a.screenshot(shot + "-reveal.png")

    # Ben disputes it: a stamp on everyone's question, and a line in chat. Nothing else changes.
    before = a.js("JSON.stringify(Games.state().scores)")
    b.js("document.querySelector('#g-dispute').click()")
    ok(wait(a, "!!document.querySelector('#g-card .stamp')", 3), "the dispute stamps Ana's screen")
    ok(a.js("JSON.stringify(Games.state().scores)") == before, "and changes nothing")
    ok(wait(a, "[...chatMsgs.values()].some(m => m.system && m.text.includes('Ben'))", 3), "the dispute is noted in chat")
    a.screenshot(shot + "-dispute.png")

    # Play the rest: everyone answers A at once; votes wait out the clock (the demo's bridge phone never votes).
    seen = set()
    end = time.time() + 150
    while time.time() < end:
        st = a.js("Games.state().phase")
        if st == "OVER": break
        key = a.js("Games.state().phase + '/' + Games.state().round + '/' + Games.state().number")
        if key in seen: time.sleep(0.3); continue
        seen.add(key)
        if st == "QUESTION":
            for x in (a, b): x.js("document.querySelector('[data-gpick]') && document.querySelectorAll('[data-gpick]')[0].click()")
            host(action="ANSWER", questionId=a.js("Games.state().question.id"), pick=0)
        elif st == "SCORES":
            time.sleep(2.0); a.screenshot(shot + "-scores.png")
        elif st == "VOTING" and a.js("Games.state().final"):
            time.sleep(1.0); a.screenshot(shot + "-final.png")
    ok(a.js("Games.state().phase") == "OVER", "the game played to the end")
    ok(a.js("document.querySelectorAll('.g-award').length") >= 3, "awards for everyone who played")
    ok(a.js("!!document.querySelector('.td-bubble')"), "the announcer has the last word")
    time.sleep(1.2)
    a.screenshot(shot + "-over.png")
    ok(wait(b, "!!document.querySelector('#g-start')"), "Ben can start another")
    ok("Today's board" in b.js("document.querySelector('#tab-games').textContent"), "the day's board shows")
finally:
    a.close(); b.close()
print("failures:", fails)
sys.exit(1 if fails else 0)
