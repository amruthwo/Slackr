// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import io.github.amruthwo.slackr.core.crypto.Nacl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DmTest {
    private val a = Nacl.x25519KeyPair()
    private val b = Nacl.x25519KeyPair()
    private val c = Nacl.x25519KeyPair()

    @Test fun sealsAndOpens() {
        val (n, box) = DmBox.seal(DmBody("psst", "bob"), a, b.public)
        val dm = Dm("1", "bob", n, box, from = "alice")
        assertEquals("psst", DmBox.open(dm, b, a.public)?.text)
        assertNull(DmBox.open(dm, c, a.public)) // anyone else (the host, say) can't
        assertNull(DmBox.open(dm.copy(box = box.replaceRange(4, 6, "AA")), b, a.public)) // tampered
    }

    @Test fun keysFromSeedAreStable() {
        val seed = ByteArray(32) { it.toByte() }
        assertEquals(DmBox.keyPairFromSeed(seed).public.toList(), DmBox.keyPairFromSeed(seed).public.toList())
    }

    @Test fun safetyCodeMatchesOnBothSides() {
        val code = DmBox.safetyCode(a.public, b.public)
        assertEquals(code, DmBox.safetyCode(b.public, a.public))
        assertNotEquals(code, DmBox.safetyCode(a.public, c.public))
        assertEquals(14, code.length) // "1234 5678 9012"
    }

    @Test fun inboxChecksWhoItsFor() {
        val keys = mapOf("alice" to a.public, "bob" to b.public, "carol" to c.public)
        val alice = DmInbox("alice", a) { keys[it] }
        val bob = DmInbox("bob", b) { keys[it] }
        val carol = DmInbox("carol", c) { keys[it] }
        val dm = alice.send("bob", " hi Bob ", null, 1)!!.copy(from = "alice", sentAtMs = 5)
        assertEquals("hi Bob", bob.receive(dm)?.text)
        assertNull(bob.receive(dm)) // once
        assertNull(carol.receive(dm.copy(to = "carol"))) // re-addressed: doesn't open for her
        assertNull(bob.receive(dm.copy(msgId = "2", from = "carol"))) // claims another sender: wrong key
        assertNotNull(alice.all().single().takeIf { it.mine })
        assertNull(DmInbox("dan", null) { keys[it] }.send("bob", "x", null, 1)) // no keys, no DMs
    }

    @Test fun postboxKeepsADay() {
        val p = DmPostbox()
        p.keep(Dm("1", "bob", "n", "b", "alice", sentAtMs = 0))
        p.keep(Dm("2", "bob", "n", "b", "alice", sentAtMs = 20 * 3_600_000L))
        assertEquals(listOf("2"), p.collect("bob", 25 * 3_600_000L).map { it.msgId })
        assertEquals(emptyList(), p.collect("bob", 25 * 3_600_000L))
    }

    /** The browser's DM code (link.js, via tools/webtest/vectors.js) against this one. */
    @Test fun matchesTheWebClient() {
        val wa = Nacl.x25519KeyPair(ByteArray(32) { (it + 1).toByte() })
        val wb = Nacl.x25519KeyPair(ByteArray(32) { (it + 101).toByte() })
        val hex = { b: ByteArray -> b.joinToString("") { "%02x".format(it) } }
        assertEquals(TestVectors.DM_KEY, hex(DmBox.key(wa, wb.public)))
        assertEquals(TestVectors.DM_KEY, hex(DmBox.key(wb, wa.public)))
        val body = DmBox.open(Dm("1", "bob", TestVectors.DM_NONCE, TestVectors.DM_BOX, "alice"), wb, wa.public)
        assertEquals("popcorn? 🍿", body?.text)
        assertEquals("bob", body?.to)
        assertEquals(TestVectors.DM_CODE, DmBox.safetyCode(wa.public, wb.public))
    }
}
