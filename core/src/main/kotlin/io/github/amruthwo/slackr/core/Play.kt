// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.random.Random

// ------------------------------------------------------------------ party games (SPEC §15, phase 7)
//
// The other games, next to Trivial Dispute: Blamr, Wouldja Rathr, Fibberish, Sketchy, Spyfail, Crimes Against
// Productivity, Bingeo, and the two geography games, Pinpointless and Red Flags. As with trivia the host runs the game and everyone plays on their own screen, on one
// countdown in mesh time. They share one message ([PlayState]) with a field or two that only some games use. What only
// one person may see (a hand of cards, the spy's role, the word to draw) goes to them alone in a [PlaySecret]; Sketchy's
// drawing goes to everyone as [Ink], a stroke at a time.

object PlayKind {
    const val BLAMR = "blamr"
    const val RATHR = "rathr"
    const val FIB = "fib"
    const val SKETCHY = "sketchy"
    const val SPYFAIL = "spyfail"
    const val CARDS = "cards"
    const val BINGEO = "bingeo"
    /** Pinpointless: find a city on a globe with no borders or labels. */
    const val PIN = "pin"
    /** Red Flags: whose flag is it? */
    const val FLAGS = "flags"
    val ALL = listOf(BLAMR, RATHR, FIB, SKETCHY, SPYFAIL, CARDS, BINGEO, PIN, FLAGS)

    fun title(kind: String) = when (kind) {
        BLAMR -> "Blamr"; RATHR -> "Wouldja Rathr"; FIB -> "Fibberish"; SKETCHY -> "Sketchy"; SPYFAIL -> "Spyfail"
        CARDS -> "Crimes Against Productivity"; BINGEO -> "Bingeo"; PIN -> "Pinpointless"; FLAGS -> "Red Flags"; else -> "a game"
    }

    /** The fewest people each one needs. */
    fun minPlayers(kind: String) = when (kind) { CARDS, SPYFAIL -> 3; BINGEO, PIN, FLAGS -> 1; else -> 2 }

    /** Whether it has a spicy deck (for adults), next to the clean one. Sketchy's is its hard words. */
    fun hasSpicy(kind: String) = kind == BLAMR || kind == RATHR || kind == CARDS || kind == SKETCHY
}

object PlayPhase {
    /** Everyone picks one of the options (a person, a side, an answer, a suspect). */
    const val PICK = "PICK"
    const val REVEAL = "REVEAL"
    /** Crimes Against Productivity: play cards from your hand. Bingeo: the whole game. */
    const val PLAY = "PLAY"
    /** Crimes Against Productivity: the judge picks the best. */
    const val JUDGE = "JUDGE"
    /** Spyfail: ask each other questions. */
    const val TALK = "TALK"
    /** Spyfail: caught, the spy has one guess at the place. */
    const val LAST = "LAST"
    /** Fibberish: write a fake answer to each of the round's questions ([PlayState.prompts]). */
    const val WRITE = "WRITE"
    /** Sketchy: the artist picks a word, then draws it. */
    const val CHOOSE = "CHOOSE"
    const val DRAW = "DRAW"
    /** Before it begins: everyone is asked Join or No thanks ([PlayState.players] so far). */
    const val JOIN = "JOIN"
    const val OVER = "OVER"
}

object PlayAction {
    const val START = "START"
    const val END = "END"
    /** [PlayCmd.pick]: an option (PICK, JUDGE, VOTE), a word (CHOOSE) or a place (Spyfail's guess). */
    const val PICK = "PICK"
    /** [PlayCmd.texts]: cards from your hand. */
    const val PLAY = "PLAY"
    /** Fibberish, [PlayCmd.texts]: your fake answers so far, one per question (a draft: you can still change them). */
    const val WRITE = "WRITE"
    /** Fibberish, [PlayCmd.texts]: your fake answers, and you're done (everyone done: on to the guessing). */
    const val DONE = "DONE"
    /** [PlayCmd.text]: a guess at the drawing. Spyfail: [PlayCmd.pick], the spy's guess at the place. */
    const val GUESS = "GUESS"
    /** [PlayCmd.pick]: a square on your Bingeo card (tap again to unmark). */
    const val MARK = "MARK"
    /** Spyfail: call a vote. */
    const val ACCUSE = "ACCUSE"
    /** Pinpointless, [PlayCmd.at]: where your pin is now (you can still move it). DONE with [PlayCmd.at]: locked in. */
    const val PLACE = "PLACE"
    /** Play in this game (in the join window, or any time after: you're dealt in). */
    const val JOIN = "JOIN"
    /** No thanks: keep watching. */
    const val PASS = "PASS"
}

/** A line in a game's running feed (Sketchy's guesses, Bingeo's marks). [kind]: guess, right, close, mark. */
@Serializable
data class FeedLine(val nodeId: String, val text: String, val kind: String = "")

/** Something for everyone at the end. [pose] is a cast pose (IDLE, WAVE, THINK, SMUG, CHEER, …). */
@Serializable
data class PlayAward(val nodeId: String, val title: String, val line: String, val pose: String = "IDLE", val gold: Boolean = false)

/** A party game as it stands, host → everyone. [gameId] empty: none running (the last one's result may still show). */
@Serializable @SerialName("play")
data class PlayState(
    val version: Long = 0,
    val gameId: String = "",
    val kind: String = "",
    val phase: String = PlayPhase.OVER,
    val startedBy: String = "",
    /** Turn, question or prompt number, from 1; [rounds] in all. */
    val round: Int = 0,
    val rounds: Int = 0,
    /** "clean" or "spicy". */
    val deck: String = "clean",
    /** When this phase ends, on mesh time (0: it doesn't, as in Bingeo). */
    val deadlineMeshNs: Long = 0,
    val phaseMs: Long = 0,
    val names: Map<String, String> = emptyMap(),
    val scores: Map<String, Int> = emptyMap(),
    /** The prompt, question or card. */
    val prompt: String = "",
    /** What to pick from: node ids (Blamr, Spyfail's vote), two sides, answers, or the cards played. */
    val options: List<String> = emptyList(),
    /** Spyfail: every place it could be. */
    val list: List<String> = emptyList(),
    /** Who has done their bit this phase (not what). */
    val acted: List<String> = emptyList(),
    /** REVEAL: who picked which option, and how many picked each (by option index, or node id in Blamr). */
    val picks: Map<String, Int> = emptyMap(),
    val counts: Map<String, Int> = emptyMap(),
    /** REVEAL: who wrote each option (Fibberish's fake answers, the cards played). */
    val authors: List<List<String>> = emptyList(),
    /** REVEAL: the true answer, or the winning cards. */
    val answer: Int = -1,
    val gained: Map<String, Int> = emptyMap(),
    /** The judge (Crimes Against Productivity), the artist (Sketchy), the spy once revealed (Spyfail). */
    val lead: String = "",
    /** Cards to play this round. */
    val need: Int = 1,
    /** Sketchy: the word with most letters hidden ("_ _ a _"). Spyfail: the place, once revealed. Fibberish: the category. */
    val hint: String = "",
    /** What happened, in words (the round's outcome). */
    val result: String = "",
    val feed: List<FeedLine> = emptyList(),
    /** Bingeo: squares marked, and the most in any one line (5 is a bingo). */
    val marks: Map<String, Int> = emptyMap(),
    val best: Map<String, Int> = emptyMap(),
    val winners: List<String> = emptyList(),
    val awards: List<PlayAward> = emptyList(),
    /** The announcer's line, picked by the host so everyone reads the same one. */
    val quip: String = "",
    /** Fibberish: this round's questions (written all at once) and their categories; [step], the one being guessed. */
    val prompts: List<String> = emptyList(),
    val hints: List<String> = emptyList(),
    val step: Int = 0,
    /** Who's playing (joining is optional); the rest just watch. */
    val players: List<String> = emptyList(),
    /** Said no thanks (in the join window; they can still join later). */
    val passed: List<String> = emptyList(),
    /** Pinpointless, REVEAL: where the city is (latitude, longitude), everyone's pin, and how far off it was in km. */
    val spot: List<Double> = emptyList(),
    val pins: Map<String, List<Double>> = emptyMap(),
    val km: Map<String, Int> = emptyMap(),
) : Msg {
    val running get() = gameId.isNotEmpty() && phase != PlayPhase.OVER
}

/** Node → host. */
@Serializable @SerialName("playCmd")
data class PlayCmd(
    val action: String,
    /** START. */
    val kind: String? = null,
    val rounds: Int? = null,
    val deck: String? = null,
    /** Sketchy: seconds to draw. Spyfail: seconds to talk. */
    val seconds: Int? = null,
    /** So a late tap doesn't land in the next game. */
    val gameId: String? = null,
    val pick: Int? = null,
    val text: String? = null,
    val texts: List<String>? = null,
    /** Pinpointless: a pin, latitude and longitude in degrees. */
    val at: List<Double>? = null,
) : Msg

/** Host → one person: what only they may see. */
@Serializable @SerialName("secret")
data class PlaySecret(
    val gameId: String,
    val version: Long = 0,
    /** Crimes Against Productivity: your cards. */
    val hand: List<String> = emptyList(),
    /** Spyfail: you're the spy; or the place and your role there. */
    val spy: Boolean = false,
    val place: String = "",
    val role: String = "",
    /** Sketchy: words to pick from, then the one you're drawing. */
    val words: List<String> = emptyList(),
    val word: String = "",
    /** Bingeo: your card (25 squares, the middle one free). */
    val card: List<String> = emptyList(),
    val marked: List<Int> = emptyList(),
    /** Fibberish: the options you wrote (you can't pick your own). */
    val own: List<Int> = emptyList(),
    /** A word for just you ("That's the real answer!"). */
    val note: String = "",
    /** Fibberish: your fakes as the host has them, and which are really the true answer. */
    val drafts: List<String> = emptyList(),
    val bad: List<Int> = emptyList(),
) : Msg

