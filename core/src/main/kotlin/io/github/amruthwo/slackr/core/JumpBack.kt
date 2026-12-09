// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

/**
 * The "jump back" marker: after someone jumps more than [minJumpMs] in a long video (a seek, or an @15:23 chip),
 * remember where everyone was, so one tap goes back there. It's shown for [showForMs], and cleared when the
 * video changes. The numbers are a first guess, meant to be tuned.
 */
class JumpBack(
    val minVideoMs: Long = 10 * 60_000L,
    val minJumpMs: Long = 30_000L,
    val showForMs: Long = 60_000L,
) {
    data class Mark(val itemId: String, val positionMs: Long, val atMs: Long)

    var mark: Mark? = null
        private set
    private var ignoreNext = false

    /** Call with each new state; [meshNs] is mesh time now, [nowMs] any wall clock. */
    fun onState(old: PlaybackState?, new: PlaybackState, meshNs: Long, nowMs: Long) {
        if (new.itemId == null || old?.itemId != new.itemId || new.durationMs < minVideoMs) {
            if (mark?.itemId != new.itemId) mark = null
            return
        }
        if (new.epoch == old.epoch && new.term == old.term) return
        if (ignoreNext) { ignoreNext = false; mark = null; return }
        val before = old.positionAt(meshNs)
        val after = new.positionAt(meshNs)
        if (kotlin.math.abs(after - before) > minJumpMs) mark = Mark(new.itemId, before, nowMs)
    }

    /** The marker to show now, if any. */
    fun visible(nowMs: Long): Mark? = mark?.takeIf { nowMs - it.atMs < showForMs }

    /** After using it: the jump back itself doesn't leave a marker. */
    fun used() { mark = null; ignoreNext = true }
}
