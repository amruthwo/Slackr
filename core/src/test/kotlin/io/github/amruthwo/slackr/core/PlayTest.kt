// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The party games, played through on a fake clock by three (or four) people. */
class PlayTest {
    private var now = 1_000_000_000L
    private var people = mutableListOf("a" to "Ana", "b" to "Ben", "c" to "Cam")
    private val secrets = HashMap<String, PlaySecret>()
    private val inks = mutableListOf<Ink>()
    private fun runner(decks: PlayDecks = PlayDecks.bundled) = PlayRunner(nowNs = { now }, everyone = { people.toList() }, random = Random(7), decks = { decks }, joinMs = 0).also { r ->
        r.onSecret = { id, s -> secrets[id] = s }
        r.onInk = { inks += it }
    }
    private fun PlayRunner.after(ms: Long) { now += ms * 1_000_000; tick() }
    private fun PlayRunner.play(id: String, c: PlayCmd) = cmd(id, people.first { it.first == id }.second, c)

    /** Joining is optional: a window to say Join or No thanks; it begins with those in, and others can join later. */
    @Test fun joiningIsOptional() {
        val r = PlayRunner(nowNs = { now }, everyone = { people.toList() }, random = Random(7), joinMs = 15_000)
        assertTrue(r.start("a", "Ana", PlayKind.BLAMR, 2, "clean", null))
        assertEquals(PlayPhase.JOIN, r.state.phase)
        assertEquals(listOf("a"), r.state.players, "whoever started it is in")
        r.play("c", PlayCmd(PlayAction.PICK, pick = 0)) // not playing (yet): ignored
        r.play("c", PlayCmd(PlayAction.PASS))
        assertEquals(PlayPhase.JOIN, r.state.phase)
        r.play("b", PlayCmd(PlayAction.JOIN))
        assertEquals(PlayPhase.PICK, r.state.phase, "everyone answered: it begins")
        assertEquals(listOf("a", "b"), r.state.options, "only those playing")
        assertEquals(listOf("c"), r.state.passed)
        r.play("c", PlayCmd(PlayAction.PICK, pick = 0))
        assertTrue("c" !in r.state.acted, "watching, not playing")
        r.play("c", PlayCmd(PlayAction.JOIN))
        assertEquals(listOf("a", "b", "c"), r.state.players, "changed their mind: in")
        r.end()

        // Nobody joins in time: not enough for the game.
        assertTrue(r.start("a", "Ana", PlayKind.BLAMR, 2, "clean", null))
        r.after(16_000)
        assertEquals(PlayPhase.OVER, r.state.phase)
        assertTrue(r.state.result.startsWith("Not enough people joined"))
    }

    @Test fun decksLoad() {
        val d = PlayDecks.bundled
        assertTrue(d.blamr.clean.size > 100 && d.blamr.spicy.isNotEmpty())
        assertTrue(d.rathr.clean.size > 100 && d.rathr.clean.all { it.size == 2 })
        assertTrue(d.cards.clean.white.size > 300 && d.cards.clean.black.size > 50)
        assertTrue(d.cards.spicy.black.all { it.pick in 1..2 && (it.text.count { c -> c == '_' } in setOf(0, it.pick)) })
        assertTrue(d.bingeo.size >= 24 && d.places.size >= 30 && d.words.size > 200)
        assertTrue(d.cities.size > 200 && d.cities.all { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 && it.city.isNotBlank() })
        assertTrue(d.flags.size >= 195 && d.flags.all { f -> f.alike.size >= 3 && f.code !in f.alike })
        val codes = d.flags.map { it.code }.toSet()
        assertTrue(d.flags.all { codes.containsAll(it.alike) })
    }

