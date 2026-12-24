package com.matteo.stilo.ink

import com.matteo.stilo.data.HandStyle
import com.matteo.stilo.data.HandWord
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.MM
import com.matteo.stilo.data.PaperTemplate
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Scrive un testo con la calligrafia imparata dalle note. Usa pezzi veri, i più lunghi possibile:
 * parole intere se chi scrive le ha già scritte, altrimenti gruppi di lettere, così i collegamenti
 * del corsivo restano quelli della mano. Con lo stesso seed il risultato è identico: l'anteprima
 * coincide con ciò che si inserisce.
 */
class HandSynth(private val style: HandStyle) {
    /** Dove scrivere su una pagina, in punti. [xh] è l'altezza della x, [lines] quante righe ci stanno (0 se è piena). */
    class Layout(val x: Float, val baseline: Float, val width: Float, val lineHeight: Float, val xh: Float, val lines: Int)

    class Result(
        /** Per ogni pagina, i tratti pronti nel formato di [InkStroke.points]. */
        val pages: List<List<FloatArray>>,
        /** Caratteri mai visti nelle note: al loro posto resta uno spazio. */
        val missing: Set<Char>,
    )

    private class Chunk(val word: HandWord, val from: Int, val to: Int)

    /** Un pezzo già ritagliato: x = 0 è il bordo sinistro delle lettere. */
    private class Cut(
        val strokes: List<FloatArray>, val width: Float,
        /** Tratto che nel pezzo originale continuava nella lettera prima (o dopo); -1 se la penna si era alzata. */
        val entry: Int, val exit: Int,
        val gapBefore: Float?, val gapAfter: Float?,
    )

    private class Pick(val chunk: Chunk, val scale: Float, val accent: Char?, val cost: Float)

    private val index: Map<String, List<Chunk>> by lazy {
        val map = HashMap<String, MutableList<Chunk>>()
        val dirty = ArrayList<Chunk>()
        for (w in style.words) {
            val n = w.text.length
            fun cut(i: Int) = i == 0 || i == n || (w.sure[i - 1] && w.sure[i])
            val clean = BooleanArray(n) { HandSplit.isClean(w.text[it], w.inkOf(it)) }
            for (a in 0 until n) {
                if (!cut(a)) continue
                for (b in a + 1..n) {
                    if (!clean[b - 1]) {
                        // Una lettera con segni estranei rovina ogni pezzo che la contiene.
                        if (b - a == 1 && cut(b) && w.sure[a]) dirty += Chunk(w, a, b)
                        break
                    }
                    val whole = a == 0 && b == n
                    if (b - a > MAX_CHUNK && !whole) continue
                    if (!cut(b) || (b - a == 1 && !w.sure[a])) continue
                    map.getOrPut(w.text.substring(a, b)) { ArrayList() } += Chunk(w, a, b)
                }
            }
        }
        // Meglio una lettera sporca che un vuoto, ma solo se non ce n'è nessuna pulita.
        for (c in dirty) map.getOrPut(c.word.text.substring(c.from, c.to)) { arrayListOf(c) }
        if (map.isNotEmpty()) for ((c, w) in signs) if (c.toString() !in map) map[c.toString()] = arrayListOf(Chunk(w, 0, 1))
        map
    }

    private val cuts = HashMap<Chunk, Cut>()

