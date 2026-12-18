package com.matteo.stilo.ink

import com.matteo.stilo.data.ShapeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

class ShapesTest {
    private val pi = PI.toFloat()
    private fun rad(gradi: Float) = gradi * pi / 180f

    // --- Tratti "a mano": percorso ideale + tremolio morbido deterministico ---

    /** Punti lungo una spezzata, circa uno ogni [passo] punti pagina. */
    private fun spezzata(vararg v: Float, passo: Float = 3f): FloatArray {
        val out = ArrayList<Float>()
        for (s in 0 until v.size / 2 - 1) {
            val ax = v[s * 2]; val ay = v[s * 2 + 1]; val bx = v[s * 2 + 2]; val by = v[s * 2 + 3]
            val k = max(1, (hypot(bx - ax, by - ay) / passo).roundToInt())
            for (i in 0 until k) { out += ax + (bx - ax) * i / k; out += ay + (by - ay) * i / k }
        }
        out += v[v.size - 2]; out += v[v.size - 1]
        return out.toFloatArray()
    }

    /** [n] punti di una curva parametrica con t in [0, 1]. */
    private fun curva(n: Int, f: (Float) -> Pair<Float, Float>): FloatArray {
        val out = FloatArray(n * 2)
        for (i in 0 until n) { val (x, y) = f(i / (n - 1f)); out[i * 2] = x; out[i * 2 + 1] = y }
        return out
    }

    /** Aggiunge un tremolio lento di ampiezza [amp] e un filo di rumore del digitalizzatore. */
    private fun aMano(xy: FloatArray, amp: Float, seed: Long): FloatArray {
        val rnd = Random(seed)
        val fasi = FloatArray(4) { rnd.nextFloat() * 2 * pi }
        val n = xy.size / 2
        return FloatArray(xy.size) { k ->
            val t = (k / 2) / (n - 1f)
            val f = (k % 2) * 2
            val lento = 0.6f * sin(2 * pi * 1.7f * t + fasi[f]) + 0.4f * sin(2 * pi * 4.3f * t + fasi[f + 1])
            xy[k] + amp * lento + (rnd.nextFloat() - 0.5f) * 0.25f
        }
    }

    private fun vertici(o: ShapeOutline) = List(o.xy.size / 2) { o.xy[it * 2] to o.xy[it * 2 + 1] }

    private fun dist(a: Pair<Float, Float>, x: Float, y: Float) = hypot(a.first - x, a.second - y)

    private fun centro(o: ShapeOutline): Pair<Float, Float> {
        val v = vertici(o)
        return v.map { it.first }.average().toFloat() to v.map { it.second }.average().toFloat()
    }

    // --- recognize ---

    @Test
    fun lineaStortaDiventaSegmentoTraGliEstremi() {
        val r = Shapes.recognize(aMano(spezzata(50f, 100f, 250f, 160f, passo = 2.5f), 2f, 1))!!
        assertTrue(r.isLine); assertFalse(r.closed)
        assertEquals(4, r.xy.size)
        assertTrue(hypot(r.xy[0] - 50f, r.xy[1] - 100f) < 6f)
        assertTrue(hypot(r.xy[2] - 250f, r.xy[3] - 160f) < 6f)
    }

    @Test
    fun lineaQuasiOrizzontaleVieneRaddrizzata() {
        val len = 220f
        val ideale = spezzata(40f, 200f, 40f + len * cos(rad(2f)), 200f + len * sin(rad(2f)), passo = 2.5f)
        val r = Shapes.recognize(aMano(ideale, 1f, 2))!!
        assertTrue(r.isLine)
        assertEquals("orizzontale esatta", r.xy[1], r.xy[3], 1e-3f)
        assertEquals(len, abs(r.xy[2] - r.xy[0]), 6f)
    }

    @Test
    fun cerchioAManoDiventaCerchio() {
        val a0 = rad(-100f)
        val ideale = curva(140) { t -> val a = a0 + t * 2 * pi * 0.985f; 200f + 80f * cos(a) to 300f + 80f * sin(a) }
        val r = Shapes.recognize(aMano(ideale, 2.5f, 3))!!
        assertTrue(r.closed); assertFalse(r.isLine)
        val (cx, cy) = centro(r)
        assertTrue("centro", hypot(cx - 200f, cy - 300f) < 8f)
        for (p in vertici(r)) assertEquals("raggio", 80f, dist(p, cx, cy), 8f)
    }

