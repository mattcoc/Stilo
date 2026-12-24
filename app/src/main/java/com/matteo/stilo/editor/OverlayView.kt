package com.matteo.stilo.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.PageItem
import com.matteo.stilo.ink.PageRenderer
import kotlin.math.hypot

/** Elementi selezionati con il lazo, con la trasformazione in corso non ancora applicata. */
class Selection(val page: PageState, val items: List<PageItem>) {
    val box = RectF().also { r -> items.forEach { r.union(it.bounds) } }
    val matrix = Matrix()
    var scale = 1f
    var degrees = 0f

    /** Angoli del riquadro (in senso orario da alto-sinistra) in coordinate pagina trasformate. */
    fun corners(): FloatArray {
        val c = floatArrayOf(box.left, box.top, box.right, box.top, box.right, box.bottom, box.left, box.bottom)
        matrix.mapPoints(c)
        return c
    }
}

private class LaserPoint(val x: Float, val y: Float, val time: Long, val start: Boolean)

/** Tutto ciò che sta sopra l'inchiostro e non fa parte della pagina. */
@SuppressLint("ViewConstructor")
class OverlayView(context: Context, private val view: DocumentView, renderer: PageRenderer) : View(context) {
    private val density = resources.displayMetrics.density
    private val painter = renderer
    private val toView = Matrix()

    var accent = 0xFF2743C9.toInt()
    var surface = 0xFFFFFFFF.toInt()

    var ruler: Ruler? = null
        set(v) { field = v; invalidate() }

    /** Lunghezza del tratto che si sta tirando lungo il righello, scritta vicino alla penna. */
    class Measure(val x: Float, val y: Float, val text: String)

    var measure: Measure? = null
        set(v) { field = v; invalidate() }

    var draft: Pair<PageState, InkStroke>? = null
        set(v) { field = v; invalidate(); onDraftChanged() }

    /** Chiamato quando cambia la bozza: la lente la mostra anche lei. */
    var onDraftChanged: () -> Unit = {}

    /** Risultati della ricerca da evidenziare; [currentHit] è quello selezionato. */
    var hits: List<SearchHit> = emptyList()
        set(v) { field = v; invalidate() }
    var currentHit: SearchHit? = null
        set(v) { field = v; invalidate() }

    /** Riquadro inquadrato dalla lente, in coordinate della sua pagina. */
    var magBox: Pair<PageState, RectF>? = null
        set(v) { field = v; invalidate() }
    var selection: Selection? = null
        set(v) { field = v; invalidate() }

    /** Elementi appena deselezionati, mostrati finché i tasselli non li contengono di nuovo. */
    var ghosts: Pair<PageState, List<PageItem>>? = null
        set(v) { field = v; invalidate() }
    private val lasso = Path()
    private var lassoActive = false
    private var dash = 0f

    private var cursorX = 0f
    private var cursorY = 0f
    private var cursorRadius = 0f
    private var cursorFilled = 0

    private val laser = ArrayList<LaserPoint>()

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()

    fun lassoStart(x: Float, y: Float) {
        lasso.rewind()
        lasso.moveTo(x, y)
        lassoActive = true
        invalidate()
    }

    fun lassoTo(x: Float, y: Float) {
        lasso.lineTo(x, y)
        invalidate()
    }

    fun lassoEnd() {
        lassoActive = false
        invalidate()
    }

    /** Cerchio della gomma ([color] = 0) o punto d'inchiostro sotto la penna sospesa. */
    fun showCursor(x: Float, y: Float, radius: Float, color: Int = 0) {
        cursorX = x
        cursorY = y
        cursorRadius = radius
        cursorFilled = color
        invalidate()
    }

    fun hideCursor() {
        if (cursorRadius == 0f) return
        cursorRadius = 0f
        invalidate()
    }

