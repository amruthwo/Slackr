// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.draggable
import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.amruthwo.slackr.core.Burst
import io.github.amruthwo.slackr.core.Chat
import io.github.amruthwo.slackr.core.party.Party
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Hides the status and navigation bars while shown (a swipe from the edge brings them back for a moment). */
@Composable
internal fun ImmersiveMode() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window ?: return@DisposableEffect onDispose {}
        val c = WindowCompat.getInsetsController(window, view)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { c.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/**
 * What floats over the full-screen video: the chat as a bubble you can drag anywhere (or onto the ✕ at the top to put
 * it away until next time) that opens into a chat window, and the live reactions in a fly-out at the lower left.
 */
@Composable
internal fun FullScreenOverlays(party: Party, chatAway: Boolean, onChatAway: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val chat by party.chat.collectAsState()
    val me by party.me.collectAsState()
    var seen by remember { mutableLongStateOf(chat.lastOrNull()?.seq ?: 0L) }
    if (open) seen = chat.lastOrNull()?.seq ?: 0L
    val unread = chat.count { it.seq > seen && it.author != me.nodeId && !it.deleted }

    Box(Modifier.fillMaxSize()) {
        ReactionsFlyout(party, me.nodeId, Modifier.align(Alignment.BottomStart).padding(bottom = 56.dp))
        if (!chatAway) {
            AnimatedVisibility(open, enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut(),
                modifier = Modifier.align(Alignment.CenterEnd)) {
                // Swipe it away to the right (or tap ✕). Let go early and it springs back.
                val swipe = remember { androidx.compose.animation.core.Animatable(0f) }
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                val density = LocalDensity.current
                LaunchedEffect(Unit) { swipe.snapTo(0f) }
                Surface(
                    // A see-through surface isn't one Compose knows the text colour for: say it, or icons go dark on dark.
                    shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    contentColor = MaterialTheme.colorScheme.onSurface, tonalElevation = 3.dp,
                    modifier = Modifier.padding(8.dp).width(360.dp).fillMaxHeight().imePadding()
                        .graphicsLayer { translationX = swipe.value; alpha = 1f - (swipe.value / (360 * density.density)).coerceIn(0f, 0.6f) }
                        .draggable(
                            orientation = androidx.compose.foundation.gestures.Orientation.Horizontal,
                            state = androidx.compose.foundation.gestures.rememberDraggableState { d -> scope.launch { swipe.snapTo((swipe.value + d).coerceAtLeast(0f)) } },
                            onDragStopped = { v ->
                                val far = swipe.value > 120 * density.density || v > 1200f
                                if (far) open = false else swipe.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.7f))
                            },
                        ),
                ) {
                    Column {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Glyphs.Chat, null, tint = BrandColors.Blue, modifier = Modifier.size(22.dp))
                            Text("Chat", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 8.dp))
                            IconButton(onClick = { open = false }) { Icon(Icons.Rounded.Close, "Close the chat", tint = MaterialTheme.colorScheme.onSurface) }
                        }
                        ChatTab(party, Modifier.weight(1f))
                    }
                }
            }
            if (!open) ChatBubble(unread, onOpen = { open = true }, onAway = onChatAway)
        }
    }
}

@Composable
private fun ChatBubble(unread: Int, onOpen: () -> Unit, onAway: () -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val size = 56.dp
        val w = with(density) { (maxWidth - size).toPx() }
        val h = with(density) { (maxHeight - size).toPx() }
        // Starts at the lower right, above the controls; remembered while full screen lasts.
        var pos by remember { mutableStateOf<Offset?>(null) }
        val at = pos ?: Offset(w - with(density) { 16.dp.toPx() }, h - with(density) { 72.dp.toPx() })
        var dragging by remember { mutableStateOf(false) }
        // The ✕ drop target at the top middle, shown while dragging.
        val target = Offset(w / 2, with(density) { 16.dp.toPx() })
        val near = dragging && (at - target).getDistance() < with(density) { 72.dp.toPx() }
        AnimatedVisibility(dragging, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)) {
            Box(
                Modifier.size(if (near) 64.dp else 52.dp).clip(CircleShape)
                    .background(if (near) BrandColors.Red else Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, "Put the chat away", tint = Color.White) }
        }
        Box(
            Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }.size(size)
                .pointerInput(w, h) {
                    detectDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = {
                            val p = pos ?: at
                            dragging = false
                            if ((p - target).getDistance() < 72.dp.toPx()) { pos = null; onAway() }
                        },
                        onDragCancel = { dragging = false },
                    ) { change, delta ->
                        change.consume()
                        val p = (pos ?: at) + delta
                        pos = Offset(p.x.coerceIn(0f, w), p.y.coerceIn(0f, h))
                    }
                }
                .semantics { contentDescription = "Open the chat" },
        ) {
            BadgedBox(badge = {
                if (unread > 0) Badge(containerColor = BrandColors.Red, contentColor = Color.White) { Text(if (unread > 99) "99+" else "$unread") }
            }) {
                Surface(onClick = onOpen, shape = CircleShape, color = BrandColors.Blue, contentColor = Color.White,
                    shadowElevation = 6.dp, modifier = Modifier.size(size)) {
                    Box(contentAlignment = Alignment.Center) { Icon(Glyphs.Chat, null, Modifier.size(28.dp)) }
                }
            }
        }
    }
}

/** A small translucent handle at the lower left; tap or swipe it out for the live reactions. Tucks itself away again. */
@Composable
private fun ReactionsFlyout(party: Party, myId: String, modifier: Modifier) {
    var out by remember { mutableStateOf(false) }
    var lastTap by remember { mutableLongStateOf(0L) }
    LaunchedEffect(out, lastTap) { if (out) { delay(5_000); out = false } }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        AnimatedVisibility(out, enter = slideInHorizontally { -it } + fadeIn(), exit = slideOutHorizontally { -it } + fadeOut()) {
            Row(
                Modifier.padding(start = 4.dp).clip(RoundedCornerShape(28.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Chat.QUICK.forEach { e ->
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable {
                        lastTap = System.currentTimeMillis()
                        party.burst(e)
                        myBursts.tryEmit(Burst(e, myId))
                    }, contentAlignment = Alignment.Center) { Text(e, fontSize = 26.sp) }
                }
            }
        }
        Box(
            Modifier.padding(start = if (out) 4.dp else 0.dp).width(18.dp).height(56.dp)
                .clip(RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp))
                .background(Color.White.copy(alpha = if (out) 0.35f else 0.22f))
                .clickable { out = !out; lastTap = System.currentTimeMillis() }
                .pointerInput(Unit) {
                    detectDragGestures { change, d -> change.consume(); if (d.x > 4) out = true else if (d.x < -4) out = false }
                }
                .semantics { contentDescription = if (out) "Hide live reactions" else "Live reactions" },
            contentAlignment = Alignment.Center,
        ) { Text(if (out) "‹" else "›", color = Color.White, fontSize = 18.sp) }
    }
}
