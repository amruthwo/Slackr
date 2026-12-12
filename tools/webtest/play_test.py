"""The other party games in the browser, against the demo host: the list of games, then a round or more of each,
with the host (Spicy Walrus) and Mint Okapi playing through the demo host's command file.
Usage: python3 tools/webtest/play_test.py <join url> <CMDS file> <screenshot prefix>
(the demo host writes the host's and Mint Okapi's secrets to build/demo-secrets.txt)"""
import sys, time, json, os
sys.path.insert(0, __file__.rsplit("/", 1)[0])
from cdp import Browser

url, cmds, shot = sys.argv[1], sys.argv[2], sys.argv[3]
secrets_file = os.path.join(os.path.dirname(cmds), "demo-secrets.txt")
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
def ink(who, **m):
    m = {"t": "ink", **m}
    if who == "okapi": m["by"] = "okapi"
    with open(cmds, "a") as f: f.write(json.dumps(m, separators=(",", ":")) + "\n")
def secrets():
    out = {}
    try:
        for line in open(secrets_file).read().splitlines():
            if "\t" not in line: continue  # caught half written
            who, js = line.split("\t", 1)
            try: out[who] = None if js == "null" else json.loads(js)
            except ValueError: pass
    except FileNotFoundError: pass
    return out
def wait(b, expr, s=12):
    end = time.time() + s
    while time.time() < end:
        try:
            if b.js(expr): return True
        except RuntimeError: pass
        time.sleep(0.2)
    return False
def secret_of(who, gid, key, s=6):
    end = time.time() + s
    while time.time() < end:
        x = secrets().get(who)
        if x and x.get("gameId") == gid and (not key or x.get(key)): return x
        time.sleep(0.2)
    return None

