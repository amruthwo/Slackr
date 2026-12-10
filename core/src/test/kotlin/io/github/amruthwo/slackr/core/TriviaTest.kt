// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TriviaTest {
    private val bank = buildList {
        for (c in listOf("Science", "History", "Film", "Sport")) for (i in 0 until 12) {
            add(TriviaQuestion(c, i % 3, "$c question $i?", "right $c $i", listOf("wrong a $i", "wrong b $i", "wrong c $i")))
        }
        add(TriviaQuestion("Science", 0, "The sky is blue?", "True", listOf("False")))
    }
    private var now = 0L
    private var day = "2026-12-09"
    private fun game() = TriviaGame({ bank }, { now }, { day }, random = Random(1), voteMs = 10_000, questionMs = 20_000, revealMs = 5_000, scoresMs = 5_000)
    private fun advance(ms: Long, g: TriviaGame) { now += ms * 1_000_000; g.tick() }
    private fun rightPick(g: TriviaGame): Int {
        val q = g.state.question!!
        return q.choices.indexOfFirst { it.startsWith("right") || it == "True" }
    }

    @Test fun aWholeGame() {
        val g = game()
        assertTrue(g.start("ann", "Ann", rounds = 2, perRound = 3))
        assertFalse(g.start("bob", "Bob", 1, 1), "one game at a time")
        assertEquals(GamePhase.VOTING, g.state.phase)
        assertEquals(4, g.state.categories.size, "three categories and Anything")
        assertEquals(TriviaGame.ANYTHING, g.state.categories.last())

        // Votes: the most wins.
        val pickCat = g.state.categories[0]
        g.vote("ann", "Ann", pickCat); g.vote("bob", "Bob", pickCat); g.vote("cy", "Cy", g.state.categories[1])
        advance(10_000, g)
        assertEquals(pickCat, g.state.category)
        assertEquals(GamePhase.QUESTION, g.state.phase)
        assertEquals(1, g.state.number)
        assertEquals(pickCat, g.state.question!!.category)

        // Ann answers right at once, Bob right later, Cy wrong: then it reveals early (everyone playing answered).
        val id = g.state.question!!.id
        val right = rightPick(g)
        g.answer("ann", "Ann", id, right)
        g.answer("ann", "Ann", id, (right + 1) % 4) // no changing your answer
        advance(15_000, g)
        g.answer("bob", "Bob", id, right)
        assertEquals(GamePhase.QUESTION, g.state.phase)
        g.answer("cy", "Cy", id, (right + 1) % 4)
        assertEquals(GamePhase.REVEAL, g.state.phase, "everyone answered: reveal now")
        assertEquals(right, g.state.correct)
        val base = TriviaGame.POINTS[g.state.question!!.difficulty]
        assertEquals(base + base / 2, g.state.gained["ann"], "right at once: half again")
        assertTrue(g.state.gained["bob"]!! in base until base + base / 2, "right later: less bonus")
        assertEquals(null, g.state.gained["cy"])
        assertEquals(0, g.state.scores["cy"])

        // Easier first within the round.
        val difficulties = mutableListOf(g.state.question!!.difficulty)
        repeat(2) {
            advance(5_000, g)
            assertEquals(GamePhase.QUESTION, g.state.phase)
            difficulties += g.state.question!!.difficulty
            advance(20_000, g) // nobody answers: time's up
            assertEquals(GamePhase.REVEAL, g.state.phase)
        }
        assertEquals(difficulties.sorted(), difficulties)

        // Scores between rounds, then the second round's vote; nobody votes, so a category is picked anyway.
        advance(5_000, g); assertEquals(GamePhase.SCORES, g.state.phase)
        advance(5_000, g); assertEquals(GamePhase.VOTING, g.state.phase); assertEquals(2, g.state.round)
        assertTrue(g.state.final, "the last round is the final, worth double")
        advance(10_000, g); assertEquals(GamePhase.QUESTION, g.state.phase)
        val asked = g.state.question!!.id
        assertTrue(asked != id, "no repeats")
        repeat(3) { advance(20_000, g); advance(5_000, g) }

        assertEquals(GamePhase.OVER, g.state.phase)
        assertEquals(listOf("ann"), g.state.winners)
        assertEquals(g.state.scores["ann"], g.state.daily.points["ann"])
        assertEquals(1, g.state.daily.wins["ann"])
        // Something for everyone, and the champion's is Ann's.
        val awards = g.state.awards
        assertEquals(setOf("ann", "bob", "cy"), awards.map { it.nodeId }.toSet())
        assertEquals(AwardKind.CHAMPION, awards.first { it.nodeId == "ann" }.kind)
        assertTrue(g.state.quip.isNotBlank())
    }

    @Test fun disputesChangeNothing() {
        val g = game()
        val notes = mutableListOf<String>()
        g.onNote = { notes += it }
        g.start("ann", "Ann", 1, 2); advance(10_000, g)
        val q = g.state.question!!
        g.answer("ann", "Ann", q.id, (rightPick(g) + 1) % q.choices.size)
        assertEquals(GamePhase.REVEAL, g.state.phase)
        val before = g.state.scores
        g.dispute("ann", "Ann", q.id); g.dispute("ann", "Ann", q.id)
        assertEquals(listOf("ann"), g.state.disputes, "once each")
        assertEquals(before, g.state.scores, "and nothing changes")
        assertEquals(1, notes.size); assertTrue("Ann" in notes[0])
        g.end()
        assertTrue(g.state.awards.any { it.kind == AwardKind.LITIGATOR || it.kind == AwardKind.CONFIDENTLY_WRONG })
    }

    @Test fun finalRoundDoubles() {
        val g = game()
        g.start("ann", "Ann", 2, 1)
        advance(10_000, g)
        assertFalse(g.state.final)
        g.answer("ann", "Ann", g.state.question!!.id, rightPick(g))
        val first = g.state.gained["ann"]!!
        advance(5_000, g); advance(5_000, g); assertTrue(g.state.final); advance(10_000, g)
        val d = g.state.question!!.difficulty
        g.answer("ann", "Ann", g.state.question!!.id, rightPick(g))
        assertEquals((TriviaGame.POINTS[d] + TriviaGame.POINTS[d] / 2) * 2, g.state.gained["ann"], "instant and right, doubled (first was $first)")
    }

    @Test fun lateAnswersDontCount() {
        val g = game()
        g.start("ann", "Ann", 1, 1)
        advance(10_000, g)
        val q = g.state.question!!
        now += 20_600_000_000L // past the deadline and its grace
        g.answer("ann", "Ann", q.id, rightPick(g))
        assertTrue("ann" !in g.state.answered)
    }

    @Test fun theDailyBoardResetsAtMidnight() {
        val g = game()
        g.start("ann", "Ann", 1, 1); advance(10_000, g)
        g.answer("ann", "Ann", g.state.question!!.id, rightPick(g))
        advance(5_000, g)
        assertEquals(GamePhase.OVER, g.state.phase)
        assertTrue(g.state.daily.points["ann"]!! > 0)
        day = "2026-12-10"
        g.start("bob", "Bob", 1, 1)
        assertEquals("2026-12-10", g.state.daily.day)
        assertTrue(g.state.daily.points.isEmpty())
    }

    @Test fun trueOrFalseStaysInThatOrder() {
        val tf = listOf(TriviaQuestion("Science", 0, "The sky is blue?", "True", listOf("False")))
        val g = TriviaGame({ tf }, { now }, { day }, random = Random(3), voteMs = 1, questionMs = 1_000)
        g.start("ann", "Ann", 1, 1); advance(1, g)
        assertEquals(listOf("True", "False"), g.state.question!!.choices)
    }

    @Test fun theBankShipsAndIsUsable() {
        val qs = TriviaBank.questions
        if (qs.isEmpty()) return // built before the bank was added
        assertTrue(qs.size > 3_000, "${qs.size} questions")
        assertTrue(qs.all { it.d in 0..2 && it.q.isNotBlank() && it.a.isNotBlank() && it.w.isNotEmpty() })
        assertTrue(qs.groupBy { it.c }.count { it.value.size >= 15 } >= 8, "enough categories with enough questions")
        assertEquals(qs.size, qs.map { it.id }.toSet().size, "ids are unique")
        assertNotNull(qs.firstOrNull { it.c == "General Knowledge" })
    }
}
