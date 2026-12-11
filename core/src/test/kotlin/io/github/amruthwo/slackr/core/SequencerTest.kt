// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SequencerTest {
    private var nowNs = 1_000_000_000_000L
    private fun advance(ms: Long) { nowNs += ms * 1_000_000 }
    private val seq = Sequencer({ nowNs }, random = Random(3))
    private val states = mutableListOf<PlaybackState>()
    init { seq.onState = { states += it } }

    private fun item(id: String, durationMs: Long = 60_000, source: String = "alice") =
        Item(id, "hash-$id", "Video $id", durationMs, 1000, contributor = Contributor(source, source), sources = listOf(source))

    private fun add(id: String, durationMs: Long = 60_000, from: String = "alice") =
        seq.command(from, Cmd(CmdAction.ADD, item = item(id, durationMs, from)))

    @Test fun firstItemLoadsPausedForEveryone() {
        seq.join("alice")
        add("a")
        assertEquals("a", seq.state.itemId)
        assertFalse(seq.state.playing)
        assertFalse(seq.state.waiting)
        assertEquals(0, seq.playlist.currentIndex)
        add("b")
        assertEquals("a", seq.state.itemId) // later adds just queue
        assertEquals(2, seq.playlist.items.size)
    }

    @Test fun startsWhenEveryoneIsReady() {
        seq.join("alice"); seq.join("bob")
        add("a"); add("b")
        seq.command("bob", Cmd(CmdAction.PLAY_NOW, itemId = "b"))
        assertTrue(seq.state.waiting)
        assertEquals("b", seq.state.itemId)
        seq.ready("alice", "b")
        assertTrue(seq.state.waiting)
        seq.ready("bob", "a") // wrong item: ignored
        assertTrue(seq.state.waiting)
        advance(200)
        seq.ready("bob", "b")
        assertTrue(seq.state.playing)
        assertFalse(seq.state.waiting)
        assertEquals(nowNs + Sequencer.LEAD_MS * 1_000_000, seq.state.anchorMeshNs)
        assertEquals(0, seq.state.positionAt(nowNs)) // holds at the anchor until the start time
        assertEquals(1_000, seq.state.positionAt(nowNs + (Sequencer.LEAD_MS + 1_000) * 1_000_000))
    }

    @Test fun startsAnywayAfterFourSeconds() {
        seq.join("alice"); seq.join("slowpoke")
        add("a")
        seq.command("alice", Cmd(CmdAction.PLAY))
        seq.ready("alice", "a")
        advance(3_900); seq.tick()
        assertTrue(seq.state.waiting)
        advance(200); seq.tick()
        assertTrue(seq.state.playing)
    }

    @Test fun aLeaverDoesNotHoldUpTheStart() {
        seq.join("alice"); seq.join("bob")
        add("a")
        seq.command("alice", Cmd(CmdAction.PLAY))
        seq.ready("alice", "a")
        seq.leave("bob")
        assertTrue(seq.state.playing)
    }

    @Test fun pauseSeekAndResume() {
        seq.join("alice")
        add("a")
        seq.command("alice", Cmd(CmdAction.PLAY)); seq.ready("alice", "a")
        advance(1_500 + 10_000)
        seq.command("alice", Cmd(CmdAction.PAUSE))
        assertFalse(seq.state.playing)
        assertEquals(10_000, seq.state.anchorPositionMs)
        seq.command("alice", Cmd(CmdAction.SEEK, positionMs = 30_000))
        assertEquals(30_000, seq.state.positionAt(nowNs + 5_000_000_000))
        seq.command("alice", Cmd(CmdAction.PLAY))
        assertTrue(seq.state.playing)
        assertEquals(nowNs + 1_500_000_000, seq.state.anchorMeshNs)
        val epochs = states.map { it.epoch }
        assertEquals(epochs.sorted(), epochs)
        assertEquals(epochs.size, epochs.toSet().size)
    }

    @Test fun idleWhenNothingIsOnOrUpNextIsDone() {
        assertTrue(seq.state.idle) // nothing cued
        seq.join("alice")
        add("a", durationMs = 5_000)
        assertFalse(seq.state.idle) // cued, paused at the start: the stage stays
        seq.command("alice", Cmd(CmdAction.PLAY)); seq.ready("alice", "a")
        assertFalse(seq.state.idle)
        advance(1_500 + 5_100); seq.tick()
        assertTrue(seq.state.finished)
        assertTrue(seq.state.idle) // played to the end: chat and games get the screen
        seq.command("alice", Cmd(CmdAction.PLAY_NOW, itemId = "a"))
        assertFalse(seq.state.idle)
    }

    @Test fun everyoneChangesSpeedTogether() {
        seq.join("alice")
        add("a", durationMs = 600_000); add("b")
        seq.command("alice", Cmd(CmdAction.PLAY)); seq.ready("alice", "a")
        advance(1_500 + 10_000)
        assertTrue(seq.command("alice", Cmd(CmdAction.SET_RATE, rate = 1.5)))
        assertEquals(1.5, seq.state.rate)
        assertTrue(seq.state.playing)
        assertEquals(10_000, seq.state.positionAt(nowNs)) // no jump and no pause
        advance(10_000)
        assertEquals(25_000, seq.state.positionAt(nowNs))
        assertFalse(seq.command("alice", Cmd(CmdAction.SET_RATE, rate = 1.5))) // already
        assertFalse(seq.command("alice", Cmd(CmdAction.SET_RATE, rate = 10.0)))
        assertFalse(seq.command("alice", Cmd(CmdAction.SET_RATE)))
        seq.command("alice", Cmd(CmdAction.NEXT))
        assertEquals(1.0, seq.state.rate) // each item starts at normal speed
    }

    @Test fun movesOnAtTheEndAndStopsAfterTheLast() {
        seq.join("alice")
        add("a", durationMs = 5_000); add("b", durationMs = 5_000)
        seq.command("alice", Cmd(CmdAction.PLAY)); seq.ready("alice", "a")
        advance(1_500 + 5_000); seq.tick()
        assertEquals("b", seq.state.itemId)
        assertTrue(seq.state.waiting)
        seq.ready("alice", "b")
        advance(1_500 + 5_000); seq.tick()
        assertEquals("b", seq.state.itemId)
        assertFalse(seq.state.playing)
        assertEquals(5_000, seq.state.anchorPositionMs)
        // Play again from the end restarts it.
        seq.command("alice", Cmd(CmdAction.PLAY))
        assertEquals(0, seq.state.anchorPositionMs)
    }

    @Test fun loopWrapsAround() {
        seq.join("alice")
        add("a", 5_000); add("b", 5_000)
        seq.command("alice", Cmd(CmdAction.SET_LOOP, loop = true))
        seq.command("alice", Cmd(CmdAction.PLAY_NOW, itemId = "b")); seq.ready("alice", "b")
        advance(6_600); seq.tick()
        assertEquals("a", seq.state.itemId)
    }

    @Test fun nextPreviousAndRestart() {
        seq.join("alice")
        add("a"); add("b"); add("c")
        seq.command("alice", Cmd(CmdAction.NEXT))
        assertEquals("b", seq.state.itemId)
        assertFalse(seq.state.waiting) // was paused, stays paused
        seq.ready("alice", "b"); seq.command("alice", Cmd(CmdAction.PLAY))
        advance(1_500 + 8_000)
        seq.command("alice", Cmd(CmdAction.PREVIOUS)) // > 5 s in: back to the start
        assertEquals("b", seq.state.itemId)
        advance(1_000)
        seq.command("alice", Cmd(CmdAction.PREVIOUS))
        assertEquals("a", seq.state.itemId)
        assertTrue(seq.state.waiting)
        assertFalse(seq.command("alice", Cmd(CmdAction.PREVIOUS)))
    }

    @Test fun removeMoveAndShuffle() {
        seq.join("alice")
        listOf("a", "b", "c", "d", "e").forEach { add(it) }
        seq.command("alice", Cmd(CmdAction.MOVE, itemId = "e", toIndex = 1))
        assertEquals(listOf("a", "e", "b", "c", "d"), seq.playlist.items.map { it.itemId })
        assertEquals(0, seq.playlist.currentIndex)
        seq.command("alice", Cmd(CmdAction.MOVE, itemId = "a", toIndex = 4))
        assertEquals(4, seq.playlist.currentIndex) // current item followed its move
        seq.command("alice", Cmd(CmdAction.REMOVE, itemId = "a")) // removing the current one cues the next
        assertEquals(listOf("e", "b", "c", "d"), seq.playlist.items.map { it.itemId })
        seq.command("alice", Cmd(CmdAction.PLAY_NOW, itemId = "e"))
        seq.command("alice", Cmd(CmdAction.SHUFFLE_REST))
        assertEquals("e", seq.playlist.items.first().itemId)
        assertEquals(setOf("b", "c", "d"), seq.playlist.items.drop(1).map { it.itemId }.toSet())
    }

    @Test fun itemsWhoseSourcesLeaveAreSkipped() {
        seq.join("alice"); seq.join("bob")
        add("a", from = "alice"); add("b", from = "bob"); add("c", from = "alice")
        seq.leave("bob")
        assertEquals(listOf("b"), seq.playlist.unavailable)
        assertFalse(seq.command("alice", Cmd(CmdAction.PLAY_NOW, itemId = "b")))
        seq.command("alice", Cmd(CmdAction.NEXT))
        assertEquals("c", seq.state.itemId)
        seq.join("bob")
        assertTrue(seq.playlist.unavailable.isEmpty())
    }

    @Test fun removingTheLastStops() {
        seq.join("alice")
        add("a")
        seq.command("alice", Cmd(CmdAction.REMOVE, itemId = "a"))
        assertNull(seq.state.itemId)
        assertEquals(-1, seq.playlist.currentIndex)
        assertFalse(seq.command("alice", Cmd(CmdAction.PLAY)))
    }

    @Test fun leadTime() {
        assertEquals(1_500, Sequencer.leadMs(1))
        assertEquals(2_100, Sequencer.leadMs(3))
        assertEquals(3_000, Sequencer.leadMs(10))
    }
    @Test fun clearEmptiesTheQueueAndStops() {
        seq.join("alice")
        add("a"); add("b"); add("c")
        seq.command("alice", Cmd(CmdAction.PLAY))
        assertTrue(seq.command("alice", Cmd(CmdAction.CLEAR)))
        assertTrue(seq.playlist.items.isEmpty())
        assertEquals(-1, seq.playlist.currentIndex)
        assertNull(seq.state.itemId)
        assertFalse(seq.state.playing || seq.state.waiting)
        assertFalse(seq.command("alice", Cmd(CmdAction.CLEAR))) // already empty
    }

    @Test fun bookmarksAndRestore() {
        seq.join("alice")
        add("a", durationMs = 3_600_000); add("b")
        seq.command("alice", Cmd(CmdAction.PLAY))
        seq.ready("alice", "a")
        advance(2_000 + 90_000) // the 1.5 s lead, then 90 s in
        assertTrue(seq.command("alice", Cmd(CmdAction.BOOKMARK, label = "  lunch  ")))
        val b = seq.playlist.bookmarks.single()
        assertEquals("a", b.itemId); assertEquals("lunch", b.label)
        assertTrue(b.positionMs in 89_000..92_000, "at ${b.positionMs}")
        assertFalse(seq.command("alice", Cmd(CmdAction.BOOKMARK, itemId = "nope")))

        // Reopened: same playlist and bookmark, paused where it was.
        val again = Sequencer({ nowNs })
        again.join("alice")
        again.restore(seq.playlist, 90_000)
        assertEquals(listOf("a", "b"), again.playlist.items.map { it.itemId })
        assertEquals(listOf(b), again.playlist.bookmarks)
        assertEquals("a", again.state.itemId); assertEquals(90_000, again.state.anchorPositionMs)
        assertFalse(again.state.playing)

        assertTrue(seq.command("alice", Cmd(CmdAction.UNBOOKMARK, bookmarkId = b.id)))
        assertTrue(seq.playlist.bookmarks.isEmpty())
        seq.command("alice", Cmd(CmdAction.BOOKMARK, itemId = "b", positionMs = 5_000))
        seq.command("alice", Cmd(CmdAction.REMOVE, itemId = "b")) // removing a video drops its bookmarks
        assertTrue(seq.playlist.bookmarks.isEmpty())
    }
}

