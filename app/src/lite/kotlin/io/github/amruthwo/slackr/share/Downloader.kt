// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.share

import android.content.Context

/**
 * The lite build has no link downloader: it leaves out the prebuilt Python, yt-dlp and FFmpeg the full build bundles
 * (F-Droid builds everything from source). Sharing video and sound files to Slackr still works.
 */
object YtDlp {
    const val available = false

    data class Preview(val title: String?, val uploader: String?, val durationSec: Int, val thumbnail: String?)

    suspend fun info(context: Context, url: String, maxHeight: Int): Preview =
        throw UnsupportedOperationException("Link downloads are in the full version of Slackr, from GitHub.")

    val lastError: String? = null
    suspend fun version(context: Context): String? = null
    suspend fun update(context: Context): Boolean = false
}

object DownloadWorker {
    fun enqueue(context: Context, url: String, title: String?, quality: Downloads.Quality, toParty: Boolean, forNodeId: String? = null,
                keep: Boolean = true): java.util.UUID =
        throw UnsupportedOperationException("Link downloads are in the full version of Slackr, from GitHub.")
}
