// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.crypto

import io.github.amruthwo.slackr.core.Wire
import io.github.amruthwo.slackr.core.net.Transport
import kotlinx.serialization.Serializable
import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.digests.SHA512Digest
import org.bouncycastle.crypto.engines.XSalsa20Engine
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.macs.HMac
import org.bouncycastle.crypto.macs.Poly1305
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.ParametersWithIV
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * The few primitives the link needs, the same ones tweetnacl-js has, so browsers can do exactly what phones do
 * (see docs/SECURITY.md): X25519, NaCl secretbox (XSalsa20-Poly1305), HMAC-SHA-512 and HKDF-SHA-512.
 */
object Nacl {
    private val random = SecureRandom()

    fun randomBytes(n: Int) = ByteArray(n).also(random::nextBytes)

    class KeyPair(val secret: ByteArray, val public: ByteArray)

    fun x25519KeyPair(secret: ByteArray = randomBytes(32)): KeyPair =
        KeyPair(secret, X25519PrivateKeyParameters(secret, 0).generatePublicKey().encoded)

    fun x25519(secret: ByteArray, public: ByteArray): ByteArray {
        val out = ByteArray(32)
        X25519Agreement().apply { init(X25519PrivateKeyParameters(secret, 0)) }.calculateAgreement(X25519PublicKeyParameters(public, 0), out, 0)
        return out
    }

    fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray {
        val m = HMac(SHA512Digest()).apply { init(KeyParameter(key)) }
        parts.forEach { m.update(it, 0, it.size) }
        return ByteArray(64).also { m.doFinal(it, 0) }
    }

    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray =
        ByteArray(length).also { HKDFBytesGenerator(SHA512Digest()).apply { init(HKDFParameters(ikm, salt, info)) }.generateBytes(it, 0, length) }

