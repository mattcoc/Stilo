package com.matteo.stilo.ink

import com.matteo.stilo.data.HandCodec
import com.matteo.stilo.data.HandStyle
import com.matteo.stilo.data.HandWord
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.MM
import com.matteo.stilo.data.PaperTemplate
import com.matteo.stilo.data.PenKind
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.round
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tutto il percorso: una pagina scritta a mano, le parole imparate, un testo nuovo con la stessa mano. */
class HandwritingTest {
    /** Lettere schematiche: x,y in unità della x, y in su negativa; "/" separa i tratti. */
    private val glyphs = mapOf(
        'a' to "0.7,-.9 .3,-1 0,-.5 .3,0 .7,-.4 .7,-1 .75,-.1 .85,0",
        'c' to "0.65,-.8 .3,-1 0,-.5 .3,0 .65,-.15",
        'd' to "0.7,-.8 .3,-1 0,-.5 .3,0 .7,-.4 .7,-1.8 .7,-.1 .8,0",
        'e' to "0,-.5 .65,-.55 .5,-1 .1,-.9 0,-.4 .3,0 .7,-.15",
        'i' to "0,-1 0,-.1 .1,0/.02,-1.45 .06,-1.4",
        'l' to "0,-1.8 0,-.1 .15,0",
        'm' to "0,-1 0,0 0,-.7 .35,-1 .6,-.8 .6,0 .6,-.7 1,-1 1.25,-.8 1.25,0",
        'n' to "0,-1 0,0 0,-.7 .4,-1 .7,-.8 .7,0",
        'o' to "0.4,-1 0,-.5 .35,0 .75,-.5 .4,-1",
        'p' to "0,-1 0,.7 0,-.7 .4,-1 .75,-.5 .4,0 0,-.2",
        'r' to "0,-1 0,0 0,-.6 .3,-.95 .6,-.9",
        's' to "0.55,-.9 .2,-1 .05,-.75 .5,-.35 .4,0 0,-.1",
        't' to "0.15,-1.5 .15,-.15 .4,0/-.15,-1 .45,-1",
        'u' to "0,-1 0,-.2 .35,0 .7,-.3 .7,-1 .7,0",
        'v' to "0,-1 .35,0 .75,-1",
        ':' to "0.1,-.72 .14,-.67/.04,-.08 .08,-.03",
    )
    private val xh = 7f
    private val s = InkStroke.STRIDE

    private fun polyline(text: String, x: Float, base: Float, rnd: Random): FloatArray {
        val v = text.trim().split(' ').map { p -> p.split(',').map { it.toFloat() + (rnd.nextFloat() - 0.5f) * 0.05f } }
        val out = ArrayList<Float>()
        var t = 0f
        for (i in v.indices) {
            val (bx, by) = v[i]
            val (ax, ay) = v[maxOf(0, i - 1)]
            val k = maxOf(1, ceil(hypot(bx - ax, by - ay) / 0.1f).toInt())
            for (j in (if (i == 0) k else 1)..k) {
                out += x + (ax + (bx - ax) * j / k) * xh
                out += base + (ay + (by - ay) * j / k) * xh
                out += t
                out += 0.5f
                t += 5f
            }
        }
        return out.toFloatArray()
    }

    /** Scrive le righe come farebbe una mano, con un po' di tremolio, su una pagina a righe. */
    private fun page(lines: List<String>, seed: Int = 1, generated: Boolean = false): List<InkStroke> {
        val rnd = Random(seed)
        return lines.flatMapIndexed { row, line ->
            var x = 80f
            val base = 100f + row * 23f
            line.flatMap { c ->
                if (c == ' ') {
                    x += 1.1f * xh
                    return@flatMap emptyList()
                }
                val strokes = glyphs.getValue(c).split('/').map { polyline(it, x, base, rnd) }
                x += (glyphs.getValue(c).split('/')[0].trim().split(' ').maxOf { it.substringBefore(',').toFloat() } + 0.22f) * xh
                strokes
            }.map { InkStroke(0, PenKind.BALL, 0, 1f, 0, 0, 0f, it, generated = generated) }
        }
    }

