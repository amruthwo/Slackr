// Prints the link test vectors from tweetnacl-js and link.js: gjs tools/webtest/vectors.js (from the repo root).
const GLib = imports.gi.GLib;
const read = (p) => new TextDecoder().decode(GLib.file_get_contents(p)[1]);
globalThis.self = globalThis;
if (typeof btoa === 'undefined') {
  globalThis.btoa = (s) => GLib.base64_encode(Uint8Array.from(s, (c) => c.charCodeAt(0)));
  globalThis.atob = (s) => String.fromCharCode(...GLib.base64_decode(s));
}
const W = (GLib.getenv('SLACKR_WEB') || 'app/src/main/assets/web') + '/';
(0, eval)(read(W + 'nacl.min.js'));
(0, eval)(read(W + 'link.js').replace("'use strict';", '') + '\nglobalThis.SlackrLink = SlackrLink;');
const L = globalThis.SlackrLink, enc = new TextEncoder();
const hex = (b) => Array.from(b, (x) => x.toString(16).padStart(2, '0')).join('');
const seq = (n, f) => Uint8Array.from({ length: n }, (_, i) => f(i));
const out = {};
out.SECRETBOX = hex(nacl.secretbox(enc.encode('Slackr'), seq(24, (i) => i), seq(32, (i) => i)));
const a = nacl.box.keyPair.fromSecretKey(seq(32, (i) => i + 1)), b = nacl.box.keyPair.fromSecretKey(seq(32, (i) => i + 101));
out.X25519_PUB_A = hex(a.publicKey);
out.X25519_SHARED = hex(nacl.scalarMult(a.secretKey, b.publicKey));
out.HMAC = hex(L.hmac(enc.encode('key'), enc.encode('slackr')));
out.HKDF = hex(L.hkdf(seq(32, () => 7), seq(32, () => 9), enc.encode('info'), 64));
// A full handshake: the web initiator against a responder written out by hand from docs/SECURITY.md.
const keyStr = L.b64(seq(32, () => 42)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const K = seq(32, () => 42);
const frames = [];
let respond;
const ws = { send(t) { frames.push(t); respond(t); }, close() { throw new Error('closed'); } };
let step = 0, kIR, kRI;
respond = (t) => {
  const m = JSON.parse(t);
  if (step++ === 0) {
    const eI = L.unb64(m.e), eR = b.publicKey;
    const reply = JSON.stringify({ t: 'hs', v: 1, e: L.b64(eR), p: L.b64(L.hmac(K, enc.encode('slackr/r'), eI, eR)) });
    frames.push(reply);
    const okm = L.hkdf(nacl.scalarMult(b.secretKey, eI), K, new Uint8Array([...enc.encode('slackr link v1'), ...eI, ...eR]), 64);
    kIR = okm.subarray(0, 32); kRI = okm.subarray(32);
    globalThis.pending = reply;
  } else {
    const eI = a.publicKey, eR = b.publicKey;
    if (m.p !== L.b64(L.hmac(K, enc.encode('slackr/i'), eI, eR))) throw new Error('bad I proof');
    const sealed = L.b64(nacl.secretbox(enc.encode('hi from R'), L.nonce(0), kRI));
    frames.push(sealed);
    globalThis.pending2 = sealed;
  }
};
let got = null;
L.initiate(ws, keyStr, { onOpen() {}, onMessage(t) { got = t; }, onFail(r) { throw new Error(r); } }, a);
ws.onopen();
ws.onmessage({ data: globalThis.pending });
ws.onmessage({ data: globalThis.pending2 });
if (got !== 'hi from R') throw new Error('got ' + got);
out.HANDSHAKE = frames.join('\n');
out.MEDIA_TOKEN = L.mediaToken(keyStr);
// Private messages: a (sender) to b, with a fixed nonce, opened by the Kotlin side.
out.DM_KEY = hex(L.dm.key(a, b.publicKey));
const sealed = L.dm.seal({ text: 'popcorn? 🍿', to: 'bob' }, a, b.publicKey, seq(24, (i) => 200 - i));
out.DM_NONCE = sealed.nonce;
out.DM_BOX = sealed.box;
out.DM_CODE = L.dm.safetyCode(a.publicKey, b.publicKey);
print(JSON.stringify(out, null, 1));
