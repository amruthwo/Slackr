// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.share

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import io.github.amruthwo.slackr.MainActivity
import io.github.amruthwo.slackr.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

// Ported from AMBR's full-flavor Downloader.kt (same author, GPL-3.0-or-later).

/** yt-dlp (Python) and FFmpeg, unpacked once per process. */
object YtDlp {
    /** This build downloads links (the lite build doesn't). */
    const val available = true

    @Volatile private var ready = false

    suspend fun ensure(context: Context) = withContext(Dispatchers.IO) {
        if (ready) return@withContext
        synchronized(this@YtDlp) {
            if (!ready) {
                YoutubeDL.getInstance().init(context.applicationContext)
                FFmpeg.getInstance().init(context.applicationContext)
                ready = true
            }
        }
    }

    /** What the share sheet shows before downloading. */
    data class Preview(val title: String?, val uploader: String?, val durationSec: Int, val thumbnail: String?)

    suspend fun info(context: Context, url: String, maxHeight: Int): Preview = withContext(Dispatchers.IO) {
        val prepared = LinkResolver.prepare(context, url, maxHeight)
        // Reddit pages already said everything; no need to ask yt-dlp.
        if (prepared.title != null) return@withContext Preview(prepared.title, prepared.uploader, 0, prepared.thumbnail)
        ensure(context)
        val req = YoutubeDLRequest(prepared.url).apply {
            addOption("--no-playlist")
            addOption("--socket-timeout", "15")
            withCookies(context)
            withBrowserIdentity(context, prepared.url)
        }
        val i = YoutubeDL.getInstance().getInfo(req)
        Preview(i.title, i.uploader, i.duration, i.thumbnail)
    }

    /** Why yt-dlp couldn't start, for Settings; null when it's fine. */
    @Volatile var lastError: String? = null

    suspend fun version(context: Context): String? = withContext(Dispatchers.IO) {
        runCatching { ensure(context); YoutubeDL.getInstance().versionName(context) ?: YoutubeDL.getInstance().version(context) }
            .onSuccess { lastError = null }
            .onFailure { Log.w("YtDlp", "couldn't start", it); lastError = (it.cause ?: it).message?.lines()?.firstOrNull()?.take(160) ?: it.toString() }
            .getOrNull()
    }

    /** True when a newer yt-dlp was installed. Sites change often, and yt-dlp keeps up. */
    suspend fun update(context: Context): Boolean = withContext(Dispatchers.IO) {
        ensure(context)
        YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel._STABLE) == YoutubeDL.UpdateStatus.DONE
    }
}

/** Your in-app sign-ins (if any), for yt-dlp. */
private fun YoutubeDLRequest.withCookies(context: Context) {
    if (SiteCookies.hasAny(context)) addOption("--cookies", SiteCookies.file(context).absolutePath)
}

/** For sites with sign-ins, look like the same browser that holds the cookies. */
private fun YoutubeDLRequest.withBrowserIdentity(context: Context, url: String) {
    if (Site.forUrl(url) != null) addOption("--user-agent", LinkResolver.browserUserAgent(context))
}

