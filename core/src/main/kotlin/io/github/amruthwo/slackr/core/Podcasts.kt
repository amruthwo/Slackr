// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.w3c.dom.Element
import java.net.URLEncoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A podcast: found with Apple's podcast search, then read from its own feed. */
@Serializable
data class PodcastShow(val feedUrl: String, val title: String, val author: String = "", val artwork: String = "", val about: String = "")

/** One episode, from the show's feed. */
@Serializable
data class Episode(
    val guid: String,
    val title: String,
    val audioUrl: String,
    val publishedMs: Long = 0,
    val durationMs: Long = 0,
    val bytes: Long = 0,
    val mime: String = "audio/mpeg",
    val summary: String = "",
)

/**
 * Finding podcasts and reading their feeds. The search goes to Apple's free podcast directory (no account or key);
 * everything after that comes straight from each show's own RSS feed.
 */
object PodcastFeeds {
    private val json = Json { ignoreUnknownKeys = true }

    fun searchUrl(term: String): String =
        "https://itunes.apple.com/search?media=podcast&entity=podcast&limit=30&term=" + URLEncoder.encode(term.trim(), "UTF-8")

    /** Apple's answer: the shows that have a feed. */
    fun parseSearch(body: String): List<PodcastShow> = runCatching {
        json.parseToJsonElement(body).jsonObject["results"]!!.jsonArray.mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = o[k]?.jsonPrimitive?.content.orEmpty()
            val feed = s("feedUrl").takeIf { it.startsWith("http") } ?: return@mapNotNull null
            PodcastShow(feed, s("collectionName").ifEmpty { s("trackName") }, s("artistName"),
                s("artworkUrl600").ifEmpty { s("artworkUrl100") })
        }.distinctBy { it.feedUrl }
    }.getOrDefault(emptyList())

    /** A show's RSS feed: the show (title, art, author) and its episodes, newest first. */
    fun parseFeed(xml: String, feedUrl: String): Pair<PodcastShow, List<Episode>> {
        val f = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            // No outside entities: a feed is someone else's file.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = f.newDocumentBuilder().parse(xml.byteInputStream(Charsets.UTF_8))
        val channel = doc.getElementsByTagName("channel").item(0) as? Element ?: error("That isn't a podcast feed")
        fun Element.kids(name: String) = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
            .filter { it.localName == name || it.tagName == name || it.tagName.substringAfter(':') == name }
        fun Element.text(name: String, ns: String? = null) = kids(name).firstOrNull { ns == null || it.namespaceURI?.contains(ns) == true || it.tagName.startsWith("$ns:") }
            ?.textContent?.trim().orEmpty()
        val art = channel.kids("image").firstNotNullOfOrNull { it.getAttribute("href").takeIf { h -> h.isNotEmpty() } }
            ?: channel.kids("image").firstOrNull()?.text("url").orEmpty()
        val show = PodcastShow(feedUrl, channel.text("title").ifEmpty { "Podcast" }, channel.text("author", "itunes"), art,
            clean(channel.text("description")).take(400))
        val episodes = channel.kids("item").mapNotNull { item ->
            val enc = item.kids("enclosure").firstOrNull() ?: return@mapNotNull null
            val url = enc.getAttribute("url").takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val mime = enc.getAttribute("type").ifEmpty { "audio/mpeg" }
            if (!mime.startsWith("audio/") && !url.substringBefore('?').lowercase().let { it.endsWith(".mp3") || it.endsWith(".m4a") }) return@mapNotNull null
            Episode(
                guid = item.text("guid").ifEmpty { url },
                title = item.text("title").ifEmpty { "Episode" },
                audioUrl = url,
                publishedMs = date(item.text("pubDate")),
                durationMs = duration(item.text("duration", "itunes")),
                bytes = enc.getAttribute("length").toLongOrNull() ?: 0,
                mime = mime,
                summary = clean(item.text("summary", "itunes").ifEmpty { item.text("description") }).take(300),
            )
        }.sortedByDescending { it.publishedMs }
        return show to episodes
    }

    /** "1:02:03", "62:03" or seconds. */
    fun duration(s: String): Long {
        if (s.isBlank()) return 0
        val parts = s.trim().split(':').map { it.toDoubleOrNull() ?: return 0 }
        return (parts.fold(0.0) { acc, p -> acc * 60 + p } * 1000).toLong()
    }

    private fun date(s: String): Long = runCatching {
        ZonedDateTime.parse(s.trim().replace(Regex("\\s+"), " "), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    }.recoverCatching {
        ZonedDateTime.parse(s.trim(), DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss zzz", Locale.ENGLISH)).toInstant().toEpochMilli()
    }.getOrDefault(0)

    /** Show notes without their HTML. */
    private fun clean(s: String) = s.replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace("&amp;", "&")
        .replace("&quot;", "\"").replace("&#39;", "'").replace(Regex("\\s+"), " ").trim()

    /** A file name for an episode: "Show - Episode.mp3". */
    fun fileName(show: PodcastShow, e: Episode): String {
        val ext = when {
            e.mime.contains("mp4") || e.mime.contains("m4a") || e.audioUrl.substringBefore('?').endsWith(".m4a") -> "m4a"
            else -> "mp3"
        }
        return (show.title.take(40) + " - " + e.title.take(80)).replace(Regex("[\\\\/:*?\"<>|]"), "_") + "." + ext
    }
}
