package com.matteo.stilo.ink

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import android.util.LruCache
import com.matteo.stilo.data.ImageItem
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.MM
import com.matteo.stilo.data.PageItem
import com.matteo.stilo.data.PageMeta
import com.matteo.stilo.data.PaperTemplate
import com.matteo.stilo.data.PenKind
import com.matteo.stilo.data.TextItem
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sqrt
import com.matteo.stilo.R
import com.matteo.stilo.str

/** Immagini e PDF allegati a un quaderno. Utilizzabile da più thread. */
class AssetStore(val dir: File) {
    private val images = object : LruCache<String, Bitmap>(96 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val docs = HashMap<String, PdfRenderer?>()
    private val lock = Any()
    private var closed = false

    /** Il nome arriva da file che possono provenire da un backup: mai uscire dalla cartella. */
    fun file(name: String) = File(dir, File(name).name)

    fun image(name: String): Bitmap? = images.get(name)
        ?: BitmapFactory.decodeFile(file(name).path)?.also { images.put(name, it) }

    /** Disegna la pagina PDF su [target]; [pageToTarget] parte dalle coordinate del foglio di Stilo. */
    fun drawPdf(meta: PageMeta, target: Bitmap, pageToTarget: Matrix) {
        val name = meta.pdfAsset ?: return
        synchronized(lock) {
            if (closed) return
            val doc = docs.getOrPut(name) {
                runCatching {
                    PdfRenderer(ParcelFileDescriptor.open(file(name), ParcelFileDescriptor.MODE_READ_ONLY))
                }.onFailure { Log.e("Stilo", "PDF non apribile: $name", it) }.getOrNull()
            } ?: return
            if (meta.pdfIndex !in 0 until doc.pageCount) return
            doc.openPage(meta.pdfIndex).use { p ->
                val m = Matrix()
                m.setScale(meta.width / p.width, meta.height / p.height)
                m.postConcat(pageToTarget)
                p.render(target, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
        }
    }

    fun close() = synchronized(lock) {
        closed = true
        docs.values.forEach { runCatching { it?.close() } }
        docs.clear()
    }
}

/**
 * Disegna il contenuto di una pagina su qualsiasi Canvas (schermo, bitmap o PDF), in punti.
 * Un'istanza non è condivisibile tra thread. [forPdf] va attivato quando si scrive in un PDF.
 */
class PageRenderer(private val assets: AssetStore, private val forPdf: Boolean = false) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val dst = RectF()
    private val grain by lazy {
        BitmapShader(InkEngine.grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
            val k = InkEngine.GRAIN_SIZE / InkEngine.grain.width
            setLocalMatrix(Matrix().apply { setScale(k, k) })
        }
    }

    fun drawPaper(c: Canvas, meta: PageMeta, region: RectF) {
        fill.color = meta.tone.paper
        c.drawRect(region, fill)
        if (meta.pdfAsset == null) drawTemplate(c, meta, region)
    }

    fun drawItems(c: Canvas, meta: PageMeta, items: List<PageItem>, region: RectF?, hidden: Set<Long> = emptySet()) {
        // Immagini sotto, poi testi e infine inchiostro: si scrive sempre "sopra" a ciò che si incolla.
        for (layer in 0..2) for (item in items) {
            val l = when (item) {
                is ImageItem -> 0
                is TextItem -> 1
                is InkStroke -> 2
            }
            if (l != layer || item.id in hidden) continue
            if (region != null && !RectF.intersects(region, item.bounds)) continue
            drawItem(c, item, meta.tone.dark)
        }
    }

    fun drawItem(c: Canvas, item: PageItem, darkPaper: Boolean) {
        when (item) {
            is InkStroke -> drawStroke(c, item, darkPaper)
            is ImageItem -> {
                val bmp = assets.image(item.asset) ?: return
                c.save()
                c.translate(item.cx, item.cy)
                c.rotate(item.rotation)
                dst.set(-item.width / 2, -item.height / 2, item.width / 2, item.height / 2)
                c.drawBitmap(bmp, null, dst, image)
                c.restore()
            }
            is TextItem -> {
                c.save()
                c.rotate(item.rotation, item.x + item.contentWidth / 2, item.y + item.height / 2)
                c.translate(item.x, item.y)
                item.layout.draw(c)
                c.restore()
            }
        }
    }

    private fun drawStroke(c: Canvas, s: InkStroke, darkPaper: Boolean) {
        ink.style = if (s.shape) Paint.Style.STROKE else Paint.Style.FILL
        ink.strokeWidth = s.size
        ink.blendMode = null
        ink.shader = null
        ink.colorFilter = null
        ink.color = s.color
        when (s.kind) {
            // Moltiplicato come un vero evidenziatore: il testo sotto resta nero. Su carta scura
            // moltiplicare cancellerebbe il colore, quindi si usa la semplice trasparenza.
            PenKind.HIGHLIGHTER -> if (!darkPaper) ink.blendMode = BlendMode.MULTIPLY
            PenKind.PENCIL -> {
                ink.color = Color.WHITE
                ink.shader = grain
                ink.colorFilter = PorterDuffColorFilter(s.color, PorterDuff.Mode.MULTIPLY)
            }
            else -> Unit
        }
        if (forPdf && s.kind == PenKind.PENCIL) drawGrainCrop(c, s) else c.drawPath(s.path, ink)
    }

    /**
     * Il PDF non sa esprimere la trama colorata della matita: Android la sostituirebbe con un'immagine
     * grande quanto la pagina per ogni tratto. Qui se ne prepara una grande quanto il tratto, più nitida.
     */
    private fun drawGrainCrop(c: Canvas, s: InkStroke) {
        // Il PDF tiene in memoria ogni immagine fino alla fine: solo la parte visibile, e con un tetto.
        val clip = c.clipBounds
        val box = RectF(s.bounds).apply { inset(-1f, -1f) }
        if (!box.intersect(clip.left.toFloat(), clip.top.toFloat(), clip.right.toFloat(), clip.bottom.toFloat())) return
        var k = min(PDF_DETAIL, sqrt(MAX_CROP / (box.width() * box.height())))
        if (pdfPixels > PDF_BUDGET) k = min(k, 1.5f)
        k = k.coerceAtLeast(1f)
        val w = ceil(box.width() * k).toInt().coerceAtLeast(1)
        val h = ceil(box.height() * k).toInt().coerceAtLeast(1)
        pdfPixels += w.toLong() * h
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply {
            scale(k, k)
            translate(-box.left, -box.top)
            drawPath(s.path, ink)
        }
        dst.set(box.left, box.top, box.left + w / k, box.top + h / k)
        c.drawBitmap(bmp, null, dst, image)
    }

    /** Pixel delle trame già messe nel PDF in corso. */
    private var pdfPixels = 0L

    private fun drawTemplate(c: Canvas, meta: PageMeta, r: RectF) {
        val w = meta.width
        val h = meta.height
        line.color = meta.tone.line
        line.strokeWidth = 0.6f
        when (meta.template) {
            PaperTemplate.BLANK -> Unit
            PaperTemplate.LINES -> {
                rows(c, r, 28f * MM, h - 10f * MM, 8f * MM, 0f, w)
                line.color = meta.tone.accent
                c.drawLine(24f * MM, 0f, 24f * MM, h, line)
            }
            PaperTemplate.GRID5 -> grid(c, r, w, h, 5f * MM)
            PaperTemplate.GRID4 -> grid(c, r, w, h, 4f * MM)
            PaperTemplate.DOTS -> {
                val step = 5f * MM
                val ox = (w % step) / 2
                val oy = (h % step) / 2
                fill.color = meta.tone.line
                var y = oy + step * ceil((r.top - 1f - oy) / step)
                while (y < minOf(r.bottom + 1f, h)) {
                    var x = ox + step * ceil((r.left - 1f - ox) / step)
                    while (x < minOf(r.right + 1f, w)) {
                        c.drawCircle(x, y, 0.85f, fill)
                        x += step
                    }
                    y += step
                }
            }
            PaperTemplate.CORNELL -> {
                val bottom = h - 52f * MM
                rows(c, r, 30f * MM, bottom - 4f, 8f * MM, 60f * MM, w)
                line.color = meta.tone.accent
                line.strokeWidth = 1f
                c.drawLine(0f, 22f * MM, w, 22f * MM, line)
                c.drawLine(60f * MM, 22f * MM, 60f * MM, bottom, line)
                c.drawLine(0f, bottom, w, bottom, line)
            }
            PaperTemplate.MUSIC -> {
                val gap = 2f * MM
                var y = 22f * MM
                while (y + 4 * gap < h - 12f * MM) {
                    for (i in 0..4) c.drawLine(15f * MM, y + i * gap, w - 15f * MM, y + i * gap, line)
                    y += 4 * gap + 13f * MM
                }
            }
            PaperTemplate.WEEK -> week(c, meta)
        }
    }

    private fun rows(c: Canvas, r: RectF, from: Float, to: Float, step: Float, x0: Float, x1: Float) {
        var y = from + step * maxOf(0f, floor((r.top - from) / step))
        while (y <= minOf(to, r.bottom + 1f)) {
            c.drawLine(x0, y, x1, y, line)
            y += step
        }
    }

    private fun grid(c: Canvas, r: RectF, w: Float, h: Float, step: Float) {
        line.strokeWidth = 0.5f
        var x = (w % step) / 2
        while (x < w) {
            if (x > r.left - 1 && x < r.right + 1) c.drawLine(x, 0f, x, h, line)
            x += step
        }
        var y = (h % step) / 2
        while (y < h) {
            if (y > r.top - 1 && y < r.bottom + 1) c.drawLine(0f, y, w, y, line)
            y += step
        }
    }

    private fun week(c: Canvas, meta: PageMeta) {
        val days = java.time.DayOfWeek.entries.map { d ->
            d.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()).replaceFirstChar { it.titlecase() }
        } + str(R.string.week_notes)
        val cols = if (meta.width > meta.height) 4 else 2
        val rows = 8 / cols
        val m = 10f * MM
        val gap = 4f * MM
        val cw = (meta.width - 2 * m - gap * (cols - 1)) / cols
        val ch = (meta.height - 2 * m - gap * (rows - 1)) / rows
        label.textSize = 11f
        label.isFakeBoldText = true
        label.color = if (meta.tone.dark) 0xFF9AA2B8.toInt() else 0xFF5A6278.toInt()
        for (i in 0 until 8) {
            val x = m + (i % cols) * (cw + gap)
            val y = m + (i / cols) * (ch + gap)
            line.strokeWidth = 0.8f
            dst.set(x, y, x + cw, y + ch)
            c.drawRoundRect(dst, 6f, 6f, line)
            c.drawLine(x, y + 8f * MM, x + cw, y + 8f * MM, line)
            c.drawText(days[i], x + 8f, y + 15.5f, label)
        }
    }

    private companion object {
        /** Pixel per punto: 216 dpi. */
        const val PDF_DETAIL = 3f

        /** Al massimo 2 milioni di pixel per tratto e circa 160 MB di trame per documento. */
        const val MAX_CROP = 2_000_000f
        const val PDF_BUDGET = 40_000_000L
    }
}
