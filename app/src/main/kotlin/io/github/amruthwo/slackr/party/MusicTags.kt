// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import io.github.amruthwo.slackr.core.LibVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Reads each song's tags (title, artist, album, track) and cover art once, in the background, so the Library can
 * show music by artist and album with its art. A big library takes a minute or so the first time; after that only
 * new songs are read. Art is kept per album in the app's own storage.
 */
object MusicTags {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    /** Songs read so far, of how many (null when there's nothing to do). */
    private val _progress = MutableStateFlow<Pair<Int, Int>?>(null)
    val progress: StateFlow<Pair<Int, Int>?> = _progress
    private val mem = android.util.LruCache<String, Bitmap>(300)
    private val none = HashSet<String>()

    @Synchronized fun start(context: Context) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        job = scope.launch {
            val todo = Library.state.value.videos.filter { it.audio && !it.tagged }
            if (todo.isEmpty()) return@launch
            var done = 0
            _progress.value = 0 to todo.size
            todo.chunked(25).forEach { batch ->
                if (!isActive) return@launch
                val read = batch.associate { v -> v.uri to read(app, v) }
                Library.setTags(read)
                done += batch.size
                _progress.value = done to todo.size
            }
            _progress.value = null
        }
    }

    private fun read(context: Context, v: LibVideo): LibVideo {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, Uri.parse(v.uri))
            fun t(k: Int) = r.extractMetadata(k)?.trim().orEmpty()
            val tagged = v.copy(
                title = t(MediaMetadataRetriever.METADATA_KEY_TITLE).ifEmpty { v.title },
                artist = t(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                albumArtist = t(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                album = t(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                track = t(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER).substringBefore('/').toIntOrNull() ?: 0,
                disc = t(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER).substringBefore('/').toIntOrNull() ?: 0,
                durationMs = t(MediaMetadataRetriever.METADATA_KEY_DURATION).toLongOrNull() ?: 0,
                tagged = true,
            )
            val key = tagged.albumKey.ifEmpty { "song|" + v.uri }
            val f = artFile(context, key)
            if (!f.exists()) r.embeddedPicture?.let { bytes ->
                io.github.amruthwo.slackr.ui.ArtCache.decode(bytes, 400)?.let { b ->
                    runCatching { f.parentFile?.mkdirs(); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
                }
            }
            tagged
        } catch (_: Exception) {
            v.copy(tagged = true) // unreadable: don't try again every time
        } finally { runCatching { r.release() } }
    }

    private fun artFile(context: Context, key: String) = File(context.filesDir, "art/" + Integer.toHexString(key.hashCode()) + "_" + key.length + ".jpg")

    /** An album's art (or a lone song's), if it has any. */
    suspend fun art(context: Context, v: LibVideo): Bitmap? = art(context, v.albumKey.ifEmpty { "song|" + v.uri })

    suspend fun art(context: Context, key: String): Bitmap? = withContext(Dispatchers.IO) {
        mem.get(key)?.let { return@withContext it }
        if (key in none) return@withContext null
        val f = artFile(context, key)
        val b = if (f.exists()) runCatching { android.graphics.BitmapFactory.decodeFile(f.path) }.getOrNull() else null
        if (b != null) mem.put(key, b) else if (job?.isActive != true) none += key
        b
    }

    fun cached(key: String): Bitmap? = mem.get(key)
}
