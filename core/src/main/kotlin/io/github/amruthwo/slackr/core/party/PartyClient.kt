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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import io.github.amruthwo.slackr.core.Burst
import io.github.amruthwo.slackr.core.ChatDelete
import io.github.amruthwo.slackr.core.ChatHistory
import io.github.amruthwo.slackr.core.ChatMirror
import io.github.amruthwo.slackr.core.ChatMsg
import io.github.amruthwo.slackr.core.ChatImage
import io.github.amruthwo.slackr.core.React
import io.github.amruthwo.slackr.core.Typing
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
    /** This device's key pair for private messages (none: it can't send or get them). */
    private val dmKeys: io.github.amruthwo.slackr.core.crypto.Nacl.KeyPair? = null,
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
    private val mirror = ChatMirror()
    private val _chat = MutableStateFlow<List<ChatMsg>>(emptyList())
    override val chat: StateFlow<List<ChatMsg>> = _chat
    private val _typing = MutableStateFlow<Map<String, Long>>(emptyMap())
    override val typing: StateFlow<Map<String, Long>> = _typing

    private val _mod = MutableStateFlow(io.github.amruthwo.slackr.core.ModState())
    override val mod: StateFlow<io.github.amruthwo.slackr.core.ModState> = _mod
    override fun moderate(cmd: io.github.amruthwo.slackr.core.ModCmd) = send(cmd)

    /** Every DM key seen in this party, so a message still opens after its sender has left. */
    private val dmKeyBook = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    private val inbox by lazy { io.github.amruthwo.slackr.core.DmInbox(_me.value.nodeId, dmKeys) { dmKeyBook[it] } }
    private val _dms = MutableStateFlow<List<io.github.amruthwo.slackr.core.DmMsg>>(emptyList())
    override val dms: StateFlow<List<io.github.amruthwo.slackr.core.DmMsg>> = _dms

    override fun sendDm(to: String, text: String, replyTo: String?): Boolean {
        val dm = inbox.send(to, text, replyTo, System.currentTimeMillis()) ?: return false
        send(dm)
        _dms.value = inbox.all()
        return true
    }

    override fun dmSafetyCode(nodeId: String): String? {
        val mine = dmKeys?.public ?: return null
        return io.github.amruthwo.slackr.core.DmBox.safetyCode(mine, dmKeyBook[nodeId] ?: return null)
    }
    private val _bursts = MutableSharedFlow<Burst>(extraBufferCapacity = 64)
    override val bursts: SharedFlow<Burst> = _bursts
    /** How many times the link has been made (1 = never dropped). */
    @Volatile var linkCount = 0
        private set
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
    override fun postChat(msg: ChatMsg) = send(msg)
    override fun imageUrl(hash: String) = "http://$hostAddress:${hostPorts.http}/img/$hash?a=$mediaToken"
    override fun uploadImage(bytes: ByteArray): ChatImage? = runCatching {
        val c = java.net.URL("http://$hostAddress:${hostPorts.http}/upload?a=$mediaToken").openConnection() as java.net.HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = 5_000; c.readTimeout = 30_000
        c.setFixedLengthStreamingMode(bytes.size)
        c.setRequestProperty("Content-Type", "application/octet-stream")
        c.outputStream.use { it.write(bytes) }
        if (c.responseCode != 200) null
        else Wire.json.decodeFromString(ChatImage.serializer(), c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))
    }.getOrNull()
    override fun react(msgId: String, emoji: String) = send(React(msgId, emoji))
    override fun deleteChat(msgId: String) = send(ChatDelete(msgId))
    override fun typing() = send(Typing())
    override fun burst(emoji: String) = send(Burst(emoji))

    override fun updateProfile(profile: Profile) {
        _me.value = profile
        send(ProfileMsg(profile))
    }

    /**
     * Queues [msg] for the link's sender thread. Callers are often the UI thread, where Android forbids network
     * use: sending there threw, and the link dropped every time the player reported its numbers.
     */
    private fun send(msg: Msg) {
        if (transport == null) return
        outbox.offer(Wire.encode(msg))
    }

    private val outbox = java.util.concurrent.LinkedBlockingQueue<String>(1_000)

    private fun sendLoop(t: Transport) {
        try {
            while (!stopped) {
                val text = outbox.take()
                t.send(text)
            }
        } catch (e: InterruptedException) {
            // link closed
        } catch (e: Exception) {
            t.close()
        }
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
                linkCount++
                clock.reset()
                lastState = null
                lastPlaylistVersion = -1
                t.send(Wire.encode(Hello(profile = _me.value, appVersion = platform.build.versionName,
                    capabilities = Capabilities(canHost = true, fullFlavor = platform.fullFlavor),
                    meshId = meshId, httpPort = http.boundPort)))
                val pinger = thread(name = "party-ping", isDaemon = true) { pingLoop(t) }
                val sender = thread(name = "party-send", isDaemon = true) { sendLoop(t) }
                try {
                    receiveLoop(t)
                } finally {
                    pinger.interrupt()
                    sender.interrupt()
                    outbox.clear()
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
                is ChatHistory -> _chat.value = mirror.reset(msg.messages)
                is ChatMsg -> _chat.value = mirror.apply(msg)
                is Typing -> if (msg.nodeId.isNotEmpty()) _typing.value = _typing.value + (msg.nodeId to System.currentTimeMillis())
                is Burst -> _bursts.tryEmit(msg)
                is io.github.amruthwo.slackr.core.Dm -> inbox.receive(msg)?.let { _dms.value = inbox.all() }
                is io.github.amruthwo.slackr.core.ModState -> if (msg.version >= _mod.value.version || msg.owner != _mod.value.owner) _mod.value = msg
                is io.github.amruthwo.slackr.core.Held -> _status.value = LinkStatus.WAITING
                is Roster -> {
                    msg.members.forEach { m -> io.github.amruthwo.slackr.core.DmBox.decodeKey(m.profile.dmKey)?.let { dmKeyBook[m.profile.nodeId] = it } }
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
