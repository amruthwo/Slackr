// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * This install's node identity (SPEC §3.2): an Ed25519 key pair. Only the 32-byte [seed] needs storing;
 * the public key and [nodeId] follow from it.
 */
class NodeKeys private constructor(private val seed: ByteArray) {
    private val private = Ed25519PrivateKeyParameters(seed, 0)
    val publicKey: ByteArray = private.generatePublicKey().encoded
    val nodeId: String = NodeId.of(publicKey)

    fun sign(message: ByteArray): ByteArray = Ed25519Signer().run {
        init(true, private)
        update(message, 0, message.size)
        generateSignature()
    }

    /** A copy of the secret seed, for storing (wrapped) on the device. */
    fun exportSeed(): ByteArray = seed.copyOf()

    companion object {
        const val SEED_BYTES = 32

        fun generate(random: SecureRandom = SecureRandom()): NodeKeys =
            NodeKeys(ByteArray(SEED_BYTES).also(random::nextBytes))

        fun fromSeed(seed: ByteArray): NodeKeys {
            require(seed.size == SEED_BYTES) { "Ed25519 seed must be $SEED_BYTES bytes" }
            return NodeKeys(seed.copyOf())
        }

        fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean = runCatching {
            Ed25519Signer().run {
                init(false, Ed25519PublicKeyParameters(publicKey, 0))
                update(message, 0, message.size)
                verifySignature(signature)
            }
        }.getOrDefault(false)
    }
}

object NodeId {
    /** First 16 bytes of SHA-256(public key), base32: 26 lowercase characters. */
    fun of(publicKey: ByteArray): String = Base32.encode(sha256(publicKey).copyOf(16))

    /** A short, readable fingerprint for profiles: "abcd·efgh·ijkl". */
    fun fingerprint(nodeId: String): String = nodeId.take(12).chunked(4).joinToString("·")
}

fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

/** RFC 4648 base32, lowercase, no padding. */
object Base32 {
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz234567"

    fun encode(data: ByteArray): String {
        val out = StringBuilder((data.size * 8 + 4) / 5)
        var buffer = 0
        var bits = 0
        for (b in data) {
            buffer = (buffer shl 8) or (b.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                out.append(ALPHABET[(buffer shr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) out.append(ALPHABET[(buffer shl (5 - bits)) and 31])
        return out.toString()
    }

    fun decode(text: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (ch in text.trimEnd('=').lowercase()) {
            val v = ALPHABET.indexOf(ch)
            require(v >= 0) { "Not base32: '$ch'" }
            buffer = (buffer shl 5) or v
            bits += 5
            if (bits >= 8) {
                out.write((buffer shr (bits - 8)) and 0xff)
                bits -= 8
            }
        }
        return out.toByteArray()
    }
}