    private fun cutOf(c: Chunk): Cut = cuts.getOrPut(c) {
        val w = c.word
        val range = c.from until c.to
        val strokes = ArrayList<FloatArray>()
        var entry = -1
        var exit = -1
        var left = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var before = -Float.MAX_VALUE
        var after = Float.MAX_VALUE
        w.strokes.forEachIndexed { k, s ->
            val own = w.owner[k]
            var i = 0
            while (i < own.size) {
                if (own[i] !in range) {
                    if (s[i * S + 1] > MARK_Y) {
                        if (own[i] == c.from - 1) before = max(before, s[i * S])
                        if (own[i] == c.to) after = min(after, s[i * S])
                    }
                    i++
                    continue
                }
                val a = i
                while (i < own.size && own[i] in range) i++
                if (a > 0 && own[a - 1] == c.from - 1) entry = strokes.size
                if (i < own.size && own[i] == c.to) exit = strokes.size
                val run = s.copyOfRange(a * S, i * S)
                val t0 = run[2]
                for (j in 0 until run.size / S) {
                    run[j * S + 2] -= t0
                    if (run[j * S + 1] > MARK_Y) {
                        left = min(left, run[j * S])
                        right = max(right, run[j * S])
                    }
                }
                strokes += run
            }
        }
        if (left > right) {
            val b = strokes.map(HandLines::box)
            left = b.minOf { it.l }
            right = b.maxOf { it.r }
        }
        for (s in strokes) for (j in 0 until s.size / S) s[j * S] -= left
        Cut(
            strokes, right - left, entry, exit,
            (left - before).takeIf { before > -Float.MAX_VALUE && entry < 0 }?.coerceIn(-0.3f, 0.4f),
            (after - right).takeIf { after < Float.MAX_VALUE && exit < 0 }?.coerceIn(-0.3f, 0.4f),
        )
    }

    /** Modi di scrivere [c] quando manca l'esempio esatto: altra forma, senza accento, segno equivalente. */
    private fun substitute(c: Char): Triple<String, Float, Char?>? {
        val sign = when (c) {
            '’', '‘', '`', '´' -> '\''
            '“', '”', '«', '»' -> '"'
            '–', '—', '−' -> '-'
            '…' -> '.'
            else -> null
        }
        if (sign != null) return if (index.containsKey(sign.toString())) Triple(sign.toString(), 1f, null) else substitute(sign)
        if (!c.isLetter()) return null
        val parts = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
        val accent = parts.getOrNull(1)
        if (accent != null && index.containsKey(parts.substring(0, 1))) return Triple(parts.substring(0, 1), 1f, accent)
        val base = parts[0]
        val other = if (base.isUpperCase()) base.lowercaseChar() else base.uppercaseChar()
        if (other != base && index.containsKey(other.toString())) {
            val scale = if (base.isLowerCase()) 0.62f else if (other in "bdfhklt") 1.05f else 1.5f
            return Triple(other.toString(), scale, accent)
        }
        return null
    }

    fun canWrite(c: Char): Boolean = c.isWhitespace() || index.containsKey(c.toString()) || substitute(c) != null

    /** Il modo meno spezzettato di comporre [word], con un po' di caso perché non sia sempre uguale. */
    private fun compose(word: String, rnd: Random): List<Pick> {
        val n = word.length
        val nodes = Array(n + 1) { ArrayList<Triple<Pick, Int, Float>>() }
        val back = HashMap<Pick, Pick?>()
        for (i in 0 until n) {
            if (i > 0 && nodes[i].isEmpty()) continue
            for (j in i + 1..n) {
                if (j - i > MAX_CHUNK && !(i == 0 && j == n)) continue
                val key = word.substring(i, j)
                val found = index[key]
                val picks = when {
                    found != null -> List(min(4, found.size)) { found[rnd.nextInt(found.size)] }.distinct().map { ch ->
                        val edge = (if (i == 0 && ch.from != 0) 0.35f else 0f) + if (j == n && ch.to != ch.word.text.length) 0.25f else 0f
                        Pick(ch, 1f, null, 1f + edge + rnd.nextFloat() * 0.4f)
                    }
                    j == i + 1 -> substitute(word[i])?.let { (k, scale, accent) ->
                        val list = index.getValue(k)
                        listOf(Pick(list[rnd.nextInt(list.size)], scale, accent, 2f))
                    }
                    else -> null
                } ?: continue
                for (p in picks) {
                    var best = Float.MAX_VALUE
                    var prev: Pick? = null
                    if (i == 0) best = 0f
                    for ((q, _, cost) in nodes[i]) {
                        val c = cost + joinCost(q, p)
                        if (c < best) {
                            best = c
                            prev = q
                        }
                    }
                    if (best == Float.MAX_VALUE) continue
                    back[p] = prev
                    nodes[j] += Triple(p, i, best + p.cost)
                }
            }
        }
        var at: Pick? = nodes[n].minByOrNull { it.third }?.first ?: return emptyList()
        val out = ArrayList<Pick>()
        while (at != null) {
            out += at
            at = back[at]
        }
        return out.asReversed()
    }

