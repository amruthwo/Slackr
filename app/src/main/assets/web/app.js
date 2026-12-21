// SPDX-License-Identifier: GPL-3.0-or-later
// Slackr web client (iPhones, iPads, laptops): join, watch in sync, and drive the shared playlist.
// Speaks the app's protocol (core/Protocol.kt) as JSON over a WebSocket, and syncs the way the Android player
// does (from Road Trip Hero): NTP-style clock sync, scheduled starts, small speed nudges, learned seeks.
'use strict';

const $ = (s) => document.querySelector(s);
const WEB_VERSION = new URL(document.currentScript.src).searchParams.get('v');
const video = $('#video');
const nowNs = () => Math.round(performance.now() * 1e6);
const PROTOCOL = 2;

// ------------------------------------------------------------------ icons (Material Symbols, Apache-2.0)
const ICON = {
  play: 'M8 5v14l11-7z',
  pause: 'M6 19h4V5H6v14zm8-14v14h4V5h-4z',
  next: 'M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z',
  volume: 'M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z',
  volumeOff: 'M16.5 12c0-1.77-1.02-3.29-2.5-4.03v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51C20.63 14.91 21 13.5 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71zM4.27 3L3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06c1.38-.31 2.63-.95 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4L9.91 6.09 12 8.18V4z',
  fullscreen: 'M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z',
  fullscreenExit: 'M5 16h3v3h2v-5H5v2zm3-8H5v2h5V5H8v3zm6 11h2v-3h3v-2h-5v5zm2-11V5h-2v5h5V8h-3z',
  prev: 'M6 6h2v12H6zm3.5 6l8.5 6V6z',
  up: 'M7.41 15.41L12 10.83l4.59 4.58L18 14l-6-6-6 6z',
  down: 'M7.41 8.59L12 13.17l4.59-4.58L18 10l-6 6-6-6 1.41-1.41z',
  del: 'M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z',
  drag: 'M20 9H4v2h16V9zM4 15h16v-2H4v2z',
  bookmark: 'M17 3H7c-1.1 0-1.99.9-1.99 2L5 21l7-3 7 3V5c0-1.1-.9-2-2-2z',
  chat: 'M20 2H4c-1.1 0-1.99.9-1.99 2L2 22l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zM6 9h12v2H6V9zm8 5H6v-2h8v2zm4-6H6V6h12v2z',
  queue: 'M3 10h11v2H3zm0-4h11v2H3zm0 8h7v2H3zm13-1v8l6-4z',
  quiz: 'M4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6zm16-4H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-5.99 13c-.59 0-1.05-.47-1.05-1.05 0-.59.47-1.04 1.05-1.04.59 0 1.04.45 1.04 1.04-.01.58-.45 1.05-1.04 1.05zm2.5-6.17c-.63.93-1.23 1.21-1.56 1.81-.13.24-.18.4-.18 1.18h-1.52c0-.41-.06-1.08.26-1.65.41-.73 1.18-1.16 1.63-1.8.48-.68.21-1.94-1.14-1.94-.88 0-1.32.67-1.5 1.23l-1.37-.57C11.51 5.96 12.52 5 13.99 5c1.23 0 2.08.56 2.51 1.26.37.61.58 1.73.01 2.57z',
  gamepad: 'M21.58 16.09l-1.09-7.66C20.21 6.46 18.52 5 16.53 5H7.47C5.48 5 3.79 6.46 3.51 8.43l-1.09 7.66C2.2 17.63 3.39 19 4.94 19c.68 0 1.32-.27 1.8-.75L9 16h6l2.25 2.25c.48.48 1.13.75 1.8.75 1.56 0 2.75-1.37 2.53-2.91zM11 11H9v2H8v-2H6v-1h2V8h1v2h2v1zm4-1c-.55 0-1-.45-1-1s.45-1 1-1 1 .45 1 1-.45 1-1 1zm2 3c-.55 0-1-.45-1-1s.45-1 1-1 1 .45 1 1-.45 1-1 1z',
  people: 'M16 11c1.66 0 2.99-1.34 2.99-3S17.66 5 16 5c-1.66 0-3 1.34-3 3s1.34 3 3 3zm-8 0c1.66 0 2.99-1.34 2.99-3S9.66 5 8 5C6.34 5 5 6.34 5 8s1.34 3 3 3zm0 2c-2.33 0-7 1.17-7 3.5V19h14v-2.5c0-2.33-4.67-3.5-7-3.5zm8 0c-.29 0-.62.02-.97.05 1.16.84 1.97 1.97 1.97 3.45V19h6v-2.5c0-2.33-4.67-3.5-7-3.5z',
  jumpBack: 'M12.5 8c-2.65 0-5.05.99-6.9 2.6L2 7v9h9l-3.62-3.62c1.39-1.16 3.16-1.88 5.12-1.88 3.54 0 6.55 2.31 7.6 5.5l2.37-.78C21.08 11.03 17.15 8 12.5 8z',
  picture: 'M21 19V5c0-1.1-.9-2-2-2H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2zM8.5 13.5l2.5 3.01L14.5 12l4.5 6H5l3.5-4.5z',
  send: 'M3.4 20.4l17.45-7.48c.81-.35.81-1.49 0-1.84L3.4 3.6c-.66-.29-1.39.2-1.39.91L2 9.12c0 .5.37.93.87.99L17 12 2.87 13.88c-.5.07-.87.5-.87 1l.01 4.61c0 .71.73 1.2 1.39.91z',
  more: 'M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z',
  music: 'M12 3v10.55c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z',
  skipBack: 'M12 5V1L7 6l5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6H4c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8z',
  skipAhead: 'M18 13c0 3.31-2.69 6-6 6s-6-2.69-6-6 2.69-6 6-6v4l5-5-5-5v4c-4.42 0-8 3.58-8 8s3.58 8 8 8 8-3.58 8-8h-2z',
  upload: 'M9 16h6v-6h4l-7-7-7 7h4v6zm-4 2h14v2H5v-2z',
  download: 'M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z',
  repeat: 'M7 7h10v3l4-4-4-4v3H5v6h2V7zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2v4z',
  shuffle: 'M10.59 9.17L5.41 4 4 5.41l5.17 5.17 1.42-1.41zM14.5 4l2.04 2.04L4 18.59 5.41 20 17.96 7.46 20 9.5V4h-5.5zm.33 9.41l-1.41 1.41 3.13 3.13L14.5 20H20v-5.5l-2.04 2.04-3.13-3.13z',
  close: 'M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z',
  playNow: 'M10 16.5l6-4.5-6-4.5v9zM12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8z',
};
const svg = (name) => `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${ICON[name]}"/></svg>`;
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
function fmt(ms) {
  const t = Math.max(0, Math.floor(ms / 1000)); const h = Math.floor(t / 3600); const m = Math.floor((t % 3600) / 60); const s = t % 60;
  return h > 0 ? `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}` : `${m}:${String(s).padStart(2, '0')}`;
}

// ------------------------------------------------------------------ look: theme and motion (this browser's choice)
/** Light or dark (or the device's), and less motion, from the profile dialog; applied straight away. */
function applyLook() {
  const r = document.documentElement, t = store.get('theme', '');
  if (t) r.dataset.theme = t; else delete r.dataset.theme;
  r.classList.toggle('reduce-motion', !!store.get('motion', false));
  document.querySelectorAll('meta[name=theme-color]').forEach((m) => {
    if (!m.dataset.media) m.dataset.media = m.getAttribute('media') || '';
    const dark = m.dataset.media.includes('dark');
    // A chosen theme: only its own color applies; otherwise each follows the device again.
    m.setAttribute('media', t ? (dark === (t === 'dark') ? 'all' : 'not all') : m.dataset.media);
  });
}