/**
 * Sketchy: part of a stroke. The artist sends points as they draw (x, y pairs, 0–1000 across the canvas); the host
 * passes them on, stamped [by] the artist. [full]: the whole stroke so far (for someone arriving mid-drawing). [clear]
 * wipes the canvas.
 */
@Serializable @SerialName("ink")
data class Ink(
    val gameId: String,
    val round: Int,
    val id: Int = 0,
    val color: Int = 0,
    val width: Int = 2,
    val pts: List<Int> = emptyList(),
    val clear: Boolean = false,
    val by: String = "",
    val full: Boolean = false,
    /** Take back the last stroke. */
    val undo: Boolean = false,
) : Msg

/** The drawing as it stands, built up from [Ink]. */
data class InkBoard(val gameId: String = "", val round: Int = 0, val strokes: List<Ink> = emptyList(), val version: Long = 0) {
    fun with(ink: Ink): InkBoard {
        val base = if (ink.gameId != gameId || ink.round != round) InkBoard(ink.gameId, ink.round, version = version) else this
        if (ink.clear) return InkBoard(ink.gameId, ink.round, version = version + 1)
        if (ink.undo) return base.copy(strokes = base.strokes.dropLast(1), version = version + 1)
        val i = base.strokes.indexOfFirst { it.id == ink.id }
        val strokes = when {
            i < 0 -> base.strokes + ink.copy(full = true)
            ink.full -> base.strokes.toMutableList().also { it[i] = ink }
            else -> base.strokes.toMutableList().also { it[i] = it[i].copy(pts = it[i].pts + ink.pts) }
        }
        return base.copy(strokes = strokes, version = version + 1)
    }
}

// ------------------------------------------------------------------ the decks

@Serializable data class BlackCard(val text: String, val pick: Int = 1)
@Serializable data class CardDeck(val white: List<String> = emptyList(), val black: List<BlackCard> = emptyList())
@Serializable data class CardDecks(val clean: CardDeck = CardDeck(), val spicy: CardDeck = CardDeck())
@Serializable data class Prompts(val clean: List<String> = emptyList(), val spicy: List<String> = emptyList())
@Serializable data class Choices(val clean: List<List<String>> = emptyList(), val spicy: List<List<String>> = emptyList())
@Serializable data class Place(val place: String, val roles: List<String>)
/** Pinpointless: a city to find. */
data class City(val city: String, val country: String, val lat: Double, val lon: Double)
/** Red Flags: a country, its region, and the flags that look most like its own (tools/geo/build_geo.py). */
@Serializable data class Flag(val code: String, val name: String, val region: String = "", val alike: List<String> = emptyList())

/** What the games are played with. The card text is CC BY-NC-SA 4.0 (play/LICENSE-cards.txt); the rest is ours. */
class PlayDecks(
    val blamr: Prompts = Prompts(),
    val rathr: Choices = Choices(),
    val cards: CardDecks = CardDecks(),
    val bingeo: List<String> = emptyList(),
    val places: List<Place> = emptyList(),
    /** Sketchy's words: easy ones (fine for kids), and hard ones for grown-ups (the "spicy" deck). */
    val words: List<String> = emptyList(),
    val hardWords: List<String> = emptyList(),
    val trivia: () -> List<TriviaQuestion> = { emptyList() },
    val cities: List<City> = emptyList(),
    val flags: List<Flag> = emptyList(),
) {
    companion object {
        private inline fun <reified T> load(name: String, empty: T): T =
            PlayDecks::class.java.getResourceAsStream("/play/$name")?.use { Wire.json.decodeFromString<T>(it.readBytes().toString(Charsets.UTF_8)) } ?: empty

        val bundled: PlayDecks by lazy {
            PlayDecks(load("blamr.json", Prompts()), load("rathr.json", Choices()), load("cards.json", CardDecks()),
                load("bingeo.json", emptyList()), load("spyfail.json", emptyList()), load("sketchy.json", emptyList()),
                hardWords = load("sketchy-hard.json", emptyList()), trivia = { TriviaBank.questions },
                cities = load<List<kotlinx.serialization.json.JsonArray>>("cities.json", emptyList()).map { a ->
                    fun at(i: Int) = (a[i] as kotlinx.serialization.json.JsonPrimitive).content
                    City(at(0), at(1), at(2).toDouble(), at(3).toDouble())
                },
                flags = load("flags.json", emptyList()))
        }
    }
}

// ------------------------------------------------------------------ running them

/**
 * Runs the party games on the host. [everyone] is everyone in the party now (node id to name, the host included);
 * [nowNs] is mesh time. Call [tick] often (the host does, every 100 ms).
 *
 * Playing is optional: a game opens with [joinMs] for everyone to say Join or No thanks (whoever started it is in),
 * then begins with those who joined; anyone can join later and is dealt in. [joinMs] 0: everyone here plays at once.
 */
class PlayRunner(
    internal val nowNs: () -> Long,
    private val everyone: () -> List<Pair<String, String>>,
    internal val random: Random = Random.Default,
    internal val decks: () -> PlayDecks = { PlayDecks.bundled },
    private val joinMs: Long = 15_000,
) {
    private val inGame = LinkedHashSet<String>()
    private val passed = LinkedHashSet<String>()
    /** Those playing who are here now: what the games see as "everyone". */
    internal val present: () -> List<Pair<String, String>> = { everyone().filter { it.first in inGame } }
    private var waiting: PlayEngine? = null

    var state = PlayState()
        private set
    var onState: (PlayState) -> Unit = {}
    /** To one person: their secret (the host's own included). */
    var onSecret: (String, PlaySecret) -> Unit = { _, _ -> }
    /** To everyone: a piece of the drawing. */
    var onInk: (Ink) -> Unit = {}

    private var engine: PlayEngine? = null
    private val secrets = HashMap<String, PlaySecret>()
    private var secretVersion = 0L
    var board = InkBoard()
        private set

    @Synchronized
    fun start(by: String, byName: String, kind: String, rounds: Int?, deck: String?, seconds: Int?): Boolean {
        if (state.running || kind !in PlayKind.ALL) return false
        if (everyone().size < PlayKind.minPlayers(kind)) return false
        secrets.clear()
        val spicy = deck == "spicy" && PlayKind.hasSpicy(kind)
        val d = decks()
        val e = when (kind) {
            PlayKind.BLAMR -> Blamr(this, d, spicy)
            PlayKind.RATHR -> Rathr(this, d, spicy)
            PlayKind.FIB -> Fib(this, d)
            PlayKind.SKETCHY -> Sketchy(this, d, drawMs = (seconds ?: 80).coerceIn(30, 180) * 1000L, hard = spicy)
            PlayKind.SPYFAIL -> Spyfail(this, d, talkMs = (seconds ?: 300).coerceIn(60, 900) * 1000L)
            PlayKind.CARDS -> Cards(this, d, spicy)
            PlayKind.PIN -> Pinpointless(this, d)
            PlayKind.FLAGS -> RedFlags(this, d)
            else -> Bingeo(this, d)
        }
        val people = everyone()
        inGame.clear(); passed.clear()
        inGame += by
        if (joinMs <= 0) inGame += people.map { it.first }
        state = PlayState(version = state.version, gameId = java.util.UUID.randomUUID().toString(), kind = kind, phase = "",
            startedBy = by, rounds = (rounds ?: e.defaultRounds).coerceIn(1, 40), deck = if (spicy) "spicy" else "clean",
            names = people.toMap() + (by to byName), players = inGame.toList())
        engine = e
        e.players += by
        board = InkBoard(state.gameId, 0)
        if (joinMs <= 0) e.begin()
        else {
            waiting = e
            publish(state.copy(phase = PlayPhase.JOIN, phaseMs = joinMs, deadlineMeshNs = nowNs() + joinMs * 1_000_000))
        }
        return true
    }

    /** The join window is over (time, or everyone answered): begin with those who joined, if there are enough. */
    private fun beginIfReady() {
        val e = waiting ?: return
        waiting = null
        if (present().size < PlayKind.minPlayers(state.kind)) {
            publish(state.copy(phase = PlayPhase.OVER, deadlineMeshNs = 0, players = inGame.toList(), passed = passed.toList(),
                result = "Not enough people joined ${PlayKind.title(state.kind)}: it needs ${PlayKind.minPlayers(state.kind)}."))
            engine = null
            return
        }
        publish(state.copy(phase = "", deadlineMeshNs = 0, players = inGame.toList(), passed = passed.toList()))
        e.begin()
    }

    /** Join (any time while it's on) or no thanks (in the join window). Returns what to send them on joining late. */
    private fun answer(nodeId: String, name: String, join: Boolean): List<Msg> {
        if (join) {
            if (!inGame.add(nodeId)) return emptyList()
            passed -= nodeId
        } else {
            if (nodeId in inGame || state.phase != PlayPhase.JOIN) return emptyList()
            passed += nodeId
        }
        publish(state.copy(players = inGame.toList(), passed = passed.toList(), names = state.names + (nodeId to name)))
        if (state.phase == PlayPhase.JOIN) {
            if (everyone().all { it.first in inGame || it.first in passed }) beginIfReady()
            return emptyList()
        }
        return if (join) joined(nodeId, name) else emptyList()
    }

    @Synchronized
    fun end() {
        val e = engine ?: return
        waiting = null
        if (state.running) e.finish()
    }

    /** What [nodeId] did; returns anything only they need now (their cards, when they join part way). */
    @Synchronized
    fun cmd(nodeId: String, name: String, c: PlayCmd): List<Msg> {
        val e = engine ?: return emptyList()
        if (!state.running || (c.gameId != null && c.gameId != state.gameId)) return emptyList()
        if (c.action == PlayAction.JOIN || c.action == PlayAction.PASS) return answer(nodeId, name, c.action == PlayAction.JOIN)
        if (nodeId !in inGame || state.phase == PlayPhase.JOIN) return emptyList()
        e.act(nodeId, name, c)
        return emptyList()
    }

    /** A piece of the drawing from [nodeId]: passed on if they're the one drawing. */
    @Synchronized
    fun ink(nodeId: String, ink: Ink) {
        val e = engine ?: return
        if (!state.running || nodeId !in inGame || ink.gameId != state.gameId || ink.round != state.round || !e.mayDraw(nodeId)) return
        if (ink.pts.size > 4000 || board.strokes.size > 800) return
        val stamped = ink.copy(by = nodeId, full = false, width = ink.width.coerceIn(1, 40), color = ink.color.coerceIn(0, 15))
        board = board.with(stamped)
        onInk(stamped)
    }

    @Synchronized
    fun tick() {
        val e = engine ?: return
        if (!state.running) return
        if (state.phase == PlayPhase.JOIN) {
            if (nowNs() >= state.deadlineMeshNs) beginIfReady()
            return
        }
        e.pulse()
        if (state.deadlineMeshNs > 0 && nowNs() >= state.deadlineMeshNs) e.timeUp()
    }

    /** Someone (re)joined: deal them in, and catch them up on what only they can see and on the drawing. */
    @Synchronized
    fun joined(nodeId: String, name: String): List<Msg> {
        val e = engine ?: return emptyList()
        if (!state.running || nodeId !in inGame || state.phase == PlayPhase.JOIN) return emptyList()
        e.joined(nodeId, name)
        return listOfNotNull(secrets[nodeId]) + board.strokes.filter { board.gameId == state.gameId && board.round == state.round }.map { it.copy(full = true) }
    }

    /** This person's secret, if they have one. */
    @Synchronized
    fun secretOf(nodeId: String): PlaySecret? = secrets[nodeId]?.takeIf { it.gameId == state.gameId }

    internal fun publish(s: PlayState) {
        state = s.copy(version = state.version + 1, players = inGame.toList(), passed = passed.toList())
        onState(state)
    }

    internal fun secret(nodeId: String, s: PlaySecret) {
        val v = s.copy(gameId = state.gameId, version = ++secretVersion)
        secrets[nodeId] = v
        onSecret(nodeId, v)
    }

    internal fun clearInk(round: Int) {
        board = InkBoard(state.gameId, round, version = board.version + 1)
        onInk(Ink(state.gameId, round, clear = true))
    }
}

