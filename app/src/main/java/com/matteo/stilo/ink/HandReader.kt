package com.matteo.stilo.ink

import com.matteo.stilo.data.HandStyle
import com.matteo.stilo.data.HandWord
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.PageItem
import com.matteo.stilo.data.PenKind
import kotlin.math.hypot

/** Riconosce la scrittura: restituisce le letture possibili, dalla più probabile. */
fun interface InkRecognizer {
    suspend fun read(strokes: List<FloatArray>, width: Float, height: Float): List<String>
}

/**
 * Impara da una pagina di appunti. Legge ogni riga, la divide in parole e tiene solo quelle di cui è
 * sicuro: una parola vale se, riletta da sola, dà lo stesso testo. Meglio imparare poco che sbagliato.
 */
object HandReader {
    private const val S = InkStroke.STRIDE
    private const val EDGE = ".,;:!?"

    suspend fun learn(items: List<PageItem>, page: String, style: HandStyle, recognizer: InkRecognizer): List<HandWord> {
        val ink = items.filterIsInstance<InkStroke>()
            .filter { !it.shape && !it.generated && it.kind != PenKind.HIGHLIGHTER && it.count > 0 }
            .map { it.points }
        val shapes = style.shapes.takeIf { style.words.size >= 40 }
        val out = ArrayList<HandWord>()
        for (line in HandLines.lines(ink)) {
            val area = HandLines.box(line.strokes.flatMap { it.asList() }.toFloatArray())
            val text = recognizer.read(line.strokes, area.w, line.height * 2).firstOrNull() ?: continue
            val tokens = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            // Una o due lettere da sole sono quasi sempre un pezzo di disegno.
            if (tokens.sumOf { it.length } < 3) continue
            val words = HandLines.words(line, tokens.size) ?: continue
            val good = ArrayList<Pair<String, HandLines.Word>>()
            for ((i, w) in words.withIndex()) {
                val t = tokens[i]
                if (!worth(t)) continue
                val again = if (words.size == 1) listOf(t) else recognizer.read(w.strokes, w.box.w, line.height * 2).take(3)
                if (again.any { bare(it) == bare(t) }) good += t to w
            }
            out += cut(good, page, shapes).filter { style.words.size < 40 || it.size in style.size * 0.4f..style.size * 2.5f }
        }
        return out
    }

    /**
     * Parole con lettere note. Si saltano quelle ambigue: una lettera da sola (un 5 si legge anche s) e
     * apostrofo e puntini insieme.
     */
    private fun worth(t: String) = t.length <= 22 && (t.any(Char::isDigit) || t.count(Char::isLetter) > 1) && t.any { it.isLetterOrDigit() } && t.all(HandSplit::knows) &&
        !('\'' in t && t.any(HandSplit::hasMark))

    private fun bare(t: String) = t.trim().trim { it in EDGE }

    /** Misura la riga con tutte le sue parole e poi divide ognuna in lettere. */
    private fun cut(words: List<Pair<String, HandLines.Word>>, page: String, shapes: HandShapes?): List<HandWord> {
        val rough = HandLines.measure(words.flatMap { (t, w) -> HandLines.marks(t, w.box) }) ?: return emptyList()
        val fine = ArrayList<HandLines.Mark>()
        for ((t, w) in words) {
            val x = (w.box.l + w.box.r) / 2
            val base = rough.at(x)
            val s = HandSplit.split(w.strokes, t, rough.xh, base, shapes) ?: continue
            for (i in t.indices) {
                if (s.cost[i] > 6f) continue
                if (HandSplit.isXHeight(t[i])) fine += HandLines.Mark(x, base + s.tops[i] * rough.xh, 1f)
                if (HandSplit.sitsOnBaseline(t[i])) fine += HandLines.Mark(x, base + s.bottoms[i] * rough.xh, 0f)
            }
        }
        val m = HandLines.measure(fine)?.takeIf { it.xh in rough.xh * 0.6f..rough.xh * 1.6f } ?: rough
        return words.mapNotNull { (t, w) ->
            val strokes = w.strokes.map { normalize(it, w.box.l, m) }
            val s = HandSplit.split(strokes, t, 1f, 0f, shapes) ?: return@mapNotNull null
            val sure = HandStyle.sure(s)
            if (sure.count { it } * 3 < t.length * 2) return@mapNotNull null
            HandWord(t, strokes, s.owner, sure, page, m.xh, if (w.spaceAfter > 0f) w.spaceAfter / m.xh else -1f)
        }
    }

    /** Coordinate in unità della x, raddrizzando la riga; i punti troppo fitti si scartano. */
    private fun normalize(p: FloatArray, left: Float, m: HandLines.Measure): FloatArray {
        val out = ArrayList<Float>(p.size)
        val n = p.size / S
        for (i in 0 until n) {
            val o = i * S
            val x = (p[o] - left) / m.xh
            val y = (p[o + 1] - m.at(p[o])) / m.xh
            val last = out.size - S
            if (last >= 0 && i < n - 1 && hypot(x - out[last], y - out[last + 1]) < 0.03f) continue
            out += x
            out += y
            out += p[o + 2] - p[2]
            out += p[o + 3]
        }
        return out.toFloatArray()
    }
}
