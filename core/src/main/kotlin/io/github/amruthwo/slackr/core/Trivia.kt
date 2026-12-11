// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.random.Random

// ------------------------------------------------------------------ Trivial Dispute: trivia night (SPEC §15, phase 7)
//
// The host runs the game, as it runs the playlist: everyone answers on their own screen, and the countdown is on
// mesh time, so it ends at the same moment everywhere. Games run alongside the video; nobody has to play.

@Serializable
enum class GamePhase { VOTING, QUESTION, REVEAL, SCORES, OVER }

/** A question as everyone sees it (the answer stays with the host until the reveal). */
@Serializable
data class ShownQuestion(
    val id: String,
    val category: String,
    /** 0 easy, 1 medium, 2 hard. */
    val difficulty: Int,
    val text: String,
    val choices: List<String>,
)

/** Today's points and wins in this party (SPEC: a daily leaderboard that resets at midnight, kept per mesh). */
@Serializable
data class Daily(
    val day: String = "",
    val points: Map<String, Int> = emptyMap(),
    val wins: Map<String, Int> = emptyMap(),
    val names: Map<String, String> = emptyMap(),
)

/** The game as it stands, host → everyone. [gameId] empty: no game running (the last one's result may still show). */
@Serializable @SerialName("game")
data class GameState(
    val version: Long = 0,
    val gameId: String = "",
    val phase: GamePhase = GamePhase.OVER,
    val startedBy: String = "",
    val round: Int = 0,
    val rounds: Int = 0,
    /** Question number within the round, from 1. */
    val number: Int = 0,
    val perRound: Int = 0,
    /** VOTING: the categories on offer, and who voted for which. */
    val categories: List<String> = emptyList(),
    val votes: Map<String, String> = emptyMap(),
    /** The round's category. */
    val category: String = "",
    val question: ShownQuestion? = null,
    /** When the current phase ends, on mesh time. */
    val deadlineMeshNs: Long = 0,
    val phaseMs: Long = 0,
    /** QUESTION: who has answered (not what). */
    val answered: List<String> = emptyList(),
    /** REVEAL: the right choice, everyone's picks, and the points each got for it. */
    val correct: Int? = null,
    val picks: Map<String, Int> = emptyMap(),
    val gained: Map<String, Int> = emptyMap(),
    val scores: Map<String, Int> = emptyMap(),
    val names: Map<String, String> = emptyMap(),
    /** OVER: who won (ties share it). */
    val winners: List<String> = emptyList(),
    val daily: Daily = Daily(),
    /** Said no thanks: watching, not waited for. */
    val passed: List<String> = emptyList(),
    /** The last round, worth double. */
    val final: Boolean = false,
    /** REVEAL: right answers in a row, and how long each person took to answer (ms). */
    val streaks: Map<String, Int> = emptyMap(),
    val timesMs: Map<String, Int> = emptyMap(),
    /** The announcer's line for this moment: picked by the host, so everyone reads the same one. */
    val quip: String = "",
    /** REVEAL: who disputed this question (it changes nothing, which is the joke). */
    val disputes: List<String> = emptyList(),
    /** OVER: something for everyone. */
    val awards: List<Award> = emptyList(),
) : Msg {
    val running get() = gameId.isNotEmpty() && phase != GamePhase.OVER
}

@Serializable
/** PASS: no thanks, just watching (not waited for); JOIN: changed their mind. */
enum class GameAction { START, VOTE, ANSWER, END, DISPUTE, PASS, JOIN }

@Serializable
enum class AwardKind { CHAMPION, SHARPSHOOTER, ON_FIRE, QUICK_DRAW, SLOW_AND_STEADY, CONFIDENTLY_WRONG, LITIGATOR, SHOWED_UP }

@Serializable
data class Award(val nodeId: String, val kind: AwardKind, val title: String, val line: String)

