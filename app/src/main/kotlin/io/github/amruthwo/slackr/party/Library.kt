// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.LruCache
import io.github.amruthwo.slackr.core.Folders
import io.github.amruthwo.slackr.core.LibRoot
import io.github.amruthwo.slackr.core.LibVideo
import io.github.amruthwo.slackr.core.LibraryState
import io.github.amruthwo.slackr.core.Wire
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * This phone's video library, kept between parties: folders (with their subfolders) and single videos the user
 * added. Nothing is copied: it remembers where they are, and adding one to a party reads it from there.
 */
object Library {
    private val videoExtensions = setOf("mp4", "m4v", "mkv", "webm", "mov", "3gp", "ts", "avi", "mpg", "mpeg")
    /** Music and podcasts. */
    private val audioExtensions = setOf("mp3", "m4a", "m4b", "aac", "flac", "wav", "ogg", "oga", "opus", "wma")
    private lateinit var file: File
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state

    /** Demo content for the screenshot tests. */
    internal fun showForScreenshots(s: LibraryState) { _state.value = s }

    fun init(context: Context) {
        file = File(context.filesDir, "library.json")
        val loaded = runCatching { Wire.json.decodeFromString(LibraryState.serializer(), file.readText()) }.getOrDefault(LibraryState())
        // Libraries from before 0.1.6 didn't say which entries are sound: tell from the address.
        _state.value = loaded.copy(videos = loaded.videos.map { if (it.audio || !looksAudio(it.uri)) it else it.copy(audio = true) })
    }

    private fun looksAudio(uri: String) = "/audio/" in uri || Uri.decode(uri).substringAfterLast('.').lowercase() in audioExtensions

    @Synchronized private fun update(f: (LibraryState) -> LibraryState) {
        val s = f(_state.value)
        _state.value = s
        runCatching {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(Wire.json.encodeToString(LibraryState.serializer(), s))
            tmp.renameTo(file)
        }
    }

    /** Adds a folder the user picked, with its subfolders. Returns how many videos were new. */
    suspend fun addFolder(context: Context, tree: Uri, onProgress: (Int) -> Unit = {}): Int = withContext(Dispatchers.IO) {
        keepAccess(context, tree)
        val s = _state.value
        val existing = s.roots.firstOrNull { it.treeUri == tree.toString() }
        val name = existing?.name ?: Folders.freeName(rootName(context, tree),
            s.roots.map { it.name }.toSet() + s.videos.map { it.folder.substringBefore('/') })
        val found = scan(context, tree, name, onProgress)
        var added = 0
        update { st ->
            val known = st.videos.map { it.uri }.toSet()
            val new = found.filter { it.uri !in known }
            added = new.size
            st.copy(roots = if (existing == null) st.roots + LibRoot(tree.toString(), name) else st.roots, videos = st.videos + new)
        }
        MusicTags.start(context)
        added
    }

    /** Adds single videos, at the top level (or in [folder], as podcast episodes are: "Podcasts/<show>"). */
    suspend fun addVideos(context: Context, uris: List<Uri>, folder: String = "") = withContext(Dispatchers.IO) {
        val new = uris.map { u ->
            LocalMedia.keepAccess(context, u)
            val (name, size) = nameAndSize(context, u)
            val audio = context.contentResolver.getType(u)?.startsWith("audio/") == true || name.substringAfterLast('.').lowercase() in audioExtensions
            LibVideo(u.toString(), name.substringBeforeLast('.'), folder, size, audio)
        }
        update { st -> val known = st.videos.map { it.uri }.toSet(); st.copy(videos = st.videos + new.filter { it.uri !in known }) }
        MusicTags.start(context)
    }

