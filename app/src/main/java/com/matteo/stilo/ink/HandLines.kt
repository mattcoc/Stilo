package com.matteo.stilo.ink

import com.matteo.stilo.data.InkStroke
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Trova le righe e le parole in una pagina di appunti, e ne misura altezza e linea di base. */
object HandLines {
    private const val S = InkStroke.STRIDE

    class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
        val w: Float get() = r - l
        val h: Float get() = b - t
    }

    /** I tratti di una riga, nell'ordine in cui sono stati scritti. */
    class Line(val strokes: List<FloatArray>, val height: Float)

    class Word(val strokes: List<FloatArray>, val box: Box, val spaceAfter: Float)

    /** Linea di base y = [base] + [slope]·x e altezza della x [xh], in unità di pagina. */
    class Measure(val base: Float, val slope: Float, val xh: Float) {
        fun at(x: Float) = base + slope * x
    }

    /** Un'altezza nota: la cima (o il fondo, se [k] è negativo) sta a [k] volte la x dalla linea di base. */
    class Mark(val x: Float, val y: Float, val k: Float)

    fun box(p: FloatArray): Box {
        var l = Float.MAX_VALUE
        var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        for (i in 0 until p.size / S) {
            l = min(l, p[i * S]); r = max(r, p[i * S])
            t = min(t, p[i * S + 1]); b = max(b, p[i * S + 1])
        }
        return Box(l, t, r, b)
    }

    private fun gap(a: Box, b: Box) = max(0f, max(b.l - a.r, a.l - b.r))

    fun lines(strokes: List<FloatArray>): List<Line> {
        val boxes = strokes.map(::box)
        val heights = boxes.map { it.h }.filter { it > 2f }.sorted()
        if (heights.isEmpty()) return emptyList()
        val h = heights[heights.size / 2]
        // Sottolineature, cornici e disegni non sono parole.
        val text = strokes.indices.filter { boxes[it].h < h * 5 && !(boxes[it].w > h * 5 && boxes[it].h < h * 0.5f) }
        val (core, small) = text.partition { boxes[it].h >= h * 0.4f }
        val lines = ArrayList<MutableList<Int>>()

        fun band(line: List<Int>, b: Box): Pair<Float, Float> {
            val near = line.sortedBy { gap(boxes[it], b) + abs(boxes[it].l - b.l) * 0.01f }.take(3)
            return near.map { boxes[it].t }.average().toFloat() to near.map { boxes[it].b }.average().toFloat()
        }

        for (i in core) {
            val b = boxes[i]
            var best: MutableList<Int>? = null
            var score = 0.35f
            for (line in lines) {
                if (line.minOf { gap(boxes[it], b) } > h * 7) continue
                val (t, e) = band(line, b)
                val over = (min(e, b.b) - max(t, b.t)) / min(e - t, b.h).coerceAtLeast(0.1f)
                if (over > score) {
                    score = over
                    best = line
                }
            }
            if (best != null) best += i else lines += mutableListOf(i)
        }
        for (i in small) {
            val b = boxes[i]
            val line = lines.minByOrNull { line ->
                val (t, e) = band(line, b)
                max(0f, max(t - b.b, b.t - e)) + line.minOf { gap(boxes[it], b) } * 0.5f
            } ?: continue
            val (t, e) = band(line, b)
            if (max(0f, max(t - b.b, b.t - e)) < h * 1.2f && line.minOf { gap(boxes[it], b) } < h * 3) line += i
        }
        return lines.map { line -> Line(line.sorted().map { strokes[it] }, h) }
    }

    /**
     * Divide la riga in [count] parole tagliando negli spazi più larghi; null se gli spazi non bastano.
     * Con [dashes] anche i segni bassi e larghi, come frecce e trattini, contano come parole.
     */
    fun words(line: Line, count: Int, dashes: Boolean = false): List<Word>? {
        if (count < 1) return null
        val boxes = line.strokes.map(::box)
        val order = line.strokes.indices.sortedBy { boxes[it].l }
        val core = order.filter { boxes[it].h >= line.height * 0.4f || dashes && boxes[it].w >= line.height * 0.6f }.ifEmpty { order }
        val edges = ArrayList<Pair<Float, Float>>()
        var right = boxes[core.first()].r
        for (i in core.drop(1)) {
            if (boxes[i].l > right) edges += right to boxes[i].l
            right = max(right, boxes[i].r)
        }
        if (edges.size < count - 1) return null
        val cuts = edges.sortedByDescending { it.second - it.first }.take(count - 1).sortedBy { it.first }
        val groups = List(count) { ArrayList<Int>() }
        for (i in line.strokes.indices) {
            val c = (boxes[i].l + boxes[i].r) / 2
            groups[cuts.count { c > (it.first + it.second) / 2 }] += i
        }
        if (groups.any { it.isEmpty() }) return null
        return groups.mapIndexed { k, g ->
            val b = g.map { boxes[it] }
            Word(
                g.map { line.strokes[it] },
                Box(b.minOf { it.l }, b.minOf { it.t }, b.maxOf { it.r }, b.maxOf { it.b }),
                cuts.getOrNull(k)?.let { it.second - it.first } ?: -1f,
            )
        }
    }

    /** Ciò che si sa di una parola dal suo testo: quanto sale e quanto scende. */
    fun marks(text: String, box: Box): List<Mark> {
        val x = (box.l + box.r) / 2
        val up = when {
            text.any { it.isUpperCase() || it.isDigit() || it in "bdfhkl" } -> 1.75f
            text.any { it == 't' || HandSplit.hasMark(it) } -> 1.5f
            else -> 1f
        }
        val down = if (text.any { it in "gjpqy" }) -0.7f else 0f
        return listOf(Mark(x, box.t, up), Mark(x, box.b, down))
    }

    /** Linea di base e altezza della x che spiegano meglio i [marks], ignorando quelli fuori posto. */
    fun measure(marks: List<Mark>): Measure? {
        if (marks.size < 2) return null
        val spread = marks.maxOf { it.x } - marks.minOf { it.x }
        val tilt = marks.size >= 6 && spread > 60f
        val mx = marks.map { it.x }.average()
        var weights = DoubleArray(marks.size) { 1.0 }
        var out: DoubleArray? = null
        repeat(5) {
            // Minimi quadrati pesati su y = base + pendenza·(x - mx) - xh·k
            val a = Array(3) { DoubleArray(4) }
            for ((i, m) in marks.withIndex()) {
                val row = doubleArrayOf(1.0, if (tilt) m.x - mx else 0.0, -m.k.toDouble())
                for (r in 0..2) {
                    for (c in 0..2) a[r][c] += weights[i] * row[r] * row[c]
                    a[r][3] += weights[i] * row[r] * m.y
                }
            }
            a[1][1] += 1e-3
            a[2][2] += 1e-6
            val s = solve(a) ?: return@repeat
            out = s
            val res = marks.map { abs(it.y - (s[0] + s[1] * (it.x - mx) - s[2] * it.k)) }
            val scale = max(res.sorted()[res.size / 2], 0.15)
            weights = DoubleArray(marks.size) { 1.0 / (1.0 + (res[it] / (2 * scale)).let { v -> v * v }) }
        }
        val s = out ?: return null
        if (s[2] < 0.5 || abs(s[1]) > 0.35) return null
        return Measure((s[0] - s[1] * mx).toFloat(), s[1].toFloat(), s[2].toFloat())
    }

    private fun solve(a: Array<DoubleArray>): DoubleArray? {
        val n = a.size
        for (c in 0 until n) {
            val p = (c until n).maxBy { abs(a[it][c]) }
            if (abs(a[p][c]) < 1e-9) return null
            val t = a[p]; a[p] = a[c]; a[c] = t
            for (r in 0 until n) if (r != c) {
                val f = a[r][c] / a[c][c]
                for (k in c..n) a[r][k] -= f * a[c][k]
            }
        }
        return DoubleArray(n) { a[it][n] / a[it][it] }
    }
}
