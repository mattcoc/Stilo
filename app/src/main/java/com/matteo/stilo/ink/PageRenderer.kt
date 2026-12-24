package com.matteo.stilo.ink

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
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
import com.matteo.stilo.data.LineStyle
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
 * Quali nastri di una pagina sono scoperti: [open] vale per tutti, [flipped] sono le eccezioni. Non si
 * salva: riaprendo il quaderno le risposte sono di nuovo coperte.
 */
class Tapes(val open: Boolean = false, val flipped: Set<Long> = emptySet()) {
    fun isOpen(id: Long) = open != (id in flipped)
    fun flip(id: Long) = Tapes(open, if (id in flipped) flipped - id else flipped + id)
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

    fun drawItems(
        c: Canvas, meta: PageMeta, items: List<PageItem>, region: RectF?, hidden: Set<Long> = emptySet(), tapes: Tapes = Tapes(),
    ) {
        // Immagini sotto, poi l'interno delle forme, i testi e infine l'inchiostro: si scrive sempre "sopra".
        for (layer in 0..3) for (item in items) {
            val here = when (item) {
                is ImageItem -> layer == 0
                is TextItem -> layer == 2
                is InkStroke -> layer == 3 || (layer == 1 && item.fill != 0)
            }
            if (!here || item.id in hidden) continue
            if (region != null && !RectF.intersects(region, item.bounds)) continue
            if (layer == 1) drawFill(c, item as InkStroke, meta.tone.dark) else drawItem(c, item, meta.tone.dark, tapes)
        }
    }

    private fun drawFill(c: Canvas, s: InkStroke, darkPaper: Boolean) {
        fill.color = s.fill
        fill.blendMode = if (s.kind == PenKind.HIGHLIGHTER && !darkPaper) BlendMode.MULTIPLY else null
        c.drawPath(s.path, fill)
        fill.blendMode = null
    }

    fun drawItem(c: Canvas, item: PageItem, darkPaper: Boolean, tapes: Tapes = Tapes()) {
        when (item) {
            is InkStroke -> if (item.tape) drawTape(c, item, tapes.isOpen(item.id)) else drawStroke(c, item, darkPaper)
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
        if (s.style != LineStyle.SOLID) ink.pathEffect = dashes(s.style, s.size)
        when {
            s.style != LineStyle.SOLID && s.isArrow -> drawDashedArrow(c, s)
            forPdf && s.kind == PenKind.PENCIL -> drawGrainCrop(c, s)
            else -> c.drawPath(s.path, ink)
        }
        ink.pathEffect = null
    }

    /** Le estremità sono tonde e allungano ogni tratto di [w]: i vuoti ne tengono conto. */
    private fun dashes(style: LineStyle, w: Float) = when (style) {
        LineStyle.DOTTED -> DashPathEffect(floatArrayOf(0.01f, w * 1.2f + 2.4f), 0f)
        else -> DashPathEffect(floatArrayOf(w * 2 + 4f, w * 1.6f + 3.4f), 0f)
    }

    private fun drawDashedArrow(c: Canvas, s: InkStroke) {
        c.drawLine(s.x(0), s.y(0), s.x(1), s.y(1), ink)
        ink.pathEffect = null
        scratch.rewind()
        scratch.moveTo(s.x(2), s.y(2))
        scratch.lineTo(s.x(1), s.y(1))
        scratch.lineTo(s.x(4), s.y(4))
        c.drawPath(scratch, ink)
    }

    /** Coperto è una striscia di carta colorata; scoperto ne resta solo il bordo, per ritrovarla. */
    private fun drawTape(c: Canvas, s: InkStroke, open: Boolean) {
        tape.style = if (s.closed) Paint.Style.FILL else Paint.Style.STROKE
        tape.strokeWidth = s.size
        tape.shader = null
        if (open) {
            tape.color = s.color and 0x00FFFFFF or 0x2E000000
            c.drawPath(s.path, tape)
            return
        }
        tape.color = Color.BLACK
        tape.shader = stripes(s.color)
        c.drawPath(s.path, tape)
    }

    private fun stripes(color: Int) = stripeShaders.getOrPut(color) {
        val light = blend(color, Color.WHITE, 0.16f)
        LinearGradient(0f, 0f, 5f, 5f, intArrayOf(color, color, light, light), floatArrayOf(0f, 0.5f, 0.5f, 1f), Shader.TileMode.REPEAT)
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun mix(x: Int, y: Int) = (x + (y - x) * t).toInt()
        return Color.argb(Color.alpha(a), mix(Color.red(a), Color.red(b)), mix(Color.green(a), Color.green(b)), mix(Color.blue(a), Color.blue(b)))
    }

    private val tape = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
    private val stripeShaders = HashMap<Int, LinearGradient>()
    private val scratch = Path()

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
        val corner = meta.fromCorner
        line.color = meta.tone.line
        line.strokeWidth = 0.6f
        when (meta.template) {
            PaperTemplate.BLANK -> Unit
            PaperTemplate.LINES -> {
                rows(c, r, (if (corner) 4f else 28f) * MM, if (corner) h else h - 10f * MM, 8f * MM, 0f, w)
                if (corner) return
                line.color = meta.tone.accent
                c.drawLine(24f * MM, 0f, 24f * MM, h, line)
            }
            PaperTemplate.GRID5 -> grid(c, r, w, h, 5f * MM, corner)
            PaperTemplate.GRID4 -> grid(c, r, w, h, 4f * MM, corner)
            PaperTemplate.DOTS -> {
                val step = 5f * MM
                val ox = if (corner) 0f else (w % step) / 2
                val oy = if (corner) 0f else (h % step) / 2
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
                val side = if (corner) 0f else 15f * MM
                var y = (if (corner) 6f else 22f) * MM
                while (y + 4 * gap < h - (if (corner) 0f else 12f * MM)) {
                    if (y + 4 * gap > r.top - 1f && y < r.bottom + 1f) for (i in 0..4) c.drawLine(side, y + i * gap, w - side, y + i * gap, line)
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

    private fun grid(c: Canvas, r: RectF, w: Float, h: Float, step: Float, corner: Boolean) {
        line.strokeWidth = 0.5f
        var x = if (corner) 0f else (w % step) / 2
        while (x < w) {
            if (x > r.left - 1 && x < r.right + 1) c.drawLine(x, 0f, x, h, line)
            x += step
        }
        var y = if (corner) 0f else (h % step) / 2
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
