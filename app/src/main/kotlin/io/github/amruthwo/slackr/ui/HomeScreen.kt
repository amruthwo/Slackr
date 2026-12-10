// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.amruthwo.slackr.R
import io.github.amruthwo.slackr.core.Brand
import io.github.amruthwo.slackr.core.Profile

@Composable
fun HomeScreen(profile: Profile, onProfile: () -> Unit, onSettings: () -> Unit, onStart: () -> Unit, onJoin: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { TopBarLogo() },
                title = { Text(Brand.APP_NAME) },
                actions = {
                    androidx.compose.material3.FilledTonalIconButton(shapes = androidx.compose.material3.IconButtonDefaults.shapes(), modifier = Modifier.padding(horizontal = 2.dp), onClick = onSettings) { Icon(Icons.Rounded.Settings, contentDescription = "Settings") }
                    IconButton(onClick = onProfile) {
                        Avatar(profile.emoji, profile.color, rememberMyPhoto(profile.photoHash), AvatarSmall)
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // The hero: the logo on a slowly morphing shape, and the cast waving hello.
            androidx.compose.foundation.layout.Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
                MorphingBlob(MaterialTheme.colorScheme.primaryContainer, Modifier.size(196.dp))
                Image(painterResource(R.mipmap.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(170.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                listOf(BrandColors.Blue to Pose.WAVE, BrandColors.Green to Pose.CHEER, BrandColors.Red to Pose.IDLE, BrandColors.Yellow to Pose.WAVE)
                    .forEach { (c, p) -> Slackling(c, p, Modifier.size(width = 40.dp, height = 56.dp)) }
            }
            Text(
                "Watch videos together, in sync, with the people around you.",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 420.dp),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "No internet, no accounts.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(32.dp))
            // Big, bold, squishy: the two things to do here.
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onStart, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.MediumContentPadding,
                    modifier = Modifier.fillMaxWidth().height(ButtonDefaults.MediumContainerHeight)) {
                    Icon(Glyphs.Queue, null, Modifier.size(ButtonDefaults.MediumIconSize))
                    Spacer(Modifier.size(ButtonDefaults.MediumIconSpacing))
                    Text("Start a watch party", style = MaterialTheme.typography.titleLarge)
                }
                androidx.compose.material3.FilledTonalButton(onClick = onJoin, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.MediumContentPadding,
                    modifier = Modifier.fillMaxWidth().height(ButtonDefaults.MediumContainerHeight)) {
                    Icon(Glyphs.People, null, Modifier.size(ButtonDefaults.MediumIconSize))
                    Spacer(Modifier.size(ButtonDefaults.MediumIconSpacing))
                    Text("Join one", style = MaterialTheme.typography.titleLarge)
                }
            }
            RejoinWatch(Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(top = 16.dp))
            YourRooms(profile, Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(top = 24.dp))
        }
    }
}

/** The party this phone was in until the app closed or lost it: rejoined by itself when it's heard nearby (SPEC §3.3). */
@Composable
private fun RejoinWatch(modifier: Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var name by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(io.github.amruthwo.slackr.party.Parties.waitingToRejoin()) }
    if (name == null) return
    androidx.compose.runtime.DisposableEffect(Unit) {
        val stop = io.github.amruthwo.slackr.party.Parties.rejoinWhenNearby(context)
        onDispose { stop() }
    }
    androidx.compose.foundation.layout.Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("Rejoins $name when it's nearby.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        androidx.compose.material3.TextButton(onClick = { io.github.amruthwo.slackr.party.Parties.forgetRejoin(); name = null }) { Text("Don't") }
    }
}
