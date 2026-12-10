# SPDX-License-Identifier: GPL-3.0-or-later
"""The welcome tour's pictures: a tilted phone (rounded, bezel, shadow) on a brand-colour backdrop with blobs and
doodles, tilt-shift focus, a colour wash and a cast character, in a light and a dark set.

    ./gradlew :app:testFullDebugUnitTest --tests '*Screenshots*'   # the screens, into build/screenshots
    python3 tools/tour/castshot.py <work dir>                       # the cast, as PNGs (headless Chromium)
    python3 tools/tour/make.py <work dir>                           # into app/src/main/res/drawable-nodpi

Needs ImageMagick 7."""
import subprocess, sys, os, shutil
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
SH = ROOT + "/build/screenshots"
D = sys.argv[1]; OUT = D + "/out"; RES = ROOT + "/app/src/main/res/drawable-nodpi"
W, H = 1200, 900
BRAND = {"BLUE": "#36c5f0", "GREEN": "#2eb67d", "RED": "#e01e5a", "YELLOW": "#ecb22e"}
OTHER = {"BLUE": ("YELLOW", "RED"), "GREEN": ("BLUE", "YELLOW"), "RED": ("YELLOW", "BLUE"), "YELLOW": ("RED", "GREEN")}
# name, screenshot, colour, cast pose, cast colour, tilt (+ = leans right), landscape
PAGES = [
    ("tour_welcome", "02-home", "BLUE", "WAVE", "BLUE", -1),
    ("tour_join", "09-invite-app", "GREEN", "POINT", "GREEN", 1),
    ("tour_upnext", "16-library", "RED", "THINK", "RED", -1),
    ("tour_chat", "05-party", "BLUE", "CHEER", "YELLOW", 1),
    ("tour_watching", "12-party-landscape", "YELLOW", "SMUG", "YELLOW", -1),
    ("tour_games", "16-game-reveal", "GREEN", "TROPHY", "GREEN", 1),
]
def m(*a): subprocess.run(["magick", *map(str, a)], check=True)
def mix(hexc, base, f):
    c = [int(hexc[i:i+2], 16) for i in (1, 3, 5)]; b = [int(base[i:i+2], 16) for i in (1, 3, 5)]
    return "#%02x%02x%02x" % tuple(round(b[i] + (c[i] - b[i]) * f) for i in range(3))
