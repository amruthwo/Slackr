# Moderation in the browser, against a demo host (./gradlew :core:demoHost), which takes host commands from a file:
#   python3 tools/webtest/mod_test.py <JOIN url> <CMDS file> <screenshot.png>
import sys, time, json
sys.path.insert(0, __file__.rsplit("/", 1)[0])
from cdp import Browser
url, cmds, shot = sys.argv[1], sys.argv[2], sys.argv[3]
def host(**cmd):
    with open(cmds, "a") as f: f.write(json.dumps(cmd) + "\n")
    time.sleep(0.8)
a = Browser(9371, 390, 844, mobile=False, scale=2)
b = Browser(9372, 390, 844, mobile=False, scale=2)
fails = 0
def ok(c, what):
    global fails
    print(("ok   " if c else "FAIL ") + what); fails += 0 if c else 1
try:
    for x, name in ((a, "Ana"), (b, "Ben")):
        x.goto(url); time.sleep(1.5)
        x.js(f"document.querySelector('#pf-name').value = '{name}'"); x.js("document.querySelector('#pf-save').click()")
    time.sleep(3)
    ana = b.js("roster.find(m => m.profile.name.startsWith('Ana')).profile.nodeId")
    ben = a.js("roster.find(m => m.profile.name.startsWith('Ben')).profile.nodeId")

    host(action="SET_MODE", mode="MODERATED")
    ok(b.js("modState.mode") == "MODERATED", "mode reaches the browser")
    ok(b.js("document.querySelector('#play-btn').disabled"), "a member's playback controls are off in moderated mode")
    ok(b.js("[...chatMsgs.values()].some(m => m.system && m.text.includes('moderated mode'))"), "a quiet note in chat")
    ok(b.js("!!document.querySelector('#chat-list .sys')"), "shown as a system line")

    host(action="ADD_MOD", target=ana)
    ok(a.js("isMod(nodeId)") and not a.js("document.querySelector('#play-btn').disabled"), "Ana is a moderator and can drive")
    a.js("$('#people-strip').click()")
    ok(a.js("!!document.querySelector('[data-modfor=%s]')" % json.dumps(ben)), "Ana gets a moderation menu on Ben")

    a.js("document.querySelector('[data-modfor=%s]').click()" % json.dumps(ben))
    a.js("document.querySelector('.msg-menu [data-m=MUTE][data-s=\"300\"]').click()")
    time.sleep(0.8)
    ok(b.js("document.querySelector('#composer').classList.contains('hidden')"), "Ben's message box is gone while muted")
    note = b.js("document.querySelector('#mute-note').textContent")
    ok(note.startswith("Muted by Ana · 4:") or note.startswith("Muted by Ana · 5:"), f"Ben sees why: {note}")
    b.js("send({t: 'chat', msgId: 'sneaky1', text: 'still here?'})")  # a modified client trying anyway
    time.sleep(0.6)
    ok(not a.js("chatMsgs.has('sneaky1')"), "the host drops a muted person's message")
    b.screenshot(shot)

    a.js("document.querySelector('[data-modfor=%s]').click()" % json.dumps(ben))
    a.js("document.querySelector('.msg-menu [data-m=UNMUTE]').click()")
    time.sleep(0.8)
    ok(not b.js("document.querySelector('#composer').classList.contains('hidden')"), "unmuted: the box is back")

    host(action="SET_SLOW_MODE", seconds=30)
    ok(not b.js("document.querySelector('#slow-note').classList.contains('hidden')"), "Ben sees slow mode")
    ok(a.js("document.querySelector('#slow-note').classList.contains('hidden')"), "moderators aren't slowed")
    b.js("document.querySelector('#chat-input').value = 'one'; sendChat()"); time.sleep(0.3)
    b.js("document.querySelector('#chat-input').value = 'two'; sendChat()"); time.sleep(0.6)
    ok(b.js("document.querySelector('#chat-input').value") == "two", "a too-soon message stays in the box")
    ok("again in" in b.js("document.querySelector('#slow-note').textContent"), "with a countdown")

    msg = a.js("[...chatMsgs.values()].find(m => m.text === 'one').msgId")
    a.js("modCmd('PIN', {msgId: %s})" % json.dumps(msg)); time.sleep(0.8)
    ok(not b.js("document.querySelector('#pinned').classList.contains('hidden')") and "one" in b.js("document.querySelector('#pinned').textContent"), "pinned message shows for Ben")

    host(action="KICK", target=ben)
    time.sleep(1)
    ok(b.js("link") == "refused" and "removed you" in (b.js("refusal") or ""), "kicked: Ben is told why")
finally:
    # Leave the demo party as we found it, so tests run after this one (chat, say) aren't held up by slow mode.
    host(action="SET_SLOW_MODE", seconds=0); host(action="UNPIN"); host(action="SET_MODE", mode="OPEN")
    a.close(); b.close()
sys.exit(1 if fails else 0)
