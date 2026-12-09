// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.amruthwo.slackr.Prefs
import io.github.amruthwo.slackr.core.CmdAction
import io.github.amruthwo.slackr.core.Compat
import io.github.amruthwo.slackr.core.Item
import io.github.amruthwo.slackr.core.Member
import io.github.amruthwo.slackr.core.PlaybackState
import io.github.amruthwo.slackr.core.PlaylistState
import io.github.amruthwo.slackr.core.party.LinkStatus
import io.github.amruthwo.slackr.core.party.Party
import io.github.amruthwo.slackr.party.Converter
import io.github.amruthwo.slackr.party.LocalMedia
import io.github.amruthwo.slackr.party.Parties
import io.github.amruthwo.slackr.party.PartyPermissions
import io.github.amruthwo.slackr.player.SyncedPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

/** The watch party: the video on top (or left), Up next and People below (or right). */
@Composable
fun PartyScreen(party: Party, onLeft: () -> Unit, onSettings: () -> Unit = {}) {
    val context = LocalContext.current
    val mesh by party.mesh.collectAsState()
    val status by party.status.collectAsState()
    val problem by party.problem.collectAsState()
    val roster by party.roster.collectAsState()
    var inviting by rememberSaveable { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    fun leave() { Parties.leave(context); onLeft() }

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { TopBarLogo() },
            title = {
                Column {
                    FitText(mesh?.name ?: "Watch party", textAlign = TextAlign.Start, style = MaterialTheme.typography.titleLarge)
                    val who = "${roster.size} ${if (roster.size == 1) "person" else "people"}"
                    Text(
                        when (status) {
                            LinkStatus.CONNECTED -> "Live · $who"
                            LinkStatus.CONNECTING -> "Joining…"
                            LinkStatus.RECONNECTING -> "Lost the host. Trying again…"
                            LinkStatus.REFUSED -> "Couldn't join"
                            LinkStatus.STOPPED -> "Ended"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status == LinkStatus.CONNECTED) LocalSemantic.current.live else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            actions = {
                IconButton(onClick = { inviting = true }) { Icon(Glyphs.Qr, "Invite people") }
                IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Settings") }
                IconButton(onClick = { if (party.isHost && roster.size > 1) confirmLeave = true else leave() }) {
                    Icon(Glyphs.Leave, if (party.isHost) "End the party" else "Leave")
                }
            },
        )
    }) { pad ->
        if (status == LinkStatus.REFUSED) {
            Column(Modifier.fillMaxSize().padding(pad).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Couldn't join", style = MaterialTheme.typography.headlineSmall)
                Text(problem ?: "The host didn't let this phone join.", textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 12.dp))
                Button(onClick = ::leave, shapes = ButtonDefaults.shapes(), modifier = Modifier.height(48.dp)) { FitText("Back") }
            }
            return@Scaffold
        }
        var netOk by remember { mutableStateOf(PartyPermissions.hasLocalNetwork(context)) }
        val askNet = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            netOk = ok
            if (!ok) context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)))
        }
        LaunchedEffect(Unit) { if (!netOk) askNet.launch(PartyPermissions.LOCAL_NETWORK) }
        androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
            netOk = PartyPermissions.hasLocalNetwork(context)
            onPauseOrDispose {}
        }
        Column(Modifier.fillMaxSize().padding(pad)) {
        if (!netOk) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Allow \"Nearby devices\" so the other phones can reach this one.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                    TextButton(onClick = { askNet.launch(PartyPermissions.LOCAL_NETWORK) }) { Text("Allow") }
                }
            }
        }
        Box(Modifier.weight(1f)) {
        if (landscape) {
            // The panel gets a third of the width, but never less than fits a row (title, Play now, menu).
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                val panel = maxOf(340.dp, maxWidth * 0.32f)
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color.Black), contentAlignment = Alignment.Center) { Stage(party) }
                    Panel(party, Modifier.width(panel).fillMaxHeight())
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) { Stage(party) }
                Panel(party, Modifier.weight(1f).fillMaxWidth())
            }
        }
        }
        }
    }

    if (inviting) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { inviting = false }, sheetState = sheet) { InviteSheet() }
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("End the party?") },
            text = { Text("This phone is the host: the party stops for everyone.") },
            confirmButton = { TextButton(onClick = { confirmLeave = false; leave() }) { Text("End it") } },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Keep going") } },
        )
    }
}

// ------------------------------------------------------------------ video and controls

