package com.matteo.stilo.data

import java.util.UUID

/**
 * Sistema le cartelle create dalla prima versione dell'importazione da Notein, che appiattiva le
 * sottocartelle in nomi come "Elettrotecnica › 2025-2026" e non riusava le cartelle già presenti.
 * Calcola i passi senza toccare nulla, così si prova con i test.
 */
object FolderRepair {
    sealed interface Step
    data class Save(val folder: Folder) : Step
    data class Merge(val from: String, val into: String) : Step

    private const val SEPARATOR = "›"

    /** Le cartelle create dall'importazione hanno un id derivato da quello di Notein (UUID versione 3). */
    fun imported(id: String): Boolean = runCatching { UUID.fromString(id).version() == 3 }.getOrDefault(false)

    fun plan(start: List<Folder>, newId: () -> String, imported: (String) -> Boolean = ::imported): List<Step> {
        val list = start.toMutableList()
        val steps = ArrayList<Step>()

        fun find(parent: String?, name: String): Folder? = list
            .filter { it.parentId == parent && it.name.trim().equals(name, ignoreCase = true) }
            .minByOrNull { if (imported(it.id)) 1 else 0 }

        // "A › B" diventa B dentro A; le cartelle intermedie che mancano si creano.
        val flat = list.filter { imported(it.id) && SEPARATOR in it.name }.sortedBy { it.name.count { c -> c.toString() == SEPARATOR } }
        for (f in flat) {
            val parts = f.name.split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size < 2) continue
            var parent = f.parentId
            for (name in parts.dropLast(1)) {
                val up = find(parent, name) ?: Folder(newId(), name, f.color, parent).also {
                    list += it
                    steps += Save(it)
                }
                parent = up.id
            }
            val moved = f.copy(name = parts.last(), parentId = parent)
            list[list.indexOfFirst { it.id == f.id }] = moved
            steps += Save(moved)
        }

        // Doppioni allo stesso livello: le cartelle importate confluiscono in una sola, di preferenza in quella
        // creata a mano. Due cartelle create a mano con lo stesso nome restano come sono.
        while (true) {
            val group = list.groupBy { it.parentId to it.name.trim().lowercase() }.values.firstOrNull { g ->
                g.size > 1 && g.count { imported(it.id) } >= (if (g.any { !imported(it.id) }) 1 else 2)
            } ?: break
            val keeper = group.firstOrNull { !imported(it.id) } ?: group.first()
            val gone = group.first { it.id != keeper.id && imported(it.id) }
            list.removeAll { it.id == gone.id }
            list.replaceAll { if (it.parentId == gone.id) it.copy(parentId = keeper.id) else it }
            steps += Merge(gone.id, keeper.id)
        }
        return steps
    }
}
