// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.amruthwo.slackr.core.Brand
import io.github.amruthwo.slackr.party.Hotspot
import io.github.amruthwo.slackr.party.Parties
import io.github.amruthwo.slackr.party.PartyPermissions

/** "Start a watch party": a name, and whether to make a hotspot or use the Wi-Fi this phone is on. */
@Composable
fun StartSheet(onStarted: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val onLan = remember { Parties.lanAddress() != null }
    var name by rememberSaveable { mutableStateOf("") }
    // A hotspot works anywhere (no router needed); this Wi-Fi is simpler when everyone's already on it.
    var hotspot by rememberSaveable { mutableStateOf(!onLan) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun go() {
        try {
            Parties.host(context, name.trim(), hotspot)
            onStarted()
        } catch (e: io.github.amruthwo.slackr.party.PartyBusyException) {
            problem = e.message
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (!PartyPermissions.hasLocalNetwork(context)) {
            problem = "${Brand.APP_NAME} needs \"Nearby devices\" so others can connect to this phone."
        } else if (hotspot && granted[Hotspot.permission()] == false && !Hotspot.hasPermission(context)) {
            problem = "${Brand.APP_NAME} needs \"Nearby devices\" to make a hotspot. Or use this Wi-Fi instead."
        } else go()
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Start a watch party", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            name, { name = it.take(40) }, label = { Text("Party name (optional)") }, singleLine = true,
            placeholder = { Text("Friday Films") }, modifier = Modifier.fillMaxWidth(),
        )
        Text("How will people connect?", style = MaterialTheme.typography.titleSmall)
        Choice(
            selected = hotspot, onClick = { hotspot = true; problem = null },
            title = "Make a hotspot",
            body = "Works anywhere, no internet needed. Everyone joins this phone's Wi-Fi by scanning a code.",
        )
        Choice(
            selected = !hotspot, onClick = { hotspot = false; problem = null }, enabled = onLan,
            title = "Use this Wi-Fi",
            body = if (onLan) "Everyone is on the same Wi-Fi as this phone (at home, say)." else "This phone isn't on Wi-Fi right now.",
        )
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Button(
            onClick = {
                val perms = PartyPermissions.needed(context, hotspot)
                if (perms.isEmpty()) go() else ask.launch(perms.toTypedArray())
            },
            shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().height(48.dp),
        ) { FitText("Start") }
    }
}

@Composable
private fun Choice(selected: Boolean, onClick: () -> Unit, title: String, body: String, enabled: Boolean = true) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected, onClick = null, enabled = enabled)
            Column(Modifier.padding(start = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
