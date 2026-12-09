// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

/**
 * Will a video play on everyone's device? (SPEC §6.1, from RTH's Trip Prep.) The safe target is MP4 with
 * H.264 video and AAC audio at 720p or less, about 2.5 Mbps: every Android phone, iPhone and browser plays it.
 */
object Compat {
    enum class Issue(val label: String) {
        /** Container or codecs that iPhones or browsers can't play (MKV, WebM, HEVC, VP9, AV1, AC-3…). */
        NOT_EVERYWHERE("Won't play on every device"),
        /** Bigger than 720p: heavy for older phones and for the Wi-Fi. */
        HEAVY("Bigger than 720p"),
    }

    const val TARGET_HEIGHT = 720
    const val TARGET_VIDEO_BITRATE = 2_500_000
    const val SMALL_HEIGHT = 480
    const val SMALL_VIDEO_BITRATE = 1_200_000

    private val okContainers = setOf("video/mp4", "video/quicktime", "video/x-m4v", "video/3gpp")
    private const val H264 = "video/avc"
    private val okAudio = setOf("audio/mp4a-latm", "audio/aac", "audio/mpeg")

    fun issues(container: String, videoCodec: String, audioCodec: String, width: Int, height: Int): Set<Issue> = buildSet {
        val c = container.lowercase()
        val okContainer = c.isEmpty() || c in okContainers
        val okVideo = videoCodec.isEmpty() || videoCodec.lowercase() == H264
        val okAud = audioCodec.isEmpty() || audioCodec.lowercase() in okAudio
        if (!(okContainer && okVideo && okAud)) add(Issue.NOT_EVERYWHERE)
        val short = listOf(width, height).filter { it > 0 }.minOrNull() ?: 0
        if (short > TARGET_HEIGHT) add(Issue.HEAVY)
    }

    fun issues(item: Item) = issues(item.container, item.videoCodec, item.audioCodec, item.width, item.height)
}
