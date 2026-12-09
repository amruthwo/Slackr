// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.party

import io.github.amruthwo.slackr.core.Capabilities
import io.github.amruthwo.slackr.core.ClockSync
import io.github.amruthwo.slackr.core.Cmd
import io.github.amruthwo.slackr.core.Hello
import io.github.amruthwo.slackr.core.Member
import io.github.amruthwo.slackr.core.MeshInfo
import io.github.amruthwo.slackr.core.Msg
import io.github.amruthwo.slackr.core.NodeStats
import io.github.amruthwo.slackr.core.Ping
import io.github.amruthwo.slackr.core.PlaybackState
import io.github.amruthwo.slackr.core.PlaylistState
import io.github.amruthwo.slackr.core.Pong
import io.github.amruthwo.slackr.core.Ports
import io.github.amruthwo.slackr.core.Profile
import io.github.amruthwo.slackr.core.ProfileMsg
import io.github.amruthwo.slackr.core.Ready
import io.github.amruthwo.slackr.core.Refuse
import io.github.amruthwo.slackr.core.Roster
import io.github.amruthwo.slackr.core.Welcome
import io.github.amruthwo.slackr.core.WifiCredentials
import io.github.amruthwo.slackr.core.Wire
import io.github.amruthwo.slackr.core.net.FrameTransport
import io.github.amruthwo.slackr.core.net.HttpServer
import io.github.amruthwo.slackr.core.net.Transport
import io.github.amruthwo.slackr.core.crypto.Link
import io.github.amruthwo.slackr.core.crypto.LinkRefused
import io.github.amruthwo.slackr.core.crypto.NotAHandshake
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Joined a party: one link to the host, which is also the timekeeper. Clock sync pings 10/s at first, then
 * 1/s. Reconnects by itself every 2 s if the link drops. Serves the videos this phone contributes
 * on its own HTTP port, for the host to pass on.
 */
