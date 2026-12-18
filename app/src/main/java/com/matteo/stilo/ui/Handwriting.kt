package com.matteo.stilo.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.matteo.stilo.R
import com.matteo.stilo.StiloApp
import com.matteo.stilo.data.Glyph
import com.matteo.stilo.data.HandAlphabet
import com.matteo.stilo.data.HandwritingStore
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.MM
import com.matteo.stilo.data.PenKind
import com.matteo.stilo.editor.EditorHost
import com.matteo.stilo.ink.HandSynth
import com.matteo.stilo.str
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Grandezza della scrittura generata: altezza delle maiuscole in millimetri. */
enum class HandSize(@StringRes private val res: Int, val capMm: Float) {
    SMALL(R.string.hand_small, 3.6f), MEDIUM(R.string.hand_medium, 4.8f), LARGE(R.string.hand_large, 6.8f);

    val label: String get() = str(res)
    val cap: Float get() = capMm * MM
}

// ---- Foglio di addestramento ----

/**
 * Una fila di caselle, una per carattere, con le righe guida: linea delle maiuscole, delle
 * minuscole (tratteggiata) e di base. Ogni tratto va alla casella in cui cade il suo centro.
 */
@SuppressLint("ViewConstructor")
private class HandPadView(context: Context, private val onInk: (Int) -> Unit) : View(context) {
    private val density = resources.displayMetrics.density

    var chars: String = ""
        set(value) {
            field = value
            strokes.clear()
            current = null
            onInk(0)
            requestLayout()
            invalidate()
        }
    var samples: (String) -> Int = { 0 }
    var inkColor = 0xFF171B2B.toInt()
    var guideColor = 0xFFB8C0D8.toInt()
    var labelColor = 0xFF2743C9.toInt()
    var cellColor = 0x0F000000
    var pen = PenKind.FOUNTAIN
    var penWidth = 1.9f
    var sensitivity = 5
    var smoothing = 3

    private class PadStroke(val pts: FloatArray) {
        var path: Path? = null
    }

    private val strokes = ArrayList<PadStroke>()
    private var current: FloatArray? = null
    private var currentN = 0
    private var downTime = 0L
    private var stylusSeen = false

