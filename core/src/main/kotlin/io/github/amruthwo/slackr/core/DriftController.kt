// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.math.abs

/**
 * Decides how to correct a player that is out of step with where the sequencer says it should be.
 *
 * Small errors are fixed by nudging playback speed (pitch-corrected, so it is inaudible at
 * a few percent). Large errors are fixed with a seek. Because seeks on slow
 * devices land late, we learn how late they land and aim ahead by that much.
 *
 * Targets: devices playing aloud in the same room must stay within ~20 ms of each other or
 * the audio sounds like an echo.
 */
class DriftController(
    /** Stop correcting once the error is back within this. */
    private val deadbandMs: Double = 5.0,
    /** Start correcting once the error exceeds this (hysteresis above the deadband). */
    private val engageMs: Double = 15.0,
    /** Above this, use the faster correction rate; drop back below [fastExitMs]. */
    private val fastEnterMs: Double = 120.0,
    private val fastExitMs: Double = 60.0,
    private val gentleDelta: Double = 0.015,
    private val fastDelta: Double = 0.04,
    /** Beyond this, seek instead of changing speed. */
    private val seekThresholdMs: Double = 400.0,
    /** After a seek, ignore errors this long while the decoder settles. */
    private val seekSettleMs: Long = 1500,
    /** Catching up by speed when seeks don't land (see [seekMisses]). */
    private val catchUpDelta: Double = 0.08,
    /** Once seeks have missed twice running, seek again only beyond this. */
    private val giveUpSeekingMs: Double = 4000.0,
    /** This many seeks within [stormWindowMs], each landing well and yet needed again: the player's clock can't be trusted. */
    private val stormSeeks: Int = 3,
    private val stormWindowMs: Long = 20_000,
    /** Then hold normal speed and seek only beyond [giveUpSeekingMs] for this long (doubling each time it happens again). */
    private val calmMs: Long = 60_000,
    /** After a nudge ends, wait this long before starting another (measurements settle after a speed change). */
    private val quietMs: Long = 1_000,
) {
    sealed interface Action {
        data class SetSpeed(val speed: Float) : Action
        data class Seek(val positionMs: Long) : Action
        data object None : Action
    }

    /** Learned: how far behind the target a seek tends to land (ms). */
    var seekLatencyMs: Double = 250.0
        private set

    // Every speed change costs a little audio smoothness, so we use a few fixed rates and
    // change them as rarely as possible: at most "start correcting", "go faster", "stop".
    private var direction = 0 // -1 slowing down, +1 speeding up, 0 normal
    private var fast = false
    private var currentSpeed = 1.0f
    /** A nudge runs until this, just long enough to close the gap it started on; then back to normal speed. */
    private var nudgeUntilMs = Long.MIN_VALUE / 2
    private var quietUntilMs = Long.MIN_VALUE / 2
    private var lastSeekAtMs = Long.MIN_VALUE / 2
    private var pendingSeekLearn = false
    /** Seeks in a row that still left us more than [seekThresholdMs] off: this file doesn't seek accurately here. */
    var seekMisses = 0
        private set

    private val recentSeeks = ArrayDeque<Long>()
    private var calmUntilMs = Long.MIN_VALUE / 2
    private var calmFor = calmMs
    /** Holding still: corrections kept making it worse (each seek is a hitch you can hear). */
    var calm = false
        private set

    /**
     * @param errorMs actual minus expected position; positive means this device is ahead.
     * @param expectedMs where the device should be right now.
     * @param nowMs a monotonic clock for settle timing.
     */
    fun update(errorMs: Double, expectedMs: Long, nowMs: Long): Action {
        if (nowMs - lastSeekAtMs < seekSettleMs) return Action.None

        if (pendingSeekLearn) {
            // Positive error after the settle window means we overshot the aim; negative means we were still late.
            pendingSeekLearn = false
            // A seek that landed way off says nothing about latency (it's the file); don't learn a wrong aim from it.
            if (abs(errorMs) > seekThresholdMs) seekMisses++
            else {
                seekMisses = 0
                seekLatencyMs = (seekLatencyMs - 0.5 * errorMs).coerceIn(0.0, 2000.0)
            }
        }

        val mag = abs(errorMs)
        calm = nowMs < calmUntilMs
        val seekAbove = if (seekMisses >= 2 || calm) giveUpSeekingMs else seekThresholdMs
        if (!calm && mag > seekAbove) {
            while (recentSeeks.isNotEmpty() && nowMs - recentSeeks.first() > stormWindowMs) recentSeeks.removeFirst()
            if (recentSeeks.size >= stormSeeks && seekAbove < giveUpSeekingMs) {
                // Seeks keep landing well and still the error comes straight back: the position this player reports
                // drifts (seen on Samsung phones playing music). Chasing it is a hitch every two seconds; hold still.
                calmUntilMs = nowMs + calmFor
                calmFor = minOf(calmFor * 2, 8 * calmMs)
                recentSeeks.clear()
                calm = true
                direction = 0
                fast = false
                return if (currentSpeed != 1.0f) { currentSpeed = 1.0f; Action.SetSpeed(1.0f) } else Action.None
            }
            recentSeeks.addLast(nowMs)
        }
        if (calm) {
            if (mag <= giveUpSeekingMs) {
                direction = 0
                fast = false
                return if (currentSpeed != 1.0f) { currentSpeed = 1.0f; Action.SetSpeed(1.0f) } else Action.None
            }
        }
        if (mag > seekAbove) {
            lastSeekAtMs = nowMs
            pendingSeekLearn = true
            direction = 0
            fast = false
            currentSpeed = 1.0f
            return Action.Seek(expectedMs + seekLatencyMs.toLong())
        }

        // Timed nudges. Changing speed every time the measured error wobbles across a threshold made the speed flip
        // several times a second (seen on a Galaxy S24 playing music), and every change disturbs the sound a little.
        // So a nudge picks a rate and holds it for just as long as closing the gap takes, then stops, then waits.
        val wanted = if (errorMs > 0) -1 else 1 // ahead -> slow down
        fun rate() = when { mag > seekThresholdMs -> catchUpDelta; fast -> fastDelta; else -> gentleDelta }
        fun aim() { nudgeUntilMs = nowMs + (mag / rate()).toLong().coerceIn(300, 10_000) }
        if (direction == 0) {
            if (nowMs >= quietUntilMs && mag > engageMs) { direction = wanted; fast = mag > fastEnterMs; aim() }
        } else if (mag < deadbandMs || nowMs >= nudgeUntilMs || (wanted != direction && mag > engageMs)) {
            // Close enough, done, or overshot: back to normal speed, and let it settle before judging again.
            direction = 0
            fast = false
            quietUntilMs = nowMs + quietMs
        } else if (!fast && mag > fastEnterMs) {
            fast = true; aim()
        }

        val target = if (direction == 0) 1.0f else (1.0 + direction * rate()).toFloat()
        return if (target != currentSpeed) {
            currentSpeed = target
            Action.SetSpeed(target)
        } else Action.None
    }

    /** Call when playback is (re)started or the media changes, so stale correction state is dropped. */
    fun reset(nowMs: Long, settle: Boolean = true) {
        nudgeUntilMs = Long.MIN_VALUE / 2
        quietUntilMs = Long.MIN_VALUE / 2
        direction = 0
        fast = false
        currentSpeed = 1.0f
        pendingSeekLearn = false
        lastSeekAtMs = if (settle) nowMs else Long.MIN_VALUE / 2
    }

    /** A new file: whether it seeks accurately is learned afresh. */
    fun newMedia() { seekMisses = 0; recentSeeks.clear(); calmUntilMs = Long.MIN_VALUE / 2; calm = false }
}
