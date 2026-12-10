# SPDX-License-Identifier: GPL-3.0-or-later
"""The cast (web/cast.js) drawn into transparent PNGs for the tour pictures: python3 tools/tour/castshot.py <work dir>"""
import sys, time, base64, os, shutil
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "webtest"))
from cdp import Browser
d = os.path.abspath(sys.argv[1]); os.makedirs(d + "/cast", exist_ok=True)
shutil.copy(os.path.join(HERE, "..", "..", "app/src/main/assets/web/cast.js"), d)
open(d + "/cast.html", "w").write('<!DOCTYPE html><html><body style="background:transparent"><script src="cast.js"></script></body></html>')
b = Browser(9351, 400, 400)
try:
    b.goto("file://" + d + "/cast.html"); time.sleep(1)
    for color in ["BLUE", "GREEN", "RED", "YELLOW"]:
        for pose in ["WAVE", "CHEER", "POINT", "TROPHY", "THINK", "SMUG", "IDLE"]:
            url = b.js(f"(() => {{ const c = document.createElement('canvas'); c.width = 400; c.height = 560; const g = c.getContext('2d'); g.scale(4, 4); Cast.draw(g, Cast.COLOR.{color}, '{pose}', 0); return c.toDataURL('image/png'); }})()")
            open(f"{d}/cast/{color}-{pose}.png", "wb").write(base64.b64decode(url.split(",", 1)[1]))
finally:
    b.close()