/** Node → host. */
@Serializable @SerialName("gameCmd")
data class GameCmd(
    val action: GameAction,
    /** START. */
    val rounds: Int? = null,
    val perRound: Int? = null,
    /** VOTE. */
    val category: String? = null,
    /** ANSWER. */
    val questionId: String? = null,
    val pick: Int? = null,
) : Msg

/** One question in the bank. */
@Serializable
data class TriviaQuestion(
    val c: String,
    val d: Int,
    val q: String,
    val a: String,
    val w: List<String>,
    /** Its id, from a hash of its text (worked out when the bank is built). */
    val i: String = "",
) {
    val id: String get() = i.ifEmpty { Integer.toHexString(q.hashCode()) }
}

/** The questions that ship with the app (Open Trivia Database, CC BY-SA 4.0: see trivia/LICENSE.txt). */
object TriviaBank {
    val questions: List<TriviaQuestion> by lazy {
        val text = TriviaBank::class.java.getResourceAsStream("/trivia/questions.json")?.use { it.readBytes().toString(Charsets.UTF_8) }
        if (text == null) emptyList() else Wire.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(TriviaQuestion.serializer()), text)
    }
}

/**
 * Runs trivia night on the host: category votes, questions on a synced countdown, scores and the day's board.
 * [nowNs] is mesh time (the host's clock); [today] names the day ("2026-12-09") so the board resets at midnight.
 */
