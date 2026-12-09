# Slackr: design and protocol

Status: draft 2, 2026-12-08 (owner answers folded in). "Slackr" is a working codename (see §14). License: GPL-3.0-or-later.

## 1. What it is

A peer-to-peer app for watching videos together, in sync, with people nearby, with no internet, server or
account. Everyone can add videos to a shared playlist, and a chat runs beside the video. Android phones can
host and extend the network; iPhones and anything else join through a web app served by any Android peer.

It grew out of Road Trip Hero (one parent's phone drives kids' tablets). Slackr is the peer version: no fixed
HQ, an optional moderator, and a mesh that can reach further than one hotspot.

**Goals, in order:** tight sync (same target as RTH: under one frame on a single hop, a couple of frames over
three hops); dead-simple joining; a chat that sits comfortably beside the video on a phone; works for friends or
coworkers with no setup; private by default.

**Scale:** built and tuned for about **10 people**, and designed and tested (with the mesh simulator, §15) to
hold up at **30–50**. Users are friends and coworkers on their own, reasonably modern phones (standard
Android and iOS, no company device management).

**Not goals (for now):** internet relay or cloud anything; voice or video calls (push-to-talk is a possible
later addition, §16); screen sharing; more than ~50 people in one mesh; iOS native app.

## 2. Platforms and stack

- **Android app** (phones first, tablets and foldables supported): Kotlin, Jetpack Compose, Material 3
  Expressive, Media3 ExoPlayer and Transformer, kotlinx.serialization, coroutines. minSdk 29 (Android 10:
  modern Wi-Fi APIs such as network suggestions and specifiers, scoped storage; devices are reasonably new).
  targetSdk latest.
- **Web client** (iPhone, iPad, laptops, any browser): plain HTML/CSS/JS served by every Android peer, no build
  step, no frameworks, like RTH's `assets/web`. Installable: `manifest.webmanifest`, icons (192, 512,
  maskable), `apple-touch-icon.png` (180×180), `apple-mobile-web-app-capable`, `theme-color` for light and
  dark, a small "Add to Home Screen" hint on iOS Safari the first time. A web client can **join, watch, chat,
  contribute and (as moderator) moderate**, but can't host or extend the mesh.
- **Modules:** `core` (pure Kotlin/JVM: protocol, clock sync, drift control, routing, playlist and chat
  logic, all unit-tested) and `app` (Android). Package `io.github.amruthwo.slackr`.
- **Flavors** (from AMBR): `full` (link downloads with yt-dlp; GitHub releases, per-ABI APKs) and `lite`
  (everything except link downloads; F-Droid-friendly). Separate application id suffix for lite.
- **No proprietary libraries.** In particular, not Google Nearby Connections (Play Services; not
  GPL/F-Droid friendly). Allowed crypto: lazysodium-android (MPL-2.0) on Android and tweetnacl-js (public
  domain) in the browser, so both sides speak libsodium primitives.

## 3. Networks and the mesh

### 3.1 Links

A **link** is any IP path between two Slackr peers. Slackr builds an application-level mesh over whatever
links exist:

| Link | How | Notes |
|---|---|---|
| Existing Wi-Fi / LAN | NSD (mDNS, `_slackr._tcp`) plus UDP broadcast beacons on port 47640 | Many work networks block peer traffic (client isolation) or multicast: fall back to joining by QR or typed address, and tell the user plainly when peers can't see each other. |
| **Peer hotspot** | An Android peer starts a Wi-Fi Direct group with a fixed name and passphrase (RTH `CarWifi.kt`), so phones, iPhones and laptops join it like normal Wi-Fi | Name `Slackr-<mesh word>-<n>`, passphrase = three words, kept per mesh so it's remembered. LocalOnlyHotspot as a fallback (random credentials, re-shown by QR). |
| **Bridge** | A peer that is a client on one network and hosts a peer hotspot at the same time (Wi-Fi STA + P2P/AP concurrency, common on recent phones: check `WifiManager.isStaApConcurrencySupported()` and test) | This is what makes the mesh grow: A hosts, B joins A and hosts its own, C joins B, and so on. Bridges should host on the same channel as their uplink when the API allows (`WifiP2pConfig.Builder.setGroupOperatingFrequency`) to avoid the radio hopping between channels. |
| Wi-Fi Aware (NAN) | Phase 6 experiment: direct Android-to-Android data paths with no access point | Support varies by phone; never the only path. |
| Bluetooth LE | Phase 6 experiment: discovery and presence, low-bandwidth chat when Wi-Fi is down | Not for video. |