/** What every game has: phases on a clock, scores, tallies for the awards, and the announcer. */
internal abstract class PlayEngine(protected val r: PlayRunner) {
    open val defaultRounds = 8
    val players = LinkedHashSet<String>()
    protected val random get() = r.random
    protected val s get() = r.state
    protected fun now() = r.nowNs()
    protected fun set(n: PlayState) = r.publish(n)
    protected fun pick(vararg lines: String) = lines[random.nextInt(lines.size)]
    protected fun name(id: String) = s.names[id] ?: r.present().firstOrNull { it.first == id }?.second ?: "Someone"
    protected fun here() = r.present().map { it.first }

    /** The next phase: a fresh clock, nobody's acted yet. */
    protected fun phase(name: String, ms: Long, n: PlayState = s) = n.copy(phase = name, phaseMs = ms,
        deadlineMeshNs = if (ms > 0) now() + ms * 1_000_000 else 0, acted = emptyList(),
        names = n.names + r.present())

    /** Everyone here (but [except]) has done their bit. */
    protected fun allDone(acted: Collection<String>, except: String? = null): Boolean {
        val need = here().filter { it != except }
        return need.isNotEmpty() && need.all { it in acted }
    }

    protected fun joinIn(id: String, name: String) {
        players += id
        if (s.names[id] != name) set(s.copy(names = s.names + (id to name)))
    }

    protected fun addScores(gained: Map<String, Int>): Map<String, Int> {
        val out = s.scores.toMutableMap()
        players.forEach { out.putIfAbsent(it, 0) }
        gained.forEach { (id, p) -> out[id] = (out[id] ?: 0) + p }
        return out
    }

    // For the awards.
    private val tally = HashMap<String, HashMap<String, Int>>()
    protected fun bump(id: String, stat: String, by: Int = 1) { tally.getOrPut(id) { HashMap() }.merge(stat, by, Int::plus) }
    protected fun stat(id: String, stat: String) = tally[id]?.get(stat) ?: 0

    protected inner class Prizes(val winners: List<String>) {
        val out = mutableListOf<PlayAward>()
        private val got = HashSet<String>()
        fun give(id: String?, title: String, line: String, pose: String, gold: Boolean = false) {
            if (id == null || id in got) return
            out += PlayAward(id, title, line, pose, gold); got += id
        }
        /** Whoever has the most (or least) of [stat], at least [min], who hasn't had an award yet. */
        fun most(stat: String, min: Int = 1, least: Boolean = false): String? {
            val c = players.filter { it !in got && stat(it, stat) >= min }
            return if (least) c.minByOrNull { stat(it, stat) } else c.maxByOrNull { stat(it, stat) }
        }
        fun rest(): List<PlayAward> {
            players.filter { it !in got && (it in s.scores || tally.containsKey(it)) }.forEach {
                give(it, "Showed up", pick("Showed up. That counts.", "Was there. Will be remembered.", "Participated with dignity. Some.",
                    "Kept the seat warm."), "IDLE")
            }
            return out
        }
    }

    abstract fun begin()
    abstract fun timeUp()
    open fun act(id: String, name: String, c: PlayCmd) {}
    open fun joined(id: String, name: String) {}
    open fun mayDraw(id: String) = false
    /** Every tick, for things that happen part-way through a phase (Sketchy's hints). */
    open fun pulse() {}
    protected abstract fun awards(winners: List<String>): List<PlayAward>

    /** Ends the game: the winners (top score unless said otherwise), the awards and the last word. */
    fun finish(winners: List<String>? = null, quip: String? = null) {
        val best = s.scores.values.maxOrNull()?.takeIf { it > 0 }
        val w = winners ?: if (best == null) emptyList() else s.scores.filterValues { it == best }.keys.toList()
        val names = w.map { name(it) }
        set(s.copy(phase = PlayPhase.OVER, deadlineMeshNs = 0, phaseMs = 0, winners = w, awards = awards(w),
            quip = quip ?: when {
                names.isEmpty() -> pick("Nobody scored. Everyone loses, together.", "No winner. A team effort.")
                names.size == 1 -> pick("${names[0]} wins! Please be humble about it. (They won't.)", "${names[0]} takes it. Bow, everyone. Or don't.",
                    "And the winner is ${names[0]}. Nobody's surprised. Some people are surprised.")
                else -> pick("A tie between ${names.joinToString(" and ")}. Nobody's happy.", "${names.joinToString(" and ")} share it. Awkward.")
            }))
    }
}

// ------------------------------------------------------------------ Blamr: who's most likely to…

internal class Blamr(r: PlayRunner, d: PlayDecks, spicy: Boolean) : PlayEngine(r) {
    override val defaultRounds = 10
    // Spicy is the spicy deck first (it used to be mixed in with the clean one, which watered it down), then clean.
    private val deck = ArrayDeque(if (spicy) d.blamr.spicy.shuffled(r.random) + d.blamr.clean.shuffled(r.random) else d.blamr.clean.shuffled(r.random))
    private val votes = HashMap<String, Int>()

    override fun begin() = ask(1)

    private fun ask(round: Int) {
        val text = deck.removeFirstOrNull() ?: return finish()
        val people = r.present().sortedBy { it.second.lowercase() }
        votes.clear()
        set(phase(PlayPhase.PICK, 20_000, s.copy(round = round, prompt = text, options = people.map { it.first }, picks = emptyMap(),
            counts = emptyMap(), gained = emptyMap(), result = "",
            quip = if (round == 1) pick("Point fingers. Everyone votes, nobody's safe.", "Who's most likely? Be honest. Be brutal.",
                "Welcome to Blamr, where friendships are tested.") else "")))
    }

    override fun act(id: String, name: String, c: PlayCmd) {
        if (c.action != PlayAction.PICK || s.phase != PlayPhase.PICK || id in votes) return
        val i = c.pick ?: return
        if (i !in s.options.indices) return
        joinIn(id, name)
        votes[id] = i
        set(s.copy(acted = s.acted + id))
        if (allDone(votes.keys)) reveal()
    }

    private fun reveal() {
        val counts = votes.values.groupingBy { s.options[it] }.eachCount()
        val top = counts.values.maxOrNull()
        val blamed = counts.filterValues { it == top }.keys
        val gained = votes.filterValues { s.options[it] in blamed }.mapValues { 100 }
        counts.forEach { (id, n) -> bump(id, "blamed", n) }
        blamed.forEach { bump(it, "top") }
        votes.forEach { (voter, i) ->
            val who = s.options[i]
            if (who == voter) bump(voter, "self")
            if (counts[who] == 1 && who !in blamed) bump(voter, "alone")
            if (who in blamed) bump(voter, "agreed")
        }
        val names = blamed.map { name(it) }
        val quip = when {
            votes.isEmpty() -> pick("Nobody blamed anybody. Suspiciously polite.", "No votes. Everyone's innocent, apparently.")
            blamed.size > 1 -> pick("A tie between ${names.joinToString(" and ")}. Both guilty.", "${names.joinToString(" and ")}, equally likely. Discuss.")
            top == votes.size && votes.size > 2 -> pick("Unanimous. ${names[0]}, there's no appeal.", "Everyone agrees: ${names[0]}. Every single one.")
            votes[blamed.first()]?.let { s.options[it] } == blamed.first() -> pick("${names[0]} voted for themselves. Respect.",
                "Even ${names[0]} thinks it's ${names[0]}.")
            else -> pick("${names[0]}, the people have spoken.", "$top votes for ${names[0]}. Case closed.", "It's ${names[0]}. Of course it's ${names[0]}.")
        }
        set(phase(PlayPhase.REVEAL, 7_000, s.copy(picks = votes.toMap(), counts = counts, gained = gained, scores = addScores(gained), quip = quip)))
    }