    private val lines = listOf("la mela verde", "due uova insieme", "carta e penna", "molto tempo prima", "un colore solo", "nel cortile vuoto")

    /** Un riconoscitore perfetto: sa che cosa c'è scritto dalla posizione dei tratti. */
    private fun oracle(lines: List<String>, ink: List<InkStroke>) = InkRecognizer { strokes, _, _ ->
        val row = ((strokes.map { it[1] }.average() - 90) / 23).toInt().coerceIn(lines.indices)
        val words = lines[row].split(' ')
        var from = lines.take(row).sumOf { count(it) }
        val at = strokes.map { st -> ink.indexOfFirst { it.points === st } }.toSet()
        listOf(words.filter { w -> (from until from + count(w)).also { from = it.last + 1 }.any { it in at } }.joinToString(" "))
    }

    private fun count(text: String) = text.filter { it != ' ' }.sumOf { c -> glyphs.getValue(c).split('/').size }

    private fun learn(lines: List<String>, seed: Int = 1): HandStyle {
        val ink = page(lines, seed)
        return HandStyle().with("p$seed", runBlocking { HandReader.learn(ink, "p$seed", HandStyle(), oracle(lines, ink)) })
    }

    @Test
    fun `una pagina si divide in righe e parole`() {
        val found = HandLines.lines(page(lines).map { it.points })
        assertEquals(lines.map(::count), found.map { it.strokes.size })
        assertEquals(lines[0].split(' ').map(::count), HandLines.words(found[0], 3)!!.map { it.strokes.size })
    }

    @Test
    fun `impara tutte le parole con la misura giusta`() {
        val style = learn(lines)
        assertEquals(lines.flatMap { it.split(' ') }.filter { it.length > 1 }.toSet(), style.words.map { it.text }.toSet())
        assertEquals(xh, style.size, 0.5f)
        val sure = style.words.sumOf { w -> w.sure.count { it } }
        assertTrue("sicure $sure", sure >= style.words.sumOf { it.text.length } * 0.95)
    }

    @Test
    fun `ogni lettera riceve il suo inchiostro`() {
        for (w in learn(lines).words) {
            val expected = w.text.flatMapIndexed { i, c -> List(glyphs.getValue(c).split('/').size) { i } }
            val got = w.owner.map { o -> o.toList().groupingBy { it }.eachCount().maxBy { it.value }.key }
            assertEquals(w.text, expected, got)
        }
    }

    @Test
    fun `non impara dai tratti generati ne dalle letture incerte`() {
        val fake = page(lines, generated = true)
        assertTrue(runBlocking { HandReader.learn(fake, "p", HandStyle(), oracle(lines, fake)) }.isEmpty())
        val ink = page(listOf("la mela verde"))
        var n = 0
        val shaky = InkRecognizer { _, _, _ -> listOf(if (n++ == 0) "la mela verde" else "boh") }
        assertTrue(runBlocking { HandReader.learn(ink, "p", HandStyle(), shaky) }.isEmpty())
    }

    @Test
    fun `una lettera isolata non si impara`() {
        assertEquals(listOf("carta", "penna"), learn(listOf("carta e penna")).words.map { it.text })
    }

    @Test
    fun `una pagina riletta sostituisce le sue parole`() {
        val a = learn(lines)
        val again = a.with("p1", a.words.take(2).map { HandWord(it.text, it.strokes, it.owner, it.sure, "p1", it.size, it.space) })
        assertEquals(2, again.words.size)
        assertEquals(0, a.with("p1", emptyList()).words.size)
    }

