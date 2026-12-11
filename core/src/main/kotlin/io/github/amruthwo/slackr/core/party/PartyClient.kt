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
    hostPorts: NodePorts = NodePorts(),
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
    /**
     * Be a bridge (SPEC §3.1): others can join the party through this phone, on [myPorts] (phones on the peer
     * port, browsers on the HTTP port), when it's on another network than the host, e.g. running its own hotspot.
     */
    private val bridge: Boolean = false,
    /** This device's node key: its moderation requests go out signed (SPEC §7). */
    private val keys: io.github.amruthwo.slackr.core.NodeKeys? = null,
    /**
     * The host went quiet and this phone is next in line (SPEC §5.1): start hosting with this. This client has
     * stopped by then, so its ports are free. Null: never take over.
     */
    private val onTakeOver: ((Takeover) -> Unit)? = null,
    /** This phone's own hotspot (extending the party) and its address there, for others to find it if it takes over. */
    private val reachWifi: () -> Pair<WifiCredentials, String?>? = { null },
) : Party {
    override val isHost = false
    private val originalHost = host
    private val originalPorts = hostPorts
    /** The phone this one is linked to: the host, a bridge, or whoever took over. */
    @Volatile private var hostPorts = hostPorts
    @Volatile private var parentHost = host
    override val hostAddress: String get() = parentHost
    override val phoneAddresses: List<String> get() = (listOf(parentHost) + _heirs.value.filter { it.nodeId != _me.value.nodeId }.flatMap { it.addresses }).distinct()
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
    private val _game = MutableStateFlow(io.github.amruthwo.slackr.core.GameState())
    override val game: StateFlow<io.github.amruthwo.slackr.core.GameState> = _game
    override fun gameCmd(cmd: io.github.amruthwo.slackr.core.GameCmd) = send(cmd)
    @Volatile private var lastGameVersion = -1L
    private val _play = MutableStateFlow(io.github.amruthwo.slackr.core.PlayState())
    override val play: StateFlow<io.github.amruthwo.slackr.core.PlayState> = _play
    private val _secret = MutableStateFlow<io.github.amruthwo.slackr.core.PlaySecret?>(null)
    override val secret: StateFlow<io.github.amruthwo.slackr.core.PlaySecret?> = _secret
    private val _ink = MutableStateFlow(io.github.amruthwo.slackr.core.InkBoard())
    override val ink: StateFlow<io.github.amruthwo.slackr.core.InkBoard> = _ink
    @Volatile private var lastPlayVersion = -1L
    override fun playCmd(cmd: io.github.amruthwo.slackr.core.PlayCmd) = send(cmd.copy(gameId = cmd.gameId ?: _play.value.gameId.ifEmpty { null }))
    override fun draw(ink: io.github.amruthwo.slackr.core.Ink) {
        _ink.value = _ink.value.with(ink.copy(by = me.value.nodeId)) // drawn here: shown at once, and the host's copy skipped
        send(ink)
    }

    override fun moderate(cmd: io.github.amruthwo.slackr.core.ModCmd) =
        send(keys?.let { io.github.amruthwo.slackr.core.ModSig.sign(cmd, it, System.currentTimeMillis()) } ?: cmd)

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

    private val parentBase get() = "http://$hostAddress:${hostPorts.http}"
    private val relay: Bridge? = if (!bridge) null else Bridge(
        platform, meshKey, myPorts.peer,
        sendUp = { text -> if (transport != null) outbox.offer(text) },
        meshNow = { local -> if (clock.isReady && _status.value == LinkStatus.CONNECTED) clock.toServer(local) else null },
        myId = profile.nodeId,
        banned = { id -> id in _mod.value.bans },
    )
    /** Announces the party on this phone's networks (it's extending the party), so phones nearby see it. */
    private val beacons = io.github.amruthwo.slackr.core.net.BeaconSender({
        val m = _mesh.value
        if (relay == null || m == null || _status.value != LinkStatus.CONNECTED) null
        else io.github.amruthwo.slackr.core.net.LanBeacon(meshId = m.meshId, name = m.name, hostName = _me.value.name,
            hostEmoji = _me.value.emoji, people = _roster.value.size, peerPort = relay.boundPort, httpPort = http.boundPort)
    })

    /** Extending the party: say so on the local networks every 2 s (or stop). */
    fun announce(on: Boolean) { if (on && relay != null) beacons.start() else beacons.stop() }

    /** People who joined through this phone (it's a bridge). */
    val bridged get() = relay?.people ?: 0
    /** The port phones join this bridge on. */
    val bridgePort get() = relay?.boundPort ?: 0

    /** Videos this phone doesn't have: from whoever behind this bridge added it, or else from the parent. */
    private fun mediaUpstream(contentHash: String): String? {
        val r = relay ?: return null
        val item = _playlist.value.items.firstOrNull { it.contentHash == contentHash }
        item?.sources?.forEach { src -> r.mediaBaseFor(src)?.let { return "$it/media/$contentHash" } }
        return "$parentBase/media/$contentHash"
    }

    private val http = HttpServer(
        myPorts.http,
        resolve = NodeHttp(platform, upstream = ::mediaUpstream, serveWeb = bridge, mediaToken = mediaToken,
            parent = if (bridge) ({ parentBase.takeIf { _status.value == LinkStatus.CONNECTED } }) else null)::resolve,
        onWebSocket = { t -> relay?.webSocket(t) ?: t.close() },
        log = platform::log,
    )

    fun start() {
        // A whole copy just came in: tell the host now, so the video outlives whoever added it.
        if (relay != null) platform.relayCache?.onCached = { _ ->
            platform.relayCache?.holding()?.let { send(io.github.amruthwo.slackr.core.Holding(it.take(500))) }
        }
        runCatching { http.start() }.onFailure { platform.log("couldn't serve media on ${myPorts.http}: $it") }
        relay?.let { r -> runCatching { r.start() }.onFailure { platform.log("couldn't bridge on ${myPorts.peer}: $it") } }
        thread(name = "party-link", isDaemon = true) { linkLoop() }
    }

    override fun stop() {
        stopped = true
        beacons.stop()
        transport?.close()
        relay?.stop()
        http.stop()
        _status.value = LinkStatus.STOPPED
    }

    // ------------------------------------------------------------------ Party

    override fun meshNow(): Long? = if (clock.isReady && _status.value == LinkStatus.CONNECTED) clock.toServer(platform.nowNs()) else null
    override fun clockInfo() = ClockInfo(clock.isReady, clock.offsetNs, clock.bestRttNs, clock.sampleCount)

    override fun mediaUrl(contentHash: String): String =
        // Through this phone's own server when it keeps copies: it plays from its cache as that fills (SPEC §6.2).
        if (platform.localMedia(contentHash) != null || (relay != null && platform.relayCache != null)) "http://127.0.0.1:${http.boundPort}/media/$contentHash?a=$mediaToken"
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
    override fun postAsk(msgId: String, ask: io.github.amruthwo.slackr.core.LinkAsk) = send(io.github.amruthwo.slackr.core.AskPost(msgId, ask))
    override fun answerAsk(answer: io.github.amruthwo.slackr.core.AskAnswer) = send(answer)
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

    // ------------------------------------------------------------------ losing the host, and finding who takes over (SPEC §5.1)

    private val _heirs = MutableStateFlow<List<io.github.amruthwo.slackr.core.Heir>>(emptyList())
    /** Who takes over if the host goes quiet, in order. */
    val heirs: StateFlow<List<io.github.amruthwo.slackr.core.Heir>> = _heirs
    private val _lostHost = MutableStateFlow(false)
    /** The host has gone quiet: looking for whoever takes over. */
    val lostHost: StateFlow<Boolean> = _lostHost
    @Volatile private var hostId = ""
    @Volatile private var hostSignKey: String? = null
    @Volatile private var hostTerm = 0L
    /** The host said it's leaving and this phone takes over. */
    @Volatile private var handoverTo: String? = null
    /**
     * Videos this phone contributed to a copy of the party that merged into this one (see [io.github.amruthwo.slackr.core.Moved]):
     * added again once the new host's playlist arrives, unless it has them already.
     */
    @Volatile var carry: List<io.github.amruthwo.slackr.core.Item> = emptyList()
    /** When the host was last heard from (this phone's clock); 0 = not yet. */
    @Volatile private var lastHeardNs = 0L
    /** When the host last answered (finished a handshake or welcomed this phone), even if that link then broke; 0 = not yet. */
    @Volatile private var lastReachedHostNs = 0L
    /** The offset to mesh time as last known, kept for taking over after the link has gone. */
    @Volatile private var lastOffsetNs: Long? = null

    private data class Target(val host: String, val ports: NodePorts)

    /** Where to look for the host now: the heirs (whoever the host named first), then where it was. */
    private fun candidates(): List<Target> {
        val me = _me.value.nodeId
        val hs = ordered().filter { it.nodeId != me }
        return hs.flatMap { h -> (listOfNotNull(h.hotspotHost) + h.addresses).distinct().map { Target(it, NodePorts(h.peerPort, h.httpPort)) } } +
            Target(originalHost, originalPorts) + Target(parentHost, hostPorts)
    }

    private fun ordered(): List<io.github.amruthwo.slackr.core.Heir> {
        val hs = _heirs.value
        val named = handoverTo ?: return hs
        return hs.filter { it.nodeId == named } + hs.filter { it.nodeId != named }
    }

    /**
     * Next in line (or named by the host as it left): this phone takes over once the host has been quiet for
     * [LOST_MS], and [STAGGER_MS] more for each phone ahead of it that hasn't turned up as the new host.
     */
    private fun myTurn(quietMs: Long): Boolean {
        if (onTakeOver == null || relay == null || hostId.isEmpty()) return false
        // The host answered just now: it's there, only this phone's link keeps breaking. Taking over would split the
        // party into two copies (seen when a tablet rejoined after an update).
        if (lastReachedHostNs != 0L && (platform.nowNs() - lastReachedHostNs) / 1_000_000 < LOST_MS && handoverTo == null) return false
        val rank = ordered().indexOfFirst { it.nodeId == _me.value.nodeId }.takeIf { it >= 0 } ?: return false
        if (handoverTo == _me.value.nodeId) return true
        // Further down the line: only once everyone ahead has been looked for (a phone that was stuck can't jump the queue).
        return quietMs >= LOST_MS + rank * STAGGER_MS && (rank == 0 || lookedEverywhere)
    }

    private fun takeOver() {
        val cb = onTakeOver ?: return
        val local = platform.nowNs()
        val oldMesh = lastOffsetNs?.let { local + it } ?: local
        val st = _state.value
        val info = _mesh.value
        val t = Takeover(
            mesh = io.github.amruthwo.slackr.core.Mesh(info?.meshId ?: meshId.orEmpty(), info?.name.orEmpty(), meshKey,
                System.currentTimeMillis(), _me.value.nodeId),
            playlist = _playlist.value, state = st, positionMs = st.positionAt(oldMesh), oldMeshNs = oldMesh, atLocalNs = local,
            chat = _chat.value, mod = _mod.value, oldHost = hostId, term = maxOf(hostTerm, st.term), daily = _game.value.daily,
        )
        platform.log("the host went quiet: taking over (term ${t.term + 1})")
        stop() // frees this phone's ports for hosting
        thread(name = "take-over", isDaemon = true) { cb(t) }
    }

    /** Since the host went quiet, every candidate has been tried at least once. */
    @Volatile private var lookedEverywhere = false

    private fun linkLoop() {
        var attempt = 0
        var next = 0
        while (!stopped) {
            val quietMs = if (lastHeardNs == 0L) 0L else (platform.nowNs() - lastHeardNs) / 1_000_000
            val finding = handoverTo != null || (lastHeardNs != 0L && quietMs >= LOST_MS)
            if (finding && !_lostHost.value) { next = 0; lookedEverywhere = false }
            _lostHost.value = finding
            if (finding && myTurn(quietMs)) { takeOver(); return }
            val target = if (!finding) Target(parentHost, hostPorts) else candidates().let { c ->
                if (next >= c.size) lookedEverywhere = true
                c[next++ % c.size]
            }
            try {
                val socket = connect(InetSocketAddress(target.host, target.ports.peer), if (finding) 1_000 else 4_000)
                socket.tcpNoDelay = true
                // Short while the link is being made (a half-open link to a host that's gone mustn't hold things up).
                socket.soTimeout = 5_000
                val t = try {
                    Link.initiate(FrameTransport(socket), meshKey)
                } catch (e: LinkRefused) {
                    socket.close()
                    if (e.message == Link.WRONG_PARTY && !finding) { _problem.value = e.message; _status.value = LinkStatus.REFUSED; return }
                    throw e
                } catch (e: NotAHandshake) {
                    // An older host answering in the clear: show its refusal if it sent one.
                    socket.close()
                    if (finding) throw e
                    _problem.value = (runCatching { Wire.decode(e.text) }.getOrNull() as? Refuse)?.reason
                        ?: "The party's host has an older version of the app. Ask them to update."
                    _status.value = LinkStatus.REFUSED
                    return
                }
                // The host (or the phone it reaches us through) finished the handshake: it's running, whatever happens next.
                if (target.host == parentHost || target.host == originalHost) lastReachedHostNs = platform.nowNs()
                welcomed = { socket.soTimeout = 15_000 }
                transport = t
                linkCount++
                clock.reset()
                lastState = null
                lastPlaylistVersion = -1
                lastGameVersion = -1
                lastPlayVersion = -1
                pending = target
                t.send(Wire.encode(Hello(profile = _me.value, appVersion = platform.build.versionName,
                    capabilities = Capabilities(canHost = relay != null, fullFlavor = platform.fullFlavor),
                    meshId = meshId, httpPort = http.boundPort)))
                val pinger = thread(name = "party-ping", isDaemon = true) { pingLoop(t) }
                val sender = thread(name = "party-send", isDaemon = true) { sendLoop(t) }
                try {
                    receiveLoop(t)
                } finally {
                    pinger.interrupt()
                    sender.interrupt()
                    outbox.clear()
                    relay?.dropAll()
                    t.close()
                    transport = null
                }
                attempt = 0
            } catch (e: Exception) {
                if (attempt++ % 10 == 0) platform.log("link to ${target.host}: $e")
            }
            if (stopped || _status.value == LinkStatus.REFUSED) return
            _status.value = LinkStatus.RECONNECTING
            Thread.sleep(if (handoverTo != null || (lastHeardNs != 0L && (platform.nowNs() - lastHeardNs) / 1_000_000 >= LOST_MS)) 100 else 2_000)
        }
    }

    @Volatile private var welcomed: () -> Unit = {}

    /** Where the link being made goes: becomes the parent once it welcomes this phone. */
    @Volatile private var pending: Target? = null

    /** How to reach this phone, and what it holds, for the host (every 10 s). */
    private fun sayWhere(t: Transport) {
        val r = relay ?: return
        val w = reachWifi()
        t.send(Wire.encode(io.github.amruthwo.slackr.core.Reach(platform.addresses(), r.boundPort, http.boundPort, w?.first, w?.second)))
        platform.relayCache?.holding()?.takeIf { it.isNotEmpty() }?.let { t.send(Wire.encode(io.github.amruthwo.slackr.core.Holding(it.take(500)))) }
    }

    private fun pingLoop(t: Transport) {
        val seq = AtomicInteger()
        try {
            while (!stopped) {
                val n = seq.getAndIncrement()
                t.send(Wire.encode(Ping(n, platform.nowNs())))
                if (n % 10 == 5 && _status.value == LinkStatus.CONNECTED) sayWhere(t)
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
            val msg = Wire.decode(text) ?: continue
            lastHeardNs = recvNs
            when (msg) {
                is Pong -> {
                    clock.addSample(msg.clientSendNs, msg.serverRecvNs, msg.serverSendNs, recvNs)
                    if (clock.isReady) lastOffsetNs = clock.offsetNs
                }
                is Welcome -> {
                    lastReachedHostNs = recvNs
                    _mesh.value = msg.mesh
                    msg.wifi?.let(onWifi)
                    hostId = msg.sequencer
                    hostSignKey = msg.signKey
                    hostTerm = msg.term
                    handoverTo = null
                    _lostHost.value = false
                    pending?.let { parentHost = it.host; hostPorts = it.ports }
                    welcomed()
                    _problem.value = null
                    _status.value = LinkStatus.CONNECTED
                    sayWhere(t)
                }
                is io.github.amruthwo.slackr.core.Heirs -> _heirs.value = msg.heirs
                is io.github.amruthwo.slackr.core.GameState -> if (msg.version > lastGameVersion) { lastGameVersion = msg.version; _game.value = msg }
                is io.github.amruthwo.slackr.core.PlayState -> if (msg.version > lastPlayVersion || msg.gameId != _play.value.gameId) { lastPlayVersion = msg.version; _play.value = msg }
                is io.github.amruthwo.slackr.core.PlaySecret -> _secret.value.let { old ->
                    if (old == null || old.gameId != msg.gameId || msg.version > old.version) _secret.value = msg
                }
                // My own strokes came back from the host: already drawn (unless it's catching me up).
                is io.github.amruthwo.slackr.core.Ink -> if (msg.by != me.value.nodeId || msg.full || msg.clear) _ink.value = _ink.value.with(msg)
                // The host is about to leave on purpose: once it's gone, whoever it named takes over at once.
                is io.github.amruthwo.slackr.core.Handover -> handoverTo = msg.heir
                // Merging into another copy of the party: bring along what this phone added, and go to that host.
                is io.github.amruthwo.slackr.core.Moved -> {
                    val mine = _me.value.nodeId
                    carry = carry + _playlist.value.items.filter { it.contributor.nodeId == mine }
                    pending = null
                    parentHost = msg.address
                    hostPorts = NodePorts(msg.peerPort, msg.httpPort)
                    platform.log("party moved to ${msg.address}")
                    return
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
                    val bring = carry
                    if (bring.isNotEmpty()) {
                        carry = emptyList()
                        val have = msg.items.map { it.contentHash }.toSet()
                        bring.filter { it.contentHash !in have }.distinctBy { it.contentHash }.forEach(::contribute)
                    }
                }
                is ChatHistory -> _chat.value = mirror.reset(msg.messages)
                is ChatMsg -> _chat.value = mirror.apply(msg)
                is Typing -> if (msg.nodeId.isNotEmpty()) _typing.value = _typing.value + (msg.nodeId to System.currentTimeMillis())
                is Burst -> _bursts.tryEmit(msg)
                is io.github.amruthwo.slackr.core.Dm -> inbox.receive(msg)?.let { _dms.value = inbox.all() }
                // Signed by the host this phone joined, or ignored (when the host signs at all).
                is io.github.amruthwo.slackr.core.ModState -> if ((hostSignKey == null || io.github.amruthwo.slackr.core.ModSig.verify(msg, hostId)) &&
                    (msg.version >= _mod.value.version || msg.owner != _mod.value.owner)) _mod.value = msg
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
            relay?.fromParent(text, msg)
        }
    }

    companion object {
        const val DEFAULT_PORT = Ports.PEER
        /** The host counts as gone after this long without a word (it pings back every second). */
        const val LOST_MS = 5_000L
        /** How much longer each phone further down the list of heirs waits before taking over. */
        const val STAGGER_MS = 4_000L
    }
}
