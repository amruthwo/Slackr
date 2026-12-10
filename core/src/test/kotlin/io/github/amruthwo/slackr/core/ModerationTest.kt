// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModerationTest {
    private var nowNs = 0L
    private var wall = 0L
    private val m = Moderation("owner", { nowNs }, { wall })
    private val names = mapOf("owner" to "Olive", "mo" to "Mo", "ann" to "Ann", "bob" to "Bob")
    private fun mod(by: String, cmd: ModCmd) = m.apply(by, names.getValue(by), cmd) { names[it] ?: "?" }
    private val item = Item("v1", "hash", "Clip", 60_000, 1_000, contributor = Contributor("ann", "Ann"))

    @Test fun openModeEveryoneDrivesButOnlyModsClear() {
        assertEquals(Verdict.ALLOW, m.playlist("ann", CmdAction.PAUSE))
        assertEquals(Verdict.ALLOW, m.playlist("ann", CmdAction.ADD))
        assertEquals(Verdict.DENY, m.playlist("ann", CmdAction.CLEAR))
        assertEquals(Verdict.ALLOW, m.playlist("owner", CmdAction.CLEAR))
        // Only the owner moderates people in open mode.
        assertNotNull(mod("owner", ModCmd(ModAction.ADD_MOD, "mo")))
        assertNull(mod("mo", ModCmd(ModAction.MUTE, "ann", seconds = 60)))
    }

    @Test fun moderatedModeTurnsAddsIntoSuggestions() {
        assertNull(mod("ann", ModCmd(ModAction.SET_MODE, mode = PartyMode.MODERATED))) // only the owner
        assertIs<Moderation.Outcome.Announce>(mod("owner", ModCmd(ModAction.SET_MODE, mode = PartyMode.MODERATED)))
        assertEquals(Verdict.SUGGEST, m.playlist("ann", CmdAction.ADD))
        assertEquals(Verdict.DENY, m.playlist("ann", CmdAction.PAUSE))
        assertEquals(Verdict.ALLOW, m.playlist("owner", CmdAction.PAUSE))
        m.suggest(item, "Ann")
        m.suggest(item, "Ann") // once
        assertEquals(1, m.state.suggestions.size)
        assertNull(mod("ann", ModCmd(ModAction.APPROVE, itemId = "v1")))
        assertEquals(item, (mod("owner", ModCmd(ModAction.APPROVE, itemId = "v1")) as Moderation.Outcome.Approved).item)
        assertTrue(m.state.suggestions.isEmpty())
        mod("owner", ModCmd(ModAction.SET_AUTO_APPROVE, flag = true))
        assertEquals(Verdict.ALLOW, m.playlist("ann", CmdAction.ADD))
    }

    @Test fun mutesRunOutAndCoverChatAndPlaylist() {
        mod("owner", ModCmd(ModAction.ADD_MOD, "mo"))
        mod("owner", ModCmd(ModAction.SET_MODE, mode = PartyMode.MODERATED))
        assertNull(mod("mo", ModCmd(ModAction.MUTE, "owner", seconds = 60))) // not the owner
        val note = mod("mo", ModCmd(ModAction.MUTE, "ann", seconds = 60)) as Moderation.Outcome.Announce
        assertEquals("Mo muted Ann for 60 seconds.", note.text)
        assertFalse(m.chat("ann"))
        assertEquals(Verdict.DENY, m.playlist("ann", CmdAction.ADD))
        assertFalse(m.dm("ann", "bob"))
        assertTrue(m.dm("ann", "mo")) // can still talk to a moderator
        nowNs = 61_000_000_000L
        assertTrue(m.expire())
        assertTrue(m.chat("ann"))
        mod("mo", ModCmd(ModAction.MUTE, "bob"))
        assertEquals("until a moderator lifts it", Moderation.muteLength(null))
        nowNs = Long.MAX_VALUE / 2
        assertNotNull(m.muted("bob"))
        assertNotNull(mod("mo", ModCmd(ModAction.UNMUTE, "bob")))
        assertNull(m.muted("bob"))
    }

    @Test fun moderatorsCantActOnEachOther() {
        mod("owner", ModCmd(ModAction.ADD_MOD, "mo"))
        mod("owner", ModCmd(ModAction.ADD_MOD, "ann"))
        mod("owner", ModCmd(ModAction.SET_MODE, mode = PartyMode.MODERATED))
        assertNull(mod("mo", ModCmd(ModAction.KICK, "ann")))
        assertIs<Moderation.Outcome.Kick>(mod("owner", ModCmd(ModAction.KICK, "ann")))
    }

    @Test fun slowModeAndBans() {
        mod("owner", ModCmd(ModAction.SET_SLOW_MODE, seconds = 10))
        assertTrue(m.chat("ann"))
        wall = 5_000
        assertFalse(m.chat("ann"))
        assertTrue(m.chat("owner")) // moderators aren't slowed
        wall = 10_001
        assertTrue(m.chat("ann"))
        assertIs<Moderation.Outcome.Kick>(mod("owner", ModCmd(ModAction.BAN, "bob")))
        assertTrue(m.banned("bob"))
        mod("owner", ModCmd(ModAction.UNBAN, "bob"))
        assertFalse(m.banned("bob"))
    }

    @Test fun rolesAndRestore() {
        mod("owner", ModCmd(ModAction.ADD_MOD, "mo"))
        mod("owner", ModCmd(ModAction.MUTE, "ann"))
        assertEquals(Role.OWNER, m.roleOf("owner")); assertEquals(Role.MODERATOR, m.roleOf("mo")); assertEquals(Role.MEMBER, m.roleOf("ann"))
        val again = Moderation("owner", { 0 })
        again.restore(m.state)
        assertEquals(listOf("mo"), again.state.moderators)
        assertTrue(again.state.mutes.isEmpty()) // mutes don't outlast the party
    }
}