    private fun joinCost(a: Pick, b: Pick): Float {
        val x = cutOf(a.chunk)
        val y = cutOf(b.chunk)
        val open = x.exit >= 0
        if (open != y.entry >= 0) return 0.7f
        if (!open) return 0f
        val s = x.strokes[x.exit]
        return 0.9f * abs(s[s.size - S + 1] - y.strokes[y.entry][1])
    }

    private class Drawn(val strokes: ArrayList<FloatArray>, val width: Float)

    private fun draw(word: String, rnd: Random): Drawn {
        val picks = compose(word, rnd)
        val out = ArrayList<FloatArray>()
        var right = 0f
        var lastExit = -1
        var lastGap: Float? = null
        picks.forEachIndexed { k, p ->
            val cut = cutOf(p.chunk)
            val warp = 0.012f + rnd.nextFloat() * 0.012f
            val ph1 = rnd.nextFloat() * 6.283f
            val ph2 = rnd.nextFloat() * 6.283f
            val strokes = cut.strokes.map { s ->
                FloatArray(s.size).also { o ->
                    for (j in 0 until s.size / S) {
                        val a = j * S
                        o[a] = (s[a] + warp * sin(s[a + 1] * 3.1f + ph1)) * p.scale
                        o[a + 1] = (s[a + 1] + warp * sin(s[a] * 2.7f + ph2)) * p.scale
                        o[a + 2] = s[a + 2]
                        o[a + 3] = s[a + 3]
                    }
                }
            }.toMutableList()
            if (p.accent != null) {
                strokes.removeAll { HandLines.box(it).b < MARK_Y }
                accent(p.accent, cut.width * p.scale / 2, strokes.maxOfOrNull { -HandLines.box(it).t } ?: 1f)?.let(strokes::add)
            }
            val linked = k > 0 && lastExit >= 0 && cut.entry in strokes.indices
            val dx = when {
                k == 0 -> 0f
                linked -> out[lastExit].let { it[it.size - S] } + 0.03f - strokes[cut.entry][0]
                else -> {
                    val gaps = listOfNotNull(lastGap, cut.gapBefore)
                    right + (if (gaps.isEmpty()) DEFAULT_GAP else gaps.average().toFloat()) * (0.9f + rnd.nextFloat() * 0.2f)
                }
            }
            for (s in strokes) for (j in 0 until s.size / S) s[j * S] += dx
            val base = out.size
            var exitAt = if (cut.exit in strokes.indices) base + cut.exit else -1
            if (linked) {
                // Il tratto continua: la quota della nuova lettera si raccorda dolcemente a dove era la penna.
                val a = out[lastExit]
                val b = strokes[cut.entry]
                val dy = a[a.size - S + 1] - b[1]
                val t = a[a.size - S + 2] + 6f
                var run = 0f
                var px = b[0]
                var py = b[1]
                for (j in 0 until b.size / S) {
                    val o = j * S
                    run += hypot(b[o] - px, b[o + 1] - py)
                    px = b[o]
                    py = b[o + 1]
                    b[o + 1] += dy * exp(-run / 0.45f)
                    b[o + 2] += t
                }
                out[lastExit] = a + b
                strokes.forEachIndexed { i, s -> if (i != cut.entry) out += s }
                exitAt = when {
                    cut.exit < 0 -> -1
                    cut.exit == cut.entry -> lastExit
                    else -> base + cut.exit - if (cut.exit > cut.entry) 1 else 0
                }
            } else {
                out += strokes
            }
            right = max(right, dx + cut.width * p.scale)
            lastExit = exitAt
            lastGap = cut.gapAfter
        }
        if (out.isEmpty()) return Drawn(out, 0f)
        // Tra le parole conta tutto l'ingombro, come quando si sono misurati gli spazi veri: le aste
        // inclinate sporgono oltre il corpo della lettera.
        val boxes = out.map(HandLines::box)
        val left = boxes.minOf { it.l }
        for (s in out) for (j in 0 until s.size / S) s[j * S] -= left
        return Drawn(out, boxes.maxOf { it.r } - left)
    }

