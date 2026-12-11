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
import kotlin.test.assertFalse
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

    @Test fun moderatedParty() {
        val hostPorts = NodePorts(freePort(), freePort())
        val mesh = Mesh.create("Mod party", "host", 0)
        val host = PartyHost(FakePlatform(0), profile("Synergy Llama"), mesh, hostPorts, announce = false)
        host.start(); toStop += host::stop
        fun join(p: Profile) = PartyClient(FakePlatform(0), p, "127.0.0.1", hostPorts, NodePorts(freePort(), freePort()), mesh.meshId, mesh.meshKey)
            .also { it.start(); toStop += it::stop }
        val annP = profile("Ann"); val bobP = profile("Bob")
        val ann = join(annP); val bob = join(bobP)
        waitFor("roster") { ann.roster.value.size == 3 && bob.roster.value.size == 3 }
        assertEquals(Role.OWNER, ann.roster.value.first { it.isHost }.profile.role)

        // Moderated: Ann's video becomes a suggestion; the host approves it.
        host.moderate(ModCmd(ModAction.SET_MODE, mode = PartyMode.MODERATED))
        waitFor("mode reaches Ann") { ann.mod.value.mode == PartyMode.MODERATED }
        ann.contribute(Item("v1", "hash-a", "Ann's clip", 60_000, 1_000, contributor = Contributor(annP.nodeId, "Ann")))
        waitFor("suggestion") { host.mod.value.suggestions.size == 1 && ann.mod.value.suggestions.size == 1 }
        assertTrue(host.playlist.value.items.isEmpty())
        ann.moderate(ModCmd(ModAction.APPROVE, itemId = "v1")) // not hers to approve
        Thread.sleep(200)
        assertTrue(host.playlist.value.items.isEmpty())
        host.moderate(ModCmd(ModAction.APPROVE, itemId = "v1"))
        waitFor("approved") { ann.playlist.value.items.any { it.itemId == "v1" } && host.mod.value.suggestions.isEmpty() }
        assertEquals(annP.nodeId, host.playlist.value.items.single().contributor?.nodeId)

        // Muted: Ann's messages are dropped by the host; everyone sees the note.
        host.moderate(ModCmd(ModAction.MUTE, annP.nodeId, seconds = 60))
        waitFor("mute reaches Ann") { ann.mod.value.muteOf(annP.nodeId, 0) != null }
        ann.sendChat("can you hear me")
        bob.sendChat("hi all")
        waitFor("bob's message") { host.chat.value.any { it.text == "hi all" } }
        Thread.sleep(200)
        assertTrue(host.chat.value.none { it.text == "can you hear me" })
        assertTrue(bob.chat.value.any { it.system && it.text.contains("muted Ann") })

        // Kick: Bob is told and dropped. Ban: Ann can't come back.
        host.moderate(ModCmd(ModAction.KICK, bobP.nodeId))
        waitFor("bob removed") { bob.status.value == LinkStatus.REFUSED }
        host.moderate(ModCmd(ModAction.BAN, annP.nodeId))
        waitFor("ann banned") { ann.status.value == LinkStatus.REFUSED }
        val annAgain = join(annP)
        waitFor("ban holds") { annAgain.status.value == LinkStatus.REFUSED }
        assertEquals("You can't join this party.", annAgain.problem.value)

        // Approve new joiners: Carl waits in the lobby until the host lets him in.
        host.moderate(ModCmd(ModAction.SET_APPROVE_JOINERS, flag = true))
        val carl = join(profile("Carl"))
        waitFor("carl waits") { carl.status.value == LinkStatus.WAITING && host.lobby.value.size == 1 }
        host.answer(host.lobby.value.single().id, true)
        waitFor("carl in") { carl.status.value == LinkStatus.CONNECTED && host.roster.value.any { it.profile.name == "Carl" } }
    }

    @Test fun partyGamesOverTheNetwork() {
        val hostPorts = NodePorts(freePort(), freePort())
        val mesh = Mesh.create("Game night", "host", 0)
        val hostP = profile("Synergy Llama")
        val host = PartyHost(FakePlatform(0), hostP, mesh, hostPorts, announce = false)
        host.start(); toStop += host::stop
        fun join(p: Profile) = PartyClient(FakePlatform(0), p, "127.0.0.1", hostPorts, NodePorts(freePort(), freePort()), mesh.meshId, mesh.meshKey)
            .also { it.start(); toStop += it::stop }
        val annP = profile("Ann"); val bobP = profile("Bob")
        val ann = join(annP); val bob = join(bobP)
        waitFor("roster") { host.roster.value.size == 3 && ann.roster.value.size == 3 && bob.roster.value.size == 3 }

        // Crimes Against Productivity, started by Ann: everyone gets their own hand, and only their own.
        onUi { ann.playCmd(PlayCmd(PlayAction.START, kind = PlayKind.CARDS, rounds = 2)) }
        waitFor("the game reaches everyone") { listOf(host.play, ann.play, bob.play).all { it.value.kind == PlayKind.CARDS && it.value.running } }
        assertEquals(PlayPhase.JOIN, bob.play.value.phase, "everyone is asked first")
        onUi { host.playCmd(PlayCmd(PlayAction.JOIN)) }
        bob.playCmd(PlayCmd(PlayAction.JOIN))
        waitFor("everyone in: it begins") { listOf(host.play, ann.play, bob.play).all { it.value.phase == PlayPhase.PLAY } }
        assertFalse(host.game.value.running)
        host.gameCmd(GameCmd(GameAction.START)) // no trivia while another game's on
        Thread.sleep(200)
        assertFalse(host.game.value.running)
        val gid = host.play.value.gameId
        waitFor("hands dealt") { listOf(host.secret, ann.secret, bob.secret).all { it.value?.gameId == gid && it.value?.hand?.size == 7 } }
        assertEquals(3, listOf(host, ann, bob).map { it.secret.value!!.hand }.toSet().size, "three different hands")
        // Everyone but the judge plays; the judge picks; the winner gets a point.
        val judge = host.play.value.lead
        val all = mapOf(hostP.nodeId to host as io.github.amruthwo.slackr.core.party.Party, annP.nodeId to ann, bobP.nodeId to bob)
        val need = host.play.value.need
        all.filterKeys { it != judge }.forEach { (_, party) -> onUi { party.playCmd(PlayCmd(PlayAction.PLAY, texts = party.secret.value!!.hand.take(need))) } }
        waitFor("judging") { all.values.all { it.play.value.phase == PlayPhase.JUDGE } }
        onUi { all.getValue(judge).playCmd(PlayCmd(PlayAction.PICK, pick = 0)) }
        waitFor("a winner") { all.values.all { it.play.value.phase == PlayPhase.REVEAL && it.play.value.gained.size == 1 } }
        onUi { ann.playCmd(PlayCmd(PlayAction.END)) }
        waitFor("over") { all.values.all { it.play.value.phase == PlayPhase.OVER } }
        waitFor("the note") { bob.chat.value.any { it.system && it.text.contains("Crimes Against Productivity") } }

        // Sketchy: the artist's strokes reach everyone, and a late joiner gets the drawing so far.
        host.playCmd(PlayCmd(PlayAction.START, kind = PlayKind.SKETCHY, rounds = 1, seconds = 60))
        waitFor("asked") { listOf(ann.play, bob.play).all { it.value.kind == PlayKind.SKETCHY && it.value.phase == PlayPhase.JOIN } }
        onUi { ann.playCmd(PlayCmd(PlayAction.JOIN)) }
        bob.playCmd(PlayCmd(PlayAction.JOIN))
        waitFor("choosing") { all.values.all { it.play.value.kind == PlayKind.SKETCHY && it.play.value.phase == PlayPhase.CHOOSE } }
        val artist = all.getValue(host.play.value.lead)
        waitFor("the artist's words") { artist.secret.value?.words?.size == 3 }
        assertTrue(all.filterValues { it !== artist }.values.none { it.secret.value?.words?.isNotEmpty() == true && it.secret.value?.gameId == host.play.value.gameId })
        onUi { artist.playCmd(PlayCmd(PlayAction.PICK, pick = 0)) }
        waitFor("drawing") { all.values.all { it.play.value.phase == PlayPhase.DRAW } }
        val p = host.play.value
        onUi { artist.draw(Ink(p.gameId, p.round, 1, 2, 6, listOf(10, 10, 20, 20))) }
        onUi { artist.draw(Ink(p.gameId, p.round, 1, 2, 6, listOf(30, 30))) }
        waitFor("the stroke everywhere") { all.values.all { it.ink.value.strokes.singleOrNull()?.pts == listOf(10, 10, 20, 20, 30, 30) } }
        val cam = join(profile("Cam"))
        waitFor("Cam is in the party") { cam.play.value.phase == PlayPhase.DRAW }
        cam.playCmd(PlayCmd(PlayAction.JOIN))
        waitFor("Cam catches up") { cam.play.value.phase == PlayPhase.DRAW && cam.ink.value.strokes.singleOrNull()?.pts == listOf(10, 10, 20, 20, 30, 30) }
        // A guesser can't draw.
        val guesser = all.values.first { it !== artist }
        onUi { guesser.draw(Ink(p.gameId, p.round, 9, 0, 6, listOf(500, 500))) }
        Thread.sleep(300)
        assertEquals(1, host.ink.value.strokes.size)
        val word = artist.secret.value!!.word
        onUi { guesser.playCmd(PlayCmd(PlayAction.GUESS, text = word)) }
        waitFor("a right guess") { host.play.value.feed.any { it.kind == "right" } }
    }

    @Test fun privateMessages() {
        val hostPorts = NodePorts(freePort(), freePort())
        val mesh = Mesh.create("DM party", "host", 0)
        fun withKey(name: String): Pair<Profile, io.github.amruthwo.slackr.core.crypto.Nacl.KeyPair> {
            val k = io.github.amruthwo.slackr.core.crypto.Nacl.x25519KeyPair()
            return profile(name).copy(dmKey = DmBox.encodeKey(k.public)) to k
        }
        val (hp, hk) = withKey("Synergy Llama")
        val host = PartyHost(FakePlatform(0), hp, mesh, hostPorts, announce = false, dmKeys = hk)
        host.start(); toStop += host::stop
        fun join(p: Pair<Profile, io.github.amruthwo.slackr.core.crypto.Nacl.KeyPair>) =
            PartyClient(FakePlatform(0), p.first, "127.0.0.1", hostPorts, NodePorts(freePort(), freePort()), mesh.meshId, mesh.meshKey, dmKeys = p.second)
                .also { it.start(); toStop += it::stop }
        val ap = withKey("Alice"); val bp = withKey("Bob")
        val alice = join(ap)
        var bob = join(bp)
        waitFor("roster") { alice.roster.value.size == 3 && bob.roster.value.size == 3 }

        val bobId = bp.first.nodeId; val aliceId = ap.first.nodeId
        assertTrue(alice.sendDm(bobId, "popcorn?"))
        waitFor("bob gets it") { bob.dms.value.any { !it.mine && it.text == "popcorn?" && it.peer == aliceId } }
        assertTrue(host.dms.value.isEmpty()) // the host passed it on but has nothing it could read
        assertEquals(alice.dmSafetyCode(bobId), bob.dmSafetyCode(aliceId))

        assertTrue(bob.sendDm(host.me.value.nodeId, "to the host"))
        waitFor("host gets one for it") { host.dms.value.any { it.text == "to the host" } }

        // Bob steps away; Alice's message waits at the host and arrives when he's back.
        bob.stop()
        waitFor("bob gone") { alice.roster.value.size == 2 }
        assertTrue(alice.sendDm(bobId, "it's starting"))
        Thread.sleep(200)
        bob = join(bp)
        waitFor("delivered later") { bob.dms.value.any { it.text == "it's starting" } }
    }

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

    /** Two copies of one party (someone reopened it while it was still going) merge: the smaller moves to the bigger. */
    @Test fun twoCopiesMerge() {
        val mesh = Mesh.create("Friday Films", "host", 0)
        val bigPorts = NodePorts(freePort(), freePort())
        val smallPorts = NodePorts(freePort(), freePort())
        val big = PartyHost(FakePlatform(0), profile("Spicy Walrus"), mesh, bigPorts, announce = false)
        val small = PartyHost(FakePlatform(0), profile("Synergy Llama"), mesh, smallPorts, announce = false)
        big.start(); toStop += big::stop
        small.start(); toStop += small::stop
        fun join(name: String, at: NodePorts) =
            PartyClient(FakePlatform(0), profile(name), "127.0.0.1", at, NodePorts(freePort(), freePort()), mesh.meshId, mesh.meshKey)
                .also { it.start(); toStop += it::stop }
        val ana = join("Ana", bigPorts)
        val ben = join("Ben", bigPorts)
        val cam = join("Cam", smallPorts)
        waitFor("both copies") { big.roster.value.size == 3 && small.roster.value.size == 2 }

        // Each copy has its own videos: one is in both, one only in the small copy (Cam's).
        ana.contribute(Item("a1", "hash-a", "Demo Day", 60_000, 1_000, contributor = Contributor("", "")))
        waitFor("big playlist") { big.playlist.value.items.size == 1 }
        cam.contribute(Item("c1", "hash-a", "Demo Day", 60_000, 1_000, contributor = Contributor("", "")))
        cam.contribute(Item("c2", "hash-c", "Bloopers", 30_000, 1_000, contributor = Contributor("", "")))
        waitFor("small playlist") { small.playlist.value.items.size == 2 && cam.playlist.value.items.size == 2 }

        // The small copy gives way: Cam reconnects to the big host and brings only what it hasn't got.
        val linksBefore = cam.linkCount
        small.moveEveryone("127.0.0.1", bigPorts.peer, bigPorts.http)
        waitFor("Cam moved", 10_000) { cam.linkCount > linksBefore && cam.status.value == LinkStatus.CONNECTED && big.roster.value.size == 4 }
        waitFor("Cam's video added", 10_000) { big.playlist.value.items.size == 2 }
        val added = big.playlist.value.items.last()
        assertEquals("hash-c", added.contentHash)
        assertEquals(cam.me.value.nodeId, added.contributor.nodeId)
        assertEquals("a1", big.playlist.value.items.first().itemId) // the bigger copy's playlist and order stay
        waitFor("everyone agrees") { ana.playlist.value.items.size == 2 && cam.playlist.value.items.size == 2 }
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