    @Test
    fun ellisseAllungataRestaAllungataEInclinata() {
        val tilt = 0.4f
        val ideale = curva(180) { t ->
            val a = t * 2 * pi * 1.02f
            val u = 140f * cos(a); val v = 55f * sin(a)
            300f + u * cos(tilt) - v * sin(tilt) to 400f + u * sin(tilt) + v * cos(tilt)
        }
        val r = Shapes.recognize(aMano(ideale, 2.5f, 4))!!
        assertTrue(r.closed)
        val (cx, cy) = centro(r)
        val lontano = vertici(r).maxBy { dist(it, cx, cy) }
        val vicino = vertici(r).minOf { dist(it, cx, cy) }
        val lungo = dist(lontano, cx, cy)
        assertEquals("semiasse lungo", 140f, lungo, 21f)
        assertEquals("semiasse corto", 55f, vicino, 8f)
        assertTrue("resta allungata", lungo / vicino > 2f)
        var dir = atan2(lontano.second - cy, lontano.first - cx)
        if (dir < -pi / 2) dir += pi else if (dir > pi / 2) dir -= pi
        assertEquals("inclinazione", tilt, dir, 0.15f)
    }

    @Test
    fun triangoloHaTreVerticiSugliAngoli() {
        val ideale = spezzata(100f, 420f, 280f, 400f, 170f, 250f, 105f, 416f)
        val r = Shapes.recognize(aMano(ideale, 2f, 5))!!
        assertTrue(r.closed); assertFalse(r.isLine)
        assertEquals(6, r.xy.size)
        for ((x, y) in listOf(100f to 420f, 280f to 400f, 170f to 250f)) {
            assertTrue("vertice vicino a ($x, $y)", vertici(r).any { dist(it, x, y) < 15f })
        }
    }

    @Test
    fun rettangoloStortoVieneSquadrato() {
        // 200 x 120 ruotato di 3°, un angolo spostato e chiusura imperfetta.
        val a = rad(3f)
        fun p(u: Float, v: Float) = floatArrayOf(200f + u * cos(a) - v * sin(a), 300f + u * sin(a) + v * cos(a))
        val tl = p(-100f, -60f); val tr = p(100f, -60f); val br = p(104f, 57f); val bl = p(-100f, 60f)
        val ideale = spezzata(tl[0], tl[1], tr[0], tr[1], br[0], br[1], bl[0], bl[1], tl[0] + 1f, tl[1] + 7f)
        val r = Shapes.recognize(aMano(ideale, 2f, 6))!!
        assertTrue(r.closed)
        assertEquals(8, r.xy.size)
        val v = vertici(r)
        for (i in 0..3) {
            val (x0, y0) = v[i]; val (x1, y1) = v[(i + 1) % 4]
            assertTrue("lato $i dritto", min(abs(x1 - x0), abs(y1 - y0)) < 0.5f)
        }
        val xs = v.map { it.first }; val ys = v.map { it.second }
        assertEquals("larghezza", 200f, xs.max() - xs.min(), 20f)
        assertEquals("altezza", 120f, ys.max() - ys.min(), 12f)
        val (cx, cy) = centro(r)
        assertTrue("centro", hypot(cx - 200f, cy - 300f) < 6f)
    }

    @Test
    fun zigzagNonERiconosciuto() {
        val v = FloatArray(18) { if (it % 2 == 0) 50f + 25f * (it / 2) else if ((it / 2) % 2 == 0) 300f else 260f }
        assertNull(Shapes.recognize(aMano(spezzata(*v), 1.5f, 7)))
    }

    @Test
    fun spiraleNonERiconosciuta() {
        val ideale = curva(200) { t -> val a = t * 2.5f * 2 * pi; val r = 10f + 80f * t; 200f + r * cos(a) to 300f + r * sin(a) }
        assertNull(Shapes.recognize(aMano(ideale, 1.5f, 8)))
    }

    @Test
    fun arcoApertoNonERiconosciuto() {
        val ideale = curva(80) { t -> val a = rad(200f) + t * rad(120f); 200f + 90f * cos(a) to 300f + 90f * sin(a) }
        assertNull(Shapes.recognize(aMano(ideale, 1.5f, 9)))
    }

    @Test
    fun scarabocchioChiusoNonERiconosciuto() {
        // Groviglio che torna quasi al punto di partenza.
        val ideale = curva(200) { t ->
            val s = t * 0.98f * 2 * pi
            200f + 70f * sin(3 * s) to 300f + 50f * sin(4 * s + 0.5f)
        }
        assertNull(Shapes.recognize(aMano(ideale, 1.5f, 10)))
    }

    @Test
    fun trattoMinuscoloNonERiconosciuto() {
        val puntino = curva(30) { t -> val a = t * 2 * pi; 100f + 2f * cos(a) to 100f + 2f * sin(a) }
        assertNull(Shapes.recognize(puntino))
        assertNull(Shapes.recognize(spezzata(10f, 10f, 14f, 15f, passo = 0.5f)))
    }

    // --- snapAngle ---

