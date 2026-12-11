"""Two browsers chat through the demo host: messages, a reply, a timestamp, reactions and a live reaction.
Usage: python3 tools/webtest/chat_test.py <join url> <screenshot dir>"""
import sys, time
sys.path.insert(0, __file__.rsplit("/", 1)[0])
from cdp import Browser

url, out = sys.argv[1], sys.argv[2]
a = Browser(9331, 390, 844, mobile=False, scale=2)
b = Browser(9332, 390, 844, mobile=False, scale=2)

def ok(cond, what):
    print(("ok   " if cond else "FAIL ") + what)
    if not cond: raise SystemExit(1)

def wait(br, expr, secs=5):
    end = time.time() + secs
    while time.time() < end:
        if br.js(expr): return True
        time.sleep(0.15)
    return False
def say(br, text):
    br.js(f"$('#chat-input').value = {text!r}; $('#chat-input').dispatchEvent(new Event('input')); $('#send-btn').click()")
    time.sleep(0.6)

try:
    for br in (a, b):
        br.goto(url); time.sleep(1.5)
        br.js("document.querySelector('#pf-save').click()"); time.sleep(1.5)
    names = [br.js("profile.name") for br in (a, b)]
    n0 = b.js("chatMsgs.size")  # an earlier run's messages: count from here, so it can run again on one host
    b.js("window.seen = new Set(chatMsgs.keys())")
    b.js("document.querySelector('.tab[data-tab=next]').click()")  # B looks at Up next: unread badge
    say(a, "Hi *everyone*, look at @0:42")
    ok(b.js("$('#unread').textContent") == "1" and not b.js("$('#unread').classList.contains('hidden')"), "unread badge on the other browser")
    b.js("document.querySelector('.tab[data-tab=chat]').click()")
    ok(b.js("$('#unread').classList.contains('hidden')"), "badge clears on opening Chat")
    ok(wait(b, "([...document.querySelectorAll('.msg .bubble b')].at(-1) || {}).textContent === 'everyone'"), "bold rendered")
    ok("0:42" in b.js("[...document.querySelectorAll('.vref')].at(-1).textContent"), "timestamp chip")
    first = b.js(f"sortedChat()[{n0}].msgId")
    b.js(f"setReply(chatMsgs.get('{first}'))")
    say(b, f"@{names[0].split()[0]} yes!")
    ok(wait(a, f"sortedChat().length === {n0} + 2"), "reply arrives")
    ok(a.js("!!document.querySelector('.bubble.mentioned .quote')"), "mention highlighted, with quote")
    b.js(f"send({{t:'react', msgId:'{first}', emoji:'😂'}})"); a.js(f"send({{t:'react', msgId:'{first}', emoji:'😂'}})")
    sel = '.msg[data-id="' + first + '"] .react'
    ok(wait(a, "(document.querySelector('" + sel + "') || {textContent: ''}).textContent.trim() === '😂 2'"), "reactions counted")
    a.js("$('#chat-input').value='typing…'; $('#chat-input').dispatchEvent(new Event('input'))"); time.sleep(1.2)
    ok("is typing" in b.js("$('#typing').textContent"), "typing indicator")
    a.js("$('#chat-input').value=''; autosize()")
    a.js("$('#burst-btn').click()"); a.js("document.querySelector('#burst-bar button').click()"); time.sleep(0.3)
    ok(b.js("$('#bursts').childElementCount") >= 1, "live reaction floats on the other browser")
    b.screenshot(f"{out}/web-chat.png")
    second = a.js(f"sortedChat()[{n0} + 1].msgId")
    a.js(f"send({{t:'chatDelete', msgId:'{second}'}})"); time.sleep(0.5)  # not A's message
    ok(not b.js(f"chatMsgs.get('{second}').deleted"), "can't delete someone else's message")
    a.js(f"send({{t:'chatDelete', msgId:'{first}'}})"); time.sleep(0.5)
    ok(b.js(f"chatMsgs.get('{first}').deleted"), "author deletes their own")
    # A late joiner gets the history.
    c = Browser(9333, 390, 844, mobile=False, scale=2)
    try:
        c.goto(url); time.sleep(1.5); c.js("document.querySelector('#pf-save').click()"); time.sleep(2)
        ok(c.js("chatMsgs.size") == n0 + 2, "history for a late joiner")
    finally:
        c.close()
    # Pictures: a big photo is shrunk to 1600 px before upload; a GIF goes as it is.
    a.js("""(async () => { const c = document.createElement('canvas'); c.width = 3000; c.height = 2000;
      const g = c.getContext('2d'); const gr = g.createLinearGradient(0, 0, 3000, 2000);
      gr.addColorStop(0, '#36c5f0'); gr.addColorStop(.5, '#2eb67d'); gr.addColorStop(1, '#ecb22e'); g.fillStyle = gr; g.fillRect(0, 0, 3000, 2000);
      g.fillStyle = '#fff'; g.font = 'bold 300px sans-serif'; g.fillText('Slackr', 900, 1100);
      const blob = await new Promise((ok) => c.toBlob(ok, 'image/png'));
      $('#chat-input').value = 'Our *poster* draft'; await sendPicture(new File([blob], 'poster.png', { type: 'image/png' })); })()""")
    wait(b, "sortedChat().some((m) => m.text === 'Our *poster* draft' && m.image && !seen.has(m.msgId))", 10)
    m = b.js("JSON.stringify(sortedChat().find((m) => m.text === 'Our *poster* draft' && m.image && !seen.has(m.msgId)).image)")
    print("     picture:", m)
    ok('"width":1600' in m and '"image/jpeg"' in m, "big photo shrunk to 1600 px JPEG")
    ok(wait(b, "(() => { const i = [...document.querySelectorAll('.chat-img')].at(-1); return i && i.complete && i.naturalWidth === 1600; })()"), "picture shows on the other browser")
    gif = "R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7"
    a.js(f"(async () => {{ const b = await (await fetch('data:image/gif;base64,{gif}')).blob(); await sendPicture(new File([b], 'x.gif', {{ type: 'image/gif' }})); }})()")
    ok(wait(b, "sortedChat().some((m) => m.image && m.image.type === 'image/gif' && !seen.has(m.msgId))"), "GIF sent as GIF")
    time.sleep(0.5)
    b.js("setTimeout(() => scrollChat(true), 50)"); time.sleep(0.5)
    b.screenshot(f"{out}/web-chat-pics.png")
    a.screenshot(f"{out}/web-chat-a.png")
finally:
    a.close(); b.close()
