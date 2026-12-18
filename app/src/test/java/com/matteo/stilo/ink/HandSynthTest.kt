package com.matteo.stilo.ink

import com.matteo.stilo.data.Glyph
import com.matteo.stilo.data.HandStyle
import com.matteo.stilo.data.MM
import com.matteo.stilo.data.PaperTemplate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class HandSynthTest {
    /** Una "lettera" di prova: un'asta dalla linea di base all'altezza [h], larga [w]. */
    private fun bar(h: Float = 0.6f, w: Float = 0.4f) = Glyph(
        listOf(floatArrayOf(0f, 0f, 0f, 0.4f, w, -h, 10f, 0.5f)), w,
    )

    private val style = HandStyle(
        mapOf(
            "a" to listOf(bar(), bar(0.55f), bar(0.65f)),
            "b" to listOf(bar(1f)),
            "c" to listOf(bar()),
            "e" to listOf(bar()),
            "A" to listOf(bar(1f, 0.6f)),
            "'" to listOf(bar(0.2f, 0.05f)),
        ),
    )

    private val layout = HandSynth.Layout(x = 10f, baseline = 50f, width = 200f, lineHeight = 30f, cap = 12f)

    @Test
    fun stessoSeedStessaScrittura() {
        val a = HandSynth.write(style, "abc aab", layout, 42)
        val b = HandSynth.write(style, "abc aab", layout, 42)
        assertEquals(a.strokes.size, b.strokes.size)
        a.strokes.indices.forEach { assertArrayEquals(a.strokes[it], b.strokes[it], 0f) }
    }

    @Test
    fun seedDiversoVariaLaForma() {
        val a = HandSynth.write(style, "aaaa", layout, 1)
        val b = HandSynth.write(style, "aaaa", layout, 2)
        val diff = a.strokes.indices.sumOf { i -> a.strokes[i].indices.sumOf { abs(a.strokes[i][it] - b.strokes[i][it]).toDouble() } }
        assertTrue(diff > 1.0)
    }

    @Test
    fun ogniLetteraDiventaUnTrattoESiVaVersoDestra() {
        val r = HandSynth.write(style, "abc", layout, 3)
        assertEquals(3, r.strokes.size)
        val starts = r.strokes.map { it[0] }
        assertTrue(starts[0] < starts[1] && starts[1] < starts[2])
        // Le lettere stanno attorno alla linea di base, con qualche ondeggiamento.
        r.strokes.forEach { assertEquals(50f, it[1], 2f) }
        assertTrue(r.top < 50f && r.bottom <= 52f)
    }

    @Test
    fun laPressioneRestaValidaEIlTempoSiConserva() {
        val r = HandSynth.write(style, "abcabc", layout, 9)
        for (s in r.strokes) {
            assertTrue(s[3] in 0f..1f && s[7] in 0f..1f)
            assertEquals(10f, s[6], 0f)
        }
    }

    @Test
    fun aCapoQuandoLaRigaFinisce() {
        val text = List(30) { "abc" }.joinToString(" ")
        val r = HandSynth.write(style, text, layout, 5)
        val baselines = r.strokes.map { it[1] }
        assertTrue("almeno tre righe", baselines.max() - baselines.min() > 2 * layout.lineHeight - 4f)
        r.strokes.forEach { s -> assertTrue(s[0] <= layout.x + layout.width + layout.cap) }
    }

    @Test
    fun aCapoEsplicito() {
        val r = HandSynth.write(style, "ab\nab", layout, 5)
        assertEquals(layout.lineHeight, r.strokes[2][1] - r.strokes[0][1], 3f)
        assertEquals(r.strokes[0][0], r.strokes[2][0], 2f)
    }

    @Test
    fun caratteriSconosciutiSegnalati() {
        val r = HandSynth.write(style, "a z!", layout, 5)
        assertEquals(setOf('z', '!'), r.missing)
        assertEquals(1, r.strokes.size)
    }

    @Test
    fun ripieghiSuMaiuscoleAccentiEApostrofi() {
        assertNotNull(HandSynth.glyphsFor(style, 'B')) // dalla minuscola
        assertEquals(1.3f, HandSynth.glyphsFor(style, 'B')!!.second, 0f)
        assertEquals(1f, HandSynth.glyphsFor(style, 'A')!!.second, 0f)
        assertNotNull(HandSynth.glyphsFor(style, 'è'))
        assertNotNull(HandSynth.glyphsFor(style, 'À'))
        assertNotNull(HandSynth.glyphsFor(style, '’'))
        assertNull(HandSynth.glyphsFor(style, 'q'))
        assertFalse(HandSynth.write(style, "È così", layout, 1).missing.contains('È'))
    }

    @Test
    fun sullaCartaARigheLeLettereAppoggianoSulleRighe() {
        val cap = 4.8f * MM
        val l = HandSynth.place(PaperTemplate.LINES, 595f, 842f, 0f, 300f, 595f, cap)
        val step = 8f * MM
        val k = (l.baseline - 28f * MM) / step
        assertEquals(Math.round(k).toFloat(), k, 1e-3f)
        assertTrue(l.baseline - cap > 300f)
        assertEquals(step, l.lineHeight, 1e-3f)
        assertTrue("dopo il margine", l.x >= 24f * MM)
        assertTrue(l.x + l.width <= 595f)
    }

    @Test
    fun scritturaGrandeOccupaPiuRighe() {
        val l = HandSynth.place(PaperTemplate.LINES, 595f, 842f, 0f, 0f, 595f, 6.8f * MM)
        assertEquals(16f * MM, l.lineHeight, 1e-3f)
    }

    @Test
    fun testoVuoto() {
        val r = HandSynth.write(style, "   \n ", layout, 1)
        assertTrue(r.strokes.isEmpty())
        assertTrue(r.missing.isEmpty())
    }
}