    @Test fun pinpointless() {
        val r = runner()
        assertTrue(r.start("a", "Ana", PlayKind.PIN, 3, null, null))
        var s = r.state
        assertEquals(PlayPhase.PICK, s.phase)
        assertEquals(20_000, s.phaseMs)
        val city = PlayDecks.bundled.cities.first { it.city == s.prompt && it.country == s.hint }
        assertTrue(s.spot.isEmpty() && s.pins.isEmpty(), "nobody sees the answer, or the pins, yet")
        // Ana moves her pin and locks in on the spot; Ben's pin is far off; Cam places one but never locks in.
        r.play("a", PlayCmd(PlayAction.PLACE, at = listOf(0.0, 0.0)))
        r.play("a", PlayCmd(PlayAction.DONE, at = listOf(city.lat, city.lon)))
        r.play("a", PlayCmd(PlayAction.PLACE, at = listOf(10.0, 10.0))) // locked: no moving it
        r.play("b", PlayCmd(PlayAction.DONE, at = listOf(-city.lat, city.lon + 180)))
        r.play("c", PlayCmd(PlayAction.PLACE, at = listOf(city.lat + 1, city.lon)))
        r.play("c", PlayCmd(PlayAction.PLACE, at = listOf(Double.NaN, 0.0))) // nonsense: ignored
        assertEquals(listOf("a", "b"), r.state.acted)
        assertEquals(PlayPhase.PICK, r.state.phase, "Cam hasn't locked in")
        r.after(20_000)
        s = r.state
        assertEquals(PlayPhase.REVEAL, s.phase)
        assertEquals(listOf(city.lat, city.lon), s.spot)
        assertEquals(0, s.km["a"]); assertEquals(100, s.gained["a"])
        assertTrue((s.km["b"] ?: 0) > 19_000, "the far side of the world"); assertEquals(0, s.gained["b"])
        assertTrue(s.km["c"] in 100..120, "a degree of latitude is 111 km: ${s.km["c"]}")
        assertTrue((s.gained["c"] ?: 0) in 90..99, "${s.gained["c"]}")
        assertTrue("Bullseye" in s.quip || "Ana" in s.quip, s.quip)
        r.after(8_000)
        assertEquals(2, r.state.round)
        assertTrue(r.state.prompt != city.city && r.state.pins.isEmpty())
        r.after(20_000); r.after(8_000); r.after(20_000); r.after(8_000)
        s = r.state
        assertEquals(PlayPhase.OVER, s.phase)
        assertEquals(listOf("a"), s.winners)
        assertEquals("Cartographer", s.awards.first().title)
        assertEquals(100, Pinpointless.points(10)); assertEquals(0, Pinpointless.points(20_000))
        assertTrue(Pinpointless.points(1000) in 45..55)
        assertTrue(Pinpointless.distanceKm(51.51, -0.13, 48.86, 2.35).toInt() in 340..346, "London to Paris")
    }

    @Test fun redFlags() {
        val r = runner()
        assertTrue(r.start("a", "Ana", PlayKind.FLAGS, 2, null, null))
        var s = r.state
        assertEquals(PlayPhase.PICK, s.phase)
        assertEquals(10_000, s.phaseMs)
        val flag = PlayDecks.bundled.flags.first { it.code == s.prompt }
        assertEquals(4, s.options.size); assertEquals(4, s.options.toSet().size)
        assertTrue(flag.name in s.options)
        assertEquals(-1, s.answer, "the answer comes with the reveal")
        val right = s.options.indexOf(flag.name)
        now += 1_000_000_000L // a second to think
        r.play("a", PlayCmd(PlayAction.PICK, pick = right))
        r.play("b", PlayCmd(PlayAction.PICK, pick = (right + 1) % 4))
        r.play("c", PlayCmd(PlayAction.PICK, pick = right))
        s = r.state
        assertEquals(PlayPhase.REVEAL, s.phase, "everyone answered")
        assertEquals(right, s.answer)
        assertEquals(flag.name, s.result)
        assertEquals(95, s.gained["a"], "quick answers score more")
        assertNull(s.gained["b"])
        r.after(4_000)
        assertEquals(2, r.state.round)
        assertTrue(r.state.prompt != flag.code)
        r.after(10_000); r.after(4_000)
        assertEquals(PlayPhase.OVER, r.state.phase)
        assertEquals(setOf("a", "c"), r.state.winners.toSet())
        // The wrong answers look like it, or come from nearby.
        val e = RedFlags(r, PlayDecks.bundled)
        val chad = PlayDecks.bundled.flags.first { it.code == "td" }
        repeat(20) {
            val w = e.wrong(chad)
            assertEquals(3, w.toSet().size)
            assertTrue(chad !in w)
            assertTrue(w.count { it.code in chad.alike.take(5) } >= 2, w.toString())
        }
    }

