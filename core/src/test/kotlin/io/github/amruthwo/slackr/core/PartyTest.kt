// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import io.github.amruthwo.slackr.core.net.Source
import io.github.amruthwo.slackr.core.party.LinkStatus
import io.github.amruthwo.slackr.core.party.NodePorts
import io.github.amruthwo.slackr.core.party.PartyClient
import io.github.amruthwo.slackr.core.party.PartyHost
import io.github.amruthwo.slackr.core.party.Platform
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real sockets on localhost: a host and two joiners whose clocks disagree with it by seconds. */
class PartyTest {
    private class FakePlatform(val skewNs: Long, val files: Map<String, ByteArray> = emptyMap()) : Platform {
        override fun nowNs() = System.nanoTime() + skewNs
        override fun localMedia(contentHash: String) = files[contentHash]?.let { Source.bytes(it, "video/mp4") }
        override fun webAsset(path: String) = if (path == "index.html") Source.bytes("<title>v{{V}}</title>".toByteArray(), "text/html") else null
        override val build = PeerBuild("test", "0.2.0", 2, "full")
        override fun log(text: String) = println("[log] $text")
    }

    private fun freePort() = ServerSocket(0).use { it.localPort }

    /** Like Android: no network from the UI thread. A write from a thread named "ui" throws. */
    private class StrictSocket : java.net.Socket() {
        override fun getOutputStream(): java.io.OutputStream {
            val out = super.getOutputStream()
            return object : java.io.OutputStream() {
                fun check() { if (Thread.currentThread().name == "ui") throw IllegalStateException("network on the UI thread") }
                override fun write(b: Int) { check(); out.write(b) }
                override fun write(b: ByteArray, off: Int, len: Int) { check(); out.write(b, off, len) }
                override fun flush() { check(); out.flush() }
            }
        }
    }

    /** Runs [block] on a thread named "ui", the way Android apps call into a party. */
    private fun onUi(block: () -> Unit) { val t = Thread(block, "ui"); t.start(); t.join() }
    private fun profile(name: String) = Profile(NodeKeys.generate().nodeId, name, "🦦")