    private var cols = 1
    private var cellW = 1f
    private var cellH = 1f
    private var top = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 17 * density }
    private val dash = DashPathEffect(floatArrayOf(5 * density, 5 * density), 0f)

    val inkCount: Int get() = strokes.size

    private val n: Int get() = chars.length.coerceAtLeast(1)
    private fun unit() = cellH * 0.42f
    private fun baseline(row: Int) = top + row * cellH + cellH * 0.7f
    private fun cellLeft(i: Int) = (i % cols) * cellW
    private fun rowOf(i: Int) = i / cols

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        measureCells()
        strokes.forEach { it.path = null }
    }

    private fun measureCells() {
        if (width == 0 || height == 0) return
        cols = (width / (120 * density)).toInt().coerceIn(minOf(4, n), n)
        val rows = ceil(n / cols.toFloat()).toInt()
        cellW = width / cols.toFloat()
        cellH = min(height / rows.toFloat(), cellW * 1.4f)
        top = (height - rows * cellH) / 2
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        measureCells()
    }

    private fun cellOf(x: Float, y: Float): Int {
        val col = (x / cellW).toInt().coerceIn(0, cols - 1)
        val row = ((y - top) / cellH).toInt().coerceAtLeast(0)
        return (row * cols + col).coerceIn(0, n - 1)
    }

    private fun strokeCell(s: PadStroke): Int {
        var l = Float.MAX_VALUE
        var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        for (i in 0 until s.pts.size / InkStroke.STRIDE) {
            l = min(l, s.pts[i * 4]); r = max(r, s.pts[i * 4])
            t = min(t, s.pts[i * 4 + 1]); b = max(b, s.pts[i * 4 + 1])
        }
        return cellOf((l + r) / 2, (t + b) / 2)
    }

    private fun sizePx() = max(penWidth * unit() / (5f * MM), 1.5f * density)

    fun undo() {
        if (strokes.isEmpty()) return
        strokes.removeAt(strokes.size - 1)
        onInk(strokes.size)
        invalidate()
    }

    fun clear() {
        strokes.clear()
        onInk(0)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val u = unit()
        for (i in 0 until chars.length) {
            val l = cellLeft(i)
            val row = rowOf(i)
            val t = top + row * cellH
            val base = baseline(row)
            fill.color = cellColor
            c.drawRoundRect(RectF(l + 4 * density, t + 4 * density, l + cellW - 4 * density, t + cellH - 4 * density), 12 * density, 12 * density, fill)
            line.color = guideColor
            line.strokeWidth = 1.2f * density
            line.pathEffect = null
            c.drawLine(l + 10 * density, base, l + cellW - 10 * density, base, line)
            line.strokeWidth = 1f * density
            line.pathEffect = dash
            c.drawLine(l + 10 * density, base - u, l + cellW - 10 * density, base - u, line)
            c.drawLine(l + 10 * density, base - u * 0.55f, l + cellW - 10 * density, base - u * 0.55f, line)
            line.pathEffect = null
            label.color = labelColor
            c.drawText(chars[i].toString(), l + 14 * density, t + 26 * density, label)
            // Un pallino per ogni esempio già imparato.
            val have = samples(chars[i].toString())
            for (k in 0 until HandwritingStore.MAX_SAMPLES) {
                fill.color = if (k < have) labelColor else guideColor
                c.drawCircle(l + cellW - (16 + k * 10) * density, t + 20 * density, 3 * density, fill)
            }
        }
        fill.color = inkColor
        val size = sizePx()
        for (s in strokes) {
            val p = s.path ?: InkStroke(0, pen, inkColor, size, sensitivity, smoothing, 0f, s.pts).path.also { s.path = it }
            c.drawPath(p, fill)
        }
        val cur = current ?: return
        line.color = inkColor
        line.strokeWidth = size
        for (i in 1 until currentN) {
            c.drawLine(cur[(i - 1) * 4], cur[(i - 1) * 4 + 1], cur[i * 4], cur[i * 4 + 1], line)
        }
        if (currentN == 1) c.drawPoint(cur[0], cur[1], line)
    }

    private fun add(x: Float, y: Float, t: Long, p: Float) {
        var cur = current ?: return
        if (currentN * 4 + 4 > cur.size) cur = cur.copyOf(cur.size * 2).also { current = it }
        val o = currentN * 4
        cur[o] = x
        cur[o + 1] = y
        cur[o + 2] = (t - downTime).toFloat()
        cur[o + 3] = p
        currentN++
    }

    private fun eraseAt(x: Float, y: Float) {
        val r = 14 * density
        val hit = strokes.removeAll { s -> (0 until s.pts.size / 4).any { hypot(s.pts[it * 4] - x, s.pts[it * 4 + 1] - y) < r } }
        if (hit) {
            onInk(strokes.size)
            invalidate()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val type = ev.getToolType(0)
        val stylus = type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER
        if (stylus) stylusSeen = true
        // Con la penna in uso il palmo appoggiato non deve scrivere.
        if (!stylus && type != MotionEvent.TOOL_TYPE_MOUSE && stylusSeen) return true
        val erasing = type == MotionEvent.TOOL_TYPE_ERASER ||
            (stylus && ev.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0)
        fun pr(p: Float) = if (stylus) p else -1f
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestUnbufferedDispatch(ev)
                if (erasing) {
                    eraseAt(ev.x, ev.y)
                    return true
                }
                downTime = ev.eventTime
                current = FloatArray(256)
                currentN = 0
                add(ev.x, ev.y, ev.eventTime, pr(ev.pressure))
            }
            MotionEvent.ACTION_MOVE -> {
                if (erasing || current == null) {
                    if (erasing) eraseAt(ev.x, ev.y)
                    return true
                }
                for (h in 0 until ev.historySize) {
                    add(ev.getHistoricalX(h), ev.getHistoricalY(h), ev.getHistoricalEventTime(h), pr(ev.getHistoricalPressure(h)))
                }
                add(ev.x, ev.y, ev.eventTime, pr(ev.pressure))
            }
            MotionEvent.ACTION_UP -> {
                val cur = current ?: return true
                add(ev.x, ev.y, ev.eventTime, pr(ev.pressure))
                strokes += PadStroke(cur.copyOf(currentN * 4))
                current = null
                onInk(strokes.size)
            }
            MotionEvent.ACTION_CANCEL -> current = null
        }
        invalidate()
        return true
    }

    /**
     * I caratteri scritti, nelle unità della riga guida. I punti troppo vicini al precedente si
     * scartano: la forma non cambia e il file resta piccolo.
     */
    fun glyphs(): Map<String, Glyph> {
        if (chars.isEmpty()) return emptyMap()
        val u = unit()
        val byCell = strokes.groupBy(::strokeCell)
        val out = HashMap<String, Glyph>()
        for ((cell, list) in byCell) {
            val l = cellLeft(cell)
            val base = baseline(rowOf(cell))
            val parts = list.map { s ->
                val kept = ArrayList<Float>()
                val count = s.pts.size / 4
                for (i in 0 until count) {
                    val x = (s.pts[i * 4] - l) / u
                    val y = (s.pts[i * 4 + 1] - base) / u
                    val last = kept.size - 4
                    val far = last < 0 || hypot(x - kept[last], y - kept[last + 1]) >= 0.008f
                    if (far || i == count - 1) {
                        kept += x; kept += y; kept += s.pts[i * 4 + 2]; kept += s.pts[i * 4 + 3]
                    }
                }
                kept.toFloatArray()
            }
            var minX = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            for (p in parts) for (i in 0 until p.size / 4) {
                minX = min(minX, p[i * 4]); maxX = max(maxX, p[i * 4])
            }
            for (p in parts) for (i in 0 until p.size / 4) p[i * 4] -= minX
            out[chars[cell].toString()] = Glyph(parts, (maxX - minX).coerceAtLeast(0.02f))
        }
        return out
    }
}

