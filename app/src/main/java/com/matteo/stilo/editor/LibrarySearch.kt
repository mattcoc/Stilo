package com.matteo.stilo.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.matteo.stilo.data.InkIndex
import com.matteo.stilo.data.NotebookMeta
import com.matteo.stilo.data.TextIndex
import com.matteo.stilo.ink.InkText
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/** La parola trovata, con un po' di testo prima e dopo. */
class Snippet(val before: String, val match: String, val after: String) {
    companion object {
        private const val BEFORE = 42
        private const val AFTER = 120
        private val spaces = Regex("\\s+")

        /** Ritaglia [text] attorno alla prima [query], a parole intere e su una riga sola; null se non c'è. */
        fun of(text: String, query: String): Snippet? {
            val at = text.indexOf(query, ignoreCase = true)
            if (query.isEmpty() || at < 0) return null
            val end = at + query.length
            var from = (at - BEFORE).coerceAtLeast(0)
            if (from > 0) while (from < at && !text[from - 1].isWhitespace()) from++
            var to = (end + AFTER).coerceAtMost(text.length)
            if (to < text.length) while (to > end && !text[to].isWhitespace()) to--
            return Snippet(
                (if (from > 0) "… " else "") + text.substring(from, at).replace(spaces, " ").trimStart(),
                text.substring(at, end).replace(spaces, " "),
                text.substring(end, to).replace(spaces, " ").trimEnd() + if (to < text.length) " …" else "",
            )
        }
    }
}

/** Una pagina trovata cercando in tutti i quaderni. */
class PageHit(val book: NotebookMeta, val page: Int, val text: Snippet) {
    val key get() = "${book.id}/$page"
}

/** La ricerca in tutti i quaderni: testo digitato, PDF e, se l'utente vuole, scrittura a mano. */
class LibrarySearch(private val texts: TextIndex, private val index: InkIndex) {
    var hits by mutableStateOf<List<PageHit>>(emptyList())
        private set
    /** La ricerca a cui [hits] risponde. */
    var answered by mutableStateOf("")
        private set
    /** Mancano ancora dei quaderni: se non c'è niente, non è detto che non ci sia. */
    var busy by mutableStateOf(false)
        private set
    /** Quaderno di cui si sta leggendo la scrittura, e quanti sono. */
    var reading by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    private val typed = ConcurrentHashMap<String, Map<String, String>>()
    private val ink = ConcurrentHashMap<String, Map<String, List<InkText.Row>>>()
    private val news = MutableStateFlow(0)

    /** Legge [books] nell'ordine; ciò che era già stato letto torna subito. */
    suspend fun read(books: List<NotebookMeta>, byHand: Boolean) {
        busy = true
        try {
            if (byHand) for (b in books) {
                ink[b.id] = index.known(b)
                news.value++
            }
            for (b in books) {
                typed[b.id] = texts.read(b)
                news.value++
            }
        } finally {
            busy = false
        }
        if (!byHand) return
        try {
            books.forEachIndexed { i, b ->
                if (!index.missing(b)) return@forEachIndexed
                reading = i + 1 to books.size
                index.update(b, 0) {
                    ink[b.id] = it
                    news.value++
                }
                if (index.state is InkIndex.State.Failed) return
            }
        } finally {
            reading = null
        }
    }

    /** Tiene aggiornati i risultati di [query] in [books] man mano che si legge. */
    suspend fun find(query: String, books: List<NotebookMeta>) {
        news.collect {
            hits = withContext(Dispatchers.Default) { match(query.trim(), books) }
            answered = query
            delay(80)
        }
    }

    fun clear() {
        hits = emptyList()
        answered = ""
    }

    private fun match(q: String, books: List<NotebookMeta>): List<PageHit> {
        val out = ArrayList<PageHit>()
        for (b in books) {
            val text = typed[b.id].orEmpty()
            val rows = ink[b.id].orEmpty()
            b.pages.forEachIndexed { i, p ->
                if (out.size >= MAX_HITS) return out
                val found = text[p.id]?.let { Snippet.of(it, q) }
                    ?: rows[p.id]?.firstOrNull { InkText.find(listOf(it), q).isNotEmpty() }?.let { Snippet.of(it.text, q) ?: Snippet(it.text, "", "") }
                if (found != null) out += PageHit(b, i, found)
            }
        }
        return out
    }

    private companion object {
        const val MAX_HITS = 80
    }
}
