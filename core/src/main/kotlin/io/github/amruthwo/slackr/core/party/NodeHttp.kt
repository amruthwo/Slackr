// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.party

import io.github.amruthwo.slackr.core.Names
import io.github.amruthwo.slackr.core.ChatImage
import io.github.amruthwo.slackr.core.ImageStore
import io.github.amruthwo.slackr.core.PeerBuild
import io.github.amruthwo.slackr.core.ProfileColor
import io.github.amruthwo.slackr.core.Wire
import io.github.amruthwo.slackr.core.net.CachePolicy
import io.github.amruthwo.slackr.core.net.HttpRequest
import io.github.amruthwo.slackr.core.net.HttpResponse
import io.github.amruthwo.slackr.core.net.Source
import kotlinx.serialization.Serializable

/** The routes every node serves on its HTTP port; the host adds the web client and `/ws`. */
internal class NodeHttp(
    private val platform: Platform,
    /** For media this node doesn't have: where to fetch it from, or null. */
    private val upstream: (contentHash: String) -> String?,
    private val serveWeb: Boolean,
    /** Media and thumbnails need `?a=<token>`, which only mesh members can work out. */
    private val mediaToken: String,
    /** The host's chat pictures: accepts uploads at `/upload` and serves `/img/<hash>`. Null on other nodes. */
    private val images: ImageStore? = null,
    /** On a bridge: its parent (`http://addr:port`), which chat pictures are fetched from and uploaded to. */
    private val parent: (() -> String?)? = null,
) {
    @Serializable
    private data class NameSuggestion(val name: String, val emoji: String, val emojiChoices: List<String>, val colors: List<String>)

    private val webTypes = mapOf(
        "html" to "text/html; charset=utf-8", "js" to "text/javascript; charset=utf-8", "css" to "text/css; charset=utf-8",
        "png" to "image/png", "svg" to "image/svg+xml", "webmanifest" to "application/manifest+json",
        "json" to "application/json", "webp" to "image/webp", "ttf" to "font/ttf",
    )

    private companion object {
        val WEB_ADD_PATHS = setOf("/add-file", "/add-link", "/adds", "/add-cancel")
    }

    private fun withToken(url: String) = "$url?a=$mediaToken"

    /** A picture sent from behind a bridge: passed up, and the host's answer passed back. */
    private fun relayUpload(base: String, body: ByteArray): HttpResponse = runCatching {
        val c = java.net.URL(withToken("$base/upload")).openConnection() as java.net.HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = 5_000; c.readTimeout = 30_000
        c.setFixedLengthStreamingMode(body.size)
        c.setRequestProperty("Content-Type", "application/octet-stream")
        c.outputStream.use { it.write(body) }
        if (c.responseCode != 200) HttpResponse.Status(c.responseCode, "Upstream refused")
        else HttpResponse.Body(Source.bytes(c.inputStream.use { it.readBytes() }, "application/json"))
    }.getOrElse { HttpResponse.Status(502, "Bad Gateway") }

    private fun json(text: String) = HttpResponse.Body(Source.bytes(text.toByteArray(), "application/json"))

    /** A browser on this phone adding a file or a link (see [WebAdds]). */
    private fun webAdd(req: HttpRequest): HttpResponse {
        val adds = platform.webAdds ?: return HttpResponse.Status(501, "Not here")
        val by = req.query["by"]?.takeIf { it.isNotBlank() } ?: return HttpResponse.Status(400, "Bad Request")
        return runCatching {
            when (req.path) {
                "/adds" -> json(Wire.json.encodeToString(WebAddsInfo.serializer(), WebAddsInfo(adds.links, adds.jobs(by))))
                "/add-cancel" -> { adds.cancel(by, req.query["id"].orEmpty()); json("{}") }
                "/add-file" -> {
                    val input = req.stream ?: return HttpResponse.Status(400, "Bad Request")
                    val name = req.query["name"]?.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_")?.take(150)?.ifBlank { null } ?: "Upload"
                    val mime = req.query["type"]?.takeIf { it.startsWith("video/") || it.startsWith("audio/") } ?: "video/mp4"
                    json(Wire.json.encodeToString(WebJob.serializer(), adds.upload(by, name, mime, req.length, input)))
                }
                else -> { // "/add-link"
                    if (!adds.links) return HttpResponse.Status(501, "This phone can't download links")
                    val r = Wire.json.decodeFromString(LinkRequest.serializer(), (req.body ?: ByteArray(0)).toString(Charsets.UTF_8))
                    if (!r.url.startsWith("http://") && !r.url.startsWith("https://")) return HttpResponse.Status(400, "Not a link")
                    json(Wire.json.encodeToString(WebJob.serializer(), adds.link(by, r.url.take(2000), r.quality)))
                }
            }
        }.getOrElse { e -> platform.log("web add: $e"); HttpResponse.Status(500, (e.message ?: "Failed").lines().first().take(200)) }
    }

    fun resolve(req: HttpRequest): HttpResponse {
        val path = req.path
        val notFound = HttpResponse.Status(404, "Not Found")
        val needsToken = path.startsWith("/media/") || path.startsWith("/thumb/") || path.startsWith("/img/") || path == "/upload" ||
            path == "/add-file" || path == "/add-link" || path == "/adds" || path == "/add-cancel"
        if (needsToken && req.query["a"] != mediaToken) return HttpResponse.Status(403, "Forbidden")
        if (serveWeb && path in WEB_ADD_PATHS) return webAdd(req)
        if (req.method == "POST" && path == "/upload" && images == null && parent != null) {
            val base = parent.invoke() ?: return HttpResponse.Status(503, "Not connected")
            return relayUpload(base, req.body ?: ByteArray(0))
        }
        if (path.startsWith("/img/") && images == null && parent != null) {
            val base = parent.invoke() ?: return HttpResponse.Status(503, "Not connected")
            return HttpResponse.Proxy(withToken("$base$path"))
        }
        if (req.method == "POST") {
            if (path != "/upload" || images == null) return HttpResponse.Status(405, "Method Not Allowed")
            val info = images.put(req.body ?: ByteArray(0)) ?: return HttpResponse.Status(415, "Not a picture")
            return HttpResponse.Body(Source.bytes(Wire.json.encodeToString(ChatImage.serializer(), info).toByteArray(), "application/json"))
        }
        if (path.startsWith("/img/") && images != null) {
            val (info, bytes) = images.get(path.removePrefix("/img/")) ?: return notFound
            return HttpResponse.Body(Source.bytes(bytes, info.type, CachePolicy.LONG))
        }
        when {
            path.startsWith("/media/") -> {
                val hash = path.removePrefix("/media/")
                platform.localMedia(hash)?.let { return HttpResponse.Body(it) }
                val cache = platform.relayCache
                // Passed on through here: from the cache, which fills from upstream the first time.
                if (cache != null && cache.has(hash)) return HttpResponse.Body(cache.source(hash, "") ?: return notFound)
                val up = upstream(hash) ?: return notFound
                cache?.source(hash, withToken(up))?.let { return HttpResponse.Body(it) }
                return HttpResponse.Proxy(withToken(up))
            }
            path.startsWith("/thumb/") -> {
                val hash = path.removePrefix("/thumb/")
                platform.thumbnail(hash)?.let { return HttpResponse.Body(it) }
                return upstream(hash)?.let { HttpResponse.Proxy(withToken(it.replace("/media/", "/thumb/"))) } ?: notFound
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
        val cache = if (name.startsWith("icons/") || name.startsWith("fonts/") || name.startsWith("earth/")) CachePolicy.LONG else CachePolicy.NEVER
        return HttpResponse.Body(Source(src.length, type, cache, open = src.open))
    }
}
