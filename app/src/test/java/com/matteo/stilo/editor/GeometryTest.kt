package com.matteo.stilo.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

// Solo funzioni pure: touches/split usano InkStroke e non sono testabili senza Android.
class GeometryTest {
    @Test
    fun gommaAPressioneCresceConLaPressione() {
        assertEquals("pressione normale: misura scelta", 1f, Geometry.eraserPressureFactor(0.3f), 0.02f)
        assertTrue(Geometry.eraserPressureFactor(0.05f) < 0.7f)
        assertTrue(Geometry.eraserPressureFactor(1f) > 2f)
        assertEquals("fuori scala si limita", Geometry.eraserPressureFactor(1f), Geometry.eraserPressureFactor(3f), 1e-6f)
        assertEquals(Geometry.eraserPressureFactor(0f), Geometry.eraserPressureFactor(-1f), 1e-6f)
    }

    @Test
    fun distanzaConProiezioneDentroIlSegmento() {
        assertEquals(3f, Geometry.distToSegment(4f, 3f, 0f, 0f, 10f, 0f), 1e-5f)
        assertEquals(3f, Geometry.distToSegment(4f, -3f, 0f, 0f, 10f, 0f), 1e-5f)
        assertEquals(5f * sqrt(2f), Geometry.distToSegment(0f, 10f, 0f, 0f, 10f, 10f), 1e-4f)
        assertEquals("punto sul segmento", 0f, Geometry.distToSegment(6f, 6f, 0f, 0f, 10f, 10f), 1e-5f)
    }

    @Test
    fun distanzaOltreGliEstremiEDalPuntoFinale() {
        // Oltre B conta la distanza da B, prima di A quella da A.
        assertEquals(5f, Geometry.distToSegment(13f, 4f, 0f, 0f, 10f, 0f), 1e-5f)
        assertEquals(5f, Geometry.distToSegment(-3f, -4f, 0f, 0f, 10f, 0f), 1e-5f)
        // Anche con il segmento percorso al contrario.
        assertEquals(5f, Geometry.distToSegment(13f, 4f, 10f, 0f, 0f, 0f), 1e-5f)
    }

    @Test
    fun segmentoDiLunghezzaZeroEUnPunto() {
        assertEquals(5f, Geometry.distToSegment(5f, 6f, 2f, 2f, 2f, 2f), 1e-5f)
        assertEquals(0f, Geometry.distToSegment(2f, 2f, 2f, 2f, 2f, 2f), 1e-5f)
    }

    // Forma a U: quadrato 0..100 con una tacca 40..60 x 40..100 aperta sul lato y = 100.
    private val u = floatArrayOf(0f, 0f, 100f, 0f, 100f, 100f, 60f, 100f, 60f, 40f, 40f, 40f, 40f, 100f, 0f, 100f)

    private fun rovescia(p: FloatArray) = FloatArray(p.size) { p[(p.size / 2 - 1 - it / 2) * 2 + it % 2] }

    @Test
    fun poligonoConcavo() {
        for (poly in listOf(u, rovescia(u))) {
            assertTrue("braccio sinistro", Geometry.contains(poly, 20f, 70f))
            assertTrue("braccio destro", Geometry.contains(poly, 80f, 70f))
            assertTrue("base", Geometry.contains(poly, 50f, 20f))
            assertTrue("raggio che passa per due vertici", Geometry.contains(poly, 20f, 40f))
            assertFalse("dentro la tacca", Geometry.contains(poly, 50f, 70f))
            assertFalse("dentro la tacca, vicino all apertura", Geometry.contains(poly, 50f, 99f))
            assertFalse("fuori a destra", Geometry.contains(poly, 150f, 50f))
            assertFalse("fuori a sinistra", Geometry.contains(poly, -10f, 50f))
            assertFalse("fuori sopra", Geometry.contains(poly, 50f, -5f))
        }
    }

    @Test
    fun poligonoDegenere() {
        assertFalse(Geometry.contains(FloatArray(0), 0f, 0f))
        assertFalse("segmento senza area", Geometry.contains(floatArrayOf(0f, 0f, 10f, 10f), 3f, 7f))
    }

    // Lazo: un quadrilatero 0..100 che taglia l'angolo in alto a destra.
    private val lazo = floatArrayOf(-10f, -10f, 80f, -10f, 110f, 20f, 110f, 110f, -10f, 110f)

    @Test
    fun lazoPrendeLaLineaAncheSeLasciaFuoriPocoDiUnEstremo() {
        // Una linea di soli due punti: prima serviva che fossero dentro entrambi.
        val linea = floatArrayOf(0f, 50f, 115f, 50f)
        assertTrue(Geometry.insideFraction(linea, false, lazo) >= 0.6f)
        assertFalse(Geometry.insideFraction(floatArrayOf(0f, 50f, 300f, 50f), false, lazo) >= 0.6f)
    }

    @Test
    fun lazoPrendeIlRettangoloConUnAngoloTagliato() {
        // Rettangolo di soli quattro vertici, con un angolo fuori dal lazo: si misura lungo i lati.
        val rettangolo = floatArrayOf(0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f)
        val dentro = Geometry.insideFraction(rettangolo, true, lazo)
        assertTrue("dentro $dentro", dentro >= 0.6f && dentro < 1f)
        // Lo stesso rettangolo spostato quasi tutto fuori non viene preso.
        val fuori = FloatArray(8) { if (it % 2 == 0) rettangolo[it] + 90f else rettangolo[it] }
        assertFalse(Geometry.insideFraction(fuori, true, lazo) >= 0.6f)
    }
}
