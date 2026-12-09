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
  prev: 'M6 6h2v12H6zm3.5 6l8.5 6V6z',
  up: 'M7.41 15.41L12 10.83l4.59 4.58L18 14l-6-6-6 6z',
  down: 'M7.41 8.59L12 13.17l4.59-4.58L18 10l-6 6-6-6 1.41-1.41z',
  del: 'M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z',
  drag: 'M20 9H4v2h16V9zM4 15h16v-2H4v2z',
  more: 'M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z',
  playNow: 'M10 16.5l6-4.5-6-4.5v9zM12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8z',
};
const svg = (name) => `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${ICON[name]}"/></svg>`;
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
function fmt(ms) {
  const t = Math.max(0, Math.floor(ms / 1000)); const h = Math.floor(t / 3600); const m = Math.floor((t % 3600) / 60); const s = t % 60;
  return h > 0 ? `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}` : `${m}:${String(s).padStart(2, '0')}`;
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
const nodeId = store.get('nodeId', null) || (() => { const id = newNodeId(); store.set('nodeId', id); return id; })();
let profile = store.get('profile', null); // { name, emoji, color }
const COLORS = ['BLUE', 'GREEN', 'RED', 'YELLOW', 'SLATE', 'SAND'];
const invite = Object.fromEntries(location.hash.replace(/^#/, '').split('&').filter((p) => p.includes('=')).map((p) => p.split('=').map(decodeURIComponent)));
const myProfile = () => ({ nodeId, name: profile.name, emoji: profile.emoji, color: profile.color, isWeb: true, role: 'MEMBER' });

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
let ws = null, sealed = null, link = 'connecting', refusal = null, mesh = null, started = false;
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
    const t3 = nowNs();
    let m; try { m = JSON.parse(text); } catch (e) { return; }
    switch (m.t) {
      case 'pong': clock.add(m.clientSendNs, m.serverRecvNs, m.serverSendNs, t3); break;
      case 'welcome': link = 'connected'; refusal = null; mesh = m.mesh; reportStats(); render(); break;
      case 'refuse': link = 'refused'; refusal = m.reason; render(); break;
      case 'state': if (newer(m, state)) { dlog(`state ${m.epoch} playing=${m.playing} waiting=${m.waiting}`); setState(m); render(); } break;
      case 'playlist': if (m.version > playlist.version) { playlist = m; renderUpNext(); render(); } break;
      case 'roster': {
        roster = m.members;
        const mine = roster.find((x) => x.profile.nodeId === nodeId);
        if (mine && profile && mine.profile.name !== profile.name) { profile.name = mine.profile.name; store.set('profile', profile); }
        renderPeople(); render(); break;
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

function setState(s) {
  const old = state;
  state = s;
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
function setRate(r) { if (video.playbackRate !== r) { video.playbackRate = r; video.defaultPlaybackRate = 1; } }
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
  const expected = positionAt(s, now);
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
let wakeLock = null;
async function keepAwake() { try { if ('wakeLock' in navigator && !wakeLock) { wakeLock = await navigator.wakeLock.request('screen'); wakeLock.addEventListener('release', () => { wakeLock = null; }); } } catch (e) { /* not allowed */ } }
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible' && started) keepAwake(); });

// ------------------------------------------------------------------ rendering
const itemById = (id) => playlist.items.find((i) => i.itemId === id);
const memberName = (id) => { const m = roster.find((x) => x.profile.nodeId === id); return m ? m.profile.name : null; };
function avatar(p, cls = '') { return `<span class="avatar av-${esc(p.color || 'BLUE')} ${cls}">${esc(p.emoji || '🙂')}</span>`; }

function render() {
  $('#party-name').textContent = mesh ? mesh.name : 'Slackr';
  if (mesh) document.title = `${mesh.name} · Slackr`;
  const st = $('#link-status');
  const people = roster.length;
  st.className = link === 'connected' ? 'live' : link === 'refused' ? 'bad' : 'muted';
  st.textContent = link === 'connected' ? `Live · ${people} ${people === 1 ? 'person' : 'people'}` :
    link === 'refused' ? "Couldn't join" : link === 'reconnecting' ? 'Reconnecting…' : 'Connecting…';
  if (profile) $('#me-btn').innerHTML = avatar(profile);

  const s = state;
  const msg = $('#stage-msg');
  const item = s && s.itemId ? itemById(s.itemId) : null;
  if (link === 'refused') msg.innerHTML = esc(refusal || "The host didn't let this browser join.");
  else if (link !== 'connected') msg.innerHTML = `<div><div class="spinner"></div>${link === 'reconnecting' ? 'Lost the host. Trying again…' : 'Joining…'}</div>`;
  else if (!s || !s.itemId) msg.innerHTML = playlist.items.length ? 'Nothing playing. Pick something from Up next.' : 'Nothing playing yet.<br>Add videos from the app on an Android phone.';
  else if (unsupported) msg.innerHTML = `This browser can't play this video (${esc(unsupported)}).<br>Ask whoever added it to convert it for everyone.`;
  else if (s.waiting) msg.innerHTML = '<div><div class="spinner"></div>Getting everyone ready…</div>';
  else msg.innerHTML = '';
  $('#start-btn').classList.toggle('hidden', started || link !== 'connected' || !s || !s.itemId);

  const playing = !!(s && (s.playing || s.waiting));
  const pb = $('#play-btn');
  pb.innerHTML = svg(playing ? 'pause' : 'play');
  pb.classList.toggle('playing', playing);
  pb.setAttribute('aria-label', playing ? 'Pause' : 'Play');
  pb.disabled = link !== 'connected' || playlist.items.length === 0;
  $('#prev-btn').disabled = !item;
  $('#next-btn').disabled = !item || playlist.currentIndex >= playlist.items.length - 1 && !playlist.loop;
  $('#seek').disabled = !item;
  $('#dur').textContent = fmt(s ? s.durationMs : 0);
  if (!playing) showControls(true);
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

let rowGesture = null; // a drag or swipe in progress: re-rendering waits until it ends
function renderUpNext() {
  if (rowGesture) { rowGesture.stale = true; return; }
  const el = $('#tab-next');
  const items = playlist.items;
  const head = `<div class="list-head"><span class="title">${items.length ? `${items.length} video${items.length === 1 ? '' : 's'}` : ''}</span>
    <button class="pill ${playlist.loop ? 'on' : ''}" data-act="loop" aria-pressed="${playlist.loop}">Loop</button>
    <button class="pill" data-act="shuffle">Shuffle the rest</button></div>`;
  if (!items.length) { el.innerHTML = `<div class="empty">Nothing queued yet.<br>Anyone with the app on an Android phone can add videos.</div>`; return; }
  el.innerHTML = head + `<div class="hint-line">Tap to play · swipe right to play next, left to remove · drag ≡ to reorder</div>` + items.map((it, i) => {
    const cur = i === playlist.currentIndex;
    const gone = playlist.unavailable.includes(it.itemId);
    const by = it.contributor.nodeId === nodeId ? 'you' : (memberName(it.contributor.nodeId) || it.contributor.name);
    const meta = cur ? '<span class="now">Now playing</span>' : gone ? 'Unavailable: whoever added it left' : `Added by ${esc(by)}`;
    return `<div class="row-wrap" data-id="${esc(it.itemId)}">
      <div class="swipe-bg next">${svg('next')}Play next</div><div class="swipe-bg del">Remove${svg('del')}</div>
      <div class="item ${cur ? 'current' : ''} ${gone ? 'unavailable' : ''}">
        <div class="handle" aria-label="Drag to reorder">${svg('drag')}</div>
        <div class="thumb" style="background-image:url('${thumbPath(esc(it.contentHash))}')"><span class="dur">${fmt(it.durationMs)}</span></div>
        <div class="item-text"><div class="item-title">${esc(it.title)}</div><div class="item-meta">${meta}</div></div>
      </div></div>`;
  }).join('');
}
$('#tab-next').addEventListener('click', (e) => {
  const b = e.target.closest('button'); if (!b) return;
  if (b.dataset.act === 'loop') return cmd('SET_LOOP', { loop: !playlist.loop });
  if (b.dataset.act === 'shuffle') return cmd('SHUFFLE_REST');
});

// Rows: tap = play now, swipe right = play next, swipe left = remove, drag the handle = reorder.
function playNextIndex(i) { return i > playlist.currentIndex ? playlist.currentIndex + 1 : playlist.currentIndex; }
$('#tab-next').addEventListener('pointerdown', (e) => {
  const wrap = e.target.closest('.row-wrap'); if (!wrap || e.button > 0) return;
  const row = wrap.querySelector('.item');
  const id = wrap.dataset.id;
  const g = { id, wrap, row, x0: e.clientX, y0: e.clientY, mode: e.target.closest('.handle') ? 'drag' : 'maybe', dx: 0, dy: 0, stale: false };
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
    const tags = [m.isHost ? 'host' : null, p.nodeId === nodeId ? 'you' : null, p.isWeb ? 'browser' : null].filter(Boolean).join(' · ');
    const st = m.stats;
    let sync = '';
    if (m.isHost) sync = '<span class="sync good">timekeeper</span>';
    else if (st && st.watching === false) sync = '<span class="sync">not watching</span>';
    else if (st && st.buffering) sync = '<span class="sync warn">loading</span>';
    else if (st) {
      const e = Math.round(st.syncErrorMs);
      sync = Math.abs(e) <= 20 ? `<span class="sync good">in sync</span>` : `<span class="sync warn">${e > 0 ? '+' : ''}${e} ms</span>`;
    }
    return `<div class="person">${avatar(p)}<div class="name">${esc(p.name)} <span class="tags">${tags ? '· ' + esc(tags) : ''}</span></div>${sync}</div>`;
  }).join('');
}

// ------------------------------------------------------------------ stats for nerds
function renderStats() {
  const s = state;
  const item = s && s.itemId ? itemById(s.itemId) : null;
  const q = video.getVideoPlaybackQuality ? video.getVideoPlaybackQuality() : null;
  const cls = (v) => Math.abs(v) <= 20 ? 'good' : Math.abs(v) <= 80 ? 'warn' : 'bad';
  const host = roster.find((m) => m.isHost);
  const src = item ? (item.sources.map(memberName).find(Boolean) || item.contributor.name) : null;
  const route = host ? (src && src !== host.profile.name ? `you → ${host.profile.name} → ${src} (source)` : `you → ${host.profile.name} (source)`) : '—';
  const bitrate = item && item.durationMs > 0 ? `${(item.sizeBytes * 8 / item.durationMs / 1000).toFixed(1)} Mbps` : '—';
  $('#stats').innerHTML = `
    <b>Clock</b> offset ${Math.abs(clock.offset) > 1e10 ? `${(clock.offset / 1e9).toFixed(3)} s` : `${(clock.offset / 1e6).toFixed(1)} ms`} · rtt ${isFinite(clock.bestRtt) ? (clock.bestRtt / 1e6).toFixed(1) : '—'} ms · jitter ${clock.jitterMs.toFixed(1)} ms<br>
    hops 1 · term ${s ? s.term : '—'} · epoch ${s ? s.epoch : '—'}<br>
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
function showControls(stay) {
  const c = $('#controls');
  c.classList.remove('faded');
  clearTimeout(controlsTimer);
  if (!stay && state && state.playing) controlsTimer = setTimeout(() => c.classList.add('faded'), 3000);
}
$('#stage').addEventListener('click', (e) => {
  if (holdTimer === 'fired') { holdTimer = null; return; }
  const c = $('#controls');
  if (e.target === c || e.target === video) { if (c.classList.contains('faded')) showControls(); else if (state && state.playing) c.classList.add('faded'); }
});
$('#stage').addEventListener('mousemove', () => showControls());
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
$('#prev-btn').innerHTML = svg('prev');
$('#next-btn').innerHTML = svg('next');
$('#next-btn').addEventListener('click', (e) => { e.stopPropagation(); userStart(); cmd('NEXT'); showControls(); });
$('#prev-btn').addEventListener('click', (e) => { e.stopPropagation(); userStart(); cmd('PREVIOUS'); showControls(); });
const seek = $('#seek');
seek.addEventListener('input', () => { dragging = true; showControls(true); if (state) $('#pos').textContent = fmt(state.durationMs * seek.value / 1000); });
seek.addEventListener('change', () => { dragging = false; if (state) cmd('SEEK', { positionMs: Math.round(state.durationMs * seek.value / 1000) }); showControls(); });

document.querySelectorAll('.tab').forEach((t) => t.addEventListener('click', () => {
  document.querySelectorAll('.tab').forEach((x) => x.classList.toggle('active', x === t));
  $('#tab-next').classList.toggle('hidden', t.dataset.tab !== 'next');
  $('#tab-people').classList.toggle('hidden', t.dataset.tab !== 'people');
}));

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
  renderProfileForm();
  $('#profile-dlg').showModal();
  const sel = $('#pf-emoji .sel');
  if (sel) sel.scrollIntoView({ inline: 'center', block: 'nearest' });
}
$('#pf-emoji').addEventListener('click', (e) => { const b = e.target.closest('button'); if (b) { draft.emoji = b.textContent; renderProfileForm(); } });
$('#pf-colors').addEventListener('click', (e) => { const b = e.target.closest('button'); if (b) { draft.color = b.dataset.c; renderProfileForm(); } });
$('#pf-roll').addEventListener('click', async () => { const s = await suggestName(); if (s) { draft.name = s.name; draft.emoji = s.emoji; $('#pf-name').value = s.name; renderProfileForm(); } });
$('#profile-form').addEventListener('submit', () => {
  draft.name = $('#pf-name').value.replace(/\s+/g, ' ').trim().slice(0, 32) || draft.name;
  const firstTime = !profile;
  profile = draft;
  store.set('profile', profile);
  if (firstTime) { userStart(); connect(); } else { send({ t: 'profile', profile: myProfile() }); setStats($('#pf-stats').checked); }
  render();
});
$('#profile-dlg').addEventListener('cancel', (e) => { if (!profile) e.preventDefault(); });
$('#me-btn').addEventListener('click', () => { if (profile) openProfile(false); });

// ------------------------------------------------------------------ iOS "Add to Home Screen" hint, once
if (IS_IOS && !navigator.standalone && !store.get('a2hsShown', false)) {
  $('#a2hs').classList.remove('hidden');
  $('#a2hs-close').addEventListener('click', () => { $('#a2hs').classList.add('hidden'); store.set('a2hsShown', true); });
}

// ------------------------------------------------------------------ start
renderUpNext(); renderPeople(); render();
if (profile) {
  // Browsers need a tap before they play sound, so returning visitors see "Tap to watch" over the video.
  connect();
} else {
  openProfile(true);
}
