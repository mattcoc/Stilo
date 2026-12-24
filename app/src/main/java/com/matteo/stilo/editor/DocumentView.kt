package com.matteo.stilo.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.PointF
import android.graphics.RectF
import android.util.SizeF
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.View
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.PageItem
import com.matteo.stilo.ink.PageRenderer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import com.matteo.stilo.R
import com.matteo.stilo.str

/**
 * Mostra le pagine in scorrimento verticale. Il contenuto è disegnato in tasselli da [TILE] pixel su
 * thread separati, alla risoluzione esatta dello zoom corrente: il costo di un fotogramma non dipende
 * da quanti tratti ci sono nella pagina. Un tratto nuovo viene aggiunto direttamente ai tasselli.
 */
@SuppressLint("ViewConstructor")
class DocumentView(context: Context, private val doc: NoteDocument) : View(context), DocumentListener {

    private class Tile(val page: PageState, val col: Int, val row: Int) {
        var bitmap: Bitmap? = null
        var paper: Bitmap? = null
        var dirty = true
        var running = false
        var used = 0L
        val pending = ArrayList<PageItem>()
    }

    private class Layer(val scale: Float) {
        val tiles = HashMap<PageState, HashMap<Int, Tile>>()
        fun get(p: PageState, col: Int, row: Int) = tiles[p]?.get(key(col, row))
        fun obtain(p: PageState, col: Int, row: Int) =
            tiles.getOrPut(p) { HashMap() }.getOrPut(key(col, row)) { Tile(p, col, row) }
        fun remove(t: Tile) = tiles[t.page]?.remove(key(t.col, t.row))
        fun all() = tiles.values.asSequence().flatMap { it.values.asSequence() }

        /** Righe e colonne possono essere negative, nei fogli cresciuti verso l'alto o a sinistra. */
        private fun key(col: Int, row: Int) = row * 8192 + col
    }

