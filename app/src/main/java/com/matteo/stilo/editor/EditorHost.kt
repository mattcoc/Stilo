package com.matteo.stilo.editor

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.OverScroller
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor
import com.matteo.stilo.data.EraserMode
import com.matteo.stilo.data.ImageItem
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.LineStyle
import com.matteo.stilo.data.MM
import com.matteo.stilo.data.PageMeta
import com.matteo.stilo.data.PageItem
import com.matteo.stilo.data.PenButtonAction
import com.matteo.stilo.data.PaperTone
import com.matteo.stilo.data.PenKind
import com.matteo.stilo.data.ShapeFill
import com.matteo.stilo.data.ShapeKind
import com.matteo.stilo.data.SettingsStore
import com.matteo.stilo.data.TapeColors
import com.matteo.stilo.data.TapeSizes
import com.matteo.stilo.data.TextItem
import com.matteo.stilo.data.Tool
import com.matteo.stilo.data.newItemId
import com.matteo.stilo.ink.HandSynth
import com.matteo.stilo.ink.InkEngine
import com.matteo.stilo.ink.InkText
import com.matteo.stilo.ink.PageRenderer
import com.matteo.stilo.ink.ShapeOutline
import com.matteo.stilo.ink.Shapes
import com.matteo.stilo.ink.Tapes
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import com.matteo.stilo.R
import com.matteo.stilo.str

/** Appunti interni all'app: gli elementi copiati e la cartella da cui provengono le immagini. */
object InkClipboard {
    var items by mutableStateOf<List<PageItem>>(emptyList())
    var source: File? = null
    /** Quando si è copiato: se poi si copia un testo in un'altra app, vince il testo. */
    var time = 0L
}

/** Un testo già scritto a mano, pronto da inserire: una lista di tratti per pagina. [layout] è quello della prima non vuota. */
class HandText(val page: PageState, val layout: HandSynth.Layout, val pages: List<List<InkStroke>>, val missing: Set<Char>) {
    val isEmpty: Boolean get() = pages.all { it.isEmpty() }
}

/** Il generatore riusa i pezzi già ritagliati e non è condivisibile tra thread: scrive uno alla volta. */
private val handThread = Dispatchers.Default.limitedParallelism(1)

/**
 * Contenitore dell'editor: riceve tutti gli eventi e li smista. La penna usa lo strumento attivo, le
 * dita spostano e ingrandiscono. Il tratto in corso è disegnato da [InProgressStrokesView] in
 * front-buffer, quello concluso passa a [DocumentView].
 */
@SuppressLint("ViewConstructor")
class EditorHost(context: Context, val doc: NoteDocument, private val store: SettingsStore) : FrameLayout(context) {
    val view = DocumentView(context, doc)
    private val overlay = OverlayView(context, view, PageRenderer(doc.assets))
    private val mag = MagnifierView(context, doc, overlay)
    private val wet = InProgressStrokesView(context).apply { textureBitmapStore = InkEngine.textures }
    private val predictor = MotionEventPredictor.newInstance(this)
    private val density = resources.displayMetrics.density

    /** Riquadro della selezione in pixel; null se non c'è o mentre la si trascina. */
    var selectionRect by mutableStateOf<RectF?>(null)
        private set
    var selectedItems by mutableStateOf<List<PageItem>>(emptyList())
        private set
    var editingText by mutableStateOf(false)
        private set
    var zoomPercent by mutableStateOf(100)
        private set

    /** Chiamato quando si tocca il foglio: l'interfaccia chiude i riquadri aperti. */
    var onCanvasTouched: () -> Unit = {}

    /** Lente aperta e, in pixel, dove inizia la sua barra dei comandi. */
    var magnifierOn by mutableStateOf(false)
        private set
    var magnifierTop by mutableStateOf(0)
        private set
    private var magWidth: Float? = null

    /**
     * Come si passa dai pixel alla pagina: per il foglio normale o per la lente. [clip] è la parte
     * dello schermo in cui l'inchiostro in corso resta visibile.
     */
    private class Frame(val ox: Float, val oy: Float, val k: Float, val clip: RectF, val inPanel: Boolean) {
        fun px(x: Float) = (x - ox) / k
        fun py(y: Float) = (y - oy) / k
        fun toPage() = Matrix().apply {
            setTranslate(-ox, -oy)
            postScale(1 / k, 1 / k)
        }
    }

    private fun mainFrame(page: PageState): Frame {
        val l = view.pageLeft(page)
        val t = view.pageTop(page)
        val bottom = t + page.height * view.scale
        // Con la lente aperta l'inchiostro del foglio non deve finire sopra la lente.
        val clip = RectF(l, t, l + page.width * view.scale, if (magnifierOn) min(bottom, mag.panelTop) else bottom)
        return Frame(l, t, view.scale, clip, false)
    }

    private fun magFrame(page: PageState): Frame {
        val k = mag.k
        val ox = -mag.boxX * k
        val oy = mag.areaTop - mag.boxY * k
        val clip = RectF(ox, oy, ox + page.width * k, oy + page.height * k)
        if (!clip.intersect(0f, mag.areaTop, width.toFloat(), height.toFloat())) clip.setEmpty()
        return Frame(ox, oy, k, clip, true)
    }

    private class InkTarget(
        val page: PageState, val kind: PenKind, val color: Int, val size: Float, val sensitivity: Int, val smoothing: Int,
    )

    private val targets = HashMap<InProgressStrokeId, InkTarget>()

