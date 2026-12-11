// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import io.github.amruthwo.slackr.core.net.RelayCache
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RelayCacheTest {
    private fun put(dir: File, hash: String, bytes: Int, age: Long, mime: String? = null) {
        File(dir, hash).apply { writeBytes(ByteArray(bytes)); setLastModified(System.currentTimeMillis() - age) }
        mime?.let { File(dir, "$hash.type").writeText(it) }
    }

    /** Settings: what's held and its size, a smaller limit dropping the oldest at once, and emptying it. */
    @Test fun limitAndClear() {
        val dir = kotlin.io.path.createTempDirectory("cache").toFile()
        try {
            put(dir, "old", 600, 30_000, "audio/mpeg")
            put(dir, "mid", 300, 20_000)
            put(dir, "new", 200, 10_000)
            val c = RelayCache(dir, 10_000)
            assertEquals(1_100, c.usedBytes())
            assertEquals("audio/mpeg", c.held().first { it.hash == "old" }.mime)
            assertEquals("video/mp4", c.held().first { it.hash == "mid" }.mime)
            c.maxBytes = 600
            assertEquals(setOf("mid", "new"), c.holding().toSet(), "the least recently used goes first")
            assertTrue(!File(dir, "old.type").exists())
            c.clear()
            assertEquals(0, c.holding().size)
            assertEquals(0, c.usedBytes())
        } finally { dir.deleteRecursively() }
    }
}
