// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PodcastTest {
    @Test fun readsApplesSearch() {
        val body = """{"resultCount":3,"results":[
            {"collectionName":"Llama Talk","artistName":"Ana","feedUrl":"https://example.com/llama.rss","artworkUrl600":"https://example.com/a.jpg"},
            {"collectionName":"No Feed","artistName":"Ben"},
            {"collectionName":"Llama Talk again","feedUrl":"https://example.com/llama.rss"}]}"""
        val shows = PodcastFeeds.parseSearch(body)
        assertEquals(1, shows.size, "no feed: skipped; the same feed twice: once")
        assertEquals(PodcastShow("https://example.com/llama.rss", "Llama Talk", "Ana", "https://example.com/a.jpg"), shows[0])
        assertTrue(PodcastFeeds.searchUrl("llama & friends").endsWith("term=llama+%26+friends"))
        assertEquals(emptyList(), PodcastFeeds.parseSearch("not json"))
    }

    @Test fun readsAFeed() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
            <channel>
              <title>Llama Talk</title>
              <itunes:author>Ana</itunes:author>
              <itunes:image href="https://example.com/show.jpg"/>
              <description><![CDATA[<p>All about <b>llamas</b> &amp; friends.</p>]]></description>
              <item>
                <title>Episode 1: Hello</title>
                <guid>ep1</guid>
                <pubDate>Mon, 01 Dec 2025 10:00:00 GMT</pubDate>
                <itunes:duration>1:02:03</itunes:duration>
                <enclosure url="https://example.com/1.mp3" length="1234" type="audio/mpeg"/>
              </item>
              <item>
                <title>Episode 2: Again</title>
                <pubDate>Tue, 09 Dec 2025 10:00:00 +0000</pubDate>
                <itunes:duration>754</itunes:duration>
                <enclosure url="https://example.com/2.m4a" type="audio/x-m4a"/>
              </item>
              <item><title>A video</title><enclosure url="https://example.com/v.mp4" type="video/mp4"/></item>
              <item><title>No file</title></item>
            </channel></rss>"""
        val (show, eps) = PodcastFeeds.parseFeed(xml, "https://example.com/llama.rss")
        assertEquals("Llama Talk", show.title)
        assertEquals("Ana", show.author)
        assertEquals("https://example.com/show.jpg", show.artwork)
        assertEquals("All about llamas & friends.", show.about)
        assertEquals(listOf("Episode 2: Again", "Episode 1: Hello"), eps.map { it.title }, "sound only, newest first")
        assertEquals(754_000, eps[0].durationMs)
        assertEquals(3_723_000, eps[1].durationMs)
        assertEquals("https://example.com/2.m4a", eps[0].guid, "no guid: the file's address")
        assertEquals(1234, eps[1].bytes)
        assertTrue(eps[1].publishedMs > 0)
        assertEquals("Llama Talk - Episode 2_ Again.m4a", PodcastFeeds.fileName(show, eps[0]))
    }
}