/** Frase con cui mostrare, durante l'addestramento, come scrive Stilo con la tua mano. */
private fun sampleLayout(cap: Float = 5f * MM) = HandSynth.Layout(0f, cap * 1.4f, 170f * MM, cap * 1.8f, cap)

/** Disegna dei tratti adattandoli al riquadro: [left]..[right] occupa tutta la larghezza disponibile. */
@Composable
private fun InkPreview(ink: List<InkStroke>, left: Float, top: Float, right: Float, bottom: Float, modifier: Modifier) {
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    ComposeCanvas(modifier) {
        val w = (right - left).coerceAtLeast(1f)
        val h = (bottom - top).coerceAtLeast(1f)
        val k = min(size.width / w, size.height / h)
        drawIntoCanvas { c ->
            val n = c.nativeCanvas
            n.save()
            n.scale(k, k)
            n.translate(-left, -top)
            for (s in ink) {
                paint.color = s.color
                n.drawPath(s.path, paint)
            }
            n.restore()
        }
    }
}

@Composable
fun HandTrainScreen(app: StiloApp, onClose: () -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val hand = app.hand
    val groups = HandAlphabet.groups
    var group by rememberSaveable {
        // Si riparte dal primo gruppo in cui manca qualcosa.
        mutableIntStateOf(groups.indexOfFirst { g -> g.any { hand.value.samples(it.toString()) == 0 } }.coerceAtLeast(0))
    }
    var ink by remember { mutableIntStateOf(0) }
    var previewSeed by remember { mutableLongStateOf(1L) }
    val view = remember { HandPadView(context) { ink = it } }
    val s = app.settings.value
    val kind = s.pen.takeIf { it != PenKind.HIGHLIGHTER } ?: PenKind.FOUNTAIN
    val preset = s.preset(kind)
    view.pen = kind
    view.penWidth = preset.width
    view.sensitivity = preset.sensitivity
    view.smoothing = preset.smoothing
    view.inkColor = scheme.onSurface.toArgb()
    view.guideColor = scheme.outlineVariant.toArgb()
    view.labelColor = scheme.primary.toArgb()
    view.cellColor = scheme.surfaceContainerHighest.toArgb()
    view.samples = { hand.value.samples(it) }
    SideEffect { if (view.chars != groups[group]) view.chars = groups[group] }

    fun commit() {
        val learned = view.glyphs()
        if (learned.isNotEmpty()) {
            hand.add(learned)
            previewSeed++
        }
        view.clear()
    }

    fun close() {
        commit()
        onClose()
    }

    BackHandler(onBack = ::close)
    Surface(Modifier.fillMaxSize(), color = scheme.background) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ToolButton(StiloIcons.Back, str(R.string.close), onClick = ::close)
                Text(str(R.string.hand_title), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
                TextButton({ view.undo() }, enabled = ink > 0) { Text(str(R.string.undo)) }
                TextButton({ view.clear() }, enabled = ink > 0) { Text(str(R.string.clear)) }
            }
            Text(str(R.string.hand_train_hint), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    str(R.string.hand_group, group + 1, groups.size),
                    Modifier.width(140.dp), style = MaterialTheme.typography.labelLarge, color = scheme.primary,
                )
                val learned = hand.value.learned
                LinearProgressIndicator({ learned / HandAlphabet.all.length.toFloat() }, Modifier.weight(1f))
                Text(
                    str(R.string.hand_learned, learned, HandAlphabet.all.length),
                    Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp).clip(MaterialTheme.shapes.large).background(scheme.surface)) {
                AndroidView({ view }, Modifier.fillMaxSize())
            }
            val style = hand.value
            if (style.learned > 0) {
                Text(str(R.string.hand_preview), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                val text = str(R.string.hand_sample)
                val ink2 = remember(style, previewSeed, preset, kind, view.inkColor) {
                    val r = HandSynth.write(style, text, sampleLayout(), previewSeed)
                    r.strokes.map { InkStroke(0, kind, view.inkColor, preset.width, preset.sensitivity, preset.smoothing, 0f, it) }
                }
                val l = sampleLayout()
                Box(Modifier.fillMaxWidth().height(92.dp).padding(top = 6.dp).clip(MaterialTheme.shapes.medium).background(scheme.surface)) {
                    InkPreview(ink2, l.x - 4f * MM, l.baseline - l.cap * 1.4f, l.x + l.width, l.baseline + l.lineHeight * 1.4f, Modifier.fillMaxSize().padding(8.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ commit(); group-- }, enabled = group > 0) { Text(str(R.string.hand_previous)) }
                Spacer(Modifier.weight(1f))
                if (group < groups.size - 1) {
                    TextButton({ view.clear(); group++ }) { Text(str(R.string.hand_skip)) }
                    Spacer(Modifier.width(8.dp))
                    Button({ commit(); group++ }) { Text(str(R.string.hand_next)) }
                } else {
                    Button(::close) { Text(str(R.string.hand_done)) }
                }
            }
        }
    }
}

