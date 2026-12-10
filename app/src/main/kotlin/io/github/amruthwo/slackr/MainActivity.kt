// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr

import android.content.Intent
import android.os.Bundle
import io.github.amruthwo.slackr.core.Invite
import io.github.amruthwo.slackr.party.Parties
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import android.graphics.Color as AndroidColor
import io.github.amruthwo.slackr.ui.AppRoot
import io.github.amruthwo.slackr.ui.SlackrTheme

class MainActivity : ComponentActivity() {
    private var started = false
    private var stopPipButtons: () -> Unit = {}
    private var pipKey: Any? = null

    /** Keeps the picture-in-picture setup (shape, buttons, whether to enter on leaving) in step with the party. */
    private fun refreshPip() {
        val p = Parties.party.value
        val st = p?.state?.value
        val key = listOf(io.github.amruthwo.slackr.party.Pip.wanted(), st?.playing, st?.waiting, Parties.player?.exo?.volume,
            Parties.player?.videoSize?.value)
        if (key == pipKey) return
        pipKey = key
        runCatching { setPictureInPictureParams(io.github.amruthwo.slackr.party.Pip.params(this)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        stopPipButtons = io.github.amruthwo.slackr.party.Pip.listen(this) { pipKey = null; refreshPip() }
        lifecycleScope.launch {
            while (true) { refreshPip(); kotlinx.coroutines.delay(500) }
        }
        setContent {
            val mode by Prefs.themeMode.collectAsState()
            val dark = when (mode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // Status and navigation bar icons follow the app's theme override, not just the system's.
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                enableEdgeToEdge(style, style)
                onDispose {}
            }
            SlackrTheme(mode) { AppRoot() }
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        io.github.amruthwo.slackr.party.ChatNotifier.foreground(this, !isInPictureInPictureMode)
    }

    override fun onStop() {
        started = false
        io.github.amruthwo.slackr.party.ChatNotifier.foreground(this, false)
        super.onStop()
    }

    override fun onDestroy() {
        stopPipButtons()
        super.onDestroy()
    }

    /** Android 10 and 11 have no auto-enter: go into picture-in-picture as the user leaves. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (android.os.Build.VERSION.SDK_INT < 31 && io.github.amruthwo.slackr.party.Pip.wanted()) {
            runCatching { enterPictureInPictureMode(io.github.amruthwo.slackr.party.Pip.params(this)) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        io.github.amruthwo.slackr.party.Pip.setActive(isInPictureInPictureMode)
        // In the little window, chat still notifies: nobody can read it there.
        io.github.amruthwo.slackr.party.ChatNotifier.foreground(this, started && !isInPictureInPictureMode)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** An invitation link (slackr://join?…) opened from a QR code app, a message or a browser. */
    private fun handle(intent: Intent?) {
        val data = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        val invite = Invite.parse(data) ?: return
        if (!Prefs.profileSetUp) return // first run: the welcome screen comes first; they can scan again after
        if (Parties.invite.value?.meshId == invite.meshId && Parties.party.value != null) return
        Parties.join(this, invite)
        setIntent(Intent())
    }
}