    override fun timeUp() = when (s.phase) {
        PlayPhase.PICK -> reveal()
        else -> if (s.round < s.rounds) ask(s.round + 1) else finish()
    }

    override fun awards(winners: List<String>) = Prizes(winners).run {
        winners.forEach { give(it, "Mind reader", "Agreed with the room ${stat(it, "agreed")} times.", "TROPHY", gold = true) }
        most("blamed")?.let { give(it, "Most blamed", "${stat(it, "blamed")} votes against them. They know what they did.", "FACEPALM") }
        most("self")?.let { give(it, "Self-aware", "Voted for themselves ${stat(it, "self")} times.", "SMUG") }
        most("alone")?.let { give(it, "Lone wolf", "The only one who thought so, ${stat(it, "alone")} times.", "THINK") }
        players.filter { stat(it, "blamed") == 0 }.firstOrNull()?.let { give(it, "Teflon", "Not one vote. Nothing sticks.", "CHEER") }
        rest()
    }
}

// ------------------------------------------------------------------ Wouldja Rathr

internal class Rathr(r: PlayRunner, d: PlayDecks, spicy: Boolean) : PlayEngine(r) {
    override val defaultRounds = 10
    private val deck = ArrayDeque((d.rathr.clean + if (spicy) d.rathr.spicy else emptyList()).filter { it.size == 2 }.shuffled(r.random))
    private val votes = HashMap<String, Int>()
    /** Each round's picks, for who agreed with whom. */
    private val history = mutableListOf<Map<String, Int>>()

    override fun begin() = ask(1)

    private fun ask(round: Int) {
        val pair = deck.removeFirstOrNull() ?: return finish()
        votes.clear()
        set(phase(PlayPhase.PICK, 15_000, s.copy(round = round, prompt = "Would you rather…", options = pair, picks = emptyMap(),
            counts = emptyMap(), gained = emptyMap(), result = "",
            quip = if (round == 1) pick("No fence-sitting. Pick one.", "Two choices, no escape.", "Choose. The room is judging.") else "")))
    }

    override fun act(id: String, name: String, c: PlayCmd) {
        if (c.action != PlayAction.PICK || s.phase != PlayPhase.PICK || id in votes) return
        val i = c.pick ?: return
        if (i !in 0..1) return
        joinIn(id, name)
        votes[id] = i
        set(s.copy(acted = s.acted + id))
        if (allDone(votes.keys)) reveal()
    }

    private fun reveal() {
        history += votes.toMap()
        val a = votes.values.count { it == 0 }; val b = votes.values.count { it == 1 }
        val majority = when { a > b -> 0; b > a -> 1; else -> -1 }
        val gained = votes.mapNotNull { (id, i) -> when { majority < 0 -> id to 50; i == majority -> id to 100; else -> null } }.toMap()
        here().filter { it in players && it !in votes }.forEach { bump(it, "skipped") }
        votes.forEach { (id, i) -> if (majority >= 0) bump(id, if (i == majority) "normal" else "rebel") }
        val total = a + b
        val lonely = votes.entries.filter { majority >= 0 && it.value != majority }.map { it.key }
        val side = { i: Int -> s.options[i].removeSuffix(".").replaceFirstChar { it.lowercase() } }
        val quip = when {
            total == 0 -> pick("Nobody chose. Cowards. Lovingly.", "No votes. The question wins.")
            majority < 0 -> pick("Split right down the middle. Families have broken up over less.", "Dead even. Nobody's right. Everybody's right.")
            a == 0 || b == 0 -> pick("Everyone would rather ${side(majority)}. Not even close.", "Unanimous. Was that ever in doubt?")
            lonely.size == 1 && total > 2 -> pick("Only ${name(lonely[0])} would rather ${side(1 - majority)}. Bold.",
                "${name(lonely[0])}, alone on this one. Brave or wrong. Possibly both.")
            else -> "${100 * maxOf(a, b) / total}% would rather ${side(majority)}."
        }
        set(phase(PlayPhase.REVEAL, 6_000, s.copy(picks = votes.toMap(), counts = mapOf("0" to a, "1" to b), gained = gained,
            scores = addScores(gained), quip = quip)))
    }

    override fun timeUp() = when (s.phase) {
        PlayPhase.PICK -> reveal()
        else -> if (s.round < s.rounds) ask(s.round + 1) else finish()
    }

    override fun awards(winners: List<String>) = Prizes(winners).run {
        winners.forEach { give(it, "Most normal", "With the room ${stat(it, "normal")} times. A true person of the people.", "TROPHY", gold = true) }
        most("rebel")?.let { give(it, "Rebel", "Against the room ${stat(it, "rebel")} times.", "SMUG") }
        // The two who agreed most.
        val ps = players.toList()
        var bestPair: Pair<String, String>? = null; var bestN = 0
        for (i in ps.indices) for (j in i + 1 until ps.size) {
            val n = history.count { h -> h[ps[i]] != null && h[ps[i]] == h[ps[j]] }
            if (n > bestN) { bestN = n; bestPair = ps[i] to ps[j] }
        }
        bestPair?.takeIf { bestN >= 2 }?.let { (x, y) ->
            give(x, "Twins", "Agreed with ${name(y)} $bestN times. Spooky.", "CHEER")
            give(y, "Twins", "Agreed with ${name(x)} $bestN times. Spooky.", "CHEER")
        }
        most("skipped")?.let { give(it, "Fence-sitter", "Didn't choose ${stat(it, "skipped")} times.", "SHRUG") }
        rest()
    }
}

// ------------------------------------------------------------------ Fibberish: fake answers to real questions

internal class Fib(r: PlayRunner, d: PlayDecks) : PlayEngine(r) {
    // A round: everyone writes fakes for three questions at once (editing them until they tap Done), then the
    // guessing runs through all three without stopping. The game's length is how many rounds.
    override val defaultRounds = 2
    private val bank = d.trivia().filter { q ->
        q.d >= 1 && q.a.length in 1..32 && q.w.size >= 2 && q.q.length <= 200 && !q.q.contains("following", true) &&
            !q.q.contains("these", true) && !q.q.contains(" NOT ") && !q.q.contains("which one", true)
    }.shuffled(r.random)
    private var at = 0
    private var qs: List<TriviaQuestion> = emptyList()
    private var step = 0
    /** Everyone's fakes, one per question ("" not written yet), kept as drafts until they're done. */
    private val lies = LinkedHashMap<String, List<String>>()
    private val done = LinkedHashSet<String>()
    private val votes = HashMap<String, Int>()
    private var authors: List<List<String>> = emptyList()
    private var truth = -1

    override fun begin() = ask(1)

    private fun ask(round: Int) {
        qs = bank.drop(at).take(PER_ROUND)
        at += qs.size
        if (qs.isEmpty()) return finish()
        step = 0
        lies.clear(); done.clear(); votes.clear()
        set(phase(PlayPhase.WRITE, 40_000L + 25_000L * qs.size, s.copy(round = round, prompts = qs.map { it.q }, hints = qs.map { it.c },
            step = 0, prompt = "", hint = "", options = emptyList(), authors = emptyList(),
            answer = -1, picks = emptyMap(), gained = emptyMap(), result = "",
            quip = if (round == 1) pick("Write a fake answer to each that sounds real. Then find the truth among the lies.",
                "Lie convincingly, three times. Points for every friend you fool.", "Make something up for each. Make it believable.") else
                pick("Three more. Lie better this time.", "Round $round. Fresh lies, please.")),
        ))
    }

    override fun act(id: String, name: String, c: PlayCmd) {
        when {
            // WRITE: your fakes so far (a draft; you're not done). DONE: your fakes, and you're done.
            (c.action == PlayAction.WRITE || c.action == PlayAction.DONE) && s.phase == PlayPhase.WRITE -> {
                val given = c.texts ?: listOfNotNull(c.text)
                val texts = qs.indices.map { i -> given.getOrNull(i)?.trim()?.replace(Regex("\\s+"), " ")?.take(60).orEmpty() }
                joinIn(id, name)
                lies[id] = texts
                val honest = qs.indices.filter { i -> texts[i].isNotEmpty() && isTruth(texts[i], qs[i]) }
                val ready = c.action == PlayAction.DONE && honest.isEmpty() && texts.all { it.isNotEmpty() }
                if (ready) done += id else done -= id
                if (honest.isNotEmpty() && c.action == PlayAction.DONE) honest.forEach { _ -> bump(id, "honest") }
                r.secret(id, PlaySecret(s.gameId, drafts = texts, bad = honest, note = when {
                    honest.size == 1 && qs.size > 1 -> "Your answer to question ${honest[0] + 1} is actually the real answer! Write a fake one."
                    honest.isNotEmpty() -> "That's actually the real answer! Write a fake one."
                    c.action == PlayAction.DONE && !ready -> "Write an answer for each question first."
                    else -> ""
                }))
                val acted = done.toList()
                if (acted != s.acted) set(s.copy(acted = acted))
                if (allDone(done)) choices()
            }
            c.action == PlayAction.PICK && s.phase == PlayPhase.PICK -> {
                val i = c.pick ?: return
                if (i !in s.options.indices || id in votes || id in authors[i]) return
                joinIn(id, name)
                votes[id] = i
                set(s.copy(acted = s.acted + id))
                if (allDone(votes.keys)) reveal()
            }
        }
    }