    /** Rescans every added folder: picks up new videos and drops ones that are gone. Returns how many were new. */
    suspend fun refresh(context: Context, onProgress: (Int) -> Unit = {}): Int = withContext(Dispatchers.IO) {
        var added = 0
        for (root in _state.value.roots) {
            val found = runCatching { scan(context, Uri.parse(root.treeUri), root.name, onProgress) }.getOrNull() ?: continue
            update { st ->
                val inRoot = st.videos.filter { Folders.isInside(it.folder, root.name) }
                val keep = st.videos - inRoot.filter { v -> found.none { it.uri == v.uri } }.toSet()
                val known = keep.map { it.uri }.toSet()
                val new = found.filter { it.uri !in known }
                added += new.size
                st.copy(videos = keep + new)
            }
        }
        MusicTags.start(context)
        added
    }

    /** Forgets a top-level folder (with everything in it) or a single video. Nothing is deleted from the phone. */
    fun removeFolder(context: Context, name: String) {
        val root = _state.value.roots.firstOrNull { it.name == name }
        root?.let { r -> runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(r.treeUri), Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        update { st -> st.copy(roots = st.roots.filter { it.name != name }, videos = st.videos.filter { !Folders.isInside(it.folder, name) }) }
    }

    /** Songs' tags as read by [MusicTags]. */
    fun setTags(read: Map<String, LibVideo>) = update { st -> st.copy(videos = st.videos.map { read[it.uri]?.copy(folder = it.folder) ?: it }) }

    fun removeVideo(uri: String) = update { st -> st.copy(videos = st.videos.filter { it.uri != uri }) }

    private fun keepAccess(context: Context, tree: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private fun rootName(context: Context, tree: Uri): String {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }?.replace('/', '-') ?: "Folder"
    }

    private fun nameAndSize(context: Context, uri: Uri): Pair<String, Long> =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) (it.getString(0) ?: "Video") to (if (it.isNull(1)) 0L else it.getLong(1)) else null
            }
        }.getOrNull() ?: ((uri.lastPathSegment ?: "Video") to 0L)

    /** Every video under a picked folder, keeping subfolders as library folders ("<root>/<sub>/…"). Names only: fast. */
    private fun scan(context: Context, tree: Uri, rootPath: String, onProgress: (Int) -> Unit): List<LibVideo> {
        val out = mutableListOf<LibVideo>()
        fun walk(docId: String, path: String) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
            )
            data class Entry(val id: String, val name: String, val mime: String, val size: Long)
            val entries = context.contentResolver.query(children, cols, null, null, null)?.use { c ->
                buildList<Entry> { while (c.moveToNext()) add(Entry(c.getString(0), c.getString(1) ?: "", c.getString(2) ?: "", if (c.isNull(3)) 0L else c.getLong(3))) }
            } ?: return
            for (e in entries) {
                if (e.name.startsWith(".")) continue
                if (e.mime == DocumentsContract.Document.MIME_TYPE_DIR) walk(e.id, "$path/${e.name.replace('/', '-')}")
                else if (e.mime.startsWith("video/") || e.mime.startsWith("audio/") ||
                    e.name.substringAfterLast('.', "").lowercase().let { it in videoExtensions || it in audioExtensions }) {
                    out += LibVideo(DocumentsContract.buildDocumentUriUsingTree(tree, e.id).toString(), e.name.substringBeforeLast('.'), path, e.size,
                        audio = e.name.substringAfterLast('.', "").lowercase() in audioExtensions)
                    onProgress(out.size)
                }
            }
        }
        walk(DocumentsContract.getTreeDocumentId(tree), rootPath)
        return out
    }

    private val thumbs = LruCache<String, Bitmap>(60)

    /** A small frame from a little way in (past black intros). Slow: call off the main thread. */
    fun thumbnail(context: Context, uri: String): Bitmap? {
        thumbs.get(uri)?.let { return it }
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, Uri.parse(uri))
            val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val at = minOf(dur / 10, 60_000L) * 1000
            // Music: its cover art, if it has one.
            val frame = if (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes")
                mmr.embeddedPicture?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
                    ?.let { Bitmap.createScaledBitmap(it, 180, (180f * it.height / it.width).toInt().coerceAtLeast(1), true) } ?: return null
                else mmr.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 180) ?: return null
            thumbs.put(uri, frame)
            frame
        } catch (e: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }
}