@Composable
private fun Stage(party: Party) {
    val player = Parties.player
    val state by party.state.collectAsState()
    val playlist by party.playlist.collectAsState()
    val status by party.status.collectAsState()
    val size by (player?.videoSize ?: remember { kotlinx.coroutines.flow.MutableStateFlow(androidx.media3.common.VideoSize.UNKNOWN) }).collectAsState()
    var controls by remember { mutableStateOf(true) }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val showStats by Prefs.showStats.collectAsState()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    LaunchedEffect(lastTouch, state.playing) {
        if (state.playing) { delay(3_000); controls = false } else controls = true
    }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            // A tap shows or hides the controls; holding the video for 5 seconds shows or hides the stats.
            awaitEachGesture {
                awaitFirstDown()
                val result = withTimeoutOrNull(5_000) { if (waitForUpOrCancellation() != null) 1 else 0 }
                when (result) {
                    null -> {
                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        Prefs.setShowStats(!Prefs.showStats.value)
                        do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed })
                    }
                    1 -> { controls = !controls; lastTouch = System.currentTimeMillis() }
                    else -> {}
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        val aspect = if (size.width > 0 && size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 16f / 9f
        if (state.itemId != null && player == null) {
            // No player (screenshot tests): the thumbnail stands in for the video.
            thumbCache.get(state.contentHash ?: "")?.let {
                Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
        }
        if (state.itemId != null && player != null) {
            AndroidView(
                factory = { SurfaceView(it).also(player.exo::setVideoSurfaceView) },
                onRelease = { player.exo.clearVideoSurfaceView(it) },
                modifier = Modifier.aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 16f / 9f),
            )
        }
        val msg = when {
            status != LinkStatus.CONNECTED -> null
            state.itemId == null && playlist.items.isEmpty() -> "Nothing queued yet. Tap Add videos below."
            state.itemId == null -> "Nothing playing. Pick something from Up next."
            else -> null
        }
        if (status == LinkStatus.CONNECTING || status == LinkStatus.RECONNECTING || state.waiting) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LoadingIndicator()
                Text(if (state.waiting) "Getting everyone ready…" else "Connecting…", color = Color.White)
            }
        }
        msg?.let { Text(it, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp)) }

        AnimatedVisibility(controls && state.itemId != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Controls(party, state, playlist, onTouch = { lastTouch = System.currentTimeMillis() })
        }
        if (showStats && player != null) StatsOverlay(party, player.stats.collectAsState().value, Modifier.align(Alignment.TopStart).padding(8.dp))
    }
}

@Composable
private fun Controls(party: Party, s: PlaybackState, playlist: PlaylistState, onTouch: () -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val pos by produceState(0L, s) {
        while (true) { value = party.meshNow()?.let(s::positionAt) ?: s.anchorPositionMs; delay(250) }
    }
    val playing = s.playing || s.waiting
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f)))) {
        // One row along the bottom: previous, play/pause, next, then the time and the seek bar.
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            val white = IconButtonDefaults.iconButtonColors(contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = 0.35f))
            IconButton(onClick = { onTouch(); Parties.command(CmdAction.PREVIOUS) }, colors = white, modifier = Modifier.size(36.dp)) {
                Icon(Glyphs.Previous, "Previous", Modifier.size(22.dp))
            }
            FilledIconButton(
                onClick = { onTouch(); Parties.command(if (playing) CmdAction.PAUSE else CmdAction.PLAY) },
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White.copy(alpha = 0.22f), contentColor = Color.White),
                modifier = Modifier.size(40.dp),
            ) { Icon(if (playing) Glyphs.Pause else Glyphs.Play, if (playing) "Pause" else "Play", Modifier.size(24.dp)) }
            IconButton(
                onClick = { onTouch(); Parties.command(CmdAction.NEXT) }, colors = white, modifier = Modifier.size(36.dp),
                enabled = playlist.currentIndex < playlist.items.size - 1 || playlist.loop,
            ) { Icon(Glyphs.Next, "Next", Modifier.size(22.dp)) }
            val shown = dragging?.let { (it * s.durationMs).toLong() } ?: pos
            Text(fmt(shown), color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
            Slider(
                value = dragging ?: if (s.durationMs > 0) (pos.toFloat() / s.durationMs).coerceIn(0f, 1f) else 0f,
                onValueChange = { dragging = it; onTouch() },
                onValueChangeFinished = { dragging?.let { Parties.command(CmdAction.SEEK, positionMs = (it * s.durationMs).toLong()) }; dragging = null },
                colors = SliderDefaults.colors(thumbColor = BrandColors.Blue, activeTrackColor = BrandColors.Blue, inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text(fmt(s.durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 8.dp))
        }
    }
}

