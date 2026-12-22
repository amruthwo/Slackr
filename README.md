<p align="center"><img src="fastlane/metadata/android/en-US/images/icon.png" width="160" alt="Slackr"></p>

<h1 align="center">Slackr</h1>

<p align="center">Watch videos together, in sync, with the people around you. No internet, no accounts.</p>

<p align="center">
  <a href="https://github.com/amruthwo/Slackr/releases/latest"><img src="https://img.shields.io/github/v/release/amruthwo/Slackr?include_prereleases" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-3ddc84" alt="Android 10+">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="GPL-3.0"></a>
</p>

## What is it?

Slackr is a watch party for people in the same room, office or bus. Everyone adds videos to a shared
playlist, playback stays in sync to within a frame on every screen, and a chat runs beside the video.

It runs peer to peer: Android phones host the Wi-Fi and pass videos along, and iPhones and laptops join from a
browser. There's no server, no cloud and no account; nothing leaves the group.

**Status:** early. Watching together works: host a hotspot or use your Wi-Fi, invite by QR code, build a shared
playlist, watch in sync, chat beside the video and message people privately (end to end), on Android and in
the browser. Parties can be open or moderated, and a joined phone can extend the party with its own hotspot
for people out of the host's range. If the host leaves, another phone takes over and the video keeps playing.
Music and podcasts play in sync too, with cover art, a shared speed and lock-screen controls. Between videos (or
during them) there are ten party games, from trivia to drawing to movie bingo to finding cities on a globe. Downloads come next.

<p align="center">
  <img src="docs/screenshots/home.png" width="24%" alt="Home">
  <img src="docs/screenshots/party.png" width="24%" alt="A watch party: the video, the tabs and the chat">
  <img src="docs/screenshots/game.png" width="24%" alt="Trivial Dispute: the answer revealed">
  <img src="docs/screenshots/tour.png" width="24%" alt="The welcome tour">
</p>
<p align="center">
  <img src="docs/screenshots/landscape.png" width="60%" alt="Full screen, with the chat bubble">
  <img src="docs/screenshots/browser.png" width="19%" alt="An iPhone or laptop joins from the browser">
</p>

## Features

**Profiles (now)**
- A quirky, workplace-safe default name with a matching emoji ("Caffeinated Capybara"), and a dice button to roll another.
- Pick an emoji, a color and an optional photo. Change it any time from your avatar.
- Every phone has its own key pair, kept in the Android Keystore; profiles show a short key fingerprint.
- Light and dark themes, following the system or your choice, in the app and in the browser (from your profile).
- Reduce motion, in Settings or a browser profile, quiets the animations; Picture-in-picture can be switched off.
- Swiping Slackr away from recent apps leaves the party, so nothing keeps playing unseen.

**Watch together (now)**
- **Start a watch party** on a phone: it makes its own Wi-Fi hotspot (no internet needed), or uses the Wi-Fi it's on.
- **Invite by QR code.** Android phones scan one code and join the Wi-Fi and the party in one go. iPhones and
  laptops scan the Wi-Fi code, then a second code that opens the party in the browser.
- **A community playlist.** Anyone adds videos or whole folders from their phone; they stream from that phone,
  nothing is copied. Everyone can play, pause, skip, seek, reorder, loop and shuffle.
