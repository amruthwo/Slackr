// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.amruthwo.slackr.core.Invite
import io.github.amruthwo.slackr.party.Parties
import io.github.amruthwo.slackr.party.PartyPermissions

/** "Join one": scan the host's code, pick a party heard on this Wi-Fi, or type the host's address. */
@Composable
fun JoinScreen(onBack: () -> Unit, onJoined: () -> Unit) {
    val context = LocalContext.current
    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    var hint by remember { mutableStateOf<String?>(null) }
    var typed by rememberSaveable { mutableStateOf("") }
    val nearby by Parties.nearby.collectAsState()
    DisposableEffect(Unit) {
        Parties.startLooking()
        onDispose { Parties.stopLooking() }
    }
    var pending by remember { mutableStateOf<Invite?>(null) }
    var asking by remember { mutableStateOf<io.github.amruthwo.slackr.core.net.FoundParty?>(null) }
    val askNet = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Join either way: if "Nearby devices" was refused, the party screen explains and offers to ask again.
        pending?.let { Parties.join(context, it); onJoined() }
        pending = null
    }
    fun join(invite: Invite) {
        if (pending != null) return
        val perms = PartyPermissions.needed(context, hotspot = false)
        if (perms.isEmpty()) { Parties.join(context, invite); onJoined() } else { pending = invite; askNet.launch(perms.toTypedArray()) }
    }

    asking?.let { f -> AskToJoinDialog(f, onJoined = onJoined, onClose = { asking = null }) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Join a watch party") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
        )
    }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (hasCamera) {
                    QrScanner(onResult = { text ->
                        val inv = Invite.parse(text)
                        if (inv != null) join(inv)
                        else if (text.startsWith("WIFI:")) hint = "That's the Wi-Fi code. Scan the other one, the party code."
                        else hint = "That code isn't a watch party invitation."
                    }, Modifier.fillMaxSize())
                } else {
                    Card(Modifier.fillMaxSize(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Scan the code on the host's screen", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                            Text("It joins the party and its Wi-Fi in one go.", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                            Button(onClick = { ask.launch(Manifest.permission.CAMERA) }, shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.padding(top = 16.dp).height(48.dp)) { FitText("Use the camera") }
                        }
                    }
                }
            }
            hint?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }

            if (nearby.isNotEmpty()) {
                TileCard("On this Wi-Fi") {
                    nearby.forEach { f ->
                        val b = f.beacon
                        // Parties are sealed with a key only the invite carries: rejoin one you've been to, else scan.
                        val key = remember(b.meshId) { Parties.knownKey(b.meshId) }
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                                if (key != null) join(Invite(b.meshId, meshKey = key, name = b.name, host = "${f.address}:${b.peerPort}"))
                                else asking = f
                            }.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(b.hostEmoji, style = MaterialTheme.typography.headlineSmall)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(b.name, style = MaterialTheme.typography.titleMedium)
                                Text("${b.hostName} · ${b.people} ${if (b.people == 1) "person" else "people"}",
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(if (key != null) "Rejoin" else "Ask to join", color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                    }
                }
            }

            TileCard("Or paste an invite link") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(typed, { typed = it.trim() }, placeholder = { Text("${io.github.amruthwo.slackr.core.Brand.URL_SCHEME}://join?…") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.weight(1f))
                    OutlinedButton(
                        onClick = { Invite.parse(typed)?.let(::join) ?: run { hint = "That isn't an invite link. Ask the host to share one from their invite screen." } },
                        enabled = typed.isNotBlank(), shapes = ButtonDefaults.shapes(), modifier = Modifier.height(48.dp),
                    ) { FitText("Join") }
                }
                Text("The host can send one with \"Share the link\" on their invite screen.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Knocking on a party without an invite: shows the two emoji to compare with the host's screen while they decide. */
@Composable
private fun AskToJoinDialog(f: io.github.amruthwo.slackr.core.net.FoundParty, onJoined: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var code by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val b = f.beacon
    DisposableEffect(f) {
        val cancel = Parties.askToJoin(context, f, onCode = { code = it }, onDone = { why -> if (why == null) { onClose(); onJoined() } else problem = why })
        onDispose { cancel() }
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = {},
        title = { Text(if (problem != null) "Not this time" else "Asking to join ${b.name}") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                when {
                    problem != null -> Text(problem!!)
                    code == null -> Text("Knocking…")
                    else -> {
                        Text("${b.hostName} sees your request. Check their screen shows the same two pictures:", textAlign = TextAlign.Center)
                        Text(code!!, style = MaterialTheme.typography.displayMedium)
                        Text("If they don't match, something's in between: tap Cancel.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text(if (problem != null) "OK" else "Cancel") } },
    )
}