private fun fmt(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

// ------------------------------------------------------------------ stats for nerds

@Composable
internal fun StatsOverlay(party: Party, st: SyncedPlayer.Stats, modifier: Modifier) {
    val state by party.state.collectAsState()
    val playlist by party.playlist.collectAsState()
    val roster by party.roster.collectAsState()
    val clock = remember(st) { party.clockInfo() }
    val item = playlist.items.firstOrNull { it.itemId == state.itemId }
    val good = LocalSemantic.current.live
    val warn = BrandColors.Yellow
    val bad = BrandColors.Red
    fun color(v: Double) = when { abs(v) <= 20 -> good; abs(v) <= 80 -> warn; else -> bad }
    val host = roster.firstOrNull { it.isHost }?.profile?.name
    val source = item?.sources?.firstNotNullOfOrNull { id -> roster.firstOrNull { it.profile.nodeId == id }?.profile?.name } ?: item?.contributor?.name
    val route = when {
        party.isHost && source != null && source != host -> "you → $source (source)"
        party.isHost -> "you (source)"
        source != null && source != host -> "you → $host → $source (source)"
        else -> "you → ${host ?: "host"} (source)"
    }
    // Compact, so it fits over a phone's 16:9 video: four short lines and a sparkline.
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 8.dp, vertical = 6.dp)
            .widthIn(max = 340.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        val mono = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, color = Color.White, fontSize = 10.sp, lineHeight = 12.sp)
        val offset = clock.offsetNs / 1e6
        val clockText = if (party.isHost) "clock: this phone keeps time" else
            "clock ${if (abs(offset) > 10_000) "%+.3f s".format(offset / 1000) else "%+.1f ms".format(offset)} · rtt ${if (clock.ready) "%.1f".format(clock.bestRttNs / 1e6) else "—"} ms"
        Text("$clockText · hops ${if (party.isHost) 0 else 1} · epoch ${state.epoch}", style = mono, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("sync ", style = mono)
            Text("%+.0f ms".format(st.syncErrorMs), style = mono.copy(color = color(st.syncErrorMs), fontWeight = FontWeight.Bold))
            Text(" · %.2f× · buf %.1f s ".format(st.speed, st.bufferAheadMs / 1000.0), style = mono, maxLines = 1)
            Canvas(Modifier.weight(1f).height(16.dp)) {
                drawLine(Color.White.copy(alpha = 0.25f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2))
                val path = Path()
                var started = false
                st.history.forEachIndexed { i, v ->
                    if (v == null) { started = false; return@forEachIndexed }
                    val x = size.width * i / 49f
                    val y = size.height / 2 - (v / 100).coerceIn(-1.0, 1.0).toFloat() * (size.height / 2 - 1)
                    if (started) path.lineTo(x, y) else { path.moveTo(x, y); started = true }
                }
                drawPath(path, Color(0xFF7FD0FF), style = Stroke(1.5f))
            }
        }
        val bitrate = if (item != null && item.durationMs > 0) "%.1f Mbps".format(item.sizeBytes * 8.0 / item.durationMs / 1000) else "—"
        Text("${if (st.width > 0) "${st.width}×${st.height}" else "—"} ${item?.videoCodec?.removePrefix("video/") ?: ""} $bitrate · drop ${st.droppedFrames} · " +
            "lat ${"%.0f".format(st.seekLatencyMs)}/${"%.0f".format(st.startLatencyMs)} ms", style = mono, maxLines = 1)
        Text("route $route", style = mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ------------------------------------------------------------------ Up next and People

@Composable
private fun Panel(party: Party, modifier: Modifier) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier) {
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(tab == 0, onClick = { tab = 0 }, text = { Text("Up next") })
            Tab(tab == 1, onClick = { tab = 1 }, text = { Text("People") })
        }
        if (tab == 0) UpNext(party) else People(party)
    }
}

