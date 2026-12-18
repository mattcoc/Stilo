package com.matteo.stilo.ink

import com.matteo.stilo.data.Glyph
import com.matteo.stilo.data.HandStyle
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.MM
import com.matteo.stilo.data.PaperTemplate
import java.text.Normalizer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Scrive un testo con la calligrafia imparata. Non incolla sempre la stessa lettera: per ogni
 * occorrenza sceglie uno degli esempi scritti a mano e lo varia di poco (dimensione, inclinazione,
 * una leggera deformazione, la linea di base che ondeggia, la pressione, la spaziatura), come fa una
 * mano vera. Con lo stesso [seed] il risultato è identico: l'anteprima coincide con ciò che si inserisce.
 */
object HandSynth {
    /** Dove scrivere, in coordinate di pagina. [cap] è l'altezza delle maiuscole. */
    class Layout(val x: Float, val baseline: Float, val width: Float, val lineHeight: Float, val cap: Float)

    class Result(
        /** Tratti pronti, nel formato di [InkStroke.points]. */
        val strokes: List<FloatArray>,
        /** Caratteri che non si sanno scrivere: al loro posto resta uno spazio. */
        val missing: Set<Char>,
        val left: Float, val top: Float, val right: Float, val bottom: Float,
    )

    private class Piece(
        val glyph: Glyph, val k: Float, val s: Float, val shear: Float, val warp: Float,
        val ph1: Float, val ph2: Float, val press: Float, val gap: Float,
    ) {
        /** Larghezza occupata, in unità di [Layout.cap], spazio dopo la lettera compreso. */
        val advance: Float get() = glyph.width * k * s + gap
    }

    /** Circa una gaussiana di media 0 e deviazione 1, senza dipendere da java.util.Random. */
    private fun Random.gauss(): Float = (nextFloat() + nextFloat() + nextFloat() + nextFloat() - 2f) * 1.732f

    /**
     * Gli esempi per [c] e di quanto scalarli. Se manca il carattere esatto si ripiega sull'altra
     * forma (maiuscola o minuscola), sulla lettera senza accento o sul segno tipografico equivalente.
     */
    fun glyphsFor(style: HandStyle, c: Char): Pair<List<Glyph>, Float>? {
        style.glyphs[c.toString()]?.takeIf { it.isNotEmpty() }?.let { return it to 1f }
        val plain = when (c) {
            '’', '‘', '`', '´' -> '\''
            '“', '”', '«', '»', '„' -> '"'
            '–', '—', '−' -> '-'
            else -> null
        }
        if (plain != null) return glyphsFor(style, plain)
        if (c.isLetter()) {
            if (c.isUpperCase()) {
                style.glyphs[c.lowercaseChar().toString()]?.takeIf { it.isNotEmpty() }?.let { return it to 1.3f }
            } else {
                style.glyphs[c.uppercaseChar().toString()]?.takeIf { it.isNotEmpty() }?.let { return it to 0.72f }
            }
            val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first()
            if (base != c) return glyphsFor(style, base)
        }
        return null
    }