class MeshTest {
    @Test fun inviteRoundTrip() {
        val m = Mesh.create("Friday Films", "owner", 0)
        val inv = Invite(m.meshId, m.meshKey, "Friday Films", "DIRECT-sl-Slackr Otter", "maple-otter-river", "192.168.49.1:47641")
        assertEquals(inv, Invite.parse(inv.toUri()))
        assertTrue(inv.toUri().startsWith("slackr://join?m="))
        val web = inv.webUrl()!!
        assertEquals("http://192.168.49.1:47642/#m=${m.meshId}&k=${m.meshKey}", web)
        val fromWeb = Invite.parse(web)!!
        assertEquals(m.meshId, fromWeb.meshId); assertEquals(m.meshKey, fromWeb.meshKey); assertEquals("192.168.49.1", fromWeb.hostAddress)
        assertNull(Invite.parse("https://example.com/"))
        assertNull(Invite.parse("slackr://join?k=abc"))
    }

    @Test fun wifiQrEscapes() {
        assertEquals("""WIFI:T:WPA;S:a\;b;P:p\:w;;""", wifiQrText(WifiCredentials("a;b", "p:w")))
    }

    @Test fun passphraseShape() {
        val p = Words.passphrase()
        assertEquals(3, p.split('-').size)
        assertTrue(p.length >= 8)
        assertTrue(Words.size >= 150)
    }

