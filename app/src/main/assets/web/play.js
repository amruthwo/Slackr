// SPDX-License-Identifier: GPL-3.0-or-later
// The other party games on the Games tab: the list of games, and Blamr, Wouldja Rathr, Fibberish, Sketchy, Spyfail,
// Crimes Against Productivity, Bingeo, Pinpointless (globe.js) and Red Flags. The host runs them (core Play.kt); what only you may see (your cards, your
// role, your word) comes in a "secret", and Sketchy's drawing in "ink". Uses app.js's globals ($, esc, send, nodeId,
// roster, isMod, muteOf, modState, meshNowNs, tab, avatar), cast.js and games.js (confetti, stamps, count-ups).
'use strict';
const Play = (() => {
  let p = {};              // the game as the host last sent it
  let sec = null;          // what only this person may see
  let board = { gameId: '', round: 0, strokes: [] };
  let view = 'list';       // what the tab shows when nothing's on: the list, a game's start screen, or 'trivia'
  let shown = '';
  let opts = {};           // the start screen's choices, per game
  let mine = {};           // this phase: what I picked or played (before the host says so)
  let peek = false;        // Spyfail: the role card turned over
  const el = () => $('#tab-games');

  const GAMES = {
    trivia: { title: ['Trivial ', 'Dispute'], c: ['#36c5f0', '#e01e5a'], pose: 'THINK', cast: 'BLUE', min: 1,
      about: 'Trivia night. Quick right answers score more, and the last round counts double.' },
    blamr: { title: ['Blam', 'r'], c: ['#e01e5a', '#ecb22e'], pose: 'POINT', cast: 'RED', min: 2,
      about: "Who's most likely to…? Everyone votes for someone in the room. Side with the room to score.",
      lengths: [['Quick', 6], ['Standard', 10], ['Long', 15]], spicy: ['Clean', 'Spicy (18+)'] },
    rathr: { title: ['Wouldja ', 'Rathr'], c: ['#2eb67d', '#36c5f0'], pose: 'THINK', cast: 'GREEN', min: 2,
      about: 'Two choices, no fence-sitting. Pick the side the room picks to score.',
      lengths: [['Quick', 6], ['Standard', 10], ['Long', 15]], spicy: ['Clean', 'Spicy (18+)'] },
    fib: { title: ['Fibber', 'ish'], c: ['#ecb22e', '#e01e5a'], pose: 'SMUG', cast: 'YELLOW', min: 2,
      about: 'Write fake answers to three real questions, then find the truth among everyone\'s lies. Points for the truth, and for everyone you fool.',
      lengths: [['1 round', 1], ['2 rounds', 2], ['3 rounds', 3]] },
    sketchy: { title: ['Sketch', 'y'], c: ['#36c5f0', '#2eb67d'], pose: 'WAVE', cast: 'BLUE', min: 2,
      about: 'Take turns drawing a word while everyone else guesses. Quicker guesses score more.',
      lengths: [['Quick', 1, 60], ['Standard', 2, 80], ['Long', 3, 80]], spicy: ['Easy', 'Hard'], lengthLabel: (l) => `${l[0]} · ${l[1]}× each` },
    spyfail: { title: ['Spy', 'fail'], c: ['#e01e5a', '#36c5f0'], pose: 'SMUG', cast: 'RED', min: 3,
      about: 'Everyone knows the place except the spy. Ask each other questions, out loud or in chat, and catch the spy before they work it out.',
      lengths: [['Quick', 3, 180], ['Standard', 4, 300], ['Long', 6, 420]], lengthLabel: (l) => `${l[0]} · ${l[1]}× ${l[2] / 60} min` },
    cards: { title: ['Crimes Against ', 'Productivity'], c: ['var(--text)', '#e01e5a'], pose: 'CHEER', cast: 'YELLOW', min: 3,
      about: 'Fill in the blank with the funniest card in your hand. A judge, a different one each round, picks the best.',
      lengths: [['Quick', 6], ['Standard', 10], ['Long', 15]], spicy: ['Office-safe', 'Unfiltered (18+)'] },
    bingeo: { title: ['Binge', 'o'], c: ['#ecb22e', '#2eb67d'], pose: 'CHEER', cast: 'GREEN', min: 1,
      about: 'Movie bingo while you watch. Mark a square when it happens on screen (or in the room). Five in a row wins.' },
    pin: { title: ['Pin', 'pointless'], c: ['#2eb67d', '#36c5f0'], pose: 'POINT', cast: 'GREEN', min: 1,
      about: 'Find the city on a globe with no borders and no labels. The closer your pin, the more you score. 20 seconds each.',
      lengths: [['3 cities', 3], ['5 cities', 5], ['9 cities', 9]], lengthLabel: (l) => l[0] },
    flags: { title: ['Red ', 'Flags'], c: ['#e01e5a', 'var(--text)'], pose: 'THINK', cast: 'RED', min: 1,
      about: 'Whose flag is it? Four countries to pick from, and the wrong ones look a lot like it. 10 seconds each; quick answers score more.',
      lengths: [['5 flags', 5], ['10 flags', 10], ['15 flags', 15]], lengthLabel: (l) => l[0] },
  };
  const ORDER = ['trivia', 'blamr', 'rathr', 'fib', 'sketchy', 'spyfail', 'cards', 'bingeo', 'pin', 'flags'];
  const INK = ['#1d1c1d', '#e01e5a', '#36c5f0', '#2eb67d', '#ecb22e', '#8e44ad', '#8b5a2b', '#ffffff'];
  const WIDTHS = [2, 6, 14];

  const running = () => !!p.gameId && p.phase !== 'OVER';
  /** Joining is optional: in the game, or watching it. */
  const inGame = () => (p.players || []).includes(nodeId);
  const joinView = () => running() && (p.phase === 'JOIN' || !inGame());
  const mayStart = () => !muteOf(nodeId) && (isMod(nodeId) || modState.mode !== 'MODERATED');
  const leftMs = () => p.deadlineMeshNs ? Math.max(0, Math.round((p.deadlineMeshNs - meshNowNs()) / 1e6)) : 0;
  const person = (id) => { const m = roster.find((r) => r.profile.nodeId === id); return m ? m.profile : { nodeId: id, name: (p.names || {})[id] || '?', emoji: '🙂', color: 'SLATE' }; };
  const colorOf = (id) => person(id).color || 'SLATE';
  const nameOf = (id) => esc((p.names || {})[id] || person(id).name || '?');
  const acted = (id = nodeId) => (p.acted || []).includes(id);
  const buzz = (x) => { if (!Cast.reduced() && navigator.vibrate) navigator.vibrate(x); };
  const logo = (k, big) => { const g = GAMES[k]; return `<div class="td-logo${big ? ' big' : ''}" style="color:${g.c[0]}">${esc(g.title[0])}<span style="color:${g.c[1]}">${esc(g.title[1])}</span></div>`; };
  const people = () => roster.length;

  /** Something here wants this person (the tab shows a dot). */
  function waiting() {
    if (!running()) return false;
    switch (p.phase) {
      case 'PICK': return !acted();
      case 'WRITE': return !acted();
      case 'PLAY': return p.kind === 'cards' && p.lead !== nodeId && !acted();
      case 'JUDGE': case 'CHOOSE': return p.lead === nodeId;
      case 'LAST': return !!(sec && sec.spy);
      default: return false;
    }
  }
  /** Bingeo is played while watching: the video keeps its size. */
  const watchAlong = () => running() && p.kind === 'bingeo';

  // ------------------------------------------------------------------ from the host

  function onState(m) {
    if (!(m.version > (p.version ?? -1) || m.gameId !== p.gameId)) return;
    const was = p;
    p = m;
    if (was.gameId !== p.gameId || was.phase !== p.phase || was.round !== p.round) mine = {};
    if (was.gameId !== p.gameId) peek = false;
    if (p.phase === 'OVER' && was.phase && was.phase !== 'OVER' && was.gameId === p.gameId) {
      view = p.kind;
      if ((p.winners || []).includes(nodeId)) buzz([40, 60, 40, 60, 120]);
    }
    document.body.classList.toggle('gaming', tab === 'games' && !watchAlong());
    if (typeof applySplit === 'function') applySplit();
    Games.render();
  }
  function onSecret(m) {
    if (sec && sec.gameId === m.gameId && m.version <= sec.version) return;
    const before = secretShown();
    sec = m;
    // It often comes just after the state it goes with: draw the screen again if it changes what's on it (the words
    // to pick from, your hand, your role, your card); smaller changes (marks, a note) are just updated.
    if (secretShown() !== before) shown = '';
    Games.render();
  }
  const secretShown = () => { const s = mySecret(); return s ? JSON.stringify([s.words, s.word, s.spy, s.place, s.role, s.card, p.phase === 'PLAY' ? s.hand : null]) : ''; };
  /** A piece of the drawing. My own strokes are already drawn here, unless the host is catching me up. */
  function onInk(m) {
    if (m.by === nodeId && !m.full && !m.clear) return;
    addInk(m);
  }
  function addInk(m) {
    if (m.gameId !== board.gameId || m.round !== board.round) board = { gameId: m.gameId, round: m.round, strokes: [] };
    if (m.clear) board.strokes = [];
    else if (m.undo) board.strokes.pop();
    else {
      const s = board.strokes.find((x) => x.id === m.id);
      if (!s) board.strokes.push({ id: m.id, color: m.color, width: m.width, pts: [...m.pts] });
      else if (m.full) s.pts = [...m.pts];
      else s.pts.push(...m.pts);
    }
    paint();
  }
  const mySecret = () => (sec && sec.gameId === p.gameId ? sec : null);

  // ------------------------------------------------------------------ rendering

  function render() {
    const box = el();
    let key;
    if (joinView()) key = `join/${p.gameId}/${p.phase}/${(p.players || []).join()}/${(p.passed || []).includes(nodeId)}`;
    else if (running()) key = `${p.gameId}/${p.phase}/${p.round}/${p.lead}`;
    else if (view === 'list') key = 'list';
    else key = `lobby/${view}/${p.gameId}/${p.phase}`;
    if (key !== shown) { shown = key; full(box); } else update(box);
  }

  function full(box) {
    if (!running()) { view === 'list' ? list(box) : lobby(box, view); return; }
    if (p.kind === 'pin') Globe.load(); // the earth's picture starts coming while people join
    if (joinView()) { box.innerHTML = header() + joinHtml(); update(box); wave(); return; }
    const k = p.kind;
    let h = header();
    h += ({ blamr: blamrHtml, rathr: rathrHtml, fib: fibHtml, sketchy: sketchyHtml, spyfail: spyHtml, cards: cardsHtml, bingeo: bingeoHtml, pin: pinHtml, flags: flagsHtml }[k] || (() => ''))();
    if (p.startedBy === nodeId || isMod(nodeId)) h += `<button class="g-end" id="p-end">End the game</button>`;
    box.innerHTML = h;
    casts(box);
    if (k === 'sketchy') canvasUp();
    if (k === 'pin') globeUp();
    if (k === 'flags') fitTo('.p-flag', 4 / 3, 150, 340);
    if (p.phase === 'REVEAL') revealFx();
    update(box);
    wave();
  }

  function header() {
    const phaseText = {
      blamr: { PICK: 'Point a finger', REVEAL: 'The verdict' }, rathr: { PICK: 'Pick a side', REVEAL: 'The room says' },
      fib: { WRITE: 'Write fake answers', PICK: `Question ${(p.step || 0) + 1} of ${(p.prompts || []).length} · Find the truth`, REVEAL: `Question ${(p.step || 0) + 1} of ${(p.prompts || []).length} · The truth` },
      sketchy: { CHOOSE: `${nameOf(p.lead)} draws next`, DRAW: p.lead === nodeId ? 'You\'re drawing' : 'Guess the drawing', REVEAL: 'It was…' },
      spyfail: { TALK: 'Find the spy', PICK: 'Vote', LAST: 'The spy\'s last chance', REVEAL: 'Unmasked' },
      cards: { PLAY: p.lead === nodeId ? 'You\'re the judge' : `${nameOf(p.lead)} judges`, JUDGE: 'Judging', REVEAL: 'The winner' },
      bingeo: { PLAY: 'Watch and mark' },
      pin: { PICK: 'Find the city', REVEAL: 'How close?' },
      flags: { PICK: 'Whose flag?', REVEAL: 'It was…' },
    }[p.kind] || {};
    if (p.phase === 'JOIN') phaseText.JOIN = 'Who\'s playing?';
    const turn = p.phase === 'JOIN' || p.kind === 'bingeo' ? '' : p.kind === 'sketchy' ? `Turn ${p.round} of ${p.rounds * Math.max(1, (p.players || []).length)} · ` : `Round ${p.round} of ${p.rounds} · `;
    return `<div class="td-top">${logo(p.kind)}
      <div class="td-meta"><span>${turn}${phaseText[p.phase] || ''}</span><b id="p-left"></b></div>
      ${p.phaseMs ? `<svg id="p-wave" class="g-squiggle ${p.phase === 'REVEAL' ? '' : 'question'}" viewBox="0 0 300 16" preserveAspectRatio="none"><path d=""/></svg>` : ''}</div>`;
  }

  /** The join window (who's in so far), or watching a game that's on. */
  function joinHtml() {
    const joining = p.phase === 'JOIN', title = GAMES[p.kind].title.join('');
    const names = (p.players || []).map(nameOf).join(', ') || 'nobody yet';
    const text = joining && inGame() ? 'You\'re in. Waiting for the others to say whether they\'re playing.'
      : joining ? `${nameOf(p.startedBy)} started ${esc(title)}. Want to play?` : `${esc(title)} is on. You're watching; join any time.`;
    let h = `<div class="p-join"><p>${text}</p><p class="muted">Playing: ${names}</p>`;
    if (!inGame()) h += `<div class="p-join-row"><button class="primary" id="p-join">Join</button>${joining && !(p.passed || []).includes(nodeId) ? '<button class="ghost" id="p-pass">No thanks</button>' : ''}</div>`;
    return h + '</div>';
  }

  const announcer = () => (p.quip ? `<div class="td-host"><div class="td-host-cast" data-pose="POINT"></div><div class="td-bubble">${esc(p.quip)}</div></div>` : '');
  const status = () => '<div class="g-status" id="p-status"></div>';
  /** Characters into their spots: [data-cast="color"] and the announcer. */
  function casts(box) {
    box.querySelectorAll('.td-host-cast').forEach((c) => c.appendChild(Cast.make('YELLOW', c.dataset.pose || 'POINT')));
    box.querySelectorAll('[data-cast]').forEach((c) => c.appendChild(Cast.make(c.dataset.cast, c.dataset.pose || 'IDLE')));
  }
  const tagFor = (id) => `<span class="g-dot" style="--c:${Cast.COLOR[colorOf(id)]}">${nameOf(id)}</span>`;
  const personTile = (id, i, attr) => `<button class="g-choice p-person pop" style="--i:${i}" ${attr}>${avatar(person(id), 'sm')}<span class="g-label">${nameOf(id)}${id === nodeId ? ' (you)' : ''}</span><span class="g-count"></span><span class="g-who"></span></button>`;

  // ------------------------------------------------------------------ Blamr

  function blamrHtml() {
    let h = `<div class="td-card${p.phase === 'PICK' ? ' deal' : ''}" id="p-card"><div class="g-diff d1">Who's most likely to</div><div class="g-q">${esc(p.prompt)}?</div></div>`;
    if (p.phase === 'REVEAL') h += announcer();
    h += `<div class="g-choices">${(p.options || []).map((id, i) => personTile(id, i, `data-ppick="${i}"`)).join('')}</div>${status()}`;
    if (p.phase === 'PICK') h += announcer();
    return h;
  }

  // ------------------------------------------------------------------ Wouldja Rathr

  function rathrHtml() {
    const [a, b] = p.options || [];
    let h = `<div class="p-rathr-q">Would you rather…</div><div class="p-rathr">
      <button class="p-side a pop" style="--i:0" data-ppick="0"><span class="p-side-text">${esc(a)}</span><span class="p-bar"></span><span class="p-pct"></span><span class="g-who"></span></button>
      <div class="p-or">or</div>
      <button class="p-side b pop" style="--i:1" data-ppick="1"><span class="p-side-text">${esc(b)}</span><span class="p-bar"></span><span class="p-pct"></span><span class="g-who"></span></button></div>${status()}`;
    return h + announcer();
  }

  // ------------------------------------------------------------------ Fibberish

  function fibHtml() {
    // Writing: a fake for each of the round's questions on one screen. Edits go to the host as a draft (they count
    // if time runs out); Done says you're finished, and changing anything after takes it back.
    if (p.phase === 'WRITE') {
      const drafts = (mySecret() || {}).drafts || [];
      let h = announcer() + '<form class="p-fibs" id="p-write">';
      (p.prompts || []).forEach((q, i) => {
        h += `<label class="p-fib"><span class="g-diff d2">${i + 1}. ${esc((p.hints || [])[i] || 'Trivia')}</span><span class="p-fib-q">${esc(q)}</span>
          <input data-pfib="${i}" maxlength="60" autocomplete="off" enterkeyhint="${i < p.prompts.length - 1 ? 'next' : 'done'}" placeholder="A fake answer that sounds real" value="${esc(drafts[i] || '')}">
          <span class="p-fib-bad">That's the real answer! Write a fake one.</span></label>`;
      });
      return h + `<button class="primary" type="submit" id="p-done">Done</button></form><div class="p-note" id="p-note"></div>${status()}`;
    }
    let h = `<div class="td-card" id="p-card"><div class="g-diff d2">${esc(p.hint || 'Trivia')}</div><div class="g-q">${esc(p.prompt)}</div></div>`;
    {
      if (p.phase === 'REVEAL') h += announcer();
      h += `<div class="g-choices">${(p.options || []).map((o, i) => `<button class="g-choice pop" style="--i:${i}" data-ppick="${i}"><b class="g-letter">${'ABCDEFGH'[i]}</b><span class="g-label">${esc(o)}</span><span class="p-by"></span><span class="g-who"></span></button>`).join('')}</div>${status()}`;
    }
    return h;
  }

  // ------------------------------------------------------------------ Sketchy

  function sketchyHtml() {
    const me = p.lead === nodeId, s = mySecret();
    let h = '';
    if (p.phase === 'CHOOSE') {
      if (me && s && (s.words || []).length) {
        h += `<div class="td-card"><div class="g-diff d1">Your turn to draw</div><div class="g-q">Pick a word. Nobody else can see these.</div></div>
          <div class="g-choices">${s.words.map((w, i) => `<button class="g-choice pop" style="--i:${i}" data-pchoose="${i}"><span class="g-label">${esc(w)}</span></button>`).join('')}</div>`;
      } else h += `<div class="p-wait"><div data-cast="${colorOf(p.lead)}" data-pose="THINK" class="p-wait-cast"></div><div>${nameOf(p.lead)} is picking something to draw…</div></div>`;
      return h;
    }
    const word = p.phase === 'REVEAL' ? p.result : me && s ? s.word : '';
    h += `<div class="p-hint">${word ? `<b>${esc(word)}</b>` : `<span class="p-mask">${esc(p.hint || '')}</span>`}</div>
      <div class="p-canvas-wrap"><canvas id="p-canvas"></canvas></div>`;
    if (me && p.phase === 'DRAW') {
      h += `<div class="p-tools">${INK.slice(0, -1).map((c, i) => `<button class="p-ink${i === (opts.ink || 0) ? ' on' : ''}" data-pink="${i}" style="--c:${c}" aria-label="Colour"></button>`).join('')}
        <span class="p-sep"></span>${WIDTHS.map((w, i) => `<button class="p-width${i === (opts.width ?? 1) ? ' on' : ''}" data-pwidth="${i}" aria-label="Size"><i style="--w:${4 + i * 5}px"></i></button>`).join('')}
        </div><div class="p-tools2"><button class="pill${opts.ink === INK.length - 1 ? ' on' : ''}" id="p-eraser">Eraser</button>
        <button class="pill" id="p-undo">Undo</button><button class="pill" id="p-clear">Clear</button></div>`;
    } else if (p.phase === 'DRAW') {
      h += `<form class="p-write" id="p-guess"><input id="p-guess-text" maxlength="40" autocomplete="off" placeholder="Your guess"><button class="primary" type="submit">Guess</button></form>`;
    }
    h += `<div class="p-feed" id="p-feed"></div>${status()}`;
    if (p.phase === 'REVEAL') h += announcer();
    return h;
  }

  // The canvas: the drawing as it stands, and drawing on it if it's my turn.
  let stroke = null, strokeId = 0, pending = [], flushTimer = 0;
  function canvasUp() {
    const c = $('#p-canvas'); if (!c) return;
    if (board.gameId !== p.gameId || board.round !== p.round) board = { gameId: p.gameId, round: p.round, strokes: [] };
    const fit = () => { const w = c.clientWidth; c.width = w * devicePixelRatio; c.height = w * devicePixelRatio; paint(); };
    fit();
    if (p.lead !== nodeId || p.phase !== 'DRAW') return;
    c.classList.add('drawing');
    const at = (e) => { const r = c.getBoundingClientRect(); return [Math.round(((e.clientX - r.left) / r.width) * 1000), Math.round(((e.clientY - r.top) / r.height) * 1000)].map((v) => Math.max(0, Math.min(1000, v))); };
    c.addEventListener('pointerdown', (e) => {
      e.preventDefault(); c.setPointerCapture(e.pointerId);
      strokeId = Math.max(strokeId, ...board.strokes.map((s) => s.id)) + 1;
      stroke = { id: strokeId, color: opts.ink || 0, width: WIDTHS[opts.width ?? 1] };
      const pt = at(e);
      addInk({ gameId: p.gameId, round: p.round, id: stroke.id, color: stroke.color, width: stroke.width, pts: pt });
      pending = pt.slice();
      flush();
    });
    c.addEventListener('pointermove', (e) => {
      if (!stroke) return;
      const pt = at(e);
      addInk({ gameId: p.gameId, round: p.round, id: stroke.id, color: stroke.color, width: stroke.width, pts: pt });
      pending.push(...pt);
      if (!flushTimer) flushTimer = setTimeout(flush, 60);
    });
    const up = () => { if (stroke) { flush(); stroke = null; } };
    c.addEventListener('pointerup', up); c.addEventListener('pointercancel', up);
  }
  function flush() {
    clearTimeout(flushTimer); flushTimer = 0;
    if (!stroke || !pending.length) return;
    send({ t: 'ink', gameId: p.gameId, round: p.round, id: stroke.id, color: stroke.color, width: stroke.width, pts: pending });
    pending = [];
  }
  let paintQueued = false;
  function paint() {
    if (paintQueued) return;
    paintQueued = true;
    requestAnimationFrame(() => {
      paintQueued = false;
      const c = $('#p-canvas'); if (!c || !c.width) return;
      const g = c.getContext('2d'), k = c.width / 1000;
      g.fillStyle = '#fff'; g.fillRect(0, 0, c.width, c.height);
      g.lineCap = 'round'; g.lineJoin = 'round';
      for (const s of board.gameId === p.gameId && board.round === p.round ? board.strokes : []) {
        g.strokeStyle = INK[s.color] || INK[0]; g.lineWidth = s.width * k * 3; g.fillStyle = g.strokeStyle;
        const pts = s.pts;
        if (pts.length === 2) { g.beginPath(); g.arc(pts[0] * k, pts[1] * k, g.lineWidth / 2, 0, Math.PI * 2); g.fill(); continue; }
        g.beginPath(); g.moveTo(pts[0] * k, pts[1] * k);
        for (let i = 2; i < pts.length; i += 2) g.lineTo(pts[i] * k, pts[i + 1] * k);
        g.stroke();
      }
    });
  }

  // ------------------------------------------------------------------ Spyfail

  function spyHtml() {
    const s = mySecret();
    let h = '';
    if (p.phase === 'REVEAL') {
      h += `<div class="td-card" id="p-card"><div class="g-diff d2">The place was</div><div class="g-q">${esc(p.hint)}</div><div class="p-result">${esc(p.result)}</div></div>
        <div class="p-unmask"><div data-cast="${colorOf(p.lead)}" data-pose="${(p.gained || {})[p.lead] ? 'SMUG' : 'FACEPALM'}"></div><div><b>${nameOf(p.lead)}</b> was the spy</div></div>`;
      return h + announcer() + status();
    }
    // The role card: tap to peek, so nobody reads it over your shoulder.
    h += `<button class="p-role${peek ? ' open' : ''}" id="p-role">${!s ? '<span>Dealing…</span>' : !peek ? '<span>Tap to see your role</span>'
      : s.spy ? `<b class="p-spy">You're the spy</b><span>Work out where everyone is without giving yourself away.</span>`
      : `<span class="muted small">The place</span><b>${esc(s.place)}</b>${s.role ? `<span>You're the ${esc(s.role.toLowerCase())}</span>` : ''}`}</button>`;
    if (p.phase === 'TALK') {
      h += announcer();
      h += `<button class="primary g-wide" id="p-accuse">Call a vote</button>`;
      h += `<h4>${s && s.spy ? 'Where is everyone? Tap your guess (you get one).' : 'Places it could be'}</h4>${placesHtml(!!(s && s.spy))}`;
    } else if (p.phase === 'PICK') {
      h += `<div class="td-card"><div class="g-q">Who's the spy?</div></div><div class="g-choices">${(p.options || []).map((id, i) => personTile(id, i, `data-ppick="${i}"`)).join('')}</div>${status()}${announcer()}`;
    } else if (p.phase === 'LAST') {
      h += announcer();
      h += s && s.spy ? `<h4>Where is everyone? One guess.</h4>${placesHtml(true)}` : `<div class="p-wait"><div data-cast="${colorOf(p.lead)}" data-pose="THINK" class="p-wait-cast"></div><div>${nameOf(p.lead)} is guessing the place…</div></div>`;
    }
    return h;
  }
  const placesHtml = (tap) => `<div class="p-places">${(p.list || []).map((x, i) => tap ? `<button class="pill" data-pplace="${i}">${esc(x)}</button>` : `<span class="pill">${esc(x)}</span>`).join('')}</div>`;

  // ------------------------------------------------------------------ Crimes Against Productivity

  /** The black card with [answer]'s cards in its blanks (or after it, for a question). */
  function filled(text, answer) {
    const cards = (answer || '').split('\n').filter(Boolean).map((c) => c.replace(/\.$/, ''));
    if (!cards.length) return esc(text).replace(/_/g, '<span class="p-blank"></span>');
    let i = 0;
    const out = esc(text).replace(/_/g, () => `<b class="p-fill">${esc(cards[i++] || '')}</b>`);
    return i ? out : `${out} <b class="p-fill">${cards.map(esc).join(' / ')}</b>`;
  }
  function cardsHtml() {
    const s = mySecret(), judge = p.lead === nodeId;
    let h = `<div class="p-black" id="p-card">${filled(p.prompt, mine.preview || '')}${p.need > 1 ? `<div class="p-pick">Pick ${p.need}</div>` : ''}</div>`;
    if (p.phase === 'PLAY') {
      if (judge) h += `<div class="p-wait"><div data-cast="${colorOf(nodeId)}" data-pose="SMUG" class="p-wait-cast"></div><div>You're the judge. The cards are coming.</div></div>${status()}`;
      else {
        h += `<div class="p-hand">${(s ? s.hand : []).map((c, i) => `<button class="p-white pop" style="--i:${i}" data-pcard="${esc(c)}"><span>${esc(c)}</span><b class="p-order"></b></button>`).join('')}</div>
          <button class="primary g-wide" id="p-play" disabled>Play</button>${status()}`;
      }
      return h + announcer();
    }
    if (p.phase === 'REVEAL') h += announcer();
    h += `<div class="p-hand">${(p.options || []).map((o, i) => `<button class="p-white p-sub pop" style="--i:${i}" data-ppick="${i}">${o.split('\n').map((c) => `<span>${esc(c)}</span>`).join('')}<span class="p-by"></span></button>`).join('')}</div>${status()}`;
    if (p.phase === 'JUDGE') h += announcer();
    return h;
  }

  // ------------------------------------------------------------------ Bingeo

  function bingeoHtml() {
    const s = mySecret();
    const card = s ? s.card || [] : [];
    return `${announcer()}<div class="p-bingo">${card.map((t, i) => `<button class="p-sq${i === 12 ? ' free' : ''}" data-pmark="${i}"><span>${esc(t)}</span></button>`).join('')}</div>
      <div class="p-near" id="p-near"></div><div class="p-feed" id="p-feed"></div>`;
  }

  // ------------------------------------------------------------------ Pinpointless

  let globe = null;
  function pinHtml() {
    const reveal = p.phase === 'REVEAL';
    let h = `<div class="td-card p-city-card${reveal ? '' : ' deal'}" id="p-card"><div class="g-diff d1">${reveal ? 'It was' : 'Find'}</div>
      <div class="p-city"><b>${esc(p.prompt)}</b><span>${esc(p.hint)}</span></div></div>
      <div class="p-globe-wrap"><canvas id="p-globe" class="p-globe"></canvas>
      <div class="p-zoom"><button class="pill icon-pill" id="p-zin" aria-label="Zoom in">+</button><button class="pill icon-pill" id="p-zout" aria-label="Zoom out">−</button></div></div>`;
    if (reveal) {
      const rows = Object.entries(p.km || {}).sort((a, b) => a[1] - b[1]);
      h += `${status()}<div class="p-dists">${rows.map(([id, km]) => `<div class="p-dist${id === nodeId ? ' me' : ''}">${tagFor(id)}<span>${km.toLocaleString('en-US')} km</span><b>+${(p.gained || {})[id] || 0}</b></div>`).join('')}</div>`;
      return h + announcer();
    }
    return h + `<p class="muted small p-howto">Drag to spin, pinch to zoom, tap to drop your pin.</p><button class="primary g-wide" id="p-lock" disabled>Lock in</button>${status()}${announcer()}`;
  }
  function globeUp() {
    const c = $('#p-globe'); if (!c) return;
    const reveal = p.phase === 'REVEAL';
    globe = Globe.mount(c, { onTap: reveal || acted() ? null : (lat, lon) => {
      if (acted()) return;
      mine.pin = [lat, lon]; buzz(15);
      cmd({ action: 'PLACE', at: mine.pin });
      pinMarks(); update(el());
    } });
    fitGlobe();
    if (reveal && p.spot && p.spot.length === 2) globe.fly(p.spot[0], p.spot[1], 1.4);
    else Globe.view.zoom = 1;
    pinMarks();
  }
  /**
   * As big as fits: the flag takes whatever height the rest of the screen leaves, so nothing needs
   * scrolling. [aspect] is width over height.
   */
  function fitTo(sel, aspect, min, max) {
    const box = el(), x = box.querySelector(sel); if (!x) return;
    x.style.width = '0px';
    const room = (box.clientHeight - box.scrollHeight - 8) * aspect;
    x.style.width = `${Math.max(min, Math.min(box.clientWidth - 24, max, room))}px`;
  }
  /** The globe's panel: as tall as fits, and up to 1.6 times as wide, for the globe to grow into when you zoom. */
  function fitGlobe() {
    const box = el(), x = box.querySelector('.p-globe-wrap'); if (!x) return;
    x.style.height = '0px';
    const wide = box.clientWidth - 24, h = Math.max(200, Math.min(wide, 520, box.clientHeight - box.scrollHeight - 8));
    x.style.height = `${h}px`; x.style.width = `${Math.min(wide, h * 1.6)}px`;
  }
  window.addEventListener('resize', () => { if (running() && p.kind === 'pin') fitGlobe(); if (running() && p.kind === 'flags') fitTo('.p-flag', 4 / 3, 150, 340); });
  function pinMarks() {
    if (!globe) return;
    const col = (id) => Cast.COLOR[colorOf(id)] || '#e01e5a';
    if (p.phase === 'REVEAL') {
      globe.set({ pins: Object.entries(p.pins || {}).map(([id, at]) => ({ lat: at[0], lon: at[1], color: col(id) })),
        spot: p.spot && p.spot.length === 2 ? { lat: p.spot[0], lon: p.spot[1] } : null });
    } else globe.set({ pin: mine.pin ? { lat: mine.pin[0], lon: mine.pin[1], color: col(nodeId) } : null });
  }

  // ------------------------------------------------------------------ Red Flags

  function flagsHtml() {
    const h = `<div class="td-card p-flag-card${p.phase === 'PICK' ? ' deal' : ''}" id="p-card"><img class="p-flag" src="/flags/${encodeURIComponent(p.prompt || '')}.webp" alt="A flag"></div>`;
    return h + `<div class="p-flag-choices">${(p.options || []).map((o, i) => `<button class="g-choice pop" style="--i:${i}" data-ppick="${i}"><span class="g-label">${esc(o)}</span><span class="g-who"></span></button>`).join('')}</div>${status()}${announcer()}`;
  }

  // ------------------------------------------------------------------ updates within a phase

  function update(box) {
    if (!running()) return;
    const k = p.kind, s = mySecret();
    const st = $('#p-status');
    const done = (p.acted || []).length;
    if (k === 'blamr' || (k === 'spyfail' && p.phase === 'PICK') || k === 'rathr' || (k === 'fib' && p.phase !== 'WRITE') || (k === 'cards' && p.phase !== 'PLAY') || k === 'flags') {
      const reveal = p.phase === 'REVEAL';
      const pick = (p.picks || {})[nodeId] ?? mine.pick;
      box.querySelectorAll('[data-ppick]').forEach((b) => {
        const i = +b.dataset.ppick;
        const own = k === 'fib' && s && (s.own || []).includes(i);
        b.disabled = reveal || pick != null || own || (k === 'cards' && p.lead !== nodeId);
        b.classList.toggle('chosen', !reveal && i === pick);
        b.classList.toggle('own', own);
      });
      if (st && !reveal) {
        st.textContent = k === 'cards' ? (p.lead === nodeId ? 'Tap the one you like best.' : `${nameOf(p.lead)} is choosing…`)
          : pick != null ? `Locked in. ${done} of ${people()} in.` : `${done} of ${people()} in.`;
      }
    }
    if (k === 'fib' && p.phase === 'WRITE') {
      const bad = (s && s.bad) || [], note = $('#p-note');
      box.querySelectorAll('[data-pfib]').forEach((x) => x.closest('.p-fib').classList.toggle('bad', bad.includes(+x.dataset.pfib)));
      if (note) note.textContent = s && s.note && !bad.length ? s.note : '';
      const all = [...box.querySelectorAll('[data-pfib]')].every((x) => x.value.trim());
      const btn = $('#p-done');
      if (btn) { btn.disabled = acted() || !all; btn.textContent = acted() ? 'Done. Change an answer to take it back.' : 'Done'; }
      if (st) st.textContent = `${done} of ${Math.max(1, (p.players || []).length)} done.`;
    }
    if (k === 'cards' && p.phase === 'PLAY' && p.lead !== nodeId) {
      const chosen = mine.cards || [];
      box.querySelectorAll('[data-pcard]').forEach((b) => {
        const n = chosen.indexOf(b.dataset.pcard);
        b.classList.toggle('chosen', n >= 0);
        b.querySelector('.p-order').textContent = n >= 0 && p.need > 1 ? `${n + 1}` : '';
        b.disabled = acted();
      });
      const play = $('#p-play');
      if (play) { play.disabled = acted() || chosen.length !== p.need; play.textContent = acted() ? 'Played' : p.need > 1 ? `Play ${chosen.length}/${p.need}` : 'Play'; }
      if (st) st.textContent = `${done} of ${Math.max(0, people() - 1)} played.`;
    } else if (k === 'cards' && p.phase === 'PLAY' && st) st.textContent = `${done} of ${Math.max(0, people() - 1)} played.`;
    if (k === 'sketchy') {
      const f = $('#p-feed');
      if (f) f.innerHTML = (p.feed || []).slice().reverse().map((l) => `<div class="p-line ${esc(l.kind)}">${tagFor(l.nodeId)} ${l.kind === 'guess' ? esc(l.text) : `<b>${esc(l.text)}</b>`}</div>`).join('');
      const m = box.querySelector('.p-mask');
      if (m && m.textContent !== p.hint) m.textContent = p.hint || '';
      const g = $('#p-guess');
      if (g) {
        const got = acted();
        g.querySelectorAll('input,button').forEach((x) => { x.disabled = got; });
        if (got) $('#p-guess-text').placeholder = 'You got it!';
      }
      if (st && p.phase === 'DRAW') st.textContent = `${done} of ${Math.max(0, people() - 1)} got it.`;
    }
    if (k === 'pin' && p.phase === 'PICK') {
      const lock = $('#p-lock');
      if (lock) { lock.disabled = acted() || !mine.pin; lock.textContent = acted() ? 'Locked in' : mine.pin ? 'Lock in' : 'Tap the globe to drop a pin'; }
      if (st) st.textContent = `${done} of ${Math.max(1, (p.players || []).length)} locked in.`;
    }
    if (k === 'spyfail') {
      const a = $('#p-accuse');
      if (a) { a.disabled = !!mine.accused; a.textContent = mine.accused ? 'Vote called' : 'Call a vote'; }
    }
    if (k === 'bingeo' && s) {
      const marked = new Set(s.marked || []);
      box.querySelectorAll('[data-pmark]').forEach((b) => b.classList.toggle('on', marked.has(+b.dataset.pmark)));
      const near = Object.entries(p.best || {}).filter(([, n]) => n >= 4).map(([id]) => `${nameOf(id)}${id === nodeId ? ' (you)' : ''}`);
      const n = $('#p-near'); if (n) n.innerHTML = near.length ? `One away: <b>${near.join(', ')}</b>` : '';
      const f = $('#p-feed');
      if (f) f.innerHTML = (p.feed || []).slice().reverse().map((l) => `<div class="p-line">${tagFor(l.nodeId)} ${esc(l.text)}</div>`).join('');
    }
  }

  /** The reveal: counts, who picked what, stamps, and this person's result. */
  function revealFx() {
    const box = el(), k = p.kind, st = $('#p-status');
    const gained = (p.gained || {})[nodeId];
    const pick = (p.picks || {})[nodeId];
    const good = (t) => { if (st) st.innerHTML = `<span class="g-good">${t}</span>`; Games.confetti(50); buzz([20, 50, 20]); };
    const bad = (t) => { if (st) st.innerHTML = `<span class="g-bad">${t}</span>`; };
    if (k === 'blamr' || (k === 'spyfail' && p.phase === 'REVEAL')) {
      box.querySelectorAll('[data-ppick]').forEach((b) => {
        const id = p.options[+b.dataset.ppick], n = (p.counts || {})[id] || 0, top = Math.max(0, ...Object.values(p.counts || {}));
        b.querySelector('.g-count').textContent = n ? `${n}` : '';
        b.querySelector('.g-who').innerHTML = Object.entries(p.picks || {}).filter(([, i]) => p.options[i] === id).map(([v]) => tagFor(v)).join('');
        b.classList.add(n && n === top ? 'right' : 'dim');
        if (n && n === top && k === 'blamr') Games.stamp(b, 'Blamed');
      });
      if (k === 'blamr') { if (gained) good(`You read the room +${gained}`); else if (pick != null) bad('Nobody agreed with you.'); }
    }
    if (k === 'rathr') {
      const a = (p.counts || {})['0'] || 0, b2 = (p.counts || {})['1'] || 0, total = Math.max(1, a + b2);
      box.querySelectorAll('[data-ppick]').forEach((b) => {
        const i = +b.dataset.ppick, n = i ? b2 : a;
        b.style.setProperty('--pct', `${(n / total) * 100}%`);
        b.classList.add('shown');
        b.querySelector('.p-pct').textContent = `${Math.round((n / total) * 100)}%`;
        b.querySelector('.g-who').innerHTML = Object.entries(p.picks || {}).filter(([, x]) => x === i).map(([v]) => tagFor(v)).join('');
      });
      if (gained) good(`With the room +${gained}`); else if (pick != null) bad('Against the room. Bold.');
    }
    if (k === 'fib') {
      box.querySelectorAll('[data-ppick]').forEach((b) => {
        const i = +b.dataset.ppick, by = (p.authors || [])[i] || [];
        b.classList.add(i === p.answer ? 'right' : i === pick ? 'wrong' : 'dim');
        b.querySelector('.p-by').textContent = i === p.answer ? 'The truth' : by.includes('~house') ? 'The house\'s lie' : by.length ? `${by.map((x) => (p.names || {})[x] || '?').join(' and ')}'s lie` : '';
        b.querySelector('.g-who').innerHTML = Object.entries(p.picks || {}).filter(([, x]) => x === i).map(([v]) => tagFor(v)).join('');
        if (i === p.answer) Games.stamp(b, 'Truth', '#2eb67d');
      });
      if (pick === p.answer) good(`Found the truth +${gained || 0}`);
      else if (gained) good(`You fooled people +${gained}`);
      else if (pick != null) bad('Fooled!');
    }
    if (k === 'cards') {
      box.querySelectorAll('[data-ppick]').forEach((b) => {
        const i = +b.dataset.ppick, by = ((p.authors || [])[i] || [])[0];
        b.classList.add(i === p.answer ? 'win' : 'dim');
        b.querySelector('.p-by').textContent = by ? (p.names || {})[by] || '?' : '';
        if (i === p.answer) Games.stamp(b, 'Winner', '#2eb67d');
      });
      const card = $('#p-card');
      if (card && p.answer >= 0) card.innerHTML = filled(p.prompt, p.options[p.answer]);
      if (gained) good('You win the round!');
    }
    if (k === 'pin') {
      const km = (p.km || {})[nodeId];
      if (km != null && gained) good(`+${gained} · ${km.toLocaleString('en-US')} km off`);
      else if (km != null) bad(`${km.toLocaleString('en-US')} km off`);
      else if (inGame()) bad('No pin this time.');
    }
    if (k === 'flags') {
      box.querySelectorAll('[data-ppick]').forEach((b) => {
        const i = +b.dataset.ppick;
        b.classList.add(i === p.answer ? 'right' : i === pick ? 'wrong' : 'dim');
        b.querySelector('.g-who').innerHTML = Object.entries(p.picks || {}).filter(([, x]) => x === i).map(([v]) => tagFor(v)).join('');
      });
      if (gained) good(`Right! +${gained}`); else if (pick != null) bad(`Nope. It's ${esc(p.result || '')}.`);
    }
    if (k === 'sketchy') {
      if (gained && p.lead === nodeId) good(`Your drawing scored +${gained}`);
      else if (gained) good(`You got it +${gained}`);
    }
    if (k === 'spyfail') {
      if (gained) good(`+${gained}`);
      else bad(sec && sec.spy ? 'Caught.' : 'The spy got away.');
    }
  }

  // ------------------------------------------------------------------ the list, start screens and results

  function list(box) {
    let h = `<div class="p-list-head"><div class="td-logo big" style="color:#36c5f0">Games</div><p class="muted">Everyone plays on their own screen. The video keeps playing, and nobody has to play.</p></div><div class="p-games">`;
    ORDER.forEach((k, i) => {
      const g = GAMES[k];
      h += `<button class="p-game pop" style="--i:${i}" data-pview="${k}"><div data-cast="${g.cast}" data-pose="${g.pose}" class="p-game-cast"></div>
        <div class="p-game-text">${logo(k)}<div class="muted small">${esc(g.about)}</div>${g.min > 2 ? `<div class="p-min">${g.min}+ people</div>` : ''}</div></button>`;
    });
    box.innerHTML = h + '</div><p class="muted small">Trivia questions from the <a href="https://opentdb.com" target="_blank" rel="noopener">Open Trivia Database</a>, CC BY-SA 4.0. Crimes Against Productivity cards from <a href="https://cardsagainsthumanity.com" target="_blank" rel="noopener">Cards Against Humanity</a>, CC BY-NC-SA 4.0. Map from <a href="https://www.naturalearthdata.com" target="_blank" rel="noopener">Natural Earth</a>. Flags from <a href="https://github.com/lipis/flag-icons" target="_blank" rel="noopener">flag-icons</a> (MIT).</p>';
    casts(box);
  }

  function lobby(box, k) {
    const g = GAMES[k];
    const o = opts[k] || (opts[k] = { length: 1, spicy: 0 });
    let h = `<button class="text-btn p-back" data-pview="list">‹ All games</button><div class="td-hero">${logo(k, true)}<div class="td-lineup"></div><p class="muted">${esc(g.about)}</p></div>`;
    // The game that just finished: the last word, the scores and the awards.
    if (p.gameId && p.kind === k && p.phase === 'OVER') {
      h += announcer();
      if (Object.keys(p.scores || {}).length && k !== 'bingeo') h += `<h4>Scores</h4>${race()}`;
      if ((p.awards || []).length) h += `<h4>Awards</h4><div class="g-awards">${p.awards.map((a, i) => `<div class="g-award pop${a.gold ? ' gold' : ''}" style="--i:${i}">
        <div class="g-award-cast" data-cast="${colorOf(a.nodeId)}" data-pose="${esc(a.pose)}"></div><div><b>${esc(a.title)}</b><div class="g-award-who">${nameOf(a.nodeId)}</div><div class="muted small">${esc(a.line)}</div></div></div>`).join('')}</div>`;
    }
    if (!mayStart()) h += '<p class="muted">A moderator can start a game.</p>';
    else if (people() < g.min) h += `<p class="muted">This one needs at least ${g.min} people.</p>`;
    else {
      if (g.lengths) h += `<div class="g-lengths">${g.lengths.map((l, i) => `<button class="pill${i === o.length ? ' on' : ''}" data-plen="${i}">${esc(g.lengthLabel ? g.lengthLabel(l) : `${l[0]} · ${l[1]}`)}</button>`).join('')}</div>`;
      if (g.spicy) h += `<div class="g-lengths">${g.spicy.map((l, i) => `<button class="pill${i === o.spicy ? ' on' : ''}${i ? ' spicy' : ''}" data-pspicy="${i}">${esc(l)}</button>`).join('')}</div>`;
      h += `<button class="primary g-wide td-go" id="p-start">${p.gameId && p.kind === k && p.phase === 'OVER' ? 'Play again' : `Start ${esc(g.title.join(''))}`}</button>`;
    }
    if (k === 'bingeo' && typeof isIdle === 'function' && isIdle(state)) h += '<p class="muted small" style="text-align:center">Nothing\'s playing yet: Bingeo is for marking what happens while you watch.</p>';
    if (k === 'cards') h += '<p class="muted small">Cards from <a href="https://cardsagainsthumanity.com" target="_blank" rel="noopener">Cards Against Humanity</a>, CC BY-NC-SA 4.0. Not connected with Cards Against Humanity LLC.</p>';
    if (k === 'fib') h += '<p class="muted small">Questions from the <a href="https://opentdb.com" target="_blank" rel="noopener">Open Trivia Database</a>, CC BY-SA 4.0.</p>';
    if (k === 'pin') h += '<p class="muted small">Map from <a href="https://www.naturalearthdata.com" target="_blank" rel="noopener">Natural Earth</a> (public domain).</p>';
    if (k === 'flags') h += '<p class="muted small">Flags from <a href="https://github.com/lipis/flag-icons" target="_blank" rel="noopener">flag-icons</a> (MIT).</p>';
    box.innerHTML = h;
    const line = box.querySelector('.td-lineup');
    [['BLUE', 'WAVE'], ['GREEN', g.pose], ['RED', 'CHEER'], ['YELLOW', 'SMUG']].forEach(([c, ps]) => line.appendChild(Cast.make(c, ps)));
    casts(box);
    if (box.querySelector('.g-race')) raceGo(box);
    if (p.gameId && p.kind === k && p.phase === 'OVER' && (p.winners || []).length && p._celebrated !== true) {
      p._celebrated = true;
      Games.confetti(160, [...new Set(p.winners.map((id) => Cast.COLOR[colorOf(id)])), '#f5b82e', '#ffffff']);
    }
  }

  function race() {
    const rows = Object.entries(p.scores || {}).sort((a, b) => b[1] - a[1]).slice(0, 12);
    return `<div class="g-race">${rows.map(([id, s], i) => `<div class="g-lane${id === nodeId ? ' me' : ''}" data-id="${esc(id)}" data-score="${s}">
      <span class="g-place">${i + 1}</span><div class="g-track"><div class="g-runner" style="--x:0"></div></div><span class="g-name">${nameOf(id)}</span><b class="g-score">0</b></div>`).join('')}</div>`;
  }
  function raceGo(box) {
    const lanes = [...box.querySelectorAll('.g-lane')];
    const top = Math.max(1, ...lanes.map((l) => +l.dataset.score));
    lanes.forEach((l, i) => {
      const runner = l.querySelector('.g-runner');
      const c = Cast.make(colorOf(l.dataset.id), 'IDLE', { running: true });
      runner.appendChild(c);
      const to = +l.dataset.score;
      setTimeout(() => {
        runner.style.setProperty('--x', `${(to / top) * 100}`);
        Games.countUp(l.querySelector('.g-score'), 0, to, 1200);
        setTimeout(() => { c._cast.running = false; Cast.set(c, i === 0 && to > 0 ? 'CHEER' : 'IDLE', { hop: i === 0 && to > 0 }); }, 1300);
      }, 150 + i * 90);
    });
  }

  // ------------------------------------------------------------------ the countdown

  let wLast = performance.now(), wPhase = 0;
  function wave() {
    const left = leftMs(), secs = $('#p-left');
    if (secs) {
      const sLeft = Math.ceil(left / 1000);
      secs.textContent = !p.phaseMs ? '' : sLeft >= 60 ? `${Math.floor(sLeft / 60)}:${String(sLeft % 60).padStart(2, '0')}` : `${sLeft}`;
      secs.classList.toggle('urgent', !!p.phaseMs && left < 5000 && p.phase !== 'REVEAL');
    }
    const svg = $('#p-wave'); if (!svg) return;
    const frac = p.phaseMs ? Math.min(1, left / p.phaseMs) : 0, W = 300, H = 16, len = W * frac, urgency = 1 - frac;
    const now = performance.now(), dt = Math.min(0.1, Math.max(0, (now - wLast) / 1000));
    wLast = now;
    if (!Cast.reduced()) wPhase = (wPhase + dt * (3 + urgency * 9)) % (Math.PI * 2000);
    const amp = 1.5 + urgency * 3.5, wl = W / 12;
    const y = (x) => (H / 2 + Math.sin((x / wl) * Math.PI * 2 - wPhase) * amp).toFixed(2);
    let d = `M 0 ${y(0)}`;
    for (let x = 2; x <= len; x += 2) d += ` L ${x} ${y(x)}`;
    svg.querySelector('path').setAttribute('d', len > 1 ? d : '');
  }
  (function tick() { if (tab === 'games' && running()) wave(); else wLast = performance.now(); requestAnimationFrame(tick); })();

  // ------------------------------------------------------------------ taps

  const cmd = (m) => send({ t: 'playCmd', gameId: p.gameId, ...m });
  el().addEventListener('click', (e) => {
    if (e.target.closest('a')) return;
    const t = e.target.closest('button'); if (!t || t.disabled) return;
    const d = t.dataset;
    if (d.pview) { view = d.pview; shown = ''; Games.render(); if (typeof navPush === 'function') navPush(); return; }
    if (d.plen) { opts[view].length = +d.plen; shown = ''; render(); return; }
    if (d.pspicy) { opts[view].spicy = +d.pspicy; shown = ''; render(); return; }
    if (t.id === 'p-start') {
      const g = GAMES[view], o = opts[view] || {}, l = g.lengths ? g.lengths[o.length] : null;
      send({ t: 'playCmd', action: 'START', kind: view, rounds: l ? l[1] : null, seconds: l && l[2] ? l[2] : null, deck: g.spicy && o.spicy ? 'spicy' : 'clean' });
      return;
    }
    if (t.id === 'p-end') { cmd({ action: 'END' }); return; }
    if (t.id === 'p-zin' && globe) { globe.zoom(1.6); return; }
    if (t.id === 'p-zout' && globe) { globe.zoom(1 / 1.6); return; }
    if (t.id === 'p-lock' && mine.pin && !acted()) { cmd({ action: 'DONE', at: mine.pin }); mine.locked = true; buzz([20, 40, 20]); update(el()); return; }
    if (t.id === 'p-join') { cmd({ action: 'JOIN' }); buzz(25); return; }
    if (t.id === 'p-pass') { cmd({ action: 'PASS' }); return; }
    if (d.ppick != null && running()) {
      const i = +d.ppick;
      if (p.kind === 'cards' && p.phase === 'JUDGE') { cmd({ action: 'PICK', pick: i }); mine.pick = i; buzz(25); update(el()); return; }
      if (mine.pick != null) return;
      mine.pick = i; buzz(25);
      cmd({ action: 'PICK', pick: i });
      update(el());
      return;
    }
    if (d.pchoose != null) { cmd({ action: 'PICK', pick: +d.pchoose }); buzz(25); t.classList.add('chosen'); return; }
    if (d.pcard != null) {
      const c = mine.cards || (mine.cards = []);
      const n = c.indexOf(d.pcard);
      if (n >= 0) c.splice(n, 1); else { if (c.length >= p.need) c.shift(); c.push(d.pcard); }
      mine.preview = c.join('\n');
      const card = $('#p-card'); if (card) card.innerHTML = filled(p.prompt, mine.preview) + (p.need > 1 ? `<div class="p-pick">Pick ${p.need}</div>` : '');
      buzz(10); update(el()); return;
    }
    if (t.id === 'p-play' && (mine.cards || []).length === p.need) { cmd({ action: 'PLAY', texts: mine.cards }); buzz(25); return; }
    if (d.pmark != null && +d.pmark !== 12) {
      cmd({ action: 'MARK', pick: +d.pmark });
      t.classList.toggle('on'); buzz(15); return;
    }
    if (t.id === 'p-role') { peek = !peek; shown = ''; render(); return; }
    if (t.id === 'p-accuse') { mine.accused = true; cmd({ action: 'ACCUSE' }); update(el()); return; }
    if (d.pplace != null && sec && sec.spy) {
      if (p.phase === 'TALK' && !confirm(`Guess "${p.list[+d.pplace]}"? If you're wrong, the spy loses.`)) return;
      cmd({ action: 'GUESS', pick: +d.pplace }); return;
    }
    if (d.pink != null) { opts.ink = +d.pink; el().querySelectorAll('[data-pink]').forEach((b) => b.classList.toggle('on', b === t)); $('#p-eraser').classList.remove('on'); return; }
    if (t.id === 'p-eraser') {
      const on = opts.ink !== INK.length - 1;
      opts.ink = on ? INK.length - 1 : 0; t.classList.toggle('on', on);
      el().querySelectorAll('[data-pink]').forEach((b) => b.classList.toggle('on', +b.dataset.pink === opts.ink));
      return;
    }
    if (t.id === 'p-undo') { addInk({ gameId: p.gameId, round: p.round, undo: true }); send({ t: 'ink', gameId: p.gameId, round: p.round, undo: true }); buzz(10); return; }
    if (d.pwidth != null) { opts.width = +d.pwidth; el().querySelectorAll('[data-pwidth]').forEach((b) => b.classList.toggle('on', b === t)); return; }
    if (t.id === 'p-clear') { addInk({ gameId: p.gameId, round: p.round, clear: true }); send({ t: 'ink', gameId: p.gameId, round: p.round, clear: true }); return; }
  });
  // Fibberish drafts: sent a moment after typing stops.
  let fibTimer = 0;
  const fibTexts = () => [...el().querySelectorAll('[data-pfib]')].map((x) => x.value.trim());
  el().addEventListener('input', (e) => {
    if (e.target.dataset.pfib == null) return;
    const btn = $('#p-done'); if (btn) { btn.disabled = !fibTexts().every(Boolean); btn.textContent = 'Done'; }
    clearTimeout(fibTimer);
    fibTimer = setTimeout(() => cmd({ action: 'WRITE', texts: fibTexts() }), 700);
  });
  el().addEventListener('keydown', (e) => {
    const i = e.target.dataset && e.target.dataset.pfib;
    if (i == null || e.key !== 'Enter') return;
    const next = el().querySelector(`[data-pfib="${+i + 1}"]`);
    if (next) { e.preventDefault(); next.focus(); } // the last one submits: Done
  });
  el().addEventListener('submit', (e) => {
    e.preventDefault();
    if (e.target.id === 'p-write') {
      clearTimeout(fibTimer);
      cmd({ action: 'DONE', texts: fibTexts() }); buzz(20);
      document.activeElement && document.activeElement.blur();
    } else if (e.target.id === 'p-guess') {
      const inp = $('#p-guess-text'), v = inp.value.trim(); if (!v) return;
      cmd({ action: 'GUESS', text: v }); inp.value = '';
    }
  });

  return { onState, onSecret, onInk, render, running, waiting, watchAlong, inGame, cmd, view: () => view, setView: (v) => { view = v; shown = ''; },
    state: () => p, secret: () => sec, board: () => board };
})();
if (typeof navPush === 'function') navPush(); // where Back comes back to: the screen the page opened on

