// SPDX-License-Identifier: GPL-3.0-or-later
// The Games tab: Trivial Dispute (trivia night), and the effects kit every game shares: confetti, rubber stamps,
// scores that count up, a squiggly countdown, a race track, the announcer and the awards. The host runs the game;
// the countdown is on mesh time, so it ends at the same moment on every screen. Uses app.js's globals ($, esc, send,
// nodeId, roster, modState, isMod, muteOf, meshNowNs, tab) and cast.js.
'use strict';
const Games = (() => {
  let g = {};            // the game as the host last sent it
  let shown = '';        // what's on screen (phase + question), so updates within it don't restart the animations
  let myPick = { q: null, i: -1 };
  let length = 1;
  let me = null;         // this person's character on screen
  let seenDisputes = 0;
  const DIFF = ['Easy', 'Medium', 'Hard'], POINTS = [100, 200, 300];
  const LENGTHS = [['Quick', 2, 3], ['Standard', 3, 5], ['Long', 5, 6]];
  const AWARD_POSE = { CHAMPION: 'TROPHY', SHARPSHOOTER: 'POINT', ON_FIRE: 'CHEER', QUICK_DRAW: 'WAVE', SLOW_AND_STEADY: 'THINK',
    CONFIDENTLY_WRONG: 'SHRUG', LITIGATOR: 'SMUG', SHOWED_UP: 'IDLE' };
  const el = () => $('#tab-games');
  const running = () => !!g.gameId && g.phase !== 'OVER';
  const mayStart = () => !muteOf(nodeId) && (isMod(nodeId) || modState.mode !== 'MODERATED');
  const leftMs = () => Math.min(g.phaseMs || 0, Math.max(0, Math.round(((g.deadlineMeshNs || 0) - meshNowNs()) / 1e6)));
  const colorOf = (id) => { const m = roster.find((r) => r.profile.nodeId === id); return (m && m.profile.color) || 'SLATE'; };
  const nameOf = (id) => esc((g.names || {})[id] || '?');
  const buzz = (p) => { if (!Cast.reduced() && navigator.vibrate) navigator.vibrate(p); };

  function waiting() {
    if (!running()) return false;
    if (g.phase === 'VOTING') return !(g.votes || {})[nodeId];
    if (g.phase === 'QUESTION') return !(g.answered || []).includes(nodeId);
    return false;
  }

  // ------------------------------------------------------------------ the effects kit

  /** Confetti over the tab, in the brand's colors (and the winner's). Physics, spin, and gone in three seconds. */
  function confetti(n = 120, colors) {
    if (Cast.reduced()) return;
    const host = el();
    const c = document.createElement('canvas');
    c.className = 'confetti';
    host.appendChild(c);
    const w = c.width = host.clientWidth * devicePixelRatio, h = c.height = host.clientHeight * devicePixelRatio;
    const cols = colors || ['#36c5f0', '#2eb67d', '#e01e5a', '#ecb22e'];
    const ps = Array.from({ length: n }, () => ({
      x: w * (0.2 + Math.random() * 0.6), y: h * 0.35, vx: (Math.random() - 0.5) * w * 0.02, vy: -h * (0.012 + Math.random() * 0.02),
      r: Math.random() * Math.PI, vr: (Math.random() - 0.5) * 0.4, s: (4 + Math.random() * 6) * devicePixelRatio,
      c: cols[Math.floor(Math.random() * cols.length)], round: Math.random() < 0.3,
    }));
    const g2 = c.getContext('2d');
    const t0 = performance.now();
    (function step(now) {
      const t = (now - t0) / 1000;
      g2.clearRect(0, 0, w, h);
      for (const p of ps) {
        p.vy += h * 0.0009; p.vx *= 0.99; p.x += p.vx; p.y += p.vy; p.r += p.vr;
        g2.save(); g2.translate(p.x, p.y); g2.rotate(p.r); g2.globalAlpha = Math.max(0, 1 - Math.max(0, t - 2) );
        g2.fillStyle = p.c;
        if (p.round) { g2.beginPath(); g2.arc(0, 0, p.s / 2, 0, Math.PI * 2); g2.fill(); } else g2.fillRect(-p.s / 2, -p.s / 4, p.s, p.s / 2);
        g2.restore();
      }
      if (t < 3) requestAnimationFrame(step); else c.remove();
    })(t0);
  }

  /** A rubber stamp that thumps down on [target] (and gives the tab a little shake). */
  function stamp(target, text, color = '#e01e5a') {
    if (!target) return;
    const s = document.createElement('div');
    s.className = 'stamp' + (Cast.reduced() ? ' still' : '');
    s.style.setProperty('--ink', color);
    s.style.setProperty('--tilt', `${-14 + Math.random() * 10}deg`);
    s.textContent = text;
    target.appendChild(s);
    if (!Cast.reduced()) { el().classList.remove('jolt'); void el().offsetWidth; el().classList.add('jolt'); }
    buzz(30);
  }

  /** Counts a number up, slot-machine style. */
  function countUp(node, from, to, ms = 900) {
    if (!node) return;
    if (Cast.reduced() || from === to) { node.textContent = to; return; }
    const t0 = performance.now();
    (function step(now) {
      const p = Math.min(1, (now - t0) / ms), e = 1 - Math.pow(1 - p, 3);
      node.textContent = Math.round(from + (to - from) * e);
      if (p < 1) requestAnimationFrame(step);
    })(t0);
  }

  /** The countdown: a wavy line that gets shorter as time runs out, and livelier near the end. */
  let sqPhase = 0, sqLast = performance.now();
  function squiggle() {
    const svg = $('#g-squiggle'); if (!svg) return;
    const left = leftMs(), frac = g.phaseMs ? Math.min(1, left / g.phaseMs) : 0;
    const W = 300, H = 16, len = W * frac;
    const urgency = 1 - frac;
    // The wave's position builds up frame by frame (speeding up stays smooth); the wavelength stays put.
    const now = performance.now(), dt = Math.min(0.1, Math.max(0, (now - sqLast) / 1000));
    sqLast = now;
    if (!Cast.reduced()) sqPhase = (sqPhase + dt * (3 + urgency * 9)) % (Math.PI * 2000);
    const amp = 1.5 + urgency * 3.5, wavelength = W / 12;
    const y = (x) => (H / 2 + Math.sin((x / wavelength) * Math.PI * 2 - sqPhase) * amp).toFixed(2);
    let d = `M 0 ${y(0)}`;
    for (let x = 2; x <= len; x += 2) d += ` L ${x} ${y(x)}`;
    svg.querySelector('path').setAttribute('d', len > 1 ? d : '');
    const secs = $('#g-left');
    if (secs) {
      const s = Math.ceil(left / 1000);
      if (secs.textContent !== `${s}`) {
        secs.textContent = s;
        if (g.phase === 'QUESTION' && s <= 5 && s > 0 && !(g.answered || []).includes(nodeId)) { secs.classList.remove('beat'); void secs.offsetWidth; secs.classList.add('beat'); buzz(12); }
      }
      secs.classList.toggle('urgent', g.phase === 'QUESTION' && left < 5000);
    }
  }
  // Every screen refresh while a game is on screen (smooth), resting otherwise.
  (function tick() { if (tab === 'games' && running()) squiggle(); else sqLast = performance.now(); requestAnimationFrame(tick); })();

  // ------------------------------------------------------------------ rendering

  function onState(m) {
    if (!(m.version > (g.version ?? -1) || m.gameId !== g.gameId)) return;
    const was = g;
    g = m;
    // Things worth reacting to even when the tab isn't open.
    if (was.phase !== g.phase && g.phase === 'OVER' && (g.winners || []).includes(nodeId)) buzz([40, 60, 40, 60, 120]);
    if (was.phase && was.phase !== 'OVER' && g.phase === 'OVER' && was.gameId === g.gameId) Play.setView('trivia'); // its awards
    render();
  }

  function render() {
    $('#game-dot').classList.toggle('hidden', !((waiting() || Play.waiting()) && tab !== 'games'));
    if (tab !== 'games') { shown = ''; return; }
    // The other games (play.js), or the list of games, unless trivia is on or picked.
    if (!running() && (Play.running() || Play.view() !== 'trivia')) { shown = ''; Play.render(); return; }
    const key = running() ? `${g.gameId}/${g.phase}/${g.round}/${g.number}` : `lobby/${g.gameId}/${g.phase}`;
    if (key !== shown) { shown = key; full(); } else update();
  }

  function header() {
    const title = g.phase === 'VOTING' ? `Round ${g.round} of ${g.rounds}` : g.phase === 'SCORES' ? `After round ${g.round} of ${g.rounds}`
      : `Round ${g.round} of ${g.rounds} · ${esc(g.category === 'Anything' ? 'A bit of everything' : g.category)} · ${g.number}/${g.perRound}`;
    return `<div class="td-top"><div class="td-logo">Trivial <span>Dispute</span></div>
      <div class="td-meta"><span>${title}</span><b id="g-left"></b></div>
      <svg id="g-squiggle" class="g-squiggle ${g.phase.toLowerCase()}" viewBox="0 0 300 16" preserveAspectRatio="none"><path d=""/></svg></div>
      ${g.final && g.phase !== 'SCORES' ? '<div class="td-final">Final round · double points</div>' : ''}`;
  }

  function announcer() {
    return g.quip ? `<div class="td-host"><div class="td-host-cast"></div><div class="td-bubble">${esc(g.quip)}</div></div>` : '';
  }

  function full() {
    const box = el();
    if (!running()) { lobby(box); return; }
    let h = header();
    if (g.phase === 'VOTING') {
      h += announcer();
      h += `<div class="g-votes">${g.categories.map((c, i) => `<button class="g-choice pop" style="--i:${i}" data-gvote="${esc(c)}">
        <span class="g-label">${c === 'Anything' ? 'A bit of everything' : esc(c)}</span><span class="g-count"></span></button>`).join('')}</div>
        <p class="muted small" id="g-vote-note"></p>`;
    } else if (g.phase === 'QUESTION' || g.phase === 'REVEAL') {
      const q = g.question, reveal = g.phase === 'REVEAL';
      h += `<div class="td-card${reveal ? '' : ' deal'}" id="g-card"><div class="g-diff d${q.difficulty}">${DIFF[q.difficulty] || ''} · ${(POINTS[q.difficulty] || 0) * (g.final ? 2 : 1)} points</div>
        <div class="g-q">${esc(q.text)}</div></div>
        <div class="td-play"><div class="g-choices">${q.choices.map((c, i) => `<button class="g-choice${reveal ? '' : ' pop'}" style="--i:${i}" data-gpick="${i}">
          <b class="g-letter">${'ABCD'[i]}</b><span class="g-label">${esc(c)}</span><span class="g-who"></span></button>`).join('')}</div>
          <div class="td-me"></div></div>
        <div class="g-status" id="g-status"></div>`;
      if (reveal) h += announcer() + `<div class="td-actions"><button class="td-dispute" id="g-dispute">I dispute this</button></div>`;
    } else if (g.phase === 'SCORES') {
      h += announcer() + race(true);
    }
    if (g.startedBy === nodeId || isMod(nodeId)) h += `<button class="g-end" id="g-end">End the game</button>`;
    box.innerHTML = h;
    // Characters: the announcer, and this person reacting.
    const host = box.querySelector('.td-host-cast');
    if (host) host.appendChild(Cast.make('YELLOW', g.phase === 'SCORES' ? 'POINT' : g.phase === 'VOTING' ? 'WAVE' : 'SMUG'));
    const spot = box.querySelector('.td-me');
    me = null;
    if (spot) { me = Cast.make(colorOf(nodeId), 'THINK'); spot.appendChild(me); }
    if (g.phase === 'REVEAL') reveal();
    if (g.phase === 'SCORES') raceGo();
    seenDisputes = (g.disputes || []).length;
    update();
    squiggle();
  }

  function update() {
    const box = el();
    if (g.phase === 'VOTING') {
      const counts = {}; Object.values(g.votes || {}).forEach((c) => { counts[c] = (counts[c] || 0) + 1; });
      const mine = (g.votes || {})[nodeId];
      box.querySelectorAll('[data-gvote]').forEach((b) => {
        const c = b.dataset.gvote, n = counts[c] || 0;
        b.classList.toggle('chosen', c === mine);
        const cnt = b.querySelector('.g-count');
        if (cnt.textContent !== (n ? `${n}` : '')) { cnt.textContent = n ? `${n}` : ''; cnt.classList.remove('bump'); void cnt.offsetWidth; cnt.classList.add('bump'); }
      });
      const note = $('#g-vote-note');
      if (note) note.textContent = mine ? "Voted. You can change it until time's up." : 'Most votes wins. A tie is settled at random.';
    } else if (g.phase === 'QUESTION') {
      const q = g.question;
      const picked = myPick.q === q.id && myPick.i >= 0 ? myPick.i : null;
      box.querySelectorAll('[data-gpick]').forEach((b) => { b.disabled = picked != null; b.classList.toggle('chosen', +b.dataset.gpick === picked); });
      const n = (g.answered || []).length;
      const st = $('#g-status');
      if (st) st.textContent = picked != null ? `Locked in. ${n} answered so far.` : `${n} answered so far.`;
      if (me) Cast.set(me, picked != null ? 'SMUG' : 'THINK');
    } else if (g.phase === 'REVEAL') {
      // A new dispute stamps the question on everyone's screen.
      const d = (g.disputes || []).length;
      if (d > seenDisputes) {
        stamp($('#g-card'), d > 1 ? `Disputed ×${d}` : 'Disputed');
        seenDisputes = d;
      }
      const btn = $('#g-dispute');
      if (btn) btn.disabled = (g.disputes || []).includes(nodeId);
    }
  }

  /** The reveal: wrong answers shake and fade, the right one bounces and glows, and this person's character reacts. */
  function reveal() {
    const box = el();
    const q = g.question;
    const picked = (g.picks || {})[nodeId] ?? (myPick.q === q.id && myPick.i >= 0 ? myPick.i : null);
    box.querySelectorAll('[data-gpick]').forEach((b) => {
      const i = +b.dataset.gpick;
      b.disabled = true;
      b.classList.add(i === g.correct ? 'right' : i === picked ? 'wrong' : 'dim');
      const who = Object.entries(g.picks || {}).filter(([, p]) => p === i).map(([id]) => id);
      b.querySelector('.g-who').innerHTML = who.map((id) => `<span class="g-dot" style="--c:${Cast.COLOR[colorOf(id)]}" title="${nameOf(id)}">${nameOf(id)}</span>`).join('');
    });
    const gained = (g.gained || {})[nodeId];
    const streak = (g.streaks || {})[nodeId] || 0;
    const st = $('#g-status');
    if (gained) {
      st.innerHTML = `<span class="g-good">Right! +<span id="g-plus">0</span></span>${streak >= 2 ? ` <span class="g-streak">${flame()}${streak} in a row</span>` : ''}`;
      countUp($('#g-plus'), 0, gained, 700);
      if (me) Cast.set(me, 'CHEER', { hop: true });
      confetti(60);
      buzz([20, 50, 20]);
    } else if (picked != null) {
      st.innerHTML = `<span class="g-bad">Not this time.</span>`;
      if (me) Cast.set(me, 'FACEPALM', { wobble: true });
      buzz(80);
    } else {
      st.textContent = "Time's up.";
      if (me) Cast.set(me, 'SHRUG');
    }
    const btn = $('#g-dispute');
    if (btn) btn.disabled = (g.disputes || []).includes(nodeId);
  }

  const flame = () => `<svg class="g-flame" viewBox="0 0 24 24"><path d="M13.5.67s.74 2.65.74 4.8c0 2.06-1.35 3.73-3.41 3.73-2.07 0-3.63-1.67-3.63-3.73l.03-.36C5.21 7.51 4 10.62 4 14c0 4.42 3.58 8 8 8s8-3.58 8-8C20 8.61 17.41 3.8 13.5.67zM11.71 19c-1.78 0-3.22-1.4-3.22-3.14 0-1.62 1.05-2.76 2.81-3.12 1.77-.36 3.6-1.21 4.62-2.58.39 1.29.59 2.65.59 4.04 0 2.65-2.15 4.8-4.8 4.8z"/></svg>`;

  /** Everyone as a character on a race track, as far along as their score; the scores count up as they run. */
  function race(big) {
    const rows = Object.entries(g.scores || {}).sort((a, b) => b[1] - a[1]).slice(0, big ? 12 : 5);
    if (!rows.length) return '';
    return `<div class="g-race">${rows.map(([id, p], i) => `<div class="g-lane${id === nodeId ? ' me' : ''}" data-id="${esc(id)}" data-score="${p}">
      <span class="g-place">${i + 1}</span><div class="g-track"><div class="g-runner" style="--x:0"></div></div>
      <span class="g-name">${nameOf(id)}</span><b class="g-score">0</b></div>`).join('')}</div>`;
  }
  function raceGo() {
    const lanes = [...el().querySelectorAll('.g-lane')];
    const top = Math.max(1, ...lanes.map((l) => +l.dataset.score));
    lanes.forEach((l, i) => {
      const runner = l.querySelector('.g-runner');
      const c = Cast.make(colorOf(l.dataset.id), 'IDLE', { running: true });
      runner.appendChild(c);
      const to = +l.dataset.score;
      setTimeout(() => {
        runner.style.setProperty('--x', `${(to / top) * 100}`);
        countUp(l.querySelector('.g-score'), 0, to, 1200);
        setTimeout(() => { c._cast.running = false; Cast.set(c, i === 0 && to > 0 ? 'CHEER' : 'IDLE', { hop: i === 0 && to > 0 }); }, 1300);
      }, 150 + i * 90);
    });
  }

  function lobby(box) {
    let h = `<button class="text-btn p-back" data-pview="list">‹ All games</button><div class="td-hero"><div class="td-logo big">Trivial <span>Dispute</span></div>
      <div class="td-lineup"></div>
      <p class="muted">Everyone answers on their own screen. Quick right answers score more, harder questions are worth more,
      and the last round counts double. The video keeps playing, and nobody has to play.</p></div>`;
    if (g.gameId && (g.awards || []).length) {
      h += `${g.quip ? `<div class="td-host"><div class="td-host-cast"></div><div class="td-bubble">${esc(g.quip)}</div></div>` : ''}
        <h4>Awards</h4><div class="g-awards">${g.awards.map((a, i) => `<div class="g-award pop${a.kind === 'CHAMPION' ? ' gold' : ''}" style="--i:${i}" data-id="${esc(a.nodeId)}" data-kind="${a.kind}">
          <div class="g-award-cast"></div><div><b>${esc(a.title)}</b><div class="g-award-who">${nameOf(a.nodeId)}</div><div class="muted small">${esc(a.line)}</div></div></div>`).join('')}</div>`;
    }
    if (mayStart()) {
      h += `<div class="g-lengths">${LENGTHS.map((l, i) => `<button class="pill${i === length ? ' on' : ''}" data-glen="${i}">${l[0]} · ${l[1]}×${l[2]}</button>`).join('')}</div>
        <button class="primary g-wide td-go" id="g-start">Start Trivial Dispute</button>`;
    } else h += `<p class="muted">A moderator can start a game.</p>`;
    const d = g.daily || {};
    if (Object.keys(d.points || {}).length) {
      const rows = Object.entries(d.points).sort((a, b) => b[1] - a[1]).slice(0, 10);
      h += `<h4>Today's board</h4><div class="g-board">${rows.map(([id, p], i) => `<div class="g-row${id === nodeId ? ' me' : ''}"><span class="g-place">${i + 1}</span>
        <span class="g-name">${esc(d.names[id] || '?')}</span>${d.wins && d.wins[id] ? `<span class="g-wins">${d.wins[id]} ${d.wins[id] === 1 ? 'win' : 'wins'}</span>` : ''}<b>${p}</b></div>`).join('')}
        <div class="muted small">Resets at midnight.</div></div>`;
    }
    h += `<p class="muted small">Questions from the <a href="https://opentdb.com" target="_blank" rel="noopener">Open Trivia Database</a>, CC BY-SA 4.0.</p>`;
    box.innerHTML = h;
    const line = box.querySelector('.td-lineup');
    [['BLUE', 'WAVE'], ['GREEN', 'THINK'], ['RED', 'CHEER'], ['YELLOW', 'SMUG']].forEach(([c, p]) => line.appendChild(Cast.make(c, p)));
    const host = box.querySelector('.td-host-cast');
    if (host) host.appendChild(Cast.make('YELLOW', 'POINT'));
    box.querySelectorAll('.g-award').forEach((a) => a.querySelector('.g-award-cast').appendChild(Cast.make(colorOf(a.dataset.id), AWARD_POSE[a.dataset.kind] || 'IDLE')));
    // Just finished: confetti in the winner's colors.
    if (g.gameId && g.phase === 'OVER' && (g.winners || []).length && g._celebrated !== true) {
      g._celebrated = true;
      confetti(160, [...new Set(g.winners.map((id) => Cast.COLOR[colorOf(id)])), '#f5b82e', '#ffffff']);
    }
  }

  el().addEventListener('click', (e) => {
    const t = e.target.closest('button'); if (!t) return;
    if (t.dataset.glen) { length = +t.dataset.glen; shown = ''; render(); }
    else if (t.id === 'g-start') { const L = LENGTHS[length]; send({ t: 'gameCmd', action: 'START', rounds: L[1], perRound: L[2] }); }
    else if (t.id === 'g-end') send({ t: 'gameCmd', action: 'END' });
    else if (t.id === 'g-dispute' && g.question) { t.disabled = true; send({ t: 'gameCmd', action: 'DISPUTE', questionId: g.question.id }); }
    else if (t.dataset.gvote) { buzz(10); send({ t: 'gameCmd', action: 'VOTE', category: t.dataset.gvote }); }
    else if (t.dataset.gpick && g.question && g.phase === 'QUESTION') {
      myPick = { q: g.question.id, i: +t.dataset.gpick };
      buzz(25);
      send({ t: 'gameCmd', action: 'ANSWER', questionId: g.question.id, pick: myPick.i });
      update();
    }
  });

  return { onState, render, leftMs, state: () => g, confetti, stamp, countUp };
})();
