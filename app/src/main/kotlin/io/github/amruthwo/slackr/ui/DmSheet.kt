// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.amruthwo.slackr.core.DmMsg
import io.github.amruthwo.slackr.core.party.Party
import java.text.DateFormat
import java.util.Date

/** Per person: the newest private message read on this screen (wall ms). */
internal val dmRead = mutableStateMapOf<String, Long>()

internal fun unreadDms(dms: List<DmMsg>, peer: String? = null): Int =
    dms.count { !it.mine && (peer == null || it.peer == peer) && it.atMs > (dmRead[it.peer] ?: 0L) }

/** A private conversation with [peer], sealed so only the two of you can read it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DmSheet(party: Party, peer: String, onClose: () -> Unit) {
    val sheet = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    val all by party.dms.collectAsState()
    val roster by party.roster.collectAsState()
    val who = roster.firstOrNull { it.profile.nodeId == peer }?.profile
    val msgs = remember(all, peer) { all.filter { it.peer == peer } }
    LaunchedEffect(msgs.size) { msgs.lastOrNull { !it.mine }?.let { dmRead[peer] = maxOf(dmRead[peer] ?: 0L, it.atMs) } }
    var text by remember { mutableStateOf("") }
    var showCode by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val perms = rememberPerms(party)
    val list = rememberLazyListState()
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) list.animateScrollToItem(0) }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).imePadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(who?.emoji ?: "🙂", who?.color ?: io.github.amruthwo.slackr.core.ProfileColor.BLUE, null, 40.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(who?.name ?: "Not here right now", style = MaterialTheme.typography.titleMedium)
                    Text("🔒 Only the two of you can read these", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { showCode = !showCode }) { Text("Check") }
            }
            if (showCode) {
                val code = party.dmSafetyCode(peer)
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(code ?: "—", style = MaterialTheme.typography.headlineSmall)
                        Text(if (code != null) "Ask ${who?.name?.substringBefore(' ') ?: "them"} to tap Check too. If you both see these numbers, nobody in between can read your messages."
                            else "They're on an app that can't get private messages yet.",
                            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = true,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(msgs.asReversed(), key = { it.msgId }) { m -> DmBubble(m) }
                if (msgs.isEmpty()) item {
                    Text("Say hi. These messages stay on your two phones and vanish when the party ends.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp))
                }
            }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp)) }
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                fun send() {
                    if (text.isBlank()) return
                    if (perms.muted != null && !perms.state.isMod(peer)) { problem = "You're muted: you can only message moderators for now."; return }
                    if (party.sendDm(peer, text)) { text = ""; problem = null }
                    else problem = if (who == null) "They've left the party." else "${who.name} can't get private messages (an older app)."
                }
                OutlinedTextField(
                    text, { text = it.take(io.github.amruthwo.slackr.core.Chat.MAX_TEXT) },
                    placeholder = { Text("Private message") }, maxLines = 4, shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { send() }),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
                Spacer(Modifier.width(6.dp))
                FilledIconButton(onClick = ::send, enabled = text.isNotBlank(), modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.Send, "Send")
                }
            }
        }
    }
}

@Composable
private fun DmBubble(m: DmMsg) {
    val time = remember(m.atMs) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(m.atMs)) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
        Column(horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start, modifier = Modifier.widthIn(max = 300.dp)) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (m.mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(chatText(m.text, emptyList(), MaterialTheme.colorScheme.primary), modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
            Text(time, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
        }
    }
}
