package com.matteo.stilo.ink

import android.graphics.Bitmap
import android.graphics.Path
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushBehavior
import androidx.ink.brush.BrushBehavior.Source
import androidx.ink.brush.BrushBehavior.Target
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.BrushTip
import androidx.ink.brush.InputToolType
import androidx.ink.brush.SelfOverlap
import androidx.ink.brush.TextureBitmapStore
import androidx.ink.geometry.outlinesToPath
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.PenKind
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.random.Random

/**
 * Le penne di Stilo, descritte come [BrushFamily] di AndroidX Ink. La stessa descrizione genera sia
 * il tratto "bagnato" a bassa latenza sia il contorno vettoriale usato per pagine, miniature e PDF.
 */
object InkEngine {
    /** Tolleranza geometrica in punti: meno di un pixel anche allo zoom massimo. */
    private const val EPSILON = 0.05f

    /** Trasparenza dell'evidenziatore. */
    const val HIGHLIGHT_ALPHA = 0x73

    private const val GRAIN_ID = "stilo:grain"

    /** Lato della trama della matita, in punti di pagina. */
    const val GRAIN_SIZE = 64f

    private val families = ConcurrentHashMap<Int, BrushFamily>()

    val grain: Bitmap by lazy(::makeGrain)
    val textures = TextureBitmapStore { id -> if (id == GRAIN_ID) grain else null }

    fun family(kind: PenKind, sensitivity: Int, smoothing: Int): BrushFamily =
        families.getOrPut(kind.ordinal * 10_000 + sensitivity * 100 + smoothing) {
            create(kind, sensitivity.coerceIn(0, 10) / 10f, smoothing.coerceIn(0, 10))
        }

    fun brush(kind: PenKind, color: Int, size: Float, sensitivity: Int, smoothing: Int): Brush =
        Brush.createWithColorIntArgb(family(kind, sensitivity, smoothing), color, size, EPSILON)

    private fun pressure(from: Float, to: Float, low: Float = 0.05f, high: Float = 0.85f) = BrushBehavior(
        Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER,
        sourceValueRangeStart = low, sourceValueRangeEnd = high,
        targetModifierRangeStart = from, targetModifierRangeEnd = to,
        responseTimeMillis = 25L,
    )

    private fun taper(source: Source, length: Float, min: Float) = BrushBehavior(
        source, Target.SIZE_MULTIPLIER,
        sourceValueRangeStart = 0f, sourceValueRangeEnd = length,
        targetModifierRangeStart = min, targetModifierRangeEnd = 1f,
    )

    private fun create(kind: PenKind, s: Float, smoothing: Int): BrushFamily {
        // 5 ms: quasi grezzo; 65 ms: molto stabilizzato.
        val model = BrushFamily.SlidingWindowModel(5L + smoothing * 6L, 180)
        return when (kind) {
            // Pennino leggermente ellittico e inclinato: verticali piene, orizzontali più sottili.
            PenKind.FOUNTAIN -> BrushFamily(
                tip = BrushTip(
                    scaleX = 1f, scaleY = 0.68f, rotationDegrees = -38f,
                    behaviors = listOf(
                        pressure(1f - 0.62f * s, 1f + 0.75f * s),
                        taper(Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE, 2.5f, 0.62f),
                    ),
                ),
                inputModel = model,
            )
            PenKind.BALL -> BrushFamily(
                tip = BrushTip(behaviors = listOf(pressure(1f - 0.35f * s, 1f + 0.35f * s))),
                inputModel = model,
            )
            PenKind.BRUSH -> BrushFamily(
                tip = BrushTip(
                    scaleX = 1f, scaleY = 0.85f, rotationDegrees = -45f,
                    behaviors = listOf(
                        pressure(1f - 0.88f * s, 1f + 0.9f * s),
                        taper(Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, 1.6f, 0.35f),
                        taper(Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE, 2.6f, 0.12f),
                    ),
                ),
                inputModel = model,
            )
            PenKind.PENCIL -> BrushFamily(
                tip = BrushTip(
                    scaleX = 1f, scaleY = 0.8f, rotationDegrees = -30f,
                    behaviors = listOf(pressure(1f - 0.45f * s, 1f + 0.6f * s)),
                ),
                paint = BrushPaint(
                    textureLayers = listOf(BrushPaint.TextureLayer(GRAIN_ID, GRAIN_SIZE, GRAIN_SIZE)),
                    selfOverlap = SelfOverlap.DISCARD,
                ),
                inputModel = model,
            )
            // Punta a scalpello verticale: banda di altezza costante sulle righe di testo.
            PenKind.HIGHLIGHTER -> BrushFamily(
                tip = BrushTip(scaleX = 0.35f, scaleY = 1f, cornerRounding = 0.35f),
                paint = BrushPaint(selfOverlap = SelfOverlap.DISCARD),
                inputModel = model,
            )
        }
    }

