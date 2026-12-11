// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.party

import io.github.amruthwo.slackr.core.DmMsg
import io.github.amruthwo.slackr.core.Cmd
import io.github.amruthwo.slackr.core.Item
import io.github.amruthwo.slackr.core.Member
import io.github.amruthwo.slackr.core.MeshInfo
import io.github.amruthwo.slackr.core.NodeStats
import io.github.amruthwo.slackr.core.PeerBuild
import io.github.amruthwo.slackr.core.PlaybackState
import io.github.amruthwo.slackr.core.PlaylistState
import io.github.amruthwo.slackr.core.Ports
import io.github.amruthwo.slackr.core.Profile
import io.github.amruthwo.slackr.core.net.Source
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharedFlow
import io.github.amruthwo.slackr.core.Burst
import io.github.amruthwo.slackr.core.Chat
import io.github.amruthwo.slackr.core.ChatMsg
import io.github.amruthwo.slackr.core.ChatImage
import io.github.amruthwo.slackr.core.VideoRef

/** What a party needs from the device it runs on. */
interface Platform {
    /** A monotonic clock, ns (SystemClock.elapsedRealtimeNanos on Android). */
    fun nowNs(): Long
    /** A file this device contributed, by content hash. */
    fun localMedia(contentHash: String): Source?
    /** A file of the web client (`index.html`, `app.js`, `icons/icon-192.png`…), or null. */
    fun webAsset(path: String): Source? = null
    fun thumbnail(contentHash: String): Source? = null
    /** This app's own APK, for phones nearby to install or update from. */
    fun apk(): Source? = null
    val build: PeerBuild
    val fullFlavor: Boolean get() = false
    /** Files and links from the browsers this device serves (Android phones), or null. */
    val webAdds: WebAdds? get() = null
    fun log(text: String) {}
    /** The cache of videos this device passes on (SPEC §6.2), or null for none. */
    val relayCache: io.github.amruthwo.slackr.core.net.RelayCache? get() = null
    /** This device's IPv4 addresses, for others to find it if it takes over hosting. */
    fun addresses(): List<String> = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<java.net.Inet4Address>().map { it.hostAddress!! }
    }.getOrDefault(emptyList())
}

/** Ports a node listens on. Tests run several nodes on one machine, so they can differ from the defaults. */
data class NodePorts(val peer: Int = Ports.PEER, val http: Int = Ports.HTTP)

enum class LinkStatus { CONNECTING, CONNECTED, RECONNECTING, REFUSED, STOPPED, /** In the lobby until a moderator lets us in. */ WAITING }

data class ClockInfo(val ready: Boolean, val offsetNs: Long, val bestRttNs: Long, val samples: Int)

/** A watch party as seen from this device, whether it hosts or joined. */
interface Party {
    val isHost: Boolean
    val me: StateFlow<Profile>
    val mesh: StateFlow<MeshInfo?>
    val playlist: StateFlow<PlaylistState>
    val state: StateFlow<PlaybackState>
    val roster: StateFlow<List<Member>>
    val status: StateFlow<LinkStatus>
    /** Why the link was refused, when [status] is REFUSED. */
    val problem: StateFlow<String?>
    val httpPort: Int

    /** Mesh time now, or null while the clock isn't synced yet. */
    fun meshNow(): Long?
    fun clockInfo(): ClockInfo
    /** Where this device's player should fetch an item. */
    fun mediaUrl(contentHash: String): String?
    /** The host's address as seen from here ("127.0.0.1" on the host). */
    val hostAddress: String?
    /** Where the other Android phones in the party can be reached from here (to update from one, say). */
    val phoneAddresses: List<String> get() = emptyList()

    fun command(cmd: Cmd)
    /** Adds a file this device has. */
    fun contribute(item: Item, forNodeId: String? = null) = command(Cmd(io.github.amruthwo.slackr.core.CmdAction.ADD, item = item, forNodeId = forNodeId))
    fun ready(itemId: String)
    fun reportStats(stats: NodeStats)
    fun updateProfile(profile: Profile)
    fun stop()

    // ------------------------------------------------------------------ chat

    /** The group room, oldest first. */
    val chat: StateFlow<List<ChatMsg>>
    /** Who's typing: node id → when we heard (wall ms). Older than 4 s means they stopped. */
    val typing: StateFlow<Map<String, Long>>
    /** Live reactions from others, to float over the video. */
    val bursts: SharedFlow<Burst>

    fun postChat(msg: ChatMsg)
    fun react(msgId: String, emoji: String)
    fun deleteChat(msgId: String)
    /** For a browser behind this phone: ask the party to download a link for it (see [io.github.amruthwo.slackr.core.LinkAsk]). */
    fun postAsk(msgId: String, ask: io.github.amruthwo.slackr.core.LinkAsk)
    /** Takes on, declines or reports on a download request (see [io.github.amruthwo.slackr.core.AskAnswer]). */
    fun answerAsk(answer: io.github.amruthwo.slackr.core.AskAnswer)
    fun typing()
    fun burst(emoji: String)
    /** Where to load a chat picture from. */
    fun imageUrl(hash: String): String
    /** Uploads a picture or GIF to the host (blocking: call off the main thread). Null if it was refused. */
    fun uploadImage(bytes: ByteArray): ChatImage?

    // ------------------------------------------------------------------ moderation

    /** The party's mode, moderators, mutes, suggestions and so on (from the host). */
    val mod: StateFlow<io.github.amruthwo.slackr.core.ModState>
    /** Trivia night (and later games): what's on, as the host runs it. */
    val game: StateFlow<io.github.amruthwo.slackr.core.GameState>
    fun gameCmd(cmd: io.github.amruthwo.slackr.core.GameCmd)
    /** The other party games (Blamr, Sketchy, …): what's on, as the host runs it. */
    val play: StateFlow<io.github.amruthwo.slackr.core.PlayState>
    /** What only this person may see in the game that's on (their cards, their role, their word). */
    val secret: StateFlow<io.github.amruthwo.slackr.core.PlaySecret?>
    /** Sketchy's drawing so far. */
    val ink: StateFlow<io.github.amruthwo.slackr.core.InkBoard>
    fun playCmd(cmd: io.github.amruthwo.slackr.core.PlayCmd)
    /** Sketchy: part of a stroke, from the one drawing. */
    fun draw(ink: io.github.amruthwo.slackr.core.Ink)
    /** A moderation request; the host checks it's allowed. */
    fun moderate(cmd: io.github.amruthwo.slackr.core.ModCmd)

    /** Private messages to and from this device, oldest first. */
    val dms: StateFlow<List<DmMsg>>
    /** Sends a private message, sealed so only [to] can read it. False if one of you can't get them (an older app). */
    fun sendDm(to: String, text: String, replyTo: String? = null): Boolean
    /** The safety code for a DM conversation with [nodeId], to compare on both screens; null if there's no key. */
    fun dmSafetyCode(nodeId: String): String?

    /** Sends [text] to the room. `@1:23` in it points at that moment of what's playing. */
    fun sendChat(text: String, replyTo: String? = null, image: ChatImage? = null) {
        val itemId = state.value.itemId
        val ref = Chat.timestampMs(text)?.let { ms ->
            itemId?.let { id -> VideoRef(id, ms, playlist.value.items.firstOrNull { it.itemId == id }?.title ?: "") }
        }
        postChat(ChatMsg(msgId = newMsgId(), text = text, replyTo = replyTo, videoRef = ref, image = image))
    }
}

fun newMsgId(): String = java.util.UUID.randomUUID().toString().replace("-", "").take(20)
