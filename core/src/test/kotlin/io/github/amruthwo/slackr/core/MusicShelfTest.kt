// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.test.Test
import kotlin.test.assertEquals

class MusicShelfTest {
    private fun s(t: String, artist: String, album: String = "", track: Int = 0, albumArtist: String = "", disc: Int = 0) =
        LibVideo("u:$t", t, audio = true, artist = artist, album = album, track = track, albumArtist = albumArtist, disc = disc, tagged = true)

    @Test fun groupsByAlbumAndArtist() {
        val songs = listOf(
            s("Two", "Llamas", "Wool", 2), s("One", "Llamas", "Wool", 1), s("Ten", "Llamas", "Wool", 10),
            s("Duet", "Ana feat. Ben", "Hits", 1, albumArtist = "Various Artists"), s("Solo", "Ben", "Hits", 2, albumArtist = "Various Artists"),
            s("Loose", "Llamas"), s("B-side", "Llamas", "Wool", 1, disc = 2),
        )
        val albums = MusicShelf.albums(songs)
        assertEquals(listOf("Hits", "Wool"), albums.map { it.title })
        assertEquals(listOf("One", "Two", "Ten", "B-side"), albums[1].songs.map { it.title }, "disc, then track number")
        assertEquals("Various Artists", albums[0].artist, "a compilation stays one album")
        val artists = MusicShelf.artists(songs)
        assertEquals(listOf("Llamas", "Various Artists"), artists.map { it.name })
        assertEquals(5, artists[0].songs.size)
        assertEquals(listOf("Duet"), MusicShelf.search(songs, "ana hits").map { it.title })
    }
}