    @Test fun compat() {
        assertTrue(Compat.issues("video/mp4", "video/avc", "audio/mp4a-latm", 1280, 720).isEmpty())
        assertEquals(setOf(Compat.Issue.NOT_EVERYWHERE), Compat.issues("video/x-matroska", "video/avc", "audio/mp4a-latm", 1280, 720))
        assertEquals(setOf(Compat.Issue.NOT_EVERYWHERE, Compat.Issue.HEAVY), Compat.issues("video/mp4", "video/hevc", "audio/mp4a-latm", 3840, 2160))
        assertEquals(setOf(Compat.Issue.HEAVY), Compat.issues("video/mp4", "video/avc", "audio/mp4a-latm", 1080, 1920)) // portrait 1080p
    }

    @Test fun messagesRoundTripAndUnknownTypesAreDropped() {
        val s = PlaybackState(term = 1, epoch = 5, itemId = "a", playing = true, anchorMeshNs = 42)
        assertEquals(s, Wire.decode(Wire.encode(s)))
        assertTrue(Wire.encode(s).startsWith("{\"t\":\"state\""))
        assertNull(Wire.decode("{\"t\":\"hologram\",\"x\":1}"))
        assertEquals(Ready("a"), Wire.decode("{\"t\":\"ready\",\"itemId\":\"a\",\"future\":true}"))
    }
}

class SequencerReadyTest {
    private var nowNs = 5_000_000_000L
    private val seq = Sequencer({ nowNs })

    @Test fun playOnALoadedVideoOnlyWaitsForThoseNotReady() {
        seq.join("alice"); seq.join("bob")
        seq.command("alice", Cmd(CmdAction.ADD, item = Item("a", "h", "A", 10_000, 1, contributor = Contributor("alice", "A"), sources = listOf("alice"))))
        seq.ready("alice", "a"); seq.ready("bob", "a") // both loaded it while it sat paused
        seq.command("bob", Cmd(CmdAction.PLAY))
        assertTrue(seq.state.playing)
        assertFalse(seq.state.waiting)
    }

}
