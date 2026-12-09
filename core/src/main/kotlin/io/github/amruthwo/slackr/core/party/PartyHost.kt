// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.party

import io.github.amruthwo.slackr.core.ClientLog
import io.github.amruthwo.slackr.core.Cmd
import io.github.amruthwo.slackr.core.CmdAction
import io.github.amruthwo.slackr.core.Contributor
import io.github.amruthwo.slackr.core.Hello
import io.github.amruthwo.slackr.core.Member
import io.github.amruthwo.slackr.core.Mesh
import io.github.amruthwo.slackr.core.MeshInfo
import io.github.amruthwo.slackr.core.Msg
import io.github.amruthwo.slackr.core.Names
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
import io.github.amruthwo.slackr.core.Sequencer
import io.github.amruthwo.slackr.core.Welcome
import io.github.amruthwo.slackr.core.WifiCredentials
import io.github.amruthwo.slackr.core.Wire
import io.github.amruthwo.slackr.core.net.BeaconSender
import io.github.amruthwo.slackr.core.net.FrameTransport
import io.github.amruthwo.slackr.core.net.HttpServer
import io.github.amruthwo.slackr.core.net.LanBeacon
import io.github.amruthwo.slackr.core.net.Transport
import io.github.amruthwo.slackr.core.crypto.Link
import io.github.amruthwo.slackr.core.crypto.NotAHandshake
import io.github.amruthwo.slackr.core.crypto.Knock
import io.github.amruthwo.slackr.core.crypto.KnockMsg
import io.github.amruthwo.slackr.core.crypto.Admission
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import io.github.amruthwo.slackr.core.Burst
import io.github.amruthwo.slackr.core.ChatDelete
import io.github.amruthwo.slackr.core.ChatHistory
import io.github.amruthwo.slackr.core.ChatMsg
import io.github.amruthwo.slackr.core.ChatRoom
import io.github.amruthwo.slackr.core.RoomSnapshot
import io.github.amruthwo.slackr.core.ChatImage
import io.github.amruthwo.slackr.core.ImageStore
import io.github.amruthwo.slackr.core.React
import io.github.amruthwo.slackr.core.Typing
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * Hosting a party (Phase 2: one hop). This device is the timekeeper and sequencer: Android joiners connect on
 * [NodePorts.peer], browsers on `/ws`, and everyone fetches media from here. Media another phone contributed is
 * passed through from that phone.
 */
