// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import io.github.amruthwo.slackr.core.net.Outbox
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class OutboxTest {
    /** A thousand playlist changes for someone slow: one copy waits (the newest), in the first one's place. Chat keeps order. */
    @Test fun latestStateWinsChatKeepsOrder() {
        val o = Outbox()
        o.offer(Wire.encode(ChatMsg("m1", text = "hi", author = "a", authorName = "A", sentAtMs = 1)))
        repeat(1_000) { o.offer(Wire.encode(PlaylistState(version = it.toLong()))) }
        o.offer(Wire.encode(ChatMsg("m2", text = "there", author = "a", authorName = "A", sentAtMs = 2)))
        o.offer(Wire.encode(PlaybackState(epoch = 1)))
        o.offer(Wire.encode(PlaybackState(epoch = 2)))
        assertEquals(4, o.size)
        assertEquals("m1", (Wire.decode(o.take()) as ChatMsg).msgId)
        assertEquals(999L, (Wire.decode(o.take()) as PlaylistState).version)
        assertEquals("m2", (Wire.decode(o.take()) as ChatMsg).msgId)
        assertEquals(2L, (Wire.decode(o.take()) as PlaybackState).epoch)
        // Once sent, the next change queues again.
        o.offer(Wire.encode(PlaylistState(version = 1_000)))
        assertEquals(1_000L, (Wire.decode(o.take()) as PlaylistState).version)
    }

    @Test fun onlyWholeStatesCoalesce() {
        assertEquals("playlist", Outbox.keyOf(Wire.encode(PlaylistState())))
        assertEquals("state", Outbox.keyOf(Wire.encode(PlaybackState())))
        assertNull(Outbox.keyOf(Wire.encode(NodeStats())))
        assertNull(Outbox.keyOf(Wire.encode(ChatMsg("m", text = "x", author = "a", authorName = "A", sentAtMs = 1))))
    }

    @Test fun refusesWhenHopelesslyBehind() {
        val o = Outbox(limit = 3)
        repeat(3) { o.offer(Wire.encode(ChatMsg("m$it", text = "x", author = "a", authorName = "A", sentAtMs = 1))) }
        assertFalse(o.offer(Wire.encode(ChatMsg("m4", text = "x", author = "a", authorName = "A", sentAtMs = 1))))
    }
}
