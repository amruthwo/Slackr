// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DriftTest {
    /** Small errors: a gentle speed change, back to normal once close. */
    @Test fun nudgesThenStops() {
        val d = DriftController()
        assertEquals(DriftController.Action.SetSpeed(1.015f), d.update(-30.0, 10_000, 0))
        assertEquals(DriftController.Action.None, d.update(-20.0, 10_050, 50))
        assertEquals(DriftController.Action.SetSpeed(1.0f), d.update(-3.0, 10_100, 100))
    }

    /**
     * Noise around the threshold doesn't flip the speed: a nudge runs for as long as closing the gap takes (here
     * 30 ms at 1.5%: 2 s), then normal speed, then a quiet second before another can start.
     */
    @Test fun nudgesAreTimedNotTwitchy() {
        val d = DriftController()
        var changes = 0
        var t = 0L
        fun step(err: Double) { if (d.update(err, 10_000 + t, t) is DriftController.Action.SetSpeed) changes++; t += 50 }
        step(-30.0)
        assertEquals(1, changes)
        repeat(30) { i -> step(if (i % 2 == 0) -22.0 else -9.0) } // wobbling, still behind: holds the nudge
        assertEquals(1, changes, "no flapping while the nudge runs")
        repeat(15) { step(-8.0) } // past 2 s: the nudge ends
        assertEquals(2, changes)
        repeat(10) { step(if (it % 2 == 0) 18.0 else -18.0) } // the quiet second: nothing new starts
        assertEquals(2, changes)
    }

    /** A big jump: one seek, and a good landing teaches the seek latency. */
    @Test fun seeksOnceAndLearns() {
        val d = DriftController()
        assertIs<DriftController.Action.Seek>(d.update(-900.0, 10_000, 0))
        assertEquals(DriftController.Action.None, d.update(-900.0, 10_500, 500)) // settling
        val before = d.seekLatencyMs
        d.update(-40.0, 12_000, 2_000)
        assertTrue(d.seekLatencyMs > before, "landing late should aim further ahead next time")
        assertEquals(0, d.seekMisses)
    }

    /**
     * A file that doesn't seek accurately (a VBR MP3 with no index): seeks land ~450 ms off either way. After two misses
     * it stops seeking (each seek is a hitch) and catches up with speed, and the misses don't skew the learned latency.
     */
    @Test fun stopsChasingSeeksThatMiss() {
        val d = DriftController()
        val latency = d.seekLatencyMs
        var t = 0L
        assertIs<DriftController.Action.Seek>(d.update(-600.0, 10_000, t))
        t += 2_000
        assertIs<DriftController.Action.Seek>(d.update(470.0, 12_000, t)) // missed: seek again
        t += 2_000
        val third = d.update(-480.0, 14_000, t) // missed twice: speed instead
        assertEquals(DriftController.Action.SetSpeed(1.08f), third)
        assertEquals(2, d.seekMisses)
        assertEquals(latency, d.seekLatencyMs)
        // Well off (a real jump): it still seeks.
        t += 2_000
        assertIs<DriftController.Action.Seek>(d.update(-6_000.0, 16_000, t))
        // A new file starts fresh.
        d.newMedia()
        assertEquals(0, d.seekMisses)
    }

    /**
     * Seeks that land well but are needed again every two seconds (the player's reported position slips): after three
     * it holds normal speed and stops seeking, unless it's far off; a new file starts fresh.
     */
    @Test fun holdsStillWhenSeeksKeepComing() {
        val d = DriftController()
        var t = 0L
        repeat(3) {
            assertIs<DriftController.Action.Seek>(d.update(-500.0, 10_000 + t, t))
            t += 1_600
            d.update(-20.0, 10_000 + t, t) // landed well
            t += 500
        }
        // The fourth would be a hitch again: hold still instead.
        val held = d.update(-500.0, 20_000, t)
        assertTrue(held == DriftController.Action.None || held == DriftController.Action.SetSpeed(1.0f))
        assertTrue(d.calm)
        t += 2_000
        assertEquals(DriftController.Action.None, d.update(-900.0, 22_000, t))
        // Really far off: it still seeks.
        t += 2_000
        assertIs<DriftController.Action.Seek>(d.update(-6_000.0, 24_000, t))
        d.newMedia()
        assertTrue(!d.calm)
    }
}
