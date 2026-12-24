package com.matteo.stilo.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.matteo.stilo.data.PageItem
import com.matteo.stilo.data.PageMeta
import com.matteo.stilo.editor.NoteDocument
import com.matteo.stilo.editor.PageState
import com.matteo.stilo.ink.AssetStore
import com.matteo.stilo.ink.PageRenderer
import com.matteo.stilo.ink.Tapes
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object Exporter {
    /** Risoluzione massima dello sfondo per le pagine importate da PDF: circa 220 punti per pollice. */
    private const val PDF_BACKGROUND = 3f

    /**
     * Pixel complessivi per gli sfondi PDF. PdfDocument conserva ogni immagine fino alla scrittura finale:
     * con molte pagine la risoluzione scende invece di esaurire la memoria.
     */
    private const val BACKGROUND_BUDGET = 60_000_000f

    /** Pixel per punto delle pagine esportate come immagine, e quanti al massimo in tutto. */
    private const val IMAGE_SCALE = 3.5f
    private const val IMAGE_BUDGET = 24_000_000f

    /** Scrive le pagine in un PDF. I tratti restano vettoriali, quindi nitidi a ogni ingrandimento. */
    suspend fun pdf(doc: NoteDocument, pages: List<PageState>, out: OutputStream) {
        val content = pages.map { Sheet(it.meta, doc.contents(it), it.tapes) }
        withContext(Dispatchers.Default) {
            try {
                writePdf(doc.assets, content, out)
            } catch (e: OutOfMemoryError) {
                throw IOException("Memoria insufficiente per questo PDF", e)
            }
        }
    }

    /** I nastri escono come si vedono in quel momento: coperti o scoperti. */
    private class Sheet(val meta: PageMeta, val items: List<PageItem>, val tapes: Tapes)

    private fun writePdf(assets: AssetStore, pages: List<Sheet>, out: OutputStream) {
        val pdf = PdfDocument()
        val renderer = PageRenderer(assets, forPdf = true)
        val filter = Paint(Paint.FILTER_BITMAP_FLAG)
        val backgroundArea = pages.sumOf { if (it.meta.pdfAsset != null) (it.meta.width * it.meta.height).toDouble() else 0.0 }
        val bg = if (backgroundArea <= 0.0) PDF_BACKGROUND
        else sqrt(BACKGROUND_BUDGET / backgroundArea).toFloat().coerceIn(1f, PDF_BACKGROUND)
        try {
            pages.forEachIndexed { i, sheet ->
                val meta = sheet.meta
                val area = NoteDocument.used(meta, sheet.items)
                val info = PdfDocument.PageInfo.Builder(area.width().roundToInt(), area.height().roundToInt(), i + 1).create()
                val page = pdf.startPage(info)
                page.canvas.translate(-area.left, -area.top)
                renderer.drawPaper(page.canvas, meta, area)
                if (meta.pdfAsset != null) {
                    val bmp = Bitmap.createBitmap(
                        (meta.width * bg).roundToInt(), (meta.height * bg).roundToInt(),
                        Bitmap.Config.ARGB_8888,
                    )
                    bmp.eraseColor(meta.tone.paper)
                    assets.drawPdf(meta, bmp, Matrix().apply { setScale(bg, bg) })
                    page.canvas.drawBitmap(bmp, null, area, filter)
                    bmp.recycle()
                }
                renderer.drawItems(page.canvas, meta, sheet.items, null, tapes = sheet.tapes)
                pdf.finishPage(page)
            }
            pdf.writeTo(out)
        } finally {
            pdf.close()
        }
    }

    fun fileName(title: String) = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().take(80).ifBlank { "Stilo" }

    private fun shareFile(context: Context, name: String): File {
        val dir = File(context.cacheDir, "export").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        return File(dir, name)
    }

    private fun share(context: Context, file: File, mime: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, null))
    }

    suspend fun sharePdf(context: Context, doc: NoteDocument) {
        val file = withContext(Dispatchers.IO) { shareFile(context, "${fileName(doc.title)}.pdf") }
        file.outputStream().buffered().use { pdf(doc, doc.pages.toList(), it) }
        share(context, file, "application/pdf")
    }

    suspend fun sharePageImage(context: Context, doc: NoteDocument, page: PageState) {
        val bmp = doc.renderImage(page, page.tapes) { a ->
            (a.width() * min(IMAGE_SCALE, sqrt(IMAGE_BUDGET / (a.width() * a.height())))).roundToInt().coerceAtLeast(1)
        }
        val file = withContext(Dispatchers.IO) {
            shareFile(context, "${fileName(doc.title)} - ${doc.pages.indexOf(page) + 1}.png").also { f ->
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        share(context, file, "image/png")
    }
}
