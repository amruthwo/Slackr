// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.border
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.combinedClickable
import io.github.amruthwo.slackr.core.Cmd
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledIconButton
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
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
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
import androidx.compose.ui.draw.blur
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
    // Keep the screen on while a video plays or a game is on, so the phone doesn't sleep mid-scene or mid-question.
    val playing = party.state.collectAsState().value.playing
    val gameOn = party.game.collectAsState().value.running || party.play.collectAsState().value.running
    // Nothing on (a games night, or between videos): the stage folds into a slim bar and chat or the game gets the room.
    val idle = status == LinkStatus.CONNECTED && party.state.collectAsState().value.idle
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view, playing || gameOn) {
        view.keepScreenOn = playing || gameOn
        onDispose { view.keepScreenOn = false }
    }
    var inviting by rememberSaveable { mutableStateOf(false) }
    var rules by rememberSaveable { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    val perms = rememberPerms(party)
    val config = LocalConfiguration.current
    val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    // Landscape on a phone is full-screen video; a tablet keeps the side panel. Either can switch with the button.
    var fullPref by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val full = landscape && status != LinkStatus.REFUSED && !idle && (fullPref ?: (config.smallestScreenWidthDp < 600))
    // The chat bubble, put away by dragging it onto the ✕, comes back the next time full screen starts.
    var chatAway by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(full) { if (full) chatAway = false }
    // The full-screen button in portrait turns the video sideways; leaving full screen lets the phone turn freely again.
    val activity = context as? android.app.Activity
    var turned by rememberSaveable { mutableStateOf(false) }
    fun unturn() { if (turned) { activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED; turned = false } }
    LaunchedEffect(landscape) { if (!landscape) fullPref = null }
    // The panel's tab (Chat, Up next, Library, Games): starts on Up next while nothing's queued, else on Chat.
    var tab by rememberSaveable { mutableIntStateOf(if (party.playlist.value.items.isEmpty()) 1 else 0) }
    // Tabs visited before this one, most recent last (each at most once): Back goes to the last of them, and only
    // leaves the app once there's none. Set here, before the tabs themselves, so a tab's own Back (out of a Library
    // folder, back to the games list) comes first.
    var backTabs by rememberSaveable { mutableStateOf("") }
    fun goTab(t: Int) {
        if (t == tab) return
        backTabs = (backTabs.replace("$t", "").replace("$tab", "") + tab).takeLast(4)
        tab = t
    }
    androidx.activity.compose.BackHandler(enabled = backTabs.isNotEmpty()) {
        tab = backTabs.last().digitToInt()
        backTabs = backTabs.dropLast(1)
    }
    // The video's share of the screen when someone has dragged it, while watching and while playing a game.
    var watchSplit by rememberSaveable { mutableStateOf<Float?>(null) }
    var gamesSplit by rememberSaveable { mutableStateOf<Float?>(null) }
    // Landscape: the panel's share of the width, set by dragging the handle beside the video (one for games, one for the rest).
    var watchSide by rememberSaveable { mutableStateOf<Float?>(null) }
    var gamesSide by rememberSaveable { mutableStateOf<Float?>(null) }
    var resizing by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { unturn() } }
    fun exitFull() { fullPref = false; unturn() }
    fun enterFull() {
        fullPref = true
        if (!landscape) { activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; turned = true }
    }

    fun leave() { Parties.leave(context); onLeft() }
    val pip by io.github.amruthwo.slackr.party.Pip.active.collectAsState()
    // Someone asking to join: the host is asked wherever they are (video, full screen or nothing playing).
    if (!pip) (party as? io.github.amruthwo.slackr.core.party.PartyHost)?.let { LobbyPrompt(it) }

    if (pip) {
        // Picture-in-picture: just the video (and the live reactions), no controls.
        Box(Modifier.fillMaxSize().background(Color.Black)) { Stage(party, full = true, onFullScreen = null, pip = true) }
    } else if (full) {
        ImmersiveMode()
        androidx.activity.compose.BackHandler { exitFull() }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Stage(party, full = true, onFullScreen = ::exitFull)
            FullScreenOverlays(party, chatAway, onChatAway = { chatAway = true })
        }
    } else Scaffold(topBar = {
        TopAppBar(
            // Landscape: one slim line, so the video gets the height.
            expandedHeight = if (landscape) 48.dp else androidx.compose.material3.TopAppBarDefaults.TopAppBarExpandedHeight,
            navigationIcon = { TopBarLogo() },
            title = {
                if (landscape) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(mesh?.name ?: "Watch party", style = MaterialTheme.typography.titleMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text(if (status == LinkStatus.CONNECTED) "  · ${roster.size} here" + (if (perms.mode == io.github.amruthwo.slackr.core.PartyMode.MODERATED) " · moderated" else "")
                        else "  · ${status.name.lowercase()}",
                        style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        color = if (status == LinkStatus.CONNECTED) LocalSemantic.current.live else MaterialTheme.colorScheme.onSurfaceVariant)
                } else Column {
                    FitText(mesh?.name ?: "Watch party", textAlign = TextAlign.Start, style = MaterialTheme.typography.titleLarge)
                    val who = "${roster.size} ${if (roster.size == 1) "person" else "people"}"
                    val lostHost by ((party as? io.github.amruthwo.slackr.core.party.PartyClient)?.lostHost
                        ?: remember { kotlinx.coroutines.flow.MutableStateFlow(false) }).collectAsState()
                    Text(
                        when (status) {
                            LinkStatus.CONNECTED -> "Live · $who" + if (perms.mode == io.github.amruthwo.slackr.core.PartyMode.MODERATED) " · moderated" else ""
                            LinkStatus.CONNECTING -> "Joining…"
                            LinkStatus.RECONNECTING -> if (lostHost) "The host left. Finding who takes over…" else "Lost the host. Trying again…"
                            LinkStatus.REFUSED -> "Couldn't join"
                            LinkStatus.STOPPED -> "Ended"
                            LinkStatus.WAITING -> "Waiting for the host to let you in…"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status == LinkStatus.CONNECTED) LocalSemantic.current.live else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            actions = {
                if (perms.isMod) androidx.compose.material3.FilledTonalIconButton(shapes = androidx.compose.material3.IconButtonDefaults.shapes(), modifier = Modifier.padding(horizontal = 2.dp), onClick = { rules = true }) { Icon(Glyphs.Shield, "Party rules") }
                androidx.compose.material3.FilledTonalIconButton(shapes = androidx.compose.material3.IconButtonDefaults.shapes(), modifier = Modifier.padding(horizontal = 2.dp), onClick = { inviting = true }) { Icon(Glyphs.Qr, "Invite people") }
                androidx.compose.material3.FilledTonalIconButton(shapes = androidx.compose.material3.IconButtonDefaults.shapes(), modifier = Modifier.padding(horizontal = 2.dp), onClick = onSettings) { Icon(Icons.Rounded.Settings, "Settings") }
                androidx.compose.material3.FilledTonalIconButton(shapes = androidx.compose.material3.IconButtonDefaults.shapes(), modifier = Modifier.padding(horizontal = 2.dp), onClick = { if (party.isHost && roster.size > 1) confirmLeave = true else leave() }) {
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
        Column(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
        if (!netOk) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Allow \"Nearby devices\" so the other phones can reach this one.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                    TextButton(onClick = { askNet.launch(PartyPermissions.LOCAL_NETWORK) }) { Text("Allow") }
                }
            }
        }
        // Bingeo is played while watching: the video keeps its size.
        val watchAlong = party.play.collectAsState().value.let { it.running && it.kind == io.github.amruthwo.slackr.core.PlayKind.BINGEO }
        Box(Modifier.weight(1f)) {
        if (idle) {
            Column(Modifier.fillMaxSize()) {
                // Up next and the Library have their own add buttons.
                IdleBar(party, perms.canControl, onAdd = { goTab(LIBRARY_TAB) }.takeIf { tab != 1 && tab != LIBRARY_TAB })
                Panel(party, tab, ::goTab, Modifier.weight(1f).fillMaxWidth())
            }
        } else if (landscape) {
            // The panel gets a third of the width, but never less than fits a row (title, Play now, menu).
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                // Playing a game: the game gets the room, the video steps aside.
                val games = tab == GAMES_TAB && !watchAlong
                val side = if (games) gamesSide else watchSide
                val target = when {
                    side != null -> maxWidth * side
                    games -> maxOf(420.dp, maxWidth * 0.5f)
                    else -> maxOf(340.dp, maxWidth * 0.32f)
                }.coerceAtMost(maxWidth - 160.dp)
                val animated by androidx.compose.animation.core.animateDpAsState(target, label = "panel")
                val panel = if (resizing) target else animated
                val total = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.toPx() }
                val maxW = maxWidth
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color.Black), contentAlignment = Alignment.Center) {
                        Stage(party, full = false, onFullScreen = ::enterFull)
                    }
                    SplitHandle(vertical = false,
                        onDrag = { dx ->
                            val now = (if (games) gamesSide else watchSide) ?: (panel.value / maxW.value)
                            val next = (now - dx / total).coerceIn(0.25f, 0.75f)
                            if (games) gamesSide = next else watchSide = next
                        },
                        onDragging = { resizing = it })
                    Panel(party, tab, ::goTab, Modifier.width(panel).fillMaxHeight())
                }
            }
        } else {
            // The video box follows the video's shape (a tall video gets up to 60% of the screen), makes room for
            // the keyboard while someone's typing, and shrinks while a game is on. Dragging the handle under it sets
            // the size (one for games, one for the rest), until the party ends.
            val videoSize by (Parties.player?.videoSize ?: remember { kotlinx.coroutines.flow.MutableStateFlow(androidx.media3.common.VideoSize.UNKNOWN) }).collectAsState()
            val aspect = if (videoSize.width > 0 && videoSize.height > 0) videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height else 16f / 9f
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            val typing = WindowInsets.isImeVisible
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                val natural = maxWidth / maxOf(aspect, 0.5f)
                val games = tab == GAMES_TAB && !watchAlong
                val chosen = if (games) gamesSplit else watchSplit
                val target = when {
                    typing -> minOf(natural, maxHeight * 0.3f)
                    chosen != null -> maxHeight * chosen
                    games -> minOf(natural, maxHeight * 0.26f)
                    else -> minOf(natural, maxHeight * 0.6f)
                }
                val animated by androidx.compose.animation.core.animateDpAsState(target, label = "video height")
                val h = if (resizing) target else animated
                val maxH = maxHeight
                val total = with(androidx.compose.ui.platform.LocalDensity.current) { maxH.toPx() }
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().height(h).background(Color.Black)) { Stage(party, full = false, onFullScreen = ::enterFull) }
                    SplitHandle(
                        onDrag = { dy ->
                            val now = (if (games) gamesSplit else watchSplit) ?: (h.value / maxH.value)
                            val next = (now + dy / total).coerceIn(0.14f, 0.72f)
                            if (games) gamesSplit = next else watchSplit = next
                        },
                        onDragging = { resizing = it },
                    )
                    Panel(party, tab, ::goTab, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
        // Someone started a game: join, or carry on watching.
        GameInvite(party, Modifier.align(Alignment.TopCenter).padding(12.dp)) { goTab(GAMES_TAB) }
        }
        }
    }

    if (rules) RulesSheet(party, perms, onClose = { rules = false })
    if (inviting) {
        val sheet = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
        ModalBottomSheet(onDismissRequest = { inviting = false }, sheetState = sheet) { InviteSheet() }
    }
    if (confirmLeave) {
        // Someone else can host from here (SPEC §5.1): offer that rather than ending it for everyone.
        val heir = remember { Parties.heirName() }
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(if (heir != null) "Leave the party?" else "End the party?") },
            text = {
                Text(if (heir != null) "This phone is the host. $heir can take over so the party carries on, or you can end it for everyone."
                    else "This phone is the host: the party stops for everyone.")
            },
            confirmButton = {
                if (heir != null) TextButton(onClick = {
                    confirmLeave = false
                    if (Parties.handOverAndLeave(context)) onLeft() else leave()
                }) { Text("Let $heir host") }
                else TextButton(onClick = { confirmLeave = false; leave() }) { Text("End it") }
            },
            dismissButton = {
                Row {
                    if (heir != null) TextButton(onClick = { confirmLeave = false; leave() }) { Text("End it", color = LocalSemantic.current.mod) }
                    TextButton(onClick = { confirmLeave = false }) { Text("Keep going") }
                }
            },
        )
    }
    // Took over from a host that went quiet: say so once.
    LaunchedEffect(Unit) {
        Parties.tookOver.collect {
            android.widget.Toast.makeText(context, "The host left, so this phone is hosting now.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}

// ------------------------------------------------------------------ video and controls

@Composable
private fun Stage(party: Party, full: Boolean, onFullScreen: (() -> Unit)?, pip: Boolean = false) {
    val player = Parties.player
    val state by party.state.collectAsState()
    val playlist by party.playlist.collectAsState()
    val status by party.status.collectAsState()
    val size by (player?.videoSize ?: remember { kotlinx.coroutines.flow.MutableStateFlow(androidx.media3.common.VideoSize.UNKNOWN) }).collectAsState()
    var controls by remember { mutableStateOf(true) }
    val perms = rememberPerms(party)
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val showStats by Prefs.showStats.collectAsState()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    // Music and podcasts: cover art and names instead of a picture, and the controls stay up.
    val item = playlist.items.firstOrNull { it.itemId == state.itemId }
    val audio = item?.isAudio == true

    // After a big jump in a long video, a marker on the progress bar takes everyone back (for a minute).
    val jump = remember { io.github.amruthwo.slackr.core.JumpBack() }
    var mark by remember { mutableStateOf<io.github.amruthwo.slackr.core.JumpBack.Mark?>(null) }
    LaunchedEffect(party) {
        var prev: PlaybackState? = null
        party.state.collect { new ->
            party.meshNow()?.let { jump.onState(prev, new, it, System.currentTimeMillis()) }
            prev = new
            val m = jump.visible(System.currentTimeMillis())
            if (m != null && m != mark) { controls = true; lastTouch = System.currentTimeMillis() }
            mark = m
        }
    }
    LaunchedEffect(mark) {
        val m = mark ?: return@LaunchedEffect
        delay((jump.showForMs - (System.currentTimeMillis() - m.atMs)).coerceAtLeast(0))
        mark = jump.visible(System.currentTimeMillis())
    }
    LaunchedEffect(lastTouch, state.playing, audio) {
        if (state.playing && !audio) { delay(if (mark != null) 6_000 else 3_000); controls = false } else controls = true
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
                    1 -> { if (!audio) controls = !controls; lastTouch = System.currentTimeMillis() }
                    else -> {}
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        val aspect = if (size.width > 0 && size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 16f / 9f
        if (state.itemId != null && player == null && !audio) {
            // No player (screenshot tests): the thumbnail stands in for the video.
            thumbCache.get(state.contentHash ?: "")?.let {
                Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
        }
        if (audio) AudioStage(party, item, state, perms.canControl, pip)
        if (state.itemId != null && player != null && !audio) {
            // A new player (this phone took over hosting) needs its own surface: the old one stays with the old player.
            androidx.compose.runtime.key(player) {
                AndroidView(
                    factory = { SurfaceView(it).also(player.exo::setVideoSurfaceView) },
                    onRelease = { player.exo.clearVideoSurfaceView(it) },
                    modifier = Modifier.aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 16f / 9f),
                )
            }
        }
        val msg = when {
            status != LinkStatus.CONNECTED -> null
            state.itemId == null && playlist.items.isEmpty() -> "Nothing queued yet. Add videos or music from the Library."
            state.itemId == null -> "Nothing playing. Pick something from Up next."
            else -> null
        }
        if (status == LinkStatus.CONNECTING || status == LinkStatus.RECONNECTING || status == LinkStatus.WAITING || state.waiting) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LoadingIndicator()
                Text(when {
                    status == LinkStatus.WAITING -> "Waiting for the host to let you in…"
                    state.waiting -> "Getting everyone ready…"
                    else -> "Connecting…"
                }, color = Color.White)
            }
        }
        msg?.let { Text(it, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp)) }

        AnimatedVisibility(controls && state.itemId != null && !pip, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Controls(party, state, playlist, mark?.takeIf { it.itemId == state.itemId && perms.canControl }, perms,
                onJumpBack = { m -> Parties.command(CmdAction.SEEK, positionMs = m.positionMs); jump.used(); mark = null },
                onTouch = { lastTouch = System.currentTimeMillis() }, full = full, onFullScreen = onFullScreen)
        }
        // Why it's silent, when the phone muted itself (a call, music in the car, headphones out): tap for sound.
        val quiet by io.github.amruthwo.slackr.party.LocalAudio.quiet.collectAsState()
        val ctx = LocalContext.current
        quiet?.takeIf { state.itemId != null && !pip }?.let { why ->
            Surface(onClick = { io.github.amruthwo.slackr.party.LocalAudio.setMuted(ctx, false) }, shape = CircleShape,
                color = Color.Black.copy(alpha = 0.6f), contentColor = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Glyphs.VolumeOff, null, Modifier.size(18.dp))
                    Text("$why · Tap for sound", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
        BurstLayer(party)
        if (showStats && player != null) StatsOverlay(party, player.stats.collectAsState().value, Modifier.align(Alignment.TopStart).padding(8.dp))
    }
}

/**
 * What's on the stage for music and podcasts: the cover art (or a colored tile with a note), the title and artist,
 * skip back 15 s and ahead 30 s, and everyone's speed. The usual controls bar stays along the bottom.
 */
@Composable
private fun AudioStage(party: Party, item: Item, s: PlaybackState, canControl: Boolean, pip: Boolean) {
    val art = rememberThumb(party, item)
    val tint = artColor(item)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // The art, blurred and dimmed, fills the stage behind (Android 12 and up blur; older phones just dim it).
        if (art != null) Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(36.dp).graphicsLayer { alpha = 0.55f })
        else Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(tint.copy(alpha = 0.55f), Color.Black))))
        @Composable fun Cover(mod: Modifier) = Box(mod.clip(RoundedCornerShape(12.dp)).background(tint), contentAlignment = Alignment.Center) {
            if (art != null) Image(art.asImageBitmap(), item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Glyphs.Music, null, tint = Color.White, modifier = Modifier.fillMaxSize(0.45f))
        }
        if (pip) { Cover(Modifier.align(Alignment.Center).fillMaxHeight(0.8f).aspectRatio(1f)); return@Box }
        // The name, artist and buttons: beside the cover on a wide stage, under it on a tall one (made bigger by the handle).
        @Composable fun Info(center: Boolean, mod: Modifier) = Column(mod, verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.title, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = if (center) androidx.compose.ui.text.style.TextAlign.Center else null,
                    modifier = Modifier.weight(1f, fill = false))
                if (s.playing) Bars(Modifier.padding(start = 8.dp))
            }
            listOf(item.artist, item.album.takeIf { it != item.artist }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                Text(it, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                val white = IconButtonDefaults.iconButtonColors(contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = 0.35f))
                fun skip(byMs: Long) {
                    val now = party.meshNow() ?: return
                    Parties.command(CmdAction.SEEK, positionMs = (s.positionAt(now) + byMs).coerceIn(0, maxOf(0, s.durationMs - 1_000)))
                }
                @Composable fun Skip(glyph: androidx.compose.ui.graphics.vector.ImageVector, secs: Int, label: String) =
                    IconButton(onClick = { skip(secs * 1_000L) }, enabled = canControl, colors = white, modifier = Modifier.size(44.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(glyph, label, Modifier.size(34.dp))
                            Text("${kotlin.math.abs(secs)}", fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                Skip(Glyphs.SkipBack, -15, "Back 15 seconds")
                Speed(s.rate, canControl)
                Skip(Glyphs.SkipAhead, 30, "Ahead 30 seconds")
            }
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 52.dp)) {
            val half = maxWidth * 0.5f
            if (maxHeight > maxWidth * 0.8f) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Cover(Modifier.weight(1f, fill = false).widthIn(max = 360.dp).aspectRatio(1f, matchHeightConstraintsFirst = true))
                    Info(center = true, mod = Modifier.padding(top = 12.dp).widthIn(max = 440.dp))
                }
            } else {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    // The cover never takes more than about half the width, so the name and buttons always fit beside it.
                    Cover(Modifier.fillMaxHeight().heightIn(max = 300.dp).widthIn(max = half).aspectRatio(1f, matchHeightConstraintsFirst = true))
                    Info(center = false, mod = Modifier.weight(1f, fill = false).widthIn(max = 440.dp).padding(start = 16.dp))
                }
            }
        }
    }
}