    @Test fun blamr() {
        val r = runner()
        assertTrue(r.start("a", "Ana", PlayKind.BLAMR, 2, "clean", null))
        assertFalse(r.start("b", "Ben", PlayKind.RATHR, 2, null, null), "one game at a time")
        var s = r.state
        assertEquals(PlayPhase.PICK, s.phase)
        assertEquals(listOf("a", "b", "c"), s.options, "everyone here, by name")
        // Ana and Cam blame Ben; Ben blames himself. Everyone voted: the reveal comes early.
        r.play("a", PlayCmd(PlayAction.PICK, pick = 1))
        r.play("a", PlayCmd(PlayAction.PICK, pick = 2)) // no changing it
        r.play("c", PlayCmd(PlayAction.PICK, pick = 1))
        r.play("b", PlayCmd(PlayAction.PICK, pick = 1))
        s = r.state
        assertEquals(PlayPhase.REVEAL, s.phase)
        assertEquals(3, s.counts["b"])
        assertEquals(mapOf("a" to 100, "b" to 100, "c" to 100), s.gained)
        r.after(7_000)
        assertEquals(2, r.state.round)
        r.after(20_000) // nobody votes
        assertEquals(PlayPhase.REVEAL, r.state.phase)
        r.after(7_000)
        s = r.state
        assertEquals(PlayPhase.OVER, s.phase)
        assertEquals(setOf("a", "b", "c"), s.winners.toSet())
        assertTrue(s.awards.any { it.nodeId == "b" && it.title == "Most blamed" || it.nodeId == "b" && it.title == "Mind reader" })
        assertTrue(r.start("b", "Ben", PlayKind.RATHR, 2, null, null), "another game once it's over")
    }

    @Test fun rathr() {
        val r = runner()
        assertTrue(r.start("a", "Ana", PlayKind.RATHR, 1, null, null))
        assertEquals(2, r.state.options.size)
        r.play("a", PlayCmd(PlayAction.PICK, pick = 0))
        r.play("b", PlayCmd(PlayAction.PICK, pick = 0))
        r.play("c", PlayCmd(PlayAction.PICK, pick = 1))
        val s = r.state
        assertEquals(PlayPhase.REVEAL, s.phase)
        assertEquals(mapOf("0" to 2, "1" to 1), s.counts)
        assertEquals(setOf("a", "b"), s.gained.keys, "the majority scores")
        assertTrue("Cam" in s.quip, s.quip)
        r.after(6_000)
        assertEquals(PlayPhase.OVER, r.state.phase)
        assertTrue(r.state.awards.any { it.title == "Rebel" && it.nodeId == "c" })
    }

