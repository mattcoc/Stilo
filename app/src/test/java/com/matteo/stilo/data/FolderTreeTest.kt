package com.matteo.stilo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderTreeTest {
    private val tree = FolderTree(
        listOf(
            Folder("m", "Matematica"),
            Folder("e", "Elettrotecnica"),
            Folder("e1", "2025-2026", parentId = "e"),
            Folder("e2", "Recupero", parentId = "e"),
            Folder("e11", "Verifiche", parentId = "e1"),
            Folder("lost", "Orfana", parentId = "nessuna"),
        ),
    )

    @Test fun readingOrderWithDepth() {
        assertEquals(
            listOf("Elettrotecnica" to 0, "2025-2026" to 1, "Verifiche" to 2, "Recupero" to 1, "Matematica" to 0, "Orfana" to 0),
            tree.ordered().map { it.first.name to it.second },
        )
    }

    @Test fun closedFoldersHideChildren() {
        assertEquals(listOf("Elettrotecnica", "Matematica", "Orfana"), tree.ordered { false }.map { it.first.name })
    }

    @Test fun pathLabelAndDescendants() {
        assertEquals("Elettrotecnica › 2025-2026 › Verifiche", tree.label("e11"))
        assertEquals(setOf("e1", "e2", "e11"), tree.descendants("e"))
        assertEquals("e", tree.parentOf("e1")?.id)
        assertNull(tree.parentOf("lost"))
    }

    @Test fun cyclesEndUpAtTheTop() {
        val t = FolderTree(listOf(Folder("a", "A", parentId = "b"), Folder("b", "B", parentId = "a"), Folder("c", "C", parentId = "c")))
        assertEquals(listOf("A" to 0, "B" to 0, "C" to 0), t.ordered().map { it.first.name to it.second })
        assertEquals(listOf("A"), t.path("a").map { it.name })
    }
}