    @Test
    fun snapAngleAgganciaSoloSottoTreGradi() {
        val (hx, hy) = Shapes.snapAngle(0f, 0f, 100f, 100f * tan(rad(2f)))
        assertEquals(0f, hy, 1e-3f)
        assertEquals("lunghezza conservata", 100f / cos(rad(2f)), hx, 1e-2f)

        val (dx, dy) = Shapes.snapAngle(10f, 10f, 10f + 100f * cos(rad(46f)), 10f + 100f * sin(rad(46f)))
        assertEquals("diagonale", dx - 10f, dy - 10f, 1e-3f)
        assertEquals(100f, hypot(dx - 10f, dy - 10f), 1e-2f)

        val (vx, _) = Shapes.snapAngle(0f, 0f, 2f, 120f)
        assertEquals("verticale", 0f, vx, 1e-3f)

        val (_, ly) = Shapes.snapAngle(0f, 0f, -100f, 3f)
        assertEquals("orizzontale verso sinistra", 0f, ly, 1e-3f)

        val libero = Shapes.snapAngle(0f, 0f, 100f, 100f * tan(rad(10f)))
        assertEquals(100f, libero.first, 0f)
        assertEquals(100f * tan(rad(10f)), libero.second, 0f)
    }

    // --- drag ---

    @Test
    fun dragRettangoloHaIQuattroAngoli() {
        val r = Shapes.drag(ShapeKind.RECT, 10f, 20f, 110f, 80f, 2f)
        assertTrue(r.closed)
        val v = vertici(r)
        assertEquals(setOf(10f to 20f, 110f to 20f, 110f to 80f, 10f to 80f), v.toSet())
        for (i in 0..3) {
            val (x0, y0) = v[i]; val (x1, y1) = v[(i + 1) % 4]
            assertTrue("lati consecutivi", (x0 == x1) != (y0 == y1))
        }
    }

    @Test
    fun dragLineaAggancia() {
        val r = Shapes.drag(ShapeKind.LINE, 0f, 0f, 200f, 5f, 2f)
        assertTrue(r.isLine); assertFalse(r.closed)
        assertEquals(0f, r.xy[0], 0f); assertEquals(0f, r.xy[1], 0f)
        assertEquals(0f, r.xy[3], 1e-3f)
        val obliqua = Shapes.drag(ShapeKind.LINE, 0f, 0f, 100f, 60f, 2f)
        assertEquals(100f, obliqua.xy[2], 0f); assertEquals(60f, obliqua.xy[3], 0f)
    }

    @Test
    fun dragFrecciaHaAstaPoiPunta() {
        // Freccia lunga e freccia corta, entrambe quasi orizzontali (meno di 3°).
        for ((x1, y1) in listOf(220f to 21f, 30f to 20.2f)) {
            val r = Shapes.drag(ShapeKind.ARROW, 20f, 20f, x1, y1, 3f)
            assertEquals(10, r.xy.size); assertFalse(r.closed)
            val v = vertici(r)
            assertEquals(20f to 20f, v[0])
            val (px, py) = v[1]
            assertEquals("asta agganciata", 20f, py, 1e-3f)
            assertEquals(px, v[3].first, 1e-4f); assertEquals(py, v[3].second, 1e-4f)
            val asta = px - 20f
            val l = dist(v[2], px, py); val rr = dist(v[4], px, py)
            assertEquals("alette uguali", l, rr, 1e-3f)
            assertTrue("alette dietro la punta", v[2].first < px && v[4].first < px)
            assertEquals("simmetriche", v[2].second - py, py - v[4].second, 1e-3f)
            assertTrue("punta non piu lunga di meta asta", l > 0f && l <= asta * 0.5f)
        }
    }

    @Test
    fun dragEllisseETriangoloStannoNelRiquadro() {
        val e = Shapes.drag(ShapeKind.ELLIPSE, 200f, 100f, 0f, 0f, 2f)
        assertTrue(e.closed)
        for ((x, y) in vertici(e)) {
            val u = (x - 100f) / 100f; val w = (y - 50f) / 50f
            assertEquals(1f, u * u + w * w, 1e-3f)
        }
        val t = Shapes.drag(ShapeKind.TRIANGLE, 0f, 0f, 120f, 90f, 2f)
        assertTrue(t.closed); assertEquals(6, t.xy.size)
        for ((x, y) in vertici(t)) assertTrue(x in 0f..120f && y in 0f..90f)
        assertTrue("apice al centro in alto", vertici(t).any { it == (60f to 0f) })
    }

    @Test
    fun ellisseRuotataPassaPerGliAssi() {
        val o = Shapes.ellipse(50f, 60f, 40f, 10f, pi / 2)
        assertTrue(o.closed)
        val v = vertici(o)
        // Ruotata di 90°: l'asse lungo diventa verticale.
        assertEquals(40f, v.maxOf { abs(it.second - 60f) }, 0.1f)
        assertEquals(10f, v.maxOf { abs(it.first - 50f) }, 0.1f)
    }
}
