package com.matteo.stilo.data

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderRepairTest {
    private fun imp(name: String) = UUID.nameUUIDFromBytes("notein:folder:$name".toByteArray()).toString()
    private fun mine(name: String) = UUID.nameUUIDFromBytes(name.toByteArray()).toString().replaceRange(14, 15, "4")

    /** Applica i passi come farebbe il repository. */
    private fun apply(start: List<Folder>, steps: List<FolderRepair.Step>): List<Folder> {
        var list = start
        for (s in steps) when (s) {
            is FolderRepair.Save -> list = if (list.any { it.id == s.folder.id }) list.map { if (it.id == s.folder.id) s.folder else it } else list + s.folder
            is FolderRepair.Merge -> list = list.filterNot { it.id == s.from }.map { if (it.parentId == s.from) it.copy(parentId = s.into) else it }
        }
        return list
    }

    @Test fun recognisesImportedIds() {
        assertTrue(FolderRepair.imported(imp("x")))
        assertTrue(!FolderRepair.imported(UUID.randomUUID().toString()))
        assertTrue(!FolderRepair.imported("non è un uuid"))
    }

    @Test fun rebuildsTheTreeAndMergesIntoTheUsersFolders() {
        val start = listOf(
            Folder(mine("e"), "Elettrotecnica", 3),
            Folder(imp("e"), "Elettrotecnica", 8),
            Folder(imp("e1"), "Elettrotecnica › 2025-2026", 8),
            Folder(imp("e2"), "Elettrotecnica › Elettrotecnica recupero", 8),
            Folder(imp("i"), "Inglese", 3),
            Folder(imp("i1"), "Inglese › 2025-2026", 3),
            Folder(mine("it"), "Italiano", 0),
            Folder(imp("it"), "Italiano ", 3),
            Folder(mine("a"), "Appunti", 1),
            Folder(mine("b"), "Appunti", 2),
        )
        var n = 0
        val steps = FolderRepair.plan(start, { "nuova-${n++}" })
        val tree = FolderTree(apply(start, steps))
        assertEquals(
            listOf(
                "Appunti" to 0, "Appunti" to 0,
                "Elettrotecnica" to 0, "2025-2026" to 1, "Elettrotecnica recupero" to 1,
                "Inglese" to 0, "2025-2026" to 1,
                "Italiano" to 0,
            ),
            tree.ordered().map { it.first.name.trim() to it.second },
        )
        // le cartelle tenute sono quelle create a mano, con il loro colore
        assertEquals(mine("e"), tree.parentOf(imp("e1"))?.id)
        assertTrue(FolderRepair.Merge(imp("e"), mine("e")) in steps)
        assertTrue(FolderRepair.Merge(imp("it"), mine("it")) in steps)
        assertEquals(0, n)
    }

    @Test fun nothingToDoTwice() {
        val start = listOf(Folder(imp("e1"), "Elettrotecnica › 2025-2026"))
        var n = 0
        val once = apply(start, FolderRepair.plan(start, { "nuova-${n++}" }))
        assertEquals(listOf("Elettrotecnica", "2025-2026"), FolderTree(once).ordered().map { it.first.name })
        assertEquals(emptyList<FolderRepair.Step>(), FolderRepair.plan(once, { "altra" }))
    }
}