// ---- Scrivere con la propria calligrafia ----

@Composable
fun HandWriteDialog(app: StiloApp, host: EditorHost, onTeach: () -> Unit, onDismiss: () -> Unit) {
    val style = app.hand.value
    var text by rememberSaveable { mutableStateOf("") }
    var size by rememberSaveable { mutableStateOf(HandSize.MEDIUM) }
    var seed by rememberSaveable { mutableLongStateOf(Random.nextLong()) }
    val layout = remember(size) { host.handLayout(size.cap) }
    val settings = app.settings.value
    val result = remember(style, text, layout, seed) { layout?.let { HandSynth.write(style, text, it, seed) } }
    val ink = remember(result, settings) { result?.let { host.handInk(it.strokes) }.orEmpty() }
    val ready = style.learned > 0

    StiloDialog(str(R.string.hand_write_title), onDismiss, 680.dp, actions = {
        TextButton(onTeach) { Text(if (ready) str(R.string.hand_improve) else str(R.string.hand_teach)) }
        if (ready) {
            TextButton({ seed = Random.nextLong() }, enabled = text.isNotBlank()) { Text(str(R.string.hand_rewrite)) }
            Button({ host.insertInk(ink); onDismiss() }, enabled = ink.isNotEmpty()) { Text(str(R.string.hand_insert)) }
        }
    }) {
        if (!ready) {
            Text(str(R.string.hand_none), style = MaterialTheme.typography.bodyLarge)
        } else {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), label = { Text(str(R.string.hand_text)) }, minLines = 3, maxLines = 8,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            Spacer(Modifier.height(12.dp))
            Segmented(HandSize.entries, size, { it.label }, Modifier.fillMaxWidth()) { size = it }
            Spacer(Modifier.height(12.dp))
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(220.dp).clip(MaterialTheme.shapes.medium).background(androidx.compose.ui.graphics.Color.White),
            ) {
                if (layout != null && ink.isNotEmpty() && result != null) {
                    val top = result.top - layout.cap * 0.6f
                    val bottom = max(result.bottom + layout.cap * 0.6f, top + layout.lineHeight * 3)
                    InkPreview(ink, layout.x - 4f * MM, top, layout.x + layout.width + 4f * MM, bottom, Modifier.fillMaxSize().padding(10.dp))
                } else {
                    Text(
                        str(R.string.hand_preview_hint), Modifier.align(Alignment.Center).padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium, color = androidx.compose.ui.graphics.Color(0xFF6B7080),
                    )
                }
            }
            val missing = result?.missing.orEmpty()
            if (missing.isNotEmpty()) {
                Text(
                    str(R.string.hand_missing, missing.joinToString(" ")), Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** Riquadro delle impostazioni: quanto Stilo conosce della tua calligrafia. */
@Composable
fun HandSection(app: StiloApp, onTeach: () -> Unit) {
    val style = app.hand.value
    var forgetting by remember { mutableStateOf(false) }
    Text(
        if (style.learned == 0) str(R.string.hand_none_short) else str(R.string.hand_learned, style.learned, HandAlphabet.all.length),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onTeach) { Text(if (style.learned == 0) str(R.string.hand_teach) else str(R.string.hand_improve)) }
        if (style.learned > 0) TextButton({ forgetting = true }) { Text(str(R.string.hand_forget)) }
    }
    if (forgetting) {
        Confirm(str(R.string.hand_forget), str(R.string.hand_forget_body), str(R.string.hand_forget), { forgetting = false }) {
            app.hand.clear()
            forgetting = false
        }
    }
}
