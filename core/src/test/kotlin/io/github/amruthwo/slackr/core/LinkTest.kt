// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import io.github.amruthwo.slackr.core.crypto.Link
import io.github.amruthwo.slackr.core.crypto.LinkRefused
import io.github.amruthwo.slackr.core.crypto.Nacl
import io.github.amruthwo.slackr.core.net.Transport
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkTest {
    /** Two ends of an in-memory pipe; [tap] sees (and may change) every frame from a to b. */
    private class Pipe(var tap: (String) -> String = { it }) {
        val ab = LinkedBlockingQueue<String>(); val ba = LinkedBlockingQueue<String>()
        val frames = mutableListOf<String>()
        inner class End(private val inbox: LinkedBlockingQueue<String>, private val outbox: LinkedBlockingQueue<String>, private val fromA: Boolean) : Transport {
            override val remoteAddress: String? = null
            override fun receive(): String? = inbox.poll(2, TimeUnit.SECONDS)
            override fun send(text: String) { synchronized(frames) { frames += text }; outbox.put(if (fromA) tap(text) else text) }
            override fun close() {}
        }
        val a = End(ba, ab, true); val b = End(ab, ba, false)
    }

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun secretboxMatchesNacl() {
        // From tweetnacl-js (nacl.secretbox), run in gjs: key 0..31, nonce 0..23, message "Slackr".
        val key = ByteArray(32) { it.toByte() }; val nonce = ByteArray(24) { it.toByte() }
        val box = Nacl.secretbox("Slackr".toByteArray(), nonce, key)
        assertEquals(TestVectors.SECRETBOX, hex(box))
        assertEquals("Slackr", String(Nacl.secretboxOpen(box, nonce, key)!!))
        box[20] = (box[20].toInt() xor 1).toByte()
        assertNull(Nacl.secretboxOpen(box, nonce, key))
    }

    @Test fun x25519AndHmacMatchNacl() {
        val a = Nacl.x25519KeyPair(ByteArray(32) { (it + 1).toByte() })
        val b = Nacl.x25519KeyPair(ByteArray(32) { (it + 101).toByte() })
        assertEquals(TestVectors.X25519_PUB_A, hex(a.public))
        assertEquals(TestVectors.X25519_SHARED, hex(Nacl.x25519(a.secret, b.public)))
        assertEquals(hex(Nacl.x25519(a.secret, b.public)), hex(Nacl.x25519(b.secret, a.public)))
        assertEquals(TestVectors.HMAC, hex(Nacl.hmac("key".toByteArray(), "slackr".toByteArray())))
        assertEquals(TestVectors.HKDF, hex(Nacl.hkdf(ByteArray(32) { 7 }, ByteArray(32) { 9 }, "info".toByteArray(), 64)))
    }

    @Test fun handshakeVector() {
        // The whole handshake with fixed ephemerals, so the web client can be checked against the same numbers.
        val key = Mesh.b64url(ByteArray(32) { 42 })
        val pipe = Pipe()
        val r = thread { Link.respond(pipe.b, key, Nacl.x25519KeyPair(ByteArray(32) { (it + 101).toByte() })).send("hi from R") }
        val link = Link.initiate(pipe.a, key, Nacl.x25519KeyPair(ByteArray(32) { (it + 1).toByte() }))
        r.join()
        assertEquals("hi from R", link.receive())
        assertEquals(TestVectors.HANDSHAKE, pipe.frames.joinToString("\n"))
        assertEquals(TestVectors.MEDIA_TOKEN, Link.mediaToken(key))
    }

    @Test fun sealedBothWays() {
        val key = Mesh.create("x", "y", 0).meshKey
        val pipe = Pipe()
        var r: Link? = null
        val t = thread { r = Link.respond(pipe.b, key) }
        val i = Link.initiate(pipe.a, key)
        t.join()
        repeat(3) { n -> i.send("ping $n"); assertEquals("ping $n", r!!.receive()) }
        r!!.send("pong"); assertEquals("pong", i.receive())
        assertTrue(pipe.frames.none { "ping" in it }) // nothing readable on the wire
    }

    @Test fun wrongKeyRefused() {
        val pipe = Pipe()
        val t = thread { runCatching { Link.respond(pipe.b, Mesh.create("x", "y", 0).meshKey) } }
        val e = assertFailsWith<LinkRefused> { Link.initiate(pipe.a, Mesh.create("x", "y", 0).meshKey) }
        assertEquals(Link.WRONG_PARTY, e.message)
        t.join()
    }

    @Test fun tamperedOrReplayedFrameRefused() {
        val key = Mesh.create("x", "y", 0).meshKey
        var last = ""
        val pipe = Pipe()
        var r: Link? = null
        val t = thread { r = Link.respond(pipe.b, key) }
        val i = Link.initiate(pipe.a, key)
        t.join()
        pipe.tap = { last = it; it }
        i.send("one"); assertEquals("one", r!!.receive())
        pipe.ab.put(last) // the same frame again
        assertFailsWith<LinkRefused> { r!!.receive() }
        assertNotEquals("", last)
    }
}
