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

## Private messages

Private messages are sealed end to end, on top of the sealed links: the host passes them along (or keeps them
for up to a day for someone who's away) but can't read them.

- Every device has a second key pair, X25519, just for these. A phone derives it from its identity seed
  (`HKDF-SHA-512(seed, info "slackr dm key")`), so it lives under the same Android Keystore wrapping; a browser makes
  a random one and keeps it in its local storage. The public half travels in the profile (`dmKey`).
- `key = HKDF-SHA-512(X25519(mine, theirs), salt "slackr dm", info lo | hi)`, where lo and hi are the two public
  keys in byte order, so both sides get the same key.
- `box = secretbox(json {text, to, replyTo?}, random 24-byte nonce, key)`, sent as `dm {msgId, to, nonce, box}`.
  The host adds `from` (the link it came in on) and the time. The recipient opens it with the key of whoever
  `from` says, and drops it unless it opens and the `to` inside is them, so a box can't be re-addressed or passed
  off as someone else's.
- **Safety code:** 12 digits from `SHA-512("slackr dm code" | lo | hi)`, shown under "Check" on both screens. Keys
  reach you through the host's member list, so a dishonest host could hand out its own keys and read along; if
  both screens show the same code, it didn't.
- DMs are kept in memory on the two devices only, and end with the party. Pictures can't be sent privately yet.

## Signed rules

The party's rules (mode, moderators, mutes, bans and the rest) go out signed by the host with its node key
(Ed25519). A node id is the hash of that key, so a phone checks the signature against the host it joined, and
ignores rules signed by anyone else or changed on the way. Bridges check them too, and refuse banned people at
their own door.

Phones also sign their moderation requests (with the time, so an old one can't be replayed after a minute). The
host only accepts a request from someone behind a bridge if it carries a valid signature from that person: a bridge
can't make up a moderator's mute or ban. Browsers have no node key, so their requests are trusted as their link is.

When another phone takes over hosting, it signs from then on, and phones learn its key when it welcomes them.

## What isn't done yet

- Chat goes through the host, which stamps each message with who sent it, so members can't pretend to be each
  other. But the host itself is trusted for group chat: messages aren't signed per sender yet. Group chat lives in
  the host's memory, and is saved with the room on the host's phone when it ends (to reopen it later).
- A node id is whatever its device says it is. That's harmless for private messages (a box only opens with the
  right key) but means a member could, for now, rejoin under someone else's id.
- Moderation is enforced by the host: it drops what a muted person sends, turns a member's playlist change
  into a suggestion in moderated mode and refuses banned node ids. A ban follows the identity, and identities are
  free to make, so "Approve new joiners" is the stronger door.
- A bridge passes up what the people behind it send, saying who each message is from. The host believes it,
  as it believes a direct joiner's node id; a bridge has the party key anyway, and private messages stay sealed
  end to end through it. A bridge also passes on the host's welcome, so a phone joining through a bridge learns
  the host's key from it.
- Phones that pass videos on keep a copy (up to 2 GB, in the app's cache), checked against the video's hash. Like
  the videos themselves, they never leave the party's devices.
- If the host's phone drops off and another takes over, but some phones can't reach the new host (on a hotspot
  that went with the old one, say), those carry on as a separate party until they rejoin.
- The nearby list shows a party's name, its host's name and how many people are there to anyone on the network.
- No analytics or crash reports are sent anywhere, ever.

## Test vectors

Made by tweetnacl-js and `link.js` (`gjs tools/webtest/vectors.js`), and checked by the Kotlin tests in
`core/src/test/…/LinkTest.kt` and `DmTest.kt`, so phones and browsers agree byte for byte.

| What | Input | Output (hex) |
|---|---|---|
| secretbox | key `00 01 … 1f`, nonce `00 01 … 17`, "Slackr" | `5d958e7175b2d948be72b0eaaef97a800d93592cacb8` |
| X25519 public | secret `01 02 … 20` | `07a37cbc142093c8b755dc1b10e86cb426374ad16aa853ed0bdfc0b2b86d1c7c` |
| X25519 shared | that secret × public of secret `65 66 … 84` | `c9ea6a3f79a000b60b076d4afc990b272f3f0b5aaa3f0b8713c209273e363863` |
| HMAC-SHA-512 | key "key", "slackr" | `8cdb5d164256ee9da47e4f2b014bd444…` |
| HKDF-SHA-512 | ikm 32 × `07`, salt 32 × `09`, info "info", 64 bytes | `e631c19071095d059c567382575a942a…` |
| media token | K = 32 × `2a` | `-k1XFX94dH7D4ZpI1GHNhw` |
| DM key | the two X25519 pairs above | `5cdc7075c94fc89383a535b715243c509789919295a4c1406d96b643eabc8baf` |
| DM safety code | the same two public keys | `0068 6945 3365` |

The whole handshake with K = 32 × `2a`, I's secret `01 … 20`, R's secret `65 … 84`, then R sending "hi from R":

```
{"t":"hs","v":1,"e":"B6N8vBQgk8i3VdwbEOhstCY3StFqqFPtC9/AsrhtHHw=","p":null}
{"t":"hs","v":1,"e":"VxR2nRFr92Q2rnS8eT0sMK0ZA8WaxSc4BcfiaYtBDDY=","p":"+BfehU/Y5245Q46aVK1AZjaHBbkx5dtV88DyyL1W4lloEeLvbbB42AYAN6HJHlFXeCygSPX+S7xp+oFxk1yhNg=="}
{"t":"hs","v":1,"e":null,"p":"e0p3Un6T0S94lksCikkxbABb6kd1/t4UxJgrj+xjglTQoscm1+a2LMorUXByyj359j2taKq22UesGO/QXpFwcQ=="}
GRdq9vCWnWhh4AMjK8Z7PMMgRjzF4zX0aQ==
```
