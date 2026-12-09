// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.party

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
    fun log(text: String) {}
}

/** Ports a node listens on. Tests run several nodes on one machine, so they can differ from the defaults. */
data class NodePorts(val peer: Int = Ports.PEER, val http: Int = Ports.HTTP)

enum class LinkStatus { CONNECTING, CONNECTED, RECONNECTING, REFUSED, STOPPED }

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

    fun command(cmd: Cmd)
    /** Adds a file this device has. */
    fun contribute(item: Item) = command(Cmd(io.github.amruthwo.slackr.core.CmdAction.ADD, item = item))
    fun ready(itemId: String)
    fun reportStats(stats: NodeStats)
    fun updateProfile(profile: Profile)
    fun stop()
}
