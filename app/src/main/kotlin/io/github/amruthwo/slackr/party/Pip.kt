// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.core.content.ContextCompat
import io.github.amruthwo.slackr.R
import io.github.amruthwo.slackr.core.CmdAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Picture-in-picture: leaving the app while a video is on keeps it playing, in sync, in a small window with
 * play/pause and mute. The player is the same object, so sync just carries on.
 */
object Pip {
    private const val ACTION = "io.github.amruthwo.slackr.PIP"
    private const val EXTRA = "what"

    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active
    fun setActive(on: Boolean) { _active.value = on }

    /** Whether leaving the app now should shrink the video into a window. */
    fun wanted(): Boolean = io.github.amruthwo.slackr.Prefs.pip.value && Parties.party.value?.state?.value?.itemId != null && Parties.player != null

    fun params(context: Context): PictureInPictureParams {
        val b = PictureInPictureParams.Builder()
        val want = wanted()
        if (want) {
            val size = Parties.player?.videoSize?.value
            val ratio = if (size != null && size.width > 0 && size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 16f / 9f
            // Android allows between 1:2.39 and 2.39:1.
            val r = ratio.coerceIn(1 / 2.39f + 0.01f, 2.39f - 0.01f)
            b.setAspectRatio(Rational((r * 1000).toInt(), 1000))
            val st = Parties.party.value?.state?.value
            val playing = st?.playing == true || st?.waiting == true
            val muted = LocalAudio.muted.value || LocalAudio.quiet.value != null
            b.setActions(listOf(
                action(context, 1, if (playing) R.drawable.ic_pip_pause else R.drawable.ic_pip_play, if (playing) "Pause" else "Play", if (playing) "pause" else "play"),
                action(context, 2, if (muted) R.drawable.ic_pip_muted else R.drawable.ic_pip_volume, if (muted) "Unmute" else "Mute", "mute"),
            ))
        }
        if (Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(want).setSeamlessResizeEnabled(true)
        return b.build()
    }

    private fun action(context: Context, code: Int, icon: Int, title: String, what: String): RemoteAction {
        val pi = PendingIntent.getBroadcast(context, code, Intent(ACTION).setPackage(context.packageName).putExtra(EXTRA, what),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return RemoteAction(Icon.createWithResource(context, icon), title, title, pi)
    }

    /** Listens for the window's buttons while [activity] is alive; returns how to stop. */
    fun listen(activity: Activity, onChange: () -> Unit): () -> Unit {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.getStringExtra(EXTRA)) {
                    "play" -> Parties.command(CmdAction.PLAY)
                    "pause" -> Parties.command(CmdAction.PAUSE)
                    "mute" -> LocalAudio.toggle(c)
                }
                onChange()
            }
        }
        ContextCompat.registerReceiver(activity, r, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        return { runCatching { activity.unregisterReceiver(r) } }
    }
}
