// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.net

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue

/**
 * What's waiting to go to one person. Whole-state messages (the playlist, playback, who's here, the rules, a game's
 * state) replace an older copy still waiting rather than queueing behind it: someone on a slow link gets the latest,
 * and a burst of changes (a thousand songs added) can't pile up copies until the phone runs out of memory.
 * Everything else (chat, private messages) goes in order. [offer] is false once [limit] is reached: they're hopelessly behind.
 */
class Outbox(private val limit: Int = 5_000) {
    private class Latest(val key: String)
    private val queue = LinkedBlockingQueue<Any>()
    private val latest = ConcurrentHashMap<String, String>()

    fun offer(text: String): Boolean {
        val key = keyOf(text)
        if (key == null) return queue.size < limit && queue.offer(text)
        // Already one waiting: swap in the new one, keeping its place.
        if (latest.put(key, text) == null) queue.offer(Latest(key))
        return true
    }

    /** The next message, waiting if there's none. */
    fun take(): String {
        while (true) {
            when (val e = queue.take()) {
                is String -> return e
                is Latest -> latest.remove(e.key)?.let { return it }
            }
        }
    }

    fun clear() { queue.clear(); latest.clear() }
    val size get() = queue.size

    companion object {
        private val STATE_TYPES = listOf("playlist", "state", "roster", "mod", "heirs", "game", "play")
        private val PREFIXES = STATE_TYPES.associateBy { "{\"t\":\"$it\"" }

        /** The message's type if it's one whose latest copy is all that matters, else null. */
        fun keyOf(text: String): String? {
            if (!text.startsWith("{\"t\":\"")) return null
            for ((prefix, type) in PREFIXES) if (text.startsWith(prefix) && text.length > prefix.length && text[prefix.length] == ',') return type
            return null
        }
    }
}