    fun write(style: HandStyle, text: String, layout: Layout, seed: Long): Result {
        val rnd = Random(seed)
        val cap = layout.cap
        val out = ArrayList<FloatArray>()
        val missing = LinkedHashSet<Char>()
        val lastSample = HashMap<Char, Int>()
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE

        fun piece(c: Char): Piece? {
            val (list, k) = glyphsFor(style, c) ?: return null
            // Mai lo stesso esempio due volte di fila per la stessa lettera, se ce n'è più d'uno.
            var i = rnd.nextInt(list.size)
            if (list.size > 1 && lastSample[c] == i) i = (i + 1 + rnd.nextInt(list.size - 1)) % list.size
            lastSample[c] = i
            return Piece(
                glyph = list[i], k = k,
                s = 1f + rnd.gauss() * 0.035f,
                shear = rnd.gauss() * 0.025f,
                warp = 0.012f + rnd.nextFloat() * 0.01f,
                ph1 = rnd.nextFloat() * 6.283f, ph2 = rnd.nextFloat() * 6.283f,
                press = 1f + rnd.gauss() * 0.04f,
                gap = (0.1f + rnd.gauss() * 0.02f).coerceAtLeast(0.04f),
            )
        }

        var baseline = layout.baseline
        val right = layout.x + layout.width
        var x = layout.x
        var drift = 0f
        var slope = 0f

        fun newLine() {
            baseline += layout.lineHeight
            x = layout.x
            drift = 0f
            slope = rnd.gauss() * 0.005f
        }

        fun emit(p: Piece) {
            for (stroke in p.glyph.strokes) {
                val n = stroke.size / InkStroke.STRIDE
                if (n == 0) continue
                val pts = FloatArray(n * InkStroke.STRIDE)
                for (j in 0 until n) {
                    val o = j * InkStroke.STRIDE
                    val gx = stroke[o]
                    val gy = stroke[o + 1]
                    // Deformazione lenta e morbida: la forma resta la stessa, ma non è mai una fotocopia.
                    val wx = gx + p.warp * sin(gy * 3.1f + p.ph1)
                    val wy = gy + p.warp * sin(gx * 2.7f + p.ph2)
                    val sx = (wx - wy * p.shear) * p.k * p.s
                    val sy = wy * p.k * p.s
                    val px = x + sx * cap
                    val py = baseline + drift + (px - layout.x) * slope + sy * cap
                    pts[o] = px
                    pts[o + 1] = py
                    pts[o + 2] = stroke[o + 2]
                    val pr = stroke[o + 3]
                    pts[o + 3] = if (pr < 0f) -1f else (pr * p.press).coerceIn(0.02f, 1f)
                    minX = min(minX, px)
                    maxX = max(maxX, px)
                    minY = min(minY, py)
                    maxY = max(maxY, py)
                }
                out += pts
            }
            x += p.advance * cap
            drift = drift * 0.7f + rnd.gauss() * 0.02f * cap
        }

        slope = rnd.gauss() * 0.005f
        text.replace("\r", "").split('\n').forEachIndexed { li, para ->
            if (li > 0) newLine()
            val words = para.split(' ', '\t')
            for ((wi, word) in words.withIndex()) {
                if (wi > 0) x += (0.45f + rnd.gauss() * 0.05f) * cap
                if (word.isEmpty()) continue
                val pieces = word.map { c -> piece(c).also { if (it == null) missing += c } }
                val wordWidth = pieces.sumOf { (it?.advance ?: 0.5f).toDouble() }.toFloat() * cap
                if (x > layout.x && x + wordWidth > right) newLine()
                val tooLong = wordWidth > layout.width
                for (p in pieces) {
                    val adv = (p?.advance ?: 0.5f) * cap
                    // Una parola più lunga della riga si spezza dove serve.
                    if (tooLong && x > layout.x && x + adv > right) newLine()
                    if (p != null) emit(p) else x += adv
                }
            }
        }
        if (out.isEmpty()) return Result(out, missing, layout.x, layout.baseline, layout.x, layout.baseline)
        return Result(out, missing, minX, minY, maxX, maxY)
    }

    /**
     * Da dove partire sulla pagina perché il testo cada nella parte visibile e, sulla carta a righe o
     * a quadretti, appoggi le lettere sulle righe stampate.
     */
    fun place(
        template: PaperTemplate?, pageW: Float, pageH: Float, visLeft: Float, visTop: Float, visRight: Float, cap: Float,
    ): Layout {
        var left = 15f * MM
        var first = 0f
        val step: Float? = when (template) {
            // Le stesse misure con cui PageRenderer disegna le righe (e il margine).
            PaperTemplate.LINES -> {
                left = 27f * MM
                first = 28f * MM
                8f * MM
            }
            PaperTemplate.CORNELL -> {
                left = 63f * MM
                first = 30f * MM
                8f * MM
            }
            PaperTemplate.GRID5, PaperTemplate.GRID4 -> {
                val g = if (template == PaperTemplate.GRID5) 5f * MM else 4f * MM
                first = (pageH % g) / 2
                val col = (pageW % g) / 2
                left = col + g * ceil((15f * MM - col) / g)
                g
            }
            else -> null
        }
        val x = max(left, visLeft + 8f * MM)
        val width = max(min(pageW, visRight) - 12f * MM - x, cap * 4)
        if (step == null) {
            return Layout(x, max(visTop + cap * 2.2f, 20f * MM), width, cap * 1.8f, cap)
        }
        val lineHeight = step * max(1f, ceil(cap * 1.6f / step))
        val baseline = first + step * max(0f, ceil((visTop + cap * 1.6f - first) / step))
        return Layout(x, baseline, width, lineHeight, cap)
    }
}
