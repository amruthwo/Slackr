// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Check
import androidx.compose.foundation.layout.size
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.amruthwo.slackr.BuildConfig
import io.github.amruthwo.slackr.Prefs
import io.github.amruthwo.slackr.ThemeMode
import io.github.amruthwo.slackr.core.Brand
import io.github.amruthwo.slackr.core.NodeId
import io.github.amruthwo.slackr.core.Profile
import io.github.amruthwo.slackr.update.Updater

@Composable
fun SettingsScreen(profile: Profile, onBack: () -> Unit, onEditProfile: () -> Unit, onTour: () -> Unit = {}) {
    val context = LocalContext.current
    val themeMode by Prefs.themeMode.collectAsState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { pad ->
        Tiles(contentPadding = pad, cards = listOf(
            {
                TileCard("Profile") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(profile.emoji, profile.color, rememberMyPhoto(profile.photoHash), 48.dp)
                        Column(Modifier.weight(1f)) {
                            Text(profile.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Key ${NodeId.fingerprint(profile.nodeId)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    SettingsButton("Edit profile", onEditProfile)
                }
            },
            {
                TileCard("Appearance") {
                    // A connected button group: the chosen one rounds out into a pill, the others stay squarer.
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(androidx.compose.material3.ButtonGroupDefaults.ConnectedSpaceBetween)) {
                        val modes = ThemeMode.entries
                        modes.forEachIndexed { i, m ->
                            androidx.compose.material3.ToggleButton(
                                checked = themeMode == m,
                                onCheckedChange = { Prefs.setThemeMode(m) },
                                shapes = when (i) {
                                    0 -> androidx.compose.material3.ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    modes.lastIndex -> androidx.compose.material3.ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> androidx.compose.material3.ButtonGroupDefaults.connectedMiddleButtonShapes()
                                },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                FitText(when (m) { ThemeMode.SYSTEM -> "System"; ThemeMode.LIGHT -> "Light"; ThemeMode.DARK -> "Dark" })
                            }
                        }
                    }
                }
            },
            {
                TileCard("Watching") {
                    val stats by Prefs.showStats.collectAsState()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Stats for nerds", style = MaterialTheme.typography.bodyLarge)
                            Text("Sync, clock and video numbers over the video. Or hold the video for 5 seconds.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        androidx.compose.material3.Switch(stats, onCheckedChange = Prefs::setShowStats, thumbContent = { SwitchMark(stats) })
                    }
                    val bursts by Prefs.showBursts.collectAsState()
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Live reactions", style = MaterialTheme.typography.bodyLarge)
                            Text("Emoji people send float over the video for a moment.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        androidx.compose.material3.Switch(bursts, onCheckedChange = Prefs::setShowBursts, thumbContent = { SwitchMark(bursts) })
                    }
                }
            },
            {
                TileCard("Updates") {
                    UpdateSection()
                    Text(
                        "Phones in a watch party can also update from each other, no internet needed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            {
                TileCard("Privacy") {
                    Text(
                        "No accounts, no servers, no analytics. Your name, photo and key stay on this phone until " +
                            "you join a watch party, and then they only go to the people in it.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            {
                TileCard("About") {
                    Text(
                        "${Brand.APP_NAME} ${BuildConfig.VERSION_NAME}" +
                            if (BuildConfig.LINK_DOWNLOADS) "" else " (Lite: no link downloads)",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        "Free software under the GNU GPL v3 or later.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SettingsButton("Take the tour again", onTour)
                    SettingsButton("Source code on GitHub") {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${Updater.REPO}")))
                    }
                }
            },
        ))
    }
}

/** The one secondary button style used across Settings, so every card's buttons match. */
@Composable
fun SettingsButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().height(40.dp)) {
        FitText(label)
    }
}

/** A check or a cross inside a switch's thumb. */
@Composable
internal fun SwitchMark(on: Boolean) = androidx.compose.material3.Icon(
    if (on) androidx.compose.material.icons.Icons.Rounded.Check else androidx.compose.material.icons.Icons.Rounded.Close, null,
    Modifier.size(androidx.compose.material3.SwitchDefaults.IconSize))
