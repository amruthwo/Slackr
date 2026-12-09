// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import android.content.Context
import io.github.amruthwo.slackr.core.RoomSnapshot
import io.github.amruthwo.slackr.core.Wire
import java.io.File

/** Saved rooms on the host's phone (playlist, bookmarks, position, chat), one JSON file each in app storage. */
object Rooms {
    private fun file(context: Context, meshId: String) =
        File(File(context.filesDir, "rooms").apply { mkdirs() }, meshId.filter { it.isLetterOrDigit() } + ".json")

    fun save(context: Context, s: RoomSnapshot) {
        val f = file(context, s.mesh.meshId)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(Wire.json.encodeToString(RoomSnapshot.serializer(), s))
        tmp.renameTo(f)
    }

    fun load(context: Context, meshId: String): RoomSnapshot? = runCatching {
        Wire.json.decodeFromString(RoomSnapshot.serializer(), file(context, meshId).readText())
    }.getOrNull()

    fun delete(context: Context, meshId: String) { file(context, meshId).delete() }
}
