package com.matteo.stilo.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.matteo.stilo.editor.PdfText
import com.matteo.stilo.ink.AssetStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Il testo digitato e quello dei PDF, pagina per pagina: si cerca in tutti i quaderni senza rileggerli ogni volta.
 * Resta su questo dispositivo e fuori dai backup: se manca si rifà.
 */
class TextIndex(context: Context, private val repo: Repository) {
    /** [stamp] è l'ora del salvataggio della pagina letta, zero se non è mai stata scritta. */
    @Serializable
    private class PageText(val stamp: Long, val typed: String, val printed: String)

    @Serializable
    private class BookText(val pages: Map<String, PageText>)

    private val dir = File(context.noBackupFilesDir, "page-text")
    private val work = Dispatchers.IO.limitedParallelism(1)

    /** Il testo di ogni pagina di [book], per id; si rileggono solo le pagine cambiate. */
    suspend fun read(book: NotebookMeta): Map<String, String> = withContext(work) {
        val stamps = repo.pageStamps(listOf(book)).mapKeys { it.key.substringAfter('/') }
        val old = open(book.id)
        val pages = LinkedHashMap<String, PageText>()
        val pdf = PdfText(AssetStore(repo.assetsDir(book.id)))
        try {
            for (p in book.pages) {
                val stamp = stamps[p.id] ?: 0L
                val known = old[p.id]
                if (known?.stamp == stamp) {
                    pages[p.id] = known
                    continue
                }
                ensureActive()
                val typed = if (stamp == 0L) "" else repo.loadPage(book.id, p.id).orEmpty().filterIsInstance<TextItem>().joinToString("\n") { it.text }
                pages[p.id] = PageText(stamp, typed, known?.printed ?: if (p.pdfAsset != null) pdf.text(p) else "")
            }
        } finally {
            pdf.close()
            if (pages.any { (id, text) -> old[id] !== text }) save(book.id, BookText(pages))
        }
        pages.mapValues { (_, t) -> listOf(t.typed, t.printed).filter { it.isNotBlank() }.joinToString("\n") }
    }

    private fun open(book: String): Map<String, PageText> = runCatching {
        Json.decodeFromString(BookText.serializer(), AtomicFile(File(dir, "$book.json")).readFully().decodeToString()).pages
    }.getOrDefault(emptyMap())

    private fun save(book: String, text: BookText) {
        // Con l'occasione si buttano i testi dei quaderni eliminati.
        val alive = repo.library.value.notebooks.mapTo(HashSet()) { "${it.id}.json" }
        dir.listFiles().orEmpty().filter { it.name !in alive }.forEach { it.delete() }
        try {
            dir.mkdirs()
            val file = AtomicFile(File(dir, "$book.json"))
            val out = file.startWrite()
            try {
                out.write(Json.encodeToString(BookText.serializer(), text).toByteArray())
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        } catch (e: IOException) {
            Log.w("Stilo", "Testo delle pagine non salvato", e)
        }
    }
}
