// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.share

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.amruthwo.slackr.R
import io.github.amruthwo.slackr.core.Episode
import io.github.amruthwo.slackr.core.PodcastFeeds
import io.github.amruthwo.slackr.core.PodcastShow
import io.github.amruthwo.slackr.core.Wire
import io.github.amruthwo.slackr.party.Library
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Podcasts: shows found with Apple's search and subscribed to, their episodes read from each show's own feed, and
 * episodes downloaded (to Podcasts/Slackr/<show>) into the Library and Up next. All of it needs online features on
 * (and Wi-Fi, unless mobile data is allowed).
 */
object Podcasts {
    @Serializable
    private data class Saved(val shows: List<PodcastShow> = emptyList(), val downloaded: Map<String, String> = emptyMap())

    private val _shows = MutableStateFlow<List<PodcastShow>>(emptyList())
    val shows: StateFlow<List<PodcastShow>> = _shows
    /** Episode guid -> its file on this phone. */
    private val _downloaded = MutableStateFlow<Map<String, String>>(emptyMap())
    val downloaded: StateFlow<Map<String, String>> = _downloaded
    private val episodes = HashMap<String, List<Episode>>()
    /** The last search's shows (in memory), so one can be opened before subscribing. */
    var lastFound: List<PodcastShow> by androidx.compose.runtime.mutableStateOf(emptyList())
    private var file: File? = null
    private var dir: File? = null

    fun init(context: Context) {
        file = File(context.filesDir, "podcasts.json")
        dir = File(context.filesDir, "podcast-feeds").apply { mkdirs() }
        runCatching { Wire.json.decodeFromString(Saved.serializer(), file!!.readText()) }.getOrNull()?.let {
            _shows.value = it.shows; _downloaded.value = it.downloaded
        }
    }

    internal fun showForScreenshots(shows: List<PodcastShow>, eps: Map<String, List<Episode>>) { _shows.value = shows; episodes.putAll(eps) }

    @Synchronized private fun save() {
        val f = file ?: return
        runCatching { File(f.path + ".tmp").apply { writeText(Wire.json.encodeToString(Saved.serializer(), Saved(_shows.value, _downloaded.value))) }.renameTo(f) }
    }

    fun subscribed(feedUrl: String) = _shows.value.any { it.feedUrl == feedUrl }

    fun subscribe(show: PodcastShow) { if (!subscribed(show.feedUrl)) { _shows.value = listOf(show) + _shows.value; save() } }

    fun unsubscribe(feedUrl: String) { _shows.value = _shows.value.filter { it.feedUrl != feedUrl }; episodes.remove(feedUrl); save() }

    /** Apple's podcast directory. Throws with a reason in words when it can't. */
    suspend fun search(context: Context, term: String): List<PodcastShow> = withContext(Dispatchers.IO) {
        Net.blocked(context)?.let { error(it) }
        PodcastFeeds.parseSearch(get(PodcastFeeds.searchUrl(term), 2_000_000))
    }

