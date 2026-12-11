// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.share

import android.content.Context
import io.github.amruthwo.slackr.Prefs
import io.github.amruthwo.slackr.party.AndroidPlatform
import io.github.amruthwo.slackr.party.Library
import io.github.amruthwo.slackr.party.LocalMedia
import io.github.amruthwo.slackr.party.Parties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The cache of other people's videos (what this phone played from them or passed on, SPEC §6.2), for Settings:
 * how big it may get, emptying it, and keeping what's in it as files of your own.
 */
object Storage {
    val sizesGb = listOf(1, 2, 5, 10, 20)

    fun usedBytes(context: Context) = AndroidPlatform.cache(context).usedBytes()
    fun count(context: Context) = AndroidPlatform.cache(context).holding().size

    fun setLimit(context: Context, gb: Int) {
        Prefs.cacheGb = gb
        AndroidPlatform.cache(context).maxBytes = gb.toLong() shl 30
    }

    fun clear(context: Context) = AndroidPlatform.cache(context).clear()

    /**
     * Moves every cached copy into the video or sound folder, named from Up next where it's known, and into the
     * Library; this phone then has them as its own (and still shares them). Returns how many moved.
     */
    suspend fun keepAll(context: Context, progress: (done: Int, of: Int) -> Unit = { _, _ -> }): Int = withContext(Dispatchers.IO) {
        val cache = AndroidPlatform.cache(context)
        val held = cache.held().filter { !LocalMedia.has(it.hash) }
        val items = Parties.party.value?.playlist?.value?.items.orEmpty().associateBy { it.contentHash }
        var moved = 0
        held.forEachIndexed { i, h ->
            progress(i, held.size)
            val mime = h.mime.substringBefore(';').trim().ifEmpty { "video/mp4" }
            val item = items[h.hash]
            val base = (item?.title ?: "Slackr ${h.hash.take(8)}").replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().take(120)
            runCatching {
                val uri = Saved.store(context, "$base.${extension(mime)}", mime, h.file.inputStream(), h.file.length())
                LocalMedia.registerKnown(h.hash, uri, mime, h.file.length(), item?.durationMs ?: 0)
                Library.addVideos(context, listOf(uri))
                cache.drop(h.hash)
                moved++
            }
        }
        progress(held.size, held.size)
        moved
    }

    private fun extension(mime: String) = when (mime) {
        "video/webm" -> "webm"
        "video/x-matroska" -> "mkv"
        "video/quicktime" -> "mov"
        "audio/mpeg" -> "mp3"
        "audio/mp4", "audio/aac" -> "m4a"
        "audio/flac" -> "flac"
        "audio/wav", "audio/x-wav" -> "wav"
        "audio/ogg" -> "ogg"
        else -> if (mime.startsWith("audio/")) "m4a" else "mp4"
    }

    fun gb(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
        else -> "${bytes shr 20} MB"
    }
}