    @Test fun fibberish() {
        val q = TriviaQuestion("Science", 2, "What is the powerhouse of the cell?", "Mitochondria", listOf("Nucleus", "Ribosome", "Golgi"))
        val q2 = TriviaQuestion("Geography", 2, "What is the capital of France?", "Paris", listOf("Lyon", "Nice", "Lille"))
        val r = runner(PlayDecks(trivia = { listOf(q, q2) }))
        assertTrue(r.start("a", "Ana", PlayKind.FIB, 1, null, null))
        var s = r.state
        assertEquals(PlayPhase.WRITE, s.phase)
        assertEquals(2, s.prompts.size, "every question of the round, up front")
        val cell = s.prompts.indexOf(q.q); val city = 1 - cell
        fun fakes(cellFake: String, cityFake: String) = MutableList(2) { "" }.also { it[cell] = cellFake; it[city] = cityFake }
        // A draft isn't done; the truth (near enough) isn't a fake.
        r.play("a", PlayCmd(PlayAction.DONE, texts = fakes("the mitochondria", "Rome")))
        assertEquals(listOf(cell), secrets["a"]?.bad)
        assertTrue("real answer" in secrets["a"]!!.note, secrets["a"]!!.note)
        assertFalse("a" in r.state.acted)
        r.play("a", PlayCmd(PlayAction.DONE, texts = fakes("Mitocondria", "Rome")))
        assertEquals(listOf(cell), secrets["a"]?.bad, "one letter off is still the truth")
        r.play("a", PlayCmd(PlayAction.DONE, texts = fakes("Cytoplasm", "")))
        assertFalse("a" in r.state.acted, "needs an answer for each")
        r.play("a", PlayCmd(PlayAction.DONE, texts = fakes("Cytoplasm", "Rome")))
        assertTrue("a" in r.state.acted)
        r.play("a", PlayCmd(PlayAction.WRITE, texts = fakes("Cytoplasm", "Rome")))
        assertFalse("a" in r.state.acted, "editing again: not done any more")
        r.play("a", PlayCmd(PlayAction.DONE, texts = fakes("Cytoplasm", "Rome")))
        r.play("b", PlayCmd(PlayAction.DONE, texts = fakes("The Membrane", "Marseille")))
        assertEquals(PlayPhase.WRITE, r.state.phase)
        r.play("c", PlayCmd(PlayAction.WRITE, texts = fakes("cytoplasm", ""))) // a draft: counts when time's up, and the same fake as Ana's
        r.after(200_000)
        s = r.state
        assertEquals(PlayPhase.PICK, s.phase)
        // The guessing runs in the order they were written.
        assertEquals(0, s.step)
        if (s.prompt != q.q) { // Paris came first: get through it
            r.after(25_000); r.after(8_000); s = r.state
        }
        assertEquals(q.q, s.prompt)
        val truth = s.options.indexOf("Mitochondria")
        val cyto = s.options.indexOf("Cytoplasm")
        val membrane = s.options.indexOf("The Membrane")
        assertTrue(truth >= 0 && cyto >= 0 && membrane >= 0 && s.options.size >= 4, s.options.toString())
        assertEquals(listOf(cyto), secrets["a"]?.own)
        r.play("a", PlayCmd(PlayAction.PICK, pick = cyto)) // can't pick your own
        assertFalse("a" in r.state.acted)
        r.play("a", PlayCmd(PlayAction.PICK, pick = truth))
        r.play("b", PlayCmd(PlayAction.PICK, pick = cyto))
        r.play("c", PlayCmd(PlayAction.PICK, pick = membrane))
        s = r.state
        assertEquals(PlayPhase.REVEAL, s.phase)
        assertEquals(truth, s.answer)
        assertEquals(setOf("a", "c"), s.authors[cyto].toSet())
        // Ana: truth 200 + fooled Ben 100. Cam: fooled Ben 100. Ben: fooled Cam 100.
        assertEquals(mapOf("a" to 300, "b" to 100, "c" to 100), s.gained)
        while (r.state.phase != PlayPhase.OVER) r.after(30_000)
        assertEquals(PlayPhase.OVER, r.state.phase, "out of questions")
    }

    @Test fun sketchyGuessesAndDecks() {
        assertTrue(Sketchy.same("deja vu", "déjà vu"))
        assertTrue(Sketchy.same("Writers block", "writer's block"))
        assertTrue(Sketchy.same("the elephant in the room", "elephant in the room"))
        assertFalse(Sketchy.same("elephant", "elephant in the room"))
        val hard = PlayDecks.bundled.hardWords
        assertTrue(hard.size > 150 && PlayDecks.bundled.words.isNotEmpty() && hard.none { it in PlayDecks.bundled.words })
        assertTrue(PlayDecks.bundled.blamr.spicy.size >= 100)
        val r = runner(PlayDecks(words = listOf("cat", "dog", "sun"), hardWords = listOf("jet lag", "hangover", "déjà vu")))
        assertTrue(r.start("a", "Ana", PlayKind.SKETCHY, 1, "spicy", null))
        assertTrue(secrets[r.state.lead]!!.words.all { it in setOf("jet lag", "hangover", "déjà vu") }, "Hard: the grown-up words")
    }