class ModSigTest {
    @Test fun rulesAreSignedByTheHost() {
        val host = NodeKeys.generate(); val other = NodeKeys.generate()
        val s = ModSig.sign(ModState(version = 3, owner = host.nodeId, moderators = listOf("x")), host)
        assertTrue(ModSig.verify(s, host.nodeId))
        assertFalse(ModSig.verify(s, other.nodeId), "someone else's id")
        assertFalse(ModSig.verify(s.copy(moderators = listOf("x", "me")), host.nodeId), "changed after signing")
        assertFalse(ModSig.verify(ModSig.sign(s, other), host.nodeId), "signed by someone else")
        assertFalse(ModSig.verify(s.copy(sig = ""), host.nodeId), "unsigned")
    }

    @Test fun requestsAreSignedByWhoeverAsks() {
        val mo = NodeKeys.generate()
        val c = ModSig.sign(ModCmd(ModAction.MUTE, "ann", seconds = 60), mo, 1_000_000)
        assertTrue(ModSig.verify(c, mo.nodeId, 1_000_500))
        assertFalse(ModSig.verify(c, "someone-else", 1_000_500), "claims another sender")
        assertFalse(ModSig.verify(c.copy(target = "bob"), mo.nodeId, 1_000_500), "changed after signing")
        assertFalse(ModSig.verify(c, mo.nodeId, 1_000_000 + 61_000), "too old: replayed")
    }

    @Test fun ownershipMovesAndTheOldOwnerStaysAModerator() {
        val m = Moderation("owner", { 0L })
        assertEquals(null, m.apply("mod", "Mo", ModCmd(ModAction.TRANSFER_OWNER, "ann"), { it }), "only the owner")
        assertNotNull(m.apply("owner", "Olga", ModCmd(ModAction.TRANSFER_OWNER, "ann"), { it }))
        assertEquals("ann", m.state.owner)
        assertTrue("owner" in m.state.moderators && "ann" !in m.state.moderators)
    }

    @Test fun takingOverKeepsTheRules() {
        val m = Moderation("heir", { 0L })
        val old = ModState(version = 7, mode = PartyMode.MODERATED, owner = "old", moderators = listOf("mo"),
            mutes = listOf(Mute("ann", "mo", "Mo", untilMeshNs = 1_000)), bans = listOf("eve"))
        m.takeOver(old, "heir", ownerHere = false, shiftNs = 500)
        assertEquals("heir", m.state.owner)
        assertEquals(setOf("mo", "old"), m.state.moderators.toSet())
        assertEquals(1_500L, m.state.mutes.single().untilMeshNs)
        assertEquals(listOf("eve"), m.state.bans)
        assertTrue(m.state.version > 7)
    }
}
