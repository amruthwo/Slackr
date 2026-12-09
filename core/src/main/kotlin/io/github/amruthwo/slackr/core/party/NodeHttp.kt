// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.party

import io.github.amruthwo.slackr.core.Names
import io.github.amruthwo.slackr.core.PeerBuild
import io.github.amruthwo.slackr.core.ProfileColor
import io.github.amruthwo.slackr.core.Wire
import io.github.amruthwo.slackr.core.net.CachePolicy
import io.github.amruthwo.slackr.core.net.HttpRequest
import io.github.amruthwo.slackr.core.net.HttpResponse
import io.github.amruthwo.slackr.core.net.Source
import kotlinx.serialization.Serializable

/** The routes every node serves on its HTTP port (SPEC §13.1); the host adds the web client and `/ws`. */
internal class NodeHttp(
    private val platform: Platform,
    /** For media this node doesn't have: where to fetch it from, or null. */
    private val upstream: (contentHash: String) -> String?,
    private val serveWeb: Boolean,
) {
    @Serializable
    private data class NameSuggestion(val name: String, val emoji: String, val emojiChoices: List<String>, val colors: List<String>)

    private val webTypes = mapOf(
        "html" to "text/html; charset=utf-8", "js" to "text/javascript; charset=utf-8", "css" to "text/css; charset=utf-8",
        "png" to "image/png", "svg" to "image/svg+xml", "webmanifest" to "application/manifest+json",
        "json" to "application/json", "webp" to "image/webp",
    )

    fun resolve(req: HttpRequest): HttpResponse {
        val path = req.path
        val notFound = HttpResponse.Status(404, "Not Found")
        when {
            path.startsWith("/media/") -> {
                val hash = path.removePrefix("/media/")
                platform.localMedia(hash)?.let { return HttpResponse.Body(it) }
                return upstream(hash)?.let { HttpResponse.Proxy(it) } ?: notFound
            }
            path.startsWith("/thumb/") -> {
                val hash = path.removePrefix("/thumb/")
                platform.thumbnail(hash)?.let { return HttpResponse.Body(it) }
                return upstream(hash)?.let { HttpResponse.Proxy(it.replace("/media/", "/thumb/")) } ?: notFound
            }
            path == "/version" -> return HttpResponse.Body(
                Source.bytes(Wire.json.encodeToString(PeerBuild.serializer(), platform.build).toByteArray(), "application/json")
            )
            path == "/apk" -> return platform.apk()?.let { HttpResponse.Body(it) } ?: notFound
        }
        if (!serveWeb) return notFound
        if (path == "/name") {
            val n = Names.random()
            val body = NameSuggestion(n.name, n.emoji, Names.emojiChoices, ProfileColor.entries.map { it.name })
            return HttpResponse.Body(Source.bytes(Wire.json.encodeToString(NameSuggestion.serializer(), body).toByteArray(), "application/json"))
        }
        val name = if (path == "/" || path.isEmpty()) "index.html" else path.removePrefix("/")
        if (name.contains("..")) return notFound
        val src = platform.webAsset(name) ?: return notFound
        val type = webTypes[name.substringAfterLast('.')] ?: "application/octet-stream"
        if (name == "index.html") {
            // The page reloads itself when the host's version changes; scripts and styles are cache-busted by it.
            val v = "${platform.build.versionName}-${platform.build.versionCode}"
            val html = src.open(0).use { it.readBytes() }.toString(Charsets.UTF_8).replace("{{V}}", v)
            return HttpResponse.Body(Source.bytes(html.toByteArray(), type))
        }
        val cache = if (name.startsWith("icons/")) CachePolicy.LONG else CachePolicy.NEVER
        return HttpResponse.Body(Source(src.length, type, cache, open = src.open))
    }
}
