// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlinx.serialization.Serializable

/**
 * A room the host can reopen later: the same party key, name and hotspot (so everyone's phone reconnects by itself),
 * with its playlist, bookmarks, where playback was, and the chat. Kept on the host's phone only.
 */
@Serializable
data class RoomSnapshot(
    val mesh: Mesh,
    val playlist: PlaylistState = PlaylistState(),
    val positionMs: Long = 0,
    val chat: List<ChatMsg> = emptyList(),
    /** The party's rules: mode, moderators, bans and so on. */
    val mod: ModState? = null,
    /** Today's trivia board. */
    val daily: Daily? = null,
    val savedAtMs: Long = 0,
)
