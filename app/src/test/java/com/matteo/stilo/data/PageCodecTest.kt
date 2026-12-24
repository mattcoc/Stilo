package com.matteo.stilo.data

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageCodecTest {
    private val points = floatArrayOf(1f, 2f, 0f, 0.5f, 30f, 40f, 12f, 0.7f)

    private fun stroke(id: Long, style: LineStyle = LineStyle.SOLID, fill: Int = 0, tape: Boolean = false) =
        InkStroke(id, PenKind.FOUNTAIN, 0xFF102030.toInt(), 1.5f, 40, 30, 0.02f, points, shape = true, closed = true, style = style, fill = fill, tape = tape)

    private fun version(bytes: ByteArray) = ByteBuffer.wrap(bytes).getInt(4)

    @Test
    fun lePagineSenzaNovitaRestanoAllaVersioneUno() {
        val bytes = PageCodec.encode(listOf(stroke(1), stroke(2)))
        assertEquals(1, version(bytes))
        val back = PageCodec.decode(bytes).map { it as InkStroke }
        assertEquals(listOf(1L, 2L), back.map { it.id })
        assertArrayEquals(points, back[0].points, 0f)
        assertEquals(LineStyle.SOLID, back[0].style)
        assertFalse(back[0].tape)
    }

    @Test
    fun tratteggioRiempimentoENastroTornanoUguali() {
        val fill = ShapeFill.LIGHT.of(0xFF102030.toInt())
        val bytes = PageCodec.encode(listOf(stroke(1), stroke(2, LineStyle.DOTTED, fill), stroke(3, tape = true)))
        assertEquals(2, version(bytes))
        val (a, b, c) = PageCodec.decode(bytes).map { it as InkStroke }
        assertEquals(0, a.fill)
        assertEquals(LineStyle.DOTTED, b.style)
        assertEquals(fill, b.fill)
        assertEquals(ShapeFill.LIGHT, ShapeFill.from(b.fill, b.color))
        assertFalse(b.tape)
        assertTrue(c.tape)
        assertArrayEquals(points, c.points, 0f)
    }

    @Test
    fun soloLeCarteRipetibiliDiventanoInfinite() {
        val m = PageMeta.of(PageFormat.ENDLESS, PaperTemplate.CORNELL, PaperTone.IVORY)
        assertEquals(PaperTemplate.LINES, m.template)
        assertTrue(m.endless && m.fromCorner)
        assertEquals(PageFormat.A4_LAND.w, m.span, 0f)
        val a4 = PageMeta.of(PageFormat.A4, PaperTemplate.CORNELL, PaperTone.WHITE)
        assertEquals(PaperTemplate.CORNELL, a4.template)
        assertFalse(a4.endless || a4.fromCorner)
        assertEquals(595f, a4.span, 0f)
    }
}
