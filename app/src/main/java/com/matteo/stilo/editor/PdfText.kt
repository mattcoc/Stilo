package com.matteo.stilo.editor

import android.graphics.Point
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.models.selection.SelectionBoundary
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import com.matteo.stilo.data.PageMeta
import com.matteo.stilo.ink.AssetStore
import kotlin.math.max
import kotlin.math.min

/** Un link di una pagina PDF: verso un'altra pagina dello stesso PDF ([target]) o verso un indirizzo ([uri]). */
class PdfLink(val rects: List<RectF>, val target: Int, val targetY: Float, val uri: Uri?) {
    fun contains(x: Float, y: Float, slop: Float) = rects.any {
        x >= it.left - slop && x <= it.right + slop && y >= it.top - slop && y <= it.bottom + slop
    }
}

/**
 * Testo e link delle pagine PDF. Usa un PdfRenderer tutto suo, separato da quello che disegna i
 * tasselli, così una ricerca non blocca il disegno e viceversa. Le coordinate restituite sono quelle
 * del foglio di Stilo (punti). Funziona da Android 15: prima restituisce sempre liste vuote.
 */
class PdfText(private val assets: AssetStore) {
    private val docs = HashMap<String, PdfRenderer?>()
    private val lock = Any()
    private var closed = false

    /** Rettangoli di ogni occorrenza di [query] nella pagina. */
    fun search(meta: PageMeta, query: String): List<List<RectF>> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return emptyList()
        return open(meta) { p, sx, sy -> searchPage(p, query, sx, sy) }.orEmpty()
    }

    /** Tutto il testo stampato nella pagina. */
    fun text(meta: PageMeta): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return ""
        return open(meta) { p, _, _ -> textOf(p) }.orEmpty()
    }

    fun links(meta: PageMeta): List<PdfLink> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return emptyList()
        return open(meta) { p, sx, sy -> linksOf(p, sx, sy) }.orEmpty()
    }

    /** Righe di testo stampato comprese tra due punti del foglio, una per riga. */
    fun select(meta: PageMeta, x0: Float, y0: Float, x1: Float, y1: Float): List<RectF> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return emptyList()
        return open(meta) { p, sx, sy -> selectOn(p, x0 / sx, y0 / sy, x1 / sx, y1 / sy, sx, sy) }.orEmpty()
    }

    fun close() = synchronized(lock) {
        closed = true
        docs.values.forEach { runCatching { it?.close() } }
        docs.clear()
    }

    private fun <T> open(meta: PageMeta, block: (PdfRenderer.Page, Float, Float) -> T): T? {
        val name = meta.pdfAsset ?: return null
        synchronized(lock) {
            if (closed) return null
            val doc = docs.getOrPut(name) {
                runCatching { PdfRenderer(ParcelFileDescriptor.open(assets.file(name), ParcelFileDescriptor.MODE_READ_ONLY)) }.getOrNull()
            } ?: return null
            if (meta.pdfIndex !in 0 until doc.pageCount) return null
            return runCatching {
                doc.openPage(meta.pdfIndex).use { p -> block(p, meta.width / p.width, meta.height / p.height) }
            }.onFailure { android.util.Log.w("Stilo", "Testo PDF non leggibile", it) }.getOrNull()
        }
    }

    private fun RectF.scaled(sx: Float, sy: Float) = RectF(left * sx, top * sy, right * sx, bottom * sy)

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun searchPage(p: PdfRenderer.Page, query: String, sx: Float, sy: Float): List<List<RectF>> =
        p.searchText(query).map { m -> m.bounds.map { it.scaled(sx, sy) } }.filter { it.isNotEmpty() }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun textOf(p: PdfRenderer.Page): String = p.textContents.joinToString("\n") { it.text }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun linksOf(p: PdfRenderer.Page, sx: Float, sy: Float): List<PdfLink> {
        val inside = p.gotoLinks.map { l ->
            PdfLink(l.bounds.map { it.scaled(sx, sy) }, l.destination.pageNumber, l.destination.yCoordinate * sy, null)
        }
        val outside = p.linkContents.map { l -> PdfLink(l.bounds.map { it.scaled(sx, sy) }, -1, 0f, l.uri) }
        return inside + outside
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun selectOn(p: PdfRenderer.Page, x0: Float, y0: Float, x1: Float, y1: Float, sx: Float, sy: Float): List<RectF> {
        val sel = p.selectContent(
            SelectionBoundary(Point(x0.toInt(), y0.toInt())), SelectionBoundary(Point(x1.toInt(), y1.toInt())),
        ) ?: return emptyList()
        val rects = sel.selectedTextContents.flatMap { it.bounds }.map { it.scaled(sx, sy) }.filter { it.width() > 0f && it.height() > 0f }
        return lines(rects)
    }

    companion object {
        /** Unisce i rettangoli che stanno sulla stessa riga. */
        fun lines(rects: List<RectF>): List<RectF> {
            val out = ArrayList<RectF>()
            for (r in rects.sortedBy { it.centerY() }) {
                val same = out.lastOrNull()?.takeIf { l ->
                    val overlap = min(l.bottom, r.bottom) - max(l.top, r.top)
                    overlap > 0.5f * min(l.height(), r.height())
                }
                if (same != null) same.union(r) else out += RectF(r)
            }
            return out
        }
    }
}
