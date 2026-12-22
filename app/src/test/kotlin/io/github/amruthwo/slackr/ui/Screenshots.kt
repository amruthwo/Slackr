// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.app.Application
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.amruthwo.slackr.Prefs
import io.github.amruthwo.slackr.ThemeMode
import io.github.amruthwo.slackr.core.Cmd
import io.github.amruthwo.slackr.core.Contributor
import io.github.amruthwo.slackr.core.Invite
import io.github.amruthwo.slackr.core.Item
import io.github.amruthwo.slackr.core.Member
import io.github.amruthwo.slackr.core.MeshInfo
import io.github.amruthwo.slackr.core.NodeStats
import io.github.amruthwo.slackr.core.PlaybackState
import io.github.amruthwo.slackr.core.PlaylistState
import io.github.amruthwo.slackr.core.Profile
import io.github.amruthwo.slackr.core.ProfileColor
import io.github.amruthwo.slackr.core.WifiCredentials
import io.github.amruthwo.slackr.core.party.ClockInfo
import io.github.amruthwo.slackr.core.party.LinkStatus
import io.github.amruthwo.slackr.core.party.Party
import io.github.amruthwo.slackr.party.Hotspot
import io.github.amruthwo.slackr.player.SyncedPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Just enough app for screenshots: no keystore identity, no party service. */
class ScreenshotApp : Application() {
    override fun onCreate() { super.onCreate(); Prefs.init(this) }
}

