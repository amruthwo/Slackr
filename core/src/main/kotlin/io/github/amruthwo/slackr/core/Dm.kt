// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import io.github.amruthwo.slackr.core.crypto.Nacl
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Base64

/**
 * A private message on the wire: sealed end to end, so the host (and later, relays) pass it along without being able
 * to read it. Sender → host with no [from]; the host stamps [from] and [sentAtMs] and passes it to [to], or keeps
 * it for up to a day if they're away.
 */
@Serializable @SerialName("dm")
data class Dm(
    val msgId: String,
    val to: String,
    val nonce: String,
    val box: String,
    val from: String = "",
    val sentAtMs: Long = 0,
) : Msg

/** What's inside a [Dm]'s box. [to] is repeated inside, so a box can't be passed on to someone else as if it were theirs. */
@Serializable
data class DmBody(val text: String, val to: String, val replyTo: String? = null)

/** A private message as this device shows it. [peer] is the other person, whichever way it went. */
@Serializable
data class DmMsg(
    val msgId: String,
    val peer: String,
    val mine: Boolean,
    val text: String,
    val atMs: Long,
    val replyTo: String? = null,
)

/**
 * The DM key scheme (docs/SECURITY.md, "Private messages"):
 * ```
 * key   = HKDF-SHA-512(X25519(mine, theirs), salt "slackr dm", info lo | hi)   (lo, hi = the two public keys, sorted)
 * box   = secretbox(json(DmBody), random 24-byte nonce, key)
 * code  = safety code: 12 digits from SHA-512("slackr dm code" | lo | hi), the same on both screens
 * ```
 * Phones derive their DM key pair from the identity seed (HKDF, info "slackr dm key"); browsers make one and keep it.
 */
object DmBox {
    private val b64e = Base64.getEncoder()
    private val b64d = Base64.getDecoder()

    fun keyPairFromSeed(seed: ByteArray): Nacl.KeyPair =
        Nacl.x25519KeyPair(Nacl.hkdf(seed, ByteArray(0), "slackr dm key".toByteArray(), 32))

    private fun sorted(a: ByteArray, b: ByteArray): Pair<ByteArray, ByteArray> {
        for (i in a.indices) {
            val x = a[i].toInt() and 0xff
            val y = b[i].toInt() and 0xff
            if (x != y) return if (x < y) a to b else b to a
        }
        return a to b
    }

    fun key(mine: Nacl.KeyPair, theirs: ByteArray): ByteArray {
        val (lo, hi) = sorted(mine.public, theirs)
        return Nacl.hkdf(Nacl.x25519(mine.secret, theirs), "slackr dm".toByteArray(), lo + hi, 32)
    }

    fun seal(body: DmBody, mine: Nacl.KeyPair, theirs: ByteArray, nonce: ByteArray = Nacl.randomBytes(24)): Pair<String, String> {
        val box = Nacl.secretbox(Wire.json.encodeToString(DmBody.serializer(), body).toByteArray(), nonce, key(mine, theirs))
        return b64e.encodeToString(nonce) to b64e.encodeToString(box)
    }

    fun open(dm: Dm, mine: Nacl.KeyPair, theirs: ByteArray): DmBody? = runCatching {
        val plain = Nacl.secretboxOpen(b64d.decode(dm.box), b64d.decode(dm.nonce), key(mine, theirs)) ?: return null
        Wire.json.decodeFromString(DmBody.serializer(), String(plain))
    }.getOrNull()

    /** 12 digits in three groups, the same on both phones: compare them to know nobody's in between. */
    fun safetyCode(a: ByteArray, b: ByteArray): String {
        val (lo, hi) = sorted(a, b)
        val h = java.security.MessageDigest.getInstance("SHA-512").digest("slackr dm code".toByteArray() + lo + hi)
        val n = h.take(6).fold(0L) { acc, x -> (acc shl 8) or (x.toLong() and 0xff) } % 1_000_000_000_000L
        return "%012d".format(n).chunked(4).joinToString(" ")
    }

    fun decodeKey(s: String?): ByteArray? = s?.let { runCatching { b64d.decode(it) }.getOrNull() }?.takeIf { it.size == 32 }
    fun encodeKey(k: ByteArray): String = b64e.encodeToString(k)
}

/**
 * This device's private messages in a party: seals what it sends, opens what it gets (dropping anything that
 * doesn't open, isn't for it, or claims to be from someone whose key doesn't match), and keeps them in order.
 */
class DmInbox(private val myId: String, private val keys: Nacl.KeyPair?, private val keyOf: (String) -> ByteArray?) {
    private val byId = LinkedHashMap<String, DmMsg>()

    val available get() = keys != null

    @Synchronized fun all(): List<DmMsg> = byId.values.sortedBy { it.atMs }

    /** Seals [text] for [to]; null if either side has no DM key. */
    @Synchronized fun send(to: String, text: String, replyTo: String?, nowMs: Long): Dm? {
        val k = keys ?: return null
        val theirs = keyOf(to) ?: return null
        val clean = text.trim().take(Chat.MAX_TEXT).ifEmpty { return null }
        val id = newDmId()
        val (nonce, box) = DmBox.seal(DmBody(clean, to, replyTo), k, theirs)
        byId[id] = DmMsg(id, to, mine = true, text = clean, atMs = nowMs, replyTo = replyTo)
        trim()
        return Dm(id, to, nonce, box)
    }

    /** A DM that arrived (already stamped by the host). Returns the opened message, or null if it's not good. */
    @Synchronized fun receive(dm: Dm): DmMsg? {
        val k = keys ?: return null
        if (dm.to != myId || dm.from.isEmpty() || dm.msgId in byId) return null
        val theirs = keyOf(dm.from) ?: return null
        val body = DmBox.open(dm, k, theirs)?.takeIf { it.to == myId } ?: return null
        val m = DmMsg(dm.msgId, dm.from, mine = false, text = body.text.take(Chat.MAX_TEXT), atMs = dm.sentAtMs, replyTo = body.replyTo)
        byId[m.msgId] = m
        trim()
        return m
    }

    private fun trim() { while (byId.size > 2_000) byId.remove(byId.keys.first()) }

    private fun newDmId() = java.util.UUID.randomUUID().toString().replace("-", "").take(20)
}

/** On the host: DMs for people who are away, kept up to a day (and at most 200 each), delivered when they're back. */
class DmPostbox(private val keepMs: Long = 24 * 3_600_000L, private val perPerson: Int = 200) {
    private val waiting = HashMap<String, ArrayDeque<Dm>>()

    @Synchronized fun keep(dm: Dm) {
        val q = waiting.getOrPut(dm.to) { ArrayDeque() }
        q.addLast(dm)
        while (q.size > perPerson) q.removeFirst()
    }

    @Synchronized fun collect(nodeId: String, nowMs: Long): List<Dm> =
        waiting.remove(nodeId)?.filter { nowMs - it.sentAtMs < keepMs } ?: emptyList()
}
