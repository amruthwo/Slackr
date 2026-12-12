// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.share

import android.content.Context
import android.net.Uri
import android.os.StatFs
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.amruthwo.slackr.party.Converter
import io.github.amruthwo.slackr.party.Library
import io.github.amruthwo.slackr.party.LocalMedia
import io.github.amruthwo.slackr.party.Parties
import io.github.amruthwo.slackr.core.party.WebAdds
import io.github.amruthwo.slackr.core.party.WebJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * What this phone does for the browsers that joined through it (see [WebAdds]): keeps the files they upload and
 * asks the party to download the links they send: a card in chat that any phone able to download takes on (see
 * [io.github.amruthwo.slackr.core.LinkAsk] and [AskTaker]).
 */
class BrowserAdds(private val app: Context) : WebAdds {
    private class Entry(
        val id: String, val by: String, @Volatile var title: String, @Volatile var kind: String,
        @Volatile var state: String = "running", @Volatile var error: String? = null,
        @Volatile var workId: UUID? = null, @Volatile var convertId: String? = null,
        @Volatile var finishedAt: Long = 0,
        /** The chat card, for a link asked of the party. */
        @Volatile var askId: String? = null,
        val startedAt: Long = System.nanoTime(),
    )

    // Any phone in the party might download it, not just this one.
    override val links get() = true

