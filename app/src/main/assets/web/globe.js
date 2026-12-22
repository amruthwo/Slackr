// SPDX-License-Identifier: GPL-3.0-or-later
// Pinpointless's globe: the earth from space, no borders or labels. Drag to spin it, pinch (or the wheel, or the
// buttons) to zoom, tap to drop a pin. The picture is NASA's Blue Marble. Until it's loaded, or where it can't be
// drawn, there's a plain drawn globe: its land is Natural Earth's (public domain), cut into 30-degree pieces by
// tools/geo/build_geo.py so that no piece wraps round to the far side; a piece that's partly round the back has its
// hidden points pushed out to the rim, which draws it right. The app's GeoGames.kt and EarthGlobe.kt do the same.
'use strict';
const Globe = (() => {
  let land = null;           // rings of x, y, z on the unit sphere
  let loading = null;
  const view = { lat: 20, lon: 10, zoom: 1 }; // kept between rounds
  const RAD = Math.PI / 180;


  // ---------------------------------------------------------------- the earth from space
  //
  // NASA's Blue Marble on a real sphere, drawn by WebGL on a canvas of its own (one for the page, however many times a
  // round's screen is rebuilt) and copied under the pins. The sphere is eight patches of 90 by 90 degrees. Each uses
  // its part of earth/earth.webp (4096 by 2048), or once you're close, its own sharper earth/<n>.webp, fetched only
  // when it's looked at (the lite app has none, and stays with the first). Until the picture's here, or without WebGL,
  // the drawn globe stands in.
  const earth = (() => {
    const N = 40, KEEP = 6, BASE = 4096 / 360; // squares along a patch's side; sharp patches kept; pixels per degree
    let gl = null, cv = null, prog = null, at = {}, max = 0, base = null, started = false, failed = false;
    let baseImg = null;
    const sharp = new Map(); // patch -> { tex, used } (tex null while it's coming, or if there isn't one)
    let changed = () => {};

    const VS = `attribute vec2 p; uniform vec4 box, uv, turn; uniform vec2 scale; varying vec2 t; varying float z;
      void main() {
        float lon = box.x + p.x * box.z, lat = box.y - p.y * box.w, c = cos(lat);
        vec3 s = vec3(c * cos(lon), c * sin(lon), sin(lat));
        float u = turn.w * s.x + turn.z * s.y;
        z = turn.x * s.z + turn.y * u; t = uv.xy + p * uv.zw;
        gl_Position = vec4((-turn.z * s.x + turn.w * s.y) * scale.x, (turn.y * s.z - turn.x * u) * scale.y, 0.0, 1.0);
      }`;
    const FS = `precision highp float; uniform sampler2D pic; varying vec2 t; varying float z;
      void main() { if (z < 0.0) discard; gl_FragColor = vec4(texture2D(pic, t).rgb, 1.0); }`;

    function setUp() {
      const sh = (type, src) => { const s = gl.createShader(type); gl.shaderSource(s, src); gl.compileShader(s); return s; };
      prog = gl.createProgram();
      gl.attachShader(prog, sh(gl.VERTEX_SHADER, VS)); gl.attachShader(prog, sh(gl.FRAGMENT_SHADER, FS));
      gl.linkProgram(prog);
      if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) return false;
      gl.useProgram(prog);
      for (const n of ['box', 'uv', 'turn', 'scale']) at[n] = gl.getUniformLocation(prog, n);
      const v = [], ix = [];
      for (let j = 0; j <= N; j++) for (let i = 0; i <= N; i++) v.push(i / N, j / N);
      for (let j = 0; j < N; j++) for (let i = 0; i < N; i++) { const a = j * (N + 1) + i, b = a + N + 1; ix.push(a, b, a + 1, a + 1, b, b + 1); }
      gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer()); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(v), gl.STATIC_DRAW);
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, gl.createBuffer()); gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(ix), gl.STATIC_DRAW);
      const p = gl.getAttribLocation(prog, 'p');
      gl.enableVertexAttribArray(p); gl.vertexAttribPointer(p, 2, gl.FLOAT, false, 0, 0);
      max = gl.getParameter(gl.MAX_TEXTURE_SIZE);
      return max >= 4096;
    }
    function picture(url) {
      const img = new Image(); img.src = url;
      return img.decode().then(() => img);
    }
    function texture(img) {
      const t = gl.createTexture(), aniso = gl.getExtension('EXT_texture_filter_anisotropic');
      gl.bindTexture(gl.TEXTURE_2D, t);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, gl.RGB, gl.UNSIGNED_BYTE, img);
      gl.generateMipmap(gl.TEXTURE_2D);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
      if (aniso) gl.texParameterf(gl.TEXTURE_2D, aniso.TEXTURE_MAX_ANISOTROPY_EXT, 4);
      return t;
    }
    function start() {
      if (started) return;
      started = true;
      cv = document.createElement('canvas');
      gl = cv.getContext('webgl', { alpha: true, antialias: true });
      if (!gl || !setUp()) { failed = true; return; }
      cv.addEventListener('webglcontextlost', (e) => { e.preventDefault(); base = null; sharp.clear(); changed(); });
      cv.addEventListener('webglcontextrestored', () => { if (setUp() && baseImg) base = texture(baseImg); changed(); });
      picture('/earth/earth.webp').then((img) => { baseImg = img; if (!gl.isContextLost()) base = texture(img); changed(); })
        .catch(() => { started = false; }); // tried again next round
    }
    /** Fetches the sharp patches in [wanted], letting go of the ones longest out of sight. */
    function want(wanted) {
      const now = performance.now();
      for (const n of wanted) {
        const s = sharp.get(n);
        if (s) { s.used = now; continue; }
        if (sharp.size >= KEEP) {
          const old = [...sharp].filter(([k, x]) => x.tex && !wanted.has(k)).sort((a, b) => a[1].used - b[1].used)[0];
          if (!old) continue;
          gl.deleteTexture(old[1].tex); sharp.delete(old[0]);
        }
        const mine = { tex: null, used: now };
        sharp.set(n, mine);
        picture(`/earth/${n}.webp`).then((img) => { if (sharp.get(n) === mine && !gl.isContextLost()) { mine.tex = texture(img); changed(); } }).catch(() => { /* none in lite */ });
      }
    }
    /** The globe, [R] pixels in radius in the middle of [W] by [H]; [patches] are those in view. Null: not ready. */
    function draw(W, H, R, turn, patches) {
      if (failed || !base || gl.isContextLost()) return null;
      if (R * RAD > BASE * 1.7) want(patches());
      if (cv.width !== W || cv.height !== H) { cv.width = W; cv.height = H; }
      gl.viewport(0, 0, W, H); gl.clearColor(0, 0, 0, 0); gl.clear(gl.COLOR_BUFFER_BIT);
      gl.uniform4f(at.turn, ...turn); gl.uniform2f(at.scale, (2 * R) / W, (2 * R) / H);
      for (let n = 0; n < 8; n++) {
        const col = n % 4, row = n >> 2, s = sharp.get(n);
        gl.uniform4f(at.box, (col * 90 - 180) * RAD, (90 - row * 90) * RAD, 90 * RAD, 90 * RAD);
        if (s && s.tex) { gl.bindTexture(gl.TEXTURE_2D, s.tex); gl.uniform4f(at.uv, 0, 0, 1, 1); }
        else { gl.bindTexture(gl.TEXTURE_2D, base); gl.uniform4f(at.uv, col / 4, row / 2, 1 / 4, 1 / 2); }
        gl.drawElements(gl.TRIANGLES, N * N * 6, gl.UNSIGNED_SHORT, 0);
      }
      return cv;
    }
    return { start, draw, onChange(f) { changed = f; }, state: () => ({ base: !!base, sharp: [...sharp].filter(([, s]) => s.tex).map(([n]) => n) }) };
  })();

  function load() {
    earth.start();
    if (loading) return loading;
    loading = fetch('/globe.json').then((r) => r.json()).then((g) => {
      land = g.rings.map((d) => {
        const n = d.length / 2, out = new Float32Array(n * 3);
        let x = 0, y = 0;
        for (let i = 0; i < n; i++) {
          x += d[i * 2]; y += d[i * 2 + 1];
          const lon = (x / g.q) * RAD, lat = (y / g.q) * RAD, c = Math.cos(lat);
          out[i * 3] = c * Math.cos(lon); out[i * 3 + 1] = c * Math.sin(lon); out[i * 3 + 2] = Math.sin(lat);
        }
        return out;
      });
    }).catch(() => { loading = null; });
    return loading;
  }

  const xyz = (lat, lon) => { const a = lat * RAD, b = lon * RAD, c = Math.cos(a); return [c * Math.cos(b), c * Math.sin(b), Math.sin(a)]; };

  /**
   * A globe on [canvas]. [opts.onTap](lat, lon): a tap (not a drag) on the globe. Returns set({ pin, pins, spot }) for
   * what's on it (a pin is { lat, lon, color }; spot is the answer, joined to each of pins by a line), and fly(lat, lon).
   */
  function mount(canvas, opts = {}) {
    const g = canvas.getContext('2d');
    let marks = { pin: null, pins: [], spot: null };
    let dirty = true, anim = null;
    const dpr = () => Math.min(2.5, window.devicePixelRatio || 1);
    const size = () => {
      const w = Math.round(canvas.clientWidth * dpr()), h = Math.round(canvas.clientHeight * dpr());
      if (canvas.width !== w || canvas.height !== h) { canvas.width = w; canvas.height = h; }
    };
    const radius = () => (Math.min(canvas.width, canvas.height) / 2) * 0.94 * view.zoom;

    // The view's turn: sin and cos of the centre's latitude and longitude.
    let sl, cl, so, co;
    const turn = () => { sl = Math.sin(view.lat * RAD); cl = Math.cos(view.lat * RAD); so = Math.sin(view.lon * RAD); co = Math.cos(view.lon * RAD); };
    /** A point on the sphere to [x, y, z] with z towards us (z < 0 is round the back). */
    const project = (x, y, z) => { const u = co * x + so * y; return [-so * x + co * y, cl * z - sl * u, sl * z + cl * u]; };

    function draw() {
      size(); turn();
      const W = canvas.width, H = canvas.height, cx = W / 2, cy = H / 2, R = radius(), k = dpr();
      g.clearRect(0, 0, W, H);
      const pic = earth.draw(W, H, R, [sl, cl, so, co], () => inView(W, H, R));
      // Zoomed in, the globe is bigger than the canvas, and fills it to the corners.
      // Sea, lit from the top left.
      const sea = g.createRadialGradient(cx - R * 0.35, cy - R * 0.4, R * 0.05, cx, cy, R);
      sea.addColorStop(0, '#7fd8f6'); sea.addColorStop(1, '#1e86bd');
      g.save();
      g.beginPath(); g.arc(cx, cy, R, 0, Math.PI * 2); g.fillStyle = sea; g.fill(); g.clip();
      if (pic) g.drawImage(pic, 0, 0);
      else if (land) {
        g.beginPath();
        for (const ring of land) {
          const n = ring.length / 3;
          let seen = false;
          for (let i = 0; i < n; i++) if (project(ring[i * 3], ring[i * 3 + 1], ring[i * 3 + 2])[2] > 0) { seen = true; break; }
          if (!seen) continue;
          for (let i = 0; i < n; i++) {
            let [x, y, z] = project(ring[i * 3], ring[i * 3 + 1], ring[i * 3 + 2]);
            if (z < 0) { const h = Math.hypot(x, y) || 1; x /= h; y /= h; } // round the back: out to the rim
            const px = cx + x * R, py = cy - y * R;
            if (i) g.lineTo(px, py); else g.moveTo(px, py);
          }
          g.closePath();
        }
        g.fillStyle = '#5cc98a'; g.fill('nonzero');
      }
      // Shade towards the rim, so it reads as a ball.
      const shade = g.createRadialGradient(cx - R * 0.3, cy - R * 0.35, R * 0.2, cx, cy, R * 1.02);
      shade.addColorStop(0, 'rgba(255,255,255,0.10)'); shade.addColorStop(0.7, 'rgba(0,0,0,0)'); shade.addColorStop(1, 'rgba(0,20,40,0.35)');
      g.fillStyle = shade; g.fillRect(0, 0, W, H);
      // Lines from each pin to the answer, along the great circle.
      if (marks.spot) {
        const b = xyz(marks.spot.lat, marks.spot.lon);
        g.setLineDash([6 * k, 5 * k]); g.lineWidth = 2.5 * k; g.lineCap = 'round';
        for (const p of marks.pins) {
          const a = xyz(p.lat, p.lon), om = Math.acos(Math.max(-1, Math.min(1, a[0] * b[0] + a[1] * b[1] + a[2] * b[2])));
          if (om < 1e-4) continue;
          g.strokeStyle = 'rgba(255,255,255,0.9)';
          g.beginPath();
          let drawing = false;
          const steps = Math.max(8, Math.ceil(om / (2 * RAD)));
          for (let i = 0; i <= steps; i++) {
            const t = i / steps, s1 = Math.sin((1 - t) * om) / Math.sin(om), s2 = Math.sin(t * om) / Math.sin(om);
            const [x, y, z] = project(a[0] * s1 + b[0] * s2, a[1] * s1 + b[1] * s2, a[2] * s1 + b[2] * s2);
            if (z <= 0) { drawing = false; continue; }
            if (drawing) g.lineTo(cx + x * R, cy - y * R); else g.moveTo(cx + x * R, cy - y * R);
            drawing = true;
          }
          g.stroke();
        }
        g.setLineDash([]);
      }
      g.restore();
      for (const p of marks.pins) dot(p, cx, cy, R, k);
      if (marks.pin) dot(marks.pin, cx, cy, R, k, true);
      if (marks.spot) star(marks.spot, cx, cy, R, k);
      // The rim.
      g.beginPath(); g.arc(cx, cy, R, 0, Math.PI * 2); g.lineWidth = 1.5 * k; g.strokeStyle = 'rgba(0,40,70,0.35)'; g.stroke();
    }

    /** What's at [x], [y] (in globe radii from the middle, y up): [lat, lon], or null off the globe. */
    function under(x, y) {
      if (x * x + y * y > 1) return null;
      const z = Math.sqrt(1 - x * x - y * y);
      return [Math.asin(z * sl + y * cl) / RAD, ((view.lon + Math.atan2(x, z * cl - y * sl) / RAD + 540) % 360) - 180];
    }
    /** The 90-degree patches of the earth's picture that can be seen, from a grid of points across the canvas. */
    function inView(W, H, R) {
      const seen = new Set();
      for (let j = -4; j <= 4; j++) for (let i = -4; i <= 4; i++) {
        const q = under((i * W) / 8 / R, (j * H) / 8 / R);
        if (q) seen.add(Math.min(3, Math.floor((q[1] + 180) / 90)) + (q[0] < 0 ? 4 : 0));
      }
      return seen;
    }

    function at(p, cx, cy, R) {
      const [x, y, z] = project(...xyz(p.lat, p.lon));
      return z > 0 ? [cx + x * R, cy - y * R] : null;
    }
    /** A map pin: a round head on a short stem, its point on the spot. */
    function dot(p, cx, cy, R, k, big) {
      const q = at(p, cx, cy, R); if (!q) return;
      const r = (big ? 10 : 8) * k, [x, y] = q, hy = y - r * 2.1;
      g.beginPath(); g.ellipse(x, y, r * 0.5, r * 0.2, 0, 0, Math.PI * 2); g.fillStyle = 'rgba(0,0,0,0.3)'; g.fill();
      g.beginPath(); g.moveTo(x, y); g.lineTo(x - r * 0.55, hy + r * 0.6); g.lineTo(x + r * 0.55, hy + r * 0.6); g.closePath();
      g.fillStyle = p.color || '#e01e5a'; g.fill();
      g.beginPath(); g.arc(x, hy, r, 0, Math.PI * 2); g.fill();
      g.lineWidth = 2 * k; g.strokeStyle = '#fff'; g.stroke();
      g.beginPath(); g.arc(x, hy, r * 0.3, 0, Math.PI * 2); g.fillStyle = '#fff'; g.fill();
    }
    function star(p, cx, cy, R, k) {
      const q = at(p, cx, cy, R); if (!q) return;
      const [x, y] = q, ro = 12 * k, ri = 5 * k;
      g.beginPath();
      for (let i = 0; i < 10; i++) {
        const a = -Math.PI / 2 + (i * Math.PI) / 5, r = i % 2 ? ri : ro;
        g.lineTo(x + Math.cos(a) * r, y + Math.sin(a) * r);
      }
      g.closePath(); g.fillStyle = '#ecb22e'; g.fill(); g.lineWidth = 2.5 * k; g.strokeStyle = '#1d1c1d'; g.lineJoin = 'round'; g.stroke();
    }

    (function frame(t) {
      if (!canvas.isConnected) return; // gone with the screen it was on
      if (anim) {
        const f = Math.min(1, (t - anim.t0) / anim.ms), e = f < 0.5 ? 2 * f * f : 1 - Math.pow(-2 * f + 2, 2) / 2;
        view.lat = anim.lat0 + (anim.lat1 - anim.lat0) * e; view.lon = anim.lon0 + anim.dlon * e; view.zoom = anim.z0 + (anim.z1 - anim.z0) * e;
        if (f >= 1) { anim = null; view.lon = ((view.lon + 540) % 360) - 180; }
        dirty = true;
      }
      if (dirty || canvas.width !== Math.round(canvas.clientWidth * dpr())) { dirty = false; draw(); }
      requestAnimationFrame(frame);
    })(performance.now());

    // ---------------------------------------------------------------- touch
    const touches = new Map();
    let downAt = null, moved = 0, pinch0 = 0, zoom0 = 1;
    const zoomTo = (z) => { view.zoom = Math.max(1, Math.min(14, z)); dirty = true; };
    canvas.style.touchAction = 'none';
    canvas.addEventListener('pointerdown', (e) => {
      try { canvas.setPointerCapture(e.pointerId); } catch (_) { /* not a live pointer */ }
      touches.set(e.pointerId, [e.clientX, e.clientY]);
      anim = null;
      if (touches.size === 1) { downAt = [e.clientX, e.clientY, performance.now()]; moved = 0; }
      if (touches.size === 2) { const [a, b] = [...touches.values()]; pinch0 = Math.hypot(a[0] - b[0], a[1] - b[1]); zoom0 = view.zoom; moved = 99; }
    });
    canvas.addEventListener('pointermove', (e) => {
      const was = touches.get(e.pointerId); if (!was) return;
      const now = [e.clientX, e.clientY];
      touches.set(e.pointerId, now);
      if (touches.size === 2) {
        const [a, b] = [...touches.values()], d = Math.hypot(a[0] - b[0], a[1] - b[1]);
        if (pinch0 > 0) zoomTo(zoom0 * (d / pinch0));
        return;
      }
      const dx = now[0] - was[0], dy = now[1] - was[1];
      moved += Math.abs(dx) + Math.abs(dy);
      // A drag across the globe's radius turns it about a radian.
      const per = (radius() / dpr()) * RAD;
      view.lon -= dx / per;
      view.lat = Math.max(-85, Math.min(85, view.lat + dy / per));
      view.lon = ((view.lon + 540) % 360) - 180;
      dirty = true;
    });
    const up = (e) => {
      const was = touches.get(e.pointerId);
      touches.delete(e.pointerId);
      if (!was || touches.size || !downAt) return;
      const quick = performance.now() - downAt[2] < 600;
      downAt = null;
      if (moved > 10 || !quick || !opts.onTap) return;
      const r = canvas.getBoundingClientRect(), R = radius() / dpr();
      const x = (e.clientX - r.left - r.width / 2) / R, y = -(e.clientY - r.top - r.height / 2) / R;
      turn();
      const q = under(x, y);
      if (q) opts.onTap(q[0], q[1]);
    };
    canvas.addEventListener('pointerup', up);
    canvas.addEventListener('pointercancel', (e) => { touches.delete(e.pointerId); downAt = null; });
    canvas.addEventListener('wheel', (e) => { e.preventDefault(); zoomTo(view.zoom * Math.exp(-e.deltaY / 400)); }, { passive: false });

    earth.onChange(() => { dirty = true; });
    load().then(() => { dirty = true; });
    return {
      set(m) { marks = { pin: null, pins: [], spot: null, ...m }; dirty = true; },
      zoom(f) { zoomTo(view.zoom * f); },
      /** Turn to face [lat], [lon] (the short way round), at [zoom]. */
      fly(lat, lon, zoom = view.zoom, ms = 900) {
        const dlon = ((lon - view.lon + 540) % 360) - 180;
        if (Cast.reduced()) { view.lat = lat; view.lon = lon; view.zoom = zoom; dirty = true; return; }
        anim = { t0: performance.now(), ms, lat0: view.lat, lat1: Math.max(-85, Math.min(85, lat)), lon0: view.lon, dlon, z0: view.zoom, z1: zoom };
      },
    };
  }

  return { load, mount, view, earth: earth.state };
})();
