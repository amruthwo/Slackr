# SPDX-License-Identifier: GPL-3.0-or-later
"""
Music and podcasts in the browser, against the demo host (tools/make-demo-videos.sh makes a song with cover art and
a podcast episode without): the stage shows the art and names, the controls stay up, everyone's speed changes
together and stays in step, skip ahead, the lock-screen info, and each item starting again at 1x.
  python3 tools/webtest/audio_test.py http://127.0.0.1:47642/#... <out dir>
"""
import json, os, sys, time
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

phone = Browser(9321, 390, 844, mobile=True, scale=2)
laptop = Browser(9322, 1280, 800)
try:
    for b in (phone, laptop):
        b.goto(url)
    time.sleep(2)
    for b in (phone, laptop):
        if b.js("document.querySelector('#profile-dlg').open"): b.js("document.querySelector('#pf-save').click()")
    ok(wait(phone, "link === 'connected' && playlist.items.length > 0"), "joined, with a playlist")
    song = phone.js("(playlist.items.find(i => i.title === 'Synergy Shuffle') || {}).itemId")
    pod = phone.js("(playlist.items.find(i => i.artist === 'Circle Back') || {}).itemId")
    ok(bool(song) and bool(pod), "the song and the podcast are in the playlist, by their tags")
    ok(phone.js(f"isAudio(itemById('{song}')) && isAudio(itemById('{pod}'))"), "both count as audio")
    ok(not phone.js("isAudio(playlist.items.find(i => i.title === 'Demo Day'))"), "a video doesn't")

    phone.js(f"cmd('PLAY_NOW', {{ itemId: '{song}' }})")
    ok(wait(laptop, f"state && state.itemId === '{song}'"), "the song is on")
    ok(laptop.js("!document.querySelector('#audio-stage').classList.contains('hidden')"), "the stage shows the audio view")
    ok(laptop.js("document.querySelector('#start-btn').textContent") == "Tap to listen", "and asks to listen, not watch")
    for b in (phone, laptop):
        if not b.js("started"): b.js("document.querySelector('#start-btn').click()")
    ok(wait(laptop, "state.playing && !video.paused", 15), "playing")
    ok("Synergy Shuffle" in laptop.js("document.querySelector('.as-title').textContent"), "the title")
    ok(laptop.js("document.querySelector('.as-sub').textContent") == "The Stand-Ups · Out of Office", "artist and album")
    ok(laptop.js("!!document.querySelector('.as-bars')"), "the bars bounce while it plays")
    ok(laptop.js(f"fetch(thumbPath(itemById('{song}').contentHash)).then(r => r.status)") == 200, "its cover art is served")
    ok(phone.js(f"fetch(thumbPath(itemById('{pod}').contentHash)).then(r => r.status)") == 404, "the podcast has none (a colored tile instead)")
    ok(laptop.js("navigator.mediaSession.metadata && navigator.mediaSession.metadata.title") == "Synergy Shuffle", "the lock screen knows what's on")
    ok(laptop.js("navigator.mediaSession.metadata.artist") == "The Stand-Ups", "and who by")
    time.sleep(4)
    ok(not phone.js("document.querySelector('#controls').classList.contains('faded')"), "the controls stay up for music")
    phone.js("document.querySelector('.tab[data-tab=next]').click()")
    ok(phone.js("document.querySelectorAll('.thumb.audio').length") == 2, "Up next: music tiles for both")
    ok("The Stand-Ups" in phone.js(f"document.querySelector('[data-id=\"{song}\"] .item-meta').textContent"), "with the artist")
    ok(phone.js("document.querySelectorAll('.view-chips .pill').length") == 3, "Up next offers All, Videos and Music")
    phone.js("document.querySelector('.view-chips [data-v=\"2\"]').click()")
    ok(phone.js("document.querySelectorAll('#tab-next .row-wrap').length") == 2, "Music shows the two audio items")
    ok(phone.js("getComputedStyle(document.querySelector('#tab-next .handle')).visibility") == "hidden", "no reordering while filtered")
    phone.js("document.querySelector('.view-chips [data-v=\"1\"]').click()")
    ok(phone.js("document.querySelectorAll('#tab-next .row-wrap').length") == phone.js("playlist.items.filter(i => !isAudio(i)).length"), "Videos shows the videos")
    phone.js("document.querySelector('.view-chips [data-v=\"0\"]').click()")
    ok(phone.js("document.querySelectorAll('#tab-next .row-wrap').length") == phone.js("playlist.items.length"), "All shows everything again")
    time.sleep(1)
    phone.screenshot(f"{out}/audio-phone.png")
    laptop.screenshot(f"{out}/audio-laptop.png")

    # Everyone's speed: one person picks 1.5x, everyone plays faster, and they stay together.
    phone.js("const s = document.querySelector('#as-rate'); s.value = '1.5'; s.dispatchEvent(new Event('change', { bubbles: true }))")
    ok(wait(laptop, "state.rate === 1.5"), "the speed reaches everyone")
    ok(wait(laptop, "Math.abs(video.playbackRate - 1.5) < 0.1"), "the laptop plays at 1.5x")
    ok(laptop.js("document.querySelector('#as-rate').value") == "1.5", "and its menu says so")
    t0 = laptop.js("video.currentTime"); time.sleep(4); t1 = laptop.js("video.currentTime")
    ok(5.0 < t1 - t0 < 7.0, f"4 s of time covers about 6 s of the song ({t1 - t0:.1f} s)")
    time.sleep(3)
    errs = [abs(b.js("syncErr")) for b in (phone, laptop)]
    ok(all(e < 150 for e in errs), f"both still in step at 1.5x ({errs[0]:.0f} ms, {errs[1]:.0f} ms)")

    # Skip ahead 30 s (at 1.5x the anchor moves on as well).
    before = laptop.js("positionAt(state, clock.toMesh(nowNs()))")
    laptop.js("document.querySelector('[data-skip=\"30\"]').click()")
    ok(wait(phone, f"positionAt(state, clock.toMesh(nowNs())) > {before} + 25000"), "ahead 30 s, for everyone")

    # The next item starts at normal speed; no art means the colored tile with a note.
    phone.js(f"cmd('PLAY_NOW', {{ itemId: '{pod}' }})")
    ok(wait(laptop, f"state && state.itemId === '{pod}' && state.rate === 1"), "the podcast starts at 1x")
    ok(wait(laptop, "state.playing && !video.paused", 15), "and plays")
    ok(laptop.js("!!document.querySelector('.as-cover svg')"), "a note on a colored tile for no art")
    ok(laptop.js("document.querySelector('.as-sub').textContent") == "Circle Back", "the show's name once, not as artist and album")
    time.sleep(1.5)
    laptop.screenshot(f"{out}/podcast-laptop.png")
    phone.screenshot(f"{out}/podcast-phone.png")

    # Back to a video: the audio view goes away.
    vid = phone.js("playlist.items.find(i => i.title === 'Demo Day').itemId")
    phone.js(f"cmd('PLAY_NOW', {{ itemId: '{vid}' }})")
    ok(wait(laptop, f"state && state.itemId === '{vid}'"), "a video again")
    ok(wait(laptop, "document.querySelector('#audio-stage').classList.contains('hidden')"), "and the audio view is gone")
    phone.js("cmd('PAUSE')")
finally:
    phone.close(); laptop.close()
print("failures:", fails)
sys.exit(1 if fails else 0)
