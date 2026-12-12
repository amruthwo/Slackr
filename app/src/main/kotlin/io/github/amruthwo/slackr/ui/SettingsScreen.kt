// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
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
                    val pipOn by Prefs.pip.collectAsState()
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Picture-in-picture", style = MaterialTheme.typography.bodyLarge)
                            Text("Keep watching in a small window when you switch apps during a video.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        androidx.compose.material3.Switch(pipOn, onCheckedChange = Prefs::setPip, thumbContent = { SwitchMark(pipOn) })
                    }
                    // Speakers and headphones add their own delay, which nothing here can measure: tune it by ear.
                    var offset by remember { mutableStateOf(Prefs.audioOffsetMs) }
                    Column(Modifier.padding(top = 12.dp)) {
                        Text("Sound offset", style = MaterialTheme.typography.bodyLarge)
                        Text("If this phone sounds a little behind the others when everyone plays out loud, move it earlier " +
                            "(Bluetooth speakers often need 100 ms or more). Later if it's ahead.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                            fun set(v: Int) { offset = v.coerceIn(-300, 300); Prefs.audioOffsetMs = offset }
                            OutlinedButton(onClick = { set(offset - 10) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(44.dp)) { FitText("Later") }
                            Text(when { offset > 0 -> "$offset ms earlier"; offset < 0 -> "${-offset} ms later"; else -> "None" },
                                style = MaterialTheme.typography.titleSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1.2f))
                            OutlinedButton(onClick = { set(offset + 10) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(44.dp)) { FitText("Earlier") }
                        }
                        if (offset != 0) androidx.compose.material3.TextButton(onClick = { offset = 0; Prefs.audioOffsetMs = 0 }) { Text("Reset") }
                    }
                    val calm by Prefs.reduceMotion.collectAsState()
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Reduce motion", style = MaterialTheme.typography.bodyLarge)
                            Text("Fewer animations in games and on the stage. Android's own \"Remove animations\" works too.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        androidx.compose.material3.Switch(calm, onCheckedChange = Prefs::setReduceMotion, thumbContent = { SwitchMark(calm) })
                    }
                }
            },
            { TileCard("Online") { OnlineSettings() } },
            { TileCard("Storage") { StorageSettings() } },
            // Full build: yt-dlp, which sites change often, and the sign-ins some sites need.
            *(if (io.github.amruthwo.slackr.BuildConfig.LINK_DOWNLOADS) arrayOf<@Composable () -> Unit>({ TileCard("Downloads") { DownloadSettings() } }) else emptyArray()),
            {
                TileCard("Updates") {
                    UpdateSection()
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

@Composable
private fun DownloadSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf<String?>(null) }
    var updating by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { version = io.github.amruthwo.slackr.share.YtDlp.version(context) }
    Text("Share a link to Slackr, or paste one in the Library: it's saved to ${io.github.amruthwo.slackr.share.Saved.folder(false)} (sound to ${io.github.amruthwo.slackr.share.Saved.folder(true)}) and added to Up next.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
        Column(Modifier.weight(1f)) {
            Text("yt-dlp", style = MaterialTheme.typography.bodyLarge)
            Text(note ?: version?.let { "Version $it" } ?: io.github.amruthwo.slackr.share.YtDlp.lastError?.let { "Couldn't start: $it" } ?: "Getting ready…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.OutlinedButton(enabled = !updating, onClick = {
            io.github.amruthwo.slackr.share.Net.blocked(context)?.let { note = it; return@OutlinedButton }
            updating = true; note = "Checking…"
            scope.launch {
                note = runCatching { io.github.amruthwo.slackr.share.YtDlp.update(context) }.fold(
                    { if (it) "Updated" else "Up to date" }, { "Couldn't update: ${it.message?.take(80)}" })
                version = io.github.amruthwo.slackr.share.YtDlp.version(context)
                updating = false
            }
        }) { Text("Update") }
    }
    Text("Sign-ins", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
    Text("Some sites only show videos to people who are signed in. Signing in here stays on this phone.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    var tick by remember { mutableStateOf(0) }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { tick++ }
    io.github.amruthwo.slackr.share.Site.entries.forEach { site ->
        val signedIn = remember(tick) { io.github.amruthwo.slackr.share.SiteCookies.isSignedIn(site) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Text(site.label + if (signedIn) " · signed in" else "", modifier = Modifier.weight(1f))
            androidx.compose.material3.TextButton(onClick = {
                if (signedIn) { io.github.amruthwo.slackr.share.SiteCookies.signOut(context, site); tick++ }
                else launcher.launch(io.github.amruthwo.slackr.share.SiteLoginActivity.intent(context, site))
            }) { Text(if (signedIn) "Sign out" else "Sign in") }
        }
    }
}

/** Where downloads go, and the cache of others' videos: its size, emptying it, keeping what's in it. */
@Composable
private fun StorageSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val S = io.github.amruthwo.slackr.share.Storage
    val Saved = io.github.amruthwo.slackr.share.Saved
    var videoRoot by remember { mutableStateOf(Prefs.videoFolder.substringBefore('/')) }
    var audioRoot by remember { mutableStateOf(Prefs.audioFolder.substringBefore('/')) }
    var name by remember { mutableStateOf(Prefs.videoFolder.substringAfter('/', "Slackr")) }
    fun save() {
        val n = name.replace(Regex("[\\\\:*?\"<>|]"), "").trim('/', ' ').ifEmpty { "Slackr" }
        Prefs.videoFolder = "$videoRoot/$n"; Prefs.audioFolder = "$audioRoot/$n"
    }
    Text("Downloads and shared files go here, where your gallery and music apps see them too.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    @Composable fun RootPick(label: String, roots: List<String>, value: String, pick: (String) -> Unit) {
        var open by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            androidx.compose.foundation.layout.Box {
                OutlinedButton(onClick = { open = true }, shapes = ButtonDefaults.shapes(), modifier = Modifier.height(40.dp)) {
                    FitText("$value/${name.ifBlank { "Slackr" }}")
                }
                androidx.compose.material3.DropdownMenu(open, onDismissRequest = { open = false }) {
                    roots.forEach { r -> androidx.compose.material3.DropdownMenuItem(text = { Text(r) }, onClick = { pick(r); open = false; save() }) }
                }
            }
        }
    }
    RootPick("Videos", Saved.videoRoots, videoRoot) { videoRoot = it }
    RootPick("Sound", Saved.audioRoots, audioRoot) { audioRoot = it }
    androidx.compose.material3.OutlinedTextField(name, onValueChange = { name = it.take(40); save() }, singleLine = true,
        label = { Text("Folder name") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))

    var tick by remember { mutableStateOf(0) }
    var limit by remember { mutableStateOf(Prefs.cacheGb) }
    val used = remember(tick) { S.usedBytes(context) }
    val held = remember(tick) { S.count(context) }
    var busy by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    Text("Cache", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 16.dp))
    Text("Videos you watched from other phones, kept so they play (and pass on) without fetching them again. " +
        "${S.gb(used)} of $limit GB used" + if (held > 0) ", $held ${if (held == 1) "file" else "files"}." else ".",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(androidx.compose.material3.ButtonGroupDefaults.ConnectedSpaceBetween)) {
        S.sizesGb.forEachIndexed { i, gb ->
            androidx.compose.material3.ToggleButton(
                checked = limit == gb,
                onCheckedChange = { limit = gb; S.setLimit(context, gb); tick++ },
                shapes = when (i) {
                    0 -> androidx.compose.material3.ButtonGroupDefaults.connectedLeadingButtonShapes()
                    S.sizesGb.lastIndex -> androidx.compose.material3.ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> androidx.compose.material3.ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier.weight(1f).height(48.dp),
            ) { FitText("$gb GB") }
        }
    }
    busy?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
    note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp)) }
    if (held > 0 && busy == null) {
        SettingsButton("Keep them in ${Saved.folder(false)}") {
            busy = "Moving…"; note = null
            scope.launch {
                val n = S.keepAll(context) { d, of -> busy = "Moving ${minOf(d + 1, of)} of $of…" }
                busy = null; tick++
                note = if (n == 0) "Couldn't move them. Is there room on the phone?" else "Moved $n to your folders and your Library."
            }
        }
        var ask by remember { mutableStateOf(false) }
        SettingsButton("Clear the cache") { ask = true }
        if (ask) androidx.compose.material3.AlertDialog(onDismissRequest = { ask = false },
            title = { Text("Clear the cache?") },
            text = { Text("Frees ${S.gb(used)}. Anything needed again is fetched from the phone that has it.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { ask = false; S.clear(context); tick++; note = "Cleared." }) { Text("Clear") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { ask = false }) { Text("Cancel") } })
    }
}

/** Online features (and whether they may use mobile data). Parties never need the internet. */
@Composable
private fun OnlineSettings() {
    val online by Prefs.online.collectAsState()
    val mobile by Prefs.mobileData.collectAsState()
    Text("Watch parties never need the internet: they run on your Wi-Fi or the host's hotspot. These are for what goes online.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Online features", style = MaterialTheme.typography.bodyLarge)
            Text("Podcasts (search goes to Apple Podcasts; episodes come from each show), downloads from links, and checking GitHub and yt-dlp for updates.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.Switch(online, onCheckedChange = Prefs::setOnline, thumbContent = { SwitchMark(online) })
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Use mobile data", style = MaterialTheme.typography.bodyLarge, color = if (online) androidx.compose.ui.graphics.Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (mobile) "Online features work on mobile data too." else "Wi-Fi only: downloads wait for Wi-Fi.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.Switch(mobile, onCheckedChange = Prefs::setMobileData, enabled = online, thumbContent = { SwitchMark(mobile) })
    }
}
