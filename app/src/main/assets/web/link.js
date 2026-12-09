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

  return { initiate, mediaToken, meshKeyBytes, hmac, hkdf, nonce, b64, unb64, WRONG_PARTY };
})();
if (typeof module !== 'undefined') module.exports = SlackrLink;
