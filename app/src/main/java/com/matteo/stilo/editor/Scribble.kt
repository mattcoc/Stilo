package com.matteo.stilo.editor

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Lo scarabocchio che cancella: un avanti e indietro fitto sopra qualcosa di già scritto. Meglio non
 * riconoscerlo che cancellare per sbaglio, quindi una "m" o il tratteggio dentro una figura non bastano.
 */
object Scribble {
    /** Un tratto della pagina: coppie x, y e se è una figura chiusa. */
    class Mark(val xy: FloatArray, val closed: Boolean)

    /** Quali [marks] sono coperti dallo scarabocchio [pen]; vuoto se non è uno scarabocchio. */
    fun targets(pen: FloatArray, marks: List<Mark>): List<Int> {
        if (marks.isEmpty() || !isScribble(pen)) return emptyList()
        val hull = hull(pen)
        val covered = marks.indices.filter { Geometry.insideFraction(marks[it].xy, marks[it].closed, hull) >= COVERED }
        val struck = covered.filter { length(marks[it].xy) >= DOT && crossings(pen, marks[it].xy) >= CROSSINGS }
        if (struck.isEmpty()) return emptyList()
        // Puntini, accenti e trattini della "t" spariscono solo insieme a qualcosa che è stato davvero barrato.
        val longest = struck.maxOf { length(marks[it].xy) }
        return covered.filter { it in struck || length(marks[it].xy) < max(DOT, longest) }
    }

    /** Almeno cinque passate lunghe e vicine tra loro, avanti e indietro lungo la stessa direzione. */
    fun isScribble(xy: FloatArray): Boolean {
        val n = xy.size / 2
        if (n < 8) return false
        // Direzione delle passate: media degli angoli raddoppiati, così andata e ritorno contano uguale.
        var sx = 0f
        var sy = 0f
        for (i in 1 until n) {
            val dx = xy[i * 2] - xy[i * 2 - 2]
            val dy = xy[i * 2 + 1] - xy[i * 2 - 1]
            val len = hypot(dx, dy)
            val a = 2 * atan2(dy, dx)
            sx += len * cos(a)
            sy += len * sin(a)
        }
        val dir = atan2(sy, sx) / 2
        val ca = cos(dir)
        val sa = sin(dir)
        val u = FloatArray(n) { xy[it * 2] * ca + xy[it * 2 + 1] * sa }
        val runs = runs(u)
        val longest = runs.maxOrNull() ?: return false
        val passes = runs.filter { it >= longest * 0.35f }.sorted()
        if (passes.size < PASSES) return false
        val swing = passes[passes.size / 2]
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (i in 0 until n) {
            val v = xy[i * 2 + 1] * ca - xy[i * 2] * sa
            lo = min(lo, v)
            hi = max(hi, v)
        }
        return swing >= SWING && swing * (passes.size - 1) >= DENSITY * (hi - lo)
    }

    /** Ampiezza di ogni passata: si cambia passata solo tornando indietro di un pezzo vero, non per un tremolio. */
    private fun runs(u: FloatArray): List<Float> {
        val turn = (u.max() - u.min()) * 0.12f
        val out = ArrayList<Float>()
        var start = u[0]
        var top = u[0]
        var sign = 0
        for (x in u) {
            if (sign == 0) {
                if (abs(x - start) > turn) {
                    sign = if (x > start) 1 else -1
                    top = x
                }
            } else if ((x - top) * sign > 0) {
                top = x
            } else if ((top - x) * sign > turn) {
                out += abs(top - start)
                start = top
                top = x
                sign = -sign
            }
        }
        out += abs(top - start)
        return out
    }

    private fun length(xy: FloatArray): Float {
        var l = 0f
        for (i in 1 until xy.size / 2) l += hypot(xy[i * 2] - xy[i * 2 - 2], xy[i * 2 + 1] - xy[i * 2 - 1])
        return l
    }

    private fun crossings(a: FloatArray, b: FloatArray): Int {
        var count = 0
        for (i in 1 until a.size / 2) {
            val ax = a[i * 2 - 2]
            val ay = a[i * 2 - 1]
            val bx = a[i * 2]
            val by = a[i * 2 + 1]
            for (j in 1 until b.size / 2) {
                if (cross(ax, ay, bx, by, b[j * 2 - 2], b[j * 2 - 1], b[j * 2], b[j * 2 + 1])) count++
            }
        }
        return count
    }

    private fun side(ax: Float, ay: Float, bx: Float, by: Float, x: Float, y: Float) = (bx - ax) * (y - ay) - (by - ay) * (x - ax)

    private fun cross(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, dx: Float, dy: Float) =
        (side(cx, cy, dx, dy, ax, ay) > 0) != (side(cx, cy, dx, dy, bx, by) > 0) &&
            (side(ax, ay, bx, by, cx, cy) > 0) != (side(ax, ay, bx, by, dx, dy) > 0)

    /** Contorno convesso dei punti, con l'algoritmo della catena monotona. */
    private fun hull(xy: FloatArray): FloatArray {
        val p = (0 until xy.size / 2).map { xy[it * 2] to xy[it * 2 + 1] }.sortedWith(compareBy({ it.first }, { it.second }))
        fun half(points: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
            val out = ArrayList<Pair<Float, Float>>()
            for (q in points) {
                while (out.size >= 2) {
                    val (ax, ay) = out[out.size - 2]
                    val (bx, by) = out[out.size - 1]
                    if (side(ax, ay, bx, by, q.first, q.second) > 0) break
                    out.removeAt(out.size - 1)
                }
                out += q
            }
            return out.dropLast(1)
        }
        val all = half(p) + half(p.asReversed())
        return FloatArray(all.size * 2) { if (it % 2 == 0) all[it / 2].first else all[it / 2].second }
    }

    private const val PASSES = 5
    /** Lunghezza minima delle passate, in punti: 4 mm. */
    private const val SWING = 11f
    /** Quanto le passate sono lunghe rispetto alla distanza tra una e l'altra. */
    private const val DENSITY = 3.4f
    private const val COVERED = 0.6f
    private const val CROSSINGS = 3
    private const val DOT = 5f
}
