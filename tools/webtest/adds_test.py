# SPDX-License-Identifier: GPL-3.0-or-later
"""
Adding from the browser, against the demo host (which stands in for the phone, see DemoAdds): upload a file, have the
phone "download" a link (and one that fails), moderated mode turning adds into suggestions, a browser behind the
bridge adding through it, and a forged request for someone else being ignored.
  python3 tools/webtest/adds_test.py <JOIN url> <BRIDGE url> <CMDS file> <out dir>
"""
import os, sys, time, json
sys.path.insert(0, os.path.dirname(__file__))
from cdp import Browser

url, bridge_url, cmds, out = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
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
def host(**cmd):
    with open(cmds, "a") as f: f.write(json.dumps(cmd) + "\n")
    time.sleep(0.8)

# Uploads a copy of the first demo video under a new name (its bytes changed a little, so it's a new file).
UPLOAD = """(async () => {
  const it = playlist.items.find((i) => !isAudio(i));
  const buf = new Uint8Array(await (await fetch(mediaPath(it.contentHash))).arrayBuffer());
  const copy = new Uint8Array(buf.length + 16); copy.set(buf); crypto.getRandomValues(copy.subarray(buf.length));
  uploadFile(new File([copy], '%s.mp4', { type: 'video/mp4' }));
  return true;
})()"""