class PartyHost(
    private val platform: Platform,
    profile: Profile,
    private val meshValue: Mesh,
    private val ports: NodePorts = NodePorts(),
    /** This device's hotspot, if it runs one: handed to Android joiners so they remember it. */
    private val wifi: () -> WifiCredentials? = { null },
    /** Announce the party on the LAN with UDP beacons. */
    private val announce: Boolean = true,
    /** This device plays the video too (false for a headless host, like the demo). */
    private val watching: Boolean = true,
    /** Reopening a room: its playlist, position and chat. */
    private val restore: RoomSnapshot? = null,
) : Party {
    override val isHost = true
    private val _me = MutableStateFlow(profile)
    override val me: StateFlow<Profile> = _me
    override val mesh: StateFlow<MeshInfo?> = MutableStateFlow(meshValue.info)
    private val _playlist = MutableStateFlow(PlaylistState())
    override val playlist: StateFlow<PlaylistState> = _playlist
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state
    private val _roster = MutableStateFlow<List<Member>>(emptyList())
    override val roster: StateFlow<List<Member>> = _roster
    private val _status = MutableStateFlow(LinkStatus.CONNECTING)
    override val status: StateFlow<LinkStatus> = _status
    override val problem: StateFlow<String?> = MutableStateFlow(null)
    override val hostAddress = "127.0.0.1"
    override val httpPort get() = http.boundPort

    private val mediaToken = Link.mediaToken(meshValue.meshKey)
    private val images = ImageStore()
    private val room = ChatRoom(images = images)
    private val _chat = MutableStateFlow<List<ChatMsg>>(emptyList())
    override val chat: StateFlow<List<ChatMsg>> = _chat
    private val _typing = MutableStateFlow<Map<String, Long>>(emptyMap())
    override val typing: StateFlow<Map<String, Long>> = _typing
    private val _bursts = MutableSharedFlow<Burst>(extraBufferCapacity = 64)
    override val bursts: SharedFlow<Burst> = _bursts
    private val burstTimes = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val sequencer = Sequencer(platform::nowNs)
    private val sessions = ConcurrentHashMap<String, Session>()
    @Volatile private var myStats: NodeStats? = null
    @Volatile private var stopped = false
    private var peerServer: ServerSocket? = null

    private val http = HttpServer(
        ports.http,
        resolve = NodeHttp(platform, ::upstreamFor, serveWeb = true, mediaToken = mediaToken, images = images)::resolve,
        onWebSocket = { Session(it, web = true).run() },
        log = platform::log,
    )
    private val beacons = BeaconSender({
        LanBeacon(meshId = meshValue.meshId, name = meshValue.name, hostName = _me.value.name,
            hostEmoji = _me.value.emoji, people = sessions.size + 1, peerPort = ports.peer, httpPort = http.boundPort)
    })

    init {
        sequencer.onPlaylist = { p -> _playlist.value = p; broadcast(p) }
        sequencer.onState = { s -> _state.value = s; broadcast(s) }
    }

    /** Starts the servers. Throws if a port is taken (another party already running here). */
    fun start() {
        http.start()
        val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(ports.peer)) }
        peerServer = ss
        thread(name = "peer-accept", isDaemon = true) {
            try {
                while (!ss.isClosed) {
                    val socket = ss.accept()
                    socket.tcpNoDelay = true
                    socket.soTimeout = 15_000 // joiners ping every second: silence means gone
                    thread(name = "peer-session", isDaemon = true) { Session(FrameTransport(socket), web = false).run() }
                }
            } catch (e: Exception) {
                if (!stopped) platform.log("peer server stopped: $e")
            }
        }
        sequencer.join(_me.value.nodeId, watching = watching)
        restore?.let {
            sequencer.restore(it.playlist, it.positionMs)
            room.restore(it.chat)
            _chat.value = room.history()
        }
        thread(name = "sequencer-tick", isDaemon = true) {
            var n = 0
            while (!stopped) {
                sequencer.tick()
                if (n++ % 20 == 0) refreshRoster()
                Thread.sleep(100)
            }
        }
        if (announce) beacons.start()
        refreshRoster()
        _status.value = LinkStatus.CONNECTED
    }

    override fun stop() {
        stopped = true
        beacons.stop()
        runCatching { peerServer?.close() }
        http.stop()
        sessions.values.forEach { it.close() }
        sessions.clear()
        _status.value = LinkStatus.STOPPED
    }

    // ------------------------------------------------------------------ Party

    override fun meshNow(): Long = platform.nowNs()
    override fun clockInfo() = ClockInfo(ready = true, offsetNs = 0, bestRttNs = 0, samples = 0)
    override fun mediaUrl(contentHash: String) = "http://127.0.0.1:${http.boundPort}/media/$contentHash?a=$mediaToken"

    override fun command(cmd: Cmd) {
        sequencer.command(_me.value.nodeId, sanitize(_me.value, cmd))
    }

    override fun ready(itemId: String) = sequencer.ready(_me.value.nodeId, itemId)

    override fun reportStats(stats: NodeStats) { myStats = stats }

    override fun imageUrl(hash: String) = "http://127.0.0.1:${http.boundPort}/img/$hash?a=$mediaToken"
    override fun uploadImage(bytes: ByteArray): ChatImage? = images.put(bytes)
    override fun postChat(msg: ChatMsg) { room.post(msg, _me.value)?.let(::chatChanged) }
    override fun react(msgId: String, emoji: String) { room.react(msgId, emoji, _me.value.nodeId)?.let(::chatChanged) }
    override fun deleteChat(msgId: String) { room.delete(msgId, _me.value.nodeId, isHost = true)?.let(::chatChanged) }
    override fun typing() = broadcast(Typing(_me.value.nodeId))
    override fun burst(emoji: String) { if (allowBurst(_me.value.nodeId)) broadcast(Burst(emoji, _me.value.nodeId)) }

    /** The room as it stands, to save and reopen later. */
    fun snapshot(nowWallMs: Long = System.currentTimeMillis()) = RoomSnapshot(
        mesh = meshValue, playlist = _playlist.value, positionMs = _state.value.positionAt(platform.nowNs()),
        chat = room.history(), savedAtMs = nowWallMs,
    )

    private fun chatChanged(m: ChatMsg) {
        _chat.value = room.history()
        broadcast(m)
    }

    /** Live reactions: at most 8 per 4 s from each person, so nobody can bury the video. */
    private fun allowBurst(nodeId: String): Boolean {
        val now = System.currentTimeMillis()
        val times = burstTimes.getOrPut(nodeId) { ArrayDeque() }
        synchronized(times) {
            while (times.isNotEmpty() && now - times.first() > 4_000) times.removeFirst()
            if (times.size >= 8) return false
            times.addLast(now)
            return true
        }
    }

    override fun updateProfile(profile: Profile) {
        _me.value = profile.copy(name = uniqueName(profile.nodeId, profile.name))
        refreshRoster(force = true)
    }

    // ------------------------------------------------------------------ internals

    /** A contributed item's contributor and sources are whoever sent it, whatever the message claims. */
    private fun sanitize(from: Profile, cmd: Cmd): Cmd {
        if (cmd.action != CmdAction.ADD) return cmd
        val item = cmd.item ?: return cmd
        return cmd.copy(item = item.copy(contributor = Contributor(from.nodeId, from.name), sources = listOf(from.nodeId)))
    }

    // ------------------------------------------------------------------ ask to join

    /** Someone without an invite asking to come in, and the two emoji both screens show. */
    data class Guest(val id: String, val profile: Profile, val code: String, val web: Boolean)

    private val _lobby = MutableStateFlow<List<Guest>>(emptyList())
    val lobby: StateFlow<List<Guest>> = _lobby
    private val answers = ConcurrentHashMap<String, java.util.concurrent.CompletableFuture<Boolean>>()

    /** Lets a guest in (or not). */
    fun answer(guestId: String, admit: Boolean) { answers[guestId]?.complete(admit) }

    private fun lobbyWait(raw: Transport, knock: KnockMsg, web: Boolean) {
        if (_lobby.value.size >= 10) { runCatching { Knock.turnAway(raw, "Too many people are waiting. Try again in a minute.") }; return }
        val pending = runCatching { Knock.Pending(raw, knock) }.getOrNull() ?: return
        val id = java.util.UUID.randomUUID().toString()
        val guest = Guest(id, pending.profile.copy(name = Profile.cleanName(pending.profile.name).ifEmpty { "Someone" }), pending.code, web)
        val answer = java.util.concurrent.CompletableFuture<Boolean>()
        answers[id] = answer
        _lobby.value = _lobby.value.filter { it.profile.nodeId != guest.profile.nodeId } + guest
        platform.log("${guest.profile.name} asks to join (${guest.code})")
        try {
            val yes = runCatching { answer.get(2, java.util.concurrent.TimeUnit.MINUTES) }.getOrDefault(false)
            if (yes) {
                val w = if (web) null else wifi()
                pending.admit(Admission(meshValue.meshId, meshValue.meshKey, meshValue.name, w?.ssid, w?.passphrase))
            } else pending.deny("The host didn't let you in this time.")
        } catch (e: Exception) {
            // they gave up
        } finally {
            answers -= id
            _lobby.value = _lobby.value.filter { it.id != id }
        }
    }

    private companion object {
        /** Until moderation arrives, only the host may clear the playlist or set group bookmarks. */
        val HOST_ONLY = setOf(CmdAction.CLEAR, CmdAction.BOOKMARK, CmdAction.UNBOOKMARK)
    }

    private fun upstreamFor(contentHash: String): String? {
        val item = _playlist.value.items.firstOrNull { it.contentHash == contentHash } ?: return null
        for (src in item.sources) {
            val s = sessions[src] ?: continue
            if (s.web) continue
            val addr = s.address ?: continue
            return "http://$addr:${s.httpPort}/media/$contentHash"
        }
        return null
    }

    private fun uniqueName(nodeId: String, name: String): String {
        val others = buildList {
            if (nodeId != _me.value.nodeId) add(_me.value.name)
            sessions.values.forEach { s -> s.profile?.takeIf { it.nodeId != nodeId }?.let { add(it.name) } }
        }
        return Names.uniqueIn(name, others)
    }

    private fun broadcast(msg: Msg, except: String? = null) {
        val text = Wire.encode(msg)
        sessions.forEach { (id, s) -> if (id != except) s.sendText(text) }
    }

    @Synchronized
    private fun refreshRoster(force: Boolean = false) {
        val members = buildList {
            add(Member(_me.value, isHost = true, hops = 0, stats = myStats))
            sessions.values.mapNotNull { s -> s.profile?.let { Member(it, hops = 1, stats = s.stats) } }
                .sortedBy { it.profile.name.lowercase() }
                .let { addAll(it) }
        }
        if (force || members != _roster.value) {
            _roster.value = members
            broadcast(Roster(members))
        }
    }

    private inner class Session(private val raw: Transport, val web: Boolean) {
        // Every link is sealed with the mesh key; run() replaces this with the sealed link after the handshake.
        @Volatile private var transport: Transport = raw
        @Volatile var profile: Profile? = null
        @Volatile var stats: NodeStats? = null
        var httpPort = Ports.HTTP
        val address get() = transport.remoteAddress
        private val outbox = LinkedBlockingQueue<String>()
        @Volatile private var closed = false

        // One sender thread per joiner: callers never touch the network, and one slow phone can't hold up the rest.
        private val sender = thread(name = "peer-send", isDaemon = true) {
            try {
                // Take first, then look up the link: it changes from raw to sealed while this waits.
                while (!closed) { val text = outbox.take(); transport.send(text) }
            } catch (e: InterruptedException) {
                // closing
            } catch (e: Exception) {
                close()
            }
        }

        fun send(msg: Msg) = sendText(Wire.encode(msg))
        fun sendText(text: String) { if (!closed && profile != null) outbox.offer(text) }

        fun close() {
            closed = true
            sender.interrupt()
            raw.close()
        }

        fun run() {
            var id: String? = null
            try {
                transport = try {
                    Link.respond(raw, meshValue.meshKey)
                } catch (e: NotAHandshake) {
                    val knock = Knock.parse(e.text)
                    if (knock != null) lobbyWait(raw, knock, web)
                    // Else an app from before links were sealed: tell it why, in words it can read.
                    else runCatching { raw.send(Wire.encode(Refuse("This party needs a newer version of the app. Update to join."))) }
                    throw e
                }
                while (!stopped) {
                    val text = transport.receive() ?: break
                    val recvNs = platform.nowNs()
                    val msg = Wire.decode(text)
                    if (msg is Ping) {
                        // Answer at once, on this thread, so the timestamps stay tight.
                        transport.send(Wire.encode(Pong(msg.seq, msg.clientSendNs, recvNs, platform.nowNs())))
                        continue
                    }
                    if (msg is Hello) {
                        id = hello(msg) ?: break
                        continue
                    }
                    val from = profile ?: continue
                    when (msg) {
                        // Clearing the whole playlist is the host's call (votes come with moderation).
                        is io.github.amruthwo.slackr.core.Cmd -> if (msg.action !in HOST_ONLY) sequencer.command(from.nodeId, sanitize(from, msg))
                        is Ready -> sequencer.ready(from.nodeId, msg.itemId)
                        is NodeStats -> {
                            // A browser only counts as watching once someone tapped "Tap to watch" on it.
                            if (stats?.watching != msg.watching) sequencer.join(from.nodeId, hops = 1, watching = msg.watching)
                            stats = msg
                        }
                        is ProfileMsg -> if (msg.profile.nodeId == from.nodeId) {
                            profile = msg.profile.copy(name = uniqueName(from.nodeId, msg.profile.name), isWeb = web)
                            refreshRoster(force = true)
                        }
                        is ClientLog -> platform.log("web ${from.name}: ${msg.text.take(300)}")
                        is ChatMsg -> room.post(msg, from)?.let(::chatChanged)
                        is React -> room.react(msg.msgId, msg.emoji, from.nodeId)?.let(::chatChanged)
                        is ChatDelete -> room.delete(msg.msgId, from.nodeId, isHost = false)?.let(::chatChanged)
                        is Typing -> {
                            _typing.value = _typing.value + (from.nodeId to System.currentTimeMillis())
                            broadcast(Typing(from.nodeId), except = from.nodeId)
                        }
                        is Burst -> if (msg.emoji.length <= 16 && allowBurst(from.nodeId)) {
                            val b = Burst(msg.emoji, from.nodeId)
                            _bursts.tryEmit(b)
                            broadcast(b, except = from.nodeId)
                        }
                        else -> {}
                    }
                }
            } catch (e: Exception) {
                if (e !is NotAHandshake) platform.log("${profile?.name ?: address} dropped: $e")
            } finally {
                close()
                val nodeId = id
                if (nodeId != null && sessions.remove(nodeId, this)) {
                    sequencer.leave(nodeId)
                    refreshRoster()
                }
            }
        }

        /** Returns the joiner's node id, or null if refused. */
        private fun hello(h: Hello): String? {
            fun refuse(why: String): String? { runCatching { transport.send(Wire.encode(Refuse(why))) }; return null }
            if (h.protocol != Ports.PROTOCOL_VERSION) {
                return refuse("This party runs a different version of the app (protocol ${Ports.PROTOCOL_VERSION}, you have ${h.protocol}). Update to join.")
            }
            if (h.meshId != null && h.meshId != meshValue.meshId) return refuse("That invitation is for a different party.")
            val nodeId = h.profile.nodeId
            if (nodeId.isBlank() || nodeId == _me.value.nodeId) return refuse("Bad node id.")
            httpPort = h.httpPort
            profile = h.profile.copy(name = uniqueName(nodeId, Profile.cleanName(h.profile.name).ifEmpty { "Guest" }), isWeb = web)
            sessions.put(nodeId, this)?.takeIf { it !== this }?.close() // the same phone reconnecting
            send(Welcome(profile = _me.value, appVersion = platform.build.versionName, mesh = meshValue.info,
                sequencer = _me.value.nodeId, wifi = if (web) null else wifi()))
            send(_playlist.value)
            send(_state.value)
            send(ChatHistory(room.history()))
            sequencer.join(nodeId, hops = 1, watching = !web)
            refreshRoster(force = true)
            platform.log("${profile?.name} joined from $address${if (web) " (browser)" else ""}")
            return nodeId
        }
    }
}