/** Everyone's speed, for podcasts. Anyone who can control playback can change it; it goes back to 1× for the next item. */
@Composable
private fun Speed(rate: Double, canControl: Boolean) {
    var open by remember { mutableStateOf(false) }
    fun label(r: Double) = (if (r == r.toLong().toDouble()) "${r.toLong()}" else "$r".trimEnd('0')) + "×"
    Box {
        Surface(onClick = { open = true }, enabled = canControl, shape = CircleShape, color = Color.White.copy(alpha = 0.18f), contentColor = Color.White,
            modifier = Modifier.padding(horizontal = 4.dp).semantics { contentDescription = "Speed for everyone: ${label(rate)}" }) {
            Text(label(rate), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            Text("Speed for everyone", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            listOf(0.75, 1.0, 1.25, 1.5, 1.75, 2.0).forEach { r ->
                DropdownMenuItem(text = { Text(label(r), fontWeight = if (r == rate) FontWeight.Bold else null) },
                    onClick = { open = false; Parties.party.value?.command(Cmd(CmdAction.SET_RATE, rate = r)) })
            }
        }
    }
}

/** Three little bars that bounce while the music plays. */
@Composable
private fun Bars(modifier: Modifier) {
    val still = rememberReducedMotion()
    val t = rememberInfiniteTransition(label = "bars")
    Row(modifier.height(14.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        listOf(520 to 0.6f, 380 to 1f, 610 to 0.4f).forEach { (ms, rest) ->
            val h = if (still) rest else t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(ms), RepeatMode.Reverse), label = "bar").value
            Box(Modifier.width(3.dp).fillMaxHeight(h).background(Color.White, RoundedCornerShape(1.dp)))
        }
    }
}

@Composable
private fun Controls(
    party: Party, s: PlaybackState, playlist: PlaylistState, mark: io.github.amruthwo.slackr.core.JumpBack.Mark?, perms: Perms,
    onJumpBack: (io.github.amruthwo.slackr.core.JumpBack.Mark) -> Unit, onTouch: () -> Unit,
    full: Boolean = false, onFullScreen: (() -> Unit)? = null,
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val pos by produceState(0L, s) {
        while (true) { value = party.meshNow()?.let(s::positionAt) ?: s.anchorPositionMs; delay(250) }
    }
    val playing = s.playing || s.waiting
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f)))) {
        // One row along the bottom: previous, play/pause, next, then the time and the seek bar.
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            val white = IconButtonDefaults.iconButtonColors(contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = 0.35f))
            IconButton(onClick = { onTouch(); Parties.command(CmdAction.PREVIOUS) }, colors = white, modifier = Modifier.size(36.dp), enabled = perms.canControl) {
                Icon(Glyphs.Previous, "Previous", Modifier.size(22.dp))
            }
            FilledIconButton(
                onClick = { onTouch(); Parties.command(if (playing) CmdAction.PAUSE else CmdAction.PLAY) },
                enabled = perms.canControl,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White.copy(alpha = 0.22f), contentColor = Color.White),
                modifier = Modifier.size(40.dp),
            ) { Icon(if (playing) Glyphs.Pause else Glyphs.Play, if (playing) "Pause" else "Play", Modifier.size(24.dp)) }
            IconButton(
                onClick = { onTouch(); Parties.command(CmdAction.NEXT) }, colors = white, modifier = Modifier.size(36.dp),
                enabled = perms.canControl && (playlist.currentIndex < playlist.items.size - 1 || playlist.loop),
            ) { Icon(Glyphs.Next, "Next", Modifier.size(22.dp)) }
            // Your own sound only: everyone else keeps theirs, and the video keeps going.
            val context = LocalContext.current
            val selfMuted by io.github.amruthwo.slackr.party.LocalAudio.muted.collectAsState()
            val quiet by io.github.amruthwo.slackr.party.LocalAudio.quiet.collectAsState()
            val silent = selfMuted || quiet != null
            IconButton(onClick = { onTouch(); io.github.amruthwo.slackr.party.LocalAudio.toggle(context) }, colors = white, modifier = Modifier.size(36.dp)) {
                Icon(if (silent) Glyphs.VolumeOff else Glyphs.Volume, if (silent) "Unmute (just you)" else "Mute (just you)", Modifier.size(22.dp))
            }
            val shown = dragging?.let { (it * s.durationMs).toLong() } ?: pos
            Text(fmt(shown), color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                // Expressive: the played part ripples while the video plays, and lies flat when paused (drawn under the
                // slider, whose own track is see-through).
                val frac = dragging ?: if (s.durationMs > 0) (pos.toFloat() / s.durationMs).coerceIn(0f, 1f) else 0f
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth()) { WavyTrack(frac, s.playing && !s.waiting && dragging == null) }
                val slider = remember { androidx.compose.material3.SliderState(frac) }
                if (dragging == null && slider.value != frac) androidx.compose.runtime.SideEffect { slider.value = frac }
                Slider(
                    state = slider,
                    onValueChange = { slider.value = it; dragging = it; onTouch() },
                    enabled = perms.canControl,
                    onValueChangeFinished = { dragging?.let { Parties.command(CmdAction.SEEK, positionMs = (it * s.durationMs).toLong()) }; dragging = null },
                    colors = SliderDefaults.colors(thumbColor = BrandColors.Blue, activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent,
                        disabledActiveTrackColor = Color.Transparent, disabledInactiveTrackColor = Color.Transparent),
                    // A round thumb (the Expressive default is a tall bar), a little bigger while it's held.
                    thumb = {
                        val held = dragging != null
                        Box(Modifier.size(if (held) 22.dp else 16.dp).shadow(2.dp, CircleShape)
                            .background(if (perms.canControl) BrandColors.Blue else Color.White.copy(alpha = 0.7f), CircleShape)
                            .border(2.dp, Color.White, CircleShape))
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (mark != null && s.durationMs > 0) {
                    // A small marker just above the track where everyone was before the jump: tap to go back.
                    val inset = 10.dp
                    val x = inset + (maxWidth - inset * 2) * (mark.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f)
                    Surface(
                        onClick = { onTouch(); onJumpBack(mark) },
                        shape = CircleShape, color = BrandColors.Yellow, contentColor = Color.Black,
                        modifier = Modifier.align(Alignment.CenterStart).offset { androidx.compose.ui.unit.IntOffset((x - 11.dp).roundToPx(), (-20).dp.roundToPx()) }.size(22.dp)
                            .semantics { contentDescription = "Jump back to ${fmt(mark.positionMs)}" },
                    ) { Icon(Glyphs.JumpBack, null, Modifier.padding(3.dp)) }
                }
            }
            Text(fmt(s.durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = if (perms.isMod) 0.dp else 8.dp))
            if (perms.isMod) {
                // Group bookmark: a moment to come back to (after lunch, next time).
                var naming by remember { mutableStateOf<Long?>(null) }
                IconButton(onClick = { onTouch(); naming = pos }, colors = white, modifier = Modifier.size(36.dp)) {
                    Icon(Glyphs.Bookmark, "Bookmark this moment", Modifier.size(20.dp))
                }
                naming?.let { at -> BookmarkDialog(at, onDone = { label ->
                    naming = null
                    if (label != null) party.command(Cmd(CmdAction.BOOKMARK, itemId = s.itemId, positionMs = at, label = label))
                }) }
            }
            if (onFullScreen != null) IconButton(onClick = { onTouch(); onFullScreen() }, colors = white, modifier = Modifier.size(36.dp)) {
                Icon(if (full) Glyphs.ExitFullScreen else Glyphs.FullScreen, if (full) "Leave full screen" else "Full screen", Modifier.size(22.dp))
            }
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
    val me by party.me.collectAsState()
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
        else -> {
            val myself = roster.firstOrNull { it.profile.nodeId == me.nodeId }
            val bridge = myself?.via?.let { v -> roster.firstOrNull { it.profile.nodeId == v }?.profile?.name }
            val path = listOfNotNull("you", bridge, host ?: "host").joinToString(" → ")
            if (source != null && source != host) "$path → $source (source)" else "$path (source)"
        }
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
        val mine = roster.firstOrNull { it.profile.nodeId == me.nodeId }
        Text("$clockText · hops ${mine?.hops ?: if (party.isHost) 0 else 1} · term ${state.term} · epoch ${state.epoch}", style = mono, maxLines = 1)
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
        // The mesh at a glance: how big, how deep, and the worst sync anywhere.
        val bridges = roster.mapNotNull { it.via }.toSet().size
        val worst = roster.mapNotNull { it.stats?.takeIf { s -> s.watching && !s.buffering }?.syncErrorMs }.maxByOrNull { abs(it) }
        Text("mesh ${roster.size} here · $bridges bridge${if (bridges == 1) "" else "s"} · deepest ${roster.maxOfOrNull { it.hops } ?: 0} hops" +
            (worst?.let { " · worst %+.0f ms".format(it) } ?: ""), style = mono, maxLines = 1)
    }
}

