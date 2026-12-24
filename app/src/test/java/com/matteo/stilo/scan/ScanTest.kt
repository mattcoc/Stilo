package com.matteo.stilo.scan

import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanTest {
    private val w = 200
    private val h = 260
    private fun rgb(v: Int) = 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v

    /** Un quadrilatero chiaro su un tavolo scuro, con un po' di scritte. */
    private fun photo(quad: FloatArray, paper: Int, desk: Int) = IntArray(w * h) { i ->
        val x = (i % w + 0.5f) / w
        val y = (i / w + 0.5f) / h
        val inside = (0..3).all { k ->
            val a = k * 2
            val b = (k + 1) % 4 * 2
            (quad[b] - quad[a]) * (y - quad[a + 1]) - (quad[b + 1] - quad[a + 1]) * (x - quad[a]) > 0
        }
        rgb(if (!inside) desk else if (i / w % 20 < 2 && i % w % 7 < 4) 40 else paper)
    }

    private val tilted = floatArrayOf(0.2f, 0.12f, 0.85f, 0.18f, 0.9f, 0.88f, 0.12f, 0.8f)

    @Test
    fun trovaIlFoglioInclinato() {
        assertArrayEquals(tilted, PaperScan.corners(photo(tilted, 225, 70), w, h), 0.03f)
    }

    @Test
    fun senzaStaccoSiPrendeTuttaLaFoto() {
        assertArrayEquals(PaperScan.WHOLE, PaperScan.corners(photo(tilted, 210, 200), w, h), 0f)
        assertArrayEquals("il foglio riempie la foto", PaperScan.WHOLE, PaperScan.corners(photo(floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f), 220, 60), w, h), 0f)
        assertArrayEquals(PaperScan.WHOLE, PaperScan.corners(IntArray(w * h) { rgb(120) }, w, h), 0f)
    }

    @Test
    fun unaMacchiaChiaraNonEUnFoglio() {
        val small = floatArrayOf(0.4f, 0.4f, 0.6f, 0.4f, 0.6f, 0.6f, 0.4f, 0.6f)
        assertArrayEquals(PaperScan.WHOLE, PaperScan.corners(photo(small, 240, 60), w, h), 0f)
    }

    @Test
    fun ombraEGialloDiventanoBianchi() {
        // La luce cala da sinistra a destra e la carta è giallina; una riga scura attraversa il foglio.
        val px = IntArray(w * h) { i ->
            val light = 230 - 110 * (i % w) / w
            if (i / w in 130..131) rgb(light / 5) else 0xFF000000.toInt() or (light shl 16) or (light * 95 / 100 shl 8) or (light * 80 / 100)
        }
        PaperScan.clean(px, w, h, ink = false)
        for (x in intArrayOf(5, 100, 195)) {
            val p = px[60 * w + x]
            for (s in intArrayOf(16, 8, 0)) assertTrue("carta a $x: ${p shr s and 255}", p shr s and 255 > 245)
            assertTrue("riga a $x", px[130 * w + x] and 255 < 90)
        }
    }

    @Test
    fun proporzioniDellA4() {
        val (a, b) = ScanImage.size(1500f, 2000f, 2400)
        assertEquals(1.4142f, b.toFloat() / a, 0.002f)
        assertEquals(2000, b)
        assertEquals(2400 to 1200, ScanImage.size(6000f, 3000f, 2400))
    }

    @Test
    fun pdfConPosizioniEsatte() {
        val jpeg = ByteArray(300) { it.toByte() }
        val pdf = ScanPdf.write(jpeg, 1000, 1414, 595, 842)
        val text = String(pdf, Charsets.ISO_8859_1)
        val start = text.substringAfterLast("startxref\n").substringBefore('\n').toInt()
        assertTrue(text.startsWith("xref", start))
        val rows = text.substring(start).lines().drop(3).take(5)
        rows.forEachIndexed { i, r ->
            assertEquals("riga di 20 byte", 19, r.length)
            assertTrue(text.startsWith("${i + 1} 0 obj", r.take(10).toInt()))
        }
        val at = text.indexOf("stream\n", text.indexOf("/DCTDecode")) + 7
        assertArrayEquals(jpeg, pdf.copyOfRange(at, at + jpeg.size))
        assertEquals(0, abs(text.indexOf("endstream", at) - at - jpeg.size - 1))
    }
}
