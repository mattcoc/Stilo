package com.matteo.stilo.ink

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InkTextTest {
    /** Una parola finta: un'asta alta 10 punti ogni 5, a partire da ([x], [y]). */
    private fun word(x: Float, y: Float, letters: Int) =
        List(letters) { floatArrayOf(x + it * 5, y, 0f, -1f, x + it * 5 + 3, y + 10, 10f, -1f) }

    /** Legge le righe nell'ordine in cui gli vengono date: così si vede se l'ordine è quello giusto. */
    private fun read(strokes: List<FloatArray>, vararg rows: List<String>): List<InkText.Row> {
        val left = rows.toMutableList()
        return runBlocking { InkText.read(strokes) { _, _, _ -> left.removeAt(0) } }
    }

    private val two = word(20f, 100f, 6) + word(80f, 101f, 4) + word(20f, 130f, 5)

    @Test
    fun trovaLaParolaENonTuttaLaRiga() {
        val rows = read(two, listOf("limite dato", "limite dalo"), listOf("Perché"))
        val hit = InkText.find(rows, "DATO").single()
        assertEquals(80f, hit.l, 1e-3f)
        assertEquals(98f, hit.r, 1e-3f)
        assertEquals("senza accento", 130f, InkText.find(rows, "perche").single().t, 1e-3f)
        assertTrue(InkText.find(rows, "integrale").isEmpty())
    }

    @Test
    fun unaFraseCopreTutteLeSueParole() {
        val rows = read(two, listOf("limite dato"), listOf("poi"))
        val hit = InkText.find(rows, "ite da").single()
        assertEquals(20f, hit.l, 1e-3f)
        assertEquals(98f, hit.r, 1e-3f)
    }

    @Test
    fun unaFrecciaNonSpezzaLaParolaDopo() {
        // La seconda parola ha uno spazio al suo interno, più stretto di quelli accanto alla freccia.
        val arrow = floatArrayOf(68f, 105f, 0f, -1f, 78f, 105.5f, 10f, -1f)
        val rows = read(word(20f, 100f, 9) + listOf(arrow) + word(84f, 100f, 3) + word(101f, 100f, 3), listOf("limite , dato"))
        val hit = InkText.find(rows, "dat").single()
        assertEquals(84f, hit.l, 1e-3f)
    }

    @Test
    fun ancheLeLettureMenoProbabiliSiTrovanoUnaVoltaSola() {
        val rows = read(two, listOf("limite dato", "limite dado", "limite dada"), listOf("poi"))
        assertEquals(1, InkText.find(rows, "dad").size)
        assertEquals(1, InkText.find(rows, "limite").size)
    }

    @Test
    fun testoDallAltoInBasso() {
        // Scritte al contrario: prima la riga in basso.
        val rows = read(word(20f, 130f, 5) + word(20f, 100f, 6), listOf("prima"), listOf("seconda"))
        assertEquals("prima\nseconda", InkText.text(rows))
    }

    @Test
    fun iPezzettiTornanoNellaLoroRiga() {
        // Un segno basso tra due parole, abbastanza alto da sembrare una riga a sé.
        val bit = floatArrayOf(66f, 109f, 0f, -1f, 68f, 114f, 10f, -1f)
        val rows = read(word(20f, 100f, 9) + word(80f, 100f, 4) + listOf(bit) + word(20f, 130f, 5), listOf("limite, dato"), listOf("poi"))
        assertEquals("limite, dato\npoi", InkText.text(rows))
        val alone = read(word(20f, 100f, 9) + listOf(floatArrayOf(300f, 200f, 0f, -1f, 303f, 210f, 9f, -1f)), listOf("limite"), listOf("x"))
        assertEquals("un segno lontano resta da solo", "limite\nx", InkText.text(alone))
    }

    @Test
    fun grandezzaDelTesto() {
        assertEquals(16f, InkText.textSize(word(20f, 100f, 6)), 0.1f)
        val tight = word(20f, 100f, 6) + word(20f, 115f, 6) + word(20f, 130f, 6)
        assertEquals("righe fitte: comanda l'interlinea", 15f / 1.35f, InkText.textSize(tight), 0.1f)
        assertEquals(14f, InkText.textSize(emptyList()), 0f)
    }
}
