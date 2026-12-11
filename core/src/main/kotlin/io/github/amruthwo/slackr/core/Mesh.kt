// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlinx.serialization.Serializable
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Base64

/** A watch party's mesh, remembered on the device that made or joined it. */
@Serializable
data class Mesh(
    val meshId: String,
    val name: String,
    /** 32 random bytes, base64url. Authenticates links from Phase 3. */
    val meshKey: String,
    /** Wall-clock ms. */
    val created: Long,
    val ownerNodeId: String,
    /** This device's own hotspot for this mesh, kept so joiners' phones remember it. */
    val wifi: WifiCredentials? = null,
    /** For a party joined (not made) here: the host's address from the invite, to rejoin later. */
    val host: String? = null,
    /** Wall-clock ms, last time this phone was in it. */
    val lastUsed: Long = 0,
    /** Hosted here, then handed over as this phone left: who took over, to find the party again through them. */
    val handedTo: Heir? = null,
) {
    val info get() = MeshInfo(meshId, name)

    companion object {
        private val random = SecureRandom()

        fun create(name: String, owner: String, nowMs: Long, wifi: WifiCredentials? = null): Mesh {
            val id = ByteArray(16).also(random::nextBytes)
            val key = ByteArray(32).also(random::nextBytes)
            return Mesh(Base32.encode(id), name, b64url(key), nowMs, owner, wifi)
        }

        fun b64url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}

/**
 * An invitation: `slackr://join?m=<meshId>&k=<meshKey>&ssid=…&pw=…&h=<host:port>&n=<name>`.
 * The browser form is `http://<host>:47642/#m=…&k=…`: the key stays in the fragment, never sent to a server.
 */
data class Invite(
    val meshId: String,
    val meshKey: String,
    val name: String? = null,
    val ssid: String? = null,
    val passphrase: String? = null,
    /** "192.168.49.1" or "192.168.49.1:47641". */
    val host: String? = null,
) {
    val hostAddress: String? get() = host?.substringBefore(':')?.takeIf { it.isNotBlank() }

    fun toUri(): String = buildString {
        append("${Brand.URL_SCHEME}://join?m=").append(enc(meshId)).append("&k=").append(enc(meshKey))
        name?.let { append("&n=").append(enc(it)) }
        ssid?.let { append("&ssid=").append(enc(it)) }
        passphrase?.let { append("&pw=").append(enc(it)) }
        host?.let { append("&h=").append(enc(it)) }
    }

    /** The second QR for iPhones and laptops: opens the web app on the host. */
    fun webUrl(): String? = hostAddress?.let { "http://$it:${Ports.HTTP}/#m=${enc(meshId)}&k=${enc(meshKey)}" }

    companion object {
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        /** Parses an app invite or a web link. Null if it isn't one of ours. */
        fun parse(text: String): Invite? {
            val t = text.trim()
            val query = when {
                t.startsWith("${Brand.URL_SCHEME}://join?", ignoreCase = true) -> t.substringAfter('?')
                (t.startsWith("http://") || t.startsWith("https://")) && t.contains("#m=") -> {
                    val host = t.substringAfter("://").substringBefore('/').substringBefore('#')
                    t.substringAfter('#') + "&h=" + host.substringBefore(':')
                }
                else -> return null
            }
            val params = query.split('&').mapNotNull { p ->
                val i = p.indexOf('=')
                if (i <= 0) null else p.substring(0, i) to runCatching { URLDecoder.decode(p.substring(i + 1), "UTF-8") }.getOrNull()
            }.filter { it.second != null }.associate { it.first to it.second!! }
            val m = params["m"]?.takeIf { it.isNotBlank() } ?: return null
            val k = params["k"]?.takeIf { it.isNotBlank() } ?: return null
            return Invite(m, k, params["n"], params["ssid"], params["pw"], params["h"])
        }
    }
}

/** A standard Wi-Fi QR code: phone cameras offer to join the network when they scan it. */
fun wifiQrText(c: WifiCredentials): String {
    fun esc(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:").replace("\"", "\\\"")
    return "WIFI:T:WPA;S:${esc(c.ssid)};P:${esc(c.passphrase)};;"
}

/** Simple, easy-to-type words for hotspot names and passphrases. */
object Words {
    private val list = (
        "acorn amber apple arrow aspen autumn badge bagel basil beach berry birch biscuit blossom breeze brook " +
            "bubble button cactus candle canyon caramel cedar cherry cider cinnamon clover cloud cobalt cocoa comet " +
            "coral cotton crayon cricket crystal daisy dawn delta denim dune echo ember fern fiesta fig flint " +
            "forest fossil galaxy garden ginger glacier gravy harbor hazel honey island ivy jasmine jelly juniper " +
            "kettle kiwi lagoon lantern lemon lilac lime linen lotus maple marble meadow melon meteor mint mocha " +
            "moss nectar noodle nutmeg oasis olive orbit orchid otter paddle panda papaya pebble pepper petal pickle " +
            "pine pixel plum pocket pretzel puddle pumpkin quartz quill rain raisin ribbon river rocket saffron sage " +
            "sail sequoia shell sierra slate sparrow spruce starlight summit sunset taco teapot thistle thunder tide " +
            "tofu topaz tulip tundra velvet violet waffle walnut willow winter yarrow zephyr anchor banjo beacon cabin canoe " +
            "compass domino falcon feather harvest igloo jigsaw kayak lighthouse marshmallow mitten nebula paprika " +
            "parrot plaza radish sundae tango trumpet umbrella vanilla walrus"
        ).split(' ')

    fun random(random: java.util.Random = SecureRandom()): String = list[random.nextInt(list.size)]

    /** "maple-otter-river": about 24 bits, enough for a hotspot that only lives for a party (links are sealed from Phase 3). */
    fun passphrase(random: java.util.Random = SecureRandom()): String = List(3) { random(random) }.joinToString("-")

    val size get() = list.size
}
