package com.matteo.stilo.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.matteo.stilo.ink.PageRenderer
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * Lente: una striscia in basso che mostra ingrandito il riquadro [box] di una pagina. Si scrive in
 * grande nella striscia e l'inchiostro finisce piccolo sulla pagina. La vista occupa tutto l'editor
 * ma disegna solo nella parte bassa; gli eventi li riceve e smista [EditorHost].
 */
@SuppressLint("ViewConstructor")
class MagnifierView(context: Context, private val doc: NoteDocument, private val overlay: OverlayView) : View(context) {
    private val density = resources.displayMetrics.density
    private val renderer = PageRenderer(doc.assets)
    private val worker = Executors.newSingleThreadExecutor()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    var deskColor = 0xFFE6E9F1.toInt()
    var stripColor = 0xFFFFFFFF.toInt()
    var accent = 0xFF2743C9.toInt()

    /** Pagina inquadrata e angolo in alto a sinistra del riquadro, in punti. */
    var page: PageState? = null
        private set
    var boxX = 0f
        private set
    var boxY = 0f
        private set

    /** Larghezza del riquadro in punti: più è piccola, più la lente ingrandisce. */
    var boxW = 220f
        private set

    /** Dove ricomincia la riga quando si va a capo. */
    var lineStart = 0f

    /** Chiamato a ogni spostamento del riquadro; [reveal] chiede di portarlo in vista. */
    var onBoxChanged: (reveal: Boolean) -> Unit = {}

    /** Altezza della barra dei comandi sopra la zona di scrittura. */
    val strip = 48 * density

    private val areaH: Float
        get() = (min(height * 0.36f, width / 4.2f)).coerceIn(130 * density, 380 * density).coerceAtMost(height * 0.6f)
    val areaTop: Float get() = height - areaH
    val panelTop: Float get() = areaTop - strip

    /** Pixel della lente per ogni punto della pagina. */
    val k: Float get() = if (boxW > 0f) width / boxW else 1f
    val boxH: Float get() = areaH / k

    fun box() = RectF(boxX, boxY, boxX + boxW, boxY + boxH)

    private var pdf: Pair<Bitmap, RectF>? = null
    private var pdfKey: String? = null
    private var generation = 0

    private var cursorX = 0f
    private var cursorY = 0f
    private var cursorR = 0f
    private var cursorColor = 0

    // ---- Riquadro ----

    fun place(p: PageState, x: Float, y: Float, reveal: Boolean = true) {
        page = p
        doc.load(p)
        boxW = boxW.coerceIn(p.meta.span * MIN_FRACTION, p.meta.span)
        boxX = x.coerceIn(0f, max(0f, p.width - boxW))
        boxY = y.coerceIn(0f, max(0f, p.height - boxH))
        changed(reveal)
    }

    fun setWidth(w: Float) {
        val p = page ?: return
        val cx = boxX + boxW / 2
        val cy = boxY + boxH / 2
        boxW = w.coerceIn(p.meta.span * MIN_FRACTION, p.meta.span)
        place(p, cx - boxW / 2, cy - boxH / 2)
        lineStart = lineStart.coerceAtMost(max(0f, p.width - boxW))
    }

    /** Imposta la larghezza senza spostare nulla: si usa prima di [place]. */
    fun setWidthQuietly(w: Float) {
        boxW = w
    }

    /** Il foglio infinito si è allargato: il riquadro resta sulle stesse parole. */
    fun shift(dx: Float, dy: Float) {
        val p = page ?: return
        lineStart += dx
        place(p, boxX + dx, boxY + dy, reveal = false)
    }

    fun moveBy(dx: Float, dy: Float) {
        val p = page ?: return
        place(p, boxX + dx, boxY + dy, reveal = false)
    }

    /** Avanza verso destra; arrivati in fondo alla riga si va a capo. */
    fun advance() {
        val p = page ?: return
        if (boxX + boxW >= p.width - 0.5f) newLine() else place(p, min(boxX + boxW * STEP, p.width - boxW), boxY)
    }

    fun back() {
        val p = page ?: return
        if (boxX <= 0.5f) return
        place(p, max(0f, boxX - boxW * STEP), boxY)
    }

