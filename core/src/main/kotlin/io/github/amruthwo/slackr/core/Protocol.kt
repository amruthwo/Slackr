// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Wire constants. Bump [PROTOCOL_VERSION] for any breaking change, including a rebrand. */
object Ports {
    const val PROTOCOL_VERSION = 2
    /** UDP broadcast beacons on a LAN. */
    const val BEACON = 47640
    /** TCP links between peers. */
    const val PEER = 47641
    /** HTTP: media, web client, WebSocket, /apk and /version. */
    const val HTTP = 47642
}

/**
 * Messages. One JSON object each, class discriminator `t`. Between Android peers they travel as
 * length-prefixed frames on [Ports.PEER]; browsers send the same JSON over a WebSocket at `/ws`.
 *
 * Phase 2 is one hop (everyone talks to the host, which is also the sequencer), so messages don't carry the
 * flooding envelope (msgId, ttl, hops) yet; Phase 5 adds it. Fields are additive-only: unknown keys are ignored
 * and unknown `t` values are dropped, so newer peers can mix with older ones.
 * All `*Ns` times are on a monotonic clock; `*MeshNs` times are on the timekeeper's clock.
 */
@Serializable
sealed interface Msg

@Serializable
data class Capabilities(
    val canHost: Boolean = false,
    val canBridge: Boolean = false,
    val fullFlavor: Boolean = false,
    val isWeb: Boolean = false,
)

/** Joiner → host, first message on a link. */
@Serializable @SerialName("hello")
data class Hello(
    val protocol: Int = Ports.PROTOCOL_VERSION,
    val profile: Profile,
    val appVersion: String,
    val capabilities: Capabilities = Capabilities(),
    /** The mesh the joiner expects (from the invite), or null when it found the host some other way. */
    val meshId: String? = null,
    /** Where the joiner serves the videos it contributes. */
    val httpPort: Int = Ports.HTTP,
) : Msg

/** Host → joiner, the reply to [Hello]. */
@Serializable @SerialName("welcome")
data class Welcome(
    val protocol: Int = Ports.PROTOCOL_VERSION,
    val profile: Profile,
    val appVersion: String,
    val mesh: MeshInfo,
    /** Who keeps time and orders commands. The host, in Phase 2. */
    val sequencer: String,
    /** The host's own hotspot, so an Android joiner can remember it. Not sent to browsers. */
    val wifi: WifiCredentials? = null,
) : Msg

/** Host → joiner when it won't take the link (wrong protocol version, wrong mesh). */
@Serializable @SerialName("refuse")
data class Refuse(val reason: String) : Msg

@Serializable
data class MeshInfo(val meshId: String, val name: String)

@Serializable
data class WifiCredentials(val ssid: String, val passphrase: String)

/** Clock probe, as RTH. */
@Serializable @SerialName("ping")
data class Ping(val seq: Int, val clientSendNs: Long) : Msg

@Serializable @SerialName("pong")
data class Pong(
    val seq: Int,
    val clientSendNs: Long,
    val serverRecvNs: Long,
    val serverSendNs: Long,
    /** The answering node's own offset to mesh time (0 for the timekeeper); hops add up in Phase 5. */
    val meshOffsetNs: Long = 0,
) : Msg

/**
 * What should be playing and where. Only the sequencer issues these; nodes never apply one older
 * than what they have, ordered by (term, epoch).
 */
@Serializable @SerialName("state")
data class PlaybackState(
    val term: Long = 0,
    val epoch: Long = 0,
    val itemId: String? = null,
    val contentHash: String? = null,
    val durationMs: Long = 0,
    val playing: Boolean = false,
    /** Mesh time at which playback is (or will be) at [anchorPositionMs]. */
    val anchorMeshNs: Long = 0,
    val anchorPositionMs: Long = 0,
    val rate: Double = 1.0,
    /** A new item is loading: the sequencer waits for nodes to report [Ready] (at most 4 s) before starting. */
    val waiting: Boolean = false,
) : Msg {
    /** Where playback should be at mesh time [meshNs]. Before the anchor time a playing state holds at the anchor. */
    fun positionAt(meshNs: Long): Long {
        if (!playing) return anchorPositionMs
        val elapsedMs = ((meshNs - anchorMeshNs) / 1_000_000 * rate).toLong()
        val pos = anchorPositionMs + maxOf(0L, elapsedMs)
        return if (durationMs > 0) minOf(pos, durationMs) else pos
    }

    fun isNewerThan(other: PlaybackState?): Boolean =
        other == null || term > other.term || (term == other.term && epoch > other.epoch)
}