    @Test
    fun `l'archivio torna uguale`() {
        val a = learn(lines)
        val b = HandCodec.decode(HandCodec.encode(a))
        assertEquals(a.words.map { it.text }, b.words.map { it.text })
        a.words.zip(b.words).forEach { (x, y) ->
            assertTrue(x.sure.contentEquals(y.sure))
            x.strokes.indices.forEach { k ->
                assertArrayEquals(x.owner[k], y.owner[k])
                assertArrayEquals(x.strokes[k], y.strokes[k], 0.6f)
            }
        }
    }

    private val sheet = HandSynth.place(PaperTemplate.LINES, 595f, 842f, 0f, xh)

    @Test
    fun nelFoglioInfinitoSiParteDaDoveSiGuarda() {
        val grid = HandSynth.place(PaperTemplate.GRID5, 500f, 14_400f, 2000f, xh, from = 3001f)
        val g = 5f * MM
        assertTrue("a sinistra di ciò che si vede", grid.x >= 3001f && grid.x < 3001f + g)
        assertEquals("colonna", 0f, abs(grid.x / g - round(grid.x / g)), 1e-2f)
        assertEquals("riga", 0f, abs(grid.baseline / g - round(grid.baseline / g)), 1e-2f)
        assertTrue(grid.baseline > 2000f)
        val lines = HandSynth.place(PaperTemplate.LINES, 500f, 14_400f, 0f, xh, from = 40f)
        val row = (lines.baseline - 4f * MM) / (8f * MM)
        assertEquals("sulle righe del foglio senza margini", 0f, abs(row - round(row)), 1e-3f)
    }

    @Test
    fun `scrive parole mai viste restando sulle righe`() {
        val synth = HandSynth(learn(lines))
        val r = synth.write("trovare la moneta", sheet, sheet, 7)
        assertTrue(r.missing.isEmpty())
        val ink = r.pages.single()
        assertEquals(count("trovare la moneta"), ink.size)
        assertTrue(ink.all { st -> st.all { it.isFinite() } })
        val found = HandLines.lines(ink).single()
        val box = HandLines.box(found.strokes.flatMap { it.asList() }.toFloatArray())
        assertEquals(sheet.baseline, box.b, xh * 0.4f)
        assertTrue(box.l >= sheet.x - xh && box.r <= sheet.x + sheet.width + xh)
    }

    @Test
    fun `stesso seme stesso risultato, seme diverso scrittura diversa`() {
        val synth = HandSynth(learn(lines))
        fun ink(seed: Long) = synth.write("la mela", sheet, sheet, seed).pages.flatten().flatMap { it.asList() }
        assertEquals(ink(3), ink(3))
        assertTrue(ink(3) != ink(4))
    }

    @Test
    fun `va a capo e continua su altre pagine`() {
        val synth = HandSynth(learn(lines))
        val text = List(700) { "colore" }.joinToString(" ")
        val r = synth.write(text, sheet, sheet, 1)
        assertTrue(r.pages.size > 1)
        assertEquals(700 * count("colore"), r.pages.sumOf { it.size })
        for (st in r.pages.flatten()) for (i in 0 until st.size / s) {
            assertTrue(st[i * s] <= sheet.x + sheet.width + xh)
            assertTrue(st[i * s + 1] <= sheet.baseline + (sheet.lines - 1) * sheet.lineHeight + xh)
        }
    }

    @Test
    fun `se la pagina e piena comincia dalla successiva`() {
        val full = HandSynth.place(PaperTemplate.LINES, 595f, 842f, 800f, xh)
        val r = HandSynth(learn(lines)).write("la mela", full, sheet, 1)
        assertEquals(listOf(0, count("la mela")), r.pages.map { it.size })
    }