    /** The options for this step's question: the truth, everyone's fake, and the house's own if there are too few. */
    private fun choices() {
        val cur = qs.getOrNull(step) ?: return
        votes.clear()
        val written = lies.mapNotNull { (id, texts) -> texts.getOrNull(step)?.takeIf { it.isNotEmpty() && !isTruth(it, cur) }?.let { id to it } }
        val opts = LinkedHashMap<String, Pair<String, MutableList<String>>>()
        opts[norm(cur.a)] = cur.a to mutableListOf()
        // The same fake twice is one option, by both.
        written.forEach { (id, text) -> opts.getOrPut(norm(text)) { text to mutableListOf() }.second += id }
        for (w in cur.w.shuffled(random)) {
            if (opts.size >= maxOf(4, minOf(8, written.size + 2))) break
            opts.getOrPut(norm(w)) { w to mutableListOf(HOUSE) }
        }
        val shuffled = opts.values.shuffled(random)
        truth = shuffled.indexOfFirst { norm(it.first) == norm(cur.a) }
        authors = shuffled.map { it.second.toList() }
        set(phase(PlayPhase.PICK, 25_000, s.copy(step = step, prompt = cur.q, hint = cur.c, options = shuffled.map { it.first },
            answer = -1, authors = emptyList(), picks = emptyMap(), gained = emptyMap(), quip = "")))
        // Everyone learns which ones are theirs (so they can't pick them), nobody else's.
        lies.keys.forEach { id -> r.secret(id, PlaySecret(s.gameId, own = authors.indices.filter { id in authors[it] })) }
    }

    private fun reveal() {
        val gained = HashMap<String, Int>()
        votes.forEach { (id, i) ->
            if (i == truth) { gained.merge(id, 200, Int::plus); bump(id, "truth") }
            else {
                bump(id, "fell")
                authors[i].filter { it != HOUSE }.forEach { a -> gained.merge(a, 100, Int::plus); bump(a, "fooled") }
            }
        }
        val fooledMost = authors.indices.filter { it != truth && authors[it].none { a -> a == HOUSE } }
            .maxByOrNull { i -> votes.values.count { it == i } }
        val n = fooledMost?.let { i -> votes.values.count { it == i } } ?: 0
        val found = votes.values.count { it == truth }
        val quip = when {
            votes.isEmpty() -> pick("Nobody picked. The truth remains a mystery.", "No votes. Fine. Keep your secrets.")
            fooledMost != null && n >= 2 -> "${authors[fooledMost].joinToString(" and ") { name(it) }} fooled $n people with \"${s.options[fooledMost]}\"."
            found == votes.size && votes.size > 1 -> pick("Everyone found the truth. Terrible liars, all of you.", "Nobody fell for anything. Try harder.")
            found == 0 -> pick("Nobody found the truth. The lies win.", "Not one of you found it. Beautiful.")
            else -> pick("$found found the truth.", "The truth was \"${s.options[truth]}\". $found of you knew.")
        }
        set(phase(PlayPhase.REVEAL, 8_000, s.copy(answer = truth, authors = authors, picks = votes.toMap(), gained = gained,
            scores = addScores(gained), quip = quip)))
    }

    override fun timeUp() = when (s.phase) {
        PlayPhase.WRITE -> choices() // whatever they'd written counts
        PlayPhase.PICK -> reveal()
        else -> when {
            step + 1 < qs.size -> { step++; choices() }
            s.round < s.rounds -> ask(s.round + 1)
            else -> finish()
        }
    }

    override fun awards(winners: List<String>) = Prizes(winners).run {
        winners.forEach { give(it, "Champion", "${s.scores[it]} points.", "TROPHY", gold = true) }
        most("fooled")?.let { give(it, "Master fibber", "Fooled ${stat(it, "fooled")} people. Should we be worried?", "SMUG") }
        most("truth")?.let { give(it, "Truth seeker", "Found the truth ${stat(it, "truth")} times.", "POINT") }
        most("fell")?.let { give(it, "Gullible", "Fell for ${stat(it, "fell")} lies. Wanted to believe.", "FACEPALM") }
        most("honest")?.let { give(it, "Accidentally honest", "Tried to lie and wrote the truth.", "SHRUG") }
        rest()
    }

    companion object {
        /** Options the house wrote. */
        const val HOUSE = "~house"
        const val PER_ROUND = 3
        fun norm(s: String) = s.lowercase().trim().replace(Regex("^(the|an|a)\\s+"), "").replace(Regex("[^\\p{L}\\p{N}]"), "")

        /**
         * Whether a fake is really the true answer: the same once case, spaces, punctuation and a leading "the"/"a"
         * are set aside, one slip of a letter away (for longer answers), or the answer with a word or two around it.
         */
        fun isTruth(text: String, q: TriviaQuestion): Boolean {
            val t = norm(text); val a = norm(q.a)
            if (t.isEmpty() || a.isEmpty()) return false
            if (t == a) return true
            if (a.length >= 5 && kotlin.math.abs(t.length - a.length) <= 1 && slips(t, a) <= 1) return true
            return a.length >= 4 && t.contains(a) && t.length <= a.length + 8
        }

        /** Edit distance, for short strings. */
        private fun slips(x: String, y: String): Int {
            var prev = IntArray(y.length + 1) { it }
            for (i in 1..x.length) {
                val cur = IntArray(y.length + 1); cur[0] = i
                for (j in 1..y.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1)
                prev = cur
            }
            return prev[y.length]
        }
    }
}

// ------------------------------------------------------------------ Sketchy: draw it, guess it

internal class Sketchy(r: PlayRunner, d: PlayDecks, private val drawMs: Long, hard: Boolean = false) : PlayEngine(r) {
    override val defaultRounds = 1
    private val words = ArrayDeque((if (hard && d.hardWords.isNotEmpty()) d.hardWords else d.words).shuffled(r.random))
    private val order = mutableListOf<String>()
    private var turn = 0
    private var choices: List<String> = emptyList()
    private var word = ""
    private val guessed = LinkedHashMap<String, Int>()
    private var shown = HashSet<Int>()
    private val feed = mutableListOf<FeedLine>()

    /** [PlayState.rounds] is how many times everyone draws; [PlayState.round] counts turns. */
    override fun begin() {
        order += here().shuffled(random)
        next()
    }

    private fun turns() = order.size * s.rounds

    private fun next() {
        // The next artist who's still here.
        var tries = 0
        var artist: String
        do {
            turn++; tries++
            if (turn > turns()) return finish()
            artist = order[(turn - 1) % order.size]
        } while (artist !in here() && tries <= order.size)
        if (artist !in here()) return finish()
        choices = List(3) { words.removeFirstOrNull() ?: "cat" }.distinct()
        word = ""
        guessed.clear(); feed.clear(); shown = HashSet()
        r.clearInk(turn)
        set(phase(PlayPhase.CHOOSE, 12_000, s.copy(round = turn, lead = artist, hint = "", feed = emptyList(), gained = emptyMap(), result = "",
            quip = "${name(artist)} is picking something to draw.")))
        r.secret(artist, PlaySecret(s.gameId, words = choices))
    }

    private fun draw(w: String) {
        word = w
        set(phase(PlayPhase.DRAW, drawMs, s.copy(hint = mask(), quip = "")))
        r.secret(s.lead, PlaySecret(s.gameId, word = w))
    }

    private fun mask() = word.mapIndexed { i, ch -> if (!ch.isLetterOrDigit() || i in shown) ch.toString() else "_" }.joinToString(" ")

    override fun pulse() {
        if (s.phase != PlayPhase.DRAW || s.phaseMs == 0L) return
        val gone = 1 - (s.deadlineMeshNs - now()).toDouble() / (s.phaseMs * 1_000_000)
        val letters = word.indices.filter { word[it].isLetterOrDigit() }
        val want = when { gone >= 0.75 -> 2; gone >= 0.5 -> 1; else -> 0 }.coerceAtMost((letters.size - 1) / 2)
        if (shown.size < want) {
            letters.filter { it !in shown }.randomOrNull(random)?.let { shown += it }
            set(s.copy(hint = mask()))
        }
    }

    override fun mayDraw(id: String) = s.phase == PlayPhase.DRAW && id == s.lead

    override fun act(id: String, name: String, c: PlayCmd) {
        when {
            c.action == PlayAction.PICK && s.phase == PlayPhase.CHOOSE && id == s.lead -> choices.getOrNull(c.pick ?: -1)?.let(::draw)
            c.action == PlayAction.GUESS && s.phase == PlayPhase.DRAW && id != s.lead && id !in guessed -> {
                val text = c.text?.trim()?.take(40) ?: return
                if (text.isEmpty()) return
                joinIn(id, name)
                when {
                    same(text, word) -> {
                        val ms = (s.phaseMs - (s.deadlineMeshNs - now()) / 1_000_000).toInt().coerceAtLeast(0)
                        guessed[id] = ms
                        val left = ((s.deadlineMeshNs - now()).toDouble() / (s.phaseMs * 1_000_000)).coerceIn(0.0, 1.0)
                        val pts = ((50 + 150 * left) / 10).toInt() * 10
                        bump(id, "right"); bump(s.lead, "guessedBy")
                        val gained = s.gained + (id to pts) + (s.lead to ((s.gained[s.lead] ?: 0) + 50))
                        feed += FeedLine(id, "got it!", "right")
                        set(s.copy(acted = s.acted + id, gained = gained, scores = addScores(mapOf(id to pts, s.lead to 50)), feed = feed.takeLast(12)))
                        if (allDone(guessed.keys, except = s.lead)) reveal()
                    }
                    close(text, word) -> { feed += FeedLine(id, "is close", "close"); set(s.copy(feed = feed.takeLast(12))) }
                    else -> { bump(id, "wrong"); feed += FeedLine(id, text, "guess"); set(s.copy(feed = feed.takeLast(12))) }
                }
            }
        }
    }