b = Browser(9396, 390, 844, scale=2)
try:
    b.goto(url); time.sleep(1.5)
    b.js("document.querySelector('#pf-save').click()"); time.sleep(1.5)
    b.js("showTab('games')"); time.sleep(0.6)
    ok(b.js("document.querySelectorAll('.p-game').length") == 8, "the Games tab lists eight games")
    b.screenshot(shot + "-list.png")
    me = b.js("nodeId")
    ids = lambda: b.js("roster.map(r => [r.profile.nodeId, r.profile.name])")
    who = {n: i for i, n in ids()}
    host_id, okapi_id = who["Spicy Walrus"], who["Mint Okapi"]
    name_of = {host_id: "host", okapi_id: "okapi"}

    def join_all(kind, browser="popup", others=("okapi",)):
        """Joining is optional: the game asks first. The browser answers by the card over the video (or the
        Games tab's Join button), the others by command; everyone answering starts it."""
        ok(wait(b, f"Play.state().kind === '{kind}' && Play.state().phase === 'JOIN'"), f"{kind}: who's playing?")
        if browser == "popup":
            ok(wait(b, "!!document.querySelector('#invite:not(.hidden)')", 5), f"{kind}: the join card over the video")
            b.screenshot(shot + f"-invite-{kind}.png")
            b.js("document.querySelector('#invite [data-a=join]').click()")
        elif browser == "tab":
            ok(wait(b, "!!document.querySelector('#p-join')", 5), f"{kind}: Join in Games")
            b.js("document.querySelector('#p-join').click()")
        for o in others: as_(o, action="JOIN")

    # ---------------------------------------------------------------- Blamr, started from the browser
    b.js("document.querySelector('[data-pview=blamr]').click()"); time.sleep(0.4)
    b.screenshot(shot + "-blamr-lobby.png")
    b.js("document.querySelector('#p-start').click()")
    ok(wait(b, "Play.state().kind === 'blamr' && Play.state().phase === 'JOIN'"), "Blamr: who's playing?")
    ok(b.js("!document.querySelector('#invite:not(.hidden)')"), "no join card for whoever started it")
    b.screenshot(shot + "-join.png")
    as_("host", action="JOIN"); as_("okapi", action="JOIN")
    ok(wait(b, "Play.state().kind === 'blamr' && Play.state().phase === 'PICK'"), "Blamr started from the browser")
    opts = b.js("Play.state().options")
    ok(set(opts) == {me, host_id, okapi_id}, "everyone's a suspect")
    b.js(f"document.querySelector('[data-ppick=\"{opts.index(host_id)}\"]').click()")
    as_("host", action="PICK", pick=opts.index(host_id))
    as_("okapi", action="PICK", pick=opts.index(me))
    ok(wait(b, "Play.state().phase === 'REVEAL'"), "everyone voted: the verdict")
    time.sleep(1.2)
    ok(b.js("Play.state().counts[Play.state().options[0]] !== undefined || Object.keys(Play.state().counts).length > 0"), "vote counts shown")
    ok("read the room" in b.js("document.querySelector('#p-status').textContent"), "I sided with the room")
    b.screenshot(shot + "-blamr.png")
    as_("host", action="END")
    ok(wait(b, "Play.state().phase === 'OVER' && Play.view() === 'blamr' && !!document.querySelector('.g-award')"), "ended: the awards")
    b.screenshot(shot + "-blamr-over.png")

    # ---------------------------------------------------------------- Wouldja Rathr
    as_("host", action="START", kind="rathr", rounds=3)
    join_all("rathr", browser="tab")
    ok(wait(b, "Play.state().kind === 'rathr' && Play.state().phase === 'PICK' && !!document.querySelector('.p-side')"), "Wouldja Rathr: two sides")
    b.js("document.querySelector('[data-ppick=\"1\"]').click()")
    as_("host", action="PICK", pick=1); as_("okapi", action="PICK", pick=0)
    ok(wait(b, "Play.state().phase === 'REVEAL'"), "the room's split")
    time.sleep(1.3)
    ok(b.js("document.querySelector('.p-side.b .p-pct').textContent") == "67%", "67% picked mine")
    b.screenshot(shot + "-rathr.png")
    as_("host", action="END"); wait(b, "Play.state().phase === 'OVER'")

    # ---------------------------------------------------------------- Fibberish
    as_("host", action="START", kind="fib", rounds=2)
    join_all("fib")
    ok(wait(b, "Play.state().kind === 'fib' && Play.state().phase === 'WRITE' && document.querySelectorAll('[data-pfib]').length === 3"),
       "Fibberish: three questions to write fakes for, all at once")
    ok(b.js("document.querySelector('#p-done').disabled"), "Done waits for all three")
    b.js("""document.querySelectorAll('[data-pfib]').forEach((x, i) => { x.value = i === 2 ? '' : 'Definitely Gerald';
        x.dispatchEvent(new Event('input', { bubbles: true })); })""")
    b.screenshot(shot + "-fib-write.png")
    time.sleep(1.2)
    ok(b.js("Play.state().phase") == "WRITE" and me not in b.js("Play.state().acted"), "a draft isn't done")
    b.js("const x = document.querySelector('[data-pfib=\"2\"]'); x.value = 'Definitely Gerald'; x.dispatchEvent(new Event('input', { bubbles: true }))")
    b.js("document.querySelector('#p-done').click()")
    ok(wait(b, f"Play.state().acted.includes('{me}') && document.querySelector('#p-done').disabled", 5), "Done: locked in")
    for who, lie in (("host", "A small goat"), ("okapi", "Nineteen")): as_(who, action="DONE", texts=[lie] * 3)
    ok(wait(b, "Play.state().phase === 'PICK'"), "everyone done: no waiting for the clock")
    ok("Question 1 of 3" in b.js("document.querySelector('.td-meta').textContent"), "question 1 of 3")
    time.sleep(0.5)
    own = b.js("Play.secret().own")
    ok(len(own) == 1 and b.js(f"document.querySelector('[data-ppick=\"{own[0]}\"]').disabled"), "my own fake can't be picked")
    b.screenshot(shot + "-fib-pick.png")
    opts = b.js("Play.state().options")
    b.js(f"document.querySelector('[data-ppick=\"{opts.index('A small goat')}\"]').click()")
    as_("host", action="PICK", pick=opts.index("Definitely Gerald")); as_("okapi", action="PICK", pick=opts.index("Definitely Gerald"))
    ok(wait(b, "Play.state().phase === 'REVEAL'"), "the truth")
    time.sleep(1)
    ok(b.js(f"Play.state().gained['{me}']") == 200, "fooled two people: +200")
    b.screenshot(shot + "-fib.png")
    ok(wait(b, "Play.state().phase === 'PICK' && Play.state().step === 1", 14), "straight on to the next question")
    as_("host", action="END"); wait(b, "Play.state().phase === 'OVER'")

    # ---------------------------------------------------------------- Sketchy
    as_("host", action="START", kind="sketchy", rounds=1, seconds=60)
    join_all("sketchy")
    ok(wait(b, "Play.state().kind === 'sketchy' && Play.state().phase === 'CHOOSE'"), "Sketchy: someone picks a word")
    for turn in range(3):
        wait(b, "Play.state().phase === 'CHOOSE'")
        st = b.js("Play.state()")
        gid, rnd, artist = st["gameId"], st["round"], st["lead"]
        if artist == me:
            ok(wait(b, "document.querySelectorAll('[data-pchoose]').length === 3"), "my turn: three words to pick from")
            b.js("document.querySelector('[data-pchoose=\"0\"]').click()")
            ok(wait(b, "Play.state().phase === 'DRAW' && !!document.querySelector('#p-canvas.drawing')"), "drawing")
            word = b.js("Play.secret().word")
            # Draw a stroke with the mouse, as a person would.
            b.js("""(() => { const c = document.querySelector('#p-canvas'); const r = c.getBoundingClientRect();
              const ev = (t, x, y) => c.dispatchEvent(new PointerEvent(t, { clientX: r.left + x * r.width, clientY: r.top + y * r.height, pointerId: 1, bubbles: true }));
              ev('pointerdown', .2, .2); for (let i = 1; i <= 20; i++) ev('pointermove', .2 + i * .03, .2 + Math.sin(i / 3) * .2 + .2); ev('pointerup', .8, .5); })()""")
            time.sleep(0.4)
            ok(b.js("Play.board().strokes.length") == 1 and b.js("Play.board().strokes[0].pts.length") >= 40, "the stroke is on my canvas")
            b.screenshot(shot + "-sketchy-draw.png")
            # The eraser draws in white; Undo takes the last stroke back.
            b.js("document.querySelector('#p-eraser').click()")
            b.js("""(() => { const c = document.querySelector('#p-canvas'); const r = c.getBoundingClientRect();
              const ev = (t, x, y) => c.dispatchEvent(new PointerEvent(t, { clientX: r.left + x * r.width, clientY: r.top + y * r.height, pointerId: 1, bubbles: true }));
              ev('pointerdown', .3, .3); for (let i = 1; i <= 5; i++) ev('pointermove', .3 + i * .05, .3); ev('pointerup', .6, .3); })()""")
            time.sleep(0.4)
            ok(b.js("Play.board().strokes.length") == 2 and b.js("Play.board().strokes[1].color") == 7, "the eraser draws in white")
            b.js("document.querySelector('#p-undo').click()"); time.sleep(0.4)
            ok(b.js("Play.board().strokes.length") == 1, "Undo takes it back")
            b.js("document.querySelector('[data-pink=\"2\"]').click()")
            ok(not b.js("document.querySelector('#p-eraser').classList.contains('on')"), "picking a color puts the eraser down")
            as_("host", action="GUESS", text="banana")
            as_("host", action="GUESS", text=word); as_("okapi", action="GUESS", text=word)
        else:
            w = name_of[artist]
            x = secret_of(w, gid, "words")
            ok(x is not None and len(x["words"]) == 3, f"{w} got three words, I didn't")
            ok(not (b.js("Play.secret()") or {}).get("words") or b.js("Play.secret().gameId") != gid or b.js("Play.secret().words.length") == 0, "the words are only the artist's")
            as_(w, action="PICK", pick=1)
            ok(wait(b, "Play.state().phase === 'DRAW'"), f"{w} is drawing")
            word = secret_of(w, gid, "word")["word"]
            ink(w, gameId=gid, round=rnd, id=1, color=1, width=6, pts=[100, 100, 500, 500, 900, 200])
            ink(w, gameId=gid, round=rnd, id=1, color=1, width=6, pts=[900, 900])
            ok(wait(b, "Play.board().strokes.length === 1 && Play.board().strokes[0].pts.length === 8"), "their drawing reaches me, stroke by stroke")
            ok(b.js("document.querySelector('.p-mask').textContent.replace(/ /g, '').length") == len(word.replace(" ", "")) , "letters hidden")
            b.js("document.querySelector('#p-guess-text').value = 'not it'; document.querySelector('#p-guess').requestSubmit()")
            ok(wait(b, "Play.state().feed.some(l => l.text === 'not it')"), "a wrong guess shows in the feed")
            b.screenshot(shot + "-sketchy-guess.png")
            b.js(f"document.querySelector('#p-guess-text').value = {json.dumps(word)}; document.querySelector('#p-guess').requestSubmit()")
            other = "okapi" if w == "host" else "host"
            as_(other, action="GUESS", text=word)
        ok(wait(b, "Play.state().phase === 'REVEAL'"), f"turn {turn + 1}: everyone got it")
        if turn == 0: time.sleep(0.8); b.screenshot(shot + "-sketchy-reveal.png")
        if not wait(b, f"Play.state().round > {rnd} || Play.state().phase === 'OVER'", 10): break
        if b.js("Play.state().phase") == "OVER": break
    ok(wait(b, "Play.state().phase === 'OVER'", 12), "everyone drew once: game over")

    # ---------------------------------------------------------------- Spyfail
    as_("host", action="START", kind="spyfail", rounds=1, seconds=60)
    join_all("spyfail")
    ok(wait(b, "Play.state().kind === 'spyfail' && Play.state().phase === 'TALK' && !!Play.secret() && Play.secret().gameId === Play.state().gameId"), "Spyfail: dealt a role")
    gid = b.js("Play.state().gameId")
    sh, so, mine = secret_of("host", gid, None), secret_of("okapi", gid, None), b.js("Play.secret()")
    spies = [n for n, x in (("host", sh), ("okapi", so), ("me", mine)) if x and x.get("spy")]
    ok(len(spies) == 1, f"one spy ({spies})")
    ok(b.js("document.querySelector('#p-role').textContent").startswith("Tap"), "the role card starts face down")
    b.js("document.querySelector('#p-role').click()"); time.sleep(0.4)
    b.screenshot(shot + "-spyfail.png")
    b.js("document.querySelector('#p-accuse').click()")
    ok(wait(b, "Play.state().phase === 'PICK'"), "I called a vote")
    spy_id = {"host": host_id, "okapi": okapi_id, "me": me}[spies[0]]
    opts = b.js("Play.state().options")
    b.js(f"document.querySelector('[data-ppick=\"{opts.index(spy_id)}\"]').click()")
    as_("host", action="PICK", pick=opts.index(spy_id)); as_("okapi", action="PICK", pick=opts.index(spy_id))
    ok(wait(b, "Play.state().phase === 'LAST'"), "caught: the spy's last chance")
    if spies[0] == "me":
        b.js("document.querySelector('[data-pplace=\"0\"]').click()")
    else:
        as_(spies[0], action="GUESS", pick=0)
    ok(wait(b, "Play.state().phase === 'REVEAL'"), "unmasked")
    time.sleep(0.8)
    b.screenshot(shot + "-spyfail-reveal.png")
    as_("host", action="END"); wait(b, "Play.state().phase === 'OVER'")

    # ---------------------------------------------------------------- Crimes Against Productivity
    as_("host", action="START", kind="cards", rounds=2, deck="clean")
    join_all("cards")
    ok(wait(b, "Play.state().kind === 'cards' && Play.state().phase === 'PLAY' && !!Play.secret() && Play.secret().gameId === Play.state().gameId && Play.secret().hand.length === 7"), "Crimes Against Productivity: dealt seven cards")
    st = b.js("Play.state()")
    gid, judge, need = st["gameId"], st["lead"], st["need"]
    hands = {"host": secret_of("host", gid, "hand")["hand"], "okapi": secret_of("okapi", gid, "hand")["hand"]}
    for w, nid in (("host", host_id), ("okapi", okapi_id)):
        if nid != judge: as_(w, action="PLAY", texts=hands[w][:need])
    if judge != me:
        for i in range(need): b.js(f"document.querySelectorAll('[data-pcard]')[{i}].click()")
        time.sleep(0.3)
        ok("p-fill" in b.js("document.querySelector('#p-card').innerHTML") or "_" not in st["prompt"], "the chosen card fills the blank")
        b.screenshot(shot + "-cards-hand.png")
        b.js("document.querySelector('#p-play').click()")
    ok(wait(b, "Play.state().phase === 'JUDGE'"), "everyone played: judging")
    time.sleep(0.6)
    b.screenshot(shot + "-cards-judge.png")
    if judge == me: b.js("document.querySelector('[data-ppick=\"0\"]').click()")
    else: as_(name_of[judge], action="PICK", pick=0)
    ok(wait(b, "Play.state().phase === 'REVEAL'"), "the judge picked a winner")
    time.sleep(1)
    ok(b.js("!!document.querySelector('.p-white.win')"), "the winning card stands out")
    b.screenshot(shot + "-cards.png")
    as_("host", action="END"); wait(b, "Play.state().phase === 'OVER'")

    # ---------------------------------------------------------------- Bingeo (the video keeps its size)
    as_("host", action="START", kind="bingeo")
    join_all("bingeo")
    ok(wait(b, "Play.state().kind === 'bingeo' && document.querySelectorAll('.p-sq').length === 25"), "Bingeo: a card of 25")
    ok(not b.js("document.body.classList.contains('gaming')"), "the video isn't shrunk for Bingeo")
    for i in (10, 11, 13):
        b.js(f"document.querySelector('[data-pmark=\"{i}\"]').click()"); time.sleep(0.3)
    ok(wait(b, f"Play.state().best['{me}'] === 4"), "one away")
    b.screenshot(shot + "-bingeo.png")
    b.js("document.querySelector('[data-pmark=\"14\"]').click()")
    ok(wait(b, f"Play.state().phase === 'OVER' && Play.state().winners[0] === '{me}'"), "five in a row: Bingeo!")
    time.sleep(1.5)
    b.screenshot(shot + "-bingeo-over.png")
    b.js("document.querySelector('[data-pview=list]').click()"); time.sleep(0.3)
    ok(b.js("document.querySelectorAll('.p-game').length") == 8, "back to the list")
finally:
    b.close()
print(f"failures: {fails}")
sys.exit(1 if fails else 0)