/**
 * A download in the background with a progress notification; it carries on when the share sheet closes. The file
 * lands in Slackr's own storage first, then moves to Movies/Slackr (or Music/Slackr) and goes in the Library, and in
 * Up next when you're in a party.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val notifId = id.hashCode()

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val label = inputData.getString(KEY_TITLE) ?: url
        val quality = runCatching { Downloads.Quality.valueOf(inputData.getString(KEY_QUALITY)!!) }.getOrDefault(Downloads.Quality.HD)
        val toParty = inputData.getBoolean(KEY_TO_PARTY, true)
        val forNodeId = inputData.getString(KEY_FOR)
        val keep = inputData.getBoolean(KEY_KEEP, true)
        ensureChannel(applicationContext)
        setForeground(foregroundInfo(label, 0, indeterminate = true, forBrowser = forNodeId != null))
        val dir = File(applicationContext.cacheDir, "downloads/$id").apply { mkdirs() }
        return try {
            YtDlp.ensure(applicationContext)
            val processId = id.toString()
            // The coroutine's own context: plain coroutineContext here is the worker's (deprecated) dispatcher, which has
            // no Job, so cancelling a download used to leave yt-dlp running.
            currentCoroutineContext()[Job]?.invokeOnCompletion { cause -> if (cause != null) YoutubeDL.getInstance().destroyProcessById(processId) }
            val prepared = LinkResolver.prepare(applicationContext, url, quality.maxHeight)
            // Direct streams (Reddit) have no useful name of their own: name the file after the post.
            val outName = prepared.title?.let { it.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(90).replace("%", "%%") + ".%(ext)s" }
                ?: "%(title).90B.%(ext)s"
            val req = YoutubeDLRequest(prepared.url).apply {
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("--windows-filenames")
                addOption("--embed-metadata") // title and artist, for music and podcasts
                if (quality.audio) {
                    // Sound only: M4A (AAC), which plays on every phone, iPhone and browser.
                    addOption("-f", "bestaudio[ext=m4a]/bestaudio")
                    addOption("-x"); addOption("--audio-format", "m4a")
                } else {
                    // H.264/AAC in MP4 plays everywhere; no bigger than the party needs.
                    addOption("--merge-output-format", "mp4")
                    addOption("-S", "res:${quality.maxHeight},vcodec:h264,acodec:aac")
                }
                addOption("-o", File(dir, outName).absolutePath)
                addOption("--newline")
                withCookies(applicationContext)
                withBrowserIdentity(applicationContext, prepared.url)
            }
            var last = 0L
            withContext(Dispatchers.IO) {
                YoutubeDL.getInstance().execute(req, processId) { progress, _, _ ->
                    val now = System.currentTimeMillis()
                    if (now - last > 700 && progress >= 0f) {
                        last = now
                        notify(foregroundInfo(label, progress.toInt(), indeterminate = false, forBrowser = forNodeId != null).notification)
                        setProgressAsync(workDataOf(Downloads.KEY_PROGRESS to progress))
                    }
                }
            }
            val files = dir.listFiles()?.filter { it.isFile && it.length() > 0 && it.extension.lowercase() !in setOf("part", "ytdl", "json", "jpg", "webp", "png") }.orEmpty()
            if (files.isEmpty()) error("The download didn't produce a file")
            if (!keep) {
                // Just for this party: not in the Library, deleted when the party ends.
                if (io.github.amruthwo.slackr.party.Parties.party.value == null) error("The party ended before it was ready")
                val uris = Streams.take(applicationContext, files)
                if (forNodeId != null) uris.forEach { BrowserAdds.addFor(applicationContext, it, forNodeId) }
                else io.github.amruthwo.slackr.party.Parties.queueLater(uris)
                finished(true, "Ready to play", files.first().nameWithoutExtension +
                    " · added to Up next, not kept after the party")
                return Result.success()
            }
            val saved = files.map { Saved.store(applicationContext, it, mimeOf(it)) }
            Saved.keep(applicationContext, saved, toParty, forNodeId)
            finished(true, "Saved to ${Saved.folder(quality.audio)}", files.first().nameWithoutExtension +
                if (toParty && io.github.amruthwo.slackr.party.Parties.party.value != null) " · added to Up next" else "")
            Result.success()
        } catch (e: YoutubeDL.CanceledException) {
            Result.failure()
        } catch (e: Exception) {
            if (isStopped) return Result.failure()
            Log.w("Download", "failed: $url", e)
            val reason = e.message?.lines()?.lastOrNull { it.contains("ERROR", true) }?.substringAfter("ERROR:")?.trim()?.take(160)
                ?: e.message?.take(160) ?: "Something went wrong."
            val site = Site.forUrl(url)
            when {
                e.message.orEmpty().contains("unable to access the Reddit API", ignoreCase = true) ->
                    finished(false, "Reddit blocked this download", "Reddit refused this network. Try again on another one.")
                site != null && SiteCookies.isAuthError(e.message.orEmpty()) ->
                    finished(false, "${site.label} wants you to sign in", "Tap to sign in to ${site.label} in Slackr, then share the link again.", signIn = site)
                else -> finished(false, "Couldn't download $label", "$reason If sites have changed, updating yt-dlp in Settings may help.")
            }
            Result.failure(workDataOf(KEY_ERROR to reason))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun mimeOf(f: File) = when (f.extension.lowercase()) {
        "m4a", "aac" -> "audio/mp4"; "mp3" -> "audio/mpeg"; "opus", "ogg" -> "audio/ogg"; "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"; else -> "video/mp4"
    }

    private fun foregroundInfo(title: String, percent: Int, indeterminate: Boolean, forBrowser: Boolean = false): ForegroundInfo {
        val cancel = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (forBrowser) "Downloading for someone in the party" else "Downloading to Slackr")
            .setContentText(title)
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Cancel", cancel)
            .build()
        return ForegroundInfo(notifId, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    @android.annotation.SuppressLint("MissingPermission") // canNotify checks it
    private fun notify(n: android.app.Notification) {
        if (canNotify(applicationContext)) runCatching { NotificationManagerCompat.from(applicationContext).notify(notifId, n) }
    }

    @android.annotation.SuppressLint("MissingPermission") // canNotify checks it
    private fun finished(ok: Boolean, title: String, text: String, signIn: Site? = null) {
        if (!canNotify(applicationContext)) return
        val target = if (signIn != null) SiteLoginActivity.intent(applicationContext, signIn) else Intent(applicationContext, MainActivity::class.java)
        val open = PendingIntent.getActivity(applicationContext, notifId, target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        // A new id: the progress notification goes away with the worker.
        runCatching { NotificationManagerCompat.from(applicationContext).notify(notifId + 1, n) }
        if (!ok) Log.i("Download", "$title: $text")
    }

    companion object {
        const val CHANNEL = "downloads"
        const val KEY_URL = "url"
        const val KEY_TITLE = "title"
        const val KEY_QUALITY = "quality"
        const val KEY_TO_PARTY = "toParty"
        const val KEY_ERROR = DownloadErrors.KEY
        const val KEY_FOR = "for"
        const val KEY_KEEP = "keep"

        /** Returns the download's id. [forNodeId]: a browser in the party asked this phone for it. */
        /** [keep] false: only for this party (see [Streams]). */
        fun enqueue(context: Context, url: String, title: String?, quality: Downloads.Quality, toParty: Boolean, forNodeId: String? = null,
                    keep: Boolean = true): java.util.UUID {
            val req = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(KEY_URL to url, KEY_TITLE to (title ?: url), KEY_QUALITY to quality.name, KEY_TO_PARTY to toParty, KEY_FOR to forNodeId,
                    KEY_KEEP to keep))
                .addTag(Downloads.TAG)
                .setConstraints(Net.constraints()) // waits for Wi-Fi unless mobile data is allowed
                .addTag("title:" + (title ?: url).take(120))
                .apply { if (quality.audio) addTag("audio") }
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("dl:$url:${quality.name}:${forNodeId.orEmpty()}:$keep", ExistingWorkPolicy.KEEP, req)
            return req.id
        }

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        }

        fun canNotify(context: Context) = android.os.Build.VERSION.SDK_INT < 33 ||
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
}
