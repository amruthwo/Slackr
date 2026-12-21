// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import io.github.amruthwo.slackr.core.net.Source
import io.github.amruthwo.slackr.core.party.LinkStatus
import io.github.amruthwo.slackr.core.party.NodePorts
import io.github.amruthwo.slackr.core.party.PartyClient
import io.github.amruthwo.slackr.core.party.PartyHost
import io.github.amruthwo.slackr.core.party.Platform
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The mesh simulator (SPEC §15): parties that reach through bridges, on localhost, with every link slowed by a
 * proxy that adds latency and jitter, and phones whose clocks disagree by seconds.
 */
class BridgeTest {
    private class FakePlatform(val skewNs: Long, val files: Map<String, ByteArray> = emptyMap(), override val relayCache: io.github.amruthwo.slackr.core.net.RelayCache? = null) : Platform {
        override fun nowNs() = System.nanoTime() + skewNs
        override fun localMedia(contentHash: String) = files[contentHash]?.let { Source.bytes(it, "video/mp4") }
        override fun webAsset(path: String) = if (path == "index.html") Source.bytes("<title>v{{V}}</title>".toByteArray(), "text/html") else null
        override val build = PeerBuild("test", "0.2.0", 2, "full")
        override fun log(text: String) { if (verbose) println("[log] $text") }
        var verbose = true
    }

    /**
     * A slow link: forwards TCP to [target], delaying each chunk by [delayMs] ± [jitterMs] each way, never
     * reordering (a later chunk never overtakes an earlier one, as on a real link).
     */
    private class SlowLink(private val target: Int, private val delayMs: Int, private val jitterMs: Int) {
        private val server = ServerSocket(0)
        val port: Int get() = server.localPort
        @Volatile private var closed = false

        init {
            thread(isDaemon = true, name = "slowlink") {
                runCatching {
                    while (!closed) {
                        val a = server.accept()
                        // Nobody there any more: hang up, as a real link would.
                        val b = runCatching { Socket().apply { connect(InetSocketAddress("127.0.0.1", target), 2_000) } }
                            .getOrElse { runCatching { a.close() }; continue }
                        a.tcpNoDelay = true; b.tcpNoDelay = true
                        pump(a.getInputStream(), b.getOutputStream(), a, b)
                        pump(b.getInputStream(), a.getOutputStream(), a, b)
                    }
                }
            }
        }

        private fun pump(input: InputStream, out: OutputStream, a: Socket, b: Socket) {
            val q = LinkedBlockingQueue<Pair<Long, ByteArray>>()
            fun shut() { runCatching { a.close() }; runCatching { b.close() } }
            thread(isDaemon = true, name = "slowlink-read") {
                var last = 0L
                val buf = ByteArray(64 * 1024)
                try {
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        val jitter = if (jitterMs > 0) Random.nextLong(-jitterMs.toLong(), jitterMs.toLong() + 1) else 0
                        val at = maxOf(last, System.nanoTime() + (delayMs + jitter) * 1_000_000)
                        last = at
                        q.put(at to buf.copyOf(n))
                    }
                } catch (_: Exception) {}
                q.put(-1L to ByteArray(0))
            }
            thread(isDaemon = true, name = "slowlink-write") {
                try {
                    while (true) {
                        val (at, bytes) = q.take()
                        if (at < 0) break
                        val wait = at - System.nanoTime()
                        if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
                        out.write(bytes); out.flush()
                    }
                } catch (_: Exception) {}
                shut()
            }
        }

