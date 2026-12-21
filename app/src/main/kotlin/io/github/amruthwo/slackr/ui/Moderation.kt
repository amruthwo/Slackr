// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.amruthwo.slackr.core.ModAction
import io.github.amruthwo.slackr.core.ModCmd
import io.github.amruthwo.slackr.core.ModState
import io.github.amruthwo.slackr.core.Mute
import io.github.amruthwo.slackr.core.PartyMode
import io.github.amruthwo.slackr.core.Profile
import io.github.amruthwo.slackr.core.party.Party
import kotlinx.coroutines.delay

/** What this device's person may do right now, from the party's rules. Re-checked every second (mutes run out). */
internal data class Perms(
    val mode: PartyMode,
    val isOwner: Boolean,
    val isMod: Boolean,
    val muted: Mute?,
    /** Play, pause, seek, skip, reorder, remove. */
    val canControl: Boolean,
    /** Adding a video goes straight in (else it's a suggestion). */
    val addsDirectly: Boolean,
    val state: ModState,
    val meshNs: Long,
)

@Composable
internal fun rememberPerms(party: Party): Perms {
    val s by party.mod.collectAsState()
    val me by party.me.collectAsState()
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { delay(1_000); tick++ } }
    val now = party.meshNow() ?: 0L
    val owner = me.nodeId == s.owner || (s.owner.isEmpty() && party.isHost)
    val mod = owner || me.nodeId in s.moderators
    val muted = if (now > 0 || tick >= 0) s.muteOf(me.nodeId, now) else null
    return Perms(
        mode = s.mode, isOwner = owner, isMod = mod, muted = muted,
        canControl = muted == null && (mod || s.mode == PartyMode.OPEN),
        addsDirectly = muted == null && (mod || s.mode == PartyMode.OPEN || s.autoApprove),
        state = s, meshNs = now,
    )
}

/** "Muted by Mo · 4:12 left", or "until a moderator unmutes you". */
internal fun muteNote(m: Mute, meshNs: Long): String {
    val until = m.untilMeshNs ?: return "Muted by ${m.byName} until a moderator unmutes you"
    val left = ((until - meshNs) / 1_000_000_000L).coerceAtLeast(0)
    return "Muted by ${m.byName} · %d:%02d left".format(left / 60, left % 60)
}

/** The party's rules, for the owner and moderators: mode, suggestions, joiners and slow mode. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RulesSheet(party: Party, perms: Perms, onClose: () -> Unit) {
    val s = perms.state
    val sheet = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Party rules", style = MaterialTheme.typography.headlineSmall)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Mode", style = MaterialTheme.typography.titleSmall)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    PartyMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = s.mode == m, enabled = perms.isOwner,
                            onClick = { party.moderate(ModCmd(ModAction.SET_MODE, mode = m)) },
                            shape = SegmentedButtonDefaults.itemShape(i, PartyMode.entries.size),
                        ) { FitText(if (m == PartyMode.OPEN) "Open" else "Moderated") }
                    }
                }
                Text(
                    if (s.mode == PartyMode.OPEN) "Everyone drives: anyone adds, plays, pauses, skips and reorders."
                    else "Everyone suggests videos; moderators add them and run the playlist. Moderators can also mute and remove people.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!perms.isOwner) Text("Only the host changes the mode.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
            if (s.mode == PartyMode.MODERATED) SwitchRow("Add suggestions straight away", "Moderators can still remove them.", s.autoApprove) {
                party.moderate(ModCmd(ModAction.SET_AUTO_APPROVE, flag = it))
            }
            SwitchRow("Approve new joiners", "Someone new waits in the lobby until you let them in, even with the invite.", s.approveJoiners) {
                party.moderate(ModCmd(ModAction.SET_APPROVE_JOINERS, flag = it))
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Slow mode", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 10, 30, 60).forEach { secs ->
                        FilterChip(s.slowModeSec == secs, onClick = { party.moderate(ModCmd(ModAction.SET_SLOW_MODE, seconds = secs)) },
                            label = { Text(if (secs == 0) "Off" else "$secs s") })
                    }
                }
                Text("How often people who aren't moderators can send a message.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (s.bans.isNotEmpty()) Text("${s.bans.size} banned. A banned person could come back with a new identity; with " +
                "\"Approve new joiners\" on, they'd wait in the lobby.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRow(title: String, body: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, onChange)
    }
}

/** A moderator's menu for one person in People. */
@Composable
internal fun PersonMenu(party: Party, perms: Perms, p: Profile, open: Boolean, onDismiss: () -> Unit) {
    val s = perms.state
    val muted = s.muteOf(p.nodeId, perms.meshNs) != null
    val theyMod = p.nodeId in s.moderators
    // Owner always; other moderators in moderated mode, and not on the owner or each other.
    val canPeople = perms.isOwner || (perms.isMod && s.mode == PartyMode.MODERATED && !theyMod && p.nodeId != s.owner)
    fun go(cmd: ModCmd) { party.moderate(cmd); onDismiss() }
    DropdownMenu(open, onDismissRequest = onDismiss) {
        if (canPeople) {
            if (muted) DropdownMenuItem(text = { Text("Unmute") }, onClick = { go(ModCmd(ModAction.UNMUTE, p.nodeId)) })
            else {
                DropdownMenuItem(text = { Text("Mute for 60 seconds") }, onClick = { go(ModCmd(ModAction.MUTE, p.nodeId, seconds = 60)) })
                DropdownMenuItem(text = { Text("Mute for 5 minutes") }, onClick = { go(ModCmd(ModAction.MUTE, p.nodeId, seconds = 300)) })
                DropdownMenuItem(text = { Text("Mute until I lift it") }, onClick = { go(ModCmd(ModAction.MUTE, p.nodeId)) })
            }
        }
        if (perms.isOwner && !p.isWeb) {
            DropdownMenuItem(text = { Text("Make them the owner") }, onClick = { go(ModCmd(ModAction.TRANSFER_OWNER, p.nodeId)) })
        }
        if (perms.isOwner) {
            if (theyMod) DropdownMenuItem(text = { Text("Remove as moderator") }, onClick = { go(ModCmd(ModAction.REMOVE_MOD, p.nodeId)) })
            else DropdownMenuItem(text = { Text("Make a moderator") }, onClick = { go(ModCmd(ModAction.ADD_MOD, p.nodeId)) })
        }
        if (canPeople) {
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Remove from the party") }, onClick = { go(ModCmd(ModAction.KICK, p.nodeId)) })
            DropdownMenuItem(text = { Text("Ban", color = LocalSemantic.current.mod) }, onClick = { go(ModCmd(ModAction.BAN, p.nodeId)) })
        }
    }
}