    private fun accent(mark: Char, x: Float, top: Float): FloatArray? {
        val up = when (mark) {
            '\u0300' -> true
            '\u0301' -> false
            else -> return null
        }
        val y = -max(1.2f, top + 0.2f)
        val a = if (up) -0.16f else 0.16f
        return floatArrayOf(x + a, y - 0.3f, 0f, 0.5f, x + a * 0.2f, y - 0.16f, 12f, 0.6f, x - a, y, 26f, 0.35f)
    }

    /** Scrive [text] a partire da [first]; se la pagina finisce continua su altre pagine fatte come [next]. */
    fun write(text: String, first: Layout, next: Layout, seed: Long): Result {
        val rnd = Random(seed)
        fun gauss() = (rnd.nextFloat() + rnd.nextFloat() + rnd.nextFloat() + rnd.nextFloat() - 2f) * 1.732f
        val pages = arrayListOf(ArrayList<FloatArray>())
        val missing = LinkedHashSet<Char>()
        var area = first
        if (first.lines < 1) {
            area = next
            pages += ArrayList<FloatArray>()
        }
        var line = 0
        var x = 0f
        var slope = gauss() * 0.004f

        fun newLine() {
            x = 0f
            slope = gauss() * 0.004f
            if (++line >= area.lines) {
                line = 0
                area = next
                pages += ArrayList<FloatArray>()
            }
        }

        fun place(d: Drawn) {
            val xh = area.xh * (1f + gauss() * 0.02f)
            val shear = gauss() * 0.02f
            val lift = gauss() * 0.04f * xh
            val base = area.baseline + line * area.lineHeight + lift
            for (s in d.strokes) {
                val o = s.copyOf()
                for (j in 0 until s.size / S) {
                    val a = j * S
                    val px = area.x + x + (s[a] - s[a + 1] * shear) * xh
                    o[a] = px
                    o[a + 1] = base + (px - area.x) * slope + s[a + 1] * xh
                }
                pages.last() += o
            }
            x += d.width * xh
        }

        text.replace("\r", "").trimEnd().split('\n').forEachIndexed { li, para ->
            if (li > 0) newLine()
            var pending = 0
            for (raw in para.split(' ', '\t')) {
                if (raw.isEmpty()) {
                    pending++
                    continue
                }
                val space = pending + if (x > 0f) 1 else 0
                pending = 0
                // I caratteri sconosciuti spezzano la parola e lasciano il loro posto vuoto.
                val parts = ArrayList<Drawn?>()
                val run = StringBuilder()
                fun flush() {
                    if (run.isNotEmpty()) parts += draw(run.toString(), rnd)
                    run.clear()
                }
                for (c in raw) {
                    if (canWrite(c)) run.append(c) else {
                        flush()
                        missing += c
                        parts += null
                    }
                }
                flush()
                val gap = space * style.space * (1f + gauss() * 0.1f) * area.xh
                val width = parts.sumOf { (it?.width ?: MISSING_WIDTH).toDouble() }.toFloat() * area.xh
                if (x > 0f && x + gap + width > area.width) newLine() else x += gap
                for ((i, p) in parts.withIndex()) {
                    if (p == null) {
                        x += MISSING_WIDTH * area.xh
                        continue
                    }
                    if (i > 0) x += DEFAULT_GAP * area.xh
                    if (p.width * area.xh > area.width) {
                        // Parola più lunga della riga: si spezza dove serve.
                        val per = max(1, (raw.length * area.width / (p.width * area.xh) * 0.9f).toInt())
                        raw.filter(::canWrite).chunked(per).forEachIndexed { q, piece ->
                            if (q > 0 || x > 0f) newLine()
                            place(draw(piece, rnd))
                        }
                    } else {
                        place(p)
                    }
                }
            }
        }
        return Result(pages, missing)
    }

