// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.party

import io.github.amruthwo.slackr.core.Burst
import io.github.amruthwo.slackr.core.ChatMsg
import io.github.amruthwo.slackr.core.Down
import io.github.amruthwo.slackr.core.Gone
import io.github.amruthwo.slackr.core.Hello
import io.github.amruthwo.slackr.core.ModState
import io.github.amruthwo.slackr.core.Msg
import io.github.amruthwo.slackr.core.Ping
import io.github.amruthwo.slackr.core.PlaybackState
import io.github.amruthwo.slackr.core.PlaylistState
import io.github.amruthwo.slackr.core.Pong
import io.github.amruthwo.slackr.core.Refuse
import io.github.amruthwo.slackr.core.Roster
import io.github.amruthwo.slackr.core.Typing
import io.github.amruthwo.slackr.core.Up
import io.github.amruthwo.slackr.core.Welcome
import io.github.amruthwo.slackr.core.Wire
import io.github.amruthwo.slackr.core.crypto.Knock
import io.github.amruthwo.slackr.core.crypto.Link
import io.github.amruthwo.slackr.core.crypto.NotAHandshake
import io.github.amruthwo.slackr.core.net.FrameTransport
import io.github.amruthwo.slackr.core.net.Transport
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * A bridge (SPEC §3.1): a phone in the party that others join through, so the party can reach past one Wi-Fi.
 *
 * Its joiners (phones on [port], browsers on its `/ws`) talk to it exactly as they would to a host. It:
 * - passes what they send up to its parent, wrapped in [Up] (with who sent it);
 * - hands them what the parent sends down for them ([Down]) and the party-wide messages everyone gets;
 * - answers their clock pings in mesh time, so clock offsets add up hop by hop (SPEC §5.2).
 *
 * The host stays the referee: it sees everyone behind a bridge, lets them in, and enforces the rules.
 * Bridges can be chained; a bridge behind a bridge passes [Up]s and [Down]s along unchanged.
 */
