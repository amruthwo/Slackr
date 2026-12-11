// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AskTest {
    private val browser = Profile("web1", "Laptop", "🦊", isWeb = true)
    private val ana = Profile("ana", "Ana", "🦦")
    private val ben = Profile("ben", "Ben", "🐻")

    private fun room() = ChatRoom().also {
        assertNotNull(it.postAsk("a1", LinkAsk("https://example.com/v", "HD", forNodeId = "spoofed", title = "A video", thumb = "javascript:x"), browser))
    }

    /** One phone takes it; the first wins, only it reports, and done lets it add for the browser. */
    @Test fun firstToAcceptDownloads() {
        val r = room()
        val posted = r.find("a1")!!.ask!!
        assertEquals("web1", posted.forNodeId, "it's for the browser it was posted for, whatever the request said")
        assertEquals("", posted.thumb, "only web pictures")
        assertNull(r.answerAsk("a1", browser, "take", -1f, null, false), "a browser can't download")
        assertEquals("Ana", r.answerAsk("a1", ana, "take", -1f, null, false)!!.ask!!.takenName)
        assertNull(r.answerAsk("a1", ben, "take", -1f, null, false), "already taken")
        assertNull(r.answerAsk("a1", ben, "progress", 50f, null, false), "only the phone downloading reports")
        assertEquals(40f, r.answerAsk("a1", ana, "progress", 40f, null, false)!!.ask!!.percent)
        assertTrue(r.tookFor("ana", "web1"))
        assertTrue(!r.tookFor("ben", "web1"))
        assertEquals(LinkAsk.DONE, r.answerAsk("a1", ana, "done", -1f, null, false)!!.ask!!.state)
        assertTrue(r.tookFor("ana", "web1"), "the result is still added for them once it's done")
    }

    /** The phone downloading it leaves: someone else can take it. Declining is for moderators; cancelling for whoever asked. */
    @Test fun reopenDeclineCancel() {
        val r = room()
        r.answerAsk("a1", ana, "take", -1f, null, false)
        assertEquals(LinkAsk.OPEN, r.reopenAsks("ana").single().ask!!.state)
        assertNull(r.answerAsk("a1", ben, "decline", -1f, null, canDecline = false))
        assertNull(r.answerAsk("a1", ben, "cancel", -1f, null, false), "not theirs to cancel")
        assertEquals(LinkAsk.DECLINED, r.answerAsk("a1", browser, "cancel", -1f, null, false)!!.ask!!.state)
        assertNull(r.answerAsk("a1", ana, "take", -1f, null, false), "over")

        val again = room()
        assertEquals("Declined by Ben", again.answerAsk("a1", ben, "decline", -1f, null, canDecline = true)!!.ask!!.error)
    }

    /** A reopened room: requests nobody is working on any more say so. */
    @Test fun restoredRequestsAreOver() {
        val r = room()
        val r2 = ChatRoom().apply { restore(r.history()) }
        assertEquals(LinkAsk.FAILED, r2.find("a1")!!.ask!!.state)
    }
}
