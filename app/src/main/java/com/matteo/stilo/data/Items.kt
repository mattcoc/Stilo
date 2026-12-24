package com.matteo.stilo.data

import android.graphics.Matrix
import androidx.annotation.StringRes
import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.matteo.stilo.ink.InkEngine
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.serialization.Serializable
import com.matteo.stilo.R
import com.matteo.stilo.str

private val idSource = AtomicLong(System.currentTimeMillis() shl 12)
fun newItemId(): Long = idSource.incrementAndGet()

@Serializable
enum class PenKind(@StringRes private val res: Int) {
    FOUNTAIN(R.string.pen_fountain),
    BALL(R.string.pen_ball),
    BRUSH(R.string.pen_brush),
    PENCIL(R.string.pen_pencil),
    HIGHLIGHTER(R.string.pen_highlighter);

    val label: String get() = str(res)
}

/** Come si disegna il contorno di una forma. */
@Serializable
enum class LineStyle(@StringRes private val res: Int) {
    SOLID(R.string.line_solid), DASHED(R.string.line_dashed), DOTTED(R.string.line_dotted);

    val label: String get() = str(res)
}

/** Quanto è coperto l'interno di una forma chiusa; [alpha] è la sua opacità. */
@Serializable
enum class ShapeFill(@StringRes private val res: Int, val alpha: Int) {
    NONE(R.string.fill_none, 0), LIGHT(R.string.fill_light, 0x40), FULL(R.string.fill_full, 0xFF);

    val label: String get() = str(res)

    /** Il colore dell'interno per un contorno di colore [color], di cui conserva la trasparenza. */
    fun of(color: Int): Int = if (this == NONE) 0 else (color and 0x00FFFFFF) or ((color ushr 24) * alpha / 255 shl 24)

    companion object {
        /** L'opzione da cui è nato il riempimento [fill] di un contorno di colore [color]. */
        fun from(fill: Int, color: Int) = entries.first { it.of(color) ushr 24 >= fill ushr 24 || it == FULL }
    }
}

/** Contenuto di una pagina. Gli elementi sono immutabili: ogni modifica ne crea uno nuovo. */
sealed interface PageItem {
    val id: Long
    val bounds: RectF

    /** Applica una trasformazione composta da sola scala uniforme, rotazione e traslazione. */
    fun transformed(m: Matrix, scale: Float, degrees: Float): PageItem
    fun withNewId(): PageItem
}

/**
 * Un tratto di penna. [points] contiene gruppi di [STRIDE] valori: x, y, tempo (ms), pressione
 * (-1 se non disponibile). Se [shape] è vero i punti sono i vertici di una figura geometrica
 * a spessore costante. [generated] distingue i tratti scritti da Stilo con la calligrafia imparata:
 * non si usano per imparare, altrimenti Stilo copierebbe sé stesso. [style] e [fill] (0 = vuota) valgono
 * per le figure; [tape] è un nastro, che copre ciò che ha sotto finché non lo si tocca.
 */
