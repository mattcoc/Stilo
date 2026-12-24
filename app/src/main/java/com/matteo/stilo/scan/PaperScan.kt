package com.matteo.stilo.scan

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Trova il foglio in una foto e ne ripulisce i colori. Lavora su pixel ARGB, senza librerie. */
object PaperScan {
    /** Tutta la foto, con un piccolo margine: da qui si parte quando il foglio non si distingue. */
    val WHOLE = floatArrayOf(0.02f, 0.02f, 0.98f, 0.02f, 0.98f, 0.98f, 0.02f, 0.98f)

    private fun lum(p: Int) = ((p shr 16 and 255) * 54 + (p shr 8 and 255) * 183 + (p and 255) * 19) shr 8

    /**
     * I quattro angoli del foglio, da quello in alto a sinistra in senso orario, come frazioni dei lati.
     * Il foglio è la zona chiara più grande, purché stacchi dal tavolo e sia più o meno un quadrilatero.
     */
    fun corners(px: IntArray, w: Int, h: Int): FloatArray {
        val gray = blur(IntArray(w * h) { lum(px[it]) }, w, h)
        val cut = threshold(gray) ?: return WHOLE.copyOf()
        val seen = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var best = 0
        var out: FloatArray? = null
        for (start in gray.indices) {
            if (seen[start] || gray[start] <= cut) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            // Gli angoli sono i punti estremi lungo le due diagonali.
            val low = intArrayOf(Int.MAX_VALUE, Int.MAX_VALUE)
            val high = intArrayOf(Int.MIN_VALUE, Int.MIN_VALUE)
            val at = IntArray(4)
            while (head < tail) {
                val i = queue[head++]
                val x = i % w
                val y = i / w
                val sum = x + y
                val dif = x - y
                if (sum < low[0]) { low[0] = sum; at[0] = i }
                if (dif > high[1]) { high[1] = dif; at[1] = i }
                if (sum > high[0]) { high[0] = sum; at[2] = i }
                if (dif < low[1]) { low[1] = dif; at[3] = i }
                for (n in intArrayOf(if (x > 0) i - 1 else i, if (x < w - 1) i + 1 else i, if (y > 0) i - w else i, if (y < h - 1) i + w else i)) {
                    if (!seen[n] && gray[n] > cut) {
                        seen[n] = true
                        queue[tail++] = n
                    }
                }
            }
            if (tail > best) {
                best = tail
                out = FloatArray(8) { k -> if (k % 2 == 0) (at[k / 2] % w + 0.5f) / w else (at[k / 2] / w + 0.5f) / h }
            }
        }
        val quad = out ?: return WHOLE.copyOf()
        val area = area(quad)
        val filled = best.toFloat() / (w * h)
        return if (area in 0.15f..0.97f && convex(quad) && filled / area in 0.7f..1.2f) quad else WHOLE.copyOf()
    }

    fun area(q: FloatArray): Float {
        var a = 0f
        for (i in 0..3) {
            val j = (i + 1) % 4
            a += q[i * 2] * q[j * 2 + 1] - q[j * 2] * q[i * 2 + 1]
        }
        return abs(a) / 2
    }

    fun convex(q: FloatArray): Boolean = (0..3).all { i ->
        val a = i * 2
        val b = (i + 1) % 4 * 2
        val c = (i + 2) % 4 * 2
        (q[b] - q[a]) * (q[c + 1] - q[b + 1]) - (q[b + 1] - q[a + 1]) * (q[c] - q[b]) > 1e-4f
    }

    private fun blur(g: IntArray, w: Int, h: Int) = IntArray(w * h) { i ->
        var sum = 0
        var n = 0
        for (y in max(0, i / w - 1)..min(h - 1, i / w + 1)) for (x in max(0, i % w - 1)..min(w - 1, i % w + 1)) {
            sum += g[y * w + x]
            n++
        }
        sum / n
    }

    /** Soglia di Otsu; null se chiaro e scuro si somigliano troppo per distinguere un foglio. */
    private fun threshold(g: IntArray): Int? {
        val hist = IntArray(256)
        g.forEach { hist[it]++ }
        val total = g.sumOf { it.toLong() }.toDouble()
        var below = 0
        var sum = 0.0
        var best = 0.0
        var cut = 0
        var gap = 0.0
        for (t in 0..254) {
            below += hist[t]
            sum += t.toDouble() * hist[t]
            if (below == 0 || below == g.size) continue
            val m0 = sum / below
            val m1 = (total - sum) / (g.size - below)
            val v = below.toDouble() * (g.size - below) * (m1 - m0) * (m1 - m0)
            if (v > best) {
                best = v
                cut = t
                gap = m1 - m0
            }
        }
        return cut.takeIf { gap > 35 }
    }