    private fun reveal() {
        val n = guessed.size
        val artist = name(s.lead)
        val quip = when {
            n == 0 -> pick("Nobody got it. $artist, we need to talk about your art.", "Zero guesses. A misunderstood genius.")
            allDone(guessed.keys, except = s.lead) -> pick("Everyone got it. $artist, frame that.", "A clean sweep. $artist, take a bow.")
            else -> pick("$n got it.", "$n of you saw it. The rest saw… something.")
        }
        set(phase(PlayPhase.REVEAL, 6_000, s.copy(hint = word, result = word, quip = quip)))
    }

    override fun timeUp() = when (s.phase) {
        PlayPhase.CHOOSE -> draw(choices.random(random))
        PlayPhase.DRAW -> reveal()
        else -> next()
    }

    override fun joined(id: String, name: String) {
        if (id !in order) order += id
        joinIn(id, name)
    }

    override fun awards(winners: List<String>) = Prizes(winners).run {
        winners.forEach { give(it, "Champion", "${s.scores[it]} points.", "TROPHY", gold = true) }
        most("guessedBy")?.let { give(it, "Picasso", "${stat(it, "guessedBy")} people got their drawings.", "CHEER") }
        most("right")?.let { give(it, "Mind reader", "Guessed ${stat(it, "right")} drawings.", "POINT") }
        most("wrong", min = 3)?.let { give(it, "Wild guesser", "${stat(it, "wrong")} wrong guesses, all with confidence.", "SHRUG") }
        rest()
    }

    companion object {
        /** Lower case, no accents ("deja vu" is "déjà vu"), no leading "the"/"a"/"an", letters and digits only. */
        private fun clean(s: String) = java.text.Normalizer.normalize(s.lowercase().trim(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").replace(Regex("^(the|an|a)\\s+"), "").replace(Regex("[^\\p{L}\\p{N}]"), "")
        fun same(guess: String, word: String): Boolean {
            val g = clean(guess); val w = clean(word)
            return g == w || g == w + "s" || g == w + "es" || g + "s" == w
        }
        fun close(guess: String, word: String): Boolean {
            val g = clean(guess); val w = clean(word)
            if (w.length < 4) return false
            return distance(g, w) <= if (w.length >= 8) 2 else 1
        }
        private fun distance(a: String, b: String): Int {
            val d = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                var prev = d[0]; d[0] = i
                for (j in 1..b.length) {
                    val t = d[j]
                    d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                    prev = t
                }
            }
            return d[b.length]
        }
    }
}

// ------------------------------------------------------------------ Spyfail: one of you is the spy

internal class Spyfail(r: PlayRunner, d: PlayDecks, private val talkMs: Long) : PlayEngine(r) {
    override val defaultRounds = 3
    private val places = d.places
    private val unused = ArrayDeque(places.shuffled(r.random))
    private var spy = ""
    private var place: Place? = null
    private val called = HashSet<String>()
    private val votes = HashMap<String, Int>()
    private var voted = false

    override fun begin() = round(1)

    private fun round(n: Int) {
        val people = here()
        if (people.size < 3 || places.isEmpty()) return finish()
        val p = unused.removeFirstOrNull() ?: places.random(random)
        place = p
        spy = people.random(random)
        called.clear(); votes.clear(); voted = false
        people.forEach { players += it; deal(it) }
        val first = people.filter { it != spy }.random(random)
        set(phase(PlayPhase.TALK, talkMs, s.copy(round = n, options = people, list = places.map { it.place }.sorted(), lead = "", hint = "",
            result = "", picks = emptyMap(), counts = emptyMap(), gained = emptyMap(),
            quip = "${name(first)} asks first: pick someone and ask them a question about the place.")))
    }

    private fun deal(id: String) {
        val p = place ?: return
        if (id == spy) r.secret(id, PlaySecret(s.gameId, spy = true))
        else r.secret(id, PlaySecret(s.gameId, place = p.place, role = p.roles.randomOrNull(random) ?: ""))
    }

    override fun act(id: String, name: String, c: PlayCmd) {
        when {
            c.action == PlayAction.ACCUSE && s.phase == PlayPhase.TALK && id !in called -> {
                joinIn(id, name); called += id; bump(id, "called")
                vote("${name(id)} called a vote. Who's the spy?")
            }
            c.action == PlayAction.PICK && s.phase == PlayPhase.PICK && id !in votes -> {
                val i = c.pick ?: return
                if (i !in s.options.indices) return
                joinIn(id, name)
                votes[id] = i
                set(s.copy(acted = s.acted + id))
                if (allDone(votes.keys)) count()
            }
            c.action == PlayAction.GUESS && id == spy && (s.phase == PlayPhase.TALK || s.phase == PlayPhase.LAST) -> {
                val guess = s.list.getOrNull(c.pick ?: -1) ?: return
                val right = guess == place?.place
                if (s.phase == PlayPhase.TALK) end(spyWins = right, how = if (right) "guessed" else "misguessed", guess = guess)
                else end(spyWins = right, how = if (right) "escaped" else "caught", guess = guess)
            }
        }
    }

    private fun vote(quip: String) {
        votes.clear(); voted = true
        val people = here()
        set(phase(PlayPhase.PICK, 30_000, s.copy(options = people, quip = quip)))
    }

    private fun count() {
        val counts = votes.values.groupingBy { s.options[it] }.eachCount()
        val top = counts.values.maxOrNull()
        val suspects = counts.filterValues { it == top }.keys
        counts.forEach { (id, n) -> if (id != spy) bump(id, "suspected", n) }
        votes.forEach { (id, i) -> if (s.options[i] == spy && id != spy) bump(id, "detective") }
        if (suspects.size == 1 && suspects.first() == spy) {
            set(phase(PlayPhase.LAST, 30_000, s.copy(picks = votes.toMap(), counts = counts, lead = spy,
                quip = "Caught! ${name(spy)} is the spy. One last chance: where are we?")))
        } else end(spyWins = true, how = if (suspects.size > 1) "tie" else "wrong", suspect = suspects.firstOrNull())
    }

    private fun end(spyWins: Boolean, how: String, guess: String? = null, suspect: String? = null) {
        val p = place?.place ?: ""
        val spyName = name(spy)
        val agents = here().filter { it != spy } + players.filter { it != spy && it !in here() }
        val gained = if (spyWins) mapOf(spy to if (how == "guessed") 3 else 2)
            else agents.associateWith { id -> 1 + if (voted && votes[id]?.let { s.options.getOrNull(it) } == spy) 1 else 0 }
        if (spyWins) bump(spy, "escaped")
        val result = when (how) {
            "guessed" -> "$spyName was the spy, and worked out the place: $p."
            "misguessed" -> "$spyName was the spy and guessed $guess. It was $p."
            "escaped" -> "Caught, but $spyName guessed the place ($p). The spy wins."
            "caught" -> "Caught! $spyName was the spy${if (guess != null) " and guessed $guess" else ""}. It was $p."
            "tie" -> "A tie, so nobody was caught. $spyName was the spy all along."
            else -> "Wrong person${suspect?.let { ": ${name(it)} is innocent" } ?: ""}. $spyName was the spy all along."
        }
        val quip = if (spyWins) pick("The spy wins. Trust no one.", "Smooth. Very smooth.", "The spy walks away whistling.")
            else pick("The agents win. Nice work, everyone. Except the spy.", "Spy caught. Justice!", "Busted.")
        set(phase(PlayPhase.REVEAL, 10_000, s.copy(lead = spy, hint = p, result = result, picks = votes.toMap(), gained = gained,
            scores = addScores(gained), quip = quip)))
    }

    override fun timeUp() = when (s.phase) {
        PlayPhase.TALK -> vote("Time's up. Who's the spy?")
        PlayPhase.PICK -> count()
        PlayPhase.LAST -> end(spyWins = false, how = "caught")
        else -> if (s.round < s.rounds) round(s.round + 1) else finish()
    }

    override fun joined(id: String, name: String) {
        joinIn(id, name)
        if (s.phase != PlayPhase.REVEAL && r.secretOf(id) == null) deal(id) // late: an agent, who knows the place
    }

    override fun awards(winners: List<String>) = Prizes(winners).run {
        winners.forEach { give(it, "Champion", "${s.scores[it]} points.", "TROPHY", gold = true) }
        most("escaped")?.let { give(it, "Master of disguise", "Got away with it ${stat(it, "escaped")} times.", "SMUG") }
        most("detective")?.let { give(it, "Detective", "Voted for the spy ${stat(it, "detective")} times.", "POINT") }
        most("suspected")?.let { give(it, "Looked guilty", "${stat(it, "suspected")} votes, and innocent every time.", "FACEPALM") }
        most("called")?.let { give(it, "Paranoid", "Called ${stat(it, "called")} votes.", "THINK") }
        rest()
    }
}

// ------------------------------------------------------------------ Crimes Against Productivity: fill in the blank

internal class Cards(r: PlayRunner, d: PlayDecks, spicy: Boolean) : PlayEngine(r) {
    override val defaultRounds = 10
    private val deck = if (spicy) d.cards.spicy else d.cards.clean
    private val whites = ArrayDeque(deck.white.shuffled(r.random))
    private val blacks = ArrayDeque(deck.black.filter { it.pick in 1..2 }.shuffled(r.random))
    private val discards = mutableListOf<String>()
    private val hands = HashMap<String, MutableList<String>>()
    private val order = mutableListOf<String>()
    private var judgeAt = -1
    private val played = LinkedHashMap<String, List<String>>()
    private val playedAt = HashMap<String, Long>()
    private var shownBy: List<String> = emptyList()

    override fun begin() {
        here().shuffled(random).forEach { order += it; players += it; deal(it) }
        round(1)
    }