    /** Ricostruisce il contorno di un tratto salvato. */
    fun buildPath(s: InkStroke): Path {
        if (s.shape) return polyline(s)
        if (s.count == 0) return Path()
        val batch = MutableStrokeInputBatch()
        var lastX = Float.NaN
        var lastY = Float.NaN
        var lastT = -1L
        for (i in 0 until s.count) {
            val x = s.x(i)
            val y = s.y(i)
            val t = maxOf(lastT, s.points[i * InkStroke.STRIDE + 2].toLong(), 0L)
            if (x == lastX && y == lastY) continue
            val p = s.points[i * InkStroke.STRIDE + 3]
            batch.add(
                InputToolType.STYLUS, x, y, t,
                if (s.unitCm > 0f) s.unitCm else StrokeInput.NO_STROKE_UNIT_LENGTH,
                if (p < 0f) StrokeInput.NO_PRESSURE else p.coerceIn(0f, 1f),
            )
            lastX = x
            lastY = y
            lastT = t
        }
        val stroke = Stroke(brush(s.kind, s.color, s.size, s.sensitivity, s.smoothing), batch)
        return outline(stroke)
    }

    fun outline(stroke: Stroke): Path =
        if (stroke.shape.getRenderGroupCount() == 0) Path() else stroke.shape.outlinesToPath(0)

    private fun polyline(s: InkStroke) = Path().apply {
        for (i in 0 until s.count) if (i == 0) moveTo(s.x(0), s.y(0)) else lineTo(s.x(i), s.y(i))
        if (s.closed) close()
    }

    /** Punti grezzi di un tratto appena concluso, nel formato di [InkStroke.points]. */
    fun points(stroke: Stroke): FloatArray {
        val inputs = stroke.inputs
        val out = FloatArray(inputs.size * InkStroke.STRIDE)
        val scratch = StrokeInput()
        for (i in 0 until inputs.size) {
            inputs.populate(i, scratch)
            val o = i * InkStroke.STRIDE
            out[o] = scratch.x
            out[o + 1] = scratch.y
            out[o + 2] = scratch.elapsedTimeMillis.toFloat()
            out[o + 3] = if (scratch.hasPressure) scratch.pressure else -1f
        }
        return out
    }

    /** Rumore a grana fine e ripetibile senza giunture: dà alla matita la texture della carta. */
    private fun makeGrain(): Bitmap {
        val n = 256
        val rnd = Random(7)
        val noise = FloatArray(n * n) { rnd.nextFloat() }
        fun at(x: Int, y: Int) = noise[((y + n) % n) * n + (x + n) % n]
        val px = IntArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            var sum = 0f
            var weight = 0f
            for (dy in -1..1) for (dx in -1..1) {
                val w = 1f / (1 + abs(dx) + abs(dy))
                sum += at(x + dx, y + dy) * w
                weight += w
            }
            val v = ((sum / weight - 0.5f) * 3.4f + 0.62f).coerceIn(0.12f, 0.95f)
            px[y * n + x] = ((v * 255).toInt() shl 24) or 0xFFFFFF
        }
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
    }
}