/**
 * Draws the app's screens with demo content into build/screenshots, light and dark, phone and
 * tablet. For reviewing the UI without a device; nothing is compared.
 *   ./gradlew :app:testFullDebugUnitTest --tests '*Screenshots*'
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreenshotApp::class, qualifiers = "w411dp-h891dp-xxhdpi")
class Screenshots {
    private val out = File(System.getProperty("slackr.screenshots") ?: "build/screenshots")

    private fun shot(name: String, content: @Composable () -> Unit) {
        for (dark in listOf(false, true)) {
            File(out, "$name-${if (dark) "dark" else "light"}.png").also { it.parentFile.mkdirs() }.let { f ->
                captureRoboImage(f) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalReducedMotion provides true) { SlackrTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT) { Surface(Modifier.fillMaxSize()) { content() } } }
                }
            }
        }
    }

    // ------------------------------------------------------------------ demo content

    private val me = Profile("me", "Caffeinated Capybara", "☕", ProfileColor.GREEN)
    private val people = listOf(
        Member(Profile("host", "Spicy Walrus", "🐳", ProfileColor.BLUE), isHost = true, hops = 0),
        Member(me, stats = NodeStats(syncErrorMs = 3.2, clockRttMs = 4.1)),
        Member(Profile("w1", "Timezone Goldfish", "🌍", ProfileColor.YELLOW, isWeb = true), stats = NodeStats(syncErrorMs = -6.0)),
        Member(Profile("a2", "Synergy Octopus", "🐙", ProfileColor.RED), stats = NodeStats(syncErrorMs = 41.0)),
        Member(Profile("a3", "Offsite Penguin", "🐧", ProfileColor.SLATE), stats = NodeStats(buffering = true)),
        Member(Profile("w2", "Mint Okapi", "🍵", ProfileColor.SAND, isWeb = true), stats = NodeStats(watching = false)),
    )

    private fun item(n: Int, title: String, ms: Long, by: Profile) = Item(
        "i$n", "h$n", title, ms, ms * 312, 1280, 720, "video/avc", "audio/mp4a-latm", "video/mp4", Contributor(by.nodeId, by.name), sources = listOf(by.nodeId),
    )

    private val items = listOf(
        item(1, "Demo Day", 90_000, people[0].profile),
        item(2, "Quarterly Vibes", 3_725_000, me),
        item(3, "Synergy Llama Live: the all-hands that went too far", 45_000, people[3].profile),
        item(4, "Offsite Bloopers", 30_000, people[0].profile),
    )

    // Music and podcasts: a song with cover art and a podcast episode without.
    private val song = Item("i5", "h5", "Synergy Shuffle", 150_000, 2_400_000, 0, 0, "", "audio/mp4a-latm", "audio/mp4",
        Contributor(me.nodeId, me.name), sources = listOf(me.nodeId), artist = "The Stand-Ups", album = "Out of Office")
    private val episode = Item("i6", "h6", "Ep. 12: Reply All Considered Harmful", 1_200_000, 7_200_000, 0, 0, "", "audio/mpeg", "audio/mpeg",
        Contributor("a2", "Synergy Octopus"), sources = listOf("a2"), artist = "Circle Back", album = "Circle Back")

    private fun audioParty(podcast: Boolean) = FakeParty(
        isHost = false, me = me,
        playlist = PlaylistState(1, 7, items + song + episode, if (podcast) 5 else 4),
        state = (if (podcast) episode else song).let {
            PlaybackState(1, 3, it.itemId, it.contentHash, it.durationMs, playing = true, anchorMeshNs = 1_000_000_000L,
                anchorPositionMs = if (podcast) 512_000 else 48_000, rate = if (podcast) 1.5 else 1.0)
        },
        roster = people, chat = demoChat,
    )

    @Test fun music() { loadThumbs(); shot("26-music") { PartyScreen(audioParty(podcast = false), onLeft = {}) } }

    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun podcastLandscape() { loadThumbs(); shot("27-podcast-landscape") { PartyScreen(audioParty(podcast = true), onLeft = {}) } }

    private fun loadThumbs() {
        javaClass.getResourceAsStream("/demo/synergy-shuffle.jpg")?.use { thumbCache.put("h5", BitmapFactory.decodeStream(it)) }
        val names = listOf("demo-day", "quarterly-vibes", "synergy-llama-live", "offsite-bloopers")
        names.forEachIndexed { i, n ->
            javaClass.getResourceAsStream("/demo/$n.jpg")?.use { thumbCache.put("h${i + 1}", BitmapFactory.decodeStream(it)) }
        }
    }

    private class FakeParty(
        override val isHost: Boolean,
        me: Profile,
        playlist: PlaylistState,
        state: PlaybackState,
        roster: List<Member>,
        status: LinkStatus = LinkStatus.CONNECTED,
        chat: List<io.github.amruthwo.slackr.core.ChatMsg> = emptyList(),
    ) : Party {
        override val chat = MutableStateFlow(chat)
        override val typing = MutableStateFlow(mapOf("a2" to System.currentTimeMillis()))
        override val bursts = kotlinx.coroutines.flow.MutableSharedFlow<io.github.amruthwo.slackr.core.Burst>()
        override fun postChat(msg: io.github.amruthwo.slackr.core.ChatMsg) {}
        override fun react(msgId: String, emoji: String) {}
        override fun deleteChat(msgId: String) {}
        override fun postAsk(msgId: String, ask: io.github.amruthwo.slackr.core.LinkAsk) {}
        override fun answerAsk(answer: io.github.amruthwo.slackr.core.AskAnswer) {}
        override fun typing() {}
        override fun burst(emoji: String) {}
        override val mod = MutableStateFlow(io.github.amruthwo.slackr.core.ModState(owner = "host"))
        override fun moderate(cmd: io.github.amruthwo.slackr.core.ModCmd) {}
        override val game = MutableStateFlow(io.github.amruthwo.slackr.core.GameState())
        override fun gameCmd(cmd: io.github.amruthwo.slackr.core.GameCmd) {}
        override val play = MutableStateFlow(io.github.amruthwo.slackr.core.PlayState())
        override val secret = MutableStateFlow<io.github.amruthwo.slackr.core.PlaySecret?>(null)
        override val ink = MutableStateFlow(io.github.amruthwo.slackr.core.InkBoard())
        override fun playCmd(cmd: io.github.amruthwo.slackr.core.PlayCmd) {}
        override fun draw(ink: io.github.amruthwo.slackr.core.Ink) {}
        override val dms = MutableStateFlow(emptyList<io.github.amruthwo.slackr.core.DmMsg>())
        override fun sendDm(to: String, text: String, replyTo: String?) = false
        override fun dmSafetyCode(nodeId: String): String? = null
        override fun imageUrl(hash: String) = ""
        override fun uploadImage(bytes: ByteArray): io.github.amruthwo.slackr.core.ChatImage? = null
        override val me = MutableStateFlow(me)
        override val mesh = MutableStateFlow<MeshInfo?>(MeshInfo("m", "Friday Films"))
        override val playlist = MutableStateFlow(playlist)
        override val state = MutableStateFlow(state)
        override val roster = MutableStateFlow(roster)
        override val status = MutableStateFlow(status)
        override val problem = MutableStateFlow<String?>(null)
        override val httpPort = 0
        override fun meshNow(): Long? = 1_000_000_000L
        override fun clockInfo() = ClockInfo(true, 9_406_323_000_000L, 4_100_000L, 40)
        override fun mediaUrl(contentHash: String): String? = null
        override val hostAddress = "192.168.49.1"
        override fun command(cmd: Cmd) {}
        override fun ready(itemId: String) {}
        override fun reportStats(stats: NodeStats) {}
        override fun updateProfile(profile: Profile) {}
        override fun stop() {}
    }

    private fun demoParty(empty: Boolean = false, waiting: Boolean = false, playing: Boolean = false) = FakeParty(
        isHost = false, me = me,
        playlist = if (empty) PlaylistState() else PlaylistState(1, 7, items, 0, unavailable = listOf("i4")),
        state = if (empty) PlaybackState() else PlaybackState(1, 3, "i1", "h1", 90_000, playing = playing || waiting,
            anchorMeshNs = 1_000_000_000L, anchorPositionMs = 31_000, waiting = waiting),
        roster = if (empty) people.take(2) else people,
        chat = if (empty) emptyList() else demoChat,
    )

    private val demoChat = run {
        val t = 1_765_000_000_000L
        fun m(id: String, who: Int, text: String, min: Int, seq: Long, reply: String? = null,
              ref: io.github.amruthwo.slackr.core.VideoRef? = null, reactions: Map<String, List<String>> = emptyMap()) =
            io.github.amruthwo.slackr.core.ChatMsg(id, text, people[who].profile.nodeId, people[who].profile.name, t + min * 60_000L, seq,
                replyTo = reply, videoRef = ref, reactions = reactions)
        listOf(
            m("c1", 0, "Welcome to *Friday Films*! Add anything you like to Up next.", 0, 1),
            m("c2", 2, "Is this the one with the llama keynote?", 1, 2, reactions = mapOf("😂" to listOf("a2", "host"))),
            m("c3", 3, "@Timezone it is. Watch @0:42", 1, 3, reply = "c2",
                ref = io.github.amruthwo.slackr.core.VideoRef("i1", 42_000, "Demo Day")),
            m("c4", 1, "_Incredible_ slide transitions", 2, 4, reactions = mapOf("🔥" to listOf("w1", "a2", "host"), "👍" to listOf("a3"))),
            m("c5", 1, "Next up is mine, the bloopers", 2, 5),
            m("c6", 4, "@Caffeinated loading here, give me a sec", 3, 6),
        )
    }

    // ------------------------------------------------------------------ screens

    // Trivial Dispute: a question being revealed, the race between rounds, and the awards at the end.
    private fun gameParty(g: io.github.amruthwo.slackr.core.GameState) = demoParty().also { it.game.value = g }
    private val gameNames = people.associate { it.profile.nodeId to it.profile.name }
    private val q = io.github.amruthwo.slackr.core.ShownQuestion("q1", "Film", 1,
        "In The Lord of the Rings: The Two Towers, where are the orcs taking the hobbits?", listOf("Mordor", "Moria", "Rivendell", "Isengard"))

    @Test fun gameReveal() = shot("16-game-reveal") {
        GamesTab(gameParty(io.github.amruthwo.slackr.core.GameState(version = 5, gameId = "g", phase = io.github.amruthwo.slackr.core.GamePhase.REVEAL,
            startedBy = "host", round = 2, rounds = 3, number = 3, perRound = 5, category = "Film", question = q, correct = 3, final = false,
            deadlineMeshNs = Long.MAX_VALUE / 2, phaseMs = 5_000, picks = mapOf("me" to 3, "host" to 0, "a2" to 3, "w1" to 1),
            gained = mapOf("me" to 290, "a2" to 220), streaks = mapOf("me" to 3, "a2" to 1), disputes = emptyList(),
            scores = mapOf("me" to 1240, "host" to 830, "a2" to 990, "w1" to 300), names = gameNames,
            quip = "Caffeinated Capybara is on fire: 3 in a row.")))
    }

    @Test fun gameScores() = shot("17-game-scores") {
        GamesTab(gameParty(io.github.amruthwo.slackr.core.GameState(version = 6, gameId = "g", phase = io.github.amruthwo.slackr.core.GamePhase.SCORES,
            startedBy = "host", round = 2, rounds = 3, perRound = 5, deadlineMeshNs = Long.MAX_VALUE / 2, phaseMs = 7_000,
            scores = mapOf("me" to 1240, "host" to 830, "a2" to 990, "w1" to 300), names = gameNames,
            quip = "Caffeinated Capybara leads. Timezone Goldfish has fallen to last place. Thoughts and prayers.")))
    }

    @Test fun gameOver() = shot("18-game-over") {

        fun aw(id: String, kind: io.github.amruthwo.slackr.core.AwardKind, t: String, l: String) = io.github.amruthwo.slackr.core.Award(id, kind, t, l)
        GamesTab(gameParty(io.github.amruthwo.slackr.core.GameState(version = 9, gameId = "g", phase = io.github.amruthwo.slackr.core.GamePhase.OVER,
            startedBy = "host", round = 3, rounds = 3, scores = mapOf("me" to 2140, "host" to 1630, "a2" to 1990, "w1" to 300), names = gameNames,
            winners = listOf("me"), quip = "Caffeinated Capybara wins with 2140! Please be humble about it. (They won't.)",
            awards = listOf(aw("me", io.github.amruthwo.slackr.core.AwardKind.CHAMPION, "Champion", "2140 points. Insufferable, probably."),
                aw("a2", io.github.amruthwo.slackr.core.AwardKind.ON_FIRE, "On fire", "5 right in a row."), aw("host", io.github.amruthwo.slackr.core.AwardKind.LITIGATOR, "Litigator", "Disputed 4. Won none."),
                aw("w1", io.github.amruthwo.slackr.core.AwardKind.CONFIDENTLY_WRONG, "Confidently wrong", "Wrong in 0.8 s, with conviction.")),
            daily = io.github.amruthwo.slackr.core.Daily("2026-12-09", mapOf("me" to 2140, "a2" to 1990, "host" to 1630, "w1" to 300), mapOf("me" to 1), gameNames))))
    }

    // The other party games.
    private fun playParty(p: io.github.amruthwo.slackr.core.PlayState, s: io.github.amruthwo.slackr.core.PlaySecret? = null,
                          ink: io.github.amruthwo.slackr.core.InkBoard = io.github.amruthwo.slackr.core.InkBoard()) =
        demoParty().also { it.play.value = p; it.secret.value = s; it.ink.value = ink }
    private fun ps(kind: String, phase: String, round: Int = 2, rounds: Int = 10, ms: Long = 20_000) = io.github.amruthwo.slackr.core.PlayState(
        version = 4, gameId = "p", kind = kind, phase = phase, startedBy = "host", round = round, rounds = rounds,
        deadlineMeshNs = 1_000_000_000L + ms * 600_000, phaseMs = ms, names = gameNames, players = gameNames.keys.toList())

    @Test fun gamesList() = shot("20-games") { GamesTab(demoParty()) }

    @Test fun cardsJudge() = shot("21-cards") {
        GamesTab(playParty(ps(io.github.amruthwo.slackr.core.PlayKind.CARDS, io.github.amruthwo.slackr.core.PlayPhase.REVEAL, ms = 8_000).copy(
            lead = "host", prompt = "What's my secret power?", need = 1, answer = 1,
            options = listOf("Crying into the pancake batter.", "A sweater vest.", "Doing a cartwheel."),
            authors = listOf(listOf("a2"), listOf("me"), listOf("w1")), gained = mapOf("me" to 1), scores = mapOf("me" to 3, "a2" to 2, "w1" to 1, "host" to 2),
            quip = "A point for Caffeinated Capybara. The judge has spoken.")))
    }

    @Test fun sketchy() = shot("22-sketchy") {
        val wave = (0..40).flatMap { i -> listOf(150 + i * 18, (500 + 220 * kotlin.math.sin(i / 5.0)).toInt()) }
        val board = io.github.amruthwo.slackr.core.InkBoard("p", 3, listOf(
            io.github.amruthwo.slackr.core.Ink("p", 3, 1, 2, 6, wave, full = true),
            io.github.amruthwo.slackr.core.Ink("p", 3, 2, 4, 14, listOf(820, 200, 850, 230, 870, 270), full = true)))
        GamesTab(playParty(ps(io.github.amruthwo.slackr.core.PlayKind.SKETCHY, io.github.amruthwo.slackr.core.PlayPhase.DRAW, round = 3, rounds = 1, ms = 80_000).copy(
            lead = "a2", hint = "_ _ _ _ _", acted = listOf("w1"),
            feed = listOf(io.github.amruthwo.slackr.core.FeedLine("host", "snake?", "guess"), io.github.amruthwo.slackr.core.FeedLine("a3", "is close", "close"),
                io.github.amruthwo.slackr.core.FeedLine("w1", "got it!", "right"))), ink = board))
    }

    /** Under the video on a phone: a short panel, and the game still fits without scrolling. */
    @Test fun sketchyShort() = shot("22s-sketchy-short") {
        val wave = (0..40).flatMap { i -> listOf(150 + i * 18, (500 + 220 * kotlin.math.sin(i / 5.0)).toInt()) }
        val board = io.github.amruthwo.slackr.core.InkBoard("p", 3, listOf(io.github.amruthwo.slackr.core.Ink("p", 3, 1, 2, 6, wave, full = true)))
        androidx.compose.foundation.layout.Column {
            // Where the video would be.
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(240.dp).background(androidx.compose.ui.graphics.Color.Black))
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(470.dp)) {
                GamesTab(playParty(ps(io.github.amruthwo.slackr.core.PlayKind.SKETCHY, io.github.amruthwo.slackr.core.PlayPhase.DRAW, round = 3, rounds = 1, ms = 80_000).copy(
                    lead = "a2", hint = "_ _ _ _ _", acted = listOf("w1")), ink = board))
            }
        }
    }

    /** Someone started a game: who's in so far, and Join or No thanks. */
    @Test fun joinWindow() = shot("22j-join") {
        GamesTab(playParty(ps(io.github.amruthwo.slackr.core.PlayKind.FIB, io.github.amruthwo.slackr.core.PlayPhase.JOIN, ms = 15_000).copy(
            players = listOf("host", "a2"))))
    }

    @Test fun rathr() = shot("23-rathr") {
        GamesTab(playParty(ps(io.github.amruthwo.slackr.core.PlayKind.RATHR, io.github.amruthwo.slackr.core.PlayPhase.REVEAL, ms = 6_000).copy(
            prompt = "Would you rather…", options = listOf("Have a rewind button for your life", "Have a pause button for your life"),
            picks = mapOf("me" to 0, "host" to 0, "a2" to 1, "w1" to 0), counts = mapOf("0" to 3, "1" to 1), gained = mapOf("me" to 100, "host" to 100, "w1" to 100),
            quip = "Only Synergy Octopus would rather have a pause button for your life. Bold.")))
    }

    @Test fun spyfail() = shot("24-spyfail") {
        GamesTab(playParty(ps(io.github.amruthwo.slackr.core.PlayKind.SPYFAIL, io.github.amruthwo.slackr.core.PlayPhase.TALK, round = 1, rounds = 4, ms = 300_000).copy(
            options = listOf("host", "me", "a2", "w1"), list = listOf("Airplane", "Bank", "Beach", "Casino", "Circus", "Cruise ship", "Hospital", "Hotel", "Movie theater", "Museum"),
            quip = "Timezone Goldfish asks first: pick someone and ask them a question about the place."),
            io.github.amruthwo.slackr.core.PlaySecret("p", 1, place = "Movie theater", role = "Projectionist")))
    }

    @Test fun bingeo() = shot("25-bingeo") {
        val card = PlayDecksForShots.squares.take(24).toMutableList().apply { add(12, "Free") }
        GamesTab(playParty(ps(io.github.amruthwo.slackr.core.PlayKind.BINGEO, io.github.amruthwo.slackr.core.PlayPhase.PLAY, round = 1, rounds = 1, ms = 0).copy(
            deadlineMeshNs = 0, quip = "Watch, and mark a square when it happens. Five in a row wins.", best = mapOf("a2" to 4, "me" to 3),
            feed = listOf(io.github.amruthwo.slackr.core.FeedLine("a2", card[6], "mark"), io.github.amruthwo.slackr.core.FeedLine("me", card[3], "mark"))),
            io.github.amruthwo.slackr.core.PlaySecret("p", 3, card = card, marked = listOf(3, 7, 12, 18))))
    }

    @Test fun pinpointless() = shot("28-pinpointless") {
        Earth.loadNow(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        GamesTab(playParty(ps(io.github.amruthwo.slackr.core.PlayKind.PIN, io.github.amruthwo.slackr.core.PlayPhase.REVEAL, round = 2, rounds = 5, ms = 8_000).copy(
            prompt = "Marrakesh", hint = "Morocco", spot = listOf(31.63, -8.01), result = "Marrakesh, Morocco",
            pins = mapOf("me" to listOf(33.6, -7.6), "host" to listOf(36.8, 3.1), "a2" to listOf(40.4, -3.7)),
            km = mapOf("me" to 223, "host" to 1213, "a2" to 1007), gained = mapOf("me" to 87, "host" to 45, "a2" to 52),
            quip = "Caffeinated Capybara came closest: 223 km from Marrakesh, Morocco.")))
    }

    /** Zoomed right in on the sharper pictures, across the join between two of them: the pin should be on Gibraltar. */
    @Test fun pinpointlessClose() = shot("28-pinpointless-close") {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        Earth.loadNow(context)
        kotlinx.coroutines.runBlocking { Earth.sharpen(context, setOf(1, 2)) }
        val gibraltar = GeoPin(36.14, -5.35, androidx.compose.ui.graphics.Color.Red)
        Globe(gibraltar, emptyList(), null, null, fly = gibraltar, flyZoom = 10f, still = true, modifier = Modifier.fillMaxSize())
    }

    @Test fun redFlags() = shot("29-red-flags") {
        GamesTab(playParty(ps(io.github.amruthwo.slackr.core.PlayKind.FLAGS, io.github.amruthwo.slackr.core.PlayPhase.REVEAL, round = 3, rounds = 10, ms = 4_000).copy(
            prompt = "td", options = listOf("Romania", "Chad", "Moldova", "Andorra"), answer = 1, result = "Chad",
            picks = mapOf("me" to 1, "host" to 0, "a2" to 0), gained = mapOf("me" to 84),
            quip = "2 of you went for Romania. It was Chad.")))
    }

    private object PlayDecksForShots { val squares get() = io.github.amruthwo.slackr.core.PlayDecks.bundled.bingeo }

    @Test fun toolbar() = shot("19-toolbar") {
        Column(Modifier.padding(16.dp)) {
            for (sel in 0..3) TabGroup(listOf(
                TabEntry(Glyphs.Chat, "Chat", BrandColors.Blue, if (sel != 0) "3" else null),
                TabEntry(Glyphs.Queue, "Up next", BrandColors.Red),
                TabEntry(Glyphs.Library, "Library", BrandColors.Yellow),
                TabEntry(Glyphs.Gamepad, "Games", BrandColors.Green, if (sel != 3) "" else null),
            ), sel, {}, Modifier.fillMaxWidth().padding(vertical = 8.dp))
        }
    }

    @Test fun welcome() = shot("01-welcome") { WelcomeScreen(me, onDone = {}) }

    @Test fun home() = shot("02-home") { HomeScreen(me, onProfile = {}, onSettings = {}, onStart = {}, onJoin = {}) }

    @Test fun start() = shot("03-start-sheet") { Sheet { StartSheet(onStarted = {}, Modifier.padding(24.dp)) } }

    @Test fun join() = shot("04-join") { JoinScreen(onBack = {}, onJoined = {}) }

    @Test fun party() { loadThumbs(); shot("05-party") { PartyScreen(demoParty(), onLeft = {}) } }

    @Test fun partyEmpty() = shot("06-party-empty") { PartyScreen(demoParty(empty = true), onLeft = {}) }

    // (No "waiting" shot: its looping spinner never lets the test go idle.)

    @Test fun stats() {
        loadThumbs()
        val st = SyncedPlayer.Stats(4.6, 1f, false, 16_400, 212.0, 95.0, 1280, 720, 3,
            List(50) { i -> if (i < 6) null else 40 * Math.exp(-i / 10.0) * Math.cos(i / 2.5) + (i % 3) - 1.0 })
        shot("08-stats") {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                thumbCache.get("h1")?.let {
                    androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.fillMaxSize())
                }
                StatsOverlay(demoParty(playing = true), st, Modifier.padding(8.dp).padding(end = 44.dp))
            }
        }
    }

    @Test fun inviteApp() = shot("09-invite-app") { Sheet { InviteContent(invite, wifi, Hotspot.State.On(wifi, "5 GHz", 3), 0) {} } }

    @Test fun inviteWeb() = shot("10-invite-web") { Sheet { InviteContent(invite, wifi, Hotspot.State.On(wifi, "5 GHz", 3), 1) {} } }

    @Test fun inviteLan() = shot("11-invite-lan") {
        Sheet { InviteContent(Invite("m", "k", "Friday Films", host = "192.168.1.20"), null, null, 1) {} }
    }

    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun partyLandscape() { loadThumbs(); shot("12-party-landscape") { PartyScreen(demoParty(), onLeft = {}) } }

    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    @Test fun partyTablet() { loadThumbs(); shot("13-party-tablet") { PartyScreen(demoParty(), onLeft = {}) } }

    @Test fun settings() = shot("14-settings") { SettingsScreen(me, onBack = {}, onEditProfile = {}) }

    @Test fun tour() = shot("15-tour") { Tour(welcomeTour, onDone = {}) }
    @Test fun tourChat() = shot("15-tour-chat") { Tour(welcomeTour.drop(3), onDone = {}) }

    @Test fun library() {
        fun v(t: String, f: String = "") = io.github.amruthwo.slackr.core.LibVideo("content://demo/$f/$t", t, f, 734_003_200L)
        io.github.amruthwo.slackr.party.Library.showForScreenshots(io.github.amruthwo.slackr.core.LibraryState(
            videos = listOf(v("Offsite 2026", "Company"), v("Keynote rehearsal", "Company/All hands"), v("Q3 kickoff", "Company/All hands"),
                v("Holiday party", "Fun"), v("Llama keynote"), v("Demo Day"), v("Bloopers reel")),
        ))
        shot("16-library") { LibraryTab(rememberQueueAdder()) }
    }

    @Test fun playlists() {
        io.github.amruthwo.slackr.party.Library.showForScreenshots(io.github.amruthwo.slackr.core.LibraryState())
        fun e(t: String, audio: Boolean = false) = io.github.amruthwo.slackr.party.Playlists.Entry(t, "content://x/$t", audio)
        io.github.amruthwo.slackr.party.Playlists.showForScreenshots(listOf(
            io.github.amruthwo.slackr.party.Playlists.Saved("1", "Friday Films", listOf(e("Demo Day"), e("Llama keynote"), e("Bloopers reel"))),
            io.github.amruthwo.slackr.party.Playlists.Saved("2", "Road trip songs", (1..14).map { e("Song $it", true) }),
        ))
        shot("16p-playlists") { PlaylistsPreview() }
    }

    @Test fun musicLibrary() {
        fun song(t: String, artist: String, album: String, n: Int) = io.github.amruthwo.slackr.core.LibVideo("content://m/$t", t, "Music", 4_000_000, audio = true,
            artist = artist, album = album, track = n, durationMs = 180_000L + n * 7_000, tagged = true)
        io.github.amruthwo.slackr.party.Library.showForScreenshots(io.github.amruthwo.slackr.core.LibraryState(videos = listOf(
            song("Morning Standup", "The Synergies", "Circle Back", 1), song("Per My Last Email", "The Synergies", "Circle Back", 2),
            song("Take It Offline", "The Synergies", "Circle Back", 3), song("Blue Sky Thinking", "Quarterly", "Low-Hanging Fruit", 1),
            song("Deep Dive", "Quarterly", "Low-Hanging Fruit", 2), song("Bandwidth", "Mint Okapi", "Out of Office", 1),
            song("Ping Me", "Mint Okapi", "Out of Office", 2), song("Synergy", "Llama Keynote", "Value Add", 1),
        )))
        shot("16m-music") { LibraryTab(rememberQueueAdder(), startSection = 1) }
    }

    @Test fun podcasts() {
        io.github.amruthwo.slackr.party.Library.showForScreenshots(io.github.amruthwo.slackr.core.LibraryState())
        io.github.amruthwo.slackr.share.Podcasts.showForScreenshots(listOf(
            io.github.amruthwo.slackr.core.PodcastShow("https://example.com/a", "Circle Back", "The Synergies"),
            io.github.amruthwo.slackr.core.PodcastShow("https://example.com/b", "Llama Talk", "Spicy Walrus"),
        ), emptyMap())
        shot("16q-podcasts") { LibraryTab(rememberQueueAdder(), startSection = 2) }
    }

    /** The Library opened on its Playlists section. */
    @Composable private fun PlaylistsPreview() = LibraryTab(rememberQueueAdder(), startSection = 3)

    private val wifi = WifiCredentials("DIRECT-sl-Slackr-Maple", "otter-river-pickle")
    private val invite = Invite("abcdefghijklmnopqrstuvwxyz", "k".repeat(43), "Friday Films", wifi.ssid, wifi.passphrase, "192.168.49.1")

    /** Looks like a bottom sheet (real sheets are separate windows, which a screenshot of the view can't see). */
    @Composable
    private fun Sheet(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
            Surface(
                Modifier.fillMaxWidth().align(androidx.compose.ui.Alignment.BottomCenter),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) { Column(Modifier.padding(top = 24.dp)) { content() } }
        }
    }

}