    /** NaCl `crypto_secretbox`: 16-byte Poly1305 tag, then the ciphertext. */
    fun secretbox(message: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray {
        val stream = XSalsa20Engine().apply { init(true, ParametersWithIV(KeyParameter(key), nonce)) }
        val polyKey = ByteArray(32).also { stream.processBytes(ByteArray(32), 0, 32, it, 0) }
        val out = ByteArray(16 + message.size)
        stream.processBytes(message, 0, message.size, out, 16)
        val mac = Poly1305().apply { init(KeyParameter(polyKey)) }
        mac.update(out, 16, message.size)
        mac.doFinal(out, 0)
        return out
    }

    /** Null if the box was tampered with or sealed with another key. */
    fun secretboxOpen(box: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray? {
        if (box.size < 16) return null
        val stream = XSalsa20Engine().apply { init(false, ParametersWithIV(KeyParameter(key), nonce)) }
        val polyKey = ByteArray(32).also { stream.processBytes(ByteArray(32), 0, 32, it, 0) }
        val mac = Poly1305().apply { init(KeyParameter(polyKey)) }
        mac.update(box, 16, box.size - 16)
        val tag = ByteArray(16).also { mac.doFinal(it, 0) }
        if (!MessageDigest.isEqual(tag, box.copyOfRange(0, 16))) return null
        return ByteArray(box.size - 16).also { stream.processBytes(box, 16, box.size - 16, it, 0) }
    }
}

/** A handshake message. They travel as plain JSON, before anything is sealed. */
@Serializable
data class Hs(val t: String = "hs", val v: Int = Link.VERSION, val e: String? = null, val p: String? = null)

class LinkRefused(message: String) : Exception(message)

/**
 * Seals a [Transport] with the mesh key. The side that connects is the initiator:
 * ```
 * I → R   hs { e: eI }
 * R → I   hs { e: eR, p: HMAC(K, "slackr/r" | eI | eR) }
 * I → R   hs { p: HMAC(K, "slackr/i" | eI | eR) }
 * keys    HKDF-SHA-512(X25519(e, E'), salt K, info "slackr link v1" | eI | eR) → kIR | kRI
 * frames  base64(secretbox(json, nonce = 16 zero bytes | u64 counter, key for that direction))
 * ```
 * Without the mesh key nobody can finish the handshake or read a frame; each link has fresh keys.
 */
class Link private constructor(private val raw: Transport, private val sendKey: ByteArray, private val recvKey: ByteArray) : Transport {
    override val remoteAddress get() = raw.remoteAddress
    private var sendCount = 0L
    private var recvCount = 0L

    override fun send(text: String) {
        // One lock for counting and sending, so frames go out in nonce order.
        synchronized(this) {
            val box = Nacl.secretbox(text.toByteArray(Charsets.UTF_8), nonce(sendCount++), sendKey)
            raw.send(B64.encodeToString(box))
        }
    }

    override fun receive(): String? {
        val text = raw.receive() ?: return null
        val box = runCatching { B64.decode(text) }.getOrNull() ?: throw LinkRefused("unsealed frame")
        val plain = Nacl.secretboxOpen(box, nonce(recvCount++), recvKey) ?: throw LinkRefused("frame failed to open")
        return String(plain, Charsets.UTF_8)
    }

    override fun close() = raw.close()

    companion object {
        const val VERSION = 1
        private val B64 = object { fun encodeToString(b: ByteArray): String = Base64.getEncoder().encodeToString(b); fun decode(s: String): ByteArray = Base64.getDecoder().decode(s) }
        private val INFO = "slackr link v1".toByteArray()
        private val LABEL_R = "slackr/r".toByteArray()
        private val LABEL_I = "slackr/i".toByteArray()

        fun nonce(counter: Long) = ByteArray(24).also { for (i in 0 until 8) it[23 - i] = (counter ushr (8 * i)).toByte() }

        fun meshKeyBytes(meshKey: String): ByteArray =
            runCatching { Base64.getUrlDecoder().decode(meshKey.trim()) }.getOrNull()?.takeIf { it.size == 32 }
                ?: throw LinkRefused("That invitation is incomplete or damaged. Scan the QR code again.")

        /** A token that lets mesh members fetch `/media/` and `/thumb/` over plain HTTP: `?a=<token>`. */
        fun mediaToken(meshKey: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(Nacl.hmac(meshKeyBytes(meshKey), "slackr media".toByteArray()).copyOf(16))

        private fun keys(shared: ByteArray, k: ByteArray, eI: ByteArray, eR: ByteArray): Pair<ByteArray, ByteArray> {
            val okm = Nacl.hkdf(shared, k, INFO + eI + eR, 64)
            return okm.copyOfRange(0, 32) to okm.copyOfRange(32, 64)
        }

        private fun read(raw: Transport): Hs {
            val text = raw.receive() ?: throw LinkRefused("closed during handshake")
            val hs = runCatching { Wire.json.decodeFromString(Hs.serializer(), text) }.getOrNull()
            if (hs == null || hs.t != "hs") throw NotAHandshake(text)
            if (hs.v != VERSION) throw LinkRefused("handshake version ${hs.v}")
            return hs
        }

        private fun write(raw: Transport, hs: Hs) = raw.send(Wire.json.encodeToString(Hs.serializer(), hs))

        /** Connects as the initiator. Throws [LinkRefused] if the other side doesn't hold the same mesh key. */
        fun initiate(raw: Transport, meshKey: String, ephemeral: Nacl.KeyPair = Nacl.x25519KeyPair()): Link {
            val k = meshKeyBytes(meshKey)
            val eI = ephemeral.public
            write(raw, Hs(e = b64(eI)))
            val r = read(raw)
            val eR = r.e?.let(::unb64)?.takeIf { it.size == 32 } ?: throw LinkRefused("bad handshake")
            val proof = r.p?.let(::unb64) ?: throw LinkRefused("bad handshake")
            if (!MessageDigest.isEqual(proof, Nacl.hmac(k, LABEL_R, eI, eR))) throw LinkRefused(WRONG_PARTY)
            write(raw, Hs(p = b64(Nacl.hmac(k, LABEL_I, eI, eR))))
            val (kIR, kRI) = keys(Nacl.x25519(ephemeral.secret, eR), k, eI, eR)
            return Link(raw, sendKey = kIR, recvKey = kRI)
        }

        /** Answers as the responder. Throws [NotAHandshake] if the first message isn't one (an older app). */
        fun respond(raw: Transport, meshKey: String, ephemeral: Nacl.KeyPair = Nacl.x25519KeyPair()): Link {
            val k = meshKeyBytes(meshKey)
            val i = read(raw)
            val eI = i.e?.let(::unb64)?.takeIf { it.size == 32 } ?: throw LinkRefused("bad handshake")
            val eR = ephemeral.public
            write(raw, Hs(e = b64(eR), p = b64(Nacl.hmac(k, LABEL_R, eI, eR))))
            val proof = read(raw).p?.let(::unb64) ?: throw LinkRefused("bad handshake")
            if (!MessageDigest.isEqual(proof, Nacl.hmac(k, LABEL_I, eI, eR))) throw LinkRefused("joiner doesn't have the mesh key")
            val (kIR, kRI) = keys(Nacl.x25519(ephemeral.secret, eI), k, eI, eR)
            return Link(raw, sendKey = kRI, recvKey = kIR)
        }

        const val WRONG_PARTY = "This invitation is for another party, or that party has ended. Ask for a fresh QR code."

        private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
        private fun unb64(s: String) = runCatching { Base64.getDecoder().decode(s) }.getOrNull()
    }
}

/** The first message wasn't a handshake: probably an older app saying hello in the clear. */
class NotAHandshake(val text: String) : Exception("not a handshake")
