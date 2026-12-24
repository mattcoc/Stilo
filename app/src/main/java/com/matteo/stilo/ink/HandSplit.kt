package com.matteo.stilo.ink

import com.matteo.stilo.data.InkStroke
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Forme tipiche di ogni lettera per chi scrive, ricavate dalle parole già divise. Servono a dividere
 * meglio le successive: più note ci sono, più la divisione è precisa.
 */
class HandShapes(private val byChar: Map<Char, List<FloatArray>>) {
    fun distance(c: Char, shape: FloatArray): Float? =
        byChar[c]?.minOfOrNull { distance(it, shape) }

    companion object {
        const val SAMPLES = 28
        private const val KEEP = 6
        private const val LOOK = 40

        fun distance(a: FloatArray, b: FloatArray): Float {
            var sum = 0f
            for (i in 0 until SAMPLES) sum += hypot(a[i * 2] - b[i * 2], a[i * 2 + 1] - b[i * 2 + 1])
            return sum / SAMPLES
        }

        /**
         * Tiene le forme più ripetute: una lettera divisa male somiglia a poche altre e resta fuori.
         */
        fun learn(samples: Map<Char, List<FloatArray>>): HandShapes = HandShapes(
            samples.mapValues { (_, all) ->
                val list = all.takeLast(LOOK)
                if (list.size <= 2) return@mapValues list
                val near = min(4, list.size - 1)
                list.map { s -> s to list.map { distance(s, it) }.sorted().subList(1, near + 1).average() }
                    .sortedBy { it.second }.take(max(2, min(KEEP, list.size / 2))).map { it.first }
            },
        )
    }
}

/**
 * Divide una parola scritta a mano nelle sue lettere, sapendo già che cosa c'è scritto. Funziona sia
 * con le lettere staccate sia con il corsivo: cerca i punti in cui conviene tagliare l'inchiostro
 * perché ogni pezzo somigli alla lettera attesa. Puntini, accenti e trattini della t, che spesso si
 * scrivono alla fine, si assegnano dopo alla lettera giusta.
 */
object HandSplit {
    private const val S = InkStroke.STRIDE

    class Split(
        /** Per ogni tratto e per ogni suo punto, l'indice della lettera a cui appartiene. */
        val owner: List<IntArray>,
        /** Quanto ogni lettera è lontana da ciò che ci si aspetta: 0 è perfetta. */
        val cost: FloatArray,
        /** Forma normalizzata di ogni lettera, per [HandShapes]. */
        val shapes: List<FloatArray?>,
        /** Estremi verticali del corpo di ogni lettera, in unità della x e rispetto alla linea di base. */
        val tops: FloatArray,
        val bottoms: FloatArray,
    )

    private class Prior(val w: Float, val top: Float, val bottom: Float, val len: Float)

    private const val TALL = 1.75f
    private const val DEEP = 0.7f

    /** I tratti di una stessa lettera quasi si toccano; tra lettere diverse c'è più spazio. */
    private const val TOUCH = 0.18f
    /** Puntini e trattini volano via, ma non più di così. */
    private const val MARK_REACH = 1.2f
    /** Un pezzo di tratto più corto di così non è una lettera: è la punta di quella accanto. */
    private const val CRUMB = 0.15f