- **Tight sync**, from [Road Trip Hero](https://github.com/amruthwo/RoadTripHero): the host keeps time, every
  screen starts on the same frame and stays there with tiny speed nudges. Two browsers on a test machine
  stayed within a few ms of each other.
- **Plays everywhere.** Videos some devices can't play (MKV, HEVC, 4K…) get a one-tap "Convert for everyone"
  to a 720p MP4, made on the phone. Your original isn't touched.
- **Stats for nerds** on the video: clock offset and round trip, sync error with a sparkline, speed,
  learned latencies, buffer, resolution, dropped frames and the route the video takes.
- **Full screen** when you turn the phone sideways: chat becomes a bubble you can drag anywhere (or onto the ✕
  to put it away; swipe its window right to close it), and live reactions tuck behind a handle at the lower left.
  In the browser, the ⛶ button goes full screen (on iPhone, in the system's own player).
- **Jump back:** after a big skip in a long video, a ↶ marker on the progress bar takes everyone back.
- **Your rooms:** a party is saved when it ends (playlist, bookmarks and chat). Reopen it and everyone's phone
  reconnects by itself, with no new QR code. If the party is still going without you (someone took over when you
  left), reopening it joins it instead. Two copies of one party on the same Wi-Fi join up: the bigger one keeps its
  video and playlist, and the other's videos go to the end of Up next. The host can bookmark moments to come back to.
- **Ask to join:** on the same Wi-Fi, someone without the QR code can knock, from the app or by typing the party's
  address into a browser; both screens show two emoji, and the host lets them in.
- **Your sound, your call:** a mute button that only mutes you. Slackr also goes quiet by itself on your phone
  during a call, when another app starts playing (music in the car) or when headphones come out; the party plays on.
- **Games get the room:** on the Games tab the video shrinks; drag the grip under the video to size it yourself.
- **No video needed:** with nothing playing (a games night, or after Up next runs out) the video area folds into a slim
  bar with Play or Start over, and chat and games get the whole screen.
- **Library:** add folders (subfolders stay as folders) or single videos once, then browse or search them in
  every party and tap to add to Up next. A bar at the bottom splits it into Videos, Music, Podcasts (anything in a
  folder named Podcasts or Audiobooks) and Playlists.
- **Saved playlists:** the save button next to Loop and Shuffle in Up next keeps the night's playlist in your Library
  for another party (the files on your phone; the rest are on the phones that added them).
- **Sound offset:** when everyone plays out loud and one phone or browser sounds a little behind (Bluetooth speakers
  add their own delay, which nothing can measure), move it earlier by ear in Settings (in a browser, in your profile).
- **Music library:** browse your music by album (a grid of cover art), artist or song, or by folder, and search by
  title, artist or album. Song info and art are read from the files once, in the background.
- **Podcasts:** find shows (search by Apple Podcasts), subscribe, and download episodes straight from each show's own
  feed into the Library and Up next. Episodes land in Podcasts/Slackr on the phone.
- **Just play a link:** in a party, share a link and choose "Just play it in this party": it's added to Up next
  without going in your Library, and deleted when the party ends.
- **Up next filter:** with videos and music in the list, show all, only videos or only music (just on your screen).
- **Online settings:** parties never need the internet. Settings, Online turns off everything that does (podcasts,
  link downloads, update checks), and downloads stay on Wi-Fi unless you allow mobile data.
- **Resize the video:** drag the handle between the video and the panel, on Android and in browsers, in portrait and
  landscape. Double-click it in a browser to go back to the usual size.
- **Storage settings:** where downloads go (folders under Movies, Music, Podcasts or Download), how big the cache of
  other people's videos may grow, clearing it, and keeping what's in it as files in your Library.
- **A welcome tour**, which you can replay from Settings.
- **Material 3 Expressive look:** button-group tabs in the four brand colors (Chat, Up next, Library, Games) that
  grow and change shape when chosen, a shape-morphing hero on Home, a wavy progress bar while playing, bouncy
  buttons and the cast of Slacklings. The browser client matches.

**Chat**: group chat beside the video with pictures and GIFs, replies, reactions, live reactions floating over
the video, and `@1:23` timestamps that jump everyone to that moment. Private messages are end-to-end encrypted: the
host passes them on but can't read them, and a safety code on both screens shows nobody's in between.

**Mesh**: phones that join one hotspot and host another, so the group can reach further than one Wi-Fi.

**Trivial Dispute**: trivia night, where everyone answers on their own screen on one countdown. Vote on a
category each round (three on offer, or a bit of everything); questions go from easy to hard, harder ones are worth
more, quick answers earn a bonus and the final round counts double. A game-show announcer with opinions, a cast of
characters who cheer and facepalm along with you, streaks, a race between rounds, awards for everyone (including
"Confidently wrong"), and an "I dispute this" button that changes nothing. A daily board for the party resets at
midnight.
About 5,000 questions from the Open Trivia Database, on the phone, so it works offline. The video keeps playing,
and nobody has to play.

**More games**, with the same cast, announcer, countdown and awards. Everyone plays on their own phone or browser.
Joining is optional: when someone starts a game, a card over the video asks Join or No thanks, and anyone watching
can join later from Games. The games fit under the video without scrolling where they can:
- **Blamr**: "Who's most likely to…?" Everyone votes for someone in the room; side with the room to score.
- **Wouldja Rathr**: two choices, no fence-sitting. Points for picking the side the room picks, and an award for the
  two people who agreed most.
- **Fibberish**: each round, write fake answers to three real trivia questions (change them until you tap Done; once
  everyone's done the clock stops), then find the truth among everyone's fakes, one question after another. Points
  for the truth, and for everyone your fake fools. A fake that's really the answer, or one letter off it, is caught.
  The game's length is the number of rounds.
- **Sketchy**: take turns drawing a word while everyone else guesses; letters show as time runs out, and quicker
  guesses score more. Colors, three sizes, an eraser, Undo and Clear. Easy words (fine for kids) or hard ones
  (jet lag, imposter syndrome, the elephant in the room).
- **Spyfail** (3+ people): everyone is told the place except the spy. Ask each other questions, call a vote, and
  catch the spy before they work out where you are.
- **Crimes Against Productivity** (3+ people): fill in the blank with the funniest card in your hand; a judge picks
  the best. An office-safe deck, or an unfiltered one for adults.
- **Bingeo**: movie bingo while you watch, on a card of things that happen in films (and in the room). Five in a row
  wins. The video keeps its full size.
- **Pinpointless**: a city and its country; find it on the earth as it looks from space, with no borders and no labels. Spin it, zoom in, drop a
  pin and lock it in within 20 seconds. The closer, the more points (100 within 25 km, about half at 1,000 km), and the
  reveal draws a line from everyone's pin to the real place. 3, 5 or 9 cities.
- **Red Flags**: a flag and four countries, 10 seconds to pick. The wrong answers are flags that look like it (Chad and
  Romania, Indonesia and Monaco) or come from the same part of the world. Quick answers score more. 5, 10 or 15 flags.

Blamr and Wouldja Rathr have a spicy deck for adults as well as a clean one.

**Moderation**: open mode where everyone drives, or moderated mode where people suggest videos and
moderators run the playlist. Moderators can mute (60 s, 5 min or until lifted), remove and ban people, pin a
message and turn on slow mode; the host can also make new joiners wait to be let in.

**Music and podcasts**: add MP3, M4A, FLAC or WAV files (or a folder of them) from the Library, alongside videos.
The stage shows the cover art, title and artist, with skip back 15 s and ahead 30 s, and a speed everyone shares
(0.75× to 2×, back to 1× for the next item). The lock screen, notification shade, watch and car display show what's
playing, and their buttons work for the party, with Mute just me and Leave next to play and pause; a headset's play/pause button mutes just you, so taking out an earbud
never pauses the room. Files that won't play everywhere (Ogg, Opus, WMA) can be converted to M4A. In the browser the
same view, with lock-screen info where the browser supports it.

**Downloads**: share a link to Slackr from YouTube, Reddit, Instagram, X, Vimeo or any of the thousands of sites
[yt-dlp](https://github.com/yt-dlp/yt-dlp) knows (or paste one in the Library). A sheet shows what it is; pick 720p
(plays well everywhere), 360p or 480p to save space, 1080p, or sound only, and it downloads in the background with a notification. It's
saved to Movies/Slackr (sound to Music/Slackr), added to your Library, and to Up next when you're in a party.
Sharing a video or sound file to Slackr from another app does the same, without the download. Sites that need you to
be signed in (Reddit, Instagram, X) can be signed in to from Settings, Downloads; the sign-in stays on the phone.
yt-dlp updates from Settings when sites change. Link downloads are in the full APKs only; lite can still take shared
files. Only download what you have the right to.

**Adding from a browser**: iPhones and laptops can add too, from Up next: "Add from this device" uploads a video or
sound file, and "Download a link" asks the party in chat: a card with the title, length and picture, where any phone
with the full app can tap Accept to download it (moderators can Decline, and the asker can Cancel). Progress shows
on the card and in the browser. That phone keeps the file in Movies/Slackr or Music/Slackr and serves it; it's listed as added by the person in the
browser, and moderated mode, mutes and suggestions apply to them as to anyone. Files that wouldn't play everywhere are
converted first.

**Downloads** (full build): share a link from YouTube, Reddit and others and it's added to the playlist.

**Privacy**: no analytics, no crash reporting, no cloud backups. Every link between phones and browsers is
encrypted with the party's key, which only the invite carries; see [docs/SECURITY.md](docs/SECURITY.md).

## Install

| APK | For | Includes |
|---|---|---|
| `Slackr-x.y.z-arm64.apk` | Nearly every modern phone | Everything |
| `Slackr-x.y.z-armv7.apk` | Older 32-bit phones | Everything |
| `Slackr-x.y.z-x86_64.apk` | Emulators, Chromebooks | Everything |
| `Slackr-x.y.z-lite.apk` | Any phone | Everything except link downloads; installs alongside the full app |

Download from [Releases](https://github.com/amruthwo/Slackr/releases). Slackr updates itself from GitHub, or
from a nearby phone with no internet.

**Automatic updates:** add Slackr to [Obtainium](https://github.com/ImranR98/Obtainium):

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/amruthwo/Slackr"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="54"></a>

**iPhone, iPad and laptops:** nothing to install. Join the Wi-Fi, scan the second QR code (or open the link the host
shares, or type the address and ask to join), and the party opens in the browser. On iPhone, Add to Home Screen makes it feel like an app: the icon remembers the party and who
you are, and reconnects when you come back to it.

## Build

```sh
./gradlew :core:test :app:assembleDebug
```

- `core`: plain Kotlin (protocol, identity, names, sync), unit-tested on the JVM.
  A slower load test (fifty simulated phones over seven bridges) runs on its own: `./gradlew :core:loadTest`.
- `app`: the Android app. Flavors: `full` (per-CPU APKs, link downloads) and `lite` (one APK, F-Droid friendly).
- Release signing reads `keystore.properties` or `SLACKR_KEYSTORE_*` environment variables; without them,
  release builds use the shared debug key.
- Try the web client without a phone: `tools/make-demo-videos.sh`, then `./gradlew :app:generateWebBrand
  :core:demoHost` runs a host with demo videos on this computer; open the printed link. `tools/webtest/sync_test.py
  <link> <folder>` joins with two headless Chromiums and measures how far apart they play.
- Renaming the app is one file: see [docs/REBRANDING.md](docs/REBRANDING.md). Icons come from `Slackr.svg`
  via `tools/make-icons.sh`.

Slackr is for people's own devices and videos; respect the terms of the sites you download from.

## License

GPL-3.0-or-later. See [LICENSE](LICENSE).

The trivia questions come from the [Open Trivia Database](https://opentdb.com) and are shared under
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/); see
[core/src/main/resources/trivia/LICENSE.txt](core/src/main/resources/trivia/LICENSE.txt). The cards in Crimes Against
Productivity are from [Cards Against Humanity](https://cardsagainsthumanity.com), shared under
[CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/) (Slackr is free and is never sold); see
[core/src/main/resources/play/LICENSE-cards.txt](core/src/main/resources/play/LICENSE-cards.txt). Slackr isn't
connected with Cards Against Humanity LLC. The games' display font is
[Lilita One](https://fonts.google.com/specimen/Lilita+One) by Juan Montoreano, under the SIL Open Font License
([app/src/main/assets/web/fonts/LilitaOne-OFL.txt](app/src/main/assets/web/fonts/LilitaOne-OFL.txt)). Pinpointless's
globe is [Blue Marble: Next Generation](https://visibleearth.nasa.gov/images/73751) by NASA Earth Observatory,
with the sea lightened; the plain globe that stands in while it loads is from
[Natural Earth](https://www.naturalearthdata.com) (public domain). Red Flags' flags are from
[flag-icons](https://github.com/lipis/flag-icons) by Panayiotis Lipiridis, under the MIT License
([app/src/main/assets/web/flags/LICENSE.txt](app/src/main/assets/web/flags/LICENSE.txt)). All three are rebuilt with
`tools/geo/build_geo.py`.