class TriviaGame(
    private val bank: () -> List<TriviaQuestion> = { TriviaBank.questions },
    private val nowNs: () -> Long,
    private val today: () -> String = { java.time.LocalDate.now().toString() },
    /** Everyone in the party: once they've all voted, the round starts without waiting out the clock. */
    private val present: () -> Collection<String> = { emptyList() },
    private val random: Random = Random.Default,
    private val voteMs: Long = 12_000,
    private val questionMs: Long = 20_000,
    private val revealMs: Long = 5_000,
    private val scoresMs: Long = 7_000,
) {
    var state = GameState()
        private set
    var onState: (GameState) -> Unit = {}

    private var questions: List<TriviaQuestion> = emptyList()
    private var current: TriviaQuestion? = null
    /** The right answer's place among the shown choices. */
    private var right = -1
    /** Asked already this session, so a second game doesn't repeat them. */
    private val asked = HashSet<String>()
    /** Everyone who has taken part this game (voted or answered): once they've all answered, the reveal comes early. */
    private val players = LinkedHashSet<String>()
    private val picks = HashMap<String, Int>()
    private val pickedAt = HashMap<String, Long>()
    /** For the awards: per player, this game. */
    private class Tally { var right = 0; var streak = 0; var best = 0; var fastest = Int.MAX_VALUE; var slowest = -1
        var fastestWrong = Int.MAX_VALUE; var disputes = 0 }
    private val tally = HashMap<String, Tally>()
    private fun tallyOf(id: String) = tally.getOrPut(id) { Tally() }
    private val say = Announcer(random)
    /** A line for chat (who disputed what). */
    var onNote: (String) -> Unit = {}

    /** Carries the day's board over (a reopened room, or another phone taking over). */
    @Synchronized fun restoreDaily(d: Daily?) {
        if (d != null && d.day == today()) state = state.copy(daily = d)
    }

    @Synchronized
    fun start(by: String, byName: String, rounds: Int, perRound: Int): Boolean {
        if (state.running || bank().isEmpty()) return false
        players.clear(); players += by
        tally.clear()
        state = GameState(
            gameId = java.util.UUID.randomUUID().toString(), startedBy = by, rounds = rounds.coerceIn(1, 10),
            perRound = perRound.coerceIn(1, 10), names = mapOf(by to byName), daily = freshDaily(),
            version = state.version,
        )
        vote(1)
        return true
    }

    @Synchronized
    fun end() {
        if (!state.running) return
        over()
    }

    /** No thanks (watching: the round doesn't wait for their vote), or joining after all. */
    @Synchronized
    fun pass(nodeId: String, name: String, out: Boolean) {
        val s = state
        if (!s.running || (out && nodeId in players) || (out == (nodeId in s.passed))) return
        set(s.copy(passed = if (out) s.passed + nodeId else s.passed - nodeId, names = s.names + (nodeId to name)))
        if (out && s.phase == GamePhase.VOTING) {
            val all = present().filter { it !in state.passed }
            if (all.isNotEmpty() && all.all { it in state.votes }) startRound()
        }
    }

    /** "I dispute this": once per question each, during the reveal. Changes nothing, and says so. */
    @Synchronized
    fun dispute(nodeId: String, name: String, questionId: String) {
        val s = state
        if (s.phase != GamePhase.REVEAL || s.question?.id != questionId || nodeId in s.disputes) return
        tallyOf(nodeId).disputes++
        set(s.copy(disputes = s.disputes + nodeId, names = s.names + (nodeId to name)))
        onNote(say.disputed(name))
    }

    @Synchronized
    fun vote(nodeId: String, name: String, category: String) {
        val s = state
        if (s.phase != GamePhase.VOTING || category !in s.categories) return
        players += nodeId
        set(s.copy(votes = s.votes + (nodeId to category), names = s.names + (nodeId to name)))
        val all = present().filter { it !in state.passed }
        if (all.isNotEmpty() && all.all { it in state.votes }) startRound()
    }

    @Synchronized
    fun answer(nodeId: String, name: String, questionId: String, pick: Int) {
        val s = state
        val q = s.question ?: return
        // A little grace past the deadline for the message's trip; one answer each, no changing it.
        if (s.phase != GamePhase.QUESTION || q.id != questionId || nodeId in picks || pick !in q.choices.indices) return
        val t = nowNs()
        if (t > s.deadlineMeshNs + GRACE_NS) return
        players += nodeId
        picks[nodeId] = pick
        pickedAt[nodeId] = t
        set(s.copy(answered = s.answered + nodeId, names = s.names + (nodeId to name)))
        if (players.all { it in picks }) reveal()
    }

    /** Moves the game on when a phase's time is up. Call it often (the host does, every 100 ms). */
    @Synchronized
    fun tick() {
        val s = state
        if (!s.running || nowNs() < s.deadlineMeshNs) return
        when (s.phase) {
            GamePhase.VOTING -> startRound()
            GamePhase.QUESTION -> reveal()
            GamePhase.REVEAL -> if (s.number < s.perRound && s.number < questions.size) ask(s.number + 1)
                else if (s.round < s.rounds) scores() else over()
            GamePhase.SCORES -> vote(s.round + 1)
            GamePhase.OVER -> {}
        }
    }

    // ------------------------------------------------------------------ phases

    private fun vote(round: Int) {
        val unasked = bank().filter { it.id !in asked }
        val enough = unasked.groupBy { it.c }.filter { it.value.size >= state.perRound }.keys.shuffled(random)
        val offer = enough.take(3) + ANYTHING
        val final = round == state.rounds && state.rounds > 1
        set(state.copy(phase = GamePhase.VOTING, round = round, number = 0, categories = offer, votes = emptyMap(),
            category = "", question = null, correct = null, picks = emptyMap(), gained = emptyMap(), answered = emptyList(),
            final = final, streaks = emptyMap(), timesMs = emptyMap(), disputes = emptyList(),
            quip = say.voting(round, final), deadlineMeshNs = nowNs() + voteMs * 1_000_000, phaseMs = voteMs))
    }

    private fun startRound() {
        val s = state
        // Most votes wins; a tie (or no votes) is settled at random.
        val counts = s.votes.values.groupingBy { it }.eachCount()
        val top = counts.values.maxOrNull()
        val category = if (top == null) s.categories.random(random) else counts.filterValues { it == top }.keys.random(random)
        val unasked = bank().filter { it.id !in asked && (category == ANYTHING || it.c == category) }
        // A bit of everything means everything evenly: take from a different category each time, not mostly from
        // whichever category has the most questions.
        val pool = if (category != ANYTHING) unasked.shuffled(random) else {
            val byCat = unasked.groupBy { it.c }.mapValues { it.value.shuffled(random).toMutableList() }
            val cats = byCat.keys.shuffled(random)
            buildList { var i = 0; while (size < s.perRound && byCat.values.any { it.isNotEmpty() }) { byCat[cats[i++ % cats.size]]!!.removeFirstOrNull()?.let { add(it) } } }
        }
        // Easier first: each round climbs from easy to hard.
        questions = pool.take(s.perRound).sortedBy { it.d }
        set(s.copy(category = category))
        if (questions.isEmpty()) over() else ask(1)
    }

    private fun ask(number: Int) {
        val q = questions[number - 1]
        asked += q.id
        current = q
        val choices = if (q.w.size == 1 && setOf(q.a, q.w[0]) == setOf("True", "False")) listOf("True", "False")
            else (q.w + q.a).shuffled(random)
        right = choices.indexOf(q.a)
        picks.clear(); pickedAt.clear()
        set(state.copy(phase = GamePhase.QUESTION, number = number,
            question = ShownQuestion(q.id, q.c, q.d, q.q, choices), answered = emptyList(), correct = null,
            picks = emptyMap(), gained = emptyMap(), timesMs = emptyMap(), disputes = emptyList(), quip = "", deadlineMeshNs = nowNs() + questionMs * 1_000_000, phaseMs = questionMs))
    }

    private fun reveal() {
        val s = state
        val q = current ?: return
        // Harder questions are worth more, and a quick right answer earns up to half as much again.
        val base = POINTS[q.d.coerceIn(0, 2)]
        val start = s.deadlineMeshNs - s.phaseMs * 1_000_000
        val times = pickedAt.mapValues { ((it.value - start) / 1_000_000).toInt().coerceAtLeast(0) }
        val gained = picks.filterValues { it == right }.mapValues { (id, _) ->
            val left = ((s.deadlineMeshNs - (pickedAt[id] ?: s.deadlineMeshNs)).toDouble() / (s.deadlineMeshNs - start)).coerceIn(0.0, 1.0)
            ((base + base / 2 * left) / 10).toInt() * 10 * (if (s.final) 2 else 1)
        }
        val scores = s.scores.toMutableMap()
        gained.forEach { (id, p) -> scores[id] = (scores[id] ?: 0) + p }
        players.forEach { scores.putIfAbsent(it, 0) }
        // Streaks and the tallies for the awards.
        for (id in players) {
            val t = tallyOf(id)
            val ms = times[id]
            when {
                id in gained -> { t.right++; t.streak++; t.best = maxOf(t.best, t.streak)
                    t.fastest = minOf(t.fastest, ms!!); t.slowest = maxOf(t.slowest, ms) }
                ms != null -> { t.streak = 0; t.fastestWrong = minOf(t.fastestWrong, ms) }
                else -> t.streak = 0
            }
        }
        val streaks = players.associateWith { tallyOf(it).streak }.filterValues { it > 0 }
        val names = s.names
        set(s.copy(phase = GamePhase.REVEAL, correct = right, picks = picks.toMap(), gained = gained, scores = scores,
            streaks = streaks, timesMs = times, quip = say.reveal(players.size, picks.size, gained, times, streaks) { names[it] ?: "Someone" },
            deadlineMeshNs = nowNs() + revealMs * 1_000_000, phaseMs = revealMs))
    }

    private fun scores() = set(state.copy(phase = GamePhase.SCORES, question = null,
        quip = say.scores(state.scores) { state.names[it] ?: "Someone" },
        deadlineMeshNs = nowNs() + scoresMs * 1_000_000, phaseMs = scoresMs))

    private fun over() {
        val s = state
        val best = s.scores.values.maxOrNull()?.takeIf { it > 0 }
        val winners = if (best == null) emptyList() else s.scores.filterValues { it == best }.keys.toList()
        val d = freshDaily()
        val points = d.points.toMutableMap(); val wins = d.wins.toMutableMap()
        s.scores.forEach { (id, p) -> points[id] = (points[id] ?: 0) + p }
        winners.forEach { wins[it] = (wins[it] ?: 0) + 1 }
        val name = { id: String -> s.names[id] ?: "Someone" }
        set(s.copy(phase = GamePhase.OVER, question = null, winners = winners, deadlineMeshNs = 0, phaseMs = 0,
            awards = awards(s, winners), quip = say.over(winners.map(name), best ?: 0),
            daily = d.copy(points = points, wins = wins, names = d.names + s.names)))
        current = null
    }

    /** Something for everyone who played: the best of each, then a consolation for anyone left. */
    private fun awards(s: GameState, winners: List<String>): List<Award> {
        val out = mutableListOf<Award>()
        val got = HashSet<String>()
        fun give(id: String?, kind: AwardKind, title: String, line: String) {
            if (id == null) return
            out += Award(id, kind, title, line); got += id
        }
        val played = players.filter { it in s.scores || it in tally }
        winners.forEach { give(it, AwardKind.CHAMPION, "Champion", "${s.scores[it]} points. Insufferable, probably.") }
        fun best(sel: (Tally) -> Int, ok: (Int) -> Boolean, lowest: Boolean = false): String? {
            val cands = played.filter { it !in got && ok(sel(tallyOf(it))) }
            return if (lowest) cands.minByOrNull { sel(tallyOf(it)) } else cands.maxByOrNull { sel(tallyOf(it)) }
        }
        best({ it.best }, { it >= 3 })?.let { give(it, AwardKind.ON_FIRE, "On fire", "${tallyOf(it).best} right in a row.") }
        best({ it.right }, { it > 0 })?.let { give(it, AwardKind.SHARPSHOOTER, "Sharpshooter", "${tallyOf(it).right} right answers.") }
        best({ it.fastest }, { it < Int.MAX_VALUE }, lowest = true)?.let {
            give(it, AwardKind.QUICK_DRAW, "Quick draw", "Right in %.1f s.".format(tallyOf(it).fastest / 1000.0)) }
        best({ it.fastestWrong }, { it < 5_000 }, lowest = true)?.let {
            give(it, AwardKind.CONFIDENTLY_WRONG, "Confidently wrong", "Wrong in %.1f s, with conviction.".format(tallyOf(it).fastestWrong / 1000.0)) }
        best({ it.disputes }, { it > 0 })?.let { give(it, AwardKind.LITIGATOR, "Litigator", "Disputed ${tallyOf(it).disputes}. Won none.") }
        best({ it.slowest }, { it >= 0 })?.let {
            give(it, AwardKind.SLOW_AND_STEADY, "Slow and steady", "Right after %.1f s of deep thought.".format(tallyOf(it).slowest / 1000.0)) }
        played.filter { it !in got }.forEach { give(it, AwardKind.SHOWED_UP, "Showed up", say.showedUp()) }
        return out
    }

    private fun freshDaily(): Daily = state.daily.takeIf { it.day == today() } ?: Daily(day = today())

    private fun set(s: GameState) {
        state = s.copy(version = state.version + 1)
        onState(state)
    }

    companion object {
        const val ANYTHING = "Anything"
        val POINTS = intArrayOf(100, 200, 300)
        private const val GRACE_NS = 500_000_000L
    }
}

