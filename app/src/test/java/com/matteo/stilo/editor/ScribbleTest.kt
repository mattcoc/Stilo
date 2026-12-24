package com.matteo.stilo.editor

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScribbleTest {
    private fun line(vararg p: Float, step: Int = 12): FloatArray {
        val out = ArrayList<Float>()
        for (i in 1 until p.size / 2) for (k in 0 until step) {
            val t = k / step.toFloat()
            out += p[i * 2 - 2] + (p[i * 2] - p[i * 2 - 2]) * t
            out += p[i * 2 - 1] + (p[i * 2 + 1] - p[i * 2 - 1]) * t
        }
        out += p[p.size - 2]
        out += p[p.size - 1]
        return out.toFloatArray()
    }

    /** Avanti e indietro in orizzontale, scendendo piano. */
    private fun horizontal(x0: Float, x1: Float, y0: Float, y1: Float, passes: Int) =
        line(*FloatArray((passes + 1) * 2) { if (it % 2 == 0) (if (it / 2 % 2 == 0) x0 else x1) else y0 + (y1 - y0) * (it / 2) / passes })

    /** Su e giù andando verso destra. */
    private fun vertical(x0: Float, x1: Float, y0: Float, y1: Float, passes: Int) =
        line(*FloatArray((passes + 1) * 2) { if (it % 2 == 1) (if (it / 2 % 2 == 0) y0 else y1) else x0 + (x1 - x0) * (it / 2) / passes })

    /** Quattro aste, come "illi", alte 10 punti. */
    private val word = List(4) { Scribble.Mark(line(100f + it * 8, 100f, 100f + it * 8, 110f), false) }

    @Test
    fun loScarabocchioSopraUnaParolaLaCancella() {
        assertEquals(listOf(0, 1, 2, 3), Scribble.targets(horizontal(94f, 130f, 98f, 112f, 7), word))
        assertEquals(listOf(0, 1, 2, 3), Scribble.targets(horizontal(130f, 94f, 112f, 98f, 8), word))
    }

    @Test
    fun ancheSuEGiu() {
        val row = listOf(Scribble.Mark(line(100f, 105f, 126f, 106f), false))
        assertEquals(listOf(0), Scribble.targets(vertical(97f, 129f, 95f, 116f, 9), row))
    }

    @Test
    fun ilPuntinoSpariscePerchéStaSottoConIlResto() {
        val dot = Scribble.Mark(floatArrayOf(108f, 99f, 108.5f, 99.2f), false)
        val pen = horizontal(94f, 130f, 96f, 112f, 8)
        assertEquals(listOf(0, 1, 2, 3, 4), Scribble.targets(pen, word + dot))
        assertEquals("da solo può essere l'inizio di una lettera", emptyList<Int>(), Scribble.targets(pen, listOf(dot)))
    }

    @Test
    fun ilTrattinoDellaTSparisceConLaParola() {
        val bar = Scribble.Mark(line(105f, 103.2f, 114f, 103f), false)
        val pen = horizontal(94f, 130f, 98f, 112f, 7)
        assertEquals(listOf(0, 1, 2, 3, 4), Scribble.targets(pen, word + bar))
        assertEquals("da solo non basta", emptyList<Int>(), Scribble.targets(pen, listOf(bar)))
    }

    @Test
    fun ciòCheStaAccantoResta() {
        val far = Scribble.Mark(line(150f, 100f, 150f, 110f), false)
        val across = Scribble.Mark(line(20f, 105f, 400f, 105f), false)
        assertEquals(listOf(0, 1, 2, 3), Scribble.targets(horizontal(94f, 130f, 98f, 112f, 7), word + far + across))
    }

    @Test
    fun scrivereNonCancella() {
        // "mmm" in corsivo sopra una riga di puntini tracciata a mano: passate corte.
        val line = listOf(Scribble.Mark(line(95f, 109f, 140f, 109f), false))
        assertEquals(emptyList<Int>(), Scribble.targets(vertical(98f, 135f, 101f, 110f, 18), line))
        // "lll" grandi: passate lunghe ma distanti.
        assertFalse(Scribble.isScribble(vertical(100f, 160f, 90f, 115f, 7)))
        assertFalse("una linea", Scribble.isScribble(line(0f, 0f, 100f, 3f)))
        assertFalse("avanti e indietro una volta sola", Scribble.isScribble(horizontal(0f, 50f, 0f, 4f, 2)))
        val circle = FloatArray(120) { val a = 2 * PI.toFloat() * (it / 2) / 59; 100 + 30 * if (it % 2 == 0) cos(a) else sin(a) }
        assertFalse("un cerchio", Scribble.isScribble(circle))
    }

    @Test
    fun colorareDentroUnaFiguraNonLaCancella() {
        val box = Scribble.Mark(floatArrayOf(90f, 90f, 140f, 90f, 140f, 120f, 90f, 120f), true)
        val pen = horizontal(92f, 138f, 92f, 118f, 14)
        assertTrue(Scribble.isScribble(pen))
        assertEquals(emptyList<Int>(), Scribble.targets(pen, listOf(box)))
    }

    @Test
    fun sulVuotoResta() = assertEquals(emptyList<Int>(), Scribble.targets(horizontal(94f, 130f, 98f, 112f, 7), emptyList()))
}