    /**
     * Toglie ombre e ingiallimento: ogni zona si divide per il colore della carta in quel punto, che
     * diventa bianca. Con [ink] resta solo il segno, in bianco e nero.
     */
    fun clean(px: IntArray, w: Int, h: Int, ink: Boolean) {
        val cell = max(8, max(w, h) / 48)
        val cw = (w + cell - 1) / cell
        val ch = (h + cell - 1) / cell
        val paper = Array(3) { FloatArray(cw * ch) }
        val hist = IntArray(256)
        for (c in 0..2) {
            val shift = 16 - c * 8
            for (cy in 0 until ch) for (cx in 0 until cw) {
                hist.fill(0)
                var n = 0
                for (y in cy * cell until min(h, (cy + 1) * cell) step 2) for (x in cx * cell until min(w, (cx + 1) * cell) step 2) {
                    hist[px[y * w + x] shr shift and 255]++
                    n++
                }
                var left = n / 5
                var v = 255
                while (v > 0 && left >= hist[v]) left -= hist[v--]
                paper[c][cy * cw + cx] = v.toFloat()
            }
            paper[c] = spread(paper[c], cw, ch)
        }
        val row = Array(3) { FloatArray(w) }
        for (y in 0 until h) {
            for (c in 0..2) sample(paper[c], cw, ch, cell, y, row[c])
            for (x in 0 until w) {
                val p = px[y * w + x]
                val r = (p shr 16 and 255) / row[0][x]
                val g = (p shr 8 and 255) / row[1][x]
                val b = (p and 255) / row[2][x]
                px[y * w + x] = if (ink) {
                    val v = level(r * 0.21f + g * 0.72f + b * 0.07f, 0.4f, 0.82f)
                    gray(v)
                } else {
                    0xFF000000.toInt() or (level(r, 0.1f, 0.92f) shl 16) or (level(g, 0.1f, 0.92f) shl 8) or level(b, 0.1f, 0.92f)
                }
            }
        }
    }

    private fun gray(v: Int) = 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v

    private fun level(v: Float, black: Float, white: Float) = ((v - black) / (white - black) * 255f).toInt().coerceIn(0, 255)

    /** Una zona tutta scura (una foto, un titolo pieno) prende il colore della carta che ha attorno. */
    private fun spread(a: FloatArray, w: Int, h: Int): FloatArray {
        val floor = a.sorted()[a.size / 2] * 0.55f
        var now = FloatArray(a.size) { i -> around(a, w, h, i) { it.max() } }
        repeat(2) {
            val from = now
            now = FloatArray(a.size) { i -> around(from, w, h, i) { it.average().toFloat() } }
        }
        return FloatArray(a.size) { max(max(now[it], floor), 24f) }
    }

    private inline fun around(a: FloatArray, w: Int, h: Int, i: Int, of: (List<Float>) -> Float): Float {
        val near = ArrayList<Float>(9)
        for (y in max(0, i / w - 1)..min(h - 1, i / w + 1)) for (x in max(0, i % w - 1)..min(w - 1, i % w + 1)) near += a[y * w + x]
        return of(near)
    }

    /** Colore della carta lungo la riga [y], sfumato tra i centri delle zone. */
    private fun sample(a: FloatArray, w: Int, h: Int, cell: Int, y: Int, out: FloatArray) {
        val fy = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, h - 1f)
        val y0 = fy.toInt()
        val y1 = min(h - 1, y0 + 1)
        val ky = fy - y0
        for (x in out.indices) {
            val fx = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, w - 1f)
            val x0 = fx.toInt()
            val x1 = min(w - 1, x0 + 1)
            val kx = fx - x0
            val top = a[y0 * w + x0] * (1 - kx) + a[y0 * w + x1] * kx
            val bottom = a[y1 * w + x0] * (1 - kx) + a[y1 * w + x1] * kx
            out[x] = top * (1 - ky) + bottom * ky
        }
    }
}
