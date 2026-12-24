package com.matteo.stilo.ink

import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.PageItem
import com.matteo.stilo.data.PenKind
import java.text.Normalizer
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.Serializable

/** Legge la scrittura di una pagina e ci cerca dentro. */
object InkText {
    /** Una lettura possibile di una riga. [boxes] ha quattro numeri per parola, o quattro in tutto se gli spazi non si capiscono. */
    @Serializable
    class Reading(val text: String, val boxes: List<Float>) {
        fun box(from: Int, to: Int): HandLines.Box {
            val words = if (boxes.size == 4) 0..0 else text.take(from).count { it == ' ' }..text.take(to).trimEnd().count { it == ' ' }
            return HandLines.Box(
                words.minOf { boxes[it * 4] }, words.minOf { boxes[it * 4 + 1] }, words.maxOf { boxes[it * 4 + 2] }, words.maxOf { boxes[it * 4 + 3] },
            )
        }
    }

    /** Una riga scritta a mano, con le letture dalla più probabile. */
    @Serializable
    class Row(val readings: List<Reading>) {
        val text: String get() = readings.first().text
        val box: HandLines.Box get() = readings.first().let { it.box(0, it.text.length) }
    }

    fun readable(item: PageItem) = item is InkStroke && !item.shape && item.kind != PenKind.HIGHLIGHTER && item.count > 0

    fun strokes(items: List<PageItem>): List<FloatArray> = items.filter(::readable).map { (it as InkStroke).points }

    /** Le righe della pagina, dall'alto in basso e da sinistra a destra. */
    suspend fun read(strokes: List<FloatArray>, recognizer: InkRecognizer): List<Row> =
        ordered(strokes).mapNotNull { (line, area) ->
            val found = recognizer.read(line.strokes, area.w, line.height * 2)
                .map { it.trim().replace(SPACES, " ") }.filter { it.isNotEmpty() }.distinct().take(READINGS)
            if (found.isEmpty()) return@mapNotNull null
            Row(found.map { t ->
                val words = HandLines.words(line, t.count { it == ' ' } + 1, dashes = true)?.map { it.box } ?: listOf(area)
                Reading(t, words.flatMap { listOf(it.l, it.t, it.r, it.b) })
            })
        }

    private fun ordered(strokes: List<FloatArray>): List<Pair<HandLines.Line, HandLines.Box>> {
        val lines = whole(strokes).map { it to around(it) }.sortedBy { it.second.t + it.second.b }
        val out = ArrayList<Pair<HandLines.Line, HandLines.Box>>()
        val band = ArrayList<Pair<HandLines.Line, HandLines.Box>>()
        for (l in lines) {
            if (band.isNotEmpty() && !level(band.first().second, l.second)) {
                out += band.sortedBy { it.second.l }
                band.clear()
            }
            band += l
        }
        return out + band.sortedBy { it.second.l }
    }

    /** Una virgola o la punta di una freccia, rimaste da sole, tornano nella riga in cui sono scritte. */
    private fun whole(strokes: List<FloatArray>): List<HandLines.Line> {
        val (bits, lines) = HandLines.lines(strokes).partition { it.strokes.size <= 2 && around(it).w < it.height * 2 }
        val hosts = lines.map { it to around(it) }
        val homes = bits.groupBy { bit ->
            val b = around(bit)
            val x = (b.l + b.r) / 2
            val y = (b.t + b.b) / 2
            val near = bit.height
            hosts.filter { (_, h) -> x > h.l - near && x < h.r + near && y > h.t - near / 2 && y < h.b + near / 2 }
                .minByOrNull { (_, h) -> abs((h.t + h.b) / 2 - y) }?.first
        }
        val order = IdentityHashMap<FloatArray, Int>().apply { strokes.forEachIndexed { i, s -> put(s, i) } }
        return lines.map { l ->
            val more = homes[l] ?: return@map l
            HandLines.Line((l.strokes + more.flatMap { it.strokes }).sortedBy { order[it] }, l.height)
        } + homes[null].orEmpty()
    }

    private fun around(line: HandLines.Line): HandLines.Box {
        val b = line.strokes.map(HandLines::box)
        return HandLines.Box(b.minOf { it.l }, b.minOf { it.t }, b.maxOf { it.r }, b.maxOf { it.b })
    }

    /** Due pezzi alla stessa altezza e affiancati, come le colonne di una tabella. */
    private fun level(a: HandLines.Box, b: HandLines.Box) =
        min(a.b, b.b) - max(a.t, b.t) > 0.5f * min(a.h, b.h) && (a.r < b.l || b.r < a.l)

    fun text(rows: List<Row>): String = buildString {
        rows.forEachIndexed { i, row ->
            if (i > 0) append(if (level(rows[i - 1].box, row.box)) ' ' else '\n')
            append(row.text)
        }
    }

    /** I riquadri delle parole che contengono [query], senza badare a maiuscole e accenti. */
    fun find(rows: List<Row>, query: String): List<HandLines.Box> {
        val q = fold(query.trim())
        if (q.isEmpty()) return emptyList()
        return rows.flatMap { row ->
            val hits = ArrayList<HandLines.Box>()
            for (r in row.readings) {
                val text = fold(r.text)
                var at = text.indexOf(q)
                while (at >= 0) {
                    val box = r.box(at, at + q.length)
                    // Letture diverse della stessa parola sono un risultato solo.
                    if (hits.none { min(it.r, box.r) > max(it.l, box.l) }) hits += box
                    at = text.indexOf(q, at + q.length)
                }
            }
            hits.sortedBy { it.l }
        }
    }

    /** Un carattere per carattere, così le posizioni restano quelle del testo letto. */
    private fun fold(s: String) = String(CharArray(s.length) { Normalizer.normalize(s[it].toString(), Normalizer.Form.NFD)[0].lowercaseChar() })

    /** La grandezza del carattere che occupa più o meno lo spazio della scrittura. */
    fun textSize(strokes: List<FloatArray>): Float {
        val lines = ordered(strokes)
        if (lines.isEmpty()) return 14f
        val h = lines.first().first.height
        val steps = lines.zipWithNext { a, b -> (b.second.t + b.second.b - a.second.t - a.second.b) / 2 }.filter { it > h }.sorted()
        val fit = steps.getOrNull(steps.size / 2)?.let { it / 1.35f } ?: Float.MAX_VALUE
        return min(h * 1.6f, fit).coerceIn(8f, 60f)
    }

    private val SPACES = Regex("\\s+")
    private const val READINGS = 3
}
