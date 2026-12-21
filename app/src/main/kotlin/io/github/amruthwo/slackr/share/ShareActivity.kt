// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amruthwo.slackr.Prefs
import io.github.amruthwo.slackr.party.Parties
import io.github.amruthwo.slackr.ui.FitText
import io.github.amruthwo.slackr.ui.Glyphs
import io.github.amruthwo.slackr.ui.SlackrTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * What appears when a link or a file is shared to Slackr (or a link is pasted in the Library): a sheet over the app it
 * came from. A link shows what it is and downloads in the background (full build); files are kept in the folders chosen in
 * Settings (Movies/Slackr and Music/Slackr at first). Either way they go in the Library, and in Up next when you're in a party.
 */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val incoming = parse(intent)
        setContent {
            val mode by Prefs.themeMode.collectAsState()
            SlackrTheme(mode) { ShareSheet(incoming, onClose = ::finish) }
        }
    }

    sealed interface Incoming {
        data class Link(val url: String) : Incoming
        data class Files(val uris: List<Uri>) : Incoming
        data object Nothing : Incoming
    }

    companion object {
        @Suppress("DEPRECATION")
        fun parse(intent: Intent): Incoming {
            val files = when (intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
                Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                else -> emptyList()
            }
            if (files.isNotEmpty()) return Incoming.Files(files)
            val url = LinkResolver.firstUrl(intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getStringExtra(Intent.EXTRA_SUBJECT))
            return url?.let { Incoming.Link(it) } ?: Incoming.Nothing
        }

        /** Opens the sheet for a link pasted in the app. */
        fun forLink(context: Context, url: String) = Intent(context, ShareActivity::class.java)
            .setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
    }
}

private sealed interface Preview {
    data object Loading : Preview
    data class Ready(val info: YtDlp.Preview) : Preview
    data class Failed(val reason: String, val signIn: Site?) : Preview
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(incoming: ShareActivity.Incoming, onClose: () -> Unit) {
    val sheet = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (incoming) {
                is ShareActivity.Incoming.Link -> LinkSheet(incoming.url, onClose)
                is ShareActivity.Incoming.Files -> FilesSheet(incoming.uris, onClose)
                ShareActivity.Incoming.Nothing -> {
                    Text("Nothing to add", style = MaterialTheme.typography.titleLarge)
                    Text("Share a video, a sound file or a link to Slackr.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = onClose, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("OK") }
                }
            }
        }
    }
}

private val inParty get() = Parties.party.value != null

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LinkSheet(url: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var quality by remember { mutableStateOf(Downloads.Quality.HD) }
    var preview by remember { mutableStateOf<Preview>(Preview.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        if (!YtDlp.available) { preview = Preview.Failed("Link downloads are in the full version of Slackr, from GitHub.", null); return@LaunchedEffect }
        if (!io.github.amruthwo.slackr.Prefs.online.value) { preview = Preview.Failed("Online features are off. Turn them on in Settings, Online, to download from links.", null); return@LaunchedEffect }
        preview = Preview.Loading
        preview = runCatching { YtDlp.info(context, url, 720) }.fold(
            { Preview.Ready(it) },
            { e ->
                val msg = e.message.orEmpty()
                val site = Site.forUrl(url)
                val reason = msg.lines().lastOrNull { it.contains("ERROR", true) }?.substringAfter("ERROR:")?.trim()?.take(200)
                    ?: msg.take(200).ifBlank { "Couldn't read that link." }
                Preview.Failed(reason, site?.takeIf { SiteCookies.isAuthError(msg) && !SiteCookies.isSignedIn(it) })
            },
        )
    }
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { attempt++ }

    Text("Download to Slackr", style = MaterialTheme.typography.titleLarge)
    when (val p = preview) {
        Preview.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
            LoadingIndicator(Modifier.size(40.dp))
            Column(Modifier.padding(start = 12.dp)) {
                Text("Looking at the link…", style = MaterialTheme.typography.bodyLarge)
                Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        is Preview.Ready -> LinkCard(p.info)
        is Preview.Failed -> {
            Text(p.reason, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            if (p.signIn != null) OutlinedButton(onClick = { signIn.launch(SiteLoginActivity.intent(context, p.signIn)) },
                modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Sign in to ${p.signIn.label}") }
            else if (YtDlp.available) OutlinedButton(onClick = { attempt++ }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Try again") }
        }
    }
    if (YtDlp.available) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val all = Downloads.Quality.entries
            all.forEachIndexed { i, q ->
                SegmentedButton(selected = q == quality, onClick = { quality = q }, shape = SegmentedButtonDefaults.itemShape(i, all.size), label = {
                    FitText(q.short)
                })
            }
        }
        Text(quality.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (inParty) OutlinedButton(
        onClick = {
            DownloadWorker.enqueue(context, url, (preview as? Preview.Ready)?.info?.title, quality, toParty = true, keep = false)
            Toast.makeText(context, "Getting it for the party. It's added to Up next when it's ready.", Toast.LENGTH_SHORT).show()
            scope.launch { onClose() }
        },
        enabled = preview is Preview.Ready,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) { FitText("Just play it in this party") }
    if (inParty) Text("Not kept: it isn't added to your Library and is deleted when the party ends.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Button(
        onClick = {
            val title = (preview as? Preview.Ready)?.info?.title
            DownloadWorker.enqueue(context, url, title, quality, toParty = true)
            Toast.makeText(context, "Downloading. You'll get a notification when it's done.", Toast.LENGTH_SHORT).show()
            scope.launch { onClose() }
        },
        enabled = preview is Preview.Ready,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) { FitText(if (inParty) "Download and add to Up next" else "Download to your Library") }
}

@Composable
private fun LinkCard(info: YtDlp.Preview) {
    val thumb by produceState<Bitmap?>(null, info.thumbnail) {
        val u = info.thumbnail ?: return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val c = URL(u).openConnection() as HttpURLConnection
                c.connectTimeout = 8_000; c.readTimeout = 8_000
                c.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(120.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center) {
            thumb?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize()) }
                ?: Icon(Glyphs.Library, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(info.title ?: "Untitled", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(info.uploader, info.durationSec.takeIf { it > 0 }?.let { s -> if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) })
            if (sub.isNotEmpty()) Text(sub.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FilesSheet(uris: List<Uri>, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copying by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    Text(if (uris.size == 1) "Add to Slackr" else "Add ${uris.size} files to Slackr", style = MaterialTheme.typography.titleLarge)
    Text("A copy goes in ${Saved.folder(false)} (sound in ${Saved.folder(true)}) and your Library" + if (inParty) ", and in Up next for the party." else ".",
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    failed?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (copying) Row(verticalAlignment = Alignment.CenterVertically) {
        LoadingIndicator(Modifier.size(40.dp)); Text("Copying…", modifier = Modifier.padding(start = 12.dp))
    }
    Button(
        onClick = {
            copying = true
            scope.launch {
                val kept = uris.mapNotNull { u -> runCatching { Saved.storeShared(context, u) }.onFailure { failed = "Couldn't copy one of those: ${it.message}" }.getOrNull() }
                if (kept.isNotEmpty()) Saved.keep(context, kept, toParty = true)
                copying = false
                if (kept.size == uris.size) {
                    Toast.makeText(context, if (inParty) "Added to Up next" else "Added to your Library", Toast.LENGTH_SHORT).show()
                    onClose()
                }
            }
        },
        enabled = !copying,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) { FitText(if (inParty) "Add to Up next" else "Add to your Library") }
}