    private fun draw(): String? {
        if (whites.isEmpty()) { whites += discards.shuffled(random); discards.clear() }
        return whites.removeFirstOrNull()
    }

    private fun deal(id: String) {
        val hand = hands.getOrPut(id) { mutableListOf() }
        while (hand.size < HAND) hand += draw() ?: break
        r.secret(id, PlaySecret(s.gameId, hand = hand.toList()))
    }

    private fun round(n: Int) {
        val people = here()
        if (people.size < 3) return finish(quip = "Not enough criminals left. Game over.")
        var tries = 0
        do { judgeAt = (judgeAt + 1) % order.size; tries++ } while (order[judgeAt] !in people && tries <= order.size)
        val judge = order[judgeAt]
        val card = blacks.removeFirstOrNull() ?: return finish()
        played.clear(); playedAt.clear()
        set(phase(PlayPhase.PLAY, 60_000, s.copy(round = n, lead = judge, prompt = card.text, need = card.pick, options = emptyList(),
            authors = emptyList(), answer = -1, gained = emptyMap(), result = "",
            quip = "${name(judge)} is the judge. Everyone else, play your ${if (card.pick == 2) "two best cards" else "best card"}.")))
    }

    override fun act(id: String, name: String, c: PlayCmd) {
        when {
            c.action == PlayAction.PLAY && s.phase == PlayPhase.PLAY && id != s.lead && id !in played -> {
                val hand = hands[id] ?: return
                val cards = c.texts ?: return
                if (cards.size != s.need || cards.toSet().size != cards.size || !hand.containsAll(cards)) return
                joinIn(id, name)
                played[id] = cards
                playedAt[id] = now()
                bump(id, "played"); bump(id, "playMs", ((now() - (s.deadlineMeshNs - s.phaseMs * 1_000_000)) / 1_000_000).toInt())
                set(s.copy(acted = s.acted + id))
                if (allDone(played.keys, except = s.lead)) judging()
            }
            c.action == PlayAction.PICK && s.phase == PlayPhase.JUDGE && id == s.lead -> {
                val i = c.pick ?: return
                if (i in s.options.indices) winner(i, random = false)
            }
        }
    }

    private fun judging() {
        if (played.isEmpty()) {
            set(s.copy(quip = "Nobody played anything. The judge is unimpressed."))
            return if (s.round < s.rounds) round(s.round + 1) else finish()
        }
        val entries = played.entries.shuffled(random)
        shownBy = entries.map { it.key }
        entries.forEach { (id, cards) -> hands[id]?.removeAll(cards); discards += cards }
        set(phase(PlayPhase.JUDGE, 45_000, s.copy(options = entries.map { it.value.joinToString("\n") },
            quip = "${name(s.lead)}, pick the one you like best.")))
    }

    private fun winner(i: Int, random: Boolean) {
        val who = shownBy[i]
        bump(who, "won")
        val gained = mapOf(who to 1)
        set(phase(PlayPhase.REVEAL, 8_000, s.copy(answer = i, authors = shownBy.map { listOf(it) }, gained = gained, scores = addScores(gained),
            result = "${name(who)} wins the round.",
            quip = if (random) "The judge froze, so it was picked at random. ${name(who)} wins the round."
                else pick("${name(who)} takes the round.", "A point for ${name(who)}. The judge has spoken.", "${name(who)} wins this one. Nobody else is proud of them."))))
        shownBy.forEach(::deal)
    }

    override fun timeUp() = when (s.phase) {
        PlayPhase.PLAY -> judging()
        PlayPhase.JUDGE -> winner(random.nextInt(s.options.size), random = true)
        else -> if (s.round < s.rounds) round(s.round + 1) else finish()
    }

    override fun joined(id: String, name: String) {
        joinIn(id, name)
        if (id !in order) { order += id; deal(id) }
    }

    override fun awards(winners: List<String>) = Prizes(winners).run {
        winners.forEach { give(it, "Most criminal", "${s.scores[it]} rounds won.", "TROPHY", gold = true) }
        players.filter { stat(it, "played") >= 2 }.minByOrNull { stat(it, "playMs") / stat(it, "played") }?.let {
            give(it, "Fastest hand", "Played in %.1f s on average. Didn't read the card.".format(stat(it, "playMs") / stat(it, "played") / 1000.0), "WAVE")
        }
        players.firstOrNull { stat(it, "played") >= 2 && stat(it, "won") == 0 }?.let {
            give(it, "Misunderstood", "Played ${stat(it, "played")}, won nothing. Ahead of their time.", "SHRUG")
        }
        most("won")?.let { give(it, "Repeat offender", "${stat(it, "won")} rounds won.", "SMUG") }
        rest()
    }

    companion object { const val HAND = 7 }
}

// ------------------------------------------------------------------ Bingeo: movie bingo while you watch

internal class Bingeo(r: PlayRunner, d: PlayDecks) : PlayEngine(r) {
    override val defaultRounds = 1
    private val squares = d.bingeo
    private val cards = HashMap<String, List<String>>()
    private val marked = HashMap<String, MutableSet<Int>>()
    private val feed = mutableListOf<FeedLine>()

    override fun begin() {
        here().forEach { players += it; deal(it) }
        set(phase(PlayPhase.PLAY, 0, s.copy(round = 1, rounds = 1,
            quip = pick("Watch, and mark a square when it happens. Five in a row wins.", "Eyes on the screen. Five in a row, then shout it.",
                "Bingeo! Mark what you see. Honesty optional, but encouraged."))))
    }

    private fun deal(id: String) {
        val picks = squares.shuffled(random).take(24).toMutableList()
        picks.add(FREE, "Free")
        cards[id] = picks
        marked[id] = mutableSetOf(FREE)
        r.secret(id, PlaySecret(s.gameId, card = picks, marked = listOf(FREE)))
    }

    override fun act(id: String, name: String, c: PlayCmd) {
        if (c.action != PlayAction.MARK || s.phase != PlayPhase.PLAY) return
        val card = cards[id] ?: return
        val i = c.pick ?: return
        if (i !in card.indices || i == FREE) return
        joinIn(id, name)
        val m = marked.getOrPut(id) { mutableSetOf(FREE) }
        val on = i !in m
        if (on) { m += i; bump(id, "marks") } else m -= i
        r.secret(id, PlaySecret(s.gameId, card = card, marked = m.sorted()))
        if (on) feed += FeedLine(id, card[i], "mark")
        val best = bestLine(m)
        set(s.copy(marks = s.marks + (id to m.size - 1), best = s.best + (id to best), feed = feed.takeLast(8)))
        if (best == 5) finish(winners = listOf(id), quip = pick("Bingeo! ${name(id)} got five in a row.", "${name(id)} calls Bingeo! Somebody check their card. (Don't.)",
            "Five in a row for ${name(id)}. The video can carry on without the rest of you."))
    }

    override fun timeUp() {}

    override fun joined(id: String, name: String) {
        joinIn(id, name)
        if (id !in cards) deal(id)
    }

    override fun awards(winners: List<String>) = Prizes(winners).run {
        winners.forEach { give(it, "Bingeo!", "Five in a row. Eyes like a hawk.", "TROPHY", gold = true) }
        players.firstOrNull { it !in winners && (s.best[it] ?: 0) == 4 }?.let { give(it, "So close", "One square away. Agony.", "FACEPALM") }
        most("marks")?.let { give(it, "Eagle eye", "Marked ${stat(it, "marks")} squares.", "POINT") }
        players.filter { it in s.marks }.minByOrNull { s.marks[it] ?: 0 }?.let { give(it, "Actually watching", "Marked only ${s.marks[it]}. Was busy enjoying the video.", "THINK") }
        rest()
    }

    companion object {
        const val FREE = 12
        private val LINES: List<List<Int>> = buildList {
            for (i in 0..4) { add((0..4).map { i * 5 + it }); add((0..4).map { it * 5 + i }) }
            add((0..4).map { it * 6 }); add((0..4).map { (it + 1) * 4 })
        }
        fun bestLine(m: Set<Int>) = LINES.maxOf { line -> line.count { it in m } }
    }
}

// ------------------------------------------------------------------ Pinpointless: find the city on a bare globe

internal class Pinpointless(r: PlayRunner, d: PlayDecks) : PlayEngine(r) {
    override val defaultRounds = 5
    // One city per country in a game, so it isn't three American cities in a row.
    private val cities = ArrayDeque(d.cities.shuffled(r.random).distinctBy { it.country })
    private var city: City? = null
    /** Where each pin is now (moved as often as you like), and who's locked in. */
    private val pins = LinkedHashMap<String, List<Double>>()
    private val locked = LinkedHashSet<String>()
    private val bestKm = HashMap<String, Int>()
    private val worstKm = HashMap<String, Int>()

    override fun begin() = ask(1)

    private fun ask(round: Int) {
        val c = cities.removeFirstOrNull() ?: return finish()
        city = c
        pins.clear(); locked.clear()
        set(phase(PlayPhase.PICK, PLACE_MS, s.copy(round = round, prompt = c.city, hint = c.country, spot = emptyList(), pins = emptyMap(),
            km = emptyMap(), picks = emptyMap(), gained = emptyMap(), result = "",
            quip = if (round == 1) pick("Find it on the globe. No borders, no labels, no excuses.", "Drop a pin. Closer is better. Obviously.",
                "Spin the globe, tap the spot. Geography teachers are watching.") else "")))
    }