class InkStroke(
    override val id: Long,
    val kind: PenKind,
    val color: Int,
    val size: Float,
    val sensitivity: Int,
    val smoothing: Int,
    val unitCm: Float,
    val points: FloatArray,
    val shape: Boolean = false,
    val closed: Boolean = false,
    prebuilt: Path? = null,
    val generated: Boolean = false,
    val style: LineStyle = LineStyle.SOLID,
    val fill: Int = 0,
    val tape: Boolean = false,
) : PageItem {
    val count: Int get() = points.size / STRIDE
    fun x(i: Int) = points[i * STRIDE]
    fun y(i: Int) = points[i * STRIDE + 1]

    val path: Path by lazy { prebuilt ?: InkEngine.buildPath(this) }

    override val bounds: RectF by lazy {
        RectF().also {
            @Suppress("DEPRECATION")
            path.computeBounds(it, true)
            if (shape) it.inset(-size / 2 - 0.5f, -size / 2 - 0.5f) else it.inset(-0.5f, -0.5f)
        }
    }

    fun copy(
        id: Long = this.id,
        color: Int = this.color,
        size: Float = this.size,
        points: FloatArray = this.points,
        prebuilt: Path? = null,
        closed: Boolean = this.closed,
        style: LineStyle = this.style,
        fill: Int = this.fill,
    ) = InkStroke(
        id, kind, color, size, sensitivity, smoothing, unitCm, points, shape, closed, prebuilt, generated,
        style, if (closed) fill else 0, tape,
    )

    /** Freccia: l'asta va da 0 a 1, poi le due alette tornano sulla punta. Tratteggiata, resta intera la punta. */
    val isArrow: Boolean get() = shape && !closed && count == 5 && x(1) == x(3) && y(1) == y(3)

    override fun transformed(m: Matrix, scale: Float, degrees: Float): PageItem {
        val xy = FloatArray(count * 2) { points[(it / 2) * STRIDE + it % 2] }
        m.mapPoints(xy)
        val out = points.copyOf()
        for (i in 0 until count) {
            out[i * STRIDE] = xy[i * 2]
            out[i * STRIDE + 1] = xy[i * 2 + 1]
        }
        return copy(size = size * scale, points = out, prebuilt = Path().also { path.transform(m, it) })
    }

    override fun withNewId() = copy(id = newItemId(), prebuilt = path)

    companion object {
        const val STRIDE = 4
    }
}

/** Rettangolo che contiene un riquadro centrato in (cx, cy) e ruotato di [deg] gradi. */
private fun rotatedBounds(cx: Float, cy: Float, w: Float, h: Float, deg: Float): RectF {
    val r = Math.toRadians(deg.toDouble())
    val c = abs(cos(r)).toFloat()
    val s = abs(sin(r)).toFloat()
    val hw = (w * c + h * s) / 2
    val hh = (w * s + h * c) / 2
    return RectF(cx - hw, cy - hh, cx + hw, cy + hh)
}

class ImageItem(
    override val id: Long,
    val asset: String,
    val cx: Float,
    val cy: Float,
    val width: Float,
    val height: Float,
    val rotation: Float = 0f,
) : PageItem {
    override val bounds = rotatedBounds(cx, cy, width, height, rotation)

    override fun transformed(m: Matrix, scale: Float, degrees: Float): PageItem {
        val c = floatArrayOf(cx, cy).also { m.mapPoints(it) }
        return ImageItem(id, asset, c[0], c[1], width * scale, height * scale, rotation + degrees)
    }

    override fun withNewId() = ImageItem(newItemId(), asset, cx, cy, width, height, rotation)
    fun withAsset(name: String) = ImageItem(id, name, cx, cy, width, height, rotation)
}

class TextItem(
    override val id: Long,
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val textSize: Float,
    val color: Int,
    val bold: Boolean = false,
    val rotation: Float = 0f,
) : PageItem {
    val layout: StaticLayout by lazy {
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG or TextPaint.LINEAR_TEXT_FLAG)
        paint.textSize = textSize
        paint.color = color
        paint.isFakeBoldText = bold
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(8))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.15f)
            .build()
    }
    val contentWidth: Float by lazy {
        (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) }?.coerceAtLeast(4f) ?: 4f
    }
    val height: Float get() = layout.height.toFloat()

    override val bounds: RectF by lazy {
        rotatedBounds(x + contentWidth / 2, y + height / 2, contentWidth, height, rotation)
    }

    override fun transformed(m: Matrix, scale: Float, degrees: Float): PageItem {
        val c = floatArrayOf(x + contentWidth / 2, y + height / 2).also { m.mapPoints(it) }
        val w = contentWidth * scale
        val h = height * scale
        return TextItem(
            id, text, c[0] - w / 2, c[1] - h / 2, width * scale, textSize * scale, color, bold, rotation + degrees,
        )
    }

    override fun withNewId() = copy(id = newItemId())

    fun copy(
        id: Long = this.id,
        text: String = this.text,
        textSize: Float = this.textSize,
        color: Int = this.color,
        bold: Boolean = this.bold,
    ) = TextItem(id, text, x, y, width, textSize, color, bold, rotation)
}