    @Test fun fibberishKnowsTheTruth() {
        val q = TriviaQuestion("Music", 1, "Who sang Hey Jude?", "The Beatles", listOf("The Kinks", "The Who"))
        assertTrue(Fib.isTruth("beatles", q))
        assertTrue(Fib.isTruth("The Beetles", q))
        assertTrue(Fib.isTruth("the beatles!", q))
        assertTrue(Fib.isTruth("The Beatles band", q))
        assertFalse(Fib.isTruth("The Byrds", q))
        assertFalse(Fib.isTruth("Beach Boys", q))
        val short = TriviaQuestion("Math", 1, "2+2?", "4", listOf("5"))
        assertTrue(Fib.isTruth("4", short))
        assertFalse(Fib.isTruth("5", short), "short answers need to match exactly")
        assertFalse(Fib.isTruth("40", short))
    }

    @Test fun sketchy() {
        val r = runner(PlayDecks(words = listOf("giraffe", "pizza", "rocket", "cat", "dog", "fish", "tree", "moon", "star")))
        assertTrue(r.start("a", "Ana", PlayKind.SKETCHY, 1, null, null))
        var s = r.state
        assertEquals(PlayPhase.CHOOSE, s.phase)
        val artist = s.lead
        val words = secrets[artist]!!.words
        assertEquals(3, words.size)
        assertTrue(people.filter { it.first != artist }.none { secrets[it.first]?.words?.isNotEmpty() == true }, "only the artist sees the words")
        r.play(artist, PlayCmd(PlayAction.PICK, pick = 0))
        s = r.state
        assertEquals(PlayPhase.DRAW, s.phase)
        val word = secrets[artist]!!.word
        assertEquals(words[0], word)
        assertEquals(word.length * 2 - 1, s.hint.length, "letters hidden: ${s.hint}")
        // Only the artist's strokes are passed on.
        val guessers = people.map { it.first }.filter { it != artist }
        r.ink(guessers[0], Ink(s.gameId, s.round, id = 1, pts = listOf(1, 2)))
        r.ink(artist, Ink(s.gameId, s.round, id = 1, pts = listOf(10, 20, 30, 40)))
        r.ink(artist, Ink(s.gameId, s.round, id = 1, pts = listOf(50, 60)))
        assertEquals(listOf(10, 20, 30, 40, 50, 60), r.board.strokes.single().pts)
        assertTrue(inks.filter { !it.clear }.all { it.by == artist })
        // Someone arriving now gets the drawing so far, whole.
        val catchUp = r.joined(guessers[1], "x").filterIsInstance<Ink>()
        assertEquals(listOf(10, 20, 30, 40, 50, 60), catchUp.single().pts)
        assertTrue(catchUp.single().full)
        // Halfway: a letter shows.
        r.after(41_000)
        assertEquals(1, r.state.hint.count { it != '_' && it != ' ' })
        r.play(guessers[0], PlayCmd(PlayAction.GUESS, text = "banana"))
        r.play(guessers[0], PlayCmd(PlayAction.GUESS, text = word.uppercase() + "s"))
        s = r.state
        assertTrue(s.feed.any { it.nodeId == guessers[0] && it.kind == "guess" && it.text == "banana" })
        assertTrue(s.feed.any { it.nodeId == guessers[0] && it.kind == "right" })
        assertFalse(s.feed.any { it.text.contains(word, ignoreCase = true) }, "the right guess isn't shown")
        assertTrue((s.gained[guessers[0]] ?: 0) in 50..200)
        assertEquals(50, s.gained[artist])
        r.play(guessers[1], PlayCmd(PlayAction.GUESS, text = word))
        assertEquals(PlayPhase.REVEAL, r.state.phase, "everyone got it")
        assertEquals(word, r.state.result)
        r.after(6_000)
        assertEquals(2, r.state.round)
        assertTrue(inks.last().clear, "a fresh canvas for the next artist")
        assertTrue(r.state.lead != artist)
    }

