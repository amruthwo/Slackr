# Design notes

Decisions made while building Slackr, and why.

## Crypto library (Phase 1)

The plan allowed lazysodium-android and tweetnacl-js. `core` uses **BouncyCastle** (`bcprov`, MIT license)
instead, because:

- `core` is plain JVM code that must be unit-tested on the JVM with the same crypto as the phone, and
  BouncyCastle is pure Java: one implementation, identical on both, no native libraries.
- No native `.so` files means no 16 KB page-size alignment problems on newer phones, and nothing extra for F-Droid.
- It has everything the protocol needs: Ed25519, X25519, XSalsa20/XChaCha20, Poly1305, HKDF and HMAC.

The browser still uses tweetnacl-js. tweetnacl has Ed25519, X25519, XSalsa20-Poly1305 (`secretbox`/`box`)
and SHA-512, but **not** XChaCha20 or HKDF/HMAC-SHA-256. So for Phase 3, the link handshake should be built
from what both sides have: X25519, XSalsa20-Poly1305 for frames, and HMAC/HKDF over SHA-512 (a few lines on top of
`nacl.hash`). BouncyCastle can do exactly the same on Android.

## Identity

- The Ed25519 seed (32 bytes) is stored encrypted with an AES-GCM key held in the Android Keystore.
- If it can't be opened (Keystore reset, data restored to another phone), a new identity is made.
- App backups are off (`allowBackup=false`, data extraction rules exclude everything): nothing leaves the device.
- `nodeId` = base32(first 16 bytes of SHA-256(public key)), 26 characters; the fingerprint shown in profiles is
  its first 12 characters in groups of four.

## Updates

- GitHub: the latest release's asset is chosen by flavor and CPU type (`ReleaseAssets.pick`).
- From a peer (wired up in Phase 2): a peer serves `/version` (`PeerBuild`) and `/apk` (its own installed APK) on
  port 47642. A phone only offers it when the application id matches (full vs lite), the version is newer
  and the CPU type fits.

## Watch together (Phase 2)

- **Everything network-side lives in `core`** (plain Kotlin): `Sequencer` (playlist and playback rules),
  `PartyHost` / `PartyClient`, the HTTP server (Range, proxying, WebSocket), framing and LAN beacons. The
  Android app adds the device bits through `Platform` (clock, files, assets, APK). This is why the whole party
  runs in JVM tests and in the demo host on a computer.
- **The host is the sequencer and the timekeeper.** Phase 2 is one hop: every phone and browser connects straight to
  the host, so there's no flood envelope or relay yet; membership comes from the host's roster instead of beacons.
  Phase 5 adds both.
- **Wire format:** app links are 4-byte big-endian length + JSON (`FrameTransport`); browsers use the same JSON
  over a WebSocket on the HTTP port. Ports: beacons 47640 (UDP), peers 47641, HTTP 47642.
- **Videos stream from the phone that added them.** The host proxies `/media/<hash>` (with Range) to that phone,
  so browsers only ever talk to the host. Nothing is copied to the host.
- **Starting together:** a new item is cued paused and the sequencer waits up to 4 s for `ready` from every
  watching node, then schedules the start 1.5 s ahead. Browsers count as watching only once someone taps
  "Tap to watch" there, so an idle tab can't hold everyone up.
- **Hotspot name:** Android requires Wi-Fi Direct group names to start with `DIRECT-xy-`, so the spec's
  `Slackr-<word>` is `DIRECT-sl-Slackr-<Word>`, with a three-word passphrase. A hotspot party keeps the same
  name and passphrase for its lifetime.
- **Security:** every link is sealed with the party key from the invite, and media needs a token made from it.
  See [SECURITY.md](SECURITY.md). Joining from the nearby list works only for parties this phone has been to.
- **Sealing the host's sender:** each joiner's sender thread takes the next message, *then* looks up the link,
  because the link switches from raw to sealed after the handshake while the thread is already waiting.