    private val priors: Map<Char, Prior> = HashMap<Char, Prior>().apply {
        fun x(c: Char, w: Float, len: Float) = put(c, Prior(w, 1f, 0f, len))
        fun tall(c: Char, w: Float, len: Float) = put(c, Prior(w, TALL, 0f, len))
        fun deep(c: Char, w: Float, len: Float) = put(c, Prior(w, 1f, DEEP, len))
        x('a', 0.95f, 3.7f); x('c', 0.75f, 2.2f); x('e', 0.8f, 2.9f); x('i', 0.3f, 1.2f); x('m', 1.7f, 4.6f)
        x('n', 1.05f, 2.9f); x('o', 0.85f, 2.8f); x('r', 0.75f, 2f); x('s', 0.65f, 2.1f); x('u', 0.95f, 2.8f)
        x('v', 0.9f, 2.1f); x('w', 1.45f, 3.6f); x('x', 0.95f, 2.6f); x('z', 0.9f, 2.7f)
        tall('b', 0.85f, 4.1f); tall('d', 1f, 4.3f); tall('f', 0.6f, 2.8f); tall('h', 0.95f, 3.6f)
        tall('k', 0.9f, 3.6f); tall('l', 0.35f, 2.1f)
        put('t', Prior(0.5f, 1.5f, 0f, 1.9f))
        deep('g', 0.95f, 4.9f); deep('p', 0.95f, 4.2f); deep('q', 0.9f, 4.3f); deep('y', 0.95f, 3.7f)
        put('j', Prior(0.6f, 1f, DEEP, 2.1f))
        val caps = "A1.3 B1.0 C1.1 D1.2 E1.0 F.9 G1.2 H1.2 I.3 J.8 K1.2 L.9 M1.5 N1.25 O1.3 P1.05 Q1.3 R1.15 S1.0 T1.3 U1.2 V1.3 W1.8 X1.3 Y1.3 Z1.0"
        val caplen = "A3.6 B4.6 C3.3 D4.4 E3.9 F2.8 G4.1 H3.8 I1.5 J2.3 K3.6 L2.5 M5 N4.2 O4.4 P3.7 Q5 R4.1 S3.5 T2.8 U3.5 V3 W4.8 X3.7 Y2.8 Z3.8"
        val len = caplen.split(' ').associate { it[0] to it.substring(1).toFloat() }
        for (e in caps.split(' ')) put(e[0], Prior(e.substring(1).toFloat(), 1.6f, 0f, len.getValue(e[0])))
        put('.', Prior(0.1f, 0.12f, 0f, 0.1f)); put(',', Prior(0.2f, 0.12f, 0.3f, 0.45f))
        put(':', Prior(0.1f, 0.7f, 0f, 0.2f)); put(';', Prior(0.2f, 0.7f, 0.3f, 0.5f))
        put('!', Prior(0.15f, 1.7f, 0f, 1.4f)); put('?', Prior(0.65f, 1.7f, 0f, 2f))
        put('\'', Prior(0.12f, 1.8f, -1.3f, 0.5f)); put('-', Prior(0.6f, 0.55f, -0.45f, 0.6f))
        for (d in '0'..'9') put(d, Prior(if (d == '1') 0.6f else 0.95f, 1.5f, 0f, if (d == '1') 2f else 3.5f))
    }

    /** Lettera senza segni sopra: è la forma del corpo. */
    fun plain(c: Char): Char = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first()

    fun hasMark(c: Char): Boolean = c == 'i' || c == 'j' || Normalizer.normalize(c.toString(), Normalizer.Form.NFD).length > 1

    /** Un carattere di cui si conosce la forma attesa. */
    fun knows(c: Char): Boolean = c.isLetter() || plain(c) in priors

    private fun hasBar(c: Char) = c == 't' || c == 'f'

    /** Lettere che arrivano esattamente all'altezza della x: danno la misura della scrittura. */
    fun isXHeight(c: Char): Boolean = plain(c) in "aceimnorsuvwxz"
    fun sitsOnBaseline(c: Char): Boolean = plain(c).let { it in priors && it !in "gjpqyfQJ" }

    private fun cap(v: Float) = min(v, 9f)

    /** Puntino o accento, sopra il corpo della lettera. */
    private fun isDot(b: HandLines.Box) = max(b.w, b.h) < 0.65f && b.b < -0.95f

    /** Trattino della t e della f. */
    private fun isBar(b: HandLines.Box) = b.h < 0.45f && b.w > 0.2f && b.w > b.h * 1.4f && (b.t + b.b) / 2 in -1.6f..-0.6f

    /**
     * Se i [parts], in unità della x, sono solo la lettera [c]. [split] dà ogni tratto a qualcuno: quando la
     * lettura salta un segno (i due punti in fondo, una i), quel segno finisce nella lettera accanto. Lo si
     * riconosce perché è staccato dal resto, oppure perché i puntini o i trattini sono troppi.
     */
    fun isClean(c: Char, parts: List<FloatArray>): Boolean {
        if (parts.size < 2 || !c.isLetterOrDigit() || plain(c) !in priors) return true
        val accented = hasMark(c) && c !in "ij"
        val (marks, body) = parts.partition { p ->
            val b = HandLines.box(p)
            hasMark(c) && isDot(b) || hasBar(c) && isBar(b) || accented && b.t > 0f && b.h < 0.65f
        }
        if (marks.size > (if (accented) 2 else 1)) return false
        val far = body.drop(1).toMutableList()
        val near = ArrayDeque(body.take(1))
        while (near.isNotEmpty()) {
            val p = near.removeFirst()
            val touching = far.filter { gap(p, it) < TOUCH }
            far.removeAll(touching)
            near += touching
        }
        return far.isEmpty() && marks.all { m -> body.any { gap(m, it) < MARK_REACH } }
    }