    private fun waitFor(what: String, ms: Long = 5_000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (ok()) return; Thread.sleep(20) }
        throw AssertionError("timed out waiting for $what")
    }

    private val toStop = mutableListOf<() -> Unit>()
    @AfterTest fun cleanup() = toStop.forEach { it() }

    @Test fun askToJoin() {
        val hostPorts = NodePorts(freePort(), freePort())
        val mesh = Mesh.create("Lobby party", "host", 0)
        val host = PartyHost(FakePlatform(0), profile("Synergy Llama"), mesh, hostPorts, announce = false)
        host.start(); toStop += host::stop

        fun knock(name: String, onCode: (String) -> Unit = {}): () -> Result<io.github.amruthwo.slackr.core.crypto.Admission> {
            var result: Result<io.github.amruthwo.slackr.core.crypto.Admission>? = null
            val t = Thread {
                val sock = java.net.Socket("127.0.0.1", hostPorts.peer)
                result = io.github.amruthwo.slackr.core.crypto.Knock.ask(io.github.amruthwo.slackr.core.net.FrameTransport(sock), profile(name), onCode)
                sock.close()
            }
            t.start()
            return { t.join(5_000); result ?: Result.failure(AssertionError("no answer")) }
        }

        var guestCode = ""
        val carol = knock("Carol") { guestCode = it }
        waitFor("lobby") { host.lobby.value.size == 1 && guestCode.isNotEmpty() }
        val g = host.lobby.value.single()
        assertEquals("Carol", g.profile.name)
        assertEquals(g.code, guestCode) // both screens show the same two emoji
        host.answer(g.id, true)
        val admitted = carol().getOrThrow()
        assertEquals(mesh.meshKey, admitted.meshKey)
        assertEquals("Lobby party", admitted.name)
        waitFor("lobby empties") { host.lobby.value.isEmpty() }

        val dan = knock("Dan")
        waitFor("dan waits") { host.lobby.value.size == 1 }
        host.answer(host.lobby.value.single().id, false)
        assertTrue(dan().isFailure)

        // The admission works: Carol joins with it.
        val c = PartyClient(FakePlatform(0), profile("Carol"), "127.0.0.1", hostPorts, NodePorts(freePort(), freePort()), admitted.meshId, admitted.meshKey)
        c.start(); toStop += c::stop
        waitFor("carol connected") { c.status.value == LinkStatus.CONNECTED }
    }

    @Test fun watchPartyOverLocalhost() {
        val hostPorts = NodePorts(freePort(), freePort())
        val mesh = Mesh.create("Test party", "host", 0)
        val host = PartyHost(FakePlatform(0), profile("Synergy Llama"), mesh, hostPorts, announce = false)
        host.start(); toStop += host::stop

        val video = ByteArray(300_000) { (it * 31 % 251).toByte() }
        val bobFiles = mapOf("hash-v" to video)
        fun join(name: String, skewNs: Long, files: Map<String, ByteArray> = emptyMap(), meshId: String? = mesh.meshId, meshKey: String = mesh.meshKey) =
            PartyClient(FakePlatform(skewNs, files), profile(name), "127.0.0.1", hostPorts, NodePorts(freePort(), freePort()), meshId, meshKey,
                connect = { addr, timeout -> StrictSocket().also { it.connect(addr, timeout) } })
                .also { it.start(); toStop += it::stop }

        val alice = join("Synergy Llama", skewNs = 7_000_000_000L)  // same name as the host
        val bob = join("Deadline Dodo", skewNs = -3_000_000_000L, files = bobFiles)
        waitFor("links") { alice.status.value == LinkStatus.CONNECTED && bob.status.value == LinkStatus.CONNECTED }
        val aliceLinks = alice.linkCount
        waitFor("roster") { host.roster.value.size == 3 && alice.roster.value.size == 3 }
        assertEquals("Synergy Llama 2", alice.me.value.name) // clash inside the mesh gets a suffix
        assertEquals("Test party", bob.mesh.value?.name)

        // Clock sync: each joiner's mesh time matches the host's to within a couple of ms.
        waitFor("clocks") { alice.clockInfo().samples >= 15 && bob.clockInfo().samples >= 15 }
        for (c in listOf(alice, bob)) {
            val errMs = abs(c.meshNow()!! - host.meshNow()) / 1e6
            assertTrue(errMs < 3, "clock error $errMs ms")
        }

        // Bob contributes a video; everyone sees it, loaded and paused.
        bob.contribute(Item("v", "hash-v", "Demo Day", 60_000, video.size.toLong(),
            contributor = Contributor("someone-else", "Impostor")))
        waitFor("playlist") { alice.playlist.value.items.size == 1 && alice.state.value.itemId == "v" }
        val item = host.playlist.value.items.single()
        assertEquals(bob.me.value.nodeId, item.contributor.nodeId) // the host records who really sent it
        assertEquals(listOf(bob.me.value.nodeId), item.sources)

        // The host passes Bob's file through, Range requests included.
        val url = alice.mediaUrl("hash-v")
        assertTrue(url.startsWith("http://127.0.0.1:${hostPorts.http}/"))
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("Range", "bytes=1000-1999")
        assertEquals(206, conn.responseCode)
        assertEquals("bytes 1000-1999/${video.size}", conn.getHeaderField("Content-Range"))
        assertContentEquals(video.copyOfRange(1000, 2000), conn.inputStream.readBytes())
        // Without the mesh's media token: refused, on the host and on Bob's phone.
        assertEquals(403, (URL(url.substringBefore('?')).openConnection() as HttpURLConnection).responseCode)
        assertEquals(403, (URL(bob.mediaUrl("hash-v").substringBefore('?') + "?a=guess").openConnection() as HttpURLConnection).responseCode)
        assertTrue(bob.mediaUrl("hash-v").contains(":${bob.httpPort}/")) // Bob plays his own copy

        // Play: waits for everyone, then starts 1.5 s ahead on the host's clock.
        onUi { alice.command(Cmd(CmdAction.PLAY)) } // from the "UI thread", like the app
        waitFor("waiting") { bob.state.value.waiting }
        host.ready("v"); alice.ready("v"); bob.ready("v")
        waitFor("playing") { alice.state.value.playing && bob.state.value.playing }
        val s = bob.state.value
        val leadMs = (s.anchorMeshNs - host.meshNow()) / 1e6
        assertTrue(leadMs in 1_000.0..1_600.0, "lead $leadMs ms")

        // Stats show up in the host's roster.
        onUi { alice.reportStats(NodeStats(syncErrorMs = 4.0)) }
        waitFor("stats") { host.roster.value.any { it.profile.nodeId == alice.me.value.nodeId && it.stats?.syncErrorMs == 4.0 } }

        // Chat: Alice writes, everyone gets it stamped by the host; Bob reacts; a timestamp points at the video.
        onUi { alice.sendChat("look at @0:42") }
        waitFor("chat") { bob.chat.value.size == 1 && host.chat.value.size == 1 }
        val m = bob.chat.value.single()
        assertEquals(alice.me.value.nodeId, m.author)
        assertEquals(VideoRef("v", 42_000, "Demo Day"), m.videoRef)
        onUi { bob.react(m.msgId, "😂") }
        waitFor("reaction") { alice.chat.value.single().reactions["😂"] == listOf(bob.me.value.nodeId) }
        bob.deleteChat(m.msgId) // not his: nothing happens
        onUi { bob.typing() }
        waitFor("typing") { alice.typing.value.containsKey(bob.me.value.nodeId) }
        assertTrue(!bob.typing.value.containsKey(bob.me.value.nodeId)) // not echoed back
        alice.deleteChat(m.msgId)
        waitFor("deleted") { bob.chat.value.single().deleted }
        // A picture: Alice uploads it to the host, then sends it; Bob loads it with the token, strangers can't.
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(500) { it.toByte() }
        assertEquals(null, alice.uploadImage("not a picture".toByteArray()))
        val img = alice.uploadImage(png)!!
        assertEquals("image/png", img.type)
        alice.sendChat("", image = img.copy(width = 640, height = 480))
        waitFor("picture") { bob.chat.value.size == 2 }
        assertEquals(640, bob.chat.value.last().image?.width)
        assertContentEquals(png, URL(bob.imageUrl(img.hash)).readBytes())
        assertEquals(403, (URL(bob.imageUrl(img.hash).substringBefore('?')).openConnection() as HttpURLConnection).responseCode)
        alice.sendChat("", image = img.copy(hash = "f".repeat(40))) // never uploaded: dropped
        host.sendChat("welcome!")
        // A late joiner gets the history.
        val carol = join("Out-of-Office Otter", 0)
        waitFor("history") { carol.chat.value.size == 3 }
        assertEquals("welcome!", carol.chat.value.last().text)

        assertEquals(aliceLinks, alice.linkCount) // the link never dropped

        // Only the host clears the playlist or sets bookmarks (until moderation).
        onUi { alice.command(Cmd(CmdAction.CLEAR)); alice.command(Cmd(CmdAction.BOOKMARK)) }
        host.command(Cmd(CmdAction.BOOKMARK, label = "after lunch"))
        waitFor("bookmark") { alice.playlist.value.bookmarks.size == 1 }
        assertEquals(1, host.playlist.value.items.size)
        assertEquals("after lunch", alice.playlist.value.bookmarks.single().label)

        // The room can be saved and reopened with the same key, playlist, bookmark and chat.
        val snap = host.snapshot()
        val json = Wire.json.encodeToString(RoomSnapshot.serializer(), snap)
        val back = Wire.json.decodeFromString(RoomSnapshot.serializer(), json)
        assertEquals(mesh.meshKey, back.mesh.meshKey)
        assertEquals(snap.playlist.bookmarks, back.playlist.bookmarks)
        assertTrue(back.chat.any { it.image != null })

        // Bob leaves: his video becomes unavailable.
        bob.stop()
        waitFor("bob gone") { host.roster.value.size == 3 }
        waitFor("unavailable") { alice.playlist.value.unavailable == listOf("v") }

        // A joiner with another party's invitation can't finish the handshake, and is told why.
        val other = Mesh.create("Another party", "x", 0)
        val stranger = join("Out-of-Office Otter", 0, meshId = other.meshId, meshKey = other.meshKey)
        waitFor("refused") { stranger.status.value == LinkStatus.REFUSED }
        assertTrue(stranger.problem.value!!.contains("another party"))
        assertEquals(3, host.roster.value.size)

        // The web page is served with its version stamped in.
        val page = URL("http://127.0.0.1:${hostPorts.http}/").readText()
        assertEquals("<title>v0.2.0-2</title>", page)
        assertTrue(URL("http://127.0.0.1:${hostPorts.http}/version").readText().contains("\"versionName\":\"0.2.0\""))
    }
}
