// SPDX-License-Identifier: GPL-3.0-or-later
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package io.github.amruthwo.slackr.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import io.github.amruthwo.slackr.Prefs
import io.github.amruthwo.slackr.core.DriftController
import io.github.amruthwo.slackr.core.NodeStats
import io.github.amruthwo.slackr.core.PlaybackState
import io.github.amruthwo.slackr.core.party.Party
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.max

/**
 * An ExoPlayer that follows the sequencer's [PlaybackState] (from RTH).
 *
 * Every 50 ms it works out where playback should be on the mesh clock and compares it with where the player
 * is. Starts are scheduled for an exact mesh time, minus a learned start-up latency; drift is corrected with
 * small speed changes and, for big jumps, seeks. It tells the sequencer when a new item is buffered (Ready)
 * and reports its numbers every 2 s. Main thread only.
 */
class SyncedPlayer(context: Context, private val party: Party) {
    // Speed changes go through ExoPlayer's own pitch-keeping (not the AudioTrack's): with the AudioTrack doing it, Samsung
    // phones playing music got a ~1 s audio buffer whose reported position slipped, and drift correction seeked every 2 s.
    val exo: ExoPlayer = ExoPlayer.Builder(context, DefaultRenderersFactory(context))
        // Seeks must land where asked. VBR MP3s otherwise seek by an average bitrate, landing hundreds of ms off,
        // and drift correction then seeks again and again (music hitching every couple of seconds).
        .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(context,
            androidx.media3.extractor.DefaultExtractorsFactory()
                .setMp3ExtractorFlags(androidx.media3.extractor.mp3.Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
                .setConstantBitrateSeekingEnabled(true)))
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 60_000, 1_000, 2_000).build())
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), false)
        .build()
        .apply {
            playWhenReady = false
            setSeekParameters(SeekParameters.EXACT)
        }

    private val handler = Handler(Looper.getMainLooper())
    private val drift = DriftController()

    /** Numbers for the stats overlay. */
    data class Stats(
        val syncErrorMs: Double = 0.0, val speed: Float = 1f, val buffering: Boolean = false, val bufferAheadMs: Long = 0,
        val seekLatencyMs: Double = 0.0, val startLatencyMs: Double = 0.0, val width: Int = 0, val height: Int = 0,
        val droppedFrames: Int = 0, val history: List<Double?> = emptyList(),
    )

    private val _stats = MutableStateFlow(Stats())
    val stats: StateFlow<Stats> = _stats
    private val _videoSize = MutableStateFlow(VideoSize.UNKNOWN)
    val videoSize: StateFlow<VideoSize> = _videoSize

    private var state = PlaybackState()
    private var syncErrorMs = 0.0
    private var speed = 1f
    private var startLatencyMs = Prefs.startLatencyMs.toDouble()
    private var loadedHash: String? = null
    private var errEma: Double? = null
    /** The last few raw errors: their median, before the average, so one odd reading doesn't move anything. */
    private val recentErr = ArrayDeque<Double>()
    private var lastSyncLogAt = 0L
    private var scheduledAnchor: Long? = null
    private var learnStartAtMs: Long? = null
    private var readySentFor: String? = null
    private var readySentEpoch = -1L
    private var dropped = 0
    private val history = ArrayDeque<Double?>()
    private var lastStatsAt = 0L
    private var lastHistoryAt = 0L

    private val startRunnable = Runnable {
        exo.play()
        drift.reset(SystemClock.elapsedRealtime(), settle = true)
        errEma = null
        learnStartAtMs = SystemClock.elapsedRealtime() + 1_000
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            follow(party.state.value)
            tick()
            handler.postDelayed(this, 50)
        }
    }

    init {
        exo.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) { _videoSize.value = videoSize }
        })
        exo.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                dropped += droppedFrames
            }
        })
        handler.post(tickRunnable)
    }

    private fun follow(s: PlaybackState) {
        if (s == state) return
        val old = state
        state = s
        if (old.playing != s.playing || old.anchorMeshNs != s.anchorMeshNs || old.anchorPositionMs != s.anchorPositionMs || old.itemId != s.itemId) {
            handler.removeCallbacks(startRunnable)
            scheduledAnchor = null
            learnStartAtMs = null
            errEma = null
            drift.reset(SystemClock.elapsedRealtime(), settle = false)
        }
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        exo.release()
    }

    /** [f] is drift correction's nudge (around 1); the party's speed (1.5× for a podcast) goes on top. */
    private fun setSpeed(f: Float) {
        speed = f
        val target = f * state.rate.toFloat()
        if (exo.playbackParameters.speed != target) exo.playbackParameters = PlaybackParameters(target)
    }

    private fun seekIfOff(targetMs: Long, toleranceMs: Long = 30) {
        if (abs(exo.currentPosition - targetMs) > toleranceMs) exo.seekTo(max(0L, targetMs))
    }

    private fun tick() {
        val nowMs = SystemClock.elapsedRealtime()
        report(nowMs)
        val s = state
        val hash = s.contentHash
        if (s.itemId == null || hash == null) {
            if (exo.mediaItemCount > 0) { exo.stop(); exo.clearMediaItems(); loadedHash = null }
            syncErrorMs = 0.0
            return
        }
        if (hash != loadedHash) {
            val url = party.mediaUrl(hash) ?: return
            loadedHash = hash
            dropped = 0
            // Its name, artist and art go with it, for the lock screen and the notification.
            val item = party.playlist.value.items.firstOrNull { it.contentHash == hash }
            val meta = androidx.media3.common.MediaMetadata.Builder()
                .setTitle(item?.title).setArtist(item?.artist?.ifEmpty { null }).setAlbumTitle(item?.album?.ifEmpty { null })
                .setArtworkUri(android.net.Uri.parse(url.replace("/media/", "/thumb/")))
                .build()
            exo.setMediaItem(MediaItem.Builder().setUri(url).setMediaMetadata(meta).build())
            exo.prepare()
            exo.seekTo(s.anchorPositionMs)
            errEma = null
            drift.reset(nowMs, settle = false)
            drift.newMedia()
        }
        if (exo.playerError != null) {
            // The source went away for a moment (Wi-Fi hiccup): try again.
            exo.prepare()
        }
        maybeReady(s)

        setSpeed(speed) // picks up a new party speed
        val now = party.meshNow() ?: run { if (exo.playWhenReady) exo.pause(); return }
        val expected = s.positionAt(now) + Prefs.audioOffsetMs

        if (!s.playing) {
            handler.removeCallbacks(startRunnable)
            if (exo.playWhenReady) exo.pause()
            setSpeed(1f)
            seekIfOff(expected)
            syncErrorMs = 0.0
            return
        }

        val untilStartMs = (s.anchorMeshNs - now) / 1e6
        if (untilStartMs > 0) {
            // Pre-roll: park at the anchor and schedule an exact start.
            if (scheduledAnchor != s.anchorMeshNs) {
                if (exo.playWhenReady) exo.pause()
                setSpeed(1f)
                seekIfOff(s.anchorPositionMs)
                if (exo.playbackState == Player.STATE_READY && untilStartMs < 300 + startLatencyMs) {
                    scheduledAnchor = s.anchorMeshNs
                    handler.postDelayed(startRunnable, max(0.0, untilStartMs - startLatencyMs).toLong())
                }
            }
            return
        }

        if (!exo.playWhenReady) {
            // Joined late, or wasn't ready in time: start now and let drift correction catch up.
            scheduledAnchor = s.anchorMeshNs
            exo.play()
            drift.reset(nowMs, settle = false)
            errEma = null
        }
        if (exo.playbackState != Player.STATE_READY) return

        val raw = (exo.currentPosition - expected).toDouble()
        if (errEma == null) recentErr.clear()
        recentErr.addLast(raw)
        while (recentErr.size > 7) recentErr.removeFirst()
        val err = recentErr.sorted()[recentErr.size / 2]
        val ema = errEma?.let { it * 0.8 + err * 0.2 } ?: err
        errEma = ema
        syncErrorMs = ema

        learnStartAtMs?.let { at ->
            if (nowMs >= at) {
                learnStartAtMs = null
                if (abs(ema) < 400) {
                    // Negative error = it started late, so start earlier next time.
                    startLatencyMs = (startLatencyMs - 0.6 * ema).coerceIn(0.0, 1500.0)
                    Prefs.startLatencyMs = startLatencyMs.toFloat()
                }
            }
        }

        val wasCalm = drift.calm
        when (val a = drift.update(ema, expected, nowMs)) {
            is DriftController.Action.SetSpeed -> setSpeed(a.speed)
            is DriftController.Action.Seek -> { setSpeed(1f); exo.seekTo(max(0L, a.positionMs)); errEma = null }
            DriftController.Action.None -> {}
        }
        if (drift.calm && !wasCalm) android.util.Log.i("Sync", "seeks kept coming back (error ${ema.toInt()} ms): holding still. " +
            "audio ${exo.audioFormat?.sampleMimeType} ${exo.audioFormat?.sampleRate} Hz, speed ${exo.playbackParameters.speed}")
    }

    /** Tells the sequencer this item is buffered, once (and again if it starts waiting for everyone). */
    private fun maybeReady(s: PlaybackState) {
        val id = s.itemId ?: return
        if (exo.playbackState != Player.STATE_READY || loadedHash != s.contentHash) return
        if (readySentFor == id && !(s.waiting && readySentEpoch != s.epoch)) return
        readySentFor = id
        readySentEpoch = s.epoch
        party.ready(id)
    }

    private fun bufferAhead() = max(0L, exo.bufferedPosition - exo.currentPosition)

    private fun report(nowMs: Long) {
        val playing = state.playing && exo.isPlaying
        if (nowMs - lastHistoryAt >= 200) {
            lastHistoryAt = nowMs
            history.addLast(if (playing) syncErrorMs else null)
            while (history.size > 50) history.removeFirst()
            val f = exo.videoFormat
            _stats.value = Stats(syncErrorMs, speed, exo.playbackState == Player.STATE_BUFFERING, bufferAhead(),
                drift.seekLatencyMs, startLatencyMs, f?.width ?: 0, f?.height ?: 0, dropped, history.toList())
        }
        // Everyone's numbers in the log every 10 s while playing, for looking into sync over adb.
        if (playing && nowMs - lastSyncLogAt >= 10_000) {
            lastSyncLogAt = nowMs
            android.util.Log.i("SyncStats", party.roster.value.joinToString(" | ") { m ->
                val st = m.stats
                "${m.profile.name}${if (m.profile.isWeb) " (web)" else ""}: " +
                    (st?.let { "${"%.0f".format(it.syncErrorMs)} ms, x${"%.3f".format(it.speed)}, rtt ${"%.0f".format(it.clockRttMs)}" } ?: "-")
            } + " | me: ${"%.0f".format(syncErrorMs)} ms x${"%.3f".format(speed)} offset ${Prefs.audioOffsetMs}")
        }
        if (nowMs - lastStatsAt >= 2_000) {
            lastStatsAt = nowMs
            val clock = party.clockInfo()
            party.reportStats(NodeStats(
                syncErrorMs = (syncErrorMs * 10).toLong() / 10.0,
                clockRttMs = if (clock.ready) clock.bestRttNs / 1e6 else -1.0,
                speed = speed.toDouble(),
                buffering = exo.playbackState == Player.STATE_BUFFERING && state.playing,
                bufferAheadMs = bufferAhead(),
                watching = true,
            ))
        }
    }
}