    /** Distanza minima tra due tratti. */
    private fun gap(a: FloatArray, b: FloatArray): Float = min(reach(a, b), reach(b, a))

    /** Distanza minima dai punti di [a] ai segmenti di [b]. */
    private fun reach(a: FloatArray, b: FloatArray): Float {
        var best = Float.MAX_VALUE
        for (i in a.indices step S) for (j in b.indices step S) {
            val k = if (j + S < b.size) j + S else j
            val dx = b[k] - b[j]
            val dy = b[k + 1] - b[j + 1]
            val px = a[i] - b[j]
            val py = a[i + 1] - b[j + 1]
            val d = dx * dx + dy * dy
            val u = if (d == 0f) 0f else ((px * dx + py * dy) / d).coerceIn(0f, 1f)
            best = min(best, hypot(px - u * dx, py - u * dy))
        }
        return best
    }

    private class Marks(val stroke: Int, val cx: Float, val left: Float, val right: Float, val bar: Boolean, val dot: Boolean)

    /**
     * [xh] è l'altezza della x e [baseline] la linea di base, nelle unità dei [strokes].
     * Restituisce null se l'inchiostro non basta per tutte le lettere di [text].
     */
    fun split(strokes: List<FloatArray>, text: String, xh: Float, baseline: Float, shapes: HandShapes? = null): Split? {
        val n = text.length
        if (n == 0 || strokes.isEmpty() || xh <= 0f) return null

        // Punti a distanza regolare lungo l'inchiostro, in unità della x.
        val step = 0.07f
        val sx = ArrayList<FloatArray>()
        val sy = ArrayList<FloatArray>()
        val at = ArrayList<IntArray>()
        for (s in strokes) {
            val m = s.size / S
            val xs = ArrayList<Float>()
            val ys = ArrayList<Float>()
            val ix = ArrayList<Int>()
            for (i in 0 until m) {
                val x = s[i * S] / xh
                val y = (s[i * S + 1] - baseline) / xh
                if (xs.isEmpty()) {
                    xs += x; ys += y; ix += i
                    continue
                }
                val px = xs.last()
                val py = ys.last()
                val d = hypot(x - px, y - py)
                val k = (d / step).toInt()
                for (j in 1..k) {
                    val u = j * step / d
                    xs += px + (x - px) * u
                    ys += py + (y - py) * u
                    ix += i
                }
            }
            sx += xs.toFloatArray()
            sy += ys.toFloatArray()
            at += ix.toIntArray()
        }

        val wantsMark = text.any(::hasMark)
        val wantsBar = text.any(::hasBar)
        val marks = ArrayList<Marks>()
        val main = ArrayList<Int>()
        var right = -Float.MAX_VALUE
        var lastLeft = -Float.MAX_VALUE
        for (k in strokes.indices) {
            val l = sx[k].min()
            val r = sx[k].max()
            val t = sy[k].min()
            val box = HandLines.Box(l, t, r, sy[k].max())
            val cx = (l + r) / 2
            val small = wantsMark && isDot(box)
            val bar = wantsBar && isBar(box) && (l < right + 0.1f || main.isEmpty())
            // Il trattino della t attraversa un'asta che sale più in alto; sopra un puntino non c'è nulla.
            val dot = small && !(bar && strokes.indices.any { q -> q != k && sx[q].indices.any { sx[q][it] in l..r && sy[q][it] < t - 0.1f } })
            val back = main.isNotEmpty() && cx < lastLeft - 0.1f && r < right - 0.5f
            if (dot || bar || back) {
                marks += Marks(k, cx, l, r, bar, dot)
            } else {
                main += k
                right = max(right, r)
                lastLeft = l
            }
        }
        if (main.isEmpty()) return null

        val total = main.sumOf { sx[it].size }
        val x = FloatArray(total)
        val y = FloatArray(total)
        val strokeOf = IntArray(total)
        val pointOf = IntArray(total)
        var o = 0
        for (k in main) for (i in sx[k].indices) {
            x[o] = sx[k][i]
            y[o] = sy[k][i]
            strokeOf[o] = k
            pointOf[o] = at[k][i]
            o++
        }

        // Dove si può tagliare e quanto costa.
        val cuts = ArrayList<Int>()
        val cutCost = ArrayList<Float>()
        cuts += 0
        cutCost += 0f
        var maxRight = -Float.MAX_VALUE
        for (p in 1 until total) {
            maxRight = max(maxRight, x[p - 1])
            if (strokeOf[p] != strokeOf[p - 1]) {
                var l = Float.MAX_VALUE
                var q = p
                while (q < total && strokeOf[q] == strokeOf[p]) l = min(l, x[q++])
                cuts += p
                cutCost += min(2.5f, max(0f, maxRight - l - 0.2f) * 2f)
                continue
            }
            if (n == 1 || p % 2 != 0) continue
            val a = max(p - 2, 0).let { if (strokeOf[it] == strokeOf[p]) it else p - 1 }
            val b = min(p + 2, total - 1).let { if (strokeOf[it] == strokeOf[p]) it else p }
            val dx = x[b] - x[a]
            val d = hypot(dx, y[b] - y[a])
            if (d == 0f || dx / d < 0.25f) continue
            var over = 0
            var inside = false
            for (q in 0 until total) {
                val hit = abs(q - p) > 5 && abs(x[q] - x[p]) < 0.06f
                if (hit && !inside) over++
                inside = hit
            }
            val high = max(0f, -0.8f - y[p]) + max(0f, y[p] - 0.3f)
            val c = 0.45f + 1.1f * min(over, 3) + 1.5f * high
            if (c < 3.2f) {
                cuts += p
                cutCost += c
            }
        }
        cuts += total
        cutCost += 0f
        val m = cuts.size
        if (m - 1 < n) return null

        val best = Array(n + 1) { FloatArray(m) { Float.MAX_VALUE } }
        val from = Array(n + 1) { IntArray(m) { -1 } }
        best[0][0] = 0f
        val seg = Segment(x, y, strokeOf)
        for (a in 0 until m - 1) {
            if ((0 until n).none { best[it][a] < Float.MAX_VALUE }) continue
            seg.start(cuts[a])
            for (b in a + 1 until m) {
                seg.extend(cuts[b])
                if (seg.width > 3.6f || seg.length > 11f) break
                var shape: FloatArray? = null
                for (i in 0 until n) {
                    val before = best[i][a]
                    if (before == Float.MAX_VALUE) continue
                    if (i == n - 1 && b != m - 1) continue
                    if (i < n - 1 && b == m - 1) continue
                    val c = text[i]
                    var cost = priorCost(c, seg)
                    if (cost < 24f && shapes != null) {
                        val sh = shape ?: seg.shape().also { shape = it }
                        shapes.distance(plain(c), sh)?.let { cost = cost * 0.35f + cap(it * it / 0.04f) * 1.2f }
                    }
                    val sum = before + cost + cutCost[b]
                    if (sum < best[i + 1][b]) {
                        best[i + 1][b] = sum
                        from[i + 1][b] = a
                    }
                }
            }
        }
        if (best[n][m - 1] == Float.MAX_VALUE) return null

        val owner = strokes.map { IntArray(it.size / S) }
        val costs = FloatArray(n)
        val forms = arrayOfNulls<FloatArray>(n)
        val tops = FloatArray(n)
        val bottoms = FloatArray(n)
        val lefts = FloatArray(n)
        val rights = FloatArray(n)
        val sampleOwner = IntArray(total)
        var b = m - 1
        for (i in n downTo 1) {
            val a = from[i][b]
            for (p in cuts[a] until cuts[b]) sampleOwner[p] = i - 1
            seg.start(cuts[a])
            seg.extend(cuts[b])
            forms[i - 1] = seg.shape()
            costs[i - 1] = best[i][b] - best[i - 1][a]
            tops[i - 1] = seg.top
            bottoms[i - 1] = seg.bottom
            lefts[i - 1] = seg.left
            rights[i - 1] = seg.right
            b = a
        }

        // Dai punti regolari a quelli veri: ogni punto segue il primo campione che lo raggiunge.
        for (k in main) owner[k].fill(-1)
        for (p in 0 until total) {
            val own = owner[strokeOf[p]]
            if (own[pointOf[p]] < 0) own[pointOf[p]] = sampleOwner[p]
        }
        for (k in main) {
            val own = owner[k]
            var last = own.firstOrNull { it >= 0 } ?: 0
            for (i in own.indices) if (own[i] < 0) own[i] = last else last = own[i]
        }
        for (k in main) giveBack(strokes[k], owner[k], xh) { c -> main.sumOf { q -> owner[q].count { it == c } } }

        assign(marks.filter { it.dot }, text, lefts, rights, ::hasMark, owner)
        assign(marks.filter { it.bar && !it.dot }, text, lefts, rights, ::hasBar, owner)
        assign(marks.filter { !it.bar && !it.dot }, text, lefts, rights, { true }, owner)
        return Split(owner, costs, forms.toList(), tops, bottoms)
    }

