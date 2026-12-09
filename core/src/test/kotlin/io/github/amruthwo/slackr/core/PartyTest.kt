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
    private fun profile(name: String) = Profile(NodeKeys.generate().nodeId, name, "🦦")

    private fun waitFor(what: String, ms: Long = 5_000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (ok()) return; Thread.sleep(20) }
        throw AssertionError("timed out waiting for $what")
    }

    private val toStop = mutableListOf<() -> Unit>()
    @AfterTest fun cleanup() = toStop.forEach { it() }

    @Test fun watchPartyOverLocalhost() {
        val hostPorts = NodePorts(freePort(), freePort())
        val mesh = Mesh.create("Test party", "host", 0)
        val host = PartyHost(FakePlatform(0), profile("Synergy Llama"), mesh, hostPorts, announce = false)
        host.start(); toStop += host::stop

        val video = ByteArray(300_000) { (it * 31 % 251).toByte() }
        val bobFiles = mapOf("hash-v" to video)
        fun join(name: String, skewNs: Long, files: Map<String, ByteArray> = emptyMap(), meshId: String? = mesh.meshId, meshKey: String = mesh.meshKey) =
            PartyClient(FakePlatform(skewNs, files), profile(name), "127.0.0.1", hostPorts, NodePorts(freePort(), freePort()), meshId, meshKey)
                .also { it.start(); toStop += it::stop }

        val alice = join("Synergy Llama", skewNs = 7_000_000_000L)  // same name as the host
        val bob = join("Deadline Dodo", skewNs = -3_000_000_000L, files = bobFiles)
        waitFor("links") { alice.status.value == LinkStatus.CONNECTED && bob.status.value == LinkStatus.CONNECTED }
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
        alice.command(Cmd(CmdAction.PLAY))
        waitFor("waiting") { bob.state.value.waiting }
        host.ready("v"); alice.ready("v"); bob.ready("v")
        waitFor("playing") { alice.state.value.playing && bob.state.value.playing }
        val s = bob.state.value
        val leadMs = (s.anchorMeshNs - host.meshNow()) / 1e6
        assertTrue(leadMs in 1_000.0..1_600.0, "lead $leadMs ms")

        // Stats show up in the host's roster.
        alice.reportStats(NodeStats(syncErrorMs = 4.0))
        waitFor("stats") { host.roster.value.any { it.profile.nodeId == alice.me.value.nodeId && it.stats?.syncErrorMs == 4.0 } }

        // Bob leaves: his video becomes unavailable.
        bob.stop()
        waitFor("bob gone") { host.roster.value.size == 2 }
        waitFor("unavailable") { alice.playlist.value.unavailable == listOf("v") }

        // A joiner with another party's invitation can't finish the handshake, and is told why.
        val other = Mesh.create("Another party", "x", 0)
        val stranger = join("Out-of-Office Otter", 0, meshId = other.meshId, meshKey = other.meshKey)
        waitFor("refused") { stranger.status.value == LinkStatus.REFUSED }
        assertTrue(stranger.problem.value!!.contains("another party"))
        assertEquals(2, host.roster.value.size)

        // The web page is served with its version stamped in.
        val page = URL("http://127.0.0.1:${hostPorts.http}/").readText()
        assertEquals("<title>v0.2.0-2</title>", page)
        assertTrue(URL("http://127.0.0.1:${hostPorts.http}/version").readText().contains("\"versionName\":\"0.2.0\""))
    }
}
