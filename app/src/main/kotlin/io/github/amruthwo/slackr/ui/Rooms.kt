// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amruthwo.slackr.core.Mesh
import io.github.amruthwo.slackr.core.Profile
import io.github.amruthwo.slackr.party.Hotspot
import io.github.amruthwo.slackr.party.Parties
import io.github.amruthwo.slackr.party.PartyPermissions
import java.text.DateFormat
import java.util.Date

/**
 * Rooms this phone hosted or joined. Reopening one keeps its key, name and hotspot, so everyone's phone and
 * home-screen web app reconnects without scanning again; it comes back with its playlist, bookmarks and chat.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun YourRooms(me: Profile, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val rooms by Parties.rooms.collectAsState()
    LaunchedEffect(Unit) { Parties.refreshRooms() }
    var pending by remember { mutableStateOf<Mesh?>(null) }
    var forgetting by remember { mutableStateOf<Mesh?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    // Looks for the party nearby first (it may still be going without this phone), then reopens or rejoins.
    var looking by remember { mutableStateOf<String?>(null) }
    fun open(m: Mesh) {
        if (looking != null) return
        Parties.open(context, m) { on -> looking = if (on) m.meshId else null }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val m = pending ?: return@rememberLauncherForActivityResult
        pending = null
        if (!PartyPermissions.hasLocalNetwork(context)) problem = "Allow \"Nearby devices\" so the other phones can reach this one."
        else if (m.ownerNodeId == me.nodeId && m.wifi != null && !Hotspot.hasPermission(context)) problem = "Allow \"Nearby devices\" to make the hotspot."
        else open(m)
    }
    if (rooms.isEmpty()) return
    Column(modifier) { TileCard("Your rooms") {
        Text("Reopen one and everyone reconnects, no QR code needed. Hold one to forget it.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        rooms.take(8).forEach { m ->
            val mine = m.ownerNodeId == me.nodeId
            val whenText = remember(m.lastUsed) {
                val t = maxOf(m.lastUsed, m.created)
                if (t <= 0) "" else " · " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(t))
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(
                    onClick = {
                        problem = null
                        val perms = PartyPermissions.needed(context, hotspot = mine && m.wifi != null)
                        if (perms.isEmpty()) open(m) else { pending = m; ask.launch(perms.toTypedArray()) }
                    },
                    onLongClick = { forgetting = m },
                ).padding(vertical = 10.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(m.name.ifBlank { "A watch party" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text((if (m.handedTo != null) "${m.handedTo!!.name} took over" else if (mine) (if (m.wifi != null) "Your hotspot" else "On your Wi-Fi") else "Joined") + whenText,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (looking == m.meshId) Text("Looking nearby…", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                else Text(if (mine && m.handedTo == null) "Reopen" else "Rejoin", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
        }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    } }
    forgetting?.let { m ->
        AlertDialog(
            onDismissRequest = { forgetting = null },
            title = { Text("Forget ${m.name.ifBlank { "this room" }}?") },
            text = { Text(if (m.ownerNodeId == me.nodeId) "Its playlist, bookmarks and chat are deleted from this phone. People who joined it can't reconnect to it any more." else "This phone won't remember how to rejoin it.") },
            confirmButton = { TextButton(onClick = { Parties.forget(context, m.meshId); forgetting = null }) { Text("Forget", color = LocalSemantic.current.mod) } },
            dismissButton = { TextButton(onClick = { forgetting = null }) { Text("Keep") } },
        )
    }
}