### 3.2 Overlay

- Every install has a **node identity**: an Ed25519 key pair (stored in Android Keystore-wrapped storage).
  `nodeId` = first 16 bytes of SHA-256(public key), base32. Web clients get a key pair in IndexedDB.
- Peers keep TCP connections to their direct neighbors (port 47641, length-prefixed binary frames carrying
  JSON control messages; see §9). HTTP for media is a separate port (47642) with Range support, as in RTH.
- **Routing:**
  - Control, chat and presence are **flooded** with de-duplication (`msgId` seen-set, TTL in hops, default 8).
  - DMs and media use a **distance-vector table** built from neighbors' beacons: for each node, the next hop
    and the hop count. Beacons go out every 2 s, and a route expires after 10 s.
- **Topology target:** a tree or light mesh of up to ~50 nodes and about 4 hops. Each Android peer accepts
  up to 8 Wi-Fi Direct clients; the UI suggests "extend the mesh" when a host is near full or signal is weak.
- **Bandwidth at 30–50 people** is what limits scale, not the protocol.
  - One hotspot can't send a 2.5 Mbps video to 50 devices. Several hotspots, each serving its own few, can.
  - So media flows down the tree and each bridge caches what it relays (§6.2): every link carries a video
    once, however many people sit behind it.
  - Flooding is budgeted:
    - Beacons are small and every 2 s.
    - Chat messages are capped (2000 chars) and rate-limited per person (5 per 10 s; slow mode tightens this).
    - Typing indicators don't propagate beyond 2 hops.
  - When the mesh passes 15 people or 2 hops, the app suggests 480p (about 1.2 Mbps) for new contributions.
  - The mesh simulator must show sync error and chat latency staying within target at 50 nodes before
    Phase 5 is done.

### 3.3 Meshes are remembered

A **mesh** = `{meshId (random 128-bit), name, meshKey (32 random bytes), created, ownerNodeId}` plus the
hotspot credentials each Android peer used for it. Saved locally. "My meshes" lists them with last-seen time
and who was there; tap to rejoin. Rejoin also happens automatically when a known mesh's beacons are heard
or one of its hotspots is in range (Wi-Fi suggestion API, as RTH tablets do).

### 3.4 Joining

- **Invite** = QR code / link / short code: `slackr://join?m=<meshId>&k=<meshKey b64url>&ssid=…&pw=…&h=<host:port>`.
  The web form of the link is `http://<peer-ip>:47642/#m=…&k=…`; the key stays in the URL fragment, so it is
  never sent to the server.
- **iPhone:**
  1. Scan QR #1, a standard `WIFI:` code, to join the hotspot.
  2. Scan QR #2 to open the web app. RTH's two-QR pattern; one QR can't do both.
- **Android:**
  - With the app installed, scanning the invite joins the mesh and the hotspot together.
  - Without it, the page offers the APK straight from the peer (`/apk`, like RTH).
- **Moderated meshes** can require approval: a joiner waits in a "lobby" until a moderator lets them in.

## 4. Security and privacy (must ship before chat leaves Phase 2)

- **Link encryption:** every neighbor link runs a handshake authenticated by the mesh key:
  - Both sides send ephemeral X25519 keys and prove they know the mesh key with
    `HMAC(meshKey, transcript)`.
  - The session keys come from `HKDF(X25519 shared secret, meshKey)`.
  - Frames are then sealed with XChaCha20-Poly1305.
  - In other words, a small Noise-like XXpsk pattern built from libsodium primitives. Write it up in
    `docs/SECURITY.md` with test vectors, and keep it small.