    fun laserTo(x: Float, y: Float, start: Boolean) {
        laser += LaserPoint(x, y, SystemClock.uptimeMillis(), start)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (hits.isNotEmpty()) drawHits(canvas)
        magBox?.let { (page, r) -> drawMagBox(canvas, page, r) }
        ghosts?.let { (page, items) -> drawItems(canvas, page, items, null) }
        selection?.let { s ->
            drawItems(canvas, s.page, s.items, s.matrix)
            drawFrame(canvas, s)
        }
        ruler?.let { drawRuler(canvas, it) }
        draft?.let { (page, stroke) -> drawItems(canvas, page, listOf(stroke), null) }
        measure?.let { drawMeasure(canvas, it) }
        if (lassoActive) drawLasso(canvas)
        if (laser.isNotEmpty()) drawLaser(canvas)
        if (cursorRadius > 0f) drawCursor(canvas)
    }

    private fun drawItems(canvas: Canvas, page: PageState, items: List<PageItem>, extra: Matrix?) {
        canvas.save()
        val l = view.pageLeft(page)
        val t = view.pageTop(page)
        canvas.clipRect(l, t, l + page.width * view.scale, t + page.height * view.scale)
        view.pageToView(page, toView)
        canvas.concat(toView)
        extra?.let(canvas::concat)
        painter.drawItems(canvas, page.meta, items, null, tapes = page.tapes)
        canvas.restore()
    }

    /** Tacche in centimetri veri del foglio, con lo zero al centro, e l'angolo nel quadrante. */
    private fun drawRuler(canvas: Canvas, r: Ruler) {
        val dark = Color.luminance(surface) < 0.4f
        val ink = if (dark) 0xFFE8EAF2.toInt() else 0xFF2A3042.toInt()
        val reach = hypot(width.toFloat(), height.toFloat()) + r.half
        canvas.save()
        canvas.translate(r.x, r.y)
        canvas.rotate(r.degrees)
        fill.color = surface and 0x00FFFFFF or 0xDC000000.toInt()
        canvas.drawRect(-reach, -r.half, reach, r.half, fill)
        line.pathEffect = null
        line.color = accent
        line.strokeWidth = 1.2f * density
        canvas.drawLine(-reach, -r.half, reach, -r.half, line)
        canvas.drawLine(-reach, r.half, reach, r.half, line)

        val mm = CM / 10 * view.scale
        // Con lo zoom lontano le tacche si diradano, invece di diventare una macchia.
        val every = intArrayOf(1, 5, 10, 50).first { it * mm >= 3f * density || it == 50 }
        val label = intArrayOf(10, 20, 50, 100).first { it * mm >= 20f * density || it == 100 }
        line.color = ink
        text.color = ink
        text.textSize = 11f * density
        text.isFakeBoldText = false
        for (k in 0..(reach / mm).toInt() step every) {
            val h = density * if (k % 10 == 0) 13f else if (k % 5 == 0) 9f else 5.5f
            line.strokeWidth = density * if (k % 10 == 0) 1.2f else 0.7f
            for (x in if (k == 0) floatArrayOf(0f) else floatArrayOf(k * mm, -k * mm)) {
                canvas.drawLine(x, -r.half, x, -r.half + h, line)
                canvas.drawLine(x, r.half, x, r.half - h, line)
                if (k % label == 0 && k > 0) canvas.drawText("${k / 10}", x, -r.half + 25 * density, text)
            }
        }

        val dial = r.half * Ruler.DIAL
        fill.color = surface
        canvas.drawCircle(0f, 0f, dial, fill)
        line.color = accent
        line.strokeWidth = 1.5f * density
        canvas.drawCircle(0f, 0f, dial, line)
        // Il numero resta dritto comunque sia girato il righello.
        canvas.rotate(-r.degrees)
        text.textSize = 14f * density
        text.isFakeBoldText = true
        text.color = if (r.zero != 0f) accent else ink
        canvas.drawText("${r.angle}°", 1.5f * density, 5f * density, text)
        canvas.restore()
    }

    private fun drawMeasure(canvas: Canvas, m: Measure) {
        text.textSize = 13f * density
        text.isFakeBoldText = true
        val w = text.measureText(m.text) / 2 + 9 * density
        val x = m.x.coerceIn(w, (width - w).coerceAtLeast(w))
        val y = (m.y - 46 * density).coerceAtLeast(16 * density)
        fill.color = accent
        canvas.drawRoundRect(x - w, y - 13 * density, x + w, y + 13 * density, 13 * density, 13 * density, fill)
        text.color = if (Color.luminance(accent) > 0.5f) 0xFF171B2B.toInt() else 0xFFFFFFFF.toInt()
        canvas.drawText(m.text, x, y + 4.5f * density, text)
    }