os.makedirs(OUT + "/light", exist_ok=True); os.makedirs(OUT + "/dark", exist_ok=True)
for name, shot, col, pose, castcol, lean in PAGES:
    for theme in ("light", "dark"):
        dark = theme == "dark"
        c = BRAND[col]; base = "#111418" if dark else "#ffffff"
        bg1, bg2 = mix(c, base, 0.30 if dark else 0.22), mix(c, base, 0.12 if dark else 0.06)
        t = f"{D}/w/{name}-{theme}"; os.makedirs(f"{D}/w", exist_ok=True)
        land = "landscape" in shot
        # 1. The phone: screenshot washed with a touch of the page colour, rounded, in a bezel.
        pw = 1000 if land else 470
        m(f"{SH}/{shot}-{theme}.png", "-resize", f"{pw}x", "-fill", c, "-colorize", "7", f"{t}-s.png")
        sw, sh = map(int, subprocess.check_output(["magick", "identify", "-format", "%w %h", f"{t}-s.png"]).split())
        r = 34
        m(f"{t}-s.png", "(", "-size", f"{sw}x{sh}", "xc:none", "-fill", "white", "-draw", f"roundrectangle 0,0 {sw-1},{sh-1} {r},{r}", ")",
          "-compose", "DstIn", "-composite", f"{t}-r.png")
        b = 14
        m("-size", f"{sw+2*b}x{sh+2*b}", "xc:none", "-fill", "#1c1f24", "-draw", f"roundrectangle 0,0 {sw+2*b-1},{sh+2*b-1} {r+b},{r+b}",
          f"{t}-r.png", "-geometry", f"+{b}+{b}", "-compose", "over", "-composite", f"{t}-p.png")
        fw, fh = sw + 2 * b, sh + 2 * b
        # 2. Angled: a perspective turn, then a tilt.
        k = 0.10
        if lean > 0: pts = f"0,0 0,{fh*k/2:.0f}  {fw},0 {fw*0.88:.0f},0  {fw},{fh} {fw*0.88:.0f},{fh}  0,{fh} 0,{fh*(1-k/2):.0f}"
        else: pts = f"0,0 {fw*0.12:.0f},0  {fw},0 {fw},{fh*k/2:.0f}  {fw},{fh} {fw},{fh*(1-k/2):.0f}  0,{fh} {fw*0.12:.0f},{fh}"
        m(f"{t}-p.png", "-virtual-pixel", "transparent", "-distort", "Perspective", pts,
          "-background", "none", "-rotate", str(-7 * lean if not land else -5 * lean), f"{t}-t.png")
        m(f"{t}-t.png", "(", "+clone", "-background", "#000", "-shadow", "45x22+18+26", ")", "+swap", "-background", "none",
          "-layers", "merge", "+repage", f"{t}-sh.png")
        # 3. Backdrop: a diagonal wash, big soft blobs in the brand colours, and doodles.
        o1, o2 = BRAND[OTHER[col][0]], BRAND[OTHER[col][1]]
        a = 0.55 if dark else 0.45
        doodle = ("#ffffff" if dark else c)
        m("-size", f"{W}x{H}", f"gradient:{bg1}-{bg2}", "-rotate", "0",
          "(", "-size", f"{W}x{H}", "xc:none",
          "-fill", f"{c}", "-draw", f"circle {W*0.18:.0f},{H*0.22:.0f} {W*0.18+170:.0f},{H*0.22:.0f}",
          "-fill", o1, "-draw", f"circle {W*0.86:.0f},{H*0.80:.0f} {W*0.86+130:.0f},{H*0.80:.0f}",
          "-fill", o2, "-draw", f"circle {W*0.90:.0f},{H*0.12:.0f} {W*0.90+60:.0f},{H*0.12:.0f}",
          "-channel", "A", "-evaluate", "multiply", str(a), "+channel", "-blur", "0x40", ")", "-compose", "over", "-composite",
          # doodles: a squiggle, sparkles, dots and a ring
          "-fill", "none", "-stroke", doodle, "-strokewidth", "9", "-draw",
          f"path 'M 70,{H-120} q 30,-50 60,0 t 60,0 t 60,0 t 60,0'",
          "-stroke", o1, "-strokewidth", "8", "-draw", f"circle {W-150},{H-300} {W-150+34},{H-300}",
          "-stroke", "none", "-fill", o2,
          "-draw", f"polygon {W-260},120 {W-250},150 {W-220},160 {W-250},170 {W-260},200 {W-270},170 {W-300},160 {W-270},150",
          "-fill", doodle,
          "-draw", f"polygon 150,560 157,580 177,587 157,594 150,614 143,594 123,587 143,580",
          "-fill", o1, "-draw", "circle 260,90 260,104", "-fill", o2, "-draw", f"circle {W-90},{H//2} {W-90},{H//2+11}",
          f"{t}-bg.png")
        # 4. Phone on the backdrop: tall phones rise from the bottom edge, landscape ones float in the middle.
        pw2, ph2 = map(int, subprocess.check_output(["magick", "identify", "-format", "%w %h", f"{t}-sh.png"]).split())
        x = (W - pw2) // 2 + (30 if lean > 0 else -30)
        y = 60 if not land else (H - ph2) // 2 - 20
        m(f"{t}-bg.png", f"{t}-sh.png", "-geometry", f"+{x}+{y}", "-compose", "over", "-composite", f"{t}-c.png")
        # 5. Tilt-shift: sharp in a band through the middle, blurring towards the top and bottom.
        m("-size", f"{H}x{W}", "gradient:white-black", "-rotate", "90", "-flop", "-rotate", "180", f"{t}-g0.png")
        m("-size", f"{W}x{H}", "xc:black", "-fx", "min(1, pow(abs(2*j/h-1.08)*1.25, 2.4))", f"{t}-mask.png")
        m(f"{t}-c.png", "(", "+clone", "-blur", "0x7", ")", f"{t}-mask.png", "-composite", f"{t}-ts.png")
        # 6. The cast character steps in front, sharp, with its own shadow.
        ch = 360 if not land else 300
        side = "left" if lean > 0 else "right"
        m(f"{D}/cast/{castcol}-{pose}.png", "-trim", "+repage", "-resize", f"x{ch}",
          "(", "+clone", "-background", "#000", "-shadow", "40x10+8+12", ")", "+swap", "-background", "none", "-layers", "merge", "+repage",
          *(["-flop"] if side == "right" and pose not in ("TROPHY",) else []), f"{t}-k.png")
        kw = int(subprocess.check_output(["magick", "identify", "-format", "%w", f"{t}-k.png"]))
        kx = 40 if side == "left" else W - kw - 40
        m(f"{t}-ts.png", f"{t}-k.png", "-geometry", f"+{kx}+{H-ch-30}", "-compose", "over", "-composite",
          "-attenuate", "0.06", "+noise", "Gaussian", "-resize", "1000x", "-quality", "84", "-define", "webp:method=6", "-define", "webp:use-sharp-yuv=true", f"{OUT}/{theme}/{name}.webp")
        print(name, theme)

for name, *_ in PAGES:
    shutil.copy(f"{OUT}/light/{name}.webp", f"{RES}/{name}.webp")
    shutil.copy(f"{OUT}/dark/{name}.webp", f"{RES}/{name}_dark.webp")
print("copied into", RES)
