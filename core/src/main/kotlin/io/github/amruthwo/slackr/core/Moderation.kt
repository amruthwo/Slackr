// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Open: everyone drives. Moderated: everyone suggests videos, moderators run the playlist and keep order. */
@Serializable
enum class PartyMode { OPEN, MODERATED }

/** A muted person: no chat (except DMs to moderators), no playlist changes. [untilMeshNs] null = until lifted. */
@Serializable
data class Mute(val nodeId: String, val by: String, val byName: String, val untilMeshNs: Long? = null)

/** A video someone suggested in moderated mode, waiting for a moderator. */
@Serializable
data class Suggestion(val item: Item, val byName: String, val atMs: Long = 0)

/**
 * The party's rules and who keeps them, from the host to everyone (`mod`). Until the mesh (Phase 5) there's one
 * referee, the host, so it isn't signed: the host enforces it on every message, so a modified app can't get round it.
 */
@Serializable @SerialName("mod")
data class ModState(
    val version: Long = 0,
    val mode: PartyMode = PartyMode.OPEN,
    val owner: String = "",
    val moderators: List<String> = emptyList(),
    val mutes: List<Mute> = emptyList(),
    val bans: List<String> = emptyList(),
    val suggestions: List<Suggestion> = emptyList(),
    /** Moderated mode: add suggestions straight away anyway (moderators can still remove them). */
    val autoApprove: Boolean = false,
    /** New faces wait in the lobby until a moderator lets them in, even with the invite. */
    val approveJoiners: Boolean = false,
    /** Seconds between messages for people who aren't moderators; 0 = off. */
    val slowModeSec: Int = 0,
    val pinned: String? = null,
    /** Signed by the host (SPEC §7): its Ed25519 public key and the signature, both base64. See [ModSig]. */
    val signer: String = "",
    val sig: String = "",
) : Msg {
    fun isMod(nodeId: String) = nodeId == owner || nodeId in moderators
    fun muteOf(nodeId: String, meshNs: Long): Mute? =
        mutes.firstOrNull { it.nodeId == nodeId && (it.untilMeshNs == null || it.untilMeshNs > meshNs) }
}

@Serializable
enum class ModAction {
    SET_MODE, ADD_MOD, REMOVE_MOD, MUTE, UNMUTE, KICK, BAN, UNBAN, APPROVE, REJECT,
    SET_AUTO_APPROVE, SET_APPROVE_JOINERS, SET_SLOW_MODE, PIN, UNPIN, DELETE_MSG,
    /** The owner hands ownership to [ModCmd.target] (and stays a moderator). */
    TRANSFER_OWNER,
}

/** A moderation request, node → host. */
@Serializable @SerialName("modCmd")
data class ModCmd(
    val action: ModAction,
    val target: String? = null,
    /** MUTE: seconds, or null for "until lifted". SET_SLOW_MODE: seconds between messages. */
    val seconds: Int? = null,
    val mode: PartyMode? = null,
    val flag: Boolean? = null,
    /** APPROVE / REJECT: the suggested item. */
    val itemId: String? = null,
    /** PIN / DELETE_MSG. */
    val msgId: String? = null,
    /** Signed by whoever asks (phones), so a bridge in between can't make one up: see [ModSig]. */
    val by: String = "",
    val atMs: Long = 0,
    val key: String = "",
    val sig: String = "",
) : Msg

/** Host → a joiner it's holding in the lobby (approve-joiners mode). */
@Serializable @SerialName("held")
data class Held(val reason: String = "") : Msg

/** What the host makes of a playlist command. */
enum class Verdict { ALLOW, SUGGEST, DENY }

/**
 * The rules (SPEC §7), and their state. Pure: the host feeds it what happens and does what it says.
 * [nowNs] is mesh time.
 */
class Moderation(owner: String, private val nowNs: () -> Long, private val wallMs: () -> Long = System::currentTimeMillis) {
    var state = ModState(owner = owner)
        private set
    private val lastChat = HashMap<String, Long>()

    private fun set(s: ModState) { state = s.copy(version = state.version + 1) }

    fun isMod(nodeId: String) = state.isMod(nodeId)
    fun muted(nodeId: String) = state.muteOf(nodeId, nowNs())
    fun banned(nodeId: String) = nodeId in state.bans

    fun roleOf(nodeId: String) = when {
        nodeId == state.owner -> Role.OWNER
        nodeId in state.moderators -> Role.MODERATOR
        else -> Role.MEMBER
    }

    /** May [nodeId] do [action] to the playlist? ADD by a member in moderated mode becomes a suggestion. */
    @Synchronized fun playlist(nodeId: String, action: CmdAction): Verdict {
        if (muted(nodeId) != null) return Verdict.DENY
        if (isMod(nodeId)) return Verdict.ALLOW
        return when {
            action in MOD_ONLY -> Verdict.DENY
            state.mode == PartyMode.OPEN -> Verdict.ALLOW
            action == CmdAction.ADD -> if (state.autoApprove) Verdict.ALLOW else Verdict.SUGGEST
            else -> Verdict.DENY
        }
    }

