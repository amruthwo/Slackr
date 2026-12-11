// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.party

import kotlinx.serialization.Serializable
import java.io.InputStream

/**
 * Browsers can't serve files, so the phone a browser joined through (the host, or a bridge) adds them for it: a
 * file uploaded from the browser, or a link the phone downloads (full build). The phone keeps the file and serves
 * it; the item is the browser's, under the party's rules for them ([io.github.amruthwo.slackr.core.Cmd.forNodeId]).
 */
interface WebAdds {
    /** This phone can download links (the full build). */
    val links: Boolean

    /** Keeps [input] ([length] bytes, called [name]) for browser [by], then adds it. Blocks while it's read. */
    fun upload(by: String, name: String, mime: String, length: Long, input: InputStream): WebJob

    /** Starts downloading [url] for browser [by]. [quality]: "LOW", "SD", "HD", "BEST" or "SOUND". */
    fun link(by: String, url: String, quality: String): WebJob

    /** Browser [by]'s downloads and conversions, running or recently finished. */
    fun jobs(by: String): List<WebJob>

    /** Stops one of [by]'s jobs. */
    fun cancel(by: String, id: String)
}

@Serializable
data class WebJob(
    val id: String,
    val title: String,
    /** "download", "convert" or "add". */
    val kind: String,
    /** 0..100, or -1 when not known yet. */
    val percent: Float = -1f,
    /** "running", "done" or "failed". */
    val state: String = "running",
    val error: String? = null,
)

@Serializable
internal data class WebAddsInfo(val links: Boolean, val jobs: List<WebJob>)

@Serializable
internal data class LinkRequest(val url: String, val quality: String = "HD")
