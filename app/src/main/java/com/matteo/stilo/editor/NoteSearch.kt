package com.matteo.stilo.editor

import android.graphics.RectF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.matteo.stilo.data.InkIndex
import com.matteo.stilo.ink.InkText

/** La ricerca nel quaderno aperto: testo dei PDF, caselle di testo e, se l'utente vuole, scrittura a mano. */
class NoteSearch(private val doc: NoteDocument, private val host: EditorHost, private val index: InkIndex) {
    var open by mutableStateOf(false)
    var query by mutableStateOf("")
    var hits by mutableStateOf<List<SearchHit>>(emptyList())
        private set
    var current by mutableIntStateOf(0)
        private set
    var done by mutableStateOf(true)
        private set

    /** La tastiera serve solo se si deve ancora scrivere cosa cercare. */
    var typing = true
        private set
    /** Pagina da cui si è cominciato: per primo si mostra il risultato più vicino da lì in avanti. */
    private var origin = 0
    private var printed: List<SearchHit> = emptyList()
    private var ink: Map<String, List<InkText.Row>> = emptyMap()

    fun show(text: String = "") {
        origin = doc.currentPage
        typing = text.isEmpty()
        query = text
        open = true
    }

    fun close() {
        open = false
        query = ""
    }

    fun clear() {
        printed = emptyList()
        hits = emptyList()
        current = 0
        done = true
        host.showHits(hits, -1)
    }

    suspend fun search() {
        done = false
        printed = doc.search(query)
        done = true
        merge(fresh = true)
    }

    /** Legge la scrittura delle pagine cambiate; i risultati si aggiungono via via. */
    suspend fun readInk() {
        doc.save()
        val book = doc.repo.get(doc.id) ?: return
        index.update(book, doc.currentPage) {
            ink = it
            merge(fresh = false)
        }
    }

    private fun merge(fresh: Boolean) {
        if (!open || query.trim().length < 2) return
        val order = doc.pages.withIndex().associate { it.value.id to it.index }
        val byHand = doc.pages.flatMap { p ->
            ink[p.id]?.let { InkText.find(it, query) }.orEmpty().map { SearchHit(p, listOf(RectF(it.l, it.t, it.r, it.b))) }
        }
        // Chi sta già guardando un risultato non viene spostato quando ne arrivano altri.
        val old = if (fresh) null else hits.getOrNull(current)
        hits = (printed + byHand).sortedWith(compareBy({ order[it.page.id] }, { it.box.top }, { it.box.left }))
        val same = if (old == null) -1 else hits.indexOfFirst { it.page === old.page && it.box == old.box }
        current = if (same >= 0) same else hits.indexOfFirst { (order[it.page.id] ?: 0) >= origin }.coerceAtLeast(0)
        host.showHits(hits, current, reveal = same < 0)
    }

    fun step(d: Int) {
        if (hits.isEmpty()) return
        current = (current + d).mod(hits.size)
        host.showHits(hits, current)
    }
}