- **Web clients:** the page is served over plain HTTP on the LAN, so WebCrypto isn't available (not a secure
  context). Use tweetnacl-js for the same handshake over WebSocket. The mesh key comes from the URL fragment.
- **DMs are end-to-end:**
  - Sealed with `crypto_box` (sender's X25519 key to recipient's), so relays carry them but can't read them.
  - Profiles show a short key fingerprint, for people who care.
- **Media** can be fetched by any mesh member. Media is sealed only on the link, not end to end.
- **Moderation is enforced by every node**: actions are signed by a moderator's node key and checked against
  the mesh's signed moderator list (§7).
- **Nothing leaves the mesh:**
  - No analytics or crash reporting.
  - Chat history is stored on the device only, per mesh, with a retention setting (default 7 days) and
    "clear history".
  - Leaving a mesh can wipe it.
- README note: Slackr is for people's own devices; respect the terms of the sites you download from.

## 5. Sync

Port RTH's method (read RTH `docs/DESIGN.md` → "How sync works"), extended for many peers and hops.

### 5.1 Roles in sync

- **Timekeeper and sequencer.** One node keeps the reference clock and orders playback commands.
  - In moderated mode: the moderator's Android node (or another Android node they pick).
  - In open mode: elected. Use the longest-connected Android node, with the lowest `nodeId` breaking ties.
  - Its term number increases each time it changes.
  - Web clients can never be the timekeeper.
- **Failover.** If the sequencer has been silent for 5 s, the next node in the election order takes over:
  1. It announces `term+1`.
  2. It carries on the last known PlaybackState from its own clock estimate, so a running video doesn't stop.

### 5.2 Mesh time

- Each node runs RTH's ClockSync against its **upstream neighbor**: its parent toward the timekeeper in the
  routing tree.
  - Ping 10/s at first, then 1/s.
  - Trust the quarter of samples with the lowest round trip and take their median.
- Each node publishes its own estimate of timekeeper time, so a node's offset is the sum of the per-hop
  offsets along the path. The stats overlay shows the per-hop error budget.
- If a node can reach the timekeeper directly (same network), it syncs to it directly, whatever the hop count.

### 5.3 Playback state

Same shape as RTH's `PlaybackState`:

- `{term, epoch, itemId, contentHash, playing, anchorMeshNs, anchorPositionMs, rate=1.0}`.
- Only the sequencer issues new states. Every command goes to the sequencer, which checks permissions (§7),
  applies it and floods the result.
- States are ordered by `(term, epoch)`: never apply an older one.

### 5.4 Starting and catching up

- **Start and seek lead time:** 1.5 s, plus 0.3 s per hop of the deepest ready node, capped at 3 s.
- **Waiting for slow devices:** each node reports `ready` once it has buffered the start of the item.
  - The sequencer waits for every node, or at most 4 s, then starts anyway.
  - Nodes that aren't ready yet join late and catch up with a seek. Unlike RTH, nobody pauses the whole group
    for one straggler.
- **Drift:** RTH's DriftController, unchanged on Android:
  - Under 8 ms off: leave it.
  - Up to 400 ms off: nudge the playback speed by up to ±5%.
  - Further than that: seek, aiming ahead by the device's learned seek latency.
- The web client uses `playbackRate` in the same way (RTH `app.js`).

### 5.5 Stats for nerds

A toggle in the player menu and a "📊" chip in the corner, per device.

**On every device:**
- **Clock:** offset, best RTT and jitter, hops to the timekeeper, term and epoch.
- **Playback:** sync error (ms, plus a 10 s sparkline), playback speed, last seek latency, start latency,
  buffer ahead.
