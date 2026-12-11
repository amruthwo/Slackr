// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import io.github.amruthwo.slackr.core.Compat
import io.github.amruthwo.slackr.core.Contributor
import io.github.amruthwo.slackr.core.Item
import io.github.amruthwo.slackr.core.Wire
import io.github.amruthwo.slackr.core.net.CachePolicy
import io.github.amruthwo.slackr.core.net.Source
import io.github.amruthwo.slackr.core.toHex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Videos this phone contributed, by content hash: where the file is, so this phone can serve it. Remembered
 * across restarts (the picked files keep their read permission).
 */
object LocalMedia {
    @Serializable
    data class LocalFile(val hash: String, val uri: String, val mime: String, val size: Long, val durationMs: Long)

    /** A probed video, ready to add. */
    data class Probed(val item: Item, val issues: Set<Compat.Issue>, val uri: Uri)

    private val files = ConcurrentHashMap<String, LocalFile>()
    private val thumbs = LruCache<String, ByteArray>(64)
    private lateinit var app: Context
    private val store get() = File(app.filesDir, "local-media.json")

    fun init(context: Context) {
        app = context.applicationContext
        runCatching {
            Wire.json.decodeFromString(ListSerializer(LocalFile.serializer()), store.readText()).forEach { files[it.hash] = it }
        }
    }

    private val saving = java.util.concurrent.atomic.AtomicBoolean(false)
    private val saver = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { Thread(it, "media-save").apply { isDaemon = true } }

    /** Writes the list soon, once for a whole burst of adds (rewriting it per file made adding a thousand slow). */
    private fun save() {
        if (!saving.compareAndSet(false, true)) return
        saver.schedule({
            saving.set(false)
            runCatching { store.writeText(Wire.json.encodeToString(ListSerializer(LocalFile.serializer()), files.values.toList())) }
        }, 500, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    fun has(hash: String) = files.containsKey(hash)
    /** The file on this phone with that content, if there is one. */
    fun uriOf(hash: String): String? = files[hash]?.uri

    fun source(hash: String): Source? {
        val f = files[hash] ?: return null
        val bytesPerSec = if (f.durationMs > 0) f.size * 1000 / f.durationMs else 0
        return Source(f.size, f.mime, CachePolicy.REVALIDATE, bytesPerSec) { off -> open(Uri.parse(f.uri), off) }
    }

    private fun open(uri: Uri, offset: Long): InputStream {
        if (uri.scheme == "file") return FileInputStream(File(uri.path!!)).also { it.channel.position(offset) }
        val pfd = app.contentResolver.openFileDescriptor(uri, "r") ?: error("can't open $uri")
        return object : FileInputStream(pfd.fileDescriptor) {
            override fun close() { super.close(); pfd.close() }
        }.also { it.channel.position(offset) }
    }

    /** A JPEG frame from 10% in, 320 px wide. */
    fun thumbnail(hash: String): Source? {
        thumbs.get(hash)?.let { return Source.bytes(it, "image/jpeg", CachePolicy.LONG) }
        val f = files[hash] ?: return null
        val mmr = MediaMetadataRetriever()
        return try {
            val uri = Uri.parse(f.uri)
            if (uri.scheme == "file") mmr.setDataSource(uri.path) else mmr.setDataSource(app, uri)
            // Music: the cover art in the file's tags, bigger, as it fills the stage. Videos: a frame from 10% in.
            val audio = f.mime.startsWith("audio/")
            val frame = if (audio) mmr.embeddedPicture?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } ?: return null
                else mmr.getFrameAtTime(f.durationMs * 100, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val w = if (audio) minOf(512, frame.width) else 320
            val scaled = Bitmap.createScaledBitmap(frame, w, (w.toFloat() * frame.height / frame.width).toInt().coerceAtLeast(1), true)
            val bytes = ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
            thumbs.put(hash, bytes)
            Source.bytes(bytes, "image/jpeg", CachePolicy.LONG)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    /** Keeps read access to picked files across restarts (when the picker allows it). */
    fun keepAccess(context: Context, uri: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /**
     * Reads a video's details and hashes it. Slow for big files (it reads the whole file), so off the
     * main thread. The returned item has a placeholder contributor; the host fills in who sent it.
     */
    suspend fun probe(context: Context, uri: Uri): Probed = withContext(Dispatchers.IO) {
        val cr = context.contentResolver
        var title = "Video"
        var size = 0L
        if (uri.scheme == "file") {
            val f = File(uri.path!!)
            title = f.nameWithoutExtension; size = f.length()
        } else {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { title = it.substringBeforeLast('.') }
                    size = c.getLong(1)
                }
            }
        }
        var duration = 0L; var width = 0; var height = 0; var mime = cr.getType(uri) ?: ""
        var artist = ""; var album = ""
        val mmr = MediaMetadataRetriever()
        try {
            if (uri.scheme == "file") mmr.setDataSource(uri.path) else mmr.setDataSource(context, uri)
            duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            width = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = width; width = height; height = t }
            if (!mime.startsWith("video/") && !mime.startsWith("audio/")) mime = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: mime
            // Music and podcasts carry their own names: "Song" by "Artist" reads better than "01-track_final".
            if (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes") {
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() }?.let { title = it }
                artist = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) ?: "").trim()
                album = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: "").trim()
            }
        } catch (e: Exception) {
            // Not something Android can read; the compatibility check will say so.
        } finally {
            runCatching { mmr.release() }
        }
        var video = ""; var audio = ""
        val ex = MediaExtractor()
        try {
            if (uri.scheme == "file") ex.setDataSource(uri.path!!) else ex.setDataSource(context, uri, null)
            for (i in 0 until ex.trackCount) {
                val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (m.startsWith("video/") && video.isEmpty()) video = m
                if (m.startsWith("audio/") && audio.isEmpty()) audio = m
            }
        } catch (e: Exception) {
            // as above
        } finally {
            ex.release()
        }
        if (size <= 0) size = runCatching { cr.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L }.getOrDefault(0L)
        val hash = open(uri, 0).use { inp ->
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(1 shl 20)
            while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            md.digest().toHex()
        }
        if (mime.isEmpty() || mime == "application/octet-stream") mime = if (video.isEmpty() && audio.isNotEmpty()) "audio/mp4" else "video/mp4"
        // An M4A or MP4 with only sound is music, whatever the file says it is.
        if (mime.startsWith("video/") && video.isEmpty() && audio.isNotEmpty()) mime = "audio/" + mime.substringAfter('/')
        val item = Item(
            itemId = UUID.randomUUID().toString(), contentHash = hash, title = title, durationMs = duration,
            sizeBytes = size, width = width, height = height, videoCodec = video, audioCodec = audio,
            container = mime, contributor = Contributor("", ""), artist = artist.take(200), album = album.take(200),
        )
        Probed(item, Compat.issues(item), uri)
    }

    /** From now on this phone serves the file. */
    /** A file whose hash is already known (a cached copy moved into a folder): no need to read it all again. */
    fun registerKnown(hash: String, uri: Uri, mime: String, size: Long, durationMs: Long) {
        files[hash] = LocalFile(hash, uri.toString(), mime, size, durationMs)
        save()
    }

    fun register(p: Probed) {
        files[p.item.contentHash] = LocalFile(p.item.contentHash, p.uri.toString(), p.item.container, p.item.sizeBytes, p.item.durationMs)
        save()
    }
}