/** The roster as a tree for People: the host, then each person followed by whoever joined through them, with depth. */
internal fun meshOrder(roster: List<io.github.amruthwo.slackr.core.Member>): List<Pair<io.github.amruthwo.slackr.core.Member, Int>> {
    val ids = roster.map { it.profile.nodeId }.toSet()
    val under = roster.groupBy { m -> m.via?.takeIf { it in ids } }
    val out = mutableListOf<Pair<io.github.amruthwo.slackr.core.Member, Int>>()
    fun add(m: io.github.amruthwo.slackr.core.Member, depth: Int) {
        if (out.any { it.first.profile.nodeId == m.profile.nodeId }) return
        out += m to depth
        under[m.profile.nodeId].orEmpty().forEach { add(it, depth + 1) }
    }
    under[null].orEmpty().forEach { add(it, 0) }
    roster.forEach { add(it, 0) } // anyone left over (shouldn't happen)
    return out
}

// ------------------------------------------------------------------ Up next and People

@Composable
private fun Panel(party: Party, tab: Int, onTab: (Int) -> Unit, modifier: Modifier) {
    // Chat (with the people in it) · Up next · Library · Games, one brand color each. Starts on Up next while
    // nothing's queued, else on Chat.
    val chat by party.chat.collectAsState()
    val me by party.me.collectAsState()
    var seen by rememberSaveable { mutableLongStateOf(-1L) }
    val newest = chat.lastOrNull()?.seq ?: 0L
    if (seen < 0 || tab == 0) seen = newest // what's there on arrival, and anything read on the tab, isn't unread
    val unread = chat.count { it.seq > seen && it.author != me.nodeId && !it.deleted }
    val adder = rememberQueueAdder()
    // Downloads and shared files land here, and go through the same checks as files picked from the Library.
    val pending by Parties.pendingAdds.collectAsState()
    LaunchedEffect(pending) { if (pending.isNotEmpty()) adder.take(Parties.takePendingAdds()) }
    val dms by party.dms.collectAsState()
    var talkingTo by rememberSaveable { mutableStateOf<String?>(null) }
    var showPeople by rememberSaveable { mutableStateOf(false) }
    val unreadDm = unreadDms(dms)
    val game by party.game.collectAsState()
    val play by party.play.collectAsState()
    val secret by party.secret.collectAsState()
    val gameWaits = gameWaitingOn(game, me.nodeId) || playWaitingOn(play, secret, me.nodeId)
    Column(modifier.imePadding()) {
        // An M3 Expressive button group, one brand color each: the chosen one fills, morphs and shows its name.
        val n = unread + unreadDm
        TabGroup(
            listOf(
                TabEntry(Glyphs.Chat, "Chat", BrandColors.Blue, if (n > 0 && tab != 0) (if (n > 99) "99+" else "$n") else null),
                TabEntry(Glyphs.Queue, "Up next", BrandColors.Red),
                TabEntry(Glyphs.Library, "Library", BrandColors.Yellow),
                TabEntry(Glyphs.Gamepad, "Games", BrandColors.Green, if (gameWaits && tab != 3) "" else null),
            ),
            selected = tab, onSelect = onTab,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        )
        when (tab) {
            0 -> {
                PeopleStrip(party, unreadDm, onOpen = { showPeople = true })
                ChatTab(party, Modifier.weight(1f))
            }
            1 -> UpNext(party, adder, onLibrary = { onTab(2) })
            2 -> LibraryTab(adder, suggest = !rememberPerms(party).addsDirectly)
            else -> GamesTab(party, Modifier.weight(1f))
        }
        if (showPeople) androidx.compose.material3.ModalBottomSheet(onDismissRequest = { showPeople = false }) {
            People(party, onMessage = { talkingTo = it; showPeople = false })
        }
        talkingTo?.let { DmSheet(party, it, onClose = { talkingTo = null }) }
        QueueAdderDialogs(adder)
    }
}

