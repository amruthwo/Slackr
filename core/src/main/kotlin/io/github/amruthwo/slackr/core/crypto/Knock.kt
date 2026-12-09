// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.crypto

import io.github.amruthwo.slackr.core.Profile
import io.github.amruthwo.slackr.core.Wire
import io.github.amruthwo.slackr.core.net.Transport
import kotlinx.serialization.Serializable
import java.util.Base64

/**
 * "Ask to join", for someone who found a party but has no invite. Before any key is shared:
 * ```
 * G → H   knock { e: eG, profile }
 * H → G   knockAck { e: eH }                      both now show code(eG, eH): two emoji
 * H → G   admit { box: secretbox(invite, nonce 0, key) }   or   deny { reason }
 * key     HKDF-SHA-512(X25519(e, E'), salt "slackr knock", info eG | eH)
 * ```
 * The emoji let the host check it's really that guest (and the guest that it's really that host): someone in
 * between would end up with different keys on each side, so different emoji.
 */
@Serializable
data class KnockMsg(
    val t: String,
    val v: Int = 1,
    val e: String? = null,
    val profile: Profile? = null,
    val box: String? = null,
    val reason: String? = null,
)

/** What the host sends an admitted guest: everything an invite carries. */
@Serializable
data class Admission(
    val meshId: String,
    val meshKey: String,
    val name: String,
    val ssid: String? = null,
    val passphrase: String? = null,
)

object Knock {
    /** 64 easy-to-tell-apart emoji; a code is two of them (4096 possibilities). */
    val EMOJI = listOf(
        "🦊", "🐙", "🦒", "🐢", "🦉", "🐝", "🦀", "🐳", "🦜", "🐌", "🦔", "🐧", "🦩", "🐞", "🦕", "🐿️",
        "🍉", "🍋", "🍇", "🍒", "🥑", "🌽", "🥕", "🍄", "🌶️", "🍩", "🧁", "🍪", "🥨", "🧀", "🍕", "🌮",
        "⚽", "🎸", "🎲", "🪁", "🎈", "🧩", "🛼", "🏓", "🚲", "🚀", "⛵", "🚂", "🛸", "🎺", "🥁", "🪀",
        "🌵", "🌻", "🌙", "⭐", "🔥", "🌈", "❄️", "⚡", "🍀", "🌊", "⛄", "🌋", "💎", "🔔", "🎁", "🧲",
    )

    fun code(eG: ByteArray, eH: ByteArray): String {
        val h = Nacl.hmac("slackr knock code".toByteArray(), eG, eH)
        return EMOJI[(h[0].toInt() and 0x3f)] + EMOJI[(h[1].toInt() and 0x3f)]
    }

    private fun key(shared: ByteArray, eG: ByteArray, eH: ByteArray) =
        Nacl.hkdf(shared, "slackr knock".toByteArray(), eG + eH, 32)

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String?) = s?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
    private fun write(t: Transport, m: KnockMsg) = t.send(Wire.json.encodeToString(KnockMsg.serializer(), m))
    private fun read(t: Transport): KnockMsg? = t.receive()?.let { runCatching { Wire.json.decodeFromString(KnockMsg.serializer(), it) }.getOrNull() }

    fun parse(text: String): KnockMsg? =
        runCatching { Wire.json.decodeFromString(KnockMsg.serializer(), text) }.getOrNull()?.takeIf { it.t == "knock" }

    /** The guest's side. [onCode] gets the two emoji to show; then this waits for the host's answer. */
    fun ask(t: Transport, profile: Profile, onCode: (String) -> Unit, eph: Nacl.KeyPair = Nacl.x25519KeyPair()): Result<Admission> = runCatching {
        write(t, KnockMsg("knock", e = b64(eph.public), profile = profile))
        val ack = read(t) ?: error("The host didn't answer.")
        if (ack.t == "deny") error(ack.reason ?: "The host said no.")
        val eH = unb64(ack.e)?.takeIf { it.size == 32 } ?: error("That isn't a party.")
        onCode(code(eph.public, eH))
        val answer = read(t) ?: error("The host didn't answer.")
        if (answer.t != "admit") error(answer.reason ?: "The host said no.")
        val k = key(Nacl.x25519(eph.secret, eH), eph.public, eH)
        val plain = Nacl.secretboxOpen(unb64(answer.box) ?: error("Damaged answer."), ByteArray(24), k) ?: error("Damaged answer.")
        Wire.json.decodeFromString(Admission.serializer(), String(plain))
    }

    /** The host's side, after reading [knock]: answers with its key and returns the code to show. */
    class Pending(private val t: Transport, knock: KnockMsg, private val eph: Nacl.KeyPair = Nacl.x25519KeyPair()) {
        val profile: Profile = knock.profile ?: error("no profile")
        private val eG = unb64(knock.e)?.takeIf { it.size == 32 } ?: error("bad key")
        val code: String = code(eG, eph.public)

        init { write(t, KnockMsg("knockAck", e = b64(eph.public))) }

        fun admit(a: Admission) {
            val k = key(Nacl.x25519(eph.secret, eG), eG, eph.public)
            val box = Nacl.secretbox(Wire.json.encodeToString(Admission.serializer(), a).toByteArray(), ByteArray(24), k)
            write(t, KnockMsg("admit", box = b64(box)))
        }

        fun deny(reason: String) = write(t, KnockMsg("deny", reason = reason))
    }

    /** Turns someone away before the lobby (it's full). */
    fun turnAway(t: Transport, reason: String) = write(t, KnockMsg("deny", reason = reason))
}
