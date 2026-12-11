// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * This phone's sound, and only this phone's: the party keeps playing (and in sync) whatever happens here.
 * - [muted]: the person muted themselves.
 * - [quiet]: why the phone muted itself: a call, another app playing (music in the car), or headphones unplugged.
 *   Calls and short interruptions end by themselves; when another app takes over for good, it stays quiet until
 *   the person unmutes (which asks for the sound back).
 * Audio focus is held while this phone has a party, so other apps know a video is playing.
 */
object LocalAudio {
    private val _muted = MutableStateFlow(false)
    val muted: StateFlow<Boolean> = _muted
    private val _quiet = MutableStateFlow<String?>(null)
    val quiet: StateFlow<String?> = _quiet
    private var ducked = false

    private var am: AudioManager? = null
    private var request: AudioFocusRequest? = null
    private var noisy: BroadcastReceiver? = null

    /** The person's own mute button. Unmuting also takes the sound back from another app. */
    fun toggle(context: Context) = setMuted(context, !(_muted.value || _quiet.value != null))

    fun setMuted(context: Context, on: Boolean) {
        _muted.value = on
        if (!on) { _quiet.value = null; focus(context) }
        apply()
    }

    /** Called when the phone joins or hosts a party (and after a new player is made). */
    fun start(context: Context) {
        val app = context.applicationContext
        if (noisy == null) {
            noisy = object : BroadcastReceiver() {
                // Headphones or a Bluetooth speaker went away: don't suddenly play out loud.
                override fun onReceive(c: Context, i: Intent) { if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) { _quiet.value = "Headphones disconnected"; apply() } }
            }
            ContextCompat.registerReceiver(app, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        focus(app)
        apply()
    }

    /** Called when the phone leaves the party. */
    fun stop(context: Context) {
        val app = context.applicationContext
        noisy?.let { runCatching { app.unregisterReceiver(it) } }
        noisy = null
        request?.let { am?.abandonAudioFocusRequest(it) }
        request = null
        _quiet.value = null
        _muted.value = false
        ducked = false
    }

    private fun focus(context: Context) {
        val m = am ?: (context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager).also { am = it }
        val r = request ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            // We never pause (the party goes on); we go quiet ourselves, so the system shouldn't duck for us.
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(::onFocus)
            .build().also { request = it }
        if (m.requestAudioFocus(r) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED && _quiet.value != "Headphones disconnected") _quiet.value = null
    }

    private fun onFocus(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> { ducked = false; if (_quiet.value != "Headphones disconnected") _quiet.value = null }
            // A call, an alarm, a voice assistant: quiet until it gives the sound back.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> _quiet.value = "Muted for a call"
            // Navigation directions and the like: just softer for a moment.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> ducked = true
            // Another app is playing now (music in the car, a podcast): stay quiet until unmuted here.
            AudioManager.AUDIOFOCUS_LOSS -> _quiet.value = "Another app is playing"
        }
        apply()
    }

    /** Sets the player's volume from the above. */
    fun apply() {
        val exo = Parties.player?.exo ?: return
        exo.volume = when {
            _muted.value || _quiet.value != null -> 0f
            ducked -> 0.25f
            else -> 1f
        }
    }
}