    init {
        val fill = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        addView(view, fill)
        addView(overlay, LayoutParams(fill))
        addView(wet, LayoutParams(fill))
        isFocusableInTouchMode = true
        wet.addFinishedStrokesListener(object : InProgressStrokesFinishedListener {
            override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) = inkFinished(strokes)
        })
        view.onViewport = {
            overlay.invalidate()
            zoomPercent = view.zoomPercent
            if (dragging == null) refreshSelectionRect()
            positionEditor()
            if (magnifierOn && pen !is MoveBox) followView()
        }
        view.onContent = {
            if (magnifierOn && it === mag.page) mag.invalidate()
            if (it.meta.endless) askRoom(it)
        }
        overlay.onDraftChanged = { if (magnifierOn) mag.invalidate() }
        mag.onBoxChanged = { reveal ->
            mag.page?.let { overlay.magBox = it to mag.box() }
            if (reveal) revealBox()
        }
        view.onTilesSettled = { if (overlay.ghosts != null) overlay.ghosts = null }
        wet.eagerInit()
    }

    fun setColors(desk: Int, hint: Int, accent: Int, surface: Int) {
        view.hintColor = hint
        view.deskColor = desk
        overlay.accent = accent
        overlay.surface = surface
        mag.deskColor = desk
        mag.accent = accent
        mag.stripColor = surface
    }

    fun release() {
        finishText()
        clearSelection()
        removeCallbacks(spread)
        wet.cancelUnfinishedStrokes()
        view.release()
        mag.release()
    }

    // ---- Foglio infinito ----

    private var crowded: PageState? = null

    /** Allargarsi a sinistra o in alto sposta le coordinate di tutto: si aspetta che nessuno stia facendo niente. */
    private val spread = object : Runnable {
        override fun run() {
            val page = crowded?.takeIf { it.loaded && it in doc.pages } ?: return
            val busy = pen != null || targets.isNotEmpty() || fingers.isNotEmpty() || overlay.selection != null || editingText ||
                overlay.ghosts != null || view.moving || !scroller.isFinished
            if (busy) {
                postDelayed(this, 300)
                return
            }
            crowded = null
            val before = PointF(page.tileX, page.tileY)
            doc.makeRoom(page, RectF().also { r -> page.items.forEach { r.union(it.bounds) } }, shift = true)
            val dx = page.tileX - before.x
            val dy = page.tileY - before.y
            if (dx == 0f && dy == 0f) return
            overlay.hits.filter { it.page === page }.forEach { hit -> (hit.rects + hit.box).forEach { it.offset(dx, dy) } }
            if (magnifierOn && mag.page === page) mag.shift(dx, dy)
            overlay.invalidate()
        }
    }

    private fun askRoom(page: PageState) {
        crowded = page
        removeCallbacks(spread)
        postDelayed(spread, 300)
    }

    /** Parte di pagina inquadrata, senza uscire dal foglio. */
    private fun shown(page: PageState) = RectF(
        max(0f, px(page, 0f)), max(0f, py(page, 0f)), min(page.width, px(page, width.toFloat())), min(page.height, py(page, height.toFloat())),
    )

    // ---- Lente ----

    fun toggleMagnifier() {
        if (magnifierOn) closeMagnifier() else openMagnifier()
    }

    private fun openMagnifier() {
        if (width == 0 || height == 0) return
        val page = doc.pages.getOrNull(doc.currentPage) ?: return
        finishText()
        clearSelection()
        addView(mag, indexOfChild(wet), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        mag.layout(0, 0, width, height)
        magnifierOn = true
        magnifierTop = mag.panelTop.toInt()
        view.bottomInset = height - mag.panelTop
        mag.setWidthQuietly(magWidth ?: page.meta.span * 0.4f)
        val x = (if (page.meta.endless) shown(page).left else 0f) + page.meta.span * 0.07f
        mag.lineStart = x
        mag.place(page, x, py(page, mag.panelTop * 0.3f))
    }

    fun closeMagnifier() {
        if (!magnifierOn) return
        if (pen is MoveBox) abandon()
        magnifierOn = false
        overlay.magBox = null
        mag.hideCursor()
        removeView(mag)
        view.bottomInset = 0f
    }

    fun magForward() = mag.advance()
    fun magBack() = mag.back()
    fun magNewLine() = mag.newLine()

    /** [closer] avvicina (ingrandisce di più), altrimenti allarga il riquadro. */
    fun magZoom(closer: Boolean) {
        mag.setWidth(mag.boxW * if (closer) 1 / 1.25f else 1.25f)
        magWidth = mag.boxW
    }

    private fun boxOnScreen(): RectF? {
        val page = mag.page ?: return null
        val b = mag.box()
        val l = view.pageLeft(page)
        val t = view.pageTop(page)
        return RectF(l + b.left * view.scale, t + b.top * view.scale, l + b.right * view.scale, t + b.bottom * view.scale)
    }

    /** Il riquadro della lente deve restare visibile sopra la lente stessa. */
    private fun revealBox() {
        val r = boxOnScreen() ?: return
        view.keepVisible(r, 0f, mag.panelTop)
    }

    /** Se si scorre altrove, il riquadro segue: si mette all'inizio della parte visibile della pagina. */
    private fun followView() {
        val r = boxOnScreen() ?: return
        if (r.bottom > 0 && r.top < mag.panelTop) return
        val page = doc.pages.getOrNull(doc.currentPage) ?: return
        mag.place(page, mag.lineStart, py(page, mag.panelTop * 0.25f), reveal = false)
    }

    private fun magBoxHit(x: Float, y: Float): Boolean {
        if (!magnifierOn || y >= mag.panelTop) return false
        val r = boxOnScreen() ?: return false
        r.inset(-8 * density, -8 * density)
        return r.contains(x, y)
    }

    /** Trascinando il riquadro con la penna o con il dito lo si sposta, anche su un'altra pagina. */
    private inner class MoveBox(private var lx: Float, private var ly: Float) : PenAction {
        override fun move(ev: MotionEvent, index: Int) {
            val x = ev.getX(index)
            val y = ev.getY(index)
            val over = view.pageAt(x, y)
            val current = mag.page
            if (over != null && current != null && over !== current) {
                mag.place(over, px(over, x) - mag.boxW / 2, py(over, y) - mag.boxH / 2, reveal = false)
            } else {
                mag.moveBy((x - lx) / view.scale, (y - ly) / view.scale)
            }
            lx = x
            ly = y
        }

        override fun up(ev: MotionEvent, index: Int) {
            mag.lineStart = mag.boxX
            revealBox()
        }

        override fun cancel() = Unit
    }

    /** Penna appoggiata su una parte che non fa nulla (la barra della lente). */
    private object Idle : PenAction {
        override fun move(ev: MotionEvent, index: Int) = Unit
        override fun up(ev: MotionEvent, index: Int) = Unit
        override fun cancel() = Unit
    }

    // ---- Ricerca ----

    fun showHits(hits: List<SearchHit>, current: Int, reveal: Boolean = true) {
        overlay.hits = hits
        val hit = hits.getOrNull(current)
        overlay.currentHit = hit
        if (hit != null && reveal) view.reveal(hit.page, hit.box)
    }

    // ---- Testo dei PDF ----

    /**
     * Evidenziatore passato sopra righe stampate di un PDF: diventa una fascia precisa per ogni riga.
     * Restituisce null se sotto non c'è testo o se il tratto non segue le righe.
     */
    private fun snapToText(page: PageState, s: InkStroke): List<InkStroke>? {
        if (s.kind != PenKind.HIGHLIGHTER || page.meta.pdfAsset == null || !store.value.snapHighlighter) return null
        if (s.count < 2 || (s.shape && s.count > 2)) return null
        val b = s.bounds
        val last = s.count - 1
        var x0 = s.x(0)
        var y0 = s.y(0)
        var x1 = s.x(last)
        var y1 = s.y(last)
        if (b.width() > b.height() * 2f) {
            // Tratto orizzontale: si usa l'altezza media, che cade sulla riga anche se si è partiti storti.
            val cy = (0..last).sumOf { s.y(it).toDouble() }.toFloat() / s.count
            val forward = x1 >= x0
            x0 = if (forward) b.left else b.right
            x1 = if (forward) b.right else b.left
            y0 = cy
            y1 = cy
        }
        var lines = doc.pdfText.select(page.meta, x0, y0, x1, y1)
        if (lines.isEmpty()) {
            val dx = (x1 - x0) * 0.1f
            lines = doc.pdfText.select(page.meta, x0 + dx, y0, x1 - dx, y1)
        }
        if (lines.isEmpty()) return null
        val u = RectF().also { r -> lines.forEach(r::union) }
        if (!RectF.intersects(u, b) || b.height() > u.height() * 1.8f + 8f) return null
        // Il tratto deve stare sopra il testo, non accanto (per esempio una riga nel margine).
        val overlap = min(b.right, u.right) - max(b.left, u.left)
        if (overlap < 0.5f * min(b.width(), u.width())) return null
        return lines.map { r ->
            val h = r.height()
            val cy = r.centerY()
            val a = r.left + h / 2
            val z = max(a, r.right - h / 2)
            InkStroke(
                newItemId(), PenKind.HIGHLIGHTER, s.color, h, s.sensitivity, s.smoothing, 0f,
                floatArrayOf(a, cy, 0f, -1f, z, cy, 0f, -1f), shape = true,
            )
        }
    }

    private var pendingLink: Runnable? = null

    /** Tocco su un link di un PDF: si segue dopo un attimo, per non confonderlo con il doppio tocco. */
    private fun linkAt(x: Float, y: Float): Boolean {
        val page = view.pageAt(x, y) ?: return false
        val links = page.links ?: return false
        val qx = px(page, x)
        val qy = py(page, y)
        val link = links.firstOrNull { it.contains(qx, qy, 4 * density / view.scale) } ?: return false
        val go = Runnable {
            pendingLink = null
            follow(page, link)
        }
        pendingLink = go
        postDelayed(go, 280)
        return true
    }

    private fun follow(from: PageState, link: PdfLink) {
        val uri = link.uri
        if (uri != null) {
            if (uri.scheme?.lowercase() !in setOf("http", "https", "mailto")) return
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            return
        }
        val i = doc.pages.indexOfFirst { it.meta.pdfAsset == from.meta.pdfAsset && it.meta.pdfIndex == link.target }
        if (i >= 0) {
            tick()
            view.goTo(i)
        }
    }

    // ---- Penna ----

    private interface PenAction {
        fun move(ev: MotionEvent, index: Int)
        fun up(ev: MotionEvent, index: Int)
        fun cancel()
    }

    private var pen: PenAction? = null
    private var penPointer = -1
    private var penIsFinger = false
    private var lastPenTime = 0L
    private var heldTool: Tool? = null

    /** La penna ha mandato almeno una pressione intermedia: il sensore c'è davvero. */
    private var analogPressure = false

    private fun isPen(type: Int) =
        type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER || type == MotionEvent.TOOL_TYPE_MOUSE

    private fun toolFor(ev: MotionEvent, i: Int): Tool {
        if (ev.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER) return Tool.ERASER
        heldTool?.let { return it }
        val s = store.value
        val action = when {
            ev.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0 -> s.primaryButton
            ev.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY != 0 -> s.secondaryButton
            else -> PenButtonAction.NONE
        }
        return when (action) {
            PenButtonAction.ERASE -> Tool.ERASER
            PenButtonAction.LASSO -> Tool.LASSO
            else -> s.tool
        }
    }

    private fun startPen(ev: MotionEvent, i: Int) {
        val x = ev.getX(i)
        val y = ev.getY(i)
        penPointer = ev.getPointerId(i)
        penIsFinger = !isPen(ev.getToolType(i))
        onCanvasTouched()
        hideCursors()
        stopFling()
        view.stopAnimation()
        if (view.scale != 0f) view.settle()

        val grip = overlay.hit(x, y)
        if (grip != null) {
            pen = DragSelection(grip.first, grip.second, x, y)
            return
        }
        if (magnifierOn && y >= mag.panelTop) {
            val page = mag.page
            val tool = toolFor(ev, i)
            finishText()
            clearSelection()
            if (y < mag.areaTop || page == null || !page.loaded) {
                pen = Idle
                return
            }
            requestUnbufferedDispatch(ev)
            pen = when (tool) {
                Tool.PEN -> Writing(ev, i, page, magFrame(page))
                Tool.ERASER -> Erasing(ev, i, page, magFrame(page))
                else -> Idle
            }
            return
        }
        if (magBoxHit(x, y)) {
            pen = MoveBox(x, y)
            return
        }
        val tool = toolFor(ev, i)
        val wasEditing = editingText
        finishText()
        clearSelection()
        val page = view.pageAt(x, y)
        if (page == null || !page.loaded || tool == Tool.HAND) {
            pen = PanWithPen(x, y)
            return
        }
        requestUnbufferedDispatch(ev)
        val ruler = overlay.ruler
        if (ruler != null && (tool == Tool.PEN || (tool == Tool.SHAPE && store.value.shape == ShapeKind.LINE))) {
            ruler.edge(x, y, RULER_REACH * density)?.let {
                pen = RulerLine(page, ruler, it, x, y, tool)
                return
            }
        }
        if (ruler?.contains(x, y) == true) {
            pen = MoveRuler(ruler, x, y)
            return
        }
        pen = when (tool) {
            Tool.PEN -> Writing(ev, i, page)
            Tool.ERASER -> Erasing(ev, i, page)
            Tool.LASSO -> Lasso(page, x, y)
            Tool.SHAPE -> DrawingShape(page, x, y)
            Tool.TEXT -> PlacingText(page, x, y, wasEditing)
            Tool.LASER -> Laser(x, y)
            Tool.TAPE -> DrawingTape(page, x, y)
            Tool.HAND -> null
        }
    }

    private fun endPen() {
        pen = null
        penPointer = -1
        lastPenTime = SystemClock.uptimeMillis()
    }

    private inline fun samples(ev: MotionEvent, i: Int, use: (x: Float, y: Float, t: Long, p: Float) -> Unit) {
        for (h in 0 until ev.historySize) {
            use(ev.getHistoricalX(i, h), ev.getHistoricalY(i, h), ev.getHistoricalEventTime(h), ev.getHistoricalPressure(i, h))
        }
        use(ev.getX(i), ev.getY(i), ev.eventTime, ev.getPressure(i))
    }

    private fun px(page: PageState, x: Float) = (x - view.pageLeft(page)) / view.scale
    private fun py(page: PageState, y: Float) = (y - view.pageTop(page)) / view.scale

    private fun effectiveColor(kind: PenKind, color: Int) =
        if (kind == PenKind.HIGHLIGHTER) color and 0x00FFFFFF or (InkEngine.HIGHLIGHT_ALPHA shl 24) else color

    private fun shapeStroke(
        o: ShapeOutline, t: InkTarget, style: LineStyle = LineStyle.SOLID, fill: Int = 0, tape: Boolean = false,
    ): InkStroke {
        val n = o.xy.size / 2
        val pts = FloatArray(n * InkStroke.STRIDE)
        for (i in 0 until n) {
            pts[i * 4] = o.xy[i * 2]
            pts[i * 4 + 1] = o.xy[i * 2 + 1]
            pts[i * 4 + 3] = -1f
        }
        return InkStroke(
            newItemId(), t.kind, t.color, t.size, t.sensitivity, t.smoothing, 0f, pts, shape = true, closed = o.closed,
            style = style, fill = if (o.closed) fill else 0, tape = tape,
        )
    }

    private fun currentTarget(page: PageState): InkTarget {
        val s = store.value
        val p = s.preset(s.pen)
        return InkTarget(page, s.pen, effectiveColor(s.pen, p.color), p.width, p.sensitivity, p.smoothing)
    }

    private fun tick() = performHapticFeedback(
        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS,
    )

    /** Scrittura libera; fermandosi a fine tratto la figura viene raddrizzata. */
    private inner class Writing(
        ev: MotionEvent, i: Int, private val page: PageState, private val f: Frame = mainFrame(page),
    ) : PenAction {
        private val target = currentTarget(page)
        private val straight = target.kind == PenKind.HIGHLIGHTER && store.value.straightHighlighter
        private var id: InProgressStrokeId? = null
        private var xy = FloatArray(512)
        private var count = 0
        private var snapped: ShapeOutline? = null
        private var pivotX = 0f
        private var pivotY = 0f
        private var pivotDist = 1f
        private var anchorX = ev.getX(i)
        private var anchorY = ev.getY(i)
        private val hold = Runnable(::snap)

        /** Premendo forte la punta il tratto diventa gomma fino a quando la si alza. */
        private val hardPress = store.value.takeIf { it.pressureErase && ev.getToolType(i) == MotionEvent.TOOL_TYPE_STYLUS }
            ?.let { HardPress(it.pressureEraseLevel / 100f) }

        init {
            add(f.px(anchorX), f.py(anchorY))
            if (straight) {
                setLine(anchorX, anchorY)
            } else {
                mask(f.clip)
                val brush = InkEngine.brush(target.kind, target.color, target.size, target.sensitivity, target.smoothing)
                id = wet.startStroke(ev, ev.getPointerId(i), brush, f.toPage()).also { targets[it] = target }
                armHold()
            }
        }

        private fun add(x: Float, y: Float) {
            if (count + 2 > xy.size) xy = xy.copyOf(xy.size * 2)
            xy[count++] = x
            xy[count++] = y
        }

        private fun armHold() {
            removeCallbacks(hold)
            if (store.value.holdToShape) postDelayed(hold, HOLD_MS)
        }

        private fun setLine(x: Float, y: Float) {
            val (ex, ey) = Shapes.snapAngle(xy[0], xy[1], f.px(x), f.py(y))
            snapped = ShapeOutline(floatArrayOf(xy[0], xy[1], ex, ey), closed = false, isLine = true)
            show()
        }

        private fun show() {
            snapped?.let { overlay.draft = page to shapeStroke(it, target) }
        }

        private fun snap() {
            val strokeId = id ?: return
            val drawn = xy.copyOf(count)
            if (store.value.scribbleErase && Scribble.isScribble(drawn)) return
            val shape = Shapes.recognize(drawn) ?: return
            targets.remove(strokeId)
            wet.cancelStroke(strokeId)
            id = null
            snapped = shape
            tick()
            val n = shape.xy.size / 2
            pivotX = (0 until n).sumOf { shape.xy[it * 2].toDouble() }.toFloat() / n
            pivotY = (0 until n).sumOf { shape.xy[it * 2 + 1].toDouble() }.toFloat() / n
            pivotDist = hypot(xy[count - 2] - pivotX, xy[count - 1] - pivotY).coerceAtLeast(2f)
            show()
        }

        override fun move(ev: MotionEvent, index: Int) {
            if (hardPress != null && snapped == null && pressedHard(ev, index)) {
                becomeEraser(ev, index)
                return
            }
            val shape = snapped
            if (shape != null) {
                val x = f.px(ev.getX(index))
                val y = f.py(ev.getY(index))
                if (shape.isLine) {
                    setLine(ev.getX(index), ev.getY(index))
                } else {
                    val k = hypot(x - pivotX, y - pivotY) / pivotDist
                    val scaled = FloatArray(shape.xy.size) {
                        val c = if (it % 2 == 0) pivotX else pivotY
                        c + (shape.xy[it] - c) * k
                    }
                    overlay.draft = page to shapeStroke(ShapeOutline(scaled, shape.closed), target)
                }
                return
            }
            val strokeId = id ?: return
            predictor.record(ev)
            val predicted = predictor.predict()
            wet.addToStroke(ev, penPointer, strokeId, predicted)
            predicted?.recycle()
            samples(ev, index) { x, y, _, _ -> add(f.px(x), f.py(y)) }
            if (hypot(ev.getX(index) - anchorX, ev.getY(index) - anchorY) > 4 * density) {
                anchorX = ev.getX(index)
                anchorY = ev.getY(index)
                armHold()
            }
        }

        override fun up(ev: MotionEvent, index: Int) {
            removeCallbacks(hold)
            id?.let { wet.finishStroke(ev, penPointer, it) }
            overlay.draft?.let { (p, s) ->
                if (s.bounds.width() + s.bounds.height() > s.size * 2 + 4f) doc.append(p, snapToText(p, s) ?: listOf(s))
                overlay.draft = null
            }
            if (f.inPanel && count >= 2) {
                var right = xy[0]
                for (j in 0 until count step 2) right = max(right, xy[j])
                // Finire un tratto nella zona di destra fa avanzare la lente.
                if (right - mag.boxX > mag.boxW * OverlayView.MAG_ADVANCE) post { mag.advance() }
            }
        }

        override fun cancel() {
            removeCallbacks(hold)
            id?.let { targets.remove(it); wet.cancelStroke(it) }
            overlay.draft = null
        }

        private fun pressedHard(ev: MotionEvent, index: Int): Boolean {
            val trigger = hardPress ?: return false
            var hard = false
            samples(ev, index) { _, _, _, p ->
                if (HardPress.isAnalog(p)) analogPressure = true
                // Penne senza sensore riportano sempre 1: senza un valore intermedio non si decide niente.
                if (analogPressure && trigger.feed(p)) hard = true
            }
            return hard
        }

        /** Il poco inchiostro lasciato mentre si premeva sparisce e da qui in poi si cancella. */
        private fun becomeEraser(ev: MotionEvent, index: Int) {
            cancel()
            tick()
            pen = Erasing(ev, index, page, f)
        }
    }

    /** Il tratto in front-buffer sta sopra a tutto: la maschera lo tiene dentro [clip] (il foglio o la lente). */
    private fun mask(clip: RectF) {
        val l = clip.left
        val t = clip.top
        val r = clip.right
        val b = clip.bottom
        wet.maskPath = if (l <= 0 && t <= 0 && r >= width && b >= height) {
            null
        } else {
            Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(-50f, -50f, width + 50f, height + 50f, Path.Direction.CW)
                addRect(max(l, -40f), max(t, -40f), min(r, width + 40f), min(b, height + 40f), Path.Direction.CW)
            }
        }
    }

    private fun inkFinished(strokes: Map<InProgressStrokeId, Stroke>) {
        for ((id, stroke) in strokes) {
            val t = targets.remove(id) ?: continue
            val unit = if (stroke.inputs.hasStrokeUnitLength()) stroke.inputs.getStrokeUnitLengthCm() else 0f
            val ink = InkStroke(
                newItemId(), t.kind, t.color, t.size, t.sensitivity, t.smoothing, unit,
                InkEngine.points(stroke), prebuilt = InkEngine.outline(stroke),
            )
            if (ink.count == 0 || ink.path.isEmpty) continue
            val struck = scribbled(t.page, ink)
            if (struck.isEmpty()) {
                doc.append(t.page, snapToText(t.page, ink) ?: listOf(ink))
            } else {
                tick()
                doc.replace(t.page, struck.associate { it.id to emptyList() })
            }
        }
        wet.removeFinishedStrokes(strokes.keys)
    }

    /** I tratti che [ink] cancella scarabocchiandoci sopra. */
    private fun scribbled(page: PageState, ink: InkStroke): List<InkStroke> {
        if (!store.value.scribbleErase || ink.kind == PenKind.HIGHLIGHTER) return emptyList()
        val under = page.items.filterIsInstance<InkStroke>().filter { !it.tape && RectF.intersects(it.bounds, ink.bounds) }
        if (under.isEmpty()) return emptyList()
        return Scribble.targets(Geometry.outline(ink), under.map { Scribble.Mark(Geometry.outline(it), it.closed) }).map { under[it] }
    }

    private inner class Erasing(
        ev: MotionEvent, i: Int, private val page: PageState, private val f: Frame = mainFrame(page),
    ) : PenAction {
        private val before = page.items
        private val settings = store.value
        private val radiusPx = settings.eraserRadius * density
        private var lx = f.px(ev.getX(i))
        private var ly = f.py(ev.getY(i))
        private val tapes = page.items.filterIsInstance<InkStroke>().filter { it.tape }

        /** Partendo da un nastro si tolgono solo nastri, interi: quello che c'è sotto non si vede e non si tocca. */
        private val onTape = tapes.any { Geometry.covers(it, lx, ly) }

        init {
            erase(lx, ly)
            cursor(f.inPanel, ev.getX(i), ev.getY(i), radiusPx)
        }

        private fun erase(x: Float, y: Float) {
            if (!onTape && tapes.any { !page.tapes.isOpen(it.id) && Geometry.covers(it, x, y) }) {
                lx = x
                ly = y
                return
            }
            val r = radiusPx / f.k
            val area = RectF(min(lx, x) - r, min(ly, y) - r, max(lx, x) + r, max(ly, y) + r)
            var touched: RectF? = null
            val next = ArrayList<PageItem>(page.items.size)
            for (item in page.items) {
                val candidate = item is InkStroke && item.tape == onTape && RectF.intersects(area, item.bounds) &&
                    (onTape || !settings.eraserHighlighterOnly || item.kind == PenKind.HIGHLIGHTER)
                if (!candidate) {
                    next += item
                    continue
                }
                item as InkStroke
                val pieces: List<InkStroke>? = when {
                    onTape -> if (Geometry.covers(item, x, y)) emptyList() else null
                    settings.eraserMode == EraserMode.PRECISE -> Geometry.split(item, lx, ly, x, y, r)
                    else -> if (Geometry.touches(item, lx, ly, x, y, r)) emptyList() else null
                }
                if (pieces == null) next += item else {
                    next += pieces
                    touched = (touched ?: RectF()).apply { union(item.bounds) }
                }
            }
            lx = x
            ly = y
            touched?.let { doc.live(page, next, it) }
        }

        override fun move(ev: MotionEvent, index: Int) {
            samples(ev, index) { x, y, _, _ -> erase(f.px(x), f.py(y)) }
            cursor(f.inPanel, ev.getX(index), ev.getY(index), radiusPx)
        }

        override fun up(ev: MotionEvent, index: Int) {
            hideCursors()
            val changed = page.items !== before
            doc.record(page, before)
            if (changed && settings.eraserReturns && settings.tool == Tool.ERASER) store.update { it.copy(tool = Tool.PEN) }
        }

        override fun cancel() {
            hideCursors()
            doc.record(page, before)
        }
    }

    private inner class Lasso(private val page: PageState, private val x0: Float, private val y0: Float) : PenAction {
        private val poly = ArrayList<Float>().apply { add(px(page, x0)); add(py(page, y0)) }
        private var moved = false

        init {
            overlay.lassoStart(x0, y0)
        }

        override fun move(ev: MotionEvent, index: Int) {
            samples(ev, index) { x, y, _, _ ->
                if (hypot(x - x0, y - y0) > 8 * density) moved = true
                poly += px(page, x)
                poly += py(page, y)
                overlay.lassoTo(x, y)
            }
        }

        override fun up(ev: MotionEvent, index: Int) {
            overlay.lassoEnd()
            if (!moved) {
                itemAt(page, poly[0], poly[1])?.let { select(page, listOf(it)) }
                return
            }
            val area = poly.toFloatArray()
            val box = RectF(area[0], area[1], area[0], area[1])
            for (k in area.indices step 2) box.union(area[k], area[k + 1])
            val found = page.items.filter { item ->
                RectF.intersects(box, item.bounds) && when (item) {
                    is InkStroke -> Geometry.insideFraction(item, area) >= 0.6f
                    else -> Geometry.contains(area, item.bounds.centerX(), item.bounds.centerY())
                }
            }
            if (found.isNotEmpty()) select(page, found)
        }

        override fun cancel() = overlay.lassoEnd()
    }

    private fun itemAt(page: PageState, x: Float, y: Float): PageItem? {
        val r = 8 * density / view.scale
        return page.items.lastOrNull { it is InkStroke && it.tape && Geometry.covers(it, x, y) }
            ?: page.items.lastOrNull { it is InkStroke && it.bounds.contains(x, y) && Geometry.touches(it, x, y, x, y, r) }
            ?: page.items.lastOrNull { it !is InkStroke && it.bounds.contains(x, y) }
            // Una forma chiusa (rettangolo, cerchio…) si prende anche toccandola dentro, non solo sul bordo.
            ?: page.items.lastOrNull {
                it is InkStroke && it.shape && it.closed && it.bounds.contains(x, y) && Geometry.contains(Geometry.outline(it), x, y)
            }
    }

    private var dragging: DragSelection? = null

    private inner class DragSelection(
        private val grip: OverlayView.Grip, corner: Int, x: Float, y: Float,
    ) : PenAction {
        private val sel = overlay.selection!!
        private val sx = px(sel.page, x)
        private val sy = py(sel.page, y)
        private val corners = sel.corners()
        private val cx = (corners[0] + corners[4]) / 2
        private val cy = (corners[1] + corners[5]) / 2
        private val ox = corners[(corner + 2) % 4 * 2]
        private val oy = corners[(corner + 2) % 4 * 2 + 1]
        private val startAngle = atan2(sy - cy, sx - cx)
        private val startDist = hypot(sx - ox, sy - oy).coerceAtLeast(1f)

        init {
            dragging = this
            selectionRect = null
        }

        override fun move(ev: MotionEvent, index: Int) {
            val x = px(sel.page, ev.getX(index))
            val y = py(sel.page, ev.getY(index))
            sel.matrix.reset()
            when (grip) {
                OverlayView.Grip.MOVE -> sel.matrix.setTranslate(x - sx, y - sy)
                OverlayView.Grip.SCALE -> {
                    sel.scale = (hypot(x - ox, y - oy) / startDist).coerceIn(0.08f, 20f)
                    sel.matrix.setScale(sel.scale, sel.scale, ox, oy)
                }
                OverlayView.Grip.ROTATE -> {
                    var deg = Math.toDegrees((atan2(y - cy, x - cx) - startAngle).toDouble()).toFloat()
                    val near = Math.round(deg / 45f) * 45f
                    if (abs(deg - near) < 3f) deg = near
                    sel.degrees = deg
                    sel.matrix.setRotate(deg, cx, cy)
                }
            }
            overlay.invalidate()
        }

        override fun up(ev: MotionEvent, index: Int) {
            dragging = null
            if (sel.matrix.isIdentity) {
                refreshSelectionRect()
                return
            }
            val fresh = sel.items.associate { it.id to it.transformed(sel.matrix, sel.scale, sel.degrees) }
            doc.replace(sel.page, fresh.mapValues { listOf(it.value) })
            show(Selection(sel.page, fresh.values.toList()))
        }

        override fun cancel() {
            dragging = null
            sel.matrix.reset()
            sel.scale = 1f
            sel.degrees = 0f
            overlay.invalidate()
            refreshSelectionRect()
        }
    }

    private inner class DrawingShape(private val page: PageState, x: Float, y: Float) : PenAction {
        private val target = currentTarget(page)
        private val x0 = px(page, x)
        private val y0 = py(page, y)
        private val settings = store.value

        override fun move(ev: MotionEvent, index: Int) {
            val o = Shapes.drag(settings.shape, x0, y0, px(page, ev.getX(index)), py(page, ev.getY(index)), target.size)
            overlay.draft = page to shapeStroke(o, target, settings.shapeStyle, settings.shapeFill.of(target.color))
        }

        override fun up(ev: MotionEvent, index: Int) {
            val s = overlay.draft?.second
            overlay.draft = null
            if (s != null && s.bounds.width() + s.bounds.height() > 6f + s.size * 2) doc.append(page, listOf(s))
        }

        override fun cancel() {
            overlay.draft = null
        }
    }

    /** Un tratto dritto lungo il bordo del righello, con la lunghezza scritta accanto alla penna. */
    private inner class RulerLine(
        private val page: PageState, private val ruler: Ruler, private val edge: Float, x: Float, y: Float, tool: Tool,
    ) : PenAction {
        private val target = currentTarget(page)
        private val style = if (tool == Tool.SHAPE) store.value.shapeStyle else LineStyle.SOLID
        private val across = edge + (if (edge < 0) -1 else 1) * target.size * view.scale / 2
        private val from = ruler.point(ruler.along(x, y), across)

        override fun move(ev: MotionEvent, index: Int) {
            val to = ruler.point(ruler.along(ev.getX(index), ev.getY(index)), across)
            val o = ShapeOutline(floatArrayOf(px(page, from[0]), py(page, from[1]), px(page, to[0]), py(page, to[1])), closed = false, isLine = true)
            overlay.draft = page to shapeStroke(o, target, style)
            val cm = hypot(o.xy[2] - o.xy[0], o.xy[3] - o.xy[1]) / OverlayView.CM
            overlay.measure = OverlayView.Measure(to[0], to[1], str(R.string.length_cm, "%.1f".format(cm)))
        }

        override fun up(ev: MotionEvent, index: Int) {
            val s = overlay.draft?.second
            cancel()
            if (s != null && s.bounds.width() + s.bounds.height() > 3f + s.size * 2) doc.append(page, listOf(s))
        }

        override fun cancel() {
            overlay.draft = null
            overlay.measure = null
        }
    }

    private inner class MoveRuler(private val ruler: Ruler, private val x0: Float, private val y0: Float) : PenAction {
        private var x = x0
        private var y = y0
        private var moved = false

        override fun move(ev: MotionEvent, index: Int) {
            if (!moved && hypot(ev.getX(index) - x0, ev.getY(index) - y0) < 6 * density) return
            moved = true
            moveRuler(ruler, ev.getX(index) - x, ev.getY(index) - y)
            x = ev.getX(index)
            y = ev.getY(index)
        }

        override fun up(ev: MotionEvent, index: Int) {
            if (!moved) rulerTap(ruler, x0, y0)
        }

        override fun cancel() = Unit
    }

    /** Una striscia o un riquadro di nastro; un tocco su un nastro lo scopre o lo ricopre. */
    private inner class DrawingTape(private val page: PageState, private val vx: Float, private val vy: Float) : PenAction {
        private val settings = store.value
        private val target = InkTarget(
            page, PenKind.BALL, TapeColors[settings.tapeColor.mod(TapeColors.size)],
            if (settings.tapeBox) 1f else TapeSizes[settings.tapeSize.mod(TapeSizes.size)], 0, 0,
        )
        private val x0 = px(page, vx)
        private val y0 = py(page, vy)
        private var moved = false

        override fun move(ev: MotionEvent, index: Int) {
            val x = ev.getX(index)
            val y = ev.getY(index)
            if (hypot(x - vx, y - vy) > 6 * density) moved = true
            if (!moved) return
            val kind = if (settings.tapeBox) ShapeKind.RECT else ShapeKind.LINE
            overlay.draft = page to shapeStroke(Shapes.drag(kind, x0, y0, px(page, x), py(page, y), 0f), target, tape = true)
        }

        override fun up(ev: MotionEvent, index: Int) {
            val s = overlay.draft?.second
            overlay.draft = null
            if (s != null) doc.append(page, listOf(s)) else if (!moved) flipTape(page, vx, vy)
        }

        override fun cancel() {
            overlay.draft = null
        }
    }

    private inner class PlacingText(
        private val page: PageState, private val x: Float, private val y: Float, private val onlyClose: Boolean,
    ) : PenAction {
        override fun move(ev: MotionEvent, index: Int) = Unit
        override fun up(ev: MotionEvent, index: Int) = textTap(page, x, y, onlyClose)
        override fun cancel() = Unit
    }

    private inner class Laser(x: Float, y: Float) : PenAction {
        init {
            overlay.laserTo(x, y, true)
        }

        override fun move(ev: MotionEvent, index: Int) = samples(ev, index) { x, y, _, _ -> overlay.laserTo(x, y, false) }
        override fun up(ev: MotionEvent, index: Int) = Unit
        override fun cancel() = Unit
    }

    /** Penna fuori dal foglio o strumento mano: trascina la vista; un tocco aggiunge la pagina. */
    private inner class PanWithPen(private val x0: Float, private val y0: Float) : PenAction {
        private var x = x0
        private var y = y0
        private var moved = false

        override fun move(ev: MotionEvent, index: Int) {
            val nx = ev.getX(index)
            val ny = ev.getY(index)
            if (!moved && hypot(nx - x0, ny - y0) < 8 * density) return
            if (moved) view.panBy(nx - x, ny - y)
            moved = true
            x = nx
            y = ny
        }

        override fun up(ev: MotionEvent, index: Int) {
            if (!moved && !tapAddZone(x0, y0)) view.pageAt(x0, y0)?.let { flipTape(it, x0, y0) }
            view.settle()
        }

        override fun cancel() = view.settle()
    }

    // ---- Nastri ----

    /** Tutti i nastri del quaderno sono scoperti (salvo quelli toccati dopo). */
    var tapesOpen by mutableStateOf(false)
        private set

    private fun flipTape(page: PageState, x: Float, y: Float): Boolean {
        val qx = px(page, x)
        val qy = py(page, y)
        val tape = page.items.lastOrNull { it is InkStroke && it.tape && Geometry.covers(it, qx, qy) } ?: return false
        page.tapes = page.tapes.flip(tape.id)
        view.invalidateRegion(page, tape.bounds)
        mag.invalidate()
        return true
    }

    fun openTapes(open: Boolean) {
        tapesOpen = open
        clearSelection()
        for (p in doc.pages) {
            p.tapes = Tapes(open)
            if (p.loaded && p.items.any { it is InkStroke && it.tape }) view.invalidateRegion(p, RectF(0f, 0f, p.width, p.height))
        }
        mag.invalidate()
    }

    // ---- Righello ----

    var rulerOn by mutableStateOf(false)
        private set

    fun toggleRuler() {
        rulerOn = !rulerOn
        overlay.ruler = if (!rulerOn) null else {
            val visible = if (magnifierOn) mag.panelTop else height.toFloat()
            Ruler(width / 2f, visible / 2f, RULER_HALF * density)
        }
    }

    private fun moveRuler(r: Ruler, dx: Float, dy: Float) {
        r.x = (r.x + dx).coerceIn(0f, width.toFloat())
        r.y = (r.y + dy).coerceIn(0f, height.toFloat())
        overlay.invalidate()
    }

    /** Un tocco sul quadrante azzera l'angolo, un doppio tocco altrove mette il righello dritto. */
    private fun rulerTap(r: Ruler, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val again = now - lastTap < 300 && hypot(x - lastTapPoint.x, y - lastTapPoint.y) < 40 * density
        lastTap = if (again) 0 else now
        lastTapPoint.set(x, y)
        when {
            r.onDial(x, y) -> r.resetZero()
            again -> r.turnTo(if (r.degrees % 180f == 0f) 90f else 0f)
            else -> return
        }
        tick()
        overlay.invalidate()
    }

    private fun tapAddZone(x: Float, y: Float): Boolean {
        val zone = RectF()
        if (!view.addZone(zone) || !zone.contains(x, y)) return false
        val i = doc.addPage(doc.pages.size - 1)
        view.goTo(i)
        return true
    }

    // ---- Dita ----

    private val fingers = LinkedHashMap<Int, PointF>()
    private var gestureTime = 0L
    private var gestureMoved = false
    private var gestureMax = 0
    /** Nel gesto c'è un palmo: non sposta la pagina e non conta come tocco (né per annullare). */
    private var gesturePalm = false
    /** Il secondo dito è arrivato tardi: non è un tocco a due dita voluto, è una mano che si appoggia. */
    private var gestureStaggered = false
    /** Il gesto è partito sul righello: un dito lo sposta, due lo ruotano. */
    private var gestureRuler: Ruler? = null
    private var rulerTurn = 0f
    private var zoomUnlocked = false
    private var spanStart = 0f
    private val downPoint = PointF()
    private var velocity: VelocityTracker? = null
    private val scroller = OverScroller(context)
    private var lastTap = 0L
    private val lastTapPoint = PointF()

    private fun fingerDown(ev: MotionEvent, i: Int) {
        val now = SystemClock.uptimeMillis()
        val writing = pen != null && !penIsFinger
        if (writing || (store.value.palmGuard && now - lastPenTime < PALM_MS)) return
        val id = ev.getPointerId(i)
        val p = PointF(ev.getX(i), ev.getY(i))
        if (magnifierOn && p.y >= mag.panelTop) {
            // Nella lente le dita non spostano niente; scrivono solo se lo si è scelto.
            if (fingers.isEmpty() && pen == null && store.value.fingerDraws) startPen(ev, i)
            return
        }

        if (pen != null && penIsFinger) {
            // Il secondo dito trasforma la scrittura col dito in uno spostamento.
            val first = ev.findPointerIndex(penPointer)
            val held = pen
            val firstId = penPointer
            pen = null
            penPointer = -1
            held?.cancel()
            if (first >= 0) beginFinger(firstId, PointF(ev.getX(first), ev.getY(first)), now)
            beginFinger(id, p, now)
            return
        }
        val ruler = overlay.ruler?.takeIf { fingers.isEmpty() && overlay.hit(p.x, p.y) == null && it.contains(p.x, p.y) }
        if (ruler != null) {
            beginFinger(id, p, now)
            gestureRuler = ruler
            rulerTurn = ruler.degrees
            return
        }
        if (fingers.isEmpty() && (overlay.hit(p.x, p.y) != null || magBoxHit(p.x, p.y) ||
                (store.value.fingerDraws && store.value.tool != Tool.HAND))
        ) {
            startPen(ev, i)
            return
        }
        beginFinger(id, p, now)
        if (palmLike(ev, i)) gesturePalm = true
    }

    /** Un appoggio troppo grande per un polpastrello, o che Android segnala già come palmo. */
    private fun palmLike(ev: MotionEvent, i: Int) = store.value.palmGuard &&
        (ev.getToolType(i) == TOOL_TYPE_PALM || ev.getSize(i) >= PALM_SIZE)

    private fun beginFinger(id: Int, p: PointF, now: Long) {
        if (fingers.isEmpty()) {
            stopFling()
            view.stopAnimation()
            gestureTime = now
            gestureMoved = false
            gestureMax = 0
            gesturePalm = false
            gestureStaggered = false
            gestureRuler = null
            zoomUnlocked = false
            downPoint.set(p)
            velocity = VelocityTracker.obtain()
        }
        fingers[id] = p
        if (fingers.size == 2 && now - gestureTime > STAGGER_MS) gestureStaggered = true
        gestureMax = max(gestureMax, fingers.size)
        spanStart = span()
    }

    private fun span(): Float {
        if (fingers.size < 2) return 0f
        val (a, b) = fingers.values.take(2)
        return hypot(a.x - b.x, a.y - b.y)
    }

    /** Direzione della retta tra le prime due dita, in gradi. */
    private fun direction(): Float {
        if (fingers.size < 2) return 0f
        val (a, b) = fingers.values.take(2)
        return Math.toDegrees(atan2(b.y - a.y, b.x - a.x).toDouble()).toFloat()
    }

    private fun centroid() = PointF(
        fingers.values.map { it.x }.average().toFloat(),
        fingers.values.map { it.y }.average().toFloat(),
    )

    private fun fingersMove(ev: MotionEvent) {
        if (fingers.isEmpty()) return
        if (!gesturePalm) for (id in fingers.keys) {
            val i = ev.findPointerIndex(id)
            if (i >= 0 && palmLike(ev, i)) {
                gesturePalm = true
                view.settle()
                break
            }
        }
        // Il palmo che si appoggia non deve far scorrere la pagina.
        if (gesturePalm) return
        velocity?.addMovement(ev)
        val c0 = centroid()
        val s0 = span()
        val a0 = direction()
        for ((id, p) in fingers) {
            val i = ev.findPointerIndex(id)
            if (i >= 0) p.set(ev.getX(i), ev.getY(i))
        }
        val c1 = centroid()
        val s1 = span()
        if (!gestureMoved) {
            val far = hypot(c1.x - downPoint.x, c1.y - downPoint.y) > 8 * density
            val pinched = fingers.size > 1 && abs(s1 - spanStart) > 10 * density
            if (fingers.size == 1 && !far) return
            if (fingers.size > 1 && !pinched && hypot(c1.x - c0.x, c1.y - c0.y) < 1.5f * density) return
            gestureMoved = true
            onCanvasTouched()
        }
        gestureRuler?.let { r ->
            if (fingers.size > 1) {
                var turn = direction() - a0
                if (turn > 180f) turn -= 360f else if (turn < -180f) turn += 360f
                rulerTurn += turn
                if (r.turnTo(rulerTurn)) tick()
            }
            moveRuler(r, c1.x - c0.x, c1.y - c0.y)
            return
        }
        view.panBy(c1.x - c0.x, c1.y - c0.y)
        if (fingers.size > 1 && s0 > 0 && s1 > 0) {
            if (!zoomUnlocked && abs(s1 / spanStart - 1f) > 0.05f) zoomUnlocked = true
            if (zoomUnlocked) view.zoomBy(s1 / s0, c1.x, c1.y)
        }
    }

    private fun fingerUp(ev: MotionEvent, i: Int, canceled: Boolean) {
        val id = ev.getPointerId(i)
        if (fingers.remove(id) == null) return
        if (canceled) gesturePalm = true
        spanStart = span()
        if (fingers.isNotEmpty()) return
        val quick = SystemClock.uptimeMillis() - gestureTime < 300
        val v = velocity
        velocity = null
        if (gesturePalm) {
            v?.recycle()
            view.settle()
            return
        }
        gestureRuler?.let { r ->
            v?.recycle()
            if (!gestureMoved && !canceled && quick && gestureMax == 1) rulerTap(r, ev.getX(i), ev.getY(i))
            return
        }
        if (!gestureMoved) {
            v?.recycle()
            // Annulla e ripeti con più dita solo se le dita arrivano insieme e la penna è ferma da un po'.
            val fingersTap = store.value.fingerTapUndo && !gestureStaggered &&
                SystemClock.uptimeMillis() - lastPenTime > PEN_IDLE_MS
            if (!canceled && quick) when (gestureMax) {
                1 -> tap(ev.getX(i), ev.getY(i))
                2 -> if (fingersTap) undo()
                3 -> if (fingersTap) redo()
            }
            view.settle()
            return
        }
        v?.computeCurrentVelocity(1000, 12_000f)
        val vy = v?.getYVelocity(id) ?: 0f
        val vx = v?.getXVelocity(id) ?: 0f
        v?.recycle()
        if (gestureMax == 1 && hypot(vx, vy) > 250 * density) fling(vx, vy) else view.settle()
        val s = store.value
        if (gestureMax == 1 && s.tool == Tool.PEN && !s.fingerDraws && !s.fingerOffered) onFingerStroke()
    }

    private fun tap(x: Float, y: Float) {
        onCanvasTouched()
        val now = SystemClock.uptimeMillis()
        if (overlay.selection == null && editor == null && view.pageAt(x, y)?.let { flipTape(it, x, y) } == true) {
            lastTap = 0
            return
        }
        if (now - lastTap < 300 && hypot(x - lastTapPoint.x, y - lastTapPoint.y) < 40 * density) {
            lastTap = 0
            pendingLink?.let(::removeCallbacks)
            pendingLink = null
            view.fitPage(x, y)
            return
        }
        lastTap = now
        lastTapPoint.set(x, y)
        if (tapAddZone(x, y)) return
        if (store.value.tool != Tool.TEXT && linkAt(x, y)) return
        val wasEditing = editingText
        finishText()
        clearSelection()
        val page = view.pageAt(x, y) ?: return
        if (store.value.tool == Tool.TEXT && page.loaded) textTap(page, x, y, wasEditing)
    }

    private val flingStep = object : Runnable {
        override fun run() {
            if (!scroller.computeScrollOffset()) {
                view.settle()
                return
            }
            val dx = scroller.currX - flingX
            flingX = scroller.currX
            val free = view.setOffset(view.tx + dx, scroller.currY.toFloat(), soft = true)
            if (free) postOnAnimation(this) else {
                scroller.forceFinished(true)
                view.settle()
            }
        }
    }

    private fun fling(vx: Float, vy: Float) {
        // Scorrimento quasi verticale: si evita la deriva laterale.
        val h = if (abs(vx) < abs(vy) * 0.5f) 0 else vx.toInt()
        flingX = view.tx.toInt()
        scroller.fling(view.tx.toInt(), view.ty.toInt(), h, vy.toInt(), -BIG, BIG, -BIG, BIG)
        postOnAnimation(flingStep)
    }

    private var flingX = 0

    private fun stopFling() {
        if (!scroller.isFinished) scroller.forceFinished(true)
        removeCallbacks(flingStep)
    }

    // ---- Smistamento eventi ----

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val e = editor ?: return true
        if (ev.actionMasked != MotionEvent.ACTION_DOWN) return false
        val inside = ev.x >= e.x - 8 && ev.x <= e.x + e.width + 8 && ev.y >= e.y - 8 && ev.y <= e.y + e.height + 8
        return !inside
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val i = ev.actionIndex
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (editor == null && !isFocused) requestFocus()
                if (ev.actionMasked == MotionEvent.ACTION_DOWN && pen != null) abandon()
                if (isPen(ev.getToolType(i))) {
                    if (pen != null) return true
                    if (!store.value.fingerOffered) store.update { it.copy(fingerOffered = true) }
                    dropFingers()
                    predictor.record(ev)
                    startPen(ev, i)
                } else {
                    fingerDown(ev, i)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val p = ev.findPointerIndex(penPointer)
                if (pen != null && p >= 0) pen?.move(ev, p)
                if (pen == null || penIsFinger) fingersMove(ev)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val canceled = ev.flags and MotionEvent.FLAG_CANCELED != 0
                if (pen != null && ev.getPointerId(i) == penPointer) {
                    val action = pen
                    if (canceled) action?.cancel() else action?.up(ev, i)
                    endPen()
                } else {
                    fingerUp(ev, i, canceled)
                }
                if (ev.actionMasked == MotionEvent.ACTION_UP) fingers.clear()
            }
            MotionEvent.ACTION_CANCEL -> {
                abandon()
                dropFingers()
            }
        }
        return true
    }

    private fun abandon() {
        val action = pen ?: return
        endPen()
        action.cancel()
    }

    private fun dropFingers() {
        if (fingers.isEmpty()) return
        fingers.clear()
        velocity?.recycle()
        velocity = null
        view.settle()
    }

    override fun dispatchHoverEvent(ev: MotionEvent): Boolean {
        if (!isPen(ev.getToolType(0)) || ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) return super.dispatchHoverEvent(ev)
        lastPenTime = SystemClock.uptimeMillis()
        // La penna si avvicina mentre qualcosa tocca lo schermo: è la mano che scrive, non un gesto.
        if (store.value.palmGuard && fingers.isNotEmpty()) {
            gesturePalm = true
            dropFingers()
        }
        if (ev.actionMasked == MotionEvent.ACTION_HOVER_EXIT) {
            hideCursors()
            return true
        }
        val s = store.value
        val inPanel = magnifierOn && ev.y >= mag.areaTop
        if (magnifierOn && !inPanel && ev.y >= mag.panelTop) {
            hideCursors()
            return true
        }
        val k = if (inPanel) mag.k else view.scale
        when (toolFor(ev, 0)) {
            Tool.ERASER -> cursor(inPanel, ev.x, ev.y, s.eraserRadius * density)
            Tool.PEN, Tool.SHAPE -> {
                val p = s.preset(s.pen)
                cursor(inPanel, ev.x, ev.y, (p.width * k / 2).coerceAtLeast(1.5f * density), effectiveColor(s.pen, p.color))
            }
            else -> hideCursors()
        }
        return true
    }

    private fun cursor(inPanel: Boolean, x: Float, y: Float, radius: Float, color: Int = 0) {
        if (inPanel) {
            overlay.hideCursor()
            mag.showCursor(x, y, radius, color)
        } else {
            mag.hideCursor()
            overlay.showCursor(x, y, radius, color)
        }
    }

    private fun hideCursors() {
        overlay.hideCursor()
        mag.hideCursor()
    }

    // ---- Tasti della penna e scorciatoie ----

    private val lastPress = LongArray(2)

    override fun onGenericMotionEvent(ev: MotionEvent): Boolean {
        val button = when (ev.actionButton) {
            MotionEvent.BUTTON_STYLUS_PRIMARY -> 0
            MotionEvent.BUTTON_STYLUS_SECONDARY -> 1
            else -> return super.onGenericMotionEvent(ev)
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_BUTTON_PRESS -> penButton(button, true)
            MotionEvent.ACTION_BUTTON_RELEASE -> penButton(button, false)
        }
        return true
    }

    /** I tasti possono arrivare sia come movimento sia come tasto: si scarta il doppione. */
    private fun penButton(button: Int, down: Boolean) {
        val s = store.value
        val action = if (button == 0) s.primaryButton else s.secondaryButton
        if (!down) {
            heldTool = null
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastPress[button] < 120) return
        lastPress[button] = now
        when (action) {
            PenButtonAction.ERASE -> heldTool = Tool.ERASER
            PenButtonAction.LASSO -> heldTool = Tool.LASSO
            PenButtonAction.TOGGLE -> store.update { it.copy(tool = if (it.tool == Tool.ERASER) Tool.PEN else Tool.ERASER) }
            PenButtonAction.UNDO -> undo()
            PenButtonAction.NONE -> Unit
        }
    }

    /**
     * I tasti della penna vanno presi qui, prima di tutti: Pag↑/Pag↓ altrimenti vengono consumati da
     * Android per uscire dalla modalità tocco. Questa via passa solo dalla vista con il focus.
     */
    override fun dispatchKeyEventPreIme(ev: KeyEvent): Boolean =
        if (penButtonOf(ev) != null) handleKey(ev) else super.dispatchKeyEventPreIme(ev)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { if (editor == null) requestFocus() }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) heldTool = null
        else if (editor == null && !otherViewFocused()) requestFocus()
    }

    /** Un'altra vista "foglia" ha il focus, per esempio la prova della penna: non va scavalcata. */
    private fun otherViewFocused(): Boolean {
        val f = rootView.findFocus() ?: return false
        return f !== this && f !is ViewGroup
    }

    /** Riprende i tasti della penna dopo che un'altra schermata li aveva presi. */
    fun reclaimFocus() {
        if (editor == null && isAttachedToWindow) post { if (editor == null) requestFocus() }
    }

    fun handleKey(ev: KeyEvent): Boolean {
        penButtonOf(ev)?.let { b ->
            if (ev.repeatCount == 0) penButton(b, ev.action == KeyEvent.ACTION_DOWN)
            return true
        }
        if (editingText || ev.action != KeyEvent.ACTION_DOWN) return false
        if (ev.isCtrlPressed) when (ev.keyCode) {
            KeyEvent.KEYCODE_Z -> if (ev.isShiftPressed) redo() else undo()
            KeyEvent.KEYCODE_Y -> redo()
            KeyEvent.KEYCODE_C -> copySelection()
            KeyEvent.KEYCODE_V -> paste()
            KeyEvent.KEYCODE_X -> {
                copySelection()
                deleteSelection()
            }
            KeyEvent.KEYCODE_F -> onSearchKey()
            KeyEvent.KEYCODE_D -> duplicateSelection()
            else -> return false
        } else when (ev.keyCode) {
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> if (overlay.selection != null) deleteSelection() else return false
            KeyEvent.KEYCODE_PAGE_DOWN -> view.goTo(min(doc.currentPage + 1, doc.pages.size - 1))
            KeyEvent.KEYCODE_PAGE_UP -> view.goTo(max(doc.currentPage - 1, 0))
            else -> return false
        }
        return true
    }

    fun undo() {
        finishText()
        clearSelection()
        doc.undo()?.let(::reveal)
    }

    fun redo() {
        finishText()
        clearSelection()
        doc.redo()?.let(::reveal)
    }

    /** Se la modifica è avvenuta in una pagina fuori vista, la si porta in primo piano. */
    private fun reveal(page: PageState) {
        val top = view.pageTop(page)
        if (top > height || top + page.height * view.scale < 0) view.goTo(doc.pages.indexOf(page))
    }

    // ---- Selezione ----

    private fun show(s: Selection) {
        s.page.hidden = s.items.mapTo(HashSet()) { it.id }
        overlay.selection = s
        selectedItems = s.items
        view.invalidateRegion(s.page, s.box)
        refreshSelectionRect()
    }

    private fun select(page: PageState, items: List<PageItem>) {
        clearSelection()
        tick()
        show(Selection(page, items))
    }

    fun clearSelection() {
        val s = overlay.selection ?: return
        overlay.selection = null
        selectedItems = emptyList()
        selectionRect = null
        s.page.hidden = emptySet()
        val alive = s.page.items.mapTo(HashSet()) { it.id }
        overlay.ghosts = s.page to s.items.filter { it.id in alive }
        view.invalidateRegion(s.page, s.box)
    }

    private fun refreshSelectionRect() {
        selectionRect = overlay.selectionBounds()
    }

    fun deleteSelection() {
        val s = overlay.selection ?: return
        doc.replace(s.page, s.items.associate { it.id to emptyList() })
        clearSelection()
    }

    fun copySelection() {
        val s = overlay.selection ?: return
        InkClipboard.items = s.items
        InkClipboard.source = doc.assets.dir
        InkClipboard.time = System.currentTimeMillis()
    }

    fun duplicateSelection() {
        val s = overlay.selection ?: return
        insertCopies(s.page, s.items, 14f, 14f)
    }

    fun recolorSelection(color: Int) {
        val s = overlay.selection ?: return
        val fresh = s.items.associate { item ->
            item.id to when (item) {
                is InkStroke -> effectiveColor(item.kind, color).let { c ->
                    item.copy(color = c, prebuilt = item.path, fill = ShapeFill.from(item.fill, item.color).of(c))
                }
                is TextItem -> item.copy(color = color)
                is ImageItem -> item
            }
        }
        doc.replace(s.page, fresh.mapValues { listOf(it.value) })
        show(Selection(s.page, fresh.values.toList()))
    }

    /** Cambia contorno e riempimento delle figure selezionate; null lascia com'è. */
    fun restyleSelection(style: LineStyle? = null, fill: ShapeFill? = null) {
        val s = overlay.selection ?: return
        val fresh = s.items.map { item ->
            if (item !is InkStroke || !item.shape || item.tape) return@map item
            item.copy(prebuilt = item.path, style = style ?: item.style, fill = fill?.of(item.color) ?: item.fill)
        }
        doc.replace(s.page, fresh.associate { it.id to listOf(it) })
        show(Selection(s.page, fresh))
    }

    /** Mette [text] al posto della scrittura selezionata, in un solo passo di annulla. */
    fun convertSelection(text: String) {
        val s = overlay.selection ?: return
        val ink = s.items.filter(InkText::readable)
        val first = ink.firstOrNull() as InkStroke? ?: return
        val box = RectF().also { r -> ink.forEach { r.union(it.bounds) } }
        val item = TextItem(
            newItemId(), text, box.left, box.top, (min(s.page.width - box.left, s.page.meta.span) - 12f).coerceAtLeast(60f),
            InkText.textSize(InkText.strokes(ink)), first.color, false,
        )
        doc.replace(s.page, ink.associate { it.id to if (it === first) listOf(item) else emptyList() })
        select(s.page, listOf(item))
    }

    private fun insertCopies(page: PageState, items: List<PageItem>, dx: Float, dy: Float) {
        val m = Matrix().apply { setTranslate(dx, dy) }
        val copies = items.map { it.transformed(m, 1f, 0f).withNewId() }
        clearSelection()
        doc.append(page, copies)
        select(page, copies)
    }

    /** Pagina più visibile e centro della porzione inquadrata, in coordinate di quella pagina. */
    private fun target(): Triple<PageState, Float, Float>? {
        val page = doc.pages.getOrNull(doc.currentPage)?.takeIf { it.loaded } ?: return null
        val x = px(page, width / 2f).coerceIn(0f, page.width)
        val top = max(0f, py(page, 0f))
        val bottom = min(page.height, py(page, height.toFloat()))
        return Triple(page, x, (top + bottom) / 2)
    }

    /** Un dito ha trascinato il foglio con la penna scelta, e una penna vera non si è mai vista. */
    var onFingerStroke: () -> Unit = {}
    var onSearchKey: () -> Unit = {}

    /** Chiamato quando si incolla un testo copiato altrove; null se non c'è niente da incollare. */
    var onPasteText: (String?) -> Unit = {}

    private fun copiedText(): String? {
        val clips = context.getSystemService(ClipboardManager::class.java)
        val about = clips.primaryClipDescription ?: return null
        if (!about.hasMimeType("text/*")) return null
        if (InkClipboard.items.isNotEmpty() && about.timestamp < InkClipboard.time) return null
        return clips.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
    }

    fun paste() {
        val text = copiedText()
        if (text != null || InkClipboard.items.isEmpty()) {
            finishText()
            onPasteText(text)
            return
        }
        val items = InkClipboard.items
        val (page, x, y) = target() ?: return
        val from = InkClipboard.source
        val local = items.map { item ->
            if (item is ImageItem && from != null && from != doc.assets.dir) {
                val name = "img-${newItemId()}.${item.asset.substringAfterLast('.')}"
                runCatching { File(from, File(item.asset).name).copyTo(doc.assets.file(name), overwrite = true) }
                item.withAsset(name)
            } else {
                item
            }
        }
        val box = RectF().also { r -> local.forEach { r.union(it.bounds) } }
        insertCopies(page, local, x - box.centerX(), y - box.centerY())
    }

    // ---- Testo incollato ----

    fun paperColor(): Int = (doc.pages.getOrNull(doc.currentPage)?.meta?.tone ?: PaperTone.WHITE).paper

    /** Prima quota libera nella parte inquadrata: sotto ciò che c'è già scritto. */
    private fun freeTop(page: PageState): Float {
        val top = max(0f, py(page, 0f))
        val bottom = min(page.height, py(page, height.toFloat()))
        val seen = if (page.meta.endless) shown(page) else null
        val used = page.items.filter { it.bounds.bottom > top && it.bounds.top < bottom && (seen == null || RectF.intersects(seen, it.bounds)) }
            .maxOfOrNull { it.bounds.bottom }
        return used ?: top
    }

    /** Scrive [text] con la calligrafia imparata, a partire dalla pagina corrente, senza ancora inserirlo. */
    suspend fun handText(synth: HandSynth, text: String, xh: Float, seed: Long): HandText? {
        val page = doc.pages.getOrNull(doc.currentPage)?.takeIf { it.loaded } ?: return null
        if (view.scale == 0f || width == 0) return null
        val template = page.meta.template.takeIf { page.meta.pdfAsset == null }
        val area = shown(page)
        val free = min(area.width(), page.meta.span) - 24f * MM
        fun place(top: Float) = if (!page.meta.fromCorner) HandSynth.place(template, page.width, page.height, top, xh)
        else HandSynth.place(
            template, free.coerceAtLeast(60f * MM), if (page.meta.endless) PageMeta.MAX_SIDE else page.height, top, xh, from = area.left + 12f * MM,
        )
        val first = place(freeTop(page))
        val next = place(0f)
        val s = store.value
        val kind = s.pen.takeIf { it != PenKind.HIGHLIGHTER } ?: PenKind.FOUNTAIN
        val p = s.preset(kind)
        return withContext(handThread) {
            val r = synth.write(text, first, next, seed)
            val pages = r.pages.map { strokes ->
                strokes.map { InkStroke(newItemId(), kind, p.color, p.width, p.sensitivity, p.smoothing, 0f, it, generated = true).also { i -> i.bounds } }
            }
            HandText(page, if (pages.first().isEmpty()) next else first, pages, r.missing)
        }
    }

    /** Aggiunge il testo scritto a mano; se non sta nella pagina prosegue su pagine nuove. */
    fun insertHand(t: HandText) {
        val start = doc.pages.indexOf(t.page)
        if (start < 0 || !t.page.loaded) return
        clearSelection()
        var at = start
        t.pages.forEachIndexed { i, ink ->
            if (i > 0) at = doc.addPage(at)
            if (ink.isNotEmpty()) doc.append(doc.pages[at], ink)
        }
        store.update { it.copy(tool = Tool.LASSO) }
        val shown = t.pages.indexOfFirst { it.isNotEmpty() }
        if (shown > 0) view.goTo(start + shown)
        if (shown >= 0) select(doc.pages[start + shown], t.pages[shown])
    }

    /** Aggiunge [text] come casella di testo nella parte libera della pagina corrente. */
    fun insertText(text: String) {
        val page = doc.pages.getOrNull(doc.currentPage)?.takeIf { it.loaded } ?: return
        val s = store.value
        val area = if (page.meta.endless) shown(page) else RectF(0f, 0f, page.width, page.height)
        val item = TextItem(
            newItemId(), text.trimEnd(), area.left + 40f, min(freeTop(page) + 12f, page.height - 120f),
            (min(area.width(), page.meta.span) - 80f).coerceAtLeast(120f), s.textSize, s.textColor, s.textBold,
        )
        clearSelection()
        doc.append(page, listOf(item))
        store.update { it.copy(tool = Tool.LASSO) }
        select(page, listOf(item))
    }

    fun placeImage(asset: String, w: Int, h: Int) {
        val (page, x, y) = target() ?: return
        val k = min(page.meta.span * 0.6f / w, min(page.height, page.meta.span * 1.4f) * 0.5f / h)
        val item = ImageItem(newItemId(), asset, x, y, w * k, h * k)
        doc.append(page, listOf(item))
        store.update { it.copy(tool = Tool.LASSO) }
        select(page, listOf(item))
    }

    // ---- Testo ----

    private var editor: EditText? = null
    private var editPage: PageState? = null
    private var editOriginal: TextItem? = null
    private var editX = 0f
    private var editY = 0f
    private var editWidth = 0f

    private fun textTap(page: PageState, x: Float, y: Float, onlyClose: Boolean) {
        val qx = px(page, x)
        val qy = py(page, y)
        val hit = page.items.lastOrNull { it is TextItem && it.bounds.contains(qx, qy) } as TextItem?
        if (hit == null && onlyClose) return
        editPage = page
        editOriginal = hit
        if (hit != null) {
            editX = hit.x
            editY = hit.y
            editWidth = hit.width
            store.update { it.copy(textSize = hit.textSize, textColor = hit.color, textBold = hit.bold) }
            page.hidden = setOf(hit.id)
            view.invalidateRegion(page, hit.bounds)
        } else {
            val size = store.value.textSize
            editX = qx.coerceAtMost(page.width - 60f)
            editY = qy - size * 0.6f
            editWidth = if (page.meta.endless) min(page.width - editX - 20f, page.meta.span * 0.6f) else page.width - editX - 20f
        }
        val e = EditText(context).apply {
            background = null
            setPadding(0, 0, 0, 0)
            gravity = Gravity.TOP or Gravity.START
            includeFontPadding = false
            setLineSpacing(0f, 1.15f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            hint = str(R.string.text_hint)
            setText(hit?.text.orEmpty())
            setSelection(text.length)
        }
        editor = e
        addView(e, LayoutParams(10, LayoutParams.WRAP_CONTENT))
        editingText = true
        styleEditor()
        positionEditor()
        e.requestFocus()
        e.post { context.getSystemService(InputMethodManager::class.java).showSoftInput(e, 0) }
    }

    /** Allinea l'aspetto del campo alle impostazioni correnti di testo. */
    fun styleEditor() {
        val e = editor ?: return
        val s = store.value
        e.setTextColor(s.textColor)
        e.setHintTextColor(ColorStateList.valueOf(s.textColor and 0x00FFFFFF or 0x66000000))
        e.paint.isFakeBoldText = s.textBold
        positionEditor()
        e.invalidate()
    }

    private fun positionEditor() {
        val e = editor ?: return
        val page = editPage ?: return
        e.setTextSize(TypedValue.COMPLEX_UNIT_PX, store.value.textSize * view.scale)
        val w = (editWidth * view.scale).toInt().coerceAtLeast(40)
        if (e.layoutParams.width != w) e.layoutParams = e.layoutParams.apply { width = w }
        e.translationX = view.pageLeft(page) + editX * view.scale
        e.translationY = view.pageTop(page) + editY * view.scale
    }

    fun finishText() {
        val e = editor ?: return
        val page = editPage ?: return
        val original = editOriginal
        val text = e.text.toString().trimEnd()
        val s = store.value
        editor = null
        editPage = null
        editOriginal = null
        editingText = false
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        removeView(e)
        requestFocus()
        page.hidden = emptySet()
        if (original != null) {
            val same = text == original.text && s.textSize == original.textSize &&
                s.textColor == original.color && s.textBold == original.bold
            when {
                same -> view.invalidateRegion(page, original.bounds)
                text.isBlank() -> doc.replace(page, mapOf(original.id to emptyList()))
                else -> doc.replace(
                    page,
                    mapOf(original.id to listOf(original.copy(text = text, textSize = s.textSize, color = s.textColor, bold = s.textBold))),
                )
            }
        } else if (text.isNotBlank()) {
            doc.append(page, listOf(TextItem(newItemId(), text, editX, editY, editWidth, s.textSize, s.textColor, s.textBold)))
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (magnifierOn) post {
            if (!magnifierOn) return@post
            magnifierTop = mag.panelTop.toInt()
            view.bottomInset = height - mag.panelTop
            revealBox()
        }
        // Tastiera aperta: si porta la riga in modifica sopra la tastiera.
        if (editor != null && h < oldh) post {
            val e = editor ?: return@post
            val over = e.translationY + min(e.height, (80 * density).toInt()) + 24 * density - height
            if (over > 0) {
                view.panBy(0f, -over)
                view.settle()
            }
        }
    }

    companion object {
        private const val HOLD_MS = 520L
        /** Metà larghezza del righello e distanza dal bordo entro cui la penna lo segue, in dp. */
        private const val RULER_HALF = 44f
        private const val RULER_REACH = 14f
        private const val PALM_MS = 450L
        /** Annulla e ripeti con le dita solo dopo questo tempo senza penna. */
        private const val PEN_IDLE_MS = 700L
        /** Oltre questo intervallo tra il primo e il secondo dito non è un tocco a due dita. */
        private const val STAGGER_MS = 150L
        /** Dimensione normalizzata dell'appoggio (0–1) oltre la quale non è un polpastrello. */
        private const val PALM_SIZE = 0.5f
        /** Il tipo "palmo" che alcuni schermi segnalano; Android non lo rende pubblico nell'SDK. */
        private const val TOOL_TYPE_PALM = 5
        private const val BIG = 10_000_000

        /**
         * 0 = tasto principale, 1 = secondario, null = non è un tasto della penna. Alcune penne
         * segnalano i tasti come Pag↑/Pag↓: si accettano solo se non vengono da una tastiera vera.
         */
        fun penButtonOf(ev: KeyEvent): Int? {
            when (ev.keyCode) {
                308, 311 -> return 0 // STYLUS_BUTTON_PRIMARY, STYLUS_BUTTON_TAIL
                309, 310 -> return 1 // STYLUS_BUTTON_SECONDARY, STYLUS_BUTTON_TERTIARY
            }
            val fullKeyboard = ev.device?.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
            if (fullKeyboard) return null
            return when (ev.keyCode) {
                KeyEvent.KEYCODE_PAGE_DOWN -> 0
                KeyEvent.KEYCODE_PAGE_UP -> 1
                else -> null
            }
        }
    }
}
