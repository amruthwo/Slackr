#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Builds what the two geography games play with.

  globe:  app/src/main/assets/web/globe.json, the land for Pinpointless's globe, from Natural Earth's
          ne_50m_land.geojson (public domain, naturalearthdata.com). Simplified, cut into 30-degree pieces (so no
          piece reaches round to the far side of the globe, which keeps drawing it simple), and delta-encoded.
  earth:  app/src/main/assets/web/earth/earth.webp (4096x2048, all of it) and app/src/full/assets/web/earth/0-7.webp
          (2048x2048 each, a 90-degree patch, west to east and then the south: twice as sharp, for zooming in), from
          NASA Earth Observatory's Blue Marble Next Generation with topography and bathymetry (July 2004,
          world.topo.bathy.200407.3x21600x10800.jpg, visibleearth.nasa.gov/images/73751). The sea is lightened so it
          stands apart from the land.
  flags:  app/src/main/assets/web/flags/<code>.webp, from flag-icons' 4x3 SVGs (MIT, github.com/lipis/flag-icons),
          drawn with Inkscape; and core/src/main/resources/play/flags.json, each country's name, region and the
          flags that look most like it (for Red Flags' wrong answers).

Usage: python3 tools/geo/build_geo.py globe ne_50m_land.geojson
       python3 tools/geo/build_geo.py earth world.topo.bathy.200407.3x21600x10800.jpg
       python3 tools/geo/build_geo.py flags path/to/flag-icons-package
Needs shapely (globe), Pillow and numpy (earth), and Inkscape, cwebp, Pillow and numpy (flags)."""
import json, os, subprocess, sys, tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
WEB = os.path.join(ROOT, 'app/src/main/assets/web')
PLAY = os.path.join(ROOT, 'core/src/main/resources/play')

# ------------------------------------------------------------------ the earth from space


def earth(src):
    import numpy as np
    from PIL import Image
    Image.MAX_IMAGE_PIXELS = None
    im = Image.open(src)
    im.draft('RGB', (10800, 5400))  # half size, straight from the JPEG: plenty, and much quicker
    im = im.convert('RGB').resize((8192, 4096), Image.LANCZOS)
    a = np.asarray(im).copy()
    for y in range(0, 4096, 256):
        c = a[y:y + 256].astype(np.float32)
        r, b = c[..., 0], c[..., 2]
        # Water is bluer than it is red, and not bright (that's ice and snow in shadow).
        w = np.clip((b - r - 3) / 13, 0, 1) * np.clip((130 - r) / 40, 0, 1)
        w = (w * w * (3 - 2 * w))[..., None]
        land = 255 * (c / 255) ** 0.72
        sea = c * 1.05 + np.array([14, 52, 82], np.float32)
        a[y:y + 256] = np.clip(land * (1 - w) + sea * w, 0, 255).astype(np.uint8)
    im = Image.fromarray(a)
    small, big = os.path.join(WEB, 'earth'), os.path.join(ROOT, 'app/src/full/assets/web/earth')
    os.makedirs(small, exist_ok=True)
    os.makedirs(big, exist_ok=True)
    from concurrent.futures import ThreadPoolExecutor
    jobs = [(im.resize((4096, 2048), Image.LANCZOS), os.path.join(small, 'earth.webp'), 82)]
    for n in range(8):
        x, y = n % 4 * 2048, n // 4 * 2048
        jobs.append((im.crop((x, y, x + 2048, y + 2048)), os.path.join(big, f'{n}.webp'), 84))
    with ThreadPoolExecutor(4) as pool:
        list(pool.map(lambda j: j[0].save(j[1], quality=j[2], method=5), jobs))
    for _, path, _ in jobs:
        print(path, os.path.getsize(path), 'bytes')


# ------------------------------------------------------------------ the globe

Q = 20  # a twentieth of a degree


def globe(src):
    from shapely.geometry import shape, box, MultiPolygon, Polygon
    from shapely.geometry.polygon import orient
    from shapely.ops import unary_union
    polys = []
    for f in json.load(open(src))['features']:
        s = shape(f['geometry'])
        for p in (s.geoms if isinstance(s, MultiPolygon) else [s]):
            if p.area >= 0.1:
                polys.append(p.simplify(0.1, preserve_topology=True))
    land = unary_union(polys)
    rings = []
    for lon in range(-180, 180, 30):
        for lat in range(-90, 90, 30):
            cell = land.intersection(box(lon, lat, lon + 30, lat + 30))
            for p in getattr(cell, 'geoms', [cell]):
                if not isinstance(p, Polygon) or p.is_empty or p.area < 0.05:
                    continue
                p = orient(p.segmentize(2.0))  # outlines anticlockwise, holes clockwise; the cut edges follow meridians and parallels: curves on a globe
                for ring in [p.exterior.coords] + [i.coords for i in p.interiors]:
                    pts, last = [], None
                    for x, y in list(ring)[:-1]:
                        q = (round(x * Q), round(y * Q))
                        if q != last:
                            pts.append(q)
                        last = q
                    if len(pts) >= 3:
                        flat, px, py = [], 0, 0
                        for x, y in pts:
                            flat += [x - px, y - py]
                            px, py = x, y
                        rings.append(flat)
    out = os.path.join(WEB, 'globe.json')
    json.dump({'q': Q, 'rings': rings}, open(out, 'w'), separators=(',', ':'))
    print(out, len(rings), 'rings', sum(len(r) for r in rings) // 2, 'points', os.path.getsize(out), 'bytes')

# ------------------------------------------------------------------ the flags

# Regions, for wrong answers from the same part of the world. Our own grouping: neighbours whose flags get mixed up.
REGIONS = {
    'Northern Europe': 'is no se fi dk ee lv lt ie gb',
    'Western Europe': 'fr be nl lu de at ch li mc',
    'Southern Europe': 'es pt it mt sm va ad gr cy',
    'The Balkans': 'si hr ba rs me mk al xk bg ro',
    'Eastern Europe': 'pl cz sk hu ua by md ru',
    'The Caucasus': 'ge am az',
    'Central Asia': 'kz uz tm kg tj',
    'The Middle East': 'tr sy lb il ps jo iq ir sa ye om ae qa bh kw',
    'South Asia': 'af pk in np bt bd lk mv',
    'East Asia': 'cn mn kp kr jp tw',
    'Southeast Asia': 'mm th la kh vn my sg id bn ph tl',
    'North Africa': 'ma dz tn ly eg sd',
    'West Africa': 'mr sn gm gw gn sl lr ci gh tg bj ng bf ml ne cv',
    'Central Africa': 'cm td cf gq ga cg cd st ao',
    'East Africa': 'et er dj so ss ke ug rw bi tz sc km mg mu',
    'Southern Africa': 'za na bw zw zm mw mz ls sz',
    'North America': 'us ca mx',
    'Central America': 'gt bz sv hn ni cr pa',
    'The Caribbean': 'cu jm ht do bs bb tt ag dm gd kn lc vc',
    'South America': 'co ve gy sr ec pe bo br py uy ar cl',
    'Oceania': 'au nz pg',
    'The Pacific': 'fj sb vu ws to ki tv nr fm mh pw',
}
NAMES = {  # where flag-icons' name isn't the one people use
    'ps': 'Palestine', 'va': 'Vatican City', 'ci': 'Ivory Coast', 'cd': 'DR Congo', 'cg': 'Republic of the Congo',
    'fm': 'Micronesia', 'cv': 'Cape Verde', 'bn': 'Brunei', 'us': 'United States', 'tr': 'Turkey',
    'gb': 'United Kingdom', 'kn': 'Saint Kitts and Nevis', 'vc': 'Saint Vincent and the Grenadines',
    'lc': 'Saint Lucia', 'st': 'São Tomé and Príncipe', 'mk': 'North Macedonia', 'sz': 'Eswatini',
}

# Flags that people famously mix up, put first whatever the pixels say (a different blue or shade can hide them).
MIXUPS = ['nl lu hr py', 'no is dk fi se', 'td ro ad md', 'id mc pl sg', 'au nz', 'ie ci it in', 'co ec ve',
          'ml gn sn cm', 'si sk ru rs', 'bh qa', 'jo ps sd kw ae', 'eg sy iq ye', 'hn sv ni', 'ar uy',
          'my us lr', 'gh bo et', 'cz ph', 'at lv', 'ch dk to', 'tw mm']


def flags(pkg):
    import numpy as np
    from PIL import Image
    info = {c['code']: c for c in json.load(open(os.path.join(pkg, 'country.json')))}
    region = {code: r for r, codes in REGIONS.items() for code in codes.split()}
    codes = sorted(region)
    missing = [c for c in codes if c not in info]
    assert not missing, missing
    os.makedirs(os.path.join(WEB, 'flags'), exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        actions = ';'.join(f'file-open:{os.path.join(pkg, "flags/4x3", c + ".svg")};export-filename:{tmp}/{c}.png;'
                           f'export-width:400;export-height:300;export-do;file-close' for c in codes)
        subprocess.run(['inkscape', '--actions=' + actions], check=True, capture_output=True)
        feats = {}
        for c in codes:
            png = f'{tmp}/{c}.png'
            subprocess.run(['cwebp', '-quiet', '-q', '88', '-m', '6', png, '-o', os.path.join(WEB, 'flags', c + '.webp')], check=True)
            img = Image.open(png).convert('RGBA')
            bg = Image.new('RGBA', img.size, (255, 255, 255, 255))
            small = Image.alpha_composite(bg, img).convert('RGB').resize((24, 18), Image.BOX)
            feats[c] = np.asarray(small.convert('LAB'), dtype=float)

    def dist(a, b):
        fa, fb = feats[a], feats[b]
        # Upside down or mirrored counts as alike too (Indonesia and Poland, Ireland and Ivory Coast).
        d = min(np.abs(fa - x).mean() for x in (fb, fb[::-1], fb[:, ::-1]))
        # And the same colors in any layout (Italy and Hungary's colors, say).
        ha, hb = fa.reshape(-1, 3).mean(0), fb.reshape(-1, 3).mean(0)
        return d + 0.5 * np.abs(ha - hb).mean()

    out = []
    for c in codes:
        mixed = [x for g in MIXUPS if c in g.split() for x in g.split() if x != c]
        alike = (mixed + [x for x in sorted(codes, key=lambda x: dist(c, x)) if x != c and x not in mixed])[:8]
        out.append({'code': c, 'name': NAMES.get(c, info[c]['name']), 'region': region[c], 'alike': alike})
    path = os.path.join(PLAY, 'flags.json')
    json.dump(out, open(path, 'w'), ensure_ascii=False, indent=0, separators=(',', ':'))
    size = sum(os.path.getsize(os.path.join(WEB, 'flags', c + '.webp')) for c in codes)
    print(path, len(out), 'countries;', size, 'bytes of flags')


if __name__ == '__main__':
    {'globe': globe, 'earth': earth, 'flags': flags}[sys.argv[1]](sys.argv[2])