    private fun drawFrame(canvas: Canvas, s: Selection) {
        view.pageToView(s.page, toView)
        val c = s.corners()
        toView.mapPoints(c)
        path.rewind()
        path.moveTo(c[0], c[1])
        for (i in 1..3) path.lineTo(c[i * 2], c[i * 2 + 1])
        path.close()
        fill.color = accent and 0x00FFFFFF or 0x12000000
        canvas.drawPath(path, fill)
        line.pathEffect = null
        line.color = accent
        line.strokeWidth = 1.5f * density
        canvas.drawPath(path, line)

        val h = rotateHandle(c)
        canvas.drawLine((c[0] + c[2]) / 2, (c[1] + c[3]) / 2, h[0], h[1], line)
        for (i in 0..3) handle(canvas, c[i * 2], c[i * 2 + 1])
        handle(canvas, h[0], h[1])
    }

    private fun handle(canvas: Canvas, x: Float, y: Float) {
        fill.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(x, y, 6.5f * density, fill)
        line.strokeWidth = 2f * density
        canvas.drawCircle(x, y, 6.5f * density, line)
    }

    /** Maniglia di rotazione: 30 dp oltre il lato superiore. [c] sono gli angoli in pixel. */
    private fun rotateHandle(c: FloatArray): FloatArray {
        val mx = (c[0] + c[2]) / 2
        val my = (c[1] + c[3]) / 2
        var nx = mx - (c[4] + c[6]) / 2
        var ny = my - (c[5] + c[7]) / 2
        val len = hypot(nx, ny)
        if (len < 1f) { nx = 0f; ny = -1f } else { nx /= len; ny /= len }
        return floatArrayOf(mx + nx * 30 * density, my + ny * 30 * density)
    }

    enum class Grip { MOVE, SCALE, ROTATE }

    /** Cosa c'è sotto il punto (x, y) del riquadro di selezione; per SCALE anche l'indice dell'angolo. */
    fun hit(x: Float, y: Float): Pair<Grip, Int>? {
        val s = selection ?: return null
        view.pageToView(s.page, toView)
        val c = s.corners()
        toView.mapPoints(c)
        val reach = 22 * density
        val h = rotateHandle(c)
        if (hypot(x - h[0], y - h[1]) < reach) return Grip.ROTATE to 0
        for (i in 0..3) if (hypot(x - c[i * 2], y - c[i * 2 + 1]) < reach) return Grip.SCALE to i
        if (Geometry.contains(c, x, y)) return Grip.MOVE to 0
        val near = (0..3).any {
            val j = (it + 1) % 4
            Geometry.distToSegment(x, y, c[it * 2], c[it * 2 + 1], c[j * 2], c[j * 2 + 1]) < 12 * density
        }
        return if (near) Grip.MOVE to 0 else null
    }

    /** Riquadro della selezione in pixel, per posizionare la barra delle azioni. */
    fun selectionBounds(): RectF? {
        val s = selection ?: return null
        view.pageToView(s.page, toView)
        val c = s.corners()
        toView.mapPoints(c)
        val h = rotateHandle(c)
        return RectF(
            minOf(c[0], c[2], minOf(c[4], c[6])), minOf(c[1], c[3], minOf(c[5], c[7], h[1])),
            maxOf(c[0], c[2], maxOf(c[4], c[6])), maxOf(c[1], c[3], maxOf(c[5], c[7], h[1])),
        )
    }