@Composable
private fun UpNext(party: Party, adder: QueueAdder, onLibrary: () -> Unit) {
    val perms = rememberPerms(party)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playlist by party.playlist.collectAsState()
    val roster by party.roster.collectAsState()
    val me by party.me.collectAsState()
    val jobs by Converter.jobs.collectAsState()
    val downloads by remember { io.github.amruthwo.slackr.share.Downloads.running(context) }.collectAsState(emptyList())
    // Dragging by a row's handle reorders a local copy; the move goes to the sequencer when the finger lifts.
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    var order by remember { mutableStateOf(playlist.items) }
    // A view filter (everyone's list stays the same): all, videos or music. Only offered with both in the list;
    // reordering is for the whole list, so it's off while filtered.
    var view by rememberSaveable { mutableIntStateOf(0) }
    val mixed = playlist.items.any { it.isAudio } && playlist.items.any { !it.isAudio }
    val filter = if (mixed) view else 0
    val shown = (if (dragId != null) order else playlist.items).let { all ->
        when (filter) { 1 -> all.filter { !it.isAudio }; 2 -> all.filter { it.isAudio }; else -> all }
    }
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
            // Videos are added from the Library tab; this is the way there from an empty queue.
            Button(onClick = onLibrary, enabled = perms.muted == null, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Icon(Glyphs.Library, null); Spacer(Modifier.width(6.dp)); FitText(if (perms.addsDirectly) "Add from your Library" else "Suggest from your Library")
            }
            perms.muted?.let { Text(muteNote(it, perms.meshNs), style = MaterialTheme.typography.bodySmall, color = LocalSemantic.current.mod, modifier = Modifier.padding(top = 4.dp)) }
            if (!perms.canControl && perms.muted == null) Text("Moderated party: moderators run the playlist. Your videos go in as suggestions.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
        if (perms.state.suggestions.isNotEmpty() && (perms.isMod || perms.state.suggestions.any { it.item.contributor.nodeId == me.nodeId })) item {
            Suggestions(party, perms)
        }
        if (playlist.bookmarks.isNotEmpty()) item { Bookmarks(party, playlist) }
        if (playlist.items.isNotEmpty()) item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(io.github.amruthwo.slackr.core.countWords(playlist.items.size, playlist.items.count { it.isAudio }), style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                // Keep it for another party (the Library's Playlists): what's on this phone.
                var saving by remember { mutableStateOf(false) }
                IconButton(onClick = { saving = true }, modifier = Modifier.size(40.dp)) { Icon(Glyphs.PlaylistAdd, "Save as a playlist") }
                if (saving) SavePlaylistDialog(party, playlist.items) { saving = false }
                // Icons only; filled while looping.
                androidx.compose.material3.FilledTonalIconToggleButton(playlist.loop, enabled = perms.canControl,
                    onCheckedChange = { Parties.command(CmdAction.SET_LOOP, loop = it) }, modifier = Modifier.size(40.dp)) {
                    Icon(Glyphs.Repeat, if (playlist.loop) "Looping Up next: tap to stop" else "Loop Up next")
                }
                IconButton(onClick = { Parties.command(CmdAction.SHUFFLE_REST) }, enabled = perms.canControl, modifier = Modifier.size(40.dp)) {
                    Icon(Glyphs.Shuffle, "Shuffle the rest")
                }
                if (perms.isMod) {
                    var confirm by remember { mutableStateOf(false) }
                    IconButton(onClick = { confirm = true }, modifier = Modifier.size(40.dp)) {
                        Icon(Glyphs.Remove, "Clear the playlist", tint = LocalSemantic.current.mod)
                    }
                    if (confirm) AlertDialog(
                        onDismissRequest = { confirm = false },
                        title = { Text("Clear the playlist?") },
                        text = { Text("This removes all ${playlist.items.size} for everyone and stops playback. The files stay on the phones they came from.") },
                        confirmButton = {
                            TextButton(onClick = { confirm = false; Parties.command(CmdAction.CLEAR) }) {
                                Text("Clear", color = LocalSemantic.current.mod)
                            }
                        },
                        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep") } },
                    )
                }
            }
        }
        if (mixed) item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                val videos = playlist.items.count { !it.isAudio }
                listOf("All ${playlist.items.size}", "Videos $videos", "Music ${playlist.items.size - videos}").forEachIndexed { i, label ->
                    androidx.compose.material3.FilterChip(selected = i == filter, onClick = { view = i }, label = { FitText(label) }, modifier = Modifier.weight(1f))
                }
            }
        }
        if (adder.reading > 0) item { Progress("Reading ${if (adder.reading == 1) "a file" else "${adder.reading} files"}…", null) }
        items(downloads, key = { "dl:" + it.id }) { d -> DownloadRow(d) }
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
        if (playlist.items.isEmpty() && adder.reading == 0 && jobs.isEmpty() && downloads.isEmpty()) item {
            Text("Nothing queued yet. Anyone can add videos from their Library; they play from that phone, nothing is copied.",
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
            ) { ItemRow(party, item, i, playlist, roster, me.nodeId, handle, perms.canControl, reorder = filter == 0) }
        }
    }

}

