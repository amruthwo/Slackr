# Security

Slackr has no servers. Everything travels between the phones and browsers at a party, and every link between
two of them is sealed with the party's key. This page says how, so it can be checked.

## The party key

Each party (a "mesh") has a random 32-byte key, made on the host's phone when the party starts. It travels
only inside the invitation: the QR code, the shared link, or the browser link, where it sits after the `#`
(browsers never send that part to a server). Without it you can see that a party exists nearby, but you can't
join it, read anything said in it, or fetch its videos.

Phones remember the keys of parties they made or joined (up to 20), so they can rejoin from the nearby list.
Anyone else needs the QR code or link.

## Sealed links

Every link, phone to phone and browser to phone, starts with this handshake. `K` is the party key, `eI`/`eR`
are fresh X25519 keys made for this one link by the side that connects (I) and the side that answers (R).

```
I → R   { t: "hs", v: 1, e: eI }
R → I   { t: "hs", v: 1, e: eR, p: HMAC(K, "slackr/r" | eI | eR) }
I → R   { t: "hs", v: 1, p: HMAC(K, "slackr/i" | eI | eR) }
```

- Each side checks the other's proof `p` (HMAC-SHA-512) before going on, so both know the other holds `K`.
  The joiner checks first, so a wrong or stale invite gets a clear "this invitation is for another party".
- Keys: `HKDF-SHA-512(ikm = X25519(e, E'), salt = K, info = "slackr link v1" | eI | eR)` gives 64 bytes:
  the first 32 seal I → R, the last 32 seal R → I.
- Every message after that is NaCl `secretbox` (XSalsa20-Poly1305) of its JSON, base64 in the frame. The nonce
  is a per-direction counter (16 zero bytes, then a big-endian u64), so a dropped, reordered, replayed or changed
  frame fails to open and the link closes.
- Fresh link keys every time: someone who later learns `K` still can't read links they recorded, unless they also
  had one of the ephemeral secrets.

Browsers do the same thing in `app/src/main/assets/web/link.js`. The page is plain HTTP on the local network,
which browsers don't treat as a secure context, so WebCrypto isn't there; tweetnacl-js (public domain, vendored as
`nacl.min.js`) provides X25519, secretbox and SHA-512, and HMAC and HKDF are built on it. Phones use BouncyCastle
for the same primitives (`core/…/crypto/Link.kt`).

The plan first named XChaCha20-Poly1305; tweetnacl-js has XSalsa20-Poly1305 instead, which is the same design with
the same nonce size, so both ends use that.

## Videos and thumbnails

Video is streamed over plain HTTP (players need HTTP with Range requests), from whichever phone has it. Each
request needs `?a=<token>`, where `token = base64url(HMAC-SHA-512(K, "slackr media")[0..16])`. Only people with the
key can work it out, so strangers on the same Wi-Fi get `403`. The video bytes themselves aren't encrypted on the
way: someone on the same Wi-Fi who also knows the key could watch them, which is no more than joining would give.
On a party's own hotspot the Wi-Fi itself is WPA2-encrypted too.

Chat pictures and GIFs work the same way: uploaded to the host (`POST /upload?a=<token>`, up to 8 MB), kept in
its memory for the party only (about 100 MB, oldest dropped first), and served at `/img/<hash>?a=<token>`. The host
keeps only real JPEG, PNG, GIF and WebP files, judged by their first bytes.

Open to anyone on the network: the web page itself, `/version`, `/apk` (so people can install the app from the
host) and `/name` (name suggestions).

## What isn't done yet

- Chat goes through the host, which stamps each message with who sent it, so members can't pretend to be each
  other. But the host itself is trusted: messages aren't signed per sender yet, and there are no private messages
  yet (they'll be end-to-end encrypted). Chat lives only in the host's memory and ends with the party.
- The nearby list shows a party's name, its host's name and how many people are there to anyone on the network.
- No analytics or crash reports are sent anywhere, ever.

## Test vectors

Made by tweetnacl-js and `link.js` (`gjs tools/webtest/vectors.js`), and checked by the Kotlin tests in
`core/src/test/…/LinkTest.kt`, so phones and browsers agree byte for byte.

| What | Input | Output (hex) |
|---|---|---|
| secretbox | key `00 01 … 1f`, nonce `00 01 … 17`, "Slackr" | `5d958e7175b2d948be72b0eaaef97a800d93592cacb8` |
| X25519 public | secret `01 02 … 20` | `07a37cbc142093c8b755dc1b10e86cb426374ad16aa853ed0bdfc0b2b86d1c7c` |
| X25519 shared | that secret × public of secret `65 66 … 84` | `c9ea6a3f79a000b60b076d4afc990b272f3f0b5aaa3f0b8713c209273e363863` |
| HMAC-SHA-512 | key "key", "slackr" | `8cdb5d164256ee9da47e4f2b014bd444…` |
| HKDF-SHA-512 | ikm 32 × `07`, salt 32 × `09`, info "info", 64 bytes | `e631c19071095d059c567382575a942a…` |
| media token | K = 32 × `2a` | `-k1XFX94dH7D4ZpI1GHNhw` |

The whole handshake with K = 32 × `2a`, I's secret `01 … 20`, R's secret `65 … 84`, then R sending "hi from R":

```
{"t":"hs","v":1,"e":"B6N8vBQgk8i3VdwbEOhstCY3StFqqFPtC9/AsrhtHHw=","p":null}
{"t":"hs","v":1,"e":"VxR2nRFr92Q2rnS8eT0sMK0ZA8WaxSc4BcfiaYtBDDY=","p":"+BfehU/Y5245Q46aVK1AZjaHBbkx5dtV88DyyL1W4lloEeLvbbB42AYAN6HJHlFXeCygSPX+S7xp+oFxk1yhNg=="}
{"t":"hs","v":1,"e":null,"p":"e0p3Un6T0S94lksCikkxbABb6kd1/t4UxJgrj+xjglTQoscm1+a2LMorUXByyj359j2taKq22UesGO/QXpFwcQ=="}
GRdq9vCWnWhh4AMjK8Z7PMMgRjzF4zX0aQ==
```
