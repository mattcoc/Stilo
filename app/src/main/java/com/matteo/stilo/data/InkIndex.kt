package com.matteo.stilo.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.matteo.stilo.ink.InkText
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Il testo letto nella scrittura dei quaderni, per cercarci dentro senza rileggere tutto ogni volta.
 * Resta su questo dispositivo e fuori dai backup: se manca si rifà.
 */
class InkIndex(context: Context, private val repo: Repository, private val recognizer: HandRecognizer, private val scope: CoroutineScope) {
    sealed interface State {
        data object Idle : State
        data object Downloading : State
        data class Reading(val done: Int, val total: Int) : State
        data class Failed(val offline: Boolean, val reason: String) : State
    }

    /** [stamp] è l'ora del salvataggio della pagina letta: se cambia, la pagina si rilegge. */
    @Serializable
    private class PageText(val stamp: Long, val rows: List<InkText.Row>)

    @Serializable
    private class BookText(val language: String, val pages: Map<String, PageText>, val version: Int = 0)

    private val dir = File(context.noBackupFilesDir, "ink-text")
    private val work = Dispatchers.Default.limitedParallelism(1)

    var state by mutableStateOf<State>(State.Idle)
        private set

    /**
     * Legge le pagine di [book] nuove o cambiate, a partire dalle più vicine a [near]. [onText] riceve subito
     * ciò che si sapeva già e poi ogni pagina in più.
     */
    suspend fun update(book: NotebookMeta, near: Int, onText: (Map<String, List<InkText.Row>>) -> Unit) {
        val language = recognizer.language
        val stamps = stamps(book)
        val known = fresh(book, stamps)
        onText(known.mapValues { it.value.rows })
        val todo = book.pages.withIndex().filter { it.value.id in stamps && it.value.id !in known }.sortedBy { abs(it.index - near) }.map { it.value.id }
        if (todo.isEmpty()) {
            state = State.Idle
            return
        }
        try {
            state = State.Reading(0, todo.size)
            recognizer.use({ state = State.Downloading }) { reader ->
                todo.forEachIndexed { i, page ->
                    state = State.Reading(i, todo.size)
                    val items = repo.loadPage(book.id, page).orEmpty()
                    known[page] = PageText(stamps.getValue(page), withContext(work) { InkText.read(InkText.strokes(items), reader) })
                    onText(known.mapValues { it.value.rows })
                }
            }
            state = State.Idle
        } catch (e: CancellationException) {
            state = State.Idle
            throw e
        } catch (e: Throwable) {
            Log.w("Stilo", "Lettura della scrittura interrotta", e)
            state = State.Failed(recognizer.offline, generateSequence<Throwable>(e) { it.cause }.last().let { it.message ?: it.javaClass.simpleName })
        } finally {
            withContext(NonCancellable + work) { save(book.id, BookText(language, known, VERSION)) }
        }
    }

    /** Ciò che si è già letto di [book], senza leggere altro. */
    suspend fun known(book: NotebookMeta): Map<String, List<InkText.Row>> = fresh(book, stamps(book)).mapValues { it.value.rows }

    /** Se in [book] ci sono pagine scritte ancora da leggere. */
    suspend fun missing(book: NotebookMeta): Boolean = stamps(book).let { it.size > fresh(book, it).size }

    private suspend fun stamps(book: NotebookMeta) = repo.pageStamps(listOf(book)).mapKeys { it.key.substringAfter('/') }

    private suspend fun fresh(book: NotebookMeta, stamps: Map<String, Long>): HashMap<String, PageText> =
        withContext(work) { open(book.id) }?.takeIf { it.language == recognizer.language }?.pages.orEmpty()
            .filterTo(HashMap()) { (page, t) -> stamps[page] == t.stamp }

    /** Cancella tutto il testo letto. */
    fun clear() {
        scope.launch(work) { dir.deleteRecursively() }
    }

    private fun open(book: String): BookText? =
        runCatching { Json.decodeFromString(BookText.serializer(), AtomicFile(File(dir, "$book.json")).readFully().decodeToString()) }.getOrNull()
            ?.takeIf { it.version == VERSION }

    private fun save(book: String, text: BookText) {
        // Con l'occasione si buttano i testi dei quaderni eliminati.
        val alive = repo.library.value.notebooks.mapTo(HashSet()) { "${it.id}.json" }
        dir.listFiles().orEmpty().filter { it.name !in alive }.forEach { it.delete() }
        if ("$book.json" !in alive) return
        dir.mkdirs()
        val file = AtomicFile(File(dir, "$book.json"))
        val out = file.startWrite()
        try {
            out.write(Json.encodeToString(BookText.serializer(), text).toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            Log.w("Stilo", "Testo della scrittura non salvato", e)
        }
    }

    private companion object {
        /** Cambia quando le righe si leggono in un altro modo: i testi salvati prima si rifanno. */
        const val VERSION = 1
    }
}
