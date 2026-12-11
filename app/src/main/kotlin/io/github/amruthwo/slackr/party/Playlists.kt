// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import android.content.Context
import io.github.amruthwo.slackr.core.Item
import io.github.amruthwo.slackr.core.Wire
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * Playlists saved from Up next, kept in the Library for another party. Only what this phone can play again is kept:
 * its own files (what it added, downloaded or kept from the cache), not the ones that live on other phones.
 */
object Playlists {
    @Serializable
    data class Entry(val title: String, val uri: String, val audio: Boolean = false, val hash: String = "")

    @Serializable
    data class Saved(val id: String, val name: String, val entries: List<Entry>, val savedAt: Long = 0)

    private val _all = MutableStateFlow<List<Saved>>(emptyList())
    val all: StateFlow<List<Saved>> = _all
    private var file: File? = null

    fun init(context: Context) {
        file = File(context.filesDir, "playlists.json")
        _all.value = runCatching { Wire.json.decodeFromString(ListSerializer(Saved.serializer()), file!!.readText()) }.getOrDefault(emptyList())
    }

    internal fun showForScreenshots(list: List<Saved>) { _all.value = list }

    /** What of [items] this phone can keep: (the entries, how many are on other phones). */
    fun keepable(items: List<Item>): Pair<List<Entry>, Int> {
        val kept = items.mapNotNull { i -> LocalMedia.uriOf(i.contentHash)?.let { Entry(i.title, it, i.isAudio, i.contentHash) } }
        return kept to (items.size - kept.size)
    }

    @Synchronized fun save(name: String, entries: List<Entry>) {
        val clean = name.trim().take(60).ifEmpty { "Playlist" }
        // The same name again replaces it (saving the night's playlist as it grows).
        val rest = _all.value.filter { !it.name.equals(clean, ignoreCase = true) }
        write(listOf(Saved(java.util.UUID.randomUUID().toString(), clean, entries, System.currentTimeMillis())) + rest)
    }

    @Synchronized fun delete(id: String) = write(_all.value.filter { it.id != id })

    private fun write(list: List<Saved>) {
        _all.value = list
        val f = file ?: return
        runCatching {
            val tmp = File(f.path + ".tmp")
            tmp.writeText(Wire.json.encodeToString(ListSerializer(Saved.serializer()), list))
            tmp.renameTo(f)
        }
    }
}