    /** The episodes we have for a show, from the last time its feed was read (or none). */
    fun cached(feedUrl: String): List<Episode> = episodes[feedUrl] ?: runCatching {
        Wire.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Episode.serializer()), cacheFile(feedUrl).readText())
    }.getOrDefault(emptyList()).also { if (it.isNotEmpty()) episodes[feedUrl] = it }

    /** Reads the show's feed again: its newest episodes (and its title and art, which can change). */
    suspend fun refresh(context: Context, show: PodcastShow): List<Episode> = withContext(Dispatchers.IO) {
        Net.blocked(context)?.let { error(it) }
        val (fresh, eps) = PodcastFeeds.parseFeed(get(show.feedUrl, 20_000_000), show.feedUrl)
        val kept = eps.take(200)
        episodes[show.feedUrl] = kept
        runCatching { cacheFile(show.feedUrl).writeText(Wire.json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Episode.serializer()), kept)) }
        if (subscribed(show.feedUrl)) {
            _shows.value = _shows.value.map { if (it.feedUrl == show.feedUrl) fresh.copy(artwork = fresh.artwork.ifEmpty { it.artwork }) else it }
            save()
        }
        kept
    }

    private fun cacheFile(feedUrl: String) = File(dir, Integer.toHexString(feedUrl.hashCode()) + ".json")

    /** Downloads an episode in the background; into Up next too when [toParty] and in a party. */
    fun download(context: Context, show: PodcastShow, e: Episode, toParty: Boolean) {
        val req = OneTimeWorkRequestBuilder<EpisodeWorker>()
            .setInputData(workDataOf("url" to e.audioUrl, "guid" to e.guid, "name" to PodcastFeeds.fileName(show, e), "show" to show.title,
                "mime" to e.mime, "toParty" to toParty, "title" to e.title))
            .setConstraints(Net.constraints())
            .addTag(Downloads.TAG).addTag("audio").addTag("title:" + e.title.take(120))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("ep:" + e.guid, ExistingWorkPolicy.KEEP, req)
    }

    internal fun markDownloaded(guid: String, uri: String) { _downloaded.value = _downloaded.value + (guid to uri); save() }

    /** A small GET, size-limited, following redirects (feeds move). */
    internal fun get(url: String, limit: Int): String {
        var u = URL(url)
        repeat(6) {
            val c = (u.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 20_000; instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Slackr podcast player")
            }
            try {
                if (c.responseCode in 300..399) { u = URL(u, c.getHeaderField("Location") ?: error("Bad redirect")); return@repeat }
                if (c.responseCode !in 200..299) error("The podcast site said ${c.responseCode}")
                val bytes = c.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(64 * 1024)
                    while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > limit) error("That feed is too big") }
                    out.toByteArray()
                }
                return String(bytes, Charsets.UTF_8)
            } finally { c.disconnect() }
        }
        error("Too many redirects")
    }
}

/** Downloads one episode with a progress notification, then keeps it in Podcasts/Slackr/<show>. */
class EpisodeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val url = inputData.getString("url") ?: return Result.failure()
        val guid = inputData.getString("guid") ?: url
        val name = inputData.getString("name") ?: "Episode.mp3"
        val show = (inputData.getString("show") ?: "Podcast").replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60)
        val title = inputData.getString("title") ?: name
        val mime = inputData.getString("mime")?.takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Podcasts", NotificationManager.IMPORTANCE_LOW))
        fun info(p: Int) = ForegroundInfo(guid.hashCode(), NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("Downloading an episode").setContentText(title)
            .setProgress(100, p, p < 0).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(0, "Cancel", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)).build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        runCatching { setForeground(info(-1)) }
        val tmp = File(applicationContext.cacheDir, "episodes/$id").apply { parentFile?.mkdirs() }
        return try {
            withContext(Dispatchers.IO) {
                var u = URL(url)
                var c: HttpURLConnection
                var hops = 0
                while (true) {
                    c = (u.openConnection() as HttpURLConnection).apply { connectTimeout = 20_000; readTimeout = 30_000; instanceFollowRedirects = false
                        setRequestProperty("User-Agent", "Slackr podcast player") }
                    if (c.responseCode in 300..399 && hops++ < 8) { u = URL(u, c.getHeaderField("Location")); c.disconnect(); continue }
                    break
                }
                if (c.responseCode !in 200..299) error("The podcast site said ${c.responseCode}")
                val total = c.contentLengthLong
                var got = 0L
                var last = 0L
                c.inputStream.use { input -> tmp.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); got += n
                        val now = System.currentTimeMillis()
                        if (total > 0 && now - last > 700) {
                            last = now
                            val p = (got * 100 / total).toInt()
                            setProgressAsync(workDataOf(Downloads.KEY_PROGRESS to p.toFloat()))
                            runCatching { nm.notify(guid.hashCode(), info(p).notification) }
                        }
                    }
                } }
                c.disconnect()
            }
            val uri = Saved.store(applicationContext, name, mime, tmp.inputStream(), into = "Podcasts/Slackr/$show")
            Podcasts.markDownloaded(guid, uri.toString())
            Library.addVideos(applicationContext, listOf(uri), folder = "Podcasts/$show")
            if (inputData.getBoolean("toParty", false) && io.github.amruthwo.slackr.party.Parties.party.value != null)
                io.github.amruthwo.slackr.party.Parties.queueLater(listOf(uri))
            Result.success()
        } catch (e: Exception) {
            if (isStopped) Result.failure() else Result.failure(workDataOf("error" to (e.message ?: "Couldn't download it")))
        } finally { tmp.delete() }
    }

    private companion object { const val CHANNEL = "podcasts" }
}