/**
 * Adds videos to the queue: reads each one, adds it if every phone and browser can play it, else asks whether to
 * convert it ("do the same for the rest" covers a whole folder). Held by the panel, so it keeps going across tabs.
 */
internal class QueueAdder(private val context: Context, private val scope: kotlinx.coroutines.CoroutineScope) {
    var reading by mutableIntStateOf(0)
    val needsChoice = mutableStateListOf<LocalMedia.Probed>()
    var failed by mutableStateOf<String?>(null)
    /** "Do the same for the rest": a choice that applies to the rest of this batch (a folder, say). */
    var batchChoice by mutableStateOf<CompatChoice?>(null)

    fun apply(p: LocalMedia.Probed, c: CompatChoice) = if (c.convert) Parties.convertAndAdd(context, p, c.small) else Parties.add(p)

    fun take(all: List<Uri>) {
        // Up next holds a few thousand (Sequencer.MAX_ITEMS); say so rather than quietly dropping the rest.
        val room = io.github.amruthwo.slackr.core.Sequencer.MAX_ITEMS - (Parties.party.value?.playlist?.value?.items?.size ?: 0) - reading
        val uris = all.take(room.coerceAtLeast(0))
        if (uris.size < all.size) failed = "Up next holds up to ${io.github.amruthwo.slackr.core.Sequencer.MAX_ITEMS}, so ${all.size - uris.size} of those weren't added."
        if (uris.isEmpty()) return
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
                    .onFailure { failed = "Couldn't read one of those files." }
                reading--
            }
        }
    }
}