    @Test
    fun `segnala i caratteri mai visti e ripiega su quelli simili`() {
        val synth = HandSynth(learn(lines))
        assertTrue(synth.canWrite('à'))
        assertTrue(synth.canWrite('A'))
        assertFalse(synth.canWrite('7'))
        val r = synth.write("là 7 volte", sheet, sheet, 1)
        assertEquals(setOf('7'), r.missing)
        // L'accento si aggiunge sopra la a.
        assertEquals(count("la volte") + 1, r.pages.single().size)
    }

    @Test
    fun `la punteggiatura mai vista non lascia buchi`() {
        val r = HandSynth(learn(lines)).write("la mela, (due) uova: molto \"vuoto\"?!", sheet, sheet, 1)
        assertTrue("mancano ${r.missing}", r.missing.isEmpty())
    }

    @Test
    fun `i segni saltati dalla lettura non finiscono nel testo`() {
        // Succede davvero: la i di «Polinomi» o i due punti dopo «Domani» non si leggono, ma l'inchiostro c'è.
        val written = lines + "poinomi domani:"
        val ink = page(written)
        val exact = oracle(written, ink)
        val hasty = InkRecognizer { st, w, h -> exact.read(st, w, h).map { it.replace("poinomi", "ponomi").replace(":", "") } }
        val style = HandStyle().with("p", runBlocking { HandReader.learn(ink, "p", HandStyle(), hasty) })
        assertTrue(style.words.map { it.text }.containsAll(listOf("ponomi", "domani")))
        val synth = HandSynth(style)
        for (word in listOf("sono", "comuni", "domani")) for (seed in 1L..100L) {
            assertEquals("$word $seed", count(word), synth.write(word, sheet, sheet, seed).pages.single().size)
        }
        // Se di una lettera c'è solo l'esempio sporco, si usa quello: un vuoto sarebbe peggio.
        assertTrue(HandSynth(HandStyle(style.words.filter { it.text == "domani" })).canWrite('i'))
    }

    @Test
    fun `la punta di un tratto resta alla sua lettera`() {
        // Succede davvero: in «1789» la fine della base dell'1 passava al 7 e tornava fuori come un puntino.
        val one = listOf("0,-1.2 .35,-1.5 .35,0", "0,0 .95,-.05")
        val seven = listOf("0,-1.4 .9,-1.4 .3,0")
        for (seed in 1..60) for (gap in listOf(0.7f, 0.8f, 0.9f, 1f, 1.1f)) {
            val rnd = Random(seed)
            val strokes = one.map { polyline(it, 0f, 0f, rnd) } + seven.map { polyline(it, gap * xh, 0f, rnd) }
            val owner = HandSplit.split(strokes, "17", xh, 0f)!!.owner
            for ((k, own) in owner.withIndex()) {
                var from = 0
                for (i in 1..own.size) if (i == own.size || own[i] != own[from]) {
                    val long = (from + 1 until i).sumOf { j -> hypot(strokes[k][j * s] - strokes[k][j * s - s], strokes[k][j * s + 1] - strokes[k][j * s - s + 1]).toDouble() } / xh
                    assertTrue("seme $seed, distanza $gap, tratto $k: pezzo di $long", long > 0.15)
                    from = i
                }
            }
        }
    }

    @Test
    fun `una mano vuota non scrive ma non si rompe`() {
        val r = HandSynth(HandStyle()).write("ciao\n\nmondo", sheet, sheet, 1)
        assertTrue(r.pages.flatten().isEmpty())
        assertEquals("ciaomnd".toSet(), r.missing)
    }

    @Test
    fun `una riga storta si misura comunque`() {
        val marks = List(12) { i ->
            val x = i * 20f
            val k = if (i % 2 == 0) 1f else 0f
            HandLines.Mark(x, 100f + x * 0.05f - k * 8f + if (i == 5) 12f else 0f, k)
        }
        val m = HandLines.measure(marks)!!
        assertEquals(8f, m.xh, 0.4f)
        assertEquals(0.05f, m.slope, 0.01f)
        assertTrue(abs(m.at(0f) - 100f) < 0.6f)
    }
}