// ------------------------------------------------------------------ local storage
const store = {
  get(k, d) { try { const v = localStorage.getItem('slackr.' + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
  set(k, v) { try { localStorage.setItem('slackr.' + k, JSON.stringify(v)); } catch (e) { /* private mode */ } },
};

// This browser's node id: 16 random bytes, base32 (Phase 3 replaces it with a key pair, as on Android).
function newNodeId() {
  const A = 'abcdefghijklmnopqrstuvwxyz234567';
  const b = new Uint8Array(16); crypto.getRandomValues(b);
  let out = '', buf = 0, bits = 0;
  for (const x of b) { buf = (buf << 8) | x; bits += 8; while (bits >= 5) { out += A[(buf >> (bits - 5)) & 31]; bits -= 5; } buf &= 0xff; }
  if (bits > 0) out += A[(buf << (5 - bits)) & 31];
  return out;
}
// The invite's parts (m: mesh, k: party key, id and p: who this browser is) come in the address's #fragment, as the QR
// code has them, or in its ?query: an iPhone's home-screen app drops the fragment when it starts, so the page copies
// them into the query too. The fragment wins when both are there.
const parseParts = (s) => Object.fromEntries(s.replace(/^[#?]/, '').split('&').filter((p) => p.includes('=')).map((p) => p.split('=').map(decodeURIComponent)));
const invite = Object.assign(parseParts(location.search), parseParts(location.hash));
// An iPhone keeps a home-screen app's storage apart from Safari's, and opens exactly the address it was saved with.
// So the address carries who this browser is (its id and profile, nothing secret beyond the party key it already
// has): a home-screen app started from it is the same person, not a stranger with a new name.
const b64u = { enc: (s) => btoa(String.fromCharCode(...new TextEncoder().encode(s))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, ''),
  dec: (s) => new TextDecoder().decode(Uint8Array.from(atob(s.replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0))) };
if (!store.get('nodeId', null) && /^[a-z2-7]{16,40}$/.test(invite.id || '')) store.set('nodeId', invite.id);
if (!store.get('profile', null) && invite.p) {
  try {
    const p = JSON.parse(b64u.dec(invite.p));
    if (p && typeof p.name === 'string') store.set('profile', { name: p.name.slice(0, 32), emoji: String(p.emoji || '🙂'), color: String(p.color || 'SLATE') });
  } catch (e) { /* not ours */ }
}
const nodeId = store.get('nodeId', null) || (() => { const id = newNodeId(); store.set('nodeId', id); return id; })();
let profile = store.get('profile', null); // { name, emoji, color }
const COLORS = ['BLUE', 'GREEN', 'RED', 'YELLOW', 'SLATE', 'SAND'];
/** Puts this browser's id and profile into the address (see above), keeping the party's own parts. */
function carryIdentity() {
  if (!invite.k) return;
  const parts = [['m', invite.m], ['k', invite.k], ['id', nodeId], ['p', profile ? b64u.enc(JSON.stringify({ name: profile.name, emoji: profile.emoji, color: profile.color })) : null]];
  const q = parts.filter(([, v]) => v).map(([k, v]) => `${k}=${encodeURIComponent(v)}`).join('&');
  if (location.search !== '?' + q || location.hash !== '#' + q) history.replaceState(history.state, '', `${location.pathname}?${q}#${q}`);
}
// No web manifest (index.html links none): its start address couldn't hold the party key, and Add to Home Screen
// would use it instead of this page's address. Without one, the shortcut is this page, key and all.
carryIdentity();
// The key pair for private messages: made once and kept in this browser (link.js has the scheme).
const dmKP = (() => {
  let s = SlackrLink.unb64(store.get('dmSecret', '') || '');
  if (!s || s.length !== 32) { s = nacl.randomBytes(32); store.set('dmSecret', SlackrLink.b64(s)); }
  return SlackrLink.dm.keyPair(s);
})();
const myProfile = () => ({ nodeId, name: profile.name, emoji: profile.emoji, color: profile.color, isWeb: true, role: 'MEMBER',
  dmKey: SlackrLink.b64(dmKP.publicKey) });

// ------------------------------------------------------------------ clock sync (mirrors RTH's browser ClockSync)
class ClockSync {
  // Phones on Wi-Fi power saving (iPhones especially) give very uneven round trips, so: trust only the fastest
  // exchanges from the last couple of minutes, and once settled, move the estimate slowly so one odd reading
  // can't yank playback around. A big, lasting change still gets through.
  constructor() { this.reset(); }
  reset() { this.samples = []; this.offset = 0; this.bestRtt = Infinity; this.count = 0; this.farCount = 0; this.lowestEver = Infinity; this.skipped = 0; this.rtts = []; }
  get ready() { return this.count >= 5; }
  add(t0, t1, t2, t3) {
    const rtt = (t3 - t0) - (t2 - t1);
    if (rtt < 0) return;
    this.rtts.push(rtt); if (this.rtts.length > 30) this.rtts.shift();
    this.lowestEver = Math.min(this.lowestEver, rtt);
    if (this.count > 20 && rtt > Math.max(60e6, 3 * this.lowestEver)) { this.skipped++; return; }
    this.samples.push({ o: ((t1 - t0) + (t2 - t3)) / 2, r: rtt });
    if (this.samples.length > 120) this.samples.shift();
    this.count++;
    const minRtt = Math.min(...this.samples.map((x) => x.r));
    const good = this.samples.filter((x) => x.r <= minRtt * 1.5 + 2e6).map((x) => x.o).sort((a, b) => a - b);
    const target = good[Math.floor(good.length / 2)];
    this.bestRtt = minRtt;
    if (this.count <= 20) { this.offset = target; return; }
    const diff = target - this.offset;
    if (Math.abs(diff) > 100e6) { if (++this.farCount >= 5) { this.offset = target; this.farCount = 0; } return; }
    this.farCount = 0;
    this.offset += Math.max(-3e6, Math.min(3e6, diff));
  }
  get jitterMs() {
    if (this.rtts.length < 2) return 0;
    const m = this.rtts.reduce((a, b) => a + b, 0) / this.rtts.length;
    return Math.sqrt(this.rtts.reduce((a, b) => a + (b - m) ** 2, 0) / this.rtts.length) / 1e6;
  }
  toMesh(localNs) { return localNs + this.offset; }
}

// ------------------------------------------------------------------ drift correction (mirrors RTH's browser DriftController)
// Browsers (iOS especially) seek slowly and glitch briefly on every rate change, so this is calmer than the
// app's: a wider deadband, rate changes at most every 2 s, and seeks only when far out (> 1 s).
const IS_IOS = /iPad|iPhone|iPod/.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1);
const IOS_SEEK_MS = 70, IOS_SEEK_GAP_MS = 4000;
const LEARN_AFTER_MS = IS_IOS ? 3000 : 1000; // iOS playback slips ~150 ms between 1 s and 2 s after play()
const ENGAGE_MS = 40, RELEASE_MS = 10, FAST_MS = 150, SEEK_MS = 1000, MIN_RATE_GAP_MS = 2000;
class DriftController {
  constructor() { this.seekLatencyMs = Number(store.get('seekLatency', 300)); this.reset(-1e12, false); }
  reset(nowMs, settle) { this.direction = 0; this.fast = false; this.speed = 1; this.pendingLearn = false; this.lastSeekAt = settle ? nowMs : -1e12; this.lastRateAt = -1e12; }
  update(err, expected, nowMs) {
    if (nowMs - this.lastSeekAt < LEARN_AFTER_MS + 500) return null;
    if (this.pendingLearn) {
      this.pendingLearn = false;
      if (Math.abs(err) < SEEK_MS) { this.seekLatencyMs = Math.min(3000, Math.max(0, this.seekLatencyMs - 0.6 * err)); store.set('seekLatency', this.seekLatencyMs); }
    }
    const mag = Math.abs(err);
    if (mag > SEEK_MS) {
      this.lastSeekAt = nowMs; this.pendingLearn = true; this.direction = 0; this.fast = false; this.speed = 1;
      return { seek: expected + this.seekLatencyMs };
    }
    if (IS_IOS) {
      // Every rate change on iOS stalls playback ~250 ms, so iOS corrects with jumps only.
      if (mag > IOS_SEEK_MS && nowMs - this.lastSeekAt > IOS_SEEK_GAP_MS) {
        this.lastSeekAt = nowMs; this.pendingLearn = true;
        return { seek: expected + this.seekLatencyMs };
      }
      return null;
    }
    if (nowMs - this.lastRateAt < MIN_RATE_GAP_MS) return null;
    const wanted = err > 0 ? -1 : 1;
    if (this.direction === 0) { if (mag > ENGAGE_MS) { this.direction = wanted; this.fast = mag > FAST_MS; } }
    else if (mag < RELEASE_MS || wanted !== this.direction) { this.direction = 0; this.fast = false; }
    else if (this.fast && mag < 80) this.fast = false;
    else if (!this.fast && mag > FAST_MS) this.fast = true;
    const target = this.direction === 0 ? 1 : 1 + this.direction * (this.fast ? 0.05 : 0.02);
    if (target !== this.speed) { this.speed = target; this.lastRateAt = nowMs; return { speed: target }; }
    return null;
  }
}

function positionAt(s, meshNs) {
  if (!s.playing) return s.anchorPositionMs;
  const pos = s.anchorPositionMs + Math.max(0, (meshNs - s.anchorMeshNs) / 1e6) * (s.rate || 1);
  return s.durationMs > 0 ? Math.min(pos, s.durationMs) : pos;
}
const newer = (a, b) => !b || a.term > b.term || (a.term === b.term && a.epoch > b.epoch);

// ------------------------------------------------------------------ party state
const clock = new ClockSync();
const drift = new DriftController();
let ws = null, sealed = null, link = 'connecting', refusal = null, mesh = null, started = false, lastHeard = 0;
let state = null, playlist = { items: [], currentIndex: -1, loop: false, unavailable: [], version: -1 }, roster = [];
let loadedPath = null, scheduledAnchor = null, startTimer = null, errEma = null, syncErr = 0, learnAt = null, errSamples = [];
let loadStuckSince = 0, priming = false, lastPrime = 0, lastErrorRetry = 0, unsupported = null;
let readySentFor = null, readySentEpoch = -1, lastSeekLatency = null, seekStartedAt = null;
let startLatencyMs = Number(store.get('startLatency', 120));
const errHistory = []; // [performance.now(), syncErr] for the sparkline

function send(obj) { if (sealed && ws && ws.readyState === 1) sealed.send(JSON.stringify(obj)); }
// Media and thumbnails need the mesh's token, worked out from the key in the invite link.
const MEDIA_TOKEN = SlackrLink.meshKeyBytes(invite.k) ? SlackrLink.mediaToken(invite.k) : '';
const mediaPath = (hash) => `/media/${hash}?a=${MEDIA_TOKEN}`;
const thumbPath = (hash) => `/thumb/${hash}?a=${MEDIA_TOKEN}`;
function cmd(action, args = {}) { send({ t: 'cmd', action, ...args }); }
const t0 = performance.now();
let debugLog = false;
function dlog(text) { if (debugLog) send({ t: 'log', text: `${((performance.now() - t0) / 1000).toFixed(2)}s ${text}` }); }

function connect() {
  if (!MEDIA_TOKEN) {
    // Opened without the key (typed the address, or an old link): only the invite QR or link has it.
    link = 'refused'; refusal = 'Open this page from the party’s invite: scan its QR code, or ask for the link.'; render(); return;
  }
  ws = new WebSocket(`ws://${location.host}/ws`);
  sealed = null;
  let pinger = null, reporter = null, seq = 0;
  const onOpen = (l) => {
    sealed = l;
    loadedPath = null;
    fetch('/version', { cache: 'no-store' }).then((r) => r.json()).then((v) => {
      // The host was updated since this page loaded: reload to get the matching client.
      if (WEB_VERSION && v && `${v.versionName}-${v.versionCode}` !== WEB_VERSION) location.reload();
    }).catch(() => {});
    clock.reset();
    state = null;
    playlist = { ...playlist, version: -1 };
    send({ t: 'hello', protocol: PROTOCOL, profile: myProfile(), appVersion: 'web', capabilities: { isWeb: true }, meshId: invite.m || null });
    const ping = () => { send({ t: 'ping', seq: seq++, clientSendNs: nowNs() }); pinger = setTimeout(ping, seq < 20 ? 100 : 1000); };
    ping();
    reporter = setInterval(reportStats, 2000);
  };
  const onMessage = (text) => {
    lastHeard = Date.now();
    const t3 = nowNs();
    let m; try { m = JSON.parse(text); } catch (e) { return; }
    switch (m.t) {
      case 'pong': clock.add(m.clientSendNs, m.serverRecvNs, m.serverSendNs, t3); break;
      case 'welcome': link = 'connected'; refusal = null; mesh = m.mesh; reportStats(); render(); addsPoll(); break;
      case 'refuse': link = 'refused'; refusal = m.reason; render(); break;
      // This copy of the party is joining up with another copy on the same network: go to that host's page,
      // carrying the invite (and who we are) in the address, as a home-screen app would.
      case 'moved': {
        const q = (location.search || '').replace(/^\?/, '') || (location.hash || '').replace(/^#/, '');
        location.replace(`http://${m.address}:${m.httpPort}/?${q}#${q}`);
        break;
      }
      case 'chatHistory': chatMsgs = new Map(m.messages.map((x) => [x.msgId, x])); if (chatSeen < 0) chatSeen = lastSeq(); renderChat(); break;
      case 'chat': chatMsgs.set(m.msgId, m); renderChat(); break;
      case 'typing': if (m.nodeId) { typingAt[m.nodeId] = Date.now(); renderTyping(); } break;
      case 'burst': floatBurst(m.emoji); break;
      case 'state': if (newer(m, state)) {
        dlog(`state ${m.epoch} playing=${m.playing} waiting=${m.waiting}`);
        const wasIdle = isIdle(state);
        setState(m); render();
        if (wasIdle !== isIdle(m) && tab === 'games') Games.render(); // Bingeo's "nothing's playing" note
      } break;
      // A new host (after a takeover) counts versions from the start again, under a higher term.
      case 'playlist': if ((m.term || 0) > (playlist.term || 0) || ((m.term || 0) === (playlist.term || 0) && m.version > playlist.version)) { playlist = m; renderUpNext(); render(); } break;
      case 'dm': receiveDm(m); break;
      case 'mod': if (m.version >= modState.version || m.owner !== modState.owner) { modState = m; applyPerms(); renderChat(); renderPeople(); renderUpNext(); renderAdds(); Games.render(); } break;
      case 'held': link = 'held'; render(); break;
      case 'game': Games.onState(m); renderInvite(); break;
      case 'play': Play.onState(m); renderInvite(); break;
      case 'secret': Play.onSecret(m); break;
      case 'ink': Play.onInk(m); break;
      case 'roster': {
        roster = m.members;
        for (const x of roster) { const k = x.profile.dmKey && SlackrLink.unb64(x.profile.dmKey); if (k && k.length === 32) dmKeyBook[x.profile.nodeId] = k; }
        const mine = roster.find((x) => x.profile.nodeId === nodeId);
        if (mine && profile && mine.profile.name !== profile.name) { profile.name = mine.profile.name; store.set('profile', profile); }
        renderPeople(); renderChat(); render(); break;
      }
    }
  };
  // The link is sealed with the mesh key before anything else is said (link.js).
  SlackrLink.initiate(ws, invite.k, {
    onOpen, onMessage,
    onFail: (reason) => { link = 'refused'; refusal = reason; render(); },
    onPlain: (m) => { link = 'refused'; refusal = m.t === 'refuse' ? m.reason : 'The host has an older version of the app. Ask them to update.'; render(); },
  });
  ws.onclose = () => {
    sealed = null;
    clearTimeout(pinger); clearInterval(reporter);
    if (link !== 'refused') { link = 'reconnecting'; setTimeout(connect, 2000); }
    render();
  };
  ws.onerror = () => ws.close();
}

function bufferAheadMs() {
  const b = video.buffered;
  for (let i = 0; i < b.length; i++) if (b.start(i) <= video.currentTime + 0.1 && b.end(i) >= video.currentTime) return Math.round((b.end(i) - video.currentTime) * 1000);
  return 0;
}
function reportStats() {
  send({ t: 'stats', syncErrorMs: Math.round(syncErr * 10) / 10, clockRttMs: isFinite(clock.bestRtt) ? clock.bestRtt / 1e6 : -1,
    speed: video.playbackRate, buffering: isStalled(), bufferAheadMs: bufferAheadMs(), watching: started });
}

// ------------------------------------------------------------------ moderation (the host enforces it; this just shows it)
let modState = { mode: 'OPEN', owner: '', moderators: [], mutes: [], suggestions: [], slowModeSec: 0, pinned: null, version: -1 };
const meshNowNs = () => (clock.ready ? clock.toMesh(nowNs()) : 0);
const isMod = (id) => id === modState.owner || (modState.moderators || []).includes(id);
const muteOf = (id) => (modState.mutes || []).find((m) => m.nodeId === id && (m.untilMeshNs == null || m.untilMeshNs > meshNowNs()));
const canControl = () => !muteOf(nodeId) && (isMod(nodeId) || modState.mode === 'OPEN');
function muteNote(m) {
  if (m.untilMeshNs == null) return `Muted by ${m.byName} until a moderator unmutes you`;
  const left = Math.max(0, Math.round((m.untilMeshNs - meshNowNs()) / 1e9));
  return `Muted by ${m.byName} · ${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')} left`;
}
function applyPerms() {
  const mute = muteOf(nodeId);
  $('#composer').classList.toggle('hidden', !!mute);
  $('#mute-note').classList.toggle('hidden', !mute);
  if (mute) $('#mute-note').textContent = muteNote(mute);
  const slow = modState.slowModeSec > 0 && !isMod(nodeId);
  $('#slow-note').classList.toggle('hidden', !slow || !!mute);
  if (slow) $('#slow-note').textContent = slowWait() > 0 ? `Slow mode: you can send again in ${slowWait()} s` : `Slow mode: one message every ${modState.slowModeSec} s`;
  render();
}
let lastSentAt = 0;
const slowWait = () => Math.max(0, Math.ceil(modState.slowModeSec - (Date.now() - lastSentAt) / 1000));
setInterval(() => { if ((modState.mutes || []).length || modState.slowModeSec) applyPerms(); }, 1000);
function modCmd(action, extra = {}) { send({ t: 'modCmd', action, ...extra }); }

// Jump back: after a jump of more than 30 s in a video of 10+ min (a seek, or an @15:23 chip), a marker on the
// progress bar takes everyone back to where they were, for a minute. (Same rules as core/JumpBack.kt.)
const JUMP = { minVideoMs: 600000, minJumpMs: 30000, showForMs: 60000 };
let jumpMark = null, jumpTimer = null, jumpIgnoreNext = false;
function noteJump(old, s) {
  if (!s.itemId || !old || old.itemId !== s.itemId || s.durationMs < JUMP.minVideoMs) {
    if (!jumpMark || jumpMark.itemId !== s.itemId) setJumpMark(null);
    return;
  }
  if (old.epoch === s.epoch && old.term === s.term || !clock.ready) return;
  if (jumpIgnoreNext) { jumpIgnoreNext = false; setJumpMark(null); return; }
  const now = clock.toMesh(nowNs());
  const before = positionAt(old, now), after = positionAt(s, now);
  if (Math.abs(after - before) > JUMP.minJumpMs) setJumpMark({ itemId: s.itemId, positionMs: before });
}
function setJumpMark(m) {
  jumpMark = m;
  clearTimeout(jumpTimer);
  const b = $('#jump-back');
  b.classList.toggle('hidden', !m);
  if (!m) return;
  b.style.left = `calc(9px + (100% - 18px) * ${Math.min(1, Math.max(0, m.positionMs / state.durationMs))})`;
  b.setAttribute('aria-label', `Jump back to ${fmt(m.positionMs)}`);
  jumpTimer = setTimeout(() => setJumpMark(null), JUMP.showForMs);
  if (typeof showControls === 'function') showControls();
}
$('#jump-back').addEventListener('click', (e) => {
  e.stopPropagation();
  if (jumpMark) { userStart(); jumpIgnoreNext = true; cmd('SEEK', { positionMs: jumpMark.positionMs }); }
  setJumpMark(null);
});

function setState(s) {
  const old = state;
  state = s;
  noteJump(old, s);
  if (!old || old.playing !== s.playing || old.anchorMeshNs !== s.anchorMeshNs || old.anchorPositionMs !== s.anchorPositionMs || old.itemId !== s.itemId) {
    clearTimeout(startTimer); clearTimeout(resyncTimer); resync = null; scheduledAnchor = null; learnAt = null; errEma = null;
    drift.reset(performance.now(), false);
  }
}

// ------------------------------------------------------------------ playback loop (from RTH)
// iOS resync: pause, seek to where playback will be a moment from now, then press play at that moment (minus
// the learned start latency). iOS resumes unpredictably after a plain seek, but play() is steady.
let resync = null, resyncTimer = null;
function beginResync(nowMesh) {
  clearTimeout(resyncTimer);
  const at = nowMesh + 1600e6;
  resync = { at, armed: false, since: performance.now() };
  video.pause();
  setRate(1);
  video.currentTime = Math.max(0, positionAt(state, at)) / 1000;
}
function stepResync(nowMesh) {
  if (!resync || resync.armed) return;
  if (video.seeking || video.readyState < 2) {
    if (performance.now() - resync.since > 4000) { resync = null; playVideo(); drift.reset(performance.now(), true); errEma = null; }
    return;
  }
  const until = (resync.at - nowMesh) / 1e6;
  if (until - startLatencyMs < 20) { beginResync(nowMesh); return; }
  resync.armed = true;
  resyncTimer = setTimeout(() => {
    playVideo(); resync = null; drift.reset(performance.now(), true); errEma = null; learnAt = performance.now() + LEARN_AFTER_MS;
  }, until - startLatencyMs);
}
// iOS Safari often sits at readyState 2 while playing fine, so 2 (have a frame) counts as ready.
const isBuffering = () => !!(state && state.itemId) && (video.readyState < 2 || video.seeking);
let lastTime = -1, lastMoveAt = performance.now();
function isStalled() {
  const t = video.currentTime, n = performance.now();
  if (t !== lastTime) { lastTime = t; lastMoveAt = n; }
  if (!started || link !== 'connected' || !state || !state.playing || !state.itemId || video.paused) { lastMoveAt = n; return false; }
  if (clock.ready && clock.toMesh(nowNs()) < state.anchorMeshNs) { lastMoveAt = n; return false; }
  return n - lastMoveAt > 700;
}
function playVideo() {
  video.play().catch((e) => { if (e.name === 'NotAllowedError') { started = false; render(); } });
}
// [r] is drift correction's nudge (around 1); the party's speed (1.5× for a podcast) goes on top.
let nudge = 1;
function setRate(r) {
  nudge = r;
  const t = r * ((state && state.rate) || 1);
  if (Math.abs(video.playbackRate - t) > 1e-4) { video.playbackRate = t; video.defaultPlaybackRate = 1; }
}
function seekTo(ms) { if (!video.seeking) { seekStartedAt = performance.now(); video.currentTime = Math.max(0, ms) / 1000; } }
video.addEventListener('seeked', () => { if (seekStartedAt != null) { lastSeekLatency = performance.now() - seekStartedAt; seekStartedAt = null; } });

function maybeReady(s) {
  // Tell the sequencer once this item's start is buffered (and again if it starts waiting for us).
  if (!started || loadedPath !== mediaPath(s.contentHash) || video.readyState < (IS_IOS ? 2 : 3) || video.seeking) return;
  if (readySentFor === s.itemId && !(s.waiting && readySentEpoch !== s.epoch)) return;
  readySentFor = s.itemId; readySentEpoch = s.epoch;
  send({ t: 'ready', itemId: s.itemId, bufferedMs: bufferAheadMs() });
}

function tick() {
  const s = state;
  if (!s || !s.itemId) {
    if (loadedPath) { video.pause(); video.removeAttribute('src'); video.load(); loadedPath = null; }
    return;
  }
  const path = mediaPath(s.contentHash);
  if (path !== loadedPath) {
    loadedPath = path;
    unsupported = null;
    const item = playlist.items.find((i) => i.itemId === s.itemId);
    if (item && item.container && video.canPlayType(item.container) === '') unsupported = item.container;
    video.src = path;
    video.load();
    errEma = null;
    drift.reset(performance.now(), false);
  }
  if (unsupported) return;
  // iOS doesn't fetch anything until play() is called, so prime it (play, then pause once data arrives).
  if (started && video.readyState === 0 && video.paused && !priming && performance.now() - lastPrime > 1500) {
    priming = true; lastPrime = performance.now();
    video.play().then(() => { if (!(state && state.playing && clock.toMesh(nowNs()) >= state.anchorMeshNs)) video.pause(); })
      .catch(() => {}).finally(() => { priming = false; });
  }
  if (started && video.readyState === 0 && !video.error) {
    if (!loadStuckSince) loadStuckSince = performance.now();
    else if (performance.now() - loadStuckSince > 15000) { loadStuckSince = 0; video.load(); }
  } else loadStuckSince = 0;
  if (video.error) {
    if (performance.now() - lastErrorRetry > 3000) { lastErrorRetry = performance.now(); loadedPath = null; }
    return;
  }
  maybeReady(s);
  if (!started || !clock.ready || link !== 'connected') { if (!video.paused) video.pause(); return; }
  const now = clock.toMesh(nowNs());
  const nowMs = performance.now();
  const expected = positionAt(s, now) + soundOffset(); // this device's own speaker delay, set by ear
  setRate(nudge); // picks up a new party speed
  const cur = video.currentTime * 1000;

  if (!s.playing) {
    clearTimeout(startTimer);
    if (!video.paused) video.pause();
    setRate(1);
    if (Math.abs(cur - expected) > 40) seekTo(expected);
    syncErr = 0;
    return;
  }
  const until = (s.anchorMeshNs - now) / 1e6;
  if (until > 0) {
    // Pre-roll: park at the anchor and schedule an exact start.
    if (scheduledAnchor !== s.anchorMeshNs) {
      if (!video.paused) video.pause();
      setRate(1);
      if (Math.abs(cur - s.anchorPositionMs) > 40) seekTo(s.anchorPositionMs);
      if (video.readyState >= 2 && !video.seeking && until < 300 + startLatencyMs) {
        scheduledAnchor = s.anchorMeshNs;
        startTimer = setTimeout(() => {
          playVideo(); drift.reset(performance.now(), true); errEma = null; learnAt = performance.now() + LEARN_AFTER_MS;
        }, Math.max(0, until - startLatencyMs));
      }
    }
    return;
  }
  if (resync) { stepResync(now); return; }
  if (video.paused) {
    // Joined late, or wasn't ready in time: start now and let drift correction catch up.
    scheduledAnchor = s.anchorMeshNs;
    playVideo();
    drift.reset(nowMs, false);
    errEma = null;
  }
  isStalled();
  if (isBuffering()) return;

  const err = cur - expected;
  if (errEma == null) errSamples = [];
  errSamples.push(err);
  if (errSamples.length > 15) errSamples.shift();
  const sorted = [...errSamples].sort((a, b) => a - b);
  errEma = sorted[Math.floor(sorted.length / 2)];
  syncErr = errEma;
  if (errSamples.length < 5) return;
  if (learnAt != null && nowMs >= learnAt) {
    learnAt = null;
    if (Math.abs(errEma) < 400) {
      startLatencyMs = Math.min(1500, Math.max(0, startLatencyMs - 0.6 * errEma));
      store.set('startLatency', startLatencyMs);
    }
  }
  const a = drift.update(errEma, expected, nowMs);
  if (a && a.speed) { dlog(`rate ${a.speed} err=${errEma.toFixed(0)}`); setRate(a.speed); }
  if (a && a.seek != null) {
    if (IS_IOS && Math.abs(errEma) < 3000) beginResync(now);
    else { setRate(1); seekTo(a.seek); }
    errEma = null;
  }
}
setInterval(tick, 50);
setInterval(() => {
  const n = performance.now();
  errHistory.push([n, state && state.playing && started ? syncErr : null]);
  while (errHistory.length && n - errHistory[0][0] > 10000) errHistory.shift();
  if (!$('#stats').classList.contains('hidden')) renderStats();
  renderTime();
}, 200);

// Keep the screen on while watching (Safari 16.4+).
function keepAwake() { updateWake(); } // see "keep the screen on" below
document.addEventListener('visibilitychange', () => {
  if (document.visibilityState !== 'visible') return;
  if (started) keepAwake();
  // Back from the background (an iPhone freezes web apps there): a link that went quiet is gone, even if it doesn't
  // know it yet. Start again now rather than waiting for it to notice.
  if (link === 'refused' || !invite.k) return;
  if (ws && link === 'connected' && Date.now() - lastHeard > 4000) {
    const old = ws, closed = old.onclose;
    old.onclose = null; old.onerror = null;
    try { old.close(); } catch (e) { /* already closed */ }
    if (closed) closed(); // its own clean-up, then a fresh connection
  }
});

// ------------------------------------------------------------------ rendering
const itemById = (id) => playlist.items.find((i) => i.itemId === id);

// ------------------------------------------------------------------ music and podcasts
const isAudio = (it) => !!it && ((it.container || '').startsWith('audio/') || (!it.videoCodec && !it.width && !!it.audioCodec));
const audioNow = () => !!(state && state.itemId && isAudio(itemById(state.itemId)));
/** One of the four brand colors, picked by the file, for music with no cover art (as on Android). */
function artColor(it) {
  let h = 0; for (const c of it.contentHash) h = (Math.imul(31, h) + c.charCodeAt(0)) | 0;
  return ['#36c5f0', '#2eb67d', '#e01e5a', '#ecb22e'][(h & 0x7fffffff) % 4];
}
const RATES = [0.75, 1, 1.25, 1.5, 1.75, 2];
let audioKey = null;
/** Cover art, title and artist on the stage, with skip back 15 s, ahead 30 s and everyone's speed. */
function renderAudio(item, s) {
  const box = $('#audio-stage');
  const on = !!(item && isAudio(item));
  box.classList.toggle('hidden', !on);
  $('#stage').classList.toggle('audio', on);
  if (!on) { audioKey = null; return; }
  const rate = (s && s.rate) || 1, playing = !!(s && s.playing), can = canControl();
  const key = [item.itemId, rate, playing, can].join('|');
  if (key === audioKey) return;
  audioKey = key;
  const art = `url('${thumbPath(esc(item.contentHash))}')`;
  const sub = [item.artist, item.album !== item.artist ? item.album : ''].filter(Boolean).map(esc).join(' · ');
  const opts = RATES.concat(RATES.includes(rate) ? [] : [rate]).map((r) => `<option value="${r}" ${r === rate ? 'selected' : ''}>${r}×</option>`).join('');
  box.innerHTML = `<div class="as-bg" style="background-image:${art}, linear-gradient(${artColor(item)}, #000)"></div>
    <div class="as-row">
      <div class="as-cover" style="--tint:${artColor(item)}">${svg('music')}<span class="art" style="background-image:${art}"></span></div>
      <div class="as-text">
        <div class="as-title"><span>${esc(item.title)}</span>${playing ? '<span class="as-bars"><i></i><i></i><i></i></span>' : ''}</div>
        ${sub ? `<div class="as-sub">${sub}</div>` : ''}
        <div class="as-btns">
          <button class="as-skip" data-skip="-15" aria-label="Back 15 seconds" ${can ? '' : 'disabled'}>${svg('skipBack')}<b>15</b></button>
          <select id="as-rate" aria-label="Speed for everyone" title="Speed for everyone" ${can ? '' : 'disabled'}>${opts}</select>
          <button class="as-skip" data-skip="30" aria-label="Ahead 30 seconds" ${can ? '' : 'disabled'}>${svg('skipAhead')}<b>30</b></button>
        </div>
      </div>
    </div>`;
}
function skipBy(ms) {
  if (!state || !state.itemId || !clock.ready) return;
  const pos = positionAt(state, clock.toMesh(nowNs()));
  cmd('SEEK', { positionMs: Math.round(Math.max(0, Math.min(pos + ms, Math.max(0, state.durationMs - 1000)))) });
}
$('#audio-stage').addEventListener('click', (e) => {
  const b = e.target.closest('[data-skip]');
  if (b) { e.stopPropagation(); skipBy(Number(b.dataset.skip) * 1000); }
});
$('#audio-stage').addEventListener('change', (e) => {
  if (e.target.id === 'as-rate') cmd('SET_RATE', { rate: Number(e.target.value) });
});

// Nothing on (a games night, or between videos): the stage folds into a slim bar and chat or the game gets the room.
// As PlaybackState.idle and .finished in core: nothing cued, or Up next played to its end (paused on its last frame).
const isFinished = (s) => !!s.itemId && !s.playing && !s.waiting && s.durationMs > 0 && s.anchorPositionMs >= s.durationMs;
const isIdle = (s) => !s || (!s.itemId && !s.waiting) || isFinished(s);
let idleKey = null;
function renderIdle(idle, finished) {
  document.body.classList.toggle('idle', idle);
  const bar = $('#idle-bar');
  bar.classList.toggle('hidden', !idle);
  if (!idle) { idleKey = null; return; }
  const n = playlist.items.filter((i) => !playlist.unavailable.includes(i.itemId)).length, can = canControl();
  const key = `${n}|${can}|${finished}`;
  if (key === idleKey) return;
  idleKey = key;
  const sub = finished ? `Chat and games carry on. ${playlist.items.length} in the list` : n && can ? `${playlist.items.length} in Up next` : n ? 'Waiting for a moderator to play something'
    : adds.ok ? 'Chat and games still work. Add a video or music in Up next.' : 'Chat and games still work. Videos come from the Android app.';
  bar.innerHTML = `<div class="idle-text"><b>${finished ? "That's the end of Up next" : 'Nothing playing'}</b><span>${esc(sub)}</span></div>
    ${n && can ? `<button id="idle-play" class="primary small">${svg('play')}${finished ? 'Start over' : 'Play'}</button>` : ''}`;
}
$('#idle-bar').addEventListener('click', (e) => {
  if (!e.target.closest('#idle-play')) return;
  userStart();
  // Start over from the top after the end; otherwise play what's queued.
  const first = playlist.items.find((i) => !playlist.unavailable.includes(i.itemId));
  if (state && isFinished(state) && first) cmd('PLAY_NOW', { itemId: first.itemId }); else cmd('PLAY');
});

// The lock screen, the notification shade and headphones: what's playing, and the party's buttons.
let msKey = null;
function mediaSessionUpdate(item, s) {
  if (!('mediaSession' in navigator)) return;
  const key = item ? item.itemId : '';
  if (key !== msKey) {
    msKey = key;
    try {
      navigator.mediaSession.metadata = item ? new MediaMetadata({
        title: item.title, artist: item.artist || (mesh ? mesh.name : ''), album: item.album || '',
        artwork: [{ src: new URL(thumbPath(item.contentHash), location.href).href, type: 'image/jpeg' }],
      }) : null;
    } catch (e) { /* older browsers */ }
  }
  navigator.mediaSession.playbackState = !item ? 'none' : s && (s.playing || s.waiting) ? 'playing' : 'paused';
}
if ('mediaSession' in navigator) {
  const on = (action, f) => { try { navigator.mediaSession.setActionHandler(action, f); } catch (e) { /* not supported here */ } };
  const ok = () => started && canControl();
  on('play', () => { if (ok()) cmd('PLAY'); });
  on('pause', () => { if (ok()) cmd('PAUSE'); });
  on('nexttrack', () => { if (ok()) cmd('NEXT'); });
  on('previoustrack', () => { if (ok()) cmd('PREVIOUS'); });
  on('seekbackward', (d) => { if (ok()) skipBy(-1000 * ((d && d.seekOffset) || 15)); });
  on('seekforward', (d) => { if (ok()) skipBy(1000 * ((d && d.seekOffset) || 30)); });
  on('seekto', (d) => { if (ok() && d && d.seekTime != null) cmd('SEEK', { positionMs: Math.round(d.seekTime * 1000) }); });
}
const memberName = (id) => { const m = roster.find((x) => x.profile.nodeId === id); return m ? m.profile.name : null; };
function avatar(p, cls = '') { return `<span class="avatar av-${esc(p.color || 'BLUE')} ${cls}">${esc(p.emoji || '🙂')}</span>`; }

function render() {
  $('#party-name').textContent = mesh ? mesh.name : 'Slackr';
  if (mesh) document.title = `${mesh.name} · Slackr`;
  const st = $('#link-status');
  const people = roster.length;
  st.className = link === 'connected' ? 'live' : link === 'refused' ? 'bad' : 'muted';
  st.textContent = link === 'connected' ? `Live · ${people} ${people === 1 ? 'person' : 'people'}` :
    link === 'refused' ? "Couldn't join" : link === 'knock' ? (knocking.code ? 'Waiting to be let in…' : 'Not in the party yet') : link === 'reconnecting' ? 'Reconnecting…' : link === 'held' ? 'Waiting to be let in…' : 'Connecting…';
  if (profile) $('#me-btn').innerHTML = avatar(profile);

  const s = state;
  const msg = $('#stage-msg');
  const item = s && s.itemId ? itemById(s.itemId) : null;
  document.body.classList.toggle('outside', link === 'knock'); // not in yet: just the asking, full page
  if (link === 'refused') msg.innerHTML = esc(refusal || "The host didn't let this browser join.");
  else if (link === 'knock') msg.innerHTML = knockHtml();
  else if (link !== 'connected') msg.innerHTML = `<div><div class="spinner"></div>${link === 'reconnecting' ? 'Lost the host. Trying again…' : link === 'held' ? 'Waiting for the host to let you in…' : 'Joining…'}</div>`;
  else if (!s || !s.itemId) msg.innerHTML = playlist.items.length ? 'Nothing playing. Pick something from Up next.' : 'Nothing playing yet.<br>Add videos or music from the app on an Android phone.';
  else if (unsupported) msg.innerHTML = `This browser can't play this ${item && isAudio(item) ? 'file' : 'video'} (${esc(unsupported)}).<br>Ask whoever added it to convert it for everyone.`;
  else if (s.waiting) msg.innerHTML = '<div><div class="spinner"></div>Getting everyone ready…</div>';
  else msg.innerHTML = '';
  $('#start-btn').classList.toggle('hidden', started || link !== 'connected' || !s || !s.itemId);
  renderAudio(link === 'connected' && !unsupported ? item : null, s);
  renderIdle(link === 'connected' && isIdle(s), !!s && isFinished(s));
  $('#start-btn').textContent = item && isAudio(item) ? 'Tap to listen' : 'Tap to watch';
  mediaSessionUpdate(link === 'connected' ? item : null, s);

  const playing = !!(s && (s.playing || s.waiting));
  const pb = $('#play-btn');
  pb.innerHTML = svg(playing ? 'pause' : 'play');
  pb.classList.toggle('playing', playing);
  pb.setAttribute('aria-label', playing ? 'Pause' : 'Play');
  const c = canControl(); // moderated mode or muted: watch only
  pb.disabled = !c || link !== 'connected' || playlist.items.length === 0;
  $('#prev-btn').disabled = !c || !item;
  $('#next-btn').disabled = !c || !item || playlist.currentIndex >= playlist.items.length - 1 && !playlist.loop;
  $('#seek').disabled = !c || !item;
  $('#dur').textContent = fmt(s ? s.durationMs : 0);
  if (!playing) showControls(true);
  // Started (by anyone): show them a moment, then let them fade, as when you press play yourself.
  else if (!wasPlaying) showControls();
  wasPlaying = playing;
  renderTime();
}

let dragging = false;
function renderTime() {
  const s = state;
  if (!s || !s.itemId || dragging) return;
  const pos = clock.ready ? positionAt(s, clock.toMesh(nowNs())) : s.anchorPositionMs;
  $('#pos').textContent = fmt(pos);
  if (s.durationMs > 0) $('#seek').value = String(Math.round(1000 * pos / s.durationMs));
}

// As countWords in core: "3 videos", "12 tracks" or both.
function countWords(total, sounds) {
  const n = (k, w) => `${k} ${w}${k === 1 ? '' : 's'}`, v = total - sounds;
  return !sounds ? n(v, 'video') : !v ? n(sounds, 'track') : `${n(v, 'video')}, ${n(sounds, 'track')}`;
}
let rowGesture = null; // a drag or swipe in progress: re-rendering waits until it ends
let nextView = 0; // a view filter, here only: 0 all, 1 videos, 2 music (offered when the list has both)
function renderUpNext() {
  if (rowGesture) { rowGesture.stale = true; return; }
  const el = $('#tab-next');
  const items = playlist.items;
  const head = `<div class="list-head"><span class="title">${items.length ? countWords(items.length, items.filter(isAudio).length) : ''}</span>
    <button class="pill icon-pill ${playlist.loop ? 'on' : ''}" data-act="loop" aria-pressed="${playlist.loop}" aria-label="Loop Up next" title="Loop Up next">${svg('repeat')}</button>
    <button class="pill icon-pill" data-act="shuffle" aria-label="Shuffle the rest" title="Shuffle the rest">${svg('shuffle')}</button></div>`;
  if (!items.length) {
    el.innerHTML = `<div class="empty">Nothing queued yet.<br>${adds.ok ? 'Add a video or some music from this device, or a link.' : 'Anyone with the app on an Android phone can add videos.'}</div>`;
    el.prepend(addsEl); return;
  }
  const marks = (playlist.bookmarks || []).slice().reverse().map((b) => {
    const it = items.find((x) => x.itemId === b.itemId); if (!it) return '';
    return `<button class="bmark" data-act="bmark" data-item="${esc(b.itemId)}" data-pos="${b.positionMs}">${svg('bookmark')}<span>${esc(b.label || it.title)} · ${fmt(b.positionMs)}</span></button>`;
  }).join('');
  const sugg = isMod(nodeId) ? (modState.suggestions || []).map((sg) => `<div class="sugg"><div class="t"><b>${esc(sg.item.title)}</b><span>From ${esc(sg.byName)}</span></div>
    <button class="text-btn no" data-act="reject" data-item="${esc(sg.item.itemId)}">No</button><button class="text-btn" data-act="approve" data-item="${esc(sg.item.itemId)}">Add</button></div>`).join('') : '';
  const hint = canControl() ? 'Tap to play · swipe right to play next, left to remove · drag ≡ to reorder'
    : muteOf(nodeId) ? esc(muteNote(muteOf(nodeId))) : 'Moderated party: moderators run the playlist.';
  const sounds = items.filter(isAudio).length, mixed = sounds > 0 && sounds < items.length, view = mixed ? nextView : 0;
  const chips = mixed ? `<div class="view-chips">${[`All ${items.length}`, `Videos ${items.length - sounds}`, `Music ${sounds}`]
    .map((l, i) => `<button class="pill ${i === view ? 'on' : ''}" data-act="view" data-v="${i}" aria-pressed="${i === view}">${l}</button>`).join('')}</div>` : '';
  el.classList.toggle('filtered', view !== 0);
  el.innerHTML = (sugg ? `<div class="section-label">Suggestions</div>${sugg}` : '') + (marks ? `<div class="section-label">Bookmarks</div><div class="bmarks">${marks}</div>` : '') + head + chips + `<div class="hint-line">${hint}</div>` + items.map((it, i) => {
    if ((view === 1 && isAudio(it)) || (view === 2 && !isAudio(it))) return '';
    const cur = i === playlist.currentIndex;
    const gone = playlist.unavailable.includes(it.itemId);
    const by = it.contributor.nodeId === nodeId ? 'you' : (memberName(it.contributor.nodeId) || it.contributor.name);
    const meta = (it.artist && !gone ? `${esc(it.artist)} · ` : '') +
      (cur ? '<span class="now">Now playing</span>' : gone ? 'Unavailable: whoever added it left' : `Added by ${esc(by)}`);
    return `<div class="row-wrap" data-id="${esc(it.itemId)}">
      <div class="swipe-bg next">${svg('next')}Play next</div><div class="swipe-bg del">Remove${svg('del')}</div>
      <div class="item ${cur ? 'current' : ''} ${gone ? 'unavailable' : ''}">
        <div class="handle" aria-label="Drag to reorder">${svg('drag')}</div>
        ${isAudio(it)
          ? `<div class="thumb audio" style="--tint:${artColor(it)}">${svg('music')}<span class="art" style="background-image:url('${thumbPath(esc(it.contentHash))}')"></span><span class="dur">${fmt(it.durationMs)}</span></div>`
          : `<div class="thumb" style="background-image:url('${thumbPath(esc(it.contentHash))}')"><span class="dur">${fmt(it.durationMs)}</span></div>`}
        <div class="item-text"><div class="item-title">${esc(it.title)}</div><div class="item-meta">${meta}</div></div>
      </div></div>`;
  }).join('');
  el.prepend(addsEl);
}

// ------------------------------------------------------------------ adding from the browser
// Browsers can't serve files, so the phone this page came from (the host, or the phone you joined through) keeps
// what you upload, or downloads a link for you, and adds it as yours. Its own element, so typing survives re-renders.
const adds = { ok: false, links: false, jobs: [], uploads: [], hidden: new Set(), linkOpen: false, timer: null };
const addsEl = document.createElement('div');
addsEl.id = 'adds';
const addsQ = () => `a=${MEDIA_TOKEN}&by=${encodeURIComponent(nodeId)}`;
const filePick = Object.assign(document.createElement('input'), { type: 'file', accept: 'video/*,audio/*', multiple: true, hidden: true });
document.body.append(filePick);

async function addsPoll() {
  clearTimeout(adds.timer);
  if (!nodeId || !MEDIA_TOKEN) return;
  try {
    const r = await fetch(`/adds?${addsQ()}`, { cache: 'no-store' });
    if (r.ok) { const j = await r.json(); adds.ok = true; adds.links = j.links; adds.jobs = j.jobs || []; } else adds.ok = false;
  } catch (e) { /* offline for a moment */ }
  renderAdds();
  const busy = adds.uploads.some((u) => u.state === 'running') || adds.jobs.some((j) => j.state === 'running');
  adds.timer = setTimeout(addsPoll, busy ? 1500 : 15000);
}

/** What a finished add means here: in moderated mode it's a suggestion, unless moderators let them straight in. */
function addedWord() {
  return modState.mode === 'MODERATED' && !isMod(nodeId) && !modState.autoApprove ? 'Sent to the moderators' : 'Added to Up next';
}

function jobLine(j) {
  const pct = j.percent >= 0 ? ` · ${Math.round(j.percent)}%` : '';
  if (j.state === 'failed') return `Couldn't add ${j.title}: ${j.error || 'something went wrong'}`;
  if (j.state === 'done') return j.kind === 'download' || j.kind === 'ask' ? `Downloaded: ${j.title}` : `${addedWord()}: ${j.title}`;
  if (j.kind === 'upload') return `Sending ${j.title}${pct}`;
  if (j.kind === 'ask') return `Asked the party in chat: ${j.title}`;
  if (j.kind === 'download') return j.percent >= 0 ? `Downloading ${j.title}${pct}` : `Getting ready to download ${j.title}…`;
  if (j.kind === 'convert') return `Converting ${j.title} so it plays everywhere${pct}`;
  return `Adding ${j.title}…`;
}

addsEl.innerHTML = `<div class="add-btns">
    <button class="pill add-btn" data-act="add-file">${svg('upload')}<span>Add from this device</span></button>
    <button class="pill add-btn hidden" data-act="add-link">${svg('download')}<span>Download a link</span></button>
  </div>
  <form class="add-link hidden" autocomplete="off">
    <input id="add-url" type="url" inputmode="url" placeholder="https://… (YouTube, Reddit, Vimeo…)" aria-label="Link">
    <div class="field-row"><select id="add-q" aria-label="Quality">
      <option value="LOW">360p (smallest)</option>
      <option value="SD">480p</option>
      <option value="HD" selected>720p (plays well everywhere)</option>
      <option value="BEST">Up to 1080p</option>
      <option value="SOUND">Sound only</option></select>
    <button class="primary small" type="submit">Download</button></div>
    <div class="hint-line">The phone you joined through downloads it and adds it for you. Only download what you have the right to.</div>
  </form>
  <div class="add-jobs"></div>`;

function renderAdds() {
  const show = adds.ok && !muteOf(nodeId);
  addsEl.classList.toggle('hidden', !show);
  if (!show) return;
  const linkBtn = addsEl.querySelector('[data-act="add-link"]');
  linkBtn.classList.toggle('hidden', !adds.links);
  linkBtn.classList.toggle('on', adds.linkOpen);
  addsEl.querySelector('.add-link').classList.toggle('hidden', !(adds.links && adds.linkOpen));
  const all = adds.uploads.concat(adds.jobs).filter((j) => !adds.hidden.has(j.id));
  addsEl.querySelector('.add-jobs').innerHTML = all.map((j) => `<div class="add-job ${j.state}">
      ${j.state === 'running' ? `<div class="bar"><i style="width:${j.percent >= 0 ? j.percent : 0}%" class="${j.percent >= 0 ? '' : 'indef'}"></i></div>` : ''}
      <span class="t">${esc(jobLine(j))}</span>
      <button class="icon-btn" data-act="${j.state === 'running' ? 'add-cancel' : 'add-hide'}" data-id="${esc(j.id)}" aria-label="${j.state === 'running' ? 'Cancel' : 'Dismiss'}">${svg('close')}</button></div>`).join('');
}

function uploadFile(f) {
  const u = { id: `up-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`, title: f.name.replace(/\.[^.]+$/, ''), kind: 'upload', percent: 0, state: 'running' };
  adds.uploads.push(u);
  const x = new XMLHttpRequest();
  u.xhr = x;
  x.open('POST', `/add-file?${addsQ()}&name=${encodeURIComponent(f.name)}&type=${encodeURIComponent(f.type || '')}`);
  x.upload.onprogress = (e) => { if (e.lengthComputable) { u.percent = 100 * e.loaded / e.total; renderAdds(); } };
  x.onload = () => {
    if (x.status === 200) adds.uploads.splice(adds.uploads.indexOf(u), 1); // the phone lists it from here on
    else { u.state = 'failed'; u.error = x.status === 413 ? 'too big' : (x.statusText || `error ${x.status}`); }
    addsPoll();
  };
  x.onerror = () => { u.state = 'failed'; u.error = 'the connection dropped'; renderAdds(); };
  x.onabort = () => { adds.uploads.splice(adds.uploads.indexOf(u), 1); renderAdds(); };
  x.send(f);
  renderAdds();
}

filePick.addEventListener('change', () => { [...filePick.files].forEach(uploadFile); filePick.value = ''; });
addsEl.addEventListener('click', (e) => {
  const b = e.target.closest('button'); if (!b || !b.dataset.act) return;
  e.stopPropagation();
  if (b.dataset.act === 'add-file') filePick.click();
  else if (b.dataset.act === 'add-link') { adds.linkOpen = !adds.linkOpen; renderAdds(); if (adds.linkOpen) $('#add-url').focus(); }
  else if (b.dataset.act === 'add-hide') { adds.hidden.add(b.dataset.id); renderAdds(); }
  else if (b.dataset.act === 'add-cancel') {
    const u = adds.uploads.find((x) => x.id === b.dataset.id);
    if (u) u.xhr.abort(); else fetch(`/add-cancel?${addsQ()}&id=${encodeURIComponent(b.dataset.id)}`).then(addsPoll);
  }
});
addsEl.addEventListener('submit', async (e) => {
  e.preventDefault();
  const url = $('#add-url').value.trim(), q = $('#add-q').value;
  if (!/^https?:\/\//i.test(url)) { $('#add-url').focus(); return; }
  try {
    const r = await fetch(`/add-link?${addsQ()}`, { method: 'POST', body: JSON.stringify({ url, quality: q }) });
    if (!r.ok) throw new Error(r.statusText || `error ${r.status}`);
    $('#add-url').value = ''; adds.linkOpen = false;
  } catch (err) {
    adds.uploads.push({ id: `err-${Date.now()}`, title: url, kind: 'download', state: 'failed', error: err.message });
  }
  addsPoll();
});
$('#tab-next').addEventListener('click', (e) => {
  const b = e.target.closest('button'); if (!b) return;
  if (b.dataset.act === 'approve' || b.dataset.act === 'reject') return modCmd(b.dataset.act.toUpperCase(), { itemId: b.dataset.item });
  if (b.dataset.act === 'view') { nextView = +b.dataset.v; return renderUpNext(); }
  if (!canControl()) return;
  if (b.dataset.act === 'loop') return cmd('SET_LOOP', { loop: !playlist.loop });
  if (b.dataset.act === 'shuffle') return cmd('SHUFFLE_REST');
  if (b.dataset.act === 'bmark') {
    userStart();
    const pos = Number(b.dataset.pos);
    return state && state.itemId === b.dataset.item ? cmd('SEEK', { positionMs: pos }) : cmd('PLAY_NOW', { itemId: b.dataset.item, positionMs: pos });
  }
});

// Rows: tap = play now, swipe right = play next, swipe left = remove, drag the handle = reorder.
function playNextIndex(i) { return i > playlist.currentIndex ? playlist.currentIndex + 1 : playlist.currentIndex; }
$('#tab-next').addEventListener('pointerdown', (e) => {
  const wrap = e.target.closest('.row-wrap'); if (!wrap || e.button > 0 || !canControl()) return;
  const row = wrap.querySelector('.item');
  const id = wrap.dataset.id;
  const g = { id, wrap, row, x0: e.clientX, y0: e.clientY, mode: e.target.closest('.handle') && !$('#tab-next').classList.contains('filtered') ? 'drag' : 'maybe', dx: 0, dy: 0, stale: false };
  rowGesture = g;
  if (g.mode === 'drag') {
    e.preventDefault();
    wrap.setPointerCapture(e.pointerId);
    wrap.classList.add('dragging');
    g.scroller = $('#tab-next');
    g.scroll0 = g.scroller.scrollTop;
  }
});
$('#tab-next').addEventListener('pointermove', (e) => {
  const g = rowGesture; if (!g) return;
  const dx = e.clientX - g.x0, dy = e.clientY - g.y0;
  if (g.mode === 'maybe') {
    if (Math.abs(dx) > 12 && Math.abs(dx) > Math.abs(dy) * 1.5) {
      const i = playlist.items.findIndex((x) => x.itemId === g.id);
      g.canNext = i !== playlist.currentIndex && i !== playlist.currentIndex + 1 && !playlist.unavailable.includes(g.id);
      g.mode = 'swipe'; g.wrap.setPointerCapture(e.pointerId);
    } else if (Math.abs(dy) > 12) { rowGesture = null; if (g.stale) renderUpNext(); return; } // a scroll
    else return;
  }
  if (g.mode === 'swipe') {
    g.dx = dx > 0 && !g.canNext ? Math.min(dx, 24) : dx;
    g.row.style.transform = `translateX(${g.dx}px)`;
    g.wrap.classList.toggle('show-next', g.dx > 0); g.wrap.classList.toggle('show-del', g.dx < 0);
  } else if (g.mode === 'drag') {
    // Auto-scroll near the list's edges, then move the row and swap it past its neighbours.
    const box = g.scroller.getBoundingClientRect();
    if (e.clientY < box.top + 40) g.scroller.scrollTop -= 12; else if (e.clientY > box.bottom - 40) g.scroller.scrollTop += 12;
    g.dy = dy + (g.scroller.scrollTop - g.scroll0);
    let moved = true;
    while (moved) {
      moved = false;
      const h = g.wrap.offsetHeight + 6;
      const next = g.wrap.nextElementSibling, prev = g.wrap.previousElementSibling;
      if (g.dy > h / 2 && next && next.classList.contains('row-wrap')) { next.after(g.wrap); g.dy -= h; g.y0 += h; moved = true; }
      else if (g.dy < -h / 2 && prev && prev.classList.contains('row-wrap')) { prev.before(g.wrap); g.dy += h; g.y0 -= h; moved = true; }
    }
    g.wrap.style.transform = `translateY(${g.dy}px)`;
  }
});
function endRowGesture(e, cancelled) {
  const g = rowGesture; if (!g) return;
  rowGesture = null;
  const i = playlist.items.findIndex((x) => x.itemId === g.id);
  if (g.mode === 'maybe' && !cancelled) {
    if (i !== playlist.currentIndex && !playlist.unavailable.includes(g.id)) { cmd('PLAY_NOW', { itemId: g.id }); userStart(); }
  } else if (g.mode === 'swipe') {
    const w = g.wrap.offsetWidth;
    if (!cancelled && g.dx < -Math.min(120, w * 0.3)) { g.row.style.transform = `translateX(-${w}px)`; cmd('REMOVE', { itemId: g.id }); return; }
    if (!cancelled && g.dx > Math.min(120, w * 0.3) && g.canNext) cmd('MOVE', { itemId: g.id, toIndex: playNextIndex(i) });
    g.row.style.transition = 'transform .2s'; g.row.style.transform = '';
    setTimeout(() => { g.row.style.transition = ''; g.wrap.classList.remove('show-next', 'show-del'); }, 200);
  } else if (g.mode === 'drag') {
    g.wrap.classList.remove('dragging'); g.wrap.style.transform = '';
    const to = [...document.querySelectorAll('#tab-next .row-wrap')].indexOf(g.wrap);
    if (!cancelled && to >= 0 && to !== i) cmd('MOVE', { itemId: g.id, toIndex: to });
  }
  if (g.stale) renderUpNext();
}
$('#tab-next').addEventListener('pointerup', (e) => endRowGesture(e, false));
$('#tab-next').addEventListener('pointercancel', (e) => endRowGesture(e, true));

function renderPeople() {
  $('#tab-people').innerHTML = roster.map((m) => {
    const p = m.profile;
    const tags = [m.isHost ? 'host' : null, p.role === 'MODERATOR' ? 'moderator' : null, p.nodeId === nodeId ? 'you' : null, p.isWeb ? 'browser' : null,
      m.hops > 1 ? `${m.hops} hops away` : null,
      muteOf(p.nodeId) ? 'muted' : null].filter(Boolean).join(' · ');
    const st = m.stats;
    let sync = '';
    if (m.isHost) sync = '<span class="sync good">timekeeper</span>';
    else if (st && st.watching === false) sync = '<span class="sync">not watching</span>';
    else if (st && st.buffering) sync = '<span class="sync warn">loading</span>';
    else if (st) {
      const e = Math.round(st.syncErrorMs);
      sync = Math.abs(e) <= 20 ? `<span class="sync good">in sync</span>` : `<span class="sync warn">${e > 0 ? '+' : ''}${e} ms</span>`;
    }
    const n = unreadDm(p.nodeId);
    const dmBtn = p.nodeId !== nodeId && p.dmKey
      ? `<button class="dm-btn" data-dm="${esc(p.nodeId)}" aria-label="Message ${esc(p.name)} privately">${svg('chat')}${n ? `<span class="badge">${n}</span>` : ''}</button>` : '';
    const modBtn = isMod(nodeId) && modState.mode === 'MODERATED' && p.nodeId !== nodeId && !m.isHost && !isMod(p.nodeId)
      ? `<button class="mod-btn icon-btn" data-modfor="${esc(p.nodeId)}" aria-label="Moderate ${esc(p.name)}">⋮</button>` : '';
    return `<div class="person">${avatar(p)}<div class="name">${esc(p.name)} <span class="tags">${tags ? '· ' + esc(tags) : ''}</span></div>${sync}${dmBtn}${modBtn}</div>`;
  }).join('');
  const total = unreadDm();
  const b = $('#dm-unread'); b.textContent = String(total); b.classList.toggle('hidden', total === 0);
  // The strip at the top of the chat: overlapping faces, how many are here, and the way into People.
  $('#ps-faces').innerHTML = roster.slice(0, 6).map((m) => avatar(m.profile, 'ps-face')).join('');
  $('#ps-count').textContent = `${roster.length} here`;
  renderUnread();
}

// ------------------------------------------------------------------ stats for nerds
function renderStats() {
  const s = state;
  const item = s && s.itemId ? itemById(s.itemId) : null;
  const q = video.getVideoPlaybackQuality ? video.getVideoPlaybackQuality() : null;
  const cls = (v) => Math.abs(v) <= 20 ? 'good' : Math.abs(v) <= 80 ? 'warn' : 'bad';
  const host = roster.find((m) => m.isHost);
  const src = item ? (item.sources.map(memberName).find(Boolean) || item.contributor.name) : null;
  const mine = roster.find((m) => m.profile.nodeId === nodeId);
  const bridge = mine && mine.via ? memberName(mine.via) : null;
  const path = ['you', bridge, host && host.profile.name].filter(Boolean);
  const route = host ? (src && src !== host.profile.name ? `${path.join(' → ')} → ${src} (source)` : `${path.join(' → ')} (source)`) : '—';
  const bitrate = item && item.durationMs > 0 ? `${(item.sizeBytes * 8 / item.durationMs / 1000).toFixed(1)} Mbps` : '—';
  $('#stats').innerHTML = `
    <b>Clock</b> offset ${Math.abs(clock.offset) > 1e10 ? `${(clock.offset / 1e9).toFixed(3)} s` : `${(clock.offset / 1e6).toFixed(1)} ms`} · rtt ${isFinite(clock.bestRtt) ? (clock.bestRtt / 1e6).toFixed(1) : '—'} ms · jitter ${clock.jitterMs.toFixed(1)} ms<br>
    hops ${mine ? mine.hops : 1} · term ${s ? s.term : '—'} · epoch ${s ? s.epoch : '—'}<br>
    <b>Sync</b> <span class="${cls(syncErr)}">${syncErr >= 0 ? '+' : ''}${syncErr.toFixed(0)} ms</span> · speed ${video.playbackRate.toFixed(2)}×
    <canvas id="spark" width="200" height="28"></canvas>
    seek-lat ${drift.seekLatencyMs.toFixed(0)} ms${lastSeekLatency != null ? ` (last ${lastSeekLatency.toFixed(0)})` : ''} · start-lat ${startLatencyMs.toFixed(0)} ms · buffer ${(bufferAheadMs() / 1000).toFixed(1)} s<br>
    <b>Video</b> ${video.videoWidth ? `${video.videoWidth}×${video.videoHeight}` : '—'} · ${item ? esc(item.videoCodec || '?') : '—'} · ${bitrate} · dropped ${q ? q.droppedVideoFrames : '—'}<br>
    <b>Route</b> ${esc(route)}`;
  const c = $('#spark'); const g = c.getContext('2d'); const w = c.width, h = c.height, n = performance.now();
  g.clearRect(0, 0, w, h);
  g.strokeStyle = 'rgba(255,255,255,.25)'; g.beginPath(); g.moveTo(0, h / 2); g.lineTo(w, h / 2); g.stroke();
  g.strokeStyle = '#7fd0ff'; g.beginPath();
  let first = true;
  for (const [t, v] of errHistory) {
    if (v == null) { first = true; continue; }
    const x = w - (n - t) / 10000 * w, y = h / 2 - Math.max(-1, Math.min(1, v / 100)) * (h / 2 - 1);
    if (first) { g.moveTo(x, y); first = false; } else g.lineTo(x, y);
  }
  g.stroke();
}
function setStats(on) {
  $('#stats').classList.toggle('hidden', !on); store.set('stats', on);
  if (on) renderStats();
}
if (store.get('stats', false)) $('#stats').classList.remove('hidden');
// Hidden by default: hold the video for 5 seconds to show or hide it (or switch it on in the profile sheet).
let holdTimer = null;
$('#stage').addEventListener('pointerdown', (e) => {
  if (e.target.closest('button, input')) return;
  clearTimeout(holdTimer);
  holdTimer = setTimeout(() => {
    holdTimer = 'fired';
    if (navigator.vibrate) navigator.vibrate(30);
    setStats($('#stats').classList.contains('hidden'));
  }, 5000);
});
['pointerup', 'pointercancel', 'pointerleave'].forEach((t) => $('#stage').addEventListener(t, () => {
  if (holdTimer !== 'fired') clearTimeout(holdTimer);
}));
$('#stage').addEventListener('contextmenu', (e) => e.preventDefault());

// ------------------------------------------------------------------ controls
let controlsTimer = null;
let wasPlaying = false;
function showControls(stay) {
  const c = $('#controls');
  c.classList.remove('faded');
  clearTimeout(controlsTimer);
  if (stay || audioNow()) return;
  // Fade after 3 s of playing (a start waiting for everyone counts as about to play: check again then).
  const fade = () => {
    if (!state || audioNow() || dragging) return;
    if (state.playing) c.classList.add('faded'); else if (state.waiting) controlsTimer = setTimeout(fade, 1000);
  };
  if (state && (state.playing || state.waiting)) controlsTimer = setTimeout(fade, 3000);
}
$('#stage').addEventListener('click', (e) => {
  if (holdTimer === 'fired') { holdTimer = null; return; }
  // A tap anywhere on the picture (not on a button, the seek bar or the music stage's own buttons) shows or hides them.
  if (e.target.closest('button, input, a, .seek-row, #audio-stage')) return;
  const c = $('#controls');
  if (c.classList.contains('faded')) showControls(); else if (state && state.playing && !audioNow()) c.classList.add('faded');
});
// Only a real mouse: phones send a pretend mouse move with each tap, which showed the controls just before the tap hid them.
$('#stage').addEventListener('pointermove', (e) => { if (e.pointerType === 'mouse') showControls(); });

// A picture that stopped drawing while the sound carries on (seen now and then): a tiny seek wakes the decoder, as
// scrubbing did by hand. Browsers without frame callbacks are left alone.
let lastFrameAt = performance.now(), lastWake = 0;
if ('requestVideoFrameCallback' in HTMLVideoElement.prototype) {
  const onFrame = () => { lastFrameAt = performance.now(); video.requestVideoFrameCallback(onFrame); };
  video.requestVideoFrameCallback(onFrame);
  setInterval(() => {
    const now = performance.now();
    if (video.paused || video.readyState < 3 || audioNow() || !video.videoWidth || document.hidden) { lastFrameAt = now; return; }
    if (now - lastFrameAt > 2000 && now - lastWake > 8000) {
      lastWake = now;
      video.currentTime = video.currentTime + 0.001;
      send({ t: 'log', text: 'picture stalled for 2 s: nudged it' }); // rare, and worth seeing in the host's log
    }
  }, 1000);
}
function userStart() {
  if (started) return;
  started = true;
  keepAwake();
  // The tap is what lets the browser play sound: start (and pause) the video inside it.
  if (video.src) video.play().then(() => { if (!(state && state.playing)) video.pause(); }).catch(() => {});
  reportStats();
  render();
}
$('#start-btn').addEventListener('click', (e) => { e.stopPropagation(); userStart(); });
$('#play-btn').addEventListener('click', (e) => {
  e.stopPropagation(); userStart();
  cmd(state && (state.playing || state.waiting) ? 'PAUSE' : 'PLAY');
  showControls();
});
$('#send-btn').innerHTML = svg('send');
document.querySelectorAll('[data-icon]').forEach((e) => { e.innerHTML = svg(e.dataset.icon); });
$('#jump-back').innerHTML = svg('jumpBack');
$('#pic-btn').innerHTML = svg('picture');
$('#prev-btn').innerHTML = svg('prev');
$('#next-btn').innerHTML = svg('next');

// ------------------------------------------------------------------ full screen
// Browsers that can make the stage full screen (Android, iPad, laptops) keep Slackr's own controls, stats and live
// reactions. An iPhone can't do that for a page, only for a video, so there the system player goes full screen; if
// someone pauses or plays with its controls, that's treated as tapping ours (or undone, if they can't drive).
const stage = $('#stage');
// iPhones have the methods but say full screen isn't enabled, so ask that.
const canStageFs = !!(document.fullscreenEnabled || document.webkitFullscreenEnabled) && !!(stage.requestFullscreen || stage.webkitRequestFullscreen);
const canVideoFs = !canStageFs && !!video.webkitEnterFullscreen;
let nativeFs = false;
const inStageFs = () => !!(document.fullscreenElement || document.webkitFullscreenElement);
// Your own sound only: the party keeps playing, in sync, for everyone (you included).
let selfMuted = false;
function renderMute() {
  const off = selfMuted || video.muted;
  $('#mute-btn').innerHTML = svg(off ? 'volumeOff' : 'volume');
  $('#mute-btn').setAttribute('aria-label', off ? 'Unmute (just you)' : 'Mute (just you)');
}
$('#mute-btn').addEventListener('click', (e) => {
  e.stopPropagation();
  selfMuted = !(selfMuted || video.muted);
  video.muted = selfMuted;
  renderMute(); showControls();
});
video.addEventListener('volumechange', renderMute);
renderMute();
function renderFs() { $('#fs-btn').innerHTML = svg(inStageFs() ? 'fullscreenExit' : 'fullscreen'); $('#fs-btn').classList.toggle('hidden', !canStageFs && !canVideoFs); }
$('#fs-btn').addEventListener('click', (e) => {
  e.stopPropagation(); userStart();
  if (canStageFs) {
    if (inStageFs()) (document.exitFullscreen || document.webkitExitFullscreen).call(document);
    else {
      const p = (stage.requestFullscreen || stage.webkitRequestFullscreen).call(stage, { navigationUI: 'hide' });
      // Turn to landscape where the browser allows it (Android); fine if it doesn't.
      if (p && p.then) p.then(() => { try { screen.orientation.lock('landscape').catch(() => {}); } catch (err) { /* not supported */ } }).catch(() => {});
    }
  } else if (canVideoFs) {
    try { video.webkitEnterFullscreen(); nativeFs = true; } catch (err) { /* not ready yet */ }
  }
});
document.addEventListener('fullscreenchange', () => { renderFs(); if (!inStageFs()) { try { screen.orientation.unlock(); } catch (e) { /* fine */ } } });
document.addEventListener('webkitfullscreenchange', renderFs);
video.addEventListener('webkitbeginfullscreen', () => { nativeFs = true; });
video.addEventListener('webkitendfullscreen', () => { nativeFs = false; });
video.addEventListener('pause', () => {
  if (!nativeFs || !state || !state.playing || state.waiting) return;
  if (canControl()) cmd('PAUSE'); else video.play().catch(() => {});
});
video.addEventListener('play', () => {
  if (!nativeFs || !state || state.playing) return;
  if (canControl()) cmd('PLAY'); else video.pause();
});
renderFs();
$('#next-btn').addEventListener('click', (e) => { e.stopPropagation(); userStart(); cmd('NEXT'); showControls(); });
$('#prev-btn').addEventListener('click', (e) => { e.stopPropagation(); userStart(); cmd('PREVIOUS'); showControls(); });
const seek = $('#seek');
seek.addEventListener('input', () => { dragging = true; showControls(true); if (state) $('#pos').textContent = fmt(state.durationMs * seek.value / 1000); });
seek.addEventListener('change', () => { dragging = false; if (state) cmd('SEEK', { positionMs: Math.round(state.durationMs * seek.value / 1000) }); showControls(); });

// The handle between the video and the panel. Remembered apart for games and for everything else, and for
// portrait (the video's height) and landscape (the panel's width).
const splitSizes = (() => { try { return JSON.parse(localStorage.getItem('slackr.split') || '{}'); } catch (e) { return {}; } })();
const wide = () => matchMedia('(orientation: landscape) and (min-width: 640px)').matches;
const splitKey = () => (document.body.classList.contains('gaming') ? 'games' : 'watch') + (wide() ? 'W' : 'P');
function applySplit() {
  const v = splitSizes[splitKey()], stage = $('#stage'), panel = $('#panel');
  stage.style.maxHeight = !wide() && v ? v + 'px' : '';
  panel.style.width = wide() && v ? v + 'px' : '';
}
(() => {
  const h = $('#split'); let start = null;
  h.addEventListener('pointerdown', (e) => {
    h.setPointerCapture(e.pointerId); h.classList.add('dragging'); document.body.classList.add('resizing');
    start = { x: e.clientX, y: e.clientY, size: wide() ? $('#panel').getBoundingClientRect().width : $('#stage').getBoundingClientRect().height };
  });
  h.addEventListener('pointermove', (e) => {
    if (!start) return;
    const main = $('#main').getBoundingClientRect();
    splitSizes[splitKey()] = wide()
      ? Math.round(Math.min(main.width - 160, Math.max(260, start.size - (e.clientX - start.x))))
      : Math.round(Math.min(main.height - 160, Math.max(90, start.size + (e.clientY - start.y))));
    applySplit();
  });
  const end = () => {
    if (!start) return; start = null; h.classList.remove('dragging'); document.body.classList.remove('resizing');
    try { localStorage.setItem('slackr.split', JSON.stringify(splitSizes)); } catch (e) { /* private browsing */ }
  };
  h.addEventListener('pointerup', end); h.addEventListener('pointercancel', end);
  h.addEventListener('dblclick', () => { delete splitSizes[splitKey()]; applySplit(); end(); }); // back to the usual size
  matchMedia('(orientation: landscape) and (min-width: 640px)').addEventListener('change', applySplit);
})();

// Someone started a game: a card over the video asks to join or carry on watching. Gone once answered.
let inviteAnswered = '';
function renderInvite() {
  const p = Play.state(), g = Games.state();
  const playAsk = Play.running() && p.phase === 'JOIN' && !(p.players || []).includes(nodeId) && !(p.passed || []).includes(nodeId);
  const triviaAsk = !!g.gameId && g.phase === 'VOTING' && (g.round || 0) <= 1 && g.startedBy !== nodeId &&
    !(g.votes || {})[nodeId] && !(g.passed || []).includes(nodeId);
  const id = playAsk ? p.gameId : triviaAsk ? g.gameId : '';
  let box = $('#invite');
  if (!id || id === inviteAnswered) { if (box) box.classList.add('hidden'); return; }
  if (!box) {
    box = document.createElement('div'); box.id = 'invite'; box.className = 'invite'; box.setAttribute('role', 'dialog');
    document.body.appendChild(box);
    box.addEventListener('click', (e) => {
      const b = e.target.closest('button'); if (!b) return;
      const s = box.dataset;
      inviteAnswered = s.id; box.classList.add('hidden');
      if (b.dataset.a === 'join') { if (s.kind === 'play') Play.cmd({ action: 'JOIN', gameId: s.id }); showTab('games'); }
      else if (s.kind === 'play') Play.cmd({ action: 'PASS', gameId: s.id });
      else send({ t: 'gameCmd', action: 'PASS' });
    });
  }
  if (box.dataset.id === id && !box.classList.contains('hidden')) return;
  const who = esc(((playAsk ? p.names : g.names) || {})[playAsk ? p.startedBy : g.startedBy] || 'Someone');
  const what = playAsk ? ({ blamr: 'Blamr', rathr: 'Rathr', fib: 'Fibberish', sketchy: 'Sketchy', spyfail: 'Spyfail', cards: 'Crimes Against Productivity', bingeo: 'Bingeo', pin: 'Pinpointless', flags: 'Red Flags' }[p.kind] || 'a game') : 'Trivial Dispute';
  box.dataset.id = id; box.dataset.kind = playAsk ? 'play' : 'trivia';
  box.innerHTML = `<b>${who} started ${what}</b><span>Join in, or keep watching. You can join later from Games.</span>
    <div class="invite-row"><button class="primary" data-a="join">Join</button><button class="ghost" data-a="pass">No thanks</button></div>`;
  box.classList.remove('hidden');
}

// Chat (with People inside it, behind the strip of faces) · Up next · Games: a button group, one brand color each.
let tab = 'chat';
function showTab(name) {
  tab = name;
  const lit = name === 'people' ? 'chat' : name;
  document.querySelectorAll('.tab').forEach((x) => { x.classList.toggle('active', x.dataset.tab === lit); x.setAttribute('aria-selected', String(x.dataset.tab === lit)); });
  $('#tab-chat').classList.toggle('hidden', tab !== 'chat');
  $('#tab-next').classList.toggle('hidden', tab !== 'next');
  $('#tab-people-wrap').classList.toggle('hidden', tab !== 'people');
  $('#tab-games').classList.toggle('hidden', tab !== 'games');
  document.body.classList.toggle('gaming', tab === 'games' && !Play.watchAlong()); // the video steps aside for the game (style.css), except for Bingeo
  applySplit();
  if (tab === 'games') Games.render();
  if (tab === 'chat') { chatSeen = lastSeq(); scrollChat(true); }
  renderUnread();
  navPush();
}

// The browser's Back goes back within the party, as on Android: to the tab or games screen before, and only leaves
// the page once there's none. Each change is a history entry with the same address (the party key stays in the
// fragment). Going back to the screen just before (an in-app back button) steps back rather than adding an entry.
let navStack = [], navAt = -1, navRestoring = false;
const navNow = () => ({ slackr: 1, tab, games: Play.view() });
const navSame = (a, b) => !!a && !!b && a.tab === b.tab && a.games === b.games;
function navPush() {
  if (navRestoring || typeof Play === 'undefined') return;
  const s = navNow();
  if (navAt < 0) { navStack = [s]; navAt = 0; history.replaceState({ ...s, i: 0 }, '', location.href); return; }
  if (navSame(navStack[navAt], s)) return;
  if (navAt > 0 && navSame(navStack[navAt - 1], s)) { history.back(); return; }
  navStack = navStack.slice(0, navAt + 1).concat([s]); navAt = navStack.length - 1;
  history.pushState({ ...s, i: navAt }, '', location.href);
}
window.addEventListener('popstate', (e) => {
  const s = e.state;
  if (!s || !s.slackr) return;
  navAt = s.i ?? 0;
  navRestoring = true;
  try { Play.setView(s.games); showTab(s.tab); } finally { navRestoring = false; }
  carryIdentity(); // an older entry may hold an older profile in its address
});
document.querySelectorAll('.tab').forEach((t) => t.addEventListener('click', () => showTab(t.dataset.tab)));
$('#people-strip').addEventListener('click', () => showTab('people'));
$('#people-back').addEventListener('click', () => showTab('chat'));

// ------------------------------------------------------------------ chat
// The host keeps the room and stamps each message; we show its latest copy of each (by msgId), in its order.
const QUICK = ['😂', '❤️', '👍', '😮', '😢', '🔥'];
let chatMsgs = new Map(), chatSeen = -1, replyTo = null, lastTypingSent = 0;
const typingAt = {};
let showBursts = store.get('bursts', true);
const lastSeq = () => { let n = 0; chatMsgs.forEach((m) => { if (m.seq > n) n = m.seq; }); return n; };
const sortedChat = () => [...chatMsgs.values()].sort((a, b) => a.seq - b.seq);
const STAMP = /(^|[^\w@])@(?:(\d{1,2}):)?(\d{1,2}):(\d{2})\b/;
function stampMs(text) {
  const m = STAMP.exec(text); if (!m) return null;
  const h = Number(m[2] || 0), mm = Number(m[3]), ss = Number(m[4]);
  if (ss >= 60 || (m[2] && mm >= 60)) return null;
  return ((h * 60 + mm) * 60 + ss) * 1000;
}
function mentionsMe(text) {
  const first = profile ? profile.name.split(' ')[0] : '';
  return !!first && new RegExp(`@${first.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?![\\w])`, 'i').test(text);
}
// Markdown-lite: `code`, *bold*, _italic_, links, @mentions and @1:23 stamps. Escapes everything else.
const TOKEN = /`([^`\n]+)`|\*([^*\n]+)\*|(^|[^\w])_([^_\n]+)_(?![\w])|(https?:\/\/[^\s<>"]+[^\s<>".,;:!?)\]'])|(^|[^\w@])(@\d{1,2}(?::\d{2}){1,2})\b|(^|[^\w])(@[\p{L}\p{N}][\p{L}\p{N}_-]*)/gu;
function chatHtml(text) {
  const firsts = roster.map((m) => m.profile.name.split(' ')[0].toLowerCase());
  let out = '', at = 0, m;
  TOKEN.lastIndex = 0;
  while ((m = TOKEN.exec(text))) {
    out += esc(text.slice(at, m.index));
    if (m[1] != null) out += `<code>${esc(m[1])}</code>`;
    else if (m[2] != null) out += `<b>${esc(m[2])}</b>`;
    else if (m[4] != null) out += `${esc(m[3])}<i>${esc(m[4])}</i>`;
    else if (m[5] != null) out += `<a href="${esc(m[5])}" target="_blank" rel="noopener noreferrer">${esc(m[5])}</a>`;
    else if (m[7] != null) out += `${esc(m[6])}<span class="mention">${esc(m[7])}</span>`;
    else if (m[9] != null) out += esc(m[8]) + (firsts.includes(m[9].slice(1).toLowerCase()) ? `<span class="mention">${esc(m[9])}</span>` : esc(m[9]));
    at = TOKEN.lastIndex;
  }
  return out + esc(text.slice(at));
}
const timeOf = (ms) => new Date(ms).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
function nearBottom() { const l = $('#chat-list'); return l.scrollHeight - l.scrollTop - l.clientHeight < 80; }
function scrollChat(force) { const l = $('#chat-list'); if (force || nearBottom()) l.scrollTop = l.scrollHeight; }
function renderUnread() {
  const n = sortedChat().filter((m) => m.seq > chatSeen && m.author !== nodeId && !m.deleted).length;
  const all = n + unreadDm();
  const b = $('#unread'); b.textContent = all > 99 ? '99+' : String(all); b.classList.toggle('hidden', all === 0 || tab === 'chat');
}
function renderChat() {
  const stick = nearBottom();
  const list = sortedChat();
  if (tab === 'chat') chatSeen = lastSeq();
  let prev = null;
  const pin = modState.pinned && chatMsgs.get(modState.pinned);
  $('#pinned').classList.toggle('hidden', !pin || pin.deleted);
  if (pin && !pin.deleted) $('#pinned').innerHTML = `<span>📌</span><div><b>${esc(pin.authorName)}</b><span>${esc(pin.text || (pin.image ? 'Picture' : ''))}</span></div>` +
    (isMod(nodeId) ? '<button class="icon-btn" data-act="unpin" aria-label="Unpin">✕</button>' : '');
  $('#chat-list').innerHTML = list.length ? list.map((m) => {
    if (m.system) { prev = m; return `<div class="sys">${esc(m.text)}</div>`; }
    const mine = m.author === nodeId;
    const first = !prev || prev.author !== m.author || m.sentAtMs - prev.sentAtMs > 300000 || prev.deleted || prev.system;
    prev = m;
    const who = roster.find((x) => x.profile.nodeId === m.author);
    const p = who ? who.profile : { name: m.authorName, emoji: '🙂', color: 'SLATE' };
    const head = first ? `<div class="msg-head">${mine ? timeOf(m.sentAtMs) : `${esc(p.name)} · ${timeOf(m.sentAtMs)}`}</div>` : '';
    if (m.deleted) return `<div class="msg ${mine ? 'mine' : ''} ${first ? 'first' : ''}">${mine ? '' : `<div class="msg-av">${first ? avatar(p, 'sm') : ''}</div>`}<div class="msg-col">${head}<div class="bubble deleted">Message deleted</div></div></div>`;
    const q = m.replyTo && chatMsgs.get(m.replyTo);
    const quote = q ? `<div class="quote"><b>${esc(q.authorName)}</b><span>${q.deleted ? 'Message deleted' : esc(q.text || (q.image ? 'Picture' : ''))}</span></div>` : '';
    const im = m.image;
    const pic = im ? `<img class="chat-img" src="/img/${esc(im.hash)}?a=${MEDIA_TOKEN}" alt="" loading="lazy" data-act="pic"
      style="aspect-ratio:${im.width > 0 && im.height > 0 ? Math.min(2.5, Math.max(0.5, im.width / im.height)) : 4 / 3}">` : '';
    const ref = m.videoRef ? `<button class="vref" data-act="vref">${svg('play')}${fmt(m.videoRef.positionMs)}${state && state.itemId === m.videoRef.itemId || !m.videoRef.title ? '' : ` · ${esc(m.videoRef.title)}`}</button>` : '';
    const card = m.ask ? askCard(m.ask, mine) : '';
    const reacts = Object.entries(m.reactions || {}).map(([e, w]) => `<button class="react ${w.includes(nodeId) ? 'mine' : ''}" data-act="react" data-e="${esc(e)}">${esc(e)}${w.length > 1 ? ` ${w.length}` : ''}</button>`).join('');
    return `<div class="msg ${mine ? 'mine' : ''} ${first ? 'first' : ''}" data-id="${esc(m.msgId)}">
      ${mine ? '' : `<div class="msg-av">${first ? avatar(p, 'sm') : ''}</div>`}
      <div class="msg-col">${head}<div class="bubble ${!mine && mentionsMe(m.text) ? 'mentioned' : ''} ${pic && !m.text ? 'pic-only' : ''}">${quote}${pic}${m.text ? `<div class="msg-text">${chatHtml(m.text)}</div>` : ''}${ref}${card}</div>
      ${reacts ? `<div class="reacts">${reacts}</div>` : ''}</div></div>`;
  }).join('') : '<div class="empty">Say hi! Type @1:23 to point at a moment in the video.</div>';
  scrollChat(stick);
  renderUnread();
}
// A download request (from a browser: phones take it on with Accept). Who asked can cancel; moderators can decline.
const QUALITY = { LOW: '360p', SD: '480p', HD: '720p', BEST: '1080p', SOUND: 'Sound' };
function askCard(a, mine) {
  const name = a.title || a.url.replace(/^https?:\/\/(www\.)?/, '');
  const meta = [QUALITY[a.quality] || a.quality, a.durationMs > 0 ? fmt(a.durationMs) : ''].filter(Boolean).join(' · ');
  const status = a.state === 'open' ? (mine ? 'Waiting for a phone to download it…' : 'Waiting for a phone to download it.')
    : a.state === 'taken' ? `${esc(a.takenName)} is downloading it${a.percent >= 0 ? ` · ${Math.round(a.percent)}%` : '…'}`
    : a.state === 'done' ? `${esc(a.takenName)} downloaded it.` : esc(a.error || 'Not downloaded.');
  const bar = a.state === 'taken' ? `<div class="ask-bar"><i style="width:${a.percent >= 0 ? a.percent : 0}%"></i></div>` : '';
  const active = a.state === 'open' || a.state === 'taken';
  const btns = active && (mine || isMod(nodeId)) ? `<div class="ask-btns">${mine ? '<button class="ask-no" data-act="ask-cancel">Cancel</button>' : '<button class="ask-no" data-act="ask-decline">Decline</button>'}</div>` : '';
  return `<div class="ask"><div class="ask-q">Can someone download this?</div><div class="ask-row">
    <div class="ask-thumb">${a.thumb ? `<img src="${esc(a.thumb)}" alt="" loading="lazy" referrerpolicy="no-referrer" onerror="this.remove()">` : svg('play')}</div>
    <div class="ask-info"><b>${esc(name)}</b><span>${esc(meta)}</span></div></div>
    <div class="ask-status">${status}</div>${bar}${btns}</div>`;
}
function renderTyping() {
  const now = Date.now();
  const names = Object.entries(typingAt).filter(([id, t]) => now - t < 4000 && id !== nodeId).map(([id]) => (memberName(id) || '').split(' ')[0]).filter(Boolean);
  $('#typing').textContent = names.length === 0 ? '' : names.length === 1 ? `${names[0]} is typing…` : names.length === 2 ? `${names[0]} and ${names[1]} are typing…` : 'Several people are typing…';
}
setInterval(renderTyping, 1000);

// ------------------------------------------------------------------ private messages (sealed end to end)
const dmKeyBook = {};          // nodeId → their DM public key, every one seen in this party
const dms = new Map();          // msgId → { msgId, peer, mine, text, atMs }
const dmRead = {};              // peer → newest read (ms)
let dmPeer = null;              // whose conversation is open
const unreadDm = (peer) => [...dms.values()].filter((d) => !d.mine && (!peer || d.peer === peer) && d.atMs > (dmRead[d.peer] || 0)).length;

function receiveDm(m) {
  const theirs = dmKeyBook[m.from];
  if (m.to !== nodeId || !m.from || !theirs || dms.has(m.msgId)) return;
  const body = SlackrLink.dm.open(m, dmKP, theirs);
  if (!body || body.to !== nodeId || typeof body.text !== 'string') return;
  dms.set(m.msgId, { msgId: m.msgId, peer: m.from, mine: false, text: body.text.slice(0, 2000), atMs: m.sentAtMs || Date.now() });
  renderDm(); renderPeople();
}
function sendDm(text) {
  const theirs = dmKeyBook[dmPeer];
  text = text.trim().slice(0, 2000);
  if (!theirs || !text) return false;
  const msgId = Array.from(crypto.getRandomValues(new Uint8Array(10)), (b) => b.toString(16).padStart(2, '0')).join('');
  const { nonce, box } = SlackrLink.dm.seal({ text, to: dmPeer }, dmKP, theirs);
  send({ t: 'dm', msgId, to: dmPeer, nonce, box });
  dms.set(msgId, { msgId, peer: dmPeer, mine: true, text, atMs: Date.now() });
  renderDm();
  return true;
}
function openDm(peer) { dmPeer = peer; $('#dm').classList.remove('hidden'); $('#dm-code').classList.add('hidden'); renderDm(); $('#dm-input').focus(); }
function closeDm() { dmPeer = null; $('#dm').classList.add('hidden'); renderPeople(); }
function renderDm() {
  if (!dmPeer) return;
  const who = roster.find((x) => x.profile.nodeId === dmPeer);
  $('#dm-name').textContent = who ? who.profile.name : 'Not here right now';
  const list = [...dms.values()].filter((d) => d.peer === dmPeer).sort((a, b) => a.atMs - b.atMs);
  const last = list.filter((d) => !d.mine).pop();
  if (last) dmRead[dmPeer] = Math.max(dmRead[dmPeer] || 0, last.atMs);
  const names = roster.map((x) => x.profile.name);
  $('#dm-list').innerHTML = list.length ? list.map((d) => `<div class="msg ${d.mine ? 'mine' : ''}"><div class="col"><div class="bubble">${chatHtml(d.text, names)}</div>` +
    `<div class="meta">${esc(new Date(d.atMs).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }))}</div></div></div>`).join('')
    : '<div class="empty">Say hi. These messages stay on your two screens and vanish when the party ends.</div>';
  const l = $('#dm-list'); l.scrollTop = l.scrollHeight;
}
$('#dm-close').addEventListener('click', closeDm);
$('#dm-check').addEventListener('click', () => {
  const theirs = dmKeyBook[dmPeer];
  const who = roster.find((x) => x.profile.nodeId === dmPeer);
  const first = who ? who.profile.name.split(' ')[0] : 'them';
  $('#dm-code').innerHTML = theirs
    ? `<div class="code">${SlackrLink.dm.safetyCode(dmKP.publicKey, theirs)}</div><div>Ask ${esc(first)} to tap Check too. If you both see these numbers, nobody in between can read your messages.</div>`
    : '<div>They\'re on an app that can\'t get private messages yet.</div>';
  $('#dm-code').classList.toggle('hidden');
});
$('#dm-form').addEventListener('submit', (e) => {
  e.preventDefault();
  const i = $('#dm-input');
  if (sendDm(i.value)) { i.value = ''; $('#dm-problem').textContent = ''; }
  else if (i.value.trim()) $('#dm-problem').textContent = dmKeyBook[dmPeer] ? '' : 'They can\'t get private messages (an older app).';
});
$('#tab-people').addEventListener('click', (e) => {
  const b = e.target.closest('[data-dm]'); if (b) return openDm(b.dataset.dm);
  const mb = e.target.closest('[data-modfor]'); if (!mb) return;
  // A moderator's menu for one person (reuses the message menu's look).
  const target = mb.dataset.modfor;
  closeMsgMenu();
  msgMenu = document.createElement('div');
  msgMenu.className = 'msg-menu';
  msgMenu.innerHTML = muteOf(target) ? '<button data-m="UNMUTE">Unmute</button>'
    : '<button data-m="MUTE" data-s="60">Mute for 60 seconds</button><button data-m="MUTE" data-s="300">Mute for 5 minutes</button><button data-m="MUTE">Mute until I lift it</button>';
  msgMenu.innerHTML += '<button data-m="KICK">Remove from the party</button><button data-m="BAN" class="danger">Ban</button>';
  document.body.appendChild(msgMenu);
  const r = mb.getBoundingClientRect(), mr = msgMenu.getBoundingClientRect();
  msgMenu.style.left = `${Math.max(8, r.right - mr.width)}px`;
  msgMenu.style.top = `${Math.max(8, Math.min(r.bottom + 4, innerHeight - mr.height - 8))}px`;
  msgMenu.addEventListener('click', (ev) => {
    const x = ev.target.closest('button[data-m]'); if (!x) return;
    modCmd(x.dataset.m, { target, seconds: x.dataset.s ? Number(x.dataset.s) : null });
    closeMsgMenu();
  });
});
$('#pinned').addEventListener('click', (e) => { if (e.target.closest('[data-act=unpin]')) modCmd('UNPIN'); });

function sendChat() {
  const input = $('#chat-input');
  const text = input.value.trim();
  if (!text) return;
  // Slow mode: the host drops a message sent too soon, so keep it in the box until it may go.
  if (modState.slowModeSec > 0 && !isMod(nodeId)) { if (slowWait() > 0) { applyPerms(); return; } lastSentAt = Date.now(); applyPerms(); }
  const ms = stampMs(text);
  const item = state && state.itemId ? playlist.items.find((i) => i.itemId === state.itemId) : null;
  const msgId = Array.from(crypto.getRandomValues(new Uint8Array(10)), (b) => b.toString(16).padStart(2, '0')).join('');
  send({ t: 'chat', msgId, text, replyTo: replyTo ? replyTo.msgId : null,
    videoRef: ms != null && item ? { itemId: item.itemId, positionMs: ms, title: item.title } : null });
  input.value = ''; autosize(); setReply(null);
  scrollChat(true);
}
function autosize() {
  const i = $('#chat-input'); i.style.height = 'auto'; i.style.height = `${Math.min(i.scrollHeight, 120)}px`; i.style.overflowY = i.scrollHeight > 120 ? 'auto' : 'hidden';
  $('#send-btn').disabled = !i.value.trim();
}
function setReply(m) {
  replyTo = m;
  $('#reply-bar').classList.toggle('hidden', !m);
  if (m) { $('#reply-who').textContent = `Replying to ${m.authorName}`; $('#reply-text').textContent = m.text || (m.image ? 'Picture' : ''); $('#chat-input').focus(); }
}
$('#composer').addEventListener('submit', (e) => { e.preventDefault(); sendChat(); });
$('#chat-input').addEventListener('keydown', (e) => { if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) { e.preventDefault(); sendChat(); } });
$('#chat-input').addEventListener('input', () => {
  autosize();
  if ($('#chat-input').value.trim() && Date.now() - lastTypingSent > 3000) { lastTypingSent = Date.now(); send({ t: 'typing' }); }
});
$('#reply-x').addEventListener('click', () => setReply(null));

// Pictures and GIFs: from the picker, or pasted (the iPhone keyboard's GIFs paste as pictures). GIFs go as they
// are so they keep moving; big photos are shrunk to 1600 px JPEG first. They're uploaded to the host, then sent.
let sendingPic = false;
function picStatus(text, bad) { const s = $('#pic-status'); s.textContent = text || ''; s.classList.toggle('hidden', !text); s.classList.toggle('bad', !!bad); }
async function shrink(file) {
  if (file.type === 'image/gif') return { blob: file, ...(await dims(file)) };
  const img = await new Promise((ok, fail) => { const i = new Image(); i.onload = () => ok(i); i.onerror = fail; i.src = URL.createObjectURL(file); });
  const w = img.naturalWidth, h = img.naturalHeight;
  URL.revokeObjectURL(img.src);
  const plain = ['image/jpeg', 'image/png', 'image/webp'].includes(file.type);
  if (plain && Math.max(w, h) <= 1600 && file.size <= 1500000) return { blob: file, width: w, height: h };
  const scale = Math.min(1, 1600 / Math.max(w, h));
  const c = document.createElement('canvas');
  c.width = Math.max(1, Math.round(w * scale)); c.height = Math.max(1, Math.round(h * scale));
  c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
  const blob = await new Promise((ok) => c.toBlob(ok, 'image/jpeg', 0.85));
  return { blob, width: c.width, height: c.height };
}
function dims(file) {
  return new Promise((ok) => { const i = new Image(); i.onload = () => { ok({ width: i.naturalWidth, height: i.naturalHeight }); URL.revokeObjectURL(i.src); }; i.onerror = () => ok({ width: 0, height: 0 }); i.src = URL.createObjectURL(file); });
}
async function sendPicture(file) {
  if (sendingPic || !file || !file.type.startsWith('image/')) return;
  sendingPic = true; picStatus('Sending picture…');
  try {
    const p = await shrink(file);
    if (p.blob.size > 8 * 1024 * 1024) throw new Error('too big');
    const r = await fetch(`/upload?a=${MEDIA_TOKEN}`, { method: 'POST', body: p.blob });
    if (!r.ok) throw new Error(`upload ${r.status}`);
    const info = await r.json();
    const input = $('#chat-input');
    const msgId = Array.from(crypto.getRandomValues(new Uint8Array(10)), (b) => b.toString(16).padStart(2, '0')).join('');
    send({ t: 'chat', msgId, text: input.value.trim(), replyTo: replyTo ? replyTo.msgId : null, image: { ...info, width: p.width, height: p.height } });
    input.value = ''; autosize(); setReply(null); picStatus('');
    scrollChat(true);
  } catch (e) {
    picStatus(String(e.message) === 'too big' ? 'That picture is too big (up to 8 MB).' : 'Couldn’t send the picture. Try again?', true);
  } finally { sendingPic = false; }
}
$('#pic-btn').addEventListener('click', () => $('#pic-input').click());
$('#pic-input').addEventListener('change', () => { const f = $('#pic-input').files[0]; $('#pic-input').value = ''; sendPicture(f); });
$('#chat-input').addEventListener('paste', (e) => {
  const f = [...(e.clipboardData ? e.clipboardData.files : [])].find((x) => x.type.startsWith('image/'));
  if (f) { e.preventDefault(); sendPicture(f); }
});
$('#lightbox').addEventListener('click', () => $('#lightbox').classList.add('hidden'));

// Live reactions: float over everyone's video for 2 s.
$('#burst-bar').innerHTML = QUICK.map((e) => `<button type="button" data-e="${e}">${e}</button>`).join('');
$('#burst-btn').addEventListener('click', () => {
  const open = $('#burst-bar').classList.toggle('hidden') === false;
  $('#burst-btn').textContent = open ? '✕' : '😊';
});
$('#burst-bar').addEventListener('click', (e) => {
  const b = e.target.closest('button'); if (!b) return;
  send({ t: 'burst', emoji: b.dataset.e });
  floatBurst(b.dataset.e);
});
function floatBurst(emoji) {
  if (!showBursts || $('#bursts').childElementCount > 24) return;
  const el = document.createElement('span');
  el.className = 'burst';
  el.textContent = emoji;
  el.style.left = `${62 + Math.random() * 30}%`;
  el.style.setProperty('--wobble', `${(Math.random() * 2 - 1) * 14}px`);
  el.addEventListener('animationend', () => el.remove());
  $('#bursts').appendChild(el);
}

// On a message: hold (or right-click) for reactions, reply, copy, delete; double-tap for ❤️.
let msgMenu = null, msgHold = null, lastTap = { id: null, t: 0 };
function closeMsgMenu() { if (msgMenu) { msgMenu.remove(); msgMenu = null; } }
function openMsgMenu(row, x, y) {
  closeMsgMenu();
  const m = chatMsgs.get(row.dataset.id); if (!m || m.deleted) return;
  const mine = m.author === nodeId;
  msgMenu = document.createElement('div');
  msgMenu.className = 'msg-menu';
  msgMenu.innerHTML = `<div class="menu-emoji">${QUICK.map((e) => `<button data-e="${e}">${e}</button>`).join('')}</div>
    <button data-act="reply">Reply</button><button data-act="copy">Copy text</button>
    ${isMod(nodeId) ? '<button data-act="pin">Pin to the top</button>' : ''}
    ${mine || isMod(nodeId) ? `<button data-act="del">${mine ? 'Delete' : 'Delete for everyone'}</button>` : ''}`;
  document.body.appendChild(msgMenu);
  const r = msgMenu.getBoundingClientRect();
  msgMenu.style.left = `${Math.max(8, Math.min(x - r.width / 2, innerWidth - r.width - 8))}px`;
  msgMenu.style.top = `${Math.max(8, Math.min(y - r.height - 12, innerHeight - r.height - 8))}px`;
  msgMenu.addEventListener('click', (e) => {
    const b = e.target.closest('button'); if (!b) return;
    if (b.dataset.e) send({ t: 'react', msgId: m.msgId, emoji: b.dataset.e });
    else if (b.dataset.act === 'reply') setReply(m);
    else if (b.dataset.act === 'copy') { if (navigator.clipboard) navigator.clipboard.writeText(m.text).catch(() => {}); }
    else if (b.dataset.act === 'del') send({ t: 'chatDelete', msgId: m.msgId });
    else if (b.dataset.act === 'pin') modCmd('PIN', { msgId: m.msgId });
    closeMsgMenu();
  });
}
document.addEventListener('pointerdown', (e) => { if (msgMenu && !msgMenu.contains(e.target)) closeMsgMenu(); }, true);
const chatList = $('#chat-list');
chatList.addEventListener('contextmenu', (e) => { const row = e.target.closest('.msg[data-id]'); if (row) { e.preventDefault(); openMsgMenu(row, e.clientX, e.clientY); } });
chatList.addEventListener('pointerdown', (e) => {
  const bubble = e.target.closest('.bubble'); if (!bubble || e.target.closest('a,button')) return;
  const row = bubble.closest('.msg[data-id]'); if (!row) return;
  const x = e.clientX, y = e.clientY;
  clearTimeout(msgHold);
  msgHold = setTimeout(() => { msgHold = 'fired'; if (navigator.vibrate) navigator.vibrate(20); openMsgMenu(row, x, y); }, 450);
});
['pointerup', 'pointercancel', 'pointermove'].forEach((ev) => chatList.addEventListener(ev, (e) => {
  if (ev === 'pointermove' && msgHold && msgHold !== 'fired') return; // small finger jitter is fine; scrolling cancels via pointercancel
  if (msgHold !== 'fired') clearTimeout(msgHold);
  if (ev === 'pointerup' && msgHold !== 'fired') {
    const row = e.target.closest('.msg[data-id]');
    if (row && e.target.closest('.bubble') && !e.target.closest('a,button')) {
      const now = Date.now();
      if (lastTap.id === row.dataset.id && now - lastTap.t < 350) { send({ t: 'react', msgId: row.dataset.id, emoji: '❤️' }); lastTap = { id: null, t: 0 }; }
      else lastTap = { id: row.dataset.id, t: now };
    }
  }
  if (ev !== 'pointermove') msgHold = null;
}));
chatList.addEventListener('click', (e) => {
  if (e.target.dataset.act === 'pic') { $('#lightbox img').src = e.target.src; $('#lightbox').classList.remove('hidden'); return; }
  const b = e.target.closest('button'); if (!b) return;
  const m = chatMsgs.get(b.closest('.msg[data-id]').dataset.id); if (!m) return;
  if (b.dataset.act === 'react') send({ t: 'react', msgId: m.msgId, emoji: b.dataset.e });
  if (b.dataset.act === 'ask-cancel') send({ t: 'askAnswer', msgId: m.msgId, action: 'cancel' });
  if (b.dataset.act === 'ask-decline') send({ t: 'askAnswer', msgId: m.msgId, action: 'decline' });
  if (b.dataset.act === 'vref' && m.videoRef) {
    userStart();
    if (state && state.itemId === m.videoRef.itemId) cmd('SEEK', { positionMs: m.videoRef.positionMs });
    else cmd('PLAY_NOW', { itemId: m.videoRef.itemId, positionMs: m.videoRef.positionMs });
  }
});
renderChat();

// ------------------------------------------------------------------ profile
let choices = { emojiChoices: ['🙂', '😎', '🦦', '🦙', '🦤', '🦀', '☕', '📊'], colors: COLORS };
let draft = null;
async function suggestName() {
  try { const r = await fetch('/name', { cache: 'no-store' }); const j = await r.json(); choices = j; return j; } catch (e) { return null; }
}
function renderProfileForm() {
  $('#pf-avatar').className = `avatar xl av-${draft.color}`;
  $('#pf-avatar').textContent = draft.emoji;
  $('#pf-emoji').innerHTML = choices.emojiChoices.map((e) => `<button type="button" class="${e === draft.emoji ? 'sel' : ''}" aria-label="Emoji ${esc(e)}">${esc(e)}</button>`).join('');
  $('#pf-colors').innerHTML = COLORS.map((c) => `<button type="button" class="av-${c} ${c === draft.color ? 'sel' : ''}" data-c="${c}" aria-label="${c.toLowerCase()}"></button>`).join('');
}
async function openProfile(first) {
  const s = first ? await suggestName() : (await suggestName(), null);
  draft = profile ? { ...profile } : { name: s ? s.name : 'Guest', emoji: s ? s.emoji : '🙂', color: COLORS[Math.floor(Math.random() * 4)] };
  $('#profile-title').textContent = first ? `Join ${mesh ? mesh.name : 'the watch party'}` : 'Your profile';
  $('#profile-sub').classList.toggle('hidden', !first);
  $('#pf-save').textContent = first ? "Let's go" : 'Save';
  $('#pf-name').value = draft.name;
  $('#pf-stats').checked = !$('#stats').classList.contains('hidden');
  $('#pf-stats-row').classList.toggle('hidden', first);
  $('#pf-bursts').checked = showBursts;
  $('#pf-theme').value = store.get('theme', '');
  $('#pf-motion').checked = !!store.get('motion', false);
  $('#pf-offset').value = String(Math.round(soundOffset() / 15) * 15);
  $('#pf-offset-row').classList.toggle('hidden', first);
  $('#pf-bursts-row').classList.toggle('hidden', first);
  renderProfileForm();
  $('#profile-dlg').showModal();
  const sel = $('#pf-emoji .sel');
  if (sel) sel.scrollIntoView({ inline: 'center', block: 'nearest' });
}
$('#pf-emoji').addEventListener('click', (e) => { const b = e.target.closest('button'); if (b) { draft.emoji = b.textContent; renderProfileForm(); } });
$('#pf-colors').addEventListener('click', (e) => { const b = e.target.closest('button'); if (b) { draft.color = b.dataset.c; renderProfileForm(); } });
$('#pf-theme').addEventListener('change', () => { store.set('theme', $('#pf-theme').value); applyLook(); });
// Sound offset: positive plays this browser's sound earlier (a speaker or headphones that add delay), negative later.
const soundOffset = () => Number(store.get('soundOffset', 0)) || 0;
$('#pf-offset').innerHTML = Array.from({ length: 41 }, (_, i) => (i - 20) * 15).reverse()
  .map((v) => `<option value="${v}">${v > 0 ? `${v} ms earlier` : v < 0 ? `${-v} ms later` : 'None'}</option>`).join('');
$('#pf-offset').addEventListener('change', () => { store.set('soundOffset', Number($('#pf-offset').value)); drift.reset(performance.now(), false); errEma = null; });
$('#pf-motion').addEventListener('change', () => { store.set('motion', $('#pf-motion').checked); applyLook(); });
$('#pf-roll').addEventListener('click', async () => { const s = await suggestName(); if (s) { draft.name = s.name; draft.emoji = s.emoji; $('#pf-name').value = s.name; renderProfileForm(); } });
$('#profile-form').addEventListener('submit', () => {
  draft.name = $('#pf-name').value.replace(/\s+/g, ' ').trim().slice(0, 32) || draft.name;
  const firstTime = !profile;
  profile = draft;
  store.set('profile', profile);
  carryIdentity();
  if (firstTime && !invite.k) askToJoin();
  else if (firstTime) { userStart(); connect(); } else { send({ t: 'profile', profile: myProfile() }); setStats($('#pf-stats').checked); showBursts = $('#pf-bursts').checked; store.set('bursts', showBursts); }
  render();
});
$('#profile-dlg').addEventListener('cancel', (e) => { if (!profile) e.preventDefault(); });
$('#me-btn').addEventListener('click', () => { if (profile) openProfile(false); });

// ------------------------------------------------------------------ iOS "Add to Home Screen" hint, once
if (IS_IOS && !navigator.standalone && !store.get('a2hsShown', false)) {
  $('#a2hs').classList.remove('hidden');
  $('#a2hs-close').addEventListener('click', () => { $('#a2hs').classList.add('hidden'); store.set('a2hsShown', true); });
}

// ------------------------------------------------------------------ ask to join (no invite)
// Typed the party's address, or opened an old shortcut: knock, compare two emoji with the host, and once they let
// us in, open the party with the key they sent (sealed to this browser), as if the QR code had been scanned.
const knocking = { state: 'idle', code: null, reason: null, cancel: null };
function knockHtml() {
  if (knocking.state === 'asking') return '<div><div class="spinner"></div>Asking the host…</div>';
  if (knocking.state === 'code') return `<div class="knock">Ask the host to check their phone. They should see these two:<div class="knock-code">${esc(knocking.code)}</div>` +
    'If they match, they can let you in.<br><button class="text-btn" data-knock="cancel">Cancel</button></div>';
  const why = knocking.state === 'denied' ? `<p>${esc(knocking.reason)}</p>` : '<p>To join this watch party, ask the host to let you in. ' +
    "Or scan the party's web code with your camera.</p>";
  return `<div class="knock">${why}<button class="primary" data-knock="ask">${knocking.state === 'denied' ? 'Ask again' : 'Ask to join'}</button></div>`;
}
function askToJoin() {
  if (!profile) { openProfile(true); return; } // a name and face for the host to see first
  knocking.state = 'asking'; knocking.code = null; render();
  knocking.cancel = SlackrLink.knock(`ws://${location.host}/ws`, myProfile(), {
    onCode: (c) => { knocking.state = 'code'; knocking.code = c; render(); },
    onAdmit: (a) => {
      const q = `m=${encodeURIComponent(a.meshId)}&k=${encodeURIComponent(a.meshKey)}`;
      location.replace(`${location.pathname}?${q}#${q}`);
    },
    onDeny: (reason) => { knocking.state = 'denied'; knocking.reason = reason; knocking.code = null; render(); },
  });
}
$('#stage-msg').addEventListener('click', (e) => {
  const b = e.target.closest('[data-knock]'); if (!b) return;
  e.stopPropagation();
  if (b.dataset.knock === 'ask') askToJoin();
  else { if (knocking.cancel) knocking.cancel(); knocking.state = 'idle'; knocking.code = null; render(); }
});