/**
 * One adder for the whole app. It used to belong to the panel, but adding to an empty party starts playback, which
 * lays the screen out afresh: the panel (and the job adding the rest of a playlist or folder) went with it, so only
 * the first file arrived.
 */
private var sharedAdder: QueueAdder? = null

@Composable
internal fun rememberQueueAdder(): QueueAdder {
    val context = LocalContext.current.applicationContext
    return remember {
        sharedAdder ?: QueueAdder(context, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main))
            .also { sharedAdder = it }
    }
}

@Composable
internal fun QueueAdderDialogs(a: QueueAdder) {
    a.needsChoice.firstOrNull()?.let { p ->
        // How many more could still need a choice: the ones waiting, plus the ones still being read.
        CompatDialog(p, others = a.needsChoice.size - 1 + a.reading) { choice, forAll ->
            a.apply(p, choice)
            a.needsChoice.remove(p)
            if (forAll) {
                a.batchChoice = choice
                a.needsChoice.toList().forEach { a.apply(it, choice) }
                a.needsChoice.clear()
            }
        }
    }
    a.failed?.let { AlertDialog(onDismissRequest = { a.failed = null }, text = { Text(it) }, confirmButton = { TextButton(onClick = { a.failed = null }) { Text("OK") } }) }
}

/** What a row's drag handle reports to the list. */
private class RowHandle(val start: (String) -> Unit, val drag: (Float) -> Unit, val end: () -> Unit)

/** A download on its way (it carries on in the background; the notification shows it too). */
@Composable
internal fun DownloadRow(d: io.github.amruthwo.slackr.share.Download) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Progress(if (d.percent == null) "Getting ready to download ${d.title}…" else "Downloading ${d.title} · ${(d.percent * 100).toInt()}%", d.percent)
        }
        TextButton(onClick = { io.github.amruthwo.slackr.share.Downloads.cancel(context, d.id) }) { Text("Cancel") }
    }
}

@Composable
internal fun Progress(label: String, fraction: Float?) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (fraction == null) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        else LinearWavyProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    }
}

/** Every video directly in a picked folder (not its subfolders), by name. */

internal data class CompatChoice(val convert: Boolean, val small: Boolean)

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
                val audio = p.item.isAudio
                Text(when {
                    audio -> "Some phones, iPhones or browsers can't play this kind of sound file (${p.item.container.substringAfter('/')}, ${p.item.audioCodec.substringAfter('/')})."
                    everywhere -> "Some phones, iPhones or browsers can't play this kind of video (${p.item.container.substringAfter('/')}, ${p.item.videoCodec.substringAfter('/')})."
                    else -> "It's bigger than 720p, which is heavy on older phones and on the Wi-Fi."
                })
                Text(if (audio) "Converting makes a copy everyone can play (M4A). Your original isn't touched. It takes a minute or two on this phone."
                    else "Converting makes a copy everyone can play (720p MP4). Your original isn't touched. It takes a few minutes on this phone.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!audio) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { small = !small }) {
                    Checkbox(small, onCheckedChange = { small = it })
                    Text("Smaller (480p), for lots of people or a slow hotspot")
                }
                if (others > 0) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { forAll = !forAll }) {
                    Checkbox(forAll, onCheckedChange = { forAll = it })
                    Text(if (audio) "Do the same for the rest of these" else "Do the same for the rest of these videos")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(CompatChoice(true, small), forAll && others > 0) }) { Text("Convert for everyone") } },
        dismissButton = { TextButton(onClick = { onChoose(CompatChoice(false, false), forAll && others > 0) }) { Text("Add as is") } },
    )
}