class PartyClient(
    private val platform: Platform,
    profile: Profile,
    host: String,
    private val hostPorts: NodePorts = NodePorts(),
    private val myPorts: NodePorts = NodePorts(),
    private val meshId: String? = null,
    /** From the invitation: the link is sealed with it, and media URLs carry a token made from it. */
    private val meshKey: String,
    /** The host shared its hotspot: remember it. */
    private val onWifi: (WifiCredentials) -> Unit = {},
    /**
     * Opens the TCP link. On Android, a joiner that connected to the host's hotspot with a network request must
     * open sockets on that network.
     */
    private val connect: (InetSocketAddress, Int) -> Socket = { addr, timeout -> Socket().also { it.connect(addr, timeout) } },
) : Party {
    override val isHost = false
    override val hostAddress: String = host
    private val _me = MutableStateFlow(profile)
    override val me: StateFlow<Profile> = _me
    private val _mesh = MutableStateFlow<MeshInfo?>(null)
    override val mesh: StateFlow<MeshInfo?> = _mesh
    private val _playlist = MutableStateFlow(PlaylistState())
    override val playlist: StateFlow<PlaylistState> = _playlist
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state
    private val _roster = MutableStateFlow<List<Member>>(emptyList())
    override val roster: StateFlow<List<Member>> = _roster
    private val _status = MutableStateFlow(LinkStatus.CONNECTING)
    override val status: StateFlow<LinkStatus> = _status
    private val _problem = MutableStateFlow<String?>(null)
    override val problem: StateFlow<String?> = _problem
    override val httpPort get() = http.boundPort

    private val mediaToken = Link.mediaToken(meshKey)
    private val clock = ClockSync()
    @Volatile private var transport: Transport? = null
    @Volatile private var stopped = false
    @Volatile private var lastState: PlaybackState? = null
    @Volatile private var lastPlaylistVersion = -1L

    private val http = HttpServer(
        myPorts.http,
        resolve = NodeHttp(platform, upstream = { null }, serveWeb = false, mediaToken = mediaToken)::resolve,
        onWebSocket = { it.close() },
        log = platform::log,
    )

    fun start() {
        runCatching { http.start() }.onFailure { platform.log("couldn't serve media on ${myPorts.http}: $it") }
        thread(name = "party-link", isDaemon = true) { linkLoop() }
    }

    override fun stop() {
        stopped = true
        transport?.close()
        http.stop()
        _status.value = LinkStatus.STOPPED
    }

    // ------------------------------------------------------------------ Party

    override fun meshNow(): Long? = if (clock.isReady && _status.value == LinkStatus.CONNECTED) clock.toServer(platform.nowNs()) else null
    override fun clockInfo() = ClockInfo(clock.isReady, clock.offsetNs, clock.bestRttNs, clock.sampleCount)

    override fun mediaUrl(contentHash: String): String =
        if (platform.localMedia(contentHash) != null) "http://127.0.0.1:${http.boundPort}/media/$contentHash?a=$mediaToken"
        else "http://$hostAddress:${hostPorts.http}/media/$contentHash?a=$mediaToken"

    override fun command(cmd: Cmd) = send(cmd)
    override fun ready(itemId: String) = send(Ready(itemId))
    override fun reportStats(stats: NodeStats) = send(stats)
    override fun updateProfile(profile: Profile) {
        _me.value = profile
        send(ProfileMsg(profile))
    }

    private fun send(msg: Msg) {
        val t = transport ?: return
        runCatching { t.send(Wire.encode(msg)) }.onFailure { t.close() }
    }

    // ------------------------------------------------------------------ link

    private fun linkLoop() {
        var attempt = 0
        while (!stopped) {
            try {
                val socket = connect(InetSocketAddress(hostAddress, hostPorts.peer), 4_000)
                socket.tcpNoDelay = true
                socket.soTimeout = 15_000
                val t = try {
                    Link.initiate(FrameTransport(socket), meshKey)
                } catch (e: LinkRefused) {
                    socket.close()
                    if (e.message == Link.WRONG_PARTY) { _problem.value = e.message; _status.value = LinkStatus.REFUSED; return }
                    throw e
                } catch (e: NotAHandshake) {
                    // An older host answering in the clear: show its refusal if it sent one.
                    socket.close()
                    _problem.value = (runCatching { Wire.decode(e.text) }.getOrNull() as? Refuse)?.reason
                        ?: "The party's host has an older version of the app. Ask them to update."
                    _status.value = LinkStatus.REFUSED
                    return
                }
                transport = t
                clock.reset()
                lastState = null
                lastPlaylistVersion = -1
                t.send(Wire.encode(Hello(profile = _me.value, appVersion = platform.build.versionName,
                    capabilities = Capabilities(canHost = true, fullFlavor = platform.fullFlavor),
                    meshId = meshId, httpPort = http.boundPort)))
                val pinger = thread(name = "party-ping", isDaemon = true) { pingLoop(t) }
                try {
                    receiveLoop(t)
                } finally {
                    pinger.interrupt()
                    t.close()
                    transport = null
                }
                attempt = 0
            } catch (e: Exception) {
                if (attempt++ % 10 == 0) platform.log("link to $hostAddress: $e")
            }
            if (stopped || _status.value == LinkStatus.REFUSED) return
            _status.value = LinkStatus.RECONNECTING
            Thread.sleep(2_000)
        }
    }

    private fun pingLoop(t: Transport) {
        val seq = AtomicInteger()
        try {
            while (!stopped) {
                val n = seq.getAndIncrement()
                t.send(Wire.encode(Ping(n, platform.nowNs())))
                Thread.sleep(if (n < 20) 100 else 1_000)
            }
        } catch (e: InterruptedException) {
            // link closed
        } catch (e: Exception) {
            t.close()
        }
    }

    private fun receiveLoop(t: Transport) {
        while (!stopped) {
            val text = t.receive() ?: return
            val recvNs = platform.nowNs()
            when (val msg = Wire.decode(text)) {
                is Pong -> clock.addSample(msg.clientSendNs, msg.serverRecvNs, msg.serverSendNs, recvNs)
                is Welcome -> {
                    _mesh.value = msg.mesh
                    msg.wifi?.let(onWifi)
                    _problem.value = null
                    _status.value = LinkStatus.CONNECTED
                }
                is Refuse -> {
                    _problem.value = msg.reason
                    _status.value = LinkStatus.REFUSED
                    return
                }
                is PlaybackState -> if (msg.isNewerThan(lastState)) {
                    lastState = msg
                    _state.value = msg
                }
                is PlaylistState -> if (msg.version > lastPlaylistVersion) {
                    lastPlaylistVersion = msg.version
                    _playlist.value = msg
                }
                is Roster -> {
                    _roster.value = msg.members
                    // The host may have added a suffix to our name to tell us apart.
                    msg.members.firstOrNull { it.profile.nodeId == _me.value.nodeId }?.let { m ->
                        if (m.profile.name != _me.value.name) _me.value = _me.value.copy(name = m.profile.name)
                    }
                }
                else -> {}
            }
        }
    }

    companion object {
        const val DEFAULT_PORT = Ports.PEER
    }
}
