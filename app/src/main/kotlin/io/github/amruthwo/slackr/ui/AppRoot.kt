// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.amruthwo.slackr.Me
import io.github.amruthwo.slackr.Prefs
import io.github.amruthwo.slackr.party.Parties
import io.github.amruthwo.slackr.party.WifiJoin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign

enum class Screen { HOME, SETTINGS, JOIN }

@Composable
fun AppRoot() {
    var setUp by rememberSaveable { mutableStateOf(Prefs.profileSetUp) }
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var editingProfile by rememberSaveable { mutableStateOf(false) }
    val profile by Me.profile.collectAsState()
    val party by Parties.party.collectAsState()
    val context = LocalContext.current
    var starting by rememberSaveable { mutableStateOf(false) }

    var touring by rememberSaveable { mutableStateOf(Prefs.profileSetUp && !Prefs.tourSeen) }
    if (!setUp) {
        WelcomeScreen(profile, onDone = { setUp = true; if (!Prefs.tourSeen) touring = true })
        return
    }
    if (touring) {
        Tour(welcomeTour, onDone = { Prefs.tourSeen = true; touring = false })
        return
    }

    val p = party
    val wifiJoin by WifiJoin.state.collectAsState()
    val joining by Parties.invite.collectAsState()
    if (p == null && joining != null && wifiJoin !is WifiJoin.State.Idle) {
        WifiWait(wifiJoin, onCancel = { Parties.leave(context) })
    } else if (p != null) {
        // In a party, Back goes back within it (out of a folder, to the tab before); with nowhere left to go it
        // leaves the app (the party keeps going in the background). Leave is in the top bar.
        val pip by io.github.amruthwo.slackr.party.Pip.active.collectAsState()
        if (screen == Screen.SETTINGS && !pip) {
            BackHandler { screen = Screen.HOME }
            SettingsScreen(profile, onBack = { screen = Screen.HOME }, onEditProfile = { editingProfile = true }, onTour = { touring = true })
        } else {
            PartyScreen(p, onLeft = { screen = Screen.HOME }, onSettings = { screen = Screen.SETTINGS })
        }
    } else {
        BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }
        AnimatedContent(screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { s ->
            when (s) {
                Screen.HOME -> HomeScreen(profile, onProfile = { editingProfile = true }, onSettings = { screen = Screen.SETTINGS },
                    onStart = { starting = true }, onJoin = { screen = Screen.JOIN })
                Screen.SETTINGS -> SettingsScreen(profile, onBack = { screen = Screen.HOME }, onEditProfile = { editingProfile = true }, onTour = { touring = true })
                Screen.JOIN -> JoinScreen(onBack = { screen = Screen.HOME }, onJoined = { screen = Screen.HOME })
            }
        }
    }

    if (starting) {
        val sheet = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
        ModalBottomSheet(onDismissRequest = { starting = false }, sheetState = sheet) {
            StartSheet(
                onStarted = { starting = false },
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .imePadding().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 16.dp),
            )
        }
    }

    if (editingProfile) {
        val sheet = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
        ModalBottomSheet(onDismissRequest = { editingProfile = false }, sheetState = sheet) {
            ProfileEditor(
                profile = profile,
                saveLabel = "Save",
                onDone = { editingProfile = false },
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .imePadding().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 16.dp),
            )
        }
    }
}

/** While Android joins the host's hotspot (it asks the user first). */
@Composable
private fun WifiWait(s: WifiJoin.State, onCancel: () -> Unit) = androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        when (s) {
            is WifiJoin.State.Failed -> {
                Text("Couldn't join ${s.ssid}", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text("Make sure you're near the host and their party is still on, then scan the code again.", textAlign = TextAlign.Center)
            }
            is WifiJoin.State.Connecting, is WifiJoin.State.Connected -> {
                LoadingIndicator()
                Text("Joining the party's Wi-Fi…", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text("If your phone asks, allow it to connect to ${(s as? WifiJoin.State.Connecting)?.ssid ?: "the network"}.",
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            WifiJoin.State.Idle -> {}
        }
        OutlinedButton(onClick = onCancel, shapes = ButtonDefaults.shapes(), modifier = Modifier.height(48.dp)) {
            FitText(if (s is WifiJoin.State.Failed) "Back" else "Cancel")
        }
    }
}