    @Test fun spyfail() {
        val r = runner()
        assertTrue(r.start("a", "Ana", PlayKind.SPYFAIL, 2, null, 180))
        var s = r.state
        assertEquals(PlayPhase.TALK, s.phase)
        val spy = secrets.entries.single { it.value.spy }.key
        val agents = secrets.filter { !it.value.spy }
        assertEquals(2, agents.size)
        assertEquals(1, agents.values.map { it.place }.toSet().size, "the agents share a place")
        val place = agents.values.first().place
        assertTrue(place in s.list)
        assertTrue(secrets[spy]!!.place.isEmpty(), "the spy doesn't know it")
        // A wrong guess by the spy ends the round: the agents win.
        r.play(spy, PlayCmd(PlayAction.GUESS, pick = s.list.indexOfFirst { it != place }))
        s = r.state
        assertEquals(PlayPhase.REVEAL, s.phase)
        assertEquals(spy, s.lead)
        assertEquals(place, s.hint)
        assertEquals(agents.keys, s.gained.keys)
        r.after(10_000)
        // Round two: someone calls a vote, everyone picks the spy, who then guesses right and escapes.
        s = r.state
        assertEquals(2, s.round)
        val spy2 = secrets.entries.single { it.value.spy }.key
        val place2 = secrets.values.first { !it.spy }.place
        val caller = people.first { it.first != spy2 }.first
        r.play(caller, PlayCmd(PlayAction.ACCUSE))
        assertEquals(PlayPhase.PICK, r.state.phase)
        r.play(caller, PlayCmd(PlayAction.ACCUSE)) // once is enough
        people.forEach { (id, _) -> r.play(id, PlayCmd(PlayAction.PICK, pick = r.state.options.indexOf(spy2))) }
        assertEquals(PlayPhase.LAST, r.state.phase)
        r.play(spy2, PlayCmd(PlayAction.GUESS, pick = r.state.list.indexOf(place2)))
        s = r.state
        assertEquals(PlayPhase.REVEAL, s.phase)
        assertEquals(setOf(spy2), s.gained.keys, "the spy escapes")
        r.after(10_000)
        assertEquals(PlayPhase.OVER, r.state.phase)
    }

    @Test fun spyfailNeedsThree() {
        people = mutableListOf("a" to "Ana", "b" to "Ben")
        assertFalse(runner().start("a", "Ana", PlayKind.SPYFAIL, null, null, null))
    }

    @Test fun cards() {
        people += "d" to "Dee"
        val r = runner()
        assertTrue(r.start("a", "Ana", PlayKind.CARDS, 2, "clean", null))
        var s = r.state
        assertEquals(PlayPhase.PLAY, s.phase)
        assertEquals(4, secrets.size)
        assertTrue(secrets.values.all { it.hand.size == Cards.HAND })
        val judge = s.lead
        val others = people.map { it.first }.filter { it != judge }
        // Not your cards, the wrong number of them, or the judge playing: ignored.
        r.play(others[0], PlayCmd(PlayAction.PLAY, texts = listOf("Not a real card")))
        r.play(judge, PlayCmd(PlayAction.PLAY, texts = secrets[judge]!!.hand.take(s.need)))
        assertTrue(r.state.acted.isEmpty())
        val played = others.associateWith { secrets[it]!!.hand.take(s.need) }
        others.forEach { r.play(it, PlayCmd(PlayAction.PLAY, texts = played[it])) }
        s = r.state
        assertEquals(PlayPhase.JUDGE, s.phase)
        assertEquals(3, s.options.size)
        assertTrue(s.authors.isEmpty(), "anonymous while judging")
        val pick = s.options.indexOf(played[others[1]]!!.joinToString("\n"))
        r.play(others[0], PlayCmd(PlayAction.PICK, pick = 0)) // only the judge picks
        assertEquals(PlayPhase.JUDGE, r.state.phase)
        r.play(judge, PlayCmd(PlayAction.PICK, pick = pick))
        s = r.state
        assertEquals(PlayPhase.REVEAL, s.phase)
        assertEquals(mapOf(others[1] to 1), s.gained)
        assertEquals(listOf(others[1]), s.authors[pick])
        assertTrue(others.all { secrets[it]!!.hand.size == Cards.HAND && played[it]!!.none { c -> c in secrets[it]!!.hand } }, "hands topped up")
        r.after(8_000)
        assertTrue(r.state.lead != judge, "the judge moves on")
        r.after(60_000) // nobody plays
        r.after(8_000)
        assertEquals(PlayPhase.OVER, r.state.phase)
        assertEquals(listOf(others[1]), r.state.winners)
    }