@Composable
private fun UpNext(party: Party) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playlist by party.playlist.collectAsState()
    val roster by party.roster.collectAsState()
    val me by party.me.collectAsState()
    val jobs by Converter.jobs.collectAsState()
    var reading by remember { mutableIntStateOf(0) }
    val needsChoice = remember { mutableStateListOf<LocalMedia.Probed>() }
    var failed by remember { mutableStateOf<String?>(null) }

    // "Do the same for the rest": a choice that applies to the rest of this batch (a folder, say).
    var batchChoice by remember { mutableStateOf<CompatChoice?>(null) }
    fun apply(p: LocalMedia.Probed, c: CompatChoice) = if (c.convert) Parties.convertAndAdd(context, p, c.small) else Parties.add(p)

    fun take(uris: List<Uri>) {
        uris.forEach { LocalMedia.keepAccess(context, it) }
        batchChoice = null
        reading += uris.size
        scope.launch {
            for (u in uris) {
                runCatching { LocalMedia.probe(context, u) }
                    .onSuccess { p ->
                        val c = batchChoice
                        when {
                            p.issues.isEmpty() -> Parties.add(p)
                            c != null -> apply(p, c)
                            else -> needsChoice += p
                        }
                    }
                    .onFailure { failed = "Couldn't read one of those videos." }
                reading--
            }
        }
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { take(it) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            runCatching { context.contentResolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            take(withContext(Dispatchers.IO) { videosIn(context, tree) })
        }
    }

    // Dragging by a row's handle reorders a local copy; the move goes to the sequencer when the finger lifts.
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    var order by remember { mutableStateOf(playlist.items) }
    val shown = if (dragId != null) order else playlist.items
    val spacing = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.toPx() }
    fun dragBy(dy: Float) {
        val id = dragId ?: return
        dragDy += dy
        val info = listState.layoutInfo
        // Near the top or bottom edge: scroll, keeping the row under the finger.
        val me = info.visibleItemsInfo.firstOrNull { it.key == id }
        if (me != null) {
            val top = me.offset + dragDy
            val edge = 80f
            val scroll = when {
                top < info.viewportStartOffset + edge -> -24f
                top + me.size > info.viewportEndOffset - edge -> 24f
                else -> 0f
            }
            if (scroll != 0f) dragDy += listState.dispatchRawDelta(scroll)
        }
        while (true) {
            val i = order.indexOfFirst { it.itemId == id }
            val size = info.visibleItemsInfo.firstOrNull { it.key == id }?.size?.toFloat() ?: return
            val half = (size + spacing) / 2
            when {
                dragDy > half && i < order.size - 1 -> { order = order.toMutableList().apply { add(i + 1, removeAt(i)) }; dragDy -= size + spacing }
                dragDy < -half && i > 0 -> { order = order.toMutableList().apply { add(i - 1, removeAt(i)) }; dragDy += size + spacing }
                else -> return
            }
        }
    }
    val handle = RowHandle(
        start = { id -> order = playlist.items; dragId = id; dragDy = 0f },
        drag = ::dragBy,
        end = {
            val id = dragId
            if (id != null) {
                val to = order.indexOfFirst { it.itemId == id }
                if (to >= 0 && to != playlist.items.indexOfFirst { it.itemId == id }) Parties.command(CmdAction.MOVE, itemId = id, toIndex = to)
            }
            dragId = null; dragDy = 0f
        },
    )

    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { pickFiles.launch(arrayOf("video/*")) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(48.dp)) {
                    Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); FitText("Add videos")
                }
                OutlinedButton(onClick = { pickFolder.launch(null) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(48.dp)) {
                    Icon(Glyphs.Folder, null); Spacer(Modifier.width(6.dp)); FitText("Add a folder")
                }
            }
        }
        if (playlist.items.isNotEmpty()) item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${playlist.items.size} video${if (playlist.items.size == 1) "" else "s"}", style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                FilterChip(playlist.loop, onClick = { Parties.command(CmdAction.SET_LOOP, loop = !playlist.loop) }, label = { Text("Loop") })
                FilterChip(false, onClick = { Parties.command(CmdAction.SHUFFLE_REST) }, label = { Text("Shuffle the rest") })
            }
        }
        if (reading > 0) item { Progress("Reading ${if (reading == 1) "a video" else "$reading videos"}…", null) }
        items(jobs, key = { it.id }) { j ->
            when (j.status) {
                Converter.Status.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Couldn't convert ${j.title}: ${j.error}", color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    TextButton(onClick = { Converter.dismiss(j.id) }) { Text("OK") }
                }
                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        Progress(
                            when (j.status) { Converter.Status.WAITING -> "Waiting to convert ${j.title}"; Converter.Status.ADDING -> "Adding ${j.title}…"; else -> "Converting ${j.title} · ${j.progress}%" },
                            if (j.status == Converter.Status.CONVERTING) j.progress / 100f else null,
                        )
                    }
                    TextButton(onClick = { Converter.cancel(j.id) }) { Text("Cancel") }
                }
            }
        }
        if (playlist.items.isEmpty() && reading == 0 && jobs.isEmpty()) item {
            Text("Nothing queued yet. Anyone can add videos from their phone; they play from that phone, nothing is copied.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
        }
        items(shown, key = { it.itemId }) { item ->
            val i = playlist.items.indexOfFirst { it.itemId == item.itemId }
            val dragging = item.itemId == dragId
            Box(
                Modifier.zIndex(if (dragging) 1f else 0f).graphicsLayer {
                    translationY = if (dragging) dragDy else 0f
                    shadowElevation = if (dragging) 8.dp.toPx() else 0f
                }.then(if (dragging) Modifier else Modifier.animateItem()),
            ) { ItemRow(party, item, i, playlist, roster, me.nodeId, handle) }
        }
    }

    needsChoice.firstOrNull()?.let { p ->
        // How many more could still need a choice: the ones waiting, plus the ones still being read.
        CompatDialog(p, others = needsChoice.size - 1 + reading) { choice, forAll ->
            apply(p, choice)
            needsChoice.remove(p)
            if (forAll) {
                batchChoice = choice
                needsChoice.toList().forEach { apply(it, choice) }
                needsChoice.clear()
            }
        }
    }
    failed?.let { AlertDialog(onDismissRequest = { failed = null }, text = { Text(it) }, confirmButton = { TextButton(onClick = { failed = null }) { Text("OK") } }) }
}

