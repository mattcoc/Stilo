package com.matteo.stilo.editor

import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.newItemId
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max

/** Calcoli geometrici per gomma e lazo. */
object Geometry {
    fun distToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val d = dx * dx + dy * dy
        val t = if (d < 1e-6f) 0f else (((px - ax) * dx + (py - ay) * dy) / d).coerceIn(0f, 1f)
        return hypot(px - ax - t * dx, py - ay - t * dy)
    }

    private fun cross(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float) =
        (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)

    private fun segmentDistance(
        ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, dx: Float, dy: Float,
    ): Float {
        val d1 = cross(cx, cy, dx, dy, ax, ay)
        val d2 = cross(cx, cy, dx, dy, bx, by)
        val d3 = cross(ax, ay, bx, by, cx, cy)
        val d4 = cross(ax, ay, bx, by, dx, dy)
        if (d1 * d2 < 0 && d3 * d4 < 0) return 0f
        return minOf(
            minOf(distToSegment(ax, ay, cx, cy, dx, dy), distToSegment(bx, by, cx, cy, dx, dy)),
            minOf(distToSegment(cx, cy, ax, ay, bx, by), distToSegment(dx, dy, ax, ay, bx, by)),
        )
    }

    /** Vero se il tratto passa entro [r] dal segmento percorso dalla gomma. */
    fun touches(s: InkStroke, ax: Float, ay: Float, bx: Float, by: Float, r: Float): Boolean {
        val reach = r + s.size / 2
        if (s.count == 1) return distToSegment(s.x(0), s.y(0), ax, ay, bx, by) < reach
        val last = if (s.closed) s.count else s.count - 1
        for (i in 0 until last) {
            val j = (i + 1) % s.count
            if (segmentDistance(s.x(i), s.y(i), s.x(j), s.y(j), ax, ay, bx, by) < reach) return true
        }
        return false
    }

    /**
     * Cancellazione precisa: restituisce i pezzi del tratto rimasti fuori dalla gomma, oppure null
     * se la gomma non lo ha toccato.
     */
    fun split(s: InkStroke, ax: Float, ay: Float, bx: Float, by: Float, r: Float): List<InkStroke>? {
        if (!touches(s, ax, ay, bx, by, r)) return null
        val reach = r + s.size / 4
        val stride = InkStroke.STRIDE
        val n = if (s.closed) s.count + 1 else s.count
        fun at(i: Int, k: Int) = s.points[(i % s.count) * stride + k]
        fun inside(x: Float, y: Float) = distToSegment(x, y, ax, ay, bx, by) < reach

        val runs = ArrayList<ArrayList<Float>>()
        var run: ArrayList<Float>? = null
        var cut = false
        fun put(x: Float, y: Float, t: Float, p: Float) {
            val target = run ?: ArrayList<Float>().also { run = it; runs += it }
            target += x; target += y; target += t; target += p
        }
        if (inside(at(0, 0), at(0, 1))) cut = true else put(at(0, 0), at(0, 1), at(0, 2), at(0, 3))
        val step = max(reach * 0.35f, 0.4f)
        for (i in 0 until n - 1) {
            val len = hypot(at(i + 1, 0) - at(i, 0), at(i + 1, 1) - at(i, 1))
            val parts = ceil(len / step).toInt().coerceIn(1, 400)
            for (k in 1..parts) {
                val f = k / parts.toFloat()
                val x = at(i, 0) + (at(i + 1, 0) - at(i, 0)) * f
                val y = at(i, 1) + (at(i + 1, 1) - at(i, 1)) * f
                val t = at(i, 2) + (at(i + 1, 2) - at(i, 2)) * f
                val p = at(i, 3) + (at(i + 1, 3) - at(i, 3)) * f
                if (inside(x, y)) {
                    if (run != null) {
                        // Ultimo campione ancora fuori: il taglio segue il bordo della gomma.
                        val g = (k - 1) / parts.toFloat()
                        if (k > 1) {
                            put(
                                at(i, 0) + (at(i + 1, 0) - at(i, 0)) * g, at(i, 1) + (at(i + 1, 1) - at(i, 1)) * g,
                                at(i, 2) + (at(i + 1, 2) - at(i, 2)) * g, at(i, 3) + (at(i + 1, 3) - at(i, 3)) * g,
                            )
                        }
                        run = null
                    }
                    cut = true
                } else if (k == parts || run == null) {
                    put(x, y, t, p)
                }
            }
        }
        if (!cut) return null
        // Figura chiusa: il pezzo finale e quello iniziale sono contigui.
        if (s.closed && runs.size > 1 && !inside(at(0, 0), at(0, 1))) {
            val tail = runs.removeAt(runs.size - 1)
            tail.addAll(runs[0].drop(stride))
            runs[0] = tail
        }
        return runs.mapNotNull { f ->
            val count = f.size / stride
            var len = 0f
            for (i in 1 until count) len += hypot(f[i * stride] - f[(i - 1) * stride], f[i * stride + 1] - f[(i - 1) * stride + 1])
            if (count < 2 || len < 0.6f) return@mapNotNull null
            val t0 = f[2]
            val pts = FloatArray(f.size) { if (it % stride == 2) max(0f, f[it] - t0) else f[it] }
            s.copy(id = newItemId(), points = pts, closed = false)
        }
    }

    /**
     * Quanta parte del tratto sta dentro [poly], misurata lungo la sua lunghezza e non contando i punti:
     * le forme hanno solo i vertici (una linea ne ha due), e un lazo che taglia un angolo le perdeva.
     */
    fun insideFraction(s: InkStroke, poly: FloatArray) = insideFraction(outline(s), s.closed, poly)

    /** Come sopra, per un contorno di coppie x, y; [closed] aggiunge il lato tra l'ultimo punto e il primo. */
    fun insideFraction(xy: FloatArray, closed: Boolean, poly: FloatArray): Float {
        val n = xy.size / 2
        if (n == 0) return 0f
        var total = 0f
        var inside = 0f
        val segments = if (closed && n > 2) n else n - 1
        for (k in 0 until segments) {
            val ax = xy[k * 2]
            val ay = xy[k * 2 + 1]
            val b = (k + 1) % n
            val bx = xy[b * 2]
            val by = xy[b * 2 + 1]
            val len = hypot(bx - ax, by - ay)
            if (len <= 0f) continue
            val steps = ceil(len / SAMPLE).toInt().coerceIn(1, 48)
            for (j in 0 until steps) {
                val t = (j + 0.5f) / steps
                if (contains(poly, ax + (bx - ax) * t, ay + (by - ay) * t)) inside += len / steps
            }
            total += len
        }
        if (total <= 0f) return if (contains(poly, xy[0], xy[1])) 1f else 0f
        return inside / total
    }

    /** Se il nastro [s] copre il punto. */
    fun covers(s: InkStroke, x: Float, y: Float): Boolean =
        if (s.closed) contains(outline(s), x, y) else distToSegment(x, y, s.x(0), s.y(0), s.x(1), s.y(1)) <= s.size / 2

    /** Il contorno di un tratto come coppie x, y. */
    fun outline(s: InkStroke) = FloatArray(s.count * 2) { if (it % 2 == 0) s.x(it / 2) else s.y(it / 2) }

    private const val SAMPLE = 6f

    /** Test punto-in-poligono; [poly] contiene coppie x, y. */
    fun contains(poly: FloatArray, x: Float, y: Float): Boolean {
        var inside = false
        val n = poly.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val yi = poly[i * 2 + 1]
            val yj = poly[j * 2 + 1]
            if ((yi > y) != (yj > y) && x < (poly[j * 2] - poly[i * 2]) * (y - yi) / (yj - yi) + poly[i * 2]) inside = !inside
            j = i
        }
        return inside
    }
}

/**
 * Riconosce la pressione forte che trasforma la penna in gomma: la pressione deve restare oltre
 * [threshold] per [needed] campioni di fila, così un picco isolato mentre si scrive non basta.
 */
class HardPress(private val threshold: Float, private val needed: Int = 3) {
    private var run = 0

    fun feed(p: Float): Boolean {
        run = if (p >= threshold) run + 1 else 0
        return run >= needed
    }

    companion object {
        fun isAnalog(p: Float) = p > 0.02f && p < 0.98f
    }
}
