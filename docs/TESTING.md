# Testing

Automated: `./gradlew :core:test` (JVM unit tests, including a real host and two clients on localhost with skewed
clocks). Web client: run the demo host (`tools/make-demo-videos.sh`, then `./gradlew :app:generateWebBrand :core:demoHost`) and
`python3 tools/webtest/sync_test.py <join link> <out dir>`, which drives two headless Chromiums (phone and laptop
sized), checks play / seek / pause, measures how far apart they play and saves screenshots. The mesh simulator
arrives with Phase 5.

Device checks, per phase. Tick them on a real phone before calling a phase done.

## Phase 1: skeleton

- [ ] Fresh install shows the welcome sheet with a default name and matching emoji; 🎲 rolls new ones.
- [ ] Pick a photo: it is cropped square; remove it again. Pick an emoji and each color.
- [ ] "Let's go" lands on Home; the avatar in the top bar matches. Relaunch: same name, same key fingerprint.
- [ ] Edit profile from the avatar and from Settings; the keyboard never covers the name field.
- [ ] Appearance: System / Light / Dark switch at once, including the status bar icons.
- [ ] Launcher icon looks right with circle and squircle masks, and as a themed (monochrome) icon.
- [ ] `full` and `lite` install side by side, as "Slackr" and "Slackr Lite".
- [ ] Updates: "Check GitHub" says up to date (or offers the right APK for the flavor and CPU) and installs it.
- [ ] Clear data: a new identity (new fingerprint) is made, with no crash.

## Phase 2: watch together

Hosting and joining
- [ ] Start a party with "Make a hotspot": the invite sheet says "Hotspot on · 5 GHz" (or 2.4); the network is
      `DIRECT-sl-Slackr-<Word>`. Allow "Nearby devices" when asked (Android 13+), location on 10–12.
- [ ] A second Android phone: Join one → scan the app code → Android asks to join the Wi-Fi → the party opens.
- [ ] An iPhone: scan the Wi-Fi code with the Camera, then the web code; pick a name; "Tap to watch" plays in sync.
      Add to Home Screen and reopen it.
- [ ] A laptop on the hotspot opens the web link and joins.
- [ ] "Use this Wi-Fi" at home: another phone sees the party under "On this Wi-Fi" and joins with one tap;
      typing the host's address works too.
- [ ] A `slackr://join?…` link opened from a messaging app joins.

Playlist and playback
- [ ] Add videos and a folder from each phone; titles, durations and thumbnails show everywhere, "Added by …".
- [ ] Play, pause, next, previous, seek, play now, move, remove, loop, shuffle: from Android and from a browser.
- [ ] A new video waits ("Getting everyone ready…") and then starts on the same frame on every screen
      (film them together, or listen: the beeps on every second of the demo videos must sound as one).
- [ ] Sync holds: People shows "in sync" for everyone; 📊 shows sync within ±20 ms after a few seconds.
- [ ] A phone whose video it is leaves: its items say "Unavailable" and get skipped.
- [ ] Screen off / another app on top: the party keeps playing (notification shows); "Leave" in the
      notification works. The host's "End the party" stops it for everyone.
- [ ] Wi-Fi drops for a few seconds: everyone reconnects and catches up.

Compatibility and conversion
- [ ] Add an MKV, an HEVC and a 4K video: the "Not everyone can play this" / "This one is big" dialog appears.
- [ ] "Convert for everyone" shows progress, then adds a 720p MP4 that plays on an iPhone; Cancel works;
      the 480p option makes a smaller file.
- [ ] "Add as is" adds it; the browser says it can't play it rather than hanging.

Updates
- [ ] A phone with an older build sees the host offer its newer build ("Update from nearby phone").

## Phase 3: sealed links

Automated: `LinkTest` (handshake, tampering, replay, wrong key, and byte-for-byte vectors from tweetnacl-js), and
`PartyTest` (a stranger with another party's invite is refused; media without the token gets 403). In headless
Chromium against the demo host: two browsers sync over sealed links; a page opened without the key or with
another key says so.

On devices
- [ ] Join by QR from a second Android phone; play, seek, add a video from the joiner.
- [ ] iPhone joins from the web QR and plays.
- [ ] The nearby list says "Scan its QR" for a new party and "Rejoin" for one this phone has joined before.
- [ ] Typing the host's address into a browser (no `#…&k=` part) shows "Open this page from the party's invite".
- [ ] A phone with the previous build is told the party needs a newer version.

## Phase 3: chat

Automated: `ChatTest` (stamping, order, history cap, reactions, who may delete, timestamps, mentions, the picture
store), `PartyTest` (chat through a real host: reactions, typing, deletion, pictures with the media token, history
for a late joiner) and `tools/webtest/chat_test.py` (two browsers against the demo host, pictures included).

On devices
- [ ] Phone ↔ phone ↔ iPhone: messages, replies (hold a message), reactions (hold, or double-tap for ❤️).
- [ ] `@0:42` makes a chip; tapping it seeks everyone (or plays that video from there).
- [ ] 😊 → an emoji floats over everyone's video; Settings → Live reactions off hides them.
- [ ] Picture from the photo picker; a GIF from Gboard's GIF search; on iPhone, a pasted GIF.
- [ ] With the app in the background, a message shows a notification; an @mention makes a sound again.
- [ ] The keyboard never covers the message box; the Chat tab's badge counts unread messages.
