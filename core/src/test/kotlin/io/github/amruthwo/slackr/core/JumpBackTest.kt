// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class JumpBackTest {
    private val ms = 1_000_000L
    private fun st(epoch: Long, pos: Long, item: String = "a", dur: Long = 3_600_000, anchorNs: Long = 0, playing: Boolean = true) =
        PlaybackState(term = 1, epoch = epoch, itemId = item, contentHash = "h", durationMs = dur, playing = playing,
            anchorMeshNs = anchorNs, anchorPositionMs = pos)

    @Test fun marksLongJumps() {
        val j = JumpBack()
        val a = st(1, 600_000)                       // playing from 10:00 at mesh 0
        val b = st(2, 1_200_000, anchorNs = 5_000 * ms) // 5 s later someone jumps to 20:00
        j.onState(a, b, 5_000 * ms, nowMs = 100)
        assertEquals(JumpBack.Mark("a", 605_000, 100), j.visible(100))
        assertEquals(605_000, j.visible(60_099)!!.positionMs)
        assertNull(j.visible(60_100)) // gone after a minute
        j.used() // jumping back doesn't leave a marker pointing forward again
        j.onState(b, st(3, 605_000, anchorNs = 6_000 * ms), 6_000 * ms, nowMs = 200)
        assertNull(j.visible(200))
    }

    @Test fun ignoresSmallJumpsShortVideosAndOtherChanges() {
        val j = JumpBack()
        j.onState(st(1, 600_000), st(2, 620_000), 0, 0)               // 20 s: too small
        assertNull(j.visible(0))
        j.onState(st(1, 60_000, dur = 300_000), st(2, 250_000, dur = 300_000), 0, 0) // 5-min video
        assertNull(j.visible(0))
        j.onState(st(1, 600_000), st(2, 2_000_000), 0, 0)
        j.onState(st(2, 2_000_000), st(3, 2_000_000, playing = false), 0, 0) // a pause keeps the mark
        assertEquals(600_000, j.visible(0)!!.positionMs)
        j.onState(st(3, 2_000_000), st(4, 0, item = "b"), 0, 0)    // another video clears it
        assertNull(j.visible(0))
    }
}
