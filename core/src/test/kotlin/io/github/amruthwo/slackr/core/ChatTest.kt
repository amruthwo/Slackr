// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatTest {
    private val ann = Profile("ann", "Spicy Walrus", "🦭")
    private val bo = Profile("bo", "Deadline Dodo", "🦤")

    @Test fun postStampsAndOrders() {
        var now = 1_000L
        val room = ChatRoom(nowMs = { now++ })
        val a = room.post(ChatMsg("m1", "  hello  ", author = "forged", authorName = "Someone else"), ann)!!
        assertEquals("hello", a.text)
        assertEquals("ann", a.author); assertEquals("Spicy Walrus", a.authorName) // who really sent it
        assertEquals(1, a.seq)
        assertNull(room.post(ChatMsg("m1", "again"), bo)) // same id: ignored
        assertNull(room.post(ChatMsg("m2", "   "), bo))   // empty: ignored
        val b = room.post(ChatMsg("m3", "x".repeat(5000), replyTo = "nope"), bo)!!
        assertEquals(Chat.MAX_TEXT, b.text.length)
        assertNull(b.replyTo) // replies only to messages that exist
        assertEquals(listOf("m1", "m3"), room.history().map { it.msgId })
    }

    @Test fun historyIsCapped() {
        val room = ChatRoom()
        repeat(Chat.HISTORY + 20) { room.post(ChatMsg("m$it", "n$it"), ann) }
        assertEquals(Chat.HISTORY, room.history().size)
        assertEquals("m20", room.history().first().msgId)
    }

    @Test fun reactionsToggle() {
        val room = ChatRoom()
        room.post(ChatMsg("m1", "hi"), ann)
        assertEquals(listOf("bo"), room.react("m1", "😂", "bo")!!.reactions["😂"])
        assertEquals(listOf("bo", "ann"), room.react("m1", "😂", "ann")!!.reactions["😂"])
        room.react("m1", "😂", "bo")
        assertFalse("😂" in room.react("m1", "😂", "ann")!!.reactions)
        assertNull(room.react("missing", "😂", "bo"))
    }

    @Test fun onlyAuthorOrHostDeletes() {
        val room = ChatRoom()
        room.post(ChatMsg("m1", "oops"), ann)
        assertNull(room.delete("m1", "bo", isHost = false))
        val d = room.delete("m1", "ann", isHost = false)!!
        assertTrue(d.deleted); assertEquals("", d.text)
        room.post(ChatMsg("m2", "rude"), bo)
        assertTrue(room.delete("m2", "host", isHost = true)!!.deleted)
    }

    @Test fun timestampsAndMentions() {
        assertEquals(83_000, Chat.timestampMs("look @1:23 lol"))
        assertEquals(3_723_000, Chat.timestampMs("@1:02:03"))
        assertNull(Chat.timestampMs("at 1:23")) // needs the @
        assertNull(Chat.timestampMs("me@1:23"))
        assertNull(Chat.timestampMs("@1:75"))
        assertEquals("1:02:03", Chat.format(3_723_000))
        assertEquals("0:07", Chat.format(7_000))
        assertTrue(Chat.mentions("hey @spicy look", "Spicy Walrus"))
        assertTrue(Chat.mentions("@Spicy Walrus!", "Spicy Walrus"))
        assertFalse(Chat.mentions("@Spicyness", "Spicy Walrus"))
        assertFalse(Chat.mentions("spicy food", "Spicy Walrus"))
    }

    @Test fun mirrorKeepsHostOrder() {
        val mirror = ChatMirror()
        mirror.reset(listOf(ChatMsg("a", "1", seq = 1), ChatMsg("b", "2", seq = 2)))
        mirror.apply(ChatMsg("c", "3", seq = 3))
        val list = mirror.apply(ChatMsg("a", "", seq = 1, deleted = true))
        assertEquals(listOf("a", "b", "c"), list.map { it.msgId })
        assertTrue(list.first().deleted)
    }

    @Test fun imageStoreChecksAndEvicts() {
        val store = ImageStore(maxBytes = 2_500)
        val gif = "GIF89a".toByteArray() + ByteArray(1_000)
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + ByteArray(1_000) { 1 }
        assertNull(store.put("<svg onload=alert(1)>".toByteArray()))
        val g = store.put(gif)!!
        assertEquals("image/gif", g.type)
        assertEquals(g, store.put(gif)) // same bytes, same picture
        store.put(jpg)!!
        store.put(jpg.copyOf().also { it[10] = 9 })!! // over the limit: the GIF goes
        assertNull(store.info(g.hash))
        // A message can only use a picture the host has.
        val room = ChatRoom(images = store)
        assertNull(room.post(ChatMsg("m1", "", image = g), ann))
        val j = store.put(jpg)!!
        assertEquals("image/jpeg", room.post(ChatMsg("m2", "", image = j.copy(type = "text/html")), ann)!!.image!!.type)
    }

    @Test fun restoreKeepsOrderAndDropsPictures() {
        val room = ChatRoom()
        room.restore(listOf(ChatMsg("a", "hi", seq = 4), ChatMsg("b", "", seq = 7, image = ChatImage("h", "image/png"))))
        val list = room.history()
        assertNull(list[1].image)
        assertEquals("📷 (a picture from last time)", list[1].text)
        assertEquals(8, room.post(ChatMsg("c", "next"), ann)!!.seq) // numbering carries on
    }
}