internal class Bridge(
    private val platform: Platform,
    private val meshKey: String,
    /** TCP port for joining phones (0: any free port). */
    private val port: Int,
    /** Queues one encoded message for the parent. */
    private val sendUp: (String) -> Unit,
    /** This phone's clock in mesh time, or null while it isn't synced (or isn't connected). */
    private val meshNow: (localNs: Long) -> Long?,
    /** This phone's node id (people joining through it are listed as behind it). */
    private val myId: String,
    /** Banned by the party's signed rules: refused here, before they get anywhere (SPEC §7). */
    private val banned: (String) -> Boolean = { false },
) {
    private inner class Child(private val raw: Transport, val web: Boolean) {
        @Volatile private var transport: Transport = raw
        @Volatile var nodeId: String? = null
        @Volatile var httpPort = 0
        /** Let in by the host (it sent them a [Welcome]): party-wide messages go to them from then on. */
        @Volatile var admitted = false
        @Volatile private var closed = false
        private val outbox = LinkedBlockingQueue<String>(2_000)
        val address get() = transport.remoteAddress
        private val sender = thread(name = "bridge-send", isDaemon = true) {
            try {
                while (!closed) { val text = outbox.take(); transport.send(text) }
            } catch (e: InterruptedException) {
                // closing
            } catch (e: Exception) {
                close()
            }
        }

        fun sendText(text: String) { if (!closed) outbox.offer(text) }

        fun close() {
            closed = true
            sender.interrupt()
            raw.close()
        }

        fun run() {
            try {
                transport = try {
                    Link.respond(raw, meshKey)
                } catch (e: NotAHandshake) {
                    // Asking to join (no invite) goes to the host itself; old apps are told to update.
                    if (Knock.parse(e.text) != null) runCatching { Knock.turnAway(raw, "Ask the host's phone directly, or scan an invite.") }
                    else runCatching { raw.send(Wire.encode(Refuse("This party needs a newer version of the app. Update to join."))) }
                    return
                }
                while (!stopped) {
                    val text = transport.receive() ?: break
                    val recvNs = platform.nowNs()
                    when (val msg = Wire.decode(text)) {
                        is Ping -> {
                            // Not synced yet: stay quiet rather than teach them the wrong time.
                            val t1 = meshNow(recvNs) ?: continue
                            transport.send(Wire.encode(Pong(msg.seq, msg.clientSendNs, t1, meshNow(platform.nowNs()) ?: continue)))
                        }
                        is Hello -> {
                            if (nodeId != null || msg.profile.nodeId.isBlank()) continue
                            if (banned(msg.profile.nodeId)) { transport.send(Wire.encode(Refuse("You can't join this party."))); break }
                            // Not in the party yet itself: hang up, and they try again in 2 s.
                            if (meshNow(platform.nowNs()) == null) break
                            val id = msg.profile.nodeId
                            nodeId = id
                            httpPort = msg.httpPort
                            children.put(id, this)?.takeIf { it !== this }?.close() // the same phone again
                            sendUp(Wire.encode(Up(id, text, 1, web, myId)))
                        }
                        // A bridge behind this one: pass it on, and remember the way down.
                        is Up -> if (nodeId != null) {
                            routes[msg.from] = this
                            sendUp(Wire.encode(msg.copy(hops = msg.hops + 1)))
                        }
                        is Gone -> if (routes.remove(msg.nodeId, this)) sendUp(text)
                        null -> {}
                        else -> nodeId?.let { sendUp(Wire.encode(Up(it, text, 1, web, myId))) }
                    }
                }
            } catch (e: Exception) {
                platform.log("bridge: ${nodeId ?: address} dropped: $e")
            } finally {
                close()
                nodeId?.let { if (children.remove(it, this)) sendUp(Wire.encode(Gone(it))) }
                routes.forEach { (id, via) -> if (via === this && routes.remove(id, this)) sendUp(Wire.encode(Gone(id))) }
            }
        }
    }

    /** Joined here directly, by node id. */
    private val children = ConcurrentHashMap<String, Child>()
    /** Joined through a bridge behind this one: which child leads to them. */
    private val routes = ConcurrentHashMap<String, Child>()
    @Volatile private var stopped = false
    private var server: ServerSocket? = null
    val boundPort get() = server?.localPort ?: port

    fun start() {
        val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
        server = ss
        thread(name = "bridge-accept", isDaemon = true) {
            try {
                while (!ss.isClosed) {
                    val socket = ss.accept()
                    socket.tcpNoDelay = true
                    socket.soTimeout = 15_000
                    thread(name = "bridge-child", isDaemon = true) { Child(FrameTransport(socket), web = false).run() }
                }
            } catch (e: Exception) {
                if (!stopped) platform.log("bridge stopped: $e")
            }
        }
    }

    /** A browser on this phone's `/ws`. */
    fun webSocket(t: Transport) = Child(t, web = true).run()

    fun stop() {
        stopped = true
        runCatching { server?.close() }
        dropAll()
    }

    /** The link to the parent dropped: everyone here reconnects by themselves once it's back. */
    fun dropAll() {
        children.values.forEach { it.close() }
        children.clear()
        routes.clear()
    }

    /** Something from the parent. Messages for one person come in [Down]s; party-wide ones go to everyone let in. */
    fun fromParent(text: String, msg: Msg) {
        when (msg) {
            is Down -> deliver(msg)
            is PlaybackState, is PlaylistState, is Roster, is ChatMsg, is ModState,
            is io.github.amruthwo.slackr.core.Heirs, is io.github.amruthwo.slackr.core.Handover, is io.github.amruthwo.slackr.core.GameState,
            is io.github.amruthwo.slackr.core.PlayState, is io.github.amruthwo.slackr.core.Ink ->
                children.values.forEach { if (it.admitted) it.sendText(text) }
            // Not back to whoever started them.
            is Typing -> children.values.forEach { if (it.admitted && it.nodeId != msg.nodeId) it.sendText(text) }
            is Burst -> children.values.forEach { if (it.admitted && it.nodeId != msg.nodeId) it.sendText(text) }
            else -> {} // for this phone only (its own welcome, pongs, private messages)
        }
    }

    private fun deliver(d: Down) {
        val child = children[d.to]
        if (child == null) { routes[d.to]?.sendText(Wire.encode(d)); return }
        when (Wire.decode(d.msg)) {
            is Gone -> { child.close(); return }
            is Welcome -> child.admitted = true
            is Refuse -> thread(isDaemon = true) { Thread.sleep(500); child.close() }
            else -> {}
        }
        child.sendText(d.msg)
    }

    /** Where to fetch [nodeId]'s videos from this phone: them, or the bridge that leads to them. Null if not behind here. */
    fun mediaBaseFor(nodeId: String): String? {
        val c = children[nodeId] ?: routes[nodeId] ?: return null
        if (c.web) return null
        val addr = c.address ?: return null
        return "http://$addr:${c.httpPort}"
    }

    /** How many people joined through this phone (directly or further down). */
    val people get() = children.values.count { it.admitted } + routes.size
}
