// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.slackr.Prefs
import io.github.amruthwo.slackr.core.Burst
import io.github.amruthwo.slackr.core.Chat
import io.github.amruthwo.slackr.core.ChatMsg
import io.github.amruthwo.slackr.core.CmdAction
import io.github.amruthwo.slackr.core.Member
import io.github.amruthwo.slackr.core.party.Party
import io.github.amruthwo.slackr.party.Parties
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import kotlin.random.Random

/** This phone's own live reactions, shown at once (the host doesn't echo them back). */
internal val myBursts = MutableSharedFlow<Burst>(extraBufferCapacity = 16)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatTab(party: Party, modifier: Modifier = Modifier) {
    val messages by party.chat.collectAsState()
    val roster by party.roster.collectAsState()
    val me by party.me.collectAsState()
    val typing by party.typing.collectAsState()
    val state by party.state.collectAsState()
    val draft = androidx.compose.foundation.text.input.rememberTextFieldState()
    val context = androidx.compose.ui.platform.LocalContext.current
    var sendingPicture by remember { mutableStateOf(false) }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var pictureProblem by remember { mutableStateOf<String?>(null) }
    var replyTo by remember { mutableStateOf<ChatMsg?>(null) }
    var reactBar by remember { mutableStateOf(false) }
    var lastTyping by remember { mutableLongStateOf(0L) }
    val perms = rememberPerms(party)
    var lastSent by remember { mutableLongStateOf(0L) }
    var slowNote by remember { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val byId = remember(messages) { messages.associateBy { it.msgId } }
    val names = remember(roster) { roster.map { it.profile.name } }

    // Stay at the newest message when one arrives (the list is upside down, so that's item 0).
    LaunchedEffect(messages.size) { if (list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0) }

    // "Spicy Walrus is typing…" for 4 s after their last keystroke.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(typing) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    val typers = typing.filter { now - it.value < 4_000 && it.key != me.nodeId }.keys
        .mapNotNull { id -> roster.firstOrNull { it.profile.nodeId == id }?.profile?.name?.substringBefore(' ') }

    fun send() {
        val text = draft.text.toString().trim()
        if (text.isEmpty()) return
        // Slow mode: the host would drop a message sent too soon, so keep it in the box until it may go.
        val slow = perms.state.slowModeSec
        if (slow > 0 && !perms.isMod) {
            val wait = slow - (System.currentTimeMillis() - lastSent) / 1000
            if (wait > 0) { slowNote = "Slow mode: you can send again in $wait s"; return }
            lastSent = System.currentTimeMillis()
        }
        slowNote = null
        party.sendChat(text, replyTo?.msgId)
        draft.clearText(); replyTo = null
        scope.launch { list.animateScrollToItem(0) }
    }

    // A picture or GIF: shrink if needed, upload to the host, then send it with whatever's typed as its caption.
    fun sendPicture(uri: android.net.Uri) {
        if (sendingPicture) return
        sendingPicture = true; pictureProblem = null
        scope.launch {
            val p = preparePicture(context, uri)
            val img = p?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { party.uploadImage(it.bytes) } }
            if (img == null) pictureProblem = if (p == null) "Couldn't read that picture (pictures up to 8 MB)." else "Couldn't send the picture. Try again?"
            else {
                party.sendChat(draft.text.toString().trim(), replyTo?.msgId, img.copy(width = p.width, height = p.height))
                draft.clearText(); replyTo = null
                list.animateScrollToItem(0)
            }
            sendingPicture = false
        }
    }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let(::sendPicture) }
    LaunchedEffect(draft) {
        androidx.compose.runtime.snapshotFlow { draft.text.toString() }.collect {
            val t = System.currentTimeMillis()
            if (it.isNotBlank() && t - lastTyping > 3_000) { lastTyping = t; party.typing() }
        }
    }

    Column(modifier) {
        perms.state.pinned?.let(byId::get)?.takeIf { !it.deleted }?.let { p -> PinnedBar(p, perms.isMod) { party.moderate(io.github.amruthwo.slackr.core.ModCmd(io.github.amruthwo.slackr.core.ModAction.UNPIN)) } }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (messages.isEmpty()) {
                Text("Say hi! Type @1:23 to point at a moment in the video.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp))
            }
            val reversed = remember(messages) { messages.asReversed() }
            LazyColumn(Modifier.fillMaxSize(), state = list, reverseLayout = true,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                items(reversed.size, key = { reversed[it].msgId }) { i ->
                    val m = reversed[i]
                    val prev = reversed.getOrNull(i + 1) // older
                    val first = prev == null || prev.author != m.author || m.sentAtMs - prev.sentAtMs > 5 * 60_000 || prev.deleted || prev.system
                    if (m.system) SystemLine(m, Modifier.animateItem()) else Message(party, m, mine = m.author == me.nodeId, first = first, roster = roster, names = names, myName = me.name,
                        quoted = m.replyTo?.let(byId::get), isHost = perms.isMod, currentItem = state.itemId, myId = me.nodeId,
                        onReply = { replyTo = it }, modifier = Modifier.animateItem())
                }
            }
        }
        if (typers.isNotEmpty()) {
            Text(
                when (typers.size) { 1 -> "${typers[0]} is typing…"; 2 -> "${typers[0]} and ${typers[1]} are typing…"; else -> "Several people are typing…" },
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        HorizontalDivider()
        if (sendingPicture || pictureProblem != null) {
            Text(pictureProblem ?: "Sending picture…", style = MaterialTheme.typography.labelMedium,
                color = if (pictureProblem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
        replyTo?.let { r ->
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(32.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text("Replying to ${r.authorName}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(r.text.ifEmpty { if (r.image != null) "Picture" else "" }, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { replyTo = null }) { Icon(Icons.Rounded.Close, "Cancel reply") }
            }
        }
        val muted = perms.muted
        if (muted != null) {
            // Muted: no composer, just why and for how long. (The host drops their messages anyway.)
            Text(muteNote(muted, perms.meshNs), color = LocalSemantic.current.mod, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().padding(16.dp))
        } else Column {
        (slowNote ?: perms.state.slowModeSec.takeIf { it > 0 && !perms.isMod }?.let { "Slow mode: one message every $it s" })?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }
        if (reactBar) {
            // Live reactions: float over everyone's video.
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Chat.QUICK.forEach { e ->
                    Box(Modifier.size(44.dp).clip(CircleShape).combinedClickable(onClick = {
                        party.burst(e)
                        myBursts.tryEmit(Burst(e, me.nodeId))
                    }), contentAlignment = Alignment.Center) { Text(e, fontSize = 24.sp) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { reactBar = !reactBar }) {
                Text(if (reactBar) "✕" else "😊", fontSize = if (reactBar) 18.sp else 22.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedTextField(
                draft,
                placeholder = { Text("Message") },
                lineLimits = androidx.compose.foundation.text.input.TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                inputTransformation = androidx.compose.foundation.text.input.InputTransformation.maxLengthTrim(Chat.MAX_TEXT),
                shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                onKeyboardAction = { send() },
                trailingIcon = {
                    IconButton(onClick = {
                        pick.launch(androidx.activity.result.PickVisualMediaRequest(
                            androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }, enabled = !sendingPicture) { Icon(Glyphs.Picture, "Send a picture") }
                },
                // GIFs and stickers from the keyboard (Gboard's GIF search, for one) arrive here.
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).contentReceiver { content ->
                    if (!content.hasMediaType(androidx.compose.foundation.content.MediaType.Image)) return@contentReceiver content
                    // Gboard keeps its GIF panel open after inserting; close the keyboard so the chat shows.
                    content.consume { item -> item.uri?.let { sendPicture(it); keyboard?.hide(); focus.clearFocus(); true } ?: false }
                },
            )
            Spacer(Modifier.width(6.dp))
            // A squircle that rounds into a circle once there's something to send, and squishes on the press.
            val ready = draft.text.isNotBlank()
            val pop by androidx.compose.animation.core.animateFloatAsState(if (ready) 1f else 0.86f,
                androidx.compose.animation.core.spring(dampingRatio = 0.4f, stiffness = 400f), label = "send")
            FilledIconButton(onClick = ::send, enabled = ready, shapes = androidx.compose.material3.IconButtonDefaults.shapes(
                    shape = if (ready) CircleShape else androidx.compose.foundation.shape.RoundedCornerShape(14.dp)),
                modifier = Modifier.size(48.dp).graphicsLayer { scaleX = pop; scaleY = pop }) {
                Icon(Icons.AutoMirrored.Rounded.Send, "Send")
            }
        }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Message(
    party: Party, m: ChatMsg, mine: Boolean, first: Boolean, roster: List<Member>, names: List<String>, myName: String,
    quoted: ChatMsg?, isHost: Boolean, currentItem: String?, myId: String, onReply: (ChatMsg) -> Unit, modifier: Modifier,
) {
    val member = roster.firstOrNull { it.profile.nodeId == m.author }?.profile
    val mentioned = !mine && Chat.mentions(m.text, myName)
    var menu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val clipScope = androidx.compose.runtime.rememberCoroutineScope()
    val accent = MaterialTheme.colorScheme.primary
    val time = remember(m.sentAtMs) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(m.sentAtMs)) }
    Row(
        modifier.fillMaxWidth().padding(top = if (first) 10.dp else 2.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!mine) {
            if (first) Avatar(member?.emoji ?: "🙂", member?.color ?: io.github.amruthwo.slackr.core.ProfileColor.entries.first(), null, 32.dp)
            else Spacer(Modifier.width(32.dp))
            Spacer(Modifier.width(8.dp))
        }
        Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start, modifier = Modifier.widthIn(max = 300.dp)) {
            if (first) {
                Text(if (mine) time else "${member?.name ?: m.authorName} · $time", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
            }
            Box {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = when {
                        m.deleted -> Color.Transparent
                        mine -> MaterialTheme.colorScheme.primaryContainer
                        mentioned -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = if (m.deleted) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
                    modifier = Modifier.clip(RoundedCornerShape(18.dp))
                        .combinedClickable(enabled = !m.deleted, onClick = {}, onLongClick = { menu = true }, onDoubleClick = { party.react(m.msgId, "❤️") }),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        if (m.deleted) {
                            Text("Message deleted", fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium)
                            return@Column
                        }
                        quoted?.let { q ->
                            Row(Modifier.padding(bottom = 4.dp)) {
                                Box(Modifier.width(3.dp).height(30.dp).background(accent.copy(alpha = 0.6f), RoundedCornerShape(2.dp)))
                                Column(Modifier.padding(start = 6.dp)) {
                                    Text(q.authorName, style = MaterialTheme.typography.labelSmall, color = accent, maxLines = 1)
                                    Text(if (q.deleted) "Message deleted" else q.text.ifEmpty { if (q.image != null) "Picture" else "" }, style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        m.image?.let { ChatPicture(party, it, Modifier.padding(bottom = if (m.text.isEmpty()) 0.dp else 6.dp)) }
                        if (m.text.isNotEmpty()) Text(chatText(m.text, names, accent), style = MaterialTheme.typography.bodyMedium)
                        m.ask?.let { AskCard(party, m.msgId, it, canDecline = isHost) }
                        m.videoRef?.let { ref ->
                            val here = ref.itemId == currentItem
                            Surface(
                                shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer,
                                onClick = {
                                    // Jump everyone there: seek if it's what's playing, else play that video from that moment.
                                    if (here) Parties.command(CmdAction.SEEK, positionMs = ref.positionMs)
                                    else Parties.command(CmdAction.PLAY_NOW, itemId = ref.itemId, positionMs = ref.positionMs)
                                },
                                modifier = Modifier.padding(top = 6.dp),
                            ) {
                                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Glyphs.Play, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        Chat.format(ref.positionMs) + if (here || ref.title.isEmpty()) "" else " · ${ref.title}",
                                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        Chat.QUICK.forEach { e ->
                            Box(Modifier.size(40.dp).clip(CircleShape).combinedClickable(onClick = { menu = false; party.react(m.msgId, e) }),
                                contentAlignment = Alignment.Center) { Text(e, fontSize = 22.sp) }
                        }
                    }
                    DropdownMenuItem(text = { Text("Reply") }, onClick = { menu = false; onReply(m) })
                    DropdownMenuItem(text = { Text("Copy text") }, onClick = { menu = false; clipScope.launch { clipboard.setClipEntry(androidx.compose.ui.platform.ClipEntry(android.content.ClipData.newPlainText("message", m.text))) } })
                    if (isHost) DropdownMenuItem(text = { Text("Pin to the top") },
                        onClick = { menu = false; party.moderate(io.github.amruthwo.slackr.core.ModCmd(io.github.amruthwo.slackr.core.ModAction.PIN, msgId = m.msgId)) })
                    if (mine || isHost) DropdownMenuItem(text = { Text(if (mine) "Delete" else "Delete for everyone") },
                        onClick = { menu = false; party.deleteChat(m.msgId) })
                }
            }
            if (m.reactions.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.offset(y = (-4).dp).padding(horizontal = 6.dp)) {
                    m.reactions.forEach { (e, who) ->
                        val minePick = myId in who
                        Surface(
                            shape = CircleShape,
                            color = if (minePick) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                            border = androidx.compose.foundation.BorderStroke(1.dp,
                                if (minePick) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant),
                            onClick = { party.react(m.msgId, e) },
                        ) {
                            Text(if (who.size > 1) "$e ${who.size}" else e, style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                        }
                    }
                }
            }
        }
    }
}

private val token = Regex(
    """`([^`\n]+)`|\*([^*\n]+)\*|(?<![\w])_([^_\n]+)_(?![\w])|(https?://[^\s<>"]+[^\s<>".,;:!?)\]'])|(?<![\w@])(@\d{1,2}(?::\d{2}){1,2})\b|(?<![\w])(@[\p{L}\p{N}][\p{L}\p{N}_-]*)""",
)

/** Markdown-lite: `code`, *bold*, _italic_, links, @mentions and @1:23 stamps. */
internal fun chatText(text: String, names: List<String>, accent: Color): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (m in token.findAll(text)) {
        append(text, at, m.range.first)
        val g = m.groups
        when {
            g[1] != null -> pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = accent.copy(alpha = 0.10f))).also { append(g[1]!!.value) }.also { pop() }
            g[2] != null -> { pushStyle(SpanStyle(fontWeight = FontWeight.Bold)); append(g[2]!!.value); pop() }
            g[3] != null -> { pushStyle(SpanStyle(fontStyle = FontStyle.Italic)); append(g[3]!!.value); pop() }
            g[4] != null -> {
                pushLink(LinkAnnotation.Url(g[4]!!.value, TextLinkStyles(SpanStyle(color = accent, textDecoration = TextDecoration.Underline))))
                append(g[4]!!.value); pop()
            }
            g[5] != null -> { pushStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)); append(g[5]!!.value); pop() }
            g[6] != null -> {
                val word = g[6]!!.value.drop(1)
                val known = names.any { it.substringBefore(' ').equals(word, ignoreCase = true) }
                if (known) { pushStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)); append(g[6]!!.value); pop() }
                else append(g[6]!!.value)
            }
        }
        at = m.range.last + 1
    }
    append(text, at, text.length)
}

/** Live reactions floating up the right side of the video for 2 s. */
@Composable
internal fun BurstLayer(party: Party, modifier: Modifier = Modifier) {
    val on by Prefs.showBursts.collectAsState()
    if (!on) return
    data class Floater(val id: Long, val emoji: String, val x: Float, val wobble: Float)
    val floaters = remember { mutableStateListOf<Floater>() }
    LaunchedEffect(party) {
        var n = 0L
        merge(party.bursts, myBursts).collect { b ->
            if (floaters.size < 24) floaters += Floater(n++, b.emoji, 0.62f + Random.nextFloat() * 0.3f, Random.nextFloat() * 2 - 1)
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight
        floaters.forEach { f ->
            androidx.compose.runtime.key(f.id) {
                val t = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    t.animateTo(1f, tween(2_000, easing = LinearOutSlowInEasing))
                    floaters.remove(f)
                }
                Text(
                    f.emoji, fontSize = 30.sp,
                    modifier = Modifier.offset(x = w * f.x + 12.dp * f.wobble * kotlin.math.sin(t.value * 6f), y = h * (0.85f - 0.7f * t.value))
                        .graphicsLayer {
                            alpha = if (t.value < 0.7f) 1f else (1f - t.value) / 0.3f
                            val s = 0.6f + 0.6f * minOf(1f, t.value * 5f)
                            scaleX = s; scaleY = s
                        },
                )
            }
        }
    }
}

/** A quiet line from the party itself, such as "Mo muted Ann for 5 minutes". */
@Composable
private fun SystemLine(m: ChatMsg, modifier: Modifier) {
    Text(m.text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp))
}

/** The pinned message, kept above the chat. Moderators can unpin it. */
@Composable
private fun PinnedBar(m: ChatMsg, canUnpin: Boolean, onUnpin: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("📌", fontSize = 16.sp)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(m.authorName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(m.text.ifEmpty { if (m.image != null) "Picture" else "" }, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
            if (canUnpin) IconButton(onClick = onUnpin) { Icon(Icons.Rounded.Close, "Unpin") }
        }
    }
}

/**
 * A browser asking the party to download a link (see [io.github.amruthwo.slackr.core.LinkAsk]): what it is, and Accept
 * for phones that can download it; the host and moderators can decline it.
 */
@Composable
private fun AskCard(party: Party, msgId: String, a: io.github.amruthwo.slackr.core.LinkAsk, canDecline: Boolean) {
    val L = io.github.amruthwo.slackr.core.LinkAsk
    val thumb by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, a.thumb) {
        val u = a.thumb.ifEmpty { null } ?: return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val c = java.net.URL(u).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 8_000; c.readTimeout = 8_000
                c.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
    }
    val quality = runCatching { io.github.amruthwo.slackr.share.Downloads.Quality.valueOf(a.quality).short }.getOrDefault(a.quality)
    Column(Modifier.padding(top = 2.dp).widthIn(min = 220.dp)) {
        Text("Can someone download this?", style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Box(Modifier.width(96.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center) {
                thumb?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize()) }
                    ?: Icon(Glyphs.Play, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.padding(start = 10.dp).weight(1f, fill = false)) {
                Text(a.title.ifEmpty { a.url.removePrefix("https://").removePrefix("http://").removePrefix("www.") }, style = MaterialTheme.typography.labelLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(quality, a.durationMs.takeIf { it > 0 }?.let { Chat.format(it) }).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val status = when (a.state) {
            L.OPEN -> if (io.github.amruthwo.slackr.share.AskTaker.canTake) null else "Waiting for a phone that can download it."
            L.TAKEN -> "${a.takenName} is downloading it" + if (a.percent >= 0) " · ${a.percent.toInt()}%" else "…"
            L.DONE -> "${a.takenName} downloaded it."
            else -> a.error ?: "Not downloaded."
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)) }
        if (a.state == L.TAKEN) {
            if (a.percent >= 0) androidx.compose.material3.LinearProgressIndicator(progress = { a.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            else androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        val accept = a.state == L.OPEN && io.github.amruthwo.slackr.share.AskTaker.canTake
        val decline = a.active && canDecline
        if (accept || decline) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (accept) androidx.compose.material3.Button(onClick = { party.answerAsk(io.github.amruthwo.slackr.core.AskAnswer(msgId, "take")) },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF2EB67D), contentColor = Color.White),
                modifier = Modifier.weight(1f).height(40.dp)) { io.github.amruthwo.slackr.ui.FitText("Accept") }
            if (decline) androidx.compose.material3.Button(onClick = { party.answerAsk(io.github.amruthwo.slackr.core.AskAnswer(msgId, "decline")) },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFE01E5A), contentColor = Color.White),
                modifier = Modifier.weight(1f).height(40.dp)) { io.github.amruthwo.slackr.ui.FitText("Decline") }
        }
    }
}
