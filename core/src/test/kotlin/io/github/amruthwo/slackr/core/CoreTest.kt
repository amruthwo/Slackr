// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

class IdentityTest {
    // RFC 8032 §7.1, test 1.
    private val seed = hex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
    private val pub = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
    private val sigEmpty = hex(
        "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
            "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"
    )

    @Test fun rfc8032Vector() {
        val keys = NodeKeys.fromSeed(seed)
        assertContentEquals(pub, keys.publicKey)
        assertContentEquals(sigEmpty, keys.sign(ByteArray(0)))
        assertTrue(NodeKeys.verify(pub, ByteArray(0), sigEmpty))
    }

    @Test fun signAndVerify() {
        val keys = NodeKeys.generate()
        val msg = "hello mesh".toByteArray()
        val sig = keys.sign(msg)
        assertTrue(NodeKeys.verify(keys.publicKey, msg, sig))
        assertFalse(NodeKeys.verify(keys.publicKey, "hello mesh!".toByteArray(), sig))
        assertFalse(NodeKeys.verify(NodeKeys.generate().publicKey, msg, sig))
        assertFalse(NodeKeys.verify(ByteArray(3), msg, sig)) // malformed key doesn't throw
    }

    @Test fun seedRoundTrip() {
        val a = NodeKeys.generate()
        val b = NodeKeys.fromSeed(a.exportSeed())
        assertContentEquals(a.publicKey, b.publicKey)
        assertEquals(a.nodeId, b.nodeId)
    }

    @Test fun nodeIdShape() {
        val id = NodeId.of(pub)
        assertEquals(26, id.length)
        assertTrue(id.all { it in 'a'..'z' || it in '2'..'7' })
        assertContentEquals(sha256(pub).copyOf(16), Base32.decode(id))
        assertEquals(NodeKeys.fromSeed(seed).nodeId, id)
        assertEquals("abcd·efgh·ijkl", NodeId.fingerprint("abcdefghijklmnop"))
    }

    @Test fun base32Rfc4648() {
        val cases = listOf("" to "", "f" to "my", "fo" to "mzxq", "foo" to "mzxw6", "foob" to "mzxw6yq",
            "fooba" to "mzxw6ytb", "foobar" to "mzxw6ytboi")
        for ((plain, enc) in cases) {
            assertEquals(enc, Base32.encode(plain.toByteArray()))
            assertEquals(plain, String(Base32.decode(enc.uppercase() + "===")))
        }
    }
}

class NamesTest {
    @Test fun enoughCuratedWords() {
        assertTrue(Names.adjectiveCount >= 110, "adjectives: ${Names.adjectiveCount}")
        assertTrue(Names.animalCount >= 110, "animals: ${Names.animalCount}")
    }

    @Test fun noDuplicateNamesAndEveryNameHasAnEmoji() {
        val all = Names.all().toList()
        assertEquals(all.size, all.map { it.name }.toSet().size)
        assertTrue(all.all { it.emoji.isNotBlank() && it.name.length <= Profile.MAX_NAME })
    }

    @Test fun specExamples() {
        val names = Names.all().associate { it.name to it.emoji }
        assertEquals("☕", names["Caffeinated Capybara"])
        assertEquals("📊", names["Spreadsheet Sloth"])
        assertEquals("🦙", names["Synergy Llama"])
        assertEquals("🦤", names["Deadline Dodo"])
        assertEquals("🏖️", names["Out-of-Office Otter"])
        assertEquals("🦀", names["Circle-Back Crab"])
        assertEquals("📧", names["Reply-All Raccoon"])
    }

    @Test fun stableForNodeAndRandomVaries() {
        assertEquals(Names.forNode("abc"), Names.forNode("abc"))
        val r = Random(1)
        assertTrue((1..20).map { Names.random(r).name }.toSet().size > 15)
    }

    @Test fun uniqueSuffix() {
        assertEquals("Synergy Llama", Names.uniqueIn("Synergy Llama", listOf("Deadline Dodo")))
        assertEquals("Synergy Llama 2", Names.uniqueIn("Synergy Llama", listOf("synergy llama")))
        assertEquals("Synergy Llama 3", Names.uniqueIn("Synergy Llama", listOf("Synergy Llama", "Synergy Llama 2")))
    }

    @Test fun emojiChoicesDistinct() {
        assertEquals(Names.emojiChoices.size, Names.emojiChoices.toSet().size)
    }
}

class ProfileTest {
    @Test fun cleanName() {
        assertEquals("Spicy Walrus", Profile.cleanName("  Spicy \t  Walrus\n"))
        assertEquals(Profile.MAX_NAME, Profile.cleanName("x".repeat(100)).length)
    }

    @Test fun serializesWithDefaults() {
        val p = Profile("node", "Mint Okapi", "🦓")
        val text = Wire.json.encodeToString(Profile.serializer(), p)
        assertTrue("\"color\":\"BLUE\"" in text)
        assertEquals(p, Wire.json.decodeFromString(Profile.serializer(), text))
        // Newer peers may add fields; older ones ignore them.
        assertEquals(p, Wire.json.decodeFromString(Profile.serializer(), text.dropLast(1) + ",\"pronouns\":\"x\"}"))
    }
}

class UpdatesTest {
    @Test fun versionOrder() {
        assertTrue(Versions.isNewer("v0.2.0", "0.1.9"))
        assertTrue(Versions.isNewer("1.0", "0.9.9-debug"))
        assertFalse(Versions.isNewer("0.1.0", "0.1.0-lite"))
        assertFalse(Versions.isNewer("0.1.0", "0.1.1"))
    }

    private val assets = listOf("Slackr-0.2.0-arm64.apk", "Slackr-0.2.0-armv7.apk", "Slackr-0.2.0-x86_64.apk",
        "Slackr-0.2.0-lite.apk", "notes.md")

    @Test fun picksAssetForFlavorAndCpu() {
        assertEquals("Slackr-0.2.0-arm64.apk", ReleaseAssets.pick(assets, "full", listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("Slackr-0.2.0-armv7.apk", ReleaseAssets.pick(assets, "full", listOf("armeabi-v7a")))
        assertEquals("Slackr-0.2.0-lite.apk", ReleaseAssets.pick(assets, "lite", listOf("arm64-v8a")))
        assertNull(ReleaseAssets.pick(assets, "full", listOf("riscv64")))
        assertNull(ReleaseAssets.pick(listOf("Slackr-0.2.0-lite.apk"), "full", listOf("arm64-v8a")))
    }

    @Test fun peerUpdateRules() {
        val peer = PeerBuild("io.github.amruthwo.slackr", "0.2.0", 2, "full", listOf("arm64-v8a"))
        assertTrue(peer.canUpdate("io.github.amruthwo.slackr", "0.1.0", listOf("arm64-v8a")))
        assertFalse(peer.canUpdate("io.github.amruthwo.slackr.lite", "0.1.0", listOf("arm64-v8a")))
        assertFalse(peer.canUpdate("io.github.amruthwo.slackr", "0.2.0", listOf("arm64-v8a")))
        assertFalse(peer.canUpdate("io.github.amruthwo.slackr", "0.1.0", listOf("x86_64")))
        assertTrue(peer.copy(abis = emptyList()).canUpdate("io.github.amruthwo.slackr", "0.1.0", listOf("x86_64")))
    }

    @Test fun brandIsGenerated() {
        assertEquals("Slackr", Brand.APP_NAME)
        assertEquals("_slackr._tcp", Brand.MDNS_SERVICE)
        assertEquals(0xFF36C5F0, Brand.BLUE)
        assertNotEquals(Brand.BLUE, Brand.RED)
    }
}