    companion object {
        private const val S = InkStroke.STRIDE
        private const val MAX_CHUNK = 5
        private const val DEFAULT_GAP = 0.18f
        private const val MISSING_WIDTH = 0.8f
        /** Segni semplici, uguali per tutti: si usano finché non se ne trova uno vero nelle note. */
        private val signs: Map<Char, HandWord> = mapOf(
            '.' to ".04,-.08 .08,-.03",
            ',' to ".12,-.1 .12,.05 0,.28",
            ':' to ".1,-.72 .14,-.67/.04,-.08 .08,-.03",
            ';' to ".14,-.72 .18,-.67/.12,-.1 .12,.05 0,.28",
            '!' to ".2,-1.7 .08,-.45/.02,-.08 .06,-.03",
            '?' to "0,-1.35 .1,-1.62 .35,-1.7 .57,-1.5 .5,-1.2 .3,-.95 .22,-.7 .22,-.45/.18,-.08 .22,-.03",
            '\'' to ".1,-1.75 .02,-1.35",
            '"' to ".1,-1.75 .04,-1.35/.32,-1.75 .26,-1.35",
            '-' to "0,-.5 .5,-.54",
            '(' to ".35,-1.75 .1,-1.3 0,-.7 .06,-.1 .25,.3",
            ')' to "0,-1.75 .22,-1.3 .28,-.7 .2,-.1 -.05,.3",
            '/' to ".6,-1.75 0,.1",
        ).mapValues { (c, d) ->
            val strokes = d.split('/').map { s ->
                s.split(' ').flatMapIndexed { i, p -> p.split(',').map { it.toFloat() } + listOf(i * 14f, 0.5f) }.toFloatArray()
            }
            HandWord(c.toString(), strokes, strokes.map { IntArray(it.size / S) }, booleanArrayOf(true), "", 1f, -1f)
        }
        /** Sopra questa quota ci sono solo puntini e accenti. */
        private const val MARK_Y = -1.05f

        /**
         * Dove scrivere sulla pagina a partire da [visTop], con lettere alte [xh]. Sulla carta a righe o
         * a quadretti la linea di base coincide con le righe stampate. In un foglio senza margini si parte da
         * [from] e [pageW] è quanto spazio c'è da lì.
         */
        fun place(template: PaperTemplate?, pageW: Float, pageH: Float, visTop: Float, xh: Float, from: Float? = null): Layout {
            var left = if (from != null) 0f else 15f * MM
            var firstRow = 0f
            var bottom = pageH - 12f * MM
            val step: Float? = when (template) {
                // Le stesse misure con cui PageRenderer disegna le righe e il margine.
                PaperTemplate.LINES -> if (from != null) {
                    firstRow = 4f * MM
                    8f * MM
                } else {
                    left = 27f * MM
                    firstRow = 28f * MM
                    8f * MM
                }
                PaperTemplate.CORNELL -> {
                    left = 63f * MM
                    firstRow = 30f * MM
                    bottom = pageH - 54f * MM
                    8f * MM
                }
                PaperTemplate.GRID5, PaperTemplate.GRID4 -> {
                    val g = if (template == PaperTemplate.GRID5) 5f * MM else 4f * MM
                    firstRow = if (from != null) 0f else (pageH % g) / 2
                    val col = (pageW % g) / 2
                    left = if (from != null) g * ceil(from / g) else col + g * ceil((15f * MM - col) / g)
                    g
                }
                else -> null
            }
            if (from != null) left = max(left, from)
            val width = if (from != null) pageW else pageW - 12f * MM - left
            val tall = xh * 2.1f
            if (step == null) {
                val height = xh * 3.3f
                val y = max(visTop + tall, 20f * MM)
                return Layout(left, y, width, height, xh, max(0, floor((bottom - y) / height).toInt() + 1))
            }
            val height = step * max(1f, ceil(xh * 2.4f / step))
            val y = firstRow + step * max(0f, ceil((visTop + tall - firstRow) / step))
            return Layout(left, y, width, height, xh, max(0, floor((bottom - y) / height).toInt() + 1))
        }
    }
}
