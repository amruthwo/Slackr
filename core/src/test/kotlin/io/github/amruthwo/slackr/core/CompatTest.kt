// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CompatTest {
    @Test fun videos() {
        assertEquals(emptySet(), Compat.issues("video/mp4", "video/avc", "audio/mp4a-latm", 1280, 720))
        assertEquals(setOf(Compat.Issue.NOT_EVERYWHERE), Compat.issues("video/x-matroska", "video/avc", "audio/mp4a-latm", 1280, 720))
        assertEquals(setOf(Compat.Issue.HEAVY), Compat.issues("video/mp4", "video/avc", "audio/mp4a-latm", 1920, 1080))
    }

    @Test fun musicAndPodcasts() {
        assertEquals(emptySet(), Compat.issues("audio/mpeg", "", "audio/mpeg", 0, 0))
        assertEquals(emptySet(), Compat.issues("audio/mp4", "", "audio/mp4a-latm", 0, 0))
        assertEquals(emptySet(), Compat.issues("audio/flac", "", "audio/flac", 0, 0))
        assertEquals(setOf(Compat.Issue.NOT_EVERYWHERE), Compat.issues("audio/ogg", "", "audio/vorbis", 0, 0))
        assertEquals(setOf(Compat.Issue.NOT_EVERYWHERE), Compat.issues("audio/ogg", "", "audio/opus", 0, 0))
    }

    @Test fun whatCountsAsAudio() {
        fun item(container: String, video: String, audio: String, w: Int) =
            Item("i", "h", "t", 1, 1, w, w, video, audio, container, Contributor("n", "n"))
        assertTrue(item("audio/mpeg", "", "audio/mpeg", 0).isAudio)
        assertTrue(item("video/mp4", "", "audio/mp4a-latm", 0).isAudio) // an M4A that says it's a video
        assertFalse(item("video/mp4", "video/avc", "audio/mp4a-latm", 1280).isAudio)
        assertFalse(item("", "", "", 0).isAudio) // couldn't be read: not called music
        // Not sent on the wire, and old messages without the new fields still read.
        val json = Wire.json.encodeToString(Item.serializer(), item("audio/mpeg", "", "audio/mpeg", 0).copy(artist = "A"))
        assertFalse("isAudio" in json)
        assertEquals("A", Wire.json.decodeFromString(Item.serializer(), json).artist)
    }
}