    /** May [nodeId] post to the group chat now? (Muted, or slow mode.) Remembers the time if so. */
    @Synchronized fun chat(nodeId: String): Boolean {
        if (muted(nodeId) != null) return false
        if (isMod(nodeId) || state.slowModeSec <= 0) return true
        val now = wallMs()
        val last = lastChat[nodeId]
        if (last != null && now - last < state.slowModeSec * 1000L) return false
        lastChat[nodeId] = now
        return true
    }

    /** Muted people can still message moderators privately (to sort it out). */
    fun dm(from: String, to: String) = muted(from) == null || isMod(to)

    @Synchronized fun suggest(item: Item, byName: String) {
        if (state.suggestions.any { it.item.itemId == item.itemId }) return
        set(state.copy(suggestions = (state.suggestions + Suggestion(item, byName, wallMs())).takeLast(100)))
    }

    /** What a moderation request did, for the host to act on and announce. */
    sealed interface Outcome {
        data object Done : Outcome
        data class Approved(val item: Item) : Outcome
        data class Kick(val nodeId: String) : Outcome
        data class Announce(val text: String) : Outcome
        data class DeleteMsg(val msgId: String) : Outcome
    }

    /**
     * Applies [cmd] from [by] (named [byName]); null if they may not, or it changes nothing.
     * [nameOf] gives a person's name for the chat notes.
     */
    @Synchronized fun apply(by: String, byName: String, cmd: ModCmd, nameOf: (String) -> String): Outcome? {
        val s = state
        val owner = by == s.owner
        val mod = s.isMod(by)
        // In open mode only the owner moderates people; in moderated mode, every moderator.
        val canPeople = owner || (mod && s.mode == PartyMode.MODERATED)
        val target = cmd.target
        fun protectedTarget() = target == null || target == s.owner || (target in s.moderators && !owner)
        return when (cmd.action) {
            ModAction.TRANSFER_OWNER -> {
                if (!owner || target == null || target == s.owner) return null
                set(s.copy(owner = target, moderators = (s.moderators - target) + s.owner))
                Outcome.Announce("$byName made ${nameOf(target)} the owner.")
            }
            ModAction.SET_MODE -> {
                val m = cmd.mode ?: return null
                if (!owner || m == s.mode) return null
                set(s.copy(mode = m))
                Outcome.Announce(if (m == PartyMode.MODERATED) "$byName switched to moderated mode: suggest videos, moderators add them."
                    else "$byName switched to open mode: everyone drives.")
            }
            ModAction.ADD_MOD -> {
                if (!owner || target == null || target == s.owner || target in s.moderators) return null
                set(s.copy(moderators = s.moderators + target))
                Outcome.Announce("${nameOf(target)} is now a moderator.")
            }
            ModAction.REMOVE_MOD -> {
                if (!owner || target !in s.moderators) return null
                set(s.copy(moderators = s.moderators - target!!))
                Outcome.Announce("${nameOf(target)} is no longer a moderator.")
            }
            ModAction.MUTE -> {
                if (!canPeople || protectedTarget()) return null
                val secs = cmd.seconds?.coerceIn(10, 24 * 3600)
                val until = secs?.let { nowNs() + it * 1_000_000_000L }
                set(s.copy(mutes = s.mutes.filter { it.nodeId != target } + Mute(target!!, by, byName, until)))
                Outcome.Announce("$byName muted ${nameOf(target)} ${muteLength(secs)}.")
            }
            ModAction.UNMUTE -> {
                if (!canPeople || s.mutes.none { it.nodeId == target }) return null
                set(s.copy(mutes = s.mutes.filter { it.nodeId != target }))
                Outcome.Announce("$byName unmuted ${nameOf(target!!)}.")
            }
            ModAction.KICK -> {
                if (!canPeople || protectedTarget()) return null
                Outcome.Kick(target!!)
            }
            ModAction.BAN -> {
                if (!canPeople || protectedTarget() || target in s.bans) return null
                set(s.copy(bans = s.bans + target!!, moderators = s.moderators - target))
                Outcome.Kick(target)
            }
            ModAction.UNBAN -> {
                if (!canPeople || target !in s.bans) return null
                set(s.copy(bans = s.bans - target!!))
                Outcome.Done
            }
            ModAction.APPROVE, ModAction.REJECT -> {
                if (!mod) return null
                val sg = s.suggestions.firstOrNull { it.item.itemId == cmd.itemId } ?: return null
                set(s.copy(suggestions = s.suggestions - sg))
                if (cmd.action == ModAction.APPROVE) Outcome.Approved(sg.item) else Outcome.Done
            }
            ModAction.SET_AUTO_APPROVE -> {
                val f = cmd.flag ?: return null
                if (!mod || f == s.autoApprove) return null
                set(s.copy(autoApprove = f))
                Outcome.Done
            }
            ModAction.SET_APPROVE_JOINERS -> {
                val f = cmd.flag ?: return null
                if (!mod || f == s.approveJoiners) return null
                set(s.copy(approveJoiners = f))
                Outcome.Done
            }
            ModAction.SET_SLOW_MODE -> {
                val secs = (cmd.seconds ?: 0).coerceIn(0, 600)
                if (!mod || secs == s.slowModeSec) return null
                set(s.copy(slowModeSec = secs))
                Outcome.Announce(if (secs == 0) "$byName turned slow mode off." else "$byName turned on slow mode: one message every $secs s.")
            }
            ModAction.PIN -> {
                if (!mod || cmd.msgId == null || cmd.msgId == s.pinned) return null
                set(s.copy(pinned = cmd.msgId))
                Outcome.Done
            }
            ModAction.UNPIN -> {
                if (!mod || s.pinned == null) return null
                set(s.copy(pinned = null))
                Outcome.Done
            }
            ModAction.DELETE_MSG -> {
                if (!mod || cmd.msgId == null) return null
                Outcome.DeleteMsg(cmd.msgId)
            }
        }
    }