    override fun act(id: String, name: String, c: PlayCmd) {
        if ((c.action != PlayAction.PLACE && c.action != PlayAction.DONE) || s.phase != PlayPhase.PICK || id in locked) return
        val at = c.at ?: return
        if (at.size != 2 || at.any { it.isNaN() } || at[0] !in -90.0..90.0 || at[1] !in -540.0..540.0) return
        joinIn(id, name)
        pins[id] = listOf(at[0], ((at[1] + 540) % 360) - 180)
        if (c.action == PlayAction.DONE) {
            locked += id
            bump(id, "locks"); bump(id, "lockMs", (s.phaseMs - (s.deadlineMeshNs - now()) / 1_000_000).toInt().coerceAtLeast(0))
            set(s.copy(acted = locked.toList()))
            if (allDone(locked)) reveal()
        }
    }

    private fun reveal() {
        val c = city ?: return
        val km = pins.mapValues { (_, p) -> distanceKm(p[0], p[1], c.lat, c.lon).toInt() }
        val gained = km.mapValues { (_, k) -> points(k) }
        km.forEach { (id, k) ->
            bestKm.merge(id, k, ::minOf); worstKm.merge(id, k, ::maxOf)
            if (k <= BULLSEYE_KM) bump(id, "bullseye")
        }
        here().filter { it in players && it !in pins }.forEach { bump(it, "nopin") }
        val closest = km.minByOrNull { it.value }
        val place = "${c.city}, ${c.country}"
        val quip = when {
            closest == null -> pick("No pins at all. $place remains undiscovered.", "Nobody even guessed. $place is offended.")
            closest.value <= BULLSEYE_KM -> pick("Bullseye! ${name(closest.key)} was ${km(closest.value)} from $place.",
                "${name(closest.key)} practically lives there: ${km(closest.value)} off.")
            km.values.all { it > 3000 } -> pick("Nobody came within 3,000 km of $place. Bold strategy.", "Everyone missed $place by a continent or so.")
            km.size > 1 -> pick("${name(closest.key)} came closest: ${km(closest.value)} from $place.",
                "Closest was ${name(closest.key)}, ${km(closest.value)} off.")
            else -> "${km(closest.value)} from $place."
        }
        set(phase(PlayPhase.REVEAL, REVEAL_MS, s.copy(spot = listOf(c.lat, c.lon), pins = pins.toMap(), km = km, gained = gained,
            scores = addScores(gained), result = place, quip = quip)))
    }

    override fun timeUp() = when (s.phase) {
        PlayPhase.PICK -> reveal() // wherever the pins are counts
        else -> if (s.round < s.rounds) ask(s.round + 1) else finish()
    }

    override fun awards(winners: List<String>) = Prizes(winners).run {
        winners.forEach { give(it, "Cartographer", "${s.scores[it]} points.", "TROPHY", gold = true) }
        players.filter { it in bestKm }.minByOrNull { bestKm.getValue(it) }?.let { give(it, "Bullseye", "Best guess: ${km(bestKm.getValue(it))} off.", "POINT") }
        players.filter { stat(it, "locks") >= 2 }.minByOrNull { stat(it, "lockMs") / stat(it, "locks") }?.let {
            give(it, "Quick draw", "Locked in after %.1f s on average.".format(stat(it, "lockMs") / stat(it, "locks") / 1000.0), "WAVE")
        }
        players.filter { (worstKm[it] ?: 0) >= 5000 }.maxByOrNull { worstKm.getValue(it) }?.let {
            give(it, "Scenic route", "Missed by ${km(worstKm.getValue(it))} once. Took the long way.", "SHRUG")
        }
        most("nopin")?.let { give(it, "Lost", "No pin ${stat(it, "nopin")} times. Still looking.", "THINK") }
        rest()
    }

    companion object {
        const val PLACE_MS = 20_000L
        const val REVEAL_MS = 8_000L
        const val BULLSEYE_KM = 50

        /** 100 within 25 km, falling away with distance: about 50 at 1,000 km, 14 at 3,000, nothing past 10,000. */
        fun points(km: Int): Int = if (km <= 25) 100 else (100 * kotlin.math.exp(-(km - 25) / 1500.0)).toInt()

        /** Great-circle distance, on a round Earth. */
        fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
            val dp = p2 - p1; val dl = Math.toRadians(lon2 - lon1)
            val h = kotlin.math.sin(dp / 2).let { it * it } + kotlin.math.cos(p1) * kotlin.math.cos(p2) * kotlin.math.sin(dl / 2).let { it * it }
            return 2 * 6371.0 * kotlin.math.asin(kotlin.math.sqrt(h.coerceIn(0.0, 1.0)))
        }

        fun km(k: Int) = String.format(java.util.Locale.US, "%,d km", k)
    }
}

// ------------------------------------------------------------------ Red Flags: whose flag is it?

internal class RedFlags(r: PlayRunner, d: PlayDecks) : PlayEngine(r) {
    override val defaultRounds = 10
    private val flags = d.flags
    private val byCode = flags.associateBy { it.code }
    private val deck = ArrayDeque(flags.shuffled(r.random))
    private var flag: Flag? = null
    private val answers = LinkedHashMap<String, Int>()
    private val times = HashMap<String, Int>()
    private val earned = HashMap<String, Int>()
    private var truth = -1

    override fun begin() = ask(1)

    /** Three wrong answers that make you think: flags that look like it, and one from the same part of the world. */
    internal fun wrong(f: Flag): List<Flag> {
        val out = LinkedHashSet<Flag>()
        val alike = f.alike.mapNotNull { byCode[it] }
        out += alike.take(5).shuffled(random).take(2)
        flags.filter { it.region == f.region && it != f && it !in out }.randomOrNull(random)?.let { out += it }
        for (x in alike + flags.shuffled(random)) { if (out.size >= 3) break; if (x != f) out += x }
        return out.take(3)
    }

    private fun ask(round: Int) {
        val f = deck.removeFirstOrNull() ?: return finish()
        flag = f
        answers.clear(); times.clear(); earned.clear()
        val options = (wrong(f) + f).shuffled(random)
        truth = options.indexOf(f)
        set(phase(PlayPhase.PICK, PICK_MS, s.copy(round = round, prompt = f.code, options = options.map { it.name }, answer = -1, picks = emptyMap(),
            counts = emptyMap(), gained = emptyMap(), result = "",
            quip = if (round == 1) pick("Whose flag is it? Ten seconds. Quick answers score more.", "Name that flag. No pressure. (Ten seconds of pressure.)",
                "Red Flags: spot them early.") else "")))
    }

    override fun act(id: String, name: String, c: PlayCmd) {
        if (c.action != PlayAction.PICK || s.phase != PlayPhase.PICK || id in answers) return
        val i = c.pick ?: return
        if (i !in s.options.indices) return
        joinIn(id, name)
        val ms = (s.phaseMs - (s.deadlineMeshNs - now()) / 1_000_000).toInt().coerceIn(0, s.phaseMs.toInt())
        answers[id] = i; times[id] = ms
        if (i == truth) {
            earned[id] = 50 + (50 * (1 - ms.toDouble() / s.phaseMs)).toInt().coerceIn(0, 50)
            bump(id, "right"); bump(id, "rightMs", ms)
        } else bump(id, "wrong")
        set(s.copy(acted = s.acted + id))
        if (allDone(answers.keys)) reveal()
    }

    private fun reveal() {
        val f = flag ?: return
        val counts = answers.values.groupingBy { "$it" }.eachCount()
        here().filter { it in players && it !in answers }.forEach { bump(it, "skipped") }
        val right = answers.filterValues { it == truth }.keys
        val fastest = right.minByOrNull { times[it] ?: Int.MAX_VALUE }
        val fooled = answers.values.filter { it != truth }.groupingBy { it }.eachCount().maxByOrNull { it.value }
        val quip = when {
            answers.isEmpty() -> pick("Nobody? That's ${f.name}. It'll get over it.", "No answers. ${f.name} waves sadly.")
            right.isEmpty() -> pick("Nobody got ${f.name}. Its embassy has been informed.", "It was ${f.name}. Not one of you. Not one.")
            right.size == answers.size && answers.size > 1 -> pick("Everyone knew ${f.name}. Show-offs.", "A clean sweep for ${f.name}.")
            fooled != null && fooled.value >= 2 -> "${fooled.value} of you went for ${s.options[fooled.key]}. It was ${f.name}."
            fastest != null && (times[fastest] ?: Int.MAX_VALUE) < 2_500 -> "%s knew it in %.1f s.".format(name(fastest), (times[fastest] ?: 0) / 1000.0)
            else -> pick("It was ${f.name}.", "${f.name}, of course. Of course.")
        }
        set(phase(PlayPhase.REVEAL, REVEAL_MS, s.copy(answer = truth, picks = answers.toMap(), counts = counts, gained = earned.toMap(),
            scores = addScores(earned), result = f.name, quip = quip)))
    }

    override fun timeUp() = when (s.phase) {
        PlayPhase.PICK -> reveal()
        else -> if (s.round < s.rounds) ask(s.round + 1) else finish()
    }

    override fun awards(winners: List<String>) = Prizes(winners).run {
        winners.forEach { give(it, "Vexillologist", "${s.scores[it]} points. Knows a flag when they see one.", "TROPHY", gold = true) }
        players.filter { stat(it, "right") >= 2 }.minByOrNull { stat(it, "rightMs") / stat(it, "right") }?.let {
            give(it, "Quick draw", "Right in %.1f s on average.".format(stat(it, "rightMs") / stat(it, "right") / 1000.0), "WAVE")
        }
        most("right")?.let { give(it, "Well travelled", "${stat(it, "right")} flags right.", "POINT") }
        most("wrong", min = 2)?.let { give(it, "Red flag", "${stat(it, "wrong")} wrong. They all look the same, honestly.", "FACEPALM") }
        most("skipped", min = 2)?.let { give(it, "Neutral", "Didn't answer ${stat(it, "skipped")} times. Very Swiss.", "SHRUG") }
        rest()
    }

    companion object {
        const val PICK_MS = 10_000L
        const val REVEAL_MS = 4_000L
    }
}