/** The game-show host's lines. The host picks one for each moment, so everyone reads the same joke. */
class Announcer(private val random: Random) {
    private fun pick(vararg lines: String) = lines[random.nextInt(lines.size)]

    fun voting(round: Int, final: Boolean) = when {
        final -> pick("Final round. Points are doubled, and so are the stakes. Mostly the points.",
            "Last round, double points. Comebacks happen. Rarely, but they happen.",
            "Final round! Everything counts twice, including mistakes. No, not mistakes.")
        round == 1 -> pick("Welcome to Trivial Dispute. Pick a category, then argue about it.",
            "Round one. Choose wisely, or at least choose.",
            "Let the disputes begin. Pick a category.")
        else -> pick("Round $round. Pick your poison.", "Round $round. The category is yours to regret.",
            "Round $round. Vote, or let fate decide. Fate is bad at this.")
    }

    fun reveal(playing: Int, answered: Int, gained: Map<String, Int>, times: Map<String, Int>, streaks: Map<String, Int>, name: (String) -> String): String {
        val right = gained.keys
        val fastest = right.minByOrNull { times[it] ?: Int.MAX_VALUE }
        val hot = streaks.maxByOrNull { it.value }?.takeIf { it.value >= 3 }
        return when {
            answered == 0 -> pick("Silence. A bold strategy.", "Nobody answered. Respect the mystery.", "Not one guess. Cowards, all of you. Lovingly.")
            right.isEmpty() -> pick("Nobody got it. Bold of the question, honestly.", "Zero for everyone. The question wins this one.",
                "Nobody. Not one. The question is unbeaten.")
            right.size == answered && answered > 1 -> pick("Everyone got it. Suspicious.", "A clean sweep. Too easy? Too easy.",
                "All of you, right. Who leaked the answers?")
            hot != null -> pick("${name(hot.key)} is on fire: ${hot.value} in a row.", "${name(hot.key)}, ${hot.value} straight. Someone stop them.",
                "${hot.value} in a row for ${name(hot.key)}. It's getting smug in here.")
            right.size == 1 -> pick("Only ${name(right.first())} got it. Insufferable now, probably.",
                "Just ${name(right.first())}. Everyone else, take notes.", "${name(right.first())} alone knew that. Make of that what you will.")
            fastest != null && (times[fastest] ?: Int.MAX_VALUE) < 3_000 -> "%s answered in %.1f s. %s".format(name(fastest), (times[fastest] ?: 0) / 1000.0,
                pick("Show-off.", "Did they even read it?", "Fingers like lightning."))
            else -> pick("${right.size} of $playing got it.", "${right.size} right, ${playing - right.size} with explaining to do.",
                "${right.size} of $playing. Not bad. Not great. Trivia.")
        }
    }

