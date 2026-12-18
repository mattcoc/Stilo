package com.matteo.stilo.data

import java.text.Collator
import java.util.Locale

/**
 * Le cartelle una dentro l'altra. Una cartella la cui madre non esiste più, o che formerebbe un giro,
 * sta in cima: così nessuna cartella sparisce, qualunque cosa ci sia nel file.
 */
class FolderTree(val folders: List<Folder>) {
    private val byId = folders.associateBy { it.id }
    private val parent: Map<String, String?> = folders.associate { f ->
        f.id to f.parentId?.takeIf { p -> p in byId && !reaches(p, f.id) }
    }
    private val collator = Collator.getInstance(Locale.getDefault())
    private val kids: Map<String?, List<Folder>> = folders.groupBy { parent[it.id] }
        .mapValues { (_, list) -> list.sortedWith { a, b -> collator.compare(a.name, b.name) } }

    operator fun get(id: String?): Folder? = id?.let { byId[it] }

    fun parentOf(id: String): Folder? = parent[id]?.let { byId[it] }

    /** Sottocartelle dirette, in ordine alfabetico; con null quelle in cima. */
    fun children(id: String?): List<Folder> = kids[id].orEmpty()

    /** Dalla cartella in cima fino a [id] compresa. */
    fun path(id: String): List<Folder> {
        val out = ArrayList<Folder>()
        var cur: String? = id
        while (cur != null) {
            out += byId[cur] ?: break
            cur = parent[cur]
        }
        return out.asReversed()
    }

    fun label(id: String): String = path(id).joinToString(" › ") { it.name }

    /** Tutte le cartelle contenute, a ogni livello, esclusa [id]. */
    fun descendants(id: String): Set<String> {
        val out = LinkedHashSet<String>()
        val todo = ArrayDeque(children(id))
        while (todo.isNotEmpty()) {
            val f = todo.removeFirst()
            if (out.add(f.id)) todo.addAll(children(f.id))
        }
        return out
    }

    /** In ordine di lettura, ognuna con la sua profondità; le figlie di una cartella chiusa non compaiono. */
    fun ordered(open: (String) -> Boolean = { true }): List<Pair<Folder, Int>> {
        val out = ArrayList<Pair<Folder, Int>>()
        fun walk(id: String?, depth: Int) {
            for (f in children(id)) {
                out += f to depth
                if (open(f.id)) walk(f.id, depth + 1)
            }
        }
        walk(null, 0)
        return out
    }

    private fun reaches(from: String, target: String): Boolean {
        var cur: String? = from
        val seen = HashSet<String>()
        while (cur != null && seen.add(cur)) {
            if (cur == target) return true
            cur = byId[cur]?.parentId
        }
        return false
    }
}