    /**
     * Se il taglio cade quasi in fondo a un tratto, la sua punta passa alla lettera accanto e, riscritta da
     * sola, sembra un puntino: torna alla lettera da cui viene. [ink] conta i punti di una lettera, che non
     * deve restare vuota.
     */
    private fun giveBack(stroke: FloatArray, own: IntArray, xh: Float, ink: (Int) -> Int) {
        var a = 0
        while (a < own.size) {
            var b = a + 1
            var long = 0f
            while (b < own.size && own[b] == own[a]) {
                long += hypot(stroke[b * S] - stroke[b * S - S], stroke[b * S + 1] - stroke[b * S - S + 1])
                b++
            }
            val near = own.getOrNull(a - 1) ?: own.getOrNull(b)
            if (near != null && long < CRUMB * xh && ink(own[a]) > b - a) own.fill(near, a, b)
            a = b
        }
    }

    private fun assign(marks: List<Marks>, text: String, left: FloatArray, right: FloatArray, wants: (Char) -> Boolean, owner: List<IntArray>) {
        if (marks.isEmpty()) return
        val able = text.indices.filter { wants(text[it]) }.ifEmpty { text.indices.toList() }
        val sorted = marks.sortedBy { it.cx }
        sorted.forEachIndexed { k, mark ->
            val letter = if (able.size == marks.size) {
                able[k]
            } else {
                able.minBy { i -> max(0f, max(left[i] - mark.cx, mark.cx - right[i])) + abs((left[i] + right[i]) / 2 - mark.cx) * 0.3f }
            }
            owner[mark.stroke].fill(letter)
        }
    }