    fun scores(scores: Map<String, Int>, name: (String) -> String): String {
        val ranked = scores.entries.sortedByDescending { it.value }
        if (ranked.isEmpty()) return "Scores!"
        val lead = ranked.first()
        val last = ranked.last().takeIf { ranked.size > 2 && it.value < lead.value }
        return when {
            ranked.size > 1 && ranked[1].value == lead.value -> pick("It's a tie at the top. Tension.", "Neck and neck. Somebody blink.")
            last != null -> pick("${name(lead.key)} leads. ${name(last.key)} has fallen to last place. Thoughts and prayers.",
                "${name(lead.key)} out in front. ${name(last.key)}, there's still time. Some.",
                "${name(lead.key)} leads, and ${name(last.key)} is… also here.")
            else -> pick("${name(lead.key)} leads.", "${name(lead.key)} out in front. For now.")
        }
    }

    fun over(winners: List<String>, points: Int) = when {
        winners.isEmpty() -> pick("Nobody scored. Everyone loses, together.", "Zero points all round. A team effort.")
        winners.size == 1 -> pick("${winners[0]} wins with $points! Please be humble about it. (They won't.)",
            "${winners[0]} takes it with $points. Bow, everyone. Or don't.",
            "$points points, and the crown, to ${winners[0]}.")
        else -> pick("A tie between ${winners.joinToString(" and ")}! Nobody's happy.",
            "${winners.joinToString(" and ")} share it, $points each. Awkward.")
    }

    fun disputed(name: String) = pick("⚖️ $name disputes this. The judges have reviewed it and changed nothing.",
        "⚖️ $name objects! Overruled.", "⚖️ $name has filed a dispute. It has been noted, framed and ignored.",
        "⚖️ $name disputes the answer. The answer disputes $name.")

    fun showedUp() = pick("Showed up. That counts.", "Was there. Will be remembered.", "Participated with dignity. Some.",
        "Kept the seat warm.")
}