        fun close() { closed = true; runCatching { server.close() } }
    }

    private fun freePort() = ServerSocket(0).use { it.localPort }
    private fun profile(name: String) = Profile(NodeKeys.generate().nodeId, name, "🦦")
    private val toStop = mutableListOf<() -> Unit>()
    @AfterTest fun cleanup() = toStop.asReversed().forEach { runCatching { it() } }

    private fun waitFor(what: String, ms: Long = 10_000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (ok()) return; Thread.sleep(20) }
        throw AssertionError("timed out waiting for $what")
    }

    private class Node(@Volatile var party: io.github.amruthwo.slackr.core.party.Party, val platform: FakePlatform, val ports: NodePorts, val profile: Profile,
                       val keys: NodeKeys? = null)

    private lateinit var mesh: Mesh
    private lateinit var root: Node

    private fun host(skewNs: Long = 0, files: Map<String, ByteArray> = emptyMap(), verbose: Boolean = true): Node {
        mesh = Mesh.create("Mesh party", "host", 0)
        val ports = NodePorts(freePort(), freePort())
        val k = NodeKeys.generate()
        val p = Profile(k.nodeId, "Root", "🦦"); val plat = FakePlatform(skewNs, files).also { it.verbose = verbose }
        val h = PartyHost(plat, p, mesh, ports, announce = false, keys = k)
        h.start(); toStop += h::stop
        return Node(h, plat, ports, p, k).also { root = it }
    }

    /** Joins [parent] over a slow link; a bridge if [bridge]. */
    private fun join(name: String, parent: Node, skewNs: Long, bridge: Boolean = false, files: Map<String, ByteArray> = emptyMap(),
                     delayMs: Int = 20, jitterMs: Int = 3, dmKeys: io.github.amruthwo.slackr.core.crypto.Nacl.KeyPair? = null,
                     verbose: Boolean = true, signs: Boolean = true, cache: Boolean = false): Node {
        val link = SlowLink(parent.ports.peer, delayMs, jitterMs); toStop += link::close
        val k = NodeKeys.generate()
        val p = Profile(k.nodeId, name, "🦦").let { if (dmKeys != null) it.copy(dmKey = DmBox.encodeKey(dmKeys.public)) else it }
        val myPorts = NodePorts(freePort(), freePort())
        val dir = if (cache) kotlin.io.path.createTempDirectory("relay").toFile().also { d -> toStop += { d.deleteRecursively() } } else null
        val plat = FakePlatform(skewNs, files, dir?.let { io.github.amruthwo.slackr.core.net.RelayCache(it, 50L shl 20) }).also { it.verbose = verbose }
        lateinit var node: Node
        val c = PartyClient(plat, p, "127.0.0.1", NodePorts(link.port, parent.ports.http), myPorts, mesh.meshId, mesh.meshKey,
            dmKeys = dmKeys, bridge = bridge, keys = if (signs) k else null,
            // Next in line: host on this phone's own ports, as the app does.
            onTakeOver = if (!bridge) null else { t ->
                val h = PartyHost(plat, p, t.mesh.copy(meshKey = mesh.meshKey), myPorts, announce = false, keys = k, takeover = t)
                h.start(); toStop += h::stop
                node.party = h
            })
        node = Node(c, plat, myPorts, p, k)
        c.start(); toStop += c::stop
        return node
    }

    /** How far [n]'s idea of mesh time is from the host's real clock, in ms. */
    private fun clockError(n: Node): Double {
        val mine = n.party.meshNow() ?: return Double.MAX_VALUE
        val truth = root.platform.nowNs()
        return abs(mine - truth) / 1e6
    }

    @Test fun throughTwoBridges() {
        val dFile = ByteArray(300_000) { (it * 7).toByte() }
        val cFile = ByteArray(200_000) { (it * 13).toByte() }
        host()
        val kC = io.github.amruthwo.slackr.core.crypto.Nacl.x25519KeyPair()
        val kD = io.github.amruthwo.slackr.core.crypto.Nacl.x25519KeyPair()
        val d = join("Dee", root, skewNs = -4_000_000_000L, files = mapOf("hash-d" to dFile), dmKeys = kD)
        val b1 = join("Bridge One", root, skewNs = 3_000_000_000L, bridge = true)
        waitFor("bridge one in") { b1.party.status.value == LinkStatus.CONNECTED && b1.party.meshNow() != null }
        val b2 = join("Bridge Two", b1, skewNs = -2_000_000_000L, bridge = true)
        waitFor("bridge two in") { b2.party.status.value == LinkStatus.CONNECTED && b2.party.meshNow() != null }
        val c = join("Cee", b2, skewNs = 7_000_000_000L, files = mapOf("hash-c" to cFile), dmKeys = kC)

        // Everyone sees everyone, with how far away they are.
        waitFor("rosters") { listOf(root, d, b1, b2, c).all { it.party.roster.value.size == 5 } }
        val hops = root.party.roster.value.associate { it.profile.name to it.hops }
        assertEquals(mapOf("Root" to 0, "Dee" to 1, "Bridge One" to 1, "Bridge Two" to 2, "Cee" to 3), hops)
        // And who each joined through, for the mesh view.
        val via = root.party.roster.value.associate { it.profile.name to it.via }
        assertEquals(b2.profile.nodeId, via["Cee"]); assertEquals(b1.profile.nodeId, via["Bridge Two"]); assertEquals(null, via["Dee"])

        // Mesh time, three hops down, from clocks seconds apart.
        waitFor("Cee's clock") { c.party.meshNow() != null }
        Thread.sleep(3_000)
        listOf(d, b1, b2, c).forEach { n -> println("clock error ${n.profile.name}: ${"%.2f".format(clockError(n))} ms") }
        assertTrue(clockError(c) < 8.0, "Cee's clock is ${clockError(c)} ms off")

        // Chat both ways.
        c.party.sendChat("hello from three hops", null)
        waitFor("Cee's message at Dee") { d.party.chat.value.any { it.text == "hello from three hops" && it.author == c.profile.nodeId } }
        d.party.sendChat("hi back", null)
        waitFor("Dee's message at Cee") { c.party.chat.value.any { it.text == "hi back" } }
        assertEquals(1, c.party.chat.value.count { it.text == "hello from three hops" }, "no echoes")

        // Videos: Dee's reaches Cee through both bridges, and Cee's reaches Dee the other way.
        d.party.contribute(Item("vd", "hash-d", "Dee's clip", 60_000, dFile.size.toLong(), contributor = Contributor(d.profile.nodeId, "Dee")))
        c.party.contribute(Item("vc", "hash-c", "Cee's clip", 60_000, cFile.size.toLong(), contributor = Contributor(c.profile.nodeId, "Cee")))
        waitFor("both videos at Cee") { c.party.playlist.value.items.size == 2 }
        assertContentEquals(dFile, URL(c.party.mediaUrl("hash-d")).readBytes())
        waitFor("both videos at Dee") { d.party.playlist.value.items.size == 2 }
        assertContentEquals(cFile, URL(d.party.mediaUrl("hash-c")).readBytes())
        // Seeking works through the bridges too.
        val range = (URL(c.party.mediaUrl("hash-d")).openConnection() as HttpURLConnection).apply { setRequestProperty("Range", "bytes=1000-1999") }
        assertEquals(206, range.responseCode)
        assertContentEquals(dFile.copyOfRange(1000, 2000), range.inputStream.readBytes())

        // Playback reaches the far end.
        root.party.command(Cmd(CmdAction.PLAY_NOW, itemId = "vd"))
        waitFor("state at Cee") { c.party.state.value.itemId == "vd" && c.party.state.value.epoch == root.party.state.value.epoch }

        // A private message from three hops away, which nobody in between can read.
        waitFor("keys") { c.party.dmSafetyCode(d.profile.nodeId) != null }
        assertTrue(c.party.sendDm(d.profile.nodeId, "just us", null))
        waitFor("dm at Dee") { d.party.dms.value.any { it.text == "just us" } }
        assertTrue(b1.party.dms.value.isEmpty() && b2.party.dms.value.isEmpty())

        // A muted person behind bridges is muted; removing them works from the host.
        root.party.moderate(ModCmd(ModAction.MUTE, c.profile.nodeId, seconds = 60))
        waitFor("mute at Cee") { c.party.mod.value.muteOf(c.profile.nodeId, c.party.meshNow() ?: 0) != null }
        c.party.sendChat("can you hear me", null)
        Thread.sleep(500)
        assertTrue(root.party.chat.value.none { it.text == "can you hear me" })
        root.party.moderate(ModCmd(ModAction.KICK, c.profile.nodeId))
        waitFor("Cee removed") { c.party.status.value == LinkStatus.REFUSED }
        waitFor("roster without Cee") { root.party.roster.value.size == 4 && d.party.roster.value.size == 4 }

        // A bridge leaving takes the people behind it with it (they reconnect on their own when it's back).
        (b2.party as PartyClient).stop()
        waitFor("roster without bridge two") { root.party.roster.value.size == 3 }
    }

    @Test fun browserBehindABridge() {
        host()
        val b = join("Bridge", root, skewNs = 1_500_000_000L, bridge = true)
        waitFor("bridge in") { b.party.meshNow() != null }
        // The web client and its name suggestions come from the bridge, as from a host.
        val page = URL("http://127.0.0.1:${b.ports.http}/").readText()
        assertTrue(page.startsWith("<title>v"))
        assertTrue(URL("http://127.0.0.1:${b.ports.http}/name").readText().contains("\"name\""))
        // Chat pictures go up to the host and come back down.
        val png = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")
        val token = io.github.amruthwo.slackr.core.crypto.Link.mediaToken(mesh.meshKey)
        val up = (URL("http://127.0.0.1:${b.ports.http}/upload?a=$token").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; outputStream.use { it.write(png) }
        }
        assertEquals(200, up.responseCode)
        val img = Wire.json.decodeFromString(ChatImage.serializer(), up.inputStream.readBytes().toString(Charsets.UTF_8))
        assertContentEquals(png, URL("http://127.0.0.1:${b.ports.http}/img/${img.hash}?a=$token").readBytes())
    }

    /** Adding for a browser (Cmd.forNodeId) only works for browsers behind the phone that asks; never for other phones. */
    @Test fun addingForSomeoneElse() {
        host()
        val b = join("Bridge", root, skewNs = 0, bridge = true)
        waitFor("bridge in") { b.party.meshNow() != null }
        val d = join("Dee", b, skewNs = 0)
        val e = join("Eve", root, skewNs = 0)
        waitFor("everyone") { root.party.roster.value.size == 4 }
        fun item(id: String) = Item(id, "hash-$id", id, 60_000, 1_000, contributor = Contributor("", ""))
        // For a phone (not a browser), behind it or not: ignored, by the host and by the bridge's own phone alike.
        b.party.contribute(item("for-dee"), forNodeId = d.profile.nodeId)
        e.party.contribute(item("for-dee-2"), forNodeId = d.profile.nodeId)
        root.party.contribute(item("for-eve"), forNodeId = e.profile.nodeId)
        b.party.contribute(item("for-nobody"), forNodeId = "nobody")
        // Their own: fine.
        b.party.contribute(item("own"))
        waitFor("own item") { root.party.playlist.value.items.any { it.itemId == "own" } }
        Thread.sleep(500)
        assertEquals(listOf("own"), root.party.playlist.value.items.map { it.itemId })
        assertEquals(b.profile.nodeId, root.party.playlist.value.items.single().contributor.nodeId)
    }

    /**
     * SPEC §3.2: 50 people, a host with 7 bridges and 6 people behind each. Everyone must see everyone, keep mesh
     * time within a few ms, and get chat quickly.
     */
    @Test fun fiftyPeople() {
        // A CI machine is small and shared: the same checks with more time (still a fraction of what people notice).
        val slack = if (System.getenv("CI").isNullOrEmpty()) 1 else 3
        host(verbose = false)
        val rnd = Random(5)
        val bridges = (1..7).map { i -> join("Bridge $i", root, rnd.nextLong(-5_000_000_000L, 5_000_000_000L), bridge = true, delayMs = 15, jitterMs = 3, verbose = false) }
        waitFor("bridges in", 20_000L * slack) { bridges.all { it.party.meshNow() != null } }
        val leaves = bridges.flatMapIndexed { bi, b -> (1..6).map { j -> join("Guest $bi-$j", b, rnd.nextLong(-5_000_000_000L, 5_000_000_000L), delayMs = 15, jitterMs = 3, verbose = false) } }
        val all = listOf(root) + bridges + leaves
        assertEquals(50, all.size)
        val t0 = System.currentTimeMillis()
        waitFor("50 in every roster", 60_000L * slack) { all.all { it.party.roster.value.size == 50 } }
        println("everyone sees everyone after ${System.currentTimeMillis() - t0} ms")
        waitFor("clocks", 20_000L * slack) { leaves.all { it.party.meshNow() != null } }
        Thread.sleep(3_000)
        val errors = leaves.map { clockError(it) }
        println("clock error at two hops: median ${"%.2f".format(errors.sorted()[errors.size / 2])} ms, worst ${"%.2f".format(errors.max())} ms")
        assertTrue(errors.max() < 10.0 * slack, "worst clock error ${errors.max()} ms")

        val sentAt = System.currentTimeMillis()
        leaves.first().party.sendChat("can everyone see this", null)
        waitFor("chat everywhere", 10_000L * slack) { all.all { n -> n.party.chat.value.any { it.text == "can everyone see this" } } }
        val chatMs = System.currentTimeMillis() - sentAt
        println("chat reached all 50 in $chatMs ms")
        assertTrue(chatMs < 2_000L * slack, "chat took $chatMs ms")
    }

    /** SPEC §5.1: the host goes quiet mid-video; the phone that's been here longest takes over, and the party carries on. */
    @Test fun hostGoesQuiet() {
        val file = ByteArray(400_000) { (it * 3).toByte() }
        host(files = mapOf("hash-h" to file))
        val b = join("Bridge", root, skewNs = 2_000_000_000L, bridge = true, cache = true)
        waitFor("bridge in") { b.party.meshNow() != null }
        val c = join("Cee", b, skewNs = -3_000_000_000L)
        val d = join("Dee", root, skewNs = 6_000_000_000L, bridge = true)
        waitFor("everyone") { listOf(root, b, c, d).all { it.party.roster.value.size == 4 } }
        waitFor("heirs known") { (d.party as PartyClient).heirs.value.map { it.nodeId } == listOf(b.profile.nodeId, d.profile.nodeId) }

        // A video plays; Bridge keeps a copy as it passes it on; some chat; the owner mutes Cee.
        root.party.contribute(Item("vh", "hash-h", "Host's clip", 600_000, file.size.toLong(), contributor = Contributor(root.profile.nodeId, "Root")))
        waitFor("item at Cee") { c.party.playlist.value.items.isNotEmpty() }
        assertContentEquals(file, URL(c.party.mediaUrl("hash-h")).readBytes())
        waitFor("bridge holds a copy") { b.platform.relayCache!!.has("hash-h") }
        root.party.command(Cmd(CmdAction.PLAY_NOW, itemId = "vh"))
        waitFor("playing at Cee") { c.party.state.value.playing }
        c.party.sendChat("before the host left", null)
        waitFor("chat") { d.party.chat.value.any { it.text == "before the host left" } }
        root.party.moderate(ModCmd(ModAction.MUTE, d.profile.nodeId))
        waitFor("mute at Dee") { d.party.mod.value.mutes.isNotEmpty() }
        Thread.sleep(2_000)
        val before = c.party.state.value.positionAt(c.party.meshNow()!!)

        // The host vanishes.
        val gone = System.currentTimeMillis()
        (root.party as PartyHost).stop()
        waitFor("Bridge hosting", 15_000) { b.party is PartyHost }
        val nh = b.party as PartyHost
        assertEquals(2, nh.term)
        waitFor("everyone with the new host", 20_000) {
            listOf(c, d).all { it.party.status.value == LinkStatus.CONNECTED && it.party.roster.value.size == 3 }
        }
        println("took over and everyone back in ${System.currentTimeMillis() - gone} ms")

        // The video carried on where it was, from Bridge's cached copy, under the new term.
        val s = c.party.state.value
        assertEquals("vh", s.itemId); assertTrue(s.playing); assertEquals(2, s.term)
        waitFor("clock") { c.party.meshNow() != null }
        val now = s.positionAt(c.party.meshNow()!!)
        assertTrue(now > before, "position went back: $before -> $now")
        assertTrue(c.party.playlist.value.unavailable.isEmpty(), "the host's video is still available from the bridge's copy")
        assertContentEquals(file, URL(d.party.mediaUrl("hash-h")).readBytes())

        // Chat and the rules came along; the new host owns the party now, and the old owner is a moderator.
        assertTrue(c.party.chat.value.any { it.text == "before the host left" })
        val m = d.party.mod.value
        assertEquals(b.profile.nodeId, m.owner)
        assertTrue(root.profile.nodeId in m.moderators)
        assertTrue(m.mutes.any { it.nodeId == d.profile.nodeId }, "Dee is still muted")
        assertTrue(ModSig.verify(m, b.profile.nodeId), "signed by the new host")
    }

    /** The host leaves on purpose: the next in line takes over at once, not after 5 s. */
    @Test fun handOver() {
        host()
        val b = join("Bridge", root, skewNs = 1_000_000_000L, bridge = true)
        waitFor("bridge in") { b.party.meshNow() != null }
        val c = join("Cee", b, skewNs = -1_000_000_000L, bridge = true)
        waitFor("heirs") { (c.party as PartyClient).heirs.value.size == 2 }
        val h = root.party as PartyHost
        assertEquals(b.profile.nodeId, h.heir?.nodeId)
        val t0 = System.currentTimeMillis()
        assertTrue(h.handOver())
        Thread.sleep(300)
        h.stop()
        waitFor("Bridge hosting", 4_000) { b.party is PartyHost }
        waitFor("Cee back", 10_000) { c.party.status.value == LinkStatus.CONNECTED && c.party.roster.value.size == 2 }
        val ms = System.currentTimeMillis() - t0
        println("handed over in $ms ms")
        assertTrue(ms < LOST_BEFORE_TAKEOVER, "handing over took $ms ms")
    }

    /**
     * SPEC §7: the rules are signed by the host, moderation requests from behind a bridge must be signed by whoever
     * asks, and bridges turn banned people away themselves.
     */
    @Test fun signedModeration() {
        host()
        val b = join("Bridge", root, skewNs = 0, bridge = true)
        waitFor("bridge in") { b.party.meshNow() != null }
        val mo = join("Mo", b, skewNs = 0)
        val nosig = join("Unsigned", b, skewNs = 0, signs = false)
        val d = join("Dee", root, skewNs = 0)
        waitFor("everyone") { root.party.roster.value.size == 5 }
        waitFor("signed rules at Mo") { mo.party.mod.value.signer.isNotEmpty() }
        assertTrue(ModSig.verify(mo.party.mod.value, root.profile.nodeId))

        root.party.moderate(ModCmd(ModAction.SET_MODE, mode = PartyMode.MODERATED))
        root.party.moderate(ModCmd(ModAction.ADD_MOD, mo.profile.nodeId))
        root.party.moderate(ModCmd(ModAction.ADD_MOD, nosig.profile.nodeId))
        waitFor("moderators") { mo.party.mod.value.moderators.size == 2 && nosig.party.mod.value.moderators.size == 2 }

        // Signed, from two hops away: done.
        mo.party.moderate(ModCmd(ModAction.MUTE, d.profile.nodeId, seconds = 60))
        waitFor("Dee muted") { root.party.mod.value.mutes.any { it.nodeId == d.profile.nodeId } }
        // Unsigned from behind a bridge: ignored, however it's worded.
        nosig.party.moderate(ModCmd(ModAction.UNMUTE, d.profile.nodeId))
        Thread.sleep(800)
        assertTrue(root.party.mod.value.mutes.any { it.nodeId == d.profile.nodeId }, "an unsigned request from behind a bridge counted")

        // A ban (moderators can't ban each other, so the owner takes that away first): the bridge itself refuses them next time.
        root.party.moderate(ModCmd(ModAction.REMOVE_MOD, nosig.profile.nodeId))
        waitFor("no longer a moderator") { mo.party.mod.value.moderators.size == 1 }
        mo.party.moderate(ModCmd(ModAction.BAN, nosig.profile.nodeId))
        waitFor("refused") { nosig.party.status.value == LinkStatus.REFUSED }
        waitFor("ban at the bridge") { nosig.profile.nodeId in b.party.mod.value.bans }
        val again = PartyClient(FakePlatform(0), nosig.profile, "127.0.0.1", NodePorts(b.ports.peer, b.ports.http), NodePorts(freePort(), freePort()),
            mesh.meshId, mesh.meshKey)
        again.start(); toStop += again::stop
        waitFor("refused by the bridge") { again.status.value == LinkStatus.REFUSED }
        assertEquals("You can't join this party.", again.problem.value)
    }

    /** SPEC §6.2: a bridge keeps what it passes on, so a video outlives whoever added it and later requests stay local. */
    @Test fun triviaAcrossTheMesh() {
        if (TriviaBank.questions.isEmpty()) return // built before the bank was added
        host()
        val d = join("Dee", root, skewNs = -4_000_000_000L)
        val b = join("Bridge", root, skewNs = 3_000_000_000L, bridge = true)
        waitFor("bridge in") { b.party.status.value == LinkStatus.CONNECTED && b.party.meshNow() != null }
        val c = join("Cee", b, skewNs = 7_000_000_000L)
        val all = listOf(root, d, b, c)
        waitFor("rosters") { all.all { it.party.roster.value.size == 4 && it.party.meshNow() != null } }

        // Cee, two hops out, starts it; everyone sees the vote.
        c.party.gameCmd(GameCmd(GameAction.START, rounds = 1, perRound = 2))
        waitFor("voting everywhere") { all.all { it.party.game.value.phase == GamePhase.VOTING } }
        val cat = c.party.game.value.categories.first()
        // Everyone votes the same: the round starts at once, without waiting out the clock.
        all.forEach { it.party.gameCmd(GameCmd(GameAction.VOTE, category = cat)) }
        waitFor("question everywhere") { all.all { it.party.game.value.phase == GamePhase.QUESTION } }
        val g = c.party.game.value
        assertEquals(cat, g.category)
        // The countdown ends at the same mesh moment everywhere, so the time left agrees across skewed clocks.
        val left = all.map { (it.party.game.value.deadlineMeshNs - it.party.meshNow()!!) / 1e6 }
        println("time left on each screen: ${left.map { "%.0f".format(it) }}")
        assertTrue(left.max() - left.min() < 50, "countdowns differ: $left")

        // Everyone answers A; once all four have, it reveals early. The same result reaches everyone.
        repeat(2) { n ->
            val q = c.party.game.value.question!!
            all.forEach { it.party.gameCmd(GameCmd(GameAction.ANSWER, questionId = q.id, pick = 0)) }
            waitFor("reveal ${n + 1}") { all.all { it.party.game.value.phase == GamePhase.REVEAL && it.party.game.value.question?.id == q.id } }
            val r = c.party.game.value
            assertEquals(4, r.picks.size)
            all.forEach { assertEquals(r.scores, it.party.game.value.scores) }
            // Wait out the reveal (5 s) for the next question, or the end.
            waitFor("next", 8_000) { all.all { it.party.game.value.phase != GamePhase.REVEAL } }
        }
        waitFor("over") { all.all { it.party.game.value.phase == GamePhase.OVER } }
        val over = d.party.game.value
        assertEquals(4, over.daily.names.size)
        assertTrue(root.party.chat.value.any { it.text.contains("Trivial Dispute") }, "a note in chat")
    }

    @Test fun bridgesCacheWhatTheyPassOn() {
        val file = ByteArray(3_000_000) { (it * 31 + it / 7).toByte() }
        val hash = sha256(file).toHex()
        host()
        val d = join("Dee", root, skewNs = 0, files = mapOf(hash to file))
        val b = join("Bridge", root, skewNs = 0, bridge = true, cache = true)
        waitFor("bridge in") { b.party.meshNow() != null }
        val c = join("Cee", b, skewNs = 0)
        waitFor("everyone") { root.party.roster.value.size == 4 }
        d.party.contribute(Item("vd", hash, "Dee's clip", 60_000, file.size.toLong(), contributor = Contributor(d.profile.nodeId, "Dee")))
        waitFor("item at Cee") { c.party.playlist.value.items.isNotEmpty() }

        // A seek far ahead while the copy is still coming goes straight upstream; then the whole file.
        val far = (URL(c.party.mediaUrl(hash)).openConnection() as HttpURLConnection).apply { setRequestProperty("Range", "bytes=2900000-2900999") }
        assertEquals(206, far.responseCode)
        assertContentEquals(file.copyOfRange(2_900_000, 2_901_000), far.inputStream.readBytes())
        assertContentEquals(file, URL(c.party.mediaUrl(hash)).readBytes())
        waitFor("a checked copy at the bridge") { b.platform.relayCache!!.has(hash) }

        // Dee leaves: the video stays available, from the bridge's copy.
        (d.party as PartyClient).stop()
        waitFor("Dee gone") { root.party.roster.value.size == 3 }
        Thread.sleep(500)
        assertTrue(root.party.playlist.value.unavailable.isEmpty(), "unavailable though the bridge holds it")
        assertContentEquals(file, URL(c.party.mediaUrl(hash)).readBytes())
        val r = (URL(c.party.mediaUrl(hash)).openConnection() as HttpURLConnection).apply { setRequestProperty("Range", "bytes=100-199") }
        assertContentEquals(file.copyOfRange(100, 200), r.inputStream.readBytes())
    }

    private companion object { const val LOST_BEFORE_TAKEOVER = 4_000L }
}