    private val density = resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())
    private val workers: ExecutorService = Executors.newFixedThreadPool(WORKERS) { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            r.run()
        }, "stilo-tile")
    }
    private val workerRenderer = ThreadLocal.withInitial { PageRenderer(doc.assets) }
    private val uiRenderer = PageRenderer(doc.assets)
    private var running = 0
    private var frame = 0L
    private val pool = ArrayDeque<Bitmap>()

    private var layer = Layer(1f)
    private var previous: Layer? = null

    /** Pixel per punto. */
    var scale = 1f
        private set
    var tx = 0f
        private set
    var ty = 0f
        private set
    private var fitted = false
    private var zooming = false

    var deskColor = 0xFFE6E9F1.toInt()
        set(value) {
            field = value
            invalidate()
        }
    var hintColor = 0xFF8088A0.toInt()

    /** Margine superiore/inferiore attorno al documento, in pixel. */
    private val margin = 20f * density

    var onViewport: () -> Unit = {}

    /** Chiamato quando cambia il contenuto di una pagina: serve alla lente per ridisegnarsi. */
    var onContent: (PageState) -> Unit = {}

    /** Spazio coperto in basso (dalla lente): si può scorrere fino a far uscire il documento da sotto. */
    var bottomInset = 0f
        set(value) {
            field = value
            if (width > 0) moved()
        }
    var onTilesSettled: () -> Unit = {}

    private val paperPaint = Paint()
    private val shadowPaint = Paint().apply { setShadowLayer(10f * density, 0f, 2f * density, 0x33101830) }
    private val filterPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 14f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val rectF = RectF()
    private val rect = Rect()

    init {
        doc.listener = this
    }

    // ---- Geometria ----

    /** Zoom di riferimento (100%): pagina a tutta larghezza, ma non oltre 900 dp in orizzontale. */
    private fun fitScale(w: Int) = max(0.05f, min(w - 2 * SIDE * density, 900f * density) / doc.maxWidth)
    private val fitScale: Float get() = fitScale(width)
    private val minScale: Float
        get() {
            val p = doc.pages.getOrNull(doc.currentPage) ?: return fitScale * 0.5f
            val whole = min((height - 2 * margin) / p.height * 0.6f, if (p.meta.endless) width / p.width * 0.9f else Float.MAX_VALUE)
            return min(fitScale * 0.5f, whole).coerceAtLeast(0.05f)
        }
    private val maxScale: Float get() = max(fitScale * 6f, 12f)

    /** Zoom che rende [p] larga quanto lo schermo, in qualsiasi orientamento. */
    private fun pageFitScale(p: PageState) = (width / p.meta.span).coerceIn(0.05f, maxScale)

    /** Pagina adattata con il doppio tocco: resta adattata anche ruotando il tablet, finché non si zooma o scorre. */
    private var fittedPage: PageState? = null

    fun pageLeft(p: PageState) = tx + p.left * scale
    fun pageTop(p: PageState) = ty + p.top * scale

    fun pageToView(p: PageState, out: Matrix) {
        out.setScale(scale, scale)
        out.postTranslate(pageLeft(p), pageTop(p))
    }

    fun viewToPage(p: PageState, out: Matrix) {
        out.setTranslate(-pageLeft(p), -pageTop(p))
        out.postScale(1 / scale, 1 / scale)
    }

    fun pageAt(x: Float, y: Float): PageState? = doc.pages.firstOrNull {
        val l = pageLeft(it)
        val t = pageTop(it)
        x >= l && x <= l + it.width * scale && y >= t && y <= t + it.height * scale
    }

    private fun visibleRange(): IntRange {
        val first = doc.pages.indexOfFirst { pageTop(it) + it.height * scale > 0 }
        if (first < 0) return IntRange.EMPTY
        var last = first
        while (last + 1 < doc.pages.size && pageTop(doc.pages[last + 1]) < height) last++
        return first..last
    }

    /**
     * [soft]: durante trascinamenti e inerzia, se il limite laterale si stringe di colpo (esce di vista una
     * pagina più larga) la vista ci arriva scivolando invece di saltare.
     */
    private fun clamp(soft: Boolean = false) {
        val h = doc.height * scale + ADD_ZONE * density
        ty = if (h + 2 * margin <= height) {
            max(margin, (height - doc.height * scale) / 2 - ADD_ZONE * density / 2)
        } else {
            ty.coerceIn(height - bottomInset - margin - h, margin)
        }
        val target = horizontalTarget()
        val step = SNAP_STEP * density
        tx = if (!soft || abs(target - tx) <= step) target else tx + (if (target > tx) step else -step)
    }

    /**
     * Dove deve stare il centro in orizzontale. Conta la pagina più larga tra quelle che si vedono, non
     * la più larga del quaderno: una pagina che sta nello schermo resta ferma al centro anche se più
     * avanti ce n'è una più grande. Ingrandita oltre lo schermo si sposta solo fino ai suoi bordi.
     */
    private fun horizontalTarget(): Float {
        val half = visibleWidth() * scale / 2
        return if (half * 2 <= width + 1f) width / 2f else tx.coerceIn(width - half, half)
    }

    private fun visibleWidth(): Float {
        var w = 0f
        for (p in doc.pages) {
            val top = pageTop(p)
            if (top >= height) break
            if (top + p.height * scale > 0) w = max(w, p.width)
        }
        return if (w > 0f) w else doc.pages.getOrNull(doc.currentPage)?.width ?: doc.maxWidth
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0 || h == 0) return
        val fittedNow = fittedPage?.takeIf { it in doc.pages }
        if (!fitted) {
            fitted = true
            scale = fitScale
            goTo(doc.currentPage, animate = false)
        } else if (fittedNow != null && (w != oldw || h != oldh)) {
            animator?.cancel()
            val topDoc = -ty / scale
            scale = pageFitScale(fittedNow)
            tx = w / 2f - (fittedNow.left + fittedNow.width / 2) * scale
            ty = -topDoc * scale
        } else if (w != oldw && oldw > 0) {
            // Rotazione o pannello laterale: si conserva lo stesso zoom relativo e il punto in alto.
            val topDoc = -ty / scale
            val k = fitScale / fitScale(oldw)
            val offCenter = (tx - oldw / 2f) * k
            scale = (scale * k).coerceIn(minScale, maxScale)
            tx = w / 2f + offCenter
            ty = -topDoc * scale
        }
        moved()
        settle()
    }

    // ---- Movimento ----

    private fun moved(soft: Boolean = false) {
        clamp(soft)
        val mid = height * 0.4f
        val current = doc.pages.indexOfLast { pageTop(it) <= mid }.coerceAtLeast(0)
        if (current != doc.currentPage) doc.currentPage = current
        invalidate()
        requestTiles()
        onViewport()
    }

    fun panBy(dx: Float, dy: Float) {
        fittedPage = null
        tx += dx
        ty += dy
        moved(soft = true)
    }

    /** Sposta la vista a un offset verticale assoluto: usato da inerzia e animazioni. */
    fun setOffset(x: Float, y: Float, soft: Boolean = false): Boolean {
        tx = x
        ty = y
        moved(soft)
        return abs(ty - y) < 1f && (soft || abs(tx - x) < 1f)
    }

    fun zoomBy(factor: Float, fx: Float, fy: Float) {
        fittedPage = null
        zooming = true
        val next = (scale * factor).coerceIn(minScale, maxScale)
        val k = next / scale
        tx = fx + (tx - fx) * k
        ty = fy + (ty - fy) * k
        scale = next
        moved()
    }

    val isFit: Boolean get() = abs(scale / fitScale - 1f) < 0.02f
    val zoomPercent: Int get() = (scale / fitScale * 100).roundToInt()

    fun goTo(index: Int, animate: Boolean = true) {
        val p = doc.pages.getOrNull(index) ?: return
        fittedPage = null
        // Un foglio infinito si riapre dove lo si era lasciato, o al centro se è nuovo.
        val at = if (p.meta.endless) p.focus ?: PointF(p.width / 2, p.height / 2) else null
        val target = if (at == null) margin - p.top * scale else (height - bottomInset) / 2f - (p.top + at.y) * scale
        val toX = if (at != null) width / 2f - (p.left + at.x) * scale else if (p.width * scale <= width) width / 2f else tx
        if (!animate || width == 0) {
            tx = toX
            ty = target
            moved()
            settle()
            return
        }
        val from = ty
        // Salti lunghi: si parte già vicino alla meta per non attraversare tutto il documento.
        val start = if (abs(target - from) > 2.5f * height) target + (if (target < from) 1 else -1) * height else from
        val fromX = tx
        animateTo(220) { f -> setOffset(fromX + (toX - fromX) * f, start + (target - start) * f) }
    }

    /** Porta in vista il riquadro [r] della pagina [p], a circa un terzo dell'altezza libera. */
    fun reveal(p: PageState, r: RectF) {
        fittedPage = null
        val x0 = tx
        val y0 = ty
        val free = height - bottomInset
        val y1 = free * 0.35f - (p.top + r.centerY()) * scale
        val x1 = width / 2f - (p.left + r.centerX()) * scale
        animateTo(260) { f -> setOffset(x0 + (x1 - x0) * f, y0 + (y1 - y0) * f) }
    }

    /** Sposta la vista del minimo necessario perché [r] (in pixel) stia tra [top] e [bottom]. */
    fun keepVisible(r: RectF, top: Float, bottom: Float) {
        val dy = when {
            r.height() > bottom - top || r.top < top -> top - r.top + 24 * density
            r.bottom > bottom -> bottom - r.bottom - 24 * density
            else -> 0f
        }
        val dx = when {
            r.left < 0 -> -r.left + 16 * density
            r.right > width -> width - r.right - 16 * density
            else -> 0f
        }
        if (dx == 0f && dy == 0f) return
        panBy(dx, dy)
        settle()
    }

    /** Doppio tocco: la pagina toccata diventa larga quanto lo schermo; il punto toccato resta sotto il dito. */
    fun fitPage(x: Float, y: Float) {
        val p = pageAt(x, y) ?: doc.pages.getOrNull(doc.currentPage) ?: return
        val s0 = scale
        val x0 = tx
        val y0 = ty
        val s1 = pageFitScale(p)
        val x1 = if (p.meta.endless) x - (x - x0) / s0 * s1 else width / 2f - (p.left + p.width / 2) * s1
        val y1 = y - (y - y0) / s0 * s1
        zooming = true
        animateTo(240) { f ->
            scale = s0 + (s1 - s0) * f
            tx = x0 + (x1 - x0) * f
            ty = y0 + (y1 - y0) * f
            moved()
        }
        fittedPage = p.takeIf { !it.meta.endless }
    }

    private var animator: android.animation.ValueAnimator? = null

    private fun animateTo(ms: Long, step: (Float) -> Unit) {
        animator?.cancel()
        animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = android.view.animation.DecelerateInterpolator(1.6f)
            addUpdateListener { step(it.animatedFraction) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) = settle()
            })
            start()
        }
    }

    /** La vista si sta muovendo da sola o la si sta ingrandendo. */
    val moving: Boolean get() = zooming || animator?.isRunning == true

    fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    /** Fine di un gesto: ci si allinea ai pixel e si passa ai tasselli alla nuova risoluzione. */
    fun settle() {
        // A fine gesto la vista finisce di rientrare nei limiti laterali, con un breve scivolamento.
        val wanted = horizontalTarget()
        if (abs(wanted - tx) > 1f) {
            val from = tx
            animateTo(180) { f ->
                tx = from + (wanted - from) * f
                moved(soft = true)
            }
            return // alla fine dell'animazione si torna qui
        }
        zooming = false
        tx = tx.roundToInt().toFloat()
        ty = ty.roundToInt().toFloat()
        doc.pages.getOrNull(doc.currentPage)?.takeIf { it.meta.endless }?.let {
            it.focus = PointF((width / 2f - pageLeft(it)) / scale, ((height - bottomInset) / 2f - pageTop(it)) / scale)
        }
        if (abs(layer.scale / scale - 1f) > 1e-4f) {
            previous?.let(::dispose)
            previous = layer
            layer = Layer(scale)
        }
        requestTiles()
        invalidate()
        onViewport()
    }

    // ---- Disegno ----

    override fun onDraw(canvas: Canvas) {
        frame++
        canvas.drawColor(deskColor)
        val range = visibleRange()
        if (range.isEmpty()) return
        val r = scale / layer.scale
        for (i in range) {
            val p = doc.pages[i]
            val aligned = abs(r - 1f) < 1e-4f
            val tileX = pageLeft(p) + p.tileX * scale
            val tileY = pageTop(p) + p.tileY * scale
            val ox = if (aligned) tileX.roundToInt().toFloat() else tileX
            val oy = if (aligned) tileY.roundToInt().toFloat() else tileY
            val l = ox - p.tileX * scale
            val t = oy - p.tileY * scale
            val w = p.width * scale
            val h = p.height * scale
            shadowPaint.color = p.meta.tone.paper
            canvas.drawRect(l, t, l + w, t + h, shadowPaint)

            canvas.save()
            canvas.clipRect(l, t, l + w, t + h)
            val complete = eachSlot(p, layer.scale, 0f) { col, row -> layer.get(p, col, row)?.bitmap != null }
            if (!complete) drawFallback(canvas, p, l, t)
            eachSlot(p, layer.scale, 0f) { col, row ->
                layer.get(p, col, row)?.let { t ->
                    t.used = frame
                    t.bitmap?.let { drawTile(canvas, it, ox, oy, col, row, r) }
                }
                true
            }
            canvas.restore()
        }
        drawAddZone(canvas)
    }

    /** Anteprima a bassa risoluzione, tasselli dello zoom precedente e ultimi tratti in vettoriale. */
    private fun drawFallback(canvas: Canvas, p: PageState, ox: Float, oy: Float) {
        p.preview?.let {
            rectF.set(ox, oy, ox + p.width * scale, oy + p.height * scale)
            canvas.drawBitmap(it, null, rectF, filterPaint)
        }
        if (p.hidden.isEmpty()) {
            canvas.save()
            canvas.translate(ox, oy)
            canvas.scale(scale, scale)
            p.sincePreview.forEach { uiRenderer.drawItem(canvas, it, p.meta.tone.dark, p.tapes) }
            canvas.restore()
        }
        val old = previous ?: return
        eachSlot(p, old.scale, 0f) { col, row ->
            old.get(p, col, row)?.bitmap?.let { drawTile(canvas, it, ox + p.tileX * scale, oy + p.tileY * scale, col, row, scale / old.scale) }
            true
        }
    }

    private fun drawTile(canvas: Canvas, bmp: Bitmap, ox: Float, oy: Float, col: Int, row: Int, r: Float) {
        if (abs(r - 1f) < 1e-4f) {
            canvas.drawBitmap(bmp, ox + col * TILE, oy + row * TILE, null)
        } else {
            rect.set(
                (ox + col * TILE * r).roundToInt(), (oy + row * TILE * r).roundToInt(),
                (ox + (col + 1) * TILE * r).roundToInt(), (oy + (row + 1) * TILE * r).roundToInt(),
            )
            canvas.drawBitmap(bmp, null, rect, filterPaint)
        }
    }

    fun addZone(out: RectF): Boolean {
        val last = doc.pages.lastOrNull() ?: return false
        val l = pageLeft(last)
        val t = pageTop(last) + last.height * scale + 14f * density
        out.set(l, t, l + last.width * scale, t + 60f * density)
        return true
    }

    private fun drawAddZone(canvas: Canvas) {
        if (!addZone(rectF) || rectF.top > height) return
        dashPaint.color = hintColor and 0x00FFFFFF or 0x80000000.toInt()
        hintPaint.color = hintColor
        canvas.drawRoundRect(rectF, 10f * density, 10f * density, dashPaint)
        val baseline = rectF.centerY() - (hintPaint.ascent() + hintPaint.descent()) / 2
        canvas.drawText(str(R.string.add_page_zone), rectF.centerX(), baseline, hintPaint)
    }

    // ---- Tasselli ----

    /** Visita le caselle visibili (più [extra] pixel); si ferma e restituisce false al primo false. */
    private inline fun eachSlot(p: PageState, s: Float, extra: Float, visit: (Int, Int) -> Boolean): Boolean {
        val k = s / scale
        val left = max(0f, (-extra - pageLeft(p)) * k)
        val top = max(0f, (-extra - pageTop(p)) * k)
        val right = min(p.width * s, (width + extra - pageLeft(p)) * k)
        val bottom = min(p.height * s, (height + extra - pageTop(p)) * k)
        if (right <= left || bottom <= top) return true
        val x0 = p.tileX * s
        val y0 = p.tileY * s
        val c0 = floor((left - x0) / TILE).toInt()
        val c1 = ceil((right - x0) / TILE).toInt() - 1
        val r0 = floor((top - y0) / TILE).toInt()
        val r1 = ceil((bottom - y0) / TILE).toInt() - 1
        for (row in r0..r1) for (col in c0..c1) if (!visit(col, row)) return false
        return true
    }

    private fun requestTiles() {
        if (width == 0 || zooming || workers.isShutdown) return
        val range = visibleRange()
        if (range.isEmpty()) return
        val around = (range.first - 1).coerceAtLeast(0)..(range.last + 1).coerceAtMost(doc.pages.size - 1)
        for (i in around) {
            doc.load(doc.pages[i])
            doc.ensurePreview(doc.pages[i])
        }
        doc.trim(range)
        if (abs(layer.scale / scale - 1f) > 1e-4f) return

        val wanted = ArrayList<Pair<Float, Tile>>()
        val ahead = height * 0.6f
        for (i in around) {
            val p = doc.pages[i]
            if (!p.loaded) continue
            eachSlot(p, layer.scale, ahead) { col, row ->
                val t = layer.obtain(p, col, row)
                t.used = frame
                if (!t.running && t.dirty) {
                    val cx = pageLeft(p) + p.tileX * scale + (col + 0.5f) * TILE - width / 2f
                    val cy = pageTop(p) + p.tileY * scale + (row + 0.5f) * TILE - height / 2f
                    val outside = abs(cx) > width / 2f + TILE / 2 || abs(cy) > height / 2f + TILE / 2
                    val cost = hypot(cx, cy) + (if (outside) 100_000f else 0f) + (if (t.bitmap != null) 20_000f else 0f)
                    wanted += cost to t
                }
                true
            }
        }
        wanted.sortBy { it.first }
        for ((_, t) in wanted) {
            if (running >= WORKERS * 2) break
            start(t)
        }
        evict()
        if (running == 0) settled()
    }

    private fun start(t: Tile) {
        val owner = layer
        val page = t.page
        val items = page.items
        val hidden = page.hidden
        val tapes = page.tapes
        val meta = page.meta
        val s = owner.scale
        val x0 = page.tileX
        val y0 = page.tileY
        val bmp = pool.removeLastOrNull() ?: Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888)
        t.running = true
        t.dirty = false
        t.pending.clear()
        running++
        val job = Runnable {
            val renderer = workerRenderer.get()!!
            val region = RectF(x0 + t.col * TILE / s, y0 + t.row * TILE / s, x0 + (t.col + 1) * TILE / s, y0 + (t.row + 1) * TILE / s)
            val c = Canvas(bmp)
            runCatching {
                if (meta.pdfAsset != null) {
                    // Il PDF è la parte lenta: si conserva a parte per non ridisegnarlo a ogni cancellazione.
                    val paper = t.paper ?: Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(meta.tone.paper)
                        val m = Matrix().apply {
                            setScale(s, s)
                            postTranslate(-t.col * TILE.toFloat(), -t.row * TILE.toFloat())
                        }
                        doc.assets.drawPdf(meta, it, m)
                        t.paper = it
                    }
                    c.drawBitmap(paper, 0f, 0f, null)
                } else {
                    c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                }
                c.translate(-t.col * TILE.toFloat(), -t.row * TILE.toFloat())
                c.scale(s, s)
                c.translate(-x0, -y0)
                if (meta.pdfAsset == null) renderer.drawPaper(c, meta, region)
                renderer.drawItems(c, meta, items, region, hidden, tapes)
            }.onFailure { android.util.Log.e("Stilo", "Tassello non disegnato", it) }
            main.post { finish(owner, t, bmp) }
        }
        try {
            workers.execute(job)
        } catch (_: RejectedExecutionException) {
            running--
        }
    }

    private fun finish(owner: Layer, t: Tile, bmp: Bitmap) {
        running--
        t.running = false
        if (workers.isShutdown) return
        if ((owner !== layer && owner !== previous) || owner.get(t.page, t.col, t.row) !== t) {
            recycle(bmp)
            requestTiles()
            return
        }
        // Tratti conclusi mentre il tassello era in lavorazione.
        if (t.pending.isNotEmpty()) {
            t.pending.forEach { if (it.id !in t.page.hidden) stamp(bmp, owner.scale, t, it) }
            t.pending.clear()
        }
        t.bitmap?.let(::recycle)
        t.bitmap = bmp
        invalidate()
        requestTiles()
    }

    private fun settled() {
        previous?.let {
            dispose(it)
            previous = null
        }
        onTilesSettled()
    }

    private fun stamp(bmp: Bitmap, s: Float, t: Tile, item: PageItem) {
        val c = Canvas(bmp)
        c.translate(-t.col * TILE.toFloat(), -t.row * TILE.toFloat())
        c.scale(s, s)
        c.translate(-t.page.tileX, -t.page.tileY)
        uiRenderer.drawItem(c, item, t.page.meta.tone.dark, t.page.tapes)
    }

    private fun tilesIn(l: Layer, p: PageState, region: RectF) = l.tiles[p]?.values?.filter {
        RectF.intersects(region, area(l, it))
    }.orEmpty()

    /** La parte di pagina coperta dal tassello. */
    private fun area(l: Layer, t: Tile): RectF {
        val k = TILE / l.scale
        val x = t.page.tileX + t.col * k
        val y = t.page.tileY + t.row * k
        return RectF(x, y, x + k, y + k)
    }

    /** Il riuso attende qualche fotogramma: il thread grafico potrebbe ancora leggere la bitmap. */
    private fun recycle(b: Bitmap) {
        main.postDelayed({ if (pool.size < 24 && !workers.isShutdown) pool.addLast(b) }, 80)
    }

    private fun dispose(l: Layer) {
        l.all().forEach { t ->
            if (!t.running) t.bitmap?.let(::recycle)
            t.bitmap = null
        }
        l.tiles.clear()
    }

    private fun evict() {
        val perScreen = (width / TILE + 2) * (height / TILE + 2)
        val budget = perScreen * 3
        val all = layer.all().filter { it.bitmap != null && !it.running }.toList()
        if (all.size <= budget) return
        all.filter { it.used < frame }.sortedBy { it.used }.take(all.size - budget).forEach { t ->
            t.bitmap?.let(::recycle)
            t.bitmap = null
            layer.remove(t)
        }
    }

    /** Ridisegna una zona della pagina. Il vecchio contenuto resta visibile finché il nuovo è pronto. */
    fun invalidateRegion(page: PageState, region: RectF) {
        tilesIn(layer, page, region).forEach { it.dirty = true }
        requestTiles()
        invalidate()
    }

    override fun onPageChanged(page: PageState, appended: List<PageItem>?, region: RectF) {
        onContent(page)
        // L'interno colorato di una forma sta sotto la scrittura: non si può aggiungere sopra al tassello.
        if (appended == null || appended.any { it is InkStroke && it.fill != 0 }) {
            invalidateRegion(page, region)
            return
        }
        for (item in appended) {
            if (item.id in page.hidden) continue
            for (l in listOfNotNull(layer, previous)) for (t in tilesIn(l, page, item.bounds)) {
                t.bitmap?.let { stamp(it, l.scale, t, item) }
                if (t.running) t.pending += item
            }
        }
        invalidate()
    }

    override fun onPageLoaded(page: PageState) {
        onContent(page)
        requestTiles()
        invalidate()
    }

    /** Il contenuto resta fermo sullo schermo; si rifanno solo i tasselli che toccavano il vecchio bordo. */
    override fun onPageGrown(page: PageState, dx: Float, dy: Float, was: SizeF) {
        val oldLeft = tx - was.width / 2 * scale
        tx = oldLeft - dx * scale - page.left * scale
        ty -= dy * scale
        val old = RectF(dx, dy, dx + was.width, dy + was.height)
        for (l in listOfNotNull(layer, previous)) l.tiles[page]?.values?.forEach { t ->
            if (t.running || !old.contains(area(l, t))) {
                t.dirty = true
                t.pending.clear()
            }
        }
        onContent(page)
        moved()
    }

    override fun onStructureChanged() {
        val alive = doc.pages.toHashSet()
        layer.tiles.keys.retainAll(alive)
        previous?.tiles?.keys?.retainAll(alive)
        moved()
    }

    fun release() {
        animator?.cancel()
        workers.shutdownNow()
        pool.clear()
        layer.tiles.clear()
        previous = null
    }

    companion object {
        const val TILE = 512
        private const val WORKERS = 3
        private const val ADD_ZONE = 88f
        private const val SIDE = 16f
        private const val SNAP_STEP = 28f
    }
}
