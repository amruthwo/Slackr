// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.net

import io.github.amruthwo.slackr.core.Brand
import io.github.amruthwo.slackr.core.Ports
import io.github.amruthwo.slackr.core.Wire
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/** A party announcing itself on a LAN: UDP broadcast on port 47640 every 2 s. */
@Serializable
data class LanBeacon(
    val app: String = Brand.SLUG,
    val protocol: Int = Ports.PROTOCOL_VERSION,
    val meshId: String,
    val name: String,
    val hostName: String,
    val hostEmoji: String,
    val people: Int,
    val peerPort: Int = Ports.PEER,
    val httpPort: Int = Ports.HTTP,
    /** Sent by the party's host (not a phone extending it): two hosts of one party hearing each other merge. */
    val host: Boolean = false,
    val hostNodeId: String = "",
)

/** A party heard on this network. */
data class FoundParty(val address: String, val beacon: LanBeacon, val lastSeenMs: Long)

/** Broadcasts [beacon] every 2 s until stopped. */
class BeaconSender(private val beacon: () -> LanBeacon?, private val port: Int = Ports.BEACON) {
    @Volatile private var running = false

    fun start() {
        if (running) return
        running = true
        thread(name = "beacon-send", isDaemon = true) {
            runCatching {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    while (running) {
                        beacon()?.let { b ->
                            val bytes = Wire.json.encodeToString(LanBeacon.serializer(), b).toByteArray()
                            for (addr in broadcastAddresses()) {
                                runCatching { socket.send(DatagramPacket(bytes, bytes.size, addr, port)) }
                            }
                        }
                        Thread.sleep(2_000)
                    }
                }
            }
        }
    }

    fun stop() { running = false }

    private fun broadcastAddresses(): Set<InetAddress> = buildSet {
        add(InetAddress.getByName("255.255.255.255"))
        runCatching {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) ia.broadcast?.let { add(it) }
            }
        }
    }
}

/** Listens for [LanBeacon]s; parties not heard for 7 s drop off the list. */
class BeaconListener(private val port: Int = Ports.BEACON, private val clock: () -> Long = System::currentTimeMillis) {
    private val _found = MutableStateFlow<List<FoundParty>>(emptyList())
    val found: StateFlow<List<FoundParty>> = _found
    @Volatile private var socket: DatagramSocket? = null

    fun start() {
        if (socket != null) return
        val s = runCatching {
            DatagramSocket(null).apply { reuseAddress = true; broadcast = true; soTimeout = 1_000; bind(InetSocketAddress(port)) }
        }.getOrNull() ?: return
        socket = s
        thread(name = "beacon-listen", isDaemon = true) {
            val buf = ByteArray(2048)
            val seen = mutableMapOf<String, FoundParty>()
            while (!s.isClosed) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    val b = runCatching {
                        Wire.json.decodeFromString(LanBeacon.serializer(), String(p.data, 0, p.length))
                    }.getOrNull()
                    if (b != null && b.app == Brand.SLUG) {
                        val addr = p.address.hostAddress
                        seen["${b.meshId}@$addr"] = FoundParty(addr, b, clock())
                    }
                } catch (e: SocketTimeoutException) {
                    // fall through to expiry
                } catch (e: Exception) {
                    break
                }
                val now = clock()
                seen.values.removeAll { now - it.lastSeenMs > 7_000 }
                val list = seen.values.sortedBy { it.beacon.name }
                if (list != _found.value) _found.value = list
            }
        }
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
        _found.value = emptyList()
    }
}