    private fun priorCost(c: Char, s: Segment): Float {
        val p = priors[plain(c)] ?: return if (s.width < 2f) 1.5f else 6f
        fun sq(v: Float) = cap(v * v)
        return 0.7f * sq((s.width - p.w) / (0.25f + 0.25f * p.w)) +
            sq((-s.top - p.top) / if (p.top > 1.2f) 0.45f else 0.25f) +
            sq((s.bottom - p.bottom) / if (p.bottom != 0f) 0.4f else 0.22f) +
            0.7f * sq(ln((s.length + 0.3f) / (p.len + 0.3f)) / 0.4f)
    }

    /** Un pezzo di inchiostro che si allunga un campione alla volta. */
    private class Segment(val x: FloatArray, val y: FloatArray, val strokeOf: IntArray) {
        private var from = 0
        private var to = 0
        var left = 0f; private set
        var right = 0f; private set
        var top = 0f; private set
        var bottom = 0f; private set
        var length = 0f; private set
        val width: Float get() = right - left

        fun start(p: Int) {
            from = p
            to = p
            left = Float.MAX_VALUE
            top = Float.MAX_VALUE
            right = -Float.MAX_VALUE
            bottom = -Float.MAX_VALUE
            length = 0f
        }

        fun extend(end: Int) {
            for (p in to until end) {
                left = min(left, x[p])
                right = max(right, x[p])
                top = min(top, y[p])
                bottom = max(bottom, y[p])
                if (p > from && strokeOf[p] == strokeOf[p - 1]) length += hypot(x[p] - x[p - 1], y[p] - y[p - 1])
            }
            to = end
        }

        fun shape(): FloatArray {
            val out = FloatArray(HandShapes.SAMPLES * 2)
            val n = to - from
            var mean = 0f
            for (i in 0 until HandShapes.SAMPLES) {
                val p = from + (i * (n - 1f) / (HandShapes.SAMPLES - 1)).toInt().coerceIn(0, n - 1)
                out[i * 2] = x[p]
                out[i * 2 + 1] = y[p]
                mean += x[p]
            }
            mean /= HandShapes.SAMPLES
            for (i in 0 until HandShapes.SAMPLES) out[i * 2] -= mean
            return out
        }
    }
}