    @Test fun bingeo() {
        val r = runner()
        assertTrue(r.start("a", "Ana", PlayKind.BINGEO, null, null, null))
        val s = r.state
        assertEquals(PlayPhase.PLAY, s.phase)
        assertEquals(0L, s.deadlineMeshNs, "no clock: it lasts the video")
        val card = secrets["b"]!!.card
        assertEquals(25, card.size)
        assertEquals("Free", card[Bingeo.FREE])
        r.after(600_000)
        assertEquals(PlayPhase.PLAY, r.state.phase)
        // The middle row, with the free square: four marks to win.
        listOf(10, 11, 13).forEach { r.play("b", PlayCmd(PlayAction.MARK, pick = it)) }
        r.play("b", PlayCmd(PlayAction.MARK, pick = 13)) // unmark
        assertEquals(3, r.state.best["b"])
        assertEquals(2, r.state.marks["b"])
        assertEquals(listOf(10, 11, 12), secrets["b"]!!.marked)
        assertTrue(r.state.feed.any { it.nodeId == "b" && it.text == card[11] })
        r.play("b", PlayCmd(PlayAction.MARK, pick = 13))
        r.play("b", PlayCmd(PlayAction.MARK, pick = 14))
        assertEquals(PlayPhase.OVER, r.state.phase)
        assertEquals(listOf("b"), r.state.winners)
        assertEquals("Bingeo!", r.state.awards.first().title)
    }

    @Test fun lateJoinerIsDealtIn() {
        val r = runner()
        assertTrue(r.start("a", "Ana", PlayKind.BINGEO, null, null, null))
        assertNull(secrets["d"])
        people += "d" to "Dee"
        assertTrue(r.joined("d", "Dee").isEmpty(), "arriving isn't joining the game")
        assertNull(secrets["d"])
        val sent = r.play("d", PlayCmd(PlayAction.JOIN))
        assertNotNull(secrets["d"])
        assertEquals(secrets["d"], sent.filterIsInstance<PlaySecret>().single())
        // Reconnecting gets the same card back, not a new one.
        val card = secrets["d"]!!.card
        r.joined("d", "Dee")
        assertEquals(card, secrets["d"]!!.card)
    }

    @Test fun endedByTheStarter() {
        val r = runner()
        assertTrue(r.start("a", "Ana", PlayKind.RATHR, 5, null, null))
        r.end()
        assertEquals(PlayPhase.OVER, r.state.phase)
        r.play("a", PlayCmd(PlayAction.PICK, pick = 0))
        assertEquals(PlayPhase.OVER, r.state.phase)
    }

    @Test fun wireRoundTrip() {
        val msgs = listOf<Msg>(PlayState(gameId = "g", kind = PlayKind.CARDS, phase = PlayPhase.JUDGE, options = listOf("a\nb"), feed = listOf(FeedLine("x", "hi"))),
            PlayCmd(PlayAction.PLAY, texts = listOf("x")), PlayCmd(PlayAction.DONE, at = listOf(1.5, -2.0)),
            PlayState(gameId = "g", kind = PlayKind.PIN, spot = listOf(1.0, 2.0), pins = mapOf("a" to listOf(3.0, 4.0)), km = mapOf("a" to 5)), PlaySecret("g", hand = listOf("x")), Ink("g", 1, 2, pts = listOf(1, 2)))
        msgs.forEach { assertEquals(it, Wire.decode(Wire.encode(it))) }
    }
}
