// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.amruthwo.slackr.BuildConfig
import io.github.amruthwo.slackr.core.Brand
import io.github.amruthwo.slackr.core.PeerBuild
import io.github.amruthwo.slackr.update.Updater
import kotlinx.coroutines.launch

/**
 * "Check for updates". With [peer] (a nearby phone running a newer build, found from Phase 2 on), also
 * offers updating straight from it with no internet.
 */
@Composable
fun UpdateSection(given: Pair<String, PeerBuild>? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Phones in the party (and parties heard nearby): the newest one that can update this phone, looked for now and then.
    var found by remember { mutableStateOf<Pair<String, PeerBuild>?>(null) }
    val party by io.github.amruthwo.slackr.party.Parties.party.collectAsState()
    val nearby by io.github.amruthwo.slackr.party.Parties.nearby.collectAsState()
    androidx.compose.runtime.LaunchedEffect(party, nearby.size) {
        while (true) {
            val hosts = ((party?.phoneAddresses ?: emptyList()) + nearby.map { it.address }).distinct().take(12)
            found = hosts.mapNotNull { h -> runCatching { Updater.checkPeer(context, h) }.getOrNull()?.let { h to it } }.maxByOrNull { it.second.versionCode }
            kotlinx.coroutines.delay(30_000)
        }
    }
    val peer = given ?: found
    var message by remember { mutableStateOf<String?>(null) }
    var release by remember { mutableStateOf<Updater.Release?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun downloadAndInstall(url: String) {
        if (!Updater.canInstall(context)) {
            message = "Allow ${Brand.APP_NAME} to install updates, then try again."
            Updater.openInstallPermissionSettings(context)
            return
        }
        busy = true
        progress = 0f
        scope.launch {
            try {
                val f = Updater.download(context, url) { p -> progress = p }
                Updater.install(context, f)
                message = null
            } catch (e: Exception) {
                message = "Download failed (${e.message ?: e.javaClass.simpleName})."
            } finally {
                busy = false
                progress = null
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Installed: ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
        if (peer == null) Text(if (party != null) "No phone in this party has a newer version." else "In a watch party, phones can update from each other, no internet needed.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = !busy,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.weight(1f).height(40.dp),
                onClick = {
                    busy = true
                    message = "Checking GitHub…"
                    io.github.amruthwo.slackr.share.Net.blocked(context)?.let { message = it; busy = false; return@OutlinedButton }
                    scope.launch {
                        try {
                            release = Updater.checkGitHub()
                            message = if (release == null) "You're up to date." else null
                        } catch (e: Exception) {
                            message = "Couldn't reach GitHub. Updating from a nearby phone works without internet."
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { FitText("Check GitHub") }
            if (peer != null) {
                Button(
                    enabled = !busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f).height(40.dp),
                    onClick = { downloadAndInstall(Updater.peerApkUrl(peer.first)) },
                ) { FitText("Update from nearby (${peer.second.versionName})") }
            }
        }
        release?.let { r ->
            Text("Version ${r.version} is available.", style = MaterialTheme.typography.titleSmall)
            if (r.notes.isNotBlank()) Text(r.notes.take(600), style = MaterialTheme.typography.bodySmall)
            Button(
                enabled = !busy,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().height(40.dp),
                onClick = { downloadAndInstall(r.apkUrl) },
            ) { FitText("Download and install") }
        }
        progress?.let { LinearWavyProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
