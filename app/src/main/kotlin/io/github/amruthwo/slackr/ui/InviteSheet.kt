// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.amruthwo.slackr.core.Brand
import io.github.amruthwo.slackr.core.Invite
import io.github.amruthwo.slackr.core.WifiCredentials
import io.github.amruthwo.slackr.core.wifiQrText
import io.github.amruthwo.slackr.party.Hotspot
import io.github.amruthwo.slackr.party.Parties
import kotlinx.coroutines.delay

/**
 * How others join (SPEC §3.4): one code for phones with the app (it carries the Wi-Fi too), and for iPhones
 * and laptops the Wi-Fi code first, then the web code.
 */
@Composable
fun InviteSheet() {
    val invite by Parties.invite.collectAsState()
    val mesh by Parties.mesh.collectAsState()
    val hotspot by Hotspot.state.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) { Hotspot.refresh(); Parties.refreshInvite(); delay(3_000) }
    }
    val inv = invite ?: return
    val wifi: WifiCredentials? = mesh?.wifi ?: inv.ssid?.let { s -> inv.passphrase?.let { WifiCredentials(s, it) } }
    InviteContent(inv, wifi, hotspot.takeIf { mesh?.wifi != null }, tab, { tab = it })
}

/** The invite sheet's content, given everything it shows (so screenshot tests can draw it). */
@Composable
internal fun InviteContent(inv: Invite, wifi: WifiCredentials?, hotspot: Hotspot.State?, tab: Int, onTab: (Int) -> Unit) {
    val context = LocalContext.current
    val web = inv.webUrl()
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Invite people", style = MaterialTheme.typography.headlineSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(tab == 0, onClick = { onTab(0) }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { FitText("Android with the app") }
            SegmentedButton(tab == 1, onClick = { onTab(1) }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { FitText("iPhone, laptop") }
        }
        if (hotspot != null) HotspotStatus(hotspot)
        if (tab == 0) {
            Code(inv.toUri(), "Open ${Brand.APP_NAME}, tap Join one and scan this. It joins the ${if (wifi != null) "hotspot and the " else ""}party in one go.")
            OutlinedButton(
                onClick = {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, inv.toUri()), "Share the invitation"))
                },
                shapes = ButtonDefaults.shapes(), modifier = Modifier.height(48.dp),
            ) { FitText("Share the link") }
        } else {
            if (wifi != null) {
                Step(1, "Join the Wi-Fi: point the camera at this.")
                Code(wifiQrText(wifi), null)
                Text("Or join ${wifi.ssid} with the password ${wifi.passphrase}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Step(2, "Then scan this to open the party in the browser.")
            }
            if (web != null) {
                Code(web, if (wifi == null) "Point the camera at this (on the same Wi-Fi as this phone) to open the party in the browser." else null)
                Text(web.substringBefore('#'), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("This phone isn't on a network right now.", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("$n", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 2.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Code(text: String, caption: String?) {
    Box(Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1f).background(Color.White, RoundedCornerShape(20.dp)).padding(18.dp)) {
        QrCode(text, Modifier.fillMaxWidth().aspectRatio(1f))
    }
    caption?.let { Text(it, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun HotspotStatus(s: Hotspot.State) {
    val (text, color) = when (s) {
        Hotspot.State.Off -> "Hotspot off" to MaterialTheme.colorScheme.onSurfaceVariant
        Hotspot.State.Starting -> "Starting the hotspot…" to MaterialTheme.colorScheme.onSurfaceVariant
        is Hotspot.State.On -> "Hotspot on${if (s.band.isNotEmpty()) " · ${s.band}" else ""} · ${s.clients} connected" to LocalSemantic.current.live
        is Hotspot.State.Error -> s.message to MaterialTheme.colorScheme.error
    }
    Text(text, color = color, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
}