    private fun drawHits(canvas: Canvas) {
        val r = RectF()
        for (hit in hits) {
            val current = hit === currentHit
            val l = view.pageLeft(hit.page)
            val t = view.pageTop(hit.page)
            if (t > height || t + hit.page.height * view.scale < 0) continue
            for (rect in hit.rects) {
                r.set(l + rect.left * view.scale, t + rect.top * view.scale, l + rect.right * view.scale, t + rect.bottom * view.scale)
                r.inset(-1.5f * density, -1.5f * density)
                fill.color = if (current) 0x88FF9F1C.toInt() else 0x55FFD43B
                canvas.drawRoundRect(r, 3 * density, 3 * density, fill)
                if (current) {
                    line.color = 0xFFE8890C.toInt()
                    line.strokeWidth = 2f * density
                    canvas.drawRoundRect(r, 3 * density, 3 * density, line)
                }
            }
        }
    }

    private fun drawMagBox(canvas: Canvas, page: PageState, box: RectF) {
        val l = view.pageLeft(page) + box.left * view.scale
        val t = view.pageTop(page) + box.top * view.scale
        val r = RectF(l, t, l + box.width() * view.scale, t + box.height() * view.scale)
        fill.color = accent and 0x00FFFFFF or 0x10000000
        canvas.drawRect(r, fill)
        val zone = RectF(r.left + r.width() * MAG_ADVANCE, r.top, r.right, r.bottom)
        fill.color = accent and 0x00FFFFFF or 0x1E000000
        canvas.drawRect(zone, fill)
        line.pathEffect = null
        line.color = accent
        line.strokeWidth = 2f * density
        canvas.drawRoundRect(r, 2 * density, 2 * density, line)
    }

    private fun drawLasso(canvas: Canvas) {
        fill.color = accent and 0x00FFFFFF or 0x14000000
        canvas.drawPath(lasso, fill)
        line.color = accent
        line.strokeWidth = 2f * density
        line.pathEffect = DashPathEffect(floatArrayOf(7 * density, 6 * density), dash)
        canvas.drawPath(lasso, line)
        line.pathEffect = null
        dash -= density * 0.6f
        postInvalidateOnAnimation()
    }

    private fun drawCursor(canvas: Canvas) {
        if (cursorFilled != 0) {
            fill.color = cursorFilled
            canvas.drawCircle(cursorX, cursorY, cursorRadius, fill)
            return
        }
        fill.color = 0x30808AA5
        canvas.drawCircle(cursorX, cursorY, cursorRadius, fill)
        line.color = 0xCC5A6278.toInt()
        line.strokeWidth = 1.2f * density
        canvas.drawCircle(cursorX, cursorY, cursorRadius, line)
    }

    private fun drawLaser(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        // Il tratto resta visibile mentre si disegna e svanisce quando la penna si ferma.
        val idle = now - laser.last().time
        if (idle > LASER_HOLD + LASER_FADE) {
            laser.clear()
            return
        }
        val alpha = if (idle < LASER_HOLD) 1f else 1f - (idle - LASER_HOLD) / LASER_FADE.toFloat()
        path.rewind()
        for (p in laser) if (p.start) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        line.pathEffect = CornerPathEffect(8 * density)
        fun pass(color: Int, a: Float, width: Float) {
            line.color = color and 0x00FFFFFF or ((a * alpha * 255).toInt() shl 24)
            line.strokeWidth = width * density
            canvas.drawPath(path, line)
        }
        pass(0xFF2D55, 0.16f, 14f)
        pass(0xFF2D55, 0.35f, 7.5f)
        pass(0xFF2D55, 1f, 3.6f)
        pass(0xFFFFFF, 0.9f, 1.3f)
        line.pathEffect = null
        val tip = laser.last()
        if (idle < LASER_HOLD) {
            fill.color = 0x55FF2D55
            canvas.drawCircle(tip.x, tip.y, 9 * density, fill)
            fill.color = 0xFFFF2D55.toInt()
            canvas.drawCircle(tip.x, tip.y, 4 * density, fill)
        }
        postInvalidateOnAnimation()
    }

    companion object {
        /** Oltre questa frazione della lente, finire un tratto la fa avanzare. */
        const val MAG_ADVANCE = 0.78f
        /** Un centimetro in punti. */
        const val CM = 72f / 2.54f
        private const val LASER_HOLD = 900L
        private const val LASER_FADE = 500L
    }
}