- **Video:** bitrate, resolution and codec, dropped frames.
- **Route:** the media source and its path (e.g. `you → Mint Okapi → Spicy Walrus (source)`).

**On Android, also a mesh view:**
- A node graph with link RTT and throughput.
- Who hosts which hotspot.
- Each node's sync error.

## 6. Community playlist and content

### 6.1 Items

```
Item {
  itemId (random), contentHash (SHA-256 of file), title, durationMs, sizeBytes,
  width, height, videoCodec, audioCodec, container,
  contributor {nodeId, name}, addedAt (mesh time), sources: [nodeId]
}
```

- **Contributing on Android:**
  - Pick files or folders.
  - Share a video file to Slackr.
  - Share a **link** (YouTube, X, Instagram, Reddit, anything yt-dlp handles), via AMBR's ShareActivity and
    Downloader (`full` flavor only). The download runs in a WorkManager job with a notification, then the
    item is added.
  - The AMBR sign-ins (in-app WebView login, cookies passed to yt-dlp) carry over for sites that need them.
- **Contributing on the web:**
  - Upload a file: chunked and resumable, to the peer serving the page, which becomes its source.
  - Or paste a link: any `full`-flavor Android peer downloads it, and the user chooses which peer.
- **Compatibility.** Before an item goes in the playlist, check its container and codecs as RTH's TripPrep
  does.
  - If it won't play everywhere (MKV/HEVC/VP9 for iPhones, or over 720p for older devices), the contributor
    is offered "Convert for everyone", which uses Media3 Transformer and the hardware encoder.
  - Default target: 720p H.264/AAC MP4, about 2.5 Mbps.
  - Over a mesh, smaller is kinder: suggest 480p when the mesh has more than 2 hops.

### 6.2 Distribution

- Media is addressed by `contentHash`, so any node holding a copy can serve it.
- Nodes **pull through and cache**: a node asks its next hop toward a source. That hop serves the file from
  cache, or fetches it upstream while streaming it down. The relay is a range-aware tee.
- The cache has a size limit per device (setting, default 2 GB, LRU). Contributed originals are never
  evicted.
- **Prefetch:** while item N plays, nodes start fetching the first 30 s of item N+1, and then the rest if
  bandwidth allows.
- If an item's sources all leave and no cache holds it in full, it shows as "unavailable" and is skipped.

### 6.3 Playlist operations (through the sequencer)

- `add`, `remove`, `move(from, to)`, `playNow(itemId)`, `next`, `previous`, `seek`, `play`, `pause`,
  `setLoop`, `shuffleRest`.
- Each applied operation is flooded as a `PlaylistState {term, version, items[], currentIndex}`.
- In open mode, show who did what: a quiet line in the chat ("Spicy Walrus moved *Demo Day* up") and a
  10 s Undo for the person who did it.

## 7. Modes, roles and moderation

| | Open mode ("everyone drives") | Moderated mode |
|---|---|---|
| Add videos | Everyone | Everyone **suggests**; moderators approve (or "auto-approve" setting) |
| Reorder, remove, play, pause, seek | Everyone | Moderators |
| Mesh settings | Everyone except owner-only ones | Moderators |
| Chat | Everyone | Everyone; moderators can mute people, set slow mode, delete and pin messages |
| Mute a person (§7.1) | Owner only | Moderators |
| Kick / ban | Owner only | Moderators |

- **Owner:** the creator of the mesh. Can always switch modes, add or remove moderators, and transfer
  ownership.
- **Moderators:** listed in a `ModList {meshId, version, owner, moderators[], sig}` signed by the owner.
  Moderators sign their actions; nodes ignore unsigned or out-of-date moderation messages.
- A **ban** adds the `nodeId` to a signed ban list. Neighbors refuse its handshake.
  - Honest note for the UI: a determined person can make a new identity. With the "approve new joiners"
    setting, that just puts them back in the lobby.

### 7.1 Muting a person

- **Muting means:** that person can't chat (group or DMs to anyone except moderators) and can't add, move,
  remove or suggest videos, or change settings. They keep watching, with their own sound, as normal.