@Composable
private fun ItemRow(party: Party, item: Item, index: Int, playlist: PlaylistState, roster: List<Member>, myId: String, handle: RowHandle, canControl: Boolean,
                    reorder: Boolean = true) {
    val current = index == playlist.currentIndex
    val gone = item.itemId in playlist.unavailable
    val by = if (item.contributor.nodeId == myId) "you" else roster.firstOrNull { it.profile.nodeId == item.contributor.nodeId }?.profile?.name ?: item.contributor.name
    // Swipe left to remove, right to play next (the row springs back). Tap to play now.
    val scope = rememberCoroutineScope()
    val swipe = androidx.compose.material3.rememberSwipeToDismissBoxState()
    val canPlayNext = !current && !gone && index != playlist.currentIndex + 1
    androidx.compose.material3.SwipeToDismissBox(
        swipe,
        enableDismissFromStartToEnd = canPlayNext && canControl,
        enableDismissFromEndToStart = canControl,
        gesturesEnabled = canControl,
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
            onClick = { if (!current && !gone && canControl) Parties.command(CmdAction.PLAY_NOW, itemId = item.itemId) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(vertical = 6.dp).padding(end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!canControl || !reorder) Spacer(Modifier.width(12.dp)) else Box(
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
                        (if (item.artist.isNotEmpty() && !gone) "${item.artist} · " else "") +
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

/** A video's thumbnail, or a song's cover art, from whichever phone has the file. */
@Composable
internal fun rememberThumb(party: Party, item: Item): Bitmap? {
    // Keyed by the file, so the next track's art replaces the last one's (produceState kept the old picture).
    var bmp by remember(item.contentHash) { mutableStateOf(thumbCache.get(item.contentHash)) }
    LaunchedEffect(item.contentHash) {
        // Tries a few times: right after a track is added its thumbnail may not be ready, or the link may be busy.
        repeat(4) { attempt ->
            if (bmp != null) return@LaunchedEffect
            val url = party.mediaUrl(item.contentHash)?.replace("/media/", "/thumb/")
            if (url != null) bmp = withContext(Dispatchers.IO) {
                runCatching {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.connectTimeout = 5_000; c.readTimeout = 10_000
                    if (c.responseCode == 404) return@runCatching null
                    c.inputStream.use { BitmapFactory.decodeStream(it) }?.also { thumbCache.put(item.contentHash, it) }
                }.getOrNull()
            }
            delay(1_500L * (attempt + 1))
        }
    }
    return bmp
}

/** One of the four brand colors, picked by the file, for music with no cover art. */
internal fun artColor(item: Item) = listOf(Color(0xFF36C5F0), Color(0xFF2EB67D), Color(0xFFE01E5A), Color(0xFFECB22E))[
    (item.contentHash.hashCode() and 0x7fffffff) % 4]

@Composable
private fun Thumb(party: Party, item: Item, modifier: Modifier) {
    val bmp = rememberThumb(party, item)
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(if (item.isAudio && bmp == null) artColor(item) else MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (item.isAudio && bmp == null) Icon(Glyphs.Music, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(26.dp))
        // Square cover art sits in the middle of the 16:9 tile, on its own colors blurred behind it.
        if (item.isAudio && bmp != null) {
            Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(8.dp))
            Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        } else bmp?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Text(fmt(item.durationMs), color = Color.White, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp))
    }
}

@Composable
private fun People(party: Party, onMessage: (String) -> Unit) {
    val roster by party.roster.collectAsState()
    val me by party.me.collectAsState()
    val dms by party.dms.collectAsState()
    val perms = rememberPerms(party)
    val dark = LocalSemantic.current.dark
    // The mesh as a tree: everyone under the bridge they joined through.
    val tree = remember(roster) { meshOrder(roster) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(tree, key = { it.first.profile.nodeId }) { (m, depth) ->
            val p = m.profile
            val photo = if (p.nodeId == me.nodeId) rememberMyPhoto(p.photoHash) else null
            val behind = remember(tree) { tree.count { (o, _) -> o.via == p.nodeId } }
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).padding(start = (depth * 20).dp), verticalAlignment = Alignment.CenterVertically) {
                if (depth > 0) Text("└", color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(end = 6.dp))
                Avatar(p.emoji, p.color, photo, 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val tags = listOfNotNull("host".takeIf { m.isHost }, "moderator".takeIf { p.role == io.github.amruthwo.slackr.core.Role.MODERATOR },
                        "you".takeIf { p.nodeId == me.nodeId }, "browser".takeIf { p.isWeb }, "${m.hops} hops away".takeIf { m.hops > 1 },
                        "extending the party · $behind joined through".takeIf { behind > 0 },
                        perms.state.muteOf(p.nodeId, perms.meshNs)?.let { "muted" })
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
                if (p.nodeId != me.nodeId && p.dmKey != null && me.dmKey != null) {
                    val unread = unreadDms(dms, p.nodeId)
                    IconButton(onClick = { onMessage(p.nodeId) }) {
                        androidx.compose.material3.BadgedBox(badge = {
                            if (unread > 0) androidx.compose.material3.Badge(containerColor = BrandColors.Red, contentColor = Color.White) { Text("$unread") }
                        }) { Icon(Glyphs.Chat, "Message ${p.name} privately", tint = BrandColors.Green) }
                    }
                }
                if (perms.isMod && p.nodeId != me.nodeId && !m.isHost) Box {
                    var menu by remember { mutableStateOf(false) }
                    IconButton(onClick = { menu = true }) { Icon(Glyphs.More, "Moderate ${p.name}") }
                    PersonMenu(party, perms, p, menu, onDismiss = { menu = false })
                }
            }
        }
    }
}

@Composable
private fun BookmarkDialog(atMs: Long, onDone: (String?) -> Unit) {
    var label by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("Bookmark ${fmt(atMs)}") },
        text = {
            androidx.compose.material3.OutlinedTextField(label, { label = it.take(60) }, singleLine = true,
                label = { Text("Name (optional)") }, placeholder = { Text("After lunch") })
        },
        confirmButton = { TextButton(onClick = { onDone(label.trim()) }) { Text("Bookmark") } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel") } },
    )
}

/** Group bookmarks, newest first: tap to take everyone there; the host holds one to remove it. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Bookmarks(party: Party, playlist: PlaylistState) {
    val perms = rememberPerms(party)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Bookmarks", style = MaterialTheme.typography.labelLarge)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            playlist.bookmarks.asReversed().forEach { b ->
                val item = playlist.items.firstOrNull { it.itemId == b.itemId } ?: return@forEach
                var confirm by remember { mutableStateOf(false) }
                Surface(
                    shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(
                        enabled = perms.canControl,
                        onClick = {
                            if (party.state.value.itemId == b.itemId) Parties.command(CmdAction.SEEK, positionMs = b.positionMs)
                            else Parties.command(CmdAction.PLAY_NOW, itemId = b.itemId, positionMs = b.positionMs)
                        },
                        onLongClick = { if (perms.isMod) confirm = true },
                    ),
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Glyphs.Bookmark, null, Modifier.size(16.dp), tint = BrandColors.Yellow)
                        Text(
                            (b.label.ifBlank { item.title }) + " · " + fmt(b.positionMs),
                            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 4.dp).widthIn(max = 220.dp),
                        )
                    }
                }
                if (confirm) AlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text("Remove this bookmark?") },
                    confirmButton = { TextButton(onClick = { confirm = false; party.command(Cmd(CmdAction.UNBOOKMARK, bookmarkId = b.id)) }) { Text("Remove") } },
                    dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep") } },
                )
            }
        }
    }
}

/** Someone found the party on this Wi-Fi and asks to come in: the host compares the two emoji and decides. */
@Composable
private fun LobbyPrompt(host: io.github.amruthwo.slackr.core.party.PartyHost) {
    val lobby by host.lobby.collectAsState()
    val g = lobby.firstOrNull() ?: return
    AlertDialog(
        onDismissRequest = {},
        icon = { Avatar(g.profile.emoji, g.profile.color, null, AvatarSmall) },
        title = { Text(if (g.web) "${g.profile.name} asks to join from a browser" else "${g.profile.name} asks to join") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (g.code.isEmpty()) Text("They have the invite. \"Approve new joiners\" is on, so they wait here until you let them in.",
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                else {
                    Text("Let them in if their screen shows the same two pictures:", textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Text(g.code, style = MaterialTheme.typography.displayMedium)
                }
                if (lobby.size > 1) Text("${lobby.size - 1} more waiting", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { host.answer(g.id, true) }) { Text("Let in") } },
        dismissButton = { TextButton(onClick = { host.answer(g.id, false) }) { Text("Not now", color = LocalSemantic.current.mod) } },
    )
}

/** Videos waiting for a moderator (moderated mode). Moderators approve or turn them down; others see their own. */
@Composable
private fun Suggestions(party: Party, perms: Perms) {
    val mine = party.me.collectAsState().value.nodeId
    val list = perms.state.suggestions.filter { perms.isMod || it.item.contributor.nodeId == mine }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (perms.isMod) "Suggestions" else "Your suggestions, waiting for a moderator", style = MaterialTheme.typography.labelLarge)
        list.forEach { sg ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Thumb(party, sg.item, Modifier.width(72.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)))
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(sg.item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("From ${sg.byName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (perms.isMod) {
                    TextButton(onClick = { party.moderate(io.github.amruthwo.slackr.core.ModCmd(io.github.amruthwo.slackr.core.ModAction.REJECT, itemId = sg.item.itemId)) }) {
                        Text("No", color = LocalSemantic.current.mod)
                    }
                    TextButton(onClick = { party.moderate(io.github.amruthwo.slackr.core.ModCmd(io.github.amruthwo.slackr.core.ModAction.APPROVE, itemId = sg.item.itemId)) }) {
                        Text("Add")
                    }
                }
            }
        }
    }
}