/** Node → sequencer: it has buffered the start of [itemId]. */
@Serializable @SerialName("ready")
data class Ready(val itemId: String, val bufferedMs: Long = 0) : Msg

@Serializable
enum class CmdAction { ADD, REMOVE, MOVE, PLAY_NOW, NEXT, PREVIOUS, SEEK, PLAY, PAUSE, SET_LOOP, SHUFFLE_REST, CLEAR, BOOKMARK, UNBOOKMARK }

/** A playback or playlist command, sent to the sequencer, which checks and applies it. */
@Serializable @SerialName("cmd")
data class Cmd(
    val action: CmdAction,
    val itemId: String? = null,
    val toIndex: Int? = null,
    val positionMs: Long? = null,
    val loop: Boolean? = null,
    /** For [CmdAction.ADD]. */
    val item: Item? = null,
    /** For [CmdAction.BOOKMARK] (its label) and [CmdAction.UNBOOKMARK] (its id). */
    val label: String? = null,
    val bookmarkId: String? = null,
) : Msg

/** The community playlist. */
@Serializable @SerialName("playlist")
data class PlaylistState(
    val term: Long = 0,
    val version: Long = 0,
    val items: List<Item> = emptyList(),
    /** Index in [items] of the current item, or -1. */
    val currentIndex: Int = -1,
    val loop: Boolean = false,
    /** Items none of whose sources are here right now. They're skipped. */
    val unavailable: List<String> = emptyList(),
    /** Group bookmarks: moments to come back to (after lunch, next session). */
    val bookmarks: List<Bookmark> = emptyList(),
) : Msg {
    val current: Item? get() = items.getOrNull(currentIndex)
}

@Serializable
data class Bookmark(val id: String, val itemId: String, val positionMs: Long, val label: String = "", val by: String = "", val atMs: Long = 0)

/** A video in the playlist. Media is addressed by [contentHash], served at `/media/<contentHash>`. */
@Serializable
data class Item(
    val itemId: String,
    val contentHash: String,
    val title: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int = 0,
    val height: Int = 0,
    val videoCodec: String = "",
    val audioCodec: String = "",
    /** MIME type of the file, e.g. "video/mp4". */
    val container: String = "",
    val contributor: Contributor,
    /** Mesh time when it was added. */
    val addedAt: Long = 0,
    /** Node ids that have the whole file. */
    val sources: List<String> = emptyList(),
)

@Serializable
data class Contributor(val nodeId: String, val name: String)

/** A profile change. Signed from Phase 3. */
@Serializable @SerialName("profile")
data class ProfileMsg(val profile: Profile) : Msg

/**
 * Who's here, from the host (Phase 2 stand-in for beacons and presence).
 * Includes each member's latest sync numbers for the People tab and the stats overlay.
 */
@Serializable @SerialName("roster")
data class Roster(val members: List<Member> = emptyList()) : Msg

@Serializable
data class Member(
    val profile: Profile,
    val isHost: Boolean = false,
    val hops: Int = 1,
    val stats: NodeStats? = null,
)

/** Node → host about every 2 s: its sync numbers. */
@Serializable @SerialName("stats")
data class NodeStats(
    val syncErrorMs: Double = 0.0,
    val clockRttMs: Double = -1.0,
    val speed: Double = 1.0,
    val buffering: Boolean = false,
    val bufferAheadMs: Long = 0,
    val watching: Boolean = true,
) : Msg

/** A debug line from a browser (which has no log of its own), written to the host's log. */
@Serializable @SerialName("log")
data class ClientLog(val text: String) : Msg

object Wire {
    val json = Json {
        classDiscriminator = "t"
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(msg: Msg): String = json.encodeToString(Msg.serializer(), msg)

    /** Null for unparseable messages or unknown types. */
    fun decode(text: String): Msg? = try {
        json.decodeFromString(Msg.serializer(), text)
    } catch (e: Exception) {
        null
    }
}
