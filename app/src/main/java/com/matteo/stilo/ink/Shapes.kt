package com.matteo.stilo.ink

import com.matteo.stilo.data.ShapeKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Una figura come sequenza di vertici (x, y alternati). */
class ShapeOutline(val xy: FloatArray, val closed: Boolean, val isLine: Boolean = false)

object Shapes {
    /** Costruisce la figura trascinata da (x0, y0) a (x1, y1). */
    fun drag(kind: ShapeKind, x0: Float, y0: Float, x1: Float, y1: Float, stroke: Float): ShapeOutline = when (kind) {
        ShapeKind.LINE -> {
            val (ex, ey) = snapAngle(x0, y0, x1, y1)
            ShapeOutline(floatArrayOf(x0, y0, ex, ey), closed = false, isLine = true)
        }
        ShapeKind.ARROW -> {
            val (ex, ey) = snapAngle(x0, y0, x1, y1)
            val a = atan2(ey - y0, ex - x0)
            val len = hypot(ex - x0, ey - y0)
            val head = min(max(8f, stroke * 4.5f), len * 0.45f)
            fun wing(s: Float) = floatArrayOf(ex - head * cos(a + s), ey - head * sin(a + s))
            val l = wing(0.5f)
            val r = wing(-0.5f)
            ShapeOutline(floatArrayOf(x0, y0, ex, ey, l[0], l[1], ex, ey, r[0], r[1]), closed = false)
        }
        ShapeKind.RECT -> ShapeOutline(floatArrayOf(x0, y0, x1, y0, x1, y1, x0, y1), closed = true)
        ShapeKind.TRIANGLE -> ShapeOutline(floatArrayOf((x0 + x1) / 2, y0, x1, y1, x0, y1), closed = true)
        ShapeKind.ELLIPSE -> ellipse((x0 + x1) / 2, (y0 + y1) / 2, abs(x1 - x0) / 2, abs(y1 - y0) / 2, 0f)
    }

    /** Aggancia una linea a orizzontale, verticale e diagonale quando è a meno di 3°. */
    fun snapAngle(x0: Float, y0: Float, x1: Float, y1: Float): Pair<Float, Float> {
        val a = atan2(y1 - y0, x1 - x0)
        val step = (PI / 4).toFloat()
        val near = (a / step).roundToInt() * step
        if (abs(a - near) > 0.052f) return x1 to y1
        val len = hypot(x1 - x0, y1 - y0)
        return (x0 + len * cos(near)) to (y0 + len * sin(near))
    }

    fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, angle: Float): ShapeOutline {
        val n = ((rx + ry) * 1.2f).toInt().coerceIn(48, 360)
        val xy = FloatArray(n * 2)
        val ca = cos(angle)
        val sa = sin(angle)
        for (i in 0 until n) {
            val t = 2 * PI.toFloat() * i / n
            val x = rx * cos(t)
            val y = ry * sin(t)
            xy[i * 2] = cx + x * ca - y * sa
            xy[i * 2 + 1] = cy + x * sa + y * ca
        }
        return ShapeOutline(xy, closed = true)
    }

    /**
     * Riconosce linea, triangolo, quadrilatero ed ellisse in un tratto a mano libera.
     * Restituisce null se il tratto non somiglia a nessuna di queste figure.
     */
    fun recognize(xy: FloatArray): ShapeOutline? {
        val pts = resample(xy, 72) ?: return null
        val n = pts.size / 2
        var length = 0f
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (i in 0 until n) {
            minX = min(minX, pts[i * 2]); maxX = max(maxX, pts[i * 2])
            minY = min(minY, pts[i * 2 + 1]); maxY = max(maxY, pts[i * 2 + 1])
            if (i > 0) length += hypot(pts[i * 2] - pts[i * 2 - 2], pts[i * 2 + 1] - pts[i * 2 - 1])
        }
        val diag = hypot(maxX - minX, maxY - minY)
        if (diag < 8f) return null

        val ex = pts[n * 2 - 2]
        val ey = pts[n * 2 - 1]
        val chord = hypot(ex - pts[0], ey - pts[1])
        if (chord > 0.85f * length) {
            val dev = (0 until n).maxOf { distToLine(pts[it * 2], pts[it * 2 + 1], pts[0], pts[1], ex, ey) }
            if (dev < 0.08f * chord) {
                val (sx, sy) = snapAngle(pts[0], pts[1], ex, ey)
                return ShapeOutline(floatArrayOf(pts[0], pts[1], sx, sy), closed = false, isLine = true)
            }
        }
        if (chord > 0.3f * diag) return null

        // Figura chiusa: prima si prova l'ellisse, poi i poligoni.
        val corners = corners(pts, 0.085f * diag, 0.16f * diag)
        val fit = fitEllipse(pts)
        val polygonal = corners.size / 2 in 3..4
        if (fit.error < (if (polygonal) 0.13f else 0.3f)) {
            var rx = fit.rx
            var ry = fit.ry
            if (abs(rx - ry) < 0.14f * max(rx, ry)) {
                rx = (rx + ry) / 2
                ry = rx
            }
            val step = (PI / 2).toFloat()
            val near = (fit.angle / step).roundToInt() * step
            val angle = if (abs(fit.angle - near) < 0.16f) near else fit.angle
            return ellipse(fit.cx, fit.cy, rx, ry, angle)
        }
        return when (corners.size / 2) {
            3 -> ShapeOutline(corners, closed = true)
            4 -> ShapeOutline(squareUp(corners), closed = true)
            else -> null
        }
    }

    private class EllipseFit(
        val cx: Float, val cy: Float, val rx: Float, val ry: Float, val angle: Float, val error: Float,
    )

    /** Assi principali dai momenti di secondo ordine, poi scarto medio dall'equazione dell'ellisse. */
    private fun fitEllipse(p: FloatArray): EllipseFit {
        val n = p.size / 2
        var cx = 0f
        var cy = 0f
        for (i in 0 until n) { cx += p[i * 2]; cy += p[i * 2 + 1] }
        cx /= n
        cy /= n
        var sxx = 0f
        var syy = 0f
        var sxy = 0f
        for (i in 0 until n) {
            val x = p[i * 2] - cx
            val y = p[i * 2 + 1] - cy
            sxx += x * x; syy += y * y; sxy += x * y
        }
        val angle = 0.5f * atan2(2 * sxy, sxx - syy)
        val ca = cos(angle)
        val sa = sin(angle)
        var a0 = Float.MAX_VALUE
        var a1 = -Float.MAX_VALUE
        var b0 = Float.MAX_VALUE
        var b1 = -Float.MAX_VALUE
        for (i in 0 until n) {
            val x = p[i * 2] - cx
            val y = p[i * 2 + 1] - cy
            val u = x * ca + y * sa
            val v = -x * sa + y * ca
            a0 = min(a0, u); a1 = max(a1, u); b0 = min(b0, v); b1 = max(b1, v)
        }
        val rx = max((a1 - a0) / 2, 0.5f)
        val ry = max((b1 - b0) / 2, 0.5f)
        val mu = (a0 + a1) / 2
        val mv = (b0 + b1) / 2
        var err = 0f
        for (i in 0 until n) {
            val x = p[i * 2] - cx
            val y = p[i * 2 + 1] - cy
            val u = (x * ca + y * sa - mu) / rx
            val v = (-x * sa + y * ca - mv) / ry
            err += abs(sqrt(u * u + v * v) - 1f)
        }
        return EllipseFit(cx + mu * ca - mv * sa, cy + mu * sa + mv * ca, rx, ry, angle, err / n * 1.6f)
    }

    /** Vertici di una curva chiusa: Douglas-Peucker, poi fusione dei vertici vicini o piatti. */
    private fun corners(p: FloatArray, eps: Float, merge: Float): FloatArray {
        val n = p.size / 2
        var far = 0
        var best = -1f
        for (i in 0 until n) {
            val d = hypot(p[i * 2] - p[0], p[i * 2 + 1] - p[1])
            if (d > best) { best = d; far = i }
        }
        val keep = sortedSetOf(0, far)
        fun split(a: Int, b: Int) {
            if (b - a < 2) return
            var idx = -1
            var dMax = eps
            for (i in a + 1 until b) {
                val d = distToLine(p[i * 2], p[i * 2 + 1], p[a * 2], p[a * 2 + 1], p[b * 2], p[b * 2 + 1])
                if (d > dMax) { dMax = d; idx = i }
            }
            if (idx >= 0) { keep += idx; split(a, idx); split(idx, b) }
        }
        split(0, far)
        split(far, n - 1)
        val v = keep.map { floatArrayOf(p[it * 2], p[it * 2 + 1]) }.toMutableList()
        var changed = true
        while (changed && v.size > 3) {
            changed = false
            for (i in v.indices) {
                val a = v[(i + v.size - 1) % v.size]
                val b = v[i]
                val c = v[(i + 1) % v.size]
                val tooClose = hypot(c[0] - b[0], c[1] - b[1]) < merge
                if (tooClose || turn(a, b, c) < 0.42f) {
                    if (tooClose) { c[0] = (b[0] + c[0]) / 2; c[1] = (b[1] + c[1]) / 2 }
                    v.removeAt(i)
                    changed = true
                    break
                }
            }
        }
        // Il punto di partenza può cadere a metà di un lato.
        if (v.size == 4 || v.size == 5) {
            val flat = v.indices.firstOrNull { turn(v[(it + v.size - 1) % v.size], v[it], v[(it + 1) % v.size]) < 0.42f }
            if (flat != null) v.removeAt(flat)
        }
        return FloatArray(v.size * 2) { v[it / 2][it % 2] }
    }

    /** Angolo di svolta in b, in radianti: 0 = si prosegue dritti. */
    private fun turn(a: FloatArray, b: FloatArray, c: FloatArray): Float {
        val ux = b[0] - a[0]
        val uy = b[1] - a[1]
        val vx = c[0] - b[0]
        val vy = c[1] - b[1]
        val d = hypot(ux, uy) * hypot(vx, vy)
        return if (d < 1e-4f) 0f else acos(((ux * vx + uy * vy) / d).coerceIn(-1f, 1f))
    }

    /** Se i quattro angoli sono quasi retti restituisce un rettangolo vero, raddrizzato se poco inclinato. */
    private fun squareUp(c: FloatArray): FloatArray {
        val v = List(4) { floatArrayOf(c[it * 2], c[it * 2 + 1]) }
        val rect = (0..3).all { abs(turn(v[(it + 3) % 4], v[it], v[(it + 1) % 4]) - PI.toFloat() / 2) < 0.38f }
        if (!rect) return c
        val angle = atan2(v[1][1] - v[0][1] + v[2][1] - v[3][1], v[1][0] - v[0][0] + v[2][0] - v[3][0])
        val step = (PI / 2).toFloat()
        val near = (angle / step).roundToInt() * step
        val a = if (abs(angle - near) < 0.16f) near else angle
        val cx = v.map { it[0] }.average().toFloat()
        val cy = v.map { it[1] }.average().toFloat()
        val ca = cos(a)
        val sa = sin(a)
        val hu = v.map { abs((it[0] - cx) * ca + (it[1] - cy) * sa) }.average().toFloat()
        val hv = v.map { abs(-(it[0] - cx) * sa + (it[1] - cy) * ca) }.average().toFloat()
        val signs = arrayOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)
        return FloatArray(8) {
            val (su, sv) = signs[it / 2]
            if (it % 2 == 0) cx + su * hu * ca - sv * hv * sa else cy + su * hu * sa + sv * hv * ca
        }
    }

    private fun distToLine(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val len = hypot(bx - ax, by - ay)
        return if (len < 1e-3f) hypot(px - ax, py - ay)
        else abs((bx - ax) * (ay - py) - (ax - px) * (by - ay)) / len
    }

    private fun resample(xy: FloatArray, count: Int): FloatArray? {
        val n = xy.size / 2
        if (n < 3) return null
        val acc = FloatArray(n)
        for (i in 1 until n) acc[i] = acc[i - 1] + hypot(xy[i * 2] - xy[i * 2 - 2], xy[i * 2 + 1] - xy[i * 2 - 1])
        if (acc[n - 1] < 1f) return null
        val out = FloatArray(count * 2)
        var j = 0
        for (i in 0 until count) {
            val d = acc[n - 1] * i / (count - 1)
            while (j < n - 2 && acc[j + 1] < d) j++
            val span = acc[j + 1] - acc[j]
            val t = if (span <= 0f) 0f else ((d - acc[j]) / span).coerceIn(0f, 1f)
            out[i * 2] = xy[j * 2] + (xy[j * 2 + 2] - xy[j * 2]) * t
            out[i * 2 + 1] = xy[j * 2 + 1] + (xy[j * 2 + 3] - xy[j * 2 + 1]) * t
        }
        return out
    }
}