/** What a row's drag handle reports to the list. */
private class RowHandle(val start: (String) -> Unit, val drag: (Float) -> Unit, val end: () -> Unit)

@Composable
private fun Progress(label: String, fraction: Float?) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (fraction == null) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        else LinearWavyProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    }
}

/** Every video directly in a picked folder (not its subfolders), by name. */
private fun videosIn(context: Context, tree: Uri): List<Uri> {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    val out = mutableListOf<Pair<String, Uri>>()
    context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
        while (c.moveToNext()) {
            if (c.getString(1)?.startsWith("video/") == true) out += c.getString(2) to DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
        }
    }
    return out.sortedBy { it.first.lowercase() }.map { it.second }
}

private data class CompatChoice(val convert: Boolean, val small: Boolean)

@Composable
private fun CompatDialog(p: LocalMedia.Probed, others: Int, onChoose: (CompatChoice, forAll: Boolean) -> Unit) {
    var small by remember { mutableStateOf(false) }
    var forAll by remember { mutableStateOf(true) }
    val everywhere = Compat.Issue.NOT_EVERYWHERE in p.issues
    AlertDialog(
        onDismissRequest = { onChoose(CompatChoice(convert = false, small = false), false) },
        title = { Text(if (everywhere) "Not everyone can play this" else "This one is big") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.item.title, fontWeight = FontWeight.Bold)
                Text(if (everywhere) "Some phones, iPhones or browsers can't play this kind of video (${p.item.container.substringAfter('/')}, ${p.item.videoCodec.substringAfter('/')})."
                    else "It's bigger than 720p, which is heavy on older phones and on the Wi-Fi.")
                Text("Converting makes a copy everyone can play (720p MP4). Your original isn't touched. It takes a few minutes on this phone.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { small = !small }) {
                    Checkbox(small, onCheckedChange = { small = it })
                    Text("Smaller (480p), for lots of people or a slow hotspot")
                }
                if (others > 0) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { forAll = !forAll }) {
                    Checkbox(forAll, onCheckedChange = { forAll = it })
                    Text("Do the same for the rest of these videos")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(CompatChoice(true, small), forAll && others > 0) }) { Text("Convert for everyone") } },
        dismissButton = { TextButton(onClick = { onChoose(CompatChoice(false, false), forAll && others > 0) }) { Text("Add as is") } },
    )
}