- **Lengths:** **60 seconds**, **5 minutes**, or **until lifted**. A moderator can lift it early.
- **What the muted person sees:**
  - The composer is replaced by "Muted by <moderator> · 4:12 left" (or "until a moderator unmutes you").
  - Playlist controls are disabled with the same note.
- **How it's enforced:**
  - Signed `mod {action: mute, target, until}`. `until` is a mesh time, or null for "until lifted".
  - Every node drops a muted person's chat and commands, so a modified client can't get around it.
  - The sequencer refuses their commands too.
- A quiet line in the chat says who was muted and for how long. Moderators always see who's muted in People.

## 8. Sound

- Each device controls its own volume and mute, with nothing pushed by others.
- Default sound mode on a new device:
  - **Headphones only** (RTH's mode: silent on the speaker until wired or Bluetooth headphones connect),
    because offices.
  - Options: Speaker / Headphones only / Muted.
  - Bluetooth timing nudge as in RTH 0.5.1.
- Nobody else can change a device's sound. Moderator "mute" is about chat and the playlist (§7.1), not
  audio.

## 9. Chat

### 9.1 Model

```
ChatMessage { msgId, meshId, room: "group" | dm:<nodeId>, author nodeId, sentAt (mesh time),
              text (≤ 2000 chars, Markdown-lite: *bold*, _italic_, `code`, links),
              replyTo?, mentions[], videoRef? {itemId, positionMs}, edited?, deleted? }
Reaction { msgId, emoji, author }
```

- **Group chat:** one room per mesh. Flooded, kept by every node, sorted by `sentAt` with `msgId` breaking
  ties.
- **DMs:** routed and end-to-end sealed. Store-and-forward for up to 24 h at relays when the recipient is
  away, and dropped after.
- **Catching up:** on joining, ask neighbors for the last 500 group messages. Messages are deduplicated by
  `msgId`.

### 9.2 Features that make it feel good beside a video

- **Timestamp chips:** typing `@0:42`, or long-pressing the progress bar and choosing "Mention this moment",
  attaches `videoRef`.
  - Tapping a chip shows the frame.
  - Anyone allowed to seek can jump everyone there.
- **Live reactions:** tapping an emoji floats it over everyone's video for 2 s, like live streams do.
  - Rate-limited.
  - Can be turned off per device.
- @mentions and DMs notify, including when the app is in the background or in PiP.
- Typing indicators, sent at most every 3 s.
- Unread markers.

### 9.3 Not now

Images and files in chat, threads, voice messages (could come later).

### 9.4 Moderation in chat

- Delete a message (it's tombstoned everywhere).
- Mute a person: 60 s, 5 min or until lifted (§7.1).
- Slow mode (one message per N seconds).
- "Pin" a message to the top.

## 10. Layouts

Look at YouTube (live chat and the mini player), Twitch (theater mode and the mobile landscape chat overlay)
and Google Meet (side panel on large screens) for patterns. Use window size classes and `WindowInsets.ime`
everywhere.

### 10.1 Phone, portrait (main layout)

- A 16:9 video pinned at the top.
- Under it, tabs: **Chat · Up next · People**. The composer sits at the bottom of Chat.
- **When the keyboard opens:**
  - The video stays pinned, and the chat list shrinks and stays scrolled to the newest message.
  - Below about 640 dp of window height, the video drops to a compact 16:9 strip at 40% width at top-left,
    with the latest message beside it, and returns when the keyboard closes.
  - Never let the keyboard cover the composer or the newest message.
- **Swipe the video down** for an in-app **mini player** (draggable, snaps to corners), which stays visible
  while browsing the library, DMs or settings.

### 10.2 Phone, landscape

- The video goes full screen.
- Chat is a translucent panel on the right, about 35% wide, toggled by a chat button or a swipe from the
  right edge (Twitch mobile).
- Incoming messages show as brief toasts at the bottom-left when the panel is closed. They can be turned off.
- Typing in landscape: the composer floats above the keyboard and the last 3 messages stay visible above it.

### 10.3 Leaving the app

System **picture-in-picture** (`onUserLeaveHint`), with play/pause and mute actions. Sync keeps running in PiP
because the player is the same object.

### 10.4 Tablets, foldables, large windows

- Video plus a side panel, side by side, with a draggable divider (default 68/32). The panel holds Chat,
  Up next and People.
- "Theater" toggle hides the panel.
- On a tabletop-posture foldable: video on the top half, chat on the bottom.

### 10.5 Web client

- The same patterns, responsive: portrait stacks, landscape and desktop go side by side.
- iOS keyboard: track `visualViewport` and keep the composer above it.
- iOS has no programmatic PiP for synced playback that we control, so the native `<video>` PiP button
  appears where Safari allows it, and it's fine if sync is paused there.

### 10.6 First run and tour

A short tour like RTH 0.5.4's: real screenshots, a highlight ring, Skip on every card, replay from Settings.
It also asks Android not to battery-optimize the app (RTH 0.5.3).

## 11. People and profiles

- **Default name:** quirky and workplace-safe, `Adjective Animal` with a matching emoji. Examples:
  - "Caffeinated Capybara ☕"
  - "Spreadsheet Sloth 📊"
  - "Synergy Llama 🦙"
  - "Deadline Dodo 🦤"
  - "Out-of-Office Otter 🏖️"
  - "Circle-Back Crab 🦀"
  - "Bandwidth Badger 📶"
  - "Standup Stingray 🧍"
  - "Reply-All Raccoon 📧"

  Ship ~120 adjectives and ~120 animals, curated, nothing mean. Add a suffix on a clash inside a mesh.
- **Changing your profile:**
  - First-run sheet: name field with 🎲 reroll, emoji picker, color pick from the four brand colors plus
    neutrals, optional photo (cropped square, 128 px, sent once over the mesh and cached by hash).
  - Changeable any time from the avatar in the top bar.
- **Profile:** `{nodeId, name, emoji, color, photoHash?, isWeb, role}`.
- **Presence:** online, away (app in background), watching / not watching.

## 12. Look and feel

- **Material 3 Expressive**, as in AMBR: shape-morphing buttons, squiggly progress bar, spring motion.
  Light and dark themes, following the system with an override.
- **Palette** (from the icon): #36c5f0 blue, #2eb67d green, #e01e5a red, #ecb22e yellow. **Use colors
  sparingly:**
  - Surfaces and text are neutral greys from a low-chroma scheme seeded by the blue.
  - Each color has one job:
    - **blue:** primary actions, links, selection
    - **green:** live / in sync / online
    - **red:** moderator actions, destructive, errors, "LIVE" badge
    - **yellow:** mentions, unread, highlights
  - Profile colors use all four, at reduced saturation in light theme.
- More grown-up than RTH: smaller type scale and denser lists on phones, no kid-sized buttons. Playful in
  the small touches: names, emoji, reactions, the icon, a little motion. Check contrast (WCAG AA) in both
  themes.
- Reuse RTH's `FitText` (labels shrink instead of clipping) and keep button and tile sizes consistent.

## 13. Protocol (v1)

### 13.1 Framing

- **Between peers:** TCP 47641. Each frame is `u32 length | sealed bytes`, and the plaintext is one JSON
  object (kotlinx.serialization, class discriminator `t`, `ignoreUnknownKeys`, `encodeDefaults`).
- **Web clients:** WebSocket on 47642 at `/ws`, using the same sealed JSON.
- **Media:** HTTP GET `/media/<contentHash>` with Range on 47642, authenticated by a per-session token
  issued over the sealed channel.

### 13.2 Envelope (every flooded or routed message)

```
{ t, msgId, meshId, from, to?, ttl, hops, sentAt, sig? , body... }
```
`sig` (Ed25519 by `from`) on moderation and ownership messages, and on profile updates.

### 13.3 Messages

| t | Direction | Purpose |
|---|---|---|
| `hello` / `welcome` | link | handshake result: nodeId, pubkeys, app version, protocol version, capabilities (canHost, canBridge, fullFlavor, isWeb) |
| `beacon` | flood (TTL 1–8) | presence + routes: `{nodeId, routes:[{node, hops}], hosts:{ssid?}, load}` every 2 s |
| `ping` / `pong` | link | clock sync, as RTH: `{seq, clientSendNs}` / `{seq, clientSendNs, serverRecvNs, serverSendNs, meshOffsetNs}` |
| `elect` | flood | `{term, candidate, reason}`; highest term wins; same term → election order |
| `state` | flood | PlaybackState (§5.3) |
| `ready` | routed → sequencer | `{itemId, bufferedMs}` |
| `cmd` | routed → sequencer | playback/playlist command `{action, args…}` |
| `playlist` | flood | PlaylistState (§6.3) |
| `itemOffer` | flood | a new Item's metadata; nodes fetch thumbnails `/thumb/<hash>` |
| `profile` | flood, signed | Profile (§11) |
| `chat` / `react` / `typing` | flood | §9 |
| `dm` | routed, E2E sealed | `{to, nonce, box}` |
| `mod` | flood, signed | `{action: mute/unmute/delete/pin/slowMode/kick/ban/approve, target, until?}` |
| `modlist` | flood, signed by owner | ModList (§7) |
| `meshInfo` | flood, signed by owner | name, mode, settings |
| `stats` | routed (on request) | a node's stats snapshot for the mesh view |

Version everything with `protocol: 1`. Unknown fields are ignored, and messages with an unknown `t` are
relayed but not acted on, so newer peers can mix with older ones.

## 14. Name and branding

"Slackr" and the four icon colors are the owner's choice for a small app shared with friends and coworkers.
(The colors match Slack's and the name is close, which is fine at this scale. If it ever grows, a rename should
take minutes.)

**Keep rebranding a one-place change:**
- **Gradle:** `gradle.properties` holds `slackr.appName`, `slackr.applicationId` and the four colors as
  `slackr.color.blue/green/red/yellow`.
  - Gradle generates `app_name` and color resources from them (`resValue`) and a `Brand.kt` constant
    object (`buildConfigField` or a generated source).
  - Nothing else hard-codes the name or colors.
- **Web:** generated from the same values at build time: `web/brand.css` (CSS variables), the manifest name
  and theme-color, and the page title.
- **Network names:** hotspot SSID prefix, mDNS service type and URL scheme come from the same values.
  - Changing them is a breaking protocol change: bump the protocol version.
- **Icons:** keep `Slackr.svg` and a small script (`tools/make-icons.sh`, ImageMagick) that regenerates every
  icon size. The adaptive icon, monochrome icon, favicon, apple-touch-icon and the web manifest's 192/512
  and maskable icons all come from one source.
- Write `docs/REBRANDING.md`: the checklist above in five lines.

## 15. Plan (phases, each ends in a working, tested build)

1. **Skeleton:**
   - project, `core`/`app` modules, flavors, CI (release workflow like RTH: per-ABI APKs for `full`, one for
     `lite`)
   - theme (light/dark), icon set, identity and profiles with default names
   - Settings, About, updater (GitHub releases + from a peer, like RTH)
2. **One hop, watching together:**
   - host a peer hotspot or use the LAN; join by QR (Android) and two QRs (web)
   - community playlist from local files
   - synced playback ported from RTH (sequencer = host), web client
   - stats overlay, compatibility check and conversion
3. **Security, then chat:**
   - link encryption and web handshake (§4)
   - group chat, DMs (E2E), reactions, timestamp chips, notifications
   - phone portrait/landscape layouts, mini player, PiP
4. **Modes and moderation:** open vs moderated, signed mod lists, suggestions lane, muting (60 s, 5 min, until
   lifted), chat moderation, lobby approval, owner transfer.
5. **Mesh:**
   - bridges (STA + hosted group), routing, flooding, relay caching, multi-hop clock sync
   - sequencer election and failover
   - remembered meshes and auto-rejoin, mesh view in stats
6. **Downloads and extras:**
   - AMBR link downloads (`full` flavor) with sign-ins and yt-dlp updates
   - web uploads and "download this link for me"
   - tablets/foldables layouts, the tour
   - Wi-Fi Aware and BLE experiments

7. **Games: trivia night:**
   - general-knowledge trivia between videos (or instead of one): the host starts a game, everyone answers on
     their own screen (app and web), with a countdown synced on mesh time like playback
   - people vote on the category for each round; questions of every difficulty, worth more when harder
   - live scoreboard, a per-game winner, and a **daily leaderboard** that resets at midnight and is kept per
     mesh (so a group that meets every day sees who's on a streak)
   - questions ship offline with the app (an open-licensed question bank), so it works with no internet

**Tests:**
- `core` unit tests for clock sync over simulated multi-hop links, election and failover, routing
  convergence, the playlist sequencer, chat ordering and dedupe, and the crypto handshake (test vectors).
- A JVM "mesh simulator": N in-process nodes with configurable latency, jitter and loss per link, that
  checks sync error and convergence.
- Headless-Chromium screenshots of the web client against a fake peer, as RTH does.
- Device checks are listed per phase in `docs/TESTING.md`.

## 16. Later, maybe

- Push-to-talk voice or voice rooms (look at Opus over the same sealed links).
- Images and files in chat; threads.
- Wi-Fi Aware / BLE as real transports (Phase 6 experiments first).

## 17. README (write it once the app works; update it each release)

Model it on RTH's and AMBR's READMEs (both on GitHub under amruthwo). Sections:

1. Centered icon, one-line pitch ("Watch videos together, in sync, with the people around you. No internet,
   no accounts."), badges: latest release, Android version, GPL-3.0.
2. **What is it?** Two short paragraphs.
3. **Features**, emoji-headed groups (Watch together · Chat · Mesh · Moderation · Downloads · Privacy),
   with a screenshot row under each group.
4. **Install:** table of APKs (`full` per-ABI and `lite`) with what each includes; the Obtainium badge; iPhone
   and laptop: "join the Wi-Fi, scan the second QR, Add to Home Screen".
5. **First session:** five numbered steps from "start a mesh" to "everyone's watching".
6. **How sync works**, short, linking to `docs/DESIGN.md`.
7. **Build:** commands, flavors.
8. **License.**

**Screenshots** (in `docs/screenshots/`, ~400 px wide in the README):
- **Phone portrait:** video with chat; keyboard open.
- **Phone landscape:** chat overlay.
- **Tablet:** side by side.
- **Mini player and PiP.**
- **Up next** (open mode and moderated mode with suggestions).
- **People and profile editor.**
- **Moderation:** a muted person's view.
- **Stats for nerds:** with the mesh view.
- **Web client:** on an iPhone-sized viewport.
- **Share a link to download.**
- **Light and dark:** a matching pair.

How to make them (RTH did this successfully):
- **Demo content only:**
  - generated demo videos (ffmpeg gradients, the icon, made-up titles)
  - a demo mesh of made-up people with default-style names
  - never anyone's real videos, names or chats
- **Capturing:**
  - Android: `adb exec-out screencap -p` when the user has the screen up.
  - Short-lived states: `adb shell screenrecord`, then pick frames with `ffmpeg -vf fps=1` by frame number,
    and delete the recording from the device.
  - Web client: headless Chromium against a fake peer.
- **Cleaning up:** crop the status bar; blur any IP addresses; compress (PNG for the README, WebP for
  in-app tour images).
- Also fill `fastlane/metadata/android/en-US/` (title, short and full description, phone screenshots) so
  F-Droid and Obtainium listings look right later.
