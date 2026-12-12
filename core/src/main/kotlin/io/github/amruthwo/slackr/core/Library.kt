// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlinx.serialization.Serializable

/** A video in this phone's library: where it is, and the folder it shows in ("" for top level, else e.g. "Movies/Pixar"). */
@Serializable
data class LibVideo(
    val uri: String,
    val title: String,
    val folder: String = "",
    val size: Long = 0,
    /** Music or a podcast. */
    val audio: Boolean = false,
    /** From a song's tags, read once in the background ([tagged]): for browsing music by artist and album. */
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val track: Int = 0,
    val disc: Int = 0,
    val durationMs: Long = 0,
    val tagged: Boolean = false,
) {
    /** Who an album is filed under: its album artist, else the song's artist. */
    val filedUnder: String get() = albumArtist.ifBlank { artist }.ifBlank { "Unknown artist" }
    /** Groups an album's songs (and names its cover art), or "" with no album. */
    val albumKey: String get() = if (album.isBlank()) "" else (filedUnder.lowercase() + "|" + album.lowercase()).trim()
}

/** Music by artist and album, from the songs' tags. */
object MusicShelf {
    data class Album(val key: String, val title: String, val artist: String, val songs: List<LibVideo>)
    data class Artist(val name: String, val albums: List<Album>, val songs: List<LibVideo>)

    /** Songs in album order: disc, track, then title. */
    val trackOrder: Comparator<LibVideo> = compareBy<LibVideo>({ it.disc }, { if (it.track > 0) it.track else Int.MAX_VALUE }).thenBy(NaturalOrder) { it.title }

    fun albums(songs: List<LibVideo>): List<Album> = songs.filter { it.albumKey.isNotEmpty() }.groupBy { it.albumKey }
        .map { (k, s) -> Album(k, s.first().album, s.first().filedUnder, s.sortedWith(trackOrder)) }
        .sortedWith(compareBy(NaturalOrder) { it.title })

    fun artists(songs: List<LibVideo>): List<Artist> = songs.groupBy { it.filedUnder.lowercase() }
        .map { (_, s) -> Artist(s.first().filedUnder, albums(s), s.sortedWith(compareBy(NaturalOrder) { it.title })) }
        .sortedWith(compareBy(NaturalOrder) { it.name.removePrefix("The ").removePrefix("the ") })

    /** Songs matching every word of [query] in their title, artist or album. */
    fun search(songs: List<LibVideo>, query: String): List<LibVideo> {
        val words = Folders.fold(query).split(' ').filter { it.isNotEmpty() }
        return songs.filter { s -> val hay = Folders.fold("${s.title} ${s.artist} ${s.albumArtist} ${s.album}"); words.all { it in hay } }
            .sortedWith(compareBy(NaturalOrder) { it.title })
    }
}

/** "3 videos", "12 tracks" or "3 videos, 12 tracks" (tracks: music and podcasts alike). */
fun countWords(total: Int, sounds: Int): String {
    val v = total - sounds
    fun n(k: Int, word: String) = "$k $word${if (k == 1) "" else "s"}"
    return when {
        sounds == 0 -> n(v, "video")
        v == 0 -> n(sounds, "track")
        else -> n(v, "video") + ", " + n(sounds, "track")
    }
}

/** A folder the user added; "Refresh" rescans it for new videos. [name] is its top-level folder in the library. */
@Serializable
data class LibRoot(val treeUri: String, val name: String)

/** The library, kept between sessions on this phone only. */
@Serializable
data class LibraryState(val roots: List<LibRoot> = emptyList(), val videos: List<LibVideo> = emptyList())

/** Sorts "Episode 2" before "Episode 10", case-insensitively. */
object NaturalOrder : Comparator<String> {
    private val chunk = Regex("\\d+|\\D+")

    override fun compare(a: String, b: String): Int {
        val x = chunk.findAll(a.lowercase()).map { it.value }.toList()
        val y = chunk.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]
            val q = y[i]
            val c = if (p[0].isDigit() && q[0].isDigit()) {
                val pn = p.trimStart('0')
                val qn = q.trimStart('0')
                if (pn.length != qn.length) pn.length - qn.length else pn.compareTo(qn)
            } else p.compareTo(q)
            if (c != 0) return c
        }
        return x.size - y.size
    }
}

/** A subfolder as seen from its parent, with how many videos are inside it (at any depth). */
data class FolderEntry(val name: String, val path: String, val videoCount: Int, val audioCount: Int = 0)

/** Folder browsing and search over the library's flat list of videos. */
object Folders {
    /**
     * Videos whose title or folder contains every word of [query] (any case, accents ignored), sorted by title.
     * Words can be partial and in any order: "season 2 blu" finds "Bluey/Season 2".
     */
    fun search(items: List<LibVideo>, query: String): List<LibVideo> {
        val words = fold(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return items.filter { m -> val hay = fold(m.title + " " + m.folder); words.all { it in hay } }
            .sortedWith(compareBy(NaturalOrder) { it.title })
    }

    /** Lowercase, accents off, punctuation to spaces: "Pokémon: Season 1" → "pokemon  season 1". */
    fun fold(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]"), " ")

    fun isInside(folder: String, path: String): Boolean =
        path.isEmpty() || folder == path || folder.startsWith("$path/")

    /** Immediate subfolders of [path], and the videos directly in it, both naturally sorted. */
    fun list(items: List<LibVideo>, path: String): Pair<List<FolderEntry>, List<LibVideo>> {
        val prefix = if (path.isEmpty()) "" else "$path/"
        val sub = items.filter { it.folder.startsWith(prefix) && it.folder.length > prefix.length }
            .groupBy { it.folder.removePrefix(prefix).substringBefore('/') }
            .map { (name, vids) -> FolderEntry(name, prefix + name, vids.size, vids.count { it.audio }) }
            .sortedWith(compareBy(NaturalOrder) { it.name })
        val here = items.filter { it.folder == path }.sortedWith(compareBy(NaturalOrder) { it.title })
        return sub to here
    }

    /** Every video in [path] and its subfolders, in browsing order (by folder, then title). */
    fun allIn(items: List<LibVideo>, path: String): List<LibVideo> =
        items.filter { isInside(it.folder, path) }
            .sortedWith(compareBy<LibVideo, String>(NaturalOrder) { it.folder }.thenBy(NaturalOrder) { it.title })

    fun parent(path: String): String = path.substringBeforeLast('/', "")
    fun name(path: String): String = path.substringAfterLast('/')

    /** A new top-level name for a folder called [base] that doesn't clash with [taken]: "Movies", "Movies (2)", … */
    fun freeName(base: String, taken: Set<String>): String =
        generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base ($it)" }.first { it !in taken }
}
