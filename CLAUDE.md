# Slackr: working notes for Claude

Slackr ("Slackr" is a working codename) is a peer-to-peer Android app plus browser client for watching videos
together in sync, with a community playlist and side-by-side chat, over a hotspot, an existing network or
a multi-hop mesh. Read **SPEC.md** first: it is the design and protocol, and its phases are the plan. When a phase is
done, write the README as described in SPEC.md §17 (and keep it current after that).

## Sister projects on this machine (read them, borrow freely; all are GPL-3.0-or-later, same author)

- **Road Trip Hero (RTH)**, `~/Projects/RTH` (github.com/amruthwo/RoadTripHero). Slackr's sync, web player,
  Wi-Fi Direct hotspot, QR join, updater and stats overlay come from here. Start with `docs/DESIGN.md`
  ("How sync works"), then:
  - `core/.../ClockSync.kt`, `DriftController.kt`, `Protocol.kt` (PlaybackState with epochs), `Folders.kt`
  - `app/.../player/SyncedPlayer.kt` (scheduled start, learned start/seek latency, speed nudging)
  - `app/.../hq/Servers.kt` (JSON-lines TCP + HTTP Range media + WebSocket), `hq/CarWifi.kt` (Wi-Fi Direct
    group with a fixed name and three-word passphrase), `hq/TripPrep.kt` (Media3 Transformer conversion)
  - `app/src/main/assets/web/` (browser player: clock sync and drift in JS, iOS home-screen web app bits)
  - `ui/FitText.kt`, `ui/Tiles.kt`, `ui/Tour.kt` (patterns the user liked)
- **AMBR**, github.com/amruthwo/AMBR (clone it into `~/Projects/AMBR` if it isn't there). Slackr's
  "share a link to download it" comes from `app/src/main/java/com/ambr/reloaded/share/` (ShareActivity,
  LinkResolver, SiteLogin, DirectImport) and the `full`/`fdroid` flavors' `Downloader.kt`
  (youtubedl-android: yt-dlp + FFmpeg, WorkManager, cookies from in-app sign-ins, yt-dlp self-update).
  Also its Material 3 Expressive look (squiggly progress, shape-morphing buttons) and Mind Meld (phone-to-phone
  transfer by QR).

Port code by reading and adapting it; don't add a dependency on the other repos.

## Repository

- GitHub: https://github.com/amruthwo/Slackr (public; currently just `LICENSE`, GPL-3.0, on `main`).
- This folder isn't a git repo yet. To start: `git init -b main`, `git remote add origin
  https://github.com/amruthwo/Slackr.git`, `git pull origin main`, then build on top. Ask before the first push.
- **Identity:** commit as `amruthwo <8827238+amruthwo@users.noreply.github.com>` (set it with `git config
  user.name/user.email` in this repo). Never use or write down the owner's personal email: not in commits,
  files, the README, app metadata or anything sent to a service.

## How the user likes to work

- Commit, push and tag **only when asked**. Never put the user's email anywhere; commits use the GitHub
  noreply address already configured in git. Never commit private device lists or personal notes.
- Releases (when asked): bump `versionName`/`versionCode` in `gradle.properties`, commit "Release X", tag `vX`,
  push main + tag, let CI build the APK, then add friendly emoji-headed notes with `gh release edit`.
- Give a recommendation rather than a survey of options. When the user says "do them all", work through the
  whole list in one go.
- UI should be consistent (same button and tile sizes, labels that shrink to fit rather than clip) and tidy.
- Devices: the user's phone and tablets may be on wireless adb. Screenshots and `adb install` only when the
  user asks; never tap or type on a device the user is using. 192.168.1.29:5555 is a Waydroid instance: never
  touch it. Screenshots for docs use demo content only, with the status bar cropped and IPs blurred.
- Say plainly what was and wasn't tested on a real device.

## Building on this machine (aarch64 Asahi Fedora, 16K pages)

- Google's aapt2 is x86-only: build with
  `./gradlew :core:test :app:assembleDebug -Pandroid.aapt2FromMavenOverride=$HOME/Android/aapt2-qemu/aapt2`
  (a wrapper running aapt2 under qemu-x86_64-static). Keep that flag out of the repo so CI works.
- `sdkmanager` doesn't run here; SDK platforms in `~/Android/Sdk/platforms` were installed by hand
  (android-36, 37, 37.2). JDK 25 from dnf; Gradle 9.9.3, AGP 9.5.3, Kotlin 2.5.0 work.
- Don't download toolchains into the home folder; ask the user to install system packages.
- JS syntax can be checked with `gjs`; the web client can be screenshot-tested in headless Chromium against a
  fake peer (see how RTH did it: a mock WebSocket injected into the page, `chromium-browser --headless=new
  --screenshot`).

## Assets

- `Slackr.svg`: the app icon (four people in a pinwheel in #36c5f0, #2eb67d, #e01e5a, #ecb22e on white).
  Make the adaptive icon (foreground + background), monochrome themed icon, favicon, apple-touch-icon and
  web manifest icons from it.