    override fun upload(by: String, name: String, mime: String, length: Long, input: InputStream): WebJob {
        check(Parties.party.value != null) { "This phone isn't in the party any more" }
        check(Parties.party.value?.roster?.value?.any { it.profile.nodeId == by } == true) { "Join the party first" }
        val free = runCatching { StatFs(android.os.Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(Long.MAX_VALUE)
        check(length + RESERVE < free) { "There isn't room for that on this phone" }
        val uri = runBlocking { Saved.store(app, name, mime, input, expectedBytes = length) }
        runBlocking { Library.addVideos(app, listOf(uri)) }
        return addFor(app, uri, by, name.substringBeforeLast('.')).let { view(it) }
    }

    /** Asks the party (a card in chat) to download [url] for browser [by]; it shows what it is first, if this phone can tell. */
    override fun link(by: String, url: String, quality: String): WebJob {
        val party = Parties.party.value ?: error("This phone isn't in the party any more")
        check(party.roster.value.any { it.profile.nodeId == by }) { "Join the party first" }
        val q = runCatching { Downloads.Quality.valueOf(quality) }.getOrDefault(Downloads.Quality.HD)
        val e = Entry("ask-" + UUID.randomUUID(), by, url, "ask")
        put(e)
        scope.launch {
            val p = if (YtDlp.available && Net.blocked(app) == null) kotlinx.coroutines.withTimeoutOrNull(12_000) {
                runCatching { YtDlp.info(app, url, q.maxHeight.takeIf { it > 0 } ?: 720) }.getOrNull()
            } else null
            p?.title?.let { e.title = it }
            val id = io.github.amruthwo.slackr.core.party.newMsgId()
            e.askId = id
            Parties.party.value?.postAsk(id, io.github.amruthwo.slackr.core.LinkAsk(url, q.name, forNodeId = by,
                title = p?.title.orEmpty(), durationMs = (p?.durationSec ?: 0) * 1000L, thumb = p?.thumbnail.orEmpty()))
        }
        return view(e)
    }

    override fun jobs(by: String): List<WebJob> {
        val now = System.currentTimeMillis()
        entries.values.removeIf { it.finishedAt > 0 && now - it.finishedAt > KEEP_MS }
        return entries.values.filter { it.by == by }.sortedBy { it.startedAt }.map(::view).filter { entries.containsKey(it.id) }
    }

    override fun cancel(by: String, id: String) {
        val e = entries[id]?.takeIf { it.by == by } ?: return
        e.workId?.let { WorkManager.getInstance(app).cancelWorkById(it) }
        e.convertId?.let { Converter.cancel(it) }
        e.askId?.let { Parties.party.value?.answerAsk(io.github.amruthwo.slackr.core.AskAnswer(it, "cancel")) }
        finish(e, "failed", "Cancelled")
    }

    /** Brings an entry up to date with its download or conversion, then describes it. */
    private fun view(e: Entry): WebJob {
        var percent = -1f
        e.workId?.let { wid ->
            val w = runCatching { WorkManager.getInstance(app).getWorkInfoById(wid).get() }.getOrNull()
            if (w != null && e.state == "running") {
                w.tags.firstOrNull { it.startsWith("title:") }?.removePrefix("title:")?.let { if (it != e.title && !it.startsWith("http")) e.title = it }
                when (w.state) {
                    // Its "added" entry (from addFor) takes over from here.
                    WorkInfo.State.SUCCEEDED -> { finish(e, "done"); entries.remove(e.id) }
                    WorkInfo.State.FAILED -> finish(e, "failed", w.outputData.getString(DownloadErrors.KEY) ?: "Couldn't download that")
                    WorkInfo.State.CANCELLED -> finish(e, "failed", "Cancelled")
                    else -> percent = w.progress.getFloat(Downloads.KEY_PROGRESS, -1f)
                }
            }
        }
        if (e.kind == "ask" && e.state == "running") {
            val a = e.askId?.let { id -> Parties.party.value?.chat?.value?.firstOrNull { it.msgId == id } }?.ask
            when (a?.state) {
                null, io.github.amruthwo.slackr.core.LinkAsk.OPEN -> {}
                io.github.amruthwo.slackr.core.LinkAsk.TAKEN -> { e.kind = "download"; percent = a.percent }
                // The phone that downloaded it adds it for them: its "added" entry is on that phone, so this one is done.
                io.github.amruthwo.slackr.core.LinkAsk.DONE -> finish(e, "done")
                else -> finish(e, "failed", a.error ?: "Nobody could download it")
            }
            if (a?.title?.isNotEmpty() == true) e.title = a.title
        }
        e.convertId?.let { cid ->
            val j = Converter.jobs.value.firstOrNull { it.id == cid }
            if (j != null && e.state == "running") {
                if (j.status == Converter.Status.FAILED) finish(e, "failed", j.error ?: "Couldn't convert it") else percent = j.progress.toFloat()
            }
        }
        return WebJob(e.id, e.title, e.kind, percent, e.state, e.error)
    }

    private fun finish(e: Entry, state: String, error: String? = null) {
        if (e.state != "running") return
        e.state = state; e.error = error; e.finishedAt = System.currentTimeMillis()
    }

    companion object {
        private const val RESERVE = 500L shl 20
        private const val KEEP_MS = 3 * 60_000L
        private val entries = ConcurrentHashMap<String, Entry>()
        private fun put(e: Entry) { entries[e.id] = e }
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        /**
         * Adds [uri] for browser [by]: checked as anything else is, and converted first if it won't play everywhere
         * (the browser can't answer the phone's question). Returns the entry the browser sees.
         */
        private fun addFor(context: Context, uri: Uri, by: String, title: String): Entry {
            val app = context.applicationContext
            val e = Entry("add-" + UUID.randomUUID(), by, title, "add")
            put(e)
            scope.launch {
                runCatching { LocalMedia.probe(app, uri) }.onSuccess { p ->
                    e.title = p.item.title
                    if (p.issues.isEmpty()) { Parties.add(p, by); e.state = "done"; e.finishedAt = System.currentTimeMillis() }
                    else {
                        e.kind = "convert"
                        e.convertId = Parties.convertAndAdd(app, p, small = false, forNodeId = by) { ok ->
                            if (e.state == "running") { e.state = if (ok) "done" else "failed"; if (!ok) e.error = "Couldn't read the converted copy"; e.finishedAt = System.currentTimeMillis() }
                        }
                    }
                }.onFailure {
                    e.state = "failed"; e.error = "That doesn't look like a video or sound file"; e.finishedAt = System.currentTimeMillis()
                }
            }
            return e
        }

        /** For downloads that finish (in [DownloadWorker]) for a browser. */
        fun addFor(context: Context, uri: Uri, by: String) { addFor(context, uri, by, "Download") }
    }
}

/** Shared between the full and lite downloaders. */
object DownloadErrors { const val KEY = "error" }
