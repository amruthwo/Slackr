// SPDX-License-Identifier: GPL-3.0-or-later
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package io.github.amruthwo.slackr.party

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.amruthwo.slackr.MainActivity
import io.github.amruthwo.slackr.core.CmdAction
import io.github.amruthwo.slackr.player.SyncedPlayer

/**
 * What's playing, on the lock screen, in the notification shade, on a watch and on a car's display (title, artist,
 * cover art, position), with play, pause, skip and seek. Those buttons act on the party, as the ones on screen do:
 * the player itself only ever follows the party. A headset's own play/pause button mutes just this phone instead,
 * so taking out an earbud never pauses the room.
 */
object MediaControls {
    var session: MediaSession? = null; private set
    private var forPlayer: SyncedPlayer? = null

    /**
     * Counts changes to what's playing (a new track, its tags or art). The shade and lock screen only read the
     * session's title, artist and art when the notification is posted again, so PartyService posts it again on each
     * change (it used to show the first track all party long).
     */
    val changed: kotlinx.coroutines.flow.StateFlow<Int> get() = _changed
    private val _changed = kotlinx.coroutines.flow.MutableStateFlow(0)
    private val watcher = object : Player.Listener {
        override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) { _changed.value++ }
        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) { _changed.value++ }
    }
    private val leave = SessionCommand("leave", Bundle.EMPTY)
    private val mute = SessionCommand("mute", Bundle.EMPTY)

    /** Mute just this phone (or unmute), and leave or end the party: next to play and pause, wherever the controls show. */
    private fun buttons(): List<CommandButton> {
        val muted = LocalAudio.muted.value || LocalAudio.quiet.value != null
        val host = Parties.party.value?.isHost == true
        return listOf(
            CommandButton.Builder(if (muted) CommandButton.ICON_VOLUME_UP else CommandButton.ICON_VOLUME_OFF)
                .setDisplayName(if (muted) "Unmute" else "Mute just me")
                .setSessionCommand(mute)
                .build(),
            CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setCustomIconResId(io.github.amruthwo.slackr.R.drawable.ic_leave)
                .setDisplayName(if (host) "End party" else "Leave")
                .setSessionCommand(leave)
                .build(),
        )
    }

    /** After muting or unmuting (from anywhere): the button shows the other choice. */
    fun refreshButtons() { session?.setMediaButtonPreferences(buttons()) }

    /** Follows [Parties.player]: a new session for a new player (joining, or taking over as host). */
    fun follow(context: Context, onLeave: () -> Unit) {
        val p = Parties.player
        if (p === forPlayer && (p == null) == (session == null)) return
        release()
        forPlayer = p
        if (p == null) return
        p.exo.addListener(watcher)
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(context, PartyRemote(p))
            .setId("party")
            .setSessionActivity(open)
            .setMediaButtonPreferences(buttons())
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                        .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(leave).add(mute).build())
                        .build()

                override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                    when (customCommand.customAction) {
                        leave.customAction -> onLeave()
                        mute.customAction -> LocalAudio.toggle(context)
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                override fun onMediaButtonEvent(session: MediaSession, controllerInfo: MediaSession.ControllerInfo, intent: Intent): Boolean {
                    @Suppress("DEPRECATION")
                    val key = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
                    val toggles = key.keyCode in setOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK,
                        KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE)
                    if (!toggles) return false // next, previous: the party's, as on screen
                    if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) when (key.keyCode) {
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> LocalAudio.setMuted(context, true)
                        KeyEvent.KEYCODE_MEDIA_PLAY -> LocalAudio.setMuted(context, false)
                        else -> LocalAudio.toggle(context)
                    }
                    return true
                }
            })
            .build()
    }

    fun release() {
        forPlayer?.exo?.removeListener(watcher)
        session?.release()
        session = null
        forPlayer = null
    }

    /** The phone's player as the system sees it, with its buttons turned into party commands. */
    private class PartyRemote(p: SyncedPlayer) : ForwardingPlayer(p.exo) {
        private val extra = Player.Commands.Builder()
            .addAll(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            .build()

        override fun getAvailableCommands(): Player.Commands =
            super.getAvailableCommands().buildUpon().addAll(extra).remove(Player.COMMAND_STOP).build()
        override fun isCommandAvailable(command: Int) = command != Player.COMMAND_STOP && (extra.contains(command) || super.isCommandAvailable(command))

        // The party's state, not this phone's (which may be waiting a moment for the scheduled start).
        override fun getPlayWhenReady(): Boolean = Parties.party.value?.state?.value?.let { it.playing || it.waiting } ?: super.getPlayWhenReady()

        override fun play() { Parties.command(CmdAction.PLAY) }
        override fun pause() { Parties.command(CmdAction.PAUSE) }
        override fun setPlayWhenReady(playWhenReady: Boolean) { Parties.command(if (playWhenReady) CmdAction.PLAY else CmdAction.PAUSE) }
        override fun seekTo(positionMs: Long) { Parties.command(CmdAction.SEEK, positionMs = positionMs) }
        override fun seekTo(mediaItemIndex: Int, positionMs: Long) { Parties.command(CmdAction.SEEK, positionMs = positionMs) }
        override fun seekToNext() { Parties.command(CmdAction.NEXT) }
        override fun seekToNextMediaItem() { Parties.command(CmdAction.NEXT) }
        override fun seekToPrevious() { Parties.command(CmdAction.PREVIOUS) }
        override fun seekToPreviousMediaItem() { Parties.command(CmdAction.PREVIOUS) }
        override fun stop() {}
    }
}
