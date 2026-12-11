// SPDX-License-Identifier: GPL-3.0-or-later
// Seals the WebSocket with the mesh key, exactly as phones seal their links (core/crypto/Link.kt and
// docs/SECURITY.md). Plain HTTP on a LAN isn't a secure context, so there's no WebCrypto: tweetnacl-js does
// X25519 and secretbox, and HMAC/HKDF are built on its SHA-512.
'use strict';
const SlackrLink = (() => {
  const enc = new TextEncoder(), dec = new TextDecoder();
  const VERSION = 1;
  const cat = (...parts) => {
    const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
    let o = 0; for (const p of parts) { out.set(p, o); o += p.length; }
    return out;
  };
  const b64 = (b) => { let s = ''; for (let i = 0; i < b.length; i++) s += String.fromCharCode(b[i]); return btoa(s); };
  const unb64 = (s) => { try { return Uint8Array.from(atob(s), (c) => c.charCodeAt(0)); } catch (e) { return null; } };
  const unb64url = (s) => unb64(s.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((s.length + 3) % 4));
  const b64url = (b) => b64(b).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  const equal = (a, b) => a && b && a.length === b.length && nacl.verify(a, b);

  /** HMAC-SHA-512 (RFC 2104). */
  function hmac(key, ...parts) {
    if (key.length > 128) key = nacl.hash(key);
    const k = new Uint8Array(128); k.set(key);
    return nacl.hash(cat(k.map((b) => b ^ 0x5c), nacl.hash(cat(k.map((b) => b ^ 0x36), ...parts))));
  }
  /** HKDF-SHA-512 (RFC 5869). */
  function hkdf(ikm, salt, info, length) {
    const prk = hmac(salt, ikm);
    const out = new Uint8Array(length);
    let t = new Uint8Array(0);
    for (let i = 1, o = 0; o < length; i++) {
      t = hmac(prk, t, info, Uint8Array.of(i));
      out.set(t.subarray(0, Math.min(t.length, length - o)), o); o += t.length;
    }
    return out;
  }
  function nonce(counter) {
    const n = new Uint8Array(24);
    for (let i = 0; i < 8 && counter > 0; i++) { n[23 - i] = counter % 256; counter = Math.floor(counter / 256); }
    return n;
  }
  function meshKeyBytes(meshKey) {
    const k = meshKey ? unb64url(meshKey) : null;
    return k && k.length === 32 ? k : null;
  }
  function mediaToken(meshKey) { return b64url(hmac(meshKeyBytes(meshKey), enc.encode('slackr media')).subarray(0, 16)); }

  const WRONG_PARTY = 'This invitation is for another party, or that party has ended. Ask for a fresh QR code.';

  /**
   * Runs the initiator's side of the handshake on [ws] (call before it opens). Then [onOpen](link) once sealed,
   * [onMessage](text) for each message, [onFail](reason) if the host has another key. link.send(text) seals.
   */
  function initiate(ws, meshKey, { onOpen, onMessage, onFail, onPlain }, eph = nacl.box.keyPair()) {
    const k = meshKeyBytes(meshKey);
    let sendKey = null, recvKey = null, sent = 0, received = 0;
    const eI = eph.publicKey;
    const link = {
      send(text) { ws.send(b64(nacl.secretbox(enc.encode(text), nonce(sent++), sendKey))); },
    };
    ws.onopen = () => ws.send(JSON.stringify({ t: 'hs', v: VERSION, e: b64(eI), p: null }));
    ws.onmessage = (ev) => {
      if (recvKey) {
        const box = unb64(ev.data);
        const plain = box && nacl.secretbox.open(box, nonce(received++), recvKey);
        if (!plain) { ws.close(); return; }
        onMessage(dec.decode(plain));
        return;
      }
      let m; try { m = JSON.parse(ev.data); } catch (e) { ws.close(); return; }
      if (m.t !== 'hs') { if (onPlain) onPlain(m); ws.close(); return; } // an older host
      const eR = m.e && unb64(m.e);
      if (!eR || eR.length !== 32 || !equal(unb64(m.p || ''), hmac(k, enc.encode('slackr/r'), eI, eR))) {
        onFail(WRONG_PARTY); ws.close(); return;
      }
      ws.send(JSON.stringify({ t: 'hs', v: VERSION, e: null, p: b64(hmac(k, enc.encode('slackr/i'), eI, eR)) }));
      const okm = hkdf(nacl.scalarMult(eph.secretKey, eR), k, cat(enc.encode('slackr link v1'), eI, eR), 64);
      sendKey = okm.subarray(0, 32); recvKey = okm.subarray(32, 64);
      onOpen(link);
    };
    return link;
  }

  // Private messages, sealed end to end (core/Dm.kt, docs/SECURITY.md "Private messages").
  const sortKeys = (a, b) => { for (let i = 0; i < a.length; i++) if (a[i] !== b[i]) return a[i] < b[i] ? [a, b] : [b, a]; return [a, b]; };
  const dm = {
    /** This browser's DM key pair from a stored 32-byte secret. */
    keyPair: (secret) => nacl.box.keyPair.fromSecretKey(secret),
    key(mine, theirs) {
      const [lo, hi] = sortKeys(mine.publicKey, theirs);
      return hkdf(nacl.scalarMult(mine.secretKey, theirs), enc.encode('slackr dm'), cat(lo, hi), 32);
    },
    /** Returns {nonce, box} (base64) for a DmBody object. */
    seal(body, mine, theirs, n = nacl.randomBytes(24)) {
      return { nonce: b64(n), box: b64(nacl.secretbox(enc.encode(JSON.stringify(body)), n, dm.key(mine, theirs))) };
    },
    /** The DmBody inside a dm message, or null. */
    open(msg, mine, theirs) {
      const n = unb64(msg.nonce), box = unb64(msg.box);
      if (!n || !box || n.length !== 24) return null;
      const plain = nacl.secretbox.open(box, n, dm.key(mine, theirs));
      if (!plain) return null;
      try { return JSON.parse(dec.decode(plain)); } catch (e) { return null; }
    },
    /** 12 digits in three groups, the same on both screens. */
    safetyCode(a, b) {
      const [lo, hi] = sortKeys(a, b);
      const h = nacl.hash(cat(enc.encode('slackr dm code'), lo, hi));
      let n = 0n; for (let i = 0; i < 6; i++) n = (n << 8n) | BigInt(h[i]);
      const s = (n % 1000000000000n).toString().padStart(12, '0');
      return `${s.slice(0, 4)} ${s.slice(4, 8)} ${s.slice(8)}`;
    },
  };

  /**
   * "Ask to join" for a browser without an invite (core/crypto/Knock.kt is the other side; the host's WebSocket
   * takes a knock in place of the link handshake):
   *   guest → host  knock { e: eG, profile }
   *   host → guest  knockAck { e: eH }           both show code(eG, eH): two emoji to compare
   *   host → guest  admit { box } | deny { reason }   box = secretbox(Admission, nonce 0, HKDF(X25519, "slackr knock", eG|eH))
   * [onCode](emoji) once the host answers; [onAdmit]({ meshId, meshKey, name }) or [onDeny](reason). Returns a way to give up.
   */
  const KNOCK_EMOJI = ["🦊", "🐙", "🦒", "🐢", "🦉", "🐝", "🦀", "🐳", "🦜", "🐌", "🦔", "🐧", "🦩", "🐞", "🦕", "🐿️", "🍉", "🍋", "🍇", "🍒", "🥑", "🌽", "🥕", "🍄", "🌶️", "🍩", "🧁", "🍪", "🥨", "🧀", "🍕", "🌮", "⚽", "🎸", "🎲", "🪁", "🎈", "🧩", "🛼", "🏓", "🚲", "🚀", "⛵", "🚂", "🛸", "🎺", "🥁", "🪀", "🌵", "🌻", "🌙", "⭐", "🔥", "🌈", "❄️", "⚡", "🍀", "🌊", "⛄", "🌋", "💎", "🔔", "🎁", "🧲"];
  function knock(url, profile, { onCode, onAdmit, onDeny }, eph = nacl.box.keyPair()) {
    const ws = new WebSocket(url);
    let eH = null, done = false;
    const finish = (f, v) => { if (done) return; done = true; try { ws.close(); } catch (e) { /* gone */ } f(v); };
    ws.onopen = () => ws.send(JSON.stringify({ t: 'knock', v: 1, e: b64(eph.publicKey), profile }));
    ws.onmessage = (ev) => {
      let m; try { m = JSON.parse(ev.data); } catch (e) { return; }
      if (m.t === 'knockAck') {
        eH = unb64(m.e);
        if (!eH || eH.length !== 32) return finish(onDeny, "That isn't a party.");
        const h = hmac(enc.encode('slackr knock code'), eph.publicKey, eH);
        onCode(KNOCK_EMOJI[h[0] & 63] + KNOCK_EMOJI[h[1] & 63]);
      } else if (m.t === 'admit' && eH) {
        const key = hkdf(nacl.scalarMult(eph.secretKey, eH), enc.encode('slackr knock'), cat(eph.publicKey, eH), 32);
        const plain = nacl.secretbox.open(unb64(m.box) || new Uint8Array(0), new Uint8Array(24), key);
        if (!plain) return finish(onDeny, 'The answer was damaged. Try again.');
        finish(onAdmit, JSON.parse(dec.decode(plain)));
      } else if (m.t === 'deny') finish(onDeny, m.reason || 'The host said no.');
    };
    ws.onclose = () => finish(onDeny, eH ? 'Lost the host before they answered. Try again.' : "Couldn't reach the party.");
    return () => finish(() => {});
  }

  return { initiate, mediaToken, meshKeyBytes, hmac, hkdf, nonce, b64, unb64, WRONG_PARTY, dm, knock, KNOCK_EMOJI };
})();
if (typeof module !== 'undefined') module.exports = SlackrLink;
