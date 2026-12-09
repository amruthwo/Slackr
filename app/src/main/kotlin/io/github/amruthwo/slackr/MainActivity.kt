// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr

import android.content.Intent
import android.os.Bundle
import io.github.amruthwo.slackr.core.Invite
import io.github.amruthwo.slackr.party.Parties
import androidx.activity.ComponentActivity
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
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
        io.github.amruthwo.slackr.party.ChatNotifier.foreground(this, true)
    }

    override fun onStop() {
        io.github.amruthwo.slackr.party.ChatNotifier.foreground(this, false)
        super.onStop()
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