// ------------------------------------------------------------------ start
applyLook(); renderUpNext(); renderPeople(); render();
if (!invite.k) {
  // Opened without a party (the bare address, or an old home-screen shortcut): ask the host to let us in.
  link = 'knock';
  render();
} else if (profile) {
  // Browsers need a tap before they play sound, so returning visitors see "Tap to watch" over the video.
  connect();
} else {
  openProfile(true);
}


// ------------------------------------------------------------------ keep the screen on
// While a video plays or a game is on, ask the browser not to dim and lock the screen (Screen Wake Lock: iOS 16.4+,
// recent Chrome and Firefox). The browser drops the lock whenever the page is hidden, so it's asked for again.
let wakeLock = null;
function wantAwake() {
  const g = Games.state();
  return (!!state && state.playing) || (!!g && !!g.gameId && g.phase !== 'OVER');
}
async function updateWake() {
  if (!('wakeLock' in navigator)) return;
  const want = wantAwake() && document.visibilityState === 'visible';
  try {
    if (want && !wakeLock) { wakeLock = await navigator.wakeLock.request('screen'); wakeLock.addEventListener('release', () => { wakeLock = null; }); }
    else if (!want && wakeLock) { const l = wakeLock; wakeLock = null; await l.release(); }
  } catch (e) { wakeLock = null; /* refused (low battery, no gesture yet): try again next time */ }
}
setInterval(updateWake, 2000);
document.addEventListener('visibilitychange', updateWake);
document.addEventListener('click', updateWake);