    /** Torna all'inizio della riga e scende; finita la pagina si passa alla successiva. */
    fun newLine() {
        val p = page ?: return
        val next = boxY + boxH
        if (next + boxH * 0.5f <= p.height) {
            place(p, lineStart, next)
            return
        }
        val i = doc.pages.indexOf(p)
        val following = doc.pages.getOrNull(i + 1) ?: return
        place(following, lineStart, following.height * 0.06f)
    }

    private fun changed(reveal: Boolean) {
        requestPdf()
        invalidate()
        onBoxChanged(reveal)
    }

    // ---- Disegno ----

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        page?.let { place(it, boxX, boxY) }
    }

    fun showCursor(x: Float, y: Float, radius: Float, color: Int = 0) {
        cursorX = x
        cursorY = y
        cursorR = radius
        cursorColor = color
        invalidate()
    }

    fun hideCursor() {
        if (cursorR == 0f) return
        cursorR = 0f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val p = page ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        fill.color = stripColor
        canvas.drawRect(0f, panelTop, w, areaTop, fill)

        canvas.save()
        canvas.clipRect(0f, areaTop, w, h)
        canvas.drawColor(deskColor)
        val k = k
        canvas.translate(0f, areaTop)
        canvas.scale(k, k)
        canvas.translate(-boxX, -boxY)
        val region = box()
        if (region.intersect(0f, 0f, p.width, p.height)) {
            renderer.drawPaper(canvas, p.meta, region)
            pdf?.let { (bmp, src) -> canvas.drawBitmap(bmp, null, src, bitmapPaint) }
            renderer.drawItems(canvas, p.meta, p.items, region, p.hidden, p.tapes)
            overlay.draft?.let { (dp, s) -> if (dp === p) renderer.drawItems(canvas, p.meta, listOf(s), null) }
        }
        canvas.restore()

        // Zona che, finito un tratto, fa avanzare la lente.
        fill.color = accent and 0x00FFFFFF or 0x14000000
        canvas.drawRect(w * OverlayView.MAG_ADVANCE, areaTop, w, h, fill)
        line.color = accent and 0x00FFFFFF or 0x66000000
        line.strokeWidth = 1.5f * density
        canvas.drawLine(w * OverlayView.MAG_ADVANCE, areaTop, w * OverlayView.MAG_ADVANCE, h, line)
        line.color = accent
        line.strokeWidth = 2f * density
        canvas.drawLine(0f, areaTop, w, areaTop, line)

        if (cursorR > 0f) {
            if (cursorColor != 0) {
                fill.color = cursorColor
                canvas.drawCircle(cursorX, cursorY, cursorR, fill)
            } else {
                fill.color = 0x30808AA5
                canvas.drawCircle(cursorX, cursorY, cursorR, fill)
                line.color = 0xCC5A6278.toInt()
                line.strokeWidth = 1.2f * density
                canvas.drawCircle(cursorX, cursorY, cursorR, line)
            }
        }
    }

    /** Lo sfondo PDF del riquadro si disegna a parte, una volta per posizione. */
    private fun requestPdf() {
        val p = page ?: return
        val meta = p.meta
        val w = width
        val h = areaH.toInt()
        if (meta.pdfAsset == null || w <= 0 || h <= 0) {
            pdf = null
            pdfKey = null
            return
        }
        val src = box()
        val key = "${p.id}|${src.left}|${src.top}|${src.right}|$w|$h"
        if (key == pdfKey) return
        pdfKey = key
        val gen = ++generation
        try {
            worker.execute {
                if (gen != generation) return@execute
                val bmp = runCatching { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return@execute
                val s = w / src.width()
                val m = Matrix().apply {
                    setTranslate(-src.left, -src.top)
                    postScale(s, s)
                }
                doc.assets.drawPdf(meta, bmp, m)
                post {
                    if (gen == generation) {
                        pdf = bmp to src
                        invalidate()
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
        }
    }

    fun release() {
        generation++
        worker.shutdownNow()
        pdf = null
    }

    companion object {
        /** Di quanto avanza la lente, in frazioni della sua larghezza. */
        const val STEP = 0.6f
        const val MIN_FRACTION = 0.12f
    }
}
