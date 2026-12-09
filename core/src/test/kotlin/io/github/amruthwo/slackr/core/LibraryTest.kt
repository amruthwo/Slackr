// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryTest {
    private fun v(title: String, folder: String = "") = LibVideo("content://$folder/$title", title, folder)
    private val lib = listOf(
        v("Episode 10", "Bluey/Season 2"), v("Episode 2", "Bluey/Season 2"), v("Episode 1", "Bluey/Season 1"),
        v("Pokémon: The Movie", "Movies"), v("Up", "Movies/Pixar"), v("Holiday clip"),
    )

    @Test fun naturalOrder() {
        assertEquals(listOf("Ep 2", "ep 9", "Ep 10", "Ep 010b"), listOf("Ep 10", "Ep 010b", "ep 9", "Ep 2").sortedWith(NaturalOrder))
    }

    @Test fun browsesFolders() {
        val (top, loose) = Folders.list(lib, "")
        assertEquals(listOf(FolderEntry("Bluey", "Bluey", 3), FolderEntry("Movies", "Movies", 2)), top)
        assertEquals(listOf("Holiday clip"), loose.map { it.title })
        val (sub, here) = Folders.list(lib, "Movies")
        assertEquals(listOf("Pixar"), sub.map { it.name })
        assertEquals(listOf("Pokémon: The Movie"), here.map { it.title })
        assertEquals(listOf("Episode 1", "Episode 2", "Episode 10"), Folders.allIn(lib, "Bluey").map { it.title })
    }

    @Test fun searchesAnyOrderNoAccents() {
        assertEquals(listOf("Episode 2", "Episode 10"), Folders.search(lib, "season 2 blu").map { it.title })
        assertEquals(listOf("Pokémon: The Movie"), Folders.search(lib, "POKEMON").map { it.title })
        assertEquals(emptyList(), Folders.search(lib, "  "))
    }

    @Test fun freeNames() {
        assertEquals("Movies (2)", Folders.freeName("Movies", setOf("Movies")))
        assertEquals("Films", Folders.freeName("Films", setOf("Movies")))
    }
}