    /** Drops mutes that have run out; true if any did (so the host sends the new state). */
    @Synchronized fun expire(): Boolean {
        val now = nowNs()
        val left = state.mutes.filter { it.untilMeshNs == null || it.untilMeshNs > now }
        if (left.size == state.mutes.size) return false
        set(state.copy(mutes = left))
        return true
    }

    /** A reopened room keeps its rules (but not who's muted). */
    /**
     * Another phone took over hosting (failover): the rules carry on. If the owner isn't [ownerHere], the new host owns
     * the party and the old owner stays a moderator. Mute ends move to the new host's clock ([shiftNs] later).
     */
    @Synchronized fun takeOver(saved: ModState, newHost: String, ownerHere: Boolean, shiftNs: Long) {
        val owner = if (ownerHere || saved.owner.isEmpty()) saved.owner.ifEmpty { newHost } else newHost
        val mods = if (owner != saved.owner && saved.owner.isNotEmpty()) (saved.moderators + saved.owner).distinct() else saved.moderators
        state = saved.copy(
            owner = owner, moderators = mods - owner, version = saved.version + 1, signer = "", sig = "",
            mutes = saved.mutes.map { m -> m.copy(untilMeshNs = m.untilMeshNs?.let { it + shiftNs }) },
        )
    }

    @Synchronized fun restore(saved: ModState) {
        state = saved.copy(owner = state.owner, mutes = emptyList(), version = saved.version + 1)
    }

    companion object {
        /** Even in open mode, only moderators clear the playlist or set group bookmarks. */
        val MOD_ONLY = setOf(CmdAction.CLEAR, CmdAction.BOOKMARK, CmdAction.UNBOOKMARK)

        fun muteLength(secs: Int?) = when {
            secs == null -> "until a moderator lifts it"
            secs < 120 -> "for $secs seconds"
            secs < 7200 -> "for ${secs / 60} minutes"
            else -> "for ${secs / 3600} hours"
        }
    }
}

/**
 * Signatures on the party's rules (SPEC §7). The host signs every [ModState] it sends with its node key, and phones
 * ignore rules not signed by the host they joined (whose node id is the hash of that key). Phones sign their
 * [ModCmd]s too, so a bridge passing them on can't make one up or replay an old one.
 */
object ModSig {
    private val b64 = java.util.Base64.getEncoder()
    private val unb64 = java.util.Base64.getDecoder()
    private fun bytes(m: Msg) = Wire.encode(m).toByteArray()

    fun sign(s: ModState, keys: NodeKeys): ModState {
        val u = s.copy(signer = b64.encodeToString(keys.publicKey), sig = "")
        return u.copy(sig = b64.encodeToString(keys.sign(bytes(u))))
    }

    /** True if [s] was signed by the node [hostId]. */
    fun verify(s: ModState, hostId: String): Boolean = runCatching {
        val key = unb64.decode(s.signer)
        NodeId.of(key) == hostId && NodeKeys.verify(key, bytes(s.copy(sig = "")), unb64.decode(s.sig))
    }.getOrDefault(false)

    fun sign(c: ModCmd, keys: NodeKeys, nowWallMs: Long): ModCmd {
        val u = c.copy(by = keys.nodeId, atMs = nowWallMs, key = b64.encodeToString(keys.publicKey), sig = "")
        return u.copy(sig = b64.encodeToString(keys.sign(bytes(u))))
    }

    /** True if [c] was signed by [nodeId] within the last minute. */
    fun verify(c: ModCmd, nodeId: String, nowWallMs: Long): Boolean = runCatching {
        val key = unb64.decode(c.key)
        c.by == nodeId && NodeId.of(key) == nodeId && kotlin.math.abs(nowWallMs - c.atMs) < 60_000 &&
            NodeKeys.verify(key, bytes(c.copy(sig = "")), unb64.decode(c.sig))
    }.getOrDefault(false)
}