@Composable
private fun ItemRow(party: Party, item: Item, index: Int, playlist: PlaylistState, roster: List<Member>, myId: String, handle: RowHandle) {
    val current = index == playlist.currentIndex
    val gone = item.itemId in playlist.unavailable
    val by = if (item.contributor.nodeId == myId) "you" else roster.firstOrNull { it.profile.nodeId == item.contributor.nodeId }?.profile?.name ?: item.contributor.name
    // Swipe left to remove, right to play next (the row springs back). Tap to play now.
    val scope = rememberCoroutineScope()
    val swipe = androidx.compose.material3.rememberSwipeToDismissBoxState()
    val canPlayNext = !current && !gone && index != playlist.currentIndex + 1
    androidx.compose.material3.SwipeToDismissBox(
        swipe,
        enableDismissFromStartToEnd = canPlayNext,
        onDismiss = { dir ->
            if (dir == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart) {
                Parties.command(CmdAction.REMOVE, itemId = item.itemId)
            } else {
                Parties.command(CmdAction.MOVE, itemId = item.itemId,
                    toIndex = if (index > playlist.currentIndex) playlist.currentIndex + 1 else playlist.currentIndex)
                scope.launch { swipe.reset() }
            }
        },
        backgroundContent = {
            val next = swipe.dismissDirection == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd
            val bg = if (next) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
            val fg = if (next) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(bg).padding(horizontal = 20.dp),
                contentAlignment = if (next) Alignment.CenterStart else Alignment.CenterEnd) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (next) { Icon(Glyphs.Next, null, tint = fg); Spacer(Modifier.width(8.dp)); Text("Play next", color = fg, style = MaterialTheme.typography.labelLarge) }
                    else { Text("Remove", color = fg, style = MaterialTheme.typography.labelLarge); Spacer(Modifier.width(8.dp)); Icon(Glyphs.Remove, null, tint = fg) }
                }
            }
        },
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
            // Tap a video to play it now.
            onClick = { if (!current && !gone) Parties.command(CmdAction.PLAY_NOW, itemId = item.itemId) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(vertical = 6.dp).padding(end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp, 56.dp).pointerInput(item.itemId) {
                        detectDragGestures(
                            onDragStart = { handle.start(item.itemId) },
                            onDrag = { change, amount -> change.consume(); handle.drag(amount.y) },
                            onDragEnd = { handle.end() },
                            onDragCancel = { handle.end() },
                        )
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(Glyphs.DragHandle, "Drag to reorder", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                Thumb(party, item, Modifier.width(96.dp).aspectRatio(16f / 9f))
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (gone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    Text(
                        when { current -> "Now playing"; gone -> "Unavailable: whoever added it left"; else -> "Added by $by" },
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (current) LocalSemantic.current.live else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

internal val thumbCache = android.util.LruCache<String, Bitmap>(64)

@Composable
private fun Thumb(party: Party, item: Item, modifier: Modifier) {
    val bmp by produceState(thumbCache.get(item.contentHash), item.contentHash) {
        if (value != null) return@produceState
        val url = party.mediaUrl(item.contentHash)?.replace("/media/", "/thumb/") ?: return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 5_000; c.readTimeout = 10_000
                c.inputStream.use { BitmapFactory.decodeStream(it) }.also { thumbCache.put(item.contentHash, it) }
            }.getOrNull()
        }
    }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        bmp?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Text(fmt(item.durationMs), color = Color.White, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp))
    }
}

@Composable
private fun People(party: Party) {
    val roster by party.roster.collectAsState()
    val me by party.me.collectAsState()
    val dark = LocalSemantic.current.dark
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(roster, key = { it.profile.nodeId }) { m ->
            val p = m.profile
            val photo = if (p.nodeId == me.nodeId) rememberMyPhoto(p.photoHash) else null
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(p.emoji, p.color, photo, 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val tags = listOfNotNull("host".takeIf { m.isHost }, "you".takeIf { p.nodeId == me.nodeId }, "browser".takeIf { p.isWeb })
                    if (tags.isNotEmpty()) Text(tags.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val st = m.stats
                val live = LocalSemantic.current.live
                val (label, color) = when {
                    m.isHost -> "timekeeper" to live
                    st == null -> "" to Color.Transparent
                    !st.watching -> "not watching" to MaterialTheme.colorScheme.onSurfaceVariant
                    st.buffering -> "loading" to BrandColors.Yellow
                    abs(st.syncErrorMs) <= 20 -> "in sync" to live
                    else -> "%+.0f ms".format(st.syncErrorMs) to (if (dark) BrandColors.Yellow else Color(0xFF8A6200))
                }
                if (label.isNotEmpty()) Text(label, color = color, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.background(color.copy(alpha = 0.12f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp))
            }
        }
    }
}
