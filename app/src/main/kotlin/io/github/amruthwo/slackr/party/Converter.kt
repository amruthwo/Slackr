// SPDX-License-Identifier: GPL-3.0-or-later
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package io.github.amruthwo.slackr.party

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import io.github.amruthwo.slackr.core.Compat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

/**
 * "Convert for everyone" (from RTH's Trip Prep): re-encodes a video with the phone's hardware
 * encoder to MP4, H.264 + AAC, 720p or smaller (480p when asked), about 2.5 Mbps. The original is never
 * touched; the copy lives in the app's storage and is added to the playlist when it's done. One at a time.
 */
object Converter {
    enum class Status { WAITING, CONVERTING, ADDING, FAILED }

    data class Job(val id: String, val title: String, val source: Uri, val small: Boolean, val audio: Boolean = false,
                   val status: Status = Status.WAITING, val progress: Int = 0, val error: String? = null)

    private val _jobs = MutableStateFlow<List<Job>>(emptyList())
    val jobs: StateFlow<List<Job>> = _jobs
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var runner: kotlinx.coroutines.Job? = null
    @Volatile private var current: Transformer? = null

    /** Queues a conversion; returns its id. */
    fun enqueue(context: Context, title: String, source: Uri, small: Boolean, audio: Boolean = false, onDone: (File) -> Unit): String {
        val app = context.applicationContext
        val job = Job("${System.nanoTime()}", title, source, small, audio)
        _jobs.update { it + job }
        pending[job.id] = onDone
        if (runner?.isActive != true) runner = scope.launch { runQueue(app) }
        return job.id
    }

    private val pending = mutableMapOf<String, (File) -> Unit>()

    fun cancel(id: String) {
        val j = _jobs.value.firstOrNull { it.id == id } ?: return
        if (j.status == Status.CONVERTING) current?.cancel()
        remove(id)
    }

    fun dismiss(id: String) = remove(id)

    private fun remove(id: String) { _jobs.update { l -> l.filterNot { it.id == id } }; pending.remove(id) }
    private fun set(id: String, f: (Job) -> Job) = _jobs.update { l -> l.map { if (it.id == id) f(it) else it } }

    private suspend fun runQueue(context: Context) {
        while (true) {
            val job = _jobs.value.firstOrNull { it.status == Status.WAITING } ?: return
            set(job.id) { it.copy(status = Status.CONVERTING, progress = 0) }
            val dir = File(context.filesDir, "converted").apply { mkdirs() }
            val out = File(dir, "${job.title.take(40).replace(Regex("[^A-Za-z0-9 _-]"), "_")}-${job.id}.${if (job.audio) "m4a" else "mp4"}")
            val error = convert(context, job, out)
            if (_jobs.value.none { it.id == job.id }) { out.delete(); continue } // cancelled
            if (error != null) {
                out.delete()
                set(job.id) { it.copy(status = Status.FAILED, error = error) }
                continue
            }
            set(job.id) { it.copy(status = Status.ADDING, progress = 100) }
            pending.remove(job.id)?.invoke(out)
            remove(job.id)
        }
    }

    /** Returns an error message, or null when done. Transformer needs a looper: runs on the main thread. */
    private suspend fun convert(context: Context, job: Job, out: File): String? {
        val height = if (job.small) Compat.SMALL_HEIGHT else Compat.TARGET_HEIGHT
        val bitrate = if (job.small) Compat.SMALL_VIDEO_BITRATE else Compat.TARGET_VIDEO_BITRATE
        val encoders = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
            .build()
        // Presentation only ever shrinks here: the short side becomes [height] if it was bigger.
        // Music and podcasts: just the sound, as AAC in an M4A (cover art, if any, isn't kept).
        val edited = if (job.audio) EditedMediaItem.Builder(MediaItem.fromUri(job.source)).setRemoveVideo(true).build()
        else EditedMediaItem.Builder(MediaItem.fromUri(job.source))
            .setEffects(Effects(emptyList(), listOf(Presentation.createForShortSide(height))))
            .build()
        return suspendCancellableCoroutine { cont ->
            val t = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(encoders)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(null)
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        Log.w("Converter", "convert ${job.title} failed", exportException)
                        if (cont.isActive) cont.resume(exportException.message ?: "Couldn't convert this one")
                    }
                })
                .build()
            current = t
            t.start(edited, out.absolutePath)
            val holder = ProgressHolder()
            val poll = scope.launch {
                while (true) {
                    delay(500)
                    if (_jobs.value.none { it.id == job.id }) { t.cancel(); if (cont.isActive) cont.resume("Cancelled"); break }
                    if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) set(job.id) { it.copy(progress = holder.progress) }
                }
            }
            cont.invokeOnCancellation { poll.cancel(); t.cancel() }
            cont.invokeOnCancellation { }
        }.also { current = null }
    }
}