laptop = Browser(9381, 1280, 800)
phone = Browser(9382, 390, 844, mobile=True, scale=2)
try:
    for b, u, name in ((laptop, url, "Lena"), (phone, bridge_url, "Pip")):
        b.goto(u); time.sleep(1.5)
        b.js(f"document.querySelector('#pf-name').value = '{name}'"); b.js("document.querySelector('#pf-save').click()")
    ok(wait(laptop, "link === 'connected' && playlist.items.length > 0"), "laptop joined the host")
    ok(wait(phone, "link === 'connected' && playlist.items.length > 0", 15), "phone joined through the bridge")
    for b in (laptop, phone):
        b.js("document.querySelector('.tab[data-tab=next]').click()")

    ok(wait(laptop, "adds.ok && !document.querySelector('#adds').classList.contains('hidden')"), "the add bar shows in Up next")
    ok(laptop.js("!document.querySelector('[data-act=add-link]').classList.contains('hidden')"), "the phone can download links: the button shows")

    # 1. An upload: theirs, added to Up next.
    n0 = laptop.js("playlist.items.length")
    laptop.js(UPLOAD % "Birthday clip")
    ok(wait(laptop, "playlist.items.some((i) => i.title === 'Birthday clip')", 15), "an upload lands in Up next")
    ok(laptop.js("playlist.items.find((i) => i.title === 'Birthday clip').contributor.nodeId === nodeId"), "credited to the browser that sent it")
    ok(laptop.js("[...document.querySelectorAll('#tab-next .item-meta')].some((e) => e.textContent.includes('Added by you'))"), "shown as added by you")
    ok(wait(laptop, "[...document.querySelectorAll('.add-job')].some((e) => e.textContent.includes('Added to Up next: Birthday clip'))"), "the job says it's in")
    ok(laptop.js("playlist.items.length") == n0 + 1, "exactly one item added")

    # 2. A link the phone downloads: progress, then the item.
    laptop.js("document.querySelector('[data-act=add-link]').click()")
    ok(laptop.js("!document.querySelector('.add-link').classList.contains('hidden')"), "the link box opens")
    laptop.js("document.querySelector('#add-url').value = 'https://example.com/watch?v=abc'")
    laptop.js("document.querySelector('.add-link').requestSubmit()")
    ok(wait(laptop, "[...document.querySelectorAll('.add-job')].some((e) => /Downloading .*%/.test(e.textContent))", 6), "download progress shows")
    ok(wait(laptop, "playlist.items.some((i) => i.title === 'Downloaded from example.com')", 15), "the downloaded video lands in Up next")
    ok(laptop.js("playlist.items.find((i) => i.title === 'Downloaded from example.com').contributor.nodeId === nodeId"), "and it's theirs")
    ok(laptop.js("document.querySelector('.add-link').classList.contains('hidden')"), "the link box closes after sending")
    # The request went to chat as a card: anyone sees what it is and who downloaded it.
    card = "[...document.querySelectorAll('#chat-list .ask')].find((e) => e.textContent.includes('Downloaded from example.com'))"
    ok(wait(laptop, f"!!{card}"), "the request is a card in chat")
    ok(wait(phone, f"!!{card}", 8), "everyone sees it (the phone behind the bridge too)")
    ok(wait(laptop, f"{card}.textContent.includes('Spicy Walrus downloaded it')", 8), "the card says who downloaded it")

    # A link nobody takes: it waits, and whoever asked can cancel it from the card.
    laptop.js("document.querySelector('[data-act=add-link]').click()")
    laptop.js("document.querySelector('#add-url').value = 'https://nobody.example.org/v'")
    laptop.js("document.querySelector('.add-link').requestSubmit()")
    waiting = "[...document.querySelectorAll('#chat-list .ask')].find((e) => e.textContent.includes('nobody.example.org'))"
    ok(wait(laptop, f"!!{waiting} && {waiting}.textContent.includes('Waiting for a phone')", 8), "a request nobody has taken says it's waiting")
    ok(phone.js(f"!{waiting}.querySelector('[data-act=ask-cancel]')"), "only whoever asked can cancel it")
    time.sleep(2)
    laptop.js(f"{waiting}.querySelector('[data-act=ask-cancel]').click()")
    ok(wait(laptop, f"{waiting}.textContent.includes('Cancelled')"), "cancelled from the card")
    laptop.js("document.querySelector('.tab[data-tab=chat]').click()"); time.sleep(0.5)
    laptop.screenshot(os.path.join(out, "ask-card.png"))
    laptop.js("document.querySelector('.tab[data-tab=next]').click()")

    # 3. A link that fails: said plainly, and dismissable.
    laptop.js("document.querySelector('[data-act=add-link]').click()")
    laptop.js("document.querySelector('#add-url').value = 'https://example.com/fail'")
    laptop.js("document.querySelector('.add-link').requestSubmit()")
    ok(wait(laptop, "[...document.querySelectorAll('.add-job.failed')].some((e) => e.textContent.includes('This video is private'))", 10), "a failed download says why")
    priv = "[...document.querySelectorAll('.add-job.failed')].find((e) => e.textContent.includes('This video is private'))"
    laptop.js(f"{priv}.querySelector('[data-act=add-hide]').click()")
    ok(not laptop.js(f"!!{priv}"), "and can be dismissed")
    laptop.screenshot(os.path.join(out, "adds-laptop.png"))

    # 4. Moderated: the upload becomes a suggestion, under their name.
    host(action="SET_MODE", mode="MODERATED")
    ok(wait(laptop, "modState.mode === 'MODERATED'"), "moderated mode reaches the browser")
    n1 = laptop.js("playlist.items.length")
    laptop.js(UPLOAD % "Suggested clip")
    ok(wait(laptop, "[...document.querySelectorAll('.add-job')].some((e) => e.textContent.includes('Sent to the moderators: Suggested clip'))", 15), "the job says it went to the moderators")
    ok(wait(laptop, "(modState.suggestions || []).some((s) => s.item.title === 'Suggested clip' && s.byName.startsWith('Lena'))"), "a suggestion from them, not the phone's owner")
    ok(laptop.js("playlist.items.length") == n1, "not added to Up next directly")
    host(action="SET_MODE", mode="OPEN")

    # 5. Behind the bridge: the bridge keeps it and serves it; it's the phone browser's.
    ok(wait(phone, "adds.ok"), "the bridge takes adds too")
    phone.js(UPLOAD % "Bridge clip")
    ok(wait(laptop, "playlist.items.some((i) => i.title === 'Bridge clip')", 15), "an upload through the bridge lands in Up next")
    pip = phone.js("nodeId")
    ok(laptop.js("playlist.items.find((i) => i.title === 'Bridge clip').contributor.nodeId") == pip, "credited to the browser behind the bridge")
    ok(laptop.js(f"playlist.items.find((i) => i.title === 'Bridge clip').sources[0] !== '{pip}'"), "served by the bridge phone")
    phone.screenshot(os.path.join(out, "adds-phone.png"))

    # 6. Forged: the laptop asks the host to add for Pip (who isn't on the host): ignored.
    laptop.js(f"""(async () => {{
      const body = new Blob([new Uint8Array(await (await fetch(mediaPath(playlist.items[0].contentHash))).arrayBuffer()), new Uint8Array([1,2,3])]);
      return (await fetch(`/add-file?a=${{MEDIA_TOKEN}}&by={pip}&name=Forged.mp4&type=video/mp4`, {{ method: 'POST', body }})).status;
    }})()""")
    time.sleep(2)
    ok(not laptop.js("playlist.items.some((i) => i.title === 'Forged')"), "adding for someone not behind that phone is ignored")
finally:
    with open(cmds, "a") as f: f.write(json.dumps({"action": "SET_MODE", "mode": "OPEN"}) + "\n")
    laptop.close(); phone.close()
print("FAILS", fails)
sys.exit(1 if fails else 0)
