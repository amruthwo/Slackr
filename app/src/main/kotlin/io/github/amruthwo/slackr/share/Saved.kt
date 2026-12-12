// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.share

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.amruthwo.slackr.party.Library
import io.github.amruthwo.slackr.party.Parties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/**
 * Downloads and shared files are kept in the phone's own Movies/Slackr (or Music/Slackr for sound), where the
 * gallery and music apps see them too, then go in the Library and, when you're in a party, in Up next.
 */
object Saved {
    /** As chosen in Settings: Movies/Slackr and Music/Slackr unless changed. */
    fun folder(audio: Boolean) = if (audio) io.github.amruthwo.slackr.Prefs.audioFolder else io.github.amruthwo.slackr.Prefs.videoFolder

    /** The folders Settings offers: shared storage only shows files under these. */
    val videoRoots = listOf("Movies", "Download", "DCIM")
    val audioRoots = listOf("Music", "Podcasts", "Audiobooks", "Download")

    /** Copies [input] into the video or sound folder as [name] and returns its address there. */
    suspend fun store(context: Context, name: String, mime: String, input: InputStream, expectedBytes: Long = -1,
                      /** Somewhere else than the usual folder (podcasts go in Podcasts/Slackr/<show>). */ into: String? = null): Uri = withContext(Dispatchers.IO) {
        val audio = mime.startsWith("audio/")
        val collection = if (audio) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, (into ?: folder(audio)) + "/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val cr = context.contentResolver
        val uri = cr.insert(collection, values) ?: error("Couldn't save to ${into ?: folder(audio)}")
        try {
            val n = cr.openOutputStream(uri)!!.use { out -> input.use { it.copyTo(out, 1 shl 20) } }
            if (expectedBytes >= 0 && n != expectedBytes) error("The upload stopped part way")
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { cr.delete(uri, null, null) }
            throw e
        }
        uri
    }

    suspend fun store(context: Context, file: File, mime: String): Uri = store(context, file.name, mime, file.inputStream())

    /** A shared file, kept: the app that shared it only lets Slackr read it for a moment, and a party needs it longer. */
    suspend fun storeShared(context: Context, source: Uri): Uri = withContext(Dispatchers.IO) {
        val cr = context.contentResolver
        var name = "Shared ${System.currentTimeMillis()}"
        cr.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0)?.let { name = it } }
        val mime = cr.getType(source)?.takeIf { it.startsWith("video/") || it.startsWith("audio/") }
            ?: if (name.substringAfterLast('.').lowercase() in setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus")) "audio/mpeg" else "video/mp4"
        store(context, name, mime, cr.openInputStream(source) ?: error("Couldn't read $name"))
    }

    /**
     * Into the Library, and into Up next when in a party (and [toParty]). For a browser ([forNodeId]): added for
     * them straight away, converted first if it wouldn't play everywhere (they can't answer the phone's question).
     */
    suspend fun keep(context: Context, uris: List<Uri>, toParty: Boolean, forNodeId: String? = null) {
        Library.addVideos(context, uris)
        if (!toParty || Parties.party.value == null) return
        if (forNodeId != null) uris.forEach { BrowserAdds.addFor(context, it, forNodeId) } else Parties.queueLater(uris)
    }
}

/**
 * Links played in a party without keeping them: the file waits in Slackr's own storage (not the Library or the
 * phone's Movies and Music) and is deleted when the party ends, or a day later if the app was closed first.
 */
object Streams {
    private fun dir(context: Context) = java.io.File(context.filesDir, "streams")

    /** Moves the downloaded files in and returns them, for Up next. */
    fun take(context: Context, files: List<java.io.File>): List<Uri> {
        val d = dir(context).apply { mkdirs() }
        return files.map { f ->
            val to = java.io.File(d, System.currentTimeMillis().toString(36) + "-" + f.name)
            if (!f.renameTo(to)) { f.copyTo(to, overwrite = true); f.delete() }
            Uri.fromFile(to)
        }
    }

    /** Deletes them: all of them, or only those older than [olderThanMs]. */
    fun clear(context: Context, olderThanMs: Long = 0) {
        val cutoff = System.currentTimeMillis() - olderThanMs
        dir(context).listFiles()?.forEach { if (olderThanMs == 0L || it.lastModified() < cutoff) it.delete() }
    }

    fun bytes(context: Context): Long = dir(context).listFiles()?.sumOf { it.length() } ?: 0
}

/** A download in progress, for Up next and the Library (the notification shows it too). */
data class Download(val id: java.util.UUID, val title: String, val percent: Float?, val audio: Boolean)

object Downloads {
    const val TAG = "download"
    const val KEY_PROGRESS = "progress"

    /** The quality to ask for. 720p is what plays well everywhere in a party (see Compat). */
    enum class Quality(val label: String, val short: String, val maxHeight: Int, val audio: Boolean, val about: String) {
        LOW("Video, 360p", "360p", 360, false, "Smallest file: quick to download, fine on small screens."),
        SD("Video, 480p", "480p", 480, false, "Small file, still clear on phones."),
        HD("Video, 720p", "720p", 720, false, "Plays well on every phone and browser in the party."),
        BEST("Video, up to 1080p", "1080p", 1080, false, "Sharper, but heavier on older phones and the Wi-Fi."),
        SOUND("Sound only", "Sound", 0, true, "For music and podcasts: an M4A, kept with your music."),
    }

    fun running(context: Context): Flow<List<Download>> {
        // (WorkManager starts with the app; screenshot tests on the JVM don't start it.)
        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return kotlinx.coroutines.flow.flowOf(emptyList())
        return wm.getWorkInfosByTagFlow(TAG).map { infos ->
            infos.filter { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }.map { w ->
                val title = w.tags.firstOrNull { it.startsWith("title:") }?.removePrefix("title:") ?: "a link"
                val p = w.progress.getFloat(KEY_PROGRESS, -1f)
                Download(w.id, title, if (p >= 0) p / 100f else null, "audio" in w.tags)
            }
        }
    }

    fun cancel(context: Context, id: java.util.UUID) { WorkManager.getInstance(context).cancelWorkById(id) }
}
