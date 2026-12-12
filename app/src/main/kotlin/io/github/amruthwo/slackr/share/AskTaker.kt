// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.share

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.amruthwo.slackr.core.AskAnswer
import io.github.amruthwo.slackr.core.LinkAsk
import io.github.amruthwo.slackr.core.party.Party
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * The download requests this phone took on (Accept on a browser's card in chat, see [LinkAsk]): downloads each one,
 * reports how it's going on the card, and adds the result for the browser that asked. A request cancelled or declined
 * part way stops its download.
 */
object AskTaker {
    /** Whether this phone can take requests on (the full build). */
    val canTake get() = YtDlp.available && io.github.amruthwo.slackr.Prefs.online.value

    suspend fun run(app: Context, p: Party): Unit = coroutineScope {
        val started = mutableMapOf<String, UUID>()
        p.chat.collect { list ->
            val me = p.me.value.nodeId
            for (m in list) {
                val a = m.ask ?: continue
                val work = started[m.msgId]
                if (work == null && a.state == LinkAsk.TAKEN && a.takenBy == me) {
                    val q = runCatching { Downloads.Quality.valueOf(a.quality) }.getOrDefault(Downloads.Quality.HD)
                    val id = runCatching { DownloadWorker.enqueue(app, a.url, a.title.ifEmpty { null }, q, toParty = true, forNodeId = a.forNodeId) }
                        .getOrElse { e -> p.answerAsk(AskAnswer(m.msgId, "failed", error = e.message ?: "Couldn't start the download")); continue }
                    started[m.msgId] = id
                    launch { follow(app, p, m.msgId, id) }
                } else if (work != null && (a.state == LinkAsk.DECLINED || (a.state == LinkAsk.OPEN && a.takenBy.isEmpty()))) {
                    // Cancelled or declined while it downloads (or handed back): stop.
                    WorkManager.getInstance(app).cancelWorkById(work)
                    started.remove(m.msgId)
                }
            }
        }
    }

    /** Puts the download's progress on the card (in 5% steps), then done or failed. */
    private suspend fun follow(app: Context, p: Party, msgId: String, id: UUID) {
        var sent = -10f
        WorkManager.getInstance(app).getWorkInfoByIdFlow(id).first { w ->
            when (w?.state) {
                null -> false
                WorkInfo.State.SUCCEEDED -> { p.answerAsk(AskAnswer(msgId, "done")); true }
                WorkInfo.State.FAILED -> { p.answerAsk(AskAnswer(msgId, "failed", error = w.outputData.getString(DownloadErrors.KEY))); true }
                WorkInfo.State.CANCELLED -> { p.answerAsk(AskAnswer(msgId, "failed", error = "Stopped")); true }
                else -> {
                    val pct = w.progress.getFloat(Downloads.KEY_PROGRESS, -1f)
                    if (pct >= 0 && pct - sent >= 5f) { sent = pct; p.answerAsk(AskAnswer(msgId, "progress", percent = pct)) }
                    false
                }
            }
        }
    }
}
