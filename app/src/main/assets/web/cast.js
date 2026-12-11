// SPDX-License-Identifier: GPL-3.0-or-later
// The cast: Slackr's pinwheel people, with faces. The same shapes and numbers as Cast.kt on Android, drawn on a
// canvas in a 100 × 140 box with the feet at the bottom. Poses, a blink, breathing, a hop for joy and a shake.
'use strict';
const Cast = (() => {
  const INK = '#1d1d1f';
  const COLOR = { BLUE: '#36c5f0', GREEN: '#2eb67d', RED: '#e01e5a', YELLOW: '#ecb22e', SLATE: '#8a9ba8', SAND: '#c8b68e' };
  // Arm angles in degrees from hanging down, positive away from the body: [upper, forearm].
  const LOOK = {
    IDLE: { l: [12, 4], r: [12, 4], eyes: 'OPEN', mouth: 'SMILE' },
    WAVE: { l: [12, 4], r: [120, 165], eyes: 'OPEN', mouth: 'GRIN', blush: true },
    THINK: { l: [12, 4], r: [150, -113], eyes: 'OPEN', mouth: 'FLAT', lx: 2, ly: -2.5 },
    SMUG: { l: [-35, -100], r: [-35, -100], eyes: 'CLOSED', mouth: 'SMIRK' },
    CHEER: { l: [130, 160], r: [130, 160], eyes: 'HAPPY', mouth: 'GRIN', blush: true },
    FACEPALM: { l: [12, 4], r: [-165, -165], eyes: 'CLOSED', mouth: 'FROWN' },
    SHRUG: { l: [70, 150], r: [70, 150], eyes: 'OPEN', mouth: 'FLAT', ly: -1 },
    SAD: { l: [5, 0], r: [5, 0], eyes: 'OPEN', mouth: 'FROWN', ly: 2.5 },
    TROPHY: { l: [140, 165], r: [150, 165], eyes: 'HAPPY', mouth: 'GRIN', blush: true },
    POINT: { l: [12, 4], r: [60, 80], eyes: 'WIDE', mouth: 'O', lx: 2.5 },
  };
  const OVER_FACE = new Set(['FACEPALM', 'THINK', 'TROPHY']);
  const reduced = () => document.documentElement.classList.contains('reduce-motion') ||
    (window.matchMedia && matchMedia('(prefers-reduced-motion: reduce)').matches);
  const rad = (d) => (d * Math.PI) / 180;

  function shade(hex, f) {
    const n = parseInt(hex.slice(1), 16);
    const c = [(n >> 16) & 255, (n >> 8) & 255, n & 255].map((v) => Math.round(v * (1 - f)));
    return `rgb(${c.join(',')})`;
  }
  function line(g, a, b, w, color) {
    g.lineCap = 'round';
    g.strokeStyle = '#fff'; g.lineWidth = w + 4; g.beginPath(); g.moveTo(a[0], a[1]); g.lineTo(b[0], b[1]); g.stroke();
    g.strokeStyle = color; g.lineWidth = w; g.beginPath(); g.moveTo(a[0], a[1]); g.lineTo(b[0], b[1]); g.stroke();
  }
  function circle(g, x, y, r, color) { g.fillStyle = color; g.beginPath(); g.arc(x, y, r, 0, Math.PI * 2); g.fill(); }
  function oval(g, x, y, w, h, color) { g.fillStyle = color; g.beginPath(); g.ellipse(x + w / 2, y + h / 2, w / 2, h / 2, 0, 0, Math.PI * 2); g.fill(); }
  function roundRect(g, x0, y0, x1, y1, r) {
    g.beginPath(); g.moveTo(x0 + r, y0); g.arcTo(x1, y0, x1, y1, r); g.arcTo(x1, y1, x0, y1, r); g.arcTo(x0, y1, x0, y0, r); g.arcTo(x0, y0, x1, y0, r); g.closePath();
  }

  function trophy(g, hx, hy) {
    const gold = '#f5b82e', deep = '#c98a12', cx = hx, top = hy - 24;
    const cup = () => { g.beginPath(); g.moveTo(cx - 10, top); g.lineTo(cx + 10, top); g.quadraticCurveTo(cx + 10, top + 13, cx, top + 15); g.quadraticCurveTo(cx - 10, top + 13, cx - 10, top); g.closePath(); };
    cup(); g.strokeStyle = '#fff'; g.lineWidth = 4; g.stroke();
    g.strokeStyle = deep; g.lineWidth = 2.5;
    g.beginPath(); g.ellipse(cx - 10, top + 5.5, 5, 4.5, 0, Math.PI / 2, Math.PI * 1.5); g.stroke();
    g.beginPath(); g.ellipse(cx + 10, top + 5.5, 5, 4.5, 0, -Math.PI / 2, Math.PI / 2); g.stroke();
    cup(); g.fillStyle = gold; g.fill();
    g.fillStyle = deep; g.fillRect(cx - 2, top + 14, 4, 6);
    g.fillStyle = gold; g.fillRect(cx - 6, top + 19.5, 12, 4);
    circle(g, cx - 4.5, top + 4, 2, 'rgba(255,255,255,0.7)');
  }

  function face(g, lk, blink) {
    const eyes = blink && lk.eyes === 'OPEN' ? 'CLOSED' : lk.eyes;
    const lx = lk.lx || 0, ly = lk.ly || 0;
    for (const x of [43, 57]) {
      const y = 27;
      if (eyes === 'OPEN' || eyes === 'WIDE') {
        const w = eyes === 'WIDE' ? 6.2 : 5;
        oval(g, x - w, y - w * 1.2, w * 2, w * 2.4, '#fff');
        circle(g, x + lx, y + ly + 0.5, eyes === 'WIDE' ? 2.4 : 2.8, INK);
        circle(g, x + lx + 1, y + ly - 0.6, 0.9, '#fff');
      } else if (eyes === 'HAPPY') {
        g.strokeStyle = INK; g.lineWidth = 2.4; g.lineCap = 'round';
        g.beginPath(); g.ellipse(x, y + 2, 4.5, 4, 0, rad(200), rad(340)); g.stroke();
      } else {
        g.strokeStyle = INK; g.lineWidth = 2.4; g.lineCap = 'round';
        g.beginPath(); g.moveTo(x - 4, y + 1); g.lineTo(x + 4, y + 1); g.stroke();
      }
    }
    if (lk.blush) { oval(g, 35, 33, 7, 4, 'rgba(255,107,139,0.33)'); oval(g, 58, 33, 7, 4, 'rgba(255,107,139,0.33)'); }
    g.strokeStyle = INK; g.lineWidth = 2.2; g.lineCap = 'round';
    g.beginPath();
    switch (lk.mouth) {
      case 'SMILE': g.moveTo(45, 37); g.quadraticCurveTo(50, 41.5, 55, 37); g.stroke(); break;
      case 'GRIN': g.moveTo(43.5, 36); g.quadraticCurveTo(50, 47, 56.5, 36); g.closePath(); g.fillStyle = INK; g.fill();
        oval(g, 47, 40.5, 6, 3.4, '#ff7a8a'); break;
      case 'O': oval(g, 47.5, 36, 5, 6, INK); break;
      case 'FLAT': g.moveTo(46, 38); g.lineTo(54, 38); g.stroke(); break;
      case 'FROWN': g.moveTo(45, 40); g.quadraticCurveTo(50, 35.5, 55, 40); g.stroke(); break;
      case 'SMIRK': g.moveTo(45, 38.5); g.quadraticCurveTo(51, 40.5, 56, 36); g.stroke(); break;
    }
  }

  function figure(g, color, pose, lk, blink, pump, runT) {
    const dark = shade(color, 0.18);
    const swing = runT != null ? Math.sin(runT * 16) * 22 : 0;
    for (const [x, a] of [[43, swing], [57, -swing]]) line(g, [x, 99], [x + Math.sin(rad(a)) * 15, 99 + Math.cos(rad(a)) * 15], 9, dark);
    roundRect(g, 33, 53, 67, 102, 17); g.strokeStyle = '#fff'; g.lineWidth = 6; g.stroke(); g.fillStyle = color; g.fill();
    const over = OVER_FACE.has(pose);
    const arm = (side, a, extra) => {
      const sx = side < 0 ? 36 : 64, up = rad(a[0] + extra), fo = rad(a[1] + extra);
      const e = [sx + side * Math.sin(up) * 16, 63 + Math.cos(up) * 16];
      const h = [e[0] + side * Math.sin(fo) * 15, e[1] + Math.cos(fo) * 15];
      line(g, [sx, 63], e, 9, color); line(g, e, h, 9, color);
      circle(g, h[0], h[1], 7.5, '#fff'); circle(g, h[0], h[1], 5.5, color);
      if (pose === 'TROPHY' && side > 0) trophy(g, h[0], h[1]);
    };
    if (!over) { arm(-1, lk.l, pose === 'CHEER' ? pump : 0); arm(1, lk.r, pump); }
    circle(g, 50, 30, 22, '#fff'); circle(g, 50, 30, 19, color);
    face(g, lk, blink);
    if (over) { arm(-1, lk.l, 0); arm(1, lk.r, 0); }
  }

  /** Draws into a canvas context already scaled so the character's box is 100 × 140. */
  function draw(g, color, pose, t, hopT = 9, wobbleT = 9, running = false) {
    const lk = LOOK[pose] || LOOK.IDLE;
    const breathe = Math.sin(t * 2.4) * 0.015;
    let lift = 0, squash = 1;
    if (hopT < 0.6) {
      const p = hopT / 0.6;
      lift = Math.max(0, Math.sin(p * Math.PI) * 26);
      squash = p < 0.12 ? 1 - p * 1.2 : p > 0.88 ? 1 - (1 - p) * 1.2 : 1.06;
    }
    const shake = wobbleT < 0.5 ? Math.sin(wobbleT * 50) * 9 * (1 - wobbleT / 0.5) : 0;
    const blink = t % 3.7 < 0.12;
    const pump = pose === 'CHEER' ? Math.sin(t * 9) * 12 : pose === 'WAVE' ? Math.sin(t * 8) * 18 : 0;
    g.save();
    g.translate(0, 20 - lift);
    g.translate(50, 116); g.rotate(rad(shake)); g.scale(1 / squash + breathe * 0.5, squash + breathe); g.translate(-50, -116);
    figure(g, color, pose, lk, blink, pump, running ? t : null);
    g.restore();
  }

  // Live characters: <canvas class="cast"> elements, animated together on one frame loop while they're on screen.
  const live = new Set();
  let raf = 0;
  function frame(ms) {
    raf = 0;
    const t = ms / 1000;
    for (const c of live) {
      if (!c.isConnected) { live.delete(c); continue; }
      paint(c, t);
    }
    if (live.size && !reduced()) raf = requestAnimationFrame(frame);
  }
  function paint(c, t) {
    const s = c._cast;
    const dpr = window.devicePixelRatio || 1;
    const w = c.clientWidth || 60, h = (w * 140) / 100;
    if (c.width !== Math.round(w * dpr)) { c.width = Math.round(w * dpr); c.height = Math.round(h * dpr); }
    const g = c.getContext('2d');
    g.setTransform(1, 0, 0, 1, 0, 0); g.clearRect(0, 0, c.width, c.height);
    g.scale((w * dpr) / 100, (w * dpr) / 100);
    const still = reduced();
    draw(g, s.color, s.pose, still ? 0 : t + s.seed, still ? 9 : t - s.hopAt, still ? 9 : t - s.wobbleAt, s.running && !still);
  }
  /** A character canvas: Cast.make('RED', 'CHEER', {hop: true}). Returns the element; Cast.set() changes it later. */
  function make(color, pose, opts = {}) {
    const c = document.createElement('canvas');
    c.className = 'cast' + (opts.cls ? ' ' + opts.cls : '');
    c.setAttribute('aria-hidden', 'true');
    c._cast = { color: COLOR[color] || color || COLOR.BLUE, pose, seed: Math.random() * 100, hopAt: -9, wobbleAt: -9, running: !!opts.running };
    set(c, pose, opts);
    return c;
  }
  function set(c, pose, opts = {}) {
    const now = performance.now() / 1000;
    c._cast.pose = pose;
    if (opts.hop) c._cast.hopAt = now;
    if (opts.wobble) c._cast.wobbleAt = now;
    live.add(c);
    if (!raf) raf = requestAnimationFrame(frame);
  }
  return { make, set, draw, COLOR, reduced };
})();