/** Who's here, at the top of the chat: overlapping avatars and a count. Opens People (private messages, moderation). */
@Composable
private fun PeopleStrip(party: Party, unreadDm: Int, onOpen: () -> Unit) {
    val roster by party.roster.collectAsState()
    val me by party.me.collectAsState()
    Surface(onClick = onOpen, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                roster.take(6).forEachIndexed { i, m ->
                    val p = m.profile
                    val photo = if (p.nodeId == me.nodeId) rememberMyPhoto(p.photoHash) else null
                    Avatar(p.emoji, p.color, photo, 28.dp, Modifier.padding(start = (i * 18).dp)
                        .border(2.dp, MaterialTheme.colorScheme.surfaceContainerLow, CircleShape))
                }
            }
            Text("${roster.size} here", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 10.dp).weight(1f))
            if (unreadDm > 0) androidx.compose.material3.Badge(containerColor = BrandColors.Red, contentColor = Color.White,
                modifier = Modifier.padding(end = 6.dp)) { Text("$unreadDm") }
            Text("People", style = MaterialTheme.typography.labelLarge, color = BrandColors.Blue)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = BrandColors.Blue, modifier = Modifier.size(20.dp))
        }
    }
}

private const val LIBRARY_TAB = 2
private const val GAMES_TAB = 3

/**
 * The stage, folded away while nothing's on: what to do next (play what's queued, or add something), so a games
 * night or a chat doesn't sit under an empty black box. It opens again as soon as something plays.
 */
@Composable
private fun IdleBar(party: Party, canControl: Boolean, onAdd: (() -> Unit)?) {
    val playlist by party.playlist.collectAsState()
    val finished = party.state.collectAsState().value.finished
    val queued = playlist.items.any { it.itemId !in playlist.unavailable }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Glyphs.Library, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(if (finished) "That's the end of Up next" else "Nothing playing", style = MaterialTheme.typography.titleSmall)
                Text(when {
                    finished -> "Chat and games carry on. ${playlist.items.size} in the list"
                    queued && canControl -> "${playlist.items.size} in Up next"
                    queued -> "Waiting for a moderator to play something"
                    else -> "Chat and games still work"
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (queued && canControl) Button(onClick = {
                // Start over from the top after the end; otherwise play what's queued.
                if (finished) playlist.items.firstOrNull { it.itemId !in playlist.unavailable }?.let { Parties.command(CmdAction.PLAY_NOW, itemId = it.itemId) }
                else Parties.command(CmdAction.PLAY)
            }, shapes = ButtonDefaults.shapes(), modifier = Modifier.height(40.dp)) {
                Icon(Glyphs.Play, null, Modifier.size(20.dp)); Spacer(Modifier.width(4.dp)); Text(if (finished) "Start over" else "Play")
            } else if (!queued && onAdd != null) OutlinedButton(onClick = onAdd, shapes = ButtonDefaults.shapes(), modifier = Modifier.height(40.dp)) { Text("Add something") }
        }
    }
}

/** The grip between the video and the panel: drag it to make the video bigger or smaller. */
@Composable
private fun SplitHandle(onDrag: (Float) -> Unit, onDragging: (Boolean) -> Unit, vertical: Boolean = true) {
    val state = androidx.compose.foundation.gestures.rememberDraggableState(onDrag)
    Box(
        (if (vertical) Modifier.fillMaxWidth().height(14.dp) else Modifier.fillMaxHeight().width(14.dp))
            .draggable(state, if (vertical) androidx.compose.foundation.gestures.Orientation.Vertical else androidx.compose.foundation.gestures.Orientation.Horizontal,
                onDragStarted = { onDragging(true) }, onDragStopped = { onDragging(false) })
            .semantics { contentDescription = "Resize the video" },
        contentAlignment = Alignment.Center,
    ) {
        Box((if (vertical) Modifier.size(width = 36.dp, height = 4.dp) else Modifier.size(width = 4.dp, height = 36.dp))
            .clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
    }
}

/**
 * A game just started (a party game's join window, or the first vote of Trivial Dispute): asks this person to join
 * or carry on watching. Hidden once they answer, and for whoever started it.
 */
@Composable
private fun GameInvite(party: Party, modifier: Modifier, onJoin: () -> Unit) {
    val p by party.play.collectAsState()
    val g by party.game.collectAsState()
    val me by party.me.collectAsState()
    var answered by rememberSaveable { mutableStateOf("") }
    val playAsk = p.running && p.phase == io.github.amruthwo.slackr.core.PlayPhase.JOIN && me.nodeId !in p.players && me.nodeId !in p.passed
    val triviaAsk = g.running && g.phase == io.github.amruthwo.slackr.core.GamePhase.VOTING && g.round <= 1 && me.nodeId != g.startedBy &&
        me.nodeId !in g.votes && me.nodeId !in g.passed
    val id = if (playAsk) p.gameId else if (triviaAsk) g.gameId else ""
    androidx.compose.animation.AnimatedVisibility(id.isNotEmpty() && id != answered, modifier = modifier,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically(), exit = androidx.compose.animation.fadeOut()) {
        val who = if (playAsk) p.names[p.startedBy] else g.names[g.startedBy]
        val what = if (playAsk) io.github.amruthwo.slackr.core.PlayKind.title(p.kind) else "Trivial Dispute"
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp,
            modifier = Modifier.widthIn(max = 420.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("${who ?: "Someone"} started $what", style = MaterialTheme.typography.titleMedium)
                Text("Join in, or keep watching. You can join later from Games.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        answered = id
                        if (playAsk) party.playCmd(io.github.amruthwo.slackr.core.PlayCmd(io.github.amruthwo.slackr.core.PlayAction.JOIN, gameId = id))
                        onJoin()
                    }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(48.dp)) { FitText("Join") }
                    OutlinedButton(onClick = {
                        answered = id
                        if (playAsk) party.playCmd(io.github.amruthwo.slackr.core.PlayCmd(io.github.amruthwo.slackr.core.PlayAction.PASS, gameId = id))
                        else party.gameCmd(io.github.amruthwo.slackr.core.GameCmd(io.github.amruthwo.slackr.core.GameAction.PASS))
                    }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(48.dp)) { FitText("No thanks") }
                }
            }
        }
    }
}

/** Saves Up next as a playlist in this phone's Library: the files that are on this phone (the rest live on other phones). */
@Composable
private fun SavePlaylistDialog(party: Party, items: List<io.github.amruthwo.slackr.core.Item>, onDone: () -> Unit) {
    val mesh by party.mesh.collectAsState()
    val (entries, elsewhere) = remember(items) { io.github.amruthwo.slackr.party.Playlists.keepable(items) }
    var name by rememberSaveable { mutableStateOf(mesh?.name.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Save as a playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedTextField(name, { name = it.take(60) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(when {
                    entries.isEmpty() -> "None of these are on this phone, so there's nothing to keep. Whoever added them can save them."
                    elsewhere == 0 -> "Keeps all ${entries.size} in your Library, under Playlists."
                    else -> "Keeps the ${entries.size} on this phone in your Library, under Playlists. The other $elsewhere are on other phones: whoever added them can save them."
                }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = { io.github.amruthwo.slackr.party.Playlists.save(name, entries); onDone() },
                enabled = entries.isNotEmpty() && name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}
