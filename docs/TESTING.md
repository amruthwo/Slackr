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

## Phase 3: private messages

Automated: `DmTest` (sealing, re-addressing and wrong-sender checks, the postbox, and the browser's vectors),
`PartyTest.privateMessages` (through a real host that can't read them, including a message that waits while its
recipient is away) and `tools/webtest/dm_test.py` (two browsers).

On devices
- [ ] People → the green message button on someone's row opens a private conversation; phone ↔ phone ↔ iPhone.
- [ ] Unread private messages show on the person's button, the people strip at the top of Chat, and the Chat tab.
- [ ] "Check" shows the same 12 digits on both screens.
- [ ] In the background, a private message notifies with a sound, titled 🔒 and their name.
- [ ] Someone leaves and rejoins: a message sent while they were away arrives when they're back.

## Phase 4: modes and moderation

Automated: `ModerationTest` (the rules: who may act on whom, suggestions, slow mode, mute expiry),
`PartyTest.moderatedParty` (suggest and approve, a member can't approve, mute drops chat, kick, ban and a refused
rejoin, approve-joiners) and `tools/webtest/mod_test.py` (two browsers against `:core:demoHost`, which takes host
commands from `build/demo-cmds.txt`).

On devices
- [ ] Host → shield → Moderated: members' play, seek and playlist controls go grey; their Library button says
      "Suggest"; a suggestion shows under Up next for moderators with No and Add.
- [ ] People → ⋮ on someone: make a moderator; they can now drive and see the shield.
- [ ] Mute for 60 s: their message box becomes "Muted by … · 0:59 left" and comes back on its own.
- [ ] Slow mode 30 s: a second message within 30 s stays in the box with a countdown; moderators aren't slowed.
- [ ] Hold a message → Pin to the top: it shows above the chat for everyone; ✕ unpins.
- [ ] Remove someone: they're told why; Ban: they can't rejoin with the same identity.
- [ ] Approve new joiners on: a new phone waits ("Waiting for the host to let you in…") until let in.

## Phase 5: bridges

Automated: `BridgeTest` is the mesh simulator: phones on localhost with slow, jittery links and clocks seconds apart.
- `throughTwoBridges`: three hops; checks rosters and hops, mesh time, chat both ways, videos and seeking through
  bridges, private messages, mute and removal, and a bridge leaving.
- `fiftyPeople`: 7 bridges with 6 people each; checks everyone sees everyone, clock error and chat latency.
- `browserBehindABridge`: the page, names, and pictures up and down.
- `hostGoesQuiet`: the host vanishes mid-video; the longest-joined phone takes over, and everyone is back in about 6 s.
  The video carries on from the bridge's cached copy, and chat, mutes and ownership come along.
- `handOver`: the host leaves on purpose; its heir takes over in about half a second.
- `signedModeration`: signed rules, and signed requests from behind a bridge (unsigned ones are ignored); bridges
  refuse banned people.
- `bridgesCacheWhatTheyPassOn`: covers a seek far ahead while the copy fills. The video stays available after
  whoever added it leaves.
`ModSigTest` covers signatures, replays, ownership transfer and the rules carrying over on takeover.
`tools/webtest/sync_test.py <host url> <dir> 20 <bridge url>` puts one browser on the demo host and one on its
bridge, which `:core:demoHost` starts with a clock 2.5 s off.

On devices (needs three: host, bridge, and someone joining through the bridge)
- [ ] Host on its hotspot. Phone B joins, then Invite → Extend the party: its hotspot starts (a LocalOnlyHotspot,
      since the host's is Wi-Fi Direct), and the sheet shows B's own codes.
- [ ] Phone or iPhone C joins B's codes: People on everyone shows C "2 hops away"; chat and playback both ways.
- [ ] C plays a video that the host added, and the host plays one that C added.
- [ ] Sync between the host and C by eye (or stats): within a frame or two.
- [ ] B stops extending: C drops and keeps trying; B extends again: C comes back by itself.
- [ ] Host on venue Wi-Fi instead: B's hotspot is Wi-Fi Direct with the same name every time.
- [ ] People shows C under B; stats show "hops 2", the route through B, and the mesh line.
- [ ] Host → Leave → "Let B host": B shows "this phone is hosting now"; C carries on without a pause.
- [ ] Host's phone switched off mid-video (a fresh party): after about 6 s B hosts and the video keeps playing.
      Phones that were on the host's hotspot ask to join B's.
- [ ] Owner → ⋮ on someone → Make them the owner: they get the shield; the old owner stays a moderator.
- [ ] Force-stop the app on a joiner, reopen it: Home says it rejoins the party when it's nearby, and it does.
- [ ] Play a video twice from behind B: the second time it comes from B's copy (fast, even if whoever added it left).

## Games: Trivial Dispute

Automated
- `TriviaTest`: a whole game (votes, early reveal, points for difficulty and speed, easy to hard, no repeats, the
  winner, awards for everyone and the day's board), late answers, disputes (once each, changing nothing), the final
  round's double points, the board resetting at midnight, true/false order, and the bank.
- `BridgeTest.triviaAcrossTheMesh`: a game started two hops out; the countdown agrees across clocks seconds apart,
  everyone voting starts the round at once, everyone answering reveals at once, and the same scores everywhere.
- `tools/webtest/games_test.py`: a whole game in the browser against the demo host (two browsers and the host),
  with a screenshot of each moment: lobby, vote, question, reveal, dispute stamp, race, final round and awards.
- `Screenshots.gameReveal/gameScores/gameOver`: the Android screens, light and dark, drawn off-device.

On devices
- [ ] Games tab → Quick → Start: everyone's Games tab gets a red dot; the chat says who started it.
- [ ] Vote: counts update live; when everyone has voted the round starts straight away.
- [ ] The countdown matches on a phone and an iPhone side by side.
- [ ] Answer on each: "Locked in"; when everyone has, the answer shows with who picked what.
- [ ] Scores between rounds; at the end the winner is in chat, and Today's board shows on everyone.
- [ ] The video keeps playing smoothly throughout (and stays in sync).
- [ ] Moderated mode: only moderators see Start; a muted person can still answer.
- [ ] Host leaves mid-game with a handover: the game ends, but today's board carries over to the new host.
- [ ] Your character thinks, then looks smug once you've answered; cheers and hops when right (with confetti and a
      buzz), facepalms and wobbles when wrong.
- [ ] The countdown squiggles harder near the end, and the phone ticks for the last five seconds if you haven't answered.
- [ ] "I dispute this": a DISPUTED stamp thumps onto everyone's question, and chat gets a line. Scores don't change.
- [ ] Between rounds the characters race to their scores; the final round says double points.
- [ ] The end: confetti in the winner's colors, the announcer's verdict, and an award for everyone who played.
- [ ] Settings → Accessibility → Remove animations: everything still works, with nothing moving.

## v0.1.1: first-test fixes and the Expressive look

Automated
- `tools/webtest/chat_test.py`, `dm_test.py`, `mod_test.py`, `games_test.py` against the demo host, with People now
  reached from the strip at the top of the chat.
- `Screenshots.toolbar`: the button-group tabs with each one chosen; `Screenshots.tour*`: the tour, light and dark.

On devices
- [ ] iPhone: scan the web code, Share → Add to Home Screen, open the icon: it joins the same party as the same
      person. Leave it for a minute, come back: it reconnects by itself.
- [ ] iPhone browser: ⛶ opens the system player in full screen; pausing there pauses everyone (if you're allowed
      to), and leaving it goes back to the page. A laptop's browser goes full screen with Slackr's own controls.
- [ ] Take over as host on another phone while a video plays: the video shows on the new host straight away
      (no blank picture until the window is resized).
- [ ] Full screen on Android: the chat window swipes away to the right; a short swipe springs back.
- [ ] Tabs: Chat (blue), Up next (red), Library (yellow), Games (green). The chosen one grows, squares off and
      shows its name; pressing one widens it and squeezes the others. Badges: unread chat + private messages on
      Chat, a dot on Games.
- [ ] Chat: the strip of faces at the top opens People (private messages, moderation).
- [ ] Home: the shape behind the logo morphs and turns; the cast waves. Settings: the theme buttons and the ✓/✕ switches.
- [ ] The progress bar ripples while playing and lies flat when paused. The send button pops round once you type.
- [ ] Welcome tour (Settings → Take the tour again): the pictures match the app's light or dark theme.
- [ ] Remove animations: the tabs, shapes and waves all hold still.

## After v0.1.1

Automated
- `tools/webtest/homescreen_test.py`: the address keeps the party in its query as well as its #fragment, the page
  links no web manifest, and a fresh browser opening the address without the fragment joins as the same person.

On devices
- [ ] iPhone: delete the old home-screen icon, scan the web code again, Add to Home Screen, open the icon: it joins.
- [ ] Android: the screen stays on while a video plays or a game is on, and sleeps as usual when paused.
- [ ] iPhone (iOS 16.4 or later) and laptop browsers: the same, through the browser's wake lock.

## v0.1.3: rejoining, sound and asking from a browser

Automated
- `PartyTest.twoCopiesMerge`: two hosts of one party; the smaller moves to the bigger, its member reconnects, and
  only the video the bigger copy hasn't got is added, at the end, credited to whoever added it.
- `tools/webtest/knock_test.py`: a browser at the bare address asks to join; the browser and the host show the same
  two emoji; turned away it says why and can ask again; let in, it opens the party with the key.

On devices
- [ ] Host, then leave with "Let someone host". On Home, tap the room: it says "Looking nearby…" and joins the party
      as a member (the playlist and video are the party's, not a fresh copy).
- [ ] Two phones on the same Wi-Fi both reopen the same room: within a few seconds the one with fewer people moves
      over; its videos appear at the end of Up next; browsers on it reload into the other host.
- [ ] The mute button under the video mutes only this phone; the video keeps going and stays in sync.
- [ ] A phone call while watching: Slackr goes quiet on that phone ("Muted for a call"), and comes back after.
- [ ] Connect to the car (or start music in another app): Slackr goes quiet ("Another app is playing"); tap the
      notice for sound again. Pull out wired headphones: quiet too.
- [ ] Games tab: the video shrinks; drag the grip under the video to resize (remembered separately for games).
- [ ] Invite → iPhone, laptop → Share the link: the link opens the party on a laptop.
- [ ] Type the bare address on a laptop: Ask to join; the host's phone asks "… asks to join from a browser" with the
      same two emoji; Let in opens the party.

## v0.1.4: seven more games

Automated
- `PlayTest`: each game played through on a fake clock (Blamr, Wouldja Rathr, Fibberish, Sketchy, Spyfail, Crimes
  Against Productivity, Bingeo): phases, scoring, what only one person sees, late joiners dealt in, and the decks load.
- `PartyTest.partyGamesOverTheNetwork`: over real sockets, each player gets only their own hand; Sketchy's strokes reach
  everyone and someone joining mid-drawing gets it whole; a guesser can't draw; no trivia while another game is on.
- `tools/webtest/play_test.py`: the list of games and a round of each in the browser, against the host and Mint Okapi
  on the demo host (including drawing on the canvas with the mouse, and the video keeping its size for Bingeo).

On devices
- [ ] Games tab: the list of eight; each start screen; "‹ All games" goes back.
- [ ] Blamr and Wouldja Rathr with three or more people; the spicy decks.
- [ ] Fibberish: typing the real answer is refused with a note; your own fake can't be picked.
- [ ] Sketchy: drawing with a finger is smooth on the artist's phone and on everyone else's; Clear; guesses in the feed.
- [ ] Spyfail: the role card starts face down; the spy can guess the place; a vote; the spy's last chance.
- [ ] Crimes Against Productivity: hands of seven, pick-two cards, judging, office-safe and unfiltered decks.
- [ ] Bingeo during a video: the video keeps its size; marks; five in a row ends it.
- [ ] A game on a phone and a browser together; someone joining mid-game is dealt in.

## v0.1.5: music and podcasts

Automated
- `SequencerTest.everyoneChangesSpeedTogether`: a speed change re-anchors where everyone is (no jump, no pause),
  bad speeds are refused, and the next item starts at 1x. `CompatTest`: which sound files play everywhere, what counts
  as audio, and that the new item fields are optional on the wire.
- `tools/webtest/audio_test.py` (the demo host now has a song with cover art and a podcast without, from
  `tools/make-demo-videos.sh`): the audio view, artist and album, cover art served, lock-screen metadata, controls
  staying up, 1.5x reaching everyone and staying in step, skip ahead, 1x again for the next item, and back to a video.
- Screenshots 26-music and 27-podcast-landscape.

On devices
- [ ] Add a folder of music and single files from the Library; titles and artists come from the tags; cover art in Up next.
- [ ] A song plays in sync on two phones and a browser; the art, names and bars on the stage; controls stay up.
- [ ] Speed: 1.5x from one phone changes everyone; voices aren't chipmunked; still in step after a minute; 1x for the next item.
- [ ] Skip back 15 and ahead 30.
- [ ] Screen off: it keeps playing; the lock screen shows the art and title; play/pause and next there act on the party.
- [ ] A Bluetooth headset's play/pause mutes and unmutes just this phone; next/previous act on the party.
- [ ] The notification's Leave (End party for the host) button still works on Android 13+ and older.
- [ ] An Ogg or Opus file offers "Convert for everyone" and the M4A copy plays on an iPhone.
- [ ] iPhone browser: the song plays after "Tap to listen"; lock-screen info.

## v0.1.5: games and chat without a video

Automated
- `SequencerTest.idleWhenNothingIsOnOrUpNextIsDone`: nothing cued, or the last item played to its end, counts as idle;
  a cued item paused at the start doesn't.
- `tools/webtest/idle_test.py`: after the last item ends, the stage folds away on a phone and a laptop (chat gets the
  full width), the bar offers Start over, the games list gets the whole height, Bingeo notes nothing's playing, and
  Start over plays Up next from the top with the stage back.
- Screenshot 06-party-empty shows the bar.

On devices
- [ ] A new party with nothing queued: the bar, no black box; Add something opens the Library (not shown on Up next or Library).
- [ ] Play a game with nothing queued; then add a video mid-game: the stage comes back (shrunk, as on the Games tab).
- [ ] Let Up next run out: the stage folds away (and full screen ends in landscape); Start over plays from the top.
- [ ] Landscape phone with nothing playing: no automatic full screen; chat and games use the width.
- [ ] Hosting with nothing playing: someone asking to join still gets the prompt.

## v0.1.5: downloads

Automated
- Both builds compile, lint clean, and pass the shrinker (release); the lite APK has no Python, yt-dlp or FFmpeg in it.
- Unit and screenshot tests pass (no download runs on the JVM; WorkManager isn't started there).

On devices (full build)
- [ ] Share a YouTube link to Slackr: the sheet shows the title, channel, length and thumbnail; 720p downloads with a
  notification (with Cancel), lands in Movies/Slackr and the Library, and in Up next when in a party.
- [ ] Sound only: an M4A in Music/Slackr with its title and artist; plays as music in the party.
- [ ] A Reddit share link (reddit.com/r/…/s/…) and a v.redd.it video; an Instagram reel before and after signing in.
- [ ] Library, Download from a link: the clipboard link is filled in; the download shows in the Library and Up next
  with its percentage, and Cancel stops it.
- [ ] A bad link: the sheet says why, with Try again; a sign-in error offers Sign in.
- [ ] Settings, Downloads: the yt-dlp version shows; Update works; sign in and out of a site.
- [ ] Share a video file and several sound files from Files or Photos: copied to Movies/Music/Slackr and added.
- [ ] Not in a party: downloads go to the Library only, and the button says so.

On devices (lite build)
- [ ] No Download from a link button or Downloads settings; sharing a link isn't offered; sharing files works.

## v0.1.5: adding from a browser

Automated
- `BridgeTest.addingForSomeoneElse`: a phone can't add for another phone (behind it or not), nor for someone who
  isn't there; its own adds still work.
- `tools/webtest/adds_test.py` (with the demo host standing in for the phone): an upload lands in Up next as the
  browser's; a link shows download progress and lands as theirs; a failing link says why and can be dismissed;
  moderated mode makes an upload a suggestion under the browser's name; a browser behind the bridge adds through it
  (credited to them, served by the bridge); a forged request to add for someone behind another phone is ignored.

On devices
- [ ] iPhone Safari: Add from this device with a video from Photos (HEVC .mov): it uploads with progress, converts on
  the phone ("Converting … so it plays everywhere"), then plays for everyone.
- [ ] Laptop: upload an MP3; it plays as music, in Music/Slackr on the phone.
- [ ] Laptop: Download a link (YouTube) through a full-build host; progress, then in Up next as yours. The phone shows
  "Downloading for someone in the party".
- [ ] Through a bridge phone: the bridge downloads and serves it; everyone can play it.
- [ ] Host on lite: no Download a link button in the browser; uploads still work.
- [ ] Moderated party: an upload from a member goes to the moderators; approving it plays fine.


## v0.1.7: storage, download requests in chat, optional games, Fibberish rounds, Library sections

Automated
- `DriftTest.holdsStillWhenSeeksKeepComing`: three seeks in 20 s and the player holds still at normal speed for a
  minute (longer each time), so music no longer hitches every couple of seconds.
- `RelayCacheTest.limitAndClear`: lowering the cache limit drops the oldest; clearing empties it.
- `AskTest`: the first phone to accept a browser's download request takes it; declining, cancelling and the asker
  leaving reopen or end it; requests from a saved party come back as over.
- `PlayTest.joiningIsOptional`: Join and No thanks in the join window, too few joiners ends it, everyone answering
  starts it; late joiners are dealt in. `fibberish`: three questions written at once, drafts count when time's up,
  Done needs all three and editing takes it back; `fibberishKnowsTheTruth`: near misses of the real answer are caught.
- `tools/webtest/adds_test.py`: a browser's link becomes a request card in chat on both screens, says who downloaded
  it, waits if nobody can, and only the asker can cancel.
- `tools/webtest/play_test.py`: every game starts with "Who's playing?"; the browser joins from the card over the
  video and from Games; Fibberish's three questions and Done.
- Screenshots: `22j-join` (the join window), `22s-sketchy-short` (Sketchy under the video, no scrolling),
  `16-library` and `16p-playlists` (Library sections).

On devices
- [ ] Music on Android (host and a tablet): no hitch every couple of seconds; the sync number settles.
- [ ] A phone that updates and reopens rejoins its party instead of starting a copy of it.
- [ ] Settings, Storage: change the folders; downloads land there. Lower the cache limit; Clear the cache; Keep them
  in … moves cached videos into the Library.
- [ ] Laptop: Download a link: a card in chat on every screen; a phone taps Accept; progress on the card and in the
  browser; it lands in Up next as the laptop's. A moderator's Decline and the laptop's Cancel work.
- [ ] Start a game: everyone else gets Join / No thanks over the video; Join opens Games. Someone who said No thanks
  joins later from Games. Too few joiners: the game says so and ends.
- [ ] Games under the video in portrait fit without scrolling (Sketchy's drawing shrinks to fit).
- [ ] Landscape (phone and browser): drag the handle beside the video to widen or narrow the panel; it's remembered
  separately for games.
- [ ] Fibberish: three questions, change answers, Done; when everyone's done the clock stops; the guessing runs
  through all three; writing the real answer (or a letter off) is refused.
- [ ] Library: Videos, Music, Podcasts and Playlists at the bottom; a folder named Podcasts lands under Podcasts.
- [ ] Up next, save: name it, Save; it's in Library, Playlists; in another party, + adds it all. Hold to delete.

## v0.1.8: sync, Sketchy, playlists

Automated
- `DriftTest.nudgesAreTimedNotTwitchy`: a nudge holds its speed for as long as closing the gap takes, wobbling
  readings don't flip it, and a quiet second follows before the next.
- `PlayTest.sketchyGuessesAndDecks`: guesses ignore accents, apostrophes and a leading "the"; Hard deals the
  grown-up words; the Blamr spicy deck is there.
- `tools/webtest/play_test.py`: the eraser draws in white, Undo takes the last stroke back.
- `PodcastTest`: Apple's search results (shows without a feed skipped), a feed's show, art, and sound-only episodes
  newest first, durations, file names.
- `MusicShelfTest`: albums in disc and track order, compilations as one album, artists, search.
- `tools/webtest/audio_test.py`: Up next's All, Videos and Music filter, with reordering off while filtered.

On devices
- [ ] Music with every phone on its speaker: the speed changes rarely (logcat `CCodecConfig ... operating-rate`
  should change every few seconds at most, not several times a second). `adb logcat -s SyncStats` shows everyone's
  numbers every 10 s.
- [ ] Settings, Sound offset on a phone that sounds behind: Earlier until it lines up. Same in a browser's profile.
- [ ] Save a playlist, empty Up next, add the playlist: every item arrives (only the first did). Same for a folder.
- [ ] Sketchy on Android: each color stays its color; the canvas doesn't move while drawing; Eraser and Undo work;
  the header shows "Turn 2 of 6". Hard words in the lobby.
- [ ] Blamr, Spicy: the spicy prompts come first.
- [ ] Music: Library, Music shows Albums with cover art after "Reading song info" finishes; Artists, Songs and
  Folders work; an album's Add all queues it in track order.
- [ ] Podcasts: Find podcasts, search, open a show, Subscribe; download an episode (notification with progress); it
  appears under the Podcasts section and, in a party, in Up next.
- [ ] Settings, Online: off hides podcast search and blocks link downloads and update checks with a reason. Mobile
  data off: a download on mobile data waits until Wi-Fi.
- [ ] Share a link in a party, "Just play it in this party": a notification says it's ready, it's in Up next, not
  in the Library; after ending the party, it's gone (Settings, Storage doesn't grow).
- [ ] Up next with videos and music: All, Videos and Music chips on Android and in a browser; the drag handles hide
  while filtered.

## v0.1.9: Pinpointless, Red Flags, the media notification

Automated
- `PlayTest.pinpointless`: a city per round, pins moved until locked in, the reveal early once everyone's locked in
  (or at 20 s, counting unlocked pins), distances and points (100 on the spot, nothing from the far side), awards.
- `PlayTest.redFlags`: four different countries with the right one among them, the answer only at the reveal, points
  for speed, and wrong answers drawn from look-alikes and neighbours. `decksLoad`: 297 cities and 197 flags.
- `tools/webtest/geo_test.py`: both games in the browser against the demo host (a drag spins the globe and isn't a
  pin, a tap is; Lock in; everyone's distance at the reveal; the flag loads; the right answer stands out).
- `Screenshots.pinpointless`, `Screenshots.redFlags`: the Android reveal screens.

On devices
- [ ] Games tab: the list of ten; Pinpointless offers 3, 5 or 9 cities and Red Flags 5, 10 or 15 flags.
- [ ] Pinpointless on the S24: dragging spins the globe smoothly (and doesn't scroll the page), pinch zooms, + and −
      work, a tap drops a pin and a second tap moves it; Lock in; the reveal turns to the city with lines from each pin.
- [x] Pinpointless on the iPhone (web): the same, with one-finger drag and pinch.
- [x] Everything fits without scrolling on a phone in portrait, with the video above.
- [x] Red Flags: the flag shows at once on both; the four answers in two rows; 10 seconds; the reveal shows who picked
      what.
- [ ] Play either one alone (they need only one person).

- [x] Music in a party, then skip to the next track (and the one after): the notification shade and lock screen show
      each new title, artist and cover art, not the first track's.
- [x] Start a party in the debug build while the release app hosts one: a message that another party is running, no
      crash.

## Next

On devices
- [x] In a party, swipe back: out of a Library folder, album or podcast first; then to the tab you were on before
      (Games → Library → Chat, say); from a game's start screen or results, back to the list of games; only with
      nowhere left does it leave the app (the party keeps playing). Full screen: Back still leaves full screen first.
- [x] In a browser (iPhone Safari especially), Back or swipe back does the same: to the games list from a game's
      start screen, then the tab before, from People back to where you were; only then does it leave the page. Opening
      the party again from the same tab still joins (the address keeps the party key).
- [x] The seek bar's position marker is a round dot (bigger while you drag it); seeking still works, and a guest
      without control sees it greyed.
- [x] Bottom sheets (Share, profile, DMs, moderation, the party's sheets) open fully and swipe away as before.
- [x] Chat: long-press a message → Copy text pastes it elsewhere; a very long message still stops at the limit.
- [x] Cancel a download mid-way: it stops (no yt-dlp left running, the notification goes away). (on the release build)

Automated
- [x] `:core:test` (the fifty-phone load test now runs as `:core:loadTest`, in its own CI step that can't fail the
      build), screenshot tests, browser tests: nav_test.py (new), play_test.py, geo_test.py.

## v0.2.1: the earth from space in Pinpointless; Sketchy's lengths

Automated
- `tools/webtest/geo_test.py`: the earth's picture loads and is drawn (WebGL), the panel fits above Lock in, and the
  sharper pictures come when you zoom in.
- `Screenshots.pinpointless`, `Screenshots.pinpointlessClose`: the Android globe, whole and close up, with a pin on
  Gibraltar to show that the picture and the coordinates agree.

On devices
- [x] The earth looks right in Pinpointless on the S24 and in a web browser.
- [ ] Pinpointless on the S24: spinning and pinching are smooth with the picture; zoomed in, the globe fills its panel
      and sharpens a moment after you stop.
- [ ] The same on the iPhone (web), and the picture is there by the time the first city comes up.
- [ ] With a video playing above, a whole 9-city game: the video doesn't stutter and nothing runs out of memory.
- [x] Sketchy: Quick is 1 turn each, Standard 2 and Long 3, in the app and in a browser.
