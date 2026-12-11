// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.random.Random

/**
 * The sequencer: owns the community playlist and the playback state, applies commands
 * in the order they arrive, and publishes the results. Pure logic: the clock is injected and output goes to
 * [onPlaylist] and [onState], so it runs the same in tests, the mesh simulator and on a phone.
 *
 * Starting an item: the state goes out with `waiting = true` (paused at the start) so every node loads it.
 * Once every node has said [Ready], or after [readyWaitMs], it starts [leadMs] in the future. A node that's
 * still loading then catches up with a seek; nobody holds up the room for one straggler.
 */
class Sequencer(
    private val now: () -> Long,
    private val term: Long = 1,
    private val readyWaitMs: Long = 4_000,
    private val random: Random = Random.Default,
) {
    companion object {
        const val LEAD_MS = 1_500L
        const val LEAD_PER_EXTRA_HOP_MS = 300L
        const val MAX_LEAD_MS = 3_000L
        const val MAX_BOOKMARKS = 50
        const val MIN_RATE = 0.5
        const val MAX_RATE = 3.0
        /** The most items Up next holds. */
        const val MAX_ITEMS = 3_000

        /** "Previous" restarts the current item if it's further in than this. */
        const val RESTART_MS = 5_000L

        /** Start/seek lead time for a mesh whose deepest node is [maxHops] away (1 = everyone on one hotspot). */
        fun leadMs(maxHops: Int): Long = minOf(MAX_LEAD_MS, LEAD_MS + LEAD_PER_EXTRA_HOP_MS * maxOf(0, maxHops - 1))
    }

    var onPlaylist: (PlaylistState) -> Unit = {}
    var onState: (PlaybackState) -> Unit = {}

    var playlist = PlaylistState(term = term)
        private set
    var state = PlaybackState(term = term)
        private set

    /** Nodes taking part (everyone who should report ready), with their hop count. */
    private val members = mutableMapOf<String, Int>()
    private val ready = mutableSetOf<String>()
    private var waitingSinceNs = 0L
    private val online = mutableSetOf<String>()
    /** Who holds a whole copy of which videos (contributed or cached): they keep a video available. */
    private val holders = mutableMapOf<String, Set<String>>()

    /** [nodeId] holds whole copies of [hashes]. */
    @Synchronized
    fun holding(nodeId: String, hashes: Collection<String>) {
        val h = hashes.toSet()
        if (holders[nodeId] == h) return
        holders[nodeId] = h
        refreshAvailability()
    }

    /** Who's online with a whole copy of [contentHash]. */
    @Synchronized
    fun holdersOf(contentHash: String): List<String> = holders.filter { (id, h) -> id in online && contentHash in h }.keys.toList()

    private fun missing(p: PlaylistState) = p.items.filter { item ->
        item.sources.none { it in online } && holders.none { (id, h) -> id in online && item.contentHash in h }
    }.map { it.itemId }

    private fun lead(): Long = leadMs(members.values.maxOrNull() ?: 1)

    // ------------------------------------------------------------------ membership

    /** A node joined (or its hop count changed). [watching] = it plays video and should report ready. */
    @Synchronized
    fun join(nodeId: String, hops: Int = 1, watching: Boolean = true) {
        online += nodeId
        if (watching) members[nodeId] = hops else members -= nodeId
        refreshAvailability()
        if (state.waiting && allReady()) go()
    }

    @Synchronized
    fun leave(nodeId: String) {
        online -= nodeId
        holders -= nodeId
        members -= nodeId
        ready -= nodeId
        refreshAvailability()
        if (state.waiting && allReady()) go()
    }

    // ------------------------------------------------------------------ input

    /** A node has buffered the start of [itemId]. Remembered until the next item, so PLAY only waits for those who haven't. */
    @Synchronized
    fun ready(nodeId: String, itemId: String) {
        if (state.itemId != itemId) return
        ready += nodeId
        if (state.waiting && allReady()) go()
    }

    private fun allReady() = members.keys.all { it in ready }

    /**
     * Taking over from another host (SPEC §5.1): the playlist as it was, and the current video carrying on from
     * [positionMs] (playing if it was), so a running video doesn't stop.
     */
    @Synchronized
    fun resume(saved: PlaylistState, was: PlaybackState, positionMs: Long) {
        setPlaylist(saved)
        if (was.itemId == null || saved.items.none { it.itemId == was.itemId }) return
        publish(was.copy(waiting = false, anchorMeshNs = now(), anchorPositionMs = positionMs))
    }

    /** A reopened room: its playlist and bookmarks, and the current video paused where it was. */
    @Synchronized
    fun restore(saved: PlaylistState, positionMs: Long) {
        setPlaylist(saved.copy(currentIndex = -1))
        if (saved.currentIndex in saved.items.indices) cue(saved.currentIndex, play = false, startMs = positionMs)
    }

    /** Applies a command. Phase 2 is open mode: everyone may do everything. Returns false if it did nothing. */
    @Synchronized
    fun command(from: String, cmd: Cmd): Boolean {
        val p = playlist
        return when (cmd.action) {
            CmdAction.ADD -> {
                val item = cmd.item ?: return false
                if (p.items.any { it.itemId == item.itemId }) return false
                // A party's list has room for a few thousand: beyond that every change is a big message for everyone.
                if (p.items.size >= MAX_ITEMS) return false
                val added = item.copy(
                    addedAt = now(),
                    sources = item.sources.ifEmpty { listOf(from) },
                )
                setPlaylist(p.copy(items = p.items + added))
                // The first video loads for everyone, paused, so the room sees it's there.
                if (state.itemId == null) cue(playlist.items.lastIndex, play = false)
                true
            }
            CmdAction.REMOVE -> {
                val i = indexOf(cmd.itemId) ?: return false
                val wasCurrent = i == p.currentIndex
                val items = p.items.toMutableList().apply { removeAt(i) }
                val cur = when {
                    wasCurrent -> -1
                    i < p.currentIndex -> p.currentIndex - 1
                    else -> p.currentIndex
                }
                setPlaylist(p.copy(items = items, currentIndex = cur, bookmarks = p.bookmarks.filter { it.itemId != cmd.itemId }))
                if (wasCurrent) {
                    // Whatever moved into its place plays next (keeping play/pause as it was).
                    val nextIdx = nextPlayable(i - 1, wrap = p.loop)
                    if (nextIdx != null) cue(nextIdx, play = state.playing) else stop()
                }
                true
            }
            CmdAction.MOVE -> {
                val i = indexOf(cmd.itemId) ?: return false
                val to = (cmd.toIndex ?: return false).coerceIn(0, p.items.lastIndex)
                if (to == i) return false
                val current = p.current
                val items = p.items.toMutableList().apply { add(to, removeAt(i)) }
                setPlaylist(p.copy(items = items, currentIndex = current?.let { c -> items.indexOfFirst { it.itemId == c.itemId } } ?: -1))
                true
            }
            CmdAction.PLAY_NOW -> {
                val i = indexOf(cmd.itemId) ?: return false
                if (cmd.itemId in p.unavailable) return false
                cue(i, play = true, startMs = cmd.positionMs ?: 0)
                true
            }
            CmdAction.NEXT -> {
                val i = nextPlayable(p.currentIndex, wrap = p.loop) ?: return false
                cue(i, play = state.playing || state.waiting)
                true
            }
            CmdAction.PREVIOUS -> {
                if (state.itemId != null && state.positionAt(now()) > RESTART_MS) {
                    seekTo(0)
                    return true
                }
                val i = previousPlayable(p.currentIndex) ?: return false
                cue(i, play = state.playing || state.waiting)
                true
            }
            CmdAction.SEEK -> {
                if (state.itemId == null) return false
                seekTo(cmd.positionMs ?: return false)
                true
            }
            CmdAction.PLAY -> {
                when {
                    state.itemId == null -> {
                        val i = nextPlayable(-1, wrap = false) ?: return false
                        cue(i, play = true)
                    }
                    state.playing || state.waiting -> return false
                    else -> {
                        val pos = if (state.durationMs > 0 && state.anchorPositionMs >= state.durationMs) 0 else state.anchorPositionMs
                        if (allReady()) {
                            publish(state.copy(playing = true, anchorMeshNs = now() + lead() * 1_000_000, anchorPositionMs = pos))
                        } else {
                            // Someone hasn't loaded this video yet: wait for them (at most 4 s), as for a new item.
                            waitingSinceNs = now()
                            publish(state.copy(waiting = true, anchorMeshNs = now(), anchorPositionMs = pos))
                        }
                    }
                }
                true
            }
            CmdAction.SET_RATE -> {
                // Podcasts at 1.5×: re-anchored where everyone is now, so nobody stops; players pick up the new speed.
                val r = cmd.rate ?: return false
                if (state.itemId == null || r < MIN_RATE || r > MAX_RATE || r == state.rate) return false
                val t = now()
                publish(state.copy(rate = r, anchorMeshNs = t, anchorPositionMs = state.positionAt(t)))
                true
            }
            CmdAction.PAUSE -> {
                if (!state.playing && !state.waiting) return false
                val t = now()
                publish(state.copy(playing = false, waiting = false, anchorMeshNs = t, anchorPositionMs = state.positionAt(t)))
                true
            }
            CmdAction.SET_LOOP -> {
                val loop = cmd.loop ?: !p.loop
                if (loop == p.loop) return false
                setPlaylist(p.copy(loop = loop))
                true
            }
            CmdAction.BOOKMARK -> {
                val itemId = cmd.itemId ?: state.itemId ?: return false
                if (indexOf(itemId) == null) return false
                val pos = cmd.positionMs ?: if (itemId == state.itemId) state.positionAt(now()) else 0
                val b = Bookmark(java.util.UUID.randomUUID().toString().take(12), itemId, pos,
                    (cmd.label ?: "").trim().take(60), from, System.currentTimeMillis())
                setPlaylist(p.copy(bookmarks = (p.bookmarks + b).takeLast(MAX_BOOKMARKS)))
                true
            }
            CmdAction.UNBOOKMARK -> {
                if (p.bookmarks.none { it.id == cmd.bookmarkId }) return false
                setPlaylist(p.copy(bookmarks = p.bookmarks.filter { it.id != cmd.bookmarkId }))
                true
            }
            CmdAction.CLEAR -> {
                if (p.items.isEmpty()) return false
                setPlaylist(p.copy(items = emptyList(), currentIndex = -1, bookmarks = emptyList()))
                stop()
                true
            }
            CmdAction.SHUFFLE_REST -> {
                val from0 = p.currentIndex + 1
                if (p.items.size - from0 < 2) return false
                val items = p.items.take(from0) + p.items.drop(from0).shuffled(random)
                setPlaylist(p.copy(items = items))
                true
            }
        }
    }

    /** Call a few times a second: ends the ready wait, and moves on at the end of an item. */
    @Synchronized
    fun tick() {
        val t = now()
        val s = state
        if (s.waiting && (t - waitingSinceNs) / 1_000_000 >= readyWaitMs) go()
        if (s.playing && s.durationMs > 0 && s.positionAt(t) >= s.durationMs) {
            val next = nextPlayable(playlist.currentIndex, wrap = playlist.loop)
            if (next != null) cue(next, play = true)
            else publish(s.copy(playing = false, anchorMeshNs = t, anchorPositionMs = s.durationMs))
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun indexOf(itemId: String?) = playlist.items.indexOfFirst { it.itemId == itemId }.takeIf { it >= 0 }

    private fun available(i: Int) = playlist.items[i].itemId !in playlist.unavailable

    private fun nextPlayable(after: Int, wrap: Boolean): Int? {
        val n = playlist.items.size
        if (n == 0) return null
        for (step in 1..n) {
            val i = after + step
            if (i >= n && !wrap) return null
            val j = ((i % n) + n) % n
            if (available(j)) return j
        }
        return null
    }

    private fun previousPlayable(before: Int): Int? {
        for (i in (before - 1) downTo 0) if (available(i)) return i
        return null
    }

    /** Makes item [index] current: everyone loads it, then it starts (or stays paused at [startMs]). */
    private fun cue(index: Int, play: Boolean, startMs: Long = 0) {
        val item = playlist.items[index]
        setPlaylist(playlist.copy(currentIndex = index))
        ready.clear()
        val t = now()
        waitingSinceNs = t
        publish(
            PlaybackState(
                term = term, epoch = state.epoch, itemId = item.itemId, contentHash = item.contentHash,
                durationMs = item.durationMs, playing = false, waiting = play,
                anchorMeshNs = t, anchorPositionMs = startMs,
            )
        )
        if (play && members.isEmpty()) go()
    }

    private fun go() {
        if (!state.waiting) return
        publish(state.copy(waiting = false, playing = true, anchorMeshNs = now() + lead() * 1_000_000))
    }

    private fun seekTo(positionMs: Long) {
        val pos = positionMs.coerceIn(0, if (state.durationMs > 0) state.durationMs else Long.MAX_VALUE)
        val t = now()
        publish(
            if (state.playing) state.copy(anchorMeshNs = t + lead() * 1_000_000, anchorPositionMs = pos)
            else state.copy(anchorMeshNs = t, anchorPositionMs = pos)
        )
    }

    private fun stop() {
        setPlaylist(playlist.copy(currentIndex = -1))
        publish(PlaybackState(term = term, epoch = state.epoch, anchorMeshNs = now()))
    }

    private fun refreshAvailability() {
        if (missing(playlist) != playlist.unavailable) setPlaylist(playlist)
    }

    private fun setPlaylist(p: PlaylistState) {
        val withMissing = p.copy(unavailable = missing(p))
        playlist = withMissing.copy(term = term, version = playlist.version + 1)
        onPlaylist(playlist)
    }

    private fun publish(s: PlaybackState) {
        state = s.copy(term = term, epoch = state.epoch + 1)
        onState(state)
    }
}
